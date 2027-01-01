package com.gamepadman.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gamepadman.R
import com.gamepadman.adb.Activator
import com.gamepadman.bt.BtGamepad
import com.gamepadman.core.VirtualPad
import com.gamepadman.layout.Store
import com.gamepadman.service.PadService
import com.gamepadman.uhid.ShizukuBridge
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Home. The two ways to use the app sit side by side with their status and one direct action each;
 * what is still missing shows up under them only while it is missing; the rest is one tap away.
 */
class MainActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PadTheme { MainScreen(resumeTick.intValue) } }
    }

    override fun onResume() {
        super.onResume()
        ShizukuBridge.refresh()
        resumeTick.intValue++
        PadService.front = Front.APP
    }

    override fun onPause() {
        super.onPause()
        PadService.front = Front.OTHER
    }
}

private const val OVERLAY_HINT =
    "Open your game now: the controls appear there. Tap the floating switch to turn them off when you need to touch the game itself; long-press it to edit the layout."

@Composable
private fun MainScreen(tick: Int) {
    val ctx = LocalContext.current
    val pad by VirtualPad.status.collectAsState()
    val bt by BtGamepad.status.collectAsState()
    val helperAlive by Activator.helperAlive.collectAsState()
    val svc by PadService.state.collectAsState()

    var changed by remember { mutableIntStateOf(0) }
    val facts = rememberSetupFacts(tick, changed)
    val fix = rememberFixer { changed++ }
    LaunchedEffect(tick) {
        if (!VirtualPad.usingHelper) Activator.setHelperAlive(withContext(Dispatchers.IO) { Activator.probeHelper() })
    }

    val overlay = ModeLogic.overlayCard(facts, pad.toRun(svc.overlay))
    val bluetooth = ModeLogic.bluetoothCard(facts, bt.toRun(svc.bluetooth))
    val extras = ModeLogic.homeExtras(facts, overlay, bluetooth)
    var help by remember { mutableStateOf(false) }

    fun open(cls: Class<*>) = ctx.startActivity(Intent(ctx, cls))

    PadScreen("GamepadMan", onBack = null) { inner ->
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(inner.withMargin()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // measured out here: a layout that reads its width cannot sit inside the equal-height row
            BoxWithConstraints { val wide = (maxWidth - 12.dp) / 2 >= 260.dp
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                ModeCardView(
                    wide,
                    Modifier.weight(1f).fillMaxHeight(), R.drawable.ic_gamepad,
                    "On-screen controller", "Touch controls over your games", "overlay", overlay,
                    onPrimary = {
                        when (overlay.action) {
                            ModeAction.START -> PadService.send(ctx, PadService.ACTION_OVERLAY_START)
                            ModeAction.STOP -> PadService.send(ctx, PadService.ACTION_OVERLAY_STOP)
                            ModeAction.FIX -> overlay.fix?.let(fix)
                            ModeAction.PLAY, ModeAction.NONE -> Unit
                        }
                    },
                    onStop = null,
                )
                ModeCardView(
                    wide,
                    Modifier.weight(1f).fillMaxHeight(), R.drawable.ic_bluetooth,
                    "Bluetooth controller", "Gamepad for a PC, TV or tablet", "Bluetooth mode", bluetooth,
                    onPrimary = {
                        when (bluetooth.action) {
                            ModeAction.START -> PadService.send(ctx, PadService.ACTION_BT_START)
                            ModeAction.PLAY -> open(ControllerActivity::class.java)
                            ModeAction.FIX -> bluetooth.fix?.let(fix)
                            ModeAction.STOP -> PadService.send(ctx, PadService.ACTION_BT_STOP)
                            ModeAction.NONE -> Unit
                        }
                    },
                    onStop = { PadService.send(ctx, PadService.ACTION_BT_STOP) },
                )
            }
            }

            // Messages that do not fit a card: only while a mode runs or failed.
            if (svc.overlay) {
                when (overlay.tone) {
                    Tone.OK -> Notice(OVERLAY_HINT, Tone.IDLE, overlay.detail)
                    Tone.ERROR -> Notice(
                        overlay.detail ?: overlay.status, Tone.ERROR, "On-screen controller",
                        if (overlay.offerActivation) "Activate" else "Details",
                    ) { open(ActivationActivity::class.java) }
                    else -> Notice(overlay.detail ?: overlay.status, Tone.WARN, "On-screen controller")
                }
            }
            if (bluetooth.action != ModeAction.FIX && bluetooth.detail != null) {
                Notice(
                    bluetooth.detail, bluetooth.tone, "Bluetooth controller",
                    if (bt.phase == BtGamepad.Phase.READY) "How to pair" else "Details",
                ) { open(BluetoothActivity::class.java) }
            }

            if (extras.isNotEmpty()) SetupCard(extras, fix)

            ProfileCard(tick)

            Card(
                Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            ) {
                val line = @Composable { HorizontalDivider(Modifier.padding(start = 54.dp), color = MaterialTheme.colorScheme.outlineVariant) }
                val store = storeVersion()
                val identity = remember(tick, store) { shortName(Store.identity.label) }
                val kind = remember(tick, store) { Store.btKind.label }
                NavRow(R.drawable.ic_sliders, "Overlay options", "Controller type: $identity") {
                    ctx.startActivity(SettingsActivity.intent(ctx, SettingsActivity.TAB_OVERLAY))
                }
                line()
                NavRow(R.drawable.ic_bluetooth, "Bluetooth setup", "Appears as $kind. Pairing and tips") { open(BluetoothActivity::class.java) }
                line()
                NavRow(R.drawable.ic_activity, "Test input", "See what games receive") { open(TesterActivity::class.java) }
                line()
                NavRow(
                    R.drawable.ic_circle_check, "Activation",
                    when {
                        helperAlive -> "Helper running"
                        facts.activated -> "Done. The helper starts automatically when needed"
                        else -> "Not activated"
                    },
                ) { open(ActivationActivity::class.java) }
                line()
                NavRow(R.drawable.ic_circle_help, "How it works", null) { help = true }
            }
        }
    }

    if (help) HowItWorks { help = false }
}

