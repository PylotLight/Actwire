# Actwire native feedback sound pack

Android is the first runtime integration. SoundPool plays short preset Ogg samples with stable logical IDs. Settings exposes Off, three swappable defaults, per-event overrides, gain and a 35-clip audition picker. The authoritative Android trigger/guard matrix is in [the Android guide](../apps/android/README.md#native-sound-feedback).

The shared assets are original Blood Sound synthesized effects, Ogg-converted and checksum-verified. The generated catalogue and third-party notice accompany the sound files. Native audio is not a reasoning input, and no speech or screen content is retained to choose a sound.

## Future native macOS adapter

Use the same event and preset IDs and verified assets. Bundle short assets with the signed .app, preload via AVAudioPlayer or an existing narrow AppKit audio adapter, and expose equivalent pack/volume/preview settings. Play activation before AVFoundation begins capture; while the live session is active, only play short outcomes during an explicit, bounded discarded-input decision window with tail and VAD rearm. Avoid audio focus tricks, transcript-triggered cues and unnecessary background work. Device acceptance must include actual mic isolation on speakers and Bluetooth, hardware silent state and OS audio route. This is a design path only; the current Mac runtime has not been changed.

The [45-event catalogue](sound-events.json) records the wider touch, listener, decision, action, workflow and setup surface. Its enabled flag identifies the ten logical runtime event categories in this first Android pass; other entries are planned/granular candidates, not implemented independent sounds. Visual-only mic-ready, speech-end, screen-lock and thinking stages deliberately stay silent.

The current Android outcome adapter maps fixed host result strings to sound events. This is intentionally narrow but strings are fragile under UI refactors. Migrate to explicit typed action receipts and event emission at the domain/host boundary as the Blood-native architecture evolves; preserve exactly the distinction between accepted request, verified effect, rejection and unknown outcome.
