@file:OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)

package com.fivecord.ui

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.TextWatcher
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import com.fivecord.ui.kit.swipeRightToLeave
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SmallExtendedFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.toShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.fivecord.App
import com.fivecord.Bookmarks
import com.fivecord.R
import com.fivecord.Reminders
import com.fivecord.Store
import com.fivecord.model.Attachment
import com.fivecord.model.Channel
import com.fivecord.model.Emoji
import com.fivecord.model.Message
import com.fivecord.model.Reaction
import com.fivecord.model.Sticker
import com.fivecord.model.User
import com.fivecord.net.Api
import com.fivecord.net.ApiException
import com.fivecord.ui.kit.Avatar
import com.fivecord.ui.kit.EmptyState
import com.fivecord.ui.kit.SheetItem
import com.fivecord.ui.kit.ActionSheet
import com.fivecord.ui.kit.Sym
import com.fivecord.ui.kit.TwelveActivity
import com.fivecord.ui.kit.rememberNetBitmap
import com.fivecord.ui.kit.SheetHost
import com.fivecord.ui.theme.StatusColors
import com.fivecord.util.CameraProvider
import com.fivecord.util.EmojiData
import com.fivecord.util.EmojiSpan
import com.fivecord.util.ImagePrep
import com.fivecord.util.LinkTouch
import com.fivecord.util.Markdown
import com.fivecord.util.Palette
import com.fivecord.util.Perms
import com.fivecord.util.Snowflake
import com.fivecord.util.TimeFmt
import com.fivecord.voice.Calls
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors
import java.util.regex.Matcher
import java.util.regex.Pattern
import kotlin.math.roundToInt

/**
 * A channel, DM or thread: the message history (newest at the bottom), the message box with
 * files, emoji, stickers, GIFs and voice messages, replies and edits, reactions, and the menus.
 */
class ChatActivity : TwelveActivity() {

    private lateinit var store: Store
    lateinit var channelId: String; private set
    private var guildId: String? = null
    private lateinit var md: Markdown
    private lateinit var extras: MessageExtras
    private lateinit var input: EditText
    private lateinit var autoList: ListView
    private lateinit var auto: Autocomplete
    private val handler = Handler(Looper.getMainLooper())
    private val sheet = SheetHost()

    // ---- state the screen draws from ---------------------------------------------------
    private val messages = mutableStateListOf<Message>()
    /** Bumped when a message changes in place (reactions, edits): per message, and for all. */
    private val rev = mutableStateMapOf<String, Int>()
    private var allRev by mutableIntStateOf(0)
    private var chromeRev by mutableIntStateOf(0)
    private var headerText by mutableStateOf("")
    private var loading by mutableStateOf(false)
    private var emptyText by mutableStateOf<String?>(null)
    private var statusText by mutableStateOf<String?>(null)
    private var subtitle by mutableStateOf<String?>(null)
    private var atLatest by mutableStateOf(true)
    private var highlightId by mutableStateOf<String?>(null)
    private var replyTo by mutableStateOf<Message?>(null)
    private var editing by mutableStateOf<Message?>(null)
    private var replyPing by mutableStateOf(true)
    private var canSend by mutableStateOf(true)
    private var canAttach by mutableStateOf(true)
    private var hasText by mutableStateOf(false)
    private var slowLabel by mutableStateOf<String?>(null)
    private var typers by mutableStateOf<List<Store.Typer>>(emptyList())
    private val pending = mutableStateListOf<ImagePrep.Result>()
    private var preparingCount by mutableIntStateOf(0)
    private var recording by mutableStateOf(false)
    private var voiceMs by mutableStateOf(0L)
    private var voiceLevel by mutableStateOf(0f)
    private var autoShowing by mutableStateOf(false)
    private var dialog by mutableStateOf<(@Composable () -> Unit)?>(null)
    private var scrollRequest by mutableStateOf<Pair<Int, Int>?>(null) // (message index or -1 for bottom, nonce)
    private var scrollNonce = 0

    private var showAvatars = true
    private var compact = false
    private var loaded = false
    private var loadingOlder = false
    private var loadingNewer = false
    private var reachedTop = false
    private var resumed = false
    private var wasDisconnected = false
    private var unreadAfter: String? = null
    private var lastTypingSent = 0L
    private var lastAckedId: String? = null
    private var lastAckAt = 0L
    private var attachGen = 0
    private var cameraUri: Uri? = null
    private var recorder: VoiceRecorder? = null
    private var loadGen = 0
    private var showingSaved = false
    /** Custom emoji picked from the picker by name, so ":name:" maps back to exactly that one. */
    private val pickedEmoji = HashMap<String, Emoji>()

    // ---- setup -----------------------------------------------------------------------------

    override fun beforeContent(savedInstanceState: Bundle?): Boolean {
        lastCreated = this
        if (!app.loggedIn()) { startActivity(Intent(this, LoginActivity::class.java)); finish(); return false }
        store = app.store
        md = Markdown(this, store)
        channelId = intent.getStringExtra(EXTRA_CHANNEL) ?: run { finish(); return false }
        guildId = intent.getStringExtra(EXTRA_GUILD)
        compact = app.prefs.compact()
        showAvatars = app.prefs.dmAvatars() && !compact
        val d = resources.displayMetrics.density
        extras = MessageExtras(this, md, reactionHandler).apply {
            maxW = minOf(resources.displayMetrics.widthPixels - ((if (showAvatars) 92 else 40) * d).toInt(), (320 * d).toInt())
            maxH = (260 * d).toInt()
            guildId = this@ChatActivity.guildId
            onChanged = Runnable {
                for (x in messages) if (x.poll != null) x.rendered = null
                allRev++
            }
        }
        Thread({ EmojiData.get(this) }, "emoji-preload").start()
        input = makeInput()
        autoList = ListView(this).apply {
            visibility = View.GONE
            divider = null
            tag = "autocomplete"
            viewTreeObserver.addOnGlobalLayoutListener { autoShowing = visibility == View.VISIBLE }
        }
        auto = Autocomplete(this, input, autoList, guildId, channelId, pickedEmoji) { messages }
        if (savedInstanceState?.getString("camera_uri") != null) cameraUri = Uri.parse(savedInstanceState.getString("camera_uri"))
        updatePermissions()
        updateSubtitle()
        val opened = store.channel(channelId)
        if (opened != null && opened.isUnread) unreadAfter = opened.lastReadId
        val jump = intent.getStringExtra(EXTRA_JUMP)
        if (jump != null) jumpTo(jump) else loadInitial()
        if (savedInstanceState == null) {
            val shared = intent.getStringExtra(EXTRA_SHARE_TEXT) ?: app.prefs.draft(channelId) // what you were writing here last time
            if (shared != null && input.isEnabled) { input.setText(shared); input.setSelection(input.length()) }
            @Suppress("DEPRECATION")
            val files: ArrayList<Uri>? = intent.getParcelableArrayListExtra(EXTRA_SHARE_FILES)
            if (!files.isNullOrEmpty()) attach(files)
            if (intent.getBooleanExtra(EXTRA_CALL, false)) startCall() // "Call" from Friends or the quick-call widget
        }
        return true
    }

