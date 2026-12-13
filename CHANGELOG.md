# What's new in 12Cord

<!-- The app shows this file (Settings → About → What's new, and once after each update).
     Newest version first. Each version starts with "## <version>". -->

## 2.0.2
*December 13, 2026*
- **Fixed the glass tab bar not responding to taps**, which could leave you stuck on one tab. Tap a tab, or grab the pill and slide it.
- **All of Pastaboard's liquid glass settings** (Settings → Appearance, and in setup): Faithful Liquid Glass (glass only for navigation and controls, content stays solid), where glass shows (Home, other screens, the shapes behind them, the tab bar, popups), and how it looks (clarity, blur, refraction, rainbow edges).
- The glass tab bar now bends the page behind it, not just the background shapes.
- Glass popups: dialogs, sheets and menus are frosted glass over the app.
- Fixed black text in setup (and other places) with the dark theme.

## 2.0.1
*December 13, 2026*
- Fixed 12Cord closing right after it opens. A library behind the new widgets was broken by the release build's code shrinking.
- Fixed the filled versions of icons (selected tabs and switches) missing from the release build.

## 2.0.0
*December 13, 2026*
12Cord's biggest update: a new home, a setup flow, usage stats, Liquid Glass, widgets, Activities and a 64-bit build. **If you're updating from 1.0.0, run Setup (You → Setup) to try the new options.**
- **Home.** Servers and Messages are now one **Home** tab: your direct messages sit at the top of the server rail. **Inbox** moved to the right, and the **You** tab shows your profile picture with your status (online, idle, do not disturb, invisible).
- **No more "Listening for notifications" notification.** 12Cord checks for new messages in the background with Android's job scheduler instead of a permanent foreground service. You'll get fewer notifications for the app itself, and use less battery.
- **Setup.** A guided setup on first install: sign in, choose your look, Liquid Glass, chat effects, notifications and usage stats.
- **Usage stats.** Messages sent, reactions, time in calls, data uploaded, time in the app and days active, with a week chart. Stats stay on your phone; turn them off or reset them in **You → Your stats**.
- **Liquid Glass.** An optional frosted, refracting glass tab bar and surfaces, with clarity and rainbow-edge settings (**Settings → Appearance**).
- **Chat effects.** Custom typing indicators (dots, morphing shape, wave, pulse) and name effects (gradient, rainbow, shimmer, glow), for you or everyone.
- **Widgets.** Recent messages, Quick DM and Quick call widgets for your home screen.
- **Activities.** Start Discord Activities in DMs and voice channels, run in 12Cord.
- **In-app browser.** Links open inside 12Cord (you can turn this off in Settings).
- **New profiles** in Material 3 Expressive: a shaped avatar frame, badges, big action buttons and cards for About me, roles, mutuals, notes and connections.
- **One design everywhere.** Friends, Mentions, Bookmarks, Reminders, the quick switcher, custom status and every menu and context menu now use the same Material 3 Expressive components.
- **New icons.** Material Symbols Rounded: filled when on, outlined when off.
- **Gestures.** Android's predictive back, and swipe right in a chat to go back to the server list or your messages.
- **New app icon.** A shaped chat bubble with a sparkle, with themed icon colors on Android 12 and later.
- **A better updater.** Updates download and install inside the app with progress, and check the file before installing.
- **64-bit.** 12Cord now includes native code for 64-bit phones (arm64-v8a) as well as 32-bit, and the codec pack has a 64-bit version.

## 1.0.0
*December 13, 2026*
12Cord is 5Cord rebuilt from the ground up for Android 12 and later. It has the same login, the same Discord connection and the features of 5Cord 4.0, with a completely new interface in **Material 3 Expressive**, the design language of modern Android.
- **A new home.** Four tabs at the bottom (Servers, Messages, Inbox, You) instead of 5Cord's drawer. Servers sit in a rail beside their channels; unread and mention badges, server folders and voice channels are all there.
- **Material 3 Expressive everywhere.** Large flexible top bars that shrink as you scroll, grouped rounded lists that react when you press them, shape-morphing icons and loading indicators, connected button groups and springy motion.
- **Material You.** Colors come from your wallpaper, or pick a seed color and a style (tonal, vibrant, expressive, neutral and more). Light, dark or follow the system, pure black for AMOLED screens and three contrast levels. **Settings → Appearance** shows a live preview.
- **A new chat screen.** Grouped messages in rounded bubbles of color for mentions and replies, swipe left to reply, a long-press sheet with quick reactions, a pill-shaped composer with a send button that turns into a microphone, a tray of attachments before you send, and a "Jump to present" button.
- **New login.** Email and password or token in a connected toggle, two-factor codes, and QR login that shows who's scanning before you confirm.
- **Themed icon.** An adaptive app icon that follows your icon shape, with a monochrome version for Android 13's themed icons.
- **Move your accounts from 5Cord.** In 5Cord X, **Get 12Cord → Move accounts** sends your saved accounts to 12Cord, which asks before it takes them. No need to log in again.
- **Android's photo picker** for attachments, with no storage permission. Saved pictures go to **Pictures/12Cord**.
- **Notifications done the modern way.** 12Cord asks for permission to notify (Android 13+); the background connection runs as a proper foreground service; calls use Android's call-style notification with Answer, Decline, Mute and Hang up.
- **Settings → Notifications** has shortcuts to allow notifications, exact alarms (for reminders) and to stop battery optimization from cutting the connection.
- Secure connections use Android's own up-to-date TLS and certificates (5Cord had to bundle its own for Android 5).
- Some less-used screens (server settings, search, calls, profiles and others) keep a Material 3 look on the classic view system for now and will move to the new design in updates.
- Removed: the screenshot tools and floating screenshot button (use Android's screenshot, which can now capture scrolling pages), the in-app media picker (replaced by Android's photo picker) and the old app icon styles.

5Cord's history, up to 5Cord 4.0.0, is in the 5Cord repository's main branch.
