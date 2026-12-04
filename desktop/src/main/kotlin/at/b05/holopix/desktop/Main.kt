package at.b05.holopix.desktop

import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberWindowState
import at.b05.holopix.ui.HolopixTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.file.StandardOpenOption
import javax.imageio.ImageIO

/**
 * Nur eine HOLOPIX-Instanz: startet man HOLOPIX erneut (Startmenü), übernimmt die laufende Instanz
 * den Auftrag ("settings" = Einstellungen zeigen, "start" = Bildschirmschoner starten).
 */
private object SingleInstance {
    private var lock: FileLock? = null
    private val lockFile get() = File(Dirs.state, "instance.lock")
    private val cmdFile get() = File(Dirs.state, "command")

    fun acquire(cmd: String): Boolean {
        val ch = FileChannel.open(lockFile.toPath(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
        lock = try { ch.tryLock() } catch (e: Exception) { null }
        if (lock != null) { cmdFile.delete(); return true }
        if (cmd != "autostart") cmdFile.writeText(cmd)
        return false
    }

    fun listen(onCommand: (String) -> Unit) {
        Desk.scope.launch {
            while (true) {
                delay(700)
                val f = cmdFile
                if (f.exists()) {
                    val c = try { f.readText().trim() } catch (e: Exception) { "" }
                    f.delete()
                    if (c.isNotBlank()) onCommand(c)
                }
            }
        }
    }
}

private fun appIcon(): BitmapPainter? = try {
    Desk::class.java.getResourceAsStream("/holopix.png")?.use { BitmapPainter(ImageIO.read(it).toComposeImageBitmap()) }
} catch (e: Throwable) { null }

fun main(args: Array<String>) {
    CrashLog.install()
    System.setProperty("awt.useSystemAAFontSettings", "on")
    val cmd = when {
        "--start" in args -> "start"
        "--autostart" in args -> "autostart"
        else -> "settings"
    }
    if (!SingleInstance.acquire(cmd)) return

    val p = Desk.prefs
    // Lokale KI: Modelle aus dem Programm, Ergebnisse je Foto im Cache-Ordner
    at.b05.holopix.data.Vision.loadModel = { name -> Thread.currentThread().contextClassLoader.getResourceAsStream("models/$name")?.use { it.readBytes() } }
    at.b05.holopix.data.VisionCache.file = java.io.File(Dirs.cache, "vision_cache.tsv")
    val firstRun = !p.firstRunDone
    if (firstRun) p.firstRunDone = true
    // Erster Start: Autostart anlegen; sonst alte Einträge (/opt/holopix/bin/HOLOPIX) auf den aktuellen Starter umschreiben
    if ((firstRun && p.autostart) || Autostart.enabled) Autostart.set(true)
    applyTheme()
    Desk.settingsVisible = cmd == "settings" || firstRun
    Desk.start()
    SingleInstance.listen { c -> if (c == "start") Desk.startScreensaver() else Desk.settingsVisible = true }
    if (cmd == "start") Desk.startScreensaver()
    Runtime.getRuntime().addShutdownHook(Thread { Desk.shutdown() })

    application(exitProcessOnExit = true) {
        val icon = remember { appIcon() }
        DisposableEffect(Unit) { onDispose { Desk.shutdown() } }
        fun quit() { Desk.shutdown(); exitApplication() }

        if (isTraySupported && icon != null) Tray(
            icon = icon,
            tooltip = "HOLOPIX",
            onAction = { Desk.settingsVisible = true },
            menu = {
                Item("Bildschirmschoner jetzt starten", onClick = { Desk.startScreensaver() })
                CheckboxItem("Besuchermodus", checked = Desk.visitorMode, onCheckedChange = {
                    if (!it && Desk.kioskPinSet) { Desk.settingsVisible = true; Desk.message = "Zum Ausschalten oben das Konfetti-Symbol antippen (PIN)" }
                    else Desk.setVisitor(it)
                })
                Item("Einstellungen", onClick = { Desk.settingsVisible = true })
                Separator()
                Item("HOLOPIX beenden", onClick = {
                    if (Desk.kioskMode && Desk.kioskPinSet) { Desk.settingsVisible = true; Desk.message = "Zuerst den Kiosk-Modus (mit PIN) ausschalten" }
                    else quit()
                })
            },
        )

        if (Desk.settingsVisible) Window(
            onCloseRequest = { Desk.settingsVisible = false; Desk.onUserActivity() },
            title = "HOLOPIX – Einstellungen",
            icon = icon,
            state = rememberWindowState(size = DpSize(1000.dp, 880.dp)),
        ) {
            HolopixTheme { SettingsScreen(onQuit = { quit() }) }
        }

        if (Desk.screensaverVisible) HolopixTheme { ScreensaverWindows() }
    }
}