    private fun makeInput(): EditText = EditText(this).apply {
        tag = "input"
        background = null
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        val d = resources.displayMetrics.density
        setPadding((4 * d).toInt(), (12 * d).toInt(), (4 * d).toInt(), (12 * d).toInt())
        inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        maxLines = 6
        addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, before: Int, count: Int) { if (count > 0) sendTyping() }
            override fun afterTextChanged(s: Editable?) { hasText = !s.isNullOrBlank() }
        })
    }

    /** Typing/activity events and the online count for this channel (what the official client asks for). */
    private fun subscribeGuild() {
        val g = guildId ?: return
        if (store.state != Store.ConnState.CONNECTED) return
        app.gateway.requestMemberList(g, channelId, 1)
        app.gateway.requestChannelCounts(g, channelId)
    }

    override fun onResume() {
        super.onResume()
        subscribeGuild()
        resumed = true
        store.addListener(listener)
        store.openChannelId = channelId
        app.notifier.cancel(channelId)
        updateStatus()
        scheduleAck()
        updateTyping()
        updateSlowmode()
        Calls.get().addListener(callListener)
        chromeRev++
    }

    override fun onPause() {
        super.onPause()
        if (editing == null) app.prefs.setDraft(channelId, input.text.toString())
        if (recorder != null) { // never send something by accident: leaving the chat throws the recording away
            cancelVoice()
            Toast.makeText(this, "Voice message discarded", Toast.LENGTH_SHORT).show()
        }
        handler.removeCallbacks(slowTick)
        Calls.get().removeListener(callListener)
        resumed = false
        store.removeListener(listener)
        if (channelId == store.openChannelId) store.openChannelId = null
        handler.removeCallbacks(ackRunnable)
        handler.removeCallbacks(typingTick)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (isFinishing) { clearAttachment(); AudioPlayer.stopAll() } // drop copies of files that were never sent
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            app.images.trim()
            for (m in messages) m.rendered = null
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        cameraUri?.let { outState.putString("camera_uri", it.toString()) }
    }

    /** The call button turns green ("Join call") while someone is in a call here. */
    private val callListener = Calls.Listener { chromeRev++ }

    private fun bump(m: Message) { rev[m.id] = (rev[m.id] ?: 0) + 1 }

    // ---- UI ------------------------------------------------------------------------------------

    @Composable
    override fun Content() {
        val scheme = MaterialTheme.colorScheme
        BackHandler(enabled = autoShowing) { auto.hide() }
        Scaffold(
            // Swipe right to go back to the server list or your messages.
            modifier = Modifier.swipeRightToLeave(!autoShowing) { finish(); overridePendingTransition(0, 0) },
            topBar = { TopBar() },
            containerColor = scheme.surface,
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0),
        ) { pad ->
            Column(Modifier.fillMaxSize().padding(pad).imePadding()) {
                AnimatedVisibility(statusText != null) {
                    Surface(color = scheme.tertiaryContainer, shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Sym(R.drawable.mi_cloud_off, tint = scheme.onTertiaryContainer, size = 18.dp)
                            Spacer(Modifier.width(10.dp))
                            Text(statusText ?: "", style = MaterialTheme.typography.labelLarge, color = scheme.onTertiaryContainer,
                                modifier = Modifier.testTag("status"))
                        }
                    }
                }
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    MessageList()
                }
                Bottom()
            }
        }
        ActionSheet(sheet)
        dialog?.invoke()
    }

    @Composable
    private fun TopBar() {
        val scheme = MaterialTheme.colorScheme
        @Suppress("UNUSED_VARIABLE") val r = chromeRev + allRev
        val c = store.channel(channelId)
        val title = c?.title() ?: intent.getStringExtra(EXTRA_TITLE) ?: ""
        TopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(containerColor = scheme.surfaceContainer),
            navigationIcon = { IconButton(onClick = { finish() }, modifier = Modifier.testTag("back")) { Sym(R.drawable.mi_arrow_back) } },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clip(RoundedCornerShape(16.dp)).clickable {
                        val u = c?.takeIf { it.type == Channel.DM }?.recipients?.firstOrNull()
                        if (u != null) ProfileSheet.show(this, u, null)
                        else if (guildId != null) MembersActivity.open(this, channelId, guildId)
                    }.testTag("chat_title").padding(end = 8.dp)) {
                    HeaderPicture(c)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(if (c != null && !c.isPrivate) c.name ?: title else title,
                            style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        subtitle?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("subtitle"))
                        }
                    }
                }
            },
            actions = {
                if (c != null && (c.type == Channel.DM || c.type == Channel.GROUP_DM || c.isVoice)) {
                    val k = Calls.get()
                    val here = k.active() && channelId == k.channelId()
                    val live = here || (c.isPrivate && k.joinable(channelId))
                    IconButton(onClick = { startCall() }, modifier = Modifier.testTag("call")) {
                        Sym(if (c.isVoice) R.drawable.mi_phone_in_talk else R.drawable.mi_call,
                            tint = if (live) StatusColors.online else LocalContentColorOrDefault())
                    }
                }
                IconButton(onClick = { SearchActivity.openSearch(this@ChatActivity, channelId, guildId, REQ_FIND) },
                    modifier = Modifier.testTag("search")) { Sym(R.drawable.mi_search) }
                IconButton(onClick = { overflow() }, modifier = Modifier.testTag("more")) { Sym(R.drawable.mi_more_vert) }
            },
        )
    }

    @Composable
    private fun LocalContentColorOrDefault(): Color = androidx.compose.material3.LocalContentColor.current

    /** DMs: the person's picture with their status; group DMs: the group picture; channels: a # in a shape. */
    @Composable
    private fun HeaderPicture(c: Channel?) {
        val scheme = MaterialTheme.colorScheme
        if (c != null && c.isPrivate) {
            if (c.type == Channel.DM && c.recipients.isNotEmpty()) {
                val u = c.recipients[0]
                Avatar(u.avatarOrDefault(64), size = 36.dp, status = store.presence(u.id), fallback = u.displayName(),
                    modifier = Modifier.testTag("header_pic"))
            } else {
                val url = c.icon?.let { User.cdn + "/channel-icons/" + c.id + "/" + it + ".png?size=64" }
                    ?: c.recipients.firstOrNull()?.avatarOrDefault(64)
                Avatar(url, size = 36.dp, fallback = c.title(), shape = MaterialShapes.Cookie6Sided.toShape(),
                    modifier = Modifier.testTag("header_pic"))
            }
        } else {
            val icon = when {
                c == null -> R.drawable.mi_tag
                c.isThread -> R.drawable.mi_forum
                c.isVoice -> R.drawable.mi_volume_up
                else -> R.drawable.mi_tag
            }
            Box(Modifier.size(36.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(scheme.secondaryContainer),
                contentAlignment = Alignment.Center) {
                Sym(icon, tint = scheme.onSecondaryContainer, size = 20.dp)
            }
        }
    }

    @Composable
    private fun MessageList() {
        val scheme = MaterialTheme.colorScheme
        val state = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val n = messages.size
        // scroll requests from the logic below (send, jump, open)
        LaunchedEffect(scrollRequest) {
            val req = scrollRequest ?: return@LaunchedEffect
            if (req.first < 0) state.scrollToItem(0)
            else {
                val lazy = messages.size - 1 - req.first
                if (lazy >= 0) state.animateScrollToItem(lazy, -state.layoutInfo.viewportSize.height / 4)
            }
        }
        // paging: older at the top (the end of the reversed list), newer at the bottom while away from the present
        val first = state.firstVisibleItemIndex
        val lastVisible = state.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
        LaunchedEffect(first, lastVisible, n) {
            if (loaded && n > 0 && lastVisible >= n - 3 && !loadingOlder && !reachedTop) loadOlder()
            if (loaded && n > 0 && !atLatest && !loadingNewer && first <= 1) loadNewer()
            if (first == 0) scheduleAck()
        }
        atBottomNow = first <= 1
        LazyColumn(
            state = state,
            reverseLayout = true,
            modifier = Modifier.fillMaxSize().testTag("messages"),
            contentPadding = PaddingValues(top = 8.dp, bottom = 8.dp),
        ) {
            items(n, key = { messages[n - 1 - it].let { m -> m.nonce?.takeIf { m.pending } ?: m.id } }) { li ->
                val i = n - 1 - li
                val m = messages[i]
                val prev = if (i > 0) messages[i - 1] else null
                MessageRow(m, prev, i)
            }
            item(key = "header") {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    if (reachedTop && loaded) {
                        Box(Modifier.size(64.dp).clip(MaterialShapes.Cookie9Sided.toShape()).background(scheme.primaryContainer),
                            contentAlignment = Alignment.Center) {
                            Sym(R.drawable.mi_waving_hand, tint = scheme.onPrimaryContainer, size = 32.dp)
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    if (headerText.isNotEmpty()) {
                        Text(headerText, style = if (reachedTop) MaterialTheme.typography.titleLargeEmphasized else MaterialTheme.typography.bodyMedium,
                            color = if (reachedTop) scheme.onSurface else scheme.onSurfaceVariant, modifier = Modifier.testTag("history_header"))
                    }
                    if (loadingOlder) LoadingIndicator(Modifier.size(40.dp).align(Alignment.CenterHorizontally))
                }
            }
        }
        if (n == 0) {
            when {
                loading -> LoadingBox()
                emptyText != null -> EmptyState(R.drawable.mi_chat_bubble, emptyText!!, if (!loaded) "Tap to try again" else null,
                    modifier = Modifier.fillMaxSize().clickable(enabled = !loaded) { loadInitial() }.testTag("empty"))
            }
        }
        // back to the newest messages
        val away = !atLatest || first > 8
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.BottomEnd) {
            AnimatedVisibility(away, enter = scaleIn() + fadeIn(), exit = scaleOut() + fadeOut()) {
                SmallExtendedFloatingActionButton(
                    onClick = { if (!atLatest) loadInitial() else scope.launch { state.animateScrollToItem(0) } },
                    icon = { Sym(R.drawable.mi_arrow_downward, size = 20.dp) },
                    text = { Text(if (!atLatest) "Jump to present" else "Newest") },
                    modifier = Modifier.testTag("jump_present"),
                )
            }
        }
    }

    /** Whether the newest message is on screen (for acks and following new messages). */
    private var atBottomNow = true

    @Composable
    private fun LoadingBox() {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(64.dp).testTag("progress")) }
    }

    @Composable
    private fun MessageRow(m: Message, prev: Message?, index: Int) {
        val scheme = MaterialTheme.colorScheme
        @Suppress("UNUSED_VARIABLE") val r = (rev[m.id] ?: 0) + allRev
        val me = store.me
        val mine = me != null && m.author != null && m.author.id == me.id
        val firstNew = unreadAfter != null && !m.pending && Snowflake.compare(m.id, unreadAfter) > 0 &&
            (if (prev == null) reachedTop else Snowflake.compare(prev.id, unreadAfter) <= 0) && !mine
        val grouped = !firstNew && prev != null && m.referenced == null && m.type != 19 && !m.isSystem && !prev.isSystem &&
            prev.author != null && m.author != null && prev.author.id == m.author.id &&
            Snowflake.time(m.id) - Snowflake.time(prev.id) < GROUP_MS

        if (hiddenBlocked(m)) {
            if (prev != null && hiddenBlocked(prev)) return
            val run = ArrayList<String>()
            var j = index
            while (j < messages.size && hiddenBlocked(messages[j])) { run.add(messages[j].id); j++ }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).clip(RoundedCornerShape(12.dp))
                .clickable { shownBlocked.addAll(run); allRev++ }.padding(8.dp).testTag("blocked_" + m.id),
                verticalAlignment = Alignment.CenterVertically) {
                Sym(R.drawable.mi_block, tint = scheme.onSurfaceVariant, size = 16.dp)
                Spacer(Modifier.width(8.dp))
                Text(run.size.toString() + (if (run.size == 1) " blocked message" else " blocked messages") + " · Show",
                    style = MaterialTheme.typography.labelLarge, color = scheme.onSurfaceVariant)
            }
            return
        }

        if (firstNew) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).testTag("new_divider"),
                verticalAlignment = Alignment.CenterVertically) {
                HorizontalDivider(Modifier.weight(1f), color = scheme.error)
                Surface(color = scheme.error, shape = RoundedCornerShape(50)) {
                    Text("New", style = MaterialTheme.typography.labelSmall, color = scheme.onError,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp))
                }
            }
        }

        val mentioned = !m.isSystem && !mine && store.mentionsMe(m)
        val bg by animateColorAsState(
            when {
                m.id == highlightId -> scheme.primaryContainer
                mentioned -> scheme.tertiaryContainer.copy(alpha = 0.45f)
                else -> Color.Transparent
            }, label = "row")
        val haptic = LocalHapticFeedback.current
        val swipe = remember { Animatable(0f) }
        val scope = rememberCoroutineScope()
        val trigger = with(LocalDensity.current) { 64.dp.toPx() }
        val canSwipe = app.prefs.swipeReply() && canSend && !m.isSystem && !m.pending
        Box(Modifier.fillMaxWidth()) {
            // the reply arrow behind a row being swiped
            if (swipe.value < -8f) {
                val p = (-swipe.value / trigger).coerceIn(0f, 1f)
                Box(Modifier.align(Alignment.CenterEnd).padding(end = 20.dp).size(36.dp)
                    .graphicsLayer { scaleX = p; scaleY = p; alpha = p }
                    .clip(MaterialShapes.Cookie6Sided.toShape()).background(scheme.primaryContainer),
                    contentAlignment = Alignment.Center) {
                    Sym(R.drawable.mi_reply, tint = scheme.onPrimaryContainer, size = 20.dp)
                }
            }
            Row(
                Modifier.fillMaxWidth()
                    .offset { IntOffset(swipe.value.roundToInt(), 0) }
                    .padding(horizontal = 8.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(bg)
                    .then(if (canSwipe) Modifier.pointerInput(m.id) {
                        var fired = false
                        detectHorizontalDragGestures(
                            onDragStart = { fired = false },
                            onDragEnd = {
                                if (swipe.value <= -trigger) { setMode(m, null); focusInput() }
                                scope.launch { swipe.animateTo(0f) }
                            },
                            onDragCancel = { scope.launch { swipe.animateTo(0f) } },
                        ) { change, dx ->
                            val next = (swipe.value + dx).coerceIn(-trigger * 1.4f, 0f)
                            if (next != 0f || swipe.value != 0f) change.consume()
                            if (!fired && next <= -trigger) { fired = true; haptic.performHapticFeedback(HapticFeedbackType.GestureThresholdActivate) }
                            scope.launch { swipe.snapTo(next) }
                        }
                    } else Modifier)
                    .combinedClickable(onClick = {}, onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); showMenu(m) })
                    .alpha(if (m.pending) 0.55f else 1f)
                    .padding(start = 8.dp, end = 8.dp, top = if (grouped) 1.dp else if (compact) 4.dp else 8.dp, bottom = if (grouped || compact) 1.dp else 2.dp)
                    .testTag("message_" + m.id),
            ) {
                if (showAvatars) {
                    val noAvatar = grouped || (m.isSystem && m.type != 3) || m.author == null
                    Box(Modifier.width(52.dp)) {
                        if (!noAvatar) {
                            val au = if (m.memberAvatar != null && guildId != null)
                                User.cdn + "/guilds/" + guildId + "/users/" + m.author.id + "/avatars/" + m.memberAvatar + ".png?size=128"
                            else m.author.avatarOrDefault(128)
                            Avatar(au, size = 40.dp, fallback = m.author.displayName(),
                                modifier = Modifier.padding(top = 2.dp).clip(CircleShape)
                                    .clickable { ProfileSheet.show(this@ChatActivity, m.author, guildId) }.testTag("avatar"))
                        } else if (grouped) {
                            // the time of a grouped message, quietly
                        }
                    }
                }
                Column(Modifier.weight(1f)) {
                    ReplyLine(m)
                    if (!grouped) {
                        Row(verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.clickable(enabled = m.author != null) { ProfileSheet.show(this@ChatActivity, m.author, guildId) }) {
                            val color = if (m.author == null) 0 else store.roleColor(guildId, m.author.id, m.memberRoles)
                            EffectName(store.displayName(guildId, m.author, m.nick), if (color != 0) Color(color) else scheme.onSurface,
                                MaterialTheme.typography.titleSmall, Modifier.weight(1f, fill = false).testTag("author"),
                                mine = store.me != null && m.author?.id == store.me.id)
                            if (m.author?.bot == true) {
                                Spacer(Modifier.width(6.dp))
                                Surface(color = scheme.primary, shape = RoundedCornerShape(6.dp)) {
                                    Text("APP", style = MaterialTheme.typography.labelSmall, color = scheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp))
                                }
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(if (m.pending) "Sending…" else TimeFmt.message(this@ChatActivity, Snowflake.time(m.id)),
                                style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant, maxLines = 1)
                            if (m.pinned) {
                                Spacer(Modifier.width(4.dp))
                                Sym(R.drawable.mi_push_pin, tint = scheme.onSurfaceVariant, size = 14.dp)
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                    }
                    val text = render(m)
                    if (text.isNotEmpty()) Body(m, text)
                    if (hasExtras(m)) Extras(m)
                    if (m.reactions.isNotEmpty()) Reactions(m)
                }
            }
        }
    }

    /** "↪ @Name: their text" above a reply, or "Name used /command" above a bot's answer. */
    @Composable
    private fun ReplyLine(m: Message) {
        val scheme = MaterialTheme.colorScheme
        val ref = m.referenced
        val (icon, text, onClick) = when {
            ref != null -> {
                var rc = Markdown.plain(ref.content)
                if (rc.isEmpty() && ref.attachments.isNotEmpty()) rc = "[attachment]"
                Triple(R.drawable.mi_reply, "@" + store.displayName(guildId, ref.author, ref.nick) + "  " + rc,
                    { ref.id?.let { jumpTo(it) }; Unit })
            }
            m.type == 19 -> Triple(R.drawable.mi_reply, "Original message was deleted", null)
            m.interactionName != null && m.interactionUser != null ->
                Triple(R.drawable.mi_terminal, m.interactionUser + " used /" + m.interactionName, null)
            else -> return
        }
        Row(Modifier.padding(top = 2.dp, bottom = 2.dp).clip(RoundedCornerShape(10.dp))
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .background(scheme.surfaceContainerHigh).padding(horizontal = 8.dp, vertical = 4.dp).testTag("reply"),
            verticalAlignment = Alignment.CenterVertically) {
            Sym(icon, tint = scheme.onSurfaceVariant, size = 14.dp)
            Spacer(Modifier.width(6.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

    /** The message text: Markdown spans, custom emoji and tappable links, drawn by a TextView. */
    @Composable
    private fun Body(m: Message, text: CharSequence) {
        val color = MaterialTheme.colorScheme.onSurface.toArgb()
        AndroidView(
            factory = { ctx ->
                TextView(ctx).apply {
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                    setLineSpacing(0f, 1.1f)
                    setOnTouchListener(LinkTouch.INSTANCE)
                    tag = "content"
                }
            },
            update = { tv ->
                tv.setTextColor(color)
                if (tv.getTag(R.id.tag_message) !== text) {
                    tv.setTag(R.id.tag_message, text)
                    tv.text = text
                    EmojiSpan.bind(tv, app.images)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
    }

    private fun hasExtras(m: Message): Boolean =
        m.attachments.isNotEmpty() || m.embeds.isNotEmpty() || m.stickers.isNotEmpty() || m.poll != null ||
            m.components != null || m.threadId != null || m.type == 3 ||
            (m.content != null && m.content.length > 8 && Actions.INVITE.matcher(m.content).find())

    /** Files, embeds, stickers, polls, bot components, invites and call cards (the shared Views). */
    @Composable
    private fun Extras(m: Message) {
        val r = (rev[m.id] ?: 0) + allRev
        AndroidView(
            factory = { ctx ->
                LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL; tag = "attachments" }
            },
            update = { ll ->
                if (ll.getTag(R.id.tag_message) != m || ll.getTag(R.id.tag_image_url) != r) {
                    ll.setTag(R.id.tag_message, m)
                    ll.setTag(R.id.tag_image_url, r)
                    extras.bind(m, ll, FlowLayout(this))
                    if (m.type == 3) { ll.addView(CallCard.make(this, m, store, joinCall), 0); ll.visibility = View.VISIBLE }
                }
            },
            onReset = { ll -> ll.setTag(R.id.tag_message, null) },
            modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        )
    }

    /** Reaction pills: yours are filled; super reactions get a ring in their colors. */
    @Composable
    private fun Reactions(m: Message) {
        val scheme = MaterialTheme.colorScheme
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            for (rx in ArrayList(m.reactions)) {
                val on = rx.me
                val container by animateColorAsState(if (on) scheme.primaryContainer else scheme.surfaceContainerHigh, label = "reaction")
                val shape = RoundedCornerShape(if (on) 12.dp else 50.dp)
                Row(
                    Modifier.clip(shape).background(container)
                        .then(if (rx.burst) Modifier.border(1.5.dp,
                            rx.colors?.firstOrNull()?.let { Color(it) } ?: scheme.tertiary, shape) else Modifier)
                        .combinedClickable(onClick = { reactionHandler.toggle(m, rx) }, onLongClick = { reactionHandler.showWho(m, rx) })
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                        .testTag("reaction_" + rx.emoji.name),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    EmojiGlyph(rx.emoji, 20.dp)
                    Spacer(Modifier.width(6.dp))
                    AnimatedContent(rx.count, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "count") { c ->
                        Text(c.toString(), style = MaterialTheme.typography.labelLarge,
                            color = if (on) scheme.onPrimaryContainer else scheme.onSurfaceVariant)
                    }
                }
            }
            if (canReact() && !m.pending) {
                Box(Modifier.clip(RoundedCornerShape(50.dp)).background(scheme.surfaceContainerHigh)
                    .clickable { reactionHandler.addReaction(m) }.padding(horizontal = 10.dp, vertical = 5.dp)
                    .testTag("add_reaction")) {
                    Sym(R.drawable.mi_add_reaction, tint = scheme.onSurfaceVariant, size = 20.dp)
                }
            }
        }
    }

    @Composable
    private fun EmojiGlyph(e: Emoji, size: androidx.compose.ui.unit.Dp) {
        if (e.isCustom) {
            val px = with(LocalDensity.current) { size.roundToPx() }
            val bm = rememberNetBitmap(e.url(64), px)
            if (bm != null) Image(bm.asImageBitmap(), e.name, contentScale = ContentScale.Fit, modifier = Modifier.size(size))
            else Box(Modifier.size(size))
        } else Text(e.name, style = MaterialTheme.typography.bodyLarge)
    }

    // ---- bottom: typing, reply/edit, files, message box ------------------------------------------

    @Composable
    private fun Bottom() {
        val scheme = MaterialTheme.colorScheme
        @Suppress("UNUSED_VARIABLE") val r = chromeRev
        val c = store.channel(channelId)
        Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
            Typing()
            Box(Modifier.fillMaxWidth()
                .then(if (autoShowing) Modifier.padding(horizontal = 12.dp).clip(RoundedCornerShape(24.dp)).background(scheme.surfaceContainerHigh) else Modifier)
                .heightIn(max = 240.dp)) {
                AndroidView(factory = { FrameLayout(it).apply { (autoList.parent as? ViewGroup)?.removeView(autoList); addView(autoList) } },
                    modifier = Modifier.fillMaxWidth())
            }
            if (c != null && c.isRequest) { RequestBar(c); return@Column }
            ModeBar()
            AttachTray()
            if (recording) VoiceBar() else Composer()
        }
    }

    @Composable
    private fun Typing() {
        val scheme = MaterialTheme.colorScheme
        val who = typers
        AnimatedVisibility(who.isNotEmpty(), enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp).testTag("typing"),
                verticalAlignment = Alignment.CenterVertically) {
                TypingIndicator()
                Spacer(Modifier.width(8.dp))
                for (t in who.take(2)) {
                    Avatar(t.user?.avatarOrDefault(64), size = 20.dp, fallback = t.name, modifier = Modifier.padding(end = 2.dp))
                }
                Spacer(Modifier.width(6.dp))
                if (who.isNotEmpty()) {
                    val a = who[0].name
                    Text(buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(a) }
                        when (who.size) {
                            1 -> append(" " + (who[0].phrase ?: "is typing") + "…")
                            2 -> { append(" and "); withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(who[1].name) }; append(" are typing…") }
                            else -> { append(", "); withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(who[1].name) }
                                append(", and " + (who.size - 2) + " more are typing…") }
                        }
                    }, style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("typing_text"))
                }
            }
        }
    }

    @Composable
    private fun TypingDots() {
        val t = rememberInfiniteTransition(label = "typing")
        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            repeat(3) { i ->
                val y by t.animateFloat(0f, -4f, infiniteRepeatable(tween(400, delayMillis = i * 130), RepeatMode.Reverse), label = "dot$i")
                Box(Modifier.offset(y = y.dp).size(6.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary))
            }
        }
    }

    @Composable
    private fun ModeBar() {
        val scheme = MaterialTheme.colorScheme
        val reply = replyTo
        val edit = editing
        AnimatedVisibility(reply != null || edit != null, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Surface(color = scheme.secondaryContainer, shape = RoundedCornerShape(20.dp),
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 4.dp).testTag("mode_bar")) {
                Row(Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Sym(if (edit != null) R.drawable.mi_edit else R.drawable.mi_reply, tint = scheme.onSecondaryContainer, size = 18.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (edit != null) "Editing message" else "Replying to " + store.displayName(guildId, reply?.author, reply?.nick),
                        style = MaterialTheme.typography.labelLarge, color = scheme.onSecondaryContainer,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).testTag("mode_text"),
                    )
                    val mine = reply?.author != null && store.me != null && reply.author.id == store.me.id
                    if (reply != null && !mine) {
                        TextButton(onClick = { replyPing = !replyPing }, modifier = Modifier.testTag("mode_ping")) {
                            Sym(R.drawable.mi_alternate_email, size = 16.dp,
                                tint = if (replyPing) scheme.primary else scheme.onSurfaceVariant)
                            Spacer(Modifier.width(4.dp))
                            Text(if (replyPing) "ON" else "OFF", color = if (replyPing) scheme.primary else scheme.onSurfaceVariant)
                        }
                    }
                    IconButton(onClick = { if (editing != null) input.setText(""); setMode(null, null) },
                        modifier = Modifier.testTag("mode_cancel")) { Sym(R.drawable.mi_close, size = 20.dp) }
                }
            }
        }
    }

    @Composable
    private fun AttachTray() {
        val scheme = MaterialTheme.colorScheme
        AnimatedVisibility(pending.isNotEmpty() || preparingCount > 0, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp).testTag("attach_bar")) {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(pending.size) { i ->
                        val f = pending[i]
                        val spoiler = f.fileName.startsWith("SPOILER_")
                        Box(Modifier.size(76.dp).clip(RoundedCornerShape(18.dp)).background(scheme.surfaceContainerHighest)
                            .clickable { fileMenu(f) }.testTag("pending_" + f.fileName)) {
                            val thumb = f.thumb
                            if (thumb != null) Image(thumb.asImageBitmap(), f.fileName, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                            else Column(Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center) {
                                Sym(R.drawable.mi_insert_drive_file, tint = scheme.onSurfaceVariant, size = 22.dp)
                                Text(f.fileName, style = MaterialTheme.typography.labelSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center)
                            }
                            if (spoiler) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)), contentAlignment = Alignment.Center) {
                                Text("SPOILER", style = MaterialTheme.typography.labelSmall, color = Color.White)
                            }
                            if (f.description != null) Surface(color = Color.Black.copy(alpha = 0.7f), shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.padding(4.dp).testTag("pending_alt")) {
                                Text("ALT", style = MaterialTheme.typography.labelSmall, color = Color.White, modifier = Modifier.padding(horizontal = 4.dp))
                            }
                            Box(Modifier.align(Alignment.TopEnd).padding(4.dp).size(24.dp).clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.7f)).clickable { pending.remove(f); f.discard() },
                                contentAlignment = Alignment.Center) {
                                Sym(R.drawable.mi_close, tint = Color.White, size = 16.dp)
                            }
                        }
                    }
                    items(preparingCount) {
                        Box(Modifier.size(76.dp).clip(RoundedCornerShape(18.dp)).background(scheme.surfaceContainerHighest),
                            contentAlignment = Alignment.Center) { LoadingIndicator(Modifier.size(36.dp)) }
                    }
                }
                Text(attachInfo(), style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp).testTag("attach_text"))
            }
        }
    }

    private fun attachInfo(): String {
        val total = pending.sumOf { it.length() }
        var info = if (pending.size == 1) pending[0].fileName + " · " + ImagePrep.humanSize(total)
        else pending.size.toString() + " files · " + ImagePrep.humanSize(total)
        if (pending.size == 1 && pending[0].width > 0) info += " · " + pending[0].width + "×" + pending[0].height + if (pending[0].resized) " (resized)" else ""
        if (pending.isEmpty()) info = "Preparing…" else if (preparingCount > 0) info += " · preparing $preparingCount…"
        return info
    }

    @Composable
    private fun Composer() {
        val scheme = MaterialTheme.colorScheme
        val textColor = scheme.onSurface.toArgb()
        val hintColor = scheme.onSurfaceVariant.toArgb()
        val sendable = hasText || (pending.isNotEmpty() && editing == null)
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp), verticalAlignment = Alignment.Bottom) {
            val attachOn = canAttach && editing == null
            FilledTonalIconButton(onClick = { chooseAttachment() }, enabled = attachOn, shapes = IconButtonDefaults.shapes(),
                modifier = Modifier.padding(bottom = 4.dp).size(48.dp).testTag("attach")) {
                Sym(R.drawable.mi_add)
            }
            Spacer(Modifier.width(6.dp))
            Surface(color = scheme.surfaceContainerHigh, shape = RoundedCornerShape(26.dp), modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(start = 14.dp)) {
                    AndroidView(
                        factory = { (input.parent as? ViewGroup)?.removeView(input); input },
                        update = { it.setTextColor(textColor); it.setHintTextColor(hintColor) },
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { openPicker() }, enabled = canSend, modifier = Modifier.padding(bottom = 4.dp).testTag("emoji")) {
                        Sym(R.drawable.mi_mood)
                    }
                }
            }
            Spacer(Modifier.width(6.dp))
            val showMic = !sendable && attachOn && canSend
            AnimatedContent(showMic, transitionSpec = { (scaleIn() + fadeIn()) togetherWith (scaleOut() + fadeOut()) },
                label = "send", modifier = Modifier.padding(bottom = 4.dp)) { mic ->
                if (mic) {
                    FilledTonalIconButton(onClick = { startVoice() }, shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.size(48.dp).testTag("voice")) { Sym(R.drawable.mi_mic) }
                } else {
                    val slow = slowLabel != null
                    FilledIconButton(onClick = { send() }, enabled = canSend, shapes = IconButtonDefaults.shapes(),
                        modifier = Modifier.size(48.dp).alpha(if (slow) 0.5f else 1f).testTag("send")) {
                        Sym(if (editing != null) R.drawable.mi_check else R.drawable.mi_send)
                    }
                }
            }
        }
    }

    @Composable
    private fun VoiceBar() {
        val scheme = MaterialTheme.colorScheme
        val pulse = rememberInfiniteTransition(label = "rec").animateFloat(0.4f, 1f, infiniteRepeatable(tween(700), RepeatMode.Reverse), label = "pulse")
        val level by animateDpAsState((6 + 120 * voiceLevel).dp, label = "level")
        Row(Modifier.fillMaxWidth().padding(8.dp).testTag("voice_bar"), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { cancelVoice() }, modifier = Modifier.testTag("voice_cancel")) {
                Sym(R.drawable.mi_delete, tint = scheme.error)
            }
            Surface(color = scheme.errorContainer, shape = RoundedCornerShape(26.dp), modifier = Modifier.weight(1f).height(52.dp)) {
                Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).graphicsLayer { alpha = pulse.value }.clip(CircleShape).background(scheme.error))
                    Spacer(Modifier.width(10.dp))
                    Text(AudioPlayer.fmt(voiceMs), style = MaterialTheme.typography.titleMedium, color = scheme.onErrorContainer,
                        modifier = Modifier.testTag("voice_time"))
                    Spacer(Modifier.width(14.dp))
                    Box(Modifier.width(level).height(8.dp).clip(RoundedCornerShape(4.dp)).background(scheme.error.copy(alpha = 0.7f)))
                }
            }
            Spacer(Modifier.width(6.dp))
            FilledIconButton(onClick = { finishVoice() }, shapes = IconButtonDefaults.shapes(), modifier = Modifier.size(52.dp).testTag("voice_send")) {
                Sym(R.drawable.mi_send)
            }
        }
    }

    /** Message requests: who wants to talk, with Accept / Ignore instead of the message box. */
    @Composable
    private fun RequestBar(c: Channel) {
        val scheme = MaterialTheme.colorScheme
        Surface(color = scheme.surfaceContainerHigh, shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("request_bar")) {
            Column(Modifier.padding(20.dp)) {
                Text(if (c.spam) c.title() + "'s message was flagged as likely spam. Accept it only if you know them. Accepting lets you reply."
                    else c.title() + " wants to message you. Accept to reply, or ignore it. They aren't told if you ignore it.",
                    style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        MessageRequestsActivity.ignore(this@ChatActivity, c) { ok -> if (ok) finish() }
                    }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).testTag("request_ignore")) { Text("Ignore") }
                    Button(onClick = {
                        MessageRequestsActivity.accept(this@ChatActivity, c) { ok -> if (ok) updatePermissions() }
                    }, shapes = ButtonDefaults.shapes(), modifier = Modifier.weight(1f).testTag("request_accept")) { Text("Accept") }
                }
            }
        }
    }

    private fun focusInput() {
        input.requestFocus()
        (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(input, 0)
    }

    // ---- slowmode -------------------------------------------------------------------------------

    private fun slowmode(): Int {
        val c = store.channel(channelId) ?: return 0
        if (c.slowmode <= 0 || c.isPrivate) return 0
        if (c.myPerms != -1L && (Perms.has(c.myPerms, Perms.MANAGE_MESSAGES) || Perms.has(c.myPerms, Perms.MANAGE_CHANNELS))) return 0
        return c.slowmode
    }

    private fun slowLeft(): Long = slowUntil[channelId]?.let { maxOf(0L, it - SystemClock.elapsedRealtime()) } ?: 0L

    private val slowTick = Runnable { updateSlowmode() }

    /** "Slowmode: 0:12" in the message box while I have to wait; the normal hint otherwise. */
    private fun updateSlowmode() {
        handler.removeCallbacks(slowTick)
        if (!input.isEnabled) return
        val left = slowLeft()
        if (left > 0 && slowmode() > 0) {
            val sec = (left + 999) / 1000
            slowLabel = "Slowmode: " + (sec / 60) + ":" + String.format(Locale.ROOT, "%02d", sec % 60)
            input.hint = slowLabel
            handler.postDelayed(slowTick, 500)
        } else {
            slowLabel = null
            input.hint = getString(R.string.message_hint) + " " + (intent.getStringExtra(EXTRA_TITLE) ?: "")
        }
    }

    // ---- typing -----------------------------------------------------------------------------------

    /** Tells Discord we're typing at most every 8 s (each one lasts ~10 s), only while text is being entered. */
    private fun sendTyping() {
        if (editing != null || !input.isEnabled || store.me == null || !app.prefs.sendTyping()) return
        val now = SystemClock.uptimeMillis()
        if (lastTypingSent != 0L && now - lastTypingSent < 8000) return
        lastTypingSent = now
        app.api.post("/channels/$channelId/typing", JSONObject(), null)
    }

    private val typingTick = Runnable { updateTyping() }

    private fun updateTyping() {
        handler.removeCallbacks(typingTick)
        typers = ArrayList(store.typers(channelId))
        if (typers.isNotEmpty()) handler.postDelayed(typingTick, 1000) // drop names whose 10 s ran out
    }

    // ---- loading ----------------------------------------------------------------------------------

    /** For tests: the text above the history ("Loading older…", "Offline · …"). */
    fun historyHeader(): String = headerText

    private fun scrollToBottom() { scrollRequest = -1 to ++scrollNonce }

    private fun cb(ok: (String) -> Unit, err: (ApiException) -> Unit = {}) = object : Api.Callback {
        override fun onResult(body: String) = ok(body)
        override fun onError(e: ApiException) = err(e)
    }

    private fun loadInitial() {
        loaded = false
        atLatest = true
        loading = true
        emptyText = null
        headerText = ""
        val account = app.accountId()
        val gen = ++loadGen
        // saved copy first (instant, works offline); the live page replaces it
        app.offline.loadMessages(account, channelId, handler) { json ->
            if (json == null || gen != loadGen || loaded || isFinishing) return@loadMessages
            val page = parsePage(json)
            if (page.isEmpty()) return@loadMessages
            messages.clear(); messages.addAll(page)
            showingSaved = true
            reachedTop = true // older pages need the network
            scrollToBottom()
            headerText = "Saved messages · loading new ones…"
        }
        app.api.get("/channels/$channelId/messages?limit=$PAGE", cb({ body ->
            if (gen != loadGen) return@cb
            app.offline.saveMessages(account, channelId, body)
            showingSaved = false
            loading = false
            val page = parsePage(body)
            messages.clear(); messages.addAll(page)
            reachedTop = page.size < PAGE
            loaded = true
            updateHeader()
            scrollToBottom()
            emptyText = if (messages.isEmpty()) "No messages yet. Say hi!" else null
            requestMembers(page)
            scheduleAck()
        }, { e ->
            if (gen != loadGen) return@cb
            loading = false
            if (showingSaved && e.isNetwork) { headerText = "Offline · these are saved messages"; return@cb }
            emptyText = if (e.status == 403) "You don't have access to this channel." else "Couldn't load messages.\n" + e.userMessage()
        }))
    }

    private fun loadOlder() {
        if (messages.isEmpty()) return
        loadingOlder = true
        headerText = "Loading older messages…"
        val before = messages[0].id
        app.api.get("/channels/$channelId/messages?limit=$PAGE&before=$before", cb({ body ->
            loadingOlder = false
            val page = parsePage(body)
            if (page.size < PAGE) reachedTop = true
            val have = messages.mapTo(HashSet()) { it.id }
            val add = page.filter { it.id !in have }
            messages.addAll(0, add)
            updateHeader()
            requestMembers(add)
        }, { e ->
            // stop auto-retrying on scroll for a while
            headerText = "Couldn't load older messages (" + e.userMessage() + ")"
            handler.postDelayed({ loadingOlder = false }, 5000)
        }))
    }

    /** After a reconnect, fetch whatever we missed. */
    private fun fillGap() {
        if (!atLatest) return // loadNewer catches up when scrolled down
        if (!loaded || messages.isEmpty()) { loadInitial(); return }
        val last = messages.lastOrNull { !it.pending }?.id ?: run { loadInitial(); return }
        app.api.get("/channels/$channelId/messages?limit=$PAGE&after=$last", cb({ body ->
            val page = parsePage(body)
            if (page.size >= PAGE) { loadInitial(); return@cb }
            for (m in page) if (indexOf(m.id) < 0) messages.add(m)
            requestMembers(page)
            scheduleAck()
        }))
    }

    /** Show a message: scroll to it if loaded, else load the history around it. */
    fun jumpTo(id: String) {
        val i = indexOf(id)
        if (i >= 0 && loaded) { scrollToMessage(i, id); return }
        loaded = false
        loading = true
        emptyText = null
        app.api.get("/channels/$channelId/messages?limit=$PAGE&around=$id", cb({ body ->
            loading = false
            val page = parsePage(body)
            messages.clear(); messages.addAll(page)
            reachedTop = false
            val c = store.channel(channelId)
            atLatest = page.isEmpty() || (c?.lastMessageId != null && indexOf(c.lastMessageId) >= 0)
            loaded = true
            updateHeader()
            val at = indexOf(id)
            if (at >= 0) scrollToMessage(at, id)
            else { scrollToBottom(); Toast.makeText(this, "That message was deleted", Toast.LENGTH_SHORT).show() }
            requestMembers(page)
        }, { e ->
            loading = false
            Toast.makeText(this, "Couldn't load that message: " + e.userMessage(), Toast.LENGTH_LONG).show()
            if (messages.isEmpty()) loadInitial() else loaded = true
        }))
    }

    private fun scrollToMessage(index: Int, id: String) {
        highlightId = id
        scrollRequest = index to ++scrollNonce
        handler.postDelayed({ if (highlightId == id) highlightId = null }, 2500)
    }

    /** Scroll to the first unread message (loading around it if needed). */
    private fun jumpToUnread() {
        val after = unreadAfter ?: run { Toast.makeText(this, "No unread messages", Toast.LENGTH_SHORT).show(); return }
        val i = messages.indexOfFirst { Snowflake.compare(it.id, after) > 0 }
        if (i >= 0) scrollRequest = i to ++scrollNonce else jumpTo(after)
    }

    private fun loadNewer() {
        val after = messages.lastOrNull { !it.pending }?.id ?: return
        loadingNewer = true
        app.api.get("/channels/$channelId/messages?limit=$PAGE&after=$after", cb({ body ->
            loadingNewer = false
            val page = parsePage(body)
            for (m in page) if (indexOf(m.id) < 0) messages.add(m)
            val drop = maxOf(0, messages.size - MAX_KEEP)
            if (drop > 0) { messages.subList(0, drop).clear(); reachedTop = false }
            if (page.size < PAGE) { atLatest = true; scheduleAck() }
            updateHeader()
            requestMembers(page)
        }, { handler.postDelayed({ loadingNewer = false }, 5000) }))
    }

    private fun requestMembers(page: List<Message>) {
        val g = guildId ?: return
        val ids = HashSet<String>()
        for (m in page) {
            if (m.author != null && m.nick == null && !store.hasMember(g, m.author.id) && !m.author.bot) ids.add(m.author.id)
            val ra = m.referenced?.author
            if (ra != null && !store.hasMember(g, ra.id)) ids.add(ra.id)
        }
        if (ids.isNotEmpty()) app.gateway.requestMembers(g, ids)
    }

    private fun updateHeader() {
        val name = store.channel(channelId)?.title() ?: intent.getStringExtra(EXTRA_TITLE)
        headerText = if (reachedTop) "This is the beginning of $name." else ""
    }

    private fun indexOf(id: String?): Int {
        if (id == null) return -1
        for (i in messages.indices.reversed()) if (messages[i].id == id) return i
        return -1
    }

    private fun trimIfNeeded() {
        if (messages.size > MAX_KEEP && atBottomNow) {
            messages.subList(0, messages.size - MAX_KEEP / 2).clear()
            reachedTop = false
            updateHeader()
        }
    }

    // ---- live events ----------------------------------------------------------------------------

    /** Server name plus "N online · M members" once the gateway tells us (op 39). */
    fun updateSubtitle() {
        val c = store.channel(channelId)
        val g = store.guild(guildId)
        subtitle = when {
            g != null -> store.countsText(guildId, channelId)?.let { g.name + " · " + it } ?: g.name
            c != null && c.type == Channel.DM && c.recipients.isNotEmpty() -> c.recipients[0].username?.let { "@$it" }
            c != null && c.type == Channel.GROUP_DM -> (c.recipients.size + 1).toString() + " members"
            else -> null
        }
    }

    private val listener = object : Store.Listener() {
        override fun onChannelCounts(cid: String?) { if (channelId == cid) updateSubtitle() }
        override fun onPresence(userId: String?) { chromeRev++ }
        override fun onPollVote(cid: String?, mid: String?, answerId: Int, userId: String?, add: Boolean) {
            if (channelId != cid) return
            val i = indexOf(mid)
            if (i < 0 || messages[i].poll == null) return
            val me = store.me != null && store.me.id == userId
            val m = messages[i]
            if (me && add == m.poll.mine.contains(answerId)) return // my own vote was already counted when I tapped it
            m.poll.vote(answerId, add, me)
            m.rendered = null
            bump(m)
        }
        override fun onMemberList(gid: String?) { if (gid == guildId) updateSubtitle() }
        override fun onTyping(cid: String?) { if (channelId == cid) updateTyping() }
        override fun onStateChanged() {
            updateStatus()
            if (store.state == Store.ConnState.CONNECTED) {
                subscribeGuild()
                if (wasDisconnected) { wasDisconnected = false; fillGap() }
            } else if (store.state == Store.ConnState.DISCONNECTED) wasDisconnected = true
        }
        override fun onMessageCreate(m: Message) {
            if (channelId != m.channelId || !loaded) return
            if (indexOf(m.id) >= 0) return
            if (!atLatest && messages.none { it.pending && m.nonce != null && m.nonce == it.nonce }) return // comes with loadNewer
            val follow = atBottomNow || (m.author != null && store.me != null && m.author.id == store.me.id)
            val pend = if (m.nonce != null) messages.indexOfLast { it.pending && m.nonce == it.nonce } else -1
            if (pend >= 0) messages[pend] = m else messages.add(m)
            trimIfNeeded()
            if (follow) scrollToBottom()
            emptyText = null
            requestMembers(listOf(m))
            scheduleAck()
        }
        override fun onInteraction(event: String?, d: JSONObject?) { Components.onEvent(this@ChatActivity, event, d) }
        override fun onMessageUpdate(m: Message, hasContent: Boolean) {
            if (channelId != m.channelId) return
            val i = indexOf(m.id)
            if (i < 0) return
            val old = messages[i]
            if (m.callParticipants != null) { old.callParticipants = m.callParticipants; old.callEnded = m.callEnded }
            if (hasContent || m.components != null) { old.components = m.components; old.flags = m.flags }
            val merged = ArrayList<Attachment>()
            if (hasContent) {
                if (old.content != null && m.content != null && old.content != m.content) {
                    val t = if (old.editedTimestamp != null) TimeFmt.parseIso(old.editedTimestamp) else Snowflake.time(old.id)
                    store.recordEdit(old.id, old.content, TimeFmt.message(this@ChatActivity, t))
                }
                old.content = m.content
                old.editedTimestamp = m.editedTimestamp
                old.mentionIds.clear(); old.mentionIds.addAll(m.mentionIds)
                old.mentions.clear(); old.mentions.addAll(m.mentions)
                old.mentionEveryone = m.mentionEveryone
                old.pinned = m.pinned
                merged.addAll(m.attachments)
            } else {
                // embed-only update (link preview arrived): keep files, replace embed-derived parts
                for (a in old.attachments) if (!fromEmbed(a)) merged.add(a)
                for (a in m.attachments) if (fromEmbed(a)) merged.add(a)
                if (m.content != null && m.content.isEmpty() && !old.content.isNullOrEmpty()) {
                    for (a in m.attachments) if (a.linkUrl != null && old.content.trim() == a.linkUrl) old.content = ""
                }
            }
            old.embeds.clear(); old.embeds.addAll(m.embeds)
            old.attachments.clear(); old.attachments.addAll(merged)
            old.rendered = null
            bump(old)
        }
        override fun onReaction(cid: String?, mid: String?, e: Emoji?, userId: String?, kind: Int, burst: Boolean, colors: IntArray?) {
            if (channelId != cid) return
            val i = indexOf(mid)
            if (i < 0) return
            val m = messages[i]
            val mine = store.me != null && store.me.id == userId
            when (kind) {
                Store.REACTION_REMOVE_ALL -> m.reactions.clear()
                Store.REACTION_REMOVE_EMOJI -> { m.reactions.remove(m.reaction(e, false)); m.reactions.remove(m.reaction(e, true)) }
                else -> {
                    var r = m.reaction(e, burst)
                    if (kind == Store.REACTION_ADD) {
                        if (mine && r != null && r.me) return // our own optimistic update already counted it
                        if (r == null) { r = Reaction(); r.emoji = e; r.burst = burst; m.reactions.add(r) }
                        if (burst && colors != null && colors.isNotEmpty()) r.colors = colors
                        r.count++
                        if (mine) r.me = true
                    } else {
                        if (r == null || (mine && !r.me)) return
                        r.count--
                        if (mine) r.me = false
                        if (r.count <= 0) m.reactions.remove(r)
                    }
                }
            }
            bump(m)
        }
        override fun onEmojisChanged(gid: String?) {
            if (gid == guildId) { for (m in messages) m.rendered = null; allRev++ }
        }
        override fun onMessageDelete(cid: String?, id: String?) {
            if (channelId != cid) return
            val i = indexOf(id)
            if (i >= 0) messages.removeAt(i)
        }
        override fun onMembersLoaded(gid: String?) {
            if (gid == guildId) {
                for (m in messages) m.rendered = null
                allRev++
                if (auto.isShowing) auto.refresh()
            }
        }
        override fun onChannelsChanged(gid: String?) {
            if (if (gid != null) gid == guildId else guildId == null) { updatePermissions(); chromeRev++ }
        }
        override fun onRelationships() { allRev++ }
    }

    private fun updateStatus() {
        statusText = MainActivity.statusText(app)
        if (statusText != null) wasDisconnected = true
    }

    private fun updatePermissions() {
        val c = store.channel(channelId)
        var send = c == null || c.isPrivate || c.myPerms == -1L || Perms.has(c.myPerms, Perms.SEND_MESSAGES)
        val lockedThread = c != null && c.isThread && c.locked && !(c.myPerms == -1L || Perms.has(c.myPerms, Perms.MANAGE_THREADS))
        if (lockedThread) send = false
        canSend = send
        canAttach = send && (c == null || c.isPrivate || c.myPerms == -1L || Perms.has(c.myPerms, Perms.ATTACH_FILES))
        input.isEnabled = send
        if (!canAttach) clearAttachment()
        input.hint = when {
            lockedThread -> "This thread is locked"
            send -> getString(R.string.message_hint) + " " + (intent.getStringExtra(EXTRA_TITLE) ?: "")
            else -> getString(R.string.no_send_perm)
        }
        if (send) updateSlowmode()
        chromeRev++
    }

    // ---- read acks (only for what the user actually looked at) ------------------------------------

    private fun scheduleAck() {
        handler.removeCallbacks(ackRunnable)
        val wait = maxOf(1500L, ACK_MIN_INTERVAL - (SystemClock.elapsedRealtime() - lastAckAt))
        handler.postDelayed(ackRunnable, wait)
    }

    private val ackRunnable = Runnable {
        if (!resumed || !loaded || !atBottomNow) return@Runnable
        val last = messages.lastOrNull { !it.pending } ?: return@Runnable
        if (last.id == lastAckedId) return@Runnable
        val c = store.channel(channelId)
        if (c != null && c.lastReadId != null && Snowflake.compare(last.id, c.lastReadId) <= 0 && c.mentionCount == 0) {
            lastAckedId = last.id
            return@Runnable
        }
        lastAckedId = last.id
        lastAckAt = SystemClock.elapsedRealtime()
        if (c != null) {
            c.lastMessageId = if (Snowflake.compare(last.id, c.lastMessageId) > 0) last.id else c.lastMessageId
            store.markRead(c)
        }
        app.api.post("/channels/$channelId/messages/${last.id}/ack", JSONObject().put("token", JSONObject.NULL), null)
    }

    // ---- sending ------------------------------------------------------------------------------------

    private fun setMode(reply: Message?, edit: Message?) {
        replyTo = reply
        editing = edit
        if (edit != null) clearAttachment() // edits can't add files
        if (reply != null) replyPing = app.prefs.replyPing()
    }

    /** message_reference plus allowed_mentions honouring the "@ ON/OFF" reply switch. */
    private fun putReply(body: JSONObject, reply: Message? = replyTo, ping: Boolean = replyPing) {
        if (reply == null) return
        val ref = JSONObject().put("message_id", reply.id).put("channel_id", channelId).put("fail_if_not_exists", false)
        guildId?.let { ref.put("guild_id", it) }
        body.put("message_reference", ref)
        if (!ping) {
            body.put("allowed_mentions", JSONObject()
                .put("parse", JSONArray().put("users").put("roles").put("everyone"))
                .put("replied_user", false))
        }
    }

    private fun newLocal(): Message = Message().apply {
        id = Snowflake.now(); nonce = id
        channelId = this@ChatActivity.channelId
        guildId = this@ChatActivity.guildId
        author = store.me
        content = ""
        pending = true
        referenced = replyTo
    }

    private fun send() {
        val text = convertEmoji(auto.convert(input.text.toString().trim()))
        if (preparingCount > 0 && editing == null) { Toast.makeText(this, "Still preparing attachments…", Toast.LENGTH_SHORT).show(); return }
        if (text.isEmpty() && (pending.isEmpty() || editing != null)) return
        if (text.length > 2000) { Toast.makeText(this, "Message too long (${text.length}/2000)", Toast.LENGTH_SHORT).show(); return }
        val target = editing
        if (target != null) {
            input.setText("")
            setMode(null, null)
            app.api.patch("/channels/$channelId/messages/${target.id}", JSONObject().put("content", text), cb({ r ->
                try { listener.onMessageUpdate(Message.parse(JSONObject(r)), true) } catch (_: Exception) {}
            }, { e ->
                Toast.makeText(this, "Edit failed: " + e.userMessage(), Toast.LENGTH_LONG).show()
                if (input.length() == 0) { input.setText(text); setMode(null, target) }
            }))
            return
        }
        if (store.me == null) { Toast.makeText(this, "Still connecting, try again in a moment", Toast.LENGTH_SHORT).show(); return }
        if (slowmode() > 0 && slowLeft() > 0) {
            Toast.makeText(this, "Slowmode is on. Wait " + ((slowLeft() + 999) / 1000) + " s", Toast.LENGTH_SHORT).show(); return
        }
        if (slowmode() > 0) { slowUntil[channelId] = SystemClock.elapsedRealtime() + slowmode() * 1000L; updateSlowmode() }
        app.prefs.setDraft(channelId, null)
        if (!atLatest) loadInitial() // sending returns to the newest messages
        val files = ArrayList(pending)
        val local = newLocal().apply { content = text }
        val replyFor = replyTo
        val body = JSONObject().put("content", text).put("nonce", local.nonce).put("tts", false)
        val parts = ArrayList<Api.Part>()
        if (files.isNotEmpty()) {
            val atts = JSONArray()
            files.forEachIndexed { i, f ->
                local.attachments.add(Attachment().apply {
                    filename = "Uploading " + f.fileName + "…"; contentType = "application/x-5cord-uploading"; size = f.length()
                })
                val a = JSONObject().put("id", i).put("filename", f.fileName)
                f.description?.let { a.put("description", it) }
                atts.put(a)
                parts.add(Api.Part(f.fileName, f.mime, f.data, f.file))
            }
            body.put("attachments", atts)
        }
        putReply(body)
        messages.add(local)
        lastTypingSent = 0 // a sent message ends "typing"; the next keystroke starts it again
        scrollToBottom()
        emptyText = null
        input.setText("")
        setMode(null, null)
        if (files.isNotEmpty()) pending.clear() // files stay on disk until the upload succeeds
        val done = cb({ r ->
            try {
                val m = Message.parse(JSONObject(r))
                val i = messages.indexOf(local)
                if (i >= 0) { if (indexOf(m.id) >= 0) messages.removeAt(i) else messages[i] = m }
            } catch (_: Exception) {}
            for (f in files) f.discard()
        }, { e ->
            slowUntil.remove(channelId)
            updateSlowmode()
            messages.remove(local)
            if (input.length() == 0) input.setText(text)
            if (files.isNotEmpty() && pending.isEmpty() && preparingCount == 0 && editing == null && !isFinishing) {
                pending.addAll(files) // give the files back so Send can retry
                if (replyFor != null && replyTo == null) setMode(replyFor, null)
            }
            if (e.code == 200000 || e.code == 200001) autoModNotice()
            else Toast.makeText(this, "Not sent: " + Moderation.message(e), Toast.LENGTH_LONG).show()
        })
        if (parts.isNotEmpty()) app.api.upload("/channels/$channelId/messages", body, parts, done)
        else app.api.post("/channels/$channelId/messages", body, done)
    }

    /** AutoMod refused a message: say so in the chat (only I see it). The text stays in the box. */
    private fun autoModNotice() {
        val n = Message().apply {
            id = Snowflake.now(); channelId = this@ChatActivity.channelId; guildId = this@ChatActivity.guildId
            flags = Message.FLAG_EPHEMERAL
            author = User().apply { id = "1008776202191634432"; username = "AutoMod"; bot = true }
            content = "Your message was blocked by this server's AutoMod. It contains something the server doesn't allow, " +
                "so it wasn't sent. Your text is still in the box if you want to change it."
        }
        messages.add(n)
        scrollToBottom()
    }

    // ---- emoji, stickers, reactions ---------------------------------------------------------------

    private fun canReact(): Boolean {
        val c = store.channel(channelId)
        return c == null || c.isPrivate || c.myPerms == -1L || Perms.has(c.myPerms, Perms.ADD_REACTIONS)
    }

    /** ":name:" -> custom emoji markup or the unicode character, like the official clients do. */
    fun convertEmoji(text: String): String {
        if (text.indexOf(':') < 0) return text
        val data = EmojiData.peek()
        val m = EMOJI_TOKEN.matcher(text)
        val sb = StringBuffer()
        while (m.find()) {
            val name = m.group(1)!!
            val e = pickedEmoji[name] ?: store.findCustomEmoji(name, guildId)
            val rep = e?.toMessage() ?: data?.unicode(name)
            m.appendReplacement(sb, Matcher.quoteReplacement(rep ?: m.group(0)!!))
        }
        m.appendTail(sb)
        return sb.toString()
    }

    private fun openPicker() {
        val sendOk = input.isEnabled && editing == null
        val p = EmojiPicker(this, guildId, sendOk, object : EmojiPicker.Listener {
            override fun onEmoji(e: Emoji) {
                val ins = if (e.isCustom) { pickedEmoji[e.name] = e; ":" + e.name + ":" } else e.name
                val st = maxOf(0, input.selectionStart); val en = maxOf(0, input.selectionEnd)
                input.text.replace(minOf(st, en), maxOf(st, en), ins)
                input.requestFocus()
            }
            override fun onSticker(sk: Sticker) { sendSticker(sk) }
        })
        if (sendOk) p.onGif = EmojiPicker.GifListener { url ->
            // a GIF goes out as its own message (the link, which Discord turns into the GIF)
            val keep = input.text.toString()
            input.setText(url)
            send()
            if (input.length() == 0 && keep.isNotEmpty()) { input.setText(keep); input.setSelection(input.length()) }
        }
        p.show()
    }

    private fun sendSticker(sk: Sticker) {
        if (store.me == null) return
        val local = newLocal().apply { stickers.add(sk) }
        val body = JSONObject().put("sticker_ids", JSONArray().put(sk.id)).put("nonce", local.nonce)
        putReply(body)
        messages.add(local)
        scrollToBottom()
        setMode(null, null)
        app.api.post("/channels/$channelId/messages", body, cb({ r ->
            try {
                val m = Message.parse(JSONObject(r))
                val i = messages.indexOf(local)
                if (i >= 0) { if (indexOf(m.id) >= 0) messages.removeAt(i) else messages[i] = m }
            } catch (_: Exception) {}
        }, { e ->
            slowUntil.remove(channelId)
            updateSlowmode()
            messages.remove(local)
            Toast.makeText(this, "Sticker not sent: " + e.userMessage(), Toast.LENGTH_LONG).show()
        }))
    }

    private val reactionHandler: MessageExtras.ReactionHandler = object : MessageExtras.ReactionHandler {
        override fun toggle(m: Message, r: Reaction) {
            if (m.pending) return
            val adding = !r.me
            if (adding && !canReact()) { Toast.makeText(this@ChatActivity, "You can't add reactions here", Toast.LENGTH_SHORT).show(); return }
            applyMine(m, r, adding)
            val base = "/channels/$channelId/messages/${m.id}/reactions/" + r.emoji.reactionKey()
            val c = cb({}, { e ->
                applyMine(m, r, !adding)
                Toast.makeText(this@ChatActivity, (if (r.burst) "Super reaction failed: " else "Reaction failed: ") + e.userMessage(), Toast.LENGTH_SHORT).show()
            })
            // super reactions: type=1 to add, and the type goes in the path to remove
            if (adding) app.api.put(base + "/@me" + if (r.burst) "?type=1" else "", null, c)
            else app.api.delete(base + if (r.burst) "/1/@me" else "/@me", c)
        }

        override fun addSuperReaction(m: Message) { pickReaction(m, true) }
        override fun addReaction(m: Message) { pickReaction(m, false) }

        override fun showWho(m: Message, r: Reaction) {
            app.api.get("/channels/$channelId/messages/${m.id}/reactions/" + r.emoji.reactionKey() + "?limit=50" + if (r.burst) "&type=1" else "", cb({ body ->
                val users = ArrayList<User>()
                try { val a = JSONArray(body); for (i in 0 until a.length()) users.add(User.parse(a.getJSONObject(i))) } catch (_: Exception) {}
                if (isFinishing) return@cb
                dialog = {
                    AlertDialog(
                        onDismissRequest = { dialog = null },
                        confirmButton = { TextButton(onClick = { dialog = null }) { Text("OK") } },
                        icon = { EmojiGlyph(r.emoji, 32.dp) },
                        title = { Text((if (r.burst) "Super reactions · " else "") + r.count) },
                        text = {
                            Column(Modifier.heightIn(max = 360.dp).androidxVerticalScroll()) {
                                if (users.isEmpty()) Text("Nobody")
                                for (u in users) Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Avatar(u.avatarOrDefault(64), size = 32.dp, fallback = u.displayName())
                                    Spacer(Modifier.width(12.dp))
                                    Text(store.displayName(guildId, u, null), style = MaterialTheme.typography.bodyLarge)
                                }
                                if (r.count > 50) Text("…and " + (r.count - 50) + " more", style = MaterialTheme.typography.bodySmall)
                            }
                        },
                    )
                }
            }, { e -> Toast.makeText(this@ChatActivity, e.userMessage(), Toast.LENGTH_SHORT).show() }))
        }
    }

    @Composable
    private fun Modifier.androidxVerticalScroll(): Modifier = this.verticalScroll(rememberScrollState())

    private fun pickReaction(m: Message, burst: Boolean) {
        if (!canReact()) { Toast.makeText(this, "You can't add reactions here", Toast.LENGTH_SHORT).show(); return }
        EmojiPicker(this, guildId, false, object : EmojiPicker.Listener {
            override fun onEmoji(e: Emoji) {
                var r = m.reaction(e, burst)
                if (r != null && r.me) return
                if (r == null) { r = Reaction(); r.emoji = e; r.burst = burst }
                reactionHandler.toggle(m, r)
            }
            override fun onSticker(s: Sticker) {}
        }).show()
        if (burst) Toast.makeText(this, "Pick an emoji for your super reaction", Toast.LENGTH_SHORT).show()
    }

    private fun applyMine(m: Message, r: Reaction, add: Boolean) {
        if (add) {
            if (r.me) return
            r.me = true; r.count++
            if (!m.reactions.contains(r)) m.reactions.add(r)
        } else {
            if (!r.me) return
            r.me = false; r.count--
            if (r.count <= 0) m.reactions.remove(r)
        }
        bump(m)
    }

    // ---- voice messages ---------------------------------------------------------------------------

    private fun startVoice() {
        if (recorder != null) return
        if (slowmode() > 0 && slowLeft() > 0) {
            Toast.makeText(this, "Slowmode is on. Wait " + ((slowLeft() + 999) / 1000) + " s", Toast.LENGTH_SHORT).show(); return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            @Suppress("DEPRECATION") requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        val dir = File(cacheDir, "voice").apply { mkdirs() }
        recorder = VoiceRecorder(File(dir, "voice-message-" + System.currentTimeMillis() + ".ogg"), object : VoiceRecorder.Listener {
            override fun onLevel(ms: Long, level: Float) { voiceMs = ms; voiceLevel = level }
            override fun onStopped(error: String?) {
                if (error != null) { Toast.makeText(this@ChatActivity, "Recording failed: $error", Toast.LENGTH_LONG).show(); cancelVoice() }
                else finishVoice() // 10-minute limit reached
            }
        })
        voiceMs = 0; voiceLevel = 0f
        recording = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        recorder!!.start()
    }

    @Deprecated("Deprecated in Java")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        @Suppress("DEPRECATION") super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val ok = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        if (requestCode == REQ_MIC) {
            if (ok) startVoice() else Toast.makeText(this, "12Cord needs the microphone to record voice messages", Toast.LENGTH_LONG).show()
        } else if (requestCode == REQ_CALL_MIC) {
            if (ok) startCall() else Toast.makeText(this, "12Cord needs the microphone for calls", Toast.LENGTH_LONG).show()
        }
    }

    private fun cancelVoice() {
        val r = recorder
        recorder = null
        r?.cancel()
        recording = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun finishVoice() {
        val r = recorder ?: return
        recorder = null
        recording = false
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        r.finish { res ->
            when {
                res == null -> Toast.makeText(this, "Recording failed: " + r.error(), Toast.LENGTH_LONG).show()
                res.seconds < 0.5f -> { res.file.delete(); Toast.makeText(this, "Too short. Talk a little longer, then tap send.", Toast.LENGTH_SHORT).show() }
                !isFinishing -> sendVoice(res)
            }
        }
    }

    /**
     * Discord's voice message flow: ask for an upload slot (POST /attachments), PUT the Ogg file
     * there, then post a message flagged IS_VOICE_MESSAGE with its length and waveform.
     */
    private fun sendVoice(res: VoiceRecorder.Result) {
        if (store.me == null) { Toast.makeText(this, "Still connecting, try again in a moment", Toast.LENGTH_SHORT).show(); return }
        if (!atLatest) loadInitial()
        val local = newLocal().apply {
            flags = 1 shl 13
            attachments.add(Attachment().apply { filename = "Sending voice message…"; contentType = "application/x-5cord-uploading"; size = res.file.length() })
        }
        messages.add(local)
        scrollToBottom()
        emptyText = null
        val replyFor = replyTo
        val ping = replyPing
        setMode(null, null)
        if (slowmode() > 0) { slowUntil[channelId] = SystemClock.elapsedRealtime() + slowmode() * 1000L; updateSlowmode() }
        val failed = { e: ApiException? ->
            messages.remove(local)
            slowUntil.remove(channelId)
            updateSlowmode()
            if (replyFor != null && replyTo == null) setMode(replyFor, null)
            Toast.makeText(this, "Voice message not sent" + (e?.let { ": " + it.userMessage() } ?: ""), Toast.LENGTH_LONG).show()
        }
        val req = JSONObject().put("files", JSONArray().put(JSONObject()
            .put("filename", "voice-message.ogg").put("file_size", res.file.length()).put("id", "0").put("is_clip", false)))
        app.api.post("/channels/$channelId/attachments", req, cb({ body ->
            try {
                val slot = JSONObject(body).getJSONArray("attachments").getJSONObject(0)
                val uploaded = slot.getString("upload_filename")
                app.api.putFile(slot.getString("upload_url"), res.file, "audio/ogg", cb({
                    val att = JSONObject().put("id", "0").put("channel_id", channelId).put("filename", "voice-message.ogg")
                        .put("uploaded_filename", uploaded).put("duration_secs", Math.round(res.seconds * 100) / 100.0)
                        .put("waveform", res.waveform)
                    val msg = JSONObject().put("flags", 1 shl 13).put("channel_id", channelId).put("content", "")
                        .put("nonce", local.nonce).put("type", 0).put("sticker_ids", JSONArray())
                        .put("attachments", JSONArray().put(att))
                    putReply(msg, replyFor, ping)
                    app.api.post("/channels/$channelId/messages", msg, cb({ r ->
                        res.file.delete()
                        try {
                            val m = Message.parse(JSONObject(r))
                            val i = messages.indexOf(local)
                            if (i >= 0) { if (indexOf(m.id) >= 0) messages.removeAt(i) else messages[i] = m }
                        } catch (_: Exception) {}
                    }, { failed(it) }))
                }, { failed(it) }))
            } catch (_: Exception) { failed(null) }
        }, { failed(it) }))
    }

    // ---- attachments ------------------------------------------------------------------------------

    private fun uploadLimit(): Long = if (store.hasNitro()) 50L * 1024 * 1024 else ImagePrep.MAX_UPLOAD

    private fun chooseAttachment() {
        val hasCamera = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).resolveActivity(packageManager) != null
        val items = ArrayList<SheetItem>()
        items.add(SheetItem("Photos & videos", R.drawable.mi_photo_library))
        if (hasCamera) items.add(SheetItem("Take photo", R.drawable.mi_photo_camera))
        items.add(SheetItem("File", R.drawable.mi_insert_drive_file))
        // voice messages go out on their own, so only when nothing else is waiting to be sent
        if (pending.isEmpty() && preparingCount == 0) items.add(SheetItem("Voice message", R.drawable.mi_mic))
        if (canPoll()) items.add(SheetItem("Poll", R.drawable.mi_poll))
        items.add(SheetItem("Apps", R.drawable.mi_smart_button, subtitle = "Slash commands"))
        sheet.show("Add to your message", items) { it ->
            when (it.label) {
                "Voice message" -> startVoice()
                "Poll" -> Polls.create(this, channelId)
                "Apps" -> { input.setText("/"); input.setSelection(1); focusInput() }
                else -> {
                    if (pending.size + preparingCount >= MAX_FILES) {
                        Toast.makeText(this, "You can attach up to $MAX_FILES files", Toast.LENGTH_SHORT).show()
                    } else when (it.label) {
                        "Take photo" -> takePhoto()
                        "File" -> pick(true)
                        else -> pickMedia(MAX_FILES - pending.size - preparingCount)
                    }
                }
            }
        }
    }

    /** Android's photo picker (no storage permission; the app only sees what you pick). */
    @Suppress("DEPRECATION")
    private fun pickMedia(max: Int) {
        if (photoPickerAvailable()) {
            val i = Intent(android.provider.MediaStore.ACTION_PICK_IMAGES)
            if (max > 1) i.putExtra(android.provider.MediaStore.EXTRA_PICK_IMAGES_MAX,
                minOf(max, android.provider.MediaStore.getPickImagesMaxLimit()))
            try { startActivityForResult(i, REQ_PICK); return } catch (_: Exception) {}
        }
        pick(false)
    }

    @Suppress("DEPRECATION")
    private fun pick(anyFile: Boolean) {
        val i = Intent(Intent.ACTION_GET_CONTENT).setType(if (anyFile) "*/*" else "image/*")
        if (!anyFile) i.putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "video/*"))
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        i.addCategory(Intent.CATEGORY_OPENABLE)
        try { startActivityForResult(Intent.createChooser(i, if (anyFile) "Attach file" else "Attach photo or video"), REQ_PICK) }
        catch (_: Exception) { Toast.makeText(this, "No gallery or file app found", Toast.LENGTH_SHORT).show() }
    }

    @Suppress("DEPRECATION")
    private fun takePhoto() {
        cameraUri = CameraProvider.newPhoto(this)
        val i = Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).putExtra(android.provider.MediaStore.EXTRA_OUTPUT, cameraUri)
        // the system copies EXTRA_OUTPUT into ClipData and grants the camera app these flags
        i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try { startActivityForResult(i, REQ_CAMERA) }
        catch (_: Exception) { cameraUri = null; Toast.makeText(this, "No camera app found", Toast.LENGTH_SHORT).show() }
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when {
            requestCode == SlashCommands.REQ_COMMAND_FILE -> if (resultCode == RESULT_OK && data != null) SlashCommands.onFilePicked(this, data.data)
            requestCode == REQ_FIND -> data?.getStringExtra(SearchActivity.RESULT_MESSAGE)?.let { if (resultCode == RESULT_OK) jumpTo(it) }
            requestCode == REQ_PICK && resultCode == RESULT_OK && data != null -> {
                val uris = ArrayList<Uri>()
                data.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let { if (it !in uris) uris.add(it) } }
                if (uris.isEmpty()) data.data?.let { uris.add(it) }
                attach(uris)
            }
            requestCode == REQ_CAMERA -> {
                val u = cameraUri ?: return
                cameraUri = null
                if (resultCode != RESULT_OK) { try { CameraProvider.file(this, u).delete() } catch (_: Exception) {}; return }
                // Some camera apps ignore EXTRA_OUTPUT and only return a small preview bitmap.
                val preview = data?.extras?.get("data")
                try {
                    val f = CameraProvider.file(this, u)
                    if (f.length() == 0L && preview is android.graphics.Bitmap) {
                        f.outputStream().use { preview.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, it) }
                    }
                } catch (_: Exception) {}
                attach(listOf(u))
            }
        }
    }

    /** For tests and the share sheet: attach one file. */
    fun attachImage(uri: Uri) = attach(listOf(uri))

    /** Prepare (resize/rotate images, copy other files) off the main thread, then show them above the box. */
    fun attach(list: List<Uri>) {
        var uris = list
        if (uris.isEmpty()) return
        if (!canAttach || editing != null) { Toast.makeText(this, "You can't attach files here", Toast.LENGTH_SHORT).show(); return }
        val room = MAX_FILES - pending.size - preparingCount
        if (uris.size > room) {
            Toast.makeText(this, "Only $MAX_FILES files per message; extra ones were skipped", Toast.LENGTH_LONG).show()
            uris = uris.subList(0, maxOf(0, room))
        }
        val ctx = applicationContext
        val limit = uploadLimit()
        val gen = attachGen
        for (uri in uris) {
            preparingCount++
            PREP.execute {
                var r: ImagePrep.Result? = null
                var err: String? = null
                if (gen == attachGen) {
                    try { r = ImagePrep.prepareAny(ctx, uri, limit) }
                    catch (_: OutOfMemoryError) { err = "Not enough memory to prepare this file" }
                    catch (_: SecurityException) { err = "No permission to read this file" }
                    catch (e: Exception) { err = e.message ?: "Couldn't read this file" }
                    if (uri.scheme == "content" && ctx.packageName + ".camera" == uri.authority) {
                        try { CameraProvider.file(ctx, uri).delete() } catch (_: Exception) {}
                    }
                }
                val fr = r
                val ferr = err
                handler.post {
                    if (gen != attachGen || isFinishing) { fr?.discard(); return@post } // removed meanwhile
                    preparingCount--
                    if (fr != null) pending.add(fr) else Toast.makeText(this, ferr, Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun fileMenu(f: ImagePrep.Result) {
        val spoiler = f.fileName.startsWith("SPOILER_")
        sheet.show(f.fileName, listOf(
            SheetItem(if (spoiler) "Remove spoiler" else "Mark as spoiler", R.drawable.mi_visibility_off),
            SheetItem(if (f.description != null) "Edit description (alt text)" else "Add description (alt text)", R.drawable.mi_edit, key = "alt"),
            SheetItem("Remove attachment", R.drawable.mi_delete, danger = true),
        )) {
            val i = pending.indexOf(f)
            when {
                it.label == "Remove attachment" -> { pending.remove(f); f.discard() }
                it.key == "alt" -> describe(f)
                else -> {
                    f.fileName = if (spoiler) f.fileName.substring("SPOILER_".length) else "SPOILER_" + f.fileName
                    if (i >= 0) { pending.removeAt(i); pending.add(i, f) }
                }
            }
        }
    }

    /** Alt text for a file about to be sent: read out by screen readers, shown under "ALT". */
    private fun describe(f: ImagePrep.Result) {
        dialog = {
            var text by remember { mutableStateOf(f.description ?: "") }
            AlertDialog(
                onDismissRequest = { dialog = null },
                title = { Text("Description (alt text)") },
                text = {
                    OutlinedTextField(text, { if (it.length <= 1024) text = it }, placeholder = { Text("Describe this for people who can't see it") },
                        modifier = Modifier.fillMaxWidth().testTag("describe_input"))
                },
                confirmButton = { TextButton(onClick = {
                    f.description = text.trim().ifEmpty { null }
                    val i = pending.indexOf(f); if (i >= 0) { pending.removeAt(i); pending.add(i, f) }
                    dialog = null
                }) { Text("Save") } },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
            )
        }
    }

    private fun clearAttachment() {
        attachGen++
        preparingCount = 0
        for (r in pending) r.discard()
        pending.clear()
    }

    /** For tests: whether a prepared file is waiting to be sent. */
    fun hasPendingImage() = pending.isNotEmpty()

    /** For tests: how many files are attached and ready. */
    fun pendingCount() = pending.size

    /** For tests. */
    fun loadedMessages(): List<Message> = messages
    fun channelId(): String = channelId
    fun guildId(): String? = guildId

    // ---- menus ----------------------------------------------------------------------------------------

    private fun showMenu(m: Message) {
        if (m.pending) return
        val mine = store.me != null && m.author != null && store.me.id == m.author.id
        val c = store.channel(channelId)
        val items = ArrayList<SheetItem>()
        if (canSend && !m.isSystem) items.add(SheetItem("Reply", R.drawable.mi_reply))
        if (!m.isSystem && canReact()) items.add(SheetItem("Add super reaction", R.drawable.mi_auto_awesome))
        items.add(SheetItem("Copy text", R.drawable.mi_content_copy))
        val moderate = c != null && !c.isPrivate && (c.myPerms == -1L || Perms.has(c.myPerms, Perms.MANAGE_MESSAGES))
        val canPin = c == null || c.isPrivate || moderate || Perms.has(c.myPerms, Perms.PIN_MESSAGES)
        if (canPin && !m.isSystem) items.add(SheetItem(if (m.pinned) "Unpin" else "Pin", R.drawable.mi_push_pin))
        if (m.threadId != null) items.add(SheetItem("Open thread", R.drawable.mi_forum))
        else if (c != null && c.isText && !m.isSystem && (c.myPerms == -1L || Perms.has(c.myPerms, ThreadsActivity.CREATE_PUBLIC_THREADS)))
            items.add(SheetItem("Create thread", R.drawable.mi_forum))
        if (!m.isSystem) items.add(SheetItem("Forward", R.drawable.mi_forward))
        items.add(SheetItem("Mark unread", R.drawable.mi_mark_chat_unread))
        items.add(SheetItem("Copy message link", R.drawable.mi_link))
        val saved = Bookmarks(this).has(m.id)
        items.add(SheetItem(if (saved) "Remove bookmark" else "Bookmark", if (saved) R.drawable.mi_bookmark else R.drawable.mi_bookmark_border))
        val reminder = Reminders.get(this, m.id)
        items.add(SheetItem(if (reminder != null) "Change reminder" else "Remind me", R.drawable.mi_schedule,
            subtitle = reminder?.let { TimeFmt.reminder(it.due) }, key = "remind"))
        items.add(SheetItem("Translate", R.drawable.mi_translate))
        if (m.editedTimestamp != null) items.add(SheetItem("Edit history", R.drawable.mi_history))
        if (app.prefs.copyIds()) items.add(SheetItem("Copy message ID", R.drawable.mi_content_copy))
        if (canSend && !m.isSystem) items.add(SheetItem("Apps", R.drawable.mi_smart_button))
        if (mine && !m.isSystem) items.add(SheetItem("Edit", R.drawable.mi_edit))
        if (mine || moderate) items.add(SheetItem("Delete", R.drawable.mi_delete, danger = true))
        val preview = Markdown.plain(m.content)
        val title = m.author?.let { store.displayName(guildId, it, m.nick) + if (preview.isNotEmpty()) ": $preview" else "" }
        val quick = if (!m.isSystem && canReact()) QUICK else emptyList()
        val header: (@Composable () -> Unit)? = if (quick.isEmpty()) null else { { QuickReactions(m, quick) } }
        sheet.show(title, items, header = header) { onMenu(m, it) }
    }

    /** The row of one-tap reactions at the top of a message's menu. */
    @Composable
    private fun QuickReactions(m: Message, quick: List<String>) {
        val scheme = MaterialTheme.colorScheme
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            for (q in quick) {
                Box(Modifier.size(48.dp).clip(MaterialShapes.Cookie6Sided.toShape()).background(scheme.surfaceContainerHigh)
                    .clickable {
                        sheet.visible = false
                        val e = Emoji().apply { name = q }
                        var r = m.reaction(e, false)
                        if (r == null) { r = Reaction(); r.emoji = e }
                        if (!r.me) reactionHandler.toggle(m, r)
                    }.testTag("quick_$q"), contentAlignment = Alignment.Center) {
                    Text(q, style = MaterialTheme.typography.titleLarge)
                }
            }
            Box(Modifier.size(48.dp).clip(MaterialShapes.Cookie6Sided.toShape()).background(scheme.secondaryContainer)
                .clickable { sheet.visible = false; reactionHandler.addReaction(m) }.testTag("quick_more"),
                contentAlignment = Alignment.Center) {
                Sym(R.drawable.mi_add_reaction, tint = scheme.onSecondaryContainer)
            }
        }
    }

    private fun onMenu(m: Message, it: SheetItem) {
        when (it.key) {
            "Reply" -> { setMode(m, null); focusInput() }
            "Add super reaction" -> reactionHandler.addSuperReaction(m)
            "Copy text" -> {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("message", m.content))
            }
            "Edit" -> { setMode(null, m); input.setText(m.content); input.setSelection(input.length()); focusInput() }
            "Delete" -> confirmDelete(m)
            "Pin", "Unpin" -> setPinned(m, it.key == "Pin")
            "Open thread" -> openThread(m.threadId, m.threadName)
            "Create thread" -> createThread(m)
            "Forward" -> Actions.forward(this, m, guildId)
            "Mark unread" -> {
                Actions.markUnread(this, m)
                // don't ack again until something new arrives; show the NEW line here
                lastAckedId = messages.lastOrNull { !it.pending }?.id
                unreadAfter = store.channel(channelId)?.lastReadId
                allRev++
            }
            "Copy message link" -> Actions.copy(this, "Message link", Actions.jumpLink(guildId, channelId, m.id))
            "Copy message ID" -> Actions.copy(this, "Message ID", m.id)
            "Bookmark", "Remove bookmark" -> {
                if (m.guildId == null) m.guildId = guildId
                val on = Bookmarks(this).toggle(m)
                Toast.makeText(this, if (on) "Bookmarked (find it in Inbox)" else "Bookmark removed", Toast.LENGTH_SHORT).show()
            }
            "remind" -> remindMenu(m, Reminders.get(this, m.id) != null)
            "Translate" -> Actions.translate(this, m.content)
            "Edit history" -> showEditHistory(m)
            "Apps" -> SlashCommands.apps(this, SlashCommands.MESSAGE_CMD, guildId, channelId, m.id)
        }
    }

    /** "Remind me": Discord's reminder times, saved on Discord with an alarm on this phone. */
    private fun remindMenu(m: Message, has: Boolean) {
        val now = System.currentTimeMillis()
        val items = Reminders.CHOICES.map { SheetItem(it, R.drawable.mi_schedule, subtitle = TimeFmt.reminder(Reminders.dueFor(it, now))) }.toMutableList()
        if (has) items.add(SheetItem("Mark done", R.drawable.mi_check))
        sheet.show(if (has) "Change reminder" else "Remind me about this message", items) { pick ->
            if (pick.label == "Mark done") {
                Reminders.remove(this, m.channelId, m.id, cb({ Toast.makeText(this, "Reminder done", Toast.LENGTH_SHORT).show() },
                    { e -> Toast.makeText(this, e.userMessage(), Toast.LENGTH_SHORT).show() }))
                return@show
            }
            val due = Reminders.dueFor(pick.label, System.currentTimeMillis())
            if (m.channelId == null) m.channelId = channelId
            Reminders.set(this, m, guildId, placeTitle(), due, cb({ Toast.makeText(this, "I'll remind you " + TimeFmt.reminder(due), Toast.LENGTH_SHORT).show() },
                { e -> Toast.makeText(this, "Couldn't set the reminder: " + e.userMessage(), Toast.LENGTH_LONG).show() }))
        }
    }

    /** "#channel · Server", "@friend" or the group's name. */
    fun placeTitle(): String? {
        val c = store.channel(channelId) ?: return intent.getStringExtra(EXTRA_TITLE)
        if (c.isPrivate) return c.title()
        val g = store.guild(guildId)
        return "#" + c.name + (if (g != null) "  ·  " + g.name else "")
    }

    /** Edits 12Cord saw while it was open (Discord doesn't keep old versions), and when it was last edited. */
    private fun showEditHistory(m: Message) {
        val h = store.editHistory(m.id)
        dialog = {
            AlertDialog(
                onDismissRequest = { dialog = null },
                confirmButton = { TextButton(onClick = { dialog = null }) { Text("OK") } },
                icon = { Sym(R.drawable.mi_history) },
                title = { Text("Edit history") },
                text = {
                    Column(Modifier.heightIn(max = 420.dp).androidxVerticalScroll(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Last edited " + TimeFmt.full(this@ChatActivity, TimeFmt.parseIso(m.editedTimestamp)),
                            style = MaterialTheme.typography.labelLarge)
                        if (h.isEmpty()) Text("12Cord didn't see the earlier versions. Discord doesn't keep them, so 12Cord remembers edits made while the chat is open.")
                        else {
                            h.forEachIndexed { i, v ->
                                Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, shape = RoundedCornerShape(16.dp)) {
                                    Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                        Text((if (i == 0) "Original" else "Edit $i") + (v[1]?.let { " · $it" } ?: ""),
                                            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        Text(v[0].ifEmpty { "(empty)" })
                                    }
                                }
                            }
                            Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(16.dp)) {
                                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                    Text("Now", style = MaterialTheme.typography.labelMedium)
                                    Text(m.content ?: "")
                                }
                            }
                        }
                    }
                },
            )
        }
    }

    private fun setPinned(m: Message, pin: Boolean) {
        val path = "/channels/$channelId/pins/${m.id}"
        val c = cb({ m.pinned = pin; bump(m); Toast.makeText(this, if (pin) "Pinned" else "Unpinned", Toast.LENGTH_SHORT).show() },
            { e -> Toast.makeText(this, (if (pin) "Couldn't pin: " else "Couldn't unpin: ") + e.userMessage(), Toast.LENGTH_LONG).show() })
        if (pin) app.api.put(path, null, c) else app.api.delete(path, c)
    }

    private fun confirmDelete(m: Message) {
        dialog = {
            AlertDialog(
                onDismissRequest = { dialog = null },
                icon = { Sym(R.drawable.mi_delete) },
                title = { Text("Delete message?") },
                text = { Text(Markdown.plain(m.content), maxLines = 6, overflow = TextOverflow.Ellipsis) },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
                confirmButton = {
                    TextButton(onClick = {
                        dialog = null
                        app.api.delete("/channels/$channelId/messages/${m.id}", cb({ listener.onMessageDelete(channelId, m.id) },
                            { e -> Toast.makeText(this, "Delete failed: " + e.userMessage(), Toast.LENGTH_LONG).show() }))
                    }, modifier = Modifier.testTag("confirm_delete")) { Text("Delete", color = MaterialTheme.colorScheme.error) }
                },
            )
        }
    }

    /** The ⋮ menu: everything about this channel that isn't a button in the top bar. */
    private fun overflow() {
        val c = store.channel(channelId)
        val items = ArrayList<SheetItem>()
        items.add(SheetItem("Pinned messages", R.drawable.mi_push_pin))
        if (guildId != null || c?.type == Channel.GROUP_DM) items.add(SheetItem("Members", R.drawable.mi_group))
        if (c != null && c.isText) items.add(SheetItem("Threads", R.drawable.mi_forum))
        if (c != null && c.isThread) items.add(SheetItem(if (c.joined) "Leave thread" else "Join thread", R.drawable.mi_exit_to_app, key = "join"))
        if (c != null && !c.isPrivate && !c.isThread) items.add(SheetItem("Invite people", R.drawable.mi_person_add))
        if (c != null && c.type == Channel.GROUP_DM) {
            items.add(SheetItem("Add friends", R.drawable.mi_group_add))
            items.add(SheetItem("Change group name", R.drawable.mi_edit))
            items.add(SheetItem("Leave group", R.drawable.mi_logout, danger = true))
        }
        if (c != null) items.add(SheetItem(if (c.muted) "Unmute" else "Mute", if (c.muted) R.drawable.mi_notifications else R.drawable.mi_notifications_off, key = "mute"))
        items.add(SheetItem("Jump to first unread", R.drawable.mi_mark_chat_unread))
        if (canPoll()) items.add(SheetItem("Create poll", R.drawable.mi_poll))
        if (c != null && (c.isPrivate || c.isVoice)) items.add(SheetItem("Activities", R.drawable.mi_sports_esports))
        items.add(SheetItem("Refresh", R.drawable.mi_refresh))
        sheet.show(placeTitle(), items) {
            when (it.key) {
                "Pinned messages" -> SearchActivity.openPins(this, channelId, guildId, REQ_FIND)
                "Members" -> MembersActivity.open(this, channelId, guildId)
                "Threads" -> c?.let { ch -> ThreadsActivity.open(this, ch) }
                "join" -> c?.let { ch -> setJoined(!ch.joined) }
                "Invite people" -> c?.let { ch -> Actions.createInvite(this, ch) }
                "Add friends" -> c?.let { ch -> Actions.pickFriends(this, ch) }
                "Change group name" -> c?.let { ch -> Actions.renameGroup(this, ch) }
                "Leave group" -> c?.let { ch -> Actions.closeOrLeave(this, ch) }
                "mute" -> c?.let { ch -> Actions.mute(this, ch.guildId, ch.id, ch.muted, if (ch.isPrivate) ch.title() else "#" + ch.name); chromeRev++ }
                "Jump to first unread" -> jumpToUnread()
                "Create poll" -> Polls.create(this, channelId)
                "Activities" -> com.fivecord.web.ActivityHostActivity.pick(this, channelId, guildId)
                "Refresh" -> loadInitial()
            }
        }
    }

    /** Polls: in DMs always; in servers with the Send Polls permission. */
    private fun canPoll(): Boolean {
        val c = store.channel(channelId) ?: return false
        if (!canSend) return false
        return c.isPrivate || c.myPerms == -1L || Perms.has(c.myPerms, Polls.SEND_POLLS)
    }

    private fun setJoined(join: Boolean) {
        val path = "/channels/$channelId/thread-members/@me"
        val c = cb({ store.threadMembership(channelId, join); Toast.makeText(this, if (join) "Joined thread" else "Left thread", Toast.LENGTH_SHORT).show() },
            { e -> Toast.makeText(this, "Couldn't " + (if (join) "join" else "leave") + ": " + e.userMessage(), Toast.LENGTH_LONG).show() })
        if (join) app.api.put(path, null, c) else app.api.delete(path, c)
    }

    /** Open the thread started from a message (it may not be in the store yet). */
    fun openThread(threadId: String?, name: String?) {
        if (threadId == null) return
        var t = store.channel(threadId)
        if (t == null) {
            t = Channel().apply {
                id = threadId; this.name = name; type = Channel.PUBLIC_THREAD; guildId = this@ChatActivity.guildId; parentId = channelId
            }
            store.cacheThread(t)
        }
        open(this, t)
    }

    private fun createThread(m: Message) {
        var suggestion = Markdown.plain(m.content).replace('\n', ' ').trim()
        if (suggestion.isEmpty()) suggestion = "Thread"
        if (suggestion.length > 40) suggestion = suggestion.substring(0, 40).trim() + "…"
        dialog = {
            var name by remember { mutableStateOf(suggestion) }
            AlertDialog(
                onDismissRequest = { dialog = null },
                icon = { Sym(R.drawable.mi_forum) },
                title = { Text("Create thread") },
                text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Thread name") },
                    modifier = Modifier.fillMaxWidth().testTag("thread_name")) },
                dismissButton = { TextButton(onClick = { dialog = null }) { Text("Cancel") } },
                confirmButton = {
                    TextButton(onClick = {
                        dialog = null
                        val n = name.trim()
                        if (n.isEmpty()) return@TextButton
                        val body = JSONObject().put("name", if (n.length > 100) n.substring(0, 100) else n).put("auto_archive_duration", 1440)
                        app.api.post("/channels/$channelId/messages/${m.id}/threads", body, cb({ r ->
                            try {
                                val t = Channel.parse(JSONObject(r), guildId)
                                t.joined = true
                                store.threadUpsert(t)
                                m.threadId = t.id
                                m.threadName = t.name
                                bump(m)
                                open(this, t)
                            } catch (_: Exception) {}
                        }, { e -> Toast.makeText(this, "Couldn't create thread: " + e.userMessage(), Toast.LENGTH_LONG).show() }))
                    }) { Text("Create") }
                },
            )
        }
    }

    /** "Join" on a call card. */
    private val joinCall = Runnable { startCall() }

    /** Call button: open the running call, or join/start one (asking for the mic first). */
    private fun startCall() {
        val k = Calls.get()
        if (k.active() && channelId == k.channelId()) { CallActivity.open(this); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            @Suppress("DEPRECATION") requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_CALL_MIC)
            return
        }
        val vc = store.channel(channelId)
        if (vc != null && vc.isVoice) { if (k.joinChannel(vc)) CallActivity.open(this); return }
        if (k.start(channelId)) CallActivity.open(this)
    }

    // ---- rendering ------------------------------------------------------------------------------

    private fun render(m: Message): CharSequence {
        m.rendered?.let { return it }
        val out: CharSequence = if (m.isSystem) {
            val who = store.displayName(guildId, m.author, m.nick)
            val t = when (m.type) {
                1 -> "$who added someone to the group."
                2 -> "$who removed someone from the group."
                3, 24 -> "" // drawn as a call card / AutoMod card
                4 -> "$who changed the channel name: " + m.content
                5 -> "$who changed the channel icon."
                6 -> "$who pinned a message."
                7 -> "$who joined the server."
                8, 9, 10, 11 -> "$who boosted the server!"
                18 -> "$who started a thread: " + m.content
                12 -> "$who added a channel to follow: " + m.content
                else -> if (!m.content.isNullOrEmpty()) m.content else "($who: unsupported message type ${m.type})"
            }
            SpannableStringBuilder(t).apply {
                setSpan(StyleSpan(Typeface.ITALIC), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                setSpan(ForegroundColorSpan(Palette.get().textMuted), 0, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        } else {
            var r: CharSequence = md.render(m)
            if (m.editedTimestamp != null) {
                val sb = SpannableStringBuilder(r)
                val st = sb.length
                sb.append(" (edited)")
                sb.setSpan(object : android.text.style.ClickableSpan() {
                    override fun onClick(w: View) { showEditHistory(m) }
                    override fun updateDrawState(tp: android.text.TextPaint) { tp.isUnderlineText = false }
                }, st + 1, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(ForegroundColorSpan(Palette.get().textMuted), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                sb.setSpan(RelativeSizeSpan(0.75f), st, sb.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                r = sb
            }
            r
        }
        m.rendered = out
        return out
    }

    private fun hiddenBlocked(m: Message?): Boolean {
        if (m?.author == null || m.pending || m.id in shownBlocked) return false
        val r = store.relationship(m.author.id)
        return r != null && r.type == Store.Relationship.BLOCKED
    }

    companion object {
        private const val EXTRA_CHANNEL = "channel_id"
        private const val EXTRA_GUILD = "guild_id"
        private const val EXTRA_TITLE = "title"
        /** Open the chat scrolled to this message id instead of the newest ones. */
        const val EXTRA_JUMP = "jump_to"
        /** Start (or join) a call in this channel as soon as it opens. */
        const val EXTRA_CALL = "start_call"
        /** From the share sheet: text for the message box and files to attach (nothing is sent automatically). */
        const val EXTRA_SHARE_TEXT = "share_text"
        const val EXTRA_SHARE_FILES = "share_files"
        private const val PAGE = 50
        private const val MAX_KEEP = 400
        private const val GROUP_MS = 7 * 60 * 1000L
        private const val ACK_MIN_INTERVAL = 3000L
        private const val REQ_PICK = 41
        private const val REQ_CAMERA = 42
        private const val REQ_FIND = 43
        private const val REQ_MIC = 77
        private const val REQ_CALL_MIC = 78
        private const val MAX_FILES = 10
        private val QUICK = listOf("👍", "❤️", "😂", "😮", "😢")
        private val EMOJI_TOKEN: Pattern = Pattern.compile("(?<!<)(?<!<a):([\\w+\\-~]{2,32}):")
        /** One at a time: preparing several big photos at once costs a lot of memory. */
        private val PREP = Executors.newSingleThreadExecutor()
        /** When each slowmode channel lets me send again (elapsedRealtime), for this app run. */
        private val slowUntil = HashMap<String, Long>()
        /** Blocked people's messages I've chosen to see (this app run). */
        private val shownBlocked = HashSet<String>()

        /** For tests: the chat created most recently. */
        @JvmField @Volatile var lastCreated: ChatActivity? = null
        /** Test hook: the alt text shown for an attachment. */
        @JvmField @Volatile var lastAlt: com.fivecord.ui.kit.M3Dialog? = null

        @JvmStatic
        fun open(ctx: Context, c: Channel) {
            ctx.startActivity(intent(ctx, c.id, c.guildId, c.title()))
        }

        @JvmStatic
        fun intent(ctx: Context, channelId: String?, guildId: String?, title: String?): Intent =
            Intent(ctx, ChatActivity::class.java).putExtra(EXTRA_CHANNEL, channelId).putExtra(EXTRA_GUILD, guildId).putExtra(EXTRA_TITLE, title)

        /** Android 13+, or Android 12 with the photo picker from a Google Play system update. */
        @JvmStatic
        fun photoPickerAvailable(): Boolean =
            android.os.Build.VERSION.SDK_INT >= 33 ||
                android.os.ext.SdkExtensions.getExtensionVersion(android.os.Build.VERSION_CODES.R) >= 2

        private fun fromEmbed(a: Attachment) = "image/embed" == a.contentType || a.isGifv

        private fun parsePage(body: String): List<Message> {
            val out = ArrayList<Message>()
            try { val arr = JSONArray(body); for (i in 0 until arr.length()) out.add(Message.parse(arr.getJSONObject(i))) } catch (_: Exception) {}
            out.reverse() // the API returns newest first
            return out
        }
    }
}
