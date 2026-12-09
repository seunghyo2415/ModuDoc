package com.modudoc.core

import com.modudoc.core.edit.HwpParagraphDocument
import kr.dogfoot.hwplib.tool.blankfilemaker.BlankFileMaker
import kr.dogfoot.hwplib.writer.HWPWriter
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 테스트·수동 검증용 샘플 문서 생성기.
 * `./gradlew :core:test` 를 실행하면 core/build/samples/ 에 샘플 파일이 생성된다.
 * 이 파일들을 휴대폰에 복사(adb push 또는 USB)해 앱에서 열어 보면 된다.
 */
object SampleFiles {
    // 1x1 빨간 PNG
    val PNG: ByteArray = java.util.Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8DwHwAFBQIAX8jx0gAAAABJRU5ErkJggg=="
    )

    private fun zip(file: File, entries: List<Pair<String, ByteArray>>, storedFirst: Boolean = false) {
        ZipOutputStream(file.outputStream()).use { z ->
            entries.forEachIndexed { i, (name, data) ->
                val e = ZipEntry(name)
                if (storedFirst && i == 0) {
                    e.method = ZipEntry.STORED; e.size = data.size.toLong(); e.compressedSize = data.size.toLong()
                    e.crc = CRC32().apply { update(data) }.value
                }
                z.putNextEntry(e); z.write(data); z.closeEntry()
            }
        }
    }

    private fun s(x: String) = x.trimIndent().toByteArray()

    fun docx(file: File) {
        val w = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
        zip(file, listOf(
            "[Content_Types].xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Default Extension="png" ContentType="image/png"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/><Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/></Types>"""),
            "_rels/.rels" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>"""),
            "word/_rels/document.xml.rels" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId5" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="media/image1.png"/><Relationship Id="rId6" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/></Relationships>"""),
            "word/styles.xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:styles xmlns:w="$w"><w:docDefaults><w:rPrDefault><w:rPr><w:sz w:val="22"/></w:rPr></w:rPrDefault></w:docDefaults>
                <w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/></w:style>
                <w:style w:type="paragraph" w:styleId="Heading1"><w:name w:val="heading 1"/><w:basedOn w:val="Normal"/><w:rPr><w:b/><w:sz w:val="32"/></w:rPr></w:style></w:styles>"""),
            "word/document.xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document xmlns:w="$w" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture"><w:body>
                <w:p><w:pPr><w:pStyle w:val="Heading1"/></w:pPr><w:r><w:t>모두문서 샘플 제목</w:t></w:r></w:p>
                <w:p><w:pPr><w:jc w:val="center"/></w:pPr><w:r><w:rPr><w:b/></w:rPr><w:t xml:space="preserve">굵은 글씨 </w:t></w:r><w:r><w:rPr><w:i/><w:color w:val="FF0000"/></w:rPr><w:t>빨간 기울임</w:t></w:r></w:p>
                <w:p><w:r><w:t>두 번째 문단입니다. Hello World</w:t></w:r></w:p>
                <w:tbl><w:tblPr><w:tblW w:w="5000" w:type="pct"/></w:tblPr>
                  <w:tr><w:tc><w:tcPr><w:vMerge w:val="restart"/></w:tcPr><w:p><w:r><w:t>병합</w:t></w:r></w:p></w:tc><w:tc><w:p><w:r><w:t>B1</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:tcPr><w:vMerge/></w:tcPr><w:p/></w:tc><w:tc><w:p><w:r><w:t>B2</w:t></w:r></w:p></w:tc></w:tr>
                  <w:tr><w:tc><w:tcPr><w:gridSpan w:val="2"/></w:tcPr><w:p><w:r><w:t>가로 병합 셀</w:t></w:r></w:p></w:tc></w:tr>
                </w:tbl>
                <w:p><w:r><w:drawing><wp:inline><wp:extent cx="952500" cy="952500"/><a:graphic><a:graphicData><pic:pic><pic:blipFill><a:blip r:embed="rId5"/></pic:blipFill></pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>
                <w:p><w:r><w:t>마지막 문단</w:t></w:r></w:p>
                <w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr>
                </w:body></w:document>"""),
            "word/media/image1.png" to PNG,
        ))
    }

    fun xlsx(file: File) {
        val ns = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
        zip(file, listOf(
            "[Content_Types].xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/worksheets/sheet1.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/worksheets/sheet2.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/><Override PartName="/xl/sharedStrings.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sharedStrings+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/><Override PartName="/xl/calcChain.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.calcChain+xml"/></Types>"""),
            "_rels/.rels" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>"""),
            "xl/_rels/workbook.xml.rels" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet1.xml"/><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet2.xml"/><Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/sharedStrings" Target="sharedStrings.xml"/><Relationship Id="rId4" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/><Relationship Id="rId5" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/calcChain" Target="calcChain.xml"/></Relationships>"""),
            "xl/workbook.xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <workbook xmlns="$ns" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets><sheet name="매출" sheetId="1" r:id="rId1"/><sheet name="메모" sheetId="2" r:id="rId2"/></sheets></workbook>"""),
            "xl/sharedStrings.xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <sst xmlns="$ns" count="3" uniqueCount="3"><si><t>품목</t></si><si><t>금액</t></si><si><r><t>사</t></r><r><t>과</t></r></si></sst>"""),
            "xl/styles.xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <styleSheet xmlns="$ns"><fonts count="2"><font><sz val="11"/></font><font><b/><sz val="11"/></font></fonts><fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills><cellXfs count="3"><xf numFmtId="0" fontId="0" fillId="0"/><xf numFmtId="0" fontId="1" fillId="0"/><xf numFmtId="14" fontId="0" fillId="0"/></cellXfs></styleSheet>"""),
            "xl/calcChain.xml" to s("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><calcChain xmlns="$ns"><c r="B4" i="1"/></calcChain>"""),
            "xl/worksheets/sheet1.xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <worksheet xmlns="$ns"><dimension ref="A1:C4"/><sheetData>
                <row r="1"><c r="A1" t="s" s="1"><v>0</v></c><c r="B1" t="s" s="1"><v>1</v></c><c r="C1" t="inlineStr"><is><t>날짜</t></is></c></row>
                <row r="2"><c r="A2" t="s"><v>2</v></c><c r="B2"><v>1500</v></c><c r="C2" s="2"><v>45658</v></c></row>
                <row r="3"><c r="A3" t="inlineStr"><is><t>배</t></is></c><c r="B3"><v>2500.5</v></c></row>
                <row r="4"><c r="A4" t="str"><v>합계</v></c><c r="B4"><f>SUM(B2:B3)</f><v>4000.5</v></c></row>
                </sheetData><mergeCells count="1"><mergeCell ref="C3:C4"/></mergeCells></worksheet>"""),
            "xl/worksheets/sheet2.xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <worksheet xmlns="$ns"><sheetData><row r="1"><c r="A1" t="inlineStr"><is><t>두 번째 시트</t></is></c></row></sheetData></worksheet>"""),
        ))
    }

    fun pptx(file: File) {
        val p = "http://schemas.openxmlformats.org/presentationml/2006/main"
        val a = "http://schemas.openxmlformats.org/drawingml/2006/main"
        val r = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
        fun slide(title: String, body: String) = s("""
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <p:sld xmlns:p="$p" xmlns:a="$a" xmlns:r="$r"><p:cSld><p:spTree>
            <p:sp><p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr/><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr><p:spPr/>
              <p:txBody><a:bodyPr/><a:p><a:r><a:rPr sz="4000" b="1"/><a:t>$title</a:t></a:r></a:p></p:txBody></p:sp>
            <p:sp><p:nvSpPr><p:cNvPr id="3" name="Box"/><p:cNvSpPr/><p:nvPr/></p:nvSpPr><p:spPr><a:xfrm><a:off x="914400" y="2743200"/><a:ext cx="7315200" cy="1828800"/></a:xfrm><a:solidFill><a:srgbClr val="DDEEFF"/></a:solidFill></p:spPr>
              <p:txBody><a:bodyPr anchor="ctr"/><a:p><a:pPr algn="ctr"/><a:r><a:rPr sz="2400"><a:solidFill><a:srgbClr val="003399"/></a:solidFill></a:rPr><a:t>$body</a:t></a:r></a:p></p:txBody></p:sp>
            <p:pic><p:nvPicPr><p:cNvPr id="4" name="Pic"/><p:cNvPicPr/><p:nvPr/></p:nvPicPr><p:blipFill><a:blip r:embed="rIdImg"/></p:blipFill><p:spPr><a:xfrm><a:off x="7772400" y="457200"/><a:ext cx="914400" cy="914400"/></a:xfrm></p:spPr></p:pic>
            </p:spTree></p:cSld></p:sld>""")
        val slideRels = s("""
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
            <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slideLayout" Target="../slideLayouts/slideLayout1.xml"/><Relationship Id="rIdImg" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/image" Target="../media/image1.png"/></Relationships>""")
        zip(file, listOf(
            "[Content_Types].xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Default Extension="png" ContentType="image/png"/><Override PartName="/ppt/presentation.xml" ContentType="application/vnd.openxmlformats-officedocument.presentationml.presentation.main+xml"/></Types>"""),
            "_rels/.rels" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="ppt/presentation.xml"/></Relationships>"""),
            "ppt/presentation.xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <p:presentation xmlns:p="$p" xmlns:r="$r"><p:sldIdLst><p:sldId id="256" r:id="rId2"/><p:sldId id="257" r:id="rId3"/></p:sldIdLst><p:sldSz cx="9144000" cy="5143500"/></p:presentation>"""),
            "ppt/_rels/presentation.xml.rels" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId2" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide1.xml"/><Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/slide" Target="slides/slide2.xml"/></Relationships>"""),
            "ppt/slides/slide1.xml" to slide("첫 번째 슬라이드", "모두문서 PPTX 변환 테스트"),
            "ppt/slides/_rels/slide1.xml.rels" to slideRels,
            "ppt/slides/slide2.xml" to slide("두 번째 슬라이드", "한글 텍스트와 그림"),
            "ppt/slides/_rels/slide2.xml.rels" to slideRels,
            "ppt/slideLayouts/slideLayout1.xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <p:sldLayout xmlns:p="$p" xmlns:a="$a"><p:cSld><p:spTree><p:sp><p:nvSpPr><p:cNvPr id="2" name="Title"/><p:cNvSpPr/><p:nvPr><p:ph type="title"/></p:nvPr></p:nvSpPr><p:spPr><a:xfrm><a:off x="457200" y="228600"/><a:ext cx="8229600" cy="1143000"/></a:xfrm></p:spPr></p:sp></p:spTree></p:cSld></p:sldLayout>"""),
            "ppt/media/image1.png" to PNG,
        ))
    }

    fun hwpx(file: File) {
        val hp = "http://www.hancom.co.kr/hwpml/2011/paragraph"
        val hs = "http://www.hancom.co.kr/hwpml/2011/section"
        val hh = "http://www.hancom.co.kr/hwpml/2011/head"
        val hc = "http://www.hancom.co.kr/hwpml/2011/core"
        zip(file, listOf(
            "mimetype" to "application/hwp+zip".toByteArray(),
            "version.xml" to s("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?><hv:HCFVersion xmlns:hv="http://www.hancom.co.kr/hwpml/2011/version" tagetApplication="WORDPROCESSOR" major="5" minor="1" micro="0" buildNumber="1"/>"""),
            "Contents/content.hpf" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <opf:package xmlns:opf="http://www.idpf.org/2007/opf/"><opf:manifest><opf:item id="header" href="Contents/header.xml" media-type="application/xml"/><opf:item id="section0" href="Contents/section0.xml" media-type="application/xml"/><opf:item id="image1" href="BinData/image1.png" media-type="image/png" isEmbeded="1"/></opf:manifest><opf:spine><opf:itemref idref="header" linear="yes"/><opf:itemref idref="section0" linear="yes"/></opf:spine></opf:package>"""),
            "Contents/header.xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <hh:head xmlns:hh="$hh" version="1.4" secCnt="1"><hh:refList>
                <hh:charProperties itemCnt="2">
                  <hh:charPr id="0" height="1000" textColor="#000000"><hh:fontRef hangul="0"/><hh:underline type="NONE" shape="SOLID" color="#000000"/></hh:charPr>
                  <hh:charPr id="1" height="1600" textColor="#0000FF"><hh:fontRef hangul="0"/><hh:bold/><hh:underline type="NONE" shape="SOLID" color="#000000"/></hh:charPr>
                </hh:charProperties>
                <hh:paraProperties itemCnt="2"><hh:paraPr id="0"><hh:align horizontal="JUSTIFY" vertical="BASELINE"/></hh:paraPr><hh:paraPr id="1"><hh:align horizontal="CENTER" vertical="BASELINE"/></hh:paraPr></hh:paraProperties>
                </hh:refList></hh:head>"""),
            "Contents/section0.xml" to s("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <hs:sec xmlns:hs="$hs" xmlns:hp="$hp" xmlns:hc="$hc">
                <hp:p id="0" paraPrIDRef="1" styleIDRef="0" pageBreak="0" columnBreak="0" merged="0"><hp:run charPrIDRef="1"><hp:secPr id=""/><hp:t>한글 HWPX 샘플 제목</hp:t></hp:run><hp:linesegarray><hp:lineseg textpos="0"/></hp:linesegarray></hp:p>
                <hp:p id="0" paraPrIDRef="0" styleIDRef="0" pageBreak="0" columnBreak="0" merged="0"><hp:run charPrIDRef="0"><hp:t>본문 첫 줄<hp:lineBreak/>둘째 줄</hp:t></hp:run></hp:p>
                <hp:p id="0" paraPrIDRef="0" styleIDRef="0" pageBreak="0" columnBreak="0" merged="0"><hp:run charPrIDRef="0"><hp:tbl rowCnt="2" colCnt="2">
                  <hp:tr><hp:tc><hp:subList><hp:p paraPrIDRef="0"><hp:run charPrIDRef="0"><hp:t>칸1</hp:t></hp:run></hp:p></hp:subList><hp:cellAddr colAddr="0" rowAddr="0"/><hp:cellSpan colSpan="1" rowSpan="2"/><hp:cellSz width="7200" height="1000"/></hp:tc>
                         <hp:tc><hp:subList><hp:p paraPrIDRef="0"><hp:run charPrIDRef="0"><hp:t>칸2</hp:t></hp:run></hp:p></hp:subList><hp:cellAddr colAddr="1" rowAddr="0"/><hp:cellSpan colSpan="1" rowSpan="1"/><hp:cellSz width="7200" height="1000"/></hp:tc></hp:tr>
                  <hp:tr><hp:tc><hp:subList><hp:p paraPrIDRef="0"><hp:run charPrIDRef="0"><hp:t>칸4</hp:t></hp:run></hp:p></hp:subList><hp:cellAddr colAddr="1" rowAddr="1"/><hp:cellSpan colSpan="1" rowSpan="1"/><hp:cellSz width="7200" height="1000"/></hp:tc></hp:tr>
                </hp:tbl></hp:run></hp:p>
                <hp:p id="0" paraPrIDRef="0" styleIDRef="0" pageBreak="0" columnBreak="0" merged="0"><hp:run charPrIDRef="0"><hp:pic><hp:curSz width="7500" height="7500"/><hc:img binaryItemIDRef="image1"/></hp:pic></hp:run></hp:p>
                <hp:p id="0" paraPrIDRef="0" styleIDRef="0" pageBreak="0" columnBreak="0" merged="0"><hp:run charPrIDRef="0"><hp:t>마지막 문단</hp:t></hp:run></hp:p>
                </hs:sec>"""),
            "BinData/image1.png" to PNG,
        ), storedFirst = true)
    }

    /** hwplib 의 빈 문서에 문단을 추가해 HWP 샘플 생성 */
    fun hwp(file: File) {
        val blank = File(file.parentFile, "blank_tmp.hwp")
        HWPWriter.toFile(BlankFileMaker.make(), blank.path)
        HwpParagraphDocument(blank).use { d ->
            d.update(0, "한글(HWP) 샘플 첫 문단", true, false, 14f)
            d.insertAfter(0, "두 번째 문단 - 일반 텍스트")
            d.insertAfter(1, "세 번째 문단 Hello HWP")
            file.outputStream().use { d.save(it) }
        }
        blank.delete()
    }

    fun txtEucKr(file: File) = file.writeBytes("EUC-KR 인코딩 텍스트 파일입니다.\n두 번째 줄".toByteArray(charset("EUC-KR")))

    fun generateAll(dir: File): List<File> {
        dir.mkdirs()
        return listOf(
            File(dir, "sample.docx").also { docx(it) },
            File(dir, "sample.xlsx").also { xlsx(it) },
            File(dir, "sample.pptx").also { pptx(it) },
            File(dir, "sample.hwpx").also { hwpx(it) },
            File(dir, "sample.hwp").also { hwp(it) },
            File(dir, "sample_euckr.txt").also { txtEucKr(it) },
        )
    }
}
