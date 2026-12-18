package de.davebook.app

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * Wann kommen die Erinnerungen an einen Termin, und was steht drin?
 *
 * Zeitpunkte sind kurze Codes, damit sie sich leicht speichern und verschicken lassen:
 * - `d0` am Tag selbst morgens, `d1`/`d2`/`d7` so viele Tage vorher morgens, `eve` am Vorabend um 19 Uhr
 *   (gelten für alle Termine)
 * - `m0`, `m15`, `m30`, `m60`, `m120` so viele Minuten vor der Uhrzeit (nur Termine mit Uhrzeit)
 *
 * Bewusst ohne Android-Abhängigkeiten, damit es sich auch ohne Handy testen lässt.
 */
object EventAlertTimes {
    /** Gelten für alle Termine (Uhrzeit = „morgens“, bei `eve` 19 Uhr) */
    val DAY_CODES = listOf("d0", "eve", "d1", "d2", "d7")

    /** Nur für Termine mit Uhrzeit */
    val TIME_CODES = listOf("m0", "m15", "m30", "m60", "m120")

    val ALL_CODES = DAY_CODES + TIME_CODES

    /** Standard für alle Termine: am Tag morgens und eine Stunde vor Terminen mit Uhrzeit */
    val DEFAULT_CODES = listOf("d0", "m60")

    const val DEFAULT_MORNING = 8
    const val EVENING_HOUR = 19
    val MORNING_OPTIONS = listOf(6, 7, 8, 9, 10)

    private val GERMAN: Locale = Locale.GERMAN

    fun isTimeCode(code: String): Boolean = code.startsWith("m")

    /** Text für Auswahl-Chips, z. B. „Am Tag um 8 Uhr“ oder „1 Std vorher“. */
    fun label(code: String, morningHour: Int): String = when (code) {
        "d0" -> "Am Tag um $morningHour Uhr"
        "eve" -> "Am Vorabend um $EVENING_HOUR Uhr"
        "d1" -> "1 Tag vorher"
        "d2" -> "2 Tage vorher"
        "d7" -> "1 Woche vorher"
        "m0" -> "Zur Startzeit"
        "m15" -> "15 Min vorher"
        "m30" -> "30 Min vorher"
        "m60" -> "1 Std vorher"
        "m120" -> "2 Std vorher"
        else -> code
    }

    /** Kurze Zusammenfassung in fester Reihenfolge, z. B. „Am Tag um 8 Uhr, 1 Std vorher“. */
    fun summary(codes: Collection<String>, morningHour: Int): String {
        val known = ALL_CODES.filter { it in codes }
        return if (known.isEmpty()) "keine" else known.joinToString(", ") { label(it, morningHour) }
    }

    fun parseTime(time: String): LocalTime? {
        if (time.isBlank()) return null
        val parts = time.trim().split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
        if (h !in 0..23 || m !in 0..59) return null
        return LocalTime.of(h, m)
    }

    fun parseDate(date: String): LocalDate? = try {
        LocalDate.parse(date.trim())
    } catch (e: Exception) {
        null
    }

    private fun safeDate(year: Int, month: Int, day: Int): LocalDate {
        val ym = YearMonth.of(year, month)
        return ym.atDay(minOf(day, ym.lengthOfMonth()))
    }

    /**
     * Tage, an denen der Termin anfängt und die für Erinnerungen in Frage kommen.
     * Einmalige Termine: nur der erste Tag (auch bei mehrtägigen). Jährliche: letztes, dieses und nächstes Jahr.
     */
    fun startDays(start: LocalDate, yearly: Boolean, today: LocalDate): List<LocalDate> {
        if (!yearly) return listOf(start)
        val out = ArrayList<LocalDate>(3)
        for (y in today.year - 1..today.year + 1) {
            val d = safeDate(y, start.monthValue, start.dayOfMonth)
            if (!d.isBefore(start)) out.add(d)
        }
        return out
    }

