# AutoEarphone (prototype)

**Download:** [autoearphone.kurulabs.web.id](https://autoearphone.kurulabs.web.id) or the [Releases page](https://github.com/akramram/auto-earphone/releases).

Sends what wireless Android Auto would play in the car (media, navigation guidance, assistant and
notification sounds) to a Bluetooth earphone instead. Personal app for a Pixel 6 Pro, not rooted,
using [Shizuku](https://github.com/RikkaApps/Shizuku) for shell-uid privileges.

**Phone calls are out of scope.** Call audio, call signalling and the ringtone are left alone.

**It works in the owner's car**: YouTube Music and navigation came out of the earphone under wireless Android
Auto. Calls, long drives and several failure cases are still unverified (below).

## Build

```sh
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
./gradlew testDebugUnitTest assembleDebug lintDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`. `local.properties` needs `sdk.dir`.

## Design

`RouterService` runs as a Shizuku UserService (uid 2000). It registers one dynamic `AudioPolicy` with one
player mix: the non-call usages (`ROUTED_USAGES` in `Logic.kt`), `ROUTE_FLAG_RENDER`, and the chosen
earphone as device. The audio server then plays matching tracks straight to the earphone. Nothing is
captured or replayed.

`RoutingService` (foreground, with a Stop action) registers when the switch is on, Shizuku is ready and the
chosen earphone is the active output. The policy is removed when you switch off, and also when the app or
the router process dies.

**Choosing and activating.** The app lists every *connected* A2DP device (profile proxy), active or not. Only
the device you pick is ever a target; it is remembered by address and never changed by the app. When it is
connected but not active, the router calls `BluetoothA2dp.setActiveDevice` (A2DP only), waits for the output
and registers. It does this when you switch on or pick a device, and again when another A2DP device (the
car) takes the audio: at most 5 times in 60 s, then it stops and says so. If no A2DP device holds the audio
(phone speaker chosen), it is left alone. A switch between devices does not pause media; a disconnect of the
earphone does.

**Side effect on calls.** The app never sets the call (HFP) device. Android does: when the A2DP active
device changes, `ActiveDeviceManager.handleA2dpActiveDeviceChanged` also makes it the HFP active device if
it has HFP connected and allowed. So after an activation, **calls will probably use the earphone, not the
car**. This happens with either activation API. Turning off **Media audio** for the car avoids it, because
then the app has nothing to take back. The log records both active devices.

**Why not capture and replay:** the render flag can target a Bluetooth device (source below), so the
loopback fallback would only add latency and a second copy of the audio path.

**Why unregister when the earphone goes:** for a render mix, `audio_policy` links the mix to an output at
registration, and the reconnect path relinks only remote-submix mixes. A mix kept across a disconnect would
be left without an output, and `getOutputForAttr` then returns `INVALID_OPERATION` once the device is back.
The cost is mix order (see Limits).

### Diagnostics

The Diagnostics screen shows the event log and the latest snapshot. A snapshot holds the router uid, the
permission grants, output devices, `dumpsys media.audio_policy` (registered mixes) and `dumpsys audio`
(policy registrations with uid and time). One is taken on registration, on earphone loss, every 60 s while
routing, and on demand; the last 200 are kept in app-private storage. **Export log** writes everything to a
file you pick. There is no `INTERNET` permission.

## Verified and not verified

### Read in AOSP source, tag `android-17.0.0_r2`

The phone's build may differ.

- `A2dpServiceBinder.setActiveDevice`: needs system or active user and `BLUETOOTH_CONNECT` (checked against
  the `AttributionSource`, so the router identifies as `com.android.shell`).
  `AdapterServiceBinder.setActiveDevice` (`BluetoothAdapter`) also needs `MODIFY_PHONE_STATE` and
  `BLUETOOTH_PRIVILEGED`; the narrower A2DP call is used.
- `ActiveDeviceManager.java`: an A2DP active change also sets HFP (above).
- `AudioPolicyMix.cpp` `getOutputForAttr`: the first matching non-loopback-render mix in the list wins. An
  app's explicit preferred device beats a mix unless the mix disallows it.
- `AudioPolicyManager.cpp` `registerPolicyMixes`: a `RENDER` mix needs a known device with an output; there
  is no device-type restriction that excludes A2DP or LE Audio.
- `AudioService.java` `AudioPolicyProxy.binderDied`: the mixes are removed when the owner process dies.
- `AudioDeviceInventory.java` `makeA2dpDeviceAvailable`: audio policy holds one A2DP address at a time.
- `packages/Shell/AndroidManifest.xml` requests `MODIFY_AUDIO_ROUTING`, `MANAGE_AUDIO_POLICY`,
  `CAPTURE_AUDIO_OUTPUT`.

### Run on the owner's Pixel 6 Pro

- First build, a Bluetooth earphone as the active A2DP output: Shizuku ready (uid 2000), but registration failed with
  `device type=8 is not connected`.
- Cause: the app process sees Bluetooth addresses anonymized (only the last two octets readable), while
  `dumpsys media.audio_policy` shows them whole. The router compared the two exactly.
- Fixed by also matching an anonymized address on its last two octets plus type and name, refusing when
  more than one output matches.

### In the car (wireless Android Auto, a car called "the car" here), with the build before activation

- Shizuku kept running through the Android Auto connection.
- 11:35:51 the car connected and became the active A2DP device; the earphone left audio policy. 11:36:16
  Android Auto registered two loop-back mixes, about 25 s later.
- With Android Auto connected, our render mix was Mix 1 and Android Auto's were 2 and 3; a media client and a
  sonification client were bound to ours. **A mix registered first does win.**
- The mix targeted the car, because only active outputs were listed. Sound came from the car.
- A `setActiveDevice(<earphone>)` from outside the app, with the car connected, moved A2DP to the earphone
  within about 0.6 s. The phone allows 5 connected A2DP devices.
- The car's device class is `0x200424`, not car audio, so class cannot identify a car.

### In the car, with activation (2026-12-28, 11:48:44 to 11:50:40)

- The owner heard YouTube Music and navigation in the Bluetooth earphone.
- Activation through `BluetoothA2dp.setActiveDevice` from the shell worked on the phone, and the call (HFP)
  device moved to the earphone too.
- `mixes=3 aheadOfOurs=0`: our mix was registered ahead of Android Auto's.

### Run on an API 35 emulator with Shizuku 13.6.0, target = built-in speaker

- Permission request, router bind as uid 2000, the four permissions above and `BLUETOOTH_CONNECT` granted.
- The mix registers and appears in `dumpsys media.audio_policy` as `MIX_ROUTE_FLAG_RENDER`.
- The mix is gone after: switch off, notification Stop, force-stop, `kill -9` of the app, of the router
  process, and of the Shizuku server.
- Snapshot and export.
- The router, as the shell, builds its own `BluetoothAdapter`, connects the A2DP proxy and reads the active
  devices. No Bluetooth audio device exists there, so **activation itself was never executed**.

The emulator offers its speaker (`Devices.kt`, `Build.HARDWARE == "ranchu"`) because it has no Bluetooth.

### Read on the owner's Pixel 6 Pro (CP3A.261005.002.A2), read-only, before this app existed

- uid 2000 holds the three permissions above, `CAPTURE_MEDIA_OUTPUT`, `BLUETOOTH_PRIVILEGED` and
  `BLUETOOTH_CONNECT`. No root.
- Android Auto 18.2.664664. In what looks like a car session, uid 10113 (Android Auto) registered an audio
  policy with two player mixes, and media was routed to a `remote_submix`.
- The car's Bluetooth used both HFP and A2DP, so an A2DP output can be the car.

### Not verified

- Long drives, and the screen off for a long time (see compressed offload below).
- The car taking A2DP back while routing is already on.
- Losing the earphone mid-drive: that media pauses, including while another device takes over.
- Calls: where ringing and voice go, and whether turning off the car's Media audio keeps them in the car.
- What the output switcher's "phone speaker" does; if it leaves the earphone as the A2DP active device, the
  mix keeps sending audio to the earphone.
- LE Audio and hearing aids (listed, never activated by the app).
- The new screen on a real phone; see "Screen" for what only a phone can confirm.

## Screen

One large switch and one status with at most one action, then a readiness list, the earphone picker and the
note about calls. Text is casual Indonesian ("kamu"), as on the website. Compose with Material 3, because the screen is one function of state
and the debug previews, large fonts, dark theme and TalkBack come with it; the debug APK grew from 2.6 MB to
about 29 MB (not minified). The palette is fixed rather than dynamic colour so that green always means
routing and amber always means "fix me". There is also a Quick Settings tile ("Earphone").

The look is matte clay, like the videos and the website (`Clay.kt`: drop and inner shadows, a button that
sinks when held). The illustrations in `res/drawable-nodpi` are stills rendered with the videos' Three.js
pipeline and are only decoration: every state is also told by a title, a glyph and "Nyala"/"Mati". Headings use
Plus Jakarta Sans 800 (OFL, `assets/OFL.txt`). Animations follow the system's animator scale.

`UiState.kt` and `Readiness.kt` are plain Kotlin and unit tested. `State.kt` reads the facts from Android.
Screenshots are in `docs/screenshots`: `real-*` come from the app running on the emulator, `preview-*` from
the debug-only `PreviewActivity` with made-up devices.

**Which device is the car** is a guess, shown as "(dugaan)": while Android Auto is connected, a device other
than the earphone that holds or took the audio. The owner can confirm or deny it. It can only be noted while
the app or its service is running, and the Bluetooth class is not used.

**Android 17 finding (owner's Pixel 6 Pro):** the app read `development_settings_enabled` as off (or not at all)
while the shell read `1` and wireless debugging was on. So a missing setting counts as unknown, developer
options count as off only when the shell confirms it through Shizuku, and the log's "app reads ..." lines
record the raw values. `adb_wifi_enabled` was read correctly.
When developer options really are off and Shizuku cannot confirm it, the row opens Developer options, which
closes itself at once on the API 35 emulator; the row's text then says to tap Build number seven times.

**Read on the emulator:** `adb_wifi_enabled` and developer options (directly, updating live), Bluetooth,
permissions, Shizuku's four states. **Opened on the emulator:** Shizuku, Developer options scrolled to
Wireless debugging, the build-number screen when the shell confirms developer options are off, Bluetooth settings, and the app
info page as the fallback for Android Auto.

**Only a phone can confirm:** that Android Auto reports its connection (the emulator has a stub, so the row
says "tidak diketahui" there) and what its settings row opens; whether the Developer options row now opens the
right page on Android 17; the car guess;
TalkBack.

No permission was added. The manifest only gained `<queries>` for Shizuku, Android Auto and its connection
provider. Battery optimisation is not listed: nothing seen so far says the foreground service needs it.

## Limits and risks

- **Order matters.** A mix registered after Android Auto's loses. The status line then says so; disconnect
  and reconnect Android Auto with routing left on.
- **Calls** probably follow the earphone after an activation (above).
- **Compressed offload may bypass the mix.** Source: `mixMatch` requires a direct or offload track to have
  the mix's exact format (PCM 16-bit) for a non-loopback mix. If YT Music uses offload (often screen off),
  its audio may skip our mix. Check this in the car with the screen off.
- An app that sets its own preferred output device is not overridden.
- After a system kill of the app the switch is off; it does not restart itself.

## Test plan

Install: `adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk`, install Shizuku, and start
it through wireless debugging. Allow Nearby devices, notifications and the Shizuku prompt.

### At home, phone only

1. Connect the earphone. It appears in the list even if something else is active. Pick it, switch on, expect
   "Suara ke …".
2. Connect a second A2DP device (a speaker) so that it takes the audio: within seconds it should return to
   the earphone. Export the log and check `activation accepted`, `A2DP active device` and `HFP` lines.
3. Choose the phone speaker in the media output switcher: note whether sound stays on the speaker.
4. Play YT Music, screen off for a few minutes; trigger a Maps prompt, a notification, the assistant.
5. Put the earphone in its case while playing: media pauses, nothing from the speaker. Take it out: routing
   returns.
6. Notification **Matikan**, then force-stop while routing: normal audio both times.

### In the car (set up while parked)

Run A first. Run B only if calls must stay on the car or A does not hold.

**A: the app takes the audio back.**
1. Start Shizuku, connect the earphone, pick it, switch on. Start the car.
2. Within about 25 s the log should show the car taking A2DP, `activation requested`, `activation accepted`
   and `policy registered`, all before Android Auto's remote-submix lines.
3. Status must be "Suara ke <earphone name>", and the snapshot line `media tracks: N on our mix, 0 elsewhere`.
4. Play music, navigate, use the assistant; note where each plays. Screen off for five minutes.
5. If the status says "Sambungkan ulang Android Auto": reconnect Android Auto and check again.
6. Make one test call while parked: note where ringing and voice go.
7. Earphone into the case: media pauses. Switch off, **Export log**.

**B: the car never gets media audio.** Turn off **Media audio** for the car in Bluetooth settings and repeat
steps 1 to 7. Note whether Android Auto still works, and where calls go.

## Considered, not implemented: blocking the car's A2DP from the app

`BluetoothA2dp.setConnectionPolicy(car, CONNECTION_POLICY_FORBIDDEN)` needs `BLUETOOTH_CONNECT` and
`BLUETOOTH_PRIVILEGED`, which the shell holds, so it would probably work and would end the fight for good.
But it is a persistent Bluetooth setting: if the app dies or is uninstalled, the car stays without media
audio. It also needs a second "which one is the car" choice. The **Media audio** toggle does the same thing,
visibly and reversibly, so use that.

## License

[MIT](LICENSE)
