@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package de.davebook.app.ui

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import de.davebook.app.AlertDefaults
import de.davebook.app.AppState
import de.davebook.app.CalEvent
import de.davebook.app.CalendarAlerts
import de.davebook.app.EventAlert
import de.davebook.app.EventAlertTimes
import de.davebook.app.Notifier
import de.davebook.app.Person
import de.davebook.app.Store
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

// ------------------------------------------------------------------ Auswahl pro Termin

enum class AlertMode { STANDARD, CUSTOM, OFF }

/** Einstellung einer Person für einen Termin, wie sie im Dialog bearbeitet wird. */
data class AlertChoice(val mode: AlertMode, val times: List<String>, val popup: Boolean)

/** Mögliche Zeitpunkte für den Termin (Minuten-Angaben nur bei Terminen mit Uhrzeit). */
private fun applicable(codes: Collection<String>, hasTime: Boolean): List<String> =
    EventAlertTimes.ALL_CODES.filter { it in codes && (hasTime || !EventAlertTimes.isTimeCode(it)) }

fun alertChoiceFor(state: AppState, eventId: String, person: Person): AlertChoice {
    val custom = CalendarAlerts.customFor(state, eventId, person)
    return when {
        custom == null -> AlertChoice(AlertMode.STANDARD, state.alertDefaults.times.ifEmpty { listOf("d0") }, true)
        custom.times.isEmpty() -> AlertChoice(AlertMode.OFF, state.alertDefaults.times.ifEmpty { listOf("d0") }, custom.popup)
        else -> AlertChoice(AlertMode.CUSTOM, custom.times, custom.popup)
    }
}

/**
 * Macht aus den Auswahlen im Dialog die Einträge zum Speichern – nur für Personen, bei denen sich etwas geändert hat.
 * „Wie alle Termine“ ohne bisherige eigene Einstellung braucht keinen Eintrag.
 */
fun alertChanges(
    state: AppState,
    eventId: String,
    me: Person,
    choices: Map<Person, AlertChoice>,
    hasTime: Boolean,
): List<EventAlert> {
    val out = ArrayList<EventAlert>()
    for ((person, raw) in choices) {
        val old = CalendarAlerts.customFor(state, eventId, person)
        // Eigene Zeiten, von denen keine zum Termin passt, heißen: keine Erinnerung
        val choice = if (raw.mode == AlertMode.CUSTOM && applicable(raw.times, hasTime).isEmpty()) {
            raw.copy(mode = AlertMode.OFF)
        } else {
            raw
        }
        val alert = when (choice.mode) {
            AlertMode.STANDARD -> {
                if (old == null) continue
                old.copy(deleted = true, by = me.id)
            }

            AlertMode.OFF -> EventAlert(eventId, person.id, emptyList(), choice.popup, me.id, 0L, false)
            AlertMode.CUSTOM -> EventAlert(eventId, person.id, applicable(choice.times, hasTime), choice.popup, me.id, 0L, false)
        }
        if (old != null && !alert.deleted && old.times == alert.times && old.popup == alert.popup) continue
        out.add(alert)
    }
    return out
}

/** Kurztext, z. B. „Wie alle Termine (Am Tag um 8 Uhr)“, „1 Woche vorher · Pop-up“ oder „Keine Erinnerung“. */
private fun choiceSummary(c: AlertChoice, isMe: Boolean, d: AlertDefaults, hasTime: Boolean): String = when (c.mode) {
    AlertMode.STANDARD -> if (!isMe) {
        "Wie alle Termine"
    } else {
        val codes = applicable(d.times, hasTime)
        if (!d.enabled || codes.isEmpty()) {
            "Wie alle Termine (aus)"
        } else {
            "Wie alle Termine (" + EventAlertTimes.summary(codes, d.morningHour) + ")"
        }
    }

    AlertMode.OFF -> "Keine Erinnerung"
    AlertMode.CUSTOM -> {
        val codes = applicable(c.times, hasTime)
        if (codes.isEmpty()) {
            "Keine Erinnerung"
        } else {
            EventAlertTimes.summary(codes, d.morningHour) + if (c.popup) " · Pop-up" else ""
        }
    }
}

/** Zeile im Termin-Dialog: zeigt, wann erinnert wird, Antippen öffnet die Auswahl. */
@Composable
fun EventAlertRow(
    me: Person,
    mine: AlertChoice,
    partner: AlertChoice,
    defaults: AlertDefaults,
    hasTime: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (mine.mode == AlertMode.OFF) "🔕" else "🔔", fontSize = 20.sp)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Erinnerung", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(
                    "Du: " + choiceSummary(mine, true, defaults, hasTime),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    "${me.partner.display}: " + choiceSummary(partner, false, defaults, hasTime),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

