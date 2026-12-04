package at.b05.holopix.desktop

import java.io.File
import java.util.concurrent.TimeUnit

/** Kleine Helfer für Systembefehle (alles "best effort" – fehlt ein Programm, wird es einfach übersprungen). */
object Sh {
    private val path = (System.getenv("PATH") ?: "/usr/bin:/bin").split(':')
    fun has(cmd: String): Boolean = path.any { File(it, cmd).canExecute() }

    /** Befehl ausführen, Ausgabe zurückgeben (null bei Fehler, Zeitüberschreitung oder Exit-Code ≠ 0). */
    fun run(vararg cmd: String, timeoutMs: Long = 3000): String? = try {
        val p = ProcessBuilder(*cmd).redirectErrorStream(false).start()
        p.outputStream.close()
        val out = p.inputStream.bufferedReader().readText()
        if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) { p.destroyForcibly(); null }
        else if (p.exitValue() != 0) null else out.trim()
    } catch (e: Exception) {
        null
    }

    fun spawn(vararg cmd: String): Process? = try {
        ProcessBuilder(*cmd).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()
    } catch (e: Exception) { null }

    fun gdbus(dest: String, obj: String, method: String, vararg args: String): String? =
        if (!has("gdbus")) null else run("gdbus", "call", "--session", "--dest", dest, "--object-path", obj, "--method", method, *args)

    val wayland: Boolean get() = System.getenv("XDG_SESSION_TYPE") == "wayland" || System.getenv("WAYLAND_DISPLAY") != null
    val x11: Boolean get() = System.getenv("DISPLAY") != null && !wayland
    val desktop: String get() = (System.getenv("XDG_CURRENT_DESKTOP") ?: "").uppercase()

    /** Erste Zahl aus einer gdbus-Antwort wie "(uint64 12345,)". */
    fun number(s: String?): Long? = s?.let { Regex("(\\d+)").findAll(it).map { m -> m.value }.lastOrNull()?.toLongOrNull() }
}

/**
 * Leerlaufzeit des ganzen Systems (Tastatur und Maus in allen Programmen):
 * GNOME (Wayland/X11) über Mutter, X11 über xprintidle, KDE & andere über org.freedesktop.ScreenSaver,
 * als Notlösung nur Mausbewegungen.
 */
object Idle {
    @Volatile var method: String = "noch nicht ermittelt"
        private set
    @Volatile var limited = false
        private set

    private var impl: (() -> Long?)? = null
    // Kalibrierung für org.freedesktop.ScreenSaver (manche liefern Sekunden, andere Millisekunden)
    private var fdoScale: Long? = null
    private var fdoSample: Pair<Long, Long>? = null

    private fun mutter(): Long? = Sh.number(Sh.gdbus("org.gnome.Mutter.IdleMonitor", "/org/gnome/Mutter/IdleMonitor/Core", "org.gnome.Mutter.IdleMonitor.GetIdletime"))
    private fun xprintidle(): Long? = if (Sh.has("xprintidle") && System.getenv("DISPLAY") != null) Sh.run("xprintidle")?.toLongOrNull() else null
    private fun fdoRaw(): Long? = Sh.number(Sh.gdbus("org.freedesktop.ScreenSaver", "/org/freedesktop/ScreenSaver", "org.freedesktop.ScreenSaver.GetSessionIdleTime"))
    private fun fdo(): Long? {
        val v = fdoRaw() ?: return null
        fdoScale?.let { return v * it }
        val now = System.currentTimeMillis()
        val s = fdoSample
        fdoSample = now to v
        if (s != null && v > s.second) {
            val dt = now - s.first
            val dv = v - s.second
            fdoScale = if (dv * 1000 > dt * 3 / 2) 1L else 1000L // wächst wie die Uhr in ms → ms, sonst Sekunden
            return v * fdoScale!!
        }
        return v * 1000L // bis zur Kalibrierung: Sekunden annehmen
    }

    private var lastMouse: java.awt.Point? = null
    private var mouseMoved = System.currentTimeMillis()
    private fun mouse(): Long? = try {
        val p = java.awt.MouseInfo.getPointerInfo()?.location
        if (p != null && p != lastMouse) { lastMouse = p; mouseMoved = System.currentTimeMillis() }
        System.currentTimeMillis() - mouseMoved
    } catch (e: Exception) { null }

    /** Leerlauf in ms (null = unbekannt). */
    fun idleMs(): Long? {
        impl?.let { f -> f()?.let { return it }; impl = null }
        val order: List<Pair<String, () -> Long?>> =
            if (Sh.wayland) listOf("GNOME (Mutter)" to ::mutter, "org.freedesktop.ScreenSaver" to ::fdo, "xprintidle" to ::xprintidle)
            else listOf("xprintidle" to ::xprintidle, "GNOME (Mutter)" to ::mutter, "org.freedesktop.ScreenSaver" to ::fdo)
        for ((name, f) in order) {
            val v = f() ?: continue
            impl = f; method = name; limited = false
            return v
        }
        impl = ::mouse; method = "nur Mausbewegung"; limited = true
        return mouse()
    }
}

/**
 * Display wach halten (Bildschirmsperre/Abschalten des Systems verhindern), ohne die Leerlaufzeit zurückzusetzen:
 * gnome-session-inhibit (GNOME), kde-inhibit (KDE) oder systemd-inhibit. Solange der Bildschirmschoner läuft,
 * wird zusätzlich regelmäßig "Aktivität" gemeldet (xdg-screensaver reset), für Desktops ohne Inhibit.
 */
object KeepAwake {
    private var proc: Process? = null
    @Volatile var method: String = "aus"
        private set
    private var lastPoke = 0L

