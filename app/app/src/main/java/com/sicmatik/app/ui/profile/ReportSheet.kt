package com.sicmatik.app.ui.profile

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.sicmatik.app.R
import com.sicmatik.app.domain.LogEntry
import com.sicmatik.app.domain.Player
import com.sicmatik.app.ui.components.Card
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.SheetColumn
import com.sicmatik.app.ui.components.TaskError
import com.sicmatik.app.ui.components.TextArea
import com.sicmatik.app.ui.components.rememberHaptics
import com.sicmatik.app.ui.components.rememberTask
import com.sicmatik.app.ui.home.place
import com.sicmatik.app.ui.theme.palette

private const val TEXT_LIMIT = 500

/** What can be wrong. The server knows them by [wire]. */
enum class ReportReason(val wire: String, @StringRes val label: Int) {
    Note("note", R.string.report_note),
    Photo("photo", R.string.report_photo),
    Name("name", R.string.report_name),
    Harassment("harassment", R.string.report_harassment),
    Underage("underage", R.string.report_underage),
    Other("other", R.string.report_other);

    companion object {
        fun of(wire: String?) = entries.find { it.wire == wire } ?: Other

        /** Only what this could be about. */
        fun about(player: Player, entry: LogEntry?) = entries.filter {
            when (it) {
                Note -> entry != null
                Photo -> entry == null && player.photo.isNotEmpty()
                Name -> entry == null
                Harassment, Underage -> !player.isPet
                Other -> true
            }
        }
    }
}

/** Tells us about someone, or about what they wrote in [entry]. [onBlock] is null when there is nobody to block. */
@Composable
fun ReportSheet(player: Player, entry: LogEntry?, onSend: suspend (ReportReason, String) -> Unit, onBlock: (suspend () -> Unit)?, onDone: () -> Unit) {
    val task = rememberTask()
    val haptics = rememberHaptics()
    val name = player.name.ifBlank { stringResource(R.string.nameless) }
    var reason by rememberSaveable { mutableStateOf(if (entry != null) ReportReason.Note else null) }
    var text by rememberSaveable { mutableStateOf("") }
    var sent by rememberSaveable { mutableStateOf(false) }
    SheetColumn {
        if (sent) {
            Text(stringResource(R.string.report_sent), style = MaterialTheme.typography.headlineMedium, color = palette.text, textAlign = TextAlign.Center)
            Text(stringResource(R.string.report_sent_text), style = MaterialTheme.typography.bodyLarge, color = palette.faint, textAlign = TextAlign.Center)
            if (onBlock != null) Block(name, onBlock, onDone)
            Pill(onDone, Modifier.fillMaxWidth(), selected = true) { Text(stringResource(R.string.close)) }
            return@SheetColumn
        }
        Text(stringResource(R.string.report_title, name), style = MaterialTheme.typography.headlineMedium, color = palette.text, textAlign = TextAlign.Center)
        if (entry != null) Card(Modifier.fillMaxWidth()) { Text(listOfNotNull(if (entry.hasPlace) place(entry, null) else null, entry.note.ifEmpty { null }).joinToString("\n"), style = MaterialTheme.typography.bodyLarge, color = palette.text) }
        for (option in ReportReason.about(player, entry)) {
            Pill({ haptics.tick(); reason = option }, Modifier.fillMaxWidth(), selected = reason == option) { Text(stringResource(option.label), textAlign = TextAlign.Center) }
        }
        TextArea(text, stringResource(R.string.report_hint)) { text = it.take(TEXT_LIMIT) }
        Text(stringResource(R.string.report_private), style = MaterialTheme.typography.bodyMedium, color = palette.faint, textAlign = TextAlign.Center)
        TaskError(task)
        Pill(
            { reason?.let { task.run { onSend(it, text.trim()); sent = true } } }, Modifier.fillMaxWidth(), selected = true, enabled = reason != null && !task.busy,
        ) { Text(stringResource(if (task.busy) R.string.one_moment else R.string.report_send)) }
    }
}
