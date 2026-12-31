package com.gamepadman.bt

import com.gamepadman.core.DescriptorStyle

/**
 * What the phone presents itself as in Bluetooth mode.
 *
 * Over Bluetooth Classic, Android publishes the phone's own vendor/product numbers and an app cannot
 * change them, so a host only ever sees "some gamepad" (iPhone and iPad refuse it). Over Bluetooth
 * LE those numbers are a value this app serves, so it can be a controller the host already knows.
 */
enum class BtKind(
    val label: String,
    val detail: String,
    val le: Boolean,
    val style: DescriptorStyle,
    val vendor: Int = 0,
    val product: Int = 0,
    val version: Int = 0,
) {
    XBOX(
        "Xbox Wireless Controller",
        "iPhone, iPad, Mac, Android, Android TV, Steam Deck, Windows 11. Start here.",
        true, DescriptorStyle.XBOX_LE, 0x045E, 0x0B13, 0x0520,
    ),
    DUALSENSE(
        "DualSense (experimental)",
        "PlayStation buttons on Android and Linux hosts. A real DualSense uses another kind of Bluetooth, so Apple devices may refuse it.",
        true, DescriptorStyle.DUALSENSE_LE, 0x054C, 0x0CE6, 0x0100,
    ),
    STANDARD(
        "Standard gamepad",
        "Bluetooth Classic. Older PCs, TV boxes and phones without Bluetooth LE.",
        false, DescriptorStyle.STANDARD,
    ),
    TV_REMOTE(
        "Standard gamepad for TVs",
        "The same gamepad, announced as a remote. For TVs that do not list the other options.",
        false, DescriptorStyle.STANDARD,
    );

    companion object {
        fun of(name: String?): BtKind = entries.firstOrNull { it.name == name } ?: XBOX
    }
}
