package app.androidxml.viewer

import androidx.compose.foundation.HorizontalScrollbar
import androidx.compose.foundation.Image
import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.*
import androidx.compose.ui.input.key.*
import androidx.compose.ui.res.painterResource
import app.androidxml.viewer.layout.ComponentState
import app.androidxml.viewer.layout.LayoutOptions
import app.androidxml.viewer.layout.LayoutPreview
import app.androidxml.viewer.platform.chooseDirectory
import app.androidxml.viewer.platform.chooseDocuments
import app.androidxml.viewer.platform.chooseExport
import app.androidxml.viewer.platform.copyImage
import app.androidxml.viewer.platform.registerDesktopFiles
import app.androidxml.viewer.resources.nearestResourceRoot
import app.androidxml.viewer.xml.XmlKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.awt.image.BufferedImage
import java.io.File
import java.net.URLClassLoader
import java.util.prefs.Preferences
import javax.imageio.ImageIO

private const val APP_NAME = "Android XML Viewer"

fun main(args: Array<String>) {
    when (args.firstOrNull()) {
        "--layout-worker" -> {
            require(args.size == 3)
            System.setProperty("java.awt.headless", "true")
            val libraries = File(args[1], "lib").listFiles().orEmpty().filter { it.extension == "jar" }
                .sortedBy(File::getName).map { it.toURI().toURL() }.toTypedArray()
            URLClassLoader(libraries, ClassLoader.getPlatformClassLoader()).use { loader ->
                Thread.currentThread().contextClassLoader = loader
                loader.loadClass("app.androidxml.viewer.layout.WorkerKt")
                    .getMethod("main", Array<String>::class.java).invoke(null, args.drop(1).toTypedArray())
            }
        }
        "--smoke-render" -> {
            require(args.size == 3) { "Usage: --smoke-render <input XML> <output PNG>" }
            val preview = loadPreview(File(args[1]), layoutEngine(), LayoutOptions(), emptyList())
            check(preview.png != null) { preview.diagnostics.joinToString("\n") }
            File(args[2]).writeBytes(preview.png)
        }
        else -> launchViewer(args.map { path ->
            if (path.startsWith("file:/")) runCatching { File(java.net.URI(path)) }.getOrElse { File(path) } else File(path)
        })
    }
}

private fun layoutEngine(): LayoutPreview {
    val appResources = System.getProperty("compose.application.resources.dir")
    val bundle = File(appResources ?: System.getProperty("xmlviewer.resources", "desktop-app/build/distribution-resources/common"))
        .resolve("layout-engine")
    return LayoutPreview(bundle, System.getProperty("jpackage.app-path"))
}

private enum class ViewMode(val label: String) { PREVIEW("Preview"), SOURCE("XML Source"), SPLIT("Split") }

