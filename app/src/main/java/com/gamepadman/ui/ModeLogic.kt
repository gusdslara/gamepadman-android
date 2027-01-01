package com.gamepadman.ui

/*
 * What the screens decide from the app state: which requirement is missing, what a mode card says and
 * which action it offers. Plain Kotlin on purpose (no Android types), so every state is unit tested.
 */

enum class Tone { OK, WARN, ERROR, IDLE }

/** Something the user has to grant or turn on. [required] ones block a mode; the others are extras. */
enum class Requirement(val title: String, val detail: String, val fixLabel: String, val required: Boolean) {
    ACTIVATION(
        "Activation", "One-time setup inside the app (Wireless debugging). No PC or root needed.", "Activate", true,
    ),
    DISPLAY_OVER_APPS("Display over other apps", "Needed to draw the controls on top of games.", "Allow", true),
    NEARBY_DEVICES("Nearby devices permission", "Lets GamepadMan talk to the paired host.", "Allow", true),
    BLUETOOTH_ON("Bluetooth on", "Turn on Bluetooth on this phone.", "Turn on", true),
    NOTIFICATIONS("Notifications", "Shows the Hide / Edit / Stop controls while playing.", "Allow", false),
    BATTERY("Unrestricted battery", "Prevents the system from closing the controller.", "Allow", false),
    VOLUME_KEYS(
        "Volume buttons over games",
        "Android asks for an accessibility service to see the keys while a game is open. Not needed in Bluetooth mode.",
        "Turn on", false,
    ),
}

/** Everything that can be granted or missing. Pass `true` where the Android version does not ask for it. */
data class SetupFacts(
    val activated: Boolean,
    val canOverlay: Boolean,
    val notificationsOk: Boolean = true,
    val batteryOk: Boolean = true,
    /** A volume key is mapped to a button in the active profile. */
    val volumeKeysMapped: Boolean = false,
    val volumeKeysOk: Boolean = true,
    /** The phone has a Bluetooth adapter at all. */
    val btSupported: Boolean = true,
    val btPermission: Boolean = true,
    val btOn: Boolean = true,
)

enum class PadPhase { OFF, STARTING, READY, ERROR }

/** The on-screen overlay. [message] is the controller name when READY, else the progress or error text. */
data class OverlayRun(
    val running: Boolean,
    val pad: PadPhase = PadPhase.OFF,
    val message: String? = null,
    val needsActivation: Boolean = false,
)

enum class BtPhase { OFF, UNSUPPORTED, NO_PERMISSION, BT_DISABLED, STARTING, READY, CONNECTING, CONNECTED, ERROR }

data class BtRun(val running: Boolean, val phase: BtPhase = BtPhase.OFF, val host: String? = null, val message: String? = null)

/** NONE: this phone cannot do it, so the button is disabled. */
enum class ModeAction { START, STOP, PLAY, FIX, NONE }

/**
 * One mode on the home screen.
 * [status] is short enough for a narrow card, [detail] is the full sentence (shown where there is room).
 * [fix] is what the primary action leads to when [action] is FIX. [canStop] adds a separate Stop.
 */
data class ModeCard(
    val status: String,
    val tone: Tone,
    val action: ModeAction,
    val fix: Requirement? = null,
    val detail: String? = null,
    val canStop: Boolean = false,
    /** The error can be solved in the Activation screen. */
    val offerActivation: Boolean = false,
)

/** Which of the app's own screens is showing, seen by the overlay that is drawn on top of everything. */
enum class Front {
    /** A game, another app, or nothing. */
    OTHER,
    /** Home, settings, Bluetooth, activation: things to tap. */
    APP,
    /** Test input: the overlay is what is being tested there. */
    TESTER,
    /** Layout editor and Bluetooth play: they draw controls of their own. */
    OWN_CONTROLS,
}

/** ASIDE: faint and not touchable. HIDDEN: not drawn and not touchable. */
enum class OverlayTouch { ACTIVE, ASIDE, HIDDEN }

object ModeLogic {
    /** The overlay takes every touch of the screen, so it has to step back where something below is to be tapped. */
    fun overlayTouch(front: Front, editing: Boolean, pickerOpen: Boolean, padReady: Boolean): OverlayTouch = when {
        pickerOpen -> OverlayTouch.ASIDE
        // also in the middle of an edit: it is still there when the game comes back
        front == Front.APP || front == Front.OWN_CONTROLS -> OverlayTouch.HIDDEN
        editing -> OverlayTouch.ACTIVE
        // nothing to test before the controller exists
        front == Front.TESTER && !padReady -> OverlayTouch.HIDDEN
        else -> OverlayTouch.ACTIVE
    }

    /** The floating on/off switch: over games, and in Test input once there is something to test. */
    fun showToggle(overlayOn: Boolean, enabled: Boolean, front: Front, editing: Boolean, padReady: Boolean): Boolean =
        overlayOn && enabled && !editing && (front == Front.OTHER || front == Front.TESTER && padReady)

    /** Start of something [size] long so that all of it stays within [screen]. */
    fun keepInside(start: Int, size: Int, screen: Int): Int = start.coerceIn(0, maxOf(0, screen - size))

