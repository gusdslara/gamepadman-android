<p align="center">
  <img src="docs/banner.svg" alt="GamepadMan: your phone becomes a real Xbox 360 controller" width="100%">
</p>

<p align="center">
  <img alt="Android 9+" src="https://img.shields.io/badge/Android-9%2B-A3E635?style=flat-square&logo=android&logoColor=white&labelColor=14171C">
  <img alt="Kotlin" src="https://img.shields.io/badge/Kotlin-Jetpack%20Compose-A3E635?style=flat-square&logo=kotlin&logoColor=white&labelColor=14171C">
  <img alt="No root" src="https://img.shields.io/badge/root-not%20needed-A3E635?style=flat-square&labelColor=14171C">
  <img alt="Virtual device" src="https://img.shields.io/badge/HID-045E%3A028E-A3E635?style=flat-square&labelColor=14171C">
</p>

<p align="center">
  <b>GamepadMan</b> is a touch overlay that Android sees as a <b>real wired Xbox 360 controller</b>,<br>
  so you can play games that only accept gamepads. It also turns the phone into a <b>Bluetooth gamepad</b><br>
  for a PC, TV, tablet or another phone.
</p>

---

> **Why "GamepadMan"?** Same spirit as `sdkman`, `nvm` and friends: one small tool that *manages* a
> thing for you. GamepadMan manages your controllers: profiles, layouts, the virtual device and the
> helper that makes it all work. The icon is a gamepad with a `>_` prompt, because under the hood it
> drives a shell-level helper. Formerly known as **PadBridge**.

## Highlights

- **A real controller to the system:** not an accessibility hack. Games read a stock Xbox 360 pad
  through Android's own key layout (`Vendor_045e_Product_028e.kl`).
- **No PC, no root, no extra app:** a built-in ADB client pairs with the phone's own *Wireless debugging*
  once, the same technique Shizuku uses. Root and Shizuku still work as alternatives.
- **Xbox, PlayStation or Nintendo:** ready-made layouts with the right symbols, all editable.
- **Your own buttons:** give any button an icon (63 included) or your own PNG, so X becomes "jump". A small
  badge on the top right corner can keep showing the original button. Color, opacity, shape and size too.
- **Swipe anywhere to aim:** any part of the screen without a button is the right stick, like a touchpad.
  Prefer a visible stick? It is one tap away.
- **Volume keys as buttons:** map them to LB, RB or anything else.
- **Edit the layout over the game:** drag, pinch to resize, hide controls, per-profile settings.
- **Low latency by design:** unbuffered touch dispatch, one hardware-accelerated view, a dedicated
  high-priority output thread, and zero cost while hidden.
- **Bluetooth mode, no activation and no ADB:** the phone shows up as an Xbox Wireless Controller, a
  DualSense or a standard gamepad on other devices.

## How it works

```mermaid
flowchart LR
  T["Touch overlay<br/>(GamepadView)"] -->|state changes| H["PadHub<br/>output thread"]
  H -->|token-protected socket<br/>127.0.0.1| S["Helper<br/>(runs as shell)"]
  S -->|/dev/uhid| V["Virtual HID device<br/>Microsoft X-Box 360 pad"]
  V --> G["Your game"]
  H -.->|Bluetooth mode| B["BluetoothHidDevice"] -.-> P["PC / TV / tablet"]
```

| Mode | What happens | Needs |
|---|---|---|
| On-screen controller | GamepadMan starts a tiny helper as the `shell` user, which creates a virtual HID device on `/dev/uhid` named `Microsoft X-Box 360 pad` (VID 045E / PID 028E). Android loads its stock key layout, so games see a normal wired Xbox 360 pad. The overlay feeds it over a token-protected socket on 127.0.0.1. | One-time **built-in activation** (Wireless debugging), or root, or Shizuku |
| Bluetooth controller | HID over GATT server (Bluetooth LE) with a known controller's identity, or Android's `BluetoothHidDevice` API (Bluetooth Classic) as a standard gamepad. | Bluetooth + "Nearby devices" permission |

