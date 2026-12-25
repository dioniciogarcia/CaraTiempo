# CaraTiempo v0.3.1

New in v0.3.1: a full update screen (Settings > Check for updates) with progress, time left, cancel, resume and what's new; a banner on the contacts screen when a version is ready; and a much smaller APK. **For each release, rewrite RELEASE_NOTES.md**: first line `# <versionName>`, then `- ` lines. The app shows them as "What's new". The icon files under `app/src/main/java/androidx` are copied unchanged from Google's Material Icons (Apache License 2.0); to use another icon, copy its file there too.

New in v0.3.0: redesigned phone app (light and dark follow the phone setting). Calls, accounts, the website and the Wear OS app are unchanged. The private room is now called "Create link" on the main screen; devices and sign out moved to Settings. The font is Plus Jakarta Sans (SIL Open Font License 1.1).

## Earlier: v0.2.1 account/contact preview

Hotfix: return to Contacts automatically after a contact call ends, refresh the foreground browser inbox every five seconds, and accept eight-character account passwords. Existing accounts, passwords and Cloudflare secrets are preserved.

New in v0.2.1: register/sign in with username and password, exact username search, incoming/outgoing friend requests, separate authenticated contact calls, foreground call inbox, device registration/revocation. Existing private room and passwordless invite link remain available.

**First update the website** using the `backend/` folder or Website ZIP from the Actions artifact. Double-click UPDATE.cmd to deploy the new SQLite-backed account directory and set up the one-time secret. Do not rotate ACCOUNT_PEPPER. See backend/README.md. No separate D1 database needed.

Then install the v0.2.1 APK from Actions. Create accounts on Android and/or at https://private-voice-room.dioniciogarcia.workers.dev/accounts.html. Search for exact usernames, send/accept requests, call and join from the foreground contacts list. On iPhone Safari, video can be enabled manually after connection. The old private-room workflow remains under Private room / share link.

Not yet implemented: background push notifications, call Handoff, Wear OS, Android TV and Windows. Registered devices are the Handoff foundation. Native and Cloudflare deployment still need physical/live testing.

## Original private-room documentation

Native Android (Kotlin / Compose / WebRTC), no WebView. Designed for Galaxy S25+ and Android 12+.
A test build is compiled by GitHub Actions. Device testing is still required. Version 0.1.2 adds immersive video, floating touch controls, screen-awake behavior, and a camera-facing aware local preview. Version 0.1.1 fixed the pre-authentication heartbeat race.

## 1. Update the existing website
First deploy the new backend website ZIP using UPDATE.cmd. Keep the existing Worker name and ROOM_PASSWORD. No new backend or paid media server is required. Do not deploy over an active call.

## 2. Build the APK
### GitHub Actions (recommended on Windows, no local Android Studio needed)
1. Open the existing CaraTiempo repository.
2. Go to Actions > Build Android APK > Run workflow (or push to main).
3. After the workflow succeeds, download the artifact CaraTiempo-v0.2.1 and extract CaraTiempo-v0.2.1.apk. Artifacts are debug-signed. GitHub-hosted debug signing keys can change across builds; until a stable signing key is configured, uninstall/reinstall may be necessary, clearing settings.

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
- Existing room supports two people at a time. Contact model is separate from connection engine. Registered contacts now use isolated rooms; this legacy room remains separate.

## Validation and known limitations
Backend invite, signaling, lease, media, PCM and output unit tests passed. Android compilation, lint, microphone route, live cross-platform call, background operation and camera performance have not yet been verified. Browser smoke test unavailable because the installed Chromium launcher has no browser binary. Native PCM is deliberately excluded pending stability work. No TURN is enabled by default; restrictive networks can fail P2P. No 60 FPS or temperature guarantee.

## Permanent signing and in-app updates (v0.2.2+)

Set up the private signing key once using [the Windows instructions](scripts/README-SIGNING.md). The main-branch workflow builds and tests the app, signs with the repository's protected Actions secret, and publishes the verified APK to GitHub Releases. It refuses to publish if the previous release has a different signing certificate. Without the secret, CI tests the unsigned app but does not distribute an APK. Increment both versionName and versionCode for each release. Settings > App updates checks public releases, verifies the APK hash, app ID, signing certificate and version, and opens Android's installer. Development debug APKs are not compatible with production signing.