    /** Required things the overlay still lacks, in the order the user should solve them. */
    fun overlayMissing(f: SetupFacts): List<Requirement> = buildList {
        if (!f.activated) add(Requirement.ACTIVATION)
        if (!f.canOverlay) add(Requirement.DISPLAY_OVER_APPS)
    }

    fun bluetoothMissing(f: SetupFacts): List<Requirement> = buildList {
        if (!f.btSupported) return@buildList
        if (!f.btPermission) add(Requirement.NEARBY_DEVICES)
        // Android only tells whether Bluetooth is on after the permission, so one thing at a time.
        else if (!f.btOn) add(Requirement.BLUETOOTH_ON)
    }

    fun optionalMissing(f: SetupFacts): List<Requirement> = buildList {
        if (!f.notificationsOk) add(Requirement.NOTIFICATIONS)
        if (!f.batteryOk) add(Requirement.BATTERY)
        if (f.volumeKeysMapped && !f.volumeKeysOk) add(Requirement.VOLUME_KEYS)
    }

    fun overlayCard(f: SetupFacts, run: OverlayRun): ModeCard {
        if (run.running) {
            return when (run.pad) {
                PadPhase.READY -> ModeCard("Active", Tone.OK, ModeAction.STOP, detail = "Active — ${run.message ?: "controller"}")
                PadPhase.ERROR -> ModeCard(
                    "Error", Tone.ERROR, ModeAction.STOP, detail = run.message ?: "Error", offerActivation = run.needsActivation,
                )
                PadPhase.STARTING -> ModeCard("Starting…", Tone.WARN, ModeAction.STOP, detail = run.message)
                PadPhase.OFF -> ModeCard("Connecting…", Tone.WARN, ModeAction.STOP)
            }
        }
        return when (val missing = overlayMissing(f).firstOrNull()) {
            null -> ModeCard("Off", Tone.IDLE, ModeAction.START)
            Requirement.ACTIVATION -> ModeCard("Needs activation", Tone.WARN, ModeAction.FIX, missing, missing.detail)
            else -> ModeCard("Needs permission", Tone.WARN, ModeAction.FIX, missing, missing.detail)
        }
    }

    fun bluetoothCard(f: SetupFacts, run: BtRun): ModeCard {
        if (!f.btSupported) {
            return ModeCard("Not available", Tone.IDLE, ModeAction.NONE, detail = "This device has no Bluetooth", canStop = run.running)
        }
        val missing = bluetoothMissing(f).firstOrNull()
        if (missing != null) {
            val off = missing == Requirement.BLUETOOTH_ON
            return ModeCard(
                status = if (off) "Bluetooth is off" else "Needs permission",
                tone = if (run.running) Tone.ERROR else Tone.WARN,
                action = ModeAction.FIX, fix = missing,
                detail = if (off) "Bluetooth is off" else "Bluetooth permission needed",
                canStop = run.running,
            )
        }
        val failure = run.phase == BtPhase.ERROR || run.phase == BtPhase.UNSUPPORTED
        if (!run.running) {
            return if (failure) ModeCard("Error", Tone.ERROR, ModeAction.START, detail = run.message ?: "Error")
            else ModeCard("Off", Tone.IDLE, ModeAction.START)
        }
        val card = when (run.phase) {
            BtPhase.CONNECTED -> ModeCard("Connected", Tone.OK, ModeAction.PLAY, detail = "Connected to ${run.host ?: "host"}")
            BtPhase.READY -> ModeCard("Waiting for host", Tone.WARN, ModeAction.PLAY, detail = "Ready — waiting for a host to connect")
            BtPhase.OFF, BtPhase.STARTING, BtPhase.CONNECTING -> ModeCard("Connecting…", Tone.WARN, ModeAction.PLAY)
            BtPhase.NO_PERMISSION -> ModeCard("Needs permission", Tone.ERROR, ModeAction.PLAY, detail = "Bluetooth permission needed")
            BtPhase.BT_DISABLED -> ModeCard("Bluetooth is off", Tone.ERROR, ModeAction.PLAY, detail = "Bluetooth is off")
            BtPhase.UNSUPPORTED, BtPhase.ERROR -> ModeCard("Error", Tone.ERROR, ModeAction.PLAY, detail = run.message ?: "Error")
        }
        return card.copy(canStop = true)
    }

    /**
     * What the home screen lists under the two cards: everything missing that the cards' own buttons do
     * not already lead to. Required first. Empty when there is nothing to do, so it takes no space.
     */
    fun homeExtras(f: SetupFacts, overlay: ModeCard, bluetooth: ModeCard): List<Requirement> =
        (overlayMissing(f) + bluetoothMissing(f) + optionalMissing(f)).filter { it != overlay.fix && it != bluetooth.fix }

    enum class ActivationStep { DEVELOPER_OPTIONS, WIRELESS_DEBUGGING, PAIR, START_HELPER }

    /** The step the user should do now in the Activation screen, or null when nothing is pending. */
    fun activationNext(devOptions: Boolean, wirelessDebugging: Boolean, paired: Boolean, autoStart: Boolean, helperAlive: Boolean): ActivationStep? =
        when {
            helperAlive -> null
            paired && autoStart -> null
            paired -> ActivationStep.START_HELPER
            !devOptions -> ActivationStep.DEVELOPER_OPTIONS
            !wirelessDebugging -> ActivationStep.WIRELESS_DEBUGGING
            else -> ActivationStep.PAIR
        }
}
