package com.sicmatik.app.ui.group

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sicmatik.app.BuildConfig
import com.sicmatik.app.R
import com.sicmatik.app.domain.Crew
import com.sicmatik.app.domain.Group
import com.sicmatik.app.domain.Player
import com.sicmatik.app.ui.components.AskFirst
import com.sicmatik.app.ui.components.Avatar
import com.sicmatik.app.ui.components.Card
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.squishy
import com.sicmatik.app.ui.theme.palette

/** Easier to read out loud. The server ignores the space. */
fun spaced(code: String) = code.chunked(4).joinToString(" ")

private fun share(context: Context, code: String) {
    val link = "${BuildConfig.SERVER}/j/$code"
    val send = Intent(Intent.ACTION_SEND).setType("text/plain")
        .putExtra(Intent.EXTRA_TEXT, context.getString(R.string.invite_message, link, spaced(code)))
    context.startActivity(Intent.createChooser(send, null))
}

/** Who is in it, and how others get in. */
@Composable
fun GroupScreen(
    crew: Crew,
    onOpenPlayer: (Player) -> Unit,
    onAddPet: () -> Unit,
    onSettings: () -> Unit,
    onJoin: () -> Unit,
    onNewCode: suspend () -> Unit,
    onLeave: suspend () -> Unit,
    contentPadding: PaddingValues,
) {
    val context = LocalContext.current
    val full = crew.members.size >= Group.LIMIT
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(contentPadding).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            Modifier.squishy(label = stringResource(R.string.group_settings), onClick = onSettings).padding(horizontal = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                crew.group.name.ifBlank { stringResource(R.string.my_group) },
                style = MaterialTheme.typography.headlineLarge, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false).semantics { heading() },
            )
            Icon(painterResource(R.drawable.ic_edit), stringResource(R.string.group_settings), Modifier.size(20.dp), tint = palette.faint)
        }
        Card(Modifier.fillMaxWidth(), PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (player in crew.people + crew.pets) key(player.id) { Member(player, player.id == crew.me) { onOpenPlayer(player) } }
                Pill(onAddPet, Modifier.fillMaxWidth().padding(top = 6.dp), enabled = !full) {
                    Icon(painterResource(R.drawable.ic_plus), null, Modifier.size(18.dp))
                    Text(stringResource(R.string.add_pet))
                }
            }
        }
        Card(Modifier.fillMaxWidth()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    stringResource(R.string.invite_title), Modifier.fillMaxWidth(),
                    style = MaterialTheme.typography.titleLarge, color = palette.text, textAlign = TextAlign.Center,
                )
                Text(
                    if (full) stringResource(R.string.group_full, Group.LIMIT) else stringResource(R.string.invite_text),
                    style = MaterialTheme.typography.bodyMedium, color = palette.faint, textAlign = TextAlign.Center,
                )
                if (!full) {
                    SelectionContainer {
                        Text(spaced(crew.group.inviteCode), style = MaterialTheme.typography.headlineLarge.copy(letterSpacing = 2.sp), color = palette.text)
                    }
                    Pill({ share(context, crew.group.inviteCode) }, Modifier.fillMaxWidth(), selected = true) {
                        Icon(painterResource(R.drawable.ic_share), null, Modifier.size(20.dp))
                        Text(stringResource(R.string.share_invite))
                    }
                }
            }
        }
        Pill(onJoin, Modifier.fillMaxWidth()) { Text(stringResource(R.string.have_code)) }
        AskFirst(stringResource(R.string.new_code), stringResource(R.string.new_code_question), stringResource(R.string.change), onYes = onNewCode)
        if (crew.people.size > 1) {
            AskFirst(stringResource(R.string.leave_group), stringResource(R.string.leave_question), stringResource(R.string.leave), onYes = onLeave)
        }
    }
}

@Composable
private fun Member(player: Player, isMe: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().squishy(onClick = onClick).padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Avatar(player, 46.dp)
        Text(
            player.name.ifBlank { stringResource(R.string.nameless) }, Modifier.weight(1f),
            style = MaterialTheme.typography.titleMedium, color = palette.text, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (isMe) Text(stringResource(R.string.you), style = MaterialTheme.typography.labelMedium, color = palette.faint)
    }
}
