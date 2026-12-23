package com.sicmatik.app.ui.profile

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.sicmatik.app.R
import com.sicmatik.app.ui.components.AskFirst
import com.sicmatik.app.ui.components.Card
import com.sicmatik.app.ui.components.PageLink
import com.sicmatik.app.ui.components.Pages
import com.sicmatik.app.ui.components.Pill
import com.sicmatik.app.ui.components.TaskError
import com.sicmatik.app.ui.components.rememberTask
import com.sicmatik.app.ui.theme.palette
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What happens to your data, and the ways out. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AccountSettings(onData: suspend () -> ByteArray, onSignOut: suspend () -> Unit, onDelete: suspend () -> Unit) {
    val context = LocalContext.current
    val task = rememberTask()
    var saved by remember { mutableStateOf(false) }
    suspend fun saveTo(file: Uri) {
        val data = onData()
        withContext(Dispatchers.IO) { (context.contentResolver.openOutputStream(file) ?: throw IOException("can't write there")).use { it.write(data) } }
        saved = true
    }
    val choose = rememberLauncherForActivityResult(CreateDocument("application/json")) { file -> if (file != null) task.run { saveTo(file) } }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.account), style = MaterialTheme.typography.titleLarge, color = palette.text)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    PageLink(stringResource(R.string.privacy), Pages.PRIVACY)
                    PageLink(stringResource(R.string.terms), Pages.TERMS)
                }
                Pill({ saved = false; choose.launch("sicismatik.json") }, Modifier.fillMaxWidth(), enabled = !task.busy) {
                    Text(stringResource(if (task.busy) R.string.one_moment else if (saved) R.string.data_saved else R.string.download_data))
                }
                TaskError(task)
            }
        }
        AskFirst(
            stringResource(R.string.sign_out), stringResource(R.string.sign_out_question), stringResource(R.string.sign_out),
            failed = R.string.sign_out_failed, onYes = onSignOut,
        )
        AskFirst(stringResource(R.string.delete_account), stringResource(R.string.delete_account_question), stringResource(R.string.delete), onYes = onDelete)
    }
}
