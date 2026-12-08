package com.litetavern.app.data.card

import java.io.EOFException
import java.io.InputStream
import java.util.Base64

/**
 * 从角色卡 PNG 的 tEXt 块流式提取内嵌卡 JSON。
 *
 * - 按块长度跳读，不整图解码位图，14MB 大卡也只加载文本载荷；
 * - 同时存在 chara（v2）与 ccv3（v3）时取 ccv3（v3 是超集）；
 * - Base64 用 MIME 解码器，容忍换行等空白。
 */
object PngCharaExtractor {

    private val PNG_SIGNATURE = byteArrayOf(
        0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
    )

    /** 提取内嵌 JSON；找不到卡数据返回 null */
    fun extract(input: InputStream): String? {
        val signature = readFully(input, PNG_SIGNATURE.size)
        if (!signature.contentEquals(PNG_SIGNATURE)) return null
        var chara: String? = null
        var ccv3: String? = null
        while (true) {
            val header = readFully(input, 8)
            val length = ((header[0].toInt() and 0xFF) shl 24) or
                ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)
            val type = String(header, 4, 4, Charsets.US_ASCII)
            if (type == "IEND") break
            if (type == "tEXt" && length > 0) {
                val payload = readFully(input, length)
                val nullIndex = payload.indexOf(0)
                if (nullIndex > 0) {
                    val keyword = String(payload, 0, nullIndex, Charsets.ISO_8859_1)
                    val text = String(payload, nullIndex + 1, payload.size - nullIndex - 1, Charsets.ISO_8859_1)
                    when (keyword) {
                        "chara" -> if (chara == null) chara = text
                        "ccv3" -> if (ccv3 == null) ccv3 = text
                    }
                }
                skipFully(input, 4)
            } else {
                // 数据 + CRC，整段跳过
                skipFully(input, length.toLong() + 4)
            }
        }
        val chosen = ccv3 ?: chara ?: return null
        return String(Base64.getMimeDecoder().decode(chosen), Charsets.UTF_8)
    }

    /** 精确读满 size 字节 */
    private fun readFully(input: InputStream, size: Int): ByteArray {
        val buf = ByteArray(size)
        var offset = 0
        while (offset < size) {
            val n = input.read(buf, offset, size - offset)
            if (n < 0) throw EOFException("PNG 数据提前结束")
            offset += n
        }
        return buf
    }

    /** 精确跳过 size 字节 */
    private fun skipFully(input: InputStream, size: Long) {
        var remain = size
        val buf = ByteArray(64 * 1024)
        while (remain > 0) {
            val step = minOf(remain, buf.size.toLong()).toInt()
            val n = input.read(buf, 0, step)
            if (n < 0) throw EOFException("PNG 数据提前结束")
            remain -= n
        }
    }
}
