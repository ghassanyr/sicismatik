package com.sicmatik.app.widget

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.Action
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.updateAll
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.sicmatik.app.MainActivity
import com.sicmatik.app.R
import com.sicmatik.app.SicmatikApp
import com.sicmatik.app.data.Repository
import com.sicmatik.app.data.WidgetAsk
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.getAndUpdate

class SicmatikWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = SicmatikWidget()
}

/** Who is on the throne this week, next to two buttons for logging. The tall size adds everyone else. */
class SicmatikWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(Flat, Strip, Small, Wide, Tall))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as SicmatikApp
        val repository = app.repository
        repository.awaitReady()
        // Photos already on the phone are there from the first frame. New ones follow once downloaded.
        val saved = loadPhotos(currentState(repository)) { app.photos.saved(it) }
        provideContent {
            val state by widgetStates(repository).collectAsState(currentState(repository))
            val photos by produceState(saved, state?.standings?.map { it.player.photo }?.toSet()) {
                value = loadPhotos(state) { app.photos.load(it) }
            }
            WidgetContent(state, photos)
        }
    }

    companion object {
        val Flat = DpSize(110.dp, 48.dp)
        val Strip = DpSize(180.dp, 48.dp)
        val Small = DpSize(110.dp, 130.dp)
        val Wide = DpSize(180.dp, 104.dp)
        val Tall = DpSize(180.dp, 210.dp)
    }
}

/** By player, without the players who have no photo. */
internal suspend fun loadPhotos(state: WidgetState?, load: suspend (Player) -> ImageBitmap?): Map<String, Bitmap> = buildMap {
    for (s in state?.standings.orEmpty()) load(s.player)?.let { put(s.player.id, it.asAndroidBitmap()) }
}

private val Context.repository get() = (applicationContext as SicmatikApp).repository

internal fun currentState(r: Repository) = WidgetState.of(
    r.crew.value, r.logs.value.values, r.widgetFor.value, r.widgetUndo.value, System.currentTimeMillis(), r.widgetAsk.value,
)

internal fun widgetStates(r: Repository): Flow<WidgetState?> =
    combine(r.crew, r.logs, r.widgetFor, r.widgetUndo, r.widgetAsk) { _, _, _, _, _ -> currentState(r) }.distinctUntilChanged()

private suspend fun updateWidgets(context: Context) {
    SicmatikWidget().updateAll(context)
    ScoreWidget().updateAll(context)
}

/** Redraws the widgets whenever something they show changes, wherever the change came from. */
suspend fun keepWidgetFresh(context: Context, repository: Repository) {
    repository.awaitReady()
    widgetStates(repository).conflate().collect {
        try {
            updateWidgets(context)
        } catch (e: RuntimeException) {
            if (e is CancellationException) throw e
            Log.w("Sicmatik", "widget not updated", e) // some launchers have no widgets at all
        }
    }
}

internal val Ink = ColorProvider(Color(0xFF43281A), Color(0xFFFCEBD0))
internal val Faint = ColorProvider(Color(0xFF85674F), Color(0xFFBFA184))
private val OnShit = ColorProvider(Color(0xFFFFF4DF), Color(0xFFFFF4DF))
private val OnPiss = ColorProvider(Color(0xFF43281A), Color(0xFF43281A))

@Composable
internal fun WidgetContent(state: WidgetState?, photos: Map<String, Bitmap> = emptyMap()) {
    val size = LocalSize.current
    val wide = size.width >= SicmatikWidget.Wide.width
    Box(
        GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.widget_background)).padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        when {
            state == null -> Box(GlanceModifier.fillMaxSize().clickable(openApp()), contentAlignment = Alignment.Center) {
                Text(LocalContext.current.getString(R.string.widget_open), style = TextStyle(Ink, 16.sp, FontWeight.Bold))
            }
            size.height < (if (wide) SicmatikWidget.Wide else SicmatikWidget.Small).height -> Flat(state, photos, wide)
            !wide -> Small(state, photos)
            size.height < SicmatikWidget.Tall.height -> Wide(state, photos)
            else -> Tall(state, photos)
        }
    }
}

