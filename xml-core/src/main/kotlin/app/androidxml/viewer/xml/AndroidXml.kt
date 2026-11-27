package app.androidxml.viewer.xml

import org.w3c.dom.Document
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.InputStream
import java.io.StringReader
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

enum class XmlKind { VECTOR, DRAWABLE, LAYOUT, VALUES, MENU, SVG, UNKNOWN }

const val ANDROID_NAMESPACE = "http://schemas.android.com/apk/res/android"
const val MAX_XML_BYTES = 10_000_000L

private val drawableTags = setOf(
    "shape", "selector", "layer-list", "inset", "ripple", "gradient", "bitmap",
    "animated-vector", "animated-selector", "animation-list", "rotate", "scale", "clip", "level-list",
)
private val widgetTags = setOf(
    "AbsoluteLayout", "AdapterViewFlipper", "AnalogClock", "AutoCompleteTextView", "Button", "CalendarView",
    "CheckBox", "CheckedTextView", "Chronometer", "DatePicker", "EditText", "ExpandableListView",
    "FrameLayout", "GridLayout", "GridView", "HorizontalScrollView", "ImageButton", "ImageSwitcher",
    "ImageView", "LinearLayout", "ListView", "MultiAutoCompleteTextView", "NumberPicker", "ProgressBar",
    "QuickContactBadge", "RadioButton", "RadioGroup", "RatingBar", "RelativeLayout", "ScrollView",
    "SearchView", "SeekBar", "Space", "Spinner", "StackView", "Switch", "TabHost", "TabWidget",
    "TableLayout", "TableRow", "TextClock", "TextSwitcher", "TextView", "TimePicker", "ToggleButton",
    "ViewAnimator", "ViewFlipper", "ViewSwitcher", "ZoomControls",
)
private val viewTags = setOf("View", "ViewGroup", "ViewStub", "SurfaceView", "TextureView")
val suppliedAndroidXViews = setOf("androidx.constraintlayout.widget.ConstraintLayout", "androidx.constraintlayout.widget.Guideline", "androidx.constraintlayout.widget.Barrier")

fun isFrameworkView(name: String): Boolean = when {
    name.startsWith("android.widget.") -> name.removePrefix("android.widget.") in widgetTags
    name.startsWith("android.view.") -> name.removePrefix("android.view.") in viewTags
    else -> name in widgetTags || name in viewTags
}

fun Element.children(): List<Element> = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

fun parseXml(source: String): Document = parse(InputSource(StringReader(source)))
fun parseXml(source: InputStream): Document = parse(InputSource(source))

private fun parse(source: InputSource): Document {
    val builder = DocumentBuilderFactory.newDefaultInstance().apply {
        isNamespaceAware = true
        isXIncludeAware = false
        isExpandEntityReferences = false
        setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        setFeature("http://xml.org/sax/features/external-general-entities", false)
        setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "")
        setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "")
        setAttribute("jdk.xml.maxElementDepth", "256")
    }.newDocumentBuilder()
    builder.setErrorHandler(DefaultHandler())
    return builder.parse(source)
}

fun classify(root: Element, parentDirectory: String? = null): XmlKind = when (val tag = root.localName) {
    "vector" -> XmlKind.VECTOR
    "svg" -> XmlKind.SVG
    "resources" -> XmlKind.VALUES
    "menu" -> XmlKind.MENU
    "selector" -> if (root.children().any { it.hasAttributeNS(ANDROID_NAMESPACE, "color") } ||
        parentDirectory?.substringBefore('-') == "color"
    ) XmlKind.VALUES else XmlKind.DRAWABLE
    in drawableTags -> XmlKind.DRAWABLE
    "include", "merge", "view", "fragment" -> XmlKind.LAYOUT
    else -> if (isFrameworkView(tag) || tag in suppliedAndroidXViews ||
        root.hasAttributeNS(ANDROID_NAMESPACE, "layout_width")
    ) XmlKind.LAYOUT else XmlKind.UNKNOWN
}

data class ValueRow(val type: String, val name: String, val value: String)

fun valuesRows(root: Element): List<ValueRow> {
    if (root.localName == "selector") {
        return root.children().map { item ->
            val attributes = item.attributes
            val state = (0 until attributes.length).map { attributes.item(it) }
                .filter { it.localName.startsWith("state_") }
                .joinToString { "${it.localName.removePrefix("state_")}=${it.nodeValue}" }
            ValueRow("color", state.ifEmpty { "Default" }, item.getAttributeNS(ANDROID_NAMESPACE, "color"))
        }
    }
    return root.children().flatMap { item ->
        val type = if (item.localName == "item") item.getAttribute("type") else item.localName
        val name = item.getAttribute("name")
        val nested = item.children()
        if (nested.isEmpty() || type == "string") listOf(ValueRow(type, name, item.textContent.trim()))
        else buildList {
            item.getAttribute("parent").takeIf(String::isNotEmpty)?.let { add(ValueRow(type, "$name · parent", it)) }
            nested.forEachIndexed { index, child ->
                add(ValueRow(type, "$name · ${child.getAttribute("name").ifEmpty { (index + 1).toString() }}", child.textContent.trim()))
            }
        }
    }
}
