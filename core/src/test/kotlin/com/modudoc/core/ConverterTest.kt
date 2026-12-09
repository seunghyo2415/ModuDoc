package com.modudoc.core

import com.modudoc.core.edit.DeleteResult
import com.modudoc.core.edit.ParagraphDocument
import com.modudoc.core.txt.TextReader
import com.modudoc.core.util.Html
import com.modudoc.core.xlsx.XlsxWorkbook
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

class ConverterTest {
    companion object {
        val dir = File("build/samples")
        val out = File("build/test-out")
        lateinit var samples: Map<String, File>

        @BeforeClass @JvmStatic
        fun setup() {
            out.mkdirs()
            samples = SampleFiles.generateAll(dir).associateBy { it.extension }
        }
    }

    private fun html(name: String, fmt: DocFormat): String {
        val f = samples[name]!!
        val r = DocumentConverter.toHtml(f, fmt, f.name, File(out, "img_$name"))
        File(out, "${f.name}.html").writeText(r.html)
        return r.html
    }

    @Test fun sniffFormats() {
        assertEquals(DocFormat.DOCX, DocFormat.sniff(samples["docx"]!!))
        assertEquals(DocFormat.XLSX, DocFormat.sniff(samples["xlsx"]!!))
        assertEquals(DocFormat.PPTX, DocFormat.sniff(samples["pptx"]!!))
        assertEquals(DocFormat.HWPX, DocFormat.sniff(samples["hwpx"]!!))
        assertEquals(DocFormat.HWP, DocFormat.sniff(samples["hwp"]!!))
        assertEquals(DocFormat.HWP, DocFormat.fromName("문서.HWP"))
    }

    @Test fun docxToHtml() {
        val h = html("docx", DocFormat.DOCX)
        assertTrue(h.contains("<h1"))
        assertTrue(h.contains("모두문서 샘플 제목"))
        assertTrue(h.contains("font-weight:bold") && h.contains("굵은 글씨"))
        assertTrue(h.contains("color:#FF0000"))
        assertTrue("세로 병합", h.contains("rowspan=\"2\""))
        assertTrue("가로 병합", h.contains("colspan=\"2\""))
        assertTrue("이미지", h.contains("<img src=\"img_"))
    }

    @Test fun docxEditRoundTrip() {
        val edited = File(out, "edited.docx")
        ParagraphDocument.open(samples["docx"]!!, DocFormat.DOCX).use { d ->
            val ps = d.paragraphs()
            val second = ps.first { it.text.contains("두 번째 문단") }
            d.update(second.index, "수정된 문단\t탭", bold = true, italic = true, sizePt = 15f)
            d.insertAfter(second.index, "새로 추가한 문단")
            val last = d.paragraphs().last { it.text == "마지막 문단" }
            assertEquals(DeleteResult.DELETED, d.delete(last.index))
            assertFalse("그림 문단은 편집 불가", d.paragraphs().first { it.text.isEmpty() && it.location == "본문" && !it.editable }.editable)
            edited.outputStream().use { d.save(it) }
        }
        ParagraphDocument.open(edited, DocFormat.DOCX).use { d ->
            val texts = d.paragraphs().map { it.text }
            assertTrue(texts.contains("수정된 문단\t탭"))
            assertTrue(texts.contains("새로 추가한 문단"))
            assertFalse(texts.contains("마지막 문단"))
            val p = d.paragraphs().first { it.text.startsWith("수정된") }
            assertTrue(p.bold && p.italic); assertEquals(15f, p.sizePt)
        }
        // rPr 자식 순서가 스키마 순서인지 (b 가 sz 보다 앞)
        val xml = ZipFile(edited).use { z -> z.getInputStream(z.getEntry("word/document.xml")).readBytes().decodeToString() }
        val run = xml.substring(xml.indexOf("수정된") - 400, xml.indexOf("수정된"))
        assertTrue(run.indexOf("<w:b/>") < run.indexOf("<w:sz "))
    }

    @Test fun xlsxReadAndHtml() {
        XlsxWorkbook(samples["xlsx"]!!).use { wb ->
            assertEquals(listOf("매출", "메모"), wb.sheets.map { it.name })
            val s = wb.readSheet(0)
            assertEquals("품목", s.cell(0, 0)?.display)
            assertTrue(s.cell(0, 0)!!.bold)
            assertEquals("사과", s.cell(1, 0)?.display)
            assertEquals("1500", s.cell(1, 1)?.display)
            assertEquals("2025-01-01", s.cell(1, 2)?.display)
            assertEquals("SUM(B2:B3)", s.cell(3, 1)?.formula)
            assertEquals("4000.5", s.cell(3, 1)?.display)
        }
        val h = html("xlsx", DocFormat.XLSX)
        assertTrue(h.contains("showSheet(1)") && h.contains("두 번째 시트"))
        assertTrue(h.contains("rowspan=\"2\""))
    }

