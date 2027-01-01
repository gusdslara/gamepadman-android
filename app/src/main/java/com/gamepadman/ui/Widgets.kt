package com.gamepadman.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gamepadman.R
import kotlin.math.roundToInt

/** Every screen: top bar with the title (and a way back), content inset for bars and cutouts. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PadScreen(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        title, Modifier.semantics { heading() },
                        fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    if (onBack != null) IconButton(onBack) { Icon(painterResource(R.drawable.ic_arrow_left), "Back") }
                },
                actions = actions,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = cs.background, scrolledContainerColor = cs.background),
                windowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            )
        },
        containerColor = cs.background,
        contentWindowInsets = WindowInsets.safeDrawing,
        content = content,
    )
}

/** Scaffold insets plus the screen margin, for a scrolling list. */
@Composable
fun PaddingValues.withMargin(): PaddingValues {
    val dir = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(dir) + 16.dp, end = calculateEndPadding(dir) + 16.dp,
        top = calculateTopPadding() + 4.dp, bottom = calculateBottomPadding() + 24.dp,
    )
}

/** Compact action at the end of a row. Always a 48dp target. */
@Composable
fun RowAction(label: String, enabled: Boolean = true, primary: Boolean = false, onClick: () -> Unit) {
    val m = Modifier.heightIn(min = 48.dp)
    val pad = PaddingValues(horizontal = 16.dp)
    if (primary) Button(onClick, m, enabled = enabled, contentPadding = pad) { Text(label, maxLines = 1) }
    else FilledTonalButton(onClick, m, enabled = enabled, contentPadding = pad) { Text(label, maxLines = 1) }
}

/** A message that needs room: errors, progress, what to do next. Optionally one action. */
@Composable
fun Notice(text: String, tone: Tone, title: String? = null, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (tone) {
        Tone.OK -> cs.primaryContainer to cs.onPrimaryContainer
        Tone.WARN -> warnContainer() to onWarnContainer()
        Tone.ERROR -> cs.errorContainer to cs.onErrorContainer
        Tone.IDLE -> cs.surfaceContainerHighest to cs.onSurface
    }
    Row(
        Modifier.fillMaxWidth().background(bg, RoundedCornerShape(16.dp)).padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 8.dp)
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(vertical = 4.dp)) {
            if (title != null) Text(title, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Text(text, color = fg, style = MaterialTheme.typography.bodyMedium)
        }
        if (actionLabel != null && onAction != null) {
            TextButton(onAction, Modifier.heightIn(min = 48.dp)) { Text(actionLabel, color = fg, fontWeight = FontWeight.SemiBold) }
        } else Spacer(Modifier.width(8.dp))
    }
}

/** A row that opens another screen: icon, title, current value, chevron. */
@Composable
fun NavRow(@DrawableRes icon: Int, title: String, value: String?, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick).heightIn(min = 60.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, Modifier.size(22.dp), tint = cs.onSurfaceVariant)
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (value != null) Text(value, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(20.dp), tint = cs.onSurfaceVariant)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> Segments(label: String, options: List<Pair<T, String>>, value: T, onPick: (T) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        // With large text the words no longer fit side by side: same choice as a list, nothing cut.
        if (LocalDensity.current.fontScale > 1.15f) {
            Column { options.forEach { (v, name) -> ChoiceRow(name, null, v == value) { onPick(v) } } }
        } else SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            options.forEachIndexed { i, (v, name) ->
                SegmentedButton(
                    selected = v == value, onClick = { onPick(v) }, shape = SegmentedButtonDefaults.itemShape(i, options.size),
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
        }
    }
}

@Composable
fun LabeledSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, display: String, onCommit: (Float) -> Unit) {
    var v by remember(value) { mutableFloatStateOf(value) }
    val shown = if (v == value) display else "${(v * 100).roundToInt()}%"
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(shown, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = v, onValueChange = { v = it }, valueRange = range, onValueChangeFinished = { onCommit(v) },
            modifier = Modifier.semantics { contentDescription = label; stateDescription = shown },
        )
    }
}