fun shortName(identityLabel: String) = identityLabel.removeSuffix(" Controller").replace("Generic HID Gamepad", "Generic")

/**
 * One mode: what it is, how it is now, and the one thing to do next.
 * Both cards share this, so the two modes always weigh the same.
 */
@Composable
private fun ModeCardView(
    wide: Boolean,
    modifier: Modifier,
    @DrawableRes icon: Int,
    title: String,
    subtitle: String,
    /** How TalkBack names the thing the buttons act on: "Start overlay", "Stop Bluetooth mode". */
    subject: String,
    card: ModeCard,
    onPrimary: () -> Unit,
    onStop: (() -> Unit)?,
) {
    val cs = MaterialTheme.colorScheme
    val live = card.tone == Tone.OK
    Card(
        modifier,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        border = BorderStroke(1.dp, if (live) cs.primary else cs.outlineVariant),
    ) {
        run {
            Column(Modifier.fillMaxHeight().padding(12.dp)) {
                val tile = @Composable {
                    Box(
                        Modifier.size(40.dp).background(cs.primaryContainer, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center,
                    ) { Icon(painterResource(icon), null, Modifier.size(22.dp), tint = cs.onPrimaryContainer) }
                }
                val texts = @Composable {
                    Column {
                        Text(
                            title, Modifier.semantics { heading() },
                            style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold,
                        )
                        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                    }
                }
                if (wide) Row(verticalAlignment = Alignment.CenterVertically) { tile(); Spacer(Modifier.width(12.dp)); texts() }
                else { tile(); Spacer(Modifier.height(10.dp)); texts() }
                Spacer(Modifier.height(10.dp))
                StatusPill(card.status, card.tone)
                Spacer(Modifier.weight(1f).heightIn(min = 12.dp))

                val stop = card.canStop && onStop != null
                val (label, glyph) = when (card.action) {
                    ModeAction.START -> "Start" to R.drawable.ic_play
                    ModeAction.STOP -> "Stop" to R.drawable.ic_square
                    ModeAction.PLAY -> "Play" to R.drawable.ic_gamepad
                    ModeAction.FIX -> (card.fix?.fixLabel ?: "Set up") to null
                    ModeAction.NONE -> "Start" to null
                }
                val spoken = when (card.action) {
                    ModeAction.START -> "Start $subject"
                    ModeAction.STOP -> "Stop $subject"
                    ModeAction.PLAY -> "Play: open the full-screen controller"
                    ModeAction.FIX -> "${card.fix?.fixLabel}: ${card.fix?.title}"
                    ModeAction.NONE -> "Start $subject: not available on this device"
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onPrimary,
                        Modifier.weight(1f).heightIn(min = 52.dp).semantics { contentDescription = spoken },
                        enabled = card.action != ModeAction.NONE,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        colors = if (card.action == ModeAction.STOP) ButtonDefaults.buttonColors(containerColor = cs.error, contentColor = cs.onError)
                        else ButtonDefaults.buttonColors(),
                    ) {
                        // next to the Stop square there is no room for both at large font sizes
                        if (glyph != null && (wide || !stop)) {
                            Icon(painterResource(glyph), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                        }
                        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (stop) {
                        OutlinedButton(
                            onStop!!,
                            Modifier.size(52.dp).semantics { contentDescription = "Stop $subject" },
                            contentPadding = PaddingValues(0.dp),
                            shape = RoundedCornerShape(26.dp),
                            border = BorderStroke(1.dp, cs.error),
                        ) { Icon(painterResource(R.drawable.ic_square), null, Modifier.size(18.dp), tint = cs.error) }
                    }
                }
            }
        }
    }
}

/** Only exists while something is missing; each line is fixed with one tap. */
@Composable
private fun SetupCard(items: List<Requirement>, fix: (Requirement) -> Unit) {
    val cs = MaterialTheme.colorScheme
    val required = items.any { it.required }
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = cs.surfaceContainer),
        border = if (required) BorderStroke(1.dp, warnColor()) else null,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (required) "Still needed" else "Recommended",
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
            )
            items.forEach { r ->
                CheckRow(false, r.title, r.detail, optional = !r.required) {
                    RowAction(r.fixLabel, primary = r.required) { fix(r) }
                }
            }
        }
    }
}

