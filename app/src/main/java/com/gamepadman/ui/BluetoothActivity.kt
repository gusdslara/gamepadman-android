package com.gamepadman.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.gamepadman.R
import com.gamepadman.bt.BtGamepad
import androidx.compose.runtime.DisposableEffect
import com.gamepadman.bt.DeviceFinder
import com.gamepadman.bt.BtKind
import com.gamepadman.layout.Store
import com.gamepadman.service.PadService

class BluetoothActivity : ComponentActivity() {
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { PadTheme { BluetoothScreen(resumeTick.intValue) } }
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
}

/**
 * Top card: status, what is missing (only while it is missing) and the main actions.
 * While the mode runs, pairing comes right under it; the "Appear as" choice moves down, locked.
 */
@SuppressLint("MissingPermission")
@Composable
private fun BluetoothScreen(tick: Int) {
    val ctx = LocalContext.current
    val status by BtGamepad.status.collectAsState()
    val svc by PadService.state.collectAsState()
    var permTick by remember { mutableIntStateOf(0) }
    val facts = rememberSetupFacts(tick, permTick)
    val fix = rememberFixer { permTick++ }
    val hasPerm = facts.btPermission
    val devices: List<BluetoothDevice> = remember(tick, permTick, status) { BtGamepad.bondedDevices(ctx) }
    val card = ModeLogic.bluetoothCard(facts, status.toRun(svc.bluetooth))
    val missing = ModeLogic.bluetoothMissing(facts)

    var kind by remember { mutableStateOf(Store.btKind) }
    val finder by DeviceFinder.state.collectAsState()
    DisposableEffect(Unit) { onDispose { DeviceFinder.stop() } }

    val askScan = rememberPermissionAsk { ok -> if (ok) DeviceFinder.start(ctx) }
    val discoverLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { permTick++ }

    PadScreen("Bluetooth controller", onBack = { ctx.finishActivity() }) { inner ->
        LazyColumn(Modifier.fillMaxSize(), contentPadding = inner.withMargin(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item {
                Section("Status", R.drawable.ic_bluetooth, "Your phone becomes a wireless gamepad for another device") {
                    StatusPill(card.detail ?: card.status, card.tone)
                    missing.forEach { r ->
                        CheckRow(false, r.title, r.detail) { RowAction(r.fixLabel, primary = true) { fix(r) } }
                    }

                    if (svc.bluetooth) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Button(
                                { ctx.startActivity(Intent(ctx, ControllerActivity::class.java)) },
                                Modifier.weight(1f).heightIn(min = 52.dp),
                            ) { Icon(painterResource(R.drawable.ic_gamepad), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Play") }
                            Button(
                                { PadService.send(ctx, PadService.ACTION_BT_STOP) },
                                Modifier.weight(1f).heightIn(min = 52.dp).semantics { contentDescription = "Stop Bluetooth mode" },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error, contentColor = MaterialTheme.colorScheme.onError),
                            ) { Icon(painterResource(R.drawable.ic_square), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Stop") }
                        }
                        if (kind.le) {
                            OutlinedButton({ BtGamepad.pairAgain() }, Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = hasPerm) { Text("Pair again") }
                        } else {
                            OutlinedButton(
                                {
                                    runCatching {
                                        discoverLauncher.launch(
                                            Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 300),
                                        )
                                    }
                                },
                                Modifier.fillMaxWidth().heightIn(min = 48.dp), enabled = hasPerm,
                            ) { Text("Make visible") }
                        }
                    } else {
                        Button(
                            { PadService.send(ctx, PadService.ACTION_BT_START) }, Modifier.fillMaxWidth().heightIn(min = 52.dp),
                            enabled = missing.isEmpty() && facts.btSupported,
                        ) { Icon(painterResource(R.drawable.ic_play), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Start Bluetooth mode") }
                        Text(
                            "No activation, no ADB: start, pair from the other device and play.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (svc.bluetooth && hasPerm && kind.le) {
                item {
                    Section("Pair", R.drawable.ic_link, "The other device looks for the controller, not the phone") {
                        listOf(
                            "On the iPhone, TV or computer, open the Bluetooth settings now.",
                            "Choose this phone's name in the list and accept on both screens. Here the request may come as a notification.",
                            "When the status above says Connected, tap Play.",
                        ).forEachIndexed { i, t -> Text("${i + 1}. $t", style = MaterialTheme.typography.bodyMedium) }
                        Text(
                            "Paired before and it no longer works? Forget this phone on the other device, tap “Pair again” and pair once more.",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
            if (svc.bluetooth && hasPerm && !kind.le && DeviceFinder.supported) {
                item {
                    Section("Find a TV or PC", R.drawable.ic_bluetooth, "For devices that do not list this phone, like Fire TV") {
                        finder.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        finder.devices.forEach { d ->
                            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(d.name ?: d.address, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                                RowAction("Pair") { DeviceFinder.pick(d) }
                            }
                        }
                        OutlinedButton(
                            {
                                if (finder.searching) DeviceFinder.stop()
                                else if (DeviceFinder.hasPermission(ctx)) DeviceFinder.start(ctx)
                                else askScan(listOf(Manifest.permission.BLUETOOTH_SCAN))
                            },
                            Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        ) { Text(if (finder.searching) "Searching… tap to stop" else "Search") }
                    }
                }
            }
            if (svc.bluetooth && hasPerm && !kind.le) {
                item {
                    Section("Paired devices", R.drawable.ic_link, "Connect to a host you already paired with") {
                        if (devices.isEmpty()) {
                            Text("No paired devices yet. Tap “Make visible”, then add this phone from the other device's Bluetooth settings.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        devices.forEachIndexed { i, d ->
                            if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            val isHost = status.phase == BtGamepad.Phase.CONNECTED && status.host == (d.name ?: d.address)
                            Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(d.name ?: "Unknown device", style = MaterialTheme.typography.bodyLarge)
                                    Text(d.address, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                if (isHost) OutlinedButton({ BtGamepad.disconnect() }, Modifier.heightIn(min = 48.dp)) { Text("Disconnect") }
                                else RowAction("Connect", enabled = status.phase == BtGamepad.Phase.READY) { BtGamepad.connect(d) }
                            }
                        }
                    }
                }
            }
            item {
                Section(
                    "Appear as", R.drawable.ic_gamepad,
                    if (svc.bluetooth) "Stop Bluetooth mode to change this. The other device must then forget this phone and pair again."
                    else "What the other device sees",
                ) {
                    Column {
                        // while it runs only the chosen one is listed: the rest cannot be picked anyway
                        BtKind.entries.filter { !svc.bluetooth || it == kind }.forEach { k ->
                            ChoiceRow(k.label, k.detail, kind == k, enabled = !svc.bluetooth) { kind = k; Store.btKind = k }
                        }
                    }
                    if (!kind.le) {
                        var name by remember { mutableStateOf(Store.btName) }
                        OutlinedTextField(
                            value = name,
                            onValueChange = { name = it.take(40); Store.btName = name },
                            label = { Text("Controller name (applied when started)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
            item {
                Section("Tips", R.drawable.ic_circle_alert) {
                    listOf(
                        "Windows 11: Settings → Bluetooth & devices → Devices → Bluetooth devices discovery → Advanced. Otherwise it hides the controller.",
                        "Steam Deck: Settings → Bluetooth → Show all devices.",
                        "Fire TV: it only lists accessories, and to it this phone is a phone. Use “Standard gamepad” and “Find a TV or PC”. Not every model accepts it.",
                        "Xbox and PlayStation consoles only accept their own licensed controllers, so they are not supported.",
                        "Pair again after GamepadMan is closed or updated: the other device keeps the old connection in memory.",
                    ).forEach { Row { Text("•", Modifier.width(16.dp)); Text(it, style = MaterialTheme.typography.bodyMedium) } }
                }
            }
        }
    }
}
