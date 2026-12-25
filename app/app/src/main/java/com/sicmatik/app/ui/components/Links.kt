package com.sicmatik.app.ui.components

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.sicmatik.app.BuildConfig
import com.sicmatik.app.ui.theme.palette

/** Pages on our website. */
object Pages {
    const val TERMS = "/terms"
    const val PRIVACY = "/privacy"
}

/** Opens one of [Pages] in the browser. */
@Composable
fun PageLink(label: String, page: String, modifier: Modifier = Modifier) {
    val uris = LocalUriHandler.current
    Text(
        label,
        modifier.squishy {
            try {
                uris.openUri(BuildConfig.SERVER + page)
            } catch (_: IllegalArgumentException) {
                // a phone without a browser
            }
        }.semantics { role = Role.Button }.heightIn(min = 48.dp).wrapContentHeight().padding(horizontal = 6.dp),
        style = MaterialTheme.typography.bodyLarge.copy(textDecoration = TextDecoration.Underline), color = palette.text,
    )
}
