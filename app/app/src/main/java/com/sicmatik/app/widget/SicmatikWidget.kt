package com.sicmatik.app.widget

import android.content.Context
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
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
import com.sicmatik.app.domain.LogType
import com.sicmatik.app.domain.Player
import com.sicmatik.app.domain.Standing
import com.sicmatik.app.ui.components.inkOn
import java.time.ZoneId
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged

class SicmatikWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = SicmatikWidget()
}

/** Two buttons with today's counts. Taller sizes add who it logs for, and this week's standings. */
class SicmatikWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(Flat, Square, Tall))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val repository = context.repository
        repository.awaitReady()
        provideContent {
            val state by widgetStates(repository).collectAsState(currentState(repository))
            WidgetContent(state)
        }
    }

    companion object {
        val Flat = DpSize(110.dp, 48.dp)
        val Square = DpSize(110.dp, 104.dp)
        val Tall = DpSize(180.dp, 210.dp)
    }
}

private val Context.repository get() = (applicationContext as SicmatikApp).repository

private fun currentState(r: Repository) = WidgetState.of(
    r.players.value, r.logs.value.values, r.me.value, r.widgetForDog.value, r.widgetUndo.value,
    System.currentTimeMillis(), ZoneId.systemDefault(),
)

private fun widgetStates(r: Repository): Flow<WidgetState?> =
    combine(r.players, r.logs, r.me, r.widgetForDog, r.widgetUndo) { _, _, _, _, _ -> currentState(r) }.distinctUntilChanged()

/** Redraws the widget whenever something it shows changes, wherever the change came from. */
suspend fun keepWidgetFresh(context: Context, repository: Repository) {
    repository.awaitReady()
    widgetStates(repository).conflate().collect {
        try {
            SicmatikWidget().updateAll(context)
        } catch (e: RuntimeException) {
            if (e is CancellationException) throw e
            Log.w("Sicmatik", "widget not updated", e) // some launchers have no widgets at all
        }
    }
}

private val Ink = ColorProvider(Color(0xFF43281A), Color(0xFFFCEBD0))
private val Faint = ColorProvider(Color(0xFF85674F), Color(0xFFBFA184))
private val OnShit = ColorProvider(Color(0xFFFFF4DF), Color(0xFFFFF4DF))
private val OnPiss = ColorProvider(Color(0xFF43281A), Color(0xFF43281A))

@Composable
internal fun WidgetContent(state: WidgetState?) {
    val context = LocalContext.current
    val size = LocalSize.current
    Box(
        GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.widget_background)).padding(10.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (state == null) {
            Box(GlanceModifier.fillMaxSize().clickable(actionStartActivity<MainActivity>()), contentAlignment = Alignment.Center) {
                Text(context.getString(R.string.widget_open), style = TextStyle(Ink, 16.sp, FontWeight.Bold))
            }
            return@Box
        }
        Column(GlanceModifier.fillMaxSize()) {
            val roomForHeader = size.height >= SicmatikWidget.Square.height
            if (roomForHeader) {
                if (state.undo != null) UndoBar(state.undo.type, GlanceModifier.fillMaxWidth().height(36.dp)) else Header(state)
                Spacer(GlanceModifier.height(8.dp))
            }
            if (size.height >= SicmatikWidget.Tall.height) {
                Standings(state.standings, state.player.id)
                Spacer(GlanceModifier.height(8.dp))
            }
            if (!roomForHeader && state.undo != null) {
                UndoBar(state.undo.type, GlanceModifier.fillMaxSize())
            } else {
                Row(GlanceModifier.fillMaxWidth().defaultWeight()) {
                    LogButton(LogType.Shit, state.shitsToday, state, GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(8.dp))
                    LogButton(LogType.Piss, state.pissesToday, state, GlanceModifier.defaultWeight())
                }
            }
        }
    }
}

@Composable
private fun Header(state: WidgetState) {
    val context = LocalContext.current
    Row(GlanceModifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            GlanceModifier.defaultWeight().height(36.dp)
                .clickable(actionRunCallback<SwitchPlayer>())
                .semantics { contentDescription = context.getString(R.string.widget_switch, state.player.name) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Face(state.player, 28)
            Spacer(GlanceModifier.width(7.dp))
            Text(state.player.name, style = TextStyle(Ink, 16.sp, FontWeight.Bold), maxLines = 1)
            Spacer(GlanceModifier.width(4.dp))
            Image(ImageProvider(R.drawable.ic_swap), null, GlanceModifier.size(14.dp), colorFilter = ColorFilter.tint(Faint))
        }
        Text(
            context.getString(R.string.widget_today), style = TextStyle(Faint, 13.sp, FontWeight.Medium), maxLines = 1,
            modifier = GlanceModifier.padding(start = 6.dp, end = 4.dp).clickable(actionStartActivity<MainActivity>()),
        )
    }
}

