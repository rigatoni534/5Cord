package com.fivecord.ui

import android.app.Activity
import android.content.Intent
import android.util.TypedValue
import android.widget.TextView
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.fivecord.App
import com.fivecord.R
import com.fivecord.Store
import com.fivecord.model.Guild
import com.fivecord.model.Role
import com.fivecord.model.User
import com.fivecord.net.Api
import com.fivecord.net.ApiException
import com.fivecord.model.Channel
import com.fivecord.ui.kit.Group
import com.fivecord.ui.kit.GroupGap
import com.fivecord.ui.kit.Overlay
import com.fivecord.ui.kit.SheetItem
import com.fivecord.ui.theme.StatusColors
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.positionOf
import com.fivecord.ui.kit.rememberNetBitmap
import com.fivecord.util.EmojiSpan
import com.fivecord.util.LinkTouch
import com.fivecord.util.Markdown
import com.fivecord.util.Snowflake
import com.fivecord.util.TimeFmt
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** What GET /users/{id}/profile told us, beyond the cached user. */
private class ProfileData {
    var bio: CharSequence? = null
    var pronouns: String? = null
    var accent: Int? = null
    var theme: Pair<Int, Int>? = null
    var bannerUrl: String? = null
    var serverAvatar: String? = null
    var decoration: String? = null
    var effectId: String? = null
    var badges = ArrayList<Triple<String, String, String?>>() // icon url, name, link
    var connections = ArrayList<JSONObject>()
    var joinedServer: Long = 0
    var roles: List<String>? = null
    var mutualGuilds = ArrayList<Guild>()
    var mutualFriends = ArrayList<User>()
    var error: String? = null
}