    @Test fun xlsxEditRoundTrip() {
        val edited = File(out, "edited.xlsx")
        XlsxWorkbook(samples["xlsx"]!!).use { wb ->
            wb.setCell(0, 2, 1, "3000")
            wb.setCell(0, 5, 0, "새 값")
            wb.setCell(0, 5, 1, "=B2*2")
            wb.setCell(0, 6, 3, "007")
            wb.insertRow(0, 1) // 2행 앞에 빈 행
            wb.deleteColumn(0, 2) // C 열 삭제
            assertTrue(wb.isModified)
            edited.outputStream().use { wb.save(it) }
        }
        XlsxWorkbook(edited).use { wb ->
            val s = wb.readSheet(0)
            assertEquals("품목", s.cell(0, 0)?.display)
            assertEquals(null, s.cell(1, 0))
            assertEquals("사과", s.cell(2, 0)?.display)
            assertEquals("3000", s.cell(3, 1)?.display)
            assertEquals("새 값", s.cell(6, 0)?.display)
            assertEquals("B2*2", s.cell(6, 1)?.formula)
            assertEquals("007", s.cell(7, 2)?.display) // D -> C 로 이동
            assertTrue(s.merges.isEmpty()) // C 열 병합은 삭제됨
        }
        ZipFile(edited).use { z ->
            assertEquals(null, z.getEntry("xl/calcChain.xml"))
            val ct = z.getInputStream(z.getEntry("[Content_Types].xml")).readBytes().decodeToString()
            assertFalse(ct.contains("calcChain"))
        }
    }

    @Test fun pptxToHtml() {
        val h = html("pptx", DocFormat.PPTX)
        assertEquals(2, Regex("class=\"slide\"").findAll(h).count())
        assertTrue(h.contains("첫 번째 슬라이드"))
        // 제목은 레이아웃 위치(457200 EMU = 48px)를 상속
        assertTrue(h.contains("left:48.00px;top:24.00px"))
        assertTrue(h.contains("background:#DDEEFF"))
        assertTrue(h.contains("<img class=\"sp\""))
        assertTrue(h.contains("size: 10.00in 5.63in"))
    }

    @Test fun hwpxToHtmlAndEdit() {
        val h = html("hwpx", DocFormat.HWPX)
        assertTrue(h.contains("한글 HWPX 샘플 제목"))
        assertTrue(h.contains("text-align:center"))
        assertTrue(h.contains("font-weight:bold"))
        assertTrue(h.contains("본문 첫 줄<br>둘째 줄"))
        assertTrue(h.contains("rowspan=\"2\"") && h.contains("칸4"))
        assertTrue(h.contains("<img src=\"img_"))

        val edited = File(out, "edited.hwpx")
        ParagraphDocument.open(samples["hwpx"]!!, DocFormat.HWPX).use { d ->
            val ps = d.paragraphs()
            assertFalse("표를 담은 문단", ps.first { !it.editable && it.location == "본문" }.editable)
            val cell = ps.first { it.text == "칸2" }
            assertEquals("표", cell.location)
            d.update(cell.index, "수정된 칸", bold = true, italic = false, sizePt = null)
            val first = ps.first()
            d.update(first.index, "새 제목", bold = true, italic = true, sizePt = 20f)
            d.insertAfter(first.index, "추가 문단")
            assertEquals(DeleteResult.NOT_ALLOWED, d.delete(0)) // secPr 포함 문단
            edited.outputStream().use { d.save(it) }
        }
        ZipFile(edited).use { z ->
            val firstEntry = z.entries().nextElement()
            assertEquals("mimetype", firstEntry.name)
            assertEquals(ZipEntry.STORED, firstEntry.method)
        }
        ParagraphDocument.open(edited, DocFormat.HWPX).use { d ->
            val ps = d.paragraphs()
            assertEquals("새 제목", ps[0].text)
            assertTrue(ps[0].bold && ps[0].italic); assertEquals(20f, ps[0].sizePt)
            assertEquals("추가 문단", ps[1].text)
            assertTrue(ps.any { it.text == "수정된 칸" && it.bold })
        }
        val h2 = DocumentConverter.toHtml(edited, DocFormat.HWPX, "e", File(out, "img_e")).html
        assertTrue(h2.contains("새 제목") && h2.contains("secPr").not())
    }

    @Test fun hwpToHtmlAndEdit() {
        val h = html("hwp", DocFormat.HWP)
        assertTrue(h, h.contains("한글(HWP) 샘플 첫 문단"))
        assertTrue(h.contains("두 번째 문단 - 일반 텍스트"))
        assertTrue(h.contains("font-weight:bold"))
        assertFalse("문단 끝 문자 노출 금지", h.contains("\r"))

        val edited = File(out, "edited.hwp")
        ParagraphDocument.open(samples["hwp"]!!, DocFormat.HWP).use { d ->
            val ps = d.paragraphs()
            assertEquals(3, ps.size)
            d.update(1, "수정한 두 번째 문단", bold = false, italic = true, sizePt = 12f)
            assertEquals(DeleteResult.DELETED, d.delete(2))
            edited.outputStream().use { d.save(it) }
        }
        ParagraphDocument.open(edited, DocFormat.HWP).use { d ->
            val ps = d.paragraphs()
            assertEquals(listOf("한글(HWP) 샘플 첫 문단", "수정한 두 번째 문단"), ps.map { it.text })
            assertTrue(ps[1].italic); assertEquals(12f, ps[1].sizePt)
            assertTrue(ps[0].bold)
        }
    }

    @Test fun textDecoding() {
        val d = TextReader.read(samples["txt"]!!)
        assertTrue(d.text.startsWith("EUC-KR 인코딩"))
        val u = TextReader.decode("UTF-8 한글".toByteArray())
        assertEquals("UTF-8 한글", u.text)
    }

    @Test fun plainText() {
        assertEquals("가\n나\t다", Html.toPlainText("<p>가</p><table><tr><td>나</td><td>다</td></tr></table>").trim())
    }
}
