package com.litetavern.app.data.card

import com.litetavern.app.data.db.entity.CardEntryEntity

/**
 * 世界书提示词组装器（绿灯沉底规则，机制源自社区脚本收编，见设计文档 5.8）。
 *
 * - 蓝灯（constant）条目构成固定前缀段，字节稳定吃满前缀缓存；
 * - 绿灯（关键词触发）条目按关键词命中激活，支持递归连锁（步数与体量双保险丝）；
 * - 激活的绿灯条目全部沉到提示词尾部（沉底），沉底块内按
 *   原位置梯队 > 深度倒序 > 原 order 排序，与 ST 沉底脚本行为一致。
 */
object WorldBookAssembler {

    /** 递归连锁最多轮数 */
    private const val MAX_RECURSION_ROUNDS = 5

    /** 递归连锁字符体量保险丝 */
    private const val MAX_RECURSION_CHARS = 8192

    /** 组装结果：前缀段与沉底段均为原始条目文本 */
    data class Result(
        val prefixText: String,
        val tailText: String,
        val activatedCount: Int,
    )

    /** 组装：[entries] 为整卡条目，[scanText] 为用于关键词匹配的最近上下文，[greenGlobalOn] 为关键词通道总开关 */
    fun assemble(entries: List<CardEntryEntity>, scanText: String, greenGlobalOn: Boolean = true): Result {
        // 1) 「开」模式条目无条件进前缀（蓝灯默认即开）
        val prefix = entries
            .filter { it.content.isNotBlank() && modeOf(it) == Mode.ALWAYS }
            .sortedBy { it.sortKey }
        // 2) 「关键词」模式条目按命中激活 + 递归连锁（受总开关约束）
        val greens = if (greenGlobalOn) {
            entries.filter { it.content.isNotBlank() && modeOf(it) == Mode.KEYWORD }
        } else {
            emptyList()
        }
        val activated = LinkedHashMap<Long, CardEntryEntity>()
        var pool = scanText
        var addedChars = 0
        var pending = greens
        var round = 0
        while (round < MAX_RECURSION_ROUNDS) {
            val hit = pending.filter { entry -> matchesKeys(entry.keys, pool) }
            if (hit.isEmpty()) break
            for (entry in hit) {
                activated[entry.id] = entry
                pool = pool + "\n" + entry.content
                addedChars += entry.content.length
            }
            pending = pending.filter { it.id !in activated.keys }
            round += 1
            if (addedChars >= MAX_RECURSION_CHARS) break
        }
        // 3) 沉底块按沉底键排序，拼为尾段
        val tail = activated.values.sortedBy { entry -> sinkKey(entry.position, entry.sortKey, entry.depth) }
        return Result(
            prefixText = prefix.joinToString("\n\n") { it.content },
            tailText = tail.joinToString("\n\n") { it.content },
            activatedCount = activated.size,
        )
    }

    /** 条目生效模式 */
    private enum class Mode { ALWAYS, KEYWORD, OFF }

    /**
     * 解析生效模式：显式三态优先；0=自动按灯色推导（蓝灯常驻=开，绿灯=关键词）。
     * 兼容旧数据：enabled=false 且未显式设置时视为关。
     */
    private fun modeOf(entry: CardEntryEntity): Mode = when (entry.overrideState) {
        1 -> Mode.ALWAYS
        2 -> Mode.KEYWORD
        3 -> Mode.OFF
        else -> when {
            !entry.enabled -> Mode.OFF
            entry.constant -> Mode.ALWAYS
            else -> Mode.KEYWORD
        }
    }

    /** 关键词命中：任一关键词（换行分隔）大小写不敏感包含于扫描文本 */
    internal fun matchesKeys(keys: String, pool: String): Boolean {
        val lowerPool = pool.lowercase()
        return keys.split("\n").any { key ->
            val trimmed = key.trim()
            trimmed.isNotEmpty() && lowerPool.contains(trimmed.lowercase())
        }
    }

    /**
     * 沉底排序键：数值越小越靠前。
     * 角色定义前梯队 > 角色定义后梯队 > atDepth 梯队（深度大靠前）；同梯队内原 order 升序。
     */
    internal fun sinkKey(position: Int, order: Int, depth: Int): Long {
        val clampedOrder = order.coerceIn(0, 99999).toLong()
        return when (position) {
            0, 5 -> 100_000_000L + clampedOrder
            1, 6, 2, 3 -> 200_000_000L + clampedOrder
            else -> 300_000_000L + (1000 - depth.coerceIn(0, 1000)) * 100_000L + clampedOrder
        }
    }
}
