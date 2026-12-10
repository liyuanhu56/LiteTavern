package com.litetavern.app.data.bridge

import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser

/**
 * 会话变量合并语义（酒馆助手 insertOrAssign / replace / delete 兼容）。
 *
 * 纯函数集合，不触 Android，JVM 可测：
 * - [mergeDeep]：insertOrAssignVariables 的递归合并（对象键覆盖、标量整体替换）；
 * - [removeAtPointer]：deleteVariable 按 JSON Pointer 路径摘除节点；
 * - [writeAtPointer]：把根级对象按路径写入（replaceVariables 落库前的展开）。
 */
object VariablesStore {

    /** 根指针：整棵变量树存为 chat_variables 的一行 */
    const val ROOT_PATH: String = "/"

    /** 递归合并：src 覆盖 target，同为对象时下钻，其余类型 src 整体胜出 */
    fun mergeDeep(target: JsonObject, src: JsonObject): JsonObject {
        for ((key, value) in src.entrySet()) {
            val existing = target.get(key)
            if (existing is JsonObject && value is JsonObject) {
                mergeDeep(existing, value)
            } else {
                target.add(key, deepCopy(value))
            }
        }
        return target
    }

    /** Gson 自带 deepCopy 保持对象独立性 */
    private fun deepCopy(value: JsonElement): JsonElement = value.deepCopy()

    /** 按 JSON Pointer（如 /stat_data/主角/好感度）删除节点，路径不存在静默返回 */
    fun removeAtPointer(root: JsonObject, pointer: String): JsonObject {
        val parts = normalize(pointer)
        if (parts.isEmpty()) return root
        var node: JsonElement = root
        for (i in 0 until parts.size - 1) {
            node = (node as? JsonObject)?.get(parts[i]) ?: return root
        }
        (node as? JsonObject)?.remove(parts.last())
        return root
    }

    /** 按指针写入值；中间层缺失自动建对象，数组下标写入按语义替换现有元素 */
    fun writeAtPointer(root: JsonObject, pointer: String, value: JsonElement): JsonObject {
        val parts = normalize(pointer)
        if (parts.isEmpty()) return root
        var node: JsonElement = root
        for (i in 0 until parts.size - 1) {
            val next = (node as? JsonObject)?.get(parts[i])
            if (next == null || next !is JsonObject) {
                val created = JsonObject()
                (node as JsonObject).add(parts[i], created)
                node = created
            } else {
                node = next
            }
        }
        (node as? JsonObject)?.add(parts.last(), deepCopy(value))
        return root
    }

    /** 按 JSON Pointer 取节点，找不到返回 null */
    fun readAtPointer(root: JsonElement, pointer: String): JsonElement? {
        var node: JsonElement = root
        for (part in normalize(pointer)) {
            node = when (node) {
                is JsonObject -> node.get(part) ?: return null
                is JsonArray -> part.toIntOrNull()?.takeIf { it in 0 until node.size() }?.let { node.get(it) } ?: return null
                else -> return null
            }
        }
        return node
    }

    /** 指针规范化：空串与裸 "/" 都视作根；段内 ~0/~1 转义还原（RFC 6901：先 ~1 后 ~0） */
    private fun normalize(pointer: String): List<String> {
        if (pointer.isBlank() || pointer == "/") return emptyList()
        return pointer.trim().trim('/').split("/").map { part ->
            if (part.contains('~')) part.replace("~1", "/").replace("~0", "~") else part
        }
    }

    /** 安全解析：非法 JSON 返回 null 而非抛异常（脚本输入不可信） */
    fun parseOrNull(json: String): JsonObject? = runCatching {
        JsonParser.parseString(json).takeIf { it.isJsonObject } as? JsonObject
    }.getOrNull()
}
