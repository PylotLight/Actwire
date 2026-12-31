# Permissions and first-run setup

Actwire asks only for the permissions you need. Voice transcription does not require Accessibility. Voice commands that act on other apps do, and the operating system requires a deliberate user grant. Enabling accessibility does **not** authorize Actwire to execute a pending command: each exact target still requires separate confirmation.

## macOS

Actwire's menu-bar drop and setup cue guide you to Accessibility. Choose the explicit accessibility setup control, follow the macOS permission prompt or System Settings fallback, and enable the **Actwire** app entry. Return to Actwire; the status is checked rather than inferred from whether Settings opened. If the permission has not taken effect, quit/relaunch the same bundled app and check again. You can skip setup and continue dictation-only.

Apple's supported mechanism is [AXIsProcessTrustedWithOptions](https://developer.apple.com/documentation/applicationservices/1459186-axisprocesstrustedwithoptions). It can request that macOS inform the user about missing accessibility access; the result reports current trust, not a grant made by the app. The user still chooses the appropriate permission in System Settings. On macOS versions with the Accessibility pane, [Apple's guide](https://support.apple.com/guide/mac-help/allow-accessibility-apps-to-access-your-mac-mh43185/mac) shows Privacy & Security → Accessibility. The Settings deep link is a best-effort convenience, not a guaranteed public API; fall back to manually opening the appropriate pane if it fails. The application does not modify the privacy database, use privileged scripts, or attempt to approve permission prompts. It does not need Full Disk Access or Screen Recording for this POC.

### Rebuilding without repeated permissions

Local builds default to ad-hoc signing. There is no paid Apple Developer membership requirement. However, ad-hoc signatures identify a specific binary version: Apple's [TN3127 on code requirements](https://developer.apple.com/documentation/technotes/tn3127-inside-code-signing-requirements/) explains how macOS associates privacy decisions with a code signature's designated requirement. Rebuilding with ad-hoc signing can prompt for microphone or Accessibility again, even with the same bundle identifier.

If you already have a suitable local code-signing identity in your Keychain (e.g. Apple Development or a local developer signing certificate), you can reuse it for every build:

```sh
security find-identity -v -p codesigning
ACTWIRE_SIGN_IDENTITY="<identity name or SHA-1 from the list>" sh apps/macos/build.sh
open dist/macos/Actwire.app
```

The same identity signs the native library and app bundle. With a stable bundle identifier and signing identity, macOS has the ability to recognize successive builds as the same application. Permission retention remains subject to OS policy, the certificate and installed app version; test on your Mac. The first switch from ad-hoc to an identity may require new approvals. Keep that identity private under your control. This option neither creates a certificate nor changes Keychain trust; no signing secrets are put in Git. A local self-signed identity is not a distribution/notarization certificate.

If you do not have an existing identity, Apple documents [creating a self-signed certificate in Keychain Access](https://support.apple.com/guide/keychain-access/create-self-signed-certificates-kyca8916/mac). In Certificate Assistant, choose Create a Certificate, a distinct name such as `Actwire Local Development`, and the Code Signing certificate type. Keep the private key in your own login keychain. Use the identity only if `security find-identity -v -p codesigning` lists it as valid. Do not install a new trusted CA, change system-wide trust or weaken Gatekeeper to make it work; the ad-hoc path is still supported if you prefer it.

For troubleshooting:

```sh
codesign -d -r- dist/macos/Actwire.app
codesign --verify --deep --strict dist/macos/Actwire.app
```

Use the same bundled app, not a bare binary launched by `blood run`. If macOS still shows the old build as permitted but the new one is not, revisit the app's entry using Apple's normal settings UI. Do not disable system security or edit permission databases.

## Android

Open Actwire's optional accessibility setup and follow the Android Settings screen to **Actwire voice clicks**. Turn the service on deliberately. Actwire distinguishes OS enablement from a connected service; return to the app and check the status. On some sideloaded Android versions the OS may restrict enabling accessibility; use the standard app details/settings UI to decide if you trust this particular app. If the OS or a device policy disables the option, use dictation-only rather than trying to evade it.

Android exposes the public [Accessibility settings intent](https://developer.android.com/reference/android/provider/Settings#ACTION_ACCESSIBILITY_SETTINGS) and [enabled-service status](https://developer.android.com/reference/android/view/accessibility/AccessibilityManager#getEnabledAccessibilityServiceList(int)). There is no general app-controlled permission grant API for AccessibilityService. The app only opens settings on explicit request, never clicks permission switches itself or silently grants permissions. No new broad permissions are required for this flow.

## Permission regression tests (device)

- First launch with Accessibility off: clear setup choice, ordinary transcription remains usable; no unexpected permissions or background prompt.
- Select setup: OS permission interface appears. Decline or leave settings without toggling; status stays off, no repeated prompts, no prior command executes.
- Grant then return: current authorization is shown. Perform a fresh harmless test command, explicitly confirm its proposal, and observe the action result.
- Revoke while idle and while a proposal is visible: subsequent access or confirmation must fail closed. No stale proposals executed after re-grant.
- Quit/open and rebuild using the same signing identity on macOS; verify actual permission retention if desired. Resetting permissions is never required by the application.

No physical-device verification is implied by cloud source tests. See [Mac guide](../apps/macos/README.md) and [Android guide](../apps/android/README.md).
