package com.gamepadman.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.graphics.Point
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.gamepadman.R
import com.gamepadman.bt.BtGamepad
import com.gamepadman.core.PadHub
import com.gamepadman.layout.Store
import com.gamepadman.ui.ToggleView
import com.gamepadman.ui.Front
import com.gamepadman.ui.MainActivity
import com.gamepadman.ui.ModeLogic
import com.gamepadman.ui.OverlayTouch
import com.gamepadman.ui.PadPanel
import com.gamepadman.core.VirtualPad
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Foreground service that keeps the overlay controls and/or the Bluetooth controller alive
 * while you play. Restarted automatically by the system (START_STICKY).
 */
class PadService : Service() {

    data class State(val overlay: Boolean = false, val controlsVisible: Boolean = false, val bluetooth: Boolean = false)

    companion object {
        private var live: PadService? = null

        /** Set by every screen of the app on resume, and back to OTHER on pause. Main thread only. */
        var front = Front.OTHER
            set(v) { field = v; live?.onFrontChanged() }

        const val ACTION_OVERLAY_START = "com.gamepadman.OVERLAY_START"
        const val ACTION_OVERLAY_STOP = "com.gamepadman.OVERLAY_STOP"
        const val ACTION_TOGGLE = "com.gamepadman.TOGGLE"
        const val ACTION_EDIT = "com.gamepadman.EDIT"
        const val ACTION_BT_START = "com.gamepadman.BT_START"
        const val ACTION_BT_STOP = "com.gamepadman.BT_STOP"
        const val ACTION_STOP_ALL = "com.gamepadman.STOP_ALL"

        private const val CHANNEL = "gamepadman"
        private const val NOTIF_ID = 7

        private val _state = MutableStateFlow(State())
        val state: StateFlow<State> = _state

        fun send(ctx: Context, action: String) {
            val i = Intent(ctx, PadService::class.java).setAction(action)
            try {
                ContextCompat.startForegroundService(ctx, i)
            } catch (_: Throwable) {
            }
        }
    }

    private val main = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var wm: WindowManager

    private var panel: PadPanel? = null
    private var panelAttached = false
    private var bubble: ToggleView? = null
    private var bubbleParams: WindowManager.LayoutParams? = null
    private var overlayOn = false
    private var btOn = false