private fun launchViewer(arguments: List<File>) = application {
    val preferences = remember { Preferences.userRoot().node("app/androidxml/viewer") }
    val tabs = remember { mutableStateListOf<File>() }
    val recent = remember {
        mutableStateListOf<File>().apply {
            repeat(12) { index -> preferences.get("recent.$index", "").takeIf(String::isNotBlank)?.let { add(File(it)) } }
        }
    }
    val extraRoots = remember { mutableStateListOf<File>() }
    var active by remember { mutableStateOf<File?>(null) }
    var project by remember { mutableStateOf<File?>(null) }
    var mode by remember { mutableStateOf(runCatching { ViewMode.valueOf(preferences.get("mode", "PREVIEW")) }.getOrDefault(ViewMode.PREVIEW)) }
    var darkUi by remember { mutableStateOf(preferences.getBoolean("dark", false)) }
    var treeWidth by remember { mutableStateOf(preferences.getFloat("treeWidth", 246f).coerceIn(140f, 480f)) }
    var splitRatio by remember { mutableStateOf(preferences.getFloat("splitRatio", 0.5f).coerceIn(0.22f, 0.78f)) }
    var diagnosticsHeight by remember { mutableStateOf(preferences.getFloat("diagnosticsHeight", 112f).coerceIn(70f, 300f)) }
    var revision by remember { mutableStateOf(0) }
    var options by remember { mutableStateOf(LayoutOptions()) }
    var zoom by remember { mutableStateOf<Float?>(null) }
    var checkerboard by remember { mutableStateOf(preferences.getBoolean("checkerboard", true)) }
    var output by remember { mutableStateOf(PreviewData()) }
    var image by remember { mutableStateOf<ImageBitmap?>(null) }
    var exportDialog by remember { mutableStateOf(false) }
    var previewDialog by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("") }
    var searched by remember { mutableStateOf("") }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val engine = remember { layoutEngine() }
    val scope = rememberCoroutineScope()

    fun saveRecent() {
        repeat(12) { index -> preferences.put("recent.$index", recent.getOrNull(index)?.path.orEmpty()) }
    }
    fun open(entries: List<File>) {
        for (entry in entries) {
            val file = runCatching { entry.canonicalFile }.getOrElse { entry.absoluteFile }
            if (file.isDirectory) {
                project = file
                continue
            }
            if (file !in tabs) tabs.add(file)
            if (active == file) revision++
            active = file
            if (project?.let { file.toPath().startsWith(it.toPath()) } != true) {
                project = nearestResourceRoot(file) ?: file.parentFile
            }
            recent.remove(file)
            recent.add(0, file)
            if (recent.size > 12) recent.removeAt(recent.lastIndex)
        }
        saveRecent()
    }
    fun close(file: File) {
        val index = tabs.indexOf(file)
        tabs.remove(file)
        if (active == file) active = tabs.getOrNull(index) ?: tabs.lastOrNull()
    }
    fun cancelRender() {
        job?.cancel()
        job = null
        busy = false
        phase = ""
        status = "Rendering cancelled."
    }

    LaunchedEffect(Unit) { open(arguments) }
    LaunchedEffect(mode, darkUi, treeWidth, splitRatio, diagnosticsHeight, checkerboard) {
        delay(180)
        preferences.put("mode", mode.name)
        preferences.putBoolean("dark", darkUi)
        preferences.putFloat("treeWidth", treeWidth)
        preferences.putFloat("splitRatio", splitRatio)
        preferences.putFloat("diagnosticsHeight", diagnosticsHeight)
        preferences.putBoolean("checkerboard", checkerboard)
    }
    val roots = extraRoots.toList()
    LaunchedEffect(active, roots) {
        val file = active ?: return@LaunchedEffect
        watchPreviewInputs(file, roots).collectLatest {
            delay(180)
            revision++
        }
    }
    LaunchedEffect(active, revision, options, roots) {
        output = PreviewData()
        image = null
        val file = active ?: return@LaunchedEffect
        status = ""
        val request = launch {
            phase = "Reading XML"
            busy = true
            try {
                val renderScope = this
                val result = runInterruptible(Dispatchers.IO) {
                    loadPreview(file, engine, options, roots) { document ->
                        renderScope.launch {
                            output = document
                            phase = "Loading resources and rendering"
                        }
                    }
                }
                phase = "Updating preview"
                output = result
                image = withContext(Dispatchers.Default) {
                    result.png?.let { SkiaImage.makeFromEncoded(it).use { decoded -> decoded.toComposeImageBitmap() } }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (failure: Exception) {
                output = output.copy(diagnostics = output.diagnostics + (failure.message ?: failure.javaClass.simpleName))
            } finally {
                busy = false
                phase = ""
            }
        }
        job = request
        request.join()
    }

    val windowState = rememberWindowState(
        width = preferences.getInt("width", 1160).dp,
        height = preferences.getInt("height", 790).dp,
    )
    LaunchedEffect(windowState.size) {
        delay(180)
        preferences.putInt("width", windowState.size.width.value.toInt().coerceAtLeast(640))
        preferences.putInt("height", windowState.size.height.value.toInt().coerceAtLeast(420))
    }
    Window(
        onCloseRequest = ::exitApplication,
        title = active?.let { "$APP_NAME — ${it.name}" } ?: APP_NAME,
        state = windowState,
        icon = painterResource("app.png"),
    ) {
        val frame = window
        val density = LocalDensity.current.density
        DisposableEffect(frame) {
            val registration = registerDesktopFiles(frame, ::open)
            onDispose { registration.close() }
        }

        fun openDialog() = open(chooseDocuments(frame))
        fun openFolder() = chooseDirectory(frame, "Open Project Folder", project)?.let { open(listOf(it)) }
        fun exportSvg() {
            val svg = output.svg ?: return
            val name = active?.nameWithoutExtension ?: "preview"
            val file = chooseExport(frame, name, "svg") ?: return
            scope.launch {
                status = withContext(Dispatchers.IO) {
                    runCatching { file.writeText(svg); "Exported ${file.name}" }.getOrElse { it.message.orEmpty() }
                }
            }
        }
        fun copy() {
            val bytes = output.png ?: return
            scope.launch {
                status = try {
                    val result = withContext(Dispatchers.IO) { ImageIO.read(bytes.inputStream()) }
                    copyImage(result)
                    "Image copied to clipboard."
                } catch (error: Exception) {
                    error.message ?: "Clipboard is unavailable."
                }
            }
        }

        MenuBar {
            Menu("File") {
                Item("Open Files…", onClick = ::openDialog, shortcut = KeyShortcut(Key.O, ctrl = true))
                Item("Open Project Folder…", onClick = { openFolder() })
                Menu("Open Recent", enabled = recent.isNotEmpty()) {
                    recent.forEach { file -> Item(file.path, onClick = { open(listOf(file)) }) }
                }
                Separator()
                Item("Reload", enabled = active != null, onClick = { revision++ }, shortcut = KeyShortcut(Key.R, ctrl = true))
                Item("Close Tab", enabled = active != null, onClick = { active?.let(::close) }, shortcut = KeyShortcut(Key.W, ctrl = true))
                Separator()
                Item("Export PNG…", enabled = output.png != null, onClick = { exportDialog = true })
                Item("Export SVG…", enabled = output.svg != null, onClick = ::exportSvg)
                Item("Copy Image", enabled = output.png != null, onClick = ::copy)
            }
            Menu("View") {
                ViewMode.entries.forEach { value ->
                    RadioButtonItem(value.label, selected = mode == value, onClick = { mode = value })
                }
                Separator()
                Item("Fit to Window", onClick = { zoom = null })
                Item("Actual Size", onClick = { zoom = 1f })
                CheckboxItem("Checkerboard", checked = checkerboard, onCheckedChange = { checkerboard = it })
                CheckboxItem("Dark App Theme", checked = darkUi, onCheckedChange = { darkUi = it })
            }
            Menu("Android") {
                Item("Preview Settings…", onClick = { previewDialog = true })
                Item("Add Resource Directory…", onClick = {
                    chooseDirectory(frame, "Add Android Resource Directory", project)?.let { if (it !in extraRoots) extraRoots.add(it) }
                })
                Menu("Remove Resource Directory", enabled = extraRoots.isNotEmpty()) {
                    extraRoots.forEach { root -> Item(root.path, onClick = { extraRoots.remove(root) }) }
                }
            }
        }

        MaterialTheme(
            colors = if (darkUi) darkColors(primary = Color(0xff92cbff), background = Color(0xff171d25), surface = Color(0xff1f2732))
            else lightColors(primary = Color(0xff155b93), background = Color(0xffedf2f7), surface = Color(0xfffafcff)),
        ) {
            Surface(color = MaterialTheme.colors.background) {
                Column(Modifier.fillMaxSize()) {
                    Surface(color = MaterialTheme.colors.surface) {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            TextButton(onClick = ::openDialog) { Text("Open") }
                            TextButton(onClick = { revision++ }, enabled = active != null) { Text("Reload") }
                            Divider(Modifier.height(22.dp).width(1.dp))
                            ViewMode.entries.forEach { value ->
                                if (mode == value) Button(onClick = { mode = value }, elevation = null) { Text(value.label) }
                                else TextButton(onClick = { mode = value }) { Text(value.label) }
                            }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = { zoom = ((zoom ?: 1f) / 1.25f).coerceAtLeast(.1f) }, enabled = image != null) { Text("−") }
                            TextButton(onClick = { zoom = if (zoom == null) 1f else null }, enabled = image != null) {
                                Text(zoom?.let { "${(it * 100).toInt()}%" } ?: "Fit")
                            }
                            TextButton(onClick = { zoom = ((zoom ?: 1f) * 1.25f).coerceAtMost(8f) }, enabled = image != null) { Text("+") }
                            TextButton(onClick = { previewDialog = true }) { Text("Android settings") }
                        }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()) else Divider()
                    Row(Modifier.weight(1f).fillMaxWidth()) {
                        ProjectPanel(project, active, { openFolder() }, { open(listOf(it)) }, Modifier.width(treeWidth.dp).fillMaxHeight())
                        ResizeHandle(vertical = true) { change -> treeWidth = (treeWidth + change / density).coerceIn(140f, 480f) }
                        Column(Modifier.weight(1f).fillMaxHeight()) {
                            if (tabs.isNotEmpty()) {
                                Surface {
                                    LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 4.dp)) {
                                        items(tabs, key = File::getPath) { file ->
                                            val selected = file == active
                                            Row(
                                                Modifier.selectable(selected, onClick = { active = file })
                                                    .background(if (selected) MaterialTheme.colors.primary.copy(alpha = .12f) else Color.Transparent)
                                                    .padding(start = 12.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                            ) {
                                                Text(file.name, maxLines = 1)
                                                TextButton(onClick = { close(file) }, modifier = Modifier.width(38.dp)) { Text("×") }
                                            }
                                        }
                                    }
                                }
                                Divider()
                            }
                            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                                val available = maxWidth
                                Row(Modifier.fillMaxSize()) {
                                    if (mode != ViewMode.SOURCE) {
                                        val previewModifier = if (mode == ViewMode.SPLIT) Modifier.width((available * splitRatio - 3.dp).coerceAtLeast(0.dp)) else Modifier.weight(1f)
                                        PreviewPanel(image, output, busy, checkerboard, zoom, active != null, previewModifier.fillMaxHeight())
                                    }
                                    if (mode == ViewMode.SPLIT) {
                                        ResizeHandle(vertical = true) { delta ->
                                            splitRatio = (splitRatio + delta / (available.value * density)).coerceIn(0.22f, 0.78f)
                                        }
                                    }
                                    if (mode != ViewMode.PREVIEW) {
                                        SourcePanel(output.source, searched, { searched = it }, Modifier.weight(1f).fillMaxHeight())
                                    }
                                }
                            }
                            ResizeHandle(vertical = false) { change -> diagnosticsHeight = (diagnosticsHeight - change / density).coerceIn(70f, 300f) }
                            DiagnosticsPanel(output.diagnostics, Modifier.height(diagnosticsHeight.dp).fillMaxWidth())
                        }
                    }
                    Surface {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                when {
                                    busy -> phase.ifBlank { "Rendering preview" }
                                    status.isNotBlank() -> status
                                    active != null -> "${output.kind.name.lowercase().replaceFirstChar(Char::uppercase)}  ·  ${active?.path}"
                                    else -> "Ready"
                                },
                                modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp,
                            )
                            if (busy) TextButton(onClick = ::cancelRender) { Text("Cancel") }
                            image?.let { Text("${it.width} × ${it.height}", fontSize = 12.sp) }
                        }
                    }
                }
            }
            if (previewDialog) {
                PreviewSettings(options, output.components, { previewDialog = false }) {
                    options = it
                    previewDialog = false
                }
            }
            if (exportDialog) {
                val bytes = output.png
                val current = active
                val currentKind = output.kind
                if (bytes != null && current != null) ExportSettings(image?.width ?: 1, image?.height ?: 1, { exportDialog = false }) { width, height, transparent ->
                    exportDialog = false
                    val target = chooseExport(frame, current.nameWithoutExtension, "png")
                    if (target != null) scope.launch {
                        status = "Exporting PNG…"
                        status = try {
                            runInterruptible(Dispatchers.IO) {
                                val exportBytes = if (transparent && currentKind == XmlKind.LAYOUT) {
                                    val result = engine.render(current, currentKind, options.copy(transparent = true), roots)
                                    checkNotNull(result.png) { result.diagnostics.joinToString("\n") }
                                } else bytes
                                val original = ImageIO.read(exportBytes.inputStream())
                                val scaled = BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB)
                                val graphics = scaled.createGraphics()
                                try {
                                    if (!transparent) {
                                        graphics.color = java.awt.Color.WHITE
                                        graphics.fillRect(0, 0, width, height)
                                    }
                                    graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BICUBIC)
                                    graphics.drawImage(original, 0, 0, width, height, null)
                                } finally {
                                    graphics.dispose()
                                }
                                check(ImageIO.write(scaled, "png", target))
                                "Exported ${target.name}"
                            }
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (error: Exception) {
                            error.message ?: "PNG export failed."
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResizeHandle(vertical: Boolean, change: (Float) -> Unit) {
    val callback by rememberUpdatedState(change)
    Box(
        (if (vertical) Modifier.fillMaxHeight().width(6.dp) else Modifier.fillMaxWidth().height(6.dp))
            .background(MaterialTheme.colors.onSurface.copy(alpha = .08f))
            .pointerInput(vertical) {
                detectDragGestures { pointer, movement ->
                    pointer.consume()
                    callback(if (vertical) movement.x else movement.y)
                }
            },
    )
}

@Composable
private fun ProjectPanel(project: File?, active: File?, openFolder: () -> Unit, open: (File) -> Unit, modifier: Modifier) {
    Surface(modifier) {
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Project files", Modifier.weight(1f), fontWeight = FontWeight.Medium)
                TextButton(onClick = openFolder) { Text("Folder…") }
            }
            if (project == null) {
                Text("Open a file or choose a project folder.", Modifier.padding(12.dp), fontSize = 13.sp)
            } else {
                Text(project.path, Modifier.padding(horizontal = 12.dp, vertical = 4.dp), maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 11.sp)
                Divider()
                val scroll = rememberScrollState()
                Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(vertical = 4.dp)) {
                    Children(project, active, 0, open)
                }
            }
        }
    }
}