/** One row high. */
@Composable
private fun Flat(state: WidgetState, photos: Map<String, Bitmap>, wide: Boolean) {
    if (state.isAsking) {
        QuestionBar(state, GlanceModifier.fillMaxSize(), roomy = wide)
        return
    }
    Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
        ThronePicture(state, photos, GlanceModifier.width(if (state.leaders.size > 1) 54.dp else 38.dp).fillMaxHeight())
        if (wide && state.leaders.isNotEmpty()) {
            Text("${state.leaders[0].points}", style = TextStyle(Ink, 18.sp, FontWeight.Bold), modifier = GlanceModifier.padding(start = 5.dp))
        }
        Spacer(GlanceModifier.width(8.dp))
        LogButtons(state, GlanceModifier.defaultWeight().fillMaxHeight(), icon = if (wide) 28 else 20)
    }
}

/** Two by two. */
@Composable
private fun Small(state: WidgetState, photos: Map<String, Bitmap>) {
    Column(GlanceModifier.fillMaxSize()) {
        if (state.isAsking) {
            QuestionBar(state, GlanceModifier.fillMaxWidth().defaultWeight())
        } else {
            Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                ThronePicture(state, photos, GlanceModifier.defaultWeight().fillMaxHeight())
                Switch(state, photos, showName = false)
            }
            ThroneLine(state)
        }
        Spacer(GlanceModifier.height(6.dp))
        LogButtons(state, GlanceModifier.fillMaxWidth().height(38.dp))
    }
}

/** The size it starts at: the throne on one half, logging on the other. */
@Composable
private fun Wide(state: WidgetState, photos: Map<String, Bitmap>) {
    Row(GlanceModifier.fillMaxSize()) {
        Column(GlanceModifier.defaultWeight().fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            ThronePicture(state, photos, GlanceModifier.fillMaxWidth().defaultWeight())
            ThroneLine(state)
        }
        Spacer(GlanceModifier.width(8.dp))
        Column(GlanceModifier.defaultWeight().fillMaxHeight()) {
            if (state.isAsking) QuestionBar(state, GlanceModifier.fillMaxWidth().height(30.dp))
            else Switch(state, photos, showName = true, GlanceModifier.fillMaxWidth())
            Spacer(GlanceModifier.height(6.dp))
            LogButtons(state, GlanceModifier.fillMaxWidth().defaultWeight())
        }
    }
}

/** With the next few who aren't on the throne lined up below it. */
@Composable
private fun Tall(state: WidgetState, photos: Map<String, Bitmap>) {
    Column(GlanceModifier.fillMaxSize()) {
        Box(GlanceModifier.fillMaxWidth().defaultWeight(), contentAlignment = Alignment.TopEnd) {
            // Several faces side by side would reach under the switch.
            val side = if (state.leaders.size > 1) 44.dp else 0.dp
            ThronePicture(state, photos, GlanceModifier.fillMaxSize().padding(horizontal = side))
            Switch(state, photos, showName = false)
        }
        ThroneLine(state)
        Spacer(GlanceModifier.height(4.dp))
        if (state.isAsking) QuestionBar(state, GlanceModifier.fillMaxWidth().height(30.dp), roomy = true)
        else if (state.leaders.size < state.standings.size) Others(state, photos)
        Spacer(GlanceModifier.height(8.dp))
        LogButtons(state, GlanceModifier.fillMaxWidth().height(56.dp))
    }
}

@Composable
private fun ThronePicture(state: WidgetState, photos: Map<String, Bitmap>, modifier: GlanceModifier) {
    val context = LocalContext.current
    val leaders = state.leaders.map { it.player }
    val picture = remember(leaders, photos) { Throne.picture(context, leaders, photos) }
    val names = leaders.joinToString { it.name }.ifEmpty { context.getString(R.string.widget_empty) }
    Image(ImageProvider(picture), "${context.getString(R.string.leader)}: $names", modifier.clickable(openApp()), contentScale = ContentScale.Fit)
}

