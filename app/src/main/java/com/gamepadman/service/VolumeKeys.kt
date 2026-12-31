package com.gamepadman.service

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.gamepadman.adb.Activator
import com.gamepadman.layout.Ctl
import com.gamepadman.ui.GamepadView

/**
 * Sends the volume buttons to the controls on screen, as the button chosen in the profile. Without a
 * mapping, while editing, or with the controls hidden, the keys keep changing the volume.
 */
object VolumeKeys {
    private var pad: GamepadView? = null

    /** What each key pressed, so its release goes to the same place even if the profile changed. */
    private val held = HashMap<Int, Pair<GamepadView, Ctl>>()

    fun attach(v: GamepadView) { pad = v }

    fun detach(v: GamepadView) { if (pad === v) pad = null }

    /** True when the key was used by the controller. Main thread only. */
    fun handle(e: KeyEvent): Boolean {
        if (e.keyCode != KeyEvent.KEYCODE_VOLUME_UP && e.keyCode != KeyEvent.KEYCODE_VOLUME_DOWN) return false
        if (e.action == KeyEvent.ACTION_UP) {
            val (v, ctl) = held.remove(e.keyCode) ?: return false
            v.pressHardware(ctl, held.values.any { it.second == ctl })
            return true
        }
        if (held.containsKey(e.keyCode)) return true // auto-repeat
        val v = pad ?: return false
        if (v.editMode) return false
        val ctl = (if (e.keyCode == KeyEvent.KEYCODE_VOLUME_UP) v.profile.volumeUp else v.profile.volumeDown) ?: return false
        held[e.keyCode] = v to ctl
        v.pressHardware(ctl, true)
        return true
    }
}

/**
 * Needed only for volume keys over a game: Android delivers keys to the focused app, and an
 * accessibility key filter is the one public way to see them first. It reads no screen content.
 */
class VolumeKeysService : AccessibilityService() {
    override fun onKeyEvent(event: KeyEvent): Boolean = VolumeKeys.handle(event)
    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    companion object {
        private fun component(ctx: Context) = ComponentName(ctx, VolumeKeysService::class.java)

        private fun enabledList(ctx: Context): List<String> =
            Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
                .orEmpty().split(':').filter { it.isNotBlank() }

        fun isEnabled(ctx: Context): Boolean =
            enabledList(ctx).any { ComponentName.unflattenFromString(it) == component(ctx) }

        /** Turns itself on when the activation granted the permission; otherwise opens the system screen. */
        fun enable(ctx: Context) {
            if (Activator.hasSecureSettings(ctx)) {
                val ok = runCatching {
                    val list = enabledList(ctx) + component(ctx).flattenToString()
                    Settings.Secure.putString(
                        ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list.joinToString(":"),
                    )
                    Settings.Secure.putInt(ctx.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
                }.isSuccess
                if (ok) return
            }
            runCatching { ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
        }
    }
}
