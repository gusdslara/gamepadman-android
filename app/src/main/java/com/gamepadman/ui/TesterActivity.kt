package com.gamepadman.ui

import android.hardware.input.InputManager
import android.os.Bundle
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import com.gamepadman.core.VirtualPad
import com.gamepadman.layout.Store
import com.gamepadman.service.PadService
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.gamepadman.R

/** Shows every connected gamepad and its live input, to verify the virtual controller works. */
class TesterActivity : ComponentActivity(), InputManager.InputDeviceListener {
    private val devices = mutableStateListOf<String>()
    private val pressed = mutableStateMapOf<Int, Boolean>()
    private val axes = mutableStateMapOf<Int, Float>()
    private val lastEvent = mutableStateOf("Press something on the controller…")
    private lateinit var im: InputManager
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        im = getSystemService(InputManager::class.java)
        refreshDevices()
        setContent { PadTheme { TesterScreen() } }
    }

    override fun onResume() { super.onResume(); im.registerInputDeviceListener(this, null); refreshDevices(); resumeTick.intValue++; PadService.front = Front.TESTER }
    override fun onPause() { im.unregisterInputDeviceListener(this); super.onPause(); PadService.front = Front.OTHER }
    override fun onInputDeviceAdded(deviceId: Int) = refreshDevices()
    override fun onInputDeviceRemoved(deviceId: Int) = refreshDevices()
    override fun onInputDeviceChanged(deviceId: Int) = refreshDevices()

    private fun isPad(d: InputDevice) =
        d.sources and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            d.sources and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK

    private fun refreshDevices() {
        devices.clear()
        InputDevice.getDeviceIds().toList().mapNotNull { InputDevice.getDevice(it) }.filter { isPad(it) }.forEach {
            devices += "%s  [%04x:%04x]".format(it.name, it.vendorId, it.productId)
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val src = event.source
        val fromPad = src and InputDevice.SOURCE_GAMEPAD == InputDevice.SOURCE_GAMEPAD ||
            src and InputDevice.SOURCE_JOYSTICK == InputDevice.SOURCE_JOYSTICK || KeyEvent.isGamepadButton(event.keyCode)
        if (!fromPad) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) pressed[event.keyCode] = true
        else if (event.action == KeyEvent.ACTION_UP) pressed.remove(event.keyCode)
        lastEvent.value = "${KeyEvent.keyCodeToString(event.keyCode)} ${if (event.action == KeyEvent.ACTION_DOWN) "down" else "up"} — ${event.device?.name}"
        android.util.Log.d("PadTest", lastEvent.value)
        return true
    }

    override fun dispatchGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.source and InputDevice.SOURCE_JOYSTICK != InputDevice.SOURCE_JOYSTICK || ev.action != MotionEvent.ACTION_MOVE) {
            return super.dispatchGenericMotionEvent(ev)
        }
        for (a in AXES) axes[a] = ev.getAxisValue(a)
        android.util.Log.d("PadTest", AXES.joinToString(" ") { "%s=%.2f".format(MotionEvent.axisToString(it).removePrefix("AXIS_"), axes[it]) })
        return true
    }

    companion object {
        val AXES = intArrayOf(
            MotionEvent.AXIS_X, MotionEvent.AXIS_Y, MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ,
            MotionEvent.AXIS_RX, MotionEvent.AXIS_RY, MotionEvent.AXIS_LTRIGGER, MotionEvent.AXIS_RTRIGGER,
            MotionEvent.AXIS_BRAKE, MotionEvent.AXIS_GAS, MotionEvent.AXIS_HAT_X, MotionEvent.AXIS_HAT_Y,
        )
    }

    @OptIn(ExperimentalLayoutApi::class)
    @Composable
    private fun TesterScreen() {
        val cs = MaterialTheme.colorScheme
        val ctx = LocalContext.current
        val svc by PadService.state.collectAsState()
        val pad by VirtualPad.status.collectAsState()
        var changed by remember { mutableIntStateOf(0) }
        val facts = rememberSetupFacts(resumeTick.intValue, changed)
        val fix = rememberFixer { changed++ }
        val overlay = ModeLogic.overlayCard(facts, pad.toRun(svc.overlay))

        PadScreen("Test input", onBack = { finish() }) { inner ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = inner.withMargin(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    Section("Connected controllers", R.drawable.ic_gamepad, "Anything a game would receive appears below") {
                        if (devices.isEmpty()) Text("No controller detected.", color = cs.onSurfaceVariant)
                        devices.forEach { Text(it, fontFamily = FontFamily.Monospace, style = MaterialTheme.typography.bodySmall) }
                        // The overlay is what creates the controller: offer it here instead of sending the user back.
                        when (overlay.action) {
                            ModeAction.START -> {
                                Text("Start the overlay, then use the on-screen controls here.", style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
                                Button({ PadService.send(ctx, PadService.ACTION_OVERLAY_START) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                    Icon(painterResource(R.drawable.ic_play), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Start overlay")
                                }
                            }
                            ModeAction.FIX -> overlay.fix?.let { r ->
                                CheckRow(false, r.title, r.detail) { RowAction(r.fixLabel, primary = true) { fix(r) } }
                            }
                            else -> {
                                // With the controls up they take every touch, so a button here could not be tapped.
                                val controlsUp = overlay.tone == Tone.OK && svc.controlsVisible
                                when {
                                    overlay.tone == Tone.ERROR -> Notice(overlay.detail ?: overlay.status, Tone.ERROR)
                                    overlay.tone != Tone.OK -> StatusPill(overlay.detail ?: overlay.status, overlay.tone)
                                    else -> Text(
                                        when {
                                            !controlsUp -> "The on-screen controls are hidden. Show them to test."
                                            Store.showBubble -> "Use the on-screen controls. Tap the floating switch to turn them off and reach this screen."
                                            else -> "Use the on-screen controls. Tap Hide in the notification to reach this screen."
                                        },
                                        style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                                    )
                                }
                                if (!controlsUp) OutlinedButton({ PadService.send(ctx, PadService.ACTION_OVERLAY_STOP) }, Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                                    Icon(painterResource(R.drawable.ic_square), null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Stop overlay")
                                }
                            }
                        }
                    }
                }
                item {
                    Section("Live input", R.drawable.ic_activity) {
                        Text(
                            lastEvent.value,
                            style = MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                            StickView("Left", axes[MotionEvent.AXIS_X] ?: 0f, axes[MotionEvent.AXIS_Y] ?: 0f)
                            // XPAD-style pads report the right stick on Z/RZ, generic ones on RX/RY.
                            val rx = (axes[MotionEvent.AXIS_Z] ?: 0f).takeIf { it != 0f } ?: (axes[MotionEvent.AXIS_RX] ?: 0f)
                            val ry = (axes[MotionEvent.AXIS_RZ] ?: 0f).takeIf { it != 0f } ?: (axes[MotionEvent.AXIS_RY] ?: 0f)
                            StickView("Right", rx, ry)
                        }
                        val lt = maxOf(axes[MotionEvent.AXIS_LTRIGGER] ?: 0f, axes[MotionEvent.AXIS_BRAKE] ?: 0f)
                        val rt = maxOf(axes[MotionEvent.AXIS_RTRIGGER] ?: 0f, axes[MotionEvent.AXIS_GAS] ?: 0f)
                        Bar("LT", lt); Bar("RT", rt)
                        Text(
                            "D-pad: x=%.0f y=%.0f".format(axes[MotionEvent.AXIS_HAT_X] ?: 0f, axes[MotionEvent.AXIS_HAT_Y] ?: 0f),
                            fontFamily = FontFamily.Monospace,
                        )
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (pressed.isEmpty()) Text("No buttons pressed", color = cs.onSurfaceVariant)
                            pressed.keys.sorted().forEach { k ->
                                Box(Modifier.background(cs.primaryContainer, RoundedCornerShape(8.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) {
                                    Text(KeyEvent.keyCodeToString(k).removePrefix("KEYCODE_"), color = cs.onPrimaryContainer)
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun StickView(label: String, x: Float, y: Float) {
        val cs = MaterialTheme.colorScheme
        Column(
            Modifier.clearAndSetSemantics { contentDescription = "$label stick: x %.2f, y %.2f".format(x, y) },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Canvas(Modifier.size(96.dp)) {
                val r = size.minDimension / 2f
                drawCircle(cs.surfaceVariant, r)
                drawCircle(cs.outline, r, style = Stroke(2f))
                val m = kotlin.math.hypot(x, y).coerceAtLeast(1f) // real pads report a square range
                drawCircle(cs.primary, r * 0.18f, center + Offset(x / m * r * 0.82f, y / m * r * 0.82f))
            }
            Spacer(Modifier.height(4.dp))
            Text(label, style = MaterialTheme.typography.labelMedium)
            Text("%.2f, %.2f".format(x, y), style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, maxLines = 1)
        }
    }

    @Composable
    private fun Bar(label: String, v: Float) {
        Row(
            Modifier.clearAndSetSemantics { contentDescription = "$label trigger: %.2f".format(v) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.width(40.dp), fontWeight = FontWeight.SemiBold)
            LinearProgressIndicator(progress = { v.coerceIn(0f, 1f) }, modifier = Modifier.weight(1f).height(8.dp))
            Text("%.2f".format(v), Modifier.padding(start = 8.dp), fontFamily = FontFamily.Monospace)
        }
    }
}
