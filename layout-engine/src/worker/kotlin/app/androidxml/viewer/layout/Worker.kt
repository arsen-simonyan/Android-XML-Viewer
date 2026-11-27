package app.androidxml.viewer.layout

import android.view.View
import android.view.ViewGroup
import android.widget.Checkable
import android.widget.FrameLayout
import app.androidxml.viewer.resources.stageResources
import app.androidxml.viewer.xml.XmlKind
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Environment
import app.cash.paparazzi.PaparazziSdk
import com.android.resources.Density
import com.android.resources.LayoutDirection
import com.android.resources.NightMode
import com.android.resources.ScreenOrientation
import com.android.resources.ScreenSize
import com.android.resources.TouchScreen
import com.android.resources.UiMode
import java.io.File
import java.util.Properties
import java.util.logging.Handler
import java.util.logging.Level
import java.util.logging.LogRecord
import java.util.logging.Logger
import javax.imageio.ImageIO
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    try {
        require(args.size == 2) { "Usage: WorkerKt <bundle directory> <request properties>" }
        configureLogging()
        render(File(args[0]), File(args[1]))
    } catch (failure: Throwable) {
        generateSequence(failure) { it.cause?.takeUnless { cause -> cause === it } }
            .take(6).map { it.message ?: it.javaClass.simpleName }.distinct().forEach(System.err::println)
        exitProcess(1)
    }
}

