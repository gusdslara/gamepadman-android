package com.gamepadman.core

import java.util.zip.CRC32

/**
 * How one controller family looks on the wire: its HID report descriptor, its input report and the
 * feature reports a host asks for. The app always produces the 13-byte report of [HidReports]; a
 * WireFormat translates it at the very end (inside the uhid helper, or in the Bluetooth LE server),
 * so the touch code, the queue and the helper protocol are the same for every controller.
 *
 * A host that recognises a vendor/product pair reads the bytes the way that controller sends them,
 * not the way we describe them. So identity, descriptor and report always travel together.
 */
abstract class WireFormat(val descriptor: ByteArray) {
    /** One report: [id] is 0 when the descriptor has no report ids; [data] never includes the id. */
    class Report(val id: Int, val data: ByteArray)

    abstract fun encode(canonical: ByteArray): Report

    /** Answer to a GET_REPORT(feature), without the report id; null = not supported. */
    open fun feature(id: Int): ByteArray? = null

    open val featureIds: IntArray get() = IntArray(0)
    open val inputIds: IntArray get() = intArrayOf(0)
    open val outputIds: IntArray get() = IntArray(0)

    companion object {
        fun of(style: DescriptorStyle): WireFormat = when (style) {
            DescriptorStyle.XPAD, DescriptorStyle.STANDARD -> PlainFormat(style)
            DescriptorStyle.DUALSHOCK4_USB -> DualShock4Usb()
            DescriptorStyle.DUALSENSE_USB -> DualSenseUsb()
            DescriptorStyle.XBOX_LE -> XboxLe()
            DescriptorStyle.DUALSENSE_LE -> DualSenseLe()
        }

        internal fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }
}

/** Reads the fields of the canonical 13-byte report. */
internal class Canon(private val r: ByteArray) {
    private fun s16(i: Int): Int = ((r[i].toInt() and 0xFF) or (r[i + 1].toInt() shl 8))
    val lx get() = s16(0)
    val ly get() = s16(2)
    val rx get() = s16(4)
    val ry get() = s16(6)
    val lt get() = r[8].toInt() and 0xFF
    val rt get() = r[9].toInt() and 0xFF
    /** 0 = north, clockwise, 8 = centred. */
    val hat get() = r[10].toInt() and 0x0F
    val buttons get() = (r[11].toInt() and 0xFF) or ((r[12].toInt() and 0xFF) shl 8)
    fun down(bit: Int) = buttons and (1 shl bit) != 0

    companion object {
        /** -32767..32767 to 0..255 with the rest position at exactly 0x80. */
        fun axis8(v: Int): Int = ((v + 32768) shr 8).coerceIn(0, 255)
    }
}

/** The app's own report, sent as is. */
internal class PlainFormat(style: DescriptorStyle) : WireFormat(HidReports.descriptor(style)) {
    override fun encode(canonical: ByteArray) = Report(0, canonical)
}

/** Fields shared by DualShock 4 and DualSense. */
internal object Sony {
    /** Locally administered address the kernel driver uses as the controller's serial. */
    private val MAC = byteArrayOf(0x01, 0x00, 0x4D, 0x50, 0x47, 0x02)

    fun mac(id0: ByteArray): ByteArray { MAC.copyInto(id0, 0); return id0 }

    /** Hat in the low nibble, then square, cross, circle, triangle. */
    fun buttons0(c: Canon): Int {
        var b = c.hat
        if (c.down(Btn.X)) b = b or 0x10
        if (c.down(Btn.A)) b = b or 0x20
        if (c.down(Btn.B)) b = b or 0x40
        if (c.down(Btn.Y)) b = b or 0x80
        return b
    }

    /** L1 R1 L2 R2 Create Options L3 R3. L2/R2 are digital here, next to their analog bytes. */
    fun buttons1(c: Canon): Int {
        var b = 0
        if (c.down(Btn.LB)) b = b or 0x01
        if (c.down(Btn.RB)) b = b or 0x02
        if (c.lt > 0) b = b or 0x04
        if (c.rt > 0) b = b or 0x08
        if (c.down(Btn.BACK)) b = b or 0x10
        if (c.down(Btn.START)) b = b or 0x20
        if (c.down(Btn.L3)) b = b or 0x40
        if (c.down(Btn.R3)) b = b or 0x80
        return b
    }

    fun buttons2(c: Canon): Int = if (c.down(Btn.GUIDE)) 0x01 else 0

    /** CRC-32 over a one-byte seed plus the data, as Sony controllers sign Bluetooth reports. */
    fun sign(seed: Int, id: Int, data: ByteArray) {
        val crc = CRC32().apply { update(seed); update(id); update(data, 0, data.size - 4) }.value
        for (i in 0 until 4) data[data.size - 4 + i] = (crc shr (8 * i)).toByte()
    }

