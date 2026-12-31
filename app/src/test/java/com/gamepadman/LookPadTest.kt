package com.gamepadman

import com.gamepadman.core.LookPad
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class LookPadTest {
    private val frame = 1f / 60

    /** Camera travel, in the drag's own dp: deflection (without the dead zone jump) times time. */
    private fun travel(pad: LookPad, drags: List<Float>, frames: Int = 60): Float {
        var sum = 0f
        for (i in 0 until frames) {
            drags.getOrNull(i)?.let { pad.drag(it, 0f) }
            pad.step(frame)
            sum += pad.x * LookPad.FULL_SPEED * frame
        }
        return sum
    }

    @Test fun cameraTravelsWhatTheFingerDragged() {
        assertEquals(60f, travel(LookPad(), List(20) { 3f }), 2f)
        assertEquals(-60f, travel(LookPad(), List(20) { -3f }), 2f)
    }

    @Test fun sensitivityScalesTheTravel() =
        assertEquals(120f, travel(LookPad().apply { sensitivity = 2f }, List(20) { 3f }), 3f)

    @Test fun stopsByItselfWhenTheFingerStops() {
        val p = LookPad()
        p.drag(40f, 10f)
        var n = 0
        while (!p.idle && n < 600) { p.step(frame); n++ }
        assertTrue("stopped after $n frames", n < 20)
        assertEquals(0f, p.x, 0f); assertEquals(0f, p.y, 0f)
    }

    @Test fun aHugeFlickIsFullTiltButShort() {
        val p = LookPad()
        p.drag(5000f, -5000f)
        p.step(frame)
        assertEquals(1f, hypot(p.x, p.y), 0.01f)
        assertTrue(p.x > 0 && p.y < 0)
        var n = 0
        while (!p.idle && n < 600) { p.step(frame); n++ }
        assertTrue("kept turning for $n frames", n < 30)
    }

    @Test fun smallDragsGetPastTheDeadZone() {
        val p = LookPad().apply { antiDeadzone = 0.2f }
        p.drag(1f, 0f); p.step(frame)
        assertTrue(p.x >= 0.2f && p.x < 0.35f)
    }
}
