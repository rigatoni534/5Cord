@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package com.fivecord.ui

import android.Manifest
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.PowerManager
import android.widget.Switch
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.fivecord.BuildConfig
import com.fivecord.R
import com.fivecord.codec.Codecs
import com.fivecord.net.Api
import com.fivecord.net.ApiException
import com.fivecord.net.Http
import com.fivecord.ui.kit.Avatar
import com.fivecord.ui.kit.CategoryRow
import com.fivecord.ui.kit.CategoryShapes
import com.fivecord.ui.kit.Group
import com.fivecord.ui.kit.GroupGap
import com.fivecord.ui.kit.GroupPosition
import com.fivecord.ui.kit.MorphShape
import com.fivecord.ui.kit.RowText
import com.fivecord.ui.kit.SectionHeader
import com.fivecord.ui.kit.SwitchRow
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.TwelveActivity
import com.fivecord.ui.kit.positionOf
import com.fivecord.ui.theme.ColorStyle
import com.fivecord.ui.theme.SeedColors
import com.fivecord.ui.theme.ThemeMode
import com.fivecord.ui.theme.ThemeSettings
import com.fivecord.util.Docs
import com.fivecord.util.Palette
import com.fivecord.util.SystemPerms
import com.fivecord.voice.Calls
import org.json.JSONObject
import java.io.File
import java.util.Locale

/**
 * Settings, grouped like Discord's: categories, each opening its own page of grouped rows.
 * Appearance is 12Cord's own: Material You or a seed color, style, dark mode, AMOLED, contrast.
 */
class SettingsActivity : TwelveActivity() {

    private var page: String? = null
    /** Bumped to re-read summaries (cache sizes, permissions) after something changed. */
    private var refresh by mutableIntStateOf(0)
    private var dialog by mutableStateOf<(@Composable () -> Unit)?>(null)

    override fun beforeContent(savedInstanceState: Bundle?): Boolean {
        page = intent.getStringExtra(EXTRA_PAGE)
        return true
    }

    override fun onResume() {
        super.onResume()
        refresh++ // permissions may have changed in system settings
    }

    private val prefs get() = app.prefs

    private fun title(): String = when (page) {
        null -> "Settings"
        ACCOUNT -> "My Account"
        PRIVACY -> "Privacy & Safety"
        APPEARANCE, CUSTOM_THEME -> "Appearance"
        CHAT -> "Chat"
        NOTIFICATIONS -> "Notifications"
        VOICE -> "Voice & Video"
        DATA -> "Data & Storage"
        ADVANCED -> "Advanced"
        else -> "About & Updates"
    }

