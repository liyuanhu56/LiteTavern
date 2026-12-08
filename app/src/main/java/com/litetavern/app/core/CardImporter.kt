package com.litetavern.app.core

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import com.litetavern.app.data.card.PngCharaExtractor
import com.litetavern.app.data.db.AppDatabase
import com.litetavern.app.data.db.entity.CardEntity
import com.litetavern.app.data.db.entity.CardEntryEntity
import com.litetavern.app.data.db.entity.CardRegexEntity
import com.litetavern.app.data.db.entity.CardScriptEntity
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

/**
 * 大卡导入管线（在 :core 进程执行，内存峰值与主进程隔离）。
 *
 * 流程：PNG 块提取 chara JSON → JsonElement 解析 → 卡片/条目/正则分批入库
 * → 酒馆助手脚本原文落 filesDir → 立绘降采样转 WebP。
 */
object CardImporter {

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    /** 执行导入，返回人类可读结果摘要 */
    fun import(context: Context, filePath: String): String {
        // 1) 提取内嵌 JSON（chunk 流式，位图不解码）
        val raw = PngCharaExtractor.extract(FileInputStream(File(filePath)))
            ?: return "未在 PNG 中找到角色卡数据（tEXt chara/ccv3）"
        val root = runCatching { json.parseToJsonElement(raw).jsonObject }
            .getOrElse { return "卡 JSON 解析失败：${it.message}" }
        val data = (root["data"] as? JsonObject) ?: root

        val db = AppDatabase.get(context)
        val now = System.currentTimeMillis()

        // 2) 卡片主记录
        val name = data.str("name") ?: "未命名卡"
        val cardId = db.cardDao().insertCard(
            CardEntity(
                name = name,
                spec = root.str("spec") ?: "",
                specVersion = root.str("spec_version") ?: "",
                description = data.str("description") ?: "",
                personality = data.str("personality") ?: "",
                scenario = data.str("scenario") ?: "",
                firstMes = data.str("first_mes") ?: "",
                createdAt = now,
                updatedAt = now,
            )
        )

        // 3) 世界书条目分批入库（700+ 条规模）
        val entries = parseEntries(data, cardId)
        entries.chunked(50).forEach { batch -> db.cardDao().insertEntries(batch) }

        // 4) 正则脚本
        val regexes = parseRegexes(data, cardId)
        if (regexes.isNotEmpty()) db.cardDao().insertRegexes(regexes)

        // 5) 酒馆助手脚本原文落盘
        val scriptChars = storeScripts(context, data, cardId)

        // 6) 立绘降采样转 WebP
        val avatarKb = storeAvatar(context, filePath, cardId, now)

        val constantCount = entries.count { it.constant }
        return "导入成功：$name｜世界书 ${entries.size} 条（常驻 $constantCount）｜正则 ${regexes.size}｜" +
            "脚本 $scriptChars 字｜立绘 ${avatarKb}KB"
    }

    /** 解析世界书条目 */
    private fun parseEntries(data: JsonObject, cardId: Long): List<CardEntryEntity> {
        val book = data["character_book"] as? JsonObject ?: return emptyList()
        val arr = book["entries"] as? JsonArray ?: return emptyList()
        return arr.mapNotNull { raw ->
            val o = raw as? JsonObject ?: return@mapNotNull null
            val ext = o["extensions"] as? JsonObject
            CardEntryEntity(
                cardId = cardId,
                comment = o.str("comment") ?: o.str("name") ?: "",
                content = o.str("content") ?: "",
                keys = (o["keys"] as? JsonArray)?.primitiveContents()?.joinToString("\n") ?: "",
                secondaryKeys = (o["secondary_keys"] as? JsonArray)?.primitiveContents()?.joinToString("\n") ?: "",
                constant = o.bool("constant", default = false),
                enabled = o.bool("enabled", default = true),
                position = ext?.intOf("position") ?: 0,
                depth = ext?.intOf("depth") ?: 4,
                sortKey = ext?.intOf("order") ?: o.intOf("insertion_order") ?: 0,
            )
        }
    }

