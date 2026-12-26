# CaraTiempo 0.4.0 / website 0.7.0
- Four participants maximum for group voice and video calls. Group-call invitations, individual leave, missed call badges and shared Recents.
- Peer-to-peer WebRTC mesh, shared capture, Opus, group video targets up to 720p at 30fps. Individual calls still use the existing native engine and settings.
- Android group calls use a dedicated foreground-only WebView surface with account/device-bound authorization; test Samsung speaker/headset routing, iPhone Safari and group thermal behavior before relying on it. Wear OS and TV group calling are not enabled.
- Full name at registration, editable display names in account settings, name/username search, synchronized contact identities and caller labels.
- Deploy website first, then install APK with existing signing key. No database reset or secret changes needed.