/**
 * A user's profile as a Material 3 Expressive bottom sheet: their banner (or Nitro theme colors)
 * fading into the sheet, a big picture in a scalloped frame with their status, name and badges,
 * a connected row of actions, then grouped cards for what they're doing, about me, roles,
 * mutual servers and friends, and connections.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
class ProfileSheet private constructor(private val act: Activity, private val user: User, private val guildId: String?) {
    private val app = App.get(act)
    private val store: Store = app.store
    private var data by mutableStateOf<ProfileData?>(null)
    private var effectUrl by mutableStateOf<String?>(null)

    private fun open() {
        load()
        lastDialog = Overlay.show(act) { close -> Sheet(close) }
    }

    @Composable
    private fun Sheet(close: () -> Unit) {
        val state = rememberModalBottomSheetState(skipPartiallyExpanded = false)
        val scope = rememberCoroutineScope()
        val hide: (() -> Unit) -> Unit = { then -> scope.launch { state.hide() }.invokeOnCompletion { close(); then() } }
        val d = data
        val scheme = MaterialTheme.colorScheme
        val theme = d?.theme
        val container = if (theme != null) Color(com.fivecord.util.Palette.blend(theme.second, scheme.surfaceContainerLow.toArgb(), 0.35f))
            else scheme.surfaceContainerLow
        val animated by animateColorAsState(container, label = "profileBg")
        ModalBottomSheet(onDismissRequest = close, sheetState = state, containerColor = animated, dragHandle = null) {
            Box {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).navigationBarsPadding().testTag("profile")) {
                    Header(d)
                    Column(Modifier.padding(horizontal = 16.dp)) {
                        Names(d)
                        Spacer(Modifier.height(16.dp))
                        ActionsRow(hide)
                        Spacer(Modifier.height(16.dp))
                        Cards(d, hide)
                        Spacer(Modifier.height(24.dp))
                    }
                }
                effectUrl?.let { url ->
                    val w = LocalConfiguration.current.screenWidthDp
                    val px = with(LocalDensity.current) { w.dp.roundToPx() }
                    rememberNetBitmap(url, px, px * 2)?.let {
                        Image(it.asImageBitmap(), null, Modifier.fillMaxWidth().testTag("profile_effect"), contentScale = ContentScale.FillWidth)
                    }
                }
            }
        }
    }

    @Composable
    private fun Header(d: ProfileData?) {
        val scheme = MaterialTheme.colorScheme
        val top = d?.theme?.first?.let { Color(0xFF000000.toInt() or it) } ?: d?.accent?.let { Color(0xFF000000.toInt() or it) } ?: scheme.primaryContainer
        Box(Modifier.fillMaxWidth().height(184.dp)) {
            Box(Modifier.fillMaxWidth().height(132.dp).clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp, bottomStart = 28.dp, bottomEnd = 28.dp))
                .background(Brush.verticalGradient(listOf(top, top.copy(alpha = 0.75f))))) {
                val w = LocalConfiguration.current.screenWidthDp
                val px = with(LocalDensity.current) { w.dp.roundToPx() }
                d?.bannerUrl?.let { url -> rememberNetBitmap(url, px, px * 2 / 5)?.let {
                    Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } }
                // a drag handle on the banner
                Box(Modifier.align(Alignment.TopCenter).padding(top = 10.dp).size(36.dp, 4.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.6f)))
            }
            // the picture in a scalloped frame that softly breathes into a circle when pressed
            var pressed by remember { mutableStateOf(false) }
            val turn by animateFloatAsState(if (pressed) 30f else 0f, MaterialTheme.motionScheme.slowSpatialSpec(), label = "avatarTurn")
            val shape = MaterialShapes.Cookie12Sided.toShape()
            Box(Modifier.align(Alignment.BottomStart).padding(start = 20.dp).size(112.dp)) {
                Box(Modifier.fillMaxSize().graphicsLayer { rotationZ = turn }.clip(shape).background(scheme.surfaceContainerLow))
                val avatarUrl = d?.serverAvatar ?: user.avatarOrDefault(256)
                val px = with(LocalDensity.current) { 96.dp.roundToPx() }
                val bmp = rememberNetBitmap(avatarUrl, px)
                Box(Modifier.align(Alignment.Center).size(96.dp).clip(CircleShape).background(scheme.surfaceContainerHighest)
                    .combinedClickable(onClick = { pressed = !pressed }, onLongClick = { LinkTouch.open(act, user.avatarOrDefault(1024)) })) {
                    if (bmp != null) Image(bmp.asImageBitmap(), user.displayName(), Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                }
                val deco = d?.decoration ?: user.decoration
                if (deco != null && app.prefs.compactImages()) {
                    val dpx = with(LocalDensity.current) { 116.dp.roundToPx() }
                    rememberNetBitmap(User.decorationUrl(deco, 240, false), dpx)?.let {
                        Image(it.asImageBitmap(), null, Modifier.align(Alignment.Center).size(116.dp).testTag("avatar_decoration"))
                    }
                }
                val status = store.presence(user.id)
                Box(Modifier.align(Alignment.BottomEnd).offset((-6).dp, (-6).dp).size(26.dp).clip(CircleShape)
                    .background(scheme.surfaceContainerLow).padding(4.dp).clip(CircleShape).background(StatusColors.of(status)))
            }
        }
    }

    @Composable
    private fun Names(d: ProfileData?) {
        val scheme = MaterialTheme.colorScheme
        val mem = if (guildId != null) store.member(guildId, user.id) else null
        val isMe = store.me != null && store.me.id == user.id
        Spacer(Modifier.height(10.dp))
        Text(mem?.nick ?: user.displayName(), style = MaterialTheme.typography.headlineMediumEmphasized, maxLines = 2, overflow = TextOverflow.Ellipsis)
        val handle = user.username + if (user.discriminator != null && user.discriminator != "0") "#" + user.discriminator else ""
        val fnick = User.friendNicks[user.id]
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(handle, style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant)
            if (user.bot) {
                Spacer(Modifier.width(8.dp))
                Surface(shape = RoundedCornerShape(6.dp), color = scheme.primary) {
                    Text("APP", style = MaterialTheme.typography.labelSmall, color = scheme.onPrimary, modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                }
            }
            d?.pronouns?.let {
                Text("  ·  $it", style = MaterialTheme.typography.bodyLarge, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (fnick != null && !isMe) Text("You call them $fnick", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
        // badges: 12Cord's own first, then Discord's once the profile loads
        val own = remember { ClientBadges.of(user) }
        val theirs = d?.badges ?: emptyList()
        if (own.isNotEmpty() || theirs.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            FlowRow(Modifier.testTag("profile_badges").clip(RoundedCornerShape(14.dp)).background(scheme.surfaceContainerHigh).padding(horizontal = 8.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (b in own) Image(androidx.compose.ui.res.painterResource(b.icon), b.name,
                    Modifier.size(24.dp).clickable { Toast.makeText(act, b.name, Toast.LENGTH_SHORT).show() })
                for ((icon, name, link) in theirs) {
                    val px = with(LocalDensity.current) { 24.dp.roundToPx() }
                    val bmp = rememberNetBitmap(icon, px)
                    Box(Modifier.size(24.dp).combinedClickable(onClick = { Toast.makeText(act, name, Toast.LENGTH_SHORT).show() },
                        onLongClick = { if (link != null) LinkTouch.open(act, link) })) {
                        if (bmp != null) Image(bmp.asImageBitmap(), name, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }

    @Composable
    private fun ActionsRow(hide: (() -> Unit) -> Unit) {
        val isMe = store.me != null && store.me.id == user.id
        val rel = store.relationship(user.id)
        val rt = rel?.type ?: 0
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (isMe) {
                Button(onClick = { hide { act.startActivity(Intent(act, EditProfileActivity::class.java).putExtra("guild_id", guildId)) } },
                    modifier = Modifier.weight(1f).height(52.dp), shapes = ButtonDefaults.shapes()) {
                    Sym(R.drawable.mi_edit, size = 20.dp); Spacer(Modifier.width(8.dp)); Text("Edit profile")
                }
                FilledTonalIconButton(onClick = { hide { StatusSheet.show(act) } }, modifier = Modifier.size(52.dp),
                    shapes = androidx.compose.material3.IconButtonDefaults.shapes()) { Sym(R.drawable.mi_mood) }
                return@Row
            }
            Button(onClick = { hide { openDm(act, user, null) } }, modifier = Modifier.weight(1f).height(52.dp).testTag("profile_message"),
                shapes = ButtonDefaults.shapes()) {
                Sym(R.drawable.mi_chat_bubble, size = 20.dp, filled = true); Spacer(Modifier.width(8.dp)); Text("Message")
            }
            if (!user.bot && rt == Store.Relationship.FRIEND) {
                FilledTonalIconButton(onClick = { hide { callUser(act, user) } }, modifier = Modifier.size(52.dp),
                    shapes = androidx.compose.material3.IconButtonDefaults.shapes()) { Sym(R.drawable.mi_call) }
            }
            if (!user.bot && rt != Store.Relationship.FRIEND && rt != Store.Relationship.BLOCKED) {
                var sent by remember { mutableStateOf(rt == Store.Relationship.OUTGOING) }
                var busy by remember { mutableStateOf(false) }
                FilledTonalButton(enabled = !sent && !busy, onClick = {
                    busy = true
                    FriendsActivity.addById(act, user, { busy = false; sent = true }, { busy = false })
                }, modifier = Modifier.height(52.dp), shapes = ButtonDefaults.shapes()) {
                    Sym(if (sent) R.drawable.mi_check else R.drawable.mi_person_add, size = 20.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(when { sent -> "Sent"; rt == Store.Relationship.INCOMING -> "Accept"; else -> "Add" })
                }
            }
            FilledTonalIconButton(onClick = { moreMenu() }, modifier = Modifier.size(52.dp).testTag("profile_more"),
                shapes = androidx.compose.material3.IconButtonDefaults.shapes()) { Sym(R.drawable.mi_more_vert) }
        }
    }

    @Composable
    private fun Cards(d: ProfileData?, hide: (() -> Unit) -> Unit) {
        val scheme = MaterialTheme.colorScheme
        val cardColor = scheme.surfaceContainerHigh
        // what they're doing right now
        store.activity(user.id)?.let { a ->
            Group(com.fivecord.ui.kit.GroupPosition.Single, color = scheme.secondaryContainer) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Sym(R.drawable.mi_sports_esports, tint = scheme.onSecondaryContainer, filled = true)
                    Spacer(Modifier.width(14.dp))
                    Text(a, style = MaterialTheme.typography.titleSmall, color = scheme.onSecondaryContainer)
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        val cards = ArrayList<@Composable (com.fivecord.ui.kit.GroupPosition) -> Unit>()
        cards += { p ->
            Group(p, color = cardColor) {
                Label("About me")
                when {
                    d == null -> LoadingIndicator(Modifier.size(32.dp))
                    d.error != null -> Text(d.error!!, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    d.bio == null -> Text("Nothing here yet.", style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
                    else -> {
                        val color = scheme.onSurface.toArgb()
                        val text = d.bio
                        AndroidView(factory = { ctx -> TextView(ctx).apply { setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); setOnTouchListener(LinkTouch.INSTANCE) } },
                            update = { tv -> tv.setTextColor(color); tv.text = text; EmojiSpan.bind(tv, app.images) }, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
        cards += { p ->
            Group(p, color = cardColor) {
                Label("Member since")
                Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                    Since(R.drawable.mi_forum, "Discord", Snowflake.time(user.id))
                    if ((d?.joinedServer ?: 0L) > 0) Since(R.drawable.mi_dns, store.guild(guildId)?.name ?: "This server", d!!.joinedServer)
                }
            }
        }
        val g = store.guild(guildId)
        val roleIds = d?.roles ?: guildId?.let { store.member(it, user.id)?.roles }
        val roles: List<Role> = if (g == null || roleIds == null) emptyList()
            else roleIds.mapNotNull { g.roles[it] }.filter { it.id != g.id }.sortedByDescending { it.position }
        theirRoles = roleIds
        if (roles.isNotEmpty()) cards += { p ->
            Group(p, color = cardColor) {
                Label("Roles")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (r in roles) {
                        Row(Modifier.clip(RoundedCornerShape(10.dp)).background(scheme.surfaceContainerHighest).padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(if (r.color != 0) Color(0xFF000000.toInt() or r.color) else scheme.outline))
                            Spacer(Modifier.width(6.dp))
                            Text(r.name, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }
        val isMe = store.me != null && store.me.id == user.id
        if (!isMe && d != null && d.mutualGuilds.isNotEmpty()) cards += { p ->
            Group(p, color = cardColor, modifier = Modifier.testTag("mutual_servers"), onClick = {
                Overlay.sheet(act, "Mutual servers", d.mutualGuilds.map { SheetItem(it.name, R.drawable.mi_dns, key = it.id) }) { pick ->
                    hide { act.startActivity(Intent(act, MainActivity::class.java).putExtra(MainActivity.EXTRA_GUILD, pick.key)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)) }
                }
            }) {
                LinkRow(R.drawable.mi_dns, "${d.mutualGuilds.size} mutual server" + if (d.mutualGuilds.size == 1) "" else "s",
                    d.mutualGuilds.joinToString(", ") { it.name })
            }
        }
        if (!isMe && d != null && d.mutualFriends.isNotEmpty()) cards += { p ->
            Group(p, color = cardColor, modifier = Modifier.testTag("mutual_friends"), onClick = {
                Overlay.sheet(act, "Mutual friends", d.mutualFriends.map { SheetItem(it.shownName(), R.drawable.mi_account_circle, key = it.id) }) { pick ->
                    d.mutualFriends.firstOrNull { it.id == pick.key }?.let { f -> hide { show(act, f, null) } }
                }
            }) {
                LinkRow(R.drawable.mi_group, "${d.mutualFriends.size} mutual friend" + if (d.mutualFriends.size == 1) "" else "s",
                    d.mutualFriends.joinToString(", ") { it.shownName() })
            }
        }
        if (!isMe) cards += { p ->
            Group(p, color = cardColor, modifier = Modifier.testTag("note"), onClick = { Actions.editNote(act, user) }) {
                LinkRow(R.drawable.mi_edit_note, "Note", "Only you can see it")
            }
        }
        cards.forEachIndexed { i, c -> c(positionOf(i, cards.size)); if (i < cards.lastIndex) Spacer(Modifier.height(GroupGap)) }
        val conns = d?.connections ?: emptyList()
        if (conns.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text("Connections", style = MaterialTheme.typography.titleSmall, color = scheme.primary, modifier = Modifier.padding(start = 8.dp, bottom = 8.dp))
            conns.forEachIndexed { i, c ->
                val type = c.optString("type"); val name = c.optString("name")
                val url = connectionUrl(type, name, c.optString("id"))
                Group(positionOf(i, conns.size), color = cardColor, modifier = Modifier.testTag("connection_$type"),
                    onClick = if (url != null) ({ LinkTouch.open(act, url) }) else null,
                    padding = PaddingValues(horizontal = 20.dp, vertical = 14.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Sym(if (c.optBoolean("verified")) R.drawable.mi_verified else R.drawable.mi_link, tint = scheme.primary, filled = c.optBoolean("verified"))
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(platform(type), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                        }
                        if (url != null) Sym(R.drawable.mi_open_in_new, tint = scheme.onSurfaceVariant, size = 18.dp)
                    }
                }
                if (i < conns.lastIndex) Spacer(Modifier.height(GroupGap))
            }
        }
        if (app.prefs.copyIds()) {
            Spacer(Modifier.height(12.dp))
            androidx.compose.material3.TextButton(onClick = { Actions.copy(act, "User ID", user.id) }) {
                Sym(R.drawable.mi_content_copy, size = 18.dp); Spacer(Modifier.width(8.dp)); Text("Copy user ID")
            }
        }
    }

    @Composable
    private fun Label(text: String) {
        Text(text, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(bottom = 6.dp))
    }

    @Composable
    private fun Since(icon: Int, where: String, ms: Long) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sym(icon, size = 18.dp, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(8.dp))
            Column {
                Text(TimeFmt.stamp(act, ms, 'd'), style = MaterialTheme.typography.bodyMedium)
                Text(where, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }

    @Composable
    private fun LinkRow(icon: Int, title: String, sub: String) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Sym(icon, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Sym(R.drawable.mi_keyboard_arrow_right, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

    // ---- loading ---------------------------------------------------------------------------------

    private fun load() {
        val path = "/users/" + user.id + "/profile?with_mutual_guilds=true&with_mutual_friends=true" + if (guildId != null) "&guild_id=$guildId" else ""
        app.api.get(path, object : Api.Callback {
            override fun onResult(body: String) {
                val d = ProfileData()
                try {
                    val o = JSONObject(body)
                    val u = o.optJSONObject("user")
                    val up = o.optJSONObject("user_profile")
                    val gm = o.optJSONObject("guild_member")
                    val gmp = o.optJSONObject("guild_member_profile")
                    pick(gmp, up, u, "bio")?.let { d.bio = Markdown(act, store).render(it, guildId) }
                    d.pronouns = pick(gmp, up, null, "pronouns")
                    d.accent = when {
                        up != null && !up.isNull("accent_color") -> up.optInt("accent_color")
                        u != null && !u.isNull("accent_color") -> u.optInt("accent_color")
                        else -> null
                    }
                    val bannerHash = if (u != null) User.str(u, "banner") else null
                    if (bannerHash != null && app.prefs.compactImages()) d.bannerUrl = User.cdn + "/banners/" + user.id + "/" + bannerHash + ".png?size=600"
                    val gav = if (gm != null) User.str(gm, "avatar") else null
                    if (gav != null && guildId != null) d.serverAvatar = User.cdn + "/guilds/" + guildId + "/users/" + user.id + "/avatars/" + gav + ".png?size=256"
                    d.decoration = User.decorationOf(gm) ?: User.decorationOf(u)
                    val eff = gmp?.optJSONObject("profile_effect") ?: up?.optJSONObject("profile_effect")
                    if (eff != null && User.str(eff, "id") != null) showEffect(eff.optString("id"))
                    for (key in listOf("badges", "guild_badges")) o.optJSONArray(key)?.let { a ->
                        for (i in 0 until a.length()) {
                            val b = a.optJSONObject(i) ?: continue
                            val icon = User.str(b, "icon") ?: continue
                            d.badges += Triple(User.cdn + "/badge-icons/" + icon + ".png", b.optString("description", b.optString("id")), User.str(b, "link"))
                        }
                    }
                    o.optJSONArray("connected_accounts")?.let { a -> for (i in 0 until a.length()) a.optJSONObject(i)?.let { d.connections += it } }
                    val theme = gmp?.optJSONArray("theme_colors") ?: up?.optJSONArray("theme_colors")
                    if (theme != null && theme.length() >= 2) {
                        d.theme = theme.optInt(0) to (0xFF000000.toInt() or theme.optInt(1))
                        lastTheme = intArrayOf(0xFF000000.toInt() or theme.optInt(0), 0xFF000000.toInt() or theme.optInt(1))
                    }
                    if (gm != null) {
                        d.joinedServer = TimeFmt.parseIso(User.str(gm, "joined_at"))
                        gm.optJSONArray("roles")?.let { r -> d.roles = (0 until r.length()).map { r.optString(it) } }
                    }
                    o.optJSONArray("mutual_guilds")?.let { a -> for (i in 0 until a.length()) store.guild(a.optJSONObject(i)?.optString("id"))?.let { d.mutualGuilds += it } }
                    o.optJSONArray("mutual_friends")?.let { a -> for (i in 0 until a.length()) User.parse(a.optJSONObject(i))?.let { d.mutualFriends += it } }
                } catch (_: Exception) {}
                data = d
            }
            override fun onError(e: ApiException) {
                data = ProfileData().apply {
                    error = if (e.status == 403 || e.status == 404) "Profile details are only visible if you share a server." else "Couldn't load profile (" + e.userMessage() + ")"
                }
            }
        })
    }

    private fun showEffect(id: String) {
        if (!app.prefs.compactImages()) return
        if (effectsLoaded) { effectUrl = effectStills[id]?.let { if (it.startsWith("/")) User.cdn + it else it }; return }
        app.api.get("/user-profile-effects", object : Api.Callback {
            override fun onResult(body: String) {
                try {
                    val a = JSONObject(body).optJSONArray("profile_effect_configs")
                    if (a != null) for (i in 0 until a.length()) {
                        val c = a.getJSONObject(i)
                        val still = User.str(c, "reducedMotionSrc") ?: User.str(c, "staticFrameSrc") ?: User.str(c, "thumbnailPreviewSrc")
                        if (still != null) effectStills[c.optString("id")] = still
                    }
                    effectsLoaded = true
                } catch (_: Exception) {}
                effectUrl = effectStills[id]?.let { if (it.startsWith("/")) User.cdn + it else it }
            }
            override fun onError(e: ApiException) {}
        })
    }

    /** Their roles in this server (for "can I moderate them"). */
    private var theirRoles: List<String>? = null

    private fun moreMenu() {
        val rt = store.relationship(user.id)?.type ?: 0
        val items = ArrayList<SheetItem>()
        if (rt == 0) items += SheetItem("Add friend", R.drawable.mi_person_add)
        if (rt == Store.Relationship.INCOMING) { items += SheetItem("Accept friend request", R.drawable.mi_check); items += SheetItem("Ignore friend request", R.drawable.mi_close) }
        if (rt == Store.Relationship.OUTGOING) items += SheetItem("Cancel friend request", R.drawable.mi_close)
        if (rt == Store.Relationship.FRIEND) { items += SheetItem("Friend nickname", R.drawable.mi_badge); items += SheetItem("Remove friend", R.drawable.mi_person_remove, danger = true) }
        items += if (rt == Store.Relationship.BLOCKED) SheetItem("Unblock", R.drawable.mi_block) else SheetItem("Block", R.drawable.mi_block, danger = true)
        items += SheetItem("Copy username", R.drawable.mi_content_copy)
        if (store.openChannelId != null) items += SheetItem("Apps", R.drawable.mi_smart_button)
        val mg = if (guildId != null) store.guild(guildId) else null
        val mod = ArrayList<String>()
        if (mg != null && Moderation.above(store, mg, user.id, theirRoles)) Moderation.addActions(store, mg, user.id, mod)
        for (m in mod) items += SheetItem(m, when (m) { "Timeout" -> R.drawable.mi_hourglass_empty; "Kick" -> R.drawable.mi_person_remove; else -> R.drawable.mi_gavel }, danger = true)
        Overlay.sheet(act, user.displayName(), items) { pick ->
            val a = pick.label
            if (a in mod) { Moderation.run(act, mg, user, a); return@sheet }
            when (a) {
                "Add friend", "Accept friend request" -> FriendsActivity.addById(act, user, {
                    Toast.makeText(act, if (rt == Store.Relationship.INCOMING) "You're now friends" else "Friend request sent", Toast.LENGTH_SHORT).show()
                }, null)
                "Friend nickname" -> FriendsActivity.editNickname(act, user)
                "Ignore friend request" -> FriendsActivity.removeRel(act, user.id, "Request ignored")
                "Cancel friend request" -> FriendsActivity.removeRel(act, user.id, "Request cancelled")
                "Remove friend" -> confirm("Remove ${user.displayName()}?", "They won't be told, and you'll need a new request to be friends again.", "Remove") {
                    FriendsActivity.removeRel(act, user.id, "Removed from friends") }
                "Block" -> confirm("Block ${user.displayName()}?", "They won't be able to message you, and their messages will be hidden.", "Block") {
                    FriendsActivity.blockUser(act, user) }
                "Unblock" -> FriendsActivity.removeRel(act, user.id, "Unblocked")
                "Copy username" -> Actions.copy(act, "Username", user.username)
                "Apps" -> {
                    val oc: Channel? = store.channel(store.openChannelId)
                    SlashCommands.apps(act, SlashCommands.USER_CMD, oc?.guildId ?: guildId, store.openChannelId, user.id)
                }
            }
        }
    }

    private fun confirm(title: String, msg: String, yes: String, go: () -> Unit) {
        lastConfirm = com.fivecord.ui.kit.M3Dialog.Builder(act).setTitle(title).setMessage(msg)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(yes) { _, _ -> go() }.show()
    }

    companion object {
        /** Test hook: the window of the profile most recently shown. */
        @JvmField @Volatile var lastDialog: android.app.Dialog? = null
        /** Test hook. */
        @JvmField @Volatile var lastConfirm: com.fivecord.ui.kit.M3Dialog? = null
        /** Test hook: the theme colors applied, if any. */
        @JvmField @Volatile var lastTheme: IntArray? = null

        /** Profile effect configs (id -> still picture), fetched once per run. */
        private val effectStills = HashMap<String, String>()
        private var effectsLoaded = false

        @JvmStatic
        fun show(act: Activity, u: User?, guildId: String?) {
            if (u == null) return
            ProfileSheet(act, u, guildId).open()
        }

        /** Open the DM with someone and ring them. */
        @JvmStatic
        fun callUser(act: Activity, user: User) = openDmThen(act, user, true)

        /** Open (or create) the DM with a user. Reuses a known DM without a request. */
        @JvmStatic
        fun openDm(act: Activity, user: User, onOpened: Runnable?) {
            onOpened?.run()
            openDmThen(act, user, false)
        }

        private fun openDmThen(act: Activity, user: User, call: Boolean) {
            val app = App.get(act)
            val store = app.store
            for (c in store.privates) {
                if (c.type == Channel.DM && c.recipients.size == 1 && c.recipients[0].id == user.id) {
                    act.startActivity(ChatActivity.intent(act, c.id, c.guildId, c.title()).putExtra(ChatActivity.EXTRA_CALL, call))
                    return
                }
            }
            app.api.post("/users/@me/channels", JSONObject().put("recipient_id", user.id), object : Api.Callback {
                override fun onResult(body: String) {
                    try {
                        val c = Channel.parse(JSONObject(body), null)
                        if (c.recipients.isEmpty()) c.recipients.add(user)
                        if (store.channel(c.id) == null) store.channelUpsert(c)
                        act.startActivity(ChatActivity.intent(act, c.id, c.guildId, c.title()).putExtra(ChatActivity.EXTRA_CALL, call))
                    } catch (_: Exception) {}
                }
                override fun onError(e: ApiException) { Toast.makeText(act, "Couldn't open DM: " + e.userMessage(), Toast.LENGTH_LONG).show() }
            })
        }

        private fun pick(a: JSONObject?, b: JSONObject?, c: JSONObject?, k: String): String? =
            User.str(a, k) ?: User.str(b, k) ?: User.str(c, k)

        @JvmStatic
        fun platform(type: String): String = when (type) {
            "github" -> "GitHub"; "youtube" -> "YouTube"; "twitch" -> "Twitch"; "twitter" -> "X"; "reddit" -> "Reddit"
            "steam" -> "Steam"; "spotify" -> "Spotify"; "xbox" -> "Xbox"; "playstation" -> "PlayStation"; "battlenet" -> "Battle.net"
            "epicgames" -> "Epic Games"; "riotgames" -> "Riot Games"; "leagueoflegends" -> "League of Legends"; "tiktok" -> "TikTok"
            "instagram" -> "Instagram"; "bluesky" -> "Bluesky"; "mastodon" -> "Mastodon"; "facebook" -> "Facebook"; "ebay" -> "eBay"
            "paypal" -> "PayPal"; "crunchyroll" -> "Crunchyroll"; "roblox" -> "Roblox"; "domain" -> "Website"
            else -> if (type.isEmpty()) "Account" else type.replaceFirstChar { it.uppercaseChar() }
        }

        @JvmStatic
        fun connectionUrl(type: String, name: String, id: String): String? {
            val n = android.net.Uri.encode(name)
            return when (type) {
                "github" -> "https://github.com/$n"; "youtube" -> "https://www.youtube.com/channel/$id"; "twitch" -> "https://www.twitch.tv/$n"
                "twitter" -> "https://x.com/$n"; "reddit" -> "https://www.reddit.com/u/$n"; "steam" -> "https://steamcommunity.com/profiles/$id"
                "spotify" -> "https://open.spotify.com/user/$id"; "tiktok" -> "https://www.tiktok.com/@$n"; "instagram" -> "https://www.instagram.com/$n"
                "bluesky" -> "https://bsky.app/profile/$n"; "roblox" -> "https://www.roblox.com/users/$id/profile"; "domain" -> "https://$name"
                else -> null
            }
        }
    }
}
