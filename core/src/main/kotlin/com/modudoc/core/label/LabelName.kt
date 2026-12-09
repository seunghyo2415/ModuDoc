package com.modudoc.core.label

import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 각인 사진 정리: 인식한 각인 문자 → 파일 이름 만들기.
 * 기본 형식 "{문자} [{날짜}]" → 예) "KMH8KRM362B86263 [26.12.01].jpg"
 */
object LabelName {
    const val CODE = "{문자}"
    const val DATE = "{날짜}"
    const val DEFAULT_TEMPLATE = "$CODE [$DATE]"

    /** 날짜 표시 방식 (화면 선택지) */
    val DATE_PATTERNS = listOf("yy.MM.dd", "yyyy.MM.dd", "yyMMdd", "yyyyMMdd", "yy-MM-dd", "yyyy-MM-dd")
    const val DEFAULT_DATE_PATTERN = "yy.MM.dd"

    /** 인식 결과 정리: 대문자로, 공백 제거. [onlyAlnum] 이면 영문·숫자·하이픈만 남김 */
    fun clean(raw: String, onlyAlnum: Boolean = true): String {
        val up = raw.uppercase().replace(Regex("\\s+"), "")
        return if (onlyAlnum) up.filter { keep(it, true) } else up
    }

    fun keep(c: Char, onlyAlnum: Boolean): Boolean =
        !c.isWhitespace() && (!onlyAlnum || c in 'A'..'Z' || c in '0'..'9' || c == '-')

    /** 파일 이름에 쓸 수 없는 문자 치환 */
    fun safe(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]"), "_").trim().trimEnd('.', ' ')

    fun dateText(date: LocalDate, pattern: String = DEFAULT_DATE_PATTERN): String =
        date.format(DateTimeFormatter.ofPattern(runCatching { DateTimeFormatter.ofPattern(pattern); pattern }.getOrDefault(DEFAULT_DATE_PATTERN)))

    /** 확장자를 뺀 이름 */
    fun baseName(code: String, date: LocalDate, template: String = DEFAULT_TEMPLATE, datePattern: String = DEFAULT_DATE_PATTERN): String {
        val t = template.ifBlank { DEFAULT_TEMPLATE }.let { if (CODE in it) it else "$CODE $it" }
        return safe(t.replace(CODE, code.trim()).replace(DATE, dateText(date, datePattern)))
    }

    fun fileName(code: String, date: LocalDate, ext: String = "jpg", template: String = DEFAULT_TEMPLATE, datePattern: String = DEFAULT_DATE_PATTERN): String =
        "${baseName(code, date, template, datePattern)}.$ext"

    private val LABEL_WORD = Regex("^(S/?N|P/?N|M/?N|NO|SERIAL|SERIALNO|LOT|LOTNO|MODEL|CODE|ID|PART|PARTNO|BARCODE)[.:#]*$", RegexOption.IGNORE_CASE)

    private fun isLabel(token: String): Boolean {
        val t = token.trim()
        return t.isEmpty() || t.any { it in '\uAC00'..'\uD7A3' || it in '\u3131'..'\u318E' } || t.endsWith(':') ||
            LABEL_WORD.matches(t) || t.none { it.isLetterOrDigit() }
    }

    /**
     * 모니터 화면처럼 "S/N: KMH8…", "제조번호 KMH8…" 처럼 항목 이름이 같은 줄에 있을 때 코드 부분만 고른다.
     * @return (단어 번호, 그 단어에서 시작할 글자 위치) 목록. 고를 게 없으면 전체.
     */
    fun codeTokens(tokens: List<String>): List<Pair<Int, Int>> {
        val all = tokens.indices.map { it to 0 }
        if (tokens.isEmpty()) return all
        var start = 0
        // 앞쪽 항목 이름 건너뛰기
        while (start < tokens.size - 1 && isLabel(tokens[start])) start++
        var end = tokens.size - 1
        while (end > start && isLabel(tokens[end])) end--
        val out = ArrayList<Pair<Int, Int>>()
        for (i in start..end) {
            val t = tokens[i]
            // "S/N:KMH8…" 처럼 붙어 있으면 마지막 ':' 뒤부터
            val colon = t.lastIndexOf(':')
            val off = if (i == start && colon in 0 until t.length - 1) colon + 1 else 0
            out += i to off
        }
        return if (out.isEmpty() || (out.size == 1 && isLabel(tokens[out[0].first].substring(out[0].second)))) all else out
    }

    /** [codeTokens] 로 고른 부분만 이은 문자열 */
    fun codePart(line: String): String {
        val tokens = line.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        return codeTokens(tokens).joinToString(" ") { (i, off) -> tokens[i].substring(off) }
    }

    /**
     * 각인 코드다운 정도 점수 (후보 줄 추천용). 자릿수는 제품마다 다를 수 있으므로 넓게 본다:
     * 영문과 숫자가 섞여 있고 길이가 8자 이상, 공백·기호·한글이 적을수록 높은 점수.
     */
    fun score(text: String): Int {
        val c = clean(text)
        if (c.isEmpty()) return 0
        var s = 0
        s += when {
            c.length >= 8 -> 8 + minOf(c.length - 8, 8) / 2
            c.length >= 5 -> 3
            else -> 0
        }
        if (c.any { it.isDigit() } && c.any { it.isLetter() }) s += 6
        val spaces = text.trim().count { it.isWhitespace() }
        s -= spaces * 2
        val noise = text.count { !it.isLetterOrDigit() && !it.isWhitespace() && it != '-' }
        s -= noise * 2
        if (text.any { it in '가'..'힣' }) s -= 8 // 한글이 섞이면 각인 코드가 아닐 가능성
        return s
    }
}
