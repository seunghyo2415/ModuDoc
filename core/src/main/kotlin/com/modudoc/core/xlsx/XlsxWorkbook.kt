package com.modudoc.core.xlsx

import com.modudoc.core.util.Xml
import com.modudoc.core.util.ZipPackage
import com.modudoc.core.util.attr
import com.modudoc.core.util.kid
import com.modudoc.core.util.kids
import com.modudoc.core.util.local
import com.modudoc.core.util.removeSelf
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.File
import java.io.OutputStream
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** 셀 하나의 표시 정보 */
data class XCell(
    val display: String,
    val formula: String? = null,
    val bold: Boolean = false,
    val italic: Boolean = false,
    val numeric: Boolean = false,
    val fill: String? = null,
)

data class XMerge(val r1: Int, val c1: Int, val r2: Int, val c2: Int)

/** 시트 하나의 내용 (0 기반 행/열 인덱스) */
class XSheet(
    val name: String,
    val cells: Map<Int, Map<Int, XCell>>,
    val maxRow: Int,
    val maxCol: Int,
    val merges: List<XMerge>,
    val colWidthsPx: Map<Int, Int>,
) {
    fun cell(r: Int, c: Int): XCell? = cells[r]?.get(c)
}

/**
 * XLSX(SpreadsheetML) 읽기/편집 모델. 시트 XML을 DOM으로 유지하므로,
 * 수정하지 않은 서식·차트·기타 파트는 저장 시 그대로 보존된다.
 */
class XlsxWorkbook(file: File) : AutoCloseable {
    private val pkg = ZipPackage(file)
    private val workbookPart = "xl/workbook.xml"
    private val workbookDoc: Document = pkg.xml(workbookPart) ?: error("xl/workbook.xml 이 없습니다")
    private val sharedStrings = ArrayList<String>()
    private val xfs = ArrayList<Triple<Int, Int, Int>>() // numFmtId, fontId, fillId
    private val fonts = ArrayList<Pair<Boolean, Boolean>>() // bold, italic
    private val fills = ArrayList<String?>()
    private val numFmts = HashMap<Int, String>()
    private val date1904: Boolean
    private val sheetDocs = HashMap<Int, Document>()
    private val dirty = HashSet<Int>()
    private var workbookDirty = false

    data class SheetRef(val name: String, val part: String)

    val sheets: List<SheetRef>

    init {
        val rels = pkg.relationships(workbookPart)
        sheets = workbookDoc.documentElement.kid("sheets")?.kids("sheet")?.mapNotNull { s ->
            val rid = s.getAttributeNS("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id").ifEmpty { null } ?: return@mapNotNull null
            SheetRef(s.attr("name") ?: "Sheet", rels[rid] ?: return@mapNotNull null)
        } ?: emptyList()
        date1904 = workbookDoc.documentElement.kid("workbookPr")?.attr("date1904").let { it == "1" || it == "true" }
        val ssPart = rels.values.firstOrNull { it.endsWith("sharedStrings.xml") } ?: "xl/sharedStrings.xml"
        pkg.xml(ssPart)?.documentElement?.kids("si")?.forEach { si -> sharedStrings.add(siText(si)) }
        loadStyles(rels.values.firstOrNull { it.endsWith("styles.xml") } ?: "xl/styles.xml")
    }

    private fun siText(si: Element): String {
        si.kid("t")?.let { return it.textContent ?: "" }
        return si.kids("r").joinToString("") { it.kid("t")?.textContent ?: "" }
    }

