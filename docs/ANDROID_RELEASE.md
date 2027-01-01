# Android development releases (Komi)

The manual release workflow produces one signed ARM64 APK (`com.pylotlight.actwire`, Android 16+, Vulkan 1.1). The [manual Android APK workflow](https://github.com/PylotLight/Actwire/actions/workflows/android-release.yml) has no push or pull-request trigger, so normal repository edits consume no build minutes. It is not a production release or Play Store distribution.

## Canonical Android signing identity (one-time CI setup)

The existing 0.0.5 Android preview established the canonical Actwire signing certificate:

```
c3cb3afed49e41d0f22e5351dd1b422f4d6a3988d646a648b9afc887e8fd25fa
```

That public SHA-256 is pinned in `apps/android/release-cert.sha256`. Version 0.0.6 onward must use the same private key and a strictly increasing version code; the signing helper, release preflight, and setup script refuse a missing or mismatching identity. **Do not generate a new key for an existing installation.** Losing or replacing the key prevents Android and Komi from updating installed copies.

The owner has preserved the unique existing private key and rewrapped it in a password-protected PKCS12 file with the same signing certificate. Keep an encrypted backup of that keystore and its password. Never paste a private key or password into chat, upload it as a release asset, or commit it to Git.

With the canonical private file and JDK 17+, authenticate `gh` to the repository as its owner (e.g. `gh auth login`), then run on the authorized computer **without shell xtrace**:

```bash
ACTWIRE_RELEASE_KEYSTORE=/private/path/actwire-release.p12 \
ACTWIRE_RELEASE_KEY_ALIAS=actwire-release \
ACTWIRE_RELEASE_PASSWORD_FILE=/private/path/actwire-release-password \
./tools/setup-android-release.sh
```

The password-file option reads the already protected local file into process memory only; neither password nor key is printed or used as a command-line parameter. For a manually managed existing key, omit the password-file option and the helper prompts with hidden input. If the canonical original local debug keystore still exists at `apps/android/build/actwire-debug.jks`, `--reuse-debug` accepts only that same certificate. A different local debug key will be rejected, not silently promoted.

After the user explicitly approves, the setup script configures the repository's **android-release** GitHub Actions environment with the single deployment branch **main**, and stores these environment secrets via `gh secret set` stdin:

- `ANDROID_RELEASE_KEYSTORE_B64` — base64 of the protected private keystore file.
- `ANDROID_RELEASE_KEY_ALIAS`
- `ANDROID_RELEASE_STORE_PASSWORD`
- `ANDROID_RELEASE_KEY_PASSWORD`

The public repository variable `ANDROID_RELEASE_CERT_SHA256` is set to the exact canonical fingerprint. It must equal the checked-in pin before any build/signing or history check proceeds. The helper refuses other signing identities and does not widen existing environment policies. If GitHub rejects environment setup, configure **Settings → Environments → android-release → Deployment branches and tags → Selected branches and tags → Branch main** manually, then rerun setup. Environment-scoped secrets protect release keys from untrusted branch workflows; public GitHub repositories support these protections without a paid plan. Keep trusted write access to main.

## Build and sign on your Mac

Install JDK 17 (`brew install openjdk@17`) and Android command-line tools (`brew install --cask android-commandlinetools`). Run one of these commands from the Actwire checkout with the version you want in the APK.

```bash
bash tools/build-android-release.sh local 0.0.16
bash tools/build-android-release.sh hemvm 0.0.16
```

Both commands build your current working tree and write the verified release-signed APK and checksums to `dist/android/0.0.16/`. They use the existing `~/.actwire-signing/actwire-release.p12` and `~/.actwire-signing/actwire-release-password` by default. Override the paths with `ACTWIRE_RELEASE_KEYSTORE` and `ACTWIRE_RELEASE_PASSWORD_FILE` if needed. The local path installs the SDK, NDK, Blood, and Kotlin versions pinned for CI on the Mac and signs there. The HemVM path keeps all tooling in the guest: it builds in a pinned Linux ARM64 image by default, HemVM streams the keystore into its offline signing container inside the VM (network-none, read-only; the guest cannot see host paths, so the key is never bind-mounted or copied into the workspace), and badging/certificate/alignment verification also runs inside the VM with the pinned image. The Mac needs no JDK or Android tools for the HemVM path, only the `hemvm` and `docker` clients.

The HemVM path defaults to a dedicated `android` HemVM profile (started on demand with `--docker-only --no-activate --cpu 4 --memory 8 --disk 64` if not already running) and builds a native `linux/arm64` image from `apps/android/hemvm.Dockerfile` (Temurin JDK 17 on Ubuntu 24.04 `noble`, Commit451's SHA-256-pinned `36.1.0` ARM64 build-tools binaries, Google's SHA-1-pinned `android-ndk-r31-beta1-linux-arm64.zip` with unused target ABIs stripped, Blood `0.0.30` `linux-arm64`, and Kotlin `2.2.21`). No QEMU emulation is used on Apple silicon. Set `HEMVM_ANDROID_CONTEXT` for another running HemVM context, `HEMVM_ANDROID_PLATFORM` to override the platform, or `HEMVM_ANDROID_IMAGE` for a prebuilt image. It uses a `hemvm` binary supporting `--cache-dir` (`PATH` first, then `../HemVM/bin/hemvm` / `../hemvm/bin/hemvm`; override with `HEMVM`) and persists Blood, ASR, and OCR caches across runs via `/root/.blood` and `/root/.cache`.

See the [build timing comparison and benchmark protocol](ANDROID_NATIVE_PERFORMANCE.md#5-build-and-release-comparison) for the recorded CI and native ARM64 HemVM timings. Build and verification timings are not publication timings.

## Publish or build only

1. In GitHub, open **Actions → Android APK (manual) → Run workflow**.
2. Leave branch on **main**.
3. Enter a new stable numeric version such as **0.0.6**. Select **publish = true** for a normal release that Komi can discover, or **false** for a signed Actions artifact only.
4. Wait for the run to finish. Fix any failed build gates; an unsigned artifact is never an official APK release.

Or use the CLI:

```bash
gh workflow run android-release.yml --repo PylotLight/Actwire --ref main -f version=0.0.6 -f publish=true
```

The APK is always named `Actwire-android-arm64.apk`; the version resides both in the tag `v0.0.6` and Android manifest. The release includes the APK, `Actwire-android-arm64.apk.sha256` (file digest) and `Actwire-signing-cert.sha256` (public signing-certificate digest). GitHub publishes the release with a development label only after the APK signature, expected certificate, package ID, exact version, ARM64 ABI and ZIP alignment have been checked. A regular, non-draft/non-prerelease release allows Komi to see it; no automatic publish occurs on code pushes.

The version code is computed as `major * 1,000,000 + minor * 1,000 + patch`, with minor/patch limited to 0–999 and total limited to Android's 2,100,000,000 bound. The first canonical normal release must be at least 0.0.6 (the 0.0.5 preview already uses code 5). Every published Android release must have a strictly higher version code, and tags are never reused. The workflow checks release history and the preceding signing certificate before building and again before publishing. If you install a higher-numbered signed Actions artifact, choose an even higher release version for a future update. If a previous release has no recorded certificate, the history check fails closed until its identity has been audited.

## Explicit debug previews

These development prereleases are not the stable release identity. Komi may require enabling prereleases to discover them. The stable history check exempts **only** published prereleases with one of the exact tag/asset manifests below (no missing or additional files):

| Tag | APK | APK checksum | Public signing certificate |
| --- | --- | --- | --- |
| `android-dev-ff44fa4` | `Actwire-dev-ff44fa4-arm64.apk` | `Actwire-dev-ff44fa4-arm64.apk.sha256` | `Actwire-dev-ff44fa4-signing-cert.sha256` |
| `android-dev-0.0.5` | `Actwire-dev-0.0.5-arm64.apk` | `Actwire-dev-0.0.5-arm64.apk.sha256` | `Actwire-dev-0.0.5-signing-cert.sha256` |

Any changed status or asset manifest, other preview tag, or normal Android release remains subject to the fail-closed history and certificate checks. The 0.0.5 preview contains the in-app command test page. Its unique development key differs from the first ff44fa4 preview's lost temporary key, so **uninstall the first preview before installing 0.0.5**. The 0.0.5 preview key is now the canonical Android signing identity. Users updating from 0.0.5 to the same-certificate 0.0.6 normal release or later should update in place without uninstalling or regranting permissions. Only an old ff44fa4 installation or another differently signed local debug install must be uninstalled first (this removes app data). Stable preflight also checks the published 0.0.5 certificate fingerprint before accepting the next version.

## Install from Komi

Open [Komi Store](https://komistore.app/), open/search for the repository [PylotLight/Actwire](https://github.com/PylotLight/Actwire), and select the newest normal release's **Actwire-android-arm64.apk** asset. This is an actual GitHub Releases installer asset, not an Actions artifact. Komi tracks repository versions and signing identity; later releases using the same certificate, package ID and increasing version code can update the existing app. If no release has been published yet, Komi has no APK to install. An artifact-only run is available in Actions for authorized download, not in Komi.

## Build and security details

- Manual workflow only, globally serialized with no cancellations. The preflight validates the repo/main ref and version progression. A short protected-environment job checks all signing secrets before any expensive build.
- The build runner checks out the exact dispatch commit, fetches the pinned Blood 0.0.30 Linux compiler and Kotlin 2.2.21 compiler by verified SHA-256, uses JDK 17, SDK Platform 36, Build Tools 36.1.0 (actual Linux package D8 9.0.3-dev; 36.0.0 ships an insufficient 8.10.9-dev), and NDK r28c (28.2.13676358). The existing locked Blood UI source and pinned BloodASR source/model remain verified inputs. It has read-only repository permission and no signing secrets. Its short-lived **internal-unsigned** Actions artifact is solely a handoff; do not install or publish it.
- A separate runner with the protected `android-release` environment downloads the aligned APK, uses only the trusted repository signing helper and official Android signing tools, and signs using private environment credentials. The keystore is decoded temporarily and deleted at step exit; passwords are supplied to apksigner through environment-variable references, not literal arguments. It produces only the verified signed APK and checksum files. A separate publish job has contents-write permission, does not receive signing secrets, and uses the built-in GITHUB_TOKEN to create a release at the exact build commit.
- The release-signing helper was exercised on a deliberately non-runnable fixture APK with actual Build Tools 36.1.0, including signature/certificate checks, alignment, checksum and wrong-certificate rejection. Full Android release execution and physical-device installation are validation gates until an authorized workflow run succeeds. Prior cloud source checks, IR generation, Kotlin/D8 and resource linking do not prove the linked APK runs. No third-party paid signing/build service is required.

References: [GitHub manual workflow dispatch](https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows#workflow_dispatch), [environments and branch restrictions](https://docs.github.com/en/actions/how-tos/deploy/configure-and-manage-deployments/manage-environments), [GitHub CLI release creation](https://cli.github.com/manual/gh_release_create), [Android versionCode](https://developer.android.com/studio/publish/versioning), [apksigner](https://developer.android.com/tools/apksigner), [Kotlin compiler release](https://github.com/JetBrains/kotlin/releases/tag/v2.2.21), [Blood compiler release](https://github.com/anomalyco/blood/releases/tag/v0.0.30), [Komi Store](https://github.com/komi-store/komi-store).