    /** The common block of a DualSense report (63 bytes on USB, the same block inside 0x31 on Bluetooth). */
    fun dualSenseBlock(c: Canon, out: ByteArray, at: Int, status: Int) {
        out[at] = Canon.axis8(c.lx).toByte()
        out[at + 1] = Canon.axis8(c.ly).toByte()
        out[at + 2] = Canon.axis8(c.rx).toByte()
        out[at + 3] = Canon.axis8(c.ry).toByte()
        out[at + 4] = c.lt.toByte()
        out[at + 5] = c.rt.toByte()
        out[at + 7] = buttons0(c).toByte()
        out[at + 8] = buttons1(c).toByte()
        out[at + 9] = buttons2(c).toByte()
        out[at + 32] = 0x80.toByte() // both touch points inactive
        out[at + 36] = 0x80.toByte()
        out[at + 52] = status.toByte()
    }

    fun dualSenseFeature(id: Int): ByteArray? = when (id) {
        // Motion calibration, pairing info (address) and firmware info: the driver refuses the pad without them.
        0x05 -> WireFormat.hex("fffff2ff04009d225edd922252ddba2251dd1c021c02fb1f05e0831f99df0720fcdf050000000000")
        0x09 -> mac(ByteArray(19))
        0x20 -> WireFormat.hex(
            "417567203138203230323030363a32303a323903000400130300001e000001410a" +
                "00000000000000000000040200002a000100060001000600000098d8b3b7",
        )
        else -> null
    }
}

/** DualShock 4 v2 over USB. */
internal class DualShock4Usb : WireFormat(hex(DESCRIPTOR)) {
    override val inputIds get() = intArrayOf(1)
    override val outputIds get() = intArrayOf(5)
    override val featureIds get() = intArrayOf(0x02, 0x12, 0x81, 0xA3)

    override fun encode(canonical: ByteArray): Report {
        val c = Canon(canonical)
        val o = ByteArray(63)
        o[0] = Canon.axis8(c.lx).toByte()
        o[1] = Canon.axis8(c.ly).toByte()
        o[2] = Canon.axis8(c.rx).toByte()
        o[3] = Canon.axis8(c.ry).toByte()
        o[4] = Sony.buttons0(c).toByte()
        o[5] = Sony.buttons1(c).toByte()
        o[6] = Sony.buttons2(c).toByte()
        o[7] = c.lt.toByte()
        o[8] = c.rt.toByte()
        o[29] = 0x1B // cable connected, battery full
        for (k in 0 until 3) { o[34 + k * 9] = 0x80.toByte(); o[38 + k * 9] = 0x80.toByte() }
        return Report(1, o)
    }

    override fun feature(id: Int): ByteArray? = when (id) {
        0x02 -> hex("1e000500e2fff2224fddbe224ddd8d2239dd1c021c02e31f8bdf8c1eb4de302071e01000")
        0x12 -> Sony.mac(ByteArray(15))
        0x81 -> Sony.mac(ByteArray(6))
        0xA3 -> hex(
            "4170722020382032303134000000000030393a34363a3036" + "000000000000000000010043030000005100050000800300",
        )
        else -> null
    }

    private companion object {
        // Report map of the real controller (hid-tools, sony_gamepad.py).
        const val DESCRIPTOR =
            "05010905a10185010930093109320935150026ff007508950481020939150025073500463b0165147504950181426500" +
            "05091901290e150025017501950e81020600ff0920750695011500257f8102050109330934150026ff00750895028102" +
            "0600ff09219536810285050922951f9102850409239524b102850209249524b102850809259503b102851009269504b1" +
            "02851109279502b10285120602ff0921950fb102851309229516b10285140605ff09209510b10285150921952cb10206" +
            "80ff858009209506b102858109219506b102858209229505b102858309239501b102858409249504b102858509259506" +
            "b102858609269506b102858709279523b10285880928953fb102858909299502b102859009309505b102859109319503" +
            "b102859209329503b10285930933950cb10285940934953fb10285a009409506b10285a109419501b10285a209429501" +
            "b10285a309439530b10285a40944950db10285f00947953fb10285f10948953fb10285f20949950fb10285a7094a9501" +
            "b10285a8094b9501b10285a9094c9508b10285aa094e9501b10285ab094f9539b10285ac09509539b10285ad0951950b" +
            "b10285ae09529501b10285af09539502b10285b00954953fb10285e009579502b10285b30955953fb10285b40955953f" +
            "b10285b50956953fb10285d00958953fb10285d40959953fb102c0"
    }
}

/** DualSense (PS5) over USB. */
internal class DualSenseUsb : WireFormat(hex(DESCRIPTOR)) {
    override val inputIds get() = intArrayOf(1)
    override val outputIds get() = intArrayOf(2)
    override val featureIds get() = intArrayOf(0x05, 0x09, 0x20)

    override fun encode(canonical: ByteArray): Report {
        val o = ByteArray(63)
        Sony.dualSenseBlock(Canon(canonical), o, 0, 0x2A) // charging complete
        return Report(1, o)
    }

