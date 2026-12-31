package com.gamepadman

import com.gamepadman.core.Btn
import com.gamepadman.core.DescriptorStyle
import com.gamepadman.core.Dpad
import com.gamepadman.core.HidReports
import com.gamepadman.core.PadState
import com.gamepadman.core.WireFormat
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.zip.CRC32

class WireFormatTest {
    private fun canon(block: PadState.() -> Unit = {}) =
        ByteArray(HidReports.LEN).also { HidReports.encode(PadState().apply(block), it) }

    private fun ByteArray.u(i: Int) = this[i].toInt() and 0xFF
    private fun ByteArray.u16(i: Int) = u(i) or (u(i + 1) shl 8)

    /** Bits of each input report as the descriptor declares them, by report id. */
    private fun inputBits(d: ByteArray): Map<Int, Int> {
        var i = 0; var size = 0; var count = 0; var id = 0
        val out = HashMap<Int, Int>()
        val stack = ArrayDeque<Triple<Int, Int, Int>>()
        while (i < d.size) {
            val b = d.u(i)
            val n = if (b and 3 == 3) 4 else b and 3
            var v = 0
            for (k in 0 until n) v = v or (d.u(i + 1 + k) shl (8 * k))
            when (b and 0xFC) {
                0x74 -> size = v
                0x94 -> count = v
                0x84 -> id = v
                0x80 -> out[id] = (out[id] ?: 0) + size * count
                0xA4 -> stack.addLast(Triple(size, count, id))
                0xB4 -> stack.removeLast().let { size = it.first; count = it.second; id = it.third }
            }
            i += 1 + n
        }
        assertEquals("descriptor parses to its exact end", d.size, i)
        return out
    }

    @Test fun reportsHaveTheLengthTheirDescriptorDeclares() {
        for (style in DescriptorStyle.entries) {
            val w = WireFormat.of(style)
            val r = w.encode(canon())
            assertEquals("$style", inputBits(w.descriptor)[r.id], r.data.size * 8)
        }
        val full = WireFormat.of(DescriptorStyle.DUALSENSE_LE)
        full.feature(0x05)
        val r = full.encode(canon())
        assertEquals(0x31, r.id)
        assertEquals(inputBits(full.descriptor)[0x31], r.data.size * 8)
    }

    @Test fun restingSticksAreExactlyCentred() {
        for (style in listOf(DescriptorStyle.DUALSHOCK4_USB, DescriptorStyle.DUALSENSE_USB, DescriptorStyle.DUALSENSE_LE)) {
            val d = WireFormat.of(style).encode(canon()).data
            for (i in 0..3) assertEquals("$style axis $i", 0x80, d.u(i))
        }
        val x = WireFormat.of(DescriptorStyle.XBOX_LE).encode(canon()).data
        for (i in 0..3) assertEquals(0x8000, x.u16(i * 2))
        assertEquals("hat centred", 0, x.u(12))
    }

    @Test fun faceButtonsKeepTheirPositionOnSonyPads() {
        val at = mapOf(DescriptorStyle.DUALSHOCK4_USB to 4, DescriptorStyle.DUALSENSE_USB to 7, DescriptorStyle.DUALSENSE_LE to 4)
        for ((style, i) in at) {
            val w = WireFormat.of(style)
            fun b(bit: Int) = w.encode(canon { buttons = 1 shl bit }).data.u(i)
            assertEquals("bottom = cross", 0x28, b(Btn.A))
            assertEquals("right = circle", 0x48, b(Btn.B))
            assertEquals("left = square", 0x18, b(Btn.X))
            assertEquals("top = triangle", 0x88, b(Btn.Y))
        }
    }

    @Test fun triggersAndHatReachTheirFields() {
        val s = canon { lt = 1f; rt = 1f; dpad = Dpad.DOWN or Dpad.RIGHT; rx = 1f; ry = -1f }
        val ds = WireFormat.of(DescriptorStyle.DUALSENSE_USB).encode(s).data
        assertEquals(255, ds.u(4)); assertEquals(255, ds.u(5))
        assertEquals(3, ds.u(7)); assertEquals(0x0C, ds.u(8))
        assertEquals(255, ds.u(2)); assertEquals(0, ds.u(3))
        val x = WireFormat.of(DescriptorStyle.XBOX_LE).encode(s).data
        assertEquals(1023, x.u16(8)); assertEquals(1023, x.u16(10))
        assertEquals("1 = north, clockwise", 4, x.u(12))
        assertEquals(65535, x.u16(4)); assertEquals(1, x.u16(6))
    }

    @Test fun xboxButtonsUseTheRealOrder() {
        val w = WireFormat.of(DescriptorStyle.XBOX_LE)
        assertEquals(1, w.encode(canon { buttons = 1 shl Btn.A }).data.u16(13))
        assertEquals(1 shl 3, w.encode(canon { buttons = 1 shl Btn.X }).data.u16(13))
        assertEquals(1 shl 14, w.encode(canon { buttons = 1 shl Btn.R3 }).data.u16(13))
    }

    @Test fun bluetoothDualSenseSwitchesToSignedReports() {
        val w = WireFormat.of(DescriptorStyle.DUALSENSE_LE)
        assertEquals(1, w.encode(canon()).id)
        val f = w.feature(0x09)!!
        assertEquals(19, f.size)
        fun crc(seed: Int, id: Int, d: ByteArray): Long =
            CRC32().apply { update(seed); update(id); update(d, 0, d.size - 4) }.value
        fun stored(d: ByteArray) = (0..3).sumOf { d.u(d.size - 4 + it).toLong() shl (8 * it) }
        assertEquals(crc(0xA3, 0x09, f), stored(f))
        val r = w.encode(canon { buttons = 1 shl Btn.A })
        assertEquals(crc(0xA1, 0x31, r.data), stored(r.data))
    }

    @Test fun driversGetTheFeatureReportsTheyAskFor() {
        val ds = WireFormat.of(DescriptorStyle.DUALSENSE_USB)
        assertEquals(40, ds.feature(0x05)!!.size); assertEquals(19, ds.feature(0x09)!!.size); assertEquals(63, ds.feature(0x20)!!.size)
        val d4 = WireFormat.of(DescriptorStyle.DUALSHOCK4_USB)
        assertEquals(36, d4.feature(0x02)!!.size); assertEquals(15, d4.feature(0x12)!!.size); assertEquals(48, d4.feature(0xA3)!!.size)
        assertNotNull(d4.feature(0x81)); assertNull(ds.feature(0x77))
    }

    @Test fun plainFormatIsUntouched() {
        val c = canon { buttons = 1 shl Btn.B; lx = 0.5f }
        assertArrayEquals(c, WireFormat.of(DescriptorStyle.XPAD).encode(c).data)
    }
}
