# CaraTiempo Android 0.1.2 — native source preview

Native Android (Kotlin / Compose / WebRTC), no WebView. Designed for Galaxy S25+ and Android 12+.
A test build is compiled by GitHub Actions. Device testing is still required. Version 0.1.2 adds immersive video, floating touch controls, screen-awake behavior, and a camera-facing aware local preview. Version 0.1.1 fixed the pre-authentication heartbeat race.

## 1. Update the existing website
First deploy the separate Voice Room website v0.4.0 ZIP using UPDATE.cmd. Keep the existing Worker name and ROOM_PASSWORD. No new backend or paid media server is required. Do not deploy over an active call.

## 2. Build the APK
### GitHub Actions (recommended on Windows, no local Android Studio needed)
1. Open the existing CaraTiempo repository.
2. Go to Actions > Build Android APK > Run workflow (or push to main).
3. After the workflow succeeds, download the artifact CaraTiempo-v0.1.2 and extract CaraTiempo-v0.1.2.apk. Artifacts are debug-signed. GitHub-hosted debug signing keys can change across builds; until a stable signing key is configured, uninstall/reinstall may be necessary, clearing settings.

### Local alternative
Install Android Studio and use its SDK Manager to install Android SDK Platform 35 and Build Tools 35.0.0. Install JDK 17 and Gradle 8.9 (or use Android Studio's Gradle integration with Gradle 8.9). Open this folder as a project; sync Gradle. Build > Build APK(s), or run gradle :app:assembleDebug. APK path: app/build/outputs/apk/debug/app-debug.apk.

## 3. Test
- Open CaraTiempo; Call or Video call > existing room password. Remember is optional (Android Keystore protected).
- Accept microphone permission; camera permission is optional for voice. Bluetooth permission allows route enumeration. Notification permission enables an ongoing-call notification with End action.
- Once joined, the Android share sheet opens with an invitation link. Send via WhatsApp or text to Lucy. She opens the link in Safari and taps Join room, then grants mic permission; camera can be turned on manually.
- Browser stays the other endpoint. Native audio is Opus; website raw PCM should fall back to Opus. For first tests choose Opus only on the website.
- Speaker/earpiece/Bluetooth: tap the sound route control. Verify actual output.
- Wi-Fi default 1080p60 target with maximum 25 Mbps and 256 kbps Opus cap; mobile/other metered networks default 720p30 with 3 Mbps and 128 kbps Opus cap. Both are adjustable in Settings. Actual measured FPS/resolution/bitrate depend on camera, hardware encoding, remote browser and congestion. Unmetered Wi-Fi only triggers maximum profile. Do not treat targets as guaranteed output.
- Turn on/off camera, flip, mute, end, view network stats in Info. Try background/lock, return from WhatsApp, and reconnection. The native foreground service is intended to keep a call alive; physical device tests are still needed.
- Links expire if not redeemed within 30 minutes, are tied to a single guest browser upon redemption, and are revoked on owner's signaling disconnect/end/room reset. A new invite can be created after the guest leaves. A transient guest reconnect can reuse the link while the owner remains in the room.
- Existing room supports two people at a time. Contact model is separate from connection engine. Future contact list / accounts / independent rooms are intentionally out of scope for this release.

## Validation and known limitations
Backend invite, signaling, lease, media, PCM and output unit tests passed. Android compilation, lint, microphone route, live cross-platform call, background operation and camera performance have not yet been verified. Browser smoke test unavailable because the installed Chromium launcher has no browser binary. Native PCM is deliberately excluded pending stability work. No TURN is enabled by default; restrictive networks can fail P2P. No 60 FPS or temperature guarantee.
