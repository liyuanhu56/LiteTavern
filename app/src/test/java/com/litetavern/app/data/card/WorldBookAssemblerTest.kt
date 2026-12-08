package com.litetavern.app.data.card

import com.litetavern.app.data.db.entity.CardEntryEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 绿灯沉底组装规则的行为契约 */
class WorldBookAssemblerTest {

    private fun entry(
        id: Long,
        content: String,
        keys: String = "",
        constant: Boolean = false,
        position: Int = 0,
        order: Int = 100,
        depth: Int = 4,
        enabled: Boolean = true,
    ) = CardEntryEntity(
        id = id,
        cardId = 1,
        comment = "条目$id",
        content = content,
        keys = keys,
        constant = constant,
        enabled = enabled,
        position = position,
        depth = depth,
        sortKey = order,
    )

    @Test
    fun constantEntriesFormStablePrefix() {
        val result = WorldBookAssembler.assemble(
            listOf(entry(1, "常驻A", constant = true, order = 2), entry(2, "常驻B", constant = true, order = 1)),
            scanText = "任意文本",
        )

        assertEquals("常驻B\n\n常驻A", result.prefixText)
        assertEquals("", result.tailText)
    }

    @Test
    fun keywordEntriesSinkToTail() {
        val result = WorldBookAssembler.assemble(
            listOf(
                entry(1, "常驻", constant = true),
                entry(2, "刻晴档案", keys = "刻晴"),
                entry(3, "雷神档案", keys = "雷电将军"),
            ),
            scanText = "今晚刻晴来了",
        )

        assertEquals("常驻", result.prefixText)
        assertTrue(result.tailText.contains("刻晴档案"))
        assertFalse(result.tailText.contains("雷神档案"))
        assertEquals(1, result.activatedCount)
    }

    @Test
    fun sunkTailOrdersByPositionThenDepth() {
        val result = WorldBookAssembler.assemble(
            listOf(
                entry(1, "甲", keys = "触发", position = 0, order = 5),
                entry(2, "乙", keys = "触发", position = 4, depth = 2, order = 10),
                entry(3, "丙", keys = "触发", position = 4, depth = 8, order = 7),
            ),
            scanText = "触发",
        )

        // 沉底键：甲(1e8+5) < 丙(3e8+(992)*1e5+7) < 乙(3e8+(998)*1e5+10)
        val tail = result.tailText
        assertTrue(tail.indexOf("甲") < tail.indexOf("丙"))
        assertTrue(tail.indexOf("丙") < tail.indexOf("乙"))
    }

    @Test
    fun recursionChainsViaEntryContent() {
        val result = WorldBookAssembler.assemble(
            listOf(
                entry(1, "钥匙A", keys = "开门"),
                entry(2, "钥匙B档案", keys = "钥匙A"),
                entry(3, "无关档案", keys = "永远不出现"),
            ),
            scanText = "我去开门",
        )

        assertTrue(result.tailText.contains("钥匙A"))
        assertTrue(result.tailText.contains("钥匙B档案"))
        assertFalse(result.tailText.contains("无关档案"))
        assertEquals(2, result.activatedCount)
    }

    @Test
    fun disabledEntriesNeverActivate() {
        val result = WorldBookAssembler.assemble(
            listOf(entry(1, "常驻", constant = true), entry(2, "停用档案", keys = "刻晴", enabled = false)),
            scanText = "刻晴",
        )

        assertFalse(result.tailText.contains("停用档案"))
        assertTrue(result.prefixText.contains("常驻"))
    }

    @Test
    fun keysMatchingIsCaseInsensitive() {
        val result = WorldBookAssembler.assemble(
            listOf(entry(1, "档案", keys = "ZhongLi")),
            scanText = "zhongli 来了",
        )

        assertTrue(result.tailText.contains("档案"))
    }
}
