package app.androidxml.viewer.layout

import app.androidxml.viewer.xml.XmlKind
import java.io.File
import java.nio.file.Files
import java.util.Properties
import java.util.concurrent.TimeUnit

const val ANDROID_API = 36

enum class ComponentState { Normal, Focused, Selected, Pressed, Disabled, Checked }

data class PreviewDevice(val width: Int, val height: Int, val dpi: Int, val tv: Boolean = false) {
    init {
        require(width in 1..4096 && height in 1..4096 && dpi in supportedDensities)
    }

    fun orient(landscape: Boolean): PreviewDevice {
        val short = minOf(width, height)
        val long = maxOf(width, height)
        return if (landscape) copy(width = long, height = short) else copy(width = short, height = long)
    }
}

val supportedDensities = listOf(120, 140, 160, 180, 200, 213, 220, 240, 260, 280, 300, 320, 340, 360, 400, 420, 440, 450, 480, 560, 600, 640)
val deviceProfiles = linkedMapOf(
    "Android Phone" to PreviewDevice(1080, 1920, 480),
    "Android Tablet" to PreviewDevice(1600, 2560, 320),
    "Android TV HD" to PreviewDevice(1280, 720, 160, true),
    "Android TV Full HD" to PreviewDevice(1920, 1080, 240, true),
    "Android TV 4K" to PreviewDevice(3840, 2160, 320, true),
)

data class LayoutOptions(
    val device: PreviewDevice = deviceProfiles.getValue("Android Phone"),
    val dark: Boolean = false,
    val projectTheme: String = "",
    val locale: String = "",
    val fontScale: Float = 1f,
    val rtl: Boolean = false,
    val landscape: Boolean = device.width > device.height,
    val state: ComponentState = ComponentState.Normal,
    val component: Int = 0,
    val transparent: Boolean = false,
)

data class LayoutResult(val png: ByteArray?, val diagnostics: List<String>, val components: List<String>)

class LayoutPreview(private val bundle: File, private val packagedLauncher: String? = null) {
    fun render(file: File, kind: XmlKind, options: LayoutOptions, extraResources: List<File> = emptyList()): LayoutResult {
        check(bundle.resolve("layoutlib/runtime/build.prop").isFile) { "The bundled Layoutlib runtime could not be found." }
        val work = Files.createTempDirectory("android-xml-viewer-").toFile()
        var child: Process? = null
        try {
            val request = work.resolve("request.properties")
            val properties = Properties().apply {
                setProperty("file", file.absolutePath)
                setProperty("kind", kind.name)
                setProperty("width", options.device.width.toString())
                setProperty("height", options.device.height.toString())
                setProperty("dpi", options.device.dpi.toString())
                setProperty("tv", options.device.tv.toString())
                setProperty("dark", options.dark.toString())
                setProperty("theme", options.projectTheme)
                setProperty("locale", options.locale)
                setProperty("fontScale", options.fontScale.toString())
                setProperty("rtl", options.rtl.toString())
                setProperty("landscape", options.landscape.toString())
                setProperty("state", options.state.name)
                setProperty("component", options.component.toString())
                setProperty("transparent", options.transparent.toString())
                setProperty("roots", extraResources.size.toString())
                extraResources.forEachIndexed { index, root -> setProperty("root.$index", root.absolutePath) }
            }
            request.outputStream().use { properties.store(it, null) }
            val log = work.resolve("worker.log")
            child = ProcessBuilder(workerCommand(bundle) + request.absolutePath).apply {
                redirectErrorStream(true)
                redirectOutput(log)
                environment().remove("ANDROID_HOME")
                environment().remove("ANDROID_SDK_ROOT")
                environment().remove("JAVA_TOOL_OPTIONS")
                environment().remove("JDK_JAVA_OPTIONS")
                environment().remove("_JAVA_OPTIONS")
                environment().remove("_JPACKAGE_LAUNCHER")
                directory(work)
            }.start()
            if (!child.waitFor(75, TimeUnit.SECONDS)) return LayoutResult(null, listOf("Android rendering timed out."), emptyList())
            val png = work.resolve("preview.png").takeIf(File::isFile)?.readBytes()
            val diagnostics = log.inputStream().use { it.readNBytes(32_768).decodeToString() }
                .lineSequence().filter(String::isNotBlank).take(80).toMutableList()
            if (child.exitValue() != 0 && diagnostics.isEmpty()) diagnostics += "Android renderer exited with status ${child.exitValue()}."
            if (png == null && diagnostics.isEmpty()) diagnostics += "Android renderer produced no image."
            val views = work.resolve("components.txt").takeIf(File::isFile)?.readLines().orEmpty()
            return LayoutResult(png, diagnostics, views)
        } finally {
            val worker = child
            if (worker != null && worker.isAlive) {
                worker.destroyForcibly()
                // Cancellation can interrupt waitFor. Give the child a chance to release files before deleting them.
                val interrupted = Thread.interrupted()
                try {
                    worker.waitFor(3, TimeUnit.SECONDS)
                } finally {
                    if (interrupted) Thread.currentThread().interrupt()
                }
            }
            work.deleteRecursively()
        }
    }

    private fun workerCommand(bundle: File): List<String> {
        if (packagedLauncher != null) return listOf(packagedLauncher, "--layout-worker", bundle.absolutePath)
        val java = if (System.getProperty("os.name").startsWith("Windows")) "java.exe" else "java"
        return listOf(
            File(System.getProperty("java.home"), "bin/$java").absolutePath,
            "-Xmx768m", "-Djava.awt.headless=true", "-Djdk.attach.allowAttachSelf=true", "-XX:+EnableDynamicAgentLoading",
            "-cp", bundle.resolve("lib").absolutePath + File.separator + "*",
            "app.androidxml.viewer.layout.WorkerKt", bundle.absolutePath,
        )
    }
}
