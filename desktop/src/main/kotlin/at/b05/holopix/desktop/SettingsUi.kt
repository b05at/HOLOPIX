@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package at.b05.holopix.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Celebration
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import at.b05.holopix.data.Folders
import at.b05.holopix.display.DayPlan
import at.b05.holopix.display.OnWindow
import at.b05.holopix.display.Schedule
import at.b05.holopix.screensaver.weatherLine
import at.b05.holopix.ui.PinPad
import at.b05.holopix.ui.Z
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale

// ---------------------------------------------------------------- Bausteine

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(Z.Card, RoundedCornerShape(20.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = Z.Text)
        content()
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), fontSize = 16.sp, color = Z.Text)
        Switch(checked, onChange)
    }
}

@Composable
private fun Stepper(label: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onMinus) { Icon(Icons.Rounded.Remove, "weniger", tint = Z.Text) }
        Text(label, fontSize = 17.sp, modifier = Modifier.weight(1f), textAlign = TextAlign.Center, color = Z.Text)
        IconButton(onClick = onPlus) { Icon(Icons.Rounded.Add, "mehr", tint = Z.Text) }
    }
}

@Composable
private fun Hint(text: String) = Text(text, color = Z.TextSoft, fontSize = 13.sp)

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, password: Boolean = false) {
    var show by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, label = { Text(label) }, singleLine = true, modifier = modifier,
        visualTransformation = if (password && !show) PasswordVisualTransformation() else VisualTransformation.None,
        trailingIcon = { if (password) TextButton(onClick = { show = !show }) { Text(if (show) "Verbergen" else "Zeigen") } },
    )
}

// ---------------------------------------------------------------- Fenster-Inhalt

/** Dialoge, die über den Einstellungen liegen. */
private sealed class Overlay {
    data class Pin(val flow: String) : Overlay()
    data class Time(val day: Int, val window: Int, val isOn: Boolean) : Overlay()
    data object Exclude : Overlay()
}

@Composable
fun SettingsScreen(onQuit: () -> Unit) {
    var overlay by remember { mutableStateOf<Overlay?>(null) }
    LaunchedEffect(Unit) { while (true) { delay(2000); Ticker.tick++ } }
    Box(Modifier.fillMaxSize().background(Z.Bg)) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(Modifier.widthIn(max = 900.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Header(onQuit, onPin = { overlay = Overlay.Pin(it) })
                CrashLog.read()?.let { CrashSection(it) }
                StartSection()
                VisitorKioskSection(onPin = { overlay = Overlay.Pin(it) })
                ScheduleSection(onTime = { d, w, on -> overlay = Overlay.Time(d, w, on) })
                LocalFolderSection()
                SmbSection()
                ExcludeSection(onOpen = { overlay = Overlay.Exclude })
                FlowSection()
                OverlaySection()
                WeatherSection()
                ThemeSection()
                UpdateSection()
                Spacer(Modifier.height(40.dp))
            }
        }
        when (val o = overlay) {
            is Overlay.Pin -> PinFlow(o.flow, onDone = { overlay = it?.let { f -> Overlay.Pin(f) } })
            is Overlay.Time -> TimeDialog(o) { overlay = null }
            Overlay.Exclude -> FolderPicker { overlay = null }
            null -> {}
        }
        Desk.message?.let { msg ->
            LaunchedEffect(msg) { delay(5000); if (Desk.message == msg) Desk.message = null }
            Snackbar(
                Modifier.align(Alignment.BottomCenter).padding(16.dp),
                action = { TextButton(onClick = { Desk.message = null }) { Text("OK") } },
            ) { Text(msg) }
        }
    }
}

/** Alle 2 s neu zeichnen, was nicht von selbst aktualisiert (Fotoanzahl, Leerlauf-Erkennung). */
private object Ticker { var tick by mutableIntStateOf(0) }

@Composable
private fun Header(onQuit: () -> Unit, onPin: (String) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp, bottom = 4.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            Box(Modifier.size(16.dp, 34.dp).background(Color(0xFF4C8DF6), RoundedCornerShape(4.dp)))
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Box(Modifier.size(14.dp, 15.5.dp).background(Color(0xFF26A69A), RoundedCornerShape(4.dp)))
                Box(Modifier.size(14.dp, 15.5.dp).background(Color(0xFFF5B942), RoundedCornerShape(4.dp)))
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text("HOLOPIX", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Z.Text)
            Text("Foto-Collage als Bildschirmschoner · Linux · Version ${Updater.current}", fontSize = 14.sp, color = Z.TextSoft)
        }
        IconButton(
            onClick = { if (Desk.visitorMode && Desk.kioskPinSet) onPin("off") else Desk.setVisitor(!Desk.visitorMode) },
            modifier = Modifier.clip(CircleShape).background(if (Desk.visitorMode) Z.Primary else Color.Transparent),
        ) { Icon(Icons.Rounded.Celebration, "Besuchermodus", tint = if (Desk.visitorMode) Z.OnPrimary else Z.TextSoft) }
        IconButton(
            onClick = { if (Desk.kioskMode && Desk.kioskPinSet) onPin("off") else Desk.setKiosk(!Desk.kioskMode) },
            modifier = Modifier.clip(CircleShape).background(if (Desk.kioskMode) Z.Primary else Color.Transparent),
        ) { Icon(Icons.Rounded.Lock, "Kiosk-Modus", tint = if (Desk.kioskMode) Z.OnPrimary else Z.TextSoft) }
        Spacer(Modifier.width(8.dp))
        Button(onClick = { Desk.startScreensaver() }) { Text("Jetzt starten") }
        Spacer(Modifier.width(8.dp))
        OutlinedButton(onClick = {
            if (Desk.kioskMode && Desk.kioskPinSet) Desk.message = "Zuerst den Kiosk-Modus (mit PIN) ausschalten" else onQuit()
        }) { Text("Beenden") }
    }
}

