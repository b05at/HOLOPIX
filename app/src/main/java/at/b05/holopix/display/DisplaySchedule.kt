package at.b05.holopix.display

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import at.b05.holopix.Holo
import at.b05.holopix.ScreensaverActivity
import at.b05.holopix.data.Prefs
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId

object DisplaySchedule {

    // Plattformneutrale Zeitplan-Logik steht in ScheduleModel.kt (auch für die Linux-Version)
    val DEFAULT: List<DayPlan> get() = Schedule.DEFAULT
    fun toJson(plans: List<DayPlan>): String = Schedule.toJson(plans)
    fun fromJson(raw: String?): List<DayPlan> = Schedule.fromJson(raw)
    fun isOn(plans: List<DayPlan>, at: LocalDateTime): Boolean = Schedule.isOn(plans, at)
    fun windowAt(plans: List<DayPlan>, at: LocalDateTime): OnWindow? = Schedule.windowAt(plans, at)
    fun screensaverAllowed(plans: List<DayPlan>, at: LocalDateTime): Boolean = Schedule.screensaverAllowed(plans, at)
    fun todayText(plans: List<DayPlan>, at: LocalDateTime = LocalDateTime.now()): String = Schedule.todayText(plans, at)
    fun nextChange(plans: List<DayPlan>, from: LocalDateTime): LocalDateTime? = Schedule.nextChange(plans, from)