    override fun feature(id: Int) = Sony.dualSenseFeature(id)

    private companion object {
        const val DESCRIPTOR =
            "05010905a1018501093009310932093509330934150026ff007508950681020600ff0920950181020501093915002507" +
            "3500463b016514750495018142650005091901290f150025017501950f81020600ff0921950d81020600ff0922150026" +
            "ff0075089534810285020923952f9102850509239528b10285080924952fb102850909249513b102850a0925951ab102" +
            "85200926953fb102852109279504b10285220940953fb10285800928953fb10285810929953fb1028582092a9509b102" +
            "8583092b953fb1028584092c953fb1028585092d9502b10285a0092e9501b10285e0092f953fb10285f00930953fb102" +
            "85f10931953fb10285f20932950fb102c0"
    }
}

/**
 * DualSense as it talks over Bluetooth. It starts with the short report 0x01; once a host has read a
 * feature report (what Sony-aware drivers do first) it switches to the full, signed report 0x31.
 */
internal class DualSenseLe : WireFormat(hex(DESCRIPTOR)) {
    override val inputIds get() = intArrayOf(0x01, 0x31)
    override val outputIds get() = intArrayOf(0x31)
    override val featureIds get() = intArrayOf(0x05, 0x09, 0x20)

    @Volatile var full = false

    override fun encode(canonical: ByteArray): Report {
        val c = Canon(canonical)
        if (full) {
            val o = ByteArray(77)
            Sony.dualSenseBlock(c, o, 1, 0x0A)
            Sony.sign(0xA1, 0x31, o)
            return Report(0x31, o)
        }
        return Report(
            0x01,
            byteArrayOf(
                Canon.axis8(c.lx).toByte(), Canon.axis8(c.ly).toByte(), Canon.axis8(c.rx).toByte(), Canon.axis8(c.ry).toByte(),
                Sony.buttons0(c).toByte(), Sony.buttons1(c).toByte(), Sony.buttons2(c).toByte(), c.lt.toByte(), c.rt.toByte(),
            ),
        )
    }

    override fun feature(id: Int): ByteArray? {
        val f = Sony.dualSenseFeature(id) ?: return null
        full = true
        Sony.sign(0xA3, id, f)
        return f
    }

    private companion object {
        const val DESCRIPTOR =
            "05010905a10185010930093109320935150026ff007508950481020939150025073500463b0165147504950181426500" +
            "05091901290e150025017501950e8102750695018101050109330934150026ff007508950281020600ff150026ff0075" +
            "08954d853109319102093b810285320932958d91028533093395cd910285340934960d01910285350935964d01910285" +
            "360936968d0191028537093796cd01910285380938960d0291028539093996220291020680ff850509339528b1028508" +
            "0934952fb102850909249513b10285200926953fb10285220940953fb10285800928953fb10285810929953fb1028582" +
            "092a9509b1028583092b953fb10285f10931953fb10285f20932950fb10285f00930953fb102c0"
    }
}

/**
 * Xbox Series X|S controller over Bluetooth LE (045E:0B13), the wireless pad that iPhone, iPad, Mac,
 * Android and Windows all know. Report map dumped from the real controller by thor-sidepad (MIT).
 */
internal class XboxLe : WireFormat(hex(DESCRIPTOR)) {
    override val inputIds get() = intArrayOf(1)
    override val outputIds get() = intArrayOf(3)

    override fun encode(canonical: ByteArray): Report {
        val c = Canon(canonical)
        val o = ByteArray(16)
        fun put(i: Int, v: Int) { o[i] = v.toByte(); o[i + 1] = (v shr 8).toByte() }
        put(0, c.lx + 32768); put(2, c.ly + 32768); put(4, c.rx + 32768); put(6, c.ry + 32768)
        put(8, c.lt * 1023 / 255); put(10, c.rt * 1023 / 255)
        o[12] = (if (c.hat > 7) 0 else c.hat + 1).toByte() // 1 = north, 0 = centred
        put(13, c.buttons) // same order: A B - X Y - LB RB - - View Menu Guide L3 R3
        return Report(1, o)
    }

    private companion object {
        const val DESCRIPTOR =
            "05010905a10185010901a10009300931150027ffff0000950275108102c00901a10009320935150027ffff0000950275" +
            "108102c0050209c5150026ff039501750a810215002500750695018103050209c4150026ff039501750a810215002500" +
            "75069501810305010939150125083500463b016614007504950181427504950115002500350045006500810305091901" +
            "290f150025017501950f810215002500750195018103050c0ab200150025019501750181021500250075079501810305" +
            "0f09218503a102099715002501750495019102150025007504950191030970150025647508950491020950660110550e" +
            "150026ff0075089501910209a7150026ff0075089501910265005500097c150026ff00750895019102c0c0"
    }
}
