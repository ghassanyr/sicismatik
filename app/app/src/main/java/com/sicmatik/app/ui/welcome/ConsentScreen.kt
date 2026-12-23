package com.sicmatik.app.ui.welcome

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.ui.components.PageLink
import com.sicmatik.app.ui.components.Pages
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.Task
import com.sicmatik.app.ui.components.TaskError
import com.sicmatik.app.ui.components.rememberHaptics
import com.sicmatik.app.ui.theme.CardShape
import com.sicmatik.app.ui.theme.Motion
import com.sicmatik.app.ui.theme.palette

/**
 * Three separate yeses, none of them given in advance, before anything about someone is kept.
 * [changed] is for someone who said yes to an earlier version.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConsentScreen(task: Task, changed: Boolean, onAgree: () -> Unit, onCancel: () -> Unit) {
    var terms by rememberSaveable { mutableStateOf(false) }
    var adult by rememberSaveable { mutableStateOf(false) }
    var health by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = !task.busy, onBack = onCancel)
    Column(Modifier.fillMaxSize().background(palette.background).safeDrawingPadding().padding(horizontal = 20.dp)) {
        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 28.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(if (changed) R.string.consent_changed_title else R.string.consent_title), style = MaterialTheme.typography.headlineLarge,
                color = palette.text, modifier = Modifier.padding(horizontal = 6.dp).semantics { heading() },
            )
            Text(
                stringResource(if (changed) R.string.consent_changed else R.string.consent_text), style = MaterialTheme.typography.bodyLarge,
                color = palette.faint, modifier = Modifier.padding(horizontal = 6.dp),
            )
            // Above the boxes, because you should be able to read it before you say yes.
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                PageLink(stringResource(R.string.terms), Pages.TERMS)
                PageLink(stringResource(R.string.privacy), Pages.PRIVACY)
            }
            Tick(stringResource(R.string.consent_terms), terms) { terms = it }
            Tick(stringResource(R.string.consent_adult), adult) { adult = it }
            Tick(stringResource(R.string.consent_health), health) { health = it }
        }
        Column(Modifier.padding(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            TaskError(task)
            Pill(onAgree, Modifier.fillMaxWidth(), selected = true, enabled = terms && adult && health && !task.busy) {
                Text(stringResource(if (task.busy) R.string.one_moment else R.string.consent_yes))
            }
            Pill(onCancel, Modifier.fillMaxWidth(), enabled = !task.busy) { Text(stringResource(if (changed) R.string.sign_out else R.string.cancel)) }
        }
    }
}

@Composable
private fun Tick(text: String, on: Boolean, onChange: (Boolean) -> Unit) {
    val haptics = rememberHaptics()
    val shape = RoundedCornerShape(10.dp)
    val back by animateColorAsState(if (on) palette.piss else palette.background, label = "tick")
    val mark by animateFloatAsState(if (on) 1f else 0f, Motion.bouncy(), label = "mark")
    Row(
        Modifier.fillMaxWidth().clip(CardShape).background(palette.card)
            .toggleable(on, interactionSource = null, indication = null, role = Role.Checkbox) { haptics.tick(); onChange(it) }
            .padding(18.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(30.dp).background(back, shape).border(2.dp, if (on) palette.piss else palette.faint, shape), contentAlignment = Alignment.Center) {
            Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp).graphicsLayer { scaleX = mark; scaleY = mark }, tint = palette.onPiss)
        }
        Text(text, Modifier.weight(1f).padding(top = 2.dp), style = MaterialTheme.typography.bodyLarge, color = palette.text)
    }
}
