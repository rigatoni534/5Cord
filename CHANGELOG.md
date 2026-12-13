# What's new in 5Cord

<!-- The app shows this file (Settings → About → What's new, and once after each update).
     Newest version first. Each version starts with "## <version>". -->

## X
*December 13, 2026*
**5Cord X is the final 5Cord with new features.** It keeps working on Android 5 to 11, and it may still get fixes if Discord changes something that breaks it, but new features now go into **12Cord**, the new version for Android 12 and later.
- **12Cord.** On Android 12 or newer, 5Cord suggests 12Cord: a fresh version with Material You (colors from your wallpaper, light and dark following the system), a modern Material Design 3 look, and the way newer Android works (notification permission, the photo picker, background limits). **Download 12Cord** gets it from the download page with the same checks as 5Cord's own updates, and **Move accounts** hands your saved accounts to 12Cord so you don't log in again. It's also in **Settings → About & Updates → Get 12Cord**.
- Updates now compare build numbers, so a version called "X" still counts as newer.

## 4.0.0
*December 12, 2026*
Everything on the roadmap is done: 5Cord now does what Discord's own apps do, apart from the few things marked "not planned".
- **Join voice channels.** Tap a voice channel → **Join Voice** to talk in a server, with the same call screen as DM calls (mute, deafen, speaker, noise suppression, cameras and screen shares). If you can't speak in a channel, you join muted.
- **Stage channels.** Join a stage to listen. **Raise hand** asks to speak and **Move to audience** steps down; moderators get **Speak** and can bring listeners up from the **listening** list. The stage's topic shows under its name.
- **Soundboard.** In a call, **Soundboard** plays your server's sounds and Discord's default ones for everyone, and you hear the sounds other people play.
- **Reply from the notification.** Message notifications have **Reply** and **Mark as read**. On Android 7 and later you type in the notification; on Android 5 and 6 a small reply box opens on top of whatever you're doing.
- **Friend nicknames.** Give a friend a nickname only you see (their profile → **More** → **Friend nickname**, or long-press them in Friends). It shows in your DMs and friends list.
- **Mutual friends and servers** on profiles: tap them to see who and which, and jump to the server or friend.
- **Avatar decorations and profile effects** show on profiles (as still pictures, to keep things light).
- **Server profiles.** Edit profile from inside a server to set a picture, pronouns and About me that only that server sees, as well as your nickname. (Discord asks for Nitro for some of these.)
- **Bot commands, all of them.** Options suggest values from the bot as you type. **Apps** on a message or on someone's profile runs that bot's message or user commands. Commands that want a file get a **Choose file** button.
- **QR code login.** On the login screen, **Log in with QR code** shows a code to scan with Discord on a phone where you're already logged in. No password typed on the S4.
- **Account settings.** **Settings → Account → Email, password & two-factor**: change your email or password; turn the authenticator app on or off (with a QR code and the key to type in) and view your backup codes; manage **Connections** (show or hide them, remove them), **Authorized apps** and **Devices** (log out any of them, or all); and **Data & privacy** (Discord's data-use settings, and request a copy of your data). You can also disable or delete your account there. When Discord asks to check it's you, 5Cord asks for your authenticator code, a backup code or your password.
- Fixed: Discord's "check it's you" answer could log 5Cord out.
- Fixed: on stages, the buttons and the status line under the title could be cut off on small screens.
- Fixed: "1 minutes ago" and the like now read "1 minute ago".

## 3.11.0
*December 10, 2026*
- **Notification settings for each server.** Long-press a server and pick **Notification settings**: all messages, only @mentions or nothing; suppress @everyone/@here and role mentions; turn off push for that server; hide muted channels. Each channel or category can have its own level too: long-press a channel → **Notification settings**, or use **Add a channel or category** on that page. These are the same settings as on Discord, so changes show up on your other devices.
- **Server info and boosts.** **Server info** shows the server's banner, description, member counts, features and its boost level, with a bar to the next level and the perks it unlocks.
- **Events.** See what's scheduled (live events first), where and when, and how many people are interested. Tap **Mark interested** to RSVP, or **Join** on a live voice event.
- **Channels & Roles and the channel browser.** Answer a server's onboarding questions to get its roles and channels, and change your answers any time. **Browse channels** lets you show every channel or only the ones you follow, and tick channels to follow them.
- **Discover.** **Add a server → Explore Discover** lists featured communities, with search. Tap one to join it (if Discord asks for a captcha, use an invite link instead).
- **Server settings for admins.** If you have the permissions, **Server settings** lets you rename the server and change its description, default notifications, system channel, verification level and media filter; create, edit and delete channels (name, topic, slowmode, age restriction); create roles and change their name, colour, permissions and whether they're shown apart; and lift bans.
- **Moderation from a profile.** Open someone's profile in a server → **More** to **Timeout** (60 seconds to a week, or remove it), **Kick** or **Ban** them, with an optional reason for the audit log. Bans can also delete their last day of messages. You only see these for people below your highest role.
- **Audit log.** See who did what and why (bans, kicks, timeouts, role and channel changes, deleted messages…), with a filter by action.
- **AutoMod notices.** AutoMod alerts in a server's log channel show as cards with the rule, keyword and what was caught. If AutoMod blocks a message you send, 5Cord says so in the chat and keeps your text in the box so you can fix it.

## 3.10.0
*December 9, 2026*
- **Smoother video when things move.** Fast motion makes bigger frames, and those reach the phone in bunches. 5Cord used to show each frame as soon as it was decoded, so the picture jerked. Now frames go on screen at the times the sender gave them, behind a small buffer that grows only when frames run late and shrinks again when they don't. The decoder no longer stalls waiting for room, either.
- **Noise suppression.** Turn it on in **Settings → Voice & Video**, or with the green equalizer button at the top of the call screen. It's on by default. 5Cord runs [RNNoise](https://github.com/xiph/rnnoise) on your microphone before anything is sent, which takes out fans, traffic, keyboard clicks and hum. It all happens on the phone. Discord's own Krisp is licensed only to Discord's apps, so RNNoise is the free equivalent.
- **Deafened icons.** In a call, anyone who's deafened (you included) gets a red crossed-out headset on their tile; people who are only muted still get the crossed-out mic. The call notification now has **Deafen / Undeafen** next to Mute and says when you're muted or deafened.
- **Call messages in DMs are cards now**, with the caller's picture. Each card shows a phone badge, how long the call lasted ("Alice started a call that lasted 25 minutes"), **Missed call** in red when you missed it, and the people who were in it. While a call is still going, the card is green and has a **Join** button.
- New **Settings → Voice & Video** page, with noise suppression and "Start calls on the speaker".
- In DMs, the name in the top bar sits a little further from the profile picture.

## 3.9.2
*December 9, 2026*
- **Smoother screen shares and cameras.** When a bit of video gets lost on the way, 5Cord now asks for just the missing pieces again (like Discord's own apps do) instead of throwing the picture away and waiting for a whole new one. That was what made streams stall and crawl.
- **No more smeared, blocky pictures.** If a frame does get lost for good, 5Cord now holds the last clean picture until the next full one arrives, instead of drawing the broken frames that follow.
- Pictures go on screen as soon as the phone has decoded them (they could wait up to a tenth of a second before).
- 5Cord understands the filler data Discord sometimes mixes into video. That data could corrupt pictures and set off needless requests for new ones.
- Your own camera also answers Discord's requests for lost pieces, so people watching you see fewer glitches.

## 3.9.1
*December 9, 2026*
- **No more Smurf camera.** Some phones' video encoders (the Galaxy S4's included) read the colours in the opposite order from what Android documents, so your camera came out blue for everyone else. 5Cord now checks your phone's encoder the first time you turn the camera on (a split-second test picture) and feeds it the colours the way it actually wants them.
- **Screen shares stuck on "Waiting for the picture…":** 5Cord joined the stream's end-to-end encryption under the wrong ID, so it could never unlock the picture. It also now says hello the way Discord's stream servers expect before they send anything, and keeps track of the streamer even when Discord announces them before the connection is fully up.
- If a screen share still takes a while, the message under it now says why ("Nothing has arrived yet", "Can't unlock it yet", or how many packets have arrived).
- Big screen-share keyframes arrive in a burst; 5Cord now gives them more room so they don't get dropped and requested over and over.

## 3.9.0
*December 9, 2026*
- **Leave the call screen and stay in the call.** Tap the arrow at the top left (or Back) to get back to your chats. A green bar across the top of every screen says who you're with and for how long, like **In call with Alice, Bob • 4:12**. Tap it to go back to the call. The bar follows your theme's green.
- **Video calls.** Tap the camera button to turn your camera on (front camera first; the flip button switches). It sends H.264 at up to 640×480, 20 fps, end-to-end encrypted like the sound. Other people's cameras show in their tiles. Tap a video to see it big, tap again to go back. Your camera pauses while the call screen is closed and comes back when you return.
- **Watch screen shares.** When someone shares their screen (Go Live), a **Watch** button appears in the call. Their screen opens big, with its sound mixed in; **Stop watching** leaves it without leaving the call.
- **Group DM calls.** The call button now works in group DMs. Everyone in the call gets a tile with their picture, a green ring while they talk, and a mic icon when they're muted. The bar says **In call in <group name>**.
- The call notification and the bar show "Waiting for others to join…" until someone else is there.

## 3.8.2
*December 9, 2026*
- **Updates no longer fail with "checksum mismatch"** right after a new version comes out. The download page keeps old copies for a few minutes, and 5Cord could get the previous APK with the new version's checksum. It now always asks for the exact new file, and tries once more by itself if the download doesn't match.

## 3.8.1
*December 9, 2026*
- **Speakerphone works.** The Speaker button on the call screen didn't switch anything (5Cord was missing Android's permission to change audio settings, so the phone quietly ignored it). Now it does, it lights up white when on, and it's also in the call notification so you can switch with the screen off.
- 5Cord remembers speaker or earpiece for your next call.
- Calls now properly switch the phone into call mode, which also helps echo cancellation.

## 3.8.0
*December 9, 2026*
- **Voice calls in DMs.** Tap the phone in the top bar of a DM to call. It rings them, and the screen shows the time once they pick up. Mute, deafen and speakerphone are on the call screen and in the notification, so the call keeps going with the screen off or while you use other apps. Hold the phone to your ear and the screen turns off.
- **Incoming calls** ring with your ringtone (or just vibrate, following the phone's ringer switch) and show a full-screen Accept / Decline, even on the lock screen.
- **End-to-end encrypted:** 5Cord speaks DAVE, the encryption Discord requires for calls, so the call screen says **End-to-end encrypted** with a lock. Calls use Opus at 48 kHz, with the phone's own echo cancellation.
- When someone's in a DM call you're not in, the phone icon turns green: tap it to join.
- One-on-one DMs only for now; group DM calls and server voice channels come next.

## 3.7.0
*December 9, 2026*
- **Codec pack:** videos your phone can't play by itself (HEVC/H.265, AV1, VP9, MKV and more) now offer a **Download codec pack** button (2.3 MB). Once it's installed those videos just play, with sound, seeking and screenshots. It's optional, lives in **Settings → Data & Storage → Video codecs** (remove it there, or turn on **Always use the codec pack**), and only installs if it matches this version of 5Cord exactly. Built from FFmpeg and dav1d; the source and build script are in the 5Cord repository.
- **Play with codec pack:** on any video, if Android's own player struggles, the new film button in the top bar switches over.
- **No more crash on some HEVC videos:** Android 5.0 crashes on HEVC files with large headers (common with x265 encodes). 5Cord now spots them and leaves them to the codec pack.
- **Spoilers on anything:** videos, voice messages and files marked as spoilers are covered until you tap them, not just pictures.
- **Alt text:** pictures with a description show **ALT** in the corner; tap it to read or copy the text. Before sending, tap an attached file → **Add description (alt text)**.
- **Clips:** clips show a **CLIP** badge with their title and who's in them.

## 3.6.0
*December 9, 2026*
- **Super reactions:** they show as their own glowing chips with a sparkle, in the colors Discord picks. Tap one to add or remove yours, long-press to see who sent them, or long-press a message → **Add super reaction**.
- **Message requests:** DMs from people you aren't friends with wait under **Message requests** at the top of your DMs, with a **Spam** tab for likely spam. Accept or ignore each one (or all at once), and open one to read it first. Requests don't notify you or count as unread.
- **Remind me:** long-press a message → **Remind me** → in 30 minutes, 1 hour, 3 hours, tomorrow or next week. It's saved on Discord, and the phone notifies you on time even when 5Cord is closed. **Reminders** in the ⋮ menu lists them; long-press one to mark it done or change the time.
- **Edit history:** tap **(edited)** on a message, or long-press → **Edit history**, to see when it was edited. Discord doesn't keep old versions, so 5Cord remembers the earlier text of edits it sees while the chat is open.
- **Translate:** long-press a message → **Translate**. It goes to the Google Translate app if you have it; otherwise 5Cord asks before opening Google Translate in the browser.

## 3.5.0
*December 9, 2026*
- **Videos:** the player now checks what's inside a video before playing. If a video has several sound tracks (like some iPhone MOVs), it picks one this phone can play. If the picture uses a format the phone can't decode (for example HEVC), it says so instead of showing black, and the sound still plays. The new **Video details** button lists the codecs.
- **Screenshots include videos:** the frame that's playing now shows up in screenshots.
- **Photo & video picker:** **+** → **Photos & videos** opens 5Cord's own gallery grid with albums and up to 10 picks. **Other apps…** still opens the system picker.
- **5Cord's own ⋮ menu** in the theme's colors. On phones with a Menu key (like the Galaxy S4), press it once to open or close the menu.
- **Search everything:** press the Menu key twice. Find DMs, group DMs, servers and channels with filter chips, or search messages in any server or DM.
- **Message search filters:** from me, mentions me, pinned, and has link, image, video, file, embed, sticker, poll or sound.
- **Typing indicator with faces:** up to 2 profile pictures overlap, plus a "+N" bubble. It reads "Clyde, ice, and 2 more are typing…". Nitro custom typing phrases ("is yapping…") show when one person is typing.
- **Profiles:** badges, connections (GitHub, Steam and more), Nitro profile theme gradients, and a **More** button to add, accept, cancel or remove friends, or block and unblock.
- **5Cord badges:** only 5Cord users see them. The first one is **5Cord Creator**.
- **DMs:** the top bar shows their display name without "@". Tap the picture or name to open their profile.
- **Voice channels:** tapping one opens a sheet with **Join Voice** (locked for now) and **Open Chat**.

## 3.4.0
*December 9, 2026*
- **Send voice messages.** Tap **+**, then **Voice message**. Talk, then tap send (or the bin to throw it away). 5Cord encodes Discord's Ogg Opus format itself, since Android 5 can't.
- **Videos play in the chat.** Video attachments show their first frame with a play button and open in a player with sound and play/pause/seek.
- **Pictures open as a popup** over the chat: pinch to zoom, swipe up or down to close, tap to hide the bar. Save, share or open the original from the bar.
- **Nicer popups:** menus, sheets and dialogs have rounded corners and animate in.
- **DMs show who you're talking to** in the top bar: their profile picture with a status dot. Group DMs show the group's picture.
- **The floating screenshot button stays above menus and popups**, so you can screenshot any of them. If a password, your token, your login email or a 2FA code is on screen, 5Cord asks before taking it.
- **GIF search uses KLIPY** now, like Discord (Tenor shut down in June 2026).
- **Icons instead of symbols:** replies, slash commands, blocked messages, the emoji picker tabs, status and role dots and warnings use real icons. Emoji are only for emoji.
- **The typing indicator no longer covers the newest message;** the messages move up while it's showing.
- **What's new and Roadmap** pages in Settings → About, and this list pops up once after each update.
- **Updates come from the download page,** so no GitHub release is needed.

## 3.3.0
*December 8, 2026*
- Server folders from your Discord settings.
- Voice channels with who's in them (5Cord still can't join voice).
- Bot buttons, select menus, forms (modals), Components V2 layouts, "Only you can see this" messages.
- Slash commands with an options form.
- A GIFs tab in the emoji picker.
- Voice messages and audio files play in the chat with Discord's waveform.
- Drafts per channel, slowmode countdown, blocked users' messages folded away.
- `-#` subtext and bulleted or numbered lists in messages.

## 3.2.0
*December 8, 2026*
- Themes: Discord Dark and Light, AMOLED Black, TouchWiz Light and Dark, Material Light and Dark, and Custom colors.
- App icon styles: Classic, TouchWiz, Material, Dark and Light.

## 3.1.0
*December 8, 2026*
- A floating screenshot button you can drag to any edge or corner.
- Settings button on the top bar.
- The ⋮ menu always shows, even on phones with a Menu key (like the Galaxy S4).

## 3.0.0
*December 8, 2026*
- Swipe to reply, polls, forwarding, mark as unread, the NEW line and "jump to first unread".
- Group DMs: create, add or remove people, rename, leave.
- Servers: create, join with an invite, invite people, nickname, mute, mark as read, collapse categories.
- Mentions inbox, quick switcher, notes on users, spoiler pictures, Developer mode.
- Animated stickers, and GIFs that play and loop.
- Settings grouped into categories, with Privacy & Safety options.
- Only in 5Cord: screenshots of messages or the screen, bookmarks, keyword alerts, quiet hours, data saver.

## 2.0.0
*December 8, 2026*
- Embeds, custom emoji, stickers, reactions and an emoji picker.
- Pins, search, typing indicator, autocomplete, files and camera, share to 5Cord.
- Threads and forums.
- Profiles, member lists, online status, custom status and Friends.
- Email and password login with 2FA, several accounts, an offline cache.
- Material Design with Google's icons.

## 1.1.0
*December 8, 2026*
- Profile pictures in DMs (can be turned off).
- Send pictures.

## 1.0.0
*December 8, 2026*
- First version: log in, servers, channels and DMs, read and send messages, reply, edit and delete, Markdown and pictures.
- Modern secure connections on Android 5, notifications and a built-in updater.
