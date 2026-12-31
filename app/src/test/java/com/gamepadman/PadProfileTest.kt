package com.gamepadman

import com.gamepadman.layout.Ctl
import com.gamepadman.layout.LookMode
import com.gamepadman.layout.PadProfile
import com.gamepadman.layout.PadStyle
import com.gamepadman.layout.Shape
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PadProfileTest {
    private fun roundTrip(p: PadProfile) = PadProfile.fromJson(JSONObject(p.toJson().toString()))

    @Test fun everyNewFieldSurvivesSaving() {
        val p = PadProfile("Mine", style = PadStyle.PLAYSTATION, lookMode = LookMode.STICK, lookSensitivity = 1.7f, volumeUp = Ctl.RT)
        p.cfg(Ctl.X).apply { icon = "lib:jump"; badge = false; frame = false; color = -0x1ab7b3; opacity = 0.4f; shape = Shape.SQUARE }
        val q = roundTrip(p.copy())
        assertEquals(PadStyle.PLAYSTATION, q.style); assertEquals(LookMode.STICK, q.lookMode)
        assertEquals(1.7f, q.lookSensitivity, 0.001f); assertEquals(Ctl.RT, q.volumeUp); assertNull(q.volumeDown)
        q.cfg(Ctl.X).let {
            assertEquals("lib:jump", it.icon); assertFalse(it.badge); assertFalse(it.frame)
            assertEquals(-0x1ab7b3, it.color); assertEquals(0.4f, it.opacity!!, 0.001f); assertEquals(Shape.SQUARE, it.shape)
        }
        assertNull(q.cfg(Ctl.A).color); assertNull(q.cfg(Ctl.A).opacity)
    }

    @Test fun profilesFromOlderVersionsKeepTheirLayout() {
        val old = """{"name":"Old","opacity":0.5,"stickMode":"FLOATING","controls":[{"c":"A","x":0.4,"y":0.3,"s":0.2,"v":false}]}"""
        val p = PadProfile.fromJson(JSONObject(old))
        assertEquals(PadStyle.XBOX, p.style); assertEquals(LookMode.SWIPE, p.lookMode)
        p.cfg(Ctl.A).let { assertEquals(0.4f, it.x, 0.001f); assertFalse(it.visible); assertNull(it.icon); assertTrue(it.badge) }
    }

    @Test fun changingTheStyleKeepsIcons() {
        val p = PadProfile("x"); p.cfg(Ctl.A).icon = "lib:jump"
        p.applyStyle(PadStyle.PLAYSTATION)
        assertEquals("lib:jump", p.cfg(Ctl.A).icon)
        assertTrue("sticks low and level", p.cfg(Ctl.LS).y == p.cfg(Ctl.RS).y)
    }

    @Test fun swipeModeRemovesOnlyTheRightStick() {
        val p = PadProfile("x")
        assertEquals(listOf(Ctl.RS), p.controls.filter { !p.isActive(it) }.map { it.ctl })
        p.lookMode = LookMode.STICK
        assertTrue(p.controls.all { p.isActive(it) })
    }

    @Test fun labelsFollowThePositionOfEachBrand() {
        assertEquals("Cross", Ctl.A.labelIn(PadStyle.PLAYSTATION)); assertEquals("B", Ctl.A.labelIn(PadStyle.NINTENDO))
        assertEquals("ZR", Ctl.RT.labelIn(PadStyle.NINTENDO)); assertEquals("L1", Ctl.LB.labelIn(PadStyle.PLAYSTATION))
    }

    /** Built-in layouts on the screens phones really have: nothing overlaps, nothing leaves the screen. */
    @Test fun builtInLayoutsDoNotOverlap() {
        val bad = mutableListOf<String>()
        for (style in PadStyle.entries) for (aspect in listOf(16f / 9, 20f / 9)) {
            val boxes = PadProfile.builtIn(style).controls.map { c ->
                val r = c.size / 2
                val pill = c.shape == Shape.PILL
                val w = if (pill) r * 1.25f else r
                val h = if (pill) r * 0.72f else r
                Triple(c, floatArrayOf(c.x * aspect - w, c.y - h, c.x * aspect + w, c.y + h), pill)
            }
            for ((c, b) in boxes.map { it.first to it.second }) {
                if (!(b[0] >= -0.001f && b[1] >= 0 && b[2] <= aspect + 0.001f && b[3] <= 1.001f)) bad += "$style $aspect: ${c.ctl} off screen"
            }
            for (i in boxes.indices) for (j in i + 1 until boxes.size) {
                val (a, p) = boxes[i]; val (b, q) = boxes[j]
                val round = !boxes[i].third && !boxes[j].third // the D-pad is touched as a circle too
                val dx = (a.x - b.x) * aspect; val dy = a.y - b.y
                val hit = if (round) dx * dx + dy * dy < ((a.size + b.size) / 2 * 0.97f).let { it * it }
                else p[0] < q[2] && q[0] < p[2] && p[1] < q[3] && q[1] < p[3]
                if (hit) bad += "$style $aspect: ${a.ctl} over ${b.ctl}"
            }
        }
        assertEquals(emptyList<String>(), bad)
    }
}
