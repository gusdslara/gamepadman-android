package com.gamepadman.core

import kotlin.math.hypot
import kotlin.math.min

/**
 * Turns finger drags into right-stick deflection, so the free area of the screen aims like a touchpad.
 *
 * A stick sets how fast the camera turns, a drag sets how far. So the dragged distance is kept as a
 * debt and paid back over the next frames: the deflection at each moment is whatever speed pays the
 * debt in about [TAU] seconds, up to full tilt. A slow drag aims finely, a flick turns fast, and the
 * camera stops as soon as the debt is paid.
 */
class LookPad {
    /** 1 = [FULL_SPEED] dp of drag per second is full deflection. Higher = less drag needed. */
    var sensitivity = 1f

    /** Smallest deflection sent, to get past the dead zone most games apply to the stick. */
    var antiDeadzone = 0f

    var x = 0f; private set
    var y = 0f; private set

    private var debtX = 0f
    private var debtY = 0f

    val idle: Boolean get() = debtX == 0f && debtY == 0f && x == 0f && y == 0f

    /** Adds a finger movement, in dp. */
    fun drag(dx: Float, dy: Float) {
        debtX += dx * sensitivity
        debtY += dy * sensitivity
        // A flick longer than the stick can follow must not leave the camera turning by itself.
        val max = FULL_SPEED * MAX_LAG
        val m = hypot(debtX, debtY)
        if (m > max) { debtX *= max / m; debtY *= max / m }
    }

    /** Advances by [dt] seconds and updates [x] and [y]. */
    fun step(dt: Float) {
        val debt = hypot(debtX, debtY)
        if (debt < MIN_DEBT || dt <= 0f) {
            if (debt < MIN_DEBT) { debtX = 0f; debtY = 0f; x = 0f; y = 0f }
            return
        }
        val speed = min(debt / TAU, FULL_SPEED)
        val paid = min(speed * dt, debt)
        val ux = debtX / debt
        val uy = debtY / debt
        val dz = antiDeadzone.coerceIn(0f, 0.5f)
        val out = dz + (1f - dz) * (speed / FULL_SPEED)
        x = ux * out; y = uy * out
        debtX -= ux * paid; debtY -= uy * paid
    }

    fun reset() { debtX = 0f; debtY = 0f; x = 0f; y = 0f }

    companion object {
        const val FULL_SPEED = 650f
        const val TAU = 0.035f
        const val MAX_LAG = 0.15f
        private const val MIN_DEBT = 0.4f
    }
}
