package at.b05.holopix.desktop

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** Ordner für Einstellungen, Zwischenspeicher und Status (XDG-konform). */
object Dirs {
    private val home = System.getProperty("user.home")
    private fun xdg(env: String, def: String) = File(System.getenv(env)?.takeIf { it.isNotBlank() } ?: "$home/$def", "holopix").apply { mkdirs() }
    val config: File get() = xdg("XDG_CONFIG_HOME", ".config")
    val cache: File get() = xdg("XDG_CACHE_HOME", ".cache")
    val state: File get() = xdg("XDG_STATE_HOME", ".local/state")
}

/**
 * Einstellungen der Linux-Version – als JSON in ~/.config/holopix/settings.json.
 * Gleiche Bedeutung wie in der Android-App, damit Zeitplan, Ausnahmen usw. identisch funktionieren.
 */
class Prefs {
    private val file = File(Dirs.config, "settings.json")
    private val o: JSONObject = try { JSONObject(file.readText()) } catch (e: Exception) { JSONObject() }

    @Synchronized private fun save() {
        try {
            val tmp = File(file.parentFile, "settings.json.tmp")
            tmp.writeText(o.toString(2))
            tmp.renameTo(file)
        } catch (e: Exception) { }
    }

    private inner class S(val key: String, val def: String = "") : ReadWriteProperty<Any?, String> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): String = synchronized(this@Prefs) { o.optString(key, def) }
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: String) { synchronized(this@Prefs) { o.put(key, value) }; save() }
    }
    private inner class I(val key: String, val def: Int) : ReadWriteProperty<Any?, Int> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): Int = synchronized(this@Prefs) { o.optInt(key, def) }
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Int) { synchronized(this@Prefs) { o.put(key, value) }; save() }
    }
    private inner class B(val key: String, val def: Boolean) : ReadWriteProperty<Any?, Boolean> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): Boolean = synchronized(this@Prefs) { o.optBoolean(key, def) }
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: Boolean) { synchronized(this@Prefs) { o.put(key, value) }; save() }
    }
    private inner class L(val key: String) : ReadWriteProperty<Any?, List<String>> {
        override fun getValue(thisRef: Any?, property: KProperty<*>): List<String> = synchronized(this@Prefs) {
            o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList()
        }
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: List<String>) { synchronized(this@Prefs) { o.put(key, JSONArray(value)) }; save() }
    }

    // Start & Leerlauf
    var enabled by B("enabled", true)
    var idleMinutes by I("idle_min", 5)
    /** Bildschirmschoner/Bildschirmsperre des Systems verhindern, solange laut Zeitplan das Display an sein soll. */
    var keepAwake by B("keep_awake", true)
    var skipWhileMedia by B("skip_media", true)
    var onlyOnAc by B("only_ac", false)
    var autostart by B("autostart", true)
    /** Bildschirmschoner auf allen Bildschirmen (sonst nur auf dem Hauptbildschirm). */
    var allScreens by B("all_screens", true)
    var firstRunDone by B("first_run_done", false)

    // Zeitplan, Besucher-/Kiosk-Modus
    var displayScheduleEnabled by B("disp_sched", false)
    var displayPlan by S("disp_plan")
    /** Beim Wecken nach Zeitplan die Bildschirmsperre aufheben (loginctl unlock-session). */
    var unlockOnWake by B("unlock_on_wake", false)
    var visitorMode by B("visitor", false)
    var kioskMode by B("kiosk", false)
    var kioskPinHash by S("kiosk_pin")
    var kioskPinSalt by S("kiosk_pin_salt")

    // Fotoquellen
    var localFolders by L("local_dirs")
    var excludedFolders by L("excluded_dirs")
    var smbHost by S("smb_host")
    var smbShare by S("smb_share")
    var smbPath by S("smb_path")
    var smbUser by S("smb_user")
    var smbPassword by S("smb_pw")
    var smbDomain by S("smb_domain")
    var smbAllowSmb1 by B("smb_v1", false)
    var smbGuest by B("smb_guest", false)

    // Ablauf & Overlay
    var collageSeconds by I("ss_seconds", 15)
    var collageMaxPhotos by I("ss_max_photos", 0)
    var ssShowClock by B("ss_clock", true)
    var ssShowDate by B("ss_date", true)
    var ssShowWeather by B("ss_weather", false)
    var ssWeatherStyle by S("ss_weather_style", "full")
    var ssOverlayPos by S("ss_pos", "split")
    var ssOverlaySize by I("ss_size", 1)
    var ssShowCaption by B("ss_caption", true)
    /** Lokale KI erkennt Gesichter und Hauptmotiv für Anordnung, Ausschnitt und Zoom. */
    var smartCrop by B("smart_crop", true)
    var ssPixelShift by B("ss_shift", true)
    var ssOverlaySwap by B("ss_swap", true)

    // Wetter
    var weatherCity by S("w_city", "Oberpullendorf")
    var weatherLat by S("w_lat", "47.5034")
    var weatherLon by S("w_lon", "16.5034")

    // Darstellung & Updates
    var themeMode by S("theme", "system")
    var autoUpdate by B("auto_update", true)

    val smbConfigured: Boolean get() = SmbSource.parse(smbHost, smbShare, smbPath).let { it.host.isNotBlank() && it.share.isNotBlank() }
}
