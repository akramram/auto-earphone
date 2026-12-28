# AutoEarphone (prototype)

Sends what wireless Android Auto would play in the car (media, navigation guidance, assistant and
notification sounds) to a Bluetooth earphone instead. Personal app for a Pixel 6 Pro, not rooted,
using [Shizuku](https://github.com/RikkaApps/Shizuku) for shell-uid privileges.

**Phone calls are out of scope.** Call audio, call signalling and the ringtone are left alone.

**Sound has not yet been heard through this app on a phone, and it has not been run with Android Auto.**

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
earphone is present. When the earphone disappears it pauses media, unregisters, says so, and registers
again when the earphone returns.

The policy is removed when you switch off, and also when the app or the router process dies.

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

- `AudioPolicyMix.cpp` `getOutputForAttr`: the first matching non-loopback-render mix in the list wins. An
  app's explicit preferred device beats a mix unless the mix disallows it.
- `AudioPolicyManager.cpp` `registerPolicyMixes`: a `RENDER` mix needs a known device with an output; there
  is no device-type restriction that excludes A2DP or LE Audio.
- `AudioService.java` `AudioPolicyProxy.binderDied`: the mixes are removed when the owner process dies.
- `AudioDeviceInventory.java` `makeA2dpDeviceAvailable`: audio policy holds one A2DP address at a time.
- `packages/Shell/AndroidManifest.xml` requests `MODIFY_AUDIO_ROUTING`, `MANAGE_AUDIO_POLICY`,
  `CAPTURE_AUDIO_OUTPUT`.
- `A2dpServiceBinder.java`: `setActiveDevice` requires the caller to be system or the active user and to
  hold `BLUETOOTH_CONNECT`, so the shell could probably switch the active earphone. **Not implemented.**

### Run on the owner's Pixel 6 Pro

- First build, a Bluetooth earphone as the active A2DP output: Shizuku ready (uid 2000), but registration failed with
  `device type=8 is not connected`.
- Cause: the app process sees Bluetooth addresses anonymized (only the last two octets readable), while
  `dumpsys media.audio_policy` shows them whole. The router compared the two exactly.
- Fix, **not yet rerun on the phone**: the router also matches an anonymized address by its last two octets
  plus type and product name, and refuses when more than one output matches (`matchOutputs` in `Logic.kt`).
  That the shell's `getDevices` returns the whole address is inferred from the failure and the dump.

### Run on an API 35 emulator with Shizuku 13.6.0, target = built-in speaker

- Permission request, router bind as uid 2000, the four permissions above and `BLUETOOTH_CONNECT` granted.
- The mix registers and appears in `dumpsys media.audio_policy` as `MIX_ROUTE_FLAG_RENDER`.
- The mix is gone after: switch off, notification Stop, force-stop, `kill -9` of the app, of the router
  process, and of the Shizuku server.
- Snapshot and export.

The emulator offers its speaker (`Devices.kt`, `Build.HARDWARE == "ranchu"`) because it has no Bluetooth.

### Read on the owner's Pixel 6 Pro (CP3A.261005.002.A2), read-only, before this app existed

- uid 2000 holds the three permissions above, `CAPTURE_MEDIA_OUTPUT`, `BLUETOOTH_PRIVILEGED` and
  `BLUETOOTH_CONNECT`. No root.
- Android Auto 18.2.664664. In what looks like a car session, uid 10113 (Android Auto) registered an audio
  policy with two player mixes, and media was routed to a `remote_submix`.
- The car's Bluetooth used both HFP and A2DP, so an A2DP output can be the car.

### Not verified (hypotheses)

- That sound actually comes out of the earphone. The emulator proves registration, not audible routing.
- That a mix registered first wins over Android Auto's mixes. This follows from the source order rule.
- That navigation guidance and assistant sound under Android Auto use the routed usages.
- That Shizuku survives the car connection. One project reports non-root Shizuku stopping when the phone
  connects to the car; AudioPipe reports it keeps working when wireless Android Auto takes over Wi-Fi.
- That Android Auto leaves the earphone connected.
- Earphone loss and return: the pause, unregister and re-register path has only its state logic unit
  tested; no device could be removed on the emulator.
- LE Audio and hearing aids.

## Limits and risks

- **Order matters.** Turn routing on *before* Android Auto connects. Registering later (including after an
  earphone reconnect) puts our mix behind Android Auto's. The status line then says other mixes come first.
  Recover: disconnect Android Auto, switch off and on, reconnect.
- **Car takes A2DP.** If the car becomes the active Bluetooth audio device, the earphone leaves audio
  policy and routing stops. Try turning off **Media audio** for the car in Bluetooth settings (calls stay).
- **Compressed offload may bypass the mix.** Source: `mixMatch` requires a direct or offload track to have
  the mix's exact format (PCM 16-bit) for a non-loopback mix. If YT Music uses offload (often screen off),
  its audio may skip our mix. Check this in the car with the screen off.
- An app that sets its own preferred output device is not overridden.
- After a system kill of the app the switch is off; it does not restart itself.

## Test plan

Install: `adb -s <serial> install -r app/build/outputs/apk/debug/app-debug.apk`, install Shizuku, and start
it through wireless debugging. Allow Nearby devices, notifications and the Shizuku prompt.

### At home, phone only

1. Connect the earphone, pick it by the **last two octets of its address** in the app, switch on. Expect "Routing to …".
2. Diagnostics: uid 2000, permissions `GRANTED`, one `MIX_ROUTE_FLAG_RENDER` mix with the earphone address.
3. Prove routing: plug in a USB-C headset (it becomes the default output). Play YT Music: it must stay in
   the earphone. Switch off: it moves to the USB headset. Repeat on, with the screen off for a few minutes.
4. Same with a Maps navigation prompt, a notification and the assistant. Make a call: unchanged behavior.
5. Put the earphone in its case while playing: media pauses, nothing from the speaker, status says it is
   gone. Take it out: routing returns.
6. Notification **Stop**, then force-stop the app while routing: normal audio both times.
7. Turn Wi-Fi off and on while routing: note whether Shizuku and routing survive. Export the log.

### In the car (only after the home steps pass; set up while parked)

1. Start Shizuku, turn off **Media audio** for the car, connect the earphone, switch on.
2. Start the car and let wireless Android Auto connect. Check the earphone is still connected.
3. Play YT Music, start navigation, trigger the assistant, receive a notification. Note where each plays:
   earphone, car, or both.
4. Screen off for five minutes, then check the music is still in the earphone.
5. In the app: is Shizuku still ready, and does the status report mixes ahead of ours?
6. Take the earphone out of range or into its case: media pauses, and note what the car does.
7. Disconnect, switch off, **Export log** before anything else.
