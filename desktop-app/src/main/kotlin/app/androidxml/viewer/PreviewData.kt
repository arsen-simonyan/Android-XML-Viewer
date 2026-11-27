package app.androidxml.viewer

import app.androidxml.viewer.drawable.DrawablePreview
import app.androidxml.viewer.layout.LayoutOptions
import app.androidxml.viewer.layout.LayoutPreview
import app.androidxml.viewer.resources.nearestResourceRoot
import app.androidxml.viewer.xml.MAX_XML_BYTES
import app.androidxml.viewer.xml.ValueRow
import app.androidxml.viewer.xml.XmlKind
import app.androidxml.viewer.xml.children
import app.androidxml.viewer.xml.classify
import app.androidxml.viewer.xml.parseXml
import app.androidxml.viewer.xml.valuesRows
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.isActive
import java.io.File
import java.nio.file.FileSystems
import java.nio.file.StandardWatchEventKinds.ENTRY_CREATE
import java.nio.file.StandardWatchEventKinds.ENTRY_DELETE
import java.nio.file.StandardWatchEventKinds.ENTRY_MODIFY
import java.util.concurrent.TimeUnit

data class PreviewData(
    val source: String = "",
    val kind: XmlKind = XmlKind.UNKNOWN,
    val png: ByteArray? = null,
    val svg: String? = null,
    val rows: List<ValueRow> = emptyList(),
    val diagnostics: List<String> = emptyList(),
    val components: List<String> = emptyList(),
)

fun loadPreview(
    file: File,
    engine: LayoutPreview,
    options: LayoutOptions,
    roots: List<File>,
    readSource: (PreviewData) -> Unit = {},
): PreviewData {
    var data = PreviewData()
    try {
        val bytes = file.inputStream().use { it.readNBytes(MAX_XML_BYTES.toInt() + 1) }
        require(bytes.size <= MAX_XML_BYTES) { "File too large." }
        val doc = bytes.inputStream().use {
            val source = if (bytes.getOrNull(0) == 0xff.toByte() && bytes.getOrNull(1) == 0xfe.toByte() ||
                bytes.getOrNull(0) == 0xfe.toByte() && bytes.getOrNull(1) == 0xff.toByte()
            ) bytes.toString(Charsets.UTF_16) else bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
            data = PreviewData(source = source)
            readSource(data)
            parseXml(it)
        }
        val source = bytes.toString(runCatching { charset(doc.xmlEncoding ?: "UTF-8") }.getOrDefault(Charsets.UTF_8))
            .removePrefix("\uFEFF")
        val root = doc.documentElement
        val kind = classify(root, file.parentFile?.name)
        data = data.copy(source = source, kind = kind)
        readSource(data)
        when (kind) {
            XmlKind.VECTOR, XmlKind.SVG -> {
                val conversion = runCatching { DrawablePreview.toSvg(source) }
                if (conversion.isSuccess || kind == XmlKind.SVG) {
                    val svg = conversion.getOrThrow()
                    return data.copy(svg = svg, png = DrawablePreview.rasterize(svg))
                }
            }
            XmlKind.VALUES -> return data.copy(rows = valuesRows(root))
            XmlKind.MENU -> return data.copy(rows = menuRows(root))
            XmlKind.UNKNOWN -> return data
            else -> Unit
        }
        val result = engine.render(file, kind, options, roots)
        return data.copy(png = result.png, diagnostics = result.diagnostics, components = result.components)
    } catch (cancel: InterruptedException) {
        throw cancel
    } catch (error: Exception) {
        return data.copy(diagnostics = listOf(error.message ?: error.javaClass.simpleName))
    }
}

private fun menuRows(root: org.w3c.dom.Element, depth: Int = 0): List<ValueRow> =
    root.children().flatMap { item ->
        val attributes = app.androidxml.viewer.xml.ANDROID_NAMESPACE
        when (item.localName) {
            "item" -> listOf(ValueRow("Menu item", "  ".repeat(depth) + item.getAttributeNS(attributes, "id"),
                item.getAttributeNS(attributes, "title"))) + item.children().flatMap { menuRows(it, depth + 1) }
            else -> menuRows(item, depth)
        }
    }

fun watchPreviewInputs(file: File, extras: List<File>) = flow {
    FileSystems.getDefault().newWatchService().use { watcher ->
        val roots = (listOfNotNull(nearestResourceRoot(file)) + extras).map { it.absoluteFile }.distinct()
        fun register(directory: File) {
            runCatching { directory.toPath().register(watcher, ENTRY_CREATE, ENTRY_DELETE, ENTRY_MODIFY) }
        }
        val parent = file.absoluteFile.parentFile
        register(parent)
        for (root in roots) {
            register(root)
            root.listFiles().orEmpty().filter(File::isDirectory).forEach(::register)
        }
        while (currentCoroutineContext().isActive) {
            val key = watcher.poll(500, TimeUnit.MILLISECONDS) ?: continue
            val directory = (key.watchable() as java.nio.file.Path).toFile()
            var changed = false
            for (event in key.pollEvents()) {
                val name = event.context()?.toString()
                if (directory != parent || name == file.name || roots.any { directory.toPath().startsWith(it.toPath()) }) {
                    changed = true
                    if (event.kind() == ENTRY_CREATE && name != null && directory in roots) {
                        directory.resolve(name).takeIf(File::isDirectory)?.let(::register)
                    }
                }
            }
            key.reset()
            if (changed) emit(Unit)
        }
    }
}.flowOn(Dispatchers.IO)
