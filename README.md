# 12Cord

12Cord is the follow-up to 5Cord: a native Discord client rebuilt for
**Android 12 and later**, with a new interface in **Material 3 Expressive**
(Kotlin + Jetpack Compose) on top of 5Cord's Java networking core. It has the same Discord connection, login and features as 5Cord
4.0, without the workarounds Android 5 needed.

> ⚠️ Third-party clients are against Discord's Terms of Service. Your token
> grants full access to your account. Use at your own risk.

**Download:** `12Cord.apk` from the
[download page](https://rigatoni534.github.io/5Cord/12cord/). 12Cord updates
itself from there. It installs next to 5Cord (package `com.twelvecord`), and
5Cord X can move your saved accounts over (**Get 12Cord → Move accounts**).

**What's different from 5Cord**
- A complete redesign in Material 3 Expressive with Jetpack Compose: bottom
  navigation (Servers, Messages, Inbox, You), large flexible top bars, grouped
  lists, shape morphing, spring motion. Main, chat, login, QR login, account
  import and settings are Compose; the remaining screens use Material 3 Views.
- Material You colors from the wallpaper or a seed color with a choice of
  styles, light/dark/system, pure black (AMOLED) and contrast levels.
- Adaptive app icon with a monochrome layer for themed icons.
- minSdk 31 / targetSdk 37 (edge to edge, predictive back): foreground-service types, the notification
  permission, immutable PendingIntents, exact-alarm fallback, the system
  photo picker, MediaStore saving without storage permission, the default
  network callback and call-style notifications.
- Android's own TLS and certificate store (no bundled Conscrypt or roots).
  Certificate verification is never disabled.
- No screenshot tools, no in-app media picker and no switchable icons.
- Rate limits are respected exactly as in 5Cord: the client reads Discord's
  rate-limit headers and waits out 429 `retry_after`. No automation and no
  self-bot features.

The rest of this file describes the features 12Cord shares with 5Cord.

## What it does

**Logging in and accounts**
- Log in with your email or phone and password. Two-factor works with an
  authenticator app, SMS or a backup code. The password goes only to Discord
  and is never saved; 5Cord keeps the token Discord returns in private
  SharedPreferences. If Discord asks for a captcha (5Cord has no WebView to
  show one), or your account only allows security keys, use the **Token** tab
  and paste a user token instead.
- Several accounts: add more and switch between them from the status menu
  (profile icon) or Settings. **Log out** forgets that account's token and
  saved data, then switches to your next account if you have one.

**Servers, DMs and chat**
- Gateway v9 with zlib-stream compression: identify, heartbeat, zombie
  detection, resume, and reconnect with backoff. Minimal intents are optional.
- Server list with profile pictures, and text channels, forums and joined
  threads grouped by category. Channels you can't view are hidden (permission
  overwrites are computed locally).
- DMs and group DMs sorted by recent activity, with profile pictures, online
  dots and what people are playing. Group DMs without an icon get a collage of
  their members' pictures.
- Message history with infinite scroll, jump to a reply's original message,
  and "jump to present".
- Send messages, reply, edit and delete. Typing indicator. Autocomplete for
  @mentions, #channels, :emoji: and roles.
- Markdown, embeds (GIF links play as GIFs), reactions, built-in and custom
  emoji and stickers (with Nitro rules), and a searchable emoji picker.
- Pins (view, pin and unpin if you're allowed) and message search (this
  channel or the whole server).
- Threads and forums: browse posts and tags, open, join or leave threads,
  start a thread from a message, and create forum posts.
- Attach up to 10 files: photos (downscaled to 2048 px with EXIF rotation
  applied), camera shots or any file, within Discord's size limit. *Share to
  5Cord* from other apps.
- Member lists for servers (Discord's lazy member list) and group DMs. Tap
  anyone for their profile. You can edit your own profile.

**New in 3.0**
- Swipe a message left to reply, with an @ ON/OFF switch for pinging the author.
- Polls: see results, vote, and create your own. Invite links show a card
  with the server's name and online count, and a Join button.
- Forward messages, copy message links, mark as unread, and a NEW line that
  shows where you stopped reading, plus "jump to first unread".
- Group DMs: create one, add or remove people, rename it, leave it. Close DMs.
- Servers: create one, join with an invite link, invite people, change your
  nickname, leave. Mute servers and channels for 15 minutes up to "until I
  turn it back on". Mark a whole server as read. Collapse categories.
- Mentions inbox, a quick switcher to jump to any channel, DM or server, notes
  on users, spoiler pictures, and Developer mode (Copy ID).
- Animated stickers: Discord's built-in Lottie stickers, APNG and GIF
  stickers all play. GIFs and GIF links play and loop in chat.
- Online and member counts in the channel header.
- Settings are now grouped into categories: Account, Privacy & Safety,
  Appearance, Chat, Notifications, Data & Storage, Advanced and About. Privacy
  covers who can DM you and who can send friend requests.

**New in 3.3**
- Server folders from your Discord settings: closed folders show a mini grid of
  their servers, tap to open them.
- Voice channels in the channel list with who's in them (and whether they're
  muted or deafened). 5Cord can't join voice; tapping one opens its text chat.
