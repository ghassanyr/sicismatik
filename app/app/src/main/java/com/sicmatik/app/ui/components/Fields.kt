package com.sicmatik.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.sicmatik.app.ui.theme.CardShape
import com.sicmatik.app.ui.theme.palette

/** One line of text in the middle of a card. */
@Composable
fun LineField(
    value: String,
    hint: String,
    onValue: (String) -> Unit,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.headlineMedium,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
) {
    BasicTextField(
        value, onValue,
        singleLine = true,
        textStyle = style.copy(color = palette.text, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(palette.text),
        keyboardOptions = keyboard,
        modifier = modifier.fillMaxWidth().clip(CardShape).background(palette.card).padding(18.dp),
        decorationBox = { field ->
            Box(contentAlignment = Alignment.Center) {
                if (value.isEmpty()) Text(hint, style = style, color = palette.faint)
                field()
            }
        },
    )
}

/** Room for a few sentences, or for one line that starts on the left. */
@Composable
fun TextArea(value: String, hint: String, singleLine: Boolean = false, onValue: (String) -> Unit) {
    BasicTextField(
        value, onValue,
        singleLine = singleLine,
        textStyle = MaterialTheme.typography.bodyLarge.copy(color = palette.text),
        cursorBrush = SolidColor(palette.text),
        modifier = Modifier.fillMaxWidth().clip(CardShape).background(palette.card).padding(18.dp),
        decorationBox = { field ->
            if (value.isEmpty()) Text(hint, style = MaterialTheme.typography.bodyLarge, color = palette.faint)
            field()
        },
    )
}

/** What a bottom sheet holds, clear of the keyboard and the navigation bar. */
@Composable
fun SheetColumn(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp).padding(bottom = 20.dp).navigationBarsPadding().imePadding(),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp),
        content = content,
    )
}
