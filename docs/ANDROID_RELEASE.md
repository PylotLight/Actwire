# Android development releases (Komi)

The manual release workflow produces one signed ARM64 APK (`com.pylotlight.actwire`, Android 9+, Vulkan 1.1). The [manual Android APK workflow](https://github.com/PylotLight/Actwire/actions/workflows/android-release.yml) has no push or pull-request trigger, so normal repository edits consume no build minutes. It is not a production release or Play Store distribution.

## One-time signing setup

On your own computer, with JDK 17+ and [GitHub CLI](https://cli.github.com/) authenticated to the Actwire repository (`gh auth login`, if needed), run:

```bash
git pull
./tools/setup-android-release.sh
```

Choose a strong password when prompted. The script creates a private signing key at `~/.actwire/signing/actwire-release.p12` (or uses that existing key), displays only its public certificate fingerprint, and asks before configuring GitHub. Back up the key and password securely; losing or changing the key prevents Android and Komi from updating an existing install. **Never paste the keystore or passwords into chat or commit them to Git.**

If you already installed a locally built Actwire APK and want seamless updates from that exact development key, run this instead:

```bash
./tools/setup-android-release.sh --reuse-debug
```

This reuses your own existing, uniquely generated `apps/android/build/actwire-debug.jks` and its historical local-dev alias/password. It does not generate a common public key. Use the dedicated release key if there is no existing install; if switching from a different local signing key, Android will require uninstall/reinstall (which can remove app data). For another existing release key, set `ACTWIRE_RELEASE_KEYSTORE=/path/to/your-key.p12` and `ACTWIRE_RELEASE_KEY_ALIAS=your-alias` when running the setup script.

The setup script configures the repository's **android-release** GitHub Actions environment with a deployment rule allowing **only the branch main**, and stores these environment secrets through `gh secret set` stdin:

- `ANDROID_RELEASE_KEYSTORE_B64` — base64 of the private keystore file.
- `ANDROID_RELEASE_KEY_ALIAS`
- `ANDROID_RELEASE_STORE_PASSWORD`
- `ANDROID_RELEASE_KEY_PASSWORD`

It sets the repository variable `ANDROID_RELEASE_CERT_SHA256` to the lowercase public certificate SHA-256 (not secret). This is deliberately a repository variable so the read-only version/history job can verify prior identity without credentials. The script refuses to replace a different pinned certificate or widen existing branch policies. If GitHub rejects the environment setup, configure **Settings → Environments → android-release → Deployment branches and tags → Selected branches and tags → Branch main** manually, then rerun setup. Environment-scoped secrets prevent a modified non-main workflow from reading the key. Public GitHub repositories support these protections without a paid plan; keep the environment branch restriction and trusted write access to main.

## Publish or build only

1. In GitHub, open **Actions → Android APK (manual) → Run workflow**.
2. Leave branch on **main**.
3. Enter a new stable numeric version such as **0.0.5**. Select **publish = true** for a normal release that Komi can discover, or **false** for a signed Actions artifact only.
4. Wait for the run to finish. Fix any failed build gates; an unsigned artifact is never an official APK release.

Or use the CLI:

```bash
gh workflow run android-release.yml --repo PylotLight/Actwire --ref main -f version=0.0.5 -f publish=true
```

The APK is always named `Actwire-android-arm64.apk`; the version resides both in the tag `v0.0.5` and Android manifest. The release includes the APK, `Actwire-android-arm64.apk.sha256` (file digest) and `Actwire-signing-cert.sha256` (public signing-certificate digest). GitHub publishes the release with a development label only after the APK signature, expected certificate, package ID, exact version, ARM64 ABI and ZIP alignment have been checked. A regular, non-draft/non-prerelease release allows Komi to see it; no automatic publish occurs on code pushes.

The version code is computed as `major * 1,000,000 + minor * 1,000 + patch`, with minor/patch limited to 0–999 and total limited to Android's 2,100,000,000 bound. The first release must be at least 0.0.5 (the previous local dev APK is code 4). Every published Android release must have a strictly higher version code, and tags are never reused. The workflow checks release history and the preceding signing certificate before building and again before publishing. If you install a higher-numbered signed Actions artifact, choose an even higher release version for a future update. If a previous release has no recorded certificate, the history check fails closed until its identity has been audited.

## Explicit debug previews

These development prereleases are not the stable release identity. Komi may require enabling prereleases to discover them. The stable history check exempts **only** published prereleases with one of the exact tag/asset manifests below (no missing or additional files):

| Tag | APK | APK checksum | Public signing certificate |
| --- | --- | --- | --- |
| `android-dev-ff44fa4` | `Actwire-dev-ff44fa4-arm64.apk` | `Actwire-dev-ff44fa4-arm64.apk.sha256` | `Actwire-dev-ff44fa4-signing-cert.sha256` |
| `android-dev-0.0.5` | `Actwire-dev-0.0.5-arm64.apk` | `Actwire-dev-0.0.5-arm64.apk.sha256` | `Actwire-dev-0.0.5-signing-cert.sha256` |

Any changed status or asset manifest, other preview tag, or normal Android release remains subject to the fail-closed history and certificate checks. The 0.0.5 preview contains the in-app command test page. Its unique development key differs from the first ff44fa4 preview's lost temporary key, so **uninstall the first preview before installing 0.0.5**. The 0.0.5 preview key is not a stable release key; **uninstall any preview before installing the first stable-key APK**. Uninstallation removes app data, so preserve anything needed first. Reinstall and manually enable the required permissions again.

## Install from Komi

Open [Komi Store](https://komistore.app/), open/search for the repository [PylotLight/Actwire](https://github.com/PylotLight/Actwire), and select the newest normal release's **Actwire-android-arm64.apk** asset. This is an actual GitHub Releases installer asset, not an Actions artifact. Komi tracks repository versions and signing identity; later releases using the same certificate, package ID and increasing version code can update the existing app. If no release has been published yet, Komi has no APK to install. An artifact-only run is available in Actions for authorized download, not in Komi.

## Build and security details

- Manual workflow only, globally serialized with no cancellations. The preflight validates the repo/main ref and version progression. A short protected-environment job checks all signing secrets before any expensive build.
- The build runner checks out the exact dispatch commit, fetches the pinned Blood 0.0.28 Linux compiler and Kotlin 2.2.21 compiler by verified SHA-256, uses JDK 17, SDK Platform 35, Build Tools 36.1.0 (actual Linux package D8 9.0.3-dev; 36.0.0 ships an insufficient 8.10.9-dev), and NDK r28c (28.2.13676358). The existing locked Blood UI source and pinned BloodASR source/model remain verified inputs. It has read-only repository permission and no signing secrets. Its short-lived **internal-unsigned** Actions artifact is solely a handoff; do not install or publish it.
- A separate runner with the protected `android-release` environment downloads the aligned APK, uses only the trusted repository signing helper and official Android signing tools, and signs using private environment credentials. The keystore is decoded temporarily and deleted at step exit; passwords are supplied to apksigner through environment-variable references, not literal arguments. It produces only the verified signed APK and checksum files. A separate publish job has contents-write permission, does not receive signing secrets, and uses the built-in GITHUB_TOKEN to create a release at the exact build commit.
- The release-signing helper was exercised on a deliberately non-runnable fixture APK with actual Build Tools 36.1.0, including signature/certificate checks, alignment, checksum and wrong-certificate rejection. Full Android release execution and physical-device installation are validation gates until an authorized workflow run succeeds. Prior cloud source checks, IR generation, Kotlin/D8 and resource linking do not prove the linked APK runs. No third-party paid signing/build service is required.

References: [GitHub manual workflow dispatch](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#workflow_dispatch), [environments and branch restrictions](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments), [GitHub CLI release creation](https://cli.github.com/manual/gh_release_create), [Android versionCode](https://developer.android.com/studio/publish/versioning), [apksigner](https://developer.android.com/tools/apksigner), [Kotlin compiler release](https://github.com/JetBrains/kotlin/releases/tag/v2.2.21), [Blood compiler release](https://github.com/anomalyco/blood/releases/tag/v0.0.28), [Komi Store](https://github.com/komi-store/komi-store).
