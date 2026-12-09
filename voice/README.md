# libfivevoice

The native half of 5Cord's voice calls, bundled in the APK as
`app/src/main/jniLibs/armeabi-v7a/libfivevoice.so` (about 1.9 MB).

| Piece | What it does | License |
|---|---|---|
| `fivevoice.cpp` | JNI glue: UDP, IP discovery, RTP/RTCP (NACK, RTX, PLI), transport encryption, jitter buffer, mixing, H.264 packetizing (FU-A/STAP-A) and frame assembly | 5Cord |
| [libdave](https://github.com/discord/libdave) | DAVE, Discord's end-to-end encryption for calls (required since March 2026) | MIT |
| [mlspp](https://github.com/cisco/mlspp) | MLS (RFC 9420), used by libdave | BSD 2-Clause |
| [BoringSSL](https://boringssl.googlesource.com/boringssl) | AES-GCM / XChaCha20-Poly1305 transport encryption and MLS crypto | Apache 2.0 / ISC / OpenSSL |
| [Opus](https://opus-codec.org) 1.5.2 | voice codec | BSD 3-Clause |
| [RNNoise](https://github.com/xiph/rnnoise) 0.1.1 | noise suppression on the microphone (Settings → Voice & Video) | BSD 3-Clause |
| [nlohmann/json](https://github.com/nlohmann/json) | used inside libdave | MIT |

License texts are in `licenses/`.

The Java side (`app/src/main/java/com/fivecord/voice/`) runs the voice gateway
websocket (v8), the DAVE state machine (`Dave.java`, following libdave's reference
session manager), the mic and speaker (`AudioIO.java`), the camera and H.264 encoder (`VideoSender.java`),
video decoding (`VideoReceiver.java`) and calls, including watching Go Live streams (`Calls.java`).

## Build

```
voice/build.sh <work dir>     # needs the Android NDK r27, cmake, ninja, git
```

Sources are pinned (git commits and sha256s in the script). The result is copied
into `app/src/main/jniLibs/armeabi-v7a/`.

## Test

```
voice/hosttest/run.sh <same work dir>
```

Builds the same glue for the desktop and runs `DaveHostTest`: two real `Dave`
clients and media engines against a fake voice server (libdave's test external
sender + a loopback UDP relay). It checks key packages → proposals →
commit/welcome → transition, audio both ways end-to-end encrypted (the relay only
ever sees DAVE frames), a downgrade to unencrypted, and a user leaving. For video:
encrypted H.264 frames arrive byte-identical, keyframes split into FU-A packets,
the rotation extension, loss → PLI → keyframe recovery, and WebRTC-style
STAP-A + out-of-order FU-A input.

`ScreensTest#testVoice` runs a whole DM call on an Android 5 ARM emulator against a
mock voice gateway and media server; `testVideoCall` adds a camera (test pattern),
the call bar, and watching a screen share; `testGroupCall` a group DM call.