    private fun loadStyles(part: String) {
        val root = pkg.xml(part)?.documentElement ?: return
        root.kid("numFmts")?.kids("numFmt")?.forEach { nf ->
            val id = nf.attr("numFmtId")?.toIntOrNull() ?: return@forEach
            numFmts[id] = nf.attr("formatCode") ?: ""
        }
        root.kid("fonts")?.kids("font")?.forEach { f ->
            fun on(n: String) = f.kid(n)?.let { (it.attr("val") ?: "1") !in setOf("0", "false") } ?: false
            fonts.add(on("b") to on("i"))
        }
        root.kid("fills")?.kids("fill")?.forEach { f ->
            val pf = f.kid("patternFill")
            val rgb = pf?.takeIf { it.attr("patternType") == "solid" }?.kid("fgColor")?.attr("rgb")
            fills.add(rgb?.takeLast(6)?.let { "#$it" })
        }
        root.kid("cellXfs")?.kids("xf")?.forEach { xf ->
            xfs.add(Triple(xf.attr("numFmtId")?.toIntOrNull() ?: 0, xf.attr("fontId")?.toIntOrNull() ?: 0, xf.attr("fillId")?.toIntOrNull() ?: 0))
        }
    }

    private fun sheetDoc(i: Int): Document = sheetDocs.getOrPut(i) {
        pkg.xml(sheets[i].part) ?: error("시트를 읽을 수 없습니다: ${sheets[i].name}")
    }

    private fun sheetData(i: Int): Element {
        val root = sheetDoc(i).documentElement
        return root.kid("sheetData") ?: root.ownerDocument.createElementNS(NS, qn(root, "sheetData")).also { root.appendChild(it) }
    }

    // ---------- 읽기 ----------
    fun readSheet(i: Int, maxRows: Int = Int.MAX_VALUE): XSheet {
        val root = sheetDoc(i).documentElement
        val cells = HashMap<Int, HashMap<Int, XCell>>()
        var maxRow = -1; var maxCol = -1
        var autoRow = 0
        for (row in sheetData(i).kids("row")) {
            val r = row.attr("r")?.toIntOrNull()?.minus(1) ?: autoRow
            autoRow = r + 1
            if (r >= maxRows) break
            var autoCol = 0
            for (c in row.kids("c")) {
                val ref = c.attr("r")?.let { parseRef(it) }
                val col = ref?.second ?: autoCol
                autoCol = col + 1
                val cell = readCell(c) ?: continue
                cells.getOrPut(r) { HashMap() }[col] = cell
                if (r > maxRow) maxRow = r
                if (col > maxCol) maxCol = col
            }
        }
        val merges = root.kid("mergeCells")?.kids("mergeCell")?.mapNotNull { m ->
            val ref = m.attr("ref") ?: return@mapNotNull null
            val parts = ref.split(':')
            val a = parts[0]
            val b = parts.getOrElse(1) { parts[0] }
            val pa = parseRef(a) ?: return@mapNotNull null
            val pb = parseRef(b) ?: return@mapNotNull null
            XMerge(pa.first, pa.second, pb.first, pb.second)
        } ?: emptyList()
        val widths = HashMap<Int, Int>()
        root.kid("cols")?.kids("col")?.forEach { col ->
            val min = col.attr("min")?.toIntOrNull() ?: return@forEach
            val max = col.attr("max")?.toIntOrNull() ?: min
            val w = col.attr("width")?.toDoubleOrNull() ?: return@forEach
            for (k in min..minOf(max, min + 200)) widths[k - 1] = (w * 7 + 5).toInt().coerceIn(20, 600)
        }
        return XSheet(sheets[i].name, cells, maxRow, maxCol, merges, widths)
    }

    private fun readCell(c: Element): XCell? {
        val t = c.attr("t")
        val v = c.kid("v")?.textContent
        val f = c.kid("f")?.textContent?.takeIf { it.isNotEmpty() }
        val style = c.attr("s")?.toIntOrNull()?.let { xfs.getOrNull(it) }
        val font = style?.let { fonts.getOrNull(it.second) }
        val fill = style?.let { fills.getOrNull(it.third) }
        val display: String
        var numeric = false
        when (t) {
            "s" -> display = v?.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: ""
            "inlineStr" -> display = c.kid("is")?.let { siText(it) } ?: ""
            "b" -> display = if (v == "1") "TRUE" else "FALSE"
            "str", "e" -> display = v ?: ""
            else -> {
                numeric = v != null
                display = if (v == null) "" else formatNumber(v, style?.first ?: 0)
            }
        }
        if (display.isEmpty() && f == null && fill == null && font?.first != true) return null
        return XCell(display, f, font?.first ?: false, font?.second ?: false, numeric, fill)
    }