    /**
     * Zeitpunkt (Millisekunden) einer Erinnerung für den Termin an [day], oder null, wenn der Code
     * für diesen Termin nicht passt (Minuten-Code bei ganztägigem Termin, „morgens“ erst nach Terminbeginn).
     */
    fun triggerAt(day: LocalDate, time: LocalTime?, code: String, morningHour: Int, zone: ZoneId): Long? {
        val at: LocalDateTime = when (code) {
            "d0" -> day.atTime(morningHour, 0)
            "d1" -> day.minusDays(1).atTime(morningHour, 0)
            "d2" -> day.minusDays(2).atTime(morningHour, 0)
            "d7" -> day.minusDays(7).atTime(morningHour, 0)
            "eve" -> day.minusDays(1).atTime(EVENING_HOUR, 0)
            else -> {
                if (!isTimeCode(code) || time == null) return null
                val minutes = code.drop(1).toLongOrNull() ?: return null
                // in echter Zeit rechnen, damit es auch bei der Zeitumstellung passt
                return day.atTime(time).atZone(zone).toInstant().toEpochMilli() - minutes * 60_000L
            }
        }
        // „Morgens am Tag“ für einen Termin um 7 Uhr käme zu spät
        if (time != null && !isTimeCode(code) && at.isAfter(day.atTime(time))) return null
        return at.atZone(zone).toInstant().toEpochMilli()
    }

    data class Trigger(val at: Long, val day: LocalDate, val code: String)

    /** Alle Erinnerungs-Zeitpunkte eines Termins (rund um [today]), aufsteigend sortiert. */
    fun triggers(
        start: LocalDate,
        time: LocalTime?,
        yearly: Boolean,
        codes: Collection<String>,
        morningHour: Int,
        today: LocalDate,
        zone: ZoneId,
    ): List<Trigger> {
        val out = ArrayList<Trigger>()
        for (day in startDays(start, yearly, today)) {
            for (code in codes) {
                val at = triggerAt(day, time, code, morningHour, zone) ?: continue
                out.add(Trigger(at, day, code))
            }
        }
        out.sortBy { it.at }
        return out
    }

    /**
     * Ob eine verpasste Erinnerung (Handy war aus o. Ä.) noch kommen soll:
     * höchstens 12 Stunden zu spät und nicht, wenn der Termin schon länger als 30 Minuten läuft bzw. der Tag vorbei ist.
     */
    fun stillUseful(at: Long, day: LocalDate, time: LocalTime?, now: Long, zone: ZoneId): Boolean {
        if (now - at > 12L * 3600 * 1000) return false
        val limit = if (time != null) day.atTime(time).plusMinutes(30) else day.plusDays(1).atStartOfDay()
        return now < limit.atZone(zone).toInstant().toEpochMilli()
    }

    private fun relativeDays(days: Long): String = when (days) {
        2L -> "Übermorgen"
        7L -> "In 1 Woche"
        14L -> "In 2 Wochen"
        else -> "In $days Tagen"
    }

    private fun minutesText(min: Long): String = when {
        min < 60 -> "$min Min"
        min % 60 == 0L -> "${min / 60} Std"
        else -> "${min / 60} Std ${min % 60} Min"
    }

    /**
     * Text der Benachrichtigung, z. B. „Heute um 14:00 Uhr“, „In 30 Min · 14:00 Uhr“, „Morgen“
     * oder „In 1 Woche · Sa, 21. Dez.“. [end] ist der letzte Tag bei mehrtägigen Terminen.
     */
    fun whenText(day: LocalDate, time: LocalTime?, end: LocalDate?, now: LocalDateTime): String {
        val today = now.toLocalDate()
        val days = ChronoUnit.DAYS.between(today, day)
        val dateFmt = DateTimeFormatter.ofPattern("EE, d. MMM", GERMAN)
        val clock = time?.let { String.format(GERMAN, "%d:%02d Uhr", it.hour, it.minute) }
        val main = if (time != null) {
            val start = day.atTime(time)
            val seconds = ChronoUnit.SECONDS.between(now, start)
            val minutes = (seconds + 59) / 60
            when {
                minutes <= 0 -> "Jetzt · $clock"
                days == 0L && minutes <= 180 -> "In ${minutesText(minutes)} · $clock"
                days == 0L -> "Heute um $clock"
                days == 1L -> "Morgen um $clock"
                else -> "${relativeDays(days)} · ${day.format(dateFmt)} um $clock"
            }
        } else {
            when {
                days <= 0L -> "Heute"
                days == 1L -> "Morgen"
                else -> "${relativeDays(days)} · ${day.format(dateFmt)}"
            }
        }
        return if (end != null && end.isAfter(day)) "$main – bis ${end.format(dateFmt)}" else main
    }
}