/** "Mert · 29", or "Tied · 29" under several faces. */
@Composable
private fun ThroneLine(state: WidgetState) {
    val leaders = state.leaders
    Row(
        GlanceModifier.fillMaxWidth().height(24.dp).clickable(openApp()),
        horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leaders.isEmpty()) {
            Text(LocalContext.current.getString(R.string.widget_empty), style = TextStyle(Faint, 14.sp, FontWeight.Medium), maxLines = 1)
        } else {
            val name = leaders.singleOrNull()?.player?.name?.trim() ?: LocalContext.current.getString(R.string.widget_tied)
            // Shortened here, because Android would cut off the points instead.
            val short = if (name.length > 8) name.take(6).trimEnd() + "…" else name
            Text("$short · ${leaders[0].points}", style = TextStyle(Ink, 15.sp, FontWeight.Bold), maxLines = 1)
        }
    }
}

/** Who the buttons log for. */
@Composable
private fun Switch(state: WidgetState, photos: Map<String, Bitmap>, showName: Boolean, modifier: GlanceModifier = GlanceModifier) {
    val context = LocalContext.current
    Row(
        if (!state.canSwitch) modifier.height(30.dp).clickable(openApp())
        else modifier.height(30.dp)
            .clickable(actionRunCallback<SwitchPlayer>())
            .semantics { contentDescription = context.getString(R.string.widget_switch, state.player.name) },
        horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically,
    ) {
        Face(state.player, photos, if (showName) 22 else 24)
        if (showName) {
            Spacer(GlanceModifier.width(5.dp))
            Text(state.player.name, style = TextStyle(Ink, 13.sp, FontWeight.Bold), maxLines = 1, modifier = GlanceModifier.defaultWeight())
        }
        if (state.canSwitch) {
            Spacer(GlanceModifier.width(3.dp))
            Image(ImageProvider(R.drawable.ic_swap), null, GlanceModifier.size(14.dp), colorFilter = ColorFilter.tint(Faint))
        }
    }
}

@Composable
private fun Face(player: Player, photos: Map<String, Bitmap>, size: Int) {
    val context = LocalContext.current
    val picture = remember(player, photos[player.id]) { Throne.face(context, player, photos[player.id], size * 3) }
    Image(ImageProvider(picture), null, GlanceModifier.size(size.dp))
}

@Composable
private fun Others(state: WidgetState, photos: Map<String, Bitmap>) {
    val context = LocalContext.current
    Row(GlanceModifier.fillMaxWidth().height(30.dp).clickable(openApp())) {
        for (s in state.runnersUp) {
            Row(
                GlanceModifier.defaultWeight().fillMaxHeight()
                    .semantics { contentDescription = "${s.player.name.ifBlank { context.getString(R.string.nameless) }}: ${s.points}" },
                horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically,
            ) {
                Face(s.player, photos, 22)
                Spacer(GlanceModifier.width(5.dp))
                Text("${s.points}", style = TextStyle(Ink, 15.sp, if (s.player.id == state.player.id) FontWeight.Bold else FontWeight.Medium))
            }
        }
    }
}

@Composable
private fun LogButtons(state: WidgetState, modifier: GlanceModifier, icon: Int = 28) {
    Row(modifier) {
        LogButton(LogType.Shit, state, icon, GlanceModifier.defaultWeight())
        Spacer(GlanceModifier.width(8.dp))
        LogButton(LogType.Piss, state, icon, GlanceModifier.defaultWeight())
    }
}

@Composable
private fun LogButton(type: LogType, state: WidgetState, icon: Int, modifier: GlanceModifier) {
    val shit = type == LogType.Shit
    val label = LocalContext.current.getString(if (shit) R.string.did_shit else R.string.did_piss, state.player.name)
    Box(
        modifier.fillMaxHeight()
            .background(ImageProvider(if (shit) R.drawable.widget_shit else R.drawable.widget_piss))
            .clickable(log(type))
            .semantics { contentDescription = "$label, +${type.points}" },
        contentAlignment = Alignment.Center,
    ) {
        Image(
            ImageProvider(if (shit) R.drawable.ic_poop_solid else R.drawable.ic_drop_solid), null,
            GlanceModifier.size(icon.dp).padding(bottom = 2.dp), colorFilter = ColorFilter.tint(if (shit) OnShit else OnPiss),
        )
    }
}

