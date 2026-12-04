package at.b05.holopix.data

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.FloatBuffer
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Ergebnis der Bildanalyse (Anteile 0..1, nach EXIF-Drehung).
 * faces   = Bereich aller wichtigen Gesichter (inkl. Haare/Kinn), null = keine.
 * subject = Hauptmotiv (Menschen, Tiere, Gegenstände – was ins Auge fällt), null = nichts Eindeutiges.
 * focusX/focusY = Mittelpunkt für Ausschnitt und Zoom.
 */
data class Insight(val faces: FaceBox?, val subject: FaceBox?, val focusX: Float, val focusY: Float)

/**
 * Lokale KI-Bildanalyse (offline, gemeinsam für Android und Linux) mit ONNX Runtime:
 * - YuNet (libfacedetection, BSD-3, ~0,3 MB): Gesichter, auch seitlich, klein oder mit Brille.
 * - U²-Net-p (Apache-2.0, ~4,5 MB): Hauptmotiv als Maske (Salienz) – Katze, Tasse, Gebäude, Personen.
 * Läuft einmal je Foto (ca. 0,1–0,5 s), das Ergebnis wird in [VisionCache] gemerkt.
 *
 * Die Plattform setzt [loadModel] (Asset/Ressource lesen) und liefert die Pixel über
 * `pixels(w, h)` = ARGB des auf w×h gestreckten Fotos.
 */
object Vision {
    /** Modell-Datei lesen, z. B. "yunet.onnx" – von der Plattform gesetzt. */
    @Volatile var loadModel: ((String) -> ByteArray?)? = null
    /** Fehler beim Laden der Modelle (für die Einstellungen), null = alles gut. */
    @Volatile var error: String? = null; private set

    private class Models(val env: OrtEnvironment, val face: OrtSession, val salient: OrtSession)

    @Volatile private var models: Models? = null
    @Volatile private var failed = false

    private fun models(): Models? {
        models?.let { return it }
        if (failed) return null
        synchronized(this) {
            models?.let { return it }
            if (failed) return null
            return try {
                val load = loadModel ?: error("keine Modelle")
                val env = OrtEnvironment.getEnvironment()
                fun session(name: String): OrtSession {
                    val bytes = load(name) ?: error("$name fehlt")
                    val opts = OrtSession.SessionOptions().apply {
                        setIntraOpNumThreads(2) // läuft im Hintergrund, soll das Gerät nicht auslasten
                        setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                    }
                    return env.createSession(bytes, opts)
                }
                Models(env, session("yunet.onnx"), session("u2netp.onnx")).also { models = it; error = null }
            } catch (e: Throwable) {
                failed = true
                error = e.message ?: e.javaClass.simpleName
                null
            }
        }
    }

    /** Analysiert ein Foto der Größe w×h. null = KI nicht verfügbar. */
    fun analyze(w: Int, h: Int, pixels: (Int, Int) -> IntArray): Insight? {
        if (w <= 0 || h <= 0) return null
        val m = models() ?: return null
        return try {
            val faces = faces(m, w, h, pixels)
            val (subject, centroid) = subject(m, pixels) ?: (null to null)
            val focus = when {
                faces != null -> faces.cx to faces.cy
                centroid != null -> centroid
                else -> 0.5f to 0.42f
            }
            // Das Motiv umfasst immer auch die Gesichter
            val subj = if (subject != null && faces != null) union(subject, faces) else subject
            Insight(faces, subj, focus.first, focus.second)
        } catch (e: Throwable) {
            null
        }
    }

    /** Wie [analyze], aber jedes Foto nur einmal (Ergebnis aus [VisionCache]). */
    fun cached(url: String, w: Int, h: Int, pixels: (Int, Int) -> IntArray): Insight? {
        val (hit, v) = VisionCache.get(url, w, h)
        if (hit) return v
        val r = analyze(w, h, pixels) ?: return null
        VisionCache.put(url, w, h, r)
        return r
    }

    // ---------------- Gesichter (YuNet) ----------------

