package com.modudoc.core.util

/** HTML 생성 유틸 */
object Html {
    fun esc(s: String): String {
        val sb = StringBuilder(s.length + 16)
        for (c in s) when (c) {
            '<' -> sb.append("&lt;")
            '>' -> sb.append("&gt;")
            '&' -> sb.append("&amp;")
            '"' -> sb.append("&quot;")
            '\'' -> sb.append("&#39;")
            else -> sb.append(c)
        }
        return sb.toString()
    }

    /** 문서형 기본 CSS: 화면(어두운 배경 위 흰 종이)과 인쇄(PDF) 모두 고려 */
    fun baseCss(pageCss: String = "@page { size: A4; margin: 18mm 16mm; }"): String = """
        $pageCss
        html { -webkit-text-size-adjust: 100%; }
        body { margin: 0; padding: 12px; background: #e9eaee; font-family: 'Noto Sans CJK KR', 'Noto Sans KR', sans-serif;
               color: #111; line-height: 1.55; word-break: keep-all; overflow-wrap: anywhere; }
        .page { background: #fff; max-width: 820px; margin: 0 auto 16px; padding: 28px 30px; box-shadow: 0 1px 4px rgba(0,0,0,.18); box-sizing: border-box; }
        p { margin: 0 0 .35em; min-height: 1em; white-space: pre-wrap; }
        table { border-collapse: collapse; margin: 6px 0; max-width: 100%; }
        td, th { border: 1px solid #888; padding: 3px 5px; vertical-align: top; }
        td p { margin: 0; }
        img { max-width: 100%; height: auto; }
        .pb { page-break-after: always; break-after: page; height: 0; }
        .notice { background:#fff7d6; color:#5a4800; border:1px solid #e6cf73; padding:8px 10px; border-radius:6px; font-size: 13px; max-width: 820px; margin: 0 auto 10px; box-sizing: border-box; }
        mark.hl { background: #ffe066; }
        @media print {
          body { background: #fff; padding: 0; }
          .page { box-shadow: none; margin: 0; padding: 0; max-width: none; }
          .notice, .noprint { display: none !important; }
        }
    """.trimIndent()

    fun document(title: String, body: String, css: String = baseCss(), script: String = ""): String = buildString {
        append("<!DOCTYPE html><html lang=\"ko\"><head><meta charset=\"utf-8\">")
        append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, minimum-scale=0.25, maximum-scale=8\">")
        append("<title>").append(esc(title)).append("</title><style>").append(css).append("</style></head><body>")
        append(body)
        if (script.isNotEmpty()) append("<script>").append(script).append("</script>")
        append("</body></html>")
    }

    /** HTML -> 평문 (TTS, 검색, OCR 저장 등에 사용) */
    fun toPlainText(html: String): String {
        val noScript = html.replace(Regex("(?is)<(script|style|title)[^>]*>.*?</\\1>"), "")
        val withBreaks = noScript
            .replace(Regex("(?i)<br\\s*/?>"), "\n")
            .replace(Regex("(?i)</(p|div|tr|h[1-6]|li)>"), "\n")
            .replace(Regex("(?i)</t[dh]>"), "\t")
        return withBreaks.replace(Regex("<[^>]+>"), "")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
            .replace("&nbsp;", " ").replace("&amp;", "&")
            .lines().joinToString("\n") { it.trimEnd() }
            .replace(Regex("\n{3,}"), "\n\n").trim()
    }
}

/** 변환 중 추출되는 이미지를 저장하는 대상. 반환값은 HTML 에서 쓸 상대 URL */
fun interface ImageSink {
    fun save(suggestedName: String, bytes: ByteArray): String?
}

/** 변환 결과 */
data class HtmlResult(
    val html: String,
    val title: String,
    /** 레이아웃이 완벽히 재현되지 않는 요소가 있을 때 사용자에게 보여줄 안내 */
    val warnings: List<String> = emptyList(),
    /** PDF 로 인쇄할 때 쓸 용지 크기(mm, 가로x세로). null 이면 A4 세로 */
    val pageSizeMm: Pair<Double, Double>? = null,
)

/** 진행률 콜백 (0.0 ~ 1.0) */
fun interface Progress {
    fun update(fraction: Float)
    companion object { val NONE = Progress { } }
}

object Units {
    /** EMU(English Metric Unit) -> CSS px(96dpi) */
    fun emuToPx(emu: Long): Double = emu / 9525.0
    /** twip(1/20pt) -> px */
    fun twipToPx(twip: Int): Double = twip / 15.0
    /** HWPUNIT(1/7200 inch) -> px */
    fun hwpToPx(hu: Long): Double = hu / 75.0
}