@Composable
private fun CrashSection(crash: String) {
    Section("Letzter Absturz") {
        Hint("Diese Angaben helfen bei der Fehlersuche:")
        Text(crash.lines().take(14).joinToString("\n"), fontSize = 11.sp, color = Z.Text, fontFamily = FontFamily.Monospace)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                try {
                    java.awt.Toolkit.getDefaultToolkit().systemClipboard.setContents(java.awt.datatransfer.StringSelection(crash), null)
                    Desk.message = "Kopiert"
                } catch (e: Exception) { }
            }) { Text("Kopieren") }
            TextButton(onClick = { CrashLog.clear(); Desk.message = "Ausgeblendet" }) { Text("Ausblenden") }
        }
    }
}

// ---------------------------------------------------------------- Start & Leerlauf

@Composable
private fun StartSection() {
    @Suppress("UNUSED_VARIABLE") val t = Ticker.tick
    val p = Desk.prefs
    Section("Automatisch starten") {
        var enabled by remember { mutableStateOf(p.enabled) }
        SwitchRow("Bildschirmschoner nach Leerlauf starten", enabled) { enabled = it; p.enabled = it }
        Text("Status: ${Desk.status}", color = Z.Primary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        var minutes by remember { mutableIntStateOf(p.idleMinutes) }
        Stepper("Start nach $minutes Min ohne Bedienung",
            onMinus = { minutes = (minutes - 1).coerceAtLeast(1); p.idleMinutes = minutes },
            onPlus = { minutes += 1; p.idleMinutes = minutes })
        var keep by remember { mutableStateOf(p.keepAwake) }
        var media by remember { mutableStateOf(p.skipWhileMedia) }
        var ac by remember { mutableStateOf(p.onlyOnAc) }
        var all by remember { mutableStateOf(p.allScreens) }
        var auto by remember { mutableStateOf(Autostart.enabled) }
        SwitchRow("Display nicht automatisch ausschalten (im Zeitplan)", keep) { keep = it; p.keepAwake = it }
        SwitchRow("Nicht starten, während Musik/Video läuft", media) { media = it; p.skipWhileMedia = it }
        SwitchRow("Nur am Netzteil starten (Laptop)", ac) { ac = it; p.onlyOnAc = it }
        SwitchRow("Auf allen Bildschirmen zeigen", all) { all = it; p.allScreens = it }
        SwitchRow("Beim Anmelden automatisch starten", auto) { auto = it; p.autostart = it; Autostart.set(it) }
        Text("Leerlauf-Erkennung: ${Idle.method} · Display wach halten: ${KeepAwake.method}", color = Z.TextSoft, fontSize = 13.sp)
        if (Idle.limited) Text(
            "Die Leerlaufzeit lässt sich auf diesem System nur über Mausbewegungen erkennen. Für Tastatur und Maus „xprintidle“ " +
                "installieren (sudo apt install xprintidle bzw. sudo dnf install xprintidle) – unter GNOME klappt es auch ohne.",
            color = Z.Warn, fontSize = 14.sp,
        )
        Hint("HOLOPIX läuft im Hintergrund weiter, wenn dieses Fenster geschlossen wird (Symbol in der Leiste, falls unterstützt). " +
            "Erneutes Öffnen aus dem Startmenü zeigt die Einstellungen. Die Bildschirmsperre des Systems sollte länger als die Leerlaufzeit eingestellt sein.")
    }
}

// ---------------------------------------------------------------- Besucher & Kiosk

@Composable
private fun VisitorKioskSection(onPin: (String) -> Unit) {
    Section("Besuchermodus & Kiosk-Modus") {
        SwitchRow("Besuchermodus – Display und Bildschirmschoner bleiben an, Zeitplan pausiert, Kiosk-Modus aktiv", Desk.visitorMode) {
            if (!it && Desk.kioskPinSet && Desk.kioskMode) onPin("off") else Desk.setVisitor(it)
        }
        SwitchRow("Kiosk-Modus – nur Bildschirmschoner, Klicken und Tasten beenden ihn nicht", Desk.kioskMode) {
            if (!it && Desk.kioskPinSet) onPin("off") else Desk.setKiosk(it)
        }
        Hint("Beenden des Kiosk-Modus: 4× schnell klicken" + (if (Desk.kioskPinSet) " und PIN eingeben." else ".") +
            " Zeitplan und Einschalten von Hand bleiben wie eingestellt.")
        Text(if (Desk.kioskPinSet) "PIN aktiv" else "Keine PIN vergeben", color = Z.Text, fontSize = 15.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!Desk.kioskPinSet) Button(onClick = { onPin("set1") }) { Text("PIN vergeben") }
            else {
                OutlinedButton(onClick = { onPin("change") }) { Text("PIN ändern") }
                OutlinedButton(onClick = { onPin("remove") }) { Text("PIN entfernen") }
            }
        }
    }
}

