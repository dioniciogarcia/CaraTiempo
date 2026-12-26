# CaraTiempo backend + browser v0.10.0

0.10.0: Calls survive network changes, and a private call can become a group.
- **Signaling, additive:** clients that join with `v:2` keep their media connection when a socket drops. They come back with `pair` and get `resumed`; the other side gets `away` instead of `left`. `restart` with `ice:true` lets exactly one side make an ICE-restart offer. Older clients get the same messages as before.
- **Private call to group:** `promote {ids,video}` in a private call moves both people and the invited contacts to a group call with the same id. Needs `groups:true` from both sides, so watches, TVs and older apps stay one-to-one and get `promoteError`.
- **Group signaling:** `resume`, `renew`, `restart` and `away` between people, and `roster` for invitations that were declined, missed or expired.
- **Website:** `recovery.js` holds the repair rules (the apps have the same rules in RecoveryPolicy.kt), `group-call.js` the group screen, `people-picker.js` the list of contacts and `preview-spot.js` the place of your own picture.
- No new tables to set up, secrets, polling or paid services. Media stays peer-to-peer.

0.8.0: New main screen with a tile per contact, and contact photos.
- **Table, additive:** `photos` (owner, subject, version, JPEG). Your own photo is seen by accepted contacts; a photo you choose for a contact is seen only by you and wins over theirs. Removing a contact deletes the photos chosen for each other.
- **Endpoints:** `GET /api/photo?id=`, `POST /api/photo?id=` (JPEG body, 400 KB maximum, no `id` for your own) and `POST /api/photo/remove {id}`. `GET /api/me` also returns `photo`; `GET /api/friends` also returns `photo`, `photoMine` and `last` (the latest one-to-one call); `GET /api/history` accepts `peer=`.
- Photos are reduced on the device before sending, which also removes the location saved inside them.
- Website: `home.js` draws the tiles, New call and the page of one person; `photos.js` handles pictures. Older Android, Wear and TV versions keep working.

0.7.0: Four-person authenticated group voice/video calls on Android and browser. Media stays on direct WebRTC mesh connections; group video uses a 720p30 ceiling and Opus. A group can invite more contacts up to four total; individual leaving does not end everyone else. Group recents use the same history database. Full names appear on calls and are searchable. Older Wear/TV clients are not enrolled in group calls.

0.6.1: Account display names and password changes, plus one-time recovery codes. Sign in before creating a code; save it privately. Password changes revoke other device sessions and invalidate the previous code. Password resets require the saved code and revoke all sessions. Existing accounts without a recovery code cannot be recovered this way. No email service is required.

0.6.0: Recents (synced call history) and a complete call lifecycle.
- **Tables, all additive:** `history` (one row per person per call, so each person deletes only their own), `call_state` (which device accepted, when media connected, when it was interrupted) and `history_rev` (a counter that tells open apps something changed). Existing tables are not altered. Earlier missed calls are copied into `history` once.
- **Endpoints:** `GET /api/history?limit=&before=&filter=missed`, `POST /api/history/delete {id}` or `{ids}`, `POST /api/history/clear`, `POST /api/calls/accept {id}`. `GET /api/calls` also returns `history` and `missed`; `GET /api/calls/status` also returns `state`, `outcome`, `left`, `mine`, `incoming`, `video` and `username`. `POST /api/calls/create` answers 409 with `code:"busy"` when the other person is really in another call (the call room is asked, so a crashed call never blocks anyone).
- **Results:** completed, missed, declined, cancelled, busy, failed. The duration runs from the first `media` message in the call room until someone leaves or drops out; ringing is not counted and reconnecting never restarts it.
- **Ringing** lasts 90 seconds (`RING_LIFE`); then the call ends for both sides. Only one device can accept. An accepted call that nobody joins within 60 seconds ends.
- Older Android, Wear and TV versions keep working: joining the room still counts as accepting, and their calls appear in Recents.
- FCM `cancel` messages are now high priority so a sleeping phone stops ringing at once. Redirect handling and error reporting in `fcm.js` are unchanged.
- Website: `recents.js` holds the list for phones and the PC sidebar.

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
node tests/fcm.mjs
node tests/calls.mjs
node tests/recents.mjs
```
SQLite mock tests use Node's SQLite and fake WebSockets; they are not a live Workers deployment test. Browser and native device tests are still needed.