    private fun faces(m: Models, w: Int, h: Int, pixels: (Int, Int) -> IntArray): FaceBox? {
        val s = min(1.0, 640.0 / max(w, h))
        val iw = max(32, (w * s).roundToInt())
        val ih = max(32, (h * s).roundToInt())
        val pw = (iw + 31) / 32 * 32
        val ph = (ih + 31) / 32 * 32
        val px = pixels(iw, ih)
        // Eingabe: BGR, 0..255, NCHW, rechts/unten mit Schwarz aufgefüllt
        val plane = pw * ph
        val data = FloatArray(3 * plane)
        for (y in 0 until ih) for (x in 0 until iw) {
            val c = px[y * iw + x]
            val i = y * pw + x
            data[i] = (c and 0xFF).toFloat()
            data[plane + i] = ((c shr 8) and 0xFF).toFloat()
            data[2 * plane + i] = ((c shr 16) and 0xFF).toFloat()
        }
        val out = HashMap<String, FloatBuffer>()
        OnnxTensor.createTensor(m.env, FloatBuffer.wrap(data), longArrayOf(1, 3, ph.toLong(), pw.toLong())).use { t ->
            m.face.run(mapOf(m.face.inputNames.first() to t)).use { r ->
                for (e in r) (e.value as? OnnxTensor)?.let { out[e.key] = it.floatBuffer }
            }
        }
        class Det(val score: Float, val l: Float, val t: Float, val r: Float, val b: Float) {
            val area get() = (r - l) * (b - t)
        }
        val dets = ArrayList<Det>()
        for (stride in intArrayOf(8, 16, 32)) {
            val cls = out["cls_$stride"] ?: continue
            val obj = out["obj_$stride"] ?: continue
            val box = out["bbox_$stride"] ?: continue
            val cols = pw / stride
            for (i in 0 until cls.limit()) {
                val score = sqrt(cls[i].coerceIn(0f, 1f) * obj[i].coerceIn(0f, 1f))
                if (score < 0.6f) continue
                val row = i / cols; val col = i % cols
                val cx = (col + box[i * 4]) * stride
                val cy = (row + box[i * 4 + 1]) * stride
                val bw = exp(box[i * 4 + 2]) * stride
                val bh = exp(box[i * 4 + 3]) * stride
                dets += Det(score, (cx - bw / 2) / iw, (cy - bh / 2) / ih, (cx + bw / 2) / iw, (cy + bh / 2) / ih)
            }
        }
        dets.sortByDescending { it.score }
        val keep = ArrayList<Det>()
        for (d in dets) if (keep.none { iou(it.l, it.t, it.r, it.b, d.l, d.t, d.r, d.b) > 0.3f }) keep += d
        if (keep.isEmpty()) return null
        // Kleine Gesichter im Hintergrund (Passanten) zählen nicht
        val biggest = keep.maxOf { it.area }
        val main = keep.filter { it.area >= biggest * 0.15f }
        // Gesichtsrahmen auf den ganzen Kopf erweitern (Haare oben, Kinn unten, etwas seitlich)
        var l = 1f; var t = 1f; var r = 0f; var b = 0f
        for (d in main) {
            val fw = d.r - d.l; val fh = d.b - d.t
            l = min(l, d.l - 0.15f * fw); r = max(r, d.r + 0.15f * fw)
            t = min(t, d.t - 0.30f * fh); b = max(b, d.b + 0.15f * fh)
        }
        return FaceBox(l.coerceIn(0f, 1f), t.coerceIn(0f, 1f), r.coerceIn(0f, 1f), b.coerceIn(0f, 1f))
    }

    private fun iou(al: Float, at: Float, ar: Float, ab: Float, bl: Float, bt: Float, br: Float, bb: Float): Float {
        val iw = (min(ar, br) - max(al, bl)).coerceAtLeast(0f)
        val ih = (min(ab, bb) - max(at, bt)).coerceAtLeast(0f)
        val i = iw * ih
        return i / ((ar - al) * (ab - at) + (br - bl) * (bb - bt) - i + 1e-9f)
    }

    // ---------------- Hauptmotiv (U²-Net-p) ----------------

    private const val S = 320
    private val MEAN = floatArrayOf(0.485f, 0.456f, 0.406f)
    private val STD = floatArrayOf(0.229f, 0.224f, 0.225f)

