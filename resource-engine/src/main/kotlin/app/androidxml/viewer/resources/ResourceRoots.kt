package app.androidxml.viewer.resources

import app.androidxml.viewer.xml.MAX_XML_BYTES
import app.androidxml.viewer.xml.XmlKind
import app.androidxml.viewer.xml.children
import app.androidxml.viewer.xml.isFrameworkView
import app.androidxml.viewer.xml.parseXml
import app.androidxml.viewer.xml.suppliedAndroidXViews
import org.w3c.dom.Element
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS

fun nearestResourceRoot(file: File): File? = generateSequence(file.absoluteFile.parentFile) { it.parentFile }
    .firstOrNull { it.name == "res" && it.isDirectory }

private val directoryName = Regex("(?:anim|animator|color|drawable|font|interpolator|layout|menu|mipmap|transition|values|xml)(?:-[a-zA-Z0-9+]+)*")
private val resourceName = Regex("[a-z0-9_]+(?:\\.9)?\\.(?:xml|png|jpe?g|gif|webp|bmp|ttf|otf|ttc)")
private val dynamicTags = setOf("include", "merge", "requestFocus", "tag")
private val fileResourceTypes = setOf("anim", "animator", "drawable", "font", "interpolator", "layout", "menu", "mipmap", "raw", "transition", "xml")
private val externalResourceAttributes = setOf("layout", "drawable", "src", "font", "background", "foreground", "theme", "style", "icon")
private val externalPath = Regex("""(?:[a-zA-Z][a-zA-Z0-9+.-]*:|[/\\]).*""")

data class StagedResources(val local: List<File>, val modules: List<File>, val entry: String, val merge: Boolean)

/** Only staged files are supplied to the Android parsers. Source projects are never executed. */
fun stageResources(
    source: File,
    kind: XmlKind,
    extraRoots: List<File>,
    api: Int,
    work: File,
    warning: (String) -> Unit,
): StagedResources {
    val primary = nearestResourceRoot(source)?.canonicalFile
    val others = extraRoots.map(File::getCanonicalFile).distinct().filter { it != primary }
    val roots = listOfNotNull(primary) + others
    var totalBytes = 0L
    var totalFiles = 0
    var skipped = 0
    fun stageRoot(root: File, target: File): File {
        root.listFiles().orEmpty().filter { directoryName.matches(it.name) && Files.isDirectory(it.toPath(), NOFOLLOW_LINKS) }
            .filter { (it.name.substringAfterLast("-v", "").toIntOrNull() ?: 0) <= api }
            .sortedBy(File::getName).forEach { folder ->
                folder.listFiles().orEmpty().asSequence().filter {
                    resourceName.matches(it.name) && Files.isRegularFile(it.toPath(), NOFOLLOW_LINKS)
                }.sortedBy(File::getName).forEach { input ->
                    val size = input.length()
                    require(++totalFiles <= 20_000 && totalBytes + size <= 256L * 1024 * 1024) {
                        "Resource directories exceed the preview limit."
                    }
                    totalBytes += size
                    val output = target.resolve(folder.name).resolve(input.name)
                    try {
                        Files.newInputStream(input.toPath(), NOFOLLOW_LINKS).use { stream ->
                            val limit = if (input.extension == "xml") MAX_XML_BYTES else 64L * 1024 * 1024
                            require(size <= limit) { "Resource file is too large." }
                            val bytes = stream.readNBytes(limit.toInt() + 1)
                            require(bytes.size <= limit) { "Resource file is too large." }
                            if (input.extension == "xml") validate(bytes.inputStream().use(::parseXml).documentElement, folder.name)
                            output.parentFile.mkdirs()
                            output.writeBytes(bytes)
                        }
                    } catch (error: Exception) {
                        if (++skipped <= 20) warning("${folder.name}/${input.name}: ${error.message}")
                    }
                }
            }
        return target.apply { mkdirs() }
    }

    val staged = roots.mapIndexed { index, root -> stageRoot(root, work.resolve("resources-$index/res")) }
    if (skipped > 20) warning("${skipped - 20} additional resource files were skipped.")
    val entryRoot = work.resolve("entry/res")
    val entryLayout = entryRoot.resolve("layout").apply { mkdirs() }
    val entry = "xmlviewer_" + java.util.UUID.randomUUID().toString().replace("-", "")
    val sourceBytes = Files.newInputStream(source.toPath(), NOFOLLOW_LINKS).use { it.readNBytes(MAX_XML_BYTES.toInt() + 1) }
    require(sourceBytes.size <= MAX_XML_BYTES) { "XML file is too large." }
    val element = sourceBytes.inputStream().use(::parseXml).documentElement
    val merge: Boolean
    when (kind) {
        XmlKind.LAYOUT -> {
            validate(element, "layout")
            merge = element.localName == "merge"
            // An include tag needs a parent, so handle a standalone include as a one-child layout.
            if (element.localName == "include") {
                entryLayout.resolve("$entry.xml").writeText("<FrameLayout $frameAttributes>${fragment(element)}</FrameLayout>")
            } else entryLayout.resolve("$entry.xml").writeBytes(sourceBytes)
        }
        XmlKind.VECTOR, XmlKind.DRAWABLE -> {
            validate(element, "drawable")
            merge = false
            val output = entryRoot.resolve("drawable").apply { mkdirs() }.resolve("$entry.xml")
            if (element.localName == "gradient") output.writeText("<shape>${fragment(element)}</shape>")
            else output.writeBytes(sourceBytes)
            entryLayout.resolve("$entry.xml").writeText(
                """<View $frameAttributes android:background="@drawable/$entry"/>""",
            )
        }
        else -> error("This XML type does not use the Android renderer.")
    }
    val local = listOf(entryRoot) + if (primary != null) staged.take(1) else emptyList()
    return StagedResources(local, staged.drop(if (primary != null) 1 else 0), entry, merge)
}