    private fun isDateFormat(id: Int): Boolean {
        if (id in 14..22 || id in 45..47 || id in 27..36 || id in 50..58) return true
        val code = numFmts[id] ?: return false
        val stripped = code.replace(Regex("\"[^\"]*\"|\\[[^]]*]|\\\\."), "").lowercase(Locale.ROOT)
        return stripped.contains('y') || stripped.contains('d') || (stripped.contains('h') && stripped.contains('m'))
    }

    private fun formatNumber(v: String, numFmtId: Int): String {
        val d = v.toDoubleOrNull() ?: return v
        if (isDateFormat(numFmtId) && d > 0 && d < 2958466) {
            val base = if (date1904) LocalDateTime.of(1904, 1, 1, 0, 0) else LocalDateTime.of(1899, 12, 30, 0, 0)
            val days = d.toLong()
            val secs = Math.round((d - days) * 86400)
            val dt = base.plusDays(days).plusSeconds(secs)
            val code = (numFmts[numFmtId] ?: "").lowercase(Locale.ROOT)
            return when {
                numFmtId in 18..21 || numFmtId in 45..47 || (code.contains('h') && !code.contains('y') && !code.contains('d')) ->
                    dt.format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                numFmtId == 22 || code.contains('h') -> dt.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                else -> LocalDate.from(dt).toString()
            }
        }
        val code = numFmts[numFmtId] ?: ""
        if (numFmtId in 9..10 || code.endsWith("%")) {
            val decimals = if (numFmtId == 10) 2 else code.substringAfter('.', "").count { it == '0' }
            return String.format(Locale.US, "%.${decimals}f%%", d * 100)
        }
        val plain = BigDecimal(v).stripTrailingZeros().let {
            if (it.scale() > 10) it.setScale(10, java.math.RoundingMode.HALF_UP).stripTrailingZeros() else it
        }.toPlainString()
        if (numFmtId in 3..4 || code.contains("#,##0")) {
            val decimals = when { numFmtId == 4 -> 2; code.contains('.') -> code.substringAfter('.').takeWhile { it == '0' }.length; else -> 0 }
            return String.format(Locale.US, "%,.${decimals}f", d)
        }
        if (numFmtId == 2) return String.format(Locale.US, "%.2f", d)
        return plain
    }

    // ---------- 편집 ----------
    private fun qn(context: Element, local: String): String = context.prefix?.let { "$it:$local" } ?: local

    private fun findOrCreateRow(sd: Element, r: Int): Element {
        for (row in sd.kids("row")) {
            val rr = row.attr("r")?.toIntOrNull()?.minus(1) ?: continue
            if (rr == r) return row
            if (rr > r) {
                val nr = sd.ownerDocument.createElementNS(NS, qn(sd, "row"))
                nr.setAttribute("r", (r + 1).toString())
                sd.insertBefore(nr, row)
                return nr
            }
        }
        val nr = sd.ownerDocument.createElementNS(NS, qn(sd, "row"))
        nr.setAttribute("r", (r + 1).toString())
        sd.appendChild(nr)
        return nr
    }

    private fun findOrCreateCell(row: Element, r: Int, c: Int): Element {
        for (cell in row.kids("c")) {
            val cc = cell.attr("r")?.let { parseRef(it)?.second } ?: continue
            if (cc == c) return cell
            if (cc > c) {
                val nc = row.ownerDocument.createElementNS(NS, qn(row, "c"))
                nc.setAttribute("r", ref(r, c))
                row.insertBefore(nc, cell)
                return nc
            }
        }
        val nc = row.ownerDocument.createElementNS(NS, qn(row, "c"))
        nc.setAttribute("r", ref(r, c))
        row.appendChild(nc)
        return nc
    }

