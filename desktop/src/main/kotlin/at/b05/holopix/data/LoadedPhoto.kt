package at.b05.holopix.data

import androidx.compose.ui.graphics.ImageBitmap

/**
 * Ein geladenes Foto (Linux-Version) – gleiche Schnittstelle wie in der Android-App, damit
 * Collage-Algorithmus und Bildschirmschoner-Darstellung gemeinsam genutzt werden können.
 * Eine Gesichtserkennung gibt es unter Linux nicht (faces = null, Ausschnitt leicht oberhalb der Mitte).
 */
class LoadedPhoto(
    val photo: Photo,
    val image: ImageBitmap,
    private val tinyImage: ImageBitmap,
    val focusX: Float = 0.5f,
    val focusY: Float = 0.42f,
    val faces: FaceBox? = null,
) {
    val aspect: Float get() = image.width.toFloat() / image.height.coerceAtLeast(1)
    /** Miniatur für den unscharfen Hintergrund. */
    fun tiny(): ImageBitmap = tinyImage
}
