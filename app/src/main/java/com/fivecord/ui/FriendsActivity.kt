package com.fivecord.ui

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumExtendedFloatingActionButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Button
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fivecord.App
import com.fivecord.R
import com.fivecord.Store.Relationship
import com.fivecord.model.User
import com.fivecord.net.Api
import com.fivecord.net.ApiException
import com.fivecord.ui.kit.Avatar
import com.fivecord.ui.kit.CountBadge
import com.fivecord.ui.kit.EmptyState
import com.fivecord.ui.kit.Group
import com.fivecord.ui.kit.GroupGap
import com.fivecord.ui.kit.Loading
import com.fivecord.ui.kit.Overlay
import com.fivecord.ui.kit.SheetItem
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.TwelveActivity
import com.fivecord.ui.kit.glassOn
import com.fivecord.ui.kit.positionOf
import com.fivecord.ui.kit.rememberStoreTick
import com.fivecord.ui.kit.swipeRightToLeave
import org.json.JSONObject
import java.util.Locale

/**
 * Friends: Online / All / Pending / Blocked as a connected button group, each person a grouped
 * card with their status and quick actions, and "Add friend" by username in a Material dialog.
 * Long-press (or the ⋮ button) opens the same action sheet used everywhere else in 12Cord.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
class FriendsActivity : TwelveActivity() {
    private var tab by mutableIntStateOf(ONLINE)
    private var adding by mutableStateOf(false)
    private var confirm by mutableStateOf<Triple<String, String, Pair<String, () -> Unit>>?>(null)
    private var rowCount = 0

    fun rowCount() = rowCount

    override fun beforeContent(savedInstanceState: Bundle?): Boolean {
        val store = app.store
        tab = when {
            savedInstanceState != null -> savedInstanceState.getInt("tab", ONLINE)
            intent.hasExtra("tab") -> intent.getIntExtra("tab", ONLINE)
            store.incomingRequests() > 0 -> PENDING
            else -> ONLINE
        }
        if (savedInstanceState == null && intent.getBooleanExtra("add", false)) adding = true
        return true
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("tab", tab)
    }

    private fun rows(): List<Relationship> {
        val store = app.store
        val l = store.relationships.values.filter { r ->
            when (tab) {
                ONLINE -> r.type == Relationship.FRIEND && store.presence(r.id) != "offline"
                ALL -> r.type == Relationship.FRIEND
                PENDING -> r.type == Relationship.INCOMING || r.type == Relationship.OUTGOING
                else -> r.type == Relationship.BLOCKED
            }
        }
        return l.sortedWith(compareBy<Relationship> { if (it.type == Relationship.INCOMING) 0 else 1 }
            .thenBy { it.type }.thenBy { it.name().lowercase(Locale.ROOT) })
    }

    @Composable
    override fun Content() {
        val tick = rememberStoreTick()
        val store = app.store
        val scheme = MaterialTheme.colorScheme
        val rows = remember(tick, tab) { rows() }
        rowCount = rows.size
        val online = remember(tick) { store.relationships.values.count { it.type == Relationship.FRIEND && store.presence(it.id) != "offline" } }
        val pending = remember(tick) { store.incomingRequests() }
        val scroll = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
        Scaffold(
            Modifier.nestedScroll(scroll.nestedScrollConnection).swipeRightToLeave { finish(); overridePendingTransition(0, 0) },
            containerColor = if (glassOn) Color.Transparent else scheme.surface,
            topBar = {
                LargeFlexibleTopAppBar(
                    title = { Text("Friends") },
                    subtitle = { Text("$online online") },
                    navigationIcon = { IconButton(onClick = { finish() }) { Sym(R.drawable.mi_arrow_back) } },
                    scrollBehavior = scroll,
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent),
                )
            },
            floatingActionButton = {
                MediumExtendedFloatingActionButton(
                    onClick = { adding = true },
                    icon = { Sym(R.drawable.mi_person_add, filled = true) },
                    text = { Text("Add friend") },
                    expanded = scroll.state.collapsedFraction < 0.5f,
                    modifier = Modifier.testTag("fab"),
                )
            },
        ) { pad ->
            Column(Modifier.fillMaxSize().padding(top = pad.calculateTopPadding())) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
                    TABS.forEachIndexed { i, (label, icon) ->
                        ToggleButton(
                            checked = tab == i,
                            onCheckedChange = { tab = i },
                            modifier = Modifier.weight(if (tab == i) 1.4f else 1f).testTag("tab_$i"),
                            shapes = when (i) {
                                0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                                TABS.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                                else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                            },
                            contentPadding = PaddingValues(horizontal = 8.dp),
                        ) {
                            if (tab == i) { Sym(icon, size = 18.dp, filled = true); Spacer(Modifier.width(6.dp)) }
                            Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (i == PENDING && pending > 0) { Spacer(Modifier.width(4.dp)); CountBadge(pending) }
                        }
                    }
                }
                AnimatedContent(tab, label = "friendsTab") { t ->
                    @Suppress("UNUSED_VARIABLE") val shown = t
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
                        verticalArrangement = Arrangement.spacedBy(GroupGap),
                    ) {
                        when {
                            rows.isEmpty() && !store.ready -> item { Loading() }
                            rows.isEmpty() -> item {
                                when (tab) {
                                    ONLINE -> EmptyState(R.drawable.mi_group, "No one's around", "None of your friends are online right now.")
                                    ALL -> EmptyState(R.drawable.mi_person_add, "No friends yet", "Add someone by their username.")
                                    PENDING -> EmptyState(R.drawable.mi_mail, "All caught up", "No pending friend requests.")
                                    else -> EmptyState(R.drawable.mi_block, "Nobody blocked", "People you block show up here.")
                                }
                            }
                            else -> itemsIndexed(rows, key = { _, r -> r.id }) { i, r -> FriendRow(r, positionOf(i, rows.size), tick) }
                        }
                    }
                }
            }
        }
        if (adding) AddFriendDialog()
        confirm?.let { (title, msg, action) ->
            AlertDialog(
                onDismissRequest = { confirm = null },
                icon = { Sym(R.drawable.mi_person_remove) },
                title = { Text(title) },
                text = { Text(msg) },
                confirmButton = {
                    Button(onClick = { confirm = null; action.second() },
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = scheme.error, contentColor = scheme.onError)) { Text(action.first) }
                },
                dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
            )
        }
    }

    @Composable
    private fun FriendRow(r: Relationship, position: com.fivecord.ui.kit.GroupPosition, tick: Int) {
        val store = app.store
        val scheme = MaterialTheme.colorScheme
        val status = remember(tick, r.id) { store.presence(r.id) }
        val uname = r.user?.username ?: ""
        val sub = when (r.type) {
            Relationship.FRIEND -> store.activity(r.id)?.takeIf { status != "offline" }
                ?: StatusSheet.label(if (status == "offline") "invisible" else status).replace("Invisible", "Offline")
            Relationship.INCOMING -> "Wants to be friends" + if (uname.isEmpty()) "" else " · $uname"
            Relationship.OUTGOING -> "Request sent" + if (uname.isEmpty()) "" else " · $uname"
            else -> "Blocked" + if (uname.isEmpty()) "" else " · $uname"
        }
        Group(position,
            onClick = { r.user?.let { ProfileSheet.show(this, it, null) } },
            onLongClick = { more(r) },
            padding = PaddingValues(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(r.user?.avatarOrDefault(128), size = 44.dp, fallback = r.name(),
                    status = if (r.type == Relationship.FRIEND) status else null)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(r.name(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(sub, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                when (r.type) {
                    Relationship.FRIEND -> {
                        FilledTonalIconButton(onClick = { r.user?.let { ProfileSheet.openDm(this@FriendsActivity, it, null) } }) {
                            Sym(R.drawable.mi_chat_bubble, size = 20.dp)
                        }
                        IconButton(onClick = { more(r) }) { Sym(R.drawable.mi_more_vert, tint = scheme.onSurfaceVariant) }
                    }
                    Relationship.INCOMING -> {
                        FilledTonalIconButton(onClick = { accept(r) },
                            colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = scheme.primaryContainer, contentColor = scheme.onPrimaryContainer)) {
                            Sym(R.drawable.mi_check, size = 20.dp)
                        }
                        IconButton(onClick = { remove(r, null) }) { Sym(R.drawable.mi_close, tint = scheme.error) }
                    }
                    Relationship.OUTGOING -> IconButton(onClick = { remove(r, null) }) { Sym(R.drawable.mi_close, tint = scheme.error) }
                    else -> IconButton(onClick = { more(r) }) { Sym(R.drawable.mi_more_vert, tint = scheme.onSurfaceVariant) }
                }
            }
        }
    }

    @Composable
    private fun AddFriendDialog() {
        var name by remember { mutableStateOf("") }
        var error by remember { mutableStateOf<String?>(null) }
        var sending by remember { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { if (!sending) adding = false },
            icon = { Sym(R.drawable.mi_person_add) },
            title = { Text("Add friend") },
            text = {
                Column {
                    Text("Add friends with their Discord username.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    OutlinedTextField(name, { name = it; error = null }, singleLine = true,
                        label = { Text("Username") }, isError = error != null,
                        supportingText = error?.let { { Text(it) } },
                        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                        modifier = Modifier.fillMaxWidth().testTag("add_name"))
                }
            },
            confirmButton = {
                Button(enabled = !sending && name.isNotBlank(), onClick = {
                    val body = requestBody(name) ?: run { error = "That doesn't look like a username"; return@Button }
                    sending = true
                    val shown = name.trim().removePrefix("@")
                    app.api.post("/users/@me/relationships", body, object : Api.Callback {
                        override fun onResult(r: String) {
                            sending = false; adding = false; tab = PENDING
                            Toast.makeText(this@FriendsActivity, "Friend request sent to $shown", Toast.LENGTH_SHORT).show()
                        }
                        override fun onError(e: ApiException) { sending = false; error = friendError(e) }
                    })
                }) { Text("Send request") }
            },
            dismissButton = { TextButton(onClick = { adding = false }) { Text("Cancel") } },
        )
    }

    private fun requestBody(input: String): JSONObject? {
        val raw = input.trim().removePrefix("@")
        if (raw.isEmpty()) return null
        return try {
            val hash = raw.lastIndexOf('#')
            if (hash > 0 && raw.length - hash == 5) JSONObject().put("username", raw.substring(0, hash)).put("discriminator", raw.substring(hash + 1).toInt())
            else JSONObject().put("username", raw.lowercase(Locale.ROOT)).put("discriminator", JSONObject.NULL)
        } catch (_: Exception) { null }
    }

    private fun accept(r: Relationship) { r.user?.let { addById(this, it, null, null) } }
    private fun remove(r: Relationship, done: String?) = removeRel(this, r.id, done)

    private fun more(r: Relationship) {
        val items = ArrayList<SheetItem>()
        if (r.user != null && r.type != Relationship.BLOCKED) items += SheetItem("Message", R.drawable.mi_chat_bubble)
        if (r.user != null && r.type == Relationship.FRIEND) {
            items += SheetItem("Call", R.drawable.mi_call)
        }
        if (r.user != null) items += SheetItem("View profile", R.drawable.mi_account_circle)
        if (r.type == Relationship.FRIEND && r.user != null) items += SheetItem("Friend nickname", R.drawable.mi_badge)
        when (r.type) {
            Relationship.FRIEND -> items += SheetItem("Remove friend", R.drawable.mi_person_remove, danger = true)
            Relationship.INCOMING -> { items += SheetItem("Accept", R.drawable.mi_check); items += SheetItem("Ignore", R.drawable.mi_close) }
            Relationship.OUTGOING -> items += SheetItem("Cancel request", R.drawable.mi_close)
        }
        items += if (r.type == Relationship.BLOCKED) SheetItem("Unblock", R.drawable.mi_close) else SheetItem("Block", R.drawable.mi_block, danger = true)
        Overlay.sheet(this, r.name(), items) { pick ->
            val u = r.user
            when (pick.label) {
                "Message" -> u?.let { ProfileSheet.openDm(this, it, null) }
                "Call" -> u?.let { ProfileSheet.callUser(this, it) }
                "View profile" -> u?.let { ProfileSheet.show(this, it, null) }
                "Friend nickname" -> u?.let { editNickname(this, it) }
                "Remove friend" -> confirm = Triple("Remove ${r.name()}?", "They'll be removed from your friends list.", "Remove friend" to { remove(r, "Removed ${r.name()}") })
                "Accept" -> accept(r)
                "Ignore", "Cancel request" -> remove(r, null)
                "Unblock" -> remove(r, "Unblocked ${r.name()}")
                "Block" -> confirm = Triple("Block ${r.name()}?", "They won't be able to message you or send you friend requests, and they'll be removed from your friends.",
                    "Block" to { u?.let { blockUser(this, it) } ?: Unit })
            }
        }
    }

    companion object {
        const val ONLINE = 0
        const val ALL = 1
        const val PENDING = 2
        const val BLOCKED = 3
        private val TABS = listOf("Online" to R.drawable.mi_group, "All" to R.drawable.mi_person,
            "Pending" to R.drawable.mi_mail, "Blocked" to R.drawable.mi_block)

        /** Send a friend request to a user by id, or accept theirs if they already sent one. */
        @JvmStatic
        fun addById(act: Activity, u: User, ok: Runnable?, failed: Runnable?) {
            val app = App.get(act)
            app.api.put("/users/@me/relationships/" + u.id, JSONObject(), object : Api.Callback {
                override fun onResult(body: String) {
                    val old = app.store.relationship(u.id)
                    val r = Relationship()
                    r.id = u.id; r.user = u
                    r.type = if (old != null && old.type == Relationship.INCOMING) Relationship.FRIEND else Relationship.OUTGOING
                    if (old != null) r.nickname = old.nickname
                    app.store.relationshipAdd(r)
                    ok?.run()
                }
                override fun onError(e: ApiException) {
                    Toast.makeText(act, friendError(e), Toast.LENGTH_LONG).show()
                    failed?.run()
                }
            })
        }

        /** Remove a friend, ignore / cancel a request, or unblock: all the same DELETE. */
        @JvmStatic
        fun removeRel(act: Activity, userId: String, done: String?) {
            val app = App.get(act)
            app.api.delete("/users/@me/relationships/$userId", object : Api.Callback {
                override fun onResult(body: String) {
                    app.store.relationshipRemove(userId)
                    if (done != null) Toast.makeText(act, done, Toast.LENGTH_SHORT).show()
                }
                override fun onError(e: ApiException) { Toast.makeText(act, friendError(e), Toast.LENGTH_LONG).show() }
            })
        }

        /** Friend nickname: only you see it (friends list, DMs). Empty clears it. */
        @JvmStatic
        fun editNickname(act: Activity, u: User) {
            val app = App.get(act)
            val r = app.store.relationship(u.id)
            Actions.prompt(act, "Friend nickname", "Only you can see this. It shows in your friends list and DMs. Leave empty to remove it.",
                r?.nickname, u.displayName(), "Save") { s ->
                val n = s.trim()
                app.api.patch("/users/@me/relationships/" + u.id, JSONObject().put("nickname", if (n.isEmpty()) JSONObject.NULL else n), object : Api.Callback {
                    override fun onResult(body: String) {
                        app.store.relationshipUpdate(u.id, 0, n.ifEmpty { null })
                        Toast.makeText(act, if (n.isEmpty()) "Nickname removed" else "Nickname saved", Toast.LENGTH_SHORT).show()
                    }
                    override fun onError(e: ApiException) { Toast.makeText(act, friendError(e), Toast.LENGTH_LONG).show() }
                })
            }
        }

        @JvmStatic
        fun blockUser(act: Activity, u: User) {
            val app = App.get(act)
            app.api.put("/users/@me/relationships/" + u.id, JSONObject().put("type", Relationship.BLOCKED), object : Api.Callback {
                override fun onResult(body: String) {
                    val b = Relationship()
                    b.id = u.id; b.user = u; b.type = Relationship.BLOCKED
                    app.store.relationshipAdd(b)
                    Toast.makeText(act, "Blocked " + u.displayName(), Toast.LENGTH_SHORT).show()
                }
                override fun onError(e: ApiException) { Toast.makeText(act, friendError(e), Toast.LENGTH_LONG).show() }
            })
        }

        @JvmStatic
        fun friendError(e: ApiException): String = when {
            e.code == 80000 -> "This user isn't accepting friend requests."
            e.code == 80001 -> "You can't send this user a friend request."
            e.code == 80004 -> "No user with that username. Check the spelling and capitals."
            e.code == 80007 -> "You're already friends."
            e.status == 400 && e.code == 0 -> "Discord wants a captcha check for this. Send the request from the official app or website."
            else -> e.userMessage()
        }
    }
}