Android does not let a normal app send input to another app, so a debugging-level helper is required.
GamepadMan embeds [libadb-android](https://github.com/MuntashirAkon/libadb-android) (Apache-2.0) to talk
to the phone's own ADB daemon.

## Install

Build it yourself (JDK 17–21, for example Android Studio's bundled JBR; Gradle 8.14 does not run on JDK 25):

```bash
./gradlew assembleRelease
```

```bash
adb install -r app/build/outputs/apk/release/app-release.apk
```

The release build uses the keystore in `keystore.properties` (kept out of git), or the debug key when there is none.

Release builds update themselves from `apps.gustavolara.pro` (module `gl-updater`, app id `gamepadman`).
To ship one, raise `versionCode`, sign it with the same key and run
`../apps-hub/publish.py android gamepadman app/build/outputs/apk/release/app-release.apk`.

## First run (one time)

The home screen shows the two ways to use the app side by side: **On-screen controller** (this phone) and
**Bluetooth controller** (another device). Each card has its status and one button: **Start**, **Stop** or
**Play** when everything is in place, or the one thing that is still missing (**Activate**, **Allow**,
**Turn on**). Anything else that is missing is listed right under the cards and disappears once done.

1. Open GamepadMan and tap **Activate** on the *On-screen controller* card.
2. Turn on Developer options (tap *Build number* 7 times) and **Wireless debugging** (Wi-Fi required).
3. Tap **Pair**. In Wireless debugging choose *Pair device with pairing code* and type the 6-digit code
   into GamepadMan's notification (or into the app, in split screen).
4. GamepadMan pairs, starts the helper and grants itself `WRITE_SECURE_SETTINGS`.
5. Back on the home screen, allow *Display over other apps*, tap **Start** and open your game.
   - Floating switch: tap = turn the controls off, so you can touch the game itself, and on again; long-press =
     edit the layout over the game; drag = move it. The controls never cover GamepadMan's own screens.
   - Notification: **Hide / Edit layout / Stop**. Use **Test input** to see what games receive.

**After a reboot** just tap **Start**: GamepadMan turns Wireless debugging on by itself (needs Wi-Fi),
restarts the helper and (optionally) turns Wireless debugging off again. Root users can pick *Use root*;
Shizuku is still supported as a fallback. On Android 10 and older, run `adb tcpip 5555` once from a PC.

## Configuration

Pick the profile on the home screen; **Settings** opens *Profile & settings*, split in four tabs
(**Layout**, **Sticks**, **Buttons**, **Overlay**). **Edit layout** opens the editor.

- **Profiles:** create, duplicate, rename, delete (⋮ next to the profile name). Each has its own layout and settings.
- **Layout editor** (full screen or over the game): drag to move, pinch or −/+ to resize, hide/show any
  control, reset to the Xbox 360 default. Save or cancel.
- Opacity, global size, stick dead zone, fixed or floating sticks, slide between buttons, D-pad
  diagonals, vibration on press, floating switch shown or not.
- **Buttons:** Xbox, PlayStation or Nintendo. **Camera:** swipe anywhere (default) or on-screen stick.
- **Volume keys:** over games Android only shows them to an accessibility service, which GamepadMan offers to
  turn on. It listens to those two keys and reads nothing from the screen. Bluetooth mode does not need it.
- **Controller type:** Xbox 360 (default, most compatible), Xbox One S, DualShock 4, DualSense, or Generic HID.

Default layout (Xbox 360): LT/LB/RB/RT on top, Back/Guide/Start in the center, left stick high and
D-pad low on the left, ABXY high and right stick low on the right, plus L3/R3 buttons.

## Performance

- One hardware-accelerated view draws all controls. It redraws only when something changes, with no
  animations and no per-frame work while idle.
- Touch uses unbuffered dispatch (no vsync batching) for the lowest latency.
- Reports go out on a dedicated high-priority thread through a one-way binder call. Only changes are
  sent; stick-only updates are merged and button presses are never dropped.
- Hiding the controls removes the overlay window entirely, so there is zero cost while hidden.

## Bluetooth mode

| Appear as | Link | For |
|---|---|---|
| Xbox Wireless Controller (default) | LE | iPhone, iPad, Mac, Android, Android TV, Steam Deck, Windows 11 |
| DualSense (experimental) | LE | Android and Linux. A real one uses Bluetooth Classic, so Apple devices may refuse it |
| Standard gamepad | Classic | Older PCs, TV boxes, phones without LE advertising |
| Standard gamepad for TVs | Classic | TVs that do not list the others |

Tested with GamepadMan: Android 14 as the host, for Xbox and DualSense. The other LE hosts are the ones
reported to work by [thor-sidepad](https://github.com/bentolanh/thor-sidepad), which uses the same technique.

- Tap **Start** on the *Bluetooth controller* card of the home screen, then **Play**. *Bluetooth setup* has the
  *Appear as* choice, pairing help and tips.
- Pair from the **other device's** Bluetooth settings and accept on both screens. On the phone the request
  may arrive as a notification.
- Hosts remember the old connection: after GamepadMan is closed or updated, forget the phone there and pair again.
- Windows 11 hides it until *Bluetooth devices discovery* is set to *Advanced*. Steam Deck: *Show all devices*.
- Fire TV lists only accessories, and Android does not let an app change the phone's device class. Use
  *Standard gamepad* and *Find a TV or PC*, which pairs from the phone's side. Not every model accepts it.
- Consoles only accept licensed controllers, so they are not supported.

## Self-test without Shizuku (developers)

```bash
adb shell "CLASSPATH=$(adb shell pm path com.gamepadman | cut -d: -f2) app_process /system/bin com.gamepadman.uhid.DebugMain 15 DUALSENSE"
```

This creates the virtual controller for 15 s and cycles through every button, stick, trigger and the
D-pad. The last argument is optional: `XBOX_360`, `XBOX_ONE`, `DUALSHOCK4`, `DUALSENSE` or `GENERIC`. Open **Test input** at the same time to watch it.

## Project layout

```
app/src/main/java/com/gamepadman/
  core/      PadState, HID descriptor + report encoder, PadHub (output thread)
  adb/       Built-in activation: ADB keys, pairing service, Activator
  helper/    HelperMain (shell-user helper) and HelperClient (token socket)
  uhid/      UhidDevice (/dev/uhid client), UhidService (Shizuku user service), ShizukuBridge, DebugMain
  bt/        BtGamepad (Classic), BleGamepad (LE server), BtKind (identities), DeviceFinder
  layout/    PadProfile (default Xbox 360 layout), Store (profiles/settings)
  service/   PadService (foreground service, overlay windows, floating switch, notification)
  ui/        GamepadView (draw + multitouch), PadPanel (editor toolbar), Compose screens
```

## Credits

- [libadb-android](https://github.com/MuntashirAkon/libadb-android) by Muntashir Al-Islam (Apache-2.0)
- [Shizuku](https://github.com/RikkaApps/Shizuku) API, supported as an optional activation method
- [thor-sidepad](https://github.com/bentolanh/thor-sidepad) (MIT): what each host needs from an LE gamepad
- [hid-tools](https://gitlab.freedesktop.org/libevdev/hid-tools): PlayStation descriptors and reports used as reference
- Icons based on [Lucide](https://lucide.dev) (ISC)