private var newPin = ""

/** PIN-Abläufe wie in der Android-App: "off", "set1"/"set2", "change", "remove". */
@Composable
private fun PinFlow(flow: String, onDone: (String?) -> Unit) {
    androidx.compose.runtime.key(flow) {
        PinPad(
            title = when (flow) {
                "off" -> "PIN zum Beenden des Kiosk-Modus"
                "change" -> "Aktuelle PIN eingeben"
                "remove" -> "Aktuelle PIN zum Entfernen"
                "set1" -> "Neue PIN (4–8 Ziffern)"
                else -> "Neue PIN wiederholen"
            },
            onSubmit = { pin ->
                when (flow) {
                    "off" -> if (!Desk.checkKioskPin(pin)) false else { Desk.setKiosk(false); onDone(null); true }
                    "change" -> if (!Desk.checkKioskPin(pin)) false else { onDone("set1"); true }
                    "remove" -> if (!Desk.checkKioskPin(pin)) false else { Desk.setKioskPin(null); Desk.message = "PIN entfernt"; onDone(null); true }
                    "set1" -> if (pin.length < 4) { Desk.message = "Die PIN braucht mindestens 4 Ziffern"; false } else { newPin = pin; onDone("set2"); true }
                    else -> if (pin != newPin) { Desk.message = "Die PINs stimmen nicht überein – bitte neu eingeben"; onDone("set1"); true }
                    else { Desk.setKioskPin(pin); newPin = ""; Desk.message = "PIN gespeichert"; onDone(null); true }
                }
            },
            onCancel = { onDone(null) },
        )
    }
}

// ---------------------------------------------------------------- Zeitplan

private val WEEKDAYS = listOf("Montag", "Dienstag", "Mittwoch", "Donnerstag", "Freitag", "Samstag", "Sonntag")

private object PlanStore {
    var plans by mutableStateOf(Schedule.fromJson(Desk.prefs.displayPlan))
    fun set(i: Int, plan: DayPlan) { plans = plans.toMutableList().also { it[i] = plan }; Desk.prefs.displayPlan = Schedule.toJson(plans) }
    fun copyToAll(i: Int) { val src = plans[i]; plans = List(7) { src }; Desk.prefs.displayPlan = Schedule.toJson(plans) }
}

