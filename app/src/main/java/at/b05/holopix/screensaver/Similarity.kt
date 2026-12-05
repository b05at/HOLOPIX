package at.b05.holopix.screensaver

import androidx.compose.ui.graphics.ImageBitmap
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Erkennt zu ähnliche Fotos (Serienbilder, gleiche Szene kurz hintereinander, fast gleicher Bildaufbau),
 * damit sie nicht gemeinsam in einer Collage landen.
 *
 * Fingerabdruck aus der Miniatur: Helligkeitsverteilung 8×8 (normiert → Bildaufbau) und Farben 4×4.
 * Ähnlichkeit = Korrelation des Aufbaus − 2 × mittlere Farbabweichung.
 */
object Similarity {
    class Print(val gray: FloatArray, val color: FloatArray, val aspect: Float)

    /** Ab diesem Wert gelten zwei Fotos als zu ähnlich (Serienbild ≈ 0,7, gleiche Szene ≈ 0,3, verschiedene < 0,25). */
    const val LIMIT = 0.28f

    fun of(img: ImageBitmap, aspect: Float): Print? = try {
        val w = img.width; val h = img.height
        val px = IntArray(w * h)
        img.readPixels(px, 0, 0, w, h)
        fun grid(n: Int, f: (Int) -> FloatArray): FloatArray {
            val dim = f(0).size
            val out = FloatArray(n * n * dim)
            val cnt = IntArray(n * n)
            for (y in 0 until h) for (x in 0 until w) {
                val cell = (y * n / h) * n + (x * n / w)
                val v = f(px[y * w + x])
                for (d in 0 until dim) out[cell * dim + d] += v[d]
                cnt[cell]++
            }
            for (c in 0 until n * n) for (d in 0 until dim) out[c * dim + d] /= cnt[c].coerceAtLeast(1)
            return out
        }
        val gray = grid(8) { c ->
            floatArrayOf(0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF))
        }
        val mean = gray.average().toFloat()
        val std = sqrt(gray.map { (it - mean) * (it - mean) }.average()).toFloat() + 1f
        for (i in gray.indices) gray[i] = (gray[i] - mean) / std
        val color = grid(4) { c ->
            floatArrayOf(((c shr 16) and 0xFF) / 255f, ((c shr 8) and 0xFF) / 255f, (c and 0xFF) / 255f)
        }
        Print(gray, color, aspect)
    } catch (e: Throwable) {
        null
    }

    fun score(a: Print, b: Print): Float {
        if (abs(ln(a.aspect / b.aspect)) > 0.3f) return 0f // Hoch- und Querformat: anderes Foto
        var corr = 0f
        for (i in a.gray.indices) corr += a.gray[i] * b.gray[i]
        corr /= a.gray.size
        var col = 0f
        for (i in a.color.indices) col += abs(a.color[i] - b.color[i])
        col /= a.color.size
        return corr - 2f * col
    }

    fun tooSimilar(a: Print?, b: Print?): Boolean = a != null && b != null && score(a, b) >= LIMIT
}
