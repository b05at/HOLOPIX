package at.b05.holopix.desktop

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import at.b05.holopix.data.Weather
import at.b05.holopix.data.WeatherApi
import at.b05.holopix.display.DayPlan
import at.b05.holopix.display.Schedule
import at.b05.holopix.screensaver.CollageEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Zentrale der Linux-Version: Einstellungen, Fotoquellen, Collage und der Hintergrund-Takt, der
 * – wie der Android-Dienst – Leerlauf, Display-Zeitplan, Besucher- und Kiosk-Modus steuert.
 */
object Desk {
    val prefs = Prefs()
    val smb = SmbSource(prefs)
    val local = LocalSource(prefs)
    val photos = MultiSource(smb, local, prefs)
    val collage = CollageEngine(photos) { prefs.excludedFolders }
    val weatherApi = WeatherApi()

    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // ---------- Zustand für die Oberfläche ----------
    var settingsVisible by mutableStateOf(false)
    var screensaverVisible by mutableStateOf(false)
    var visitorMode by mutableStateOf(prefs.visitorMode)
        private set
    var kioskMode by mutableStateOf(prefs.kioskMode)
        private set
    /** Was der Hintergrund-Takt gerade macht / worauf er wartet. */
    var status by mutableStateOf("Startet …")
        private set
    var weather by mutableStateOf<Weather?>(null)
    private var weatherTime = 0L
    var update by mutableStateOf<Updater.Info?>(null)
    var message by mutableStateOf<String?>(null)

    /** Letzte Bedienung innerhalb von HOLOPIX (Bildschirmschoner beendet, Einstellungen bedient). */
    @Volatile var lastOwnActivity = System.currentTimeMillis()
    fun onUserActivity() { lastOwnActivity = System.currentTimeMillis() }

    // ---------- Start / Ende ----------

    fun startScreensaver() {
        if (!photos.ready) { message = "Zuerst eine Fotoquelle einrichten (Ordner oder SMB-Freigabe)"; settingsVisible = true; return }
        screensaverVisible = true
    }

    fun stopScreensaver() {
        if (!screensaverVisible) return
        screensaverVisible = false
        onUserActivity()
    }

    // ---------- Besucher- & Kiosk-Modus ----------

    /** Besuchermodus schaltet den Kiosk-Modus mit ein und aus (wie in der Android-App). */
    fun setVisitor(on: Boolean) {
        visitorMode = on; prefs.visitorMode = on
        kioskMode = on; prefs.kioskMode = on
        onUserActivity()
        if (on && photos.ready) screensaverVisible = true
        tickSoon()
    }

    fun setKiosk(on: Boolean) {
        kioskMode = on; prefs.kioskMode = on
        if (!on && visitorMode) { visitorMode = false; prefs.visitorMode = false }
        onUserActivity()
        if (on && photos.ready) screensaverVisible = true
        tickSoon()
    }

    val kioskPinSet: Boolean get() = prefs.kioskPinHash.isNotBlank()
    private fun hash(pin: String, salt: String): String =
        java.security.MessageDigest.getInstance("SHA-256").digest((salt + ":" + pin).toByteArray()).joinToString("") { "%02x".format(it) }
    fun checkKioskPin(pin: String): Boolean = !kioskPinSet || hash(pin, prefs.kioskPinSalt) == prefs.kioskPinHash
    fun setKioskPin(pin: String?) {
        if (pin.isNullOrBlank()) { prefs.kioskPinHash = ""; prefs.kioskPinSalt = ""; return }
        val salt = java.util.UUID.randomUUID().toString()
        prefs.kioskPinSalt = salt; prefs.kioskPinHash = hash(pin, salt)
    }

    // ---------- Zeitplan ----------

    fun plans(): List<DayPlan> = Schedule.fromJson(prefs.displayPlan)
    fun scheduleOn(): Boolean = prefs.visitorMode || !prefs.displayScheduleEnabled || Schedule.isOn(plans(), LocalDateTime.now())
    fun screensaverAllowed(): Boolean = prefs.visitorMode || !prefs.displayScheduleEnabled || Schedule.screensaverAllowed(plans(), LocalDateTime.now())

    // ---------- Wetter ----------

