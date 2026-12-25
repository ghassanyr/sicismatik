package com.sicmatik.app.ui.profile

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.data.Poke
import com.sicmatik.app.domain.Player
import com.sicmatik.app.ui.components.AskFirst
import com.sicmatik.app.ui.components.Avatar
import com.sicmatik.app.ui.components.Card
import com.sicmatik.app.ui.components.LineField
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.SheetColumn
import com.sicmatik.app.ui.components.TaskError
import com.sicmatik.app.ui.components.rememberTask
import com.sicmatik.app.ui.components.squishy
import com.sicmatik.app.ui.theme.palette
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val NAME_LIMIT = 24
private const val PHOTO_SIZE = 480

/** Your own name and photo, or a pet's. A pet without an id is a new one. */
@Composable
fun ProfileSheet(
    player: Player,
    onSave: suspend (name: String, photo: ByteArray?, walks: Boolean) -> Unit,
    onDone: () -> Unit,
    onRemove: (suspend () -> Unit)? = null,
    extra: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val task = rememberTask()
    val isNew = player.id.isEmpty()
    var name by rememberSaveable(player.id) { mutableStateOf(player.name) }
    var walks by rememberSaveable(player.id) { mutableStateOf(player.walks) }
    var photo by remember(player.id) { mutableStateOf<Bitmap?>(null) }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                photo = withContext(Dispatchers.IO) { squarePhoto(context, uri) }
                task.error = null
            } catch (_: IOException) {
                task.error = R.string.photo_failed
            }
        }
    }

    SheetColumn {
        if (isNew) Text(stringResource(R.string.add_pet), style = MaterialTheme.typography.headlineMedium, color = palette.text)
        Box(
            Modifier.squishy(label = stringResource(R.string.change_photo)) { pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) },
        ) {
            val chosen = photo
            if (chosen != null) {
                Image(remember(chosen) { chosen.asImageBitmap() }, null, Modifier.size(124.dp).clip(CircleShape))
            } else {
                Avatar(player.copy(walks = walks), 124.dp)
            }
            Box(
                Modifier.align(Alignment.BottomEnd).size(42.dp).background(palette.piss, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_camera), stringResource(R.string.change_photo), Modifier.size(22.dp), tint = palette.onPiss) }
        }
        LineField(name, stringResource(R.string.name_hint), { name = it.take(NAME_LIMIT) }, keyboard = KeyboardOptions(capitalization = KeyboardCapitalization.Words))
        if (player.isPet) {
            Card(Modifier.fillMaxWidth(), PaddingValues(horizontal = 18.dp, vertical = 8.dp)) {
                Switch(stringResource(R.string.walks), walks, stringResource(R.string.walks_hint)) { walks = it }
            }
            Text(stringResource(R.string.pet_text), style = MaterialTheme.typography.bodyMedium, color = palette.faint, textAlign = TextAlign.Center)
        }
        TaskError(task)
        Pill(
            onClick = {
                task.run(R.string.save_failed) {
                    val jpeg = photo?.let { withContext(Dispatchers.Default) { it.jpeg() } }
                    onSave(name.trim(), jpeg, walks)
                    onDone()
                }
            },
            modifier = Modifier.fillMaxWidth(), selected = true, enabled = name.isNotBlank() && !task.busy,
        ) { Text(stringResource(if (task.busy) R.string.saving else if (isNew) R.string.add else R.string.save)) }
        if (onRemove != null) Remove(player, onRemove, onDone)
        extra()
    }
}

/** Someone else. You can poke, report, block or take them out of the group, but not change them. */
@Composable
fun FriendSheet(
    player: Player,
    blocked: Boolean,
    onPoke: suspend () -> Poke,
    onReport: () -> Unit,
    onBlock: suspend (Boolean) -> Unit,
    onRemove: suspend () -> Unit,
    onDone: () -> Unit,
) {
    val name = player.name.ifBlank { stringResource(R.string.nameless) }
    SheetColumn {
        val jab = remember(player.id) { Animatable(0f) }
        Avatar(
            player, 124.dp,
            Modifier.graphicsLayer {
                translationX = jab.value * 22.dp.toPx()
                rotationZ = jab.value * 9f
            },
        )
        Text(name, style = MaterialTheme.typography.headlineMedium, color = palette.text, textAlign = TextAlign.Center)
        if (player.hasLeft) Text(stringResource(R.string.has_left), style = MaterialTheme.typography.bodyLarge, color = palette.faint)
        if (blocked) Text(stringResource(R.string.is_blocked), style = MaterialTheme.typography.bodyLarge, color = palette.faint, textAlign = TextAlign.Center)
        if (!player.isPet && !player.hasLeft && !blocked) PokeButton(player, jab, onPoke)
        ReportButton(onReport)
        if (player.user.isNotEmpty()) {
            if (blocked) Unblock { onBlock(false) } else Block(name, { onBlock(true) })
        }
        if (!player.hasLeft) Remove(player, onRemove, onDone)
    }
}

@Composable
fun ReportButton(onReport: () -> Unit) = Pill(onReport, Modifier.fillMaxWidth()) { Text(stringResource(R.string.report)) }

@Composable
internal fun Block(name: String, onBlock: suspend () -> Unit, onDone: () -> Unit = {}) =
    AskFirst(stringResource(R.string.block), stringResource(R.string.block_question, name), stringResource(R.string.block)) { onBlock(); onDone() }

@Composable
private fun Unblock(onUnblock: suspend () -> Unit) {
    val task = rememberTask()
    Pill({ task.run { onUnblock() } }, Modifier.fillMaxWidth(), enabled = !task.busy) {
        Text(stringResource(if (task.busy) R.string.one_moment else R.string.unblock))
    }
    TaskError(task)
}

@Composable
private fun Remove(player: Player, onRemove: suspend () -> Unit, onDone: () -> Unit) {
    val name = player.name.ifBlank { stringResource(R.string.nameless) }
    AskFirst(
        stringResource(R.string.remove_from_group),
        stringResource(if (player.isPet) R.string.remove_pet_question else R.string.remove_question, name),
        stringResource(R.string.remove),
    ) { onRemove(); onDone() }
}

/** The middle of the picture as a small square, turned the right way up. */
private fun squarePhoto(context: Context, uri: Uri): Bitmap {
    val full = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val scale = PHOTO_SIZE.toFloat() / minOf(info.size.width, info.size.height)
        if (scale < 1f) {
            decoder.setTargetSize(
                (info.size.width * scale).toInt().coerceAtLeast(1), (info.size.height * scale).toInt().coerceAtLeast(1),
            )
        }
    }
    val side = minOf(full.width, full.height)
    return Bitmap.createBitmap(full, (full.width - side) / 2, (full.height - side) / 2, side, side)
}

private fun Bitmap.jpeg(): ByteArray =
    ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, 86, it) }.toByteArray()
