package de.davebook.app

import org.json.JSONArray
import org.json.JSONObject

enum class Person(
    val id: String,
    val display: String,
    /** "er" / "sie" */
    val er: String,
    /** "ihn" / "sie" */
    val ihn: String,
    /** "seiner" / "ihrer" */
    val seiner: String,
) {
    DAVID("david", "David", "er", "ihn", "seiner"),
    SOPHIE("sophie", "Sophie", "sie", "sie", "ihrer");

    val partner: Person get() = if (this == DAVID) SOPHIE else DAVID

    companion object {
        fun fromId(id: String?): Person? = entries.firstOrNull { it.id == id }
    }
}

data class CalEvent(
    val id: String,
    val title: String,
    /** yyyy-MM-dd */
    val date: String,
    /** "HH:mm" oder leer = ganztägig */
    val time: String,
    val note: String,
    val emoji: String,
    val yearly: Boolean,
    val by: String,
    val updated: Long,
    val deleted: Boolean,
    /** yyyy-MM-dd, letzter Tag (einschließlich) bei mehrtägigen Terminen, sonst leer */
    val endDate: String = "",
    /** Import-Ordner, aus dem der Termin stammt (dann nur dort änderbar), sonst leer */
    val source: String = "",
) {
    val imported: Boolean get() = source.isNotEmpty()

    fun toJson(): JSONObject {
        val o = JSONObject()
            .put("id", id)
            .put("title", title)
            .put("date", date)
            .put("time", time)
            .put("note", note)
            .put("emoji", emoji)
            .put("yearly", yearly)
            .put("by", by)
            .put("upd", updated)
            .put("del", deleted)
        if (endDate.isNotEmpty()) o.put("end", endDate)
        if (source.isNotEmpty()) o.put("src", source)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): CalEvent = CalEvent(
            id = o.getString("id"),
            title = o.optString("title"),
            date = o.optString("date"),
            time = o.optString("time"),
            note = o.optString("note"),
            emoji = o.optString("emoji", "❤️"),
            yearly = o.optBoolean("yearly", false),
            by = o.optString("by"),
            updated = o.optLong("upd", 0L),
            deleted = o.optBoolean("del", false),
            endDate = o.optString("end"),
            source = o.optString("src"),
        )
    }
}

/**
 * Ein Ordner auf diesem Handy, aus dem Termin-Notizen übernommen werden (z. B. Obsidian mit Full Calendar).
 * Liegt nur auf dem Handy, das den Ordner verknüpft hat; die Termine selbst gehen an beide.
 */
data class ImportFolder(
    val id: String,
    /** content://-Adresse aus der Android-Ordnerfreigabe */
    val uri: String,
    val name: String,
    val lastScan: Long = 0L,
    val count: Int = 0,
    /** Wiederkehrende Termine, die (noch) nicht übernommen werden */
    val skipped: Int = 0,
    /** Letzter Fehler beim Einlesen, leer = alles gut */
    val error: String = "",
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("uri", uri)
        .put("name", name)
        .put("lastScan", lastScan)
        .put("count", count)
        .put("skipped", skipped)
        .put("error", error)

    companion object {
        fun fromJson(o: JSONObject): ImportFolder = ImportFolder(
            id = o.getString("id"),
            uri = o.getString("uri"),
            name = o.optString("name"),
            lastScan = o.optLong("lastScan", 0L),
            count = o.optInt("count", 0),
            skipped = o.optInt("skipped", 0),
            error = o.optString("error"),
        )
    }
}

