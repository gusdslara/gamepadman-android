package com.gamepadman.ui

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import com.gamepadman.adb.Activator
import com.gamepadman.bt.BtGamepad
import com.gamepadman.core.VirtualPad
import com.gamepadman.layout.Store
import com.gamepadman.service.PadService
import com.gamepadman.service.VolumeKeysService
import com.gamepadman.uhid.ShizukuBridge

/* Android side of ModeLogic: reads what is granted and opens the right system screen for what is not. */

/** Changes whenever a profile or a stored setting changes. */
@Composable
fun storeVersion(): Int {
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val l: () -> Unit = { version++ }
        Store.addListener(l)
        onDispose { Store.removeListener(l) }
    }
    return version
}

/** Changes when Bluetooth is turned on or off, also from the quick settings over this screen. */
@Composable
private fun adapterVersion(): Int {
    val ctx = LocalContext.current
    var version by remember { mutableIntStateOf(0) }
    DisposableEffect(ctx) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { version++ }
        }
        // Exported because the sender is the Bluetooth app; the action itself is protected by the system.
        ContextCompat.registerReceiver(ctx, r, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        onDispose { ctx.unregisterReceiver(r) }
    }
    return version
}

/** Re-read on every resume ([tick]) and whenever a fix returned ([changed]). */
@Composable
fun rememberSetupFacts(tick: Int, changed: Int): SetupFacts {
    val ctx = LocalContext.current
    val access by ShizukuBridge.access.collectAsState()
    val helperAlive by Activator.helperAlive.collectAsState()
    val bt by BtGamepad.status.collectAsState()
    val store = storeVersion()
    val adapter = adapterVersion()
    return remember(tick, changed, access, helperAlive, bt, store, adapter) {
        val profile = Store.active()
        SetupFacts(
            activated = VirtualPad.isActivated(ctx),
            canOverlay = Settings.canDrawOverlays(ctx),
            notificationsOk = Build.VERSION.SDK_INT < 33 ||
                ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED,
            batteryOk = ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName),
            volumeKeysMapped = profile.volumeUp != null || profile.volumeDown != null,
            volumeKeysOk = VolumeKeysService.isEnabled(ctx),
            btSupported = BtGamepad.isSupported(ctx),
            btPermission = BtGamepad.hasPermission(ctx),
            btOn = BtGamepad.isAdapterOn(ctx),
        )
    }
}

fun VirtualPad.Status.toRun(running: Boolean): OverlayRun = when (this) {
    is VirtualPad.Status.Ready -> OverlayRun(running, PadPhase.READY, name)
    is VirtualPad.Status.Starting -> OverlayRun(running, PadPhase.STARTING, message)
    is VirtualPad.Status.Error -> OverlayRun(running, PadPhase.ERROR, message, needsActivation)
    else -> OverlayRun(running, PadPhase.OFF)
}

fun BtGamepad.Status.toRun(running: Boolean): BtRun = BtRun(running, BtPhase.valueOf(phase.name), host, message)

private fun appSettings(ctx: Context) {
    runCatching {
        ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")))
    }
}

/**
 * Asks for permissions. Android stops showing the dialog after two refusals and answers "denied" by
 * itself: then the only way left is the app's page in Settings, so that opens instead of nothing.
 */
@Composable
fun rememberPermissionAsk(onResult: (Boolean) -> Unit): (List<String>) -> Unit {
    val ctx = LocalContext.current
    var askedAt by remember { mutableLongStateOf(0L) }
    var explained by remember { mutableStateOf(false) }
    fun explains(p: Collection<String>) = (ctx as? Activity)?.let { a -> p.any(a::shouldShowRequestPermissionRationale) } ?: false
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        val granted = r.isNotEmpty() && r.values.all { it }
        onResult(granted)
        // The time tells it apart from a first dialog dismissed by the user, which also explains nothing.
        val silent = !explained && !explains(r.keys) && SystemClock.elapsedRealtime() - askedAt < 1500
        if (!granted && r.isNotEmpty() && silent) appSettings(ctx)
    }
    return { permissions ->
        askedAt = SystemClock.elapsedRealtime()
        explained = explains(permissions)
        launcher.launch(permissions.toTypedArray())
    }
}

/**
 * Returns the one-tap fix for each requirement. [onChanged] runs when a system dialog closes, so the
 * caller re-reads the facts.
 */
@SuppressLint("BatteryLife")
@Composable
fun rememberFixer(onChanged: () -> Unit): (Requirement) -> Unit {
    val ctx = LocalContext.current
    val ask = rememberPermissionAsk { onChanged() }
    val enableBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        onChanged()
        // Bluetooth mode was waiting for the adapter
        if (PadService.state.value.bluetooth) PadService.send(ctx, PadService.ACTION_BT_START)
    }

    return { req ->
        when (req) {
            Requirement.ACTIVATION -> ctx.startActivity(Intent(ctx, ActivationActivity::class.java))
            Requirement.DISPLAY_OVER_APPS -> runCatching {
                ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}")))
            }
            Requirement.NOTIFICATIONS -> if (Build.VERSION.SDK_INT >= 33) ask(listOf(Manifest.permission.POST_NOTIFICATIONS))
            Requirement.BATTERY -> runCatching {
                ctx.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}")))
            }
            Requirement.VOLUME_KEYS -> { VolumeKeysService.enable(ctx); onChanged() }
            Requirement.NEARBY_DEVICES -> if (Build.VERSION.SDK_INT >= 31) {
                ask(listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE))
            }
            Requirement.BLUETOOTH_ON -> runCatching { enableBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)) }
        }
        Unit
    }
}

/** Closes the screen: what the back arrow in the top bar does. */
fun Context.finishActivity() { (this as? Activity)?.finish() }
