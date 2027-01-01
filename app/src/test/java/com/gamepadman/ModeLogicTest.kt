package com.gamepadman

import com.gamepadman.bt.BtGamepad
import com.gamepadman.ui.BtPhase
import com.gamepadman.ui.BtRun
import com.gamepadman.ui.Front
import com.gamepadman.ui.ModeAction
import com.gamepadman.ui.ModeLogic
import com.gamepadman.ui.ModeLogic.ActivationStep
import com.gamepadman.ui.OverlayRun
import com.gamepadman.ui.OverlayTouch
import com.gamepadman.ui.PadPhase
import com.gamepadman.ui.Requirement
import com.gamepadman.ui.SetupFacts
import com.gamepadman.ui.Tone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModeLogicTest {
    private val allSet = SetupFacts(activated = true, canOverlay = true)
    private val off = OverlayRun(running = false)
    private val btOff = BtRun(running = false)

    // ---- overlay card

    @Test fun overlayStartsFromHomeWhenEverythingIsGranted() {
        val c = ModeLogic.overlayCard(allSet, off)
        assertEquals(ModeAction.START, c.action)
        assertNull(c.fix)
        assertEquals(Tone.IDLE, c.tone)
        assertEquals("Off", c.status)
    }

    @Test fun overlayWithoutActivationLeadsToActivation() {
        val c = ModeLogic.overlayCard(allSet.copy(activated = false), off)
        assertEquals(ModeAction.FIX, c.action)
        assertEquals(Requirement.ACTIVATION, c.fix)
        assertEquals(Tone.WARN, c.tone)
        assertEquals("Needs activation", c.status)
    }

    @Test fun overlayWithoutDisplayPermissionLeadsToIt() {
        val c = ModeLogic.overlayCard(allSet.copy(canOverlay = false), off)
        assertEquals(ModeAction.FIX, c.action)
        assertEquals(Requirement.DISPLAY_OVER_APPS, c.fix)
        assertEquals("Needs permission", c.status)
    }

    @Test fun overlayMissingBothAsksForActivationFirst() {
        val f = allSet.copy(activated = false, canOverlay = false)
        assertEquals(listOf(Requirement.ACTIVATION, Requirement.DISPLAY_OVER_APPS), ModeLogic.overlayMissing(f))
        assertEquals(Requirement.ACTIVATION, ModeLogic.overlayCard(f, off).fix)
    }

    @Test fun optionalExtrasNeverBlockTheOverlay() {
        val f = allSet.copy(notificationsOk = false, batteryOk = false, volumeKeysMapped = true, volumeKeysOk = false)
        assertEquals(ModeAction.START, ModeLogic.overlayCard(f, off).action)
    }

    @Test fun runningOverlayAlwaysOffersStop() {
        // even when a requirement was revoked meanwhile: the user must be able to stop it
        val revoked = allSet.copy(activated = false, canOverlay = false)
        for (phase in PadPhase.entries) {
            val c = ModeLogic.overlayCard(revoked, OverlayRun(true, phase, "x"))
            assertEquals(phase.name, ModeAction.STOP, c.action)
            assertNull(c.fix)
        }
    }

    @Test fun runningOverlayStatusFollowsTheController() {
        val ready = ModeLogic.overlayCard(allSet, OverlayRun(true, PadPhase.READY, "Xbox 360 Controller"))
        assertEquals("Active", ready.status)
        assertEquals(Tone.OK, ready.tone)
        assertEquals("Active — Xbox 360 Controller", ready.detail)

        val starting = ModeLogic.overlayCard(allSet, OverlayRun(true, PadPhase.STARTING, "Starting the controller helper…"))
        assertEquals(Tone.WARN, starting.tone)
        assertEquals("Starting the controller helper…", starting.detail)

        val connecting = ModeLogic.overlayCard(allSet, OverlayRun(true, PadPhase.OFF))
        assertEquals("Connecting…", connecting.status)
        assertEquals(Tone.WARN, connecting.tone)
    }

    @Test fun overlayErrorKeepsTheMessageAndOffersActivationOnlyWhenItHelps() {
        val needs = ModeLogic.overlayCard(allSet, OverlayRun(true, PadPhase.ERROR, "Not activated yet", needsActivation = true))
        assertEquals(Tone.ERROR, needs.tone)
        assertEquals("Not activated yet", needs.detail)
        assertTrue(needs.offerActivation)

        val other = ModeLogic.overlayCard(allSet, OverlayRun(true, PadPhase.ERROR, "uhid failed"))
        assertEquals("uhid failed", other.detail)
        assertFalse(other.offerActivation)

        assertEquals("Error", ModeLogic.overlayCard(allSet, OverlayRun(true, PadPhase.ERROR)).detail)
    }

    // ---- Bluetooth card

    @Test fun bluetoothStartsFromHomeWhenGrantedAndOn() {
        val c = ModeLogic.bluetoothCard(allSet, btOff)
        assertEquals(ModeAction.START, c.action)
        assertEquals("Off", c.status)
        assertFalse(c.canStop)
    }

    @Test fun bluetoothNeedsNothingFromTheOverlay() {
        val f = SetupFacts(activated = false, canOverlay = false)
        assertEquals(ModeAction.START, ModeLogic.bluetoothCard(f, btOff).action)
    }

    @Test fun bluetoothWithoutPermissionLeadsToIt() {
        val c = ModeLogic.bluetoothCard(allSet.copy(btPermission = false), btOff)
        assertEquals(ModeAction.FIX, c.action)
        assertEquals(Requirement.NEARBY_DEVICES, c.fix)
        assertEquals(Tone.WARN, c.tone)
    }

    @Test fun bluetoothTurnedOffLeadsToTurningItOn() {
        val c = ModeLogic.bluetoothCard(allSet.copy(btOn = false), btOff)
        assertEquals(ModeAction.FIX, c.action)
        assertEquals(Requirement.BLUETOOTH_ON, c.fix)
        assertEquals("Bluetooth is off", c.status)
    }

    @Test fun bluetoothAsksForPermissionBeforeTheAdapter() {
        val f = allSet.copy(btPermission = false, btOn = false)
        assertEquals(listOf(Requirement.NEARBY_DEVICES), ModeLogic.bluetoothMissing(f))
        assertEquals(Requirement.NEARBY_DEVICES, ModeLogic.bluetoothCard(f, btOff).fix)
    }

    @Test fun runningBluetoothPlaysAndCanStopInEveryPhase() {
        for (phase in BtPhase.entries) {
            val c = ModeLogic.bluetoothCard(allSet, BtRun(true, phase, "TV", "boom"))
            assertEquals(phase.name, ModeAction.PLAY, c.action)
            assertTrue(phase.name, c.canStop)
        }
    }

    @Test fun runningBluetoothStatusFollowsThePhase() {
        fun card(p: BtPhase, host: String? = null, msg: String? = null) = ModeLogic.bluetoothCard(allSet, BtRun(true, p, host, msg))
        assertEquals("Connected to Living room TV", card(BtPhase.CONNECTED, "Living room TV").detail)
        assertEquals(Tone.OK, card(BtPhase.CONNECTED, "TV").tone)
        assertEquals("Ready — waiting for a host to connect", card(BtPhase.READY).detail)
        assertEquals(Tone.WARN, card(BtPhase.READY).tone)
        for (p in listOf(BtPhase.OFF, BtPhase.STARTING, BtPhase.CONNECTING)) {
            assertEquals("Connecting…", card(p).status)
            assertEquals(Tone.WARN, card(p).tone)
        }
        assertEquals("Bluetooth permission needed", card(BtPhase.NO_PERMISSION).detail)
        assertEquals("Bluetooth is off", card(BtPhase.BT_DISABLED).detail)
        assertEquals("This device has no Bluetooth", card(BtPhase.UNSUPPORTED, msg = "This device has no Bluetooth").detail)
        assertEquals("Error", card(BtPhase.ERROR).detail)
        for (p in listOf(BtPhase.NO_PERMISSION, BtPhase.BT_DISABLED, BtPhase.UNSUPPORTED, BtPhase.ERROR)) {
            assertEquals(p.name, Tone.ERROR, card(p).tone)
        }
    }

    @Test fun runningBluetoothThatLostARequirementFixesItAndCanStillStop() {
        val noPerm = ModeLogic.bluetoothCard(allSet.copy(btPermission = false), BtRun(true, BtPhase.NO_PERMISSION))
        assertEquals(ModeAction.FIX, noPerm.action)
        assertEquals(Requirement.NEARBY_DEVICES, noPerm.fix)
        assertEquals(Tone.ERROR, noPerm.tone)
        assertTrue(noPerm.canStop)

        val adapterOff = ModeLogic.bluetoothCard(allSet.copy(btOn = false), BtRun(true, BtPhase.BT_DISABLED))
        assertEquals(Requirement.BLUETOOTH_ON, adapterOff.fix)
        assertTrue(adapterOff.canStop)
    }

    @Test fun stoppedBluetoothStillShowsWhyItFailed() {
        val c = ModeLogic.bluetoothCard(allSet, BtRun(false, BtPhase.UNSUPPORTED, message = "No HID profile"))
        assertEquals(ModeAction.START, c.action)
        assertEquals(Tone.ERROR, c.tone)
        assertEquals("No HID profile", c.detail)
    }

    // ---- what is listed under the cards

    private fun extras(f: SetupFacts) =
        ModeLogic.homeExtras(f, ModeLogic.overlayCard(f, off), ModeLogic.bluetoothCard(f, btOff))

    @Test fun nothingIsListedWhenAllIsDone() = assertTrue(extras(allSet).isEmpty())

    @Test fun whatACardAlreadyFixesIsNotRepeated() {
        assertTrue(extras(allSet.copy(activated = false)).isEmpty())
        assertTrue(extras(allSet.copy(btOn = false)).isEmpty())
        assertTrue(extras(allSet.copy(btPermission = false)).isEmpty())
    }

    @Test fun secondRequiredItemAndExtrasAreListedRequiredFirst() {
        val f = SetupFacts(
            activated = false, canOverlay = false, notificationsOk = false, batteryOk = false,
            volumeKeysMapped = true, volumeKeysOk = false, btPermission = false, btOn = false,
        )
        assertEquals(
            listOf(Requirement.DISPLAY_OVER_APPS, Requirement.NOTIFICATIONS, Requirement.BATTERY, Requirement.VOLUME_KEYS),
            extras(f),
        )
    }

    @Test fun runningModesStillListWhatWasRevoked() {
        val f = allSet.copy(canOverlay = false)
        val list = ModeLogic.homeExtras(f, ModeLogic.overlayCard(f, OverlayRun(true, PadPhase.READY, "x")), ModeLogic.bluetoothCard(f, btOff))
        assertEquals(listOf(Requirement.DISPLAY_OVER_APPS), list)
    }

    @Test fun volumeKeysOnlyMatterWhenMapped() {
        assertTrue(ModeLogic.optionalMissing(allSet.copy(volumeKeysOk = false)).isEmpty())
        assertEquals(
            listOf(Requirement.VOLUME_KEYS),
            ModeLogic.optionalMissing(allSet.copy(volumeKeysMapped = true, volumeKeysOk = false)),
        )
    }

    @Test fun requiredFlagsMatchWhatBlocksAMode() {
        val required = Requirement.entries.filter { it.required }.toSet()
        assertEquals(
            setOf(Requirement.ACTIVATION, Requirement.DISPLAY_OVER_APPS, Requirement.NEARBY_DEVICES, Requirement.BLUETOOTH_ON),
            required,
        )
    }

    // ---- activation screen

    @Test fun activationWalksTheStepsInOrder() {
        fun next(dev: Boolean, wd: Boolean, paired: Boolean, auto: Boolean = false, alive: Boolean = false) =
            ModeLogic.activationNext(dev, wd, paired, auto, alive)
        assertEquals(ActivationStep.DEVELOPER_OPTIONS, next(dev = false, wd = false, paired = false))
        assertEquals(ActivationStep.WIRELESS_DEBUGGING, next(dev = true, wd = false, paired = false))
        assertEquals(ActivationStep.PAIR, next(dev = true, wd = true, paired = false))
        assertEquals(ActivationStep.START_HELPER, next(dev = true, wd = true, paired = true))
        // paired survives Wireless debugging being off: starting the helper is still the next thing
        assertEquals(ActivationStep.START_HELPER, next(dev = true, wd = false, paired = true))
        assertNull(next(dev = true, wd = false, paired = true, auto = true))
        assertNull(next(dev = false, wd = false, paired = false, alive = true))
    }

    @Test fun phoneWithoutBluetoothOffersNothingToFix() {
        val f = allSet.copy(btSupported = false, btPermission = false, btOn = false)
        val c = ModeLogic.bluetoothCard(f, btOff)
        assertEquals(ModeAction.NONE, c.action)
        assertEquals("This device has no Bluetooth", c.detail)
        assertTrue(ModeLogic.bluetoothMissing(f).isEmpty())
        assertTrue(extras(f).isEmpty())
    }

    /** The screens convert one into the other by name. */
    @Test fun bluetoothPhasesMatchTheService() =
        assertEquals(BtGamepad.Phase.entries.map { it.name }, BtPhase.entries.map { it.name })

    // ---- the overlay window over the app's own screens

    private fun touch(front: Front, editing: Boolean = false, picker: Boolean = false, ready: Boolean = true) =
        ModeLogic.overlayTouch(front, editing, picker, ready)

    @Test fun overlayTakesTouchesOverGames() {
        assertEquals(OverlayTouch.ACTIVE, touch(Front.OTHER))
        assertEquals(OverlayTouch.ACTIVE, touch(Front.OTHER, ready = false))
    }

    @Test fun overlayIsGoneInTheAppScreens() {
        assertEquals(OverlayTouch.HIDDEN, touch(Front.APP))
        assertEquals(OverlayTouch.HIDDEN, touch(Front.APP, ready = false))
    }

    @Test fun switchShowsOverGamesAndWhereTheControlsAreTested() {
        fun show(front: Front, on: Boolean = true, enabled: Boolean = true, editing: Boolean = false, ready: Boolean = true) =
            ModeLogic.showToggle(on, enabled, front, editing, ready)
        assertTrue(show(Front.OTHER))
        assertTrue(show(Front.OTHER, ready = false))
        assertTrue(show(Front.TESTER))
        assertFalse(show(Front.TESTER, ready = false))
        assertFalse(show(Front.APP))
        assertFalse(show(Front.OWN_CONTROLS))
        assertFalse(show(Front.OTHER, on = false))
        assertFalse(show(Front.OTHER, enabled = false))
        assertFalse(show(Front.OTHER, editing = true))
    }

    @Test fun switchStaysOnScreenAfterRotating() {
        assertEquals(1000, ModeLogic.keepInside(2200, 80, 1080))
        assertEquals(0, ModeLogic.keepInside(-30, 80, 1080))
        assertEquals(500, ModeLogic.keepInside(500, 80, 1080))
        assertEquals(0, ModeLogic.keepInside(10, 200, 100))
    }

    @Test fun overlayIsGoneWhereTheScreenHasItsOwnControls() = assertEquals(OverlayTouch.HIDDEN, touch(Front.OWN_CONTROLS))

    @Test fun testerOnlyGivesTheTouchesToAWorkingController() {
        assertEquals(OverlayTouch.ACTIVE, touch(Front.TESTER, ready = true))
        assertEquals(OverlayTouch.HIDDEN, touch(Front.TESTER, ready = false))
    }

    @Test fun editingTakesTouchesExceptOverTheAppAndThePickerNever() {
        assertEquals(OverlayTouch.ACTIVE, touch(Front.OTHER, editing = true, ready = false))
        assertEquals(OverlayTouch.ACTIVE, touch(Front.TESTER, editing = true, ready = false))
        assertEquals(OverlayTouch.HIDDEN, touch(Front.APP, editing = true))
        assertEquals(OverlayTouch.HIDDEN, touch(Front.OWN_CONTROLS, editing = true))
        for (f in Front.entries) assertEquals(f.name, OverlayTouch.ASIDE, touch(f, editing = true, picker = true))
    }
}
