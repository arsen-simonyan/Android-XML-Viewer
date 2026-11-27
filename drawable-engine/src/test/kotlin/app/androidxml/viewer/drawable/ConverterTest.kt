package app.androidxml.viewer.drawable
import kotlin.test.*
class ConverterTest {
    private fun vector(body:String)="""<vector xmlns:android="http://schemas.android.com/apk/res/android" android:viewportWidth="24" android:viewportHeight="24">$body</vector>"""
    @Test fun color() { assertContains(Converter.convert(vector("""<path android:pathData="M0 0L24 24" android:fillColor="#80FF0000"/>""")), "fill=\"#FF0000\"") }
    @Test fun group() { assertContains(Converter.convert(vector("""<group android:rotation="90"/>""")),"rotate(90.0)") }
    @Test fun clip() { assertContains(Converter.convert(vector("""<clip-path android:pathData="M0 0Z"/>""")),"clip-path=\"url(#clip1)\"") }
    @Test fun invalid() { assertFails { Converter.convert("<shape/>") } }
    @Test fun externalEntity() { assertFails { Converter.convert("<!DOCTYPE x [<!ENTITY e SYSTEM 'file:///etc/passwd'>]><svg>&e;</svg>") } }
    @Test fun svg() { val s="<svg xmlns=\"http://www.w3.org/2000/svg\"/>"; assertEquals(s,Converter.convert(s)) }
}
