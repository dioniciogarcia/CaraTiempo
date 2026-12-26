# CaraTiempo Wear — 0.3.0 preview

0.3.0: tapping a contact, on the list or the tile, opens a full-screen profile with their photo (or initial) instead of calling. The profile requests watch Wi-Fi right away; Call uses it, or waits for it and then starts by itself. This replaces the separate Watch Wi-Fi page and its Continue tap. The microphone service is still never started inside a network callback: the network only changes the state, and the resumed, awake screen starts the service 300 ms later, only after Call was tapped. Unused Wi-Fi is released after 20 seconds or on leaving, and leaving cancels a waiting call. Contact photos and full names need website 0.8.0; photos are kept on the watch until signing out. **Not yet tried on a physical Watch7**, including the crash that led to the Continue tap in 0.2.2.

## 0.2.3

Continue call moves an active voice call from another device to the watch. Since 0.3.0 it also waits for watch Wi-Fi on the profile; the other device keeps the call until the watch joins.

## 0.2.2

0.2.2: Wi-Fi preparation and microphone service startup are separate. After validated Wi-Fi becomes ready, tap Continue. Returning from watch settings offers Retry Wi-Fi. Network preparation now records a local diagnostic stage before the microphone service starts. Physical Watch7 crash verification is still needed.

## 0.2.1

New in 0.2.1: before an outgoing call or joining an incoming call, the watch requests a validated Wi-Fi network for up to 12 seconds. If unavailable, open watch Wi-Fi settings, retry, or explicitly use the system/phone connection. A Wi-Fi lease is released on cancel or service teardown; idle polling does not request Wi-Fi. The in-call label reports app process binding, not a verified WebRTC media route. Network loss falls back to system routing; existing media may still disconnect. Bluetooth headset routing is unchanged.

New in 0.2.0: the redesigned look shared with the phone app; a full-screen incoming call with Join and Decline while the app is open (checked every 8 seconds, only on screen); touch-bezel scrolling; a dimmed call screen when the wrist goes down; and a quick-call tile with the first three contacts. The 0.1.2 microphone test is kept, restyled as a watch list (`MicTestView` in `WatchUi.kt`; recording and playback stay in `MicTest.kt`). The call engine is unchanged. The icon files under `app/src/main/java/androidx` are copied unchanged from Google's Material Icons (Apache License 2.0). The notes below describe the call engine.

A standalone, outgoing-first native Wear OS app with its own package ID (`com.caratiempo.wear`) and independent Gradle project. Uses the same deployed account and signaling API as the phone. No phone UI, backend or Cloudflare changes.

- Sign in with the existing CaraTiempo account. The encrypted Android Keystore-backed session is registered as a separate Wear device. Contacts are loaded from the server; add contacts on the phone.
- Tap a contact to open their profile, then Call to place an audio-only call. No incoming push alerts, idle background service, periodic idle polling, camera, video encoders/decoders, or raw PCM transmission.
- During a call: mute, speaker/headset selection, hang up, active-call status, and periodic RTT. Native WebRTC mono Opus, a 32 kbps cap with DTX/FEC preferred, regular signaling lease pings, and microphone foreground service. The display may sleep normally. Android requires an ongoing foreground-service notification, not an incoming call alert.
- Pair Bluetooth headphones directly with the watch. Android's communication audio routing selects the matching microphone automatically when a compatible headset is available. Split headphone output/watch microphone is deliberately not implemented.
- Bluetooth-only Watch7 needs an internet route via Wi-Fi or the phone's network proxy. Direct media can be attempted, but ICE/NAT and watch networking determine whether a connection succeeds; TURN is required for some networks. Test Wi-Fi and phone Bluetooth relay separately.
- No seamless handoff yet; the server intentionally refuses two simultaneous devices in a single account call. No Windows app included.
- Physical Watch7 testing of Bluetooth headset microphones, screen-off calls, battery drain, and heat is required; the preview does not guarantee those outcomes.

## Build/install

GitHub Actions **Build Wear OS APK** signs the APK with the existing protected CaraTiempo signing bundle, verifies it against the phone release and publishes a separate prerelease tag (`wear-v0.1.1`). This does not alter the phone's latest-release updater. Use wireless ADB debugging to install the APK on the watch, or another trusted Wear OS sideloading method. Do not install it on the phone.

Local build: run Gradle 8.9 / JDK 17 from `wear/` with Android SDK 35. Development APKs are not release-signed.

## 0.1.1 compatibility patch
Audio-only calls use a background WebRTC initializer, software audio effects, compatible software codec factories (no video track or EGL), guarded asynchronous negotiation, and device-local diagnostic markers. If a process exits unexpectedly, the next launch shows the last call stage and Android exit category. No diagnostic is transmitted. Physical testing remains required.
