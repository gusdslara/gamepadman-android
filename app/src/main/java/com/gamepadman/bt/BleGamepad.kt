package com.gamepadman.bt

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattServer
import android.bluetooth.BluetoothGattServerCallback
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.AdvertiseCallback
import android.bluetooth.le.AdvertiseData
import android.bluetooth.le.AdvertiseSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.os.SystemClock
import android.util.Log
import com.gamepadman.core.PadHub
import com.gamepadman.core.WireFormat
import com.gamepadman.layout.Store
import java.util.UUID

/**
 * The phone as a Bluetooth LE gamepad (HID over GATT), with the identity of [BtKind].
 *
 * What hosts need, learned from thor-sidepad (MIT, https://github.com/bentolanh/thor-sidepad), which
 * measured it on macOS, iOS, Android, SteamOS and Windows: HID values readable only when encrypted,
 * the peripheral asking to pair (Apple hosts never start it), the bond made over LE and not Classic,
 * a battery service, and pairing again after the app restarts, because hosts cache the old server.
 */
@SuppressLint("MissingPermission")
internal class BleGamepad(
    private val ctx: Context,
    private val kind: BtKind,
    private val onStatus: (BtGamepad.Status) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val mgr = ctx.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? = mgr?.adapter
    private val wire = WireFormat.of(kind.style)

    private var server: BluetoothGattServer? = null
    private var advertising: AdvertiseCallback? = null
    private val pending = ArrayDeque<BluetoothGattService>()
    private val inputs = HashMap<Int, BluetoothGattCharacteristic>()

    @Volatile private var host: BluetoothDevice? = null

    /** (address, report id) of every notification a host turned on; bonded hosts expect us to remember. */
    private val subscribed = HashSet<Pair<String, Int>>()

    private val sendLock = Object()
    private var inFlight = false
    @Volatile private var closed = false

    fun open() {
        val ad = adapter
        if (ad?.bluetoothLeAdvertiser == null) {
            fail("This phone cannot act as a Bluetooth LE controller. Use “Standard gamepad”."); return
        }
        val s = try { mgr?.openGattServer(ctx, callback) } catch (t: Throwable) { null }
        if (s == null) { fail("Bluetooth did not accept the controller. Turn Bluetooth off and on."); return }
        server = s
        // A new server means new handles: old pairings would look connected and deliver nothing.
        Store.bleHosts.forEach { forget(it) }
        Store.bleHosts = emptySet()
        pending += listOf(deviceInfo(), battery(), hid())
        addNext()
    }

    fun close() {
        closed = true
        main.removeCallbacksAndMessages(null)
        PadHub.bluetooth.setSink(null)
        stopAdvertising()
        synchronized(sendLock) { inFlight = false; sendLock.notifyAll() }
        closeWide()
        runCatching { host?.let { server?.cancelConnection(it) } }
        runCatching { server?.close() }
        server = null; host = null
    }

    fun disconnect() {
        closeWide()
        host?.let { runCatching { server?.cancelConnection(it) } }
    }

    /** Lets go of every host and waits for a new one: the "hold the pairing button" of a real controller. */
    fun pairAgain() {
        disconnect()
        (Store.bleHosts + setOfNotNull(host?.address)).forEach { forget(it) }
        Store.bleHosts = emptySet()
        dropHost()
    }

    private fun fail(message: String) = onStatus(BtGamepad.Status(BtGamepad.Phase.ERROR, message = message))

    // ------------------------------------------------------------------ services

    private fun char(short: Int, props: Int, perms: Int) = BluetoothGattCharacteristic(uuid(short), props, perms)

    private fun deviceInfo() = BluetoothGattService(uuid(DEVICE_INFO), BluetoothGattService.SERVICE_TYPE_PRIMARY).apply {
        // Readable without pairing: it is what makes a host decide this is worth pairing with.
        addCharacteristic(char(PNP_ID, READ, BluetoothGattCharacteristic.PERMISSION_READ))
    }

    private fun battery() = BluetoothGattService(uuid(BATTERY), BluetoothGattService.SERVICE_TYPE_PRIMARY).apply {
        addCharacteristic(
            char(BATTERY_LEVEL, READ or NOTIFY, BluetoothGattCharacteristic.PERMISSION_READ).apply {
                addDescriptor(
                    BluetoothGattDescriptor(
                        uuid(CCCD), BluetoothGattDescriptor.PERMISSION_READ or BluetoothGattDescriptor.PERMISSION_WRITE,
                    ),
                )
            },
        )
    }

    private fun hid() = BluetoothGattService(uuid(HID), BluetoothGattService.SERVICE_TYPE_PRIMARY).apply {
        val readEnc = BluetoothGattCharacteristic.PERMISSION_READ_ENCRYPTED
        val writeEnc = BluetoothGattCharacteristic.PERMISSION_WRITE_ENCRYPTED
        addCharacteristic(char(HID_INFO, READ, readEnc))
        addCharacteristic(char(REPORT_MAP, READ, readEnc))
        fun report(id: Int, type: Int, props: Int, perms: Int) = char(REPORT, props, perms).also { c ->
            if (type == TYPE_INPUT) {
                c.addDescriptor(
                    BluetoothGattDescriptor(
                        uuid(CCCD),
                        BluetoothGattDescriptor.PERMISSION_READ_ENCRYPTED or BluetoothGattDescriptor.PERMISSION_WRITE_ENCRYPTED,
                    ),
                )
                inputs[id] = c
            }
            c.addDescriptor(ReportRef(id, type))
            addCharacteristic(c)
        }
        wire.inputIds.forEach { report(it, TYPE_INPUT, READ or NOTIFY, readEnc) }
        wire.outputIds.forEach { report(it, TYPE_OUTPUT, READ or WRITE or WRITE_NR, readEnc or writeEnc) }
        wire.featureIds.forEach { report(it, TYPE_FEATURE, READ or WRITE, readEnc or writeEnc) }
        addCharacteristic(
            char(
                PROTOCOL_MODE, READ or WRITE_NR,
                BluetoothGattCharacteristic.PERMISSION_READ or BluetoothGattCharacteristic.PERMISSION_WRITE,
            ),
        )
        addCharacteristic(char(CONTROL_POINT, WRITE_NR, BluetoothGattCharacteristic.PERMISSION_WRITE))
    }

    /** Tells the host which report a characteristic carries. */
    private class ReportRef(val id: Int, val type: Int) :
        BluetoothGattDescriptor(uuid(REPORT_REF), PERMISSION_READ_ENCRYPTED) {
        val bytes get() = byteArrayOf(id.toByte(), type.toByte())
    }

    private fun refOf(c: BluetoothGattCharacteristic?): ReportRef? = c?.descriptors?.firstOrNull { it is ReportRef } as? ReportRef

    /** Services go in one at a time; the next waits for the callback of the previous. */
    private fun addNext() {
        if (closed) return
        val next = pending.removeFirstOrNull()
        if (next == null) { startAdvertising(); return }
        if (runCatching { server?.addService(next) }.getOrNull() != true) fail("Bluetooth refused the controller service.")
    }

    // ------------------------------------------------------------------ advertising

    private fun startAdvertising() {
        if (closed || advertising != null || host != null) return
        val le = adapter?.bluetoothLeAdvertiser ?: run { fail("Bluetooth is off."); return }
        val settings = AdvertiseSettings.Builder()
            .setAdvertiseMode(AdvertiseSettings.ADVERTISE_MODE_LOW_LATENCY)
            .setTxPowerLevel(AdvertiseSettings.ADVERTISE_TX_POWER_HIGH)
            .setConnectable(true).setTimeout(0).build()
        val data = AdvertiseData.Builder().addServiceUuid(ParcelUuid(uuid(HID))).build()
        val name = AdvertiseData.Builder().setIncludeDeviceName(true).build() // scan response: room for long names
        val cb = object : AdvertiseCallback() {
            override fun onStartSuccess(s: AdvertiseSettings?) {
                if (host == null) onStatus(BtGamepad.Status(BtGamepad.Phase.READY))
            }

            override fun onStartFailure(code: Int) {
                Log.w(TAG, "advertising failed: $code")
                advertising = null
                fail("Bluetooth could not make the controller visible (error $code).")
            }
        }
        advertising = cb
        runCatching { le.startAdvertising(settings, data, name, cb) }.onFailure { advertising = null; fail(it.message ?: "Advertising failed") }
    }

    private fun stopAdvertising() {
        val cb = advertising ?: return
        advertising = null
        runCatching { adapter?.bluetoothLeAdvertiser?.stopAdvertising(cb) }
    }

    // ------------------------------------------------------------------ hosts

    private fun bonded(d: BluetoothDevice) = d.bondState == BluetoothDevice.BOND_BONDED

    /**
     * A device is our host once it uses the gamepad, not when it connects: the server also hears about
     * unrelated links, such as the owner's watch.
     */
    private fun adopt(d: BluetoothDevice) {
        if (closed || host != null) return
        host = d
        Store.bleHosts = Store.bleHosts + d.address
        stopAdvertising()
        PadHub.bluetooth.setSink { r -> send(r) }
        onStatus(BtGamepad.Status(BtGamepad.Phase.CONNECTED, d.name ?: "your device"))
    }

    private fun dropHost() {
        closeWide()
        host = null
        PadHub.bluetooth.setSink(null)
        synchronized(sendLock) { inFlight = false; sendLock.notifyAll() }
        if (!closed) { onStatus(BtGamepad.Status(BtGamepad.Phase.READY)); startAdvertising() }
    }

    private fun askToPair(d: BluetoothDevice) {
        if (closed || d.bondState != BluetoothDevice.BOND_NONE) return
        onStatus(BtGamepad.Status(BtGamepad.Phase.CONNECTING, d.name ?: "your device"))
        // Plain createBond() may pick Classic for a device the phone already knows, and that bond is useless here.
        val asked = runCatching {
            BluetoothDevice::class.java.getMethod("createBond", Int::class.javaPrimitiveType)
                .invoke(d, BluetoothDevice.TRANSPORT_LE) as Boolean
        }.getOrDefault(false)
        if (!asked) runCatching { d.createBond() }
    }

    /** Android hosts leave the link at 20 bytes per report; the PlayStation one has 77 and would arrive cut. */
    private var wide: BluetoothGatt? = null

    private fun widen(d: BluetoothDevice) {
        if (closed || wide != null) return
        wide = runCatching {
            d.connectGatt(ctx, false, object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (newState == BluetoothProfile.STATE_CONNECTED) runCatching { gatt.requestMtu(185) }
                }

                override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) = trace { "mtu=$mtu status=$status" }
            }, BluetoothDevice.TRANSPORT_LE)
        }.getOrNull()
    }

    private fun closeWide() {
        runCatching { wide?.disconnect(); wide?.close() }
        wide = null
    }

    private var linked: String? = null
    /** Seconds a paired host has spent asking for nothing; any read starts it again. */
    @Volatile private var bondedFor = 0
    private val nudged = HashMap<String, Int>()

    /**
     * Android 14 hosts can pair, list the services and then stop, showing "Connecting…" for good. The same
     * host works on its next connection, so a paired host that never asks for reports is dropped, twice at most.
     */
    private val unstick = object : Runnable {
        override fun run() {
            val d = linked?.let { adapter?.getRemoteDevice(it) }
            if (closed || host != null || d == null) { bondedFor = 0; return }
            bondedFor = if (bonded(d)) bondedFor + 1 else 0
            if (bondedFor >= 5) {
                bondedFor = 0
                val times = nudged[d.address] ?: 0
                if (times >= 2) return
                nudged[d.address] = times + 1
                trace { "paired but idle: dropping the link so the host starts over" }
                // A server only lets go of a link it holds, and the host opened this one: take hold of it first.
                runCatching { server?.connect(d, false) }
                main.postDelayed({ if (host == null && !closed) runCatching { server?.cancelConnection(d) } }, 600)
            }
            main.postDelayed(this, 1000)
        }
    }

    /** removeBond() is not public API. If a phone blocks it, the user can forget the device in Settings. */
    private fun forget(address: String) {
        runCatching {
            val d = adapter?.getRemoteDevice(address) ?: return
            if (bonded(d)) BluetoothDevice::class.java.getMethod("removeBond").invoke(d)
        }.onFailure { Log.w(TAG, "could not forget a host", it) }
    }

    private val callback = object : BluetoothGattServerCallback() {
        override fun onServiceAdded(status: Int, service: BluetoothGattService?) {
            main.post {
                if (status == BluetoothGatt.GATT_SUCCESS) addNext() else fail("Bluetooth refused the controller service ($status).")
            }
        }

        override fun onConnectionStateChange(device: BluetoothDevice, status: Int, newState: Int) {
            trace { "connection status=$status state=$newState bond=${device.bondState}" }
            main.post {
                if (closed) return@post
                if (newState == BluetoothProfile.STATE_CONNECTED) {
                    if (host != null || advertising == null) return@post
                    if (bonded(device)) {
                        // It asked for reports in an earlier connection and will not ask again.
                        if (synchronized(subscribed) { subscribed.any { it.first == device.address } }) adopt(device)
                    } else {
                        // Hosts that start pairing themselves get a moment to do so.
                        main.postDelayed({ if (host == null) askToPair(device) }, 700)
                    }
                    linked = device.address
                    main.removeCallbacks(unstick)
                    main.postDelayed(unstick, 1000)
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    if (device.address == linked) { linked = null; main.removeCallbacks(unstick) }
                    if (device.address == host?.address) dropHost()
                    // Pairing refused or timed out: still visible, so say so instead of "connecting" forever.
                    else if (host == null && advertising != null) onStatus(BtGamepad.Status(BtGamepad.Phase.READY))
                }
            }
        }

        override fun onCharacteristicReadRequest(device: BluetoothDevice, id: Int, offset: Int, c: BluetoothGattCharacteristic) {
            bondedFor = 0
            trace { "read ${short(c.uuid)} report=${refOf(c)?.id} @$offset" }
            val value = when (c.uuid) {
                uuid(PNP_ID) -> pnpId()
                uuid(BATTERY_LEVEL) -> byteArrayOf(100)
                uuid(HID_INFO) -> byteArrayOf(0x11, 0x01, 0x00, 0x02)
                uuid(REPORT_MAP) -> wire.descriptor
                uuid(PROTOCOL_MODE) -> byteArrayOf(1)
                uuid(REPORT) -> {
                    val ref = refOf(c)
                    when (ref?.type) {
                        TYPE_FEATURE -> wire.feature(ref.id) ?: ByteArray(0)
                        TYPE_INPUT -> wire.encode(PadHub.bluetooth.currentReport()).let { if (it.id == ref.id) it.data else ByteArray(1) }
                        else -> ByteArray(1)
                    }
                }
                else -> ByteArray(0)
            }
            respond(device, id, offset, value)
        }

        override fun onDescriptorReadRequest(device: BluetoothDevice, id: Int, offset: Int, d: BluetoothGattDescriptor) {
            bondedFor = 0
            trace { "read descriptor ${short(d.uuid)} of ${short(d.characteristic.uuid)}" }
            val value = when {
                d is ReportRef -> d.bytes
                d.uuid == uuid(CCCD) -> {
                    val on = synchronized(subscribed) { (device.address to (refOf(d.characteristic)?.id ?: -1)) in subscribed }
                    if (on) BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE else BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE
                }
                else -> ByteArray(0)
            }
            respond(device, id, offset, value)
        }

        override fun onDescriptorWriteRequest(
            device: BluetoothDevice, id: Int, d: BluetoothGattDescriptor, prepared: Boolean, needsReply: Boolean, offset: Int, value: ByteArray?,
        ) {
            if (needsReply) server?.sendResponse(device, id, BluetoothGatt.GATT_SUCCESS, offset, value)
            val ref = refOf(d.characteristic) ?: return
            trace { "write descriptor ${short(d.uuid)} report=${ref.id} ${value?.contentToString()}" }
            if (d.uuid != uuid(CCCD)) return
            val on = value != null && value.isNotEmpty() && value[0].toInt() and 1 != 0
            val key = device.address to ref.id
            synchronized(subscribed) { if (on) subscribed.add(key) else subscribed.remove(key) }
            if (on) main.post { adopt(device); if (ref.id == DUALSENSE_FULL) widen(device) }
        }

        override fun onCharacteristicWriteRequest(
            device: BluetoothDevice, id: Int, c: BluetoothGattCharacteristic, prepared: Boolean, needsReply: Boolean, offset: Int, value: ByteArray?,
        ) {
            // Rumble and light reports: accepted and ignored.
            if (needsReply) server?.sendResponse(device, id, BluetoothGatt.GATT_SUCCESS, offset, value)
        }

        override fun onNotificationSent(device: BluetoothDevice, status: Int) {
            synchronized(sendLock) { inFlight = false; sendLock.notifyAll() }
        }
    }

    private fun respond(device: BluetoothDevice, id: Int, offset: Int, value: ByteArray) {
        val part = if (offset >= value.size) ByteArray(0) else value.copyOfRange(offset, value.size)
        runCatching { server?.sendResponse(device, id, BluetoothGatt.GATT_SUCCESS, offset, part) }
    }

    private fun pnpId(): ByteArray {
        fun lo(v: Int) = v.toByte()
        fun hi(v: Int) = (v shr 8).toByte()
        return byteArrayOf(2, lo(kind.vendor), hi(kind.vendor), lo(kind.product), hi(kind.product), lo(kind.version), hi(kind.version))
    }

    // ------------------------------------------------------------------ reports

    /**
     * Called on the Bluetooth output thread. Waits for the previous report to leave the radio: while it
     * waits, the queue in ReportChannel merges stick movement, so the link never lags behind the thumb.
     */
    private fun send(canonical: ByteArray) {
        val d = host ?: return
        val r = wire.encode(canonical)
        val c = inputs[r.id] ?: return
        repeat(8) {
            synchronized(sendLock) {
                val until = SystemClock.elapsedRealtime() + 300
                while (inFlight) {
                    val left = until - SystemClock.elapsedRealtime()
                    if (left <= 0) break // confirmation lost; carry on
                    sendLock.wait(left)
                }
                inFlight = true
            }
            if (host == null || closed) return
            val ok = runCatching { notify(d, c, r.data) }.getOrDefault(false)
            if (ok) return
            synchronized(sendLock) { inFlight = false }
            Thread.sleep(6)
        }
    }

    private fun notify(d: BluetoothDevice, c: BluetoothGattCharacteristic, data: ByteArray): Boolean {
        val s = server ?: return false
        if (Build.VERSION.SDK_INT >= 33) return s.notifyCharacteristicChanged(d, c, false, data) == BluetoothStatusCodes.SUCCESS
        @Suppress("DEPRECATION")
        c.value = data
        @Suppress("DEPRECATION")
        return s.notifyCharacteristicChanged(d, c, false)
    }

    /** Off by default: adb shell setprop log.tag.BleGamepad DEBUG */
    private inline fun trace(message: () -> String) {
        if (Log.isLoggable(TAG, Log.DEBUG)) Log.d(TAG, message())
    }

    private fun short(id: UUID) = id.toString().substring(4, 8)

    private companion object {
        const val TAG = "BleGamepad"
        const val DEVICE_INFO = 0x180A
        const val PNP_ID = 0x2A50
        const val BATTERY = 0x180F
        const val BATTERY_LEVEL = 0x2A19
        const val HID = 0x1812
        const val HID_INFO = 0x2A4A
        const val REPORT_MAP = 0x2A4B
        const val CONTROL_POINT = 0x2A4C
        const val REPORT = 0x2A4D
        const val PROTOCOL_MODE = 0x2A4E
        const val REPORT_REF = 0x2908
        const val CCCD = 0x2902

        /** WireFormat.DualSenseLe: the report with everything, 77 bytes. */
        const val DUALSENSE_FULL = 0x31
        const val TYPE_INPUT = 1
        const val TYPE_OUTPUT = 2
        const val TYPE_FEATURE = 3
        const val READ = BluetoothGattCharacteristic.PROPERTY_READ
        const val WRITE = BluetoothGattCharacteristic.PROPERTY_WRITE
        const val WRITE_NR = BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
        const val NOTIFY = BluetoothGattCharacteristic.PROPERTY_NOTIFY

        fun uuid(short: Int): UUID = UUID.fromString("%08x-0000-1000-8000-00805f9b34fb".format(short))
    }
}