/** Whether you mean it, or else whether to take the last one back. */
@Composable
private fun QuestionBar(state: WidgetState, modifier: GlanceModifier, roomy: Boolean = false) {
    val context = LocalContext.current
    if (state.ask == null) {
        Answer(context.getString(R.string.widget_undo, state.undo?.type?.points ?: return), actionRunCallback<Undo>(), modifier)
        return
    }
    val (yes, no) = context.getString(R.string.widget_ask_log) to context.getString(R.string.cancel)
    Row(modifier) {
        Answer(if (roomy) yes else context.getString(R.string.widget_ask), actionRunCallback<ConfirmLog>(), GlanceModifier.defaultWeight().fillMaxHeight(), yes, 13)
        Spacer(GlanceModifier.width(6.dp))
        Answer(if (roomy) no else "✕", actionRunCallback<CancelLog>(), GlanceModifier.width(if (roomy) 64.dp else 28.dp).fillMaxHeight(), no, 13)
    }
}

@Composable
private fun Answer(text: String, action: Action, modifier: GlanceModifier, description: String = text, size: Int = 14) {
    Box(
        modifier.background(ImageProvider(R.drawable.widget_undo)).clickable(action).semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = TextStyle(Ink, size.sp, FontWeight.Bold), maxLines = 1)
    }
}

internal fun openApp(): Action = actionStartActivity<MainActivity>()

private val TypeKey = ActionParameters.Key<String>("type")

private fun log(type: LogType): Action = actionRunCallback<AddLog>(actionParametersOf(TypeKey to type.wire))

class AddLog : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val repository = context.repository
        repository.awaitReady()
        val player = currentState(repository)?.player ?: return
        val type = LogType.of(parameters[TypeKey] ?: return)
        if (repository.earlier(type, player) == null) {
            logNow(context, type, player.id)
            return
        }
        val ask = WidgetAsk(type, player.id)
        repository.widgetAsk.value = ask
        updateWidgets(context)
        delay(ANSWER_MILLIS)
        // No answer means no. Another tap has its own countdown.
        if (repository.widgetAsk.compareAndSet(ask, null)) updateWidgets(context)
    }
}

private const val ANSWER_MILLIS = 6_000L // Android stops this kind of work after 10 seconds

private suspend fun logNow(context: Context, type: LogType, playerId: String) {
    val repository = context.repository
    val entry = repository.add(type, playerId)
    repository.widgetUndo.value = entry.id
    updateWidgets(context)
    delay(ANSWER_MILLIS)
    // A newer log has its own countdown.
    if (repository.widgetUndo.compareAndSet(entry.id, null)) updateWidgets(context)
}

class ConfirmLog : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val repository = context.repository
        repository.awaitReady()
        // Nothing when it was too late, or tapped twice.
        val ask = repository.widgetAsk.getAndUpdate { null } ?: return
        logNow(context, ask.type, ask.playerId)
    }
}

class CancelLog : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        context.repository.widgetAsk.value = null
        updateWidgets(context)
    }
}

class Undo : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val repository = context.repository
        repository.awaitReady()
        val id = repository.widgetUndo.value
        repository.widgetUndo.value = null
        if (id != null) repository.change(id) { it.copy(deleted = true) }
        updateWidgets(context)
    }
}

class SwitchPlayer : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val repository = context.repository
        repository.awaitReady()
        repository.widgetAsk.value = null
        // You, then each pet, then you again.
        val pets = repository.crew.value?.pets.orEmpty()
        repository.setWidgetFor(pets.getOrNull(pets.indexOfFirst { it.id == repository.widgetFor.value } + 1)?.id)
        updateWidgets(context)
    }
}