@Composable
private fun ScheduleSection(onTime: (Int, Int, Boolean) -> Unit) {
    val p = Desk.prefs
    Section("Display-Zeitplan") {
        var on by remember { mutableStateOf(p.displayScheduleEnabled) }
        SwitchRow("Display nach Zeitplan einschalten", on) {
            on = it; p.displayScheduleEnabled = it
            if (it && p.displayPlan.isBlank()) p.displayPlan = Schedule.toJson(PlanStore.plans)
        }
        if (on) {
            Hint("Pro Wochentag ein oder mehrere Zeiträume. Zu Beginn weckt HOLOPIX das Display und startet den Bildschirmschoner " +
                "(Schalter aus = „nur Display“: nur einschalten, kein Bildschirmschoner). Außerhalb eines Zeitraums hält HOLOPIX das Display " +
                "nicht wach – das System schaltet es nach seinem Zeitlimit aus. Tag nicht angehakt oder ohne Zeitraum = Display bleibt aus, " +
                "ganztägig = 00:00–00:00. Der Rechner muss dafür laufen (nicht im Ruhezustand sein).")
            PlanStore.plans.forEachIndexed { i, plan ->
                Column(Modifier.fillMaxWidth().background(Z.Chip, RoundedCornerShape(12.dp)).padding(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = plan.active, onCheckedChange = { PlanStore.set(i, plan.copy(active = it)) })
                        Text(WEEKDAYS[i], color = Z.Text, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        if (!plan.active) Text("Display bleibt aus", color = Z.TextSoft)
                        else {
                            TextButton(onClick = {
                                val start = plan.windows.lastOrNull()?.off?.plusHours(1) ?: LocalTime.of(16, 0)
                                PlanStore.set(i, plan.copy(windows = plan.windows + OnWindow(start, start.plusHours(2))))
                            }) { Text("+ Zeitraum") }
                            if (i == 0) TextButton(onClick = { PlanStore.copyToAll(0) }) { Text("Für alle Tage") }
                        }
                    }
                    if (plan.active) {
                        if (plan.windows.isEmpty()) Text("Kein Zeitraum – Display bleibt aus", color = Z.TextSoft, fontSize = 13.sp, modifier = Modifier.padding(start = 48.dp))
                        plan.windows.forEachIndexed { wi, w ->
                            FlowRow(Modifier.padding(start = 40.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { onTime(i, wi, true) }) { Text("An ${w.on}") }
                                Text("–", color = Z.TextSoft, modifier = Modifier.align(Alignment.CenterVertically))
                                OutlinedButton(onClick = { onTime(i, wi, false) }) { Text("Aus ${w.off}") }
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.align(Alignment.CenterVertically)) {
                                    Switch(w.screensaver, { s -> PlanStore.set(i, plan.copy(windows = plan.windows.mapIndexed { k, x -> if (k == wi) x.copy(screensaver = s) else x })) })
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (w.screensaver) "Bildschirmschoner" else "nur Display", color = if (w.screensaver) Z.Text else Z.TextSoft, fontSize = 14.sp)
                                }
                                IconButton(onClick = { PlanStore.set(i, plan.copy(windows = plan.windows.filterIndexed { k, _ -> k != wi })) }) {
                                    Icon(Icons.Rounded.Close, "Zeitraum entfernen", tint = Z.TextSoft)
                                }
                            }
                        }
                    }
                }
            }
            val now = LocalDateTime.now()
            val win = Schedule.windowAt(PlanStore.plans, now)
            Text("Jetzt laut Zeitplan: Display " + when {
                win == null -> "aus – nur nach Einschalten von Hand, bis zum Zeitlimit des Systems"
                win.screensaver -> "an – Bildschirmschoner aktiv"
                else -> "an – nur Display, kein Bildschirmschoner"
            } + " · " + Schedule.todayText(PlanStore.plans, now), color = if (win != null) Z.Primary else Z.Warn, fontSize = 14.sp)
            Schedule.nextChange(PlanStore.plans, now)?.let { n ->
                Text("Nächste Änderung: Display ${if (Schedule.isOn(PlanStore.plans, n)) "an" else "aus"} am " +
                    n.format(DateTimeFormatter.ofPattern("EEEE, HH:mm", Locale.GERMAN)), color = Z.TextSoft, fontSize = 14.sp)
            }
            var unlock by remember { mutableStateOf(p.unlockOnWake) }
            SwitchRow("Beim Einschalten nach Zeitplan die Bildschirmsperre aufheben", unlock) { unlock = it; p.unlockOnWake = it }
            Hint("Entspricht „Sperrbildschirm überspringen“ der Android-App (über loginctl unlock-session). Nur auf Geräten nutzen, " +
                "an die niemand Unbefugtes kommt – danach ist die Sitzung ohne Passwort offen.")
            OutlinedButton(onClick = {
                Desk.message = "Display jetzt ausschalten/sperren – in 15 Sekunden weckt HOLOPIX es wieder."
                Desk.scope.launch { delay(15_000); withContext(Dispatchers.IO) { Screen.wake(p.unlockOnWake) }; Desk.startScreensaver() }
            }) { Text("Testen: in 15 s einschalten") }
        }
    }
}

@Composable
private fun TimeDialog(o: Overlay.Time, onClose: () -> Unit) {
    val plan = PlanStore.plans[o.day]
    val w = plan.windows.getOrNull(o.window) ?: run { onClose(); return }
    var t by remember { mutableStateOf(if (o.isOn) w.on else w.off) }
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable { onClose() }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(380.dp).background(Z.Card, RoundedCornerShape(20.dp))
                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("${WEEKDAYS[o.day]}: Display ${if (o.isOn) "an" else "aus"}", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = Z.Text)
            Text(t.toString(), fontSize = 44.sp, color = Z.Text, modifier = Modifier.align(Alignment.CenterHorizontally))
            Stepper("Stunde", onMinus = { t = t.minusHours(1) }, onPlus = { t = t.plusHours(1) })
            Stepper("Minute (5er-Schritte)", onMinus = { t = t.minusMinutes(5) }, onPlus = { t = t.plusMinutes(5) })
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.align(Alignment.End)) {
                TextButton(onClick = onClose) { Text("Abbrechen") }
                Button(onClick = {
                    val nw = if (o.isOn) w.copy(on = t) else w.copy(off = t)
                    PlanStore.set(o.day, plan.copy(windows = plan.windows.mapIndexed { k, x -> if (k == o.window) nw else x }.sortedBy { it.on }))
                    onClose()
                }) { Text("OK") }
            }
        }
    }
}

// ---------------------------------------------------------------- Fotoquellen

private object SourceState {
    var localFolders by mutableStateOf(Desk.prefs.localFolders)
    var excluded by mutableStateOf(Desk.prefs.excludedFolders)
    fun changed() { Desk.collage.clear() }
}

