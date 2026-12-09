package com.modudoc.core.txt

import com.modudoc.core.util.Html
import com.modudoc.core.util.HtmlResult
import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** 텍스트 파일 읽기: BOM / UTF-8 검사 후 실패하면 한국어 레거시 인코딩(CP949/EUC-KR)으로 읽는다 */
object TextReader {
    data class Decoded(val text: String, val charset: Charset, val hasBom: Boolean)

    private val koreanCharset: Charset by lazy {
        listOf("x-windows-949", "windows-949", "MS949", "EUC-KR").firstNotNullOfOrNull { runCatching { Charset.forName(it) }.getOrNull() }
            ?: Charsets.ISO_8859_1
    }

    fun decode(bytes: ByteArray): Decoded {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte())
            return Decoded(String(bytes, 3, bytes.size - 3, Charsets.UTF_8), Charsets.UTF_8, true)
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte())
            return Decoded(String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE), Charsets.UTF_16LE, true)
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())
            return Decoded(String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE), Charsets.UTF_16BE, true)
        val utf8 = runCatching {
            Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes)).toString()
        }.getOrNull()
        if (utf8 != null) return Decoded(utf8, Charsets.UTF_8, false)
        return Decoded(String(bytes, koreanCharset), koreanCharset, false)
    }

    fun read(file: File): Decoded = decode(file.readBytes())

    fun encode(text: String, like: Decoded?): ByteArray {
        val cs = like?.charset ?: Charsets.UTF_8
        val body = text.toByteArray(cs)
        return if (like?.hasBom == true && cs == Charsets.UTF_8) byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + body else body
    }

    fun toHtml(file: File, title: String, maxChars: Int = 3_000_000): HtmlResult {
        val d = read(file)
        val truncated = d.text.length > maxChars
        val text = if (truncated) d.text.substring(0, maxChars) else d.text
        val body = "<div class=\"page\"><pre style=\"white-space:pre-wrap;font-family:inherit;margin:0\">${Html.esc(text)}</pre></div>"
        val warnings = if (truncated) listOf("파일이 너무 커서 앞부분(${maxChars / 10000}만 자)만 표시합니다.") else emptyList()
        return HtmlResult(Html.document(title, body), title, warnings)
    }
}
