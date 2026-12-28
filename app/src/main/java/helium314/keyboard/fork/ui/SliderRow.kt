// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import androidx.core.content.edit
import helium314.keyboard.latin.R
import helium314.keyboard.latin.settings.Settings
import helium314.keyboard.latin.settings.createPrefKeyForBooleanSettings
import helium314.keyboard.latin.settings.findIndexOfDefaultSetting
import helium314.keyboard.latin.utils.FoldableUtils
import helium314.keyboard.latin.utils.prefs
import kotlin.math.roundToInt

/**
 * Fork: a setting with its slider in the page. It saves when you let go and not on the way there, because a saved
 * setting reloads the keyboard.
 */
@Composable
fun SliderRow(
    name: String,
    saved: Float,
    default: Float,
    range: ClosedFloatingPointRange<Float>,
    description: @Composable (Float) -> String,
    onSave: (Float) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier,
    steps: Int = 0,
    /** the value can only be a whole number, otherwise it is saved in hundredths */
    whole: Boolean = false,
    /** another button in the row, name and action */
    more: Pair<String, () -> Unit>? = null,
) {
    // starts again from the saved value when that changes in another way
    var position by remember(saved) { mutableFloatStateOf(saved) }
    val value = snap(position, whole)
    val text = description(value)
    Column(modifier.fillMaxWidth().padding(start = ForkUi.RowPadding, end = ForkUi.RowPadding, top = 14.dp, bottom = 6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(text, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        }
        Slider(
            value = position.coerceIn(range),
            onValueChange = { position = it },
            onValueChangeFinished = { if (value != snap(saved, whole)) onSave(value) },
            modifier = Modifier.semantics { contentDescription = name; stateDescription = text },
            valueRange = range,
            steps = steps,
        )
        val canReset = value != snap(default, whole)
        if (canReset || more != null) Row(Modifier.fillMaxWidth(), Arrangement.End) {
            if (canReset) TextButton({ position = default; onReset() }) { Text(stringResource(R.string.button_default)) }
            more?.let { (label, action) -> TextButton(action) { Text(label) } }
        }
    }
}

private fun snap(value: Float, whole: Boolean) = if (whole) value.roundToInt().toFloat() else (value * 100).roundToInt() / 100f

/**
 * Fork: a size with its own value for landscape, for a split keyboard and for a folded phone. The slider is for how the
 * phone is held right now, so its effect shows at once. [openAll] opens upstream's window with all of them.
 */
@Composable
fun ScaleSliderRow(
    name: String,
    baseKey: String,
    dimensions: List<String>,
    defaults: Array<Float>,
    range: ClosedFloatingPointRange<Float>,
    description: (Float) -> String,
    onDone: () -> Unit,
    openAll: () -> Unit,
) {
    val prefs = LocalContext.current.prefs()
    val landscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    val now = mapOf(
        stringResource(R.string.landscape) to landscape,
        stringResource(R.string.split) to (Settings.getValues()?.mIsSplitKeyboardEnabled == true),
        stringResource(R.string.folded) to FoldableUtils.isFolded,
    )
    val active = dimensions.filter { now[it] == true }
    val index = findIndexOfDefaultSetting(*dimensions.map { it in active }.toBooleanArray())
    val key = createPrefKeyForBooleanSettings(baseKey, index, dimensions.size)
    SliderRow(
        name = if (active.isEmpty()) name else "$name (${active.joinToString(", ")})",
        saved = prefs.getFloat(key, defaults[index]),
        default = defaults[index],
        range = range,
        description = { description(it) },
        onSave = { prefs.edit { putFloat(key, it) }; onDone() },
        onReset = { prefs.edit { remove(key) }; onDone() },
        more = stringResource(if (landscape) R.string.fork_portrait else R.string.landscape) to openAll,
    )
}
