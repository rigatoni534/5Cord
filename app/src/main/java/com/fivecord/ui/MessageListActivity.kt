package com.fivecord.ui

import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.TextView
import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.fivecord.R
import com.fivecord.Store
import com.fivecord.model.Message
import com.fivecord.ui.kit.Avatar
import com.fivecord.ui.kit.EmptyState
import com.fivecord.ui.kit.Group
import com.fivecord.ui.kit.GroupGap
import com.fivecord.ui.kit.Loading
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.TwelveActivity
import com.fivecord.ui.kit.positionOf
import com.fivecord.ui.kit.swipeRightToLeave
import com.fivecord.util.EmojiSpan
import com.fivecord.util.LinkTouch
import com.fivecord.util.Markdown
import com.fivecord.util.Snowflake
import com.fivecord.util.TimeFmt

/** A top-bar action of a message list. */
class ListAction(@param:DrawableRes val icon: Int, val label: String, val run: () -> Unit)

/**
 * A list of messages from anywhere (mentions, bookmarks, reminders), drawn the same way as the
 * rest of 12Cord: a large flexible top bar, then each message as a grouped card with its author,
 * where it was sent and when. Tap one to jump to it; long-press for the screen's own actions.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
abstract class MessageListActivity : TwelveActivity() {
    protected val store: Store get() = app.store
    protected val md by lazy { Markdown(this, store) }
    private val extras by lazy {
        MessageExtras(this, md, null).apply {
            maxW = resources.displayMetrics.widthPixels - (96 * resources.displayMetrics.density).toInt()
            maxH = (200 * resources.displayMetrics.density).toInt()
        }
    }
    protected val items = mutableStateListOf<Message>()
    private var loading by mutableStateOf(true)
    private var emptyTitle by mutableStateOf("")
    private var emptyHint by mutableStateOf<String?>(null)
    /** Changes to redraw rows whose [where] depends on more than the message. */
    protected var rev by mutableStateOf(0)

    abstract val screenTitle: String
    open val screenSubtitle: String? get() = null
    @get:DrawableRes open val emptyIcon: Int get() = R.drawable.mi_inbox
    open fun actions(): List<ListAction> = emptyList()
    /** Pull to refresh, if the list comes from Discord. */
    open val refreshable: Boolean get() = false
    open fun refresh() {}

    protected fun loading() { loading = true }

    protected fun show(ms: List<Message>, title: String, hint: String? = null) {
        items.clear(); items.addAll(ms)
        emptyTitle = title; emptyHint = hint
        loading = false
        rev++
    }

    protected open fun onLongPress(m: Message) {}

    protected fun open(m: Message) {
        val c = store.channel(m.channelId)
        if (c == null) { Actions.toast(this, "That channel isn't available"); return }
        startActivity(ChatActivity.intent(this, m.channelId, c.guildId, c.title()).putExtra(ChatActivity.EXTRA_JUMP, m.id))
    }

    /** "#channel · Server" or the DM's name, for a message's location. */
    protected open fun where(m: Message): String? {
        val c = store.channel(m.channelId) ?: return null
        if (c.isPrivate) return c.title()
        val g = store.guild(c.guildId)
        return "#" + c.name + (if (g != null) " · " + g.name else "")
    }

    @Composable
    override fun Content() {
        val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        Scaffold(
            Modifier.nestedScroll(scroll.nestedScrollConnection).swipeBack(),
            containerColor = if (com.fivecord.ui.kit.glassOn) Color.Transparent else MaterialTheme.colorScheme.surface,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text(screenTitle) },
                    subtitle = screenSubtitle?.let { { Text(it) } },
                    navigationIcon = { IconButton(onClick = { finish() }) { Sym(R.drawable.mi_arrow_back) } },
                    actions = { for (a in actions()) IconButton(onClick = a.run) { Sym(a.icon) } },
                    scrollBehavior = scroll,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
                )
            },
        ) { pad ->
            val list = @Composable {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = 24.dp + pad.calculateBottomPadding()),
                    verticalArrangement = Arrangement.spacedBy(GroupGap),
                ) {
                    when {
                        loading && items.isEmpty() -> item { Loading() }
                        items.isEmpty() -> item { EmptyState(emptyIcon, emptyTitle, emptyHint, Modifier.padding(top = 48.dp)) }
                        else -> itemsIndexed(items, key = { _, m -> m.id }) { i, m ->
                            MessageCard(m, positionOf(i, items.size))
                        }
                    }
                }
            }
            if (refreshable) PullToRefreshBox(isRefreshing = loading && items.isNotEmpty(), onRefresh = { refresh() }) { list() }
            else list()
        }
    }

    private fun Modifier.swipeBack() = this.then(Modifier.swipeRightToLeave { finish(); overridePendingTransition(0, 0) })

    @Composable
    private fun MessageCard(m: Message, position: com.fivecord.ui.kit.GroupPosition) {
        val scheme = MaterialTheme.colorScheme
        val c = store.channel(m.channelId)
        val gid = m.guildId ?: c?.guildId
        @Suppress("UNUSED_VARIABLE") val r = rev
        Group(position, onClick = { open(m) }, onLongClick = { onLongPress(m) },
            padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
            where(m)?.let { w ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Sym(if (c?.isPrivate == true) R.drawable.mi_chat_bubble else R.drawable.mi_tag, tint = scheme.primary, size = 16.dp)
                    Spacer(Modifier.width(6.dp))
                    Text(w, style = MaterialTheme.typography.labelLarge, color = scheme.primary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(10.dp))
            }
            Row {
                Avatar(m.author?.avatarOrDefault(80), size = 40.dp, fallback = m.author?.displayName())
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(store.displayName(gid, m.author, m.nick), style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, false))
                        Spacer(Modifier.width(8.dp))
                        Text(TimeFmt.message(this@MessageListActivity, Snowflake.time(m.id)), style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant)
                    }
                    val text = md.render(m.content ?: "", gid)
                    if (text.isNotEmpty()) {
                        val color = scheme.onSurface.toArgb()
                        AndroidView(
                            factory = { ctx -> TextView(ctx).apply {
                                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f); setLineSpacing(0f, 1.1f)
                                setOnTouchListener(LinkTouch.INSTANCE); maxLines = 12
                            } },
                            update = { tv -> tv.setTextColor(color); tv.text = text; EmojiSpan.bind(tv, app.images) },
                            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                        )
                    }
                    if (m.attachments.isNotEmpty() || m.embeds.isNotEmpty() || m.stickers.isNotEmpty()) {
                        AndroidView(
                            factory = { ctx -> LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL } },
                            update = { ll -> extras.guildId = gid; extras.bind(m, ll, FlowLayout(this@MessageListActivity)) },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                        )
                    }
                }
            }
        }
    }
}

