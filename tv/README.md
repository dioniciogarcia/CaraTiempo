# CaraTiempo for Android TV — preview 0.2.0

An independent, native Android TV voice client using the existing CaraTiempo account
and WebRTC signaling API. No website, Android phone, watch or server changes are required.
Android TV 11 (API 30) or later; ARM32/ARM64/x86_64 APK. Separate package
`com.caratiempo.tv` and separate prerelease; signed with the existing CaraTiempo key.

- Same look as the website on a PC: call history at the side (All / Missed), a wall of large
  contact tiles with photos, a full-size page per person and settings with a microphone test.
- Sign in with an existing account; accepted contacts are loaded from the same backend.
- Every screen works with the arrow keys, OK and Back. A white outline shows the selection.
- Call contacts using audio only. Answer voice calls while the app is open (checks every
  five seconds) and continue a voice call from another device. No background incoming-call
  alerts or video yet.
- Direct WebRTC media where ICE succeeds, with existing backend relay configuration if available.
- High-quality Opus (96 kbps target), voice echo/noise processing, mute, end and RTT.
- D-pad controls with visible focus; Android TV keyboard for sign-in.
- On Android 12+, show communication devices Android exposes; Android TV 11 uses legacy
  SCO only when advertised. A route request is not proof that a microphone is working.
  Bluetooth media playback (A2DP) does not guarantee call microphone support (HFP/SCO).
  Remote-control microphones may not be accessible for continuous calls. Connect a supported
  USB microphone/headset if needed. The TV firmware controls actual audio routing.

## Test on physical TV
Install the signed TV APK by sideloading, or through ADB (`adb install -r <apk>`).
Open CaraTiempo from the TV launcher. Sign into the existing account, allow microphone access,
and call a contact. Test both directions with the TV speakers and external mic, then paired
headphones. Check that the contact hears you and you hear them. Test D-pad, mute and hangup.
Test separately on TCL 55S446 and Google TV Streamer. Physical device compatibility has
not yet been verified.
