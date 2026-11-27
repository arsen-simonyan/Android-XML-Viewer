package app.androidxml.viewer.drawable

import org.w3c.dom.Element
import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.xml.sax.InputSource

object Converter {
    private const val A = "http://schemas.android.com/apk/res/android"
    private fun Element.a(k: String, default: String = "") = getAttributeNS(A,k).ifEmpty { default }
    private fun Element.n(k: String, default: Double = 0.0) = a(k,default.toString()).toDouble().also { require(it.isFinite()) }
    private fun esc(s: String) = s.replace("&","&amp;").replace("\"","&quot;").replace("<","&lt;").replace(">","&gt;")
    private fun children(e: Element) = (0 until e.childNodes.length).mapNotNull { e.childNodes.item(it) as? Element }
    private fun paint(s: String): Pair<String,Double> = when {
        s == "transparent" || s == "@android:color/transparent" -> "none" to 1.0
        s == "@android:color/white" -> "#ffffff" to 1.0
        s == "@android:color/black" -> "#000000" to 1.0
        s.matches(Regex("#[0-9a-fA-F]{8}")) -> ("#"+s.substring(3)) to (s.substring(1,3).toInt(16)/255.0)
        s.matches(Regex("#[0-9a-fA-F]{4}")) -> ("#"+s.drop(2).map { "$it$it" }.joinToString("")) to (s[1].digitToInt(16)/15.0)
        s.matches(Regex("#[0-9a-fA-F]{3}|#[0-9a-fA-F]{6}")) -> s to 1.0
        else -> error("Unsupported color: $s")
    }
    fun convert(xml: String): String {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isXIncludeAware = false
            isExpandEntityReferences = false
        }
        val root = factory.newDocumentBuilder().parse(InputSource(StringReader(xml))).documentElement
        if (root.localName == "svg") return xml
        require(root.localName == "vector") { "Only Android vector and SVG are supported" }
        require(root.a("tint").isEmpty()) { "Tint is not supported" }
        val w = root.n("viewportWidth"); val h = root.n("viewportHeight")
        require(w > 0 && h > 0) { "Invalid viewport" }
        var clips = 0
        fun walk(e: Element): String = buildString {
            var opened = 0
            for (c in children(e)) when(c.localName) {
                "group" -> {
                    val x=c.n("pivotX"); val y=c.n("pivotY")
                    append("<g transform=\"translate(${x+c.n("translateX")} ${y+c.n("translateY")}) rotate(${c.n("rotation")}) scale(${c.n("scaleX",1.0)} ${c.n("scaleY",1.0)}) translate(${-x} ${-y})\">")
                    append(walk(c)); append("</g>")
                }
                "path" -> {
                    require(children(c).isEmpty()) { "Gradients are not supported" }
                    require(c.n("trimPathStart")==0.0 && c.n("trimPathEnd",1.0)==1.0 && c.n("trimPathOffset")==0.0) { "Trimmed paths are not supported" }
                    append("<path d=\"${esc(c.a("pathData"))}\" fill-rule=\"${if(c.a("fillType")=="evenOdd") "evenodd" else "nonzero"}\"")
                    for (p in listOf("fill","stroke")) {
                        val (color,alpha)=paint(c.a(p+"Color","transparent"))
                        append(" $p=\"$color\" $p-opacity=\"${alpha*c.n(p+"Alpha",1.0)}\"")
                    }
                    append(" stroke-width=\"${c.n("strokeWidth")}\" stroke-linecap=\"${esc(c.a("strokeLineCap","butt"))}\" stroke-linejoin=\"${esc(c.a("strokeLineJoin","miter"))}\" stroke-miterlimit=\"${c.n("strokeMiterLimit",4.0)}\"/>")
                }
                "clip-path" -> {
                    val id="clip${++clips}"
                    append("<defs><clipPath id=\"$id\"><path d=\"${esc(c.a("pathData"))}\" clip-rule=\"${if(c.a("fillType")=="evenOdd") "evenodd" else "nonzero"}\"/></clipPath></defs><g clip-path=\"url(#$id)\">")
                    opened++
                }
                else -> error("Unsupported element: ${c.localName}")
            }
            repeat(opened) { append("</g>") }
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"$w\" height=\"$h\" viewBox=\"0 0 $w $h\"><g opacity=\"${root.n("alpha",1.0)}\">${walk(root)}</g></svg>"
    }
}
