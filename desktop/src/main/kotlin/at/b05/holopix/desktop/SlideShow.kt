package at.b05.holopix.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import at.b05.holopix.screensaver.ScreenProfile
import at.b05.holopix.screensaver.Slide
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Diashow-Ablauf (wie in der Android-App): Fotoliste aus dem Zwischenspeicher bzw. neu einlesen,
 * dann Collage für Collage – die nächste wird schon geladen, während die aktuelle zu sehen ist.
 * Eine Diashow je Bildschirm; alle teilen sich dieselbe Collage-Auswahl.
 */
class SlideShow(private val scope: CoroutineScope, private val screen: () -> ScreenProfile) {
    var slide by mutableStateOf<Slide?>(null)
        private set
    var status by mutableStateOf<String?>(null)
        private set

    private var job: Job? = null
    private val collage get() = Desk.collage
    private val photos get() = Desk.photos
    private val prefs get() = Desk.prefs

    private fun limit(s: ScreenProfile): Int = prefs.collageMaxPhotos.takeIf { it > 0 }?.coerceAtMost(s.maxPhotos) ?: s.maxPhotos

    private fun CoroutineScope.next(block: suspend () -> Slide?) = async {
        try {
            block()
        } catch (e: CancellationException) {
            throw e
        } catch (e: OutOfMemoryError) {
            collage.trimMemory(); System.gc()
            photos.lastError = "Zu wenig Speicher für dieses Foto"; null
        } catch (e: Throwable) {
            photos.lastError = e.javaClass.simpleName + ": " + (e.message ?: ""); null
        }
    }

    fun start() {
        job?.cancel()
        if (!photos.ready) {
            slide = null
            status = "Keine Fotoquelle eingerichtet – in den HOLOPIX-Einstellungen einen Ordner oder eine SMB-Freigabe wählen"
            return
        }
        job = scope.launch {
            try {
                if (collage.photoCount == 0) collage.loadCache()
                if (collage.photoCount == 0 || collage.cacheStale) Scanner.ensureScan()
                while (collage.photoCount == 0 && Scanner.running) { status = "Suche Fotos … ${Scanner.found} gefunden"; delay(500) }
                if (collage.photoCount == 0) {
                    status = Scanner.error?.let { "Fehler: $it" } ?: "Keine Fotos (jpg, png, webp) gefunden"
                    return@launch
                }
                status = "Lade Fotos …"
                var failures = 0
                val progress: (String) -> Unit = { p -> if (slide == null) status = "Lade Fotos …\n$p" }
                val first = screen()
                var pending = next { collage.nextSlide(first, maxPhotos = minOf(2, limit(first)), onProgress = progress) }
                while (isActive) {
                    val n = withTimeoutOrNull(120_000) { pending.await() }
                    if (n == null && pending.isActive) {
                        pending.cancel()
                        photos.lastError = (photos.lastError ?: "") + " (Zeitüberschreitung nach 2 Minuten)"
                    }
                    val target = screen()
                    pending = next { collage.nextSlide(target, maxPhotos = limit(target), onProgress = progress) }
                    if (n != null) {
                        slide = n; failures = 0; status = null
                        delay(prefs.collageSeconds.coerceAtLeast(5) * 1000L)
                    } else {
                        failures++
                        if (slide == null) status = "Lade Fotos … (${failures}. Versuch)" + (photos.lastError?.let { "\nLetzter Fehler: $it" } ?: "")
                        if (failures >= 10) {
                            status = "Fotos konnten nicht geladen werden.\n" + (photos.lastError ?: "Unbekannter Fehler") + "\nNeuer Versuch in 1 Minute."
                            delay(60_000); failures = 0
                            pending.cancel()
                            val s2 = screen()
                            pending = next { collage.nextSlide(s2, maxPhotos = minOf(2, limit(s2)), onProgress = progress) }
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                status = "Fehler: " + SmbSource.explain(e)
            }
        }
    }

    fun stop() { job?.cancel(); job = null; slide = null; status = null }
}

/** Fotos einlesen – nur ein Suchlauf gleichzeitig (mehrere Bildschirme und die Einstellungen teilen ihn). */
object Scanner {
    var running by mutableStateOf(false)
        private set
    var found by mutableStateOf(0)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    var onDone: ((Int) -> Unit)? = null

    fun ensureScan() {
        if (running) return
        running = true; found = 0; error = null
        Desk.scope.launch {
            try {
                Desk.collage.refresh { n -> found = n }
                found = Desk.collage.photoCount
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                error = SmbSource.explain(e)
            } finally {
                running = false
                onDone?.invoke(found)
            }
        }
    }
}
