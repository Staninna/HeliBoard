// SPDX-License-Identifier: GPL-3.0-only
package helium314.keyboard.fork.ui

import android.graphics.drawable.VectorDrawable
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Shape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwitchColors
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import helium314.keyboard.latin.R
import helium314.keyboard.settings.IconOrImage

/**
 * Fork: the settings look of Android 16 and 17 (Material 3 Expressive). Each group of settings is one rounded
 * card made of segments; screens sit on a tinted background.
 */
object ForkUi {
    /** distance of cards from the screen edges */
    val ScreenPadding = 16.dp
    /** padding inside a row; category titles use the same so they line up with the row content */
    val RowPadding = 16.dp
    val IconContainerSize = 40.dp

    /** true while inside a card: rows then leave the background to the card */
    val LocalInGroup = compositionLocalOf { false }

    /** Card color, a step away from the screen. */
    val cardColor @Composable get() = MaterialTheme.colorScheme.surfaceContainer
}

/**
 * Splits upstream's flat settings list into groups: an Int is a category title and starts a group,
 * anything else is a setting key, null for a setting that is hidden right now.
 */
fun settingGroups(settings: List<Any?>): List<Pair<Int?, List<Any?>>> {
    val groups = mutableListOf<Pair<Int?, MutableList<Any?>>>()
    for (item in settings) {
        if (item is Int) groups.add(item to mutableListOf())
        else (groups.lastOrNull() ?: (null to mutableListOf<Any?>()).also { groups.add(it) }).second.add(item)
    }
    return groups
}

/** Title above a group of settings, lined up with the content of the rows below. */
@Composable
fun GroupTitle(title: String, modifier: Modifier = Modifier) {
    Text(
        text = title,
        modifier = modifier.padding(
            start = ForkUi.ScreenPadding + ForkUi.RowPadding, end = ForkUi.ScreenPadding + ForkUi.RowPadding,
            top = 24.dp, bottom = 8.dp
        ),
        color = MaterialTheme.colorScheme.primary,
        style = MaterialTheme.typography.labelLarge,
    )
}

/**
 * One rounded card holding [items] as segments: large outer corners, small inner ones and a small gap,
 * like the settings app. Null items are left out; items appear and disappear animated.
 */
@Composable
fun SettingsGroup(items: List<Pair<Any, (@Composable () -> Unit)?>>, modifier: Modifier = Modifier) {
    val visible = items.filter { it.second != null }
    Column(
        modifier.fillMaxWidth().padding(horizontal = ForkUi.ScreenPadding),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        items.forEach { (key, content) ->
            AnimatedVisibility(visible = content != null) {
                if (content != null) {
                    val index = visible.indexOfFirst { it.first == key }
                    GroupSegment(index, visible.size) { content() }
                }
            }
        }
    }
}

/**
 * A single segment at [index] of [count]; also used by screens that build their own groups. All its corners go to 16 dp
 * while you press it.
 */
@Composable
fun GroupSegment(index: Int, count: Int, content: @Composable () -> Unit) {
    val presses = remember { MutableInteractionSource() }
    val pressed by presses.collectIsPressedAsState()
    val spring = MaterialTheme.motionScheme.fastSpatialSpec<Dp>()
    val top by animateDpAsState(if (pressed) PRESSED_CORNER else corner(index == 0), spring, label = "top corners")
    val bottom by animateDpAsState(if (pressed) PRESSED_CORNER else corner(index == count - 1), spring, label = "bottom corners")
    val shape = RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
    Box(Modifier.fillMaxWidth().clip(shape).background(ForkUi.cardColor)) {
        CompositionLocalProvider(ForkUi.LocalInGroup provides true, LocalRowPresses provides presses) { content() }
    }
}

private val PRESSED_CORNER = 16.dp
private fun corner(isOuter: Boolean) = if (isOuter) 24.dp else 4.dp

/** where a row reports that it is pressed, so its segment can change shape; null outside a group */
private val LocalRowPresses = compositionLocalOf<MutableInteractionSource?> { null }

/** A click on a whole row. */
@Composable
fun Modifier.rowClickable(onClick: () -> Unit): Modifier = clickable(LocalRowPresses.current, LocalIndication.current, onClick = onClick)

/** Shape of segment [index] of [count]: 24 dp outer corners and 4 dp inner ones, as in Android 16 settings. */
fun segmentShape(index: Int, count: Int): Shape {
    val top = corner(index == 0)
    val bottom = corner(index == count - 1)
    return RoundedCornerShape(topStart = top, topEnd = top, bottomStart = bottom, bottomEnd = bottom)
}

/** Convenience for a card of fixed rows. */
@Composable
fun SettingsGroup(vararg rows: (@Composable () -> Unit)?, modifier: Modifier = Modifier) =
    SettingsGroup(rows.mapIndexed { i, row -> i to row }, modifier)

/** Settings icons each have a shape and one of the wallpaper's colors; images (like user icons) are shown as they are. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsIcon(@DrawableRes icon: Int, name: String?) {
    val drawable = ContextCompat.getDrawable(LocalContext.current, icon)
    if (drawable !is VectorDrawable) {
        IconOrImage(icon, name, 40)
        return
    }
    val (shape, color) = iconFaces[icon] ?: (MaterialShapes.Circle to 0)
    val scheme = MaterialTheme.colorScheme
    val (ground, ink) = when (color) {
        1 -> scheme.tertiaryContainer to scheme.onTertiaryContainer
        2 -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.primaryContainer to scheme.onPrimaryContainer
    }
    Box(Modifier.size(ForkUi.IconContainerSize).background(ground, shape.toShape()), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), name, Modifier.size(22.dp), tint = ink)
    }
}

/** The icons of the first page, each with its shape and color. Rows next to each other differ in both. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val iconFaces = mapOf(
    R.drawable.ic_settings_languages to (MaterialShapes.Cookie9Sided to 0),
    R.drawable.ic_settings_preferences to (MaterialShapes.Cookie4Sided to 1),
    R.drawable.ic_settings_appearance to (MaterialShapes.Sunny to 0),
    R.drawable.ic_fork_toolbar to (MaterialShapes.Slanted to 2),
    R.drawable.ic_settings_gesture to (MaterialShapes.Cookie6Sided to 1),
    R.drawable.ic_settings_correction to (MaterialShapes.Cookie12Sided to 0),
    R.drawable.ic_settings_layout to (MaterialShapes.Square to 2),
    R.drawable.ic_dictionary to (MaterialShapes.Cookie7Sided to 1),
    R.drawable.ic_fork_rewrite to (MaterialShapes.Clover8Leaf to 0),
    R.drawable.ic_fork_translate to (MaterialShapes.Pentagon to 2),
    R.drawable.ic_settings_advanced to (MaterialShapes.Gem to 1),
    R.drawable.ic_settings_about to (MaterialShapes.Circle to 0),
)

/** Switch with the check and close thumb icons of Android 16 and later. */
@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    colors: SwitchColors = SwitchDefaults.colors(),
) {
    androidx.compose.material3.Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        colors = colors,
        thumbContent = {
            Icon(
                painterResource(if (checked) R.drawable.ic_fork_check else R.drawable.ic_fork_close),
                contentDescription = null,
                modifier = Modifier.size(SwitchDefaults.IconSize),
            )
        },
    )
}
