package com.sicmatik.app.ui.components

import android.util.Log
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.data.ApiException
import com.sicmatik.app.data.NoGoogleAccount
import com.sicmatik.app.ui.theme.palette
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Something that needs the server. Runs one thing at a time, and says so when it didn't work. */
@Stable
class Task(private val scope: CoroutineScope) {
    var busy by mutableStateOf(false)
        private set

    @get:StringRes
    var error by mutableStateOf<Int?>(null)

    fun run(@StringRes failed: Int = R.string.action_failed, work: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                work()
            } catch (e: IOException) {
                Log.w("Sicmatik", "didn't work", e)
                error = reason(e) ?: failed
            } finally {
                busy = false
            }
        }
    }

    private fun reason(e: IOException): Int? = when {
        e is NoGoogleAccount -> R.string.no_google_account
        e !is ApiException -> null
        e.status == ApiException.TOO_MANY -> R.string.too_many
        e.needsTerms -> R.string.update_app // newer terms than this app knows
        e.codeFor("token") == "account_banned" -> R.string.account_banned
        e.codeFor("group") == "code_unknown" -> R.string.code_unknown
        e.codeFor("group") == "group_full" -> R.string.join_full
        else -> null
    }
}

@Composable
fun rememberTask(): Task {
    val scope = rememberCoroutineScope()
    return remember(scope) { Task(scope) }
}

@Composable
fun TaskError(task: Task, modifier: Modifier = Modifier) {
    task.error?.let {
        Text(stringResource(it), modifier.fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = palette.alert, textAlign = TextAlign.Center)
    }
}

/** A button that explains what it does and asks once more, because it can't simply be undone. */
@Composable
fun AskFirst(label: String, question: String, yes: String, modifier: Modifier = Modifier, @StringRes failed: Int = R.string.action_failed, onYes: suspend () -> Unit) {
    val task = rememberTask()
    var asking by remember { mutableStateOf(false) }
    if (!asking) {
        Pill({ asking = true }, modifier.fillMaxWidth(), ink = palette.alert) { Text(label, textAlign = TextAlign.Center) }
        return
    }
    Card(modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text(question, style = MaterialTheme.typography.bodyLarge, color = palette.text)
            TaskError(task)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Pill({ asking = false }, Modifier.weight(1f), enabled = !task.busy) { Text(stringResource(R.string.cancel), maxLines = 1) }
                Pill({ task.run(failed) { onYes(); asking = false } }, Modifier.weight(1f), enabled = !task.busy, color = palette.alert, ink = palette.background) {
                    Text(if (task.busy) stringResource(R.string.one_moment) else yes, maxLines = 1)
                }
            }
        }
    }
}
