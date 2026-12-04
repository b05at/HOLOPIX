package at.b05.holopix.display

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Ein Zeitraum, in dem das Display an ist (über Mitternacht möglich, z. B. 22:00–01:00).
 * screensaver = false: "nur Display" – zur Startzeit wird nur das Display eingeschaltet und wach gehalten,
 * in diesem Zeitraum startet kein Bildschirmschoner (z. B. morgens Dashboard/Uhr statt Fotos).
 */
data class OnWindow(val on: LocalTime, val off: LocalTime, val screensaver: Boolean = true) {
    fun contains(t: LocalTime): Boolean = when {
        on == off -> true
        on.isBefore(off) -> !t.isBefore(on) && t.isBefore(off)
        else -> !t.isBefore(on) || t.isBefore(off)
    }
}

/**
 * Plan für einen Wochentag: ein oder mehrere Zeiträume, in denen das Display an ist
 * (z. B. 06:00–08:30 und 16:00–22:00). Tag nicht angehakt oder ohne Zeitraum = Display bleibt aus.
 */
data class DayPlan(val active: Boolean, val windows: List<OnWindow>) {
    // Kompatibilität mit älterem Code / Einstellungen mit nur einem Zeitraum
    constructor(active: Boolean, on: LocalTime, off: LocalTime) : this(active, listOf(OnWindow(on, off)))
}

/** Zeitplan-Logik ohne Android-Bezug – gemeinsam für Android und Linux. */
object Schedule {

    val DEFAULT: List<DayPlan> = List(7) { i ->
        // Mo–Fr 06:00–22:00, Sa–So 07:00–22:30
        if (i < 5) DayPlan(true, LocalTime.of(6, 0), LocalTime.of(22, 0))
        else DayPlan(true, LocalTime.of(7, 0), LocalTime.of(22, 30))
    }

    fun toJson(plans: List<DayPlan>): String = JSONArray().apply {
        plans.forEach { p ->
            val w = JSONArray()
            p.windows.forEach { w.put(JSONObject().put("on", it.on.toString()).put("off", it.off.toString()).put("s", it.screensaver)) }
            put(JSONObject().put("a", p.active).put("w", w))
        }
    }.toString()

    fun fromJson(raw: String?): List<DayPlan> = try {
        val a = JSONArray(raw ?: "")
        if (a.length() != 7) DEFAULT else (0 until 7).map {
            val o = a.getJSONObject(it)
            val wins = o.optJSONArray("w")?.let { w ->
                (0 until w.length()).map { i -> w.getJSONObject(i).let { x -> OnWindow(LocalTime.parse(x.getString("on")), LocalTime.parse(x.getString("off")), x.optBoolean("s", true)) } }
            } ?: listOf(OnWindow(LocalTime.parse(o.getString("on")), LocalTime.parse(o.getString("off")))) // altes Format
            DayPlan(o.getBoolean("a"), wins)
        }
    } catch (e: Exception) {
        DEFAULT
    }

    /** Soll das Display zu diesem Zeitpunkt laut Plan an sein? (Index 0 = Montag) */
    fun isOn(plans: List<DayPlan>, at: LocalDateTime): Boolean {
        val p = plans[at.dayOfWeek.value - 1]
        // Tag nicht angehakt oder ohne Zeitraum: Display bleibt aus (ganztägig an = Zeitraum 00:00–00:00)
        if (!p.active || p.windows.isEmpty()) return false
        val t = at.toLocalTime()
        return p.windows.any { it.contains(t) }
    }

    /** Aktiver Zeitraum zu diesem Zeitpunkt (null = außerhalb des Zeitplans). */
    fun windowAt(plans: List<DayPlan>, at: LocalDateTime): OnWindow? {
        val p = plans[at.dayOfWeek.value - 1]
        if (!p.active) return null
        val t = at.toLocalTime()
        // bei Überschneidung gewinnt ein Zeitraum mit Bildschirmschoner
        return p.windows.filter { it.contains(t) }.maxByOrNull { if (it.screensaver) 1 else 0 }
    }

    /**
     * Darf jetzt ein Bildschirmschoner laufen? Nein nur in einem Zeitraum "nur Display".
     * Außerhalb des Zeitplans ja (nach Einschalten von Hand bis zum Android-Zeitlimit).
     */
    fun screensaverAllowed(plans: List<DayPlan>, at: LocalDateTime): Boolean = windowAt(plans, at)?.screensaver ?: true

    /** Heutiger Plan als Text, z. B. „Mittwoch: 06:00–08:30, 16:00–22:00“ oder „Mittwoch: nicht angehakt (aus)“. */
    fun todayText(plans: List<DayPlan>, at: LocalDateTime = LocalDateTime.now()): String {
        val day = at.dayOfWeek.getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.GERMAN)
        val p = plans[at.dayOfWeek.value - 1]
        return when {
            !p.active -> "$day: nicht angehakt (Display aus)"
            p.windows.isEmpty() -> "$day: kein Zeitraum (Display aus)"
            else -> "$day: " + p.windows.joinToString(", ") { "${it.on}–${it.off}" + if (it.screensaver) "" else " (nur Display)" }
        }
    }

    /** Nächster Zeitpunkt, an dem sich der Soll-Zustand ändert (innerhalb von 8 Tagen). */
    fun nextChange(plans: List<DayPlan>, from: LocalDateTime): LocalDateTime? {
        val now = isOn(plans, from)
        val candidates = ArrayList<LocalDateTime>()
        for (d in 0..8) {
            val day: LocalDate = from.toLocalDate().plusDays(d.toLong())
            val p = plans[day.dayOfWeek.value - 1]
            candidates += day.atStartOfDay()
            p.windows.forEach { w -> candidates += day.atTime(w.on); candidates += day.atTime(w.off) }
        }
        return candidates.filter { it.isAfter(from) }.sorted().firstOrNull { isOn(plans, it) != now }
    }
}
