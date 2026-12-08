package com.litetavern.app.data.card

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64

/** PNG 块流式提取器的行为契约 */
class PngCharaExtractorTest {

    private fun chunk(type: String, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val len = data.size
        out.write(byteArrayOf(((len shr 24) and 0xFF).toByte(), ((len shr 16) and 0xFF).toByte(), ((len shr 8) and 0xFF).toByte(), (len and 0xFF).toByte()))
        out.write(type.toByteArray(Charsets.US_ASCII))
        out.write(data)
        out.write(byteArrayOf(0, 0, 0, 0))
        return out.toByteArray()
    }

    private fun pngOf(vararg chunks: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        for (c in chunks) out.write(c)
        return out.toByteArray()
    }

    private fun textChunk(keyword: String, base64: String): ByteArray {
        val payload = keyword.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0) + base64.toByteArray(Charsets.ISO_8859_1)
        return chunk("tEXt", payload)
    }

    @Test
    fun extractsCharaJsonFromPng() {
        val json = "{\"spec\":\"chara_card_v2\",\"data\":{\"name\":\"测试卡\"}}"
        val b64 = Base64.getEncoder().encodeToString(json.toByteArray(Charsets.UTF_8))
        val png = pngOf(chunk("IHDR", ByteArray(13)), textChunk("chara", b64), chunk("IEND", ByteArray(0)))
        val extracted = PngCharaExtractor.extract(ByteArrayInputStream(png))

        assertNotNull(extracted)
        assertTrue(extracted!!.contains("测试卡"))
    }

    @Test
    fun prefersCcv3OverChara() {
        val b64v2 = Base64.getEncoder().encodeToString("\"v2\"".toByteArray())
        val b64v3 = Base64.getEncoder().encodeToString("\"v3\"".toByteArray())
        val png = pngOf(textChunk("chara", b64v2), textChunk("ccv3", b64v3), chunk("IEND", ByteArray(0)))
        val extracted = PngCharaExtractor.extract(ByteArrayInputStream(png))

        assertTrue(extracted!!.contains("\"v3\""))
    }

    @Test
    fun returnsNullWithoutCardData() {
        val png = pngOf(chunk("IHDR", ByteArray(13)), chunk("IEND", ByteArray(0)))
        assertNull(PngCharaExtractor.extract(ByteArrayInputStream(png)))
    }

    @Test
    fun toleratesLargePayloadAndTrailingChunks() {
        // 14MB 级载荷：用重复内容放大到足以暴露跳读/读满实现的越界问题
        val big = "x".repeat(3_000_000)
        val b64 = Base64.getEncoder().encodeToString("\"big\":\"$big\"".toByteArray())
        val png = pngOf(textChunk("chara", b64), chunk("IEND", ByteArray(0)), textChunk("zz", "abc"))
        val extracted = PngCharaExtractor.extract(ByteArrayInputStream(png))

        assertTrue(extracted!!.contains("big"))
    }
}
