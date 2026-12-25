package com.sicmatik.app.ui.welcome

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sicmatik.app.R
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.Task
import com.sicmatik.app.ui.components.TaskError
import com.sicmatik.app.ui.components.squishy
import com.sicmatik.app.ui.theme.PillShape
import com.sicmatik.app.ui.theme.palette

/** What there is to say on the first screen, besides hello. */
data class Greeting(
    /** Came here through an invite. */
    val invited: Boolean = false,
    /** Was signed in before, and that ran out. */
    val again: Boolean = false,
    /** Logs from then that still have to be sent. */
    val unsent: Int = 0,
)

/** Before you are in. [onRetry] is for when you are signed in, but nothing could be fetched yet. */
@Composable
fun WelcomeScreen(greeting: Greeting, task: Task, onSignIn: () -> Unit, onRetry: (() -> Unit)?) {
    Column(
        Modifier.fillMaxSize().background(palette.background).safeDrawingPadding().padding(26.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Spacer(Modifier.weight(1f))
        Image(painterResource(R.drawable.ic_poop), null, Modifier.size(132.dp))
        Text(
            stringResource(R.string.app_name), style = MaterialTheme.typography.displayLarge, color = palette.text,
            textAlign = TextAlign.Center, modifier = Modifier.semantics { heading() },
        )
        val lines = buildList {
            if (greeting.again) add(stringResource(R.string.sign_in_again)) else add(stringResource(R.string.welcome_text))
            if (greeting.unsent > 0) add(pluralStringResource(R.plurals.unsent, greeting.unsent, greeting.unsent))
            if (greeting.invited) add(stringResource(R.string.invited))
        }
        for (line in lines) Text(line, style = MaterialTheme.typography.bodyLarge, color = palette.faint, textAlign = TextAlign.Center)
        Spacer(Modifier.weight(1.4f))
        TaskError(task)
        when {
            task.busy -> Text(
                stringResource(R.string.signing_in), style = MaterialTheme.typography.titleMedium, color = palette.faint,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            onRetry != null -> Pill(onRetry, Modifier.fillMaxWidth(), selected = true) { Text(stringResource(R.string.retry)) }
            else -> GoogleButton(onSignIn)
        }
    }
}

/** Google prescribes how this looks: their mark, these colours and this font. */
@Composable
private fun GoogleButton(onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().squishy(onClick = onClick).clip(PillShape).background(Color.White).border(1.dp, Color(0xFF747775), PillShape)
            .heightIn(min = 54.dp).padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_google), null, Modifier.size(20.dp), tint = Color.Unspecified)
        Text(stringResource(R.string.continue_with_google), style = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium), color = Color(0xFF1F1F1F))
    }
}