private fun render(bundle: File, request: File) {
    val work = request.absoluteFile.parentFile
    val input = Properties().apply { request.inputStream().use(::load) }
    fun property(key: String) = input.getProperty(key)
    val source = File(property("file"))
    val kind = XmlKind.valueOf(property("kind"))
    val isDrawable = kind == XmlKind.VECTOR || kind == XmlKind.DRAWABLE
    val roots = List(property("roots").toInt()) { File(property("root.$it")) }
    val layoutlib = bundle.resolve("layoutlib")
    val staged = stageResources(source, kind, roots, ANDROID_API, work, System.err::println)
    System.setProperty("paparazzi.layoutlib.runtime.root", layoutlib.resolve("runtime").absolutePath)
    System.setProperty("paparazzi.layoutlib.resources.root", layoutlib.resolve("framework").absolutePath)
    val width = property("width").toInt()
    val height = property("height").toInt()
    val dpi = property("dpi").toInt()
    val tv = property("tv").toBoolean()
    val landscape = property("landscape").toBoolean()
    val dark = property("dark").toBoolean()
    val rtl = property("rtl").toBoolean()
    val transparent = property("transparent").toBoolean() || isDrawable
    val constraints = layoutlib.resolve("constraintlayout/res").takeIf(File::isDirectory)
    val state = ComponentState.valueOf(property("state"))
    val packageName = "app.androidxml.preview"
    val requestedTheme = property("theme").trim()
    val baseTheme = when {
        requestedTheme.startsWith("@android:style/") -> "android:" + requestedTheme.removePrefix("@android:style/")
        requestedTheme.isNotEmpty() -> requestedTheme.removePrefix("@style/")
        dark -> "android:Theme.Material.NoActionBar.Fullscreen"
        else -> "android:Theme.Material.Light.NoActionBar.Fullscreen"
    }
    require(baseTheme.matches(Regex("(?:android:)?[a-zA-Z0-9_.]+"))) { "Invalid Android theme name." }
    val theme = if (transparent) {
        val values = staged.local.first().resolve("values").apply { mkdirs() }
        val parent = if (baseTheme.startsWith("android:")) "@android:style/" + baseTheme.removePrefix("android:") else "@style/$baseTheme"
        val name = "${staged.entry}_transparent"
        values.resolve("export_theme.xml").writeText("""
            <resources><style name="$name" parent="$parent">
                <item name="android:windowBackground">@android:color/transparent</item>
            </style></resources>
        """.trimIndent())
        name
    } else baseTheme
    val sdk = PaparazziSdk(
        environment = Environment(
            appTestDir = work.absolutePath,
            packageName = packageName,
            compileSdkVersion = ANDROID_API,
            resourcePackageNames = if (constraints != null) listOf("androidx.constraintlayout.widget") else emptyList(),
            localResourceDirs = staged.local.map(File::getAbsolutePath),
            moduleResourceDirs = staged.modules.map(File::getAbsolutePath),
            libraryResourceDirs = listOfNotNull(constraints?.absolutePath),
            allModuleAssetDirs = emptyList(),
            libraryAssetDirs = emptyList(),
        ),
        deviceConfig = DeviceConfig(
            screenWidth = width,
            screenHeight = height,
            xdpi = dpi,
            ydpi = dpi,
            density = requireNotNull(Density.getEnum(dpi)) { "Unsupported screen density $dpi" },
            orientation = if (landscape) ScreenOrientation.LANDSCAPE else ScreenOrientation.PORTRAIT,
            uiMode = if (tv) UiMode.TELEVISION else UiMode.NORMAL,
            touchScreen = if (tv) TouchScreen.NOTOUCH else TouchScreen.FINGER,
            softButtons = false,
            size = if (minOf(width, height) * 160 / dpi >= 600) ScreenSize.LARGE else ScreenSize.NORMAL,
            locale = property("locale").takeIf(String::isNotBlank)?.let {
                if ('-' in it && !it.startsWith("b+")) "b+" + it.replace('-', '+') else it
            },
            nightMode = if (dark) NightMode.NIGHT else NightMode.NOTNIGHT,
            layoutDirection = if (rtl) LayoutDirection.RTL else LayoutDirection.LTR,
            fontScale = property("fontScale").toFloat().coerceIn(0.5f, 3f),
        ),
        theme = theme,
        appCompatEnabled = false,
        supportsRtl = true,
        useDeviceResolution = true,
        onNewFrame = { check(ImageIO.write(it, "png", work.resolve("preview.png"))) },
    )
    sdk.setup()
    sdk.prepare()
    try {
        val layoutId = sdk.resources.getIdentifier(staged.entry, "layout", packageName)
        check(layoutId != 0) { "The preview layout resource was not found." }
        val parent = FrameLayout(sdk.context)
        val inflated = if (staged.merge) {
            sdk.layoutInflater.inflate(layoutId, parent, true)
            parent
        } else sdk.layoutInflater.inflate(layoutId, parent, false)
        val view = if (isDrawable) object : View(sdk.context) {
            override fun onCreateDrawableState(extraSpace: Int): IntArray = drawableStates(state)
        }.apply {
            layoutParams = inflated.layoutParams
            background = inflated.background
            inflated.background = null
            refreshDrawableState()
        } else inflated
        if (rtl) view.layoutDirection = View.LAYOUT_DIRECTION_RTL
        val views = descendants(view)
        work.resolve("components.txt").writeText(views.mapIndexed { index, descendant ->
            val id = if (descendant.id == View.NO_ID) "" else runCatching {
                " #" + descendant.resources.getResourceEntryName(descendant.id)
            }.getOrDefault("")
            "${index + 1}. ${descendant.javaClass.simpleName}$id"
        }.joinToString("\n"))
        val target = views.getOrElse(property("component").toInt()) { view }
        if (!isDrawable) when (state) {
            ComponentState.Normal -> Unit
            ComponentState.Focused -> {
                target.isFocusableInTouchMode = true
                target.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(view: View) { view.requestFocus() }
                    override fun onViewDetachedFromWindow(view: View) = Unit
                })
                target.requestFocus()
            }
            ComponentState.Selected -> target.isSelected = true
            ComponentState.Pressed -> target.isPressed = true
            ComponentState.Disabled -> target.isEnabled = false
            ComponentState.Checked -> if (target is Checkable) target.isChecked = true
                else System.err.println("The selected component is not checkable.")
        }
        sdk.snapshot(view)
    } finally {
        sdk.teardown()
    }
}

private fun descendants(root: View): List<View> = buildList {
    add(root)
    if (root is ViewGroup) for (index in 0 until root.childCount) addAll(descendants(root.getChildAt(index)))
}

private fun drawableStates(state: ComponentState): IntArray = when (state) {
    ComponentState.Normal -> intArrayOf(android.R.attr.state_enabled)
    ComponentState.Focused -> intArrayOf(android.R.attr.state_enabled, android.R.attr.state_focused)
    ComponentState.Selected -> intArrayOf(android.R.attr.state_enabled, android.R.attr.state_selected)
    ComponentState.Pressed -> intArrayOf(android.R.attr.state_enabled, android.R.attr.state_pressed)
    ComponentState.Disabled -> intArrayOf()
    ComponentState.Checked -> intArrayOf(android.R.attr.state_enabled, android.R.attr.state_checked)
}

private fun configureLogging() {
    val logger = Logger.getLogger("")
    logger.handlers.forEach(logger::removeHandler)
    logger.level = Level.WARNING
    logger.addHandler(object : Handler() {
        override fun publish(record: LogRecord) {
            val message = record.message ?: return
            if (!record.loggerName.startsWith("app.cash.paparazzi.internal.resources.base.BasicStyleResourceItem")) {
                System.err.println(message)
            }
        }
        override fun flush() = Unit
        override fun close() = Unit
    })
}
