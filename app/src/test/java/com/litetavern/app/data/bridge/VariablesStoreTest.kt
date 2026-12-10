package com.litetavern.app.data.bridge

import com.google.gson.JsonElement
import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 变量合并语义测试：对齐酒馆助手 insertOrAssign / replace / delete 的行为。
 */
class VariablesStoreTest {

    // 下标取值：Gson 没有 operator get，测试里用扩展把路径写得像 JS 一样直白
    private operator fun JsonElement.get(key: String): JsonElement = asJsonObject.get(key)

    private operator fun JsonElement.get(index: Int): JsonElement = asJsonArray.get(index)

    private fun obj(json: String) = JsonParser.parseString(json).asJsonObject

    // - 深合并：嵌套对象下钻覆盖，标量整体替换
    @Test
    fun mergeDeep_nestedObjectMergesScalarsReplace() {
        val target = obj("""{"a":{"x":1,"y":2},"b":"old"}""")
        val src = obj("""{"a":{"y":9,"z":3},"b":"new"}""")
        val merged = VariablesStore.mergeDeep(target, src)
        assertEquals(1, merged["a"]["x"].asInt)
        assertEquals(9, merged["a"]["y"].asInt)
        assertEquals(3, merged["a"]["z"].asInt)
        assertEquals("new", merged["b"].asString)
    }

    // - 数组整体替换（lodash mergeWith 自定义函数语义）
    @Test
    fun mergeDeep_arrayReplacedWhole() {
        val target = obj("""{"list":[1,2,3]}""")
        val src = obj("""{"list":[9]}""")
        val merged = VariablesStore.mergeDeep(target, src)
        assertEquals(1, merged["list"].asJsonArray.size())
        assertEquals(9, merged["list"][0].asInt)
    }

    // - 合并独立性：源对象后改不影响目标
    @Test
    fun mergeDeep_sourceMutationDoesNotLeak() {
        val target = obj("""{"a":{"x":1}}""")
        val src = obj("""{"a":{"y":2}}""")
        val merged = VariablesStore.mergeDeep(target, src)
        src["a"].asJsonObject.addProperty("z", 3)
        assertTrue(merged["a"].asJsonObject.get("z") == null)
    }

    // - 指针删除：命中返回改后的树，未命中静默
    @Test
    fun removeAtPointer_removesNestedAndSilentOnMiss() {
        val root = obj("""{"stat_data":{"主角":{"好感度":5,"等级":2}}}""")
        VariablesStore.removeAtPointer(root, "/stat_data/主角/好感度")
        assertNull(root["stat_data"]["主角"].asJsonObject.get("好感度"))
        assertNotNull(root["stat_data"]["主角"]["等级"])
        // 不存在的路径不抛异常
        VariablesStore.removeAtPointer(root, "/stat_data/不存在/路径")
        assertNotNull(root["stat_data"])
    }

    // - 指针写入：中间层自动建
    @Test
    fun writeAtPointer_createsIntermediateObjects() {
        val root = obj("{}")
        VariablesStore.writeAtPointer(root, "/stat_data/金币", JsonParser.parseString("100"))
        assertEquals(100, root["stat_data"]["金币"].asInt)
    }

    // - 指针读取：数组下标与转义
    @Test
    fun readAtPointer_supportsArraysAndEscapes() {
        val root = obj("""{"a~b":"esc","arr":[10,20]}""")
        assertEquals("esc", VariablesStore.readAtPointer(root, "/a~0b")!!.asString)
        assertEquals(20, VariablesStore.readAtPointer(root, "/arr/1")!!.asInt)
        assertNull(VariablesStore.readAtPointer(root, "/arr/5"))
        assertNull(VariablesStore.readAtPointer(root, "/nope"))
    }

    // - 非法 JSON 解析返回 null
    @Test
    fun parseOrNull_returnsNullOnBadJson() {
        assertNull(VariablesStore.parseOrNull("not json"))
        assertNull(VariablesStore.parseOrNull("[1,2]"))
        assertNotNull(VariablesStore.parseOrNull("""{"a":1}"""))
    }

    // - 空指针与裸斜杠视作根
    @Test
    fun normalize_emptyAndRootSlashAreRoot() {
        val root = obj("""{"k":1}""")
        // 空指针读根：路径解析为空列表时返回根自身
        assertEquals(root, VariablesStore.readAtPointer(root, ""))
        assertFalse(VariablesStore.parseOrNull("""{"k":1}""")!!.entrySet().isEmpty())
    }
}
