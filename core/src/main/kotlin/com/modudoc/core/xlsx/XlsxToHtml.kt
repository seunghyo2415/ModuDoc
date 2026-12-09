package com.modudoc.core.xlsx

import com.modudoc.core.util.Html
import com.modudoc.core.util.HtmlResult
import com.modudoc.core.util.Progress
import java.io.File

/**
 * XLSX -> HTML. 화면에서는 시트 탭으로 전환, 인쇄(PDF)할 때는 모든 시트를 차례로 출력한다.
 * 매우 큰 시트는 [maxRowsPerSheet] 행까지만 표시한다(앱 멈춤 방지).
 */
class XlsxToHtml(private val maxRowsPerSheet: Int = 5000, private val maxCols: Int = 200) {

    fun convert(file: File, title: String, progress: Progress = Progress.NONE): HtmlResult =
        XlsxWorkbook(file).use { wb -> convert(wb, title, progress) }

    fun convert(wb: XlsxWorkbook, title: String, progress: Progress = Progress.NONE): HtmlResult {
        val warnings = ArrayList<String>()
        val body = StringBuilder()
        if (wb.sheets.size > 1) {
            body.append("<div class=\"tabs noprint\">")
            wb.sheets.forEachIndexed { i, s ->
                body.append("<button onclick=\"showSheet($i)\" id=\"tab$i\"").append(if (i == 0) " class=\"on\"" else "").append('>')
                    .append(Html.esc(s.name)).append("</button>")
            }
            body.append("</div>")
        }
        wb.sheets.indices.forEach { i ->
            val sheet = wb.readSheet(i, maxRowsPerSheet)
            if (sheet.maxRow + 1 >= maxRowsPerSheet) warnings.add("'${sheet.name}' 시트가 커서 처음 $maxRowsPerSheet 행만 표시합니다.")
            body.append("<section class=\"sheet\" id=\"sheet$i\"").append(if (i == 0) "" else " style=\"display:none\"").append('>')
            body.append("<h3 class=\"sname\">").append(Html.esc(sheet.name)).append("</h3>")
            renderSheet(sheet, body)
            body.append("</section>")
            progress.update((i + 1f) / wb.sheets.size)
        }
        val css = Html.baseCss("@page { size: A4 landscape; margin: 10mm; }") + """
            .tabs { position: sticky; top: 0; left: 0; max-width: 100vw; box-sizing: border-box; background: #e9eaee; padding: 4px 0 8px; z-index: 5; white-space: nowrap; overflow-x: auto; }
            .tabs button { border: 1px solid #aaa; background: #fff; border-radius: 6px; padding: 6px 12px; margin-right: 4px; font-size: 14px; }
            .tabs button.on { background: #1a73e8; color: #fff; border-color: #1a73e8; }
            .sheet { background: #fff; display: inline-block; min-width: 100%; }
            .sheet table { font-size: 13px; margin: 0; }
            .sheet td { border: 1px solid #d0d0d0; white-space: pre-wrap; min-width: 40px; }
            .sheet td.n { text-align: right; }
            .sheet th { background: #f1f3f4; border: 1px solid #c0c0c0; color: #555; font-weight: normal; font-size: 12px; padding: 2px 4px; }
            .sname { margin: 4px 0; font-size: 15px; }
            @media screen { .sname { display: none; } }
            @media print { .sheet { display: block !important; page-break-after: always; } .sheet th { display: none; } }
        """.trimIndent()
        val script = """
            function showSheet(i){ document.querySelectorAll('.sheet').forEach(function(s,k){ s.style.display = k==i ? '' : 'none'; });
              document.querySelectorAll('.tabs button').forEach(function(b,k){ b.className = k==i ? 'on' : ''; }); }
        """.trimIndent()
        return HtmlResult(Html.document(title, body.toString(), css, script), title, warnings, 297.0 to 210.0)
    }

    private fun renderSheet(s: XSheet, sb: StringBuilder) {
        if (s.maxRow < 0) { sb.append("<p style=\"padding:12px;color:#777\">(빈 시트)</p>"); return }
        val lastCol = minOf(s.maxCol, maxCols - 1)
        val covered = HashSet<Long>()
        val mergeStart = HashMap<Long, XMerge>()
        for (m in s.merges) {
            mergeStart[key(m.r1, m.c1)] = m
            for (r in m.r1..m.r2) for (c in m.c1..m.c2) if (r != m.r1 || c != m.c1) covered.add(key(r, c))
        }
        sb.append("<table><tr><th></th>")
        for (c in 0..lastCol) {
            val w = s.colWidthsPx[c]
            sb.append("<th").append(if (w != null) " style=\"min-width:${w}px\"" else "").append('>').append(XlsxWorkbook.colName(c)).append("</th>")
        }
        sb.append("</tr>")
        for (r in 0..s.maxRow) {
            sb.append("<tr><th>").append(r + 1).append("</th>")
            for (c in 0..lastCol) {
                if (key(r, c) in covered) continue
                val cell = s.cell(r, c)
                sb.append("<td")
                mergeStart[key(r, c)]?.let { m ->
                    if (m.c2 > m.c1) sb.append(" colspan=\"").append(minOf(m.c2, lastCol) - m.c1 + 1).append('"')
                    if (m.r2 > m.r1) sb.append(" rowspan=\"").append(m.r2 - m.r1 + 1).append('"')
                }
                if (cell != null) {
                    if (cell.numeric) sb.append(" class=\"n\"")
                    val css = StringBuilder()
                    if (cell.bold) css.append("font-weight:bold;")
                    if (cell.italic) css.append("font-style:italic;")
                    cell.fill?.let { css.append("background:$it;") }
                    if (css.isNotEmpty()) sb.append(" style=\"").append(css).append('"')
                    cell.formula?.let { sb.append(" title=\"=").append(Html.esc(it)).append('"') }
                    sb.append('>').append(Html.esc(cell.display))
                } else sb.append('>')
                sb.append("</td>")
            }
            sb.append("</tr>")
        }
        sb.append("</table>")
    }

    private fun key(r: Int, c: Int) = r.toLong() * 100_000 + c
}