/** Ordner wählen: zenity (GNOME) oder kdialog (KDE), sonst Java-Dialog. */
private suspend fun chooseFolder(): String? = when {
    Sh.has("zenity") -> withContext(Dispatchers.IO) { Sh.run("zenity", "--file-selection", "--directory", "--title=Foto-Ordner wählen", timeoutMs = 3_600_000) }
    Sh.has("kdialog") -> withContext(Dispatchers.IO) { Sh.run("kdialog", "--getexistingdirectory", System.getProperty("user.home"), "--title", "Foto-Ordner wählen", timeoutMs = 3_600_000) }
    else -> withContext(Dispatchers.Main) {
        val fc = javax.swing.JFileChooser(System.getProperty("user.home")).apply {
            fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
            dialogTitle = "Foto-Ordner wählen"
        }
        if (fc.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) fc.selectedFile.absolutePath else null
    }
}

@Composable
private fun ScanRow() {
    @Suppress("UNUSED_VARIABLE") val t = Ticker.tick
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { Scanner.ensureScan() }, enabled = !Scanner.running) {
            Text(if (Scanner.running) "Suche Fotos … ${Scanner.found}" else "Fotos einlesen")
        }
        OutlinedButton(onClick = { Desk.startScreensaver() }) { Text("Jetzt starten") }
    }
    val count = Desk.collage.photoCount
    if (count > 0 || Desk.collage.excludedCount > 0) Text(
        "$count Fotos werden gezeigt" + (if (Desk.collage.excludedCount > 0) " · ${Desk.collage.excludedCount} ausgeschlossen" else ""),
        color = Z.TextSoft, fontSize = 14.sp,
    )
    Scanner.error?.let { Text("Fehler: $it", color = Z.Warn, fontSize = 14.sp) }
}

@Composable
private fun LocalFolderSection() {
    val scope = rememberCoroutineScope()
    Section("Fotoquelle · Ordner am Rechner") {
        Hint("Ordner mit Fotos wählen (jpg, png, webp) – Unterordner werden mitgenommen, mehrere Ordner möglich. Auch eingebundene " +
            "Netzlaufwerke gehen (z. B. /mnt/nas/Fotos). Zusammen mit der SMB-Freigabe werden alle Fotos gemischt. HEIC kann Linux/Java nicht lesen.")
        SourceState.localFolders.forEach { f ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("📁  $f", modifier = Modifier.weight(1f), color = if (File(f).isDirectory) Z.Text else Z.Warn)
                TextButton(onClick = {
                    SourceState.localFolders = SourceState.localFolders - f; Desk.prefs.localFolders = SourceState.localFolders; SourceState.changed()
                }) { Text("Entfernen") }
            }
        }
        Button(onClick = {
            scope.launch {
                val dir = chooseFolder()?.trim()?.takeIf { it.isNotBlank() } ?: return@launch
                if (dir !in SourceState.localFolders) {
                    SourceState.localFolders = SourceState.localFolders + dir; Desk.prefs.localFolders = SourceState.localFolders
                    SourceState.changed(); Scanner.ensureScan()
                }
            }
        }) { Text("Ordner hinzufügen") }
        ScanRow()
    }
}

@Composable
private fun SmbSection() {
    val p = Desk.prefs
    val scope = rememberCoroutineScope()
    Section("Fotoquelle · SMB-Freigabe (NAS)") {
        var host by remember { mutableStateOf(p.smbHost) }
        var share by remember { mutableStateOf(p.smbShare) }
        var path by remember { mutableStateOf(p.smbPath) }
        var user by remember { mutableStateOf(p.smbUser) }
        var pw by remember { mutableStateOf(p.smbPassword) }
        var domain by remember { mutableStateOf(p.smbDomain) }
        var smb1 by remember { mutableStateOf(p.smbAllowSmb1) }
        var guest by remember { mutableStateOf(p.smbGuest) }
        var steps by remember { mutableStateOf<List<SmbStep>>(emptyList()) }
        var testing by remember { mutableStateOf(false) }
        fun save() {
            val changed = host.trim() != p.smbHost || share.trim() != p.smbShare || path.trim() != p.smbPath || user.trim() != p.smbUser ||
                pw != p.smbPassword || domain.trim() != p.smbDomain || smb1 != p.smbAllowSmb1 || guest != p.smbGuest
            p.smbHost = host.trim(); p.smbShare = share.trim(); p.smbPath = path.trim(); p.smbUser = user.trim()
            p.smbPassword = pw; p.smbDomain = domain.trim(); p.smbAllowSmb1 = smb1; p.smbGuest = guest
            if (changed) SourceState.changed()
        }
        FlowRow(maxItemsInEachRow = 3, horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field(host, { host = it }, "Server (IP/Name oder \\\\NAS\\Fotos)", Modifier.weight(1f))
            Field(share, { share = it }, "Freigabe", Modifier.weight(1f))
            Field(path, { path = it }, "Unterordner (optional)", Modifier.weight(1f))
            Field(user, { user = it }, "Benutzer (leer = Gast)", Modifier.weight(1f))
            Field(pw, { pw = it }, "Passwort", Modifier.weight(1f), password = true)
            Field(domain, { domain = it }, "Domäne (optional)", Modifier.weight(1f))
        }
        SwitchRow("Als Gast anmelden (wenn kein Benutzer)", guest) { guest = it }
        SwitchRow("Alte NAS erlauben (SMB1)", smb1) { smb1 = it }
        val parsed = SmbSource.parse(host, share, path)
        if (parsed.host.isNotBlank()) Text("Adresse: ${parsed.url}", color = Z.TextSoft, fontSize = 14.sp)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                save(); testing = true; steps = emptyList()
                scope.launch { try { Desk.smb.diagnose { steps = it } } finally { testing = false } }
            }, enabled = !testing) { Text(if (testing) "Teste …" else "Verbindung testen") }
            OutlinedButton(onClick = { save(); Scanner.ensureScan() }, enabled = !Scanner.running) { Text("Speichern & Fotos einlesen") }
        }
        if (steps.isNotEmpty()) Column(
            Modifier.fillMaxWidth().background(Z.Chip, RoundedCornerShape(12.dp)).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            steps.forEach { s ->
                Row {
                    Text(when (s.ok) { true -> "✓"; false -> "✗"; null -> "…" },
                        color = when (s.ok) { true -> Z.Primary; false -> Z.Warn; null -> Z.TextSoft },
                        fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(26.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.title, fontWeight = FontWeight.Medium, color = Z.Text, fontSize = 15.sp)
                        Text(s.detail, color = if (s.ok == false) Z.Warn else Z.TextSoft, fontSize = 14.sp)
                    }
                }
            }
        }
        androidx.compose.runtime.DisposableEffect(Unit) { onDispose { save() } }
        LaunchedEffect(host, share, path, user, pw, domain, smb1, guest) { delay(1500); save() }
    }
}

