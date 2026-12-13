@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)

package com.fivecord.ui

import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.animateFloatingActionButton
import androidx.compose.material3.ripple
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import com.fivecord.App
import com.fivecord.R
import com.fivecord.Store
import com.fivecord.model.Channel
import com.fivecord.model.Guild
import com.fivecord.model.User
import com.fivecord.ui.kit.Avatar
import com.fivecord.ui.kit.CategoryRow
import com.fivecord.ui.kit.CategoryShapes
import com.fivecord.ui.kit.CountBadge
import com.fivecord.ui.kit.EmptyState
import com.fivecord.ui.kit.Group
import com.fivecord.ui.kit.GroupGap
import com.fivecord.ui.kit.GroupPosition
import com.fivecord.ui.kit.Initials
import com.fivecord.ui.kit.Loading
import com.fivecord.ui.kit.MorphShape
import com.fivecord.ui.kit.NetImage
import com.fivecord.ui.kit.SectionHeader
import com.fivecord.ui.kit.SheetHost
import com.fivecord.ui.kit.SheetItem
import com.fivecord.ui.kit.ActionSheet
import com.fivecord.ui.kit.GlassTabBar
import com.fivecord.ui.kit.glassWallpaper
import com.kyant.backdrop.backdrops.layerBackdrop
import com.fivecord.ui.kit.LocalGlass
import com.fivecord.ui.kit.glassOn
import androidx.compose.foundation.border
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.unit.Dp
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.TwelveActivity
import com.fivecord.ui.kit.positionOf
import com.fivecord.ui.kit.rememberEntrance
import com.fivecord.ui.kit.rememberFilled
import com.fivecord.ui.kit.rememberNetBitmap
import com.fivecord.ui.kit.rememberSheetHost
import com.fivecord.ui.kit.rememberStoreTick
import com.fivecord.ui.kit.springIn
import com.fivecord.ui.theme.StatusColors
import com.fivecord.update.Updater
import com.fivecord.util.SystemPerms

private enum class Tab(val label: String, @param:DrawableRes val icon: Int) {
    Home("Home", R.drawable.mi_home),
    Inbox("Inbox", R.drawable.mi_inbox),
    You("You", R.drawable.mi_account_circle),
}

/** "Server" picked in the rail that means the direct messages list. */
private const val DMS = "@me"

/**
 * Home (servers and direct messages side by side: the rail, then the DM list or a server's
 * channels), Inbox and You, on a Material 3 Expressive navigation bar (a floating glass bar in
 * liquid glass mode). You's icon is your profile picture with your status.
 */
class MainActivity : TwelveActivity() {
    private val sheet = SheetHost()
    private var selectedGuild by mutableStateOf<String?>(null)
    private var tab by mutableStateOf(Tab.Home)
    private var suggestSetup by mutableStateOf(false)