    /** Rahmen des Hauptmotivs + gewichteter Schwerpunkt, oder null (kein klares Motiv). */
    private fun subject(m: Models, pixels: (Int, Int) -> IntArray): Pair<FaceBox, Pair<Float, Float>>? {
        val px = pixels(S, S)
        val plane = S * S
        val data = FloatArray(3 * plane)
        for (i in 0 until plane) {
            val c = px[i]
            data[i] = (((c shr 16) and 0xFF) / 255f - MEAN[0]) / STD[0]
            data[plane + i] = (((c shr 8) and 0xFF) / 255f - MEAN[1]) / STD[1]
            data[2 * plane + i] = ((c and 0xFF) / 255f - MEAN[2]) / STD[2]
        }
        val mask = FloatArray(plane)
        OnnxTensor.createTensor(m.env, FloatBuffer.wrap(data), longArrayOf(1, 3, S.toLong(), S.toLong())).use { t ->
            m.salient.run(mapOf(m.salient.inputNames.first() to t)).use { r ->
                (r.get(0) as OnnxTensor).floatBuffer.get(mask)
            }
        }
        var lo = Float.MAX_VALUE; var hi = -Float.MAX_VALUE
        for (v in mask) { lo = min(lo, v); hi = max(hi, v) }
        if (hi - lo < 1e-4f) return null
        val colW = DoubleArray(S); val rowW = DoubleArray(S)
        var strong = 0
        for (y in 0 until S) for (x in 0 until S) {
            val p = (mask[y * S + x] - lo) / (hi - lo)
            if (p > 0.5f) strong++
            if (p > 0.3f) { colW[x] += p.toDouble(); rowW[y] += p.toDouble() }
        }
        val area = strong.toFloat() / plane
        if (area < 0.015f || area > 0.85f) return null // kein Motiv bzw. alles gleich wichtig
        val total = colW.sum()
        if (total <= 0) return null
        fun range(w: DoubleArray): Pair<Float, Float> {
            var acc = 0.0; var a = 0; var b = S - 1
            var foundA = false
            for (i in 0 until S) {
                acc += w[i]
                if (!foundA && acc >= total * 0.03) { a = i; foundA = true }
                if (acc >= total * 0.97) { b = i; break }
            }
            return a.toFloat() / S to (b + 1).toFloat() / S
        }
        fun centroid(w: DoubleArray): Float = (w.indices.sumOf { (it + 0.5) * w[it] } / total / S).toFloat()
        val (l, r) = range(colW)
        val (t, b) = range(rowW)
        return FaceBox(l, t, r, b) to (centroid(colW) to centroid(rowW))
    }

    private fun union(a: FaceBox, b: FaceBox) =
        FaceBox(min(a.left, b.left), min(a.top, b.top), max(a.right, b.right), max(a.bottom, b.bottom))
}

/**
 * Merkt sich die Analyse je Foto (Datei im Cache-Ordner), damit jedes Foto nur einmal analysiert wird.
 * Schlüssel = Adresse + Seitenverhältnis (gleich für jede Ladegröße; ändert sich das Format, wird neu analysiert).
 */
object VisionCache {
    private const val VERSION = "v1"
    private const val MAX = 6000
    @Volatile var file: File? = null
    private var map: LinkedHashMap<String, Insight?>? = null
    private var lines = 0

    private fun key(url: String, w: Int, h: Int) = "$VERSION|${w * 100 / h.coerceAtLeast(1)}|$url"

    @Synchronized private fun load(): LinkedHashMap<String, Insight?> {
        map?.let { return it }
        val m = object : LinkedHashMap<String, Insight?>(256, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Insight?>?) = size > MAX
        }
        try {
            file?.takeIf { it.exists() }?.forEachLine { line ->
                lines++
                val p = line.split('\t')
                if (p.size == 4 && p[0].startsWith("$VERSION|")) m[p[0]] = parse(p[1], p[2], p[3])
            }
        } catch (e: Exception) { }
        map = m
        if (lines > MAX * 2) rewrite(m)
        return m
    }

    @Synchronized fun get(url: String, w: Int, h: Int): Pair<Boolean, Insight?> {
        val m = load()
        val k = key(url, w, h)
        return if (m.containsKey(k)) true to m[k] else false to null
    }

    @Synchronized fun put(url: String, w: Int, h: Int, v: Insight?) {
        val m = load()
        val k = key(url, w, h)
        m[k] = v
        try {
            file?.let { f ->
                f.parentFile?.mkdirs()
                f.appendText(line(k, v) + "\n")
                lines++
                if (lines > MAX * 2) rewrite(m)
            }
        } catch (e: Exception) { }
    }

    private fun rewrite(m: Map<String, Insight?>) {
        val f = file ?: return
        try {
            val tmp = File(f.parentFile, f.name + ".tmp")
            tmp.bufferedWriter().use { w -> m.forEach { (k, v) -> w.write(line(k, v)); w.write("\n") } }
            tmp.renameTo(f)
            lines = m.size
        } catch (e: Exception) { }
    }

    private fun box(b: FaceBox?) = b?.let { "%.4f %.4f %.4f %.4f".format(java.util.Locale.ROOT, it.left, it.top, it.right, it.bottom) } ?: "-"
    private fun line(k: String, v: Insight?) =
        if (v == null) "$k\t-\t-\t-" else "$k\t${box(v.faces)}\t${box(v.subject)}\t" + "%.4f %.4f".format(java.util.Locale.ROOT, v.focusX, v.focusY)

    private fun parse(f: String, s: String, focus: String): Insight? {
        if (focus == "-") return null
        fun b(x: String): FaceBox? = if (x == "-") null else x.split(' ').map { it.toFloat() }.let { FaceBox(it[0], it[1], it[2], it[3]) }
        val fo = focus.split(' ').map { it.toFloat() }
        return Insight(b(f), b(s), fo[0], fo[1])
    }

    /** Für die Einstellungen: Anzahl analysierter Fotos. */
    @Synchronized fun size(): Int = load().size
}