@Composable
private fun Children(directory: File, active: File?, level: Int, open: (File) -> Unit) {
    val files by produceState(emptyList<File>(), directory, active) {
        value = withContext(Dispatchers.IO) {
            directory.listFiles().orEmpty().asSequence().filter {
                !it.name.startsWith('.') && !java.nio.file.Files.isSymbolicLink(it.toPath()) &&
                    (it.isDirectory || it.extension.equals("xml", true) || it.extension.equals("svg", true))
            }.sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() }).take(2500).toList()
        }
    }
    for (file in files) key(file) {
        var expanded by remember(file, active) { mutableStateOf(active?.toPath()?.startsWith(file.toPath()) == true) }
        val folder = file.isDirectory
        Text(
            (if (folder) if (expanded) "▾  " else "▸  " else "    ") + file.name,
            modifier = Modifier.fillMaxWidth()
                .background(if (file == active) MaterialTheme.colors.primary.copy(alpha = .12f) else Color.Transparent)
                .clickable { if (folder) expanded = !expanded else open(file) }
                .padding(start = (12 + 14 * level).dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (folder && expanded && level < 24) Children(file, active, level + 1, open)
    }
}

@Composable
private fun PreviewPanel(bitmap: ImageBitmap?, data: PreviewData, busy: Boolean, checkerboard: Boolean, zoom: Float?, hasFile: Boolean, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        if (checkerboard && bitmap != null) {
            val dark = !MaterialTheme.colors.isLight
            androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                val step = 16.dp.toPx()
                val subtle = if (dark) Color(0xff292f3a) else Color(0xffdce4ec)
                for (y in 0..(size.height / step).toInt()) {
                    for (x in y % 2..(size.width / step).toInt() step 2) {
                        drawRect(subtle, Offset(x * step, y * step), Size(step, step))
                    }
                }
            }
        }
        when {
            bitmap != null && zoom == null -> Image(bitmap, "Rendered XML", Modifier.fillMaxSize().padding(16.dp))
            bitmap != null -> {
                val scale = requireNotNull(zoom)
                val horizontal = rememberScrollState()
                val vertical = rememberScrollState()
                val density = LocalDensity.current.density
                Box(Modifier.fillMaxSize().padding(end = 11.dp, bottom = 11.dp).horizontalScroll(horizontal).verticalScroll(vertical)) {
                    Image(bitmap, "Rendered XML", Modifier.requiredSize((bitmap.width * scale / density).dp, (bitmap.height * scale / density).dp))
                }
                HorizontalScrollbar(rememberScrollbarAdapter(horizontal), Modifier.fillMaxWidth().align(Alignment.BottomCenter))
                VerticalScrollbar(rememberScrollbarAdapter(vertical), Modifier.fillMaxHeight().align(Alignment.CenterEnd))
            }
            data.rows.isNotEmpty() -> ValuesPanel(data.rows)
            busy -> CircularProgressIndicator()
            !hasFile -> Text("Open or drop an Android XML or SVG file.")
            data.diagnostics.isNotEmpty() -> Text("Preview unavailable. See Diagnostics.", Modifier.padding(16.dp))
            else -> Text("This document can be viewed in XML Source.", Modifier.padding(16.dp))
        }
    }
}

@Composable
private fun DiagnosticsPanel(messages: List<String>, modifier: Modifier) {
    Surface(modifier) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text("Diagnostics", fontWeight = FontWeight.Medium, fontSize = 13.sp)
            if (messages.isEmpty()) Text("No warnings", modifier = Modifier.padding(top = 5.dp), fontSize = 12.sp)
            else SelectionContainer {
                LazyColumn(Modifier.fillMaxSize()) {
                    items(messages) { Text(it, Modifier.padding(vertical = 2.dp), fontFamily = FontFamily.Monospace, fontSize = 12.sp) }
                }
            }
        }
    }
}
