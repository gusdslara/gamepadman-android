package com.gamepadman.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gamepadman.R
import com.gamepadman.core.Identity
import com.gamepadman.core.VirtualPad
import com.gamepadman.layout.Ctl
import com.gamepadman.layout.LookMode
import com.gamepadman.layout.PadProfile
import com.gamepadman.layout.PadStyle
import com.gamepadman.layout.StickMode
import com.gamepadman.layout.Store
import com.gamepadman.service.PadService
import com.gamepadman.service.VolumeKeysService
import kotlin.math.roundToInt

/**
 * Profile and settings. The profile picker stays on top; the settings are split in short tabs
 * instead of one long list.
 */
class SettingsActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val first = intent.getIntExtra(EXTRA_TAB, TAB_LAYOUT).coerceIn(0, TABS.lastIndex)
        setContent { PadTheme { SettingsScreen(resumeTick.intValue, first) } }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue++
        PadService.front = Front.APP // the overlay steps aside, or it would cover these controls
    }

    override fun onPause() {
        super.onPause()
        PadService.front = Front.OTHER
    }

    companion object {
        const val TAB_LAYOUT = 0
        const val TAB_STICKS = 1
        const val TAB_BUTTONS = 2
        const val TAB_OVERLAY = 3
        val TABS = listOf("Layout", "Sticks", "Buttons", "Overlay")
        private const val EXTRA_TAB = "tab"

        fun intent(ctx: Context, tab: Int): Intent = Intent(ctx, SettingsActivity::class.java).putExtra(EXTRA_TAB, tab)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
private fun SettingsScreen(tick: Int, firstTab: Int) {
    val ctx = LocalContext.current
    val version = storeVersion()
    val profile = remember(version, tick) { Store.active() }
    val names = remember(version, tick) { Store.profileNames() }
    var tab by rememberSaveable { mutableIntStateOf(firstTab) }
    val cs = MaterialTheme.colorScheme

    fun update(block: PadProfile.() -> Unit) {
        val p = Store.active(); p.block(); Store.saveProfile(p)
    }

    PadScreen("Profile & settings", onBack = { ctx.finishActivity() }) { inner ->
        // The top inset stays outside the list, or the tabs would stick behind the title bar.
        val dir = LocalLayoutDirection.current
        LazyColumn(
            Modifier.fillMaxSize().padding(top = inner.calculateTopPadding()),
            contentPadding = PaddingValues(
                start = inner.calculateStartPadding(dir), end = inner.calculateEndPadding(dir), bottom = inner.calculateBottomPadding(),
            ),
        ) {
            item { ProfileBar(profile, names) }
            stickyHeader {
                PrimaryTabRow(tab, containerColor = cs.background) {
                    SettingsActivity.TABS.forEachIndexed { i, name ->
                        // own content: the stock tab keeps 16dp at each side, which cuts the words at large font sizes
                        Tab(
                            selected = tab == i, onClick = { tab = i }, modifier = Modifier.heightIn(min = 48.dp),
                            unselectedContentColor = cs.onSurfaceVariant,
                        ) {
                            Text(
                                name, Modifier.padding(horizontal = 2.dp, vertical = 14.dp),
                                style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (tab) {
                        SettingsActivity.TAB_LAYOUT -> LayoutTab(profile, ::update)
                        SettingsActivity.TAB_STICKS -> SticksTab(profile, ::update)
                        SettingsActivity.TAB_BUTTONS -> ButtonsTab(profile, tick, ::update)
                        else -> OverlayTab()
                    }
                    Spacer(Modifier.heightIn(min = 16.dp))
                }
            }
        }
    }
}

/** Which profile is being changed, and what can be done to the profile itself. */
@Composable
private fun ProfileBar(profile: PadProfile, names: List<String>) {
    var pick by remember { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf<String?>(null) } // "new" | "rename" | "delete"

    Column(Modifier.padding(start = 16.dp, end = 4.dp, bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) {
                OutlinedButton(
                    { pick = true },
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = "Profile: ${profile.name}. Change profile" },
                ) {
                    Text(profile.name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Icon(painterResource(R.drawable.ic_chevron_down), null, Modifier.size(18.dp))
                }
                DropdownMenu(pick, { pick = false }) {
                    names.forEach { n -> DropdownMenuItem(text = { Text(n) }, onClick = { Store.setActive(n); pick = false }) }
                }
            }
            Box {
                IconButton({ more = true }) { Icon(painterResource(R.drawable.ic_ellipsis_vertical), "Profile actions") }
                DropdownMenu(more, { more = false }) {
                    DropdownMenuItem(text = { Text("New profile") }, onClick = { more = false; dialog = "new" })
                    DropdownMenuItem(text = { Text("Copy this profile") }, onClick = { more = false; Store.createProfile("${profile.name} copy", profile) })
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { more = false; dialog = "rename" })
                    DropdownMenuItem(text = { Text("Delete") }, enabled = names.size > 1, onClick = { more = false; dialog = "delete" })
                }
            }
        }
        Text(
            "Layouts and settings are saved per profile", Modifier.padding(top = 4.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    when (dialog) {
        "new", "rename" -> NameDialog(
            title = if (dialog == "new") "New profile" else "Rename profile",
            initial = if (dialog == "new") "" else profile.name,
            onDismiss = { dialog = null },
        ) { name ->
            if (dialog == "new") Store.createProfile(name) else Store.renameProfile(profile.name, name)
            dialog = null
        }
        "delete" -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text("Delete “${profile.name}”?") },
            text = { Text("Its layout and settings will be removed. This cannot be undone.") },
            confirmButton = { TextButton({ Store.deleteProfile(profile.name); dialog = null }) { Text("Delete") } },
            dismissButton = { TextButton({ dialog = null }) { Text("Cancel") } },
        )
    }
}

private fun pct(v: Float) = "${(v * 100).roundToInt()}%"

@Composable
private fun Hint(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun LayoutTab(profile: PadProfile, update: (PadProfile.() -> Unit) -> Unit) {
    val ctx = LocalContext.current
    Segments("Buttons", PadStyle.entries.map { it to it.label }, profile.style) { update { style = it } }
    LabeledSlider("Size", profile.scale, 0.6f..1.5f, pct(profile.scale)) { update { scale = it } }
    LabeledSlider("Opacity", profile.opacity, 0.15f..1f, pct(profile.opacity)) { update { opacity = it } }
    FilledTonalButton({ ctx.startActivity(Intent(ctx, EditorActivity::class.java)) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Icon(painterResource(R.drawable.ic_pencil), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Edit layout")
    }
    Hint("Move, resize, hide or restyle each control. While playing, long-press the floating switch to edit over the game.")
    TextButton({ update { resetLayout() } }, Modifier.heightIn(min = 48.dp)) { Text("Restore the default ${profile.style.label} layout") }
}

@Composable
private fun SticksTab(profile: PadProfile, update: (PadProfile.() -> Unit) -> Unit) {
    Segments("Camera / right stick", listOf(LookMode.SWIPE to "Swipe anywhere", LookMode.STICK to "On-screen stick"), profile.lookMode) {
        update { lookMode = it }
    }
    if (profile.lookMode == LookMode.SWIPE) {
        Hint("Drag any part of the screen without a button to aim, like a touchpad.")
        LabeledSlider("Swipe sensitivity", profile.lookSensitivity, 0.3f..3f, pct(profile.lookSensitivity)) {
            update { lookSensitivity = it }
        }
        LabeledSlider("Skip the game's dead zone", profile.lookAntiDeadzone, 0f..0.35f, pct(profile.lookAntiDeadzone)) {
            update { lookAntiDeadzone = it }
        }
        Hint("Raise it if small swipes do nothing in your game; lower it if the camera jumps.")
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    LabeledSlider("Stick dead zone", profile.deadzone, 0f..0.4f, pct(profile.deadzone)) { update { deadzone = it } }
    SwitchRow("Floating sticks", "Stick center follows where your thumb lands", profile.stickMode == StickMode.FLOATING) {
        update { stickMode = if (it) StickMode.FLOATING else StickMode.FIXED }
    }
    SwitchRow("D-pad diagonals", null, profile.dpadDiagonals) { update { dpadDiagonals = it } }
}

@Composable
private fun ButtonsTab(profile: PadProfile, tick: Int, update: (PadProfile.() -> Unit) -> Unit) {
    SwitchRow("Slide between buttons", "Drag your thumb from A to B without lifting", profile.slideButtons) { update { slideButtons = it } }
    SwitchRow("Vibrate on press", null, profile.haptics) { update { haptics = it } }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    val keys = listOf<Ctl?>(null) + Ctl.pressable
    val keyName: (Ctl?) -> String = { it?.labelIn(profile.style) ?: "Volume" }
    MenuRow("Volume up button", null, profile.volumeUp, keys, keyName) { update { volumeUp = it } }
    MenuRow("Volume down button", null, profile.volumeDown, keys, keyName) { update { volumeDown = it } }
    if (profile.volumeUp != null || profile.volumeDown != null) {
        val ctx = LocalContext.current
        var asked by remember { mutableIntStateOf(0) }
        val on = remember(tick, asked) { VolumeKeysService.isEnabled(ctx) }
        CheckRow(
            on, "Volume buttons over games",
            if (on) "Ready." else Requirement.VOLUME_KEYS.detail,
        ) {
            if (!on) RowAction(Requirement.VOLUME_KEYS.fixLabel) { VolumeKeysService.enable(ctx); asked++ }
        }
    } else {
        Hint("Pick a button to press it with a volume key while the controls are on screen.")
    }
}

/** Not per profile: how the overlay shows up on this phone. */
@Composable
private fun OverlayTab() {
    val ctx = LocalContext.current
    Hint("These apply to the on-screen controller, whatever the profile.")
    var id by remember { mutableStateOf(Store.identity) }
    Column {
        MenuRow("Controller type", "What games on this phone think is connected", id, Identity.entries, { shortName(it.label) }) {
            id = it; Store.identity = it
            if (PadService.state.value.overlay) VirtualPad.restartDevice()
        }
        Hint(
            when (id) {
                Identity.XBOX_360 -> "The most compatible. Change it only if a game does not detect the controller."
                Identity.DUALSENSE, Identity.DUALSHOCK4 -> "Games with PlayStation support show ✕ ○ □ △ on screen."
                else -> "If a game does not react, go back to Xbox 360."
            },
        )
    }
    var bubble by remember { mutableStateOf(Store.showBubble) }
    SwitchRow("Floating on/off switch", "Turns the controls off over the game, so you can touch the game itself", bubble) { bubble = it; Store.showBubble = it }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ ctx.startActivity(Intent(ctx, ActivationActivity::class.java)) }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Activation") }
        OutlinedButton({ ctx.startActivity(Intent(ctx, TesterActivity::class.java)) }, Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Test input") }
    }
}

@Composable
private fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it.take(40) }, singleLine = true, label = { Text("Name") }) },
        confirmButton = { TextButton({ onConfirm(text) }, enabled = text.isNotBlank()) { Text("Save") } },
        dismissButton = { TextButton(onDismiss) { Text("Cancel") } },
    )
}
