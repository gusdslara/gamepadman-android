package com.gamepadman.bt

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Finds a TV or PC and pairs from the phone. Some hosts (Fire TV) only list devices whose Bluetooth
 * class says "peripheral"; a phone's says "phone" and no app can change it, so they never show us.
 * Pairing in this direction does not go through that filter. Android 12+ (older versions would need
 * the location permission).
 */
@SuppressLint("MissingPermission")
object DeviceFinder {
    data class State(val searching: Boolean = false, val devices: List<BluetoothDevice> = emptyList(), val message: String? = null)

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state

    private var ctx: Context? = null
    private var bonding: BluetoothDevice? = null

    val supported get() = Build.VERSION.SDK_INT >= 31

    fun hasPermission(c: Context) =
        supported && c.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED

    private fun adapter(c: Context): BluetoothAdapter? = c.getSystemService(BluetoothManager::class.java)?.adapter

    fun start(c: Context) {
        stop()
        val app = c.applicationContext
        // System broadcasts only, so no exported flag is needed.
        app.registerReceiver(
            receiver,
            IntentFilter().apply {
                addAction(BluetoothDevice.ACTION_FOUND)
                addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
                addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED)
            },
        )
        ctx = app
        val ok = runCatching { adapter(app)?.startDiscovery() }.getOrNull() == true
        _state.value = if (ok) State(searching = true) else State(message = "The search could not start. Is Bluetooth on?")
    }

    fun stop() {
        val c = ctx ?: return
        ctx = null; bonding = null
        runCatching { adapter(c)?.cancelDiscovery() }
        runCatching { c.unregisterReceiver(receiver) }
        _state.value = State()
    }

    /** Pairs if needed and then opens the controller connection. */
    fun pick(d: BluetoothDevice) {
        val c = ctx ?: return
        runCatching { adapter(c)?.cancelDiscovery() } // a running search makes pairing fail
        if (d.bondState == BluetoothDevice.BOND_BONDED) { finish(d); return }
        bonding = d
        _state.value = _state.value.copy(searching = false, message = "Pairing with ${d.name ?: d.address}…")
        if (runCatching { d.createBond() }.getOrDefault(false) != true) failed(d)
    }

    private fun finish(d: BluetoothDevice) { stop(); BtGamepad.connect(d) }

    private fun failed(d: BluetoothDevice) {
        bonding = null
        _state.value = _state.value.copy(message = "${d.name ?: d.address} did not accept the pairing.")
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, i: Intent) {
            if (i.action == BluetoothAdapter.ACTION_DISCOVERY_FINISHED) {
                _state.value = _state.value.copy(searching = false); return
            }
            val d = IntentCompat.getParcelableExtra(i, BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
            when (i.action) {
                BluetoothDevice.ACTION_FOUND -> if (d.name != null && _state.value.devices.none { it.address == d.address }) {
                    _state.value = _state.value.copy(devices = _state.value.devices + d)
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> if (d.address == bonding?.address) {
                    when (i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)) {
                        BluetoothDevice.BOND_BONDED -> finish(d)
                        BluetoothDevice.BOND_NONE -> failed(d)
                    }
                }
            }
        }
    }
}