    suspend fun refreshWeather(force: Boolean = false) {
        if (!force && System.currentTimeMillis() - weatherTime < 30 * 60_000L && weather != null) return
        try {
            weather = weatherApi.forecast(prefs.weatherCity, prefs.weatherLat.toDouble(), prefs.weatherLon.toDouble())
            weatherTime = System.currentTimeMillis()
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { }
    }

    // ---------- Hintergrund-Takt ----------

    private var lastWindowKey: String? = null
    private var windowInit = false
    private var lastUpdateCheck = 0L
    private var tickRequested = false
    private fun tickSoon() { tickRequested = true }

    fun start() {
        scope.launch {
            delay(1500)
            while (true) {
                try { tick() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Throwable) { status = "Fehler: ${e.message}" }
                var waited = 0
                while (waited < 5000 && !tickRequested) { delay(250); waited += 250 }
                tickRequested = false
            }
        }
    }

    private fun fmt(ms: Long): String { val s = ms / 1000; return "%d:%02d".format(s / 60, s % 60) }

    private suspend fun tick() {
        val p = prefs
        if (p.autoUpdate && System.currentTimeMillis() - lastUpdateCheck > 6 * 3600_000L) {
            lastUpdateCheck = System.currentTimeMillis()
            scope.launch { try { update = Updater.check() } catch (e: Exception) { } }
        }

        // Zeitplan: Beginn eines Zeitraums → Display wecken (mit oder ohne Bildschirmschoner)
        val win = if (p.displayScheduleEnabled) Schedule.windowAt(plans(), LocalDateTime.now()) else null
        val key = win?.let { "${LocalDate.now()}-${it.on}" }
        if (!windowInit) { windowInit = true; lastWindowKey = key }
        else if (win != null && key != lastWindowKey) {
            lastWindowKey = key
            onUserActivity()
            withContext(Dispatchers.IO) { Screen.wake(p.unlockOnWake) }
            if (win.screensaver && photos.ready) screensaverVisible = true
        } else if (key == null) lastWindowKey = null

        val inSchedule = scheduleOn()
        // Display wach halten: im Zeitplan (Besuchermodus immer); außerhalb schaltet das System nach seinem Zeitlimit ab
        withContext(Dispatchers.IO) { KeepAwake.set(inSchedule && (p.visitorMode || p.keepAwake)) }
        val outside = if (inSchedule) "" else " · außerhalb des Zeitplans (heute ${Schedule.todayText(plans())}): das System schaltet das Display nach seinem Zeitlimit aus"

        if (!screensaverAllowed()) {
            if (screensaverVisible) stopScreensaver()
            status = "Zeitraum „nur Display“ – kein Bildschirmschoner (heute ${Schedule.todayText(plans())})"
            return
        }
        if (!p.enabled && !p.visitorMode && !p.kioskMode) { status = "Automatischer Start ist aus"; return }
        val kiosk = if (p.kioskMode) "Kiosk-Modus · " else ""
        if (screensaverVisible) {
            if (inSchedule && (p.visitorMode || p.keepAwake)) KeepAwake.poke()
            status = "${kiosk}Bildschirmschoner läuft$outside"
            return
        }
        if (!photos.ready) { status = "Keine Fotoquelle eingerichtet"; return }
        val sysIdle = withContext(Dispatchers.IO) { Idle.idleMs() }
        val idle = minOf(sysIdle ?: Long.MAX_VALUE, System.currentTimeMillis() - lastOwnActivity)
        if (p.kioskMode) {
            // Kiosk: sobald das Display an ist, sofort wieder anzeigen
            if (withContext(Dispatchers.IO) { Screen.systemSaverActive() }) { status = "${kiosk}Display aus oder gesperrt"; return }
            screensaverVisible = true
            return
        }
        val need = p.idleMinutes.coerceAtLeast(1) * 60_000L
        if (idle < need) {
            status = "Start in ${fmt(need - idle)} (ohne Bedienung seit ${fmt(idle)}, erkannt über ${Idle.method})$outside" +
                (photos.lastError?.let { " · Letzter Fehler: $it" } ?: "")
            return
        }
        if (withContext(Dispatchers.IO) { Screen.systemSaverActive() }) { status = "Display aus oder gesperrt – wartet"; return }
        if (!p.visitorMode && p.skipWhileMedia && withContext(Dispatchers.IO) { Media.playing() }) {
            status = "Wartet: es wird gerade Musik/Video abgespielt (Option „Nicht starten, während Musik/Video läuft“)"; return
        }
        if (!p.visitorMode && p.onlyOnAc && !Power.onAc()) { status = "Wartet: Akkubetrieb (Option „Nur am Netzteil“)"; return }
        screensaverVisible = true
    }

    fun shutdown() {
        try { KeepAwake.release() } catch (e: Throwable) { }
    }

    /** Wird vom Updater nach erfolgreicher Installation aufgerufen. */
    fun restart() {
        val launcher = Autostart.launcher
        if (File(launcher).canExecute()) Sh.spawn("sh", "-c", "sleep 2; exec \"$launcher\" --settings")
        shutdown()
        kotlin.system.exitProcess(0)
    }
}