    fun set(on: Boolean) {
        if (on) {
            if (proc?.isAlive == true) return
            proc = when {
                Sh.has("gnome-session-inhibit") && "GNOME" in Sh.desktop ->
                    Sh.spawn("gnome-session-inhibit", "--inhibit", "idle", "--reason", "HOLOPIX Display-Zeitplan", "--inhibit-only").also { method = "gnome-session-inhibit" }
                Sh.has("kde-inhibit") && "KDE" in Sh.desktop ->
                    Sh.spawn("kde-inhibit", "--screenSaver", "sleep", "infinity").also { method = "kde-inhibit" }
                Sh.has("systemd-inhibit") ->
                    Sh.spawn("systemd-inhibit", "--what=idle", "--who=HOLOPIX", "--why=Display-Zeitplan", "--mode=block", "sleep", "infinity").also { method = "systemd-inhibit" }
                else -> null.also { method = "nur während des Bildschirmschoners" }
            }
        } else {
            proc?.destroy(); proc = null; method = "aus"
        }
    }

    /** Während der Bildschirmschoner läuft: dem System alle 50 s Aktivität melden. */
    fun poke() {
        val now = System.currentTimeMillis()
        if (now - lastPoke < 50_000) return
        lastPoke = now
        Thread {
            if (Sh.has("xdg-screensaver")) Sh.run("xdg-screensaver", "reset")
            else if (Sh.x11 && Sh.has("xset")) Sh.run("xset", "s", "reset")
            Sh.gdbus("org.freedesktop.ScreenSaver", "/org/freedesktop/ScreenSaver", "org.freedesktop.ScreenSaver.SimulateUserActivity")
        }.apply { isDaemon = true }.start()
    }

    fun release() = set(false)
}

/** Display einschalten (Zeitplan) und Zustand des Bildschirms abfragen. */
object Screen {
    /** Display und Bildschirmschoner des Systems wecken; optional die Sperre aufheben. */
    fun wake(unlock: Boolean) {
        if (Sh.has("xset") && System.getenv("DISPLAY") != null) { Sh.run("xset", "dpms", "force", "on"); Sh.run("xset", "s", "reset") }
        Sh.gdbus("org.gnome.ScreenSaver", "/org/gnome/ScreenSaver", "org.gnome.ScreenSaver.SetActive", "false")
        Sh.gdbus("org.freedesktop.ScreenSaver", "/org/freedesktop/ScreenSaver", "org.freedesktop.ScreenSaver.SetActive", "false")
        if (Sh.has("xdg-screensaver")) Sh.run("xdg-screensaver", "reset")
        if (unlock && Sh.has("loginctl")) Sh.run("loginctl", "unlock-session")
    }

    /** Ist der Bildschirmschoner bzw. die Sperre des Systems gerade aktiv (Display aus oder gesperrt)? */
    fun systemSaverActive(): Boolean {
        val g = Sh.gdbus("org.gnome.ScreenSaver", "/org/gnome/ScreenSaver", "org.gnome.ScreenSaver.GetActive")
            ?: Sh.gdbus("org.freedesktop.ScreenSaver", "/org/freedesktop/ScreenSaver", "org.freedesktop.ScreenSaver.GetActive")
        if (g != null) return "true" in g
        if (Sh.x11 && Sh.has("xset")) return Sh.run("xset", "q")?.contains("Monitor is Off") == true
        return false
    }
}

/** Läuft gerade Musik oder ein Video (MPRIS – Spotify, Firefox, VLC, mpv …)? */
object Media {
    fun playing(): Boolean {
        val names = Sh.gdbus("org.freedesktop.DBus", "/org/freedesktop/DBus", "org.freedesktop.DBus.ListNames") ?: return false
        return Regex("'(org\\.mpris\\.MediaPlayer2\\.[^']+)'").findAll(names).any { m ->
            Sh.gdbus(m.groupValues[1], "/org/mpris/MediaPlayer2", "org.freedesktop.DBus.Properties.Get",
                "org.mpris.MediaPlayer2.Player", "PlaybackStatus")?.contains("Playing") == true
        }
    }
}

/** Netzbetrieb? Rechner ohne Akku zählen immer als "am Netz". */
object Power {
    fun onAc(): Boolean {
        val supplies = File("/sys/class/power_supply").listFiles() ?: return true
        var battery = false
        for (s in supplies) {
            val type = File(s, "type").takeIf { it.exists() }?.readText()?.trim() ?: continue
            if (type == "Battery") battery = true
            if (type == "Mains" && File(s, "online").takeIf { it.exists() }?.readText()?.trim() == "1") return true
        }
        return !battery
    }
}

/** Beim Anmelden automatisch starten (~/.config/autostart/holopix.desktop). */
object Autostart {
    private val file get() = File(System.getProperty("user.home"), ".config/autostart/holopix.desktop")
    val launcher: String get() = System.getProperty("jpackage.app-path") ?: "/opt/holopix/bin/HOLOPIX"
    val enabled: Boolean get() = file.exists()

    fun set(on: Boolean) {
        try {
            if (on) {
                file.parentFile.mkdirs()
                file.writeText(
                    """
                    [Desktop Entry]
                    Type=Application
                    Name=HOLOPIX
                    Comment=Foto-Collage als Bildschirmschoner
                    Exec="$launcher" --autostart
                    Icon=${File(launcher).parentFile?.parentFile?.let { File(it, "lib/HOLOPIX.png") }?.takeIf { it.exists() }?.absolutePath ?: "holopix"}
                    Terminal=false
                    X-GNOME-Autostart-enabled=true
                    """.trimIndent() + "\n"
                )
            } else file.delete()
        } catch (e: Exception) { }
    }
}