/** Wiederkehrende Erinnerung, die einer für den anderen anlegt (z. B. "Genug getrunken? 💧"). Geplant wird sie auf dem Handy von [target]. */
data class Reminder(
    val id: String,
    val text: String,
    val intervalMinutes: Int,
    val enabled: Boolean,
    /** Zwischen 22 und 8 Uhr keine Erinnerung */
    val quiet: Boolean,
    /** Person, bei der die Erinnerung erscheint */
    val target: String,
    /** Ab wann gezählt wird (beim Einschalten oder Ändern des Intervalls neu gesetzt) */
    val since: Long,
    val by: String,
    val updated: Long,
    val deleted: Boolean,
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("text", text)
        .put("int", intervalMinutes)
        .put("on", enabled)
        .put("quiet", quiet)
        .put("target", target)
        .put("since", since)
        .put("by", by)
        .put("upd", updated)
        .put("del", deleted)

    companion object {
        const val DRINK_ID = "drink"

        fun fromJson(o: JSONObject): Reminder = Reminder(
            id = o.getString("id"),
            text = o.optString("text"),
            intervalMinutes = o.optInt("int", 480),
            enabled = o.optBoolean("on", true),
            quiet = o.optBoolean("quiet", true),
            target = o.optString("target", Person.SOPHIE.id),
            since = o.optLong("since", 0L),
            by = o.optString("by"),
            updated = o.optLong("upd", 0L),
            deleted = o.optBoolean("del", false),
        )

        /** Standard-Erinnerung für Sophie: alle 8 Stunden ans Trinken denken. */
        fun defaultDrink(now: Long): Reminder = Reminder(
            id = DRINK_ID,
            text = "Genug getrunken? 💧",
            intervalMinutes = 8 * 60,
            enabled = true,
            quiet = true,
            target = Person.SOPHIE.id,
            since = now,
            by = Person.DAVID.id,
            updated = 0L,
            deleted = false,
        )
    }
}

/**
 * Eigene Erinnerung an einen bestimmten Termin für eine Person (statt des Standards „wie alle Termine“).
 * Pro Termin und Person ein Eintrag; geht an beide Handys, geplant wird auf dem Handy von [target].
 */
data class EventAlert(
    val eventId: String,
    /** Person, die erinnert wird */
    val target: String,
    /** Zeitpunkte (Codes aus [EventAlertTimes]); leer = für diesen Termin keine Erinnerung */
    val times: List<String>,
    /** Als Pop-up oben auf dem Bildschirm zeigen */
    val popup: Boolean,
    val by: String,
    val updated: Long,
    /** true = wieder wie alle Termine (Standard) */
    val deleted: Boolean,
) {
    val key: String get() = key(eventId, target)

    fun toJson(): JSONObject {
        val arr = JSONArray()
        times.forEach { arr.put(it) }
        return JSONObject()
            .put("ev", eventId)
            .put("target", target)
            .put("times", arr)
            .put("popup", popup)
            .put("by", by)
            .put("upd", updated)
            .put("del", deleted)
    }

    companion object {
        fun key(eventId: String, target: String): String = "$eventId|$target"

        fun fromJson(o: JSONObject): EventAlert {
            val arr = o.optJSONArray("times")
            val times = ArrayList<String>()
            if (arr != null) for (i in 0 until arr.length()) times.add(arr.optString(i))
            return EventAlert(
                eventId = o.getString("ev"),
                target = o.getString("target"),
                times = times,
                popup = o.optBoolean("popup", true),
                by = o.optString("by"),
                updated = o.optLong("upd", 0L),
                deleted = o.optBoolean("del", false),
            )
        }
    }
}

/** Erinnerungen für alle Termine – gilt nur auf diesem Handy. */
data class AlertDefaults(
    val enabled: Boolean = true,
    val times: List<String> = EventAlertTimes.DEFAULT_CODES,
    val popup: Boolean = true,
    val morningHour: Int = EventAlertTimes.DEFAULT_MORNING,
) {
    fun toJson(): JSONObject {
        val arr = JSONArray()
        times.forEach { arr.put(it) }
        return JSONObject()
            .put("on", enabled)
            .put("times", arr)
            .put("popup", popup)
            .put("morning", morningHour)
    }

    companion object {
        fun fromJson(o: JSONObject?): AlertDefaults {
            if (o == null) return AlertDefaults()
            val arr = o.optJSONArray("times")
            val times = ArrayList<String>()
            if (arr != null) for (i in 0 until arr.length()) times.add(arr.optString(i))
            return AlertDefaults(
                enabled = o.optBoolean("on", true),
                times = if (arr == null) EventAlertTimes.DEFAULT_CODES else times,
                popup = o.optBoolean("popup", true),
                morningHour = o.optInt("morning", EventAlertTimes.DEFAULT_MORNING).coerceIn(0, 23),
            )
        }
    }
}

data class Note(val text: String, val ts: Long) {
    fun toJson(): JSONObject = JSONObject().put("text", text).put("ts", ts)

    companion object {
        fun fromJson(o: JSONObject): Note = Note(o.optString("text"), o.optLong("ts", 0L))
    }
}