    override fun beforeContent(savedInstanceState: Bundle?): Boolean {
        if (!app.loggedIn()) {
            // First install: setup (welcome, sign in, look, effects…); after that, straight to sign-in.
            val first = !com.fivecord.setup.SetupActivity.done(this)
            startActivity(Intent(this, if (first) com.fivecord.setup.SetupActivity::class.java else LoginActivity::class.java))
            finish()
            return false
        }
        // Updating from 1.0: suggest going through the new setup, once.
        val sp = getSharedPreferences("fivecord", MODE_PRIVATE)
        if (savedInstanceState == null && !com.fivecord.setup.SetupActivity.done(this) && !sp.getBoolean("setup_suggested", false)) {
            sp.edit().putBoolean("setup_suggested", true).apply()
            suggestSetup = true
        }
        selectedGuild = app.prefs.lastGuild() ?: DMS
        intent.getStringExtra(EXTRA_GUILD)?.let { selectedGuild = it; tab = Tab.Home }
        if (savedInstanceState == null && intent.getBooleanExtra(EXTRA_DMS, false)) { selectedGuild = DMS; tab = Tab.Home }
        app.connectIfLoggedIn()
        if (savedInstanceState == null) {
            SystemPerms.notifications(this, false) // Android 13+: ask once
            com.fivecord.update.UpdateNotice.onAppOpened(this)
            DocsActivity.showWhatsNewOnce(this)
        }
        return true
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == com.fivecord.update.Updater.ActionInstallStatus) { com.fivecord.update.Updater.onInstallStatus(this, intent); return }
        intent.getStringExtra(EXTRA_GUILD)?.let { selectGuild(it); tab = Tab.Home }
        if (intent.getBooleanExtra(EXTRA_DMS, false)) { selectGuild(DMS); tab = Tab.Home }
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) app.images.trim()
    }

    private fun selectGuild(id: String?) {
        selectedGuild = id
        app.prefs.setLastGuild(id)
    }

    override val glassHome get() = true

    @Composable
    override fun Content() {
        val tick = rememberStoreTick()
        val backdrop = LocalGlass.current
        val glassBar = backdrop != null && com.fivecord.ui.theme.ThemeSettings.current.glassTabBar
        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets(0),
            bottomBar = { if (!glassBar) NavBar(tick) },
        ) { padding ->
            BackHandler(tab != Tab.Home) { tab = Tab.Home }
            val motion = MaterialTheme.motionScheme
            // The glass tab bar bends the page itself (and the shapes behind it, when the page is glass too).
            val pageBackdrop = com.kyant.backdrop.backdrops.rememberLayerBackdrop()
            val pageLayer = if (glassBar) Modifier.layerBackdrop(pageBackdrop)
                .background(com.fivecord.ui.kit.LocalGlassBase.current)
                .then(if (glassOn) Modifier.glassWallpaper() else Modifier) else Modifier
            Box(Modifier.fillMaxSize()) {
            androidx.compose.animation.AnimatedContent(
                targetState = tab,
                modifier = Modifier.fillMaxSize().then(pageLayer).padding(bottom = padding.calculateBottomPadding()),
                transitionSpec = {
                    // Fade through: the new tab rises in slightly smaller, nudged toward the side it came from.
                    val forward = targetState.ordinal > initialState.ordinal
                    (fadeIn(motion.defaultEffectsSpec()) + scaleIn(motion.defaultSpatialSpec(), initialScale = 0.94f) +
                        slideInHorizontally(motion.defaultSpatialSpec()) { w -> if (forward) w / 14 else -w / 14 })
                        .togetherWith(fadeOut(motion.fastEffectsSpec()) + scaleOut(motion.fastSpatialSpec(), targetScale = 0.97f))
                },
                label = "tab",
            ) { t ->
                CompositionLocalProvider(LocalBottomSpace provides if (glassBar) 96.dp else 0.dp) {
                    when (t) {
                        Tab.Home -> HomeTab(tick)
                        Tab.Inbox -> InboxTab(tick)
                        Tab.You -> YouTab(tick)
                    }
                }
            }
            // Liquid glass: the tab bar floats over the page as a capsule of glass.
            if (glassBar) GlassTabBar(pageBackdrop, Tab.entries.size, tab.ordinal, { tab = Tab.entries[it] },
                Modifier.align(Alignment.BottomCenter)) { i, selected -> TabIcon(Tab.entries[i], selected, tick, withLabel = true) }
            }
        }
        ActionSheet(sheet)
        com.fivecord.update.UpdatePopup()
        if (suggestSetup) androidx.compose.material3.AlertDialog(
            onDismissRequest = { suggestSetup = false },
            icon = { Sym(R.drawable.mi_celebration) },
            title = { Text("Welcome to 12Cord 2.0") },
            text = { Text("Home now holds your servers and DMs, and there's liquid glass, chat effects, widgets and usage stats. " +
                "Go through setup to pick what you like? You can find it any time in You → Setup.") },
            confirmButton = { androidx.compose.material3.Button(onClick = {
                suggestSetup = false; startActivity(Intent(this, com.fivecord.setup.SetupActivity::class.java))
            }) { Text("Go through setup") } },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { suggestSetup = false; com.fivecord.setup.SetupActivity.markDone(this) }) { Text("Not now") } },
        )
    }

    @Composable
    private fun NavBar(tick: Int) {
        ShortNavigationBar {
            Tab.entries.forEach { t ->
                val selected = t == tab
                ShortNavigationBarItem(
                    selected = selected,
                    onClick = { tab = t },
                    modifier = Modifier.testTag("tab_" + t.name.lowercase()),
                    icon = { TabIcon(t, selected, tick, withLabel = false) },
                    label = { Text(t.label) },
                )
            }
        }
    }

    /** A tab's icon: filled when picked (with a springy pop), outlined otherwise; You is your picture and status. */
    @Composable
    private fun TabIcon(t: Tab, selected: Boolean, tick: Int, withLabel: Boolean) {
        val pop = remember { Animatable(1f) }
        LaunchedEffect(selected) {
            if (selected) {
                pop.snapTo(0.78f)
                pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = 500f))
            }
        }
        val badge = remember(tick, t) { tabBadge(t) }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }) {
                if (t == Tab.You) {
                    val store = app.store
                    val me = store.me
                    val status = if (store.myStatus == "invisible") "offline" else store.myStatus
                    Box(Modifier.size(28.dp).then(if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.primary, CircleShape) else Modifier)
                        .padding(if (selected) 2.dp else 0.dp)) {
                        Avatar(me?.avatarOrDefault(64), size = if (selected) 24.dp else 28.dp, fallback = me?.displayName(), status = status)
                    }
                } else {
                    Icon(painterResource(if (selected) rememberFilled(t.icon) else t.icon), null,
                        tint = if (withLabel && selected) MaterialTheme.colorScheme.primary else androidx.compose.material3.LocalContentColor.current)
                }
                if (badge > 0) CountBadge(badge, Modifier.align(Alignment.TopEnd).offset(10.dp, (-6).dp))
            }
            if (withLabel) Text(t.label, style = MaterialTheme.typography.labelMedium,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    private fun tabBadge(t: Tab): Int {
        val store = app.store
        return when (t) {
            Tab.Home -> store.privateUnreadCount()
            Tab.Inbox -> store.incomingRequests() + store.messageRequests(false).size
            else -> 0
        }
    }

    // =========================================================================================
    // Servers
    // =========================================================================================

    @Composable
    private fun HomeTab(tick: Int) {
        val store = app.store
        val g = remember(tick, selectedGuild) { if (selectedGuild == DMS) null else store.guild(selectedGuild) }
        Row(Modifier.fillMaxSize().statusBarsPadding()) {
            ServerRail(tick)
            Box(Modifier.weight(1f).fillMaxHeight()) {
                when {
                    selectedGuild == DMS || selectedGuild == null -> MessagesTab(tick)
                    g != null -> ChannelPane(g, tick)
                    !store.ready -> Column {
                        ConnectionBanner(tick)
                        Loading(Modifier.padding(top = 80.dp))
                    }
                    else -> EmptyState(
                        R.drawable.mi_dns, "No servers yet", "Join a server with an invite link, or start your own.",
                        Modifier.padding(top = 60.dp),
                    ) { FilledTonalButton(onClick = { Actions.addServer(this@MainActivity) }) { Text("Add a server") } }
                }
            }
        }
    }

    /** One row of the server rail: a server, a folder, or a server inside an open folder. */
    private class RailRow(val guild: Guild? = null, val folder: Store.Folder? = null, val inFolder: Store.Folder? = null)

    private fun railRows(): List<RailRow> {
        val store = app.store
        val rows = ArrayList<RailRow>()
        val open = app.prefs.openFolders()
        val placed = HashSet<String>()
        val foldered = HashSet<String>()
        for (f in store.folders) if (f.isFolder()) foldered.addAll(f.guildIds)
        for (g in store.guilds) {
            if (g.id in placed) continue
            val f = if (g.id in foldered) store.folderOf(g.id) else null
            if (f == null) {
                rows.add(RailRow(guild = g)); placed.add(g.id); continue
            }
            rows.add(RailRow(folder = f))
            val isOpen = f.id in open
            for (id in f.guildIds) {
                val x = store.guild(id) ?: continue
                if (id in placed) continue
                placed.add(id)
                if (isOpen) rows.add(RailRow(guild = x, inFolder = f))
            }
        }
        return rows
    }

    @Composable
    private fun ServerRail(tick: Int) {
        var foldersTick by remember { mutableStateOf(0) }
        val rows = remember(tick, foldersTick) { railRows() }
        val entrance = rememberEntrance()
        LazyColumn(
            Modifier.width(80.dp).fillMaxHeight().background(MaterialTheme.colorScheme.surfaceContainerLow)
                .testTag("server_rail"),
            contentPadding = PaddingValues(top = 12.dp, bottom = 12.dp + LocalBottomSpace.current),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            item(key = "dms") { DmTile(tick) }
            item(key = "divider") {
                Box(Modifier.width(32.dp).height(2.dp).clip(CircleShape).background(MaterialTheme.colorScheme.outlineVariant))
            }
            itemsIndexed(rows, key = { _, r -> r.folder?.let { "f" + it.id } ?: ("g" + r.guild!!.id) }) { i, r ->
                Box(Modifier.springIn(entrance, i)) {
                    if (r.folder != null) FolderTile(r.folder) {
                        val s = app.prefs.openFolders()
                        if (!s.remove(r.folder.id)) s.add(r.folder.id)
                        app.prefs.setOpenFolders(s)
                        foldersTick++
                    } else GuildTile(r.guild!!, r.inFolder)
                }
            }
            item {
                RailButton(R.drawable.mi_add, "Add a server", "add_server") { Actions.addServer(this@MainActivity) }
            }
            item {
                RailButton(R.drawable.mi_explore, "Discover", "discover") { ServerActivity.open(this@MainActivity, ServerActivity.DISCOVER, null) }
            }
        }
    }

    /** Server tile: a circle that morphs into a rounded square when picked, with Discord's side pill. */
    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun GuildTile(g: Guild, inFolder: Store.Folder?) {
        val store = app.store
        val selected = g.id == selectedGuild
        val mentions = store.guildMentions(g)
        val unread = store.guildUnread(g)
        val motion = MaterialTheme.motionScheme
        val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Square) }
        val progress by animateFloatAsState(if (selected) 1f else 0f, motion.defaultSpatialSpec(), label = "tile")
        val interaction = remember { MutableInteractionSource() }
        val pressed by interaction.collectIsPressedAsState()
        val scale by animateFloatAsState(if (pressed) 0.9f else 1f, motion.fastSpatialSpec(), label = "press")
        val pill by animateDpAsState(if (selected) 36.dp else if (unread) 10.dp else 0.dp, motion.defaultSpatialSpec(), label = "pill")
        val folderTint = inFolder?.let { Color(if (it.color != 0) it.color else MaterialTheme.colorScheme.primary.value.toLong().toInt()) }
        Box(Modifier.width(80.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.align(Alignment.CenterStart).width(4.dp).height(pill)
                .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(MaterialTheme.colorScheme.onSurface))
            val shape = MorphShape(morph, progress)
            Box(
                Modifier.size(52.dp).graphicsLayer { scaleX = scale; scaleY = scale; alpha = if (g.unavailable) 0.4f else 1f }
                    .clip(shape)
                    .background(if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest)
                    .combinedClickable(
                        interactionSource = interaction, indication = ripple(),
                        onClick = { selectGuild(g.id) }, onLongClick = { guildMenu(g) },
                    )
                    .semantics { contentDescription = g.name ?: "Server" }
                    .testTag("guild_" + g.id),
                contentAlignment = Alignment.Center,
            ) {
                val bmp = rememberNetBitmap(g.iconUrl(128), with(LocalDensity.current) { 52.dp.roundToPx() })
                if (bmp != null) Image(bmp.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                else Initials(g.initials(), 52.dp)
            }
            if (mentions > 0) CountBadge(mentions, Modifier.align(Alignment.BottomEnd).padding(end = 10.dp))
            if (folderTint != null) Box(Modifier.align(Alignment.CenterEnd).width(3.dp).height(28.dp).clip(CircleShape)
                .background(folderTint.copy(alpha = 0.6f)))
        }
    }

    /** The top of the rail: direct messages, a speech bubble in a morphing tile, with the unread count. */
    @Composable
    private fun DmTile(tick: Int) {
        val selected = selectedGuild == DMS || selectedGuild == null
        val unread = remember(tick) { app.store.privateUnreadCount() }
        val motion = MaterialTheme.motionScheme
        val morph = remember { Morph(MaterialShapes.Circle, MaterialShapes.Cookie9Sided) }
        val progress by animateFloatAsState(if (selected) 1f else 0f, motion.defaultSpatialSpec(), label = "dmTile")
        val pill by animateDpAsState(if (selected) 36.dp else 0.dp, motion.defaultSpatialSpec(), label = "dmPill")
        Box(Modifier.width(80.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.align(Alignment.CenterStart).width(4.dp).height(pill)
                .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(MaterialTheme.colorScheme.onSurface))
            Surface(
                onClick = { selectGuild(DMS) },
                shape = MorphShape(morph, progress, progress * 30f),
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(52.dp).semantics { contentDescription = "Direct messages" }.testTag("rail_dms"),
            ) { Box(contentAlignment = Alignment.Center) { Sym(R.drawable.mi_chat_bubble, size = 26.dp, filled = selected) } }
            if (unread > 0) CountBadge(unread, Modifier.align(Alignment.BottomEnd).padding(end = 10.dp))
        }
    }

    @Composable
    private fun FolderTile(f: Store.Folder, onToggle: () -> Unit) {
        val store = app.store
        val open = f.id in app.prefs.openFolders()
        val color = if (f.color != 0) Color(f.color) else MaterialTheme.colorScheme.primary
        var mentions = 0
        var unread = false
        val icons = ArrayList<Guild>()
        for (id in f.guildIds) {
            val x = store.guild(id) ?: continue
            mentions += store.guildMentions(x)
            unread = unread or store.guildUnread(x)
            if (icons.size < 4) icons.add(x)
        }
        val rotate by animateFloatAsState(if (open) 0f else 0f, label = "fold")
        Box(Modifier.width(80.dp), contentAlignment = Alignment.Center) {
            Box(
                Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)).background(color.copy(alpha = if (open) 0.25f else 0.4f))
                    .combinedClickable(onClick = onToggle, onLongClick = { folderMenu(f) })
                    .semantics { contentDescription = "Folder " + folderName(f) }
                    .testTag("folder_" + f.id)
                    .graphicsLayer { rotationZ = rotate },
                contentAlignment = Alignment.Center,
            ) {
                if (open) Sym(R.drawable.mi_folder_open, tint = color, size = 26.dp)
                else Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    icons.chunked(2).forEach { pair ->
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            pair.forEach { x -> NetImage(x.iconUrl(64), size = 18.dp, shape = CircleShape) { } }
                        }
                    }
                }
            }
            if (!open && mentions > 0) CountBadge(mentions, Modifier.align(Alignment.BottomEnd).padding(end = 10.dp))
            if (!open && unread) Box(Modifier.align(Alignment.CenterStart).width(4.dp).height(10.dp)
                .clip(RoundedCornerShape(topEnd = 4.dp, bottomEnd = 4.dp)).background(MaterialTheme.colorScheme.onSurface))
        }
    }

    @Composable
    private fun RailButton(@DrawableRes icon: Int, label: String, tag: String, onClick: () -> Unit) {
        Surface(
            onClick = onClick,
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(52.dp).semantics { contentDescription = label }.testTag(tag),
        ) { Box(contentAlignment = Alignment.Center) { Sym(icon, size = 26.dp) } }
    }

    /** "Gaming" or, for a folder without a name, its first servers' names (as Discord does). */
    fun folderName(f: Store.Folder): String {
        if (!f.name.isNullOrBlank()) return f.name
        val names = f.guildIds.mapNotNull { app.store.guild(it)?.name }
        return names.joinToString(", ").take(40).ifEmpty { "Folder" }
    }

    // ---- channels -------------------------------------------------------------------------

    /** A row in the channel pane. */
    private sealed class CRow {
        class Category(val c: Channel, val folded: Boolean) : CRow()
        class Chan(val c: Channel, val position: GroupPosition, val voice: List<VoiceUser>) : CRow()
    }

    private class VoiceUser(val id: String, val name: String, val avatar: String?, val muted: Boolean, val deaf: Boolean,
                            val live: Boolean, val video: Boolean)

    private fun channelRows(g: Guild): List<CRow> {
        val store = app.store
        if (g.myRoles == null && store.me != null && store.me.id != g.ownerId) {
            // we don't know our roles here yet -> ask (channels shown unfiltered meanwhile)
            app.gateway.requestMembers(g.id, listOf(store.me.id))
        }
        var rows: List<Channel> = if (g.unavailable) emptyList() else store.channelRows(g)
        rows = filterHidden(g, rows)
        val folded = app.prefs.collapsed()
        val out = ArrayList<CRow>()
        // split into runs: a category header, then its channels as one group
        var run = ArrayList<Channel>()
        var inFolded = false
        val unknown = ArrayList<String>()
        fun flush() {
            run.forEachIndexed { i, c -> out.add(CRow.Chan(c, positionOf(i, run.size), voiceUsers(g, c, unknown))) }
            run = ArrayList()
        }
        for (c in rows) {
            if (c.type == Channel.GUILD_CATEGORY) {
                flush()
                inFolded = c.id in folded
                out.add(CRow.Category(c, inFolded))
                continue
            }
            // folded categories keep only their unread / mentioned / occupied channels, like Discord
            if (!inFolded || (!c.muted && c.isUnread) || c.mentionCount > 0 || (c.isVoice && g.voiceIn(c.id).isNotEmpty())) run.add(c)
        }
        flush()
        if (unknown.isNotEmpty()) app.gateway.requestMembers(g.id, unknown)
        return out
    }

    private fun voiceUsers(g: Guild, c: Channel, unknown: MutableList<String>): List<VoiceUser> {
        if (!c.isVoice) return emptyList()
        val store = app.store
        return g.voiceIn(c.id).map { v ->
            val u: User? = v.user ?: store.knownUser(v.userId)
            val mem = store.member(g.id, v.userId)
            if (u == null && mem == null) unknown.add(v.userId)
            VoiceUser(v.userId, mem?.nick ?: v.nick ?: u?.displayName() ?: "Someone", u?.avatarOrDefault(64), v.mute, v.deaf, v.stream, v.video)
        }
    }

    /**
     * "Hide muted channels" and opt-in channels (Browse channels with "Show all channels" off):
     * drop those rows, but never one with a mention for me, and drop categories left empty.
     */
    private fun filterHidden(g: Guild, rows: List<Channel>): List<Channel> {
        val store = app.store
        val ns = store.notifySettings(g.id)
        val optIn = ServerActivity.optInOn(ns)
        if (!ns.hideMutedChannels && !optIn) return rows
        val out = ArrayList<Channel>()
        var cat: Channel? = null
        for (c in rows) {
            if (c.type == Channel.GUILD_CATEGORY) { cat = c; continue }
            var keep = c.mentionCount > 0
            if (!keep) {
                val hiddenMuted = ns.hideMutedChannels && c.muted
                val parent = c.parentId?.let { store.channel(it) }
                val notFollowed = optIn && !c.isThread && !ServerActivity.following(ns, c) &&
                    !(c.parentId != null && ServerActivity.following(ns, parent ?: c))
                keep = !hiddenMuted && !notFollowed
                if (c.isThread) keep = !hiddenMuted
            }
            if (!keep) continue
            if (cat != null && c.parentId != null && c.parentId == cat.id) { out.add(cat); cat = null }
            out.add(c)
        }
        return out
    }

    @Composable
    private fun ChannelPane(g: Guild, tick: Int) {
        var foldTick by remember { mutableStateOf(0) }
        val rows = remember(tick, g.id, foldTick) { channelRows(g) }
        val entrance = rememberEntrance()
        LazyColumn(
            Modifier.fillMaxSize().testTag("channels"),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp + LocalBottomSpace.current),
            verticalArrangement = Arrangement.spacedBy(GroupGap),
        ) {
            item(key = "header") { ServerHeader(g) }
            item(key = "banner") { ConnectionBanner(tick) }
            if (rows.isEmpty()) item(key = "empty") {
                EmptyState(
                    R.drawable.mi_tag,
                    if (g.unavailable) "Server unavailable" else "No channels",
                    if (g.unavailable) "This server is temporarily unavailable." else "There are no text channels you can see.",
                )
            }
            itemsIndexed(rows, key = { _, r -> if (r is CRow.Category) "cat" + r.c.id else "ch" + (r as CRow.Chan).c.id }) { i, r ->
                Box(Modifier.springIn(entrance, i).animateItem()) {
                    when (r) {
                        is CRow.Category -> CategoryHeader(r) {
                            val s = app.prefs.collapsed()
                            if (!s.remove(r.c.id)) s.add(r.c.id)
                            app.prefs.setCollapsed(s)
                            foldTick++
                        }
                        is CRow.Chan -> ChannelRow(g, r)
                    }
                }
            }
        }
    }

    @Composable
    private fun ServerHeader(g: Guild) {
        val banner = g.bannerUrl(600)
        Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp)) {
            if (banner != null) {
                NetImage(banner, Modifier.fillMaxWidth().height(110.dp), size = 600.dp,
                    shape = RoundedCornerShape(28.dp))
                Spacer(Modifier.height(12.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(g.name ?: "", style = MaterialTheme.typography.headlineSmallEmphasized, maxLines = 2,
                        overflow = TextOverflow.Ellipsis)
                    val counts = app.store.countsText(g.id, null)
                    if (!counts.isNullOrEmpty()) Text(counts, style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { Switcher.open(this@MainActivity) }) { Sym(R.drawable.mi_search) }
                IconButton(onClick = { guildMenu(g) }, modifier = Modifier.testTag("server_menu")) { Sym(R.drawable.mi_more_vert) }
            }
        }
    }

    @Composable
    private fun CategoryHeader(r: CRow.Category, onToggle: () -> Unit) {
        val rot by animateFloatAsState(if (r.folded) -90f else 0f, MaterialTheme.motionScheme.defaultSpatialSpec(), label = "chev")
        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp).clip(RoundedCornerShape(12.dp))
                .combinedClickable(onClick = onToggle, onLongClick = { channelMenu(r.c) })
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(r.c.name ?: "", style = MaterialTheme.typography.titleSmallEmphasized, color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f))
            Sym(R.drawable.mi_keyboard_arrow_down, tint = MaterialTheme.colorScheme.primary, size = 20.dp,
                modifier = Modifier.graphicsLayer { rotationZ = rot })
        }
    }

    @Composable
    private fun ChannelRow(g: Guild, r: CRow.Chan) {
        val c = r.c
        val unread = c.isUnread && !c.muted
        val strong = unread || c.mentionCount > 0
        val icon = when {
            c.isThread -> R.drawable.mi_subdirectory_arrow_right
            c.isForum -> R.drawable.mi_forum
            c.type == Channel.GUILD_ANNOUNCEMENT -> R.drawable.mi_campaign
            c.type == Channel.GUILD_VOICE -> R.drawable.mi_volume_up
            c.type == Channel.GUILD_STAGE -> R.drawable.mi_mic
            else -> R.drawable.mi_tag
        }
        Group(
            r.position,
            Modifier.testTag("channel_" + c.id).graphicsLayer { alpha = if (c.muted) 0.55f else 1f },
            onClick = { openChannel(c) },
            onLongClick = { channelMenu(c) },
            padding = PaddingValues(start = if (c.isThread) 28.dp else 16.dp, end = 16.dp, top = 13.dp, bottom = 13.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Sym(if (strong) rememberFilled(icon) else icon, size = 20.dp,
                    tint = if (strong) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(14.dp))
                Text(
                    c.name ?: "", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                    style = if (strong) MaterialTheme.typography.bodyLargeEmphasized else MaterialTheme.typography.bodyLarge,
                    fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal,
                    color = if (strong) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (c.mentionCount > 0) CountBadge(c.mentionCount)
                else if (unread) Box(Modifier.size(8.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            }
            if (r.voice.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                r.voice.forEach { v ->
                    Row(
                        Modifier.fillMaxWidth().padding(start = 34.dp, top = 4.dp).testTag("voice_user_" + v.id),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(v.avatar, size = 24.dp, fallback = v.name)
                        Spacer(Modifier.width(10.dp))
                        Text(v.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f), maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        if (v.live) LiveChip()
                        if (v.video) Sym(R.drawable.mi_videocam, size = 16.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (v.deaf) Sym(R.drawable.mi_headset_off, size = 16.dp, tint = MaterialTheme.colorScheme.error)
                        else if (v.muted) Sym(R.drawable.mi_mic_off, size = 16.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }

    @Composable
    private fun LiveChip() {
        Text("LIVE", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onError,
            modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(6.dp)).background(MaterialTheme.colorScheme.error)
                .padding(horizontal = 6.dp, vertical = 1.dp))
    }

    private fun openChannel(c: Channel) {
        when {
            c.isVoice -> VoiceSheet.show(this, c)
            c.isForum -> ThreadsActivity.open(this, c)
            else -> ChatActivity.open(this, c)
        }
    }

    // =========================================================================================
    // Messages (DMs)
    // =========================================================================================

    @Composable
    private fun MessagesTab(tick: Int) {
        val store = app.store
        val dms = remember(tick) { store.privates.filter { !it.isRequest } }
        val requests = remember(tick) { store.messageRequests(false).size + store.messageRequests(true).size }
        val friendReqs = remember(tick) { store.incomingRequests() }
        val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        var fabOpen by rememberSaveable { mutableStateOf(false) }
        val entrance = rememberEntrance()
        Scaffold(
            Modifier.nestedScroll(scroll.nestedScrollConnection),
            containerColor = Color.Transparent,
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
            topBar = {
                LargeFlexibleTopAppBar(
                    windowInsets = androidx.compose.foundation.layout.WindowInsets(0),
                    title = { Text("Messages") },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
                    subtitle = { MyStatusLine(tick) },
                    actions = {
                        IconButton(onClick = { Switcher.open(this@MainActivity) }) { Sym(R.drawable.mi_search) }
                    },
                    scrollBehavior = scroll,
                )
            },
            floatingActionButton = {
                FloatingActionButtonMenu(
                    modifier = Modifier.padding(bottom = LocalBottomSpace.current),
                    expanded = fabOpen,
                    button = {
                        ToggleFloatingActionButton(
                            checked = fabOpen, onCheckedChange = { fabOpen = it },
                            modifier = Modifier.testTag("new_message").animateFloatingActionButton(true, Alignment.BottomEnd),
                        ) {
                            Icon(painterResource(if (checkedProgress > 0.5f) R.drawable.mi_close else R.drawable.mi_edit), null,
                                Modifier.animateIcon({ checkedProgress }))
                        }
                    },
                ) {
                    FloatingActionButtonMenuItem(onClick = { fabOpen = false; Actions.pickFriends(this@MainActivity, null) },
                        icon = { Sym(R.drawable.mi_group_add) }, text = { Text("New group") })
                    FloatingActionButtonMenuItem(onClick = { fabOpen = false; startActivity(Intent(this@MainActivity, FriendsActivity::class.java).putExtra("add", true)) },
                        icon = { Sym(R.drawable.mi_person_add) }, text = { Text("Add a friend") })
                    FloatingActionButtonMenuItem(onClick = { fabOpen = false; startActivity(Intent(this@MainActivity, FriendsActivity::class.java)) },
                        icon = { Sym(R.drawable.mi_group) }, text = { Text("Message a friend") })
                }
            },
        ) { pad ->
            LazyColumn(
                Modifier.fillMaxSize().testTag("dms"),
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = pad.calculateTopPadding(), bottom = 96.dp + LocalBottomSpace.current),
                verticalArrangement = Arrangement.spacedBy(GroupGap),
            ) {
                item(key = "banner") { ConnectionBanner(tick) }
                item(key = "friends") {
                    Group(GroupPosition.First, Modifier.springIn(entrance, 0).testTag("row_friends"),
                        onClick = { startActivity(Intent(this@MainActivity, FriendsActivity::class.java)) }) {
                        TopRow(R.drawable.mi_group, "Friends", friendReqs)
                    }
                }
                item(key = "requests") {
                    Group(GroupPosition.Last, Modifier.springIn(entrance, 1).testTag("row_requests"),
                        onClick = { MessageRequestsActivity.open(this@MainActivity) }) {
                        TopRow(R.drawable.mi_mail, "Message requests", store.messageRequests(false).size)
                    }
                }
                item(key = "dm_header") { SectionHeader("Direct messages") }
                if (dms.isEmpty()) item(key = "dm_empty") {
                    if (!store.ready) Loading() else EmptyState(R.drawable.mi_chat_bubble, "No direct messages yet",
                        "Message a friend to start talking.", shape = MaterialShapes.Clover4Leaf)
                }
                itemsIndexed(dms, key = { _, c -> c.id }) { i, c ->
                    Box(Modifier.springIn(entrance, i + 2).animateItem()) { DmRow(c, positionOf(i, dms.size)) }
                }
            }
        }
    }

    @Composable
    private fun TopRow(@DrawableRes icon: Int, title: String, count: Int) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            com.fivecord.ui.kit.ShapeIcon(icon, if (icon == R.drawable.mi_group) MaterialShapes.Cookie6Sided else MaterialShapes.Pill,
                size = 40.dp)
            Spacer(Modifier.width(16.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            CountBadge(count)
        }
    }

    @Composable
    private fun DmRow(c: Channel, position: GroupPosition) {
        val store = app.store
        val unread = c.isUnread && !c.muted
        val strong = unread || c.mentionCount > 0
        val dm = c.type == Channel.DM && c.recipients.isNotEmpty()
        val other = if (dm) c.recipients[0] else null
        val name = other?.shownName() ?: c.title()
        val sub = when {
            c.type == Channel.GROUP_DM -> "${c.recipients.size + 1} members"
            other != null -> store.activity(other.id)?.takeIf { store.presence(other.id) != "offline" }
                ?: (if (other.globalName != null) other.username else null)
            else -> null
        }
        Group(
            position,
            Modifier.testTag("dm_" + c.id).graphicsLayer { alpha = if (c.muted) 0.6f else 1f },
            onClick = { ChatActivity.open(this, c) },
            onLongClick = { channelMenu(c) },
            padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (app.prefs.dmAvatars()) {
                    val url = when {
                        other != null -> other.avatarOrDefault(128)
                        c.icon != null -> User.cdn + "/channel-icons/" + c.id + "/" + c.icon + ".png?size=128"
                        c.recipients.isNotEmpty() -> c.recipients[0].avatarOrDefault(128)
                        else -> null
                    }
                    Avatar(url, size = 48.dp, fallback = name,
                        status = other?.let { store.presence(it.id) }?.takeIf { it != "offline" },
                        shape = if (c.type == Channel.GROUP_DM) RoundedCornerShape(16.dp) else CircleShape)
                    Spacer(Modifier.width(14.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = if (strong) MaterialTheme.typography.titleMediumEmphasized else MaterialTheme.typography.titleMedium,
                        fontWeight = if (strong) FontWeight.Bold else FontWeight.Normal)
                    if (!sub.isNullOrEmpty()) Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (c.mentionCount > 0) CountBadge(c.mentionCount)
                else if (unread) Box(Modifier.size(10.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            }
        }
    }

    // =========================================================================================
    // Inbox
    // =========================================================================================

    @Composable
    private fun InboxTab(tick: Int) {
        val store = app.store
        val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        val friendReqs = remember(tick) { store.incomingRequests() }
        val msgReqs = remember(tick) { store.messageRequests(false).size }
        val spam = remember(tick) { store.messageRequests(true).size }
        Scaffold(
            Modifier.nestedScroll(scroll.nestedScrollConnection),
            containerColor = MaterialTheme.colorScheme.surface,
            topBar = { LargeFlexibleTopAppBar(title = { Text("Inbox") }, scrollBehavior = scroll) },
        ) { pad ->
            LazyColumn(
                Modifier.fillMaxSize().testTag("inbox"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 24.dp + LocalBottomSpace.current),
                verticalArrangement = Arrangement.spacedBy(GroupGap),
            ) {
                item { ConnectionBanner(tick) }
                val rows = listOf(
                    Triple(R.drawable.mi_alternate_email, "Mentions", "Messages that @mention you or your roles") to
                        { startActivity(Intent(this@MainActivity, MentionsActivity::class.java)) },
                    Triple(R.drawable.mi_person_add, "Friend requests",
                        if (friendReqs > 0) "$friendReqs waiting for you" else "No new friend requests") to
                        { startActivity(Intent(this@MainActivity, FriendsActivity::class.java).putExtra("tab", 2)) },
                    Triple(R.drawable.mi_mail, "Message requests",
                        when { msgReqs > 0 -> "$msgReqs from people you don't know"; spam > 0 -> "$spam marked as spam"; else -> "None right now" }) to
                        { MessageRequestsActivity.open(this@MainActivity) },
                    Triple(R.drawable.mi_schedule, "Reminders", "Messages you asked to be reminded about") to
                        { startActivity(Intent(this@MainActivity, SavedActivity::class.java)) },
                    Triple(R.drawable.mi_bookmark, "Bookmarks", "Messages you saved on this phone") to
                        { startActivity(Intent(this@MainActivity, BookmarksActivity::class.java)) },
                )
                item { SectionHeader("For you") }
                itemsIndexed(rows) { i, (info, open) ->
                    val (icon, title, sub) = info
                    CategoryRow(positionOf(i, rows.size), icon, CategoryShapes[i % CategoryShapes.size], title, sub, i,
                        Modifier.testTag("inbox_$i"), onClick = open)
                }
            }
        }
    }

    // =========================================================================================
    // You
    // =========================================================================================

    @Composable
    private fun YouTab(tick: Int) {
        val store = app.store
        val me = store.me
        val entrance = rememberEntrance()
        LazyColumn(
            Modifier.fillMaxSize().statusBarsPadding().testTag("you"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 24.dp + LocalBottomSpace.current),
            verticalArrangement = Arrangement.spacedBy(GroupGap),
        ) {
            item { ConnectionBanner(tick) }
            item { ProfileCard(me, tick) }
            item { SectionHeader("Your stuff") }
            val mine = listOf(
                Triple(R.drawable.mi_group, "Friends", "Online, all, pending and blocked") to
                    { startActivity(Intent(this@MainActivity, FriendsActivity::class.java)) },
                Triple(R.drawable.mi_bookmark, "Bookmarks", "Saved messages") to
                    { startActivity(Intent(this@MainActivity, BookmarksActivity::class.java)) },
                Triple(R.drawable.mi_schedule, "Reminders", "Remind me later") to
                    { startActivity(Intent(this@MainActivity, SavedActivity::class.java)) },
                Triple(R.drawable.mi_insights, "Your stats", "%,d messages · %s in calls · %s uploaded".format(
                    com.fivecord.stats.Stats.get(com.fivecord.stats.Stats.MESSAGES),
                    com.fivecord.stats.Stats.duration(com.fivecord.stats.Stats.get(com.fivecord.stats.Stats.CALL_MS)),
                    com.fivecord.stats.Stats.bytes(com.fivecord.stats.Stats.get(com.fivecord.stats.Stats.BYTES)))) to
                    { startActivity(Intent(this@MainActivity, com.fivecord.stats.StatsActivity::class.java)) },
                Triple(R.drawable.mi_rocket_launch, "Setup", "Go through 12Cord's setup again") to
                    { startActivity(Intent(this@MainActivity, com.fivecord.setup.SetupActivity::class.java)) },
            )
            itemsIndexed(mine) { i, (info, open) ->
                CategoryRow(positionOf(i, mine.size), info.first, CategoryShapes[(i + 3) % CategoryShapes.size], info.second,
                    info.third, i, onClick = open)
            }
            item { SectionHeader("Settings") }
            val pages = settingsCategories()
            itemsIndexed(pages) { i, p ->
                CategoryRow(positionOf(i, pages.size), p.icon, CategoryShapes[i % CategoryShapes.size], p.title, p.summary,
                    i + 3, Modifier.testTag("settings_" + p.id)) {
                    startActivity(SettingsActivity.page(this@MainActivity, p.id))
                }
            }
        }
    }

    @Composable
    private fun ProfileCard(me: User?, tick: Int) {
        val store = app.store
        val status = if (store.myStatus == "invisible") "offline" else store.myStatus
        val custom = Store.customStatusText(store.myCustomText, store.myCustomEmoji)
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) {
            Column(Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // the picture sits in a slowly turning cookie
                    val spin = remember { Animatable(0f) }
                    LaunchedEffect(Unit) { spin.animateTo(360f, androidx.compose.animation.core.tween(30000)) }
                    Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
                        Box(Modifier.size(84.dp).graphicsLayer { rotationZ = spin.value }.clip(MaterialShapes.Cookie12Sided.toShape())
                            .background(MaterialTheme.colorScheme.primary))
                        Avatar(me?.avatarOrDefault(256), size = 70.dp, fallback = me?.displayName(), status = status)
                    }
                    Spacer(Modifier.width(16.dp))
                    Column(Modifier.weight(1f)) {
                        Text(me?.displayName() ?: "You", style = MaterialTheme.typography.headlineSmallEmphasized, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        if (me != null) Text(me.username, style = MaterialTheme.typography.bodyMedium)
                        Spacer(Modifier.height(4.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(StatusColors.of(status)))
                            Spacer(Modifier.width(6.dp))
                            Text(custom ?: StatusSheet.label(store.myStatus), style = MaterialTheme.typography.bodyMedium, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    androidx.compose.material3.Button(onClick = { StatusSheet.show(this@MainActivity) },
                        modifier = Modifier.weight(1f).testTag("set_status"),
                        shape = ButtonGroupDefaults.connectedLeadingButtonShape) {
                        Sym(R.drawable.mi_mood, size = 18.dp); Spacer(Modifier.width(8.dp)); Text("Status")
                    }
                    androidx.compose.material3.Button(onClick = { startActivity(Intent(this@MainActivity, EditProfileActivity::class.java)) },
                        modifier = Modifier.weight(1f), shape = ButtonGroupDefaults.connectedTrailingButtonShape) {
                        Sym(R.drawable.mi_edit, size = 18.dp); Spacer(Modifier.width(8.dp)); Text("Edit profile")
                    }
                }
            }
        }
    }

    private class SettingsCategory(val id: String, @param:DrawableRes val icon: Int, val title: String, val summary: String)

    private fun settingsCategories(): List<SettingsCategory> {
        val who = app.store.me?.displayName() ?: "Account"
        return listOf(
            SettingsCategory(SettingsActivity.ACCOUNT, R.drawable.mi_manage_accounts, "My Account", "$who · switch, add or log out"),
            SettingsCategory(SettingsActivity.PRIVACY, R.drawable.mi_security, "Privacy & Safety", "Blocked users, DMs, friend requests"),
            SettingsCategory(SettingsActivity.APPEARANCE, R.drawable.mi_palette, "Appearance", "Material You, colors, dark mode, text size"),
            SettingsCategory(SettingsActivity.CHAT, R.drawable.mi_chat, "Chat", "GIFs, swipe to reply, reply mentions, typing"),
            SettingsCategory(SettingsActivity.NOTIFICATIONS, R.drawable.mi_notifications, "Notifications", "Background checks, quiet hours, keywords"),
            SettingsCategory(SettingsActivity.VOICE, R.drawable.mi_headset, "Voice & Video", "Noise suppression, speakerphone"),
            SettingsCategory(SettingsActivity.DATA, R.drawable.mi_storage, "Data & Storage", "Data saver, image previews, caches"),
            SettingsCategory(SettingsActivity.ADVANCED, R.drawable.mi_tune, "Advanced", "Developer mode, gateway options"),
            SettingsCategory(SettingsActivity.ABOUT, R.drawable.mi_info, "About & Updates", "Version " + com.fivecord.BuildConfig.VERSION_NAME),
        )
    }

    // =========================================================================================
    // shared
    // =========================================================================================

    @Composable
    private fun MyStatusLine(tick: Int) {
        val store = app.store
        val s = statusText(app)
        if (s != null) { Text(s); return }
        val me = store.me ?: return
        val custom = Store.customStatusText(store.myCustomText, store.myCustomEmoji)
        Text(custom ?: (me.username + " · " + StatusSheet.label(store.myStatus)), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }

    /** Offline / connecting: a tonal card at the top of each tab. */
    @Composable
    private fun ConnectionBanner(tick: Int) {
        val text = remember(tick) { statusText(app) }
        AnimatedVisibility(text != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("connection_banner"),
            ) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.LoadingIndicator(Modifier.size(28.dp))
                    Spacer(Modifier.width(12.dp))
                    Text(text ?: "", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }

    // ---- long-press menus ------------------------------------------------------------------

    private fun guildMenu(g: Guild) {
        val store = app.store
        val items = ArrayList<SheetItem>()
        items += SheetItem("Mark as read", R.drawable.mi_mark_chat_read)
        items += SheetItem("Invite people", R.drawable.mi_person_add)
        items += SheetItem("Server info", R.drawable.mi_info)
        items += SheetItem(if (g.muted) "Unmute server" else "Mute server", if (g.muted) R.drawable.mi_notifications else R.drawable.mi_notifications_off)
        items += SheetItem("Notification settings", R.drawable.mi_notifications)
        items += SheetItem("Events", R.drawable.mi_event)
        if (g.hasFeature("GUILD_ONBOARDING") || g.hasFeature("COMMUNITY")) items += SheetItem("Channels & Roles", R.drawable.mi_checklist)
        items += SheetItem("Browse channels", R.drawable.mi_list)
        items += SheetItem("Change nickname", R.drawable.mi_badge)
        if (AdminActivity.canAdmin(store, g)) items += SheetItem("Server settings", R.drawable.mi_admin_panel_settings)
        if (app.prefs.copyIds()) items += SheetItem("Copy server ID", R.drawable.mi_content_copy)
        if (store.me == null || store.me.id != g.ownerId) items += SheetItem("Leave server", R.drawable.mi_exit_to_app, danger = true)
        sheet.show(g.name, items, header = {
            Row(Modifier.padding(start = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                NetImage(g.iconUrl(128), size = 56.dp, shape = MaterialShapes.Cookie9Sided.toShape()) { Initials(g.initials(), 56.dp) }
            }
        }) { item ->
            when (item.label) {
                "Mark as read" -> Actions.markGuildRead(this, g)
                "Invite people" -> Actions.inviteChannel(store, g)?.let { Actions.createInvite(this, it) }
                "Mute server", "Unmute server" -> Actions.mute(this, g.id, null, g.muted, g.name)
                "Change nickname" -> Actions.changeNick(this, g)
                "Server info" -> ServerActivity.open(this, ServerActivity.INFO, g.id)
                "Notification settings" -> ServerActivity.open(this, ServerActivity.NOTIFY, g.id)
                "Events" -> ServerActivity.open(this, ServerActivity.EVENTS, g.id)
                "Channels & Roles" -> ServerActivity.open(this, ServerActivity.ONBOARDING, g.id)
                "Browse channels" -> ServerActivity.open(this, ServerActivity.BROWSE, g.id)
                "Server settings" -> startActivity(AdminActivity.page(this, AdminActivity.HOME, g.id, null))
                "Copy server ID" -> Actions.copy(this, "Server ID", g.id)
                "Leave server" -> Actions.leaveGuild(this, g)
            }
        }
    }

    private fun channelMenu(c: Channel) {
        val store = app.store
        val items = ArrayList<SheetItem>()
        if (c.isUnread || c.mentionCount > 0) items += SheetItem("Mark as read", R.drawable.mi_mark_chat_read)
        items += SheetItem(if (c.muted) "Unmute" else "Mute", if (c.muted) R.drawable.mi_notifications else R.drawable.mi_notifications_off)
        if (c.guildId != null) items += SheetItem("Notification settings", R.drawable.mi_notifications_active)
        if (c.guildId != null && AdminActivity.can(store, store.guild(c.guildId), com.fivecord.util.Perms.MANAGE_CHANNELS))
            items += SheetItem("Edit channel", R.drawable.mi_settings)
        when (c.type) {
            Channel.GROUP_DM -> {
                items += SheetItem("Add friends", R.drawable.mi_group_add)
                items += SheetItem("Change group name", R.drawable.mi_edit)
                items += SheetItem("Leave group", R.drawable.mi_exit_to_app, danger = true)
            }
            Channel.DM -> {
                items += SheetItem("Profile", R.drawable.mi_person)
                items += SheetItem("Close DM", R.drawable.mi_close)
            }
            else -> {
                if (c.isText || c.isForum) items += SheetItem("Invite people", R.drawable.mi_person_add)
                items += SheetItem("Copy link", R.drawable.mi_link)
            }
        }
        if (app.prefs.copyIds()) items += SheetItem("Copy channel ID", R.drawable.mi_content_copy)
        val title = if (c.isPrivate) c.title() else if (c.type == Channel.GUILD_CATEGORY) c.name else "#" + c.name
        sheet.show(title, items) { item ->
            when (item.label) {
                "Mark as read" -> Actions.markRead(this, c)
                "Mute", "Unmute" -> Actions.mute(this, c.guildId, c.id, c.muted, title)
                "Notification settings" -> ServerActivity.channelNotify(this, c)
                "Edit channel" -> startActivity(AdminActivity.page(this, AdminActivity.CHANNEL, c.guildId, c.id))
                "Add friends" -> Actions.pickFriends(this, c)
                "Change group name" -> Actions.renameGroup(this, c)
                "Leave group", "Close DM" -> Actions.closeOrLeave(this, c)
                "Profile" -> if (c.recipients.isNotEmpty()) ProfileSheet.show(this, c.recipients[0], null)
                "Invite people" -> Actions.createInvite(this, c)
                "Copy link" -> Actions.copy(this, "Link", Actions.jumpLink(c.guildId, c.id, null))
                "Copy channel ID" -> Actions.copy(this, "Channel ID", c.id)
            }
        }
    }

    private fun folderMenu(f: Store.Folder) {
        val open = f.id in app.prefs.openFolders()
        sheet.show(folderName(f), listOf(
            SheetItem("Mark folder as read", R.drawable.mi_mark_chat_read),
            SheetItem(if (open) "Close folder" else "Open folder", if (open) R.drawable.mi_folder else R.drawable.mi_folder_open),
        )) { item ->
            if (item.label == "Mark folder as read") {
                for (id in f.guildIds) app.store.guild(id)?.let { Actions.markGuildRead(this, it) }
            } else {
                val s = app.prefs.openFolders()
                if (!s.remove(f.id)) s.add(f.id)
                app.prefs.setOpenFolders(s)
                app.store.channelsChanged(null)
            }
        }
    }

    companion object {
        const val EXTRA_GUILD = "guild"
        /** Open on the Messages tab. */
        const val EXTRA_DMS = "dms"

        @JvmStatic
        fun statusText(app: App): String? {
            val st = app.store
            if (st.state == Store.ConnState.CONNECTED) return null
            if (!app.isNetworkUp()) return if (st.fromCache) "Offline · showing saved servers and messages" else "No network connection"
            if (st.state == Store.ConnState.CONNECTING) return st.stateDetail ?: "Connecting…"
            return if (st.stateDetail != null && st.stateDetail != "Paused") st.stateDetail else "Disconnected"
        }
    }
}

/** Room the floating glass tab bar takes at the bottom, so lists scroll clear of it. */
private val LocalBottomSpace = compositionLocalOf<Dp> { 0.dp }
