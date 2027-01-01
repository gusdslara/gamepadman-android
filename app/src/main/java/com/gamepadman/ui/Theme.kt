package com.gamepadman.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics

private val Dark = darkColorScheme(
    primary = Color(0xFFA3E635),
    onPrimary = Color(0xFF13200A),
    primaryContainer = Color(0xFF2B3A16),
    onPrimaryContainer = Color(0xFFD9F99D),
    secondary = Color(0xFF9AA3AE),
    onSecondary = Color(0xFF101215),
    secondaryContainer = Color(0xFF262B33),
    onSecondaryContainer = Color(0xFFE6E9ED),
    background = Color(0xFF0E1013),
    onBackground = Color(0xFFE8EBEF),
    surface = Color(0xFF0E1013),
    onSurface = Color(0xFFE8EBEF),
    surfaceVariant = Color(0xFF1E2228),
    onSurfaceVariant = Color(0xFFA2AAB5),
    surfaceContainer = Color(0xFF16191E),
    surfaceContainerHigh = Color(0xFF1C2026),
    surfaceContainerHighest = Color(0xFF242930),
    outline = Color(0xFF3A414B),
    outlineVariant = Color(0xFF2A3038),
    error = Color(0xFFF87171),
    onError = Color(0xFF2B0A0A),
    errorContainer = Color(0xFF3B1517),
    onErrorContainer = Color(0xFFFECACA),
)

private val Light = lightColorScheme(
    primary = Color(0xFF3F6212),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE3F5C4),
    onPrimaryContainer = Color(0xFF1A2E05),
    secondary = Color(0xFF55606C),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE5E8EC),
    onSecondaryContainer = Color(0xFF1B1F24),
    background = Color(0xFFF5F6F8),
    onBackground = Color(0xFF15181C),
    surface = Color(0xFFF5F6F8),
    onSurface = Color(0xFF15181C),
    surfaceVariant = Color(0xFFE6E9ED),
    onSurfaceVariant = Color(0xFF4F5863),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF0F2F4),
    surfaceContainerHighest = Color(0xFFE8EBEE),
    outline = Color(0xFFC3C9D0),
    outlineVariant = Color(0xFFDDE1E6),
    error = Color(0xFFC0262D),
    onError = Color.White,
    errorContainer = Color(0xFFFDE2E3),
    onErrorContainer = Color(0xFF5A0B10),
)

/** Amber for "needs attention": readable as an icon on both themes (3:1 or better). */
@Composable
fun warnColor(): Color = if (isSystemInDarkTheme()) Color(0xFFEAB308) else Color(0xFFA16207)

@Composable
fun warnContainer(): Color = if (isSystemInDarkTheme()) Color(0xFF3A3008) else Color(0xFFFBF0CC)

@Composable
fun onWarnContainer(): Color = if (isSystemInDarkTheme()) Color(0xFFFDE68A) else Color(0xFF713F12)

@Composable
fun PadTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, content = content)
}

@Composable
fun Section(title: String, @DrawableRes icon: Int, subtitle: String? = null, content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.semantics(mergeDescendants = true) { heading() }, verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(36.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(painterResource(icon), null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (subtitle != null) {
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            content()
        }
    }
}

@Composable
fun StatusPill(text: String, tone: Tone, modifier: Modifier = Modifier) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when (tone) {
        Tone.OK -> cs.primaryContainer to cs.onPrimaryContainer
        Tone.WARN -> warnContainer() to onWarnContainer()
        Tone.ERROR -> cs.errorContainer to cs.onErrorContainer
        Tone.IDLE -> cs.surfaceVariant to cs.onSurfaceVariant
    }
    Row(
        // one node for TalkBack: "Status: Active"
        modifier.background(bg, RoundedCornerShape(16.dp)).padding(horizontal = 12.dp, vertical = 6.dp)
            .clearAndSetSemantics { contentDescription = "Status: $text" },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(fg, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(text, color = fg, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Medium)
    }
}

/** One setup requirement row: state icon, text and an optional action. */
@Composable
fun CheckRow(done: Boolean, title: String, detail: String, optional: Boolean = false, action: @Composable RowScope.() -> Unit = {}) {
    val cs = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(
            painterResource(if (done) com.gamepadman.R.drawable.ic_circle_check else com.gamepadman.R.drawable.ic_circle_alert),
            contentDescription = if (done) "Done" else if (optional) "Recommended" else "Needed",
            tint = if (done) cs.primary else if (optional) cs.onSurfaceVariant else warnColor(),
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
        }
        Spacer(Modifier.width(8.dp))
        action()
    }
}

@Composable
fun SwitchRow(title: String, detail: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

/** One option of a list where exactly one is chosen. */
@Composable
fun ChoiceRow(title: String, detail: String?, selected: Boolean, enabled: Boolean = true, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected = selected, enabled = enabled, role = Role.RadioButton, onClick = onSelect),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null, enabled = enabled)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** A labelled value that opens a menu. */
@Composable
fun <T> MenuRow(title: String, detail: String?, value: T, options: List<T>, name: (T) -> String, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Box {
            OutlinedButton({ open = true }, Modifier.heightIn(min = 48.dp).widthIn(max = 200.dp)) {
                Text(name(value), Modifier.weight(1f, fill = false), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(6.dp))
                Icon(painterResource(com.gamepadman.R.drawable.ic_chevron_down), null, Modifier.size(16.dp))
            }
            DropdownMenu(open, { open = false }) {
                options.forEach { o -> DropdownMenuItem(text = { Text(name(o)) }, onClick = { open = false; onPick(o) }) }
            }
        }
    }
}
