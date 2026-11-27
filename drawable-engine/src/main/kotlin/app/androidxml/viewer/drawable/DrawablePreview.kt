package app.androidxml.viewer.drawable

import org.apache.batik.bridge.UserAgent
import org.apache.batik.transcoder.SVGAbstractTranscoder
import org.apache.batik.transcoder.TranscoderInput
import org.apache.batik.transcoder.TranscoderOutput
import org.apache.batik.transcoder.image.PNGTranscoder
import org.apache.batik.util.ParsedURL
import java.io.ByteArrayOutputStream
import java.io.StringReader

object DrawablePreview {
    fun rasterize(svg: String): ByteArray {
        val transcoder = object : PNGTranscoder() {
            override fun createUserAgent(): UserAgent = object : SVGAbstractTranscoderUserAgent() {
                override fun checkLoadExternalResource(resourceURL: ParsedURL?, docURL: ParsedURL?) {
                    throw SecurityException("External resources disabled")
                }

                override fun checkLoadScript(scriptType: String?, scriptURL: ParsedURL?, docURL: ParsedURL?) {
                    throw SecurityException("Scripts disabled")
                }
            }
        }
        transcoder.addTranscodingHint(PNGTranscoder.KEY_MAX_WIDTH, 1600f)
        transcoder.addTranscodingHint(PNGTranscoder.KEY_MAX_HEIGHT, 1600f)
        transcoder.addTranscodingHint(PNGTranscoder.KEY_WIDTH, 1200f)
        return ByteArrayOutputStream().use {
            transcoder.transcode(TranscoderInput(StringReader(svg)), TranscoderOutput(it))
            it.toByteArray()
        }
    }

    fun toSvg(xml: String): String = Converter.convert(xml)
}