- Bot buttons and select menus (including user, role and channel pickers), the
  newer Components V2 layouts (containers, sections, galleries), bot forms
  (modals), "Only you can see this" messages with Dismiss, and "used /command".
- Slash commands: type `/` to see the server's (and your own apps') commands,
  then fill in the options in a form.
- A GIFs tab in the emoji picker (Tenor, through Discord like the official app).
- Voice messages and audio files play in the chat with Discord's waveform.
  Voice messages are Ogg Opus, which Android 5's player can't open, so 5Cord
  decodes them itself with the phone's Opus decoder.
- Drafts: what you were typing in a channel is still there when you come back.
- Slowmode: the message box shows the channel's slowmode and counts down after
  you send.
- Messages from people you blocked fold into "N blocked messages · Show".
- More Markdown: `-#` subtext and bulleted or numbered lists.

**New in 3.9**
- Leave the call screen and stay in the call: a green bar on every screen shows
  who you're with and for how long. Tap it to go back.
- **Video calls** (H.264 camera, end-to-end encrypted), **group DM calls**, and
  **watching screen shares** (Go Live).

**New in 3.8**
- **Voice calls in DMs**: call, ring, answer or decline (full screen, even when
  locked), mute, deafen, speaker, ear proximity. End-to-end encrypted with DAVE
  (Discord's libdave), Opus 48 kHz. Native code and tests in `voice/`.

**New in 3.7** (the Media section of the roadmap is complete)
- Optional **codec pack** (2.3 MB download from the 5Cord page): plays HEVC, AV1,
  VP9, MKV and more that Android 5 can't. Source and build script in `codecs/`.
- Spoilers on videos, sound and files; alt text (see and add); clips.

**New in 3.6** (the Messages section of the roadmap is complete)
- Super reactions: glowing chips in Discord's colors; add, remove and see who.
- Message requests and Spam: accept, ignore or ignore all; requests don't notify.
- Remind me: saved on Discord, with a notification on time from the phone.
- Edit history (tap "(edited)"), and Translate (Google Translate app or website).

**New in 3.5**
- Videos: picks a playable sound track, explains formats the phone can't show,
  "Video details"; video frames appear in screenshots.
- 5Cord's own photo & video picker (albums, up to 10).
- 5Cord's own ⋮ menu; the S4's Menu key opens it, and twice opens **Search
  everything** (DMs, groups, servers, channels, messages with filters).
- Typing bar with overlapping profile pictures and "+N"; Nitro custom typing
  phrases.
- Profiles: badges (and 5Cord's own), connections, Nitro theme gradients,
  add/remove friend and block. DM top bar: name without "@", tap for profile.
- Voice channels open a sheet: Join Voice (locked) or Open Chat.

**New in 3.4**
- Send voice messages from the + menu (**Voice message**). 5Cord encodes Discord's Ogg Opus format itself (Concentus, a
  pure-Java Opus encoder), since Android 5 has no Opus encoder.
- Videos play in the chat (first frame, then a player with sound and controls).
- Pictures and videos open as a popup over the chat: pinch to zoom, swipe to
  close, save, share, open the original. Menus and dialogs are rounded and
  animated.
- DMs show the person's picture and status in the top bar; group DMs show the
  group picture.
- The floating screenshot button stays above menus and popups and captures
  them too. 5Cord asks first when a password, token, login email or 2FA code
  is on screen. (Android 6+ needs "Display over other apps" for this.)
- GIF search uses KLIPY, like Discord since Tenor shut down.
- Real icons instead of symbols for replies, commands, warnings and dots.
- The typing indicator pushes messages up instead of covering them.
- **What's new** and **Roadmap** in *Settings → About* (from
  [CHANGELOG.md](CHANGELOG.md) and [ROADMAP.md](ROADMAP.md), bundled at
  build time). The roadmap works out how much of Discord 5Cord covers.

**Only in 5Cord**
- Screenshots: pick messages and get a clean picture of just those (with an
  option to hide names and profile pictures), or capture the raw screen. Save
  it, share it, or send it in the chat.
- A floating screenshot button on every screen: drag it to any edge or
  corner, tap it to take a screenshot, long-press it to hide it. Turn it on
  or off in *Settings → Appearance*.
- Bookmarks: save messages on your phone and come back to them.
- Keyword alerts: get notified when a message contains words you choose.
- Quiet hours: notifications arrive silently between the times you pick.
- Data saver: on mobile data, pictures load only when you tap them and GIFs
  don't play.
- Hide that you're typing.

**Friends and status**
- Friends: Online, All, Pending and Blocked tabs. Accept, ignore or cancel
  requests, remove or block, add someone by username, and message them.