    // ---------- Wecker für das Ein-/Ausschalten (auch wenn das Display aus ist) ----------

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, 4711, Intent(context, DisplayAlarmReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    fun reschedule(context: Context) {
        val prefs = Prefs(context)
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        am.cancel(pending(context))
        if (!prefs.displayScheduleEnabled) return
        val next = nextChange(fromJson(prefs.displayPlan), LocalDateTime.now()) ?: return
        val at = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() + 1000
        if (exactAlarmsAllowed(context)) {
            // Wecker-Modus: wird auch im Tiefschlaf (Doze) pünktlich ausgelöst
            val show = PendingIntent.getActivity(context, 4713, Intent(context, ScreensaverActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pending(context))
        } else {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending(context))
        }
    }

    fun exactAlarmsAllowed(context: Context): Boolean {
        val am = context.getSystemService(AlarmManager::class.java) ?: return false
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
    }

    fun notificationsAllowed(context: Context): Boolean =
        androidx.core.app.NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun fullScreenAllowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < 34 || context.getSystemService(android.app.NotificationManager::class.java).canUseFullScreenIntent()

    fun batteryUnrestricted(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true

    const val WAKE_NOTIFICATION_ID = 4712
    private const val WAKE_CHANNEL = "display_wake"

    /**
     * Bildschirm einschalten – zwei Wege, weil Android je nach Version/Hersteller unterschiedlich streng ist:
     * 1. Wake-Lock mit ACQUIRE_CAUSES_WAKEUP (ältere Android-Versionen)
     * 2. Vollbild-Benachrichtigung wie bei Wecker-Apps: startet den Bildschirmschoner und schaltet das Display ein (Android 10–15)
     */
    @Suppress("DEPRECATION")
    fun wakeScreen(context: Context, screensaver: Boolean = true) {
        val pm = context.getSystemService(PowerManager::class.java) ?: return
        try {
            pm.newWakeLock(
                PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP or PowerManager.ON_AFTER_RELEASE,
                "holopix:display-on",
            ).acquire(10_000)
        } catch (e: Exception) { }
        if (pm.isInteractive) return // Display ist schon an
        try {
            val nm = context.getSystemService(android.app.NotificationManager::class.java)
            if (nm.getNotificationChannel(WAKE_CHANNEL) == null) {
                nm.createNotificationChannel(
                    android.app.NotificationChannel(WAKE_CHANNEL, "Display einschalten", android.app.NotificationManager.IMPORTANCE_HIGH).apply {
                        description = "Schaltet das Display laut Zeitplan ein"
                        setSound(null, null); enableVibration(false); setShowBadge(false)
                    }
                )
            }
            // Ziel: Bildschirmschoner – oder bei "nur Display" eine unsichtbare Seite, die nur einschaltet
            val target = if (screensaver) Intent(context, ScreensaverActivity::class.java).putExtra(ScreensaverActivity.EXTRA_WAKE, true)
            else Intent(context, at.b05.holopix.WakeActivity::class.java)
            val pi = PendingIntent.getActivity(
                context, 4714, target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = androidx.core.app.NotificationCompat.Builder(context, WAKE_CHANNEL)
                .setSmallIcon(at.b05.holopix.R.drawable.ic_notification)
                .setContentTitle("HOLOPIX")
                .setContentText("Display wird eingeschaltet")
                .setPriority(androidx.core.app.NotificationCompat.PRIORITY_MAX)
                .setCategory(androidx.core.app.NotificationCompat.CATEGORY_ALARM)
                .setFullScreenIntent(pi, true)
                .setContentIntent(pi)
                .setAutoCancel(true)
                .setTimeoutAfter(20_000)
                .build()
            nm.notify(WAKE_NOTIFICATION_ID, n)
        } catch (e: Exception) { }
    }

    /**
     * Display einschalten: immer über die Vollbild-Benachrichtigung (wie Wecker-Apps), zusätzlich direkter Start
     * des Bildschirmschoners. Nach 3 s wird das Ergebnis für die Einstellungen gespeichert.
     */
    fun wakeChecked(context: Context, pending: android.content.BroadcastReceiver.PendingResult, test: Boolean, screensaver: Boolean = true) {
        val pm = context.getSystemService(PowerManager::class.java)
        val wasOff = pm?.isInteractive == false
        wakeScreen(context, screensaver)
        if (screensaver) Holo.startScreensaver(context, wake = true)
        else try {
            context.startActivity(Intent(context, at.b05.holopix.WakeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) { }
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
            try {
                val time = LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("dd.MM. HH:mm"))
                val what = if (test) "Test" else "Zeitplan"
                Holo.prefs.wakeLastResult = when {
                    !wasOff -> if (test) "$time · $what: Display war schon an – zum Testen nach dem Tippen den Ein-/Aus-Knopf drücken" else Holo.prefs.wakeLastResult
                    pm?.isInteractive == true -> "$time · $what: Display eingeschaltet ✓" + if (screensaver) "" else " (nur Display)"
                    !fullScreenAllowed(context) -> "$time · $what: Display blieb aus – „Vollbild-Benachrichtigungen“ erlauben"
                    else -> "$time · $what: Display blieb aus"
                }
            } catch (e: Exception) { }
            pending.finish()
        }, 3000)
    }

    fun cancelWakeNotification(context: Context) {
        try { context.getSystemService(android.app.NotificationManager::class.java).cancel(WAKE_NOTIFICATION_ID) } catch (e: Exception) { }
    }

    private const val ACTION_TEST = "at.b05.holopix.WAKE_TEST"

    /** Test: in 15 Sekunden einschalten (vorher Display ausschalten). */
    fun scheduleTestWake(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val pi = PendingIntent.getBroadcast(
            context, 4715, Intent(context, DisplayAlarmReceiver::class.java).setAction(ACTION_TEST),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val at = System.currentTimeMillis() + 15_000
        if (exactAlarmsAllowed(context)) {
            val show = PendingIntent.getActivity(context, 4713, Intent(context, ScreensaverActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            am.setAlarmClock(AlarmManager.AlarmClockInfo(at, show), pi)
        } else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    fun isTest(intent: Intent) = intent.action == ACTION_TEST
}

/** Wird zum Umschaltzeitpunkt ausgelöst: weckt das Display (Bildschirmschoner) bzw. schaltet es aus und plant den nächsten Wecker. */
class DisplayAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Holo.init(context.applicationContext as android.app.Application)
        val prefs = Holo.prefs
        if (DisplaySchedule.isTest(intent)) {
            DisplaySchedule.wakeChecked(context, goAsync(), test = true)
            return
        }
        if (prefs.displayScheduleEnabled) {
            val win = DisplaySchedule.windowAt(DisplaySchedule.fromJson(prefs.displayPlan), LocalDateTime.now())
            if (win != null) {
                Holo.onUserActivity()
                // "nur Display": einschalten ohne Bildschirmschoner (auch ohne Fotoquelle möglich)
                val withSaver = win.screensaver && Holo.photos.ready
                DisplaySchedule.wakeChecked(context, goAsync(), test = false, screensaver = withSaver)
                DisplaySchedule.reschedule(context)
                return
            }
            // Ende eines Zeitraums: nichts erzwingen – der Bildschirmschoner gibt das Display frei
            // und Android schaltet es nach dem eingestellten Zeitlimit aus.
        }
        DisplaySchedule.reschedule(context)
    }
}
