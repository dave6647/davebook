package de.davebook.app

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Erinnerungen an Termine im Kalender.
 *
 * Jedes Handy plant nur für sich selbst: entweder nach dem Standard „für alle Termine“ (nur auf diesem Handy
 * eingestellt) oder nach einer eigenen Einstellung für den einzelnen Termin (die geht an beide, damit auch
 * der andere sie für einen einstellen kann). Es gibt immer nur einen Wecker – für die nächste fällige
 * Erinnerung. Klingelt er, kommen alle fälligen Erinnerungen, danach wird der nächste gestellt.
 */
object CalendarAlerts {
    private const val ACTION = "de.davebook.app.EVENT_ALERT"

    data class Setting(val times: List<String>, val popup: Boolean)

    data class Due(val event: CalEvent, val day: LocalDate, val at: Long, val popup: Boolean)

    /** Eigene Einstellung für [person] bei diesem Termin, oder null = wie alle Termine (Standard). */
    fun customFor(s: AppState, eventId: String, person: Person): EventAlert? =
        s.eventAlerts[EventAlert.key(eventId, person.id)]?.takeIf { !it.deleted }

    /** Was auf diesem Handy für den Termin gilt. null = keine Erinnerung. */
    fun effective(s: AppState, e: CalEvent, me: Person): Setting? {
        val custom = customFor(s, e.id, me)
        if (custom != null) return if (custom.times.isEmpty()) null else Setting(custom.times, custom.popup)
        val d = s.alertDefaults
        if (!d.enabled || d.times.isEmpty()) return null
        return Setting(d.times, d.popup)
    }

    private fun all(s: AppState, me: Person, now: Long, zone: ZoneId): List<Due> {
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val morning = s.alertDefaults.morningHour
        val out = ArrayList<Due>()
        for (e in s.events.values) {
            if (e.deleted) continue
            val setting = effective(s, e, me) ?: continue
            val start = EventAlertTimes.parseDate(e.date) ?: continue
            val time = EventAlertTimes.parseTime(e.time)
            for (t in EventAlertTimes.triggers(start, time, e.yearly, setting.times, morning, today, zone)) {
                out.add(Due(e, t.day, t.at, setting.popup))
            }
        }
        return out
    }

    /** Die nächste geplante Erinnerung auf diesem Handy (zum Anzeigen). */
    fun next(s: AppState, now: Long = System.currentTimeMillis()): Due? {
        val me = s.me ?: return null
        return all(s, me, now, ZoneId.systemDefault()).filter { it.at > now }.minByOrNull { it.at }
    }

    /** Text der Benachrichtigung, z. B. „Morgen um 14:00 Uhr“. */
    fun text(e: CalEvent, day: LocalDate, now: LocalDateTime): String {
        val time = EventAlertTimes.parseTime(e.time)
        val start = EventAlertTimes.parseDate(e.date)
        val end = if (!e.yearly && start != null) {
            EventAlertTimes.parseDate(e.endDate)?.takeIf { it.isAfter(start) }
        } else {
            null
        }
        return EventAlertTimes.whenText(day, time, end, now)
    }

    private fun notificationId(e: CalEvent, day: LocalDate): Int = 5000 + ((e.id + "|" + day).hashCode() and 0x3FFF)

    private fun pendingIntent(ctx: Context): PendingIntent {
        val intent = Intent(ctx, EventAlertReceiver::class.java).setAction(ACTION)
        return PendingIntent.getBroadcast(
            ctx, 0, intent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /**
     * Schickt fällige Erinnerungen und stellt den Wecker für die nächste.
     * Läuft bei jeder Änderung an Terminen oder Einstellungen, beim Wecker, nach dem Neustart und beim Öffnen der App.
     */
    @Synchronized
    fun process(ctx: Context) {
        val s = Store.state.value
        val me = s.me
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return
        val pi = pendingIntent(ctx)
        val now = System.currentTimeMillis()
        if (me == null || !s.setupDone) {
            am.cancel(pi)
            return
        }
        val zone = ZoneId.systemDefault()
        val list = all(s, me, now, zone)

        // Beim allerersten Mal (oder wenn die Uhr zurückgestellt wurde) ab jetzt zählen
        val cursor = if (s.alertCursor <= 0L || s.alertCursor > now + 60_000L) now else s.alertCursor
        val due = list.filter {
            it.at > cursor && it.at <= now &&
                EventAlertTimes.stillUseful(it.at, it.day, EventAlertTimes.parseTime(it.event.time), now, zone)
        }
        if (due.isNotEmpty()) {
            val nowLocal = LocalDateTime.now(zone)
            // Pro Termin und Tag nur eine Benachrichtigung (die neueste ersetzt die alte)
            due.groupBy { it.event.id + "|" + it.day }.values
                .map { group -> group.maxBy { it.at } }
                .forEach { d ->
                    Notifier.eventAlert(ctx, notificationId(d.event, d.day), d.event, d.day, text(d.event, d.day, nowLocal), d.popup)
                }
        }
        Store.setAlertCursor(now)

        val next = list.filter { it.at > now }.minOfOrNull { it.at }
        try {
            when {
                next == null -> am.cancel(pi)
                Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms() ->
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
                else -> am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            }
        } catch (e: Exception) {
            // Genaue Wecker nicht erlaubt – dann eben ungefähr
            try {
                if (next != null) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
            } catch (e2: Exception) {
                // Planen fehlgeschlagen – beim nächsten Öffnen erneut
            }
        }
    }

    /** Zeigt sofort eine Probe-Erinnerung, damit man sieht, wie sie aussieht (nächster Termin oder Beispiel). */
    fun preview(ctx: Context, popup: Boolean) {
        val s = Store.state.value
        val zone = ZoneId.systemDefault()
        val nowLocal = LocalDateTime.now(zone)
        val upcoming = next(s)
        if (upcoming != null) {
            Notifier.eventAlert(ctx, 4999, upcoming.event, upcoming.day, text(upcoming.event, upcoming.day, nowLocal), popup)
            return
        }
        val day = nowLocal.toLocalDate().plusDays(1)
        val sample = CalEvent(
            id = "probe",
            title = "Probe-Termin",
            date = day.toString(),
            time = "18:00",
            note = "",
            emoji = "📅",
            yearly = false,
            by = s.me?.id ?: "",
            updated = 0L,
            deleted = false,
        )
        Notifier.eventAlert(ctx, 4999, sample, day, text(sample, day, nowLocal), popup)
    }
}

/** Wunsch, den Kalender an einem bestimmten Tag zu öffnen (z. B. nach Tippen auf eine Erinnerung). */
object CalendarNav {
    const val EXTRA_OPEN_DATE = "openDate"

    /** yyyy-MM-dd oder null */
    val openDate = MutableStateFlow<String?>(null)
}

class EventAlertReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Store.init(context)
        CalendarAlerts.process(context)
    }
}