    /** 解析正则脚本 */
    private fun parseRegexes(data: JsonObject, cardId: Long): List<CardRegexEntity> {
        val ext = data["extensions"] as? JsonObject ?: return emptyList()
        val arr = ext["regex_scripts"] as? JsonArray ?: return emptyList()
        return arr.mapIndexedNotNull { index, raw ->
            val o = raw as? JsonObject ?: return@mapIndexedNotNull null
            CardRegexEntity(
                cardId = cardId,
                scriptName = o.str("scriptName") ?: "",
                findRegex = o.str("findRegex") ?: "",
                replaceString = o.str("replaceString") ?: "",
                placement = (o["placement"] as? JsonArray)?.primitiveContents()?.joinToString(",") ?: "",
                markdownOnly = o.bool("markdownOnly", default = false),
                promptOnly = o.bool("promptOnly", default = false),
                minDepth = o.intOf("minDepth") ?: -1,
                maxDepth = o.intOf("maxDepth") ?: -1,
                sortKey = index,
            )
        }
    }

    /** 酒馆助手脚本写 filesDir 并登记（原文落盘，表内只存路径与校验和） */
    private fun storeScripts(context: Context, data: JsonObject, cardId: Long): Int {
        val ext = data["extensions"] as? JsonObject ?: return 0
        val helper = ext["tavern_helper"] as? JsonObject ?: return 0
        val arr = helper["scripts"] as? JsonArray ?: return 0
        val dir = File(context.filesDir, "cards/$cardId/scripts").apply { mkdirs() }
        var totalChars = 0
        val entities = arr.mapIndexedNotNull { index, raw ->
            val o = raw as? JsonObject ?: return@mapIndexedNotNull null
            val content = o.str("content") ?: return@mapIndexedNotNull null
            val file = File(dir, "$index.js")
            file.writeText(content)
            totalChars += content.length
            CardScriptEntity(
                cardId = cardId,
                name = o.str("name") ?: "脚本$index",
                enabled = o.bool("enabled", default = true),
                codePath = file.relativeTo(context.filesDir).path,
                codeSha256 = sha256Of(content),
                codeChars = content.length.toLong(),
                sortKey = index,
            )
        }
        if (entities.isNotEmpty()) AppDatabase.get(context).cardDao().insertScripts(entities)
        return totalChars
    }

    /** 立绘降采样（长边 ≤1080）转 WebP，返回 KB 数；无图返回 0 */
    private fun storeAvatar(context: Context, filePath: String, cardId: Long, now: Long): Int {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(filePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return 0
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= 1080) sample *= 2
        val bitmap = BitmapFactory.decodeFile(filePath, BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return 0
        val fmt = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Bitmap.CompressFormat.WEBP_LOSSY
        } else {
            @Suppress("DEPRECATION")
            Bitmap.CompressFormat.WEBP
        }
        val file = File(context.filesDir, "cards/$cardId/avatar.webp")
        file.parentFile?.mkdirs()
        file.outputStream().use { out -> bitmap.compress(fmt, 80, out) }
        bitmap.recycle()
        AppDatabase.get(context).cardDao().updateCardAssets(cardId, file.relativeTo(context.filesDir).path, now)
        return (file.length() / 1024).toInt()
    }

    private fun sha256Of(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    /** 安全取字符串字段：缺失或 JSON null 返回 null */
    private fun JsonElement.str(key: String): String? =
        (this as? JsonObject)?.let { obj ->
            (obj[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content
        }

    /** 安全取布尔字段 */
    private fun JsonElement.bool(key: String, default: Boolean): Boolean =
        when (val v = str(key)?.lowercase()) {
            "true" -> true
            "false" -> false
            null -> default
            else -> default
        }

    /** 安全取整字段 */
    private fun JsonElement.intOf(key: String): Int? = str(key)?.toIntOrNull()

    private fun JsonArray.primitiveContents(): List<String> =
        mapNotNull { (it as? JsonPrimitive)?.takeIf { p -> p !is JsonNull }?.content }
}