- Set yourself Online, Idle, Do Not Disturb or Invisible, plus a custom
  status with an emoji and an expiry time. Do Not Disturb also silences 5Cord's
  notifications.

**Offline and look & feel**
- Offline cache: your servers, channels, DMs and the latest messages of
  recently opened channels are saved, gzipped, in the app's private cache. 5Cord
  opens instantly and still shows them without a connection.
- Material Design (Android 5 style) with Google's Material Icons, text size,
  and a compact chat layout.
- Themes (*Settings → Appearance*): Discord Dark, Discord Light, AMOLED Black,
  TouchWiz Light and TouchWiz Dark (Galaxy-era colors with a glossy app bar),
  Material Light and Material Dark (stock Android 5), and Custom: pick a dark,
  light or black base plus your own accent, app bar and background colors
  (swatches, hex or hue/saturation/brightness sliders).
- App icon styles: Classic, TouchWiz (glossy), Material, Dark and Light.

**Under the hood**
- Unread markers and mention badges synced with Discord's read state. Acks
  are sent only for channels you actually open.
- Optional foreground service that keeps the gateway alive for DM and mention
  notifications.
- In-app auto-updater from this repo's GitHub Releases. It checks the SHA-256,
  package name, version and signing key before installing.
- REST rate limits: per-route buckets from the `X-RateLimit-*` headers, the
  global limit, and `429 retry_after`. Every request comes from something you
  tap. The only exceptions are read acks and member lookups for what's on
  screen. No self-bot features.

Calls are DMs and group DMs only (no server voice channels yet), and you can watch
screen shares but not share your own.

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
- Dependencies: OkHttp 3.12.13 (the last line that supports API 21),
  conscrypt-android and Concentus (pure-Java Opus encoder, BSD). No AndroidX,
  no Kotlin. Voice calls add `libfivevoice.so` (libdave, mlspp, BoringSSL, Opus;
  see `voice/README.md` for licenses and how to rebuild it).

On-device UI test (emulator or phone on adb): `./gradlew connectedDebugAndroidTest`.
`ScreensTest` fills the store with fake data, serves mock REST responses
from a loopback server, drives every screen, and saves screenshots to the
app's `files/shots/`. It uses the platform JUnit3 runner, so there's no
AndroidX test dependency.

Install: enable *Settings → Security → Unknown sources*, then open the APK, or
`adb install -r app-release.apk`.

## Releasing an update

The in-app updater reads `update.json` on the download page (Pages branch),
so publishing there is enough; no GitHub release is needed:

1. Bump `version.properties` and add a `## <version>` section at the top of
   `CHANGELOG.md` (the app shows it as "What's new"). Tick off `ROADMAP.md`.
2. `./gradlew assembleRelease`, then on the `Pages` branch replace
   `5Cord.apk`, its `.sha256`, and write
   `python3 tools/make_update_json.py <apk> > update.json`.

GitHub Releases still work as a fallback:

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
  App.java            app wiring, lifecycle, accounts, logout
  Store.java          in-memory state (main thread only)
  OfflineCache.java   saved READY + latest messages per channel (gzip, per account)
  Bookmarks.java      local bookmarks (per account)
  net/  Tls, CompositeTrustManager, Http, Api (rate limits), Gateway
  model/ User, Guild, Channel, Role, Overwrite, Message, Attachment, Poll, Sticker
  ui/   Login (password/2FA/token), Main, Chat, Threads, Search, Members,
        Friends, StatusSheet, ProfileSheet, EmojiPicker, BottomSheet, Settings,
        Actions (server/channel/DM actions), Switcher, Mentions, Bookmarks,
        Polls, InviteCard, Screenshot, SwipeListView, Components (bot buttons, menus,
        modals, V2 layouts), SlashCommands, AudioPlayer (voice messages, Ogg Opus),
        VoiceRecorder (mic → Opus → Ogg), ImageActivity/MediaActivity + ViewerChrome
        (popup viewers), Windows (every window on screen, for screenshots), DocsActivity,
        MenuKeys (own ⋮ menu, Menu key), SearchAllActivity, MediaPickerActivity,
        VoiceSheet, AvatarStack, ClientBadges
  service/ GatewayService (foreground keep-alive), Notifier
  update/ Updater (GitHub Releases), ApkProvider
  util/ Docs (changelog/roadmap), Dot, Markdown, ImageLoader, ImagePrep, Perms, Snowflake, TimeFmt, Icons, Look, Net,
        Palette (themes), ThemeInflater (recolors layouts), ThemeChrome (bars, window)
  util/anim/ Lottie, APNG and GIF players (one shared render thread), VideoLoop (GIF links)
tools/make_icons.py   fetches Google Material Icons into res/drawable/mi_*.xml
tools/make_update_json.py  writes the download page's update.json (read by the in-app updater)
tools/make_launcher_icons.py  renders the alternate app icons into res/mipmap-*/
```