/** Discord's inbox "Mentions": recent messages that mentioned you (GET /users/@me/mentions). */
class MentionsActivity : MessageListActivity() {
    private var everyone = true
    private var roles = true
    override val screenTitle get() = "Mentions"
    override val emptyIcon get() = R.drawable.mi_alternate_email
    override val refreshable get() = true

    override fun beforeContent(savedInstanceState: android.os.Bundle?): Boolean { refresh(); return true }

    override fun actions() = listOf(ListAction(R.drawable.mi_filter_list, "Filter") {
        com.fivecord.ui.kit.Overlay.sheet(this, "Show mentions from", listOf(
            com.fivecord.ui.kit.SheetItem("@everyone and @here", R.drawable.mi_campaign, selected = everyone),
            com.fivecord.ui.kit.SheetItem("Roles you have", R.drawable.mi_shield_person, selected = roles),
        )) { pick ->
            if (pick.label.startsWith("@")) everyone = !everyone else roles = !roles
            refresh()
        }
    })

    override fun refresh() {
        loading()
        app.api.get("/users/@me/mentions?limit=25&roles=$roles&everyone=$everyone", object : com.fivecord.net.Api.Callback {
            override fun onResult(body: String) {
                val l = ArrayList<Message>()
                try { val a = org.json.JSONArray(body); for (i in 0 until a.length()) l.add(Message.parse(a.getJSONObject(i))) } catch (_: Exception) {}
                show(l, "No mentions yet", "When someone @mentions you, it shows up here.")
            }
            override fun onError(e: com.fivecord.net.ApiException) { show(emptyList(), "Couldn't load mentions", e.userMessage()) }
        })
    }
}

/** 12Cord bookmarks: messages saved on this phone. Long-press to remove one. */
class BookmarksActivity : MessageListActivity() {
    private val bookmarks by lazy { com.fivecord.Bookmarks(this) }
    override val screenTitle get() = "Bookmarks"
    override val screenSubtitle get() = "Saved on this phone"
    override val emptyIcon get() = R.drawable.mi_bookmark

    override fun onResume() { super.onResume(); reload() }
    private fun reload() = show(bookmarks.list(), "No bookmarks yet", "Long-press a message and pick “Bookmark” to keep it here.")