    /** Bluetooth turned off and on again leaves the old server dead: close it, and open a new one after. */
    private val adapterReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (!btOn) return
            when (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)) {
                BluetoothAdapter.STATE_TURNING_OFF, BluetoothAdapter.STATE_OFF -> BtGamepad.onAdapterOff()
                BluetoothAdapter.STATE_ON -> BtGamepad.start(this@PadService)
            }
        }
    }

    private val storeListener: () -> Unit = {
        main.post {
            val p = panel
            if (p != null && !p.isEditing) p.setProfile(Store.active())
            if (overlayOn) syncBubble()
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        live = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        createChannel()
        Store.addListener(storeListener)
        // Exported because the sender is the Bluetooth app; the action itself is protected by the system.
        ContextCompat.registerReceiver(
            this, adapterReceiver, IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED,
        )
        scope.launch {
            combine(VirtualPad.status, BtGamepad.status) { _, _ -> Unit }.collect { syncTouch(); syncBubble(); updateNotification() }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action
        // Must enter foreground immediately.
        val wantsBt = btOn || action == ACTION_BT_START
        val wantsOverlay = overlayOn || action == ACTION_OVERLAY_START || (action == null && Store.overlayWanted)
        if (!goForeground(wantsOverlay, wantsBt && action != ACTION_BT_STOP)) {
            stopSelf(); return START_NOT_STICKY
        }
        try {
            when (action) {
                ACTION_OVERLAY_START -> startOverlay()
                ACTION_OVERLAY_STOP -> stopOverlay()
                ACTION_TOGGLE -> toggleControls()
                ACTION_EDIT -> editOverlay()
                ACTION_BT_START -> { btOn = true; BtGamepad.start(this) }
                ACTION_BT_STOP -> { btOn = false; BtGamepad.stop() }
                ACTION_STOP_ALL -> { stopOverlay(); if (btOn) { btOn = false; BtGamepad.stop() } }
                null -> if (Store.overlayWanted) startOverlay() // restarted by the system
            }
        } catch (t: Throwable) {
            android.util.Log.e("GamepadMan", "action $action failed", t)
        }
        publishState()
        if (!overlayOn && !btOn) {
            ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        goForeground(overlayOn, btOn)
        return START_STICKY
    }

    private fun goForeground(overlay: Boolean, bt: Boolean): Boolean {
        var type = 0
        if (Build.VERSION.SDK_INT >= 34 && overlay) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        if (Build.VERSION.SDK_INT >= 29 && bt && BtGamepad.hasPermission(this)) {
            type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
        }
        if (Build.VERSION.SDK_INT >= 34 && type == 0) type = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        return try {
            ServiceCompat.startForeground(this, NOTIF_ID, buildNotification(), type)
            true
        } catch (t: Throwable) {
            android.util.Log.e("GamepadMan", "startForeground failed", t)
            false
        }
    }

    // ------------------------------------------------------------------ overlay

    private fun startOverlay() {
        if (!Settings.canDrawOverlays(this)) return
        Store.overlayWanted = true
        overlayOn = true
        if (panel == null) {
            panel = PadPanel(this, PadHub.local).apply {
                setProfile(Store.active())
                onEditFinished = { publishState(); syncTouch(); syncBubble() }
                onPickerOpen = { open -> pickerOpen = open; syncTouch() }
            }
        }
        attachPanel()
        VirtualPad.start()
    }

    private fun stopOverlay() {
        Store.overlayWanted = false
        detachPanel()
        removeBubble()
        panel = null
        if (overlayOn) VirtualPad.stop()
        overlayOn = false
    }

    private fun toggleControls() {
        if (!overlayOn) { startOverlay(); return }
        if (panelAttached) detachPanel() else attachPanel()
        publishState()
        updateNotification()
    }

    private fun editOverlay() {
        if (!overlayOn) startOverlay()
        if (!panelAttached) attachPanel()
        panel?.startEdit()
        syncTouch()
        syncBubble() // Save and Cancel are the way out; the switch would throw the changes away
    }

    private fun panelParams() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = "GamepadMan controls"
        layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= 30) {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        } else {
            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= 30) fitInsetsTypes = 0
    }

    private var pickerOpen = false

    /**
     * The overlay takes every touch, so it steps aside for the image picker and leaves the app's own
     * screens; otherwise "Stop overlay" could not be tapped. The rule is [ModeLogic.overlayTouch].
     */
    private fun syncTouch() {
        val p = panel ?: return
        if (!panelAttached) return
        val touch = ModeLogic.overlayTouch(front, p.isEditing, pickerOpen, VirtualPad.status.value is VirtualPad.Status.Ready)
        val lp = p.layoutParams as WindowManager.LayoutParams
        val flag = WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val flags = if (touch == OverlayTouch.ACTIVE) lp.flags and flag.inv() else lp.flags or flag
        val alpha = when (touch) { OverlayTouch.ACTIVE -> 1f; OverlayTouch.ASIDE -> 0.3f; OverlayTouch.HIDDEN -> 0f }
        if (lp.flags == flags && lp.alpha == alpha) return
        lp.flags = flags
        lp.alpha = alpha
        runCatching { wm.updateViewLayout(p, lp) }
    }

    private val applyFront = Runnable {
        syncTouch()
        syncBubble()
        // the Bluetooth play screen borrows the volume keys: take them back when it leaves
        if (panelAttached && front != Front.OWN_CONTROLS) panel?.let { VolumeKeys.attach(it.pad) }
    }

    private fun onFrontChanged() {
        main.removeCallbacks(applyFront)
        // Between two screens of the app there is a moment with none: wait, or the controls would blink.
        if (front == Front.OTHER) main.postDelayed(applyFront, 250) else applyFront.run()
    }

    private fun attachPanel() {
        val p = panel ?: return
        if (panelAttached) return
        try {
            wm.addView(p, panelParams())
            panelAttached = true
            VolumeKeys.attach(p.pad)
            syncTouch()
        } catch (t: Throwable) {
            android.util.Log.e("GamepadMan", "addView failed", t)
        }
        syncBubble(forceTop = true)
    }

    private fun detachPanel() {
        val p = panel ?: return
        if (!panelAttached) return
        if (p.isEditing) p.finishEdit(false)
        VolumeKeys.detach(p.pad)
        runCatching { wm.removeViewImmediate(p) } // view releases every input on detach
        panelAttached = false
        PadHub.local.neutral()
        syncBubble()
    }

    // ------------------------------------------------------------------ bubble

    private fun syncBubble(forceTop: Boolean = false) {
        val show = ModeLogic.showToggle(
            overlayOn, Store.showBubble, front, panel?.isEditing == true, VirtualPad.status.value is VirtualPad.Status.Ready,
        )
        if (!show) { removeBubble(); return }
        val v = bubble
        if (v == null) addBubble()
        else {
            // windows stack in the order they are added: put it back above the controls
            if (forceTop) runCatching { wm.removeViewImmediate(v); wm.addView(v, bubbleParams) }
            if (v.on != panelAttached) v.setOn(panelAttached, animate = true)
        }
    }

    /** Whole display, including the cutout and bars, in the current rotation. */
    private fun screenSize(): Point {
        if (Build.VERSION.SDK_INT >= 30) return wm.maximumWindowMetrics.bounds.let { Point(it.width(), it.height()) }
        @Suppress("DEPRECATION")
        return Point().also { wm.defaultDisplay.getRealSize(it) }
    }

    /** Moves the switch to ([x], [y]), never past the edge: a spot saved in portrait may not exist in landscape. */
    private fun placeBubble(lp: WindowManager.LayoutParams, x: Int, y: Int) {
        val screen = screenSize()
        lp.x = ModeLogic.keepInside(x, lp.width, screen.x)
        lp.y = ModeLogic.keepInside(y, lp.height, screen.y)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        val v = bubble ?: return
        val lp = bubbleParams ?: return
        placeBubble(lp, Store.bubbleX, Store.bubbleY)
        runCatching { wm.updateViewLayout(v, lp) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addBubble() {
        val dp = resources.displayMetrics.density
        val v = ToggleView(this)
        v.setOn(panelAttached, animate = false)
        v.setOnClickListener { toggleControls() }
        v.setOnLongClickListener { editOverlay(); true }
        val lp = WindowManager.LayoutParams(
            (ToggleView.WIDTH_DP * dp).toInt(), (ToggleView.HEIGHT_DP * dp).toInt(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "GamepadMan switch"
            if (Build.VERSION.SDK_INT >= 30) {
                layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                fitInsetsTypes = 0
            }
        }
        placeBubble(lp, Store.bubbleX, Store.bubbleY)
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f; var downY = 0f; var startX = 0; var startY = 0
        var dragging = false; var longPressed = false
        val longPress = Runnable {
            longPressed = true
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            v.performLongClick()
        }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = lp.x; startY = lp.y
                    dragging = false; longPressed = false
                    main.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    if (!dragging && !longPressed && (abs(dx) > slop || abs(dy) > slop)) { dragging = true; main.removeCallbacks(longPress) }
                    if (dragging) {
                        placeBubble(lp, (startX + dx).toInt(), (startY + dy).toInt())
                        runCatching { wm.updateViewLayout(v, lp) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(longPress)
                    if (dragging) { Store.bubbleX = lp.x; Store.bubbleY = lp.y }
                    else if (!longPressed) { v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY); v.performClick() }
                }
                MotionEvent.ACTION_CANCEL -> main.removeCallbacks(longPress)
            }
            true
        }
        try {
            wm.addView(v, lp)
            bubble = v; bubbleParams = lp
        } catch (t: Throwable) {
            android.util.Log.e("GamepadMan", "bubble addView failed", t)
        }
    }

    private fun removeBubble() {
        bubble?.let { runCatching { wm.removeViewImmediate(it) } }
        bubble = null; bubbleParams = null
    }

    // ------------------------------------------------------------------ notification

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Controller service", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Keeps the on-screen controller running"
                setShowBadge(false)
            },
        )
    }

    private fun pi(action: String, req: Int): PendingIntent = PendingIntent.getService(
        this, req, Intent(this, PadService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun statusText(): String {
        val parts = mutableListOf<String>()
        if (overlayOn) {
            parts += when (val p = VirtualPad.status.value) {
                is VirtualPad.Status.Ready -> "Controller active" + if (panelAttached) "" else " (controls hidden)"
                is VirtualPad.Status.Starting -> p.message
                is VirtualPad.Status.Error -> p.message
                VirtualPad.Status.Off -> "Overlay on"
            }
        }
        if (btOn) {
            val s = BtGamepad.status.value
            parts += when (s.phase) {
                BtGamepad.Phase.CONNECTED -> "Bluetooth: connected to ${s.host}"
                BtGamepad.Phase.READY -> "Bluetooth: waiting for a host"
                BtGamepad.Phase.CONNECTING -> "Bluetooth: connecting to ${s.host ?: "host"}…"
                else -> "Bluetooth: ${s.message ?: s.phase.name.lowercase()}"
            }
        }
        return parts.joinToString(" • ").ifEmpty { "Starting…" }
    }

    private fun buildNotification(): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val b = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_gamepad)
            .setContentTitle("GamepadMan")
            .setContentText(statusText())
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
        if (overlayOn) {
            b.addAction(R.drawable.ic_gamepad, if (panelAttached) "Hide" else "Show", pi(ACTION_TOGGLE, 1))
            b.addAction(R.drawable.ic_pencil, "Edit layout", pi(ACTION_EDIT, 2))
        }
        b.addAction(R.drawable.ic_x, "Stop", pi(ACTION_STOP_ALL, 3))
        return b.build()
    }

    private fun updateNotification() {
        if (!overlayOn && !btOn) return
        runCatching { getSystemService(NotificationManager::class.java).notify(NOTIF_ID, buildNotification()) }
    }

    private fun publishState() {
        _state.value = State(overlayOn, panelAttached, btOn)
    }

    override fun onDestroy() {
        live = null
        main.removeCallbacks(applyFront)
        detachPanel()
        removeBubble()
        panel = null
        if (overlayOn) VirtualPad.stop()
        if (btOn) BtGamepad.stop()
        overlayOn = false; btOn = false
        publishState()
        Store.removeListener(storeListener)
        unregisterReceiver(adapterReceiver)
        scope.cancel()
        super.onDestroy()
    }
}