// ---------------------------------------------------------------- Ordner ausschließen

private fun sourceRoots(): List<String> = buildList {
    val p = Desk.prefs
    if (p.smbConfigured) add(Folders.key(SmbSource.parse(p.smbHost, p.smbShare, p.smbPath).url))
    p.localFolders.forEach { add(LocalSource.folderKey(File(it))) }
}

private fun setFolderShown(key: String, shown: Boolean) {
    val cur = SourceState.excluded
    SourceState.excluded = if (shown) cur - key else cur.filterNot { it.startsWith(key) } + key
    Desk.prefs.excludedFolders = SourceState.excluded
    Desk.collage.applyExclusions()
}

@Composable
private fun ExcludeSection(onOpen: () -> Unit) {
    Section("Fotoquelle · Ordner ausschließen") {
        Hint("Einzelne Ordner samt Unterordnern von der Anzeige ausnehmen – am Rechner genauso wie auf der SMB-Freigabe. " +
            "Ausgeschlossene Ordner werden auch nicht mehr durchsucht.")
        if (SourceState.excluded.isEmpty()) Text("Kein Ordner ausgeschlossen.", color = Z.Text, fontSize = 15.sp)
        SourceState.excluded.sortedBy { it.lowercase() }.forEach { key ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text((if (key.startsWith("smb://")) "🖧  " else "📁  ") + Folders.label(key), Modifier.weight(1f), color = Z.Text)
                TextButton(onClick = { setFolderShown(key, true); Scanner.ensureScan() }) { Text("Wieder zeigen") }
            }
        }
        Button(onClick = onOpen) { Text("Ordner auswählen") }
    }
}

