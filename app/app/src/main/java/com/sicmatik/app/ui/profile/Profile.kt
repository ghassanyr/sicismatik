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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.data.Poke
import com.sicmatik.app.domain.Player
import com.sicmatik.app.ui.components.Avatar
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.squishy
import com.sicmatik.app.ui.theme.CardShape
import com.sicmatik.app.ui.theme.palette
import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val NAME_LIMIT = 24
private const val PHOTO_SIZE = 480

/** First start: which of us is holding this phone? */
@Composable
fun WhoAreYou(players: List<Player>, failed: Boolean, onRetry: () -> Unit, onPick: (Player) -> Unit) {
    Column(
        Modifier.fillMaxSize().background(palette.background).safeDrawingPadding().verticalScroll(rememberScrollState()).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Image(painterResource(R.drawable.ic_poop), null, Modifier.padding(top = 28.dp).size(84.dp))
        Text(
            stringResource(R.string.who_title), style = MaterialTheme.typography.displayLarge, color = palette.text,
            modifier = Modifier.semantics { heading() },
        )
        Text(stringResource(R.string.who_text), style = MaterialTheme.typography.bodyLarge, color = palette.faint)
        if (players.isEmpty()) {
            if (failed) {
                Text(stringResource(R.string.no_connection), style = MaterialTheme.typography.bodyLarge, color = palette.alert)
                Pill(onRetry, selected = true) { Text(stringResource(R.string.retry)) }
            }
            return@Column
        }
        for (player in players.filter { !it.isDog }) {
            Row(
                Modifier.fillMaxWidth().squishy { onPick(player) }.clip(CardShape).background(palette.card).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Avatar(player, 58.dp)
                Column {
                    Text(player.name.ifBlank { stringResource(R.string.free_spot) }, style = MaterialTheme.typography.titleLarge, color = palette.text)
                    if (player.isFree) Text(stringResource(R.string.take_spot), style = MaterialTheme.typography.bodyMedium, color = palette.faint)
                }
            }
        }
        players.find { it.isDog }?.let { dog ->
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Avatar(dog, 40.dp)
                Text(stringResource(R.string.dog_note, dog.name), style = MaterialTheme.typography.bodyMedium, color = palette.faint)
            }
        }
    }
}

/** Name and photo. Anyone can change anyone's. */
@Composable
fun PlayerSheet(
    player: Player,
    isMe: Boolean,
    onSave: suspend (name: String, photo: ByteArray?) -> Unit,
    onBecome: (() -> Unit)?,
    onDone: () -> Unit,
    onPoke: (suspend () -> Poke)? = null,
    extra: @Composable () -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var name by rememberSaveable(player.id) { mutableStateOf(player.name) }
    var photo by remember(player.id) { mutableStateOf<Bitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Int?>(null) }
    val pick = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            try {
                photo = withContext(Dispatchers.IO) { squarePhoto(context, uri) }
                error = null
            } catch (_: IOException) {
                error = R.string.photo_failed
            }
        }
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 20.dp).navigationBarsPadding().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val jab = remember(player.id) { Animatable(0f) }
        Box(
            Modifier.graphicsLayer {
                translationX = jab.value * 22.dp.toPx()
                rotationZ = jab.value * 9f
            }.squishy(label = stringResource(R.string.change_photo)) {
                pick.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
            },
        ) {
            val chosen = photo
            if (chosen != null) {
                Image(remember(chosen) { chosen.asImageBitmap() }, null, Modifier.size(124.dp).clip(CircleShape))
            } else {
                Avatar(player, 124.dp)
            }
            Box(
                Modifier.align(Alignment.BottomEnd).size(42.dp).background(palette.piss, CircleShape),
                contentAlignment = Alignment.Center,
            ) { Icon(painterResource(R.drawable.ic_camera), stringResource(R.string.change_photo), Modifier.size(22.dp), tint = palette.onPiss) }
        }
        if (onPoke != null && !isMe && !player.isDog && !player.isFree) PokeButton(player, jab, onPoke)
        BasicTextField(
            value = name,
            onValueChange = { name = it.take(NAME_LIMIT) },
            singleLine = true,
            textStyle = MaterialTheme.typography.headlineMedium.copy(color = palette.text, textAlign = TextAlign.Center),
            cursorBrush = SolidColor(palette.text),
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
            modifier = Modifier.fillMaxWidth().clip(CardShape).background(palette.card).padding(18.dp),
            decorationBox = { field ->
                Box(contentAlignment = Alignment.Center) {
                    if (name.isEmpty()) Text(stringResource(R.string.name_hint), style = MaterialTheme.typography.headlineMedium, color = palette.faint)
                    field()
                }
            },
        )
        error?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium, color = palette.alert, textAlign = TextAlign.Center) }
        Pill(
            onClick = {
                busy = true
                scope.launch {
                    error = try {
                        val jpeg = photo?.let { withContext(Dispatchers.Default) { it.jpeg() } }
                        onSave(name.trim(), jpeg)
                        onDone()
                        null
                    } catch (_: IOException) {
                        R.string.save_failed
                    }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth(), selected = isMe || onPoke == null, enabled = name.isNotBlank() && !busy,
        ) { Text(stringResource(if (busy) R.string.saving else R.string.save)) }
        if (onBecome != null && !isMe && !player.isDog && !player.isFree) {
            Pill(onBecome, Modifier.fillMaxWidth()) { Text(stringResource(R.string.this_is_me)) }
        }
        extra()
    }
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