data class AppState(
    val me: Person? = null,
    /** Sophies Antwort auf "Wie sehr liebst du David?" */
    val love: String = "",
    val setupDone: Boolean = false,
    /** Gemeinsames Geheimnis (Base64). Daraus werden Kanal und Schlüssel abgeleitet. */
    val secret: String? = null,
    val pairCode: String? = null,
    val pairCodeExpires: Long = 0L,
    val partnerConnected: Boolean = false,
    val events: Map<String, CalEvent> = emptyMap(),
    /** Autor-ID -> letzte Nachricht */
    val notes: Map<String, Note> = emptyMap(),
    val heartsReceived: List<Long> = emptyList(),
    val heartsSent: List<Long> = emptyList(),
    val unseenHearts: Int = 0,
    /** Unix-Sekunden der letzten empfangenen Nachricht */
    val lastSince: Long = 0L,
    val seenIds: List<String> = emptyList(),
    val deviceId: String = "",
    /** Noch nicht gesendete Nachrichten (Klartext-JSON, wird beim Senden verschlüsselt) */
    val outbox: List<String> = emptyList(),
    val lastHello: Long = 0L,
    val lastSnapshotSent: Long = 0L,
    val batteryTipDismissed: Boolean = false,
    val reminders: Map<String, Reminder> = emptyMap(),
    /** Nur auf diesem Handy: wann welche Erinnerung zuletzt kam */
    val reminderLastFired: Map<String, Long> = emptyMap(),
    /** Verknüpfte Import-Ordner (nur auf diesem Handy) */
    val importFolders: List<ImportFolder> = emptyList(),
    /** Eigene Erinnerungen an einzelne Termine (Schlüssel: Termin-ID|Person), gehen an beide */
    val eventAlerts: Map<String, EventAlert> = emptyMap(),
    /** Erinnerungen für alle Termine (nur auf diesem Handy) */
    val alertDefaults: AlertDefaults = AlertDefaults(),
    /** Nur auf diesem Handy: bis wann Termin-Erinnerungen schon verschickt sind (0 = noch nie) */
    val alertCursor: Long = 0L,
    /** Nur zur Laufzeit, wird nicht gespeichert */
    val connected: Boolean = false,
) {
    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("me", me?.id ?: "")
        o.put("love", love)
        o.put("setupDone", setupDone)
        o.put("secret", secret ?: "")
        o.put("pairCode", pairCode ?: "")
        o.put("pairCodeExpires", pairCodeExpires)
        o.put("partnerConnected", partnerConnected)
        val evs = JSONArray()
        events.values.forEach { evs.put(it.toJson()) }
        o.put("events", evs)
        val notesObj = JSONObject()
        notes.forEach { (k, v) -> notesObj.put(k, v.toJson()) }
        o.put("notes", notesObj)
        o.put("heartsReceived", longArray(heartsReceived))
        o.put("heartsSent", longArray(heartsSent))
        o.put("unseenHearts", unseenHearts)
        o.put("lastSince", lastSince)
        o.put("seenIds", stringArray(seenIds))
        o.put("deviceId", deviceId)
        o.put("outbox", stringArray(outbox))
        o.put("lastHello", lastHello)
        o.put("lastSnapshotSent", lastSnapshotSent)
        o.put("batteryTipDismissed", batteryTipDismissed)
        val rems = JSONArray()
        reminders.values.forEach { rems.put(it.toJson()) }
        o.put("reminders", rems)
        val fired = JSONObject()
        reminderLastFired.forEach { (k, v) -> fired.put(k, v) }
        o.put("reminderLastFired", fired)
        val folders = JSONArray()
        importFolders.forEach { folders.put(it.toJson()) }
        o.put("importFolders", folders)
        val alerts = JSONArray()
        eventAlerts.values.forEach { alerts.put(it.toJson()) }
        o.put("eventAlerts", alerts)
        o.put("alertDefaults", alertDefaults.toJson())
        o.put("alertCursor", alertCursor)
        return o
    }

    companion object {
        fun fromJson(o: JSONObject): AppState {
            val events = mutableMapOf<String, CalEvent>()
            val evs = o.optJSONArray("events")
            if (evs != null) {
                for (i in 0 until evs.length()) {
                    val obj = evs.optJSONObject(i) ?: continue
                    try {
                        val e = CalEvent.fromJson(obj)
                        events[e.id] = e
                    } catch (ex: Exception) {
                        // kaputten Eintrag überspringen
                    }
                }
            }
            val reminders = mutableMapOf<String, Reminder>()
            val rems = o.optJSONArray("reminders")
            if (rems != null) {
                for (i in 0 until rems.length()) {
                    val obj = rems.optJSONObject(i) ?: continue
                    try {
                        val r = Reminder.fromJson(obj)
                        reminders[r.id] = r
                    } catch (ex: Exception) {
                        // kaputten Eintrag überspringen
                    }
                }
            }
            val lastFired = mutableMapOf<String, Long>()
            val firedObj = o.optJSONObject("reminderLastFired")
            if (firedObj != null) {
                for (k in firedObj.keys()) lastFired[k] = firedObj.optLong(k, 0L)
            }
            val importFolders = ArrayList<ImportFolder>()
            val folders = o.optJSONArray("importFolders")
            if (folders != null) {
                for (i in 0 until folders.length()) {
                    val obj = folders.optJSONObject(i) ?: continue
                    try {
                        importFolders.add(ImportFolder.fromJson(obj))
                    } catch (ex: Exception) {
                        // kaputten Eintrag überspringen
                    }
                }
            }
            val eventAlerts = mutableMapOf<String, EventAlert>()
            val alertArr = o.optJSONArray("eventAlerts")
            if (alertArr != null) {
                for (i in 0 until alertArr.length()) {
                    val obj = alertArr.optJSONObject(i) ?: continue
                    try {
                        val a = EventAlert.fromJson(obj)
                        eventAlerts[a.key] = a
                    } catch (ex: Exception) {
                        // kaputten Eintrag überspringen
                    }
                }
            }
            val notes = mutableMapOf<String, Note>()
            val notesObj = o.optJSONObject("notes")
            if (notesObj != null) {
                for (k in notesObj.keys()) {
                    val n = notesObj.optJSONObject(k) ?: continue
                    notes[k] = Note.fromJson(n)
                }
            }
            return AppState(
                me = Person.fromId(o.optString("me")),
                love = o.optString("love"),
                setupDone = o.optBoolean("setupDone", false),
                secret = o.optString("secret").ifEmpty { null },
                pairCode = o.optString("pairCode").ifEmpty { null },
                pairCodeExpires = o.optLong("pairCodeExpires", 0L),
                partnerConnected = o.optBoolean("partnerConnected", false),
                events = events,
                notes = notes,
                heartsReceived = readLongs(o.optJSONArray("heartsReceived")),
                heartsSent = readLongs(o.optJSONArray("heartsSent")),
                unseenHearts = o.optInt("unseenHearts", 0),
                lastSince = o.optLong("lastSince", 0L),
                seenIds = readStrings(o.optJSONArray("seenIds")),
                deviceId = o.optString("deviceId"),
                outbox = readStrings(o.optJSONArray("outbox")),
                lastHello = o.optLong("lastHello", 0L),
                lastSnapshotSent = o.optLong("lastSnapshotSent", 0L),
                batteryTipDismissed = o.optBoolean("batteryTipDismissed", false),
                reminders = reminders,
                reminderLastFired = lastFired,
                importFolders = importFolders,
                eventAlerts = eventAlerts,
                alertDefaults = AlertDefaults.fromJson(o.optJSONObject("alertDefaults")),
                alertCursor = o.optLong("alertCursor", 0L),
            )
        }

        private fun longArray(list: List<Long>): JSONArray {
            val a = JSONArray()
            list.forEach { a.put(it) }
            return a
        }

        private fun stringArray(list: List<String>): JSONArray {
            val a = JSONArray()
            list.forEach { a.put(it) }
            return a
        }

        private fun readLongs(a: JSONArray?): List<Long> {
            if (a == null) return emptyList()
            val out = ArrayList<Long>(a.length())
            for (i in 0 until a.length()) out.add(a.optLong(i))
            return out
        }

        private fun readStrings(a: JSONArray?): List<String> {
            if (a == null) return emptyList()
            val out = ArrayList<String>(a.length())
            for (i in 0 until a.length()) out.add(a.optString(i))
            return out
        }
    }
}