    @Composable
    override fun Content() {
        val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        Scaffold(
            modifier = Modifier.nestedScroll(scroll.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text(title(), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    navigationIcon = { IconButton(onClick = { finish() }, modifier = Modifier.testTag("back")) { Sym(R.drawable.mi_arrow_back) } },
                    scrollBehavior = scroll,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface,
                        scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer),
                )
            },
        ) { pad ->
            @Suppress("UNUSED_VARIABLE") val r = refresh
            LazyColumn(
                Modifier.fillMaxSize().padding(pad).testTag("settings_" + (page ?: "root")),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(GroupGap),
            ) {
                when (page) {
                    null -> categories()
                    ACCOUNT -> account()
                    PRIVACY -> privacy()
                    APPEARANCE, CUSTOM_THEME -> item { Appearance() }
                    CHAT -> chat()
                    NOTIFICATIONS -> notifications()
                    VOICE -> voice()
                    DATA -> data()
                    ADVANCED -> advanced()
                    else -> about()
                }
                item { Spacer(Modifier.navigationBarsPadding()) }
            }
        }
        dialog?.invoke()
    }

    // =========================================================================================
    // rows
    // =========================================================================================

    private sealed interface SRow { val tag: String? }

    private class Toggle(val title: String, val subtitle: String?, val get: () -> Boolean, val enabled: () -> Boolean = { true },
                         @param:DrawableRes val icon: Int = 0, override val tag: String? = null, val set: (Boolean) -> Unit) : SRow

    private class Click(val title: String, val subtitle: () -> String?, @param:DrawableRes val icon: Int = 0, val danger: Boolean = false,
                        override val tag: String? = null, val enabled: () -> Boolean = { true }, val onClick: () -> Unit) : SRow

    private class Choice(val title: String, val options: List<String>, val get: () -> Int, @param:DrawableRes val icon: Int = 0,
                         override val tag: String? = null, val set: (Int) -> Unit) : SRow

    /** A header and a grouped list of rows. */
    private fun LazyListScope.section(header: String?, vararg rows: SRow?) {
        val list = rows.filterNotNull()
        if (header != null) item(key = "h_$header") { SectionHeader(header) }
        list.forEachIndexed { i, row ->
            item(key = (header ?: "") + "_" + i) { RowView(row, positionOf(i, list.size)) }
        }
    }

    private fun LazyListScope.note(text: String) {
        item {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 12.dp))
        }
    }

    @Composable
    private fun RowView(row: SRow, pos: GroupPosition) {
        @Suppress("UNUSED_VARIABLE") val r = refresh
        val scheme = MaterialTheme.colorScheme
        when (row) {
            is Toggle -> {
                var on by remember { mutableStateOf(row.get()) }
                SwitchRow(pos, row.title, row.subtitle, row.icon, on, enabled = row.enabled(),
                    modifier = Modifier.testTag(row.tag ?: ("switch:" + row.title))) { on = it; row.set(it); refresh++ }
            }
            is Click -> {
                val on = row.enabled()
                Group(pos, Modifier.testTag(row.tag ?: row.title), onClick = if (on) row.onClick else null) {
                    Box(Modifier.then(if (on) Modifier else Modifier.padding(0.dp))) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (row.icon != 0) {
                                Sym(row.icon, tint = if (row.danger) scheme.error else scheme.primary, size = 22.dp)
                                Spacer(Modifier.width(16.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(row.title, style = MaterialTheme.typography.titleMedium,
                                    color = when { row.danger -> scheme.error; !on -> scheme.onSurface.copy(alpha = 0.38f); else -> scheme.onSurface })
                                row.subtitle()?.let {
                                    Text(it, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("summary"))
                                }
                            }
                        }
                    }
                }
            }
            is Choice -> {
                var cur by remember { mutableIntStateOf(row.get()) }
                Group(pos, Modifier.testTag(row.tag ?: row.title), onClick = {
                    pickOne(row.title, row.options, cur) { i -> if (i != cur) { cur = i; row.set(i) } }
                }) {
                    RowText(row.title, row.options[cur.coerceIn(0, row.options.size - 1)], row.icon) {
                        Sym(R.drawable.mi_unfold_more, tint = scheme.onSurfaceVariant, size = 20.dp)
                    }
                }
            }
        }
    }

    /** A dialog with one radio row per option. */
    private fun pickOne(title: String, options: List<String>, current: Int, picked: (Int) -> Unit) {
        dialog = {
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text(title) },
                text = {
                    Column {
                        options.forEachIndexed { i, o ->
                            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp))
                                .selectable(i == current, role = Role.RadioButton) { dialog = null; picked(i) }
                                .padding(vertical = 10.dp, horizontal = 4.dp).testTag("option_$i"),
                                verticalAlignment = Alignment.CenterVertically) {
                                RadioButton(selected = i == current, onClick = null)
                                Spacer(Modifier.width(12.dp))
                                Text(o, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
            )
        }
    }

    private fun confirm(title: String, text: String, ok: String, danger: Boolean = false, @DrawableRes icon: Int = 0, action: () -> Unit) {
        dialog = {
            AlertDialog(
                onDismissRequest = { dialog = null },
                icon = if (icon != 0) ({ Sym(icon) }) else null,
                title = { Text(title) },
                text = { Text(text) },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
                confirmButton = {
                    TextButton(onClick = { dialog = null; action() }, modifier = Modifier.testTag("confirm")) {
                        Text(ok, color = if (danger) MaterialTheme.colorScheme.error else Color.Unspecified)
                    }
                },
            )
        }
    }

    // =========================================================================================
    // pages
    // =========================================================================================

    private fun LazyListScope.categories() {
        item {
            val me = app.store.me
            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Avatar(me?.avatarOrDefault(128), size = 56.dp, fallback = me?.displayName(),
                        shape = MaterialShapes.Cookie9Sided.toShape())
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(me?.displayName() ?: "Account", style = MaterialTheme.typography.titleLargeEmphasized,
                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                        me?.username?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer) }
                    }
                }
            }
        }
        val cats = categoryList(this@SettingsActivity)
        cats.forEachIndexed { i, c ->
            item(key = c.id) {
                CategoryRow(positionOf(i, cats.size), c.icon, CategoryShapes[i % CategoryShapes.size], c.title, c.summary, i,
                    modifier = Modifier.testTag("cat_" + c.id)) { startActivity(page(this@SettingsActivity, c.id)) }
            }
        }
    }

    private fun LazyListScope.account() {
        val n = app.accounts().size
        note((app.store.me?.let { "Logged in as " + it.username } ?: "Logged in") + if (n > 1) " · $n accounts saved on this phone" else "")
        section(null,
            Click("Edit profile", { "Display name, about me, avatar" }, R.drawable.mi_edit) { startActivity(Intent(this@SettingsActivity, EditProfileActivity::class.java)) },
            Click("Status", { "Online, idle, do not disturb, custom status" }, R.drawable.mi_account_circle) { StatusSheet.show(this@SettingsActivity) },
            Click("Switch or add account", { null }, R.drawable.mi_group) { StatusSheet.accounts(this@SettingsActivity) },
            Click("Email, password & two-factor", { "Connections, authorized apps, devices, your data" }, R.drawable.mi_lock,
                tag = "account_security") { startActivity(AccountActivity.page(this@SettingsActivity, AccountActivity.HOME)) },
        )
        item { SectionHeader("Security") }
        note("Your token is stored privately on this phone. Anyone with it can use your account: never share it. " +
            "Changing your password here keeps 12Cord logged in and logs out your other devices.")
        section(null, Click("Log out of this account", { null }, R.drawable.mi_logout, danger = true, tag = "logout") { confirmLogout() })
    }

    private fun LazyListScope.voice() {
        section(null,
            Toggle("Noise suppression", "Takes fans, traffic, keyboards and other background noise out of your microphone " +
                "before it's sent (RNNoise, on the phone; nothing leaves it). You can switch it in a call too.",
                { prefs.noiseSuppression() }, icon = R.drawable.mi_graphic_eq) { Calls.get().setNoiseSuppression(it) },
            Toggle("Start calls on the speaker", "Otherwise calls start on the earpiece. Switching on the call screen changes this too.",
                { prefs.callSpeaker() }, icon = R.drawable.mi_volume_up) { prefs.setCallSpeaker(it) },
        )
    }

    private var friendFlags = booleanArrayOf(true, true, true)

    private fun LazyListScope.privacy() {
        val st = app.store.settings
        val fs = st.optJSONObject("friend_source_flags")
        val all = fs == null || fs.optBoolean("all", fs.length() == 0)
        friendFlags = booleanArrayOf(all, all || fs?.optBoolean("mutual_friends", false) == true, all || fs?.optBoolean("mutual_guilds", false) == true)
        section(null, Click("Blocked users", { null }, R.drawable.mi_block) {
            startActivity(Intent(this@SettingsActivity, FriendsActivity::class.java).putExtra("tab", FriendsActivity.BLOCKED))
        })
        section("Direct messages",
            Toggle("Allow DMs from server members", "Applies to servers you join from now on (your Discord setting).",
                { !app.store.settings.optBoolean("default_guilds_restricted", false) }) { patchSettings("default_guilds_restricted", !it) },
        )
        item(key = "friends") {
            SectionHeader("Who can add you as a friend")
            var flags by remember { mutableStateOf(friendFlags.toList()) }
            val labels = listOf("Everyone", "Friends of friends", "Server members")
            Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
                labels.forEachIndexed { i, l ->
                    SwitchRow(positionOf(i, 3), l, checked = flags[i], modifier = Modifier.testTag("switch:$l")) { on ->
                        val f = flags.toMutableList()
                        f[i] = on
                        if (i == 0 && on) { f[1] = true; f[2] = true }
                        if (i > 0 && !on) f[0] = false
                        flags = f
                        sendFriendFlags(f[0], f[1], f[2])
                    }
                }
            }
        }
        section("This phone",
            Toggle("Show when I'm typing", "12Cord option: turn off to read and write without the \"is typing…\" indicator.",
                { prefs.sendTyping() }) { prefs.setSendTyping(it) },
        )
    }

    private fun sendFriendFlags(all: Boolean, friends: Boolean, guilds: Boolean) {
        val f = JSONObject()
        if (all) f.put("all", true) else { f.put("mutual_friends", friends); f.put("mutual_guilds", guilds) }
        patchSettings("friend_source_flags", f)
    }

    /** PATCH /users/@me/settings with one key (what the official client sends). */
    private fun patchSettings(key: String, value: Any) {
        app.api.patch("/users/@me/settings", JSONObject().put(key, value), object : Api.Callback {
            override fun onResult(body: String) { try { app.store.settingsUpdate(JSONObject().put(key, value)) } catch (_: Exception) {} }
            override fun onError(e: ApiException) { Toast.makeText(this@SettingsActivity, "Not saved: " + e.userMessage(), Toast.LENGTH_LONG).show() }
        })
    }

    private fun LazyListScope.chat() {
        section("GIFs & stickers",
            Choice("Play GIFs and animated stickers", listOf("Always", "On Wi-Fi only", "Never (tap to play)"), { prefs.gifMode() },
                R.drawable.mi_gif) { prefs.setGifMode(it) },
        )
        section("Replies",
            Toggle("Swipe to reply", "Swipe a message to the left to reply to it.", { prefs.swipeReply() }, icon = R.drawable.mi_reply) { prefs.setSwipeReply(it) },
            Toggle("Mention when replying", "Replies ping the author by default. You can still switch it per reply.",
                { prefs.replyPing() }, icon = R.drawable.mi_alternate_email) { prefs.setReplyPing(it) },
        )
        section("Typing",
            Toggle("Show when I'm typing", "12Cord option: turn off to hide the \"is typing…\" indicator from others.",
                { prefs.sendTyping() }, icon = R.drawable.mi_keyboard_arrow_up) { prefs.setSendTyping(it) },
        )
    }

    private fun LazyListScope.notifications() {
        section(null,
            Toggle("Check in the background", "About every 15 minutes Android lets 12Cord look for new DMs and mentions and " +
                "notify you. No ongoing notification. While 12Cord is open, messages arrive instantly. Turn off to save battery.",
                { prefs.notificationsEnabled() }, icon = R.drawable.mi_sync) { prefs.setNotificationsEnabled(it); app.syncService() },
        )
        note("Do Not Disturb status silences pop-ups, like on Discord. Mute servers and channels from their long-press menu.")
        // Android asks the user for each of these; show only what's still missing.
        val missing = listOfNotNull(
            if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
                Click("Allow notifications", { "Android is blocking 12Cord's notifications" }, R.drawable.mi_notifications,
                    tag = "allow_notifications") { SystemPerms.notifications(this@SettingsActivity, true) } else null,
            if (!(getSystemService(ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms())
                Click("Allow alarms & reminders", { "So reminders and the background connection run on time" }, R.drawable.mi_schedule,
                    tag = "allow_alarms") { SystemPerms.exactAlarms(this@SettingsActivity) } else null,
            if (!(getSystemService(POWER_SERVICE) as PowerManager).isIgnoringBatteryOptimizations(packageName))
                Click("Don't optimize battery", { "Without this, Android may cut the background connection when the phone sleeps" },
                    R.drawable.mi_flash_on, tag = "allow_battery") { SystemPerms.battery(this@SettingsActivity) } else null,
        )
        if (missing.isNotEmpty()) section("Permissions", *missing.toTypedArray())
        section("12Cord extras",
            Toggle("Quiet hours", "Notifications still arrive, but without sound or vibration during these hours.",
                { prefs.quietHours() }, icon = R.drawable.mi_notifications_paused) { prefs.setQuietHours(it) },
            Click("Quiet hours", { "From " + hm(prefs.quietStart()) + " to " + hm(prefs.quietEnd()) }, R.drawable.mi_schedule,
                tag = "quiet_range", enabled = { prefs.quietHours() }) { pickQuiet() },
            Click("Keyword alerts", { prefs.keywords().ifEmpty { "Get notified when a message contains one of your words, even without a mention." } },
                R.drawable.mi_notifications_active, tag = "keywords") { editKeywords() },
        )
    }

    private fun pickQuiet() {
        val is24 = android.text.format.DateFormat.is24HourFormat(this@SettingsActivity)
        fun step(title: String, minutes: Int, done: (Int) -> Unit) {
            dialog = {
                val state = rememberTimePickerState(minutes / 60, minutes % 60, is24)
                AlertDialog(
                    onDismissRequest = { dialog = null },
                    title = { Text(title) },
                    text = { TimePicker(state) },
                    dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
                    confirmButton = { TextButton(onClick = { dialog = null; done(state.hour * 60 + state.minute) }) { Text("Next") } },
                )
            }
        }
        step("Quiet from", prefs.quietStart()) { start ->
            step("Quiet until", prefs.quietEnd()) { end -> prefs.setQuietRange(start, end); refresh++ }
        }
    }

    private fun editKeywords() {
        dialog = {
            var text by remember { mutableStateOf(prefs.keywords()) }
            AlertDialog(
                onDismissRequest = { dialog = null },
                icon = { Sym(R.drawable.mi_notifications_active) },
                title = { Text("Keyword alerts") },
                text = {
                    Column {
                        Text("Separate words with commas. Matches whole words, ignoring case, in servers you haven't muted.")
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(text, { text = it }, placeholder = { Text("e.g. raid, giveaway, my nickname") },
                            modifier = Modifier.fillMaxWidth().testTag("keywords_input"))
                    }
                },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
                confirmButton = { TextButton(onClick = { prefs.setKeywords(normalizeKeywords(text)); dialog = null; refresh++ }) { Text("Save") } },
            )
        }
    }

    private fun LazyListScope.data() {
        section("Mobile data",
            Toggle("Data saver", "On mobile data, pictures load when you tap them and GIFs don't play by themselves. Wi-Fi is unaffected.",
                { prefs.dataSaver() }, icon = R.drawable.mi_data_usage) { prefs.setDataSaver(it) },
            Toggle("Load image previews", "Turn off to never load pictures in chats (links still work).",
                { prefs.compactImages() }, icon = R.drawable.mi_image) { prefs.setLoadImages(it) },
        )
        if (!Codecs.supported()) {
            section("Video codecs", Click("Codec pack", { "Not available for this phone's processor (needs ARM)." }, R.drawable.mi_movie, enabled = { false }) {})
        } else {
            section("Video codecs",
                Click("Codec pack", { codecStatus ?: codecSummary() }, R.drawable.mi_movie, tag = "codec_pack") { codecClicked() },
                Toggle("Always use the codec pack", "Play every video with it, not only ones this phone can't. Smoother on some videos, slower on others.",
                    { prefs.codecAlways() }) { prefs.setCodecAlways(it) },
            )
        }
        section("Storage",
            Click("Clear image cache", { sizeOf(File(cacheDir, "http")) }, R.drawable.mi_image) {
                app.images.clear()
                app.anim.clear()
                Thread {
                    Http.clearCache()
                    deleteTree(File(cacheDir, "gifv"))
                    runOnUiThread { refresh++ }
                }.start()
                Toast.makeText(this@SettingsActivity, "Image cache cleared", Toast.LENGTH_SHORT).show()
            },
            Click("Clear saved messages", { "Messages kept for reading offline: " + sizeOf(File(cacheDir, "offline")) }, R.drawable.mi_save_alt) {
                deleteTree(File(cacheDir, "offline"))
                refresh++
                Toast.makeText(this@SettingsActivity, "Saved messages cleared", Toast.LENGTH_SHORT).show()
            },
        )
    }

    private var codecStatus by mutableStateOf<String?>(null)

    private fun codecSummary(): String = if (Codecs.installed(this@SettingsActivity))
        "Installed · " + MessageExtras.size(Codecs.installedSize(this@SettingsActivity)) + " · tap to remove"
    else "Not installed · HEVC, AV1, VP9, MKV and more · " + MessageExtras.size(Codecs.PACK_SIZE) + " download"

    private fun codecClicked() {
        if (codecStatus != null) return // downloading
        if (Codecs.installed(this@SettingsActivity)) {
            Codecs.load(this@SettingsActivity)
            val v = Codecs.version()
            confirm("Codec pack", "Installed (" + MessageExtras.size(Codecs.installedSize(this@SettingsActivity)) + ")" + (if (v != null) "\n$v" else "") +
                "\nPlays " + Codecs.CODECS + ".\n\nRemove it? Videos the phone can't play by itself will offer the download again.",
                "Remove", danger = true, icon = R.drawable.mi_movie) { Codecs.remove(this@SettingsActivity); refresh++ }
            return
        }
        confirm("Download codec pack?", "Plays videos this phone can't by itself: " + Codecs.CODECS + ".\n\n" +
            MessageExtras.size(Codecs.PACK_SIZE) + " from the 12Cord download page, checked against this version of 12Cord before it's used. " +
            "Built from FFmpeg (LGPL 2.1) and dav1d (BSD); the source is in the 5Cord repository.", "Download", icon = R.drawable.mi_download) {
            codecStatus = "Downloading… 0%"
            Thread({
                var err: String? = null
                try {
                    var last = -1
                    Codecs.download(this@SettingsActivity) { done, total ->
                        val pc = (done * 100 / maxOf(1L, total)).toInt()
                        if (pc != last) { last = pc; runOnUiThread { codecStatus = "Downloading… $pc%" } }
                    }
                    if (!Codecs.load(this@SettingsActivity)) err = "The codec pack couldn't start: " + Codecs.loadError()
                } catch (e: Exception) { err = e.message }
                runOnUiThread {
                    codecStatus = null
                    refresh++
                    Toast.makeText(this@SettingsActivity, err ?: "Codec pack installed", Toast.LENGTH_LONG).show()
                }
            }, "codec-dl").start()
        }
    }

    private fun LazyListScope.advanced() {
        section(null,
            Toggle("Developer mode", "Adds \"Copy ID\" to message, channel, server and user menus.", { prefs.copyIds() },
                icon = R.drawable.mi_code) { prefs.setCopyIds(it) },
        )
        section("Gateway",
            Toggle("Low-traffic gateway (intents)", "Sends a bot-style intents list to get fewer events. Official clients don't, and with it " +
                "online counts and statuses stop working. Leave off unless data use is a problem.", { prefs.useIntents() }) {
                prefs.setUseIntents(it); app.gateway.setUseIntents(it); app.gateway.reidentify()
            },
            Click("Reconnect now", { "Starts a fresh gateway session." }, R.drawable.mi_refresh) {
                app.gateway.reidentify(); Toast.makeText(this@SettingsActivity, "Reconnecting…", Toast.LENGTH_SHORT).show()
            },
        )
    }

    private fun LazyListScope.about() {
        item {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(64.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(MaterialTheme.colorScheme.primaryContainer),
                        contentAlignment = Alignment.Center) {
                        Sym(R.drawable.ic_launcher_monochrome, tint = MaterialTheme.colorScheme.onPrimaryContainer, size = 64.dp)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text("12Cord " + BuildConfig.VERSION_NAME, style = MaterialTheme.typography.headlineSmallEmphasized,
                            modifier = Modifier.testTag("version"))
                        Text("Build " + BuildConfig.VERSION_CODE, style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        note("Unofficial lightweight Discord client for Android 12 and later (the Material You follow-up to 5Cord). Not made by or " +
            "affiliated with Discord. Using a third-party client is against Discord's terms and could get an account limited.")
        val rm = Docs.roadmap(Docs.read(this@SettingsActivity, "ROADMAP.md"))
        item(key = "update_card") { Box(Modifier.padding(bottom = 12.dp)) { com.fivecord.update.UpdateCard() } }
        section(null,
            Toggle("Check for updates on start", null, { prefs.autoUpdateCheck() }, icon = R.drawable.mi_new_releases) { prefs.setAutoUpdateCheck(it) },
            Click("What's new", { "Everything that changed, version by version" }, R.drawable.mi_star_shine, tag = "about_changelog") {
                DocsActivity.open(this@SettingsActivity, DocsActivity.CHANGELOG)
            },
            Click("Roadmap", { rm.percent().toString() + "% of Discord done · what's next" }, R.drawable.mi_map, tag = "about_roadmap") {
                DocsActivity.open(this@SettingsActivity, DocsActivity.ROADMAP)
            },
        )
    }

    // =========================================================================================
    // Appearance
    // =========================================================================================

    @Composable
    private fun Appearance() {
        val scheme = MaterialTheme.colorScheme
        val s = ThemeSettings.current
        fun set(n: ThemeSettings) = ThemeSettings.save(this, n)
        Column(verticalArrangement = Arrangement.spacedBy(GroupGap)) {
            Preview()
            SectionHeader("Theme")
            Group(GroupPosition.First) {
                Text("Dark theme", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                val modes = listOf(Triple(ThemeMode.System, "System", R.drawable.mi_brightness_auto),
                    Triple(ThemeMode.Light, "Light", R.drawable.mi_light_mode), Triple(ThemeMode.Dark, "Dark", R.drawable.mi_dark_mode))
                Connected(modes.map { it.second to it.third }, modes.indexOfFirst { it.first == s.mode }, "mode") { set(s.copy(mode = modes[it].first)) }
            }
            SwitchRow(GroupPosition.Middle, "Material You", "Colors from your wallpaper", R.drawable.mi_wallpaper, s.dynamic,
                modifier = Modifier.testTag("switch:Material You")) { set(s.copy(dynamic = it)) }
            if (!s.dynamic) {
                Group(GroupPosition.Middle) {
                    Text("Color", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(12.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        for (c in SeedColors) Swatch(c, c == s.seed) { set(s.copy(seed = c)) }
                    }
                }
                Group(GroupPosition.Middle) {
                    Text("Style", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (st in ColorStyle.entries) {
                            FilterChip(selected = st == s.style, onClick = { set(s.copy(style = st)) }, label = { Text(st.label) },
                                leadingIcon = if (st == s.style) ({ Sym(R.drawable.mi_check, size = 18.dp) }) else null,
                                modifier = Modifier.testTag("style_" + st.name))
                        }
                    }
                }
            }
            SwitchRow(GroupPosition.Middle, "Pure black", "AMOLED: black backgrounds in the dark theme", R.drawable.mi_contrast, s.amoled,
                modifier = Modifier.testTag("switch:AMOLED")) { set(s.copy(amoled = it)) }
            Group(GroupPosition.Last) {
                Text("Contrast", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                val levels = listOf(0f, 0.5f, 1f)
                Connected(listOf("Standard" to 0, "Medium" to 0, "High" to 0), levels.indexOfFirst { kotlin.math.abs(it - s.contrast) < 0.01f }.coerceAtLeast(0),
                    "contrast") { set(s.copy(contrast = levels[it])) }
            }

            SectionHeader("Liquid glass")
            SwitchRow(if (s.glass) GroupPosition.First else GroupPosition.Single, "Liquid glass",
                "Bars, cards and the tab bar turn to glass that bends and blurs colorful shapes behind them", R.drawable.mi_auto_awesome, s.glass,
                modifier = Modifier.testTag("switch:Liquid glass")) { set(s.copy(glass = it)) }
            if (s.glass) {
                Group(GroupPosition.Middle) {
                    Text("Clarity", style = MaterialTheme.typography.titleMedium)
                    Text(if (s.glassClarity < 0.34f) "Frosted" else if (s.glassClarity < 0.67f) "Balanced" else "Nearly clear",
                        style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    androidx.compose.material3.Slider(s.glassClarity, { set(s.copy(glassClarity = it)) }, modifier = Modifier.testTag("glass_clarity"))
                }
                SwitchRow(GroupPosition.Last, "Rainbow edges", "Colorful fringes where the glass bends light", R.drawable.mi_looks, s.glassRainbow) {
                    set(s.copy(glassRainbow = it))
                }
            }

            SectionHeader("Chat effects")
            Effects.ensure()
            Group(GroupPosition.First) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Typing indicator", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TypingIndicator(Effects.typing)
                }
                Text(Effects.typing.hint, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (e in Effects.Typing.entries) FilterChip(selected = e == Effects.typing, onClick = { Effects.typing = e; Effects.save(this@SettingsActivity) },
                        label = { Text(e.label) }, leadingIcon = if (e == Effects.typing) ({ Sym(R.drawable.mi_check, size = 18.dp) }) else null,
                        modifier = Modifier.testTag("fx_typing_" + e.name))
                }
            }
            Group(GroupPosition.Middle) {
                Text("Name effect", style = MaterialTheme.typography.titleMedium)
                EffectName(app.store.me?.displayName() ?: "Your name", scheme.primary, MaterialTheme.typography.headlineSmall, mine = true, effect = Effects.name)
                Text(Effects.name.hint, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (e in Effects.Name.entries) FilterChip(selected = e == Effects.name, onClick = { Effects.name = e; Effects.save(this@SettingsActivity) },
                        label = { Text(e.label) }, leadingIcon = if (e == Effects.name) ({ Sym(R.drawable.mi_check, size = 18.dp) }) else null,
                        modifier = Modifier.testTag("fx_name_" + e.name))
                }
            }
            SwitchRow(GroupPosition.Last, "On everyone's names", "Off: only your own name gets the effect. Only you see it either way.",
                R.drawable.mi_group, Effects.nameEveryone) { Effects.nameEveryone = it; Effects.save(this@SettingsActivity) }

            SectionHeader("Messages")
            var compact by remember { mutableStateOf(prefs.compact()) }
            var avatars by remember { mutableStateOf(prefs.dmAvatars()) }
            SwitchRow(GroupPosition.First, "Compact mode", "Fits more messages on screen: no profile pictures in chats, tighter rows.",
                R.drawable.mi_format_size, compact, modifier = Modifier.testTag("switch:Compact mode")) { compact = it; prefs.setCompact(it) }
            SwitchRow(GroupPosition.Middle, "Show profile pictures", "In the DM list and in chats.", R.drawable.mi_account_circle, avatars,
                modifier = Modifier.testTag("switch:Show profile pictures")) { avatars = it; prefs.setDmAvatars(it) }
            var inApp by remember { mutableStateOf(prefs.sp().getBoolean("in_app_browser", true)) }
            SwitchRow(GroupPosition.Last, "Open links in 12Cord", "Web links open in 12Cord's own browser instead of another app.", R.drawable.mi_language, inApp,
                modifier = Modifier.testTag("switch:in_app_browser")) { inApp = it; prefs.sp().edit().putBoolean("in_app_browser", it).apply() }

            SectionHeader("Text")
            Group(GroupPosition.Single) {
                Text("Text size", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(12.dp))
                val sizes = listOf(85, 100, 115, 130)
                Connected(listOf("S" to 0, "M" to 0, "L" to 0, "XL" to 0), sizes.indexOf(prefs.textScale()).coerceAtLeast(1), "text") {
                    if (sizes[it] != prefs.textScale()) { prefs.setTextScale(sizes[it]); restartScreens() }
                }
            }
            Text("Text size applies to the whole app and reopens it.", style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant, modifier = Modifier.padding(start = 8.dp, top = 8.dp))
        }
    }

    /** Connected toggle buttons (Material 3 Expressive button group). */
    @Composable
    private fun Connected(options: List<Pair<String, Int>>, selected: Int, tag: String, onSelect: (Int) -> Unit) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            options.forEachIndexed { i, (label, icon) ->
                ToggleButton(
                    checked = i == selected,
                    onCheckedChange = { onSelect(i) },
                    modifier = Modifier.weight(1f).testTag(tag + "_" + i),
                    shapes = when (i) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                ) {
                    if (icon != 0) { Sym(icon, size = 18.dp); Spacer(Modifier.width(6.dp)) }
                    Text(label, maxLines = 1)
                }
            }
        }
    }

    /** A seed color: a circle that morphs into a cookie when it's the one in use. */
    @Composable
    private fun Swatch(color: Int, on: Boolean, onClick: () -> Unit) {
        val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
        val p by animateFloatAsState(if (on) 1f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "swatch")
        val ring by animateColorAsState(if (on) MaterialTheme.colorScheme.onSurface else Color.Transparent, label = "ring")
        Box(Modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick).testTag("seed_" + Integer.toHexString(color)),
            contentAlignment = Alignment.Center) {
            Box(Modifier.size(44.dp).clip(MorphShape(morph, p, p * 30f)).background(Color(color))
                .border(2.dp, ring, MorphShape(morph, p, p * 30f)), contentAlignment = Alignment.Center) {
                if (on) Sym(R.drawable.mi_check, tint = Color.White, size = 20.dp)
            }
        }
    }

    /** A little chat drawn in the current colors, so changes show right away. */
    @Composable
    private fun Preview() {
        val scheme = MaterialTheme.colorScheme
        Surface(color = scheme.surfaceContainerLow, shape = RoundedCornerShape(28.dp), modifier = Modifier.fillMaxWidth().testTag("theme_preview")) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(32.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(scheme.secondaryContainer),
                        contentAlignment = Alignment.Center) { Sym(R.drawable.mi_tag, tint = scheme.onSecondaryContainer, size = 18.dp) }
                    Spacer(Modifier.width(10.dp))
                    Text("general", style = MaterialTheme.typography.titleMediumEmphasized)
                }
                Bubble("Wumpus", "Has anyone tried the new colors?", scheme.tertiary, false)
                Bubble("You", "Yes! Material You looks great 🎨", scheme.primary, true)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(color = scheme.primaryContainer, shape = RoundedCornerShape(12.dp)) {
                        Text("👍 3", Modifier.padding(horizontal = 10.dp, vertical = 4.dp), color = scheme.onPrimaryContainer)
                    }
                    Surface(color = scheme.surfaceContainerHigh, shape = RoundedCornerShape(50)) {
                        Text("❤️ 1", Modifier.padding(horizontal = 10.dp, vertical = 4.dp))
                    }
                }
                Surface(color = scheme.surfaceContainerHigh, shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 16.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Message #general", color = scheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                        Box(Modifier.size(36.dp).clip(CircleShape).background(scheme.primary), contentAlignment = Alignment.Center) {
                            Sym(R.drawable.mi_send, tint = scheme.onPrimary, size = 18.dp)
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun Bubble(name: String, text: String, color: Color, mine: Boolean) {
        Row {
            Box(Modifier.size(32.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
                Text(name.take(1), color = MaterialTheme.colorScheme.surface, style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(name, style = MaterialTheme.typography.labelLarge, color = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                Text(text, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }

    // =========================================================================================
    // helpers
    // =========================================================================================

    private fun confirmLogout() {
        confirm("Log out?", "This removes this account's token and saved data from this phone" +
            (if (app.accounts().size > 1) " and switches to your next account." else ".") +
            " (The token stays valid on Discord's side; change your password to revoke it everywhere.)", "Log out", danger = true,
            icon = R.drawable.mi_logout) {
            val still = app.logout()
            startActivity(Intent(this, if (still) MainActivity::class.java else LoginActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK))
            finish()
        }
    }

    /** Text size applies when a screen is created: rebuild the open ones. */
    @Suppress("DEPRECATION")
    private fun restartScreens() {
        val main = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        startActivities(arrayOf(main, page(this, APPEARANCE)))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    data class Category(val id: String, @param:DrawableRes val icon: Int, val title: String, val summary: String)

    companion object {
        const val EXTRA_PAGE = "page"
        const val ACCOUNT = "account"
        const val PRIVACY = "privacy"
        const val APPEARANCE = "appearance"
        const val CHAT = "chat"
        const val NOTIFICATIONS = "notifications"
        const val VOICE = "voice"
        const val DATA = "data"
        const val ADVANCED = "advanced"
        const val ABOUT = "about"
        const val CUSTOM_THEME = "custom_theme"

        @JvmStatic
        fun page(c: Context, page: String?): Intent = Intent(c, SettingsActivity::class.java).putExtra(EXTRA_PAGE, page)

        @JvmStatic
        fun categoryList(c: Context): List<Category> {
            val who = com.fivecord.App.get(c).store.me?.displayName() ?: "Account"
            return listOf(
                Category(ACCOUNT, R.drawable.mi_manage_accounts, "My Account", "$who · switch, add or log out"),
                Category(PRIVACY, R.drawable.mi_security, "Privacy & Safety", "Blocked users, DMs, friend requests"),
                Category(APPEARANCE, R.drawable.mi_palette, "Appearance", "Material You, colors, dark mode, text size"),
                Category(CHAT, R.drawable.mi_chat, "Chat", "GIFs, swipe to reply, reply mentions, typing"),
                Category(NOTIFICATIONS, R.drawable.mi_notifications, "Notifications", "Background checks, quiet hours, keywords"),
                Category(VOICE, R.drawable.mi_headset, "Voice & Video", "Noise suppression, speakerphone"),
                Category(DATA, R.drawable.mi_storage, "Data & Storage", "Data saver, image previews, caches"),
                Category(ADVANCED, R.drawable.mi_tune, "Advanced", "Developer mode, gateway options"),
                Category(ABOUT, R.drawable.mi_info, "About & Updates", "Version " + BuildConfig.VERSION_NAME),
            )
        }

        @JvmStatic
        fun normalizeKeywords(raw: String): String =
            raw.split(Regex("[,\\n]")).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(", ")

        @JvmStatic
        fun hm(minutes: Int): String = String.format(Locale.US, "%02d:%02d", minutes / 60, minutes % 60)

        /** Switches in the remaining View screens follow the theme's accent. */
        @JvmStatic
        fun tintSwitch(sw: Switch) {
            val p = Palette.get()
            val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
            val off = if (p.light) 0xFFF1F1F1.toInt() else 0xFFB9BBBE.toInt()
            sw.thumbDrawable?.setTintList(android.content.res.ColorStateList(states, intArrayOf(p.accent, off)))
            sw.trackDrawable?.setTintList(android.content.res.ColorStateList(states,
                intArrayOf(Palette.alpha(p.accent, 0x80), if (p.light) 0x42000000 else 0x4DFFFFFF)))
        }

        private fun treeSize(f: File?): Long {
            if (f == null || !f.exists()) return 0
            if (f.isFile) return f.length()
            return f.listFiles()?.sumOf { treeSize(it) } ?: 0
        }

        private fun sizeOf(f: File): String = MessageExtras.size(treeSize(f))

        private fun deleteTree(f: File?) {
            if (f == null || !f.exists()) return
            f.listFiles()?.forEach { deleteTree(it) }
            f.delete()
        }
    }
}