@Composable
private fun ModeOption(selected: Boolean, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle.isNotEmpty()) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun CodeChips(codes: List<String>, selected: Collection<String>, morningHour: Int, onToggle: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        codes.forEach { code ->
            FilterChip(
                selected = code in selected,
                onClick = { onToggle(code) },
                label = { Text(EventAlertTimes.label(code, morningHour)) },
            )
        }
    }
}

private fun toggled(list: List<String>, code: String): List<String> = if (code in list) list - code else list + code

/**
 * Erinnerung für einen einzelnen Termin – für mich und für den anderen getrennt.
 * [onSave] bekommt die Auswahl beider; gespeichert wird beim Aufrufer.
 */
@Composable
fun EventAlertDialog(
    title: String,
    hasTime: Boolean,
    me: Person,
    defaults: AlertDefaults,
    initialMine: AlertChoice,
    initialPartner: AlertChoice,
    onSave: (mine: AlertChoice, partner: AlertChoice) -> Unit,
    onDismiss: () -> Unit,
) {
    val partner = me.partner
    var tab by remember { mutableIntStateOf(0) }
    var mine by remember { mutableStateOf(initialMine) }
    var theirs by remember { mutableStateOf(initialPartner) }
    val current = if (tab == 0) mine else theirs
    val set: (AlertChoice) -> Unit = { choice ->
        if (tab == 0) {
            mine = choice
        } else {
            theirs = choice
        }
    }
    val morning = defaults.morningHour

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Erinnerung") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    title.ifBlank { "Neuer Termin" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = tab == 0,
                        onClick = { tab = 0 },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                    ) {
                        Text("Für mich")
                    }
                    SegmentedButton(
                        selected = tab == 1,
                        onClick = { tab = 1 },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                    ) {
                        Text("Für ${partner.display}")
                    }
                }
                Spacer(Modifier.height(8.dp))
                ModeOption(
                    selected = current.mode == AlertMode.STANDARD,
                    title = "Wie alle Termine",
                    subtitle = if (tab == 0) {
                        val codes = applicable(defaults.times, hasTime)
                        if (!defaults.enabled || codes.isEmpty()) {
                            "Bei dir gerade aus"
                        } else {
                            EventAlertTimes.summary(codes, morning)
                        }
                    } else {
                        "So, wie ${partner.display} es bei sich eingestellt hat"
                    },
                    onClick = { set(current.copy(mode = AlertMode.STANDARD)) },
                )
                ModeOption(
                    selected = current.mode == AlertMode.CUSTOM,
                    title = "Eigene Zeiten",
                    subtitle = "Nur für diesen Termin",
                    onClick = { set(current.copy(mode = AlertMode.CUSTOM)) },
                )
                ModeOption(
                    selected = current.mode == AlertMode.OFF,
                    title = "Keine Erinnerung",
                    subtitle = "",
                    onClick = { set(current.copy(mode = AlertMode.OFF)) },
                )
                if (current.mode == AlertMode.CUSTOM) {
                    Spacer(Modifier.height(10.dp))
                    Text("Wann?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    CodeChips(EventAlertTimes.DAY_CODES, current.times, morning) { code ->
                        set(current.copy(times = toggled(current.times, code)))
                    }
                    if (hasTime) {
                        CodeChips(EventAlertTimes.TIME_CODES, current.times, morning) { code ->
                            set(current.copy(times = toggled(current.times, code)))
                        }
                    } else {
                        Text(
                            "„… Min vorher“ gibt es bei Terminen mit Uhrzeit.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (applicable(current.times, hasTime).isEmpty()) {
                        Text(
                            "Wähle mindestens einen Zeitpunkt.",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Als Pop-up")
                            Text(
                                "erscheint oben auf dem Bildschirm",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = current.popup, onCheckedChange = { set(current.copy(popup = it)) })
                    }
                }
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = {
                    if (tab == 0) {
                        theirs = mine
                    } else {
                        mine = theirs
                    }
                }) {
                    Text(if (tab == 0) "Für ${partner.display} genauso einstellen" else "Für mich genauso einstellen")
                }
                if (tab == 1) {
                    Text(
                        "Geht an ${partner.display} und kommt als Benachrichtigung auf ${partner.seiner} Handy.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(mine, theirs)
                onDismiss()
            }) {
                Text("Übernehmen")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Abbrechen") }
        },
    )
}

// ------------------------------------------------------------------ Für alle Termine

/** Karte unten im Kalender: zeigt, wie erinnert wird, Antippen öffnet die Einstellungen. */
@Composable
fun AlertsEntry(state: AppState, onClick: () -> Unit) {
    val d = state.alertDefaults
    val text = if (!d.enabled || d.times.isEmpty()) {
        "Erinnerungen für alle Termine sind aus"
    } else {
        "Erinnerungen: " + EventAlertTimes.summary(d.times, d.morningHour) + if (d.popup) " · Pop-up" else ""
    }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 20.dp),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (d.enabled) "🔔" else "🔕", fontSize = 20.sp)
            Spacer(Modifier.width(12.dp))
            Text(text, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
    }
}