@Composable
private fun Face(player: Player, size: Int) {
    if (player.isDog) {
        Image(ImageProvider(R.drawable.ic_dog), null, GlanceModifier.size(size.dp))
        return
    }
    val color = Color(player.color)
    val ink = inkOn(color)
    Box(contentAlignment = Alignment.Center) {
        Image(
            ImageProvider(R.drawable.widget_dot), null, GlanceModifier.size(size.dp),
            colorFilter = ColorFilter.tint(ColorProvider(color, color)),
        )
        Text(
            player.name.trim().take(1).uppercase(Locale.getDefault()).ifEmpty { "?" },
            style = TextStyle(ColorProvider(ink, ink), (size * 0.55f).sp, FontWeight.Bold),
        )
    }
}

@Composable
private fun Standings(standings: List<Standing>, playerId: String) {
    Column(GlanceModifier.fillMaxWidth().clickable(actionStartActivity<MainActivity>())) {
        for (s in standings) {
            Row(GlanceModifier.fillMaxWidth().height(23.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Face(s.player, 19)
                Spacer(GlanceModifier.width(8.dp))
                val weight = if (s.player.id == playerId) FontWeight.Bold else FontWeight.Medium
                Text(
                    s.player.name.ifBlank { LocalContext.current.getString(R.string.free_spot) },
                    style = TextStyle(Ink, 14.sp, weight), maxLines = 1, modifier = GlanceModifier.defaultWeight(),
                )
                if (s.rank == 1 && s.points > 0) {
                    Image(ImageProvider(R.drawable.ic_crown), LocalContext.current.getString(R.string.leader), GlanceModifier.size(16.dp))
                    Spacer(GlanceModifier.width(5.dp))
                }
                Text("${s.points}", style = TextStyle(Ink, 14.sp, FontWeight.Bold))
            }
        }
    }
}

@Composable
private fun LogButton(type: LogType, count: Int, state: WidgetState, modifier: GlanceModifier) {
    val context = LocalContext.current
    val shit = type == LogType.Shit
    val ink = if (shit) OnShit else OnPiss
    val label = context.getString(if (shit) R.string.did_shit else R.string.did_piss, state.player.name)
    Row(
        modifier.fillMaxHeight()
            .background(ImageProvider(if (shit) R.drawable.widget_shit else R.drawable.widget_piss))
            .clickable(log(type))
            .semantics { contentDescription = "$label, +${type.points}. ${context.getString(R.string.widget_today)}: $count" },
        horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            ImageProvider(if (shit) R.drawable.ic_poop_solid else R.drawable.ic_drop_solid), null,
            GlanceModifier.size(28.dp), colorFilter = ColorFilter.tint(ink),
        )
        Spacer(GlanceModifier.width(7.dp))
        Text("$count", style = TextStyle(ink, 24.sp, FontWeight.Bold))
    }
}

@Composable
private fun UndoBar(type: LogType, modifier: GlanceModifier) {
    Box(
        modifier.background(ImageProvider(R.drawable.widget_undo)).clickable(actionRunCallback<Undo>()),
        contentAlignment = Alignment.Center,
    ) {
        Text(LocalContext.current.getString(R.string.widget_undo, type.points), style = TextStyle(Ink, 15.sp, FontWeight.Bold), maxLines = 1)
    }
}

private val TypeKey = ActionParameters.Key<String>("type")

private fun log(type: LogType): Action = actionRunCallback<AddLog>(actionParametersOf(TypeKey to type.wire))

class AddLog : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val repository = context.repository
        repository.awaitReady()
        val player = currentState(repository)?.player ?: return
        val entry = repository.add(LogType.of(parameters[TypeKey] ?: return), player.id)
        repository.widgetUndo.value = entry.id
        SicmatikWidget().updateAll(context)
        delay(UNDO_MILLIS)
        // A newer log has its own countdown.
        if (repository.widgetUndo.compareAndSet(entry.id, null)) SicmatikWidget().updateAll(context)
    }

    private companion object {
        const val UNDO_MILLIS = 6_000L // Android stops this kind of work after 10 seconds
    }
}

class Undo : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val repository = context.repository
        repository.awaitReady()
        val id = repository.widgetUndo.value
        repository.widgetUndo.value = null
        if (id != null) repository.change(id) { it.copy(deleted = true) }
        SicmatikWidget().updateAll(context)
    }
}

class SwitchPlayer : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val repository = context.repository
        repository.awaitReady()
        repository.setWidgetForDog(!repository.widgetForDog.value)
        SicmatikWidget().updateAll(context)
    }
}
