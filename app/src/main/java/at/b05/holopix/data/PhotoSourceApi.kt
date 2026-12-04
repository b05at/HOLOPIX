package at.b05.holopix.data

/**
 * Eine Fotoquelle für den Bildschirmschoner (SMB-Freigabe, lokale Ordner).
 * Plattformneutral – wird von der Android- und der Linux-Version gemeinsam verwendet.
 * LoadedPhoto ist je Plattform definiert (Android: Bitmap, Linux: BufferedImage), mit gleicher Schnittstelle:
 * photo, image (ImageBitmap), tiny() (Miniatur für den unscharfen Hintergrund), aspect, focusX/focusY, faces.
 */
interface PhotoSource {
    suspend fun listPhotos(maxFiles: Int = 20000, maxDepth: Int = 8, onBatch: (List<Photo>) -> Unit = {}): List<Photo>
    suspend fun probeAspect(photo: Photo): Double?
    suspend fun load(photo: Photo, maxEdge: Int, onProgress: ((Long, Long) -> Unit)? = null): LoadedPhoto?
    fun loadCachedIndex(): List<Photo>
    val cacheAgeMs: Long
    var lastError: String?
}