    /** 셀 값 설정. "=" 으로 시작하면 수식, 숫자면 숫자, 그 외는 문자열 */
    fun setCell(sheet: Int, r: Int, c: Int, input: String) {
        val sd = sheetData(sheet)
        val row = findOrCreateRow(sd, r)
        val cell = findOrCreateCell(row, r, c)
        cell.kids().forEach { it.removeSelf() }
        cell.removeAttribute("t")
        val doc = cell.ownerDocument
        when {
            input.isEmpty() -> {}
            input.startsWith("=") && input.length > 1 -> {
                cell.appendChild(doc.createElementNS(NS, qn(cell, "f")).also { it.textContent = input.substring(1) })
                markRecalc()
            }
            input.trim().matches(NUMBER) -> {
                cell.appendChild(doc.createElementNS(NS, qn(cell, "v")).also { it.textContent = input.trim() })
            }
            else -> {
                cell.setAttribute("t", "inlineStr")
                val isEl = doc.createElementNS(NS, qn(cell, "is"))
                val t = doc.createElementNS(NS, qn(cell, "t"))
                t.setAttributeNS("http://www.w3.org/XML/1998/namespace", "xml:space", "preserve")
                t.textContent = input
                isEl.appendChild(t); cell.appendChild(isEl)
            }
        }
        dirty.add(sheet)
    }

    /** 원본 입력값(수식이면 =수식) — 편집 대화상자 초기값 */
    fun rawInput(sheet: Int, r: Int, c: Int): String {
        val cell = readSheet(sheet, r + 1).cell(r, c) ?: return ""
        return cell.formula?.let { "=$it" } ?: cell.display
    }

    private fun markRecalc() {
        val root = workbookDoc.documentElement
        val calc = root.kid("calcPr") ?: root.ownerDocument.createElementNS(NS, qn(root, "calcPr")).also { root.appendChild(it) }
        calc.setAttribute("fullCalcOnLoad", "1")
        workbookDirty = true
    }

    fun insertRow(sheet: Int, at: Int) = shiftRows(sheet, at, +1)
    fun deleteRow(sheet: Int, at: Int) {
        sheetData(sheet).kids("row").firstOrNull { it.attr("r")?.toIntOrNull() == at + 1 }?.removeSelf()
        shiftRows(sheet, at + 1, -1)
    }

    fun insertColumn(sheet: Int, at: Int) = shiftCols(sheet, at, +1)
    fun deleteColumn(sheet: Int, at: Int) {
        for (row in sheetData(sheet).kids("row")) {
            row.kids("c").firstOrNull { it.attr("r")?.let { r -> parseRef(r)?.second } == at }?.removeSelf()
        }
        shiftCols(sheet, at + 1, -1)
    }

    private fun shiftRows(sheet: Int, from: Int, delta: Int) {
        val root = sheetDoc(sheet).documentElement
        for (row in sheetData(sheet).kids("row")) {
            val r = row.attr("r")?.toIntOrNull()?.minus(1) ?: continue
            if (r < from) continue
            row.setAttribute("r", (r + delta + 1).toString())
            for (c in row.kids("c")) {
                val p = c.attr("r")?.let { parseRef(it) } ?: continue
                c.setAttribute("r", ref(p.first + delta, p.second))
            }
        }
        adjustMerges(root) { m ->
            when {
                delta < 0 && m.r1 <= from - 1 && m.r2 >= from - 1 && m.r1 == m.r2 -> null
                m.r1 >= from -> m.copy(r1 = m.r1 + delta, r2 = m.r2 + delta)
                m.r2 >= from -> m.copy(r2 = maxOf(m.r1, m.r2 + delta))
                else -> m
            }
        }
        root.kid("dimension")?.removeSelf()
        dirty.add(sheet)
    }

