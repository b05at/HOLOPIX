package at.b05.holopix.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.rememberWindowState
import at.b05.holopix.screensaver.OverlayStyle
import at.b05.holopix.screensaver.ScreenProfile
import at.b05.holopix.screensaver.ScreensaverView
import at.b05.holopix.screensaver.weatherLine
import at.b05.holopix.ui.PinPad
import kotlinx.coroutines.delay
import java.awt.GraphicsEnvironment
import java.awt.Point
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.image.BufferedImage
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Bildschirme, auf denen der Bildschirmschoner läuft (alle oder nur der Hauptbildschirm). */
fun screenBounds(): List<Rectangle> = try {
    val ge = GraphicsEnvironment.getLocalGraphicsEnvironment()
    if (Desk.prefs.allScreens) ge.screenDevices.map { it.defaultConfiguration.bounds }
    else listOf(ge.defaultScreenDevice.defaultConfiguration.bounds)
} catch (e: Throwable) {
    listOf(Rectangle(0, 0, 1920, 1080))
}

/** Je Bildschirm ein Vollbild-Fenster mit eigener Collage. */
@Composable
fun ScreensaverWindows() {
    val screens = remember { screenBounds() }
    screens.forEachIndexed { i, b -> key(i) { ScreensaverWindow(b, primary = i == 0) } }
}

private val blankCursor by lazy {
    try { Toolkit.getDefaultToolkit().createCustomCursor(BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB), Point(0, 0), "leer") } catch (e: Throwable) { null }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ScreensaverWindow(b: Rectangle, primary: Boolean) {
    val state = rememberWindowState(
        placement = WindowPlacement.Fullscreen,
        position = WindowPosition(b.x.dp, b.y.dp),
        size = DpSize(b.width.dp, b.height.dp),
    )
    val opened = remember { System.currentTimeMillis() }
    var taps by remember { mutableStateOf(0) }
    var lastTap by remember { mutableStateOf(0L) }
    var askPin by remember { mutableStateOf(false) }

    fun dismiss() { Desk.stopScreensaver() }
    // Antippen/Klicken: beendet den Bildschirmschoner – im Kiosk-Modus erst 4× schnell (plus PIN, falls vergeben)
    fun onTap() {
        if (!Desk.kioskMode) { dismiss(); return }
        val t = System.currentTimeMillis()
        taps = if (t - lastTap < 1200) taps + 1 else 1
        lastTap = t
        if (taps >= 4) {
            taps = 0
            if (Desk.kioskPinSet) askPin = true else { Desk.setKiosk(false); dismiss() }
        }
    }

    Window(
        onCloseRequest = { if (!Desk.kioskMode) dismiss() },
        state = state,
        title = "HOLOPIX",
        undecorated = true,
        alwaysOnTop = true,
        resizable = false,
        focusable = true,
        onPreviewKeyEvent = { e ->
            // jede Taste beendet den Bildschirmschoner (nicht im Kiosk-Modus)
            if (e.type == KeyEventType.KeyDown && !Desk.kioskMode && System.currentTimeMillis() - opened > 800) dismiss()
            true
        },
    ) {
        LaunchedEffect(Unit) {
            blankCursor?.let { window.cursor = it }
            window.toFront(); window.requestFocus()
        }
        val density = LocalDensity.current.density
        val scope = rememberCoroutineScope()
        val show = remember { SlideShow(scope) { ScreenProfile((b.width * density).toInt(), (b.height * density).toInt(), density) } }
        DisposableEffect(Unit) {
            show.start()
            onDispose { show.stop() }
        }
        if (primary) LaunchedEffect(Unit) {
            while (true) {
                if (Desk.prefs.ssShowWeather) Desk.refreshWeather()
                delay(60_000)
            }
        }
        val now by produceState(LocalDateTime.now()) { while (true) { value = LocalDateTime.now(); delay(1000) } }
        val p = Desk.prefs
        val info = buildList<Pair<ImageVector, String>> {
            if (p.ssShowWeather) Desk.weather?.let { add(weatherLine(it, compact = p.ssWeatherStyle == "compact")) }
        }
        // Mausbewegung (mehr als ein paar Pixel) beendet den Bildschirmschoner – nicht im Kiosk-Modus
        var start by remember { mutableStateOf<Offset?>(null) }
        Box(
            Modifier.fillMaxSize().onPointerEvent(PointerEventType.Move) { ev ->
                if (Desk.kioskMode || System.currentTimeMillis() - opened < 1500) return@onPointerEvent
                val pos = ev.changes.firstOrNull()?.position ?: return@onPointerEvent
                val s0 = start
                if (s0 == null) start = pos
                else if ((pos - s0).getDistance() > 40f) dismiss()
            }
        ) {
            ScreensaverView(
                slide = show.slide,
                clock = if (p.ssShowClock) now.format(DateTimeFormatter.ofPattern("HH:mm")) else null,
                date = if (p.ssShowDate) now.format(DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMAN)) else null,
                info = info,
                status = show.status,
                style = OverlayStyle(p.ssOverlayPos, p.ssOverlaySize, p.ssShowCaption, p.ssPixelShift, p.ssOverlaySwap),
                onDismiss = { onTap() },
            )
            LaunchedEffect(lastTap) { delay(1500); taps = 0 }
            if (askPin) {
                PinPad(
                    title = "PIN zum Beenden des Kiosk-Modus",
                    onSubmit = { pin -> if (Desk.checkKioskPin(pin)) { askPin = false; Desk.setKiosk(false); dismiss(); true } else false },
                    onCancel = { askPin = false },
                )
            } else if (Desk.kioskMode && taps in 1..3) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        "Kiosk-Modus: noch ${4 - taps}× klicken zum Beenden",
                        color = Color.White, fontSize = 22.sp,
                        modifier = Modifier.background(Color(0x99000000), RoundedCornerShape(16.dp)).padding(horizontal = 22.dp, vertical = 12.dp),
                    )
                }
            }
        }
    }
}
