// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.CloseIcon
import helium314.keyboard.settings.contentTextDirectionStyle

/**
 * Fork: a card to try the keyboard in without leaving the settings. The first page shows it with its title. On the
 * Appearance page it is only the text field and stays above the list, so a change shows while you make it.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TryKeyboardCard(modifier: Modifier = Modifier, withTitle: Boolean = true) {
    var text by rememberSaveable { mutableStateOf("") }
    Surface(
        modifier = modifier.fillMaxWidth().padding(horizontal = ForkUi.ScreenPadding, vertical = 8.dp),
        shape = MaterialTheme.shapes.extraLarge, // 28 dp
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        Column(Modifier.padding(if (withTitle) 20.dp else 8.dp)) {
            if (withTitle) Text(
                stringResource(R.string.fork_try_title),
                Modifier.padding(start = 4.dp, bottom = 16.dp),
                style = MaterialTheme.typography.headlineSmallEmphasized,
            )
            TextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodyLarge.merge(contentTextDirectionStyle),
                placeholder = { Text(stringResource(R.string.fork_try_hint)) },
                trailingIcon = if (text.isEmpty()) null else { { IconButton({ text = "" }) { CloseIcon(R.string.fork_emoji_search_clear) } } },
                maxLines = if (withTitle) 4 else 1,
                shape = if (withTitle) MaterialTheme.shapes.extraLarge else CircleShape,
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                ),
            )
        }
    }
}
