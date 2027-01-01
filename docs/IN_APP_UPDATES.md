# In-app Android updates

Home and Settings both open **Updates & changelog**. Opening the page checks the
public GitHub releases endpoint; Check for updates repeats the request. The
installed version, latest available stable Android version and release notes are
shown together. Cached notes and a bundled release-history snapshot remain
readable offline, but cached history cannot start an installation. The
changelog displays release text as plain text; links and HTML are not executed.

## In-place installation

1. Install a release signed with the canonical Actwire Android certificate.
2. Open Updates and tap Download & install when a newer signed release is
   available. Android may first require allowing this source to install apps.
   Return to Actwire and tap the button again.
3. Actwire pauses the floating listener, downloads the exact ARM64 release
   asset, displays progress and verifies its advertised byte count and SHA-256.
   The APK package ID, versionName/versionCode and signer must match the signed
   release identity and the currently installed app. No downgrades, debug-key
   replacements, drafts, prereleases, or ambiguous duplicate releases.
4. The APK is staged in an Android PackageInstaller session. Android presents
   its normal installation confirmation; Actwire never clicks that prompt.
   If the app leaves the foreground before the handoff, the staged session is
   abandoned. On success Android replaces Actwire without uninstalling it,
   preserving package data and compatible grants. Reopen the app and rearm
   the ruby if needed. No automatic background installation.

Only the public GitHub releases API and its HTTPS release-asset endpoints are
used. No GitHub login, user credentials, device identifiers, audio or private
screen content are sent. TLS, exact asset name/URL, size cap, digest, pinned
certificate and PackageInstaller's own signature verification are distinct
checks. The download is transient in app-private cache and is deleted after
staging; Android owns the staged session. If the app is force-killed during a
download, Android can reclaim the cache. No broad storage permission is needed.

## Release checklist

Keep substantive user-facing notes on each published release, alongside
`Actwire-android-arm64.apk` and its CI-generated SHA-256 sidecar. GitHub REST
provides the APK asset digest used by the updater. The bundled historical JSON
is a fallback snapshot, not an update authority; the live release list is the
source of truth. A source-only commit is not a published update.

Target-device qualification: install the first updater-enabled signed version
from GitHub/Komi, publish a higher signed version, check for it in the app,
cancel a download, retry, enable unknown app sources when asked, confirm
installation, and verify the new version and settings are retained. Also test
offline history, no newer release, cancellation of the Android prompt,
rotation/background during download, and mismatched signing certificate.
Host tests cover version parsing, filtering, asset metadata, redirects and
package/signer validation; they cannot verify the OEM installer UI.
