package com.modudoc.core.docx

import com.modudoc.core.util.Html
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** 평문을 최소 구성의 DOCX 로 저장 (OCR 결과 저장용) */
object DocxWriter {
    fun writePlainText(text: String, out: OutputStream) {
        val zos = ZipOutputStream(out)
        fun put(name: String, content: String) {
            zos.putNextEntry(ZipEntry(name)); zos.write(content.toByteArray(Charsets.UTF_8)); zos.closeEntry()
        }
        put("[Content_Types].xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/></Types>""")
        put("_rels/.rels", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/></Relationships>""")
        val body = StringBuilder()
        for (line in text.split('\n')) {
            body.append("<w:p><w:r><w:rPr><w:rFonts w:eastAsia=\"맑은 고딕\"/></w:rPr><w:t xml:space=\"preserve\">")
                .append(Html.esc(line.trimEnd('\r'))).append("</w:t></w:r></w:p>")
        }
        put("word/document.xml", """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440" w:header="851" w:footer="992" w:gutter="0"/></w:sectPr></w:body></w:document>""")
        zos.finish(); zos.flush()
    }
}
