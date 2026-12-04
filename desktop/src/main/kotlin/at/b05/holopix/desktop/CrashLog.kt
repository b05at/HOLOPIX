package at.b05.holopix.desktop

import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Letzten Absturz speichern (wird in den Einstellungen angezeigt). */
object CrashLog {
    private val file get() = File(Dirs.state, "last_crash.txt")

    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            record(t, e)
            previous?.uncaughtException(t, e)
        }
    }

    fun record(t: Thread, e: Throwable) {
        try {
            val sw = StringWriter(); e.printStackTrace(PrintWriter(sw))
            val rt = Runtime.getRuntime()
            file.writeText(
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm:ss")) +
                    " · Version ${Updater.current} · Thread ${t.name}\n" +
                    "Speicher: ${(rt.totalMemory() - rt.freeMemory()) / 1048576} von ${rt.maxMemory() / 1048576} MB\n\n" + sw.toString().take(12000)
            )
        } catch (x: Throwable) { }
    }

    fun read(): String? = file.takeIf { it.exists() }?.readText()
    fun clear() { file.delete() }
}
