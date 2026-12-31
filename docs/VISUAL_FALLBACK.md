# Android on-device screen OCR (experimental)

Actwire uses accessibility labels first. **Screen OCR is off by default**; enable
it in Actwire settings only if desired. On Android 14+ say **scan screen** to
surface visual text choices or make a normal explicit click request. If its
accessibility lookup fails and OCR is enabled, the floating HUD announces
“No accessibility match · scanning screen with OCR”.

This is a real, local optical recognizer: **Tesseract4Android 4.9.0** (Tesseract
5.5.1 C++ recognizer/Leptonica) and the official English fast LSTM model.
It is not pure Blood OCR. Actwire's existing Blood decision ranker matches
a spoken target against OCR candidates; visual geometry and native Android
captures/actions are a platform adapter. No cloud request or runtime download.
The SHA-pinned build stage in `tools/fetch-ocr.sh` packages only the ARM64
shared libraries and English data; upstream dependency notices are included
in `apps/android/ocr-notices/` and APK assets. The model is unpacked into private
no-backup storage at first use and integrity-checked. No user pixels are stored.

## User-visible flow

1. Accessibility is attempted first for a normal explicit click. Say “scan
   screen” for a broader visual check. The HUD reports the OCR stage.
2. On API34+ the service uses Android's [window-specific screenshot API](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService#takeScreenshotOfWindow(int,%20java.util.concurrent.Executor,%20android.accessibilityservice.AccessibilityService.TakeScreenshotCallback)).
   The active app window must be unique, unprotected and unlocked, without IME
   or a focused system dialog. Android secure capture errors are respected.
   Screenshots are capped in size, processed once on a background worker, and
   Android hardware buffers are promptly closed; no pixels or OCR output saved,
   logged or uploaded.
3. A bounded paginated list is labeled **Visual · OCR**. Duplicate labels remain
   separate numbered choices. Pick a candidate by name or number; the selected
   text bounds are highlighted. Semantic labels/actions remain preferred.
4. A pixel-only tap always requires separate physical confirmation; the same
   window and selected text geometry must match a fresh capture within the
   expiry, and no covered target may be tapped. Do not click protected or
   consequential visual labels. Android dispatch completion is not proof that
   the app performed its intended action.

Current limitations: English printed text only (no icon recognition), exact
bounds-size mapping only, no password/security/permission screens, no Android
13-or-older screen fallback. Capture/gesture permissions are explicitly
declared in the AccessibilityService metadata and do not bypass FLAG_SECURE.
If Android doesn't expose safe data or visual scan fails, abstain. No automated
pixel sequences, sending messages or purchases; no use of instructions found
in app content. Pixel-only candidates are a new pathway and need real phone
validation before relying on them.

## Blood-native evaluation

Both `nickob4by/blood-ocr` (PP-OCRv4, ~9.61MiB detection+recognition weights;
AVX2 x86 kernels) and `iczky/blood-ocr` (PP-OCRv6 tiny/small architecture
scaffold) were checked; GitHub's license endpoint returned 404 for both.
Without a clear source license and ARM64 implementation, neither is bundled.
The eventual pure-Blood port should be built from permissively licensed
PaddleOCR model sources and portable ARM64 tensor kernels (Hematite is a
candidate), benchmarked before replacing the interim backend.

### Reproducible synthetic baseline

`tools/bench-ocr.py` generates original phone UI mockups (1080×1920 dark/light,
title/artist cards, accented words, duplicates and toolbar text). On the Linux
x86-64 cloud runner, Tesseract 5.5.0 CLI and the pinned English model with
sparse text PSM11, 5 cold CLI runs: median dark 248ms (max 311ms), light 171ms
(max 179ms); peak child RSS 47,384KiB. All authored titles/artist lines
(including duplicate Aurora, punctuation and accented Mélodie) recovered.
PSM6 merged the bottom controls into one line; PSM11 kept them distinct.
These are local measurements, not ARM64 phone latency or an accuracy claim
for every screen. Future gates: real handset p50/p95, memory/thermal usage,
false-positive rates, icon-only UI, accessibility screenshot secure rejection,
geometry shifts and repeated/ambiguous text.
