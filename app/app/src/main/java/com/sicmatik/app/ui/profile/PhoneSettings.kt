package com.sicmatik.app.ui.profile

import android.content.Intent
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.sicmatik.app.R
import com.sicmatik.app.data.PushPrefs
import com.sicmatik.app.ui.components.AskFirst
import com.sicmatik.app.ui.components.Card
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.rememberHaptics
import com.sicmatik.app.ui.theme.Motion
import com.sicmatik.app.ui.theme.PillShape
import com.sicmatik.app.ui.theme.palette

/** The part of your own profile that is about this phone, not about you. */
@Composable
fun PhoneSettings(prefs: PushPrefs, hasWalks: Boolean, onPrefs: (PushPrefs) -> Unit, onAddWidget: (() -> Unit)?, onSignOut: suspend () -> Unit) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(true) }
    LifecycleResumeEffect(Unit) {
        allowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
        onPauseOrDispose { }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(stringResource(R.string.notifications), style = MaterialTheme.typography.titleLarge, color = palette.text)
                if (allowed) {
                    Switch(stringResource(R.string.channel_logs), prefs.logs) { onPrefs(prefs.copy(logs = it)) }
                    Switch(stringResource(R.string.channel_overtakes), prefs.overtakes) { onPrefs(prefs.copy(overtakes = it)) }
                    Switch(stringResource(R.string.channel_results), prefs.results) { onPrefs(prefs.copy(results = it)) }
                    Switch(stringResource(R.string.channel_pokes), prefs.pokes) { onPrefs(prefs.copy(pokes = it)) }
                    Switch(stringResource(R.string.channel_reminders), prefs.reminders, stringResource(R.string.reminders_hint)) {
                        onPrefs(prefs.copy(reminders = it))
                    }
                    if (hasWalks) {
                        Switch(stringResource(R.string.channel_pets), prefs.pets, stringResource(R.string.walks_hint)) { onPrefs(prefs.copy(pets = it)) }
                    }
                } else {
                    Text(
                        stringResource(R.string.notifications_off), style = MaterialTheme.typography.bodyMedium, color = palette.faint,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    Pill({
                        context.startActivity(
                            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                        )
                    }) { Text(stringResource(R.string.open_settings)) }
                }
            }
        }
        if (onAddWidget != null) {
            Pill(onAddWidget, Modifier.fillMaxWidth()) { Text(stringResource(R.string.add_widget), textAlign = TextAlign.Center) }
        }
        AskFirst(
            stringResource(R.string.sign_out), stringResource(R.string.sign_out_question), stringResource(R.string.sign_out),
            failed = R.string.sign_out_failed, onYes = onSignOut,
        )
    }
}

@Composable
internal fun Switch(label: String, on: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    val at by animateFloatAsState(if (on) 1f else 0f, Motion.bouncy(), label = "switch")
    val track by animateColorAsState(if (on) palette.piss else palette.line, label = "track")
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(on, interactionSource = null, indication = null, role = Role.Switch) { haptics.tick(); onChange(it) }
            .heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f).padding(vertical = if (hint != null) 5.dp else 0.dp)) {
            Text(label, style = MaterialTheme.typography.bodyLarge, color = palette.text)
            if (hint != null) Text(hint, style = MaterialTheme.typography.bodyMedium, color = palette.faint)
        }
        Box(Modifier.size(56.dp, 34.dp).clip(PillShape).background(track).padding(4.dp)) {
            Box(
                Modifier.size(26.dp)
                    .graphicsLayer { translationX = at * 22.dp.toPx() }
                    .background(if (on) palette.onPiss else palette.card, CircleShape),
            )
        }
    }
}
