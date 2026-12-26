# 0.8.0
- Add people during a private call. It becomes a group of up to four without hanging up.
- Calls repair themselves when you change between Wi-Fi and mobile data or lose signal for a moment.
- Move your own picture anywhere on the screen. It stays there for the next call.
- Headphones take over when you connect them, and the sound goes back when you disconnect them.
- Adaptive thermal management lowers video quality step by step when the phone gets warm. You can change it in Settings.
- Update the website first. The other person also needs the new version before you can add people.

# Website 0.10.0 / Wear 0.4.0 / TV 0.3.0
- Website: the same recovery, adding people and movable picture, also in Safari on iPhone.
- Watch and TV: calls repair themselves, the watch moves between its Wi-Fi and the phone during a call, and headsets are followed. Both stay limited to one-to-one voice calls.
- Not verified on physical devices yet: recovery on real networks, Bluetooth and Telecom sound routing, heat behaviour, iPhone Safari.

# CaraTiempo 0.6.0 / website 0.9.0 / Wear 0.2.3 / TV 0.1.2
- Native phone group media: shared local capture, up to three WebRTC peers, 720p/30 targets, Opus, camera and audio route controls, and foreground service for background calls. Invite contacts during an existing group call (four seats maximum).
- Active speaker highlighting based on local RTP stats, on Android and the website.
- Continue a signed-in account call from a different device. A short-lived reservation keeps the old device connected until the new socket joins; it then replaces that seat and renegotiates media. A brief interruption is possible. Wear and TV support only one-to-one voice continuation, not group/video.
- The destination uses the same call ID, and stale source-device hangups are ignored. Group membership and call history remain intact.
- Existing one-to-one calls use their existing engine. Promoting an already connected one-to-one call into a group is not enabled in this release; invite additional contacts from an active group call.
- Deploy the website before updating clients. Test physical phone, Safari, watch Wi-Fi, TV headset, background microphone/camera and transfer in both directions before relying on these features.
- No new secrets, database reset, subscription or media server required.

# CaraTiempo 0.5.0 / website 0.8.0
- New main screen: a large tile for each contact, with their photo and your last call. Whoever you talked to last comes first.
- Contact photos: add your own in Settings for your contacts to see, or choose one for a contact that only you see.
- New call button with search, group calls, call links and Add contact. Filter by missed calls or open the full call history.
- Update the website first, then install the app. No database reset or secret changes needed.

# CaraTiempo 0.4.0 / website 0.7.0
- Four participants maximum for group voice and video calls. Group-call invitations, individual leave, missed call badges and shared Recents.
- Peer-to-peer WebRTC mesh, shared capture, Opus, group video targets up to 720p at 30fps. Individual calls still use the existing native engine and settings.
- Android group calls use a dedicated foreground-only WebView surface with account/device-bound authorization; test Samsung speaker/headset routing, iPhone Safari and group thermal behavior before relying on it. Wear OS and TV group calling are not enabled.
- Full name at registration, editable display names in account settings, name/username search, synchronized contact identities and caller labels.
- Deploy website first, then install APK with existing signing key. No database reset or secret changes needed.
