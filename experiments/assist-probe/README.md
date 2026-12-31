# Does the car call the phone assistant?

This Android 12+ experiment tests the first link in the chain. A new **INVOKED** entry means Android opened the probe's voice interaction session. Match the time of each button press to the log. Flags alone cannot identify the physical button.

The probe runs on the phone alongside Actwire. It has no Android Auto launcher tile, microphone, network, accessibility or media playback permissions. It asks Android to disable assist context and screenshots, ignores session arguments and stores up to 40 local event lines. Selecting it temporarily changes the phone's default assistant. It does not modify the vehicle.

## Setup

1. Park safely, engage the parking brake, and leave the phone unlocked. Stop Actwire's floating listener so it cannot compete with the test. Note the original digital assistant in Android Settings → Apps → Default apps. Some phones call this “Device assistance app”.
2. Install [Actwire-Assist-Probe.apk](build/Actwire-Assist-Probe.apk) on the **phone**. Transfer the locally built APK by USB file transfer or another trusted method and tap it in Files. If you grant the file manager permission to install apps, revoke it afterwards. The binary is a local build, excluded from Git. Build and optional ADB instructions are below.
3. Open **Actwire Assist Probe**. Tap **Try as phone assistant** and approve the Android chooser, or use **Default app settings** to select it as the digital assistant. If the device does not offer it, record that result and stop. Do not change secure settings via ADB.
4. Disconnect the car. With the probe selected, use the phone's configured system assistant gesture from the home screen. A brief receipt should appear and dismiss itself. Reopen the probe. **Service ready** alone only proves Android bound the service. Require **INVOKED** before interpreting any car results. If this fails, check the gesture assignment and selection first.

## Parked test card

Before each trial, clear the log, return to the phone home screen, and use only one trigger. Wait a few seconds, dismiss any other assistant, then reopen the probe. Record any new **INVOKED** time, even if nothing appeared on the head unit. Repeat a successful case twice. Never test while driving.

| Connection | Trigger | New INVOKED time | What appeared or sounded? |
|---|---|---|---|
| Phone alone | Phone assist gesture | | |
| Bluetooth calls paired, projection disconnected | Short wheel press | | |
| Bluetooth calls paired, projection disconnected | Wheel hold until prompt | | |
| Android Auto visibly connected | Phone assist gesture (control) | | |
| Android Auto visibly connected | Short wheel press | | |
| Android Auto visibly connected | Wheel hold until prompt | | |
| Android Auto visibly connected | Dashboard microphone | | |

Use the vehicle's documented button timing. Skip Bluetooth-only if the car automatically reconnects projection and there is no normal way to disconnect it separately. Record phone model, Android and Android Auto versions, receiver model, and wired or wireless connection. If changing assistants prevents projection from starting, restore the previous assistant and record the incompatibility.

**Restore your original assistant** through Default app settings and check the phone gesture again. Clear events and uninstall the probe when finished.

## Interpreting the result

- **A car trigger repeatedly logs INVOKED** — test that exact route with a one-request audio session next. A callback gives no guarantee about which microphone or speakers Android will use.
- **Bluetooth works, projection does not** — that button is a Bluetooth-only candidate on this setup. Retest the phone gesture while connected to confirm the probe still works.
- **Only the phone works** — if the car opens Google or the vehicle assistant, stock projection has not forwarded those tests to the phone role. ADB cannot confer ownership of the button. Consider a separate Talk action in an eligible Android Auto app for an appropriate supported task.
- **No callback and no visible response** — inconclusive. Check the phone control, pairing, assistant selection and vehicle manual before attributing the failure to projection.

### Next test after successful routing

Start music in the usual player. On one trigger, request transient audio focus, capture one short question such as “What's my phone battery level?”, stop capture, read the phone battery locally, speak a short answer and abandon focus when speech ends. Verify the input device and output route separately. Observe whether the original music returns at the prior volume. Repeat with music already paused to catch unwanted playback. Never send a generic Play command. Test cancellation, silence timeout, focus loss and disconnect for prompt cleanup and no delayed speech. Keep this path separate from accessibility commands.

## Optional Mac tools

From the repository root, build with JDK 17+, Android SDK platform 34 and Build Tools 35.0.0. Set `ANDROID_HOME` to the installed SDK if outside the Homebrew default. This build uses its own local debug key and does not require the main app's toolchain.

```sh
bash experiments/assist-probe/build.sh
```

For installation over an already authorized USB debugging connection, with exactly one phone connected, run

```sh
adb devices
adb install -r experiments/assist-probe/build/Actwire-Assist-Probe.apk
```

Disconnect the Mac before plugging the phone into the car. No ADB connection is needed for the log. The [existing car probe](../../tools/car-probe.sh) can collect optional version and assistant settings snapshots. Its Actwire process log filter targets the main app, so read **INVOKED** directly in the standalone probe.

See the [full research and Desktop Head Unit instructions](../../docs/ANDROID_AUTO_RESEARCH.md) for optional Android Auto simulation. A simulated press cannot establish how the physical vehicle routes its buttons.