    override fun onLongPress(m: Message) {
        com.fivecord.ui.kit.Overlay.sheet(this, "Bookmark", listOf(
            com.fivecord.ui.kit.SheetItem("Open", R.drawable.mi_open_in_new),
            com.fivecord.ui.kit.SheetItem("Remove bookmark", R.drawable.mi_bookmark_remove, danger = true),
        )) { pick -> if (pick.label == "Open") open(m) else { bookmarks.toggle(m); reload() } }
    }
}

/**
 * Discord's reminders: messages you asked to be reminded about, soonest first
 * (GET /users/@me/saved-messages). Long-press to mark one done or change the time.
 */
class SavedActivity : MessageListActivity() {
    private val due = HashMap<String, Long>()
    override val screenTitle get() = "Reminders"
    override val emptyIcon get() = R.drawable.mi_schedule
    override val refreshable get() = true

    fun count() = items.size

    override fun beforeContent(savedInstanceState: android.os.Bundle?): Boolean { lastShown = this; refresh(); return true }

    override fun refresh() {
        loading()
        app.api.get("/users/@me/saved-messages", object : com.fivecord.net.Api.Callback {
            override fun onResult(body: String) {
                val l = ArrayList<Message>()
                val ids = HashSet<String>()
                due.clear()
                try {
                    val a = org.json.JSONObject(body).optJSONArray("results")
                    if (a != null) for (i in 0 until a.length()) {
                        val it = a.getJSONObject(i)
                        val sd = it.optJSONObject("save_data") ?: continue
                        val mo = it.optJSONObject("message") ?: continue
                        if (sd.isNull("due_at")) continue
                        val m = Message.parse(mo)
                        if (m.channelId == null) m.channelId = sd.optString("channel_id")
                        if (m.guildId == null && !sd.isNull("guild_id")) m.guildId = sd.optString("guild_id", null)
                        val d = TimeFmt.parseIso(sd.optString("due_at"))
                        due[m.id] = d; ids.add(m.id); l.add(m)
                        // keep the phone's alarms in step with Discord (reminders made on other devices too)
                        if (d > System.currentTimeMillis() && com.fivecord.Reminders.get(this@SavedActivity, m.id) == null)
                            com.fivecord.Reminders.fromSaved(this@SavedActivity, it)
                    }
                } catch (_: Exception) {}
                com.fivecord.Reminders.keepOnly(this@SavedActivity, ids)
                l.sortBy { due[it.id] ?: Long.MAX_VALUE }
                show(l, "No reminders", "Long-press a message and pick “Remind me”.")
            }
            override fun onError(e: com.fivecord.net.ApiException) { show(emptyList(), "Couldn't load reminders", e.userMessage()) }
        })
    }

    override fun where(m: Message): String? {
        val d = due[m.id] ?: return super.where(m)
        val w = super.where(m)
        val time = if (d <= System.currentTimeMillis()) "Overdue · " + TimeFmt.reminder(d) else "Due " + TimeFmt.reminder(d)
        return if (w != null) "$time  ·  $w" else time
    }

    override fun onLongPress(m: Message) {
        val now = System.currentTimeMillis()
        val items = listOf(com.fivecord.ui.kit.SheetItem("Mark done", R.drawable.mi_check)) +
            com.fivecord.Reminders.CHOICES.map { c -> com.fivecord.ui.kit.SheetItem(c, R.drawable.mi_schedule,
                subtitle = TimeFmt.reminder(com.fivecord.Reminders.dueFor(c, now)), key = c) }
        com.fivecord.ui.kit.Overlay.sheet(this, "Reminder", items) { pick ->
            val reload = object : com.fivecord.net.Api.Callback {
                override fun onResult(body: String) { refresh() }
                override fun onError(e: com.fivecord.net.ApiException) { Actions.toast(this@SavedActivity, e.userMessage()) }
            }
            if (pick.label == "Mark done") { com.fivecord.Reminders.remove(this, m.channelId, m.id, reload); return@sheet }
            val c = store.channel(m.channelId)
            com.fivecord.Reminders.set(this, m, m.guildId, c?.let { if (it.isPrivate) it.title() else "#" + it.name },
                com.fivecord.Reminders.dueFor(pick.key, System.currentTimeMillis()), reload)
        }
    }

    companion object {
        /** Test hook. */
        @JvmField @Volatile var lastShown: SavedActivity? = null
    }
}
