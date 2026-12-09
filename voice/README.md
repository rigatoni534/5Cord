# libfivevoice

The native half of 5Cord's voice calls, bundled in the APK as
`app/src/main/jniLibs/armeabi-v7a/libfivevoice.so` (about 1.8 MB, 1 MB compressed).

| Piece | What it does | License |
|---|---|---|
| `fivevoice.cpp` | JNI glue: UDP, IP discovery, RTP, transport encryption, jitter buffer, mixing | 5Cord |
| [libdave](https://github.com/discord/libdave) | DAVE, Discord's end-to-end encryption for calls (required since March 2026) | MIT |
| [mlspp](https://github.com/cisco/mlspp) | MLS (RFC 9420), used by libdave | BSD 2-Clause |
| [BoringSSL](https://boringssl.googlesource.com/boringssl) | AES-GCM / XChaCha20-Poly1305 transport encryption and MLS crypto | Apache 2.0 / ISC / OpenSSL |
| [Opus](https://opus-codec.org) 1.5.2 | voice codec | BSD 3-Clause |
| [nlohmann/json](https://github.com/nlohmann/json) | used inside libdave | MIT |

License texts are in `licenses/`.

The Java side (`app/src/main/java/com/fivecord/voice/`) runs the voice gateway
websocket (v8), the DAVE state machine (`Dave.java`, following libdave's reference
session manager), the mic and speaker (`AudioIO.java`) and DM calls (`Calls.java`).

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
ever sees DAVE frames), a downgrade to unencrypted, and a user leaving.

`ScreensTest#testVoice` runs a whole DM call on an Android 5 ARM emulator against a
mock voice gateway and media server.