    private fun shiftCols(sheet: Int, from: Int, delta: Int) {
        val root = sheetDoc(sheet).documentElement
        for (row in sheetData(sheet).kids("row")) for (c in row.kids("c")) {
            val p = c.attr("r")?.let { parseRef(it) } ?: continue
            if (p.second >= from) c.setAttribute("r", ref(p.first, p.second + delta))
        }
        adjustMerges(root) { m ->
            when {
                delta < 0 && m.c1 <= from - 1 && m.c2 >= from - 1 && m.c1 == m.c2 -> null
                m.c1 >= from -> m.copy(c1 = m.c1 + delta, c2 = m.c2 + delta)
                m.c2 >= from -> m.copy(c2 = maxOf(m.c1, m.c2 + delta))
                else -> m
            }
        }
        root.kid("dimension")?.removeSelf()
        dirty.add(sheet)
    }

    private fun adjustMerges(root: Element, f: (XMerge) -> XMerge?) {
        val mc = root.kid("mergeCells") ?: return
        for (m in mc.kids("mergeCell")) {
            val parts = (m.attr("ref") ?: continue).split(':')
            val a = parseRef(parts[0]) ?: continue
            val b = parseRef(parts.getOrElse(1) { parts[0] }) ?: continue
            val nm = f(XMerge(a.first, a.second, b.first, b.second))
            if (nm == null || nm.r1 < 0 || nm.c1 < 0) m.removeSelf()
            else m.setAttribute("ref", ref(nm.r1, nm.c1) + ":" + ref(nm.r2, nm.c2))
        }
        val count = mc.kids("mergeCell").size
        if (count == 0) mc.removeSelf() else mc.setAttribute("count", count.toString())
    }

    val isModified: Boolean get() = dirty.isNotEmpty() || workbookDirty

    fun save(out: OutputStream) {
        for (i in dirty) pkg.put(sheets[i].part, Xml.serialize(sheetDoc(i)))
        if (dirty.isNotEmpty()) {
            markRecalc()
            removeCalcChain()
        }
        if (workbookDirty) pkg.put(workbookPart, Xml.serialize(workbookDoc))
        pkg.writeTo(out)
    }

    /** 셀 위치가 바뀌면 calcChain 이 어긋나므로 제거 (Excel 이 다시 만든다) */
    private fun removeCalcChain() {
        val chain = "xl/calcChain.xml"
        if (!pkg.exists(chain)) return
        pkg.remove(chain)
        val relsPath = ZipPackage.relsPathFor(workbookPart)
        pkg.xml(relsPath)?.let { d ->
            d.documentElement.kids("Relationship").filter { it.getAttribute("Target").endsWith("calcChain.xml") }.forEach { it.removeSelf() }
            pkg.put(relsPath, Xml.serialize(d))
        }
        pkg.xml("[Content_Types].xml")?.let { d ->
            d.documentElement.kids("Override").filter { it.getAttribute("PartName").endsWith("calcChain.xml") }.forEach { it.removeSelf() }
            pkg.put("[Content_Types].xml", Xml.serialize(d))
        }
    }

    override fun close() = pkg.close()

    companion object {
        const val NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        /** 앞자리 0 이 있는 값(예: 007, 우편번호)은 문자열로 보존 */
        private val NUMBER = Regex("-?(0|[1-9]\\d*)(\\.\\d+)?([eE][-+]?\\d+)?")

        /** "AB12" -> (11, 27) 0 기반 (행, 열) */
        fun parseRef(ref: String): Pair<Int, Int>? {
            var i = 0; var col = 0
            val s = ref.replace("$", "")
            while (i < s.length && s[i].isLetter()) { col = col * 26 + (s[i].uppercaseChar() - 'A' + 1); i++ }
            val row = s.substring(i).toIntOrNull() ?: return null
            if (col == 0) return null
            return (row - 1) to (col - 1)
        }

        fun colName(c: Int): String {
            var n = c + 1
            val sb = StringBuilder()
            while (n > 0) { val m = (n - 1) % 26; sb.append('A' + m); n = (n - 1) / 26 }
            return sb.reverse().toString()
        }

        fun ref(r: Int, c: Int) = colName(c) + (r + 1)
    }
}
