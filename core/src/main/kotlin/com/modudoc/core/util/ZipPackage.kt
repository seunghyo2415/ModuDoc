package com.modudoc.core.util

import java.io.File
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * OOXML / HWPX 같은 ZIP 기반 문서 패키지.
 * 원본 항목 순서와 압축 방식(STORED/DEFLATED)을 유지한 채 일부 항목만 교체해 저장할 수 있다.
 * (HWPX 의 mimetype 항목은 반드시 첫 번째 + 비압축이어야 함)
 */
class ZipPackage(private val file: File) : AutoCloseable {
    private val zip = ZipFile(file)
    private val replaced = LinkedHashMap<String, ByteArray>()
    private val removed = HashSet<String>()

    val entryNames: List<String> = zip.entries().toList().map { it.name }

    fun exists(name: String) = !removed.contains(name) && (replaced.containsKey(name) || zip.getEntry(name) != null)

    fun bytes(name: String): ByteArray? {
        if (removed.contains(name)) return null
        replaced[name]?.let { return it }
        val e = zip.getEntry(name) ?: return null
        return zip.getInputStream(e).use { it.readBytes() }
    }

    fun xml(name: String) = bytes(name)?.let { Xml.parse(it) }

    fun put(name: String, data: ByteArray) { replaced[name] = data; removed.remove(name) }
    fun remove(name: String) { removed.add(name); replaced.remove(name) }

    fun writeTo(out: OutputStream) {
        val zos = ZipOutputStream(out)
        val written = HashSet<String>()
        for (e in zip.entries().toList()) {
            if (e.name in removed || !written.add(e.name)) continue
            val data = replaced[e.name] ?: zip.getInputStream(e).use { it.readBytes() }
            writeEntry(zos, e.name, data, e.method == ZipEntry.STORED)
        }
        for ((name, data) in replaced) if (written.add(name)) writeEntry(zos, name, data, false)
        zos.finish()
        zos.flush()
    }

    private fun writeEntry(zos: ZipOutputStream, name: String, data: ByteArray, stored: Boolean) {
        val ne = ZipEntry(name)
        if (stored) {
            ne.method = ZipEntry.STORED
            ne.size = data.size.toLong()
            ne.compressedSize = data.size.toLong()
            ne.crc = CRC32().apply { update(data) }.value
        }
        zos.putNextEntry(ne)
        zos.write(data)
        zos.closeEntry()
    }

    override fun close() = zip.close()

    companion object {
        /** rels 경로 계산: word/document.xml -> word/_rels/document.xml.rels */
        fun relsPathFor(part: String): String {
            val dir = part.substringBeforeLast('/', "")
            val nm = part.substringAfterLast('/')
            return if (dir.isEmpty()) "_rels/$nm.rels" else "$dir/_rels/$nm.rels"
        }

        /** 상대 경로 정규화: ("word/document.xml", "media/a.png") -> word/media/a.png */
        fun resolve(fromPart: String, target: String): String {
            if (target.startsWith("/")) return target.removePrefix("/")
            val parts = ArrayList(fromPart.substringBeforeLast('/', "").split('/').filter { it.isNotEmpty() })
            for (seg in target.split('/')) {
                when (seg) {
                    "", "." -> {}
                    ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1)
                    else -> parts.add(seg)
                }
            }
            return parts.joinToString("/")
        }
    }

    /** 특정 파트의 관계(rId -> 절대 경로) 맵 */
    fun relationships(part: String): Map<String, String> {
        val doc = xml(relsPathFor(part)) ?: return emptyMap()
        return doc.documentElement.kids("Relationship").associate { r ->
            val target = r.getAttribute("Target")
            val external = r.getAttribute("TargetMode") == "External"
            r.getAttribute("Id") to (if (external) target else resolve(part, target))
        }
    }

    fun relationshipTypes(part: String): Map<String, String> {
        val doc = xml(relsPathFor(part)) ?: return emptyMap()
        return doc.documentElement.kids("Relationship").associate { r -> r.getAttribute("Id") to r.getAttribute("Type") }
    }
}
