package com.modudoc.core.util

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayOutputStream
import java.io.InputStream
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult

/** DOM 기반 XML 유틸 (JVM/안드로이드 공통 API만 사용) */
object Xml {
    fun parse(input: InputStream): Document {
        val f = DocumentBuilderFactory.newInstance()
        f.isNamespaceAware = true
        // XXE 방지 (지원하지 않는 파서에서는 무시)
        runCatching { f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { f.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { f.isExpandEntityReferences = false }
        return f.newDocumentBuilder().parse(input)
    }

    fun parse(bytes: ByteArray): Document = parse(bytes.inputStream())

    fun serialize(doc: Document): ByteArray {
        val t = TransformerFactory.newInstance().newTransformer()
        t.setOutputProperty(OutputKeys.ENCODING, "UTF-8")
        t.setOutputProperty(OutputKeys.INDENT, "no")
        t.setOutputProperty(OutputKeys.STANDALONE, "yes")
        val out = ByteArrayOutputStream()
        t.transform(DOMSource(doc), StreamResult(out))
        return out.toByteArray()
    }
}

val Node.local: String get() = localName ?: nodeName.substringAfter(':')

fun Element.kids(name: String? = null): List<Element> {
    val res = ArrayList<Element>()
    var n = firstChild
    while (n != null) {
        if (n is Element && (name == null || n.local == name)) res.add(n)
        n = n.nextSibling
    }
    return res
}

fun Element.kid(name: String): Element? {
    var n = firstChild
    while (n != null) {
        if (n is Element && n.local == name) return n
        n = n.nextSibling
    }
    return null
}

/** 경로를 따라 첫 자식 요소를 찾는다: el.path("pPr","jc") */
fun Element.path(vararg names: String): Element? {
    var cur: Element? = this
    for (nm in names) cur = cur?.kid(nm) ?: return null
    return cur
}

/** 접두사와 무관하게 로컬 이름으로 속성 값을 찾는다 */
fun Element.attr(name: String): String? {
    val attrs = attributes
    for (i in 0 until attrs.length) {
        val a = attrs.item(i)
        if (a.local == name && !a.nodeName.startsWith("xmlns")) return a.nodeValue
    }
    return null
}

/** 모든 하위 요소 (문서 순서) */
fun Element.descendants(name: String): List<Element> {
    val list = getElementsByTagNameNS("*", name)
    return (0 until list.length).map { list.item(it) as Element }
}

fun Element.hasAncestor(name: String, stopAt: Element? = null): Boolean {
    var p = parentNode
    while (p != null && p !== stopAt) {
        if (p is Element && p.local == name) return true
        p = p.parentNode
    }
    return false
}

fun Element.removeSelf() { parentNode?.removeChild(this) }

/** 같은 네임스페이스/접두사로 새 요소 생성 */
fun Element.newSibling(qualifiedLocal: String, ns: String?): Element {
    val prefix = prefix
    val q = if (prefix != null) "$prefix:$qualifiedLocal" else qualifiedLocal
    return ownerDocument.createElementNS(ns, q)
}

fun Element.setAttr(prefixedName: String, ns: String?, value: String) {
    if (ns == null) setAttribute(prefixedName, value) else setAttributeNS(ns, prefixedName, value)
}

fun Element.textContentOrEmpty(): String = textContent ?: ""
