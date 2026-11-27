package app.androidxml.viewer.layout

import app.androidxml.viewer.xml.XmlKind
import java.awt.image.BufferedImage
import java.io.File
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.test.*

class PngSmokeTest {
    private val engine = LayoutPreview(File(System.getProperty("xmlviewer.worker.bundle")))
    private val resources = File(System.getProperty("xmlviewer.samples"), "demo/res")
    private val options = LayoutOptions(device = PreviewDevice(260, 200, 160))
    private val surface = 0xff203552.toInt()
    private val card = 0xff46ab85.toInt()

    @Test fun rendersLayoutIncludeAndStringsInRealPixels() {
        val file = resources.resolve("layout/hello.xml")
        val standard = image(engine.render(file, XmlKind.LAYOUT, options))
        assertEquals(260, standard.width)
        assertEquals(200, standard.height)
        assertEquals(surface, standard.getRGB(5, 5))
        assertTrue(standard.count(card) > 3_000)
        assertTrue(standard.count(0xffffffff.toInt()) > 200)

        val nightAndRussian = image(engine.render(file, XmlKind.LAYOUT, options.copy(dark = true, locale = "ru-RU")))
        assertEquals(0xff241b35.toInt(), nightAndRussian.getRGB(5, 5))
        assertTrue(nightAndRussian.count(0xffffffff.toInt()) > 200)
        assertNotEquals(standard.count(0xffffffff.toInt()), nightAndRussian.count(0xffffffff.toInt()))
    }

    @Test fun reloadsFilesAndChangesProjects() {
        val work = createTempDirectory("xml-viewer-projects-").toFile()
        try {
            val first = work.resolve("first/res")
            val second = work.resolve("second/res")
            resources.copyRecursively(first)
            resources.copyRecursively(second)
            val values = second.resolve("values/preview.xml")
            values.writeText(values.readText().replace("#203552", "#778FFC"))
            val layout = first.resolve("layout/hello.xml")
            assertEquals(surface, image(engine.render(layout, XmlKind.LAYOUT, options)).getRGB(5, 5))
            layout.writeText(layout.readText().replace("@color/preview_surface", "#AB1234"))
            assertEquals(0xffab1234.toInt(), image(engine.render(layout, XmlKind.LAYOUT, options)).getRGB(5, 5))
            assertEquals(0xff778ffc.toInt(), image(engine.render(second.resolve("layout/hello.xml"), XmlKind.LAYOUT, options)).getRGB(5, 5))
        } finally {
            work.deleteRecursively()
        }
    }

    @Test fun rendersAndroidTvFocusAndStandaloneDrawable() {
        val file = resources.resolve("layout/focus_tv.xml")
        val tv = options.copy(device = PreviewDevice(320, 240, 160, tv = true))
        val focused = engine.render(file, XmlKind.LAYOUT, tv.copy(state = ComponentState.Focused, component = 2))
        assertTrue(focused.components.any { "#tv_action" in it })
        assertTrue(image(focused).count(0xfff0c65d.toInt()) > 2_000, focused.diagnostics.joinToString())
        val gradient = image(engine.render(resources.resolve("drawable/gradient_card.xml"), XmlKind.DRAWABLE, options))
        assertNotEquals(gradient.getRGB(15, 20), gradient.getRGB(240, 20))
        val layer = image(engine.render(resources.resolve("drawable/layered_card.xml"), XmlKind.DRAWABLE, options))
        assertEquals(0xfff0c65d.toInt(), layer.getRGB(80, 80))
        val selector = image(engine.render(resources.resolve("drawable/tv_action.xml"), XmlKind.DRAWABLE, options.copy(state = ComponentState.Focused)))
        assertEquals(0xfff0c65d.toInt(), selector.getRGB(80, 80))
    }

    @Test fun reportsMissingResourcesAndContinuesWhenPossible() {
        val result = engine.render(resources.resolve("layout/missing.xml"), XmlKind.LAYOUT, options)
        assertTrue(result.diagnostics.any { "absent_background" in it }, result.diagnostics.joinToString())
        assertEquals(card, image(result).getRGB(10, 10))
        val merge = image(engine.render(resources.resolve("layout/merge_card.xml"), XmlKind.LAYOUT, options))
        assertEquals(card, merge.getRGB(10, 10))
    }

    @Test fun resolvesQualifiersAndUsesPixelDensityForDp() {
        val file = resources.resolve("layout/qualified.xml")
        val landscape = image(engine.render(file, XmlKind.LAYOUT, options))
        assertEquals(0xffd26a41.toInt(), landscape.getRGB(10, 10))
        assertEquals(surface, landscape.getRGB(10, 42))
        val portrait = image(engine.render(file, XmlKind.LAYOUT, options.copy(landscape = false)))
        assertEquals(0xff175b92.toInt(), portrait.getRGB(10, 10))
        val tablet = options.copy(device = PreviewDevice(640, 660, 160), landscape = false)
        assertEquals(0xff9966cc.toInt(), image(engine.render(file, XmlKind.LAYOUT, tablet)).getRGB(10, 10))
        val dense = options.copy(device = PreviewDevice(260, 200, 320))
        assertEquals(0xffd26a41.toInt(), image(engine.render(file, XmlKind.LAYOUT, dense)).getRGB(10, 42))
    }

    @Test fun resolvesResourcesFromAnAdditionalDirectory() {
        val work = createTempDirectory("xml-viewer-standalone-").toFile()
        try {
            val file = resources.resolve("layout/hello.xml").copyTo(work.resolve("outside-res.xml"))
            val result = image(engine.render(file, XmlKind.LAYOUT, options, listOf(resources)))
            assertEquals(surface, result.getRGB(5, 5))
            assertTrue(result.count(card) > 3_000)
        } finally {
            work.deleteRecursively()
        }
    }

    @Test fun rendersConstraintLayoutAndTransparentWindow() {
        val constraints = image(engine.render(resources.resolve("layout/constraint_card.xml"), XmlKind.LAYOUT, options))
        assertEquals(surface, constraints.getRGB(10, 10))
        assertEquals(card, constraints.getRGB(130, 100))
        assertEquals(surface, constraints.getRGB(150, 119))
        val transparent = resources.resolve("layout/transparent.xml")
        val image = image(engine.render(transparent, XmlKind.LAYOUT, options.copy(transparent = true)))
        assertEquals(card, image.getRGB(5, 5))
        assertEquals(0, image.getRGB(100, 100) ushr 24)
    }

    @Test fun rejectsMalformedAndExecutableXml() {
        val directory = createTempDirectory("xml-viewer-input-").toFile()
        try {
            val file = directory.resolve("layout.xml")
            for (xml in listOf("<LinearLayout", "<!DOCTYPE x SYSTEM 'file:///etc/hosts'><View/>", """<view class="java.lang.ProcessBuilder"/>""")) {
                file.writeText(xml)
                val result = engine.render(file, XmlKind.LAYOUT, options)
                assertNull(result.png)
                assertTrue(result.diagnostics.isNotEmpty())
            }
        } finally {
            directory.deleteRecursively()
        }
    }

    private fun image(result: LayoutResult): BufferedImage =
        ImageIO.read(assertNotNull(result.png, result.diagnostics.joinToString("\n")).inputStream())

    private fun BufferedImage.count(color: Int): Int =
        getRGB(0, 0, width, height, null, 0, width).count { it == color }
}
