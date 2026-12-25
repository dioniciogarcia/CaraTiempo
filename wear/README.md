# CaraTiempo Wear — 0.1.1 preview

A standalone, outgoing-first native Wear OS app with its own package ID (`com.caratiempo.wear`) and independent Gradle project. Uses the same deployed account and signaling API as the phone. No phone UI, backend or Cloudflare changes.

- Sign in with the existing CaraTiempo account. The encrypted Android Keystore-backed session is registered as a separate Wear device. Contacts are loaded from the server; add contacts on the phone.
- Tap a contact to place an audio-only call; use Refresh to look for incoming voice calls while the watch app is open. No incoming push alerts, idle background service, periodic idle polling, camera, video encoders/decoders, or raw PCM transmission.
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
