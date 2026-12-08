# 5Cord

A small, native (Java + XML Views) Discord client for old phones, built for a
**Samsung Galaxy S4 on Android 5.0.1 (API 21)**, which the official app no
longer supports.

> ⚠️ Third-party clients are against Discord's Terms of Service. Your token
> grants full access to your account. Use at your own risk.

**Download:** grab `5Cord.apk` from the
[latest release](https://github.com/rigatoni534/5Cord/releases/latest)
or from the [download page](https://rigatoni534.github.io/5Cord/).

## What it does

- Log in by pasting your user token. It's stored in private SharedPreferences.
  **Settings → Log out** wipes the token and all cached data.
- Gateway v9 with zlib-stream compression: identify, heartbeat, zombie
  detection, resume, reconnect with backoff, minimal intents
  (GUILDS, GUILD_MESSAGES, DIRECT_MESSAGES, MESSAGE_CONTENT).
- Server list → text channels grouped by category. Channels you can't view are
  hidden (permission overwrites are computed locally).
- DMs and group DMs, sorted by most recent activity.
- Message history with infinite scroll: REST `before` pagination, 50 per page.
- Send messages, reply, and edit or delete your own (long-press a message).
- Nicknames and role colours, timestamps, and markdown: **bold**, *italic*,
  __underline__, ~~strike~~, `code`, code blocks, quotes, headers, links,
  spoilers, mentions, custom emoji names, and `<t:…>` timestamps.
- Image attachments as small thumbnails, resized server-side by Discord's media
  proxy and loaded lazily. Tap one for a full-screen pinch-zoom viewer. The
  image memory cache is capped at 1/8 of the heap (at most 16 MB), with a
  16 MB disk cache.
- Profile pictures in DMs and group DMs (DM list and chat), with a toggle in
  Settings ("Show profile pictures in DMs"). Server channels stay text-only.
- Image upload: tap the photo button next to the input and pick an image.
  Big photos are scaled down to 2048 px and EXIF rotation is applied, then the
  image is re-encoded as JPEG at quality 85. GIFs and small images are sent
  unchanged. The 10 MB limit is checked before sending. You can add text and
  reply while attaching.
- Unread markers and mention badges per channel, server and DM, synced with
  Discord's read state (acks are sent only for channels you actually open).
- Optional foreground service that keeps the gateway alive and notifies you of
  DMs and mentions. Turn it off in Settings to save battery.
- In-app auto-updater from this repo's GitHub Releases. It checks the SHA-256,
  package name, version and signing key before installing.
- REST rate limits: per-route buckets from the `X-RateLimit-*` headers, the
  global limit, and `429 retry_after`. Nothing runs automatically except
  read acks for what's on screen.

No voice or video.

## TLS on Android 5

Android 5's root store is missing many current roots (ISRG Root X1/X2, GTS
R1–R4, Sectigo R46/E46, DigiCert G2, …). 5Cord:

1. bundles **Conscrypt 2.5.3** (BoringSSL, TLS 1.3) and uses it for every
   connection, with TLS 1.2+ only;
2. ships Mozilla's CA list (`app/src/main/res/raw/cacerts.bin`, generated from
   https://curl.se/ca/cacert.pem by `tools/update_cacerts.py`);
3. uses a `CompositeTrustManager`: a chain is accepted if the **system store
   or** the bundled store validates it. Each store does full PKIX validation,
   and OkHttp still checks the hostname. Verification is never disabled.

To refresh the roots: `curl -o cacert.pem https://curl.se/ca/cacert.pem && python3 tools/update_cacerts.py cacert.pem`.

## Building

Requirements: JDK 17 or 21, Android SDK with `platforms;android-28` and
`build-tools;34.0.0`.

```sh
echo "sdk.dir=/path/to/android-sdk" > local.properties
./gradlew testReleaseUnitTest assembleRelease
# -> app/build/outputs/apk/release/app-release.apk
```

- minSdk 21, targetSdk 28, compileSdk 28. Lint treats `NewApi` as an error.
- Signed with the sideload key in `keystore/` (v1 + v2 signatures; v1 is what
  Android 5 checks). The key is committed so every build, local or CI, can
  update an installed copy. Anyone with this repo can sign APKs with it, so
  only install updates from this repo's releases. To lock this down, move the
  keystore into GitHub Actions secrets.
- Only `armeabi-v7a` native code is included (the S4 is 32-bit ARM, and it also
  runs on arm64 phones). Add ABIs with `-Pabis=armeabi-v7a,x86`.
- Dependencies: OkHttp 3.12.13 (the last line that supports API 21) and
  conscrypt-android. No AndroidX, no Kotlin.

On-device UI test (emulator or phone on adb): `./gradlew connectedDebugAndroidTest`.
`ScreensTest` fills the store with fake data, serves mock REST responses
from a loopback server, drives every screen, and saves screenshots to the
app's `files/shots/`. It uses the platform JUnit3 runner, so there's no
AndroidX test dependency.

Install: enable *Settings → Security → Unknown sources*, then open the APK, or
`adb install -r app-release.apk`.

## Releasing an update

1. Bump `VERSION_CODE` and `VERSION_NAME` in `version.properties`, then
   commit and push to `main`.
2. Create the release, either way works:
   - on GitHub: **Releases → Draft a new release**, type a new tag
     `v<VERSION_NAME>` (for example `v1.0.1`), and click **Publish**; or
   - from a computer: `git tag v1.0.1 && git push origin v1.0.1`.
3. The *Build & release APK* workflow runs the tests, builds the signed APK,
   and attaches `5Cord.apk` to the release. Installed copies offer the
   update at their next check (every 6 hours, or *Settings → Check for
   updates now*).

## Layout

```
app/src/main/java/com/fivecord/
  App.java            app wiring, lifecycle, logout
  Store.java          in-memory state (main thread only)
  net/  Tls, CompositeTrustManager, Http, Api (rate limits), Gateway
  model/ User, Guild, Channel, Role, Overwrite, Message, Attachment
  ui/   Login, Main (servers/channels/DMs), Chat, Image viewer, Settings
  service/ GatewayService (foreground keep-alive), Notifier
  update/ Updater (GitHub Releases), ApkProvider
  util/ Markdown, ImageLoader, Perms, Snowflake, TimeFmt, LinkTouch
```