private fun openChannelSettings(context: Context, channel: String) {
    try {
        context.startActivity(Notifier.channelSettingsIntent(context, channel))
    } catch (e: Exception) {
        openNotificationSettings(context)
    }
}

/** Standard für alle Termine auf diesem Handy. */
@Composable
fun AlertDefaultsDialog(state: AppState, onDismiss: () -> Unit) {
    val me = state.me ?: return
    val context = LocalContext.current
    val tick by Store.resumeTick.collectAsState()
    val allowed = remember(tick) { Notifier.notificationsAllowed(context) }
    val popupOff = remember(tick) { Notifier.channelOff(context, Notifier.CH_EVENTS_POPUP) }
    var d by remember { mutableStateOf(state.alertDefaults) }
    val customCount = state.eventAlerts.values.count {
        it.target == me.id && !it.deleted && state.events[it.eventId]?.deleted == false
    }
    val next = remember(d, state.events, state.eventAlerts) { CalendarAlerts.next(state.copy(alertDefaults = d)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Termin-Erinnerungen") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Davebook erinnert dich an Termine, auch wenn die App zu ist. Das hier gilt für alle Termine " +
                        "auf deinem Handy. Einzelne Termine stellst du beim Termin selbst anders ein – " +
                        "für dich und für ${me.partner.display}.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (!allowed) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "Benachrichtigungen sind für Davebook aus – so kommen keine Erinnerungen an.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error,
                    )
                    FilledTonalButton(onClick = { openNotificationSettings(context) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Benachrichtigungen erlauben")
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("An alle Termine erinnern", modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    Switch(checked = d.enabled, onCheckedChange = { d = d.copy(enabled = it) })
                }
                if (d.enabled) {
                    Spacer(Modifier.height(10.dp))
                    Text("Wann?", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    CodeChips(EventAlertTimes.DAY_CODES, d.times, d.morningHour) { d = d.copy(times = toggled(d.times, it)) }
                    Spacer(Modifier.height(8.dp))
                    Text("Bei Terminen mit Uhrzeit außerdem", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    CodeChips(EventAlertTimes.TIME_CODES, d.times, d.morningHour) { d = d.copy(times = toggled(d.times, it)) }
                    Spacer(Modifier.height(8.dp))
                    Text("„Morgens“ heißt um", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EventAlertTimes.MORNING_OPTIONS.forEach { h ->
                            FilterChip(
                                selected = d.morningHour == h,
                                onClick = { d = d.copy(morningHour = h) },
                                label = { Text("$h Uhr") },
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Als Pop-up anzeigen")
                            Text(
                                "erscheint oben auf dem Bildschirm, auch über anderen Apps",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = d.popup, onCheckedChange = { d = d.copy(popup = it) })
                    }
                    if (d.popup && popupOff) {
                        Text(
                            "„Termine als Pop-up“ ist in den Android-Einstellungen ausgeschaltet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (d.popup) {
                        TextButton(onClick = { openChannelSettings(context, Notifier.CH_EVENTS_POPUP) }) {
                            Text("Pop-up in den Android-Einstellungen prüfen")
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    if (next == null) {
                        "Gerade ist keine Erinnerung geplant."
                    } else {
                        val at = Instant.ofEpochMilli(next.at).atZone(ZoneId.systemDefault())
                        val day = when (at.toLocalDate()) {
                            LocalDate.now() -> "heute"
                            LocalDate.now().plusDays(1) -> "morgen"
                            else -> at.format(DateTimeFormatter.ofPattern("EE, d. MMM", Locale.GERMAN))
                        }
                        val clock = at.format(DateTimeFormatter.ofPattern("H:mm", Locale.GERMAN))
                        "Nächste Erinnerung: $day um $clock Uhr – ${next.event.emoji} ${next.event.title}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                if (customCount > 0) {
                    Text(
                        if (customCount == 1) "1 Termin hat eine eigene Einstellung." else "$customCount Termine haben eine eigene Einstellung.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { CalendarAlerts.preview(context, d.popup) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Probe-Erinnerung zeigen")
                }
            }
        },
        confirmButton = {
            Button(onClick = {
                Store.setAlertDefaults(d)
                onDismiss()
            }) {
                Text("Speichern")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Abbrechen") }
        },
    )
}

/** Kleines Zeichen auf der Termin-Karte, wenn der Termin bei mir eine eigene Einstellung hat. */
fun alertMark(state: AppState, e: CalEvent, me: Person): String {
    val custom = CalendarAlerts.customFor(state, e.id, me) ?: return ""
    return if (custom.times.isEmpty()) " · 🔕" else " · 🔔"
}