@Composable
private fun FolderPicker(onClose: () -> Unit) {
    var rows by remember { mutableStateOf<List<Folders.Row>?>(null) }
    var query by remember { mutableStateOf("") }
    var rescan by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        rows = withContext(Dispatchers.Default) {
            if (!Desk.collage.indexLoaded) Desk.collage.loadCache()
            Folders.tree(Desk.collage.folderCounts(), Desk.prefs.excludedFolders, sourceRoots())
        }
    }
    fun close() { onClose(); if (rescan) Scanner.ensureScan() }
    Column(Modifier.fillMaxSize().background(Z.Bg).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Welche Ordner sollen gezeigt werden?", fontSize = 21.sp, fontWeight = FontWeight.SemiBold, color = Z.Text)
                Text("Haken entfernen = Ordner samt Unterordnern nicht zeigen", fontSize = 14.sp, color = Z.TextSoft)
            }
            Button(onClick = { close() }) { Text("Fertig") }
        }
        OutlinedTextField(query, { query = it }, label = { Text("Ordner suchen") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val all = rows
        when {
            all == null -> Text("Lade Ordnerliste …", color = Z.TextSoft)
            all.isEmpty() -> Text("Noch keine Ordner bekannt – zuerst eine Fotoquelle einrichten und die Fotos einlesen.", color = Z.Text)
            else -> {
                val q = query.trim()
                val list = if (q.isEmpty()) all else all.filter { it.path.contains(q, ignoreCase = true) }
                val excluded = SourceState.excluded
                LazyColumn(Modifier.weight(1f).fillMaxWidth().background(Z.Card, RoundedCornerShape(16.dp)).padding(vertical = 6.dp)) {
                    items(list, key = { it.key }) { r ->
                        val self = r.key in excluded
                        val viaParent = !self && excluded.any { r.key.startsWith(it) }
                        Row(
                            Modifier.fillMaxWidth().clickable(enabled = !viaParent) { setFolderShown(r.key, self); if (self) rescan = true }
                                .padding(start = (8 + (if (q.isEmpty()) r.depth * 22 else 0)).dp, end = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = !self && !viaParent, onCheckedChange = { setFolderShown(r.key, it); if (it) rescan = true }, enabled = !viaParent)
                            Column(Modifier.weight(1f)) {
                                Text(if (q.isEmpty()) r.name else r.path, color = if (self || viaParent) Z.TextSoft else Z.Text,
                                    fontWeight = if (r.depth == 0 && q.isEmpty()) FontWeight.SemiBold else FontWeight.Normal, fontSize = 15.sp)
                                val note = when {
                                    self -> "ausgeschlossen"
                                    viaParent -> "über den Oberordner ausgeschlossen"
                                    r.depth == 0 -> if (r.key.startsWith("smb://")) "Netzwerk (SMB)" else "Ordner am Rechner"
                                    else -> null
                                }
                                if (note != null) Text(note, color = if (self) Z.Warn else Z.TextSoft, fontSize = 12.sp)
                            }
                            Text(if (r.total > 0) "${r.total} Fotos" else if (self || viaParent) "nicht eingelesen" else "–", color = Z.TextSoft, fontSize = 13.sp)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Ablauf, Overlay, Wetter, Darstellung, Updates

@Composable
private fun FlowSection() {
    val p = Desk.prefs
    Section("Ablauf") {
        var seconds by remember { mutableIntStateOf(p.collageSeconds) }
        Stepper("Bildwechsel alle $seconds s", onMinus = { seconds = (seconds - 5).coerceAtLeast(5); p.collageSeconds = seconds },
            onPlus = { seconds += 5; p.collageSeconds = seconds })
        var maxPhotos by remember { mutableIntStateOf(p.collageMaxPhotos) }
        Stepper(if (maxPhotos == 0) "Fotos je Collage: automatisch (nach Bildschirmgröße)" else if (maxPhotos == 1) "Immer nur 1 Foto" else "Höchstens $maxPhotos Fotos je Collage",
            onMinus = { maxPhotos = if (maxPhotos == 0) 6 else (maxPhotos - 1).coerceAtLeast(1); p.collageMaxPhotos = maxPhotos },
            onPlus = { maxPhotos = if (maxPhotos == 0 || maxPhotos >= 7) 0 else maxPhotos + 1; p.collageMaxPhotos = maxPhotos })
        Hint("Gleicher Collage-Algorithmus wie auf dem Tablet: Fotos aus demselben Ordner, wechselnde Anordnungen, kein Ordner zweimal " +
            "hintereinander, keine Serienbilder nebeneinander.")
        var smart by remember { mutableStateOf(p.smartCrop) }
        SwitchRow("Motiverkennung mit lokaler KI", smart) { smart = it; p.smartCrop = it }
        Hint(
            if (smart) "Zwei kleine KI-Modelle laufen direkt auf diesem Rechner (offline, nichts verlässt das Gerät): " +
                "YuNet findet Gesichter, U²-Net erkennt das Hauptmotiv (Menschen, Tiere, Gegenstände). Die Anordnung wird so gewählt, " +
                "dass Gesichter und Motiv ganz zu sehen sind; Ausschnitt und Zoom liegen darauf. Jedes Foto wird nur einmal analysiert " +
                "(bisher ${remember { at.b05.holopix.data.VisionCache.size() }})." +
                (at.b05.holopix.data.Vision.error?.let { " Hinweis: KI nicht verfügbar ($it)." } ?: "")
            else "Aus: Ausschnitt leicht oberhalb der Mitte, keine Gesichts- und Motiverkennung."
        )
    }
}

private val POSITIONS = listOf("tl" to "Oben links", "tr" to "Oben rechts", "bl" to "Unten links", "bc" to "Unten Mitte", "br" to "Unten rechts", "split" to "Geteilt")

@Composable
private fun OverlaySection() {
    val p = Desk.prefs
    Section("Overlay (Uhr & Infos)") {
        var pos by remember { mutableStateOf(p.ssOverlayPos) }
        var size by remember { mutableIntStateOf(p.ssOverlaySize) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            POSITIONS.forEach { (k, l) -> FilterChip(selected = pos == k, onClick = { pos = k; p.ssOverlayPos = k }, label = { Text(l) }) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "Klein", 1 to "Mittel", 2 to "Groß").forEach { (k, l) -> FilterChip(selected = size == k, onClick = { size = k; p.ssOverlaySize = k }, label = { Text(l) }) }
        }
        var clock by remember { mutableStateOf(p.ssShowClock) }
        var date by remember { mutableStateOf(p.ssShowDate) }
        var caption by remember { mutableStateOf(p.ssShowCaption) }
        var shift by remember { mutableStateOf(p.ssPixelShift) }
        var swap by remember { mutableStateOf(p.ssOverlaySwap) }
        SwitchRow("Uhr", clock) { clock = it; p.ssShowClock = it }
        SwitchRow("Datum", date) { date = it; p.ssShowDate = it }
        SwitchRow("Bildunterschrift (Ordner & Aufnahmedatum)", caption) { caption = it; p.ssShowCaption = it }
        Text("Einbrennschutz", color = Z.Text, fontWeight = FontWeight.Medium)
        SwitchRow("Uhr, Datum und Wetter wandern langsam", shift) { shift = it; p.ssPixelShift = it }
        SwitchRow("Seitenwechsel alle 30 Minuten (links ↔ rechts)", swap) { swap = it; p.ssOverlaySwap = it }
    }
}

@Composable
private fun WeatherSection() {
    val p = Desk.prefs
    val scope = rememberCoroutineScope()
    Section("Widget · Wetter") {
        var on by remember { mutableStateOf(p.ssShowWeather) }
        SwitchRow("Im Bildschirmschoner anzeigen", on) { on = it; p.ssShowWeather = it; if (it) scope.launch { Desk.refreshWeather(true) } }
        if (on) {
            var style by remember { mutableStateOf(p.ssWeatherStyle) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = style == "full", onClick = { style = "full"; p.ssWeatherStyle = "full" }, label = { Text("Ausführlich") })
                FilterChip(selected = style == "compact", onClick = { style = "compact"; p.ssWeatherStyle = "compact" }, label = { Text("Kompakt (Symbol + Temperatur)") })
            }
            var city by remember { mutableStateOf(p.weatherCity) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Field(city, { city = it }, "Ort", Modifier.weight(1f))
                Spacer(Modifier.width(10.dp))
                Button(onClick = {
                    scope.launch {
                        try {
                            val place = Desk.weatherApi.geocode(city)
                            p.weatherCity = place.name; p.weatherLat = place.lat.toString(); p.weatherLon = place.lon.toString()
                            Desk.refreshWeather(true); Desk.message = "Wetterort: ${place.name}"
                        } catch (e: Exception) { Desk.message = e.message ?: "Ort nicht gefunden" }
                    }
                }) { Text("Übernehmen") }
            }
            LaunchedEffect(Unit) { Desk.refreshWeather() }
            Desk.weather?.let { w ->
                val (icon, line) = weatherLine(w, compact = style == "compact")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(icon, null, tint = Z.Primary); Spacer(Modifier.width(8.dp)); Text("${w.city}: $line", color = Z.Text)
                }
            }
            Hint("Wetterdaten von Open-Meteo (kostenlos, ohne Schlüssel).")
        }
    }
}

@Composable
private fun ThemeSection() {
    val p = Desk.prefs
    Section("Darstellung") {
        var mode by remember { mutableStateOf(p.themeMode) }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("system" to "Wie System", "light" to "Hell", "dark" to "Dunkel").forEach { (k, l) ->
                FilterChip(selected = mode == k, onClick = { mode = k; p.themeMode = k; applyTheme() }, label = { Text(l) })
            }
        }
    }
}

@Composable
private fun UpdateSection() {
    val p = Desk.prefs
    val scope = rememberCoroutineScope()
    Section("Updates") {
        var auto by remember { mutableStateOf(p.autoUpdate) }
        var progress by remember { mutableStateOf<Float?>(null) }
        Hint("Installierte Version: ${Updater.current} (" + when (Updater.packageKind) { "deb" -> "Debian-Paket"; "rpm" -> "RPM-Paket"; else -> "nicht als Paket installiert" } +
            ") · Quelle: github.com/${Updater.REPO}/releases")
        SwitchRow("Automatisch nach Updates suchen", auto) { auto = it; p.autoUpdate = it }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                scope.launch {
                    try { Desk.update = Updater.check(); if (Desk.update == null) Desk.message = "HOLOPIX ist aktuell (${Updater.current})" }
                    catch (e: Exception) { Desk.message = "Update-Prüfung fehlgeschlagen: ${e.message}" }
                }
            }) { Text("Jetzt prüfen") }
            Desk.update?.let { u ->
                Button(onClick = {
                    scope.launch {
                        progress = 0f
                        val err = Updater.install(u) { progress = it }
                        progress = null
                        if (err == null) Desk.restart() else Desk.message = err
                    }
                }, enabled = progress == null) { Text("Version ${u.version} installieren") }
            }
        }
        progress?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
        Hint("Die Installation fragt nach dem Passwort (Administratorrechte), danach startet HOLOPIX neu.")
    }
}

/** Hell/Dunkel aus den Einstellungen bzw. dem System (GNOME/KDE/GTK-Theme). */
fun applyTheme() {
    Z.dark = when (Desk.prefs.themeMode) {
        "dark" -> true
        "light" -> false
        else -> systemDark
    }
}

val systemDark: Boolean by lazy {
    val gnome = Sh.run("gsettings", "get", "org.gnome.desktop.interface", "color-scheme")
    when {
        gnome != null && "dark" in gnome -> true
        (System.getenv("GTK_THEME") ?: "").contains("dark", ignoreCase = true) -> true
        Sh.run("gsettings", "get", "org.gnome.desktop.interface", "gtk-theme")?.contains("dark", ignoreCase = true) == true -> true
        else -> false
    }
}