/** Active profile, with the two things people do to it. Layout and settings apply to both modes. */
@Composable
private fun ProfileCard(tick: Int) {
    val ctx = LocalContext.current
    val version = storeVersion()
    val name = remember(version, tick) { Store.activeName() }
    val names = remember(version, tick) { Store.profileNames() }
    var menu by remember { mutableStateOf(false) }
    Card(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Profile", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(12.dp))
                Box(Modifier.weight(1f)) {
                    OutlinedButton(
                        { menu = true },
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).semantics { contentDescription = "Profile: $name. Change profile" },
                    ) {
                        Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Icon(painterResource(R.drawable.ic_chevron_down), null, Modifier.size(18.dp))
                    }
                    DropdownMenu(menu, { menu = false }) {
                        names.forEach { n -> DropdownMenuItem(text = { Text(n) }, onClick = { Store.setActive(n); menu = false }) }
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val pad = PaddingValues(horizontal = 8.dp)
                OutlinedButton(
                    { ctx.startActivity(Intent(ctx, EditorActivity::class.java)) },
                    Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = pad,
                ) {
                    Icon(painterResource(R.drawable.ic_pencil), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text("Edit layout", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    { ctx.startActivity(SettingsActivity.intent(ctx, SettingsActivity.TAB_LAYOUT)) },
                    Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = pad,
                ) {
                    Icon(painterResource(R.drawable.ic_sliders), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp))
                    Text("Settings", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun HowItWorks(onClose: () -> Unit) {
    val steps = listOf(
        "Activate once: GamepadMan pairs with the phone's own Wireless debugging (Developer options).",
        "It then starts a tiny helper that creates a virtual controller — the same thing a USB controller does.",
        "After a reboot just tap Start: GamepadMan turns Wireless debugging on and restarts the helper by itself (needs Wi-Fi).",
        "Rooted? Use root in Activation. Already use Shizuku? It works too.",
        "Bluetooth controller needs none of this: no activation, no ADB. Just pair and play on an iPhone, iPad, Mac, Android, Android TV, Steam Deck or Windows.",
    )
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("How it works") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                steps.forEachIndexed { i, s ->
                    Row {
                        Text("${i + 1}.", fontWeight = FontWeight.SemiBold, modifier = Modifier.width(24.dp))
                        Text(s, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClose) { Text("Got it") } },
    )
}
