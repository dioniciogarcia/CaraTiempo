# CaraTiempo backend + browser v0.5.6

0.5.6: Fixes Cloudflare fetch compatibility for Google OAuth and FCM; rejects redirects without forwarding credentials.

0.5.5: Android test reports Firebase acceptance and safe error categories; browser push test remains unchanged.

0.5.4: optional Android FCM HTTP v1 alerts; browser Web Push is unchanged. See FCM-SETUP.md.

0.5.3: iPhone/iPad browser video uses a 1080p/30 FPS/8 Mbps ceiling, preserving lower selected quality. On sustained encoder/congestion pressure, it can drop to 720p/30 FPS/4 Mbps. The Android 0.3.4 peer recognizes the browser compatibility hint. Opus remains mandatory during video, and RTP sync estimates require fresh audio/video counters and three consistent samples. No claim of measured physical A/V sync.

## v0.5.2

Account sign-out: the mobile Contacts header and Settings provide Sign out; desktop Settings retains Sign out. The local browser session and notification preference are removed immediately, and the old server session is revoked when reachable. If revocation fails, the browser tells the user. Existing accounts, passwords, contacts, Worker name and secrets are unchanged. No password recovery is enabled by this update.

## v0.5.1

Audio/video update: shared sending stream IDs and combined Opus/video playback. Video calls use Opus and adaptive WebRTC buffering; voice-only calls may negotiate PCM when both devices support it. Once either camera is enabled, Opus stays active until the room is left. The optional A/V estimate uses receiver playout timestamps where supported. Native Android currently uses Opus for all calls. Update both phone and website for the best interoperability.


## v0.5.0

New in v0.5.0: a PC layout for windows at least 1000 px wide and 501 px tall. `desk.css` + `desk.js` hold the sidebar, the chosen contact, the incoming-call card and the settings sections; `call-desk.css` holds the call toolbar and side panel (call page from 640 px wide). Smaller windows and phones keep the previous layout, so check both when editing. Strings ending in `PC` replace the phone text on a PC. The chosen speakers are remembered (`vr2.output`). Server, signaling and media code are unchanged.

## v0.4.0

New in v0.4.0:
- **One address.** Contacts (`/accounts`) stays loaded; calls, the private room and media settings open over it in a same-origin frame (`shell.js`). `/?call=`, `/?room=1` and `/#invite=` still work when opened directly. Inside the frame `app.js` joins by itself and starts the camera on video calls, as Android does.
- **Call notifications** with standard Web Push (`push.js`, `notify.js`, `sw.js`): no Firebase project, no secret to set. The signing key is created once in the Accounts database (`push_keys`); deleting it silences every device until it is turned on again. Only known browser push hosts are contacted. A call is announced at once and up to three more times, 10 seconds apart, using the Accounts object's alarm. Devices showing Contacts ring by themselves (`ringer.js`) and are skipped. iPhone needs iOS 16.4+ and the Home Screen icon.
- **Missed calls**: `GET /api/missed`, `POST /api/missed/clear`. New endpoints: `/api/push/key|subscribe|unsubscribe|test`. Existing endpoints and the Android, TV and Wear apps are unchanged.
- **Sessions**: the website keeps its session in localStorage, and any use renews it; 30 days without use signs the device out.

## v0.3.0

The website shares the Android app's look (colors, Plus Jakarta Sans, Material icons, dark and light themes), with full-screen incoming, voice and video calls, a movable own-camera picture, and audio/video/connection options moved to Settings. The Worker, API, signaling, WebRTC, PCM/Opus and codec code is unchanged. Files: `theme.js` (theme before first paint), `sheets.js` (panels), `style.css` (shared), `accounts.*` (Contacts), `index.html` + `call.css` + `call-ui.js` (calls; display only). `app.js` still owns the call and finds elements by id: keep the ids. Change the `?v=` numbers when editing CSS or JS. Font: SIL Open Font License 1.1. Icons: Material Icons, Apache License 2.0.

## v0.2.3

Contacts are now the default website entry point; existing account call and private invitation URLs remain compatible. Foreground call checks run every three seconds, directory refreshes every thirty seconds. Existing accounts, passwords and Cloudflare secrets are preserved.

This replaces the website v0.4.0 using the same private-voice-room Worker. Existing ROOM_PASSWORD and private invite links are retained. The new SQLite Durable Object (Accounts) is added with migration v2; do not remove existing migration v1 or change the Worker name. Deploy outside an active call.

## Windows
Extract the website ZIP, close active calls, then double-click UPDATE.cmd. The script runs npm install, wrangler deploy, and checks for ACCOUNT_PEPPER; it generates a random secret only if it is absent. If it cannot inspect secrets it stops rather than overwriting the secret. If setup fails, send the errors, do not rotate ACCOUNT_PEPPER. Keep all existing secrets (ROOM_PASSWORD, optional TURN).

Open https://private-voice-room.dioniciogarcia.workers.dev/ on Lucy's iPhone in Safari. The Contacts screen is the default. The private password room remains accessible from Contacts or at /?room=1. Old invitation and contact-call links still open the call screen. Register usernames with 3–24 letters, numbers or underscore and distinct passwords of 8–128 characters. Use exact username search, accept requests, start a call, have the other person open Contacts and join. The browser may require a tap to grant microphone permission. Video can be enabled in the call UI after connecting. Incoming calls refresh every 3 seconds while the lobby is visible. Tap Answer to join.

## Backend design and limits
The small directory is a SQLite Durable Object, not a separate paid D1 database. Account calls use randomly named independent Room Durable Objects. Only authenticated participants on their registered device may join. The existing shared password room is unchanged. No media is hosted or stored by the directory. Direct WebRTC is preferred; TURN is optional and not enabled by this update. Cloudflare free-tier limits still apply.

Passwords use salted PBKDF2-SHA256, 100,000 iterations (Workers WebCrypto limit), after HMAC with ACCOUNT_PEPPER. Do not rotate the pepper without a migration; it is required to verify passwords. Sessions are random 256-bit bearer credentials, stored only as hashes server-side, expire after 30 days, and are revocable. Android stores the credential using Keystore; the website keeps it in localStorage, which same-origin JavaScript can read. Account recovery is not implemented, signup is currently open with rate and capacity limits, and username search is exact-match. Device revocation prevents future authentication; it does not instantly terminate an already-negotiated P2P stream. This is a small private beta, not a hardened public service. Do not use a reused password.
Device registration is preparation for Handoff only. Call transfer is not implemented yet.

## Tests
Node 22+ (node:sqlite) for accounts tests:
```
node tests/home-route.mjs
node tests/accounts.mjs
node tests/signaling.mjs
node tests/room-leases.mjs
node tests/invites.mjs
node tests/media.mjs
node tests/pcm.mjs
node tests/output.mjs
node tests/account-call.mjs
node tests/push.mjs
```
SQLite mock tests use Node's SQLite and fake WebSockets; they are not a live Workers deployment test. Browser and native device tests are still needed.