private const val frameAttributes = """xmlns:android="http://schemas.android.com/apk/res/android" android:layout_width="match_parent" android:layout_height="match_parent" """

private fun fragment(element: Element): String {
    val transformer = javax.xml.transform.TransformerFactory.newDefaultInstance().newTransformer()
    transformer.setOutputProperty(javax.xml.transform.OutputKeys.OMIT_XML_DECLARATION, "yes")
    return java.io.StringWriter().also {
        transformer.transform(javax.xml.transform.dom.DOMSource(element), javax.xml.transform.stream.StreamResult(it))
    }.toString()
}

private fun validate(root: Element, folder: String) {
    val type = folder.substringBefore('-')
    val elements = ArrayDeque<Element>().apply { add(root) }
    while (elements.isNotEmpty()) {
        val element = elements.removeLast()
        val tag = element.localName
        val attributes = element.attributes
        for (index in 0 until attributes.length) {
            val attribute = attributes.item(index)
            require(attribute.localName != "onClick" && attribute.localName != "classLoader" &&
                attribute.namespaceURI != "http://www.w3.org/2001/XInclude"
            ) {
                "Executable XML attributes and external includes are disabled."
            }
            if (attribute.localName in externalResourceAttributes) {
                require(!externalPath.matches(attribute.nodeValue.trim())) { "External resource paths are disabled." }
            }
        }
        when (type) {
            "layout" -> {
                val view = if (tag == "view") element.getAttribute("class") else tag
                require(isFrameworkView(view) || view in suppliedAndroidXViews || tag in dynamicTags) {
                    "Unsupported View <$view>. Custom View code is disabled."
                }
            }
            "drawable", "mipmap", "color" -> require('.' !in tag && !element.hasAttribute("class")) {
                "Custom Drawable code is disabled."
            }
            "values" -> {
                val resourceType = if (tag == "item") element.getAttribute("type") else tag
                if (element.parentNode === root && resourceType in fileResourceTypes) {
                    require(element.textContent.trim().startsWith('@')) { "A $resourceType alias must reference an Android resource." }
                }
            }
        }
        elements.addAll(element.children())
    }
}
