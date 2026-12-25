package com.sicmatik.app.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.semantics.contentDescription
import androidx.glance.semantics.semantics
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextAlign
import androidx.glance.text.TextStyle
import com.sicmatik.app.R
import com.sicmatik.app.SicmatikApp
import com.sicmatik.app.domain.Standing

class ScoreWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget = ScoreWidget()
}

/** This week's top three, one row high. Only for looking: a tap opens the app. */
class ScoreWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(Narrow, Broad, Large))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val app = context.applicationContext as SicmatikApp
        val repository = app.repository
        repository.awaitReady()
        val saved = loadPhotos(currentState(repository)) { app.photos.saved(it) }
        provideContent {
            val state by widgetStates(repository).collectAsState(currentState(repository))
            val photos by produceState(saved, state?.standings?.map { it.player.photo }?.toSet()) {
                value = loadPhotos(state) { app.photos.load(it) }
            }
            ScoreContent(state, photos)
        }
    }

    companion object {
        val Narrow = DpSize(110.dp, 40.dp)
        /** From here on three faces with three digits next to them fit. */
        val Broad = DpSize(210.dp, 40.dp)
        /** Rows are higher on some phones, which leaves room for bigger faces. */
        val Large = DpSize(290.dp, 70.dp)
    }
}

@Composable
internal fun ScoreContent(state: WidgetState?, photos: Map<String, Bitmap> = emptyMap()) {
    val context = LocalContext.current
    val top = state?.topThree.orEmpty()
    Box(
        GlanceModifier.fillMaxSize().background(ImageProvider(R.drawable.widget_background)).clickable(openApp())
            .padding(horizontal = 10.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (top.isEmpty()) {
            Text(
                context.getString(if (state == null) R.string.widget_open else R.string.widget_empty),
                style = TextStyle(if (state == null) Ink else Faint, 13.sp, FontWeight.Bold, textAlign = TextAlign.Center), maxLines = 2,
            )
        } else {
            Row(GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                for (s in top) Seat(s, photos, GlanceModifier.defaultWeight().fillMaxHeight())
            }
        }
    }
}

/** A face with its points: next to it where there is room, or else below. */
@Composable
private fun Seat(standing: Standing, photos: Map<String, Bitmap>, modifier: GlanceModifier) {
    val context = LocalContext.current
    val size = LocalSize.current
    val large = size.width >= ScoreWidget.Large.width && size.height >= ScoreWidget.Large.height
    val player = standing.player
    val leads = standing.rank == 1
    val picture = remember(player, leads, photos[player.id]) {
        if (leads) Throne.picture(context, listOf(player), photos) else Throne.seat(context, player, photos[player.id])
    }
    val described = modifier.semantics { contentDescription = "${player.name.ifBlank { context.getString(R.string.nameless) }}: ${standing.points}" }
    val points = "${standing.points}"
    if (size.width >= ScoreWidget.Broad.width) {
        Row(described, horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically) {
            Image(ImageProvider(picture), null, GlanceModifier.width(if (large) 46.dp else 32.dp).fillMaxHeight(), contentScale = ContentScale.Fit)
            // The crown takes the top of the picture, so the middle of the face is a little lower.
            Text(
                points, style = TextStyle(Ink, if (large) 18.sp else 15.sp, FontWeight.Bold), maxLines = 1,
                modifier = GlanceModifier.padding(start = 4.dp, top = if (large) 10.dp else 7.dp),
            )
        }
    } else {
        Column(described, horizontalAlignment = Alignment.CenterHorizontally) {
            Image(ImageProvider(picture), null, GlanceModifier.fillMaxWidth().defaultWeight(), contentScale = ContentScale.Fit)
            Text(points, style = TextStyle(Ink, 12.sp, FontWeight.Bold), maxLines = 1)
        }
    }
}
