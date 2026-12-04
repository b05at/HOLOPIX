package at.b05.holopix.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import at.b05.holopix.data.LoadedPhoto
import at.b05.holopix.data.Photo
import com.drew.imaging.ImageMetadataReader
import com.drew.metadata.exif.ExifIFD0Directory
import java.awt.RenderingHints
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import javax.imageio.ImageIO

/**
 * Bilder lesen (JPEG, PNG, WebP, BMP, GIF) über ImageIO + TwelveMonkeys, EXIF-Drehung über metadata-extractor.
 * HEIC/HEIF kann Java nicht lesen – solche Fotos werden übersprungen.
 */
object Images {
    val EXTENSIONS = setOf("jpg", "jpeg", "png", "webp", "bmp", "gif")

    init { try { ImageIO.scanForPlugins() } catch (e: Throwable) { } }

    /** EXIF-Ausrichtung 1–8 (1 = normal). */
    fun orientation(bytes: ByteArray): Int = try {
        ImageMetadataReader.readMetadata(ByteArrayInputStream(bytes))
            .getFirstDirectoryOfType(ExifIFD0Directory::class.java)
            ?.takeIf { it.containsTag(ExifIFD0Directory.TAG_ORIENTATION) }
            ?.getInt(ExifIFD0Directory.TAG_ORIENTATION) ?: 1
    } catch (e: Throwable) {
        1
    }

    private fun swapsSides(o: Int) = o in 5..8

    /** Breite/Höhe aus dem Dateikopf (ohne das Bild zu dekodieren). */
    private fun size(bytes: ByteArray): Pair<Int, Int>? {
        val iis = ImageIO.createImageInputStream(ByteArrayInputStream(bytes)) ?: return null
        try {
            val readers = ImageIO.getImageReaders(iis)
            if (!readers.hasNext()) return null
            val r = readers.next()
            try {
                r.setInput(iis, true, true)
                return r.getWidth(0) to r.getHeight(0)
            } finally { r.dispose() }
        } finally { iis.close() }
    }

    /** Seitenverhältnis nach EXIF-Drehung aus den ersten Kilobytes der Datei. */
    fun aspectFromHead(head: ByteArray): Double? {
        val (w, h) = try { size(head) } catch (e: Throwable) { null } ?: return null
        if (w <= 0 || h <= 0) return null
        return if (swapsSides(orientation(head))) h.toDouble() / w else w.toDouble() / h
    }

    /** Dekodieren, auf maxEdge verkleinern (beim Lesen grob unterabgetastet – spart Speicher und Zeit), EXIF-Drehung anwenden. */
    fun decode(bytes: ByteArray, photo: Photo, maxEdge: Int): LoadedPhoto? {
        val iis = ImageIO.createImageInputStream(ByteArrayInputStream(bytes)) ?: return null
        var img: BufferedImage
        try {
            val readers = ImageIO.getImageReaders(iis)
            if (!readers.hasNext()) return null
            val r = readers.next()
            try {
                r.setInput(iis, true, true)
                val w = r.getWidth(0); val h = r.getHeight(0)
                val param = r.defaultReadParam
                val sub = (maxOf(w, h) / maxEdge.toDouble()).toInt().coerceAtLeast(1)
                if (sub > 1) param.setSourceSubsampling(sub, sub, 0, 0)
                img = r.read(0, param) ?: return null
            } finally { r.dispose() }
        } finally { iis.close() }
        img = scaleToFit(img, maxEdge)
        img = orient(img, orientation(bytes))
        val tw = 24
        val tiny = scale(img, tw, (tw * img.height / img.width.coerceAtLeast(1)).coerceAtLeast(1))
        val ins = if (Desk.prefs.smartCrop) {
            val src = img
            at.b05.holopix.data.Vision.cached(photo.url, src.width, src.height) { w, h ->
                scale(src, w, h).getRGB(0, 0, w, h, null, 0, w)
            }
        } else null
        return LoadedPhoto(
            photo, img.toComposeImageBitmap(), tiny.toComposeImageBitmap(),
            ins?.focusX ?: 0.5f, ins?.focusY ?: 0.42f, ins?.faces, ins?.subject,
        )
    }

    private fun scaleToFit(src: BufferedImage, maxEdge: Int): BufferedImage {
        val long = maxOf(src.width, src.height)
        if (long <= maxEdge && src.type == BufferedImage.TYPE_INT_ARGB) return src
        val f = if (long > maxEdge) maxEdge.toDouble() / long else 1.0
        return scale(src, (src.width * f).toInt().coerceAtLeast(1), (src.height * f).toInt().coerceAtLeast(1))
    }

    private fun scale(src: BufferedImage, w: Int, h: Int): BufferedImage {
        val out = BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY)
        g.drawImage(src, 0, 0, w, h, null)
        g.dispose()
        return out
    }

    /** EXIF-Ausrichtung anwenden (2 = gespiegelt, 3 = 180°, 6 = 90° im Uhrzeigersinn, 8 = 90° gegen den Uhrzeigersinn …). */
    private fun orient(src: BufferedImage, o: Int): BufferedImage {
        if (o !in 2..8) return src
        val w = src.width.toDouble(); val h = src.height.toDouble()
        val t = when (o) {
            2 -> AffineTransform(-1.0, 0.0, 0.0, 1.0, w, 0.0)
            3 -> AffineTransform(-1.0, 0.0, 0.0, -1.0, w, h)
            4 -> AffineTransform(1.0, 0.0, 0.0, -1.0, 0.0, h)
            5 -> AffineTransform(0.0, 1.0, 1.0, 0.0, 0.0, 0.0)
            6 -> AffineTransform(0.0, 1.0, -1.0, 0.0, h, 0.0)
            7 -> AffineTransform(0.0, -1.0, -1.0, 0.0, h, w)
            else -> AffineTransform(0.0, -1.0, 1.0, 0.0, 0.0, w) // 8
        }
        val (nw, nh) = if (swapsSides(o)) src.height to src.width else src.width to src.height
        val out = BufferedImage(nw, nh, BufferedImage.TYPE_INT_ARGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        g.drawImage(src, t, null)
        g.dispose()
        return out
    }
}
