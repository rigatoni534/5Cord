package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.graphics.Color;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Attachment;
import com.fivecord.model.Channel;
import com.fivecord.model.Emoji;
import com.fivecord.model.Guild;
import com.fivecord.model.Message;
import com.fivecord.model.Reaction;
import com.fivecord.model.Sticker;
import com.fivecord.model.User;
import com.fivecord.net.Api;
import com.fivecord.util.CameraProvider;
import com.fivecord.net.ApiException;
import com.fivecord.util.EmojiData;
import com.fivecord.util.EmojiSpan;
import com.fivecord.util.ImagePrep;
import com.fivecord.util.LinkTouch;
import com.fivecord.util.Markdown;
import com.fivecord.util.Perms;
import com.fivecord.util.Snowflake;
import com.fivecord.util.TimeFmt;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public final class ChatActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    private static final String EXTRA_CHANNEL = "channel_id", EXTRA_GUILD = "guild_id", EXTRA_TITLE = "title";
    /** Open the chat scrolled to this message id instead of the newest ones. */
    public static final String EXTRA_JUMP = "jump_to";
    /** From the share sheet: text for the message box and files to attach (nothing is sent automatically). */
    static final String EXTRA_SHARE_TEXT = "share_text", EXTRA_SHARE_FILES = "share_files";
    private static final int PAGE = 50;
    private static final int MAX_KEEP = 400;
    private static final long GROUP_MS = 7 * 60 * 1000;
    private static final long ACK_MIN_INTERVAL = 3000;
    private static final int REQ_PICK = 41, REQ_CAMERA = 42, REQ_FIND = 43;
    private static final int MAX_FILES = 10;
    /** One at a time: preparing several photos at once would not fit in the S4's memory. */
    private static final java.util.concurrent.ExecutorService PREP = java.util.concurrent.Executors.newSingleThreadExecutor();

    private App app;
    private Store store;
    private String channelId, guildId;
    private final List<Message> messages = new ArrayList<>();
    private final MessageAdapter adapter = new MessageAdapter();
    private ListView list;
    private TextView header, status, empty, modeText;
    private View progress, modeBar;
    private EditText input;
    private ImageButton send, attach;
    private View attachBar;
    private LinearLayout attachList;
    private TextView attachText;
    /** Files picked and prepared, waiting for Send. */
    private final List<ImagePrep.Result> pending = new ArrayList<>();
    private int preparingCount;
    private int attachGen; // "Remove all" bumps this so preparations still running are dropped
    private Uri cameraUri;
    private View typingBar;
    private TextView typingText;
    private AvatarStack typingAvatars;
    private Autocomplete auto;
    /** For tests: the chat created most recently. */
    public static volatile ChatActivity lastCreated;
    /** false while showing an older stretch of history (after a jump): newer pages load on scroll. */
    private boolean atLatest = true, loadingNewer;
    private String highlightId;
    /** Read marker when the chat was opened: the NEW line goes above the first message after it. */
    private String unreadAfter;
    private View jumpBar;
    private long lastTypingSent;
    private boolean canAttach, showAvatars;
    private int avatarPx;
    private Markdown md;
    private MessageExtras extras;
    private ImageButton emojiBtn;
    private final Handler handler = new Handler();
    private boolean loadingOlder, reachedTop, loaded, resumed, wasDisconnected;
    private Message replyTo, editing;
    /** Whether the current reply pings its author (Discord's "@ ON / OFF"). */
    private boolean replyPing = true;
    private TextView modePing;
    private String lastAckedId;
    private long lastAckAt;
    private float density;
    private int thumbMaxW, thumbMaxH;

    public static void open(Context ctx, Channel c) {
        Intent i = new Intent(ctx, ChatActivity.class);
        i.putExtra(EXTRA_CHANNEL, c.id);
        i.putExtra(EXTRA_GUILD, c.guildId);
        i.putExtra(EXTRA_TITLE, c.title());
        ctx.startActivity(i);
    }

    public static Intent intent(Context ctx, String channelId, String guildId, String title) {
        Intent i = new Intent(ctx, ChatActivity.class);
        i.putExtra(EXTRA_CHANNEL, channelId);
        i.putExtra(EXTRA_GUILD, guildId);
        i.putExtra(EXTRA_TITLE, title);
        return i;
    }

    /** For tests. */
    public String channelId() { return channelId; }

    public String guildId() { return guildId; }

    public List<Message> loadedMessages() { return messages; }

    /** "#channel · Server", "@friend" or the group's name (screenshot header). */
    String placeTitle() {
        Channel c = store.channel(channelId);
        if (c == null) return getIntent().getStringExtra(EXTRA_TITLE);
        if (c.isPrivate()) return c.title();
        Guild g = store.guild(guildId);
        return "#" + c.name + (g != null ? "  ·  " + g.name : "");
    }

    private boolean shotMode;
    private Message shotPrev;

    /** A standalone row for message m as the chat draws it (screenshots); prev decides grouping. */
    View renderRow(Message m, ViewGroup parent, Message prev) {
        int i = indexOf(m.id);
        if (i < 0) return new View(this);
        shotMode = true;
        shotPrev = prev;
        try { return adapter.getView(i, null, parent); }
        finally { shotMode = false; shotPrev = null; }
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        lastCreated = this;
        app = App.get(this);
        if (!app.loggedIn()) { startActivity(new Intent(this, LoginActivity.class)); finish(); return; }
        store = app.store;
        md = new Markdown(this, store);
        channelId = getIntent().getStringExtra(EXTRA_CHANNEL);
        guildId = getIntent().getStringExtra(EXTRA_GUILD);
        density = getResources().getDisplayMetrics().density;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        compact = app.prefs.compact();
        showAvatars = app.prefs.dmAvatars() && !compact;
        avatarPx = (int) (40 * density);
        thumbMaxW = Math.min(screenW - (int) ((showAvatars ? 90 : 40) * density), (int) (300 * density));
        thumbMaxH = (int) (240 * density);

        extras = new MessageExtras(this, md, reactionHandler);
        extras.maxW = thumbMaxW;
        extras.maxH = thumbMaxH;
        extras.guildId = guildId;
        extras.onChanged = new Runnable() { @Override public void run() {
            for (Message x : messages) if (x.poll != null) x.rendered = null;
            adapter.notifyDataSetChanged();
        }};
        new Thread(new Runnable() { @Override public void run() { EmojiData.get(ChatActivity.this); } }, "emoji-preload").start();
        setContentView(R.layout.activity_chat);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        getActionBar().setTitle(getIntent().getStringExtra(EXTRA_TITLE));
        updateSubtitle();
        setupHeaderIcon();

        list = (ListView) findViewById(R.id.messages);
        status = (TextView) findViewById(R.id.status);
        empty = (TextView) findViewById(R.id.empty);
        progress = findViewById(R.id.progress);
        modeBar = findViewById(R.id.mode_bar);
        modePing = (TextView) findViewById(R.id.mode_ping);
        modePing.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { replyPing = !replyPing; updatePing(); }
        });
        modeText = (TextView) findViewById(R.id.mode_text);
        input = (EditText) findViewById(R.id.input);
        send = (ImageButton) findViewById(R.id.send);
        attach = (ImageButton) findViewById(R.id.attach);
        attachBar = findViewById(R.id.attach_bar);
        attachList = (LinearLayout) findViewById(R.id.attach_list);
        typingBar = findViewById(R.id.typing);
        typingText = (TextView) findViewById(R.id.typing_text);
        typingAvatars = (AvatarStack) findViewById(R.id.typing_avatars);
        auto = new Autocomplete(this, input, (ListView) findViewById(R.id.autocomplete), guildId, channelId, pickedEmoji,
                new Autocomplete.Source() { @Override public List<Message> loadedMessages() { return messages; } });
        input.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int before, int count) {
                if (count > 0) sendTyping();
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        if (b != null && b.getString("camera_uri") != null) cameraUri = Uri.parse(b.getString("camera_uri"));
        attachText = (TextView) findViewById(R.id.attach_text);

        header = new TextView(this);
        header.setGravity(Gravity.CENTER);
        header.setPadding(0, (int) (14 * density), 0, (int) (14 * density));
        header.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        list.addHeaderView(header, null, false);
        list.setAdapter(adapter);
        ((SwipeListView) list).setOnSwipe(new SwipeListView.OnSwipe() {
            @Override public void onSwipe(int pos) {
                if (!app.prefs.swipeReply() || pos < 0 || pos >= messages.size() || !input.isEnabled()) return;
                Message m = messages.get(pos);
                if (m.isSystem() || m.pending || m.id == null) return;
                setMode(m, null);
                input.requestFocus();
                android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
                if (im != null) im.showSoftInput(input, 0);
            }
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int s) {}
            @Override public void onScroll(AbsListView v, int first, int visible, int total) {
                if (loaded && first <= 1 && !loadingOlder && !reachedTop && !messages.isEmpty()) loadOlder();
                if (loaded && !atLatest && !loadingNewer && total > 0 && first + visible >= total - 1 && !messages.isEmpty()) loadNewer();
            }
        });

        send.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { send(); } });
        findViewById(R.id.mode_cancel).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (editing != null) input.setText("");
                setMode(null, null);
            }
        });
        empty.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (!loaded) loadInitial(); }
        });
        emojiBtn = (ImageButton) findViewById(R.id.emoji);
        emojiBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openPicker(); }
        });
        attach.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { chooseAttachment(); }
        });
        findViewById(R.id.attach_remove).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { clearAttachment(); }
        });
        jumpBar = findViewById(R.id.jump_present);
        jumpBar.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { loadInitial(); }
        });
        updatePermissions();
        Channel opened = store.channel(channelId);
        if (opened != null && opened.isUnread()) unreadAfter = opened.lastReadId;
        String jump = getIntent().getStringExtra(EXTRA_JUMP);
        if (jump != null) jumpTo(jump); else loadInitial();
        if (b == null) {
            String shared = getIntent().getStringExtra(EXTRA_SHARE_TEXT);
            if (shared == null) shared = app.prefs.draft(channelId); // what you were writing here last time
            if (shared != null && input.isEnabled()) { input.setText(shared); input.setSelection(input.length()); }
            List<Uri> files = getIntent().getParcelableArrayListExtra(EXTRA_SHARE_FILES);
            if (files != null && !files.isEmpty()) attach(files);
        }
    }

    /** Typing/activity events and the online count for this channel (what the official client asks for). */
    private void subscribeGuild() {
        if (guildId == null || store.state != Store.ConnState.CONNECTED) return;
        app.gateway.requestMemberList(guildId, channelId, 1);
        app.gateway.requestChannelCounts(guildId, channelId);
    }

    @Override protected void onResume() {
        super.onResume();
        subscribeGuild();
        resumed = true;
        store.addListener(listener);
        store.openChannelId = channelId;
        app.notifier.cancel(channelId);
        updateStatus();
        scheduleAck();
        updateTyping();
        updateSlowmode();
        com.fivecord.voice.Calls.get().addListener(callListener);
        invalidateOptionsMenu();
    }

    /** The call button turns green ("Join call") while the other person is in a call here. */
    private final com.fivecord.voice.Calls.Listener callListener = new com.fivecord.voice.Calls.Listener() {
        private String last;
        @Override public void onCallChanged() {
            com.fivecord.voice.Calls k = com.fivecord.voice.Calls.get();
            String now = k.joinable(channelId) + "|" + (k.active() && channelId.equals(k.channelId()));
            if (!now.equals(last)) { last = now; invalidateOptionsMenu(); }
        }
    };

    // ---- slowmode ------------------------------------------------------------------------

    /** When each slowmode channel lets me send again (elapsedRealtime), for this app run. */
    private static final Map<String, Long> slowUntil = new HashMap<>();

    private int slowmode() {
        Channel c = store.channel(channelId);
        if (c == null || c.slowmode <= 0 || c.isPrivate()) return 0;
        if (c.myPerms != -1 && (Perms.has(c.myPerms, Perms.MANAGE_MESSAGES) || Perms.has(c.myPerms, Perms.MANAGE_CHANNELS))) return 0;
        return c.slowmode;
    }

    private long slowLeft() {
        Long u = slowUntil.get(channelId);
        return u == null ? 0 : Math.max(0, u - SystemClock.elapsedRealtime());
    }

    private final Runnable slowTick = new Runnable() { @Override public void run() { updateSlowmode(); } };

    /** "Slowmode: 0:12" in the message box while I have to wait; the normal hint otherwise. */
    private void updateSlowmode() {
        handler.removeCallbacks(slowTick);
        if (!input.isEnabled()) return;
        long left = slowLeft();
        int sm = slowmode();
        if (left > 0 && sm > 0) {
            long sec = (left + 999) / 1000;
            input.setHint("Slowmode: " + (sec / 60) + ":" + String.format(java.util.Locale.ROOT, "%02d", sec % 60));
            send.setAlpha(0.4f);
            handler.postDelayed(slowTick, 500);
        } else {
            input.setHint(getString(R.string.message_hint) + " " + getIntent().getStringExtra(EXTRA_TITLE));
            send.setAlpha(1f);
        }
    }

    @Override protected void onPause() {
        super.onPause();
        if (editing == null && input != null) app.prefs.setDraft(channelId, input.getText().toString());
        if (recorder != null) { // never send something by accident: leaving the chat throws the recording away
            cancelVoice();
            Toast.makeText(this, "Voice message discarded", Toast.LENGTH_SHORT).show();
        }
        handler.removeCallbacks(slowTick);
        com.fivecord.voice.Calls.get().removeListener(callListener);
        resumed = false;
        store.removeListener(listener);
        if (channelId.equals(store.openChannelId)) store.openChannelId = null;
        handler.removeCallbacks(ackRunnable);
        handler.removeCallbacks(typingTick);
    }

    // ---- typing indicator ------------------------------------------------------------

    /** Tells Discord we're typing at most every 8 s (each one lasts ~10 s), only while text is being entered. */
    private void sendTyping() {
        if (editing != null || !input.isEnabled() || store.me == null || !app.prefs.sendTyping()) return;
        long now = android.os.SystemClock.uptimeMillis();
        if (lastTypingSent != 0 && now - lastTypingSent < 8000) return;
        lastTypingSent = now;
        app.api.post("/channels/" + channelId + "/typing", new JSONObject(), null);
    }

    private final Runnable typingTick = new Runnable() { @Override public void run() { updateTyping(); } };

    private void updateTyping() {
        handler.removeCallbacks(typingTick);
        List<Store.Typer> who = store.typers(channelId);
        if (who.isEmpty()) {
            typingBar.setVisibility(View.GONE);
            return;
        }
        // "Clyde is typing…", "Clyde and ice are typing…", "Clyde, ice, and 2 more are typing…";
        // one person with a custom indicator (Nitro) shows their phrase: "Clyde is yapping…"
        String text;
        int bold;
        String a = who.get(0).name;
        if (who.size() == 1) {
            String verb = who.get(0).phrase != null ? who.get(0).phrase : "is typing";
            text = a + " " + verb + "…";
            bold = a.length();
        } else if (who.size() == 2) {
            text = a + " and " + who.get(1).name + " are typing…";
            bold = -1;
        } else {
            text = a + ", " + who.get(1).name + ", and " + (who.size() - 2) + " more are typing…";
            bold = -1;
        }
        android.text.SpannableString sp = new android.text.SpannableString(text);
        android.text.style.StyleSpan b = new android.text.style.StyleSpan(android.graphics.Typeface.BOLD);
        if (bold > 0) sp.setSpan(b, 0, bold, 0);
        else {
            sp.setSpan(b, 0, a.length(), 0);
            int s2 = text.indexOf(who.get(1).name, a.length());
            if (s2 > 0) sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), s2, s2 + who.get(1).name.length(), 0);
        }
        typingText.setText(sp);
        List<String> pics = new ArrayList<>();
        for (int i = 0; i < Math.min(2, who.size()); i++) {
            User u = who.get(i).user;
            pics.add(u != null ? u.avatarOrDefault(64) : null);
        }
        typingAvatars.set(app.images, pics, Math.max(0, who.size() - 2));
        if (typingBar.getVisibility() != View.VISIBLE) {
            final boolean bottom = atBottom();
            typingBar.setVisibility(View.VISIBLE);
            // the list just got shorter: keep the newest message in view
            if (bottom) list.post(new Runnable() { @Override public void run() {
                list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1);
            }});
        }
        handler.postDelayed(typingTick, 1000); // drop names whose 10 s ran out
    }

    @Override public void onBackPressed() {
        if (auto != null && auto.isShowing()) { auto.hide(); return; }
        super.onBackPressed();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (isFinishing()) clearAttachment(); // drop copies of files that were never sent
        if (isFinishing()) AudioPlayer.stopAll();
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            app.images.trim();
            for (Message m : messages) m.rendered = null;
        }
    }

    // ---- loading -------------------------------------------------------------

    /** For tests: the text above the history ("Loading older…", "Offline · …"). */
    public String historyHeader() { return header.getText().toString(); }

    /** Bumped on every initial load so late answers for an older one are dropped. */
    private int loadGen;
    /** The list currently shows the offline copy, not a live page. */
    private boolean showingSaved;

    private void loadInitial() {
        loaded = false;
        setAtLatest(true);
        progress.setVisibility(View.VISIBLE);
        empty.setVisibility(View.GONE);
        header.setText("");
        final String account = app.accountId();
        final int gen = ++loadGen;
        // saved copy first (instant, works offline); the live page replaces it
        app.offline.loadMessages(account, channelId, handler, new com.fivecord.OfflineCache.Loaded() {
            @Override public void onLoaded(String json) {
                if (json == null || gen != loadGen || loaded || isFinishing()) return;
                List<Message> page = parsePage(json);
                if (page.isEmpty()) return;
                messages.clear();
                messages.addAll(page);
                showingSaved = true;
                reachedTop = true; // older pages need the network
                adapter.notifyDataSetChanged();
                list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1);
                header.setText("Saved messages · loading new ones…");
            }
        });
        app.api.get("/channels/" + channelId + "/messages?limit=" + PAGE, new Api.Callback() {
            @Override public void onResult(String body) {
                if (gen != loadGen) return;
                app.offline.saveMessages(account, channelId, body);
                showingSaved = false;
                progress.setVisibility(View.GONE);
                List<Message> page = parsePage(body);
                messages.clear();
                messages.addAll(page);
                reachedTop = page.size() < PAGE;
                loaded = true;
                updateHeader();
                adapter.notifyDataSetChanged();
                list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1);
                empty.setVisibility(messages.isEmpty() ? View.VISIBLE : View.GONE);
                empty.setText("No messages yet. Say hi!");
                requestMembers(page);
                scheduleAck();
            }
            @Override public void onError(ApiException e) {
                if (gen != loadGen) return;
                progress.setVisibility(View.GONE);
                if (showingSaved && e.isNetwork()) {
                    // offline: keep the saved messages on screen
                    header.setText("Offline · these are saved messages");
                    return;
                }
                empty.setVisibility(View.VISIBLE);
                if (e.status == 403) empty.setText("You don't have access to this channel.");
                else empty.setText("Couldn't load messages.\n" + e.userMessage() + "\n\nTap to retry.");
            }
        });
    }

    private void loadOlder() {
        loadingOlder = true;
        header.setText("Loading older messages…");
        String before = messages.get(0).id;
        app.api.get("/channels/" + channelId + "/messages?limit=" + PAGE + "&before=" + before, new Api.Callback() {
            @Override public void onResult(String body) {
                loadingOlder = false;
                List<Message> page = parsePage(body);
                if (page.size() < PAGE) reachedTop = true;
                // de-dupe, then prepend while keeping the scroll position
                Set<String> have = new HashSet<>();
                for (Message m : messages) have.add(m.id);
                List<Message> add = new ArrayList<>();
                for (Message m : page) if (!have.contains(m.id)) add.add(m);
                int first = list.getFirstVisiblePosition();
                View top = list.getChildAt(0);
                int offset = top == null ? 0 : top.getTop();
                messages.addAll(0, add);
                updateHeader();
                adapter.notifyDataSetChanged();
                list.setSelectionFromTop(first + add.size(), offset);
                requestMembers(add);
            }
            @Override public void onError(ApiException e) {
                // stop auto-retrying on scroll; user can retry via the header text
                header.setText("Couldn't load older messages (" + e.userMessage() + ")");
                handler.postDelayed(new Runnable() { @Override public void run() { loadingOlder = false; } }, 5000);
            }
        });
    }

    /** After a reconnect, fetch whatever we missed. */
    private void fillGap() {
        if (!atLatest) return; // loadNewer catches up when scrolled down
        if (!loaded || messages.isEmpty()) { loadInitial(); return; }
        String last = null;
        for (int i = messages.size() - 1; i >= 0; i--) if (!messages.get(i).pending) { last = messages.get(i).id; break; }
        if (last == null) { loadInitial(); return; }
        app.api.get("/channels/" + channelId + "/messages?limit=" + PAGE + "&after=" + last, new Api.Callback() {
            @Override public void onResult(String body) {
                List<Message> page = parsePage(body);
                if (page.size() >= PAGE) { loadInitial(); return; }
                for (Message m : page) if (indexOf(m.id) < 0) messages.add(m);
                adapter.notifyDataSetChanged();
                requestMembers(page);
                scheduleAck();
            }
            @Override public void onError(ApiException e) {}
        });
    }

    /** Show a message: scroll to it if loaded, else load the history around it. */
    public void jumpTo(final String id) {
        int i = indexOf(id);
        if (i >= 0 && loaded) {
            scrollToMessage(i, id);
            return;
        }
        loaded = false;
        progress.setVisibility(View.VISIBLE);
        empty.setVisibility(View.GONE);
        app.api.get("/channels/" + channelId + "/messages?limit=" + PAGE + "&around=" + id, new Api.Callback() {
            @Override public void onResult(String body) {
                progress.setVisibility(View.GONE);
                List<Message> page = parsePage(body);
                messages.clear();
                messages.addAll(page);
                reachedTop = false;
                Channel c = store.channel(channelId);
                setAtLatest(page.isEmpty() || (c != null && c.lastMessageId != null && indexOf(c.lastMessageId) >= 0));
                loaded = true;
                updateHeader();
                adapter.notifyDataSetChanged();
                int at = indexOf(id);
                if (at >= 0) scrollToMessage(at, id);
                else {
                    list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1);
                    Toast.makeText(ChatActivity.this, "That message was deleted", Toast.LENGTH_SHORT).show();
                }
                requestMembers(page);
            }
            @Override public void onError(ApiException e) {
                progress.setVisibility(View.GONE);
                Toast.makeText(ChatActivity.this, "Couldn't load that message: " + e.userMessage(), Toast.LENGTH_LONG).show();
                if (messages.isEmpty()) loadInitial(); else loaded = true;
            }
        });
    }

    /** While showing old history the list must not jump to the bottom when rows are added. */
    private void setAtLatest(boolean v) {
        atLatest = v;
        list.setTranscriptMode(v ? AbsListView.TRANSCRIPT_MODE_NORMAL : AbsListView.TRANSCRIPT_MODE_DISABLED);
        if (jumpBar != null) jumpBar.setVisibility(v ? View.GONE : View.VISIBLE);
    }

    /** Polls: in DMs always; in servers with the Send Polls permission. */
    private boolean canPoll() {
        Channel c = store.channel(channelId);
        if (c == null || !input.isEnabled()) return false;
        return c.isPrivate() || c.myPerms == -1 || Perms.has(c.myPerms, Polls.SEND_POLLS);
    }

    /** Scroll to the first unread message (loading around it if needed). */
    private void jumpToUnread() {
        if (unreadAfter == null) { Toast.makeText(this, "No unread messages", Toast.LENGTH_SHORT).show(); return; }
        for (int i = 0; i < messages.size(); i++) {
            if (Snowflake.compare(messages.get(i).id, unreadAfter) > 0) {
                list.setSelectionFromTop(i + list.getHeaderViewsCount(), (int) (40 * density));
                return;
            }
        }
        jumpTo(unreadAfter);
    }

    private void scrollToMessage(int index, String id) {
        highlightId = id;
        adapter.notifyDataSetChanged();
        list.setSelectionFromTop(index + list.getHeaderViewsCount(), list.getHeight() / 4);
        handler.postDelayed(new Runnable() { @Override public void run() {
            highlightId = null;
            adapter.notifyDataSetChanged();
        }}, 2500);
    }

    private void loadNewer() {
        String after = null;
        for (int i = messages.size() - 1; i >= 0; i--) if (!messages.get(i).pending) { after = messages.get(i).id; break; }
        if (after == null) return;
        loadingNewer = true;
        app.api.get("/channels/" + channelId + "/messages?limit=" + PAGE + "&after=" + after, new Api.Callback() {
            @Override public void onResult(String body) {
                loadingNewer = false;
                List<Message> page = parsePage(body);
                // keep the scroll position: appended rows go below, dropped ones above
                int first = list.getFirstVisiblePosition();
                View top = list.getChildAt(0);
                int offset = top == null ? 0 : top.getTop();
                for (Message m : page) if (indexOf(m.id) < 0) messages.add(m);
                int drop = Math.max(0, messages.size() - MAX_KEEP);
                if (drop > 0) {
                    messages.subList(0, drop).clear();
                    reachedTop = false;
                }
                adapter.notifyDataSetChanged();
                list.setSelectionFromTop(Math.max(0, first - drop), offset);
                if (page.size() < PAGE) {
                    setAtLatest(true);
                    scheduleAck();
                }
                updateHeader();
                requestMembers(page);
            }
            @Override public void onError(ApiException e) {
                handler.postDelayed(new Runnable() { @Override public void run() { loadingNewer = false; } }, 5000);
            }
        });
    }

    private static List<Message> parsePage(String body) {
        List<Message> out = new ArrayList<>();
        try {
            JSONArray arr = new JSONArray(body);
            for (int i = 0; i < arr.length(); i++) out.add(Message.parse(arr.getJSONObject(i)));
        } catch (Exception ignored) {}
        Collections.reverse(out); // API returns newest first
        return out;
    }

    private void requestMembers(List<Message> page) {
        if (guildId == null) return;
        Set<String> ids = new HashSet<>();
        for (Message m : page) {
            if (m.author != null && m.nick == null && !store.hasMember(guildId, m.author.id) && !m.author.bot) ids.add(m.author.id);
            if (m.referenced != null && m.referenced.author != null && !store.hasMember(guildId, m.referenced.author.id)) ids.add(m.referenced.author.id);
        }
        if (!ids.isEmpty()) app.gateway.requestMembers(guildId, ids);
    }

    private void updateHeader() {
        Channel c = store.channel(channelId);
        String name = c != null ? c.title() : getIntent().getStringExtra(EXTRA_TITLE);
        header.setText(reachedTop ? "This is the beginning of " + name + "." : "");
    }

    private int indexOf(String id) {
        for (int i = messages.size() - 1; i >= 0; i--) if (messages.get(i).id.equals(id)) return i;
        return -1;
    }

    private boolean atBottom() {
        return list.getLastVisiblePosition() >= adapter.getCount() + list.getHeaderViewsCount() - 2;
    }

    private void trimIfNeeded() {
        if (messages.size() > MAX_KEEP && atBottom()) {
            messages.subList(0, messages.size() - MAX_KEEP / 2).clear();
            reachedTop = false;
            updateHeader();
        }
    }

    // ---- live events -------------------------------------------------------------

    /** Server name plus "N online · M members" once the gateway tells us (op 39). */
    void updateSubtitle() {
        Guild g = store.guild(guildId);
        if (g == null) return;
        String counts = store.countsText(guildId, channelId);
        getActionBar().setSubtitle(counts != null ? g.name + " · " + counts : g.name);
    }

    private final Store.Listener listener = new Store.Listener() {
        @Override public void onChannelCounts(String cid) { if (channelId.equals(cid)) updateSubtitle(); }
        @Override public void onPresence(String userId) {
            if (headerUser != null && (userId == null || userId.equals(headerUser))) updateHeaderIcon();
        }
        @Override public void onPollVote(String cid, String mid, int answerId, String userId, boolean add) {
            if (!channelId.equals(cid)) return;
            int i = indexOf(mid);
            if (i < 0 || messages.get(i).poll == null) return;
            boolean me = store.me != null && store.me.id.equals(userId);
            Message m = messages.get(i);
            // my own vote was already counted when I tapped it
            if (me && add == m.poll.mine.contains(answerId)) return;
            m.poll.vote(answerId, add, me);
            adapter.notifyDataSetChanged();
        }
        @Override public void onMemberList(String gid) { if (gid.equals(guildId)) updateSubtitle(); }
        @Override public void onTyping(String cid) {
            if (channelId.equals(cid)) updateTyping();
        }
        @Override public void onStateChanged() {
            updateStatus();
            if (store.state == Store.ConnState.CONNECTED) {
                subscribeGuild();
                if (wasDisconnected) { wasDisconnected = false; fillGap(); }
            } else if (store.state == Store.ConnState.DISCONNECTED) wasDisconnected = true;
        }
        @Override public void onMessageCreate(Message m) {
            if (!channelId.equals(m.channelId) || !loaded) return;
            if (indexOf(m.id) >= 0) return;
            if (!atLatest) { // not showing the newest messages: they'll come with loadNewer
                boolean pendingHere = false;
                for (Message p : messages) if (p.pending && m.nonce != null && m.nonce.equals(p.nonce)) pendingHere = true;
                if (!pendingHere) return;
            }
            int pend = -1;
            if (m.nonce != null) for (int i = messages.size() - 1; i >= 0; i--) {
                Message p = messages.get(i);
                if (p.pending && m.nonce.equals(p.nonce)) { pend = i; break; }
            }
            if (pend >= 0) messages.set(pend, m); else messages.add(m);
            trimIfNeeded();
            adapter.notifyDataSetChanged();
            if (m.author != null && store.me != null && m.author.id.equals(store.me.id)) list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1);
            empty.setVisibility(View.GONE);
            List<Message> one = new ArrayList<>();
            one.add(m);
            requestMembers(one);
            scheduleAck();
        }
        @Override public void onInteraction(String event, org.json.JSONObject d) {
            Components.onEvent(ChatActivity.this, event, d);
        }
        @Override public void onMessageUpdate(Message m, boolean hasContent) {
            if (!channelId.equals(m.channelId)) return;
            int i = indexOf(m.id);
            if (i < 0) return;
            Message old = messages.get(i);
            if (m.callParticipants != null) { old.callParticipants = m.callParticipants; old.callEnded = m.callEnded; }
            if (hasContent || m.components != null) { old.components = m.components; old.flags = m.flags; }
            List<Attachment> merged = new ArrayList<>();
            if (hasContent) {
                if (old.content != null && m.content != null && !old.content.equals(m.content)) {
                    long t = old.editedTimestamp != null ? TimeFmt.parseIso(old.editedTimestamp) : Snowflake.time(old.id);
                    store.recordEdit(old.id, old.content, TimeFmt.message(ChatActivity.this, t));
                }
                old.content = m.content;
                old.editedTimestamp = m.editedTimestamp;
                old.mentionIds.clear(); old.mentionIds.addAll(m.mentionIds);
                old.mentions.clear(); old.mentions.addAll(m.mentions);
                old.mentionEveryone = m.mentionEveryone;
                old.pinned = m.pinned;
                merged.addAll(m.attachments);
            } else {
                // embed-only update (link preview arrived): keep files, replace embed-derived parts
                for (Attachment a : old.attachments) if (!fromEmbed(a)) merged.add(a);
                for (Attachment a : m.attachments) if (fromEmbed(a)) merged.add(a);
                if (m.content != null && m.content.length() == 0 && !old.content.isEmpty()) {
                    for (Attachment a : m.attachments) if (a.linkUrl != null && old.content.trim().equals(a.linkUrl)) old.content = "";
                }
            }
            old.embeds.clear();
            old.embeds.addAll(m.embeds);
            old.attachments.clear();
            old.attachments.addAll(merged);
            old.rendered = null;
            adapter.notifyDataSetChanged();
        }
        @Override public void onReaction(String cid, String mid, Emoji e, String userId, int kind, boolean burst, int[] colors) {
            if (!channelId.equals(cid)) return;
            int i = indexOf(mid);
            if (i < 0) return;
            Message m = messages.get(i);
            boolean mine = store.me != null && store.me.id.equals(userId);
            if (kind == Store.REACTION_REMOVE_ALL) m.reactions.clear();
            else if (kind == Store.REACTION_REMOVE_EMOJI) {
                m.reactions.remove(m.reaction(e, false));
                m.reactions.remove(m.reaction(e, true));
            } else {
                Reaction r = m.reaction(e, burst);
                if (kind == Store.REACTION_ADD) {
                    if (mine && r != null && r.me) return; // our own optimistic update already counted it
                    if (r == null) { r = new Reaction(); r.emoji = e; r.burst = burst; m.reactions.add(r); }
                    if (burst && colors != null && colors.length > 0) r.colors = colors;
                    r.count++;
                    if (mine) r.me = true;
                } else {
                    if (r == null || (mine && !r.me)) return;
                    r.count--;
                    if (mine) r.me = false;
                    if (r.count <= 0) m.reactions.remove(r);
                }
            }
            adapter.notifyDataSetChanged();
        }
        @Override public void onEmojisChanged(String gid) {
            if (gid.equals(guildId)) { for (Message m : messages) m.rendered = null; adapter.notifyDataSetChanged(); }
        }
        @Override public void onMessageDelete(String cid, String id) {
            if (!channelId.equals(cid)) return;
            int i = indexOf(id);
            if (i >= 0) { messages.remove(i); adapter.notifyDataSetChanged(); }
        }
        @Override public void onMembersLoaded(String gid) {
            if (gid.equals(guildId)) {
                for (Message m : messages) m.rendered = null;
                adapter.notifyDataSetChanged();
                if (auto.isShowing()) auto.refresh();
            }
        }
        @Override public void onChannelsChanged(String gid) {
            if (gid != null ? gid.equals(guildId) : guildId == null) updatePermissions();
        }
    };

    private void updateStatus() {
        String s = MainActivity.statusText(app);
        status.setText(s);
        status.setVisibility(s == null ? View.GONE : View.VISIBLE);
        if (s != null) wasDisconnected = true;
    }

    private LinearLayout requestBar;
    private int dp(float v) { return (int) (v * density); }

    /** Message requests: show who wants to talk with Accept / Ignore instead of the message box. */
    private void updateRequestBar(final Channel c) {
        View inputBar = (View) input.getParent();
        boolean req = c != null && c.isRequest();
        inputBar.setVisibility(req ? View.GONE : View.VISIBLE);
        if (!req) { if (requestBar != null) requestBar.setVisibility(View.GONE); return; }
        if (requestBar == null) {
            requestBar = new LinearLayout(this);
            requestBar.setOrientation(LinearLayout.VERTICAL);
            requestBar.setTag("request_bar");
            int p = dp(12);
            requestBar.setPadding(p, p, p, p);
            requestBar.setBackgroundColor(com.fivecord.util.Palette.get().bgDark);
            TextView t = new TextView(this);
            t.setTextColor(com.fivecord.util.Palette.get().text);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            requestBar.addView(t);
            LinearLayout buttons = new LinearLayout(this);
            buttons.setPadding(0, dp(10), 0, 0);
            buttons.addView(requestButton("Ignore", false, c), new LinearLayout.LayoutParams(0, dp(44), 1));
            View gap = new View(this);
            buttons.addView(gap, new LinearLayout.LayoutParams(dp(10), 1));
            buttons.addView(requestButton("Accept", true, c), new LinearLayout.LayoutParams(0, dp(44), 1));
            requestBar.addView(buttons);
            ViewGroup root = (ViewGroup) inputBar.getParent();
            root.addView(requestBar, root.indexOfChild(inputBar));
        }
        requestBar.setVisibility(View.VISIBLE);
        ((TextView) requestBar.getChildAt(0)).setText(c.spam
                ? c.title() + "'s message was flagged as likely spam. Accept it only if you know them. Accepting lets you reply."
                : c.title() + " wants to message you. Accept to reply, or ignore it. They aren't told if you ignore it.");
    }

    private TextView requestButton(String label, final boolean accept, final Channel c) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTag(accept ? "request_accept" : "request_ignore");
        b.setGravity(Gravity.CENTER);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(dp(6));
        g.setColor(accept ? com.fivecord.util.Palette.get().success : com.fivecord.util.Palette.get().bgDarker);
        b.setBackground(g);
        b.setTextColor(accept ? 0xFFFFFFFF : com.fivecord.util.Palette.get().textBright);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (accept) MessageRequestsActivity.accept(ChatActivity.this, c, new MessageRequestsActivity.Done() {
                    @Override public void done(boolean ok) { if (ok) updatePermissions(); }
                });
                else MessageRequestsActivity.ignore(ChatActivity.this, c, new MessageRequestsActivity.Done() {
                    @Override public void done(boolean ok) { if (ok) finish(); }
                });
            }
        });
        return b;
    }

    private void updatePermissions() {
        Channel c = store.channel(channelId);
        updateRequestBar(c);
        boolean canSend = c == null || c.isPrivate() || c.myPerms == -1 || Perms.has(c.myPerms, Perms.SEND_MESSAGES);
        boolean lockedThread = c != null && c.isThread() && c.locked && !(c.myPerms == -1 || Perms.has(c.myPerms, Perms.MANAGE_THREADS));
        if (lockedThread) canSend = false;
        canAttach = canSend && (c == null || c.isPrivate() || c.myPerms == -1 || Perms.has(c.myPerms, Perms.ATTACH_FILES));
        input.setEnabled(canSend);
        send.setEnabled(canSend);
        send.setAlpha(canSend ? 1f : 0.4f);
        if (!canAttach) clearAttachment();
        updateAttachButton();
        input.setHint(lockedThread ? "This thread is locked" : canSend ? getString(R.string.message_hint) + " " + getIntent().getStringExtra(EXTRA_TITLE) : getString(R.string.no_send_perm));
        if (canSend) updateSlowmode();
    }

    // ---- read acks (only for what the user actually looked at) -----------------

    private void scheduleAck() {
        handler.removeCallbacks(ackRunnable);
        long wait = Math.max(1500, ACK_MIN_INTERVAL - (SystemClock.elapsedRealtime() - lastAckAt));
        handler.postDelayed(ackRunnable, wait);
    }

    private final Runnable ackRunnable = new Runnable() { @Override public void run() {
        if (!resumed || !loaded || !atBottom()) return;
        Message last = null;
        for (int i = messages.size() - 1; i >= 0; i--) if (!messages.get(i).pending) { last = messages.get(i); break; }
        if (last == null || last.id.equals(lastAckedId)) return;
        final Channel c = store.channel(channelId);
        if (c != null && c.lastReadId != null && Snowflake.compare(last.id, c.lastReadId) <= 0 && c.mentionCount == 0) {
            lastAckedId = last.id;
            return;
        }
        lastAckedId = last.id;
        lastAckAt = SystemClock.elapsedRealtime();
        if (c != null) { c.lastMessageId = Snowflake.compare(last.id, c.lastMessageId) > 0 ? last.id : c.lastMessageId; store.markRead(c); }
        try {
            JSONObject body = new JSONObject();
            body.put("token", JSONObject.NULL);
            app.api.post("/channels/" + channelId + "/messages/" + last.id + "/ack", body, null);
        } catch (Exception ignored) {}
    }};

    // ---- sending -----------------------------------------------------------------

    private void setMode(Message reply, Message edit) {
        replyTo = reply;
        editing = edit;
        if (edit != null) clearAttachment(); // edits can't add files
        updateAttachButton();
        if (reply == null && edit == null) { modeBar.setVisibility(View.GONE); return; }
        modeBar.setVisibility(View.VISIBLE);
        if (edit != null) modeText.setText("Editing message");
        else modeText.setText("Replying to " + store.displayName(guildId, reply.author, reply.nick));
        boolean mine = reply != null && reply.author != null && store.me != null && reply.author.id.equals(store.me.id);
        modePing.setVisibility(reply != null && !mine ? View.VISIBLE : View.GONE);
        if (reply != null) { replyPing = app.prefs.replyPing(); updatePing(); }
    }

    private void updatePing() {
        modePing.setText(replyPing ? "@ ON" : "@ OFF");
        modePing.setTextColor(replyPing ? com.fivecord.util.Palette.get().link : com.fivecord.util.Palette.get().textMuted);
    }

    /** message_reference plus allowed_mentions honouring the "@ ON/OFF" reply switch. */
    private void putReply(JSONObject body) throws org.json.JSONException {
        if (replyTo == null) return;
        JSONObject ref = new JSONObject();
        ref.put("message_id", replyTo.id);
        ref.put("channel_id", channelId);
        if (guildId != null) ref.put("guild_id", guildId);
        ref.put("fail_if_not_exists", false);
        body.put("message_reference", ref);
        if (!replyPing) {
            body.put("allowed_mentions", new JSONObject()
                    .put("parse", new JSONArray().put("users").put("roles").put("everyone"))
                    .put("replied_user", false));
        }
    }

    private void send() {
        final String text = convertEmoji(auto.convert(input.getText().toString().trim()));
        if (preparingCount > 0 && editing == null) {
            Toast.makeText(this, "Still preparing attachments…", Toast.LENGTH_SHORT).show();
            return;
        }
        if (text.length() == 0 && (pending.isEmpty() || editing != null)) return;
        if (text.length() > 2000) {
            Toast.makeText(this, "Message too long (" + text.length() + "/2000)", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            if (editing != null) {
                final Message target = editing;
                JSONObject body = new JSONObject();
                body.put("content", text);
                input.setText("");
                setMode(null, null);
                app.api.patch("/channels/" + channelId + "/messages/" + target.id, body, new Api.Callback() {
                    @Override public void onResult(String r) {
                        try {
                            Message m = Message.parse(new JSONObject(r));
                            listener.onMessageUpdate(m, true);
                        } catch (Exception ignored) {}
                    }
                    @Override public void onError(ApiException e) {
                        Toast.makeText(ChatActivity.this, "Edit failed: " + e.userMessage(), Toast.LENGTH_LONG).show();
                        if (input.length() == 0) { input.setText(text); setMode(null, target); }
                    }
                });
                return;
            }
            if (store.me == null) {
                Toast.makeText(this, "Still connecting, try again in a moment", Toast.LENGTH_SHORT).show();
                return;
            }
            if (slowmode() > 0 && slowLeft() > 0) {
                Toast.makeText(this, "Slowmode is on. Wait " + ((slowLeft() + 999) / 1000) + " s", Toast.LENGTH_SHORT).show();
                return;
            }
            if (slowmode() > 0) { slowUntil.put(channelId, SystemClock.elapsedRealtime() + slowmode() * 1000L); updateSlowmode(); }
            app.prefs.setDraft(channelId, null);
            if (!atLatest) loadInitial(); // sending returns to the newest messages
            final List<ImagePrep.Result> files = new ArrayList<>(pending);
            final Message local = new Message();
            local.id = local.nonce = Snowflake.now();
            local.channelId = channelId;
            local.guildId = guildId;
            local.author = store.me;
            local.content = text;
            local.pending = true;
            local.referenced = replyTo;
            final Message replyFor = replyTo;
            JSONObject body = new JSONObject();
            body.put("content", text);
            body.put("nonce", local.nonce);
            body.put("tts", false);
            final List<Api.Part> parts = new ArrayList<>();
            if (!files.isEmpty()) {
                JSONArray atts = new JSONArray();
                for (int i = 0; i < files.size(); i++) {
                    ImagePrep.Result f = files.get(i);
                    Attachment ph = new Attachment();
                    ph.filename = "Uploading " + f.fileName + "…";
                    ph.contentType = "application/x-5cord-uploading";
                    ph.size = f.length();
                    local.attachments.add(ph);
                    JSONObject a = new JSONObject();
                    a.put("id", i);
                    a.put("filename", f.fileName);
                    if (f.description != null) a.put("description", f.description);
                    atts.put(a);
                    parts.add(new Api.Part(f.fileName, f.mime, f.data, f.file));
                }
                body.put("attachments", atts);
            }
            putReply(body);
            messages.add(local);
            lastTypingSent = 0; // a sent message ends "typing"; the next keystroke starts it again
            adapter.notifyDataSetChanged();
            list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1);
            empty.setVisibility(View.GONE);
            input.setText("");
            setMode(null, null);
            if (!files.isEmpty()) { pending.clear(); refreshAttachBar(); } // files stay on disk until the upload succeeds
            Api.Callback cb = new Api.Callback() {
                @Override public void onResult(String r) {
                    try {
                        Message m = Message.parse(new JSONObject(r));
                        int i = messages.indexOf(local);
                        if (i >= 0) {
                            boolean wasLast = i == messages.size() - 1
                                    && list.getLastVisiblePosition() >= adapter.getCount() + list.getHeaderViewsCount() - 2;
                            if (indexOf(m.id) >= 0) messages.remove(i); else messages.set(i, m);
                            adapter.notifyDataSetChanged();
                            // the real message (with its pictures) is taller than the placeholder
                            if (wasLast) list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1);
                        }
                    } catch (Exception ignored) {}
                    for (ImagePrep.Result f : files) f.discard();
                }
                @Override public void onError(ApiException e) {
                    slowUntil.remove(channelId);
                    updateSlowmode();
                    messages.remove(local);
                    adapter.notifyDataSetChanged();
                    if (input.length() == 0) input.setText(text);
                    if (!files.isEmpty() && pending.isEmpty() && preparingCount == 0 && editing == null && !isFinishing()) {
                        pending.addAll(files); // give the files back so Send can retry
                        refreshAttachBar();
                        if (replyFor != null && replyTo == null) setMode(replyFor, null);
                    }
                    if (e.code == 200000 || e.code == 200001) autoModNotice(text);
                    else Toast.makeText(ChatActivity.this, "Not sent: " + Moderation.message(e), Toast.LENGTH_LONG).show();
                }
            };
            if (!parts.isEmpty()) app.api.upload("/channels/" + channelId + "/messages", body, parts, cb);
            else app.api.post("/channels/" + channelId + "/messages", body, cb);
        } catch (Exception e) {
            Toast.makeText(this, "Error: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    // ---- emoji, stickers, reactions ------------------------------------------------

    private static final Pattern EMOJI_TOKEN = Pattern.compile("(?<!<)(?<!<a):([\\w+\\-~]{2,32}):");
    /** Custom emoji picked from the picker by name, so ":name:" maps back to exactly that one. */
    private final Map<String, Emoji> pickedEmoji = new HashMap<>();

    private static boolean fromEmbed(Attachment a) {
        return "image/embed".equals(a.contentType) || a.isGifv();
    }

    private boolean canReact() {
        Channel c = store.channel(channelId);
        return c == null || c.isPrivate() || c.myPerms == -1 || Perms.has(c.myPerms, Perms.ADD_REACTIONS);
    }

    /** ":name:" -> custom emoji markup or the unicode character, like the official clients do. */
    String convertEmoji(String text) {
        if (text.indexOf(':') < 0) return text;
        EmojiData data = EmojiData.peek();
        Matcher m = EMOJI_TOKEN.matcher(text);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String name = m.group(1);
            Emoji e = pickedEmoji.get(name);
            if (e == null) e = store.findCustomEmoji(name, guildId);
            String rep = null;
            if (e != null) rep = e.toMessage();
            else if (data != null) rep = data.unicode(name);
            m.appendReplacement(sb, Matcher.quoteReplacement(rep != null ? rep : m.group(0)));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    private void openPicker() {
        boolean canSend = input.isEnabled() && editing == null;
        EmojiPicker p = new EmojiPicker(this, guildId, canSend, new EmojiPicker.Listener() {
            @Override public void onEmoji(Emoji e) {
                String ins;
                if (e.isCustom()) { pickedEmoji.put(e.name, e); ins = ":" + e.name + ":"; }
                else ins = e.name;
                int st = Math.max(0, input.getSelectionStart()), en = Math.max(0, input.getSelectionEnd());
                input.getText().replace(Math.min(st, en), Math.max(st, en), ins);
                input.requestFocus();
            }
            @Override public void onSticker(Sticker sk) { sendSticker(sk); }
        });
        if (canSend) p.onGif = new EmojiPicker.GifListener() {
            @Override public void onGif(String url) {
                // a GIF goes out as its own message (the link, which Discord turns into the GIF), like on Discord
                String keep = input.getText().toString();
                input.setText(url);
                send();
                if (input.length() == 0 && keep.length() > 0) { input.setText(keep); input.setSelection(input.length()); }
            }
        };
        p.show();
    }

    private void sendSticker(Sticker sk) {
        if (store.me == null) return;
        try {
            final Message local = new Message();
            local.id = local.nonce = Snowflake.now();
            local.channelId = channelId;
            local.guildId = guildId;
            local.author = store.me;
            local.content = "";
            local.pending = true;
            local.stickers.add(sk);
            local.referenced = replyTo;
            JSONObject body = new JSONObject();
            body.put("sticker_ids", new JSONArray().put(sk.id));
            body.put("nonce", local.nonce);
            putReply(body);
            messages.add(local);
            adapter.notifyDataSetChanged();
            list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1);
            setMode(null, null);
            app.api.post("/channels/" + channelId + "/messages", body, new Api.Callback() {
                @Override public void onResult(String r) {
                    try {
                        Message m = Message.parse(new JSONObject(r));
                        int i = messages.indexOf(local);
                        if (i >= 0) { if (indexOf(m.id) >= 0) messages.remove(i); else messages.set(i, m); adapter.notifyDataSetChanged(); }
                    } catch (Exception ignored) {}
                }
                @Override public void onError(ApiException e) {
                    slowUntil.remove(channelId);
                    updateSlowmode();
                    messages.remove(local);
                    adapter.notifyDataSetChanged();
                    Toast.makeText(ChatActivity.this, "Sticker not sent: " + e.userMessage(), Toast.LENGTH_LONG).show();
                }
            });
        } catch (Exception ignored) {}
    }

    private final MessageExtras.ReactionHandler reactionHandler = new MessageExtras.ReactionHandler() {
        @Override public void toggle(final Message m, final Reaction r) {
            if (m.pending) return;
            final boolean adding = !r.me;
            if (adding && !canReact()) { Toast.makeText(ChatActivity.this, "You can't add reactions here", Toast.LENGTH_SHORT).show(); return; }
            applyMine(m, r, adding);
            String base = "/channels/" + channelId + "/messages/" + m.id + "/reactions/" + r.emoji.reactionKey();
            Api.Callback cb = new Api.Callback() {
                @Override public void onResult(String body) {}
                @Override public void onError(ApiException e) {
                    applyMine(m, r, !adding);
                    Toast.makeText(ChatActivity.this, (r.burst ? "Super reaction failed: " : "Reaction failed: ") + e.userMessage(), Toast.LENGTH_SHORT).show();
                }
            };
            // super reactions: type=1 to add, and the type goes in the path to remove
            if (adding) app.api.put(base + "/@me" + (r.burst ? "?type=1" : ""), null, cb);
            else app.api.delete(base + (r.burst ? "/1/@me" : "/@me"), cb);
        }

        @Override public void addSuperReaction(final Message m) {
            if (!canReact()) { Toast.makeText(ChatActivity.this, "You can't add reactions here", Toast.LENGTH_SHORT).show(); return; }
            EmojiPicker p = new EmojiPicker(ChatActivity.this, guildId, false, new EmojiPicker.Listener() {
                @Override public void onEmoji(Emoji e) {
                    Reaction r = m.reaction(e, true);
                    if (r != null && r.me) return;
                    if (r == null) { r = new Reaction(); r.emoji = e; r.burst = true; }
                    toggle(m, r);
                }
                @Override public void onSticker(Sticker s) {}
            });
            p.show();
            Toast.makeText(ChatActivity.this, "Pick an emoji for your super reaction", Toast.LENGTH_SHORT).show();
        }

        @Override public void addReaction(final Message m) {
            if (!canReact()) { Toast.makeText(ChatActivity.this, "You can't add reactions here", Toast.LENGTH_SHORT).show(); return; }
            new EmojiPicker(ChatActivity.this, guildId, false, new EmojiPicker.Listener() {
                @Override public void onEmoji(Emoji e) {
                    Reaction r = m.reaction(e, false);
                    if (r != null && r.me) return;
                    if (r == null) { r = new Reaction(); r.emoji = e; }
                    toggle(m, r);
                }
                @Override public void onSticker(Sticker s) {}
            }).show();
        }

        @Override public void showWho(Message m, final Reaction r) {
            app.api.get("/channels/" + channelId + "/messages/" + m.id + "/reactions/" + r.emoji.reactionKey() + "?limit=50" + (r.burst ? "&type=1" : ""), new Api.Callback() {
                @Override public void onResult(String body) {
                    StringBuilder sb = new StringBuilder();
                    try {
                        JSONArray a = new JSONArray(body);
                        for (int i = 0; i < a.length(); i++) {
                            User u = User.parse(a.getJSONObject(i));
                            if (sb.length() > 0) sb.append('\n');
                            sb.append(store.displayName(guildId, u, null));
                        }
                    } catch (Exception ignored) {}
                    if (r.count > 50) sb.append("\n…and ").append(r.count - 50).append(" more");
                    if (isFinishing()) return;
                    new AlertDialog.Builder(ChatActivity.this)
                            .setTitle((r.burst ? "Super reactions  " : "") + (r.emoji.isCustom() ? ":" + r.emoji.name + ":" : r.emoji.name) + "  " + r.count)
                            .setMessage(sb.length() > 0 ? sb.toString() : "Nobody")
                            .setPositiveButton("OK", null).show();
                }
                @Override public void onError(ApiException e) {
                    Toast.makeText(ChatActivity.this, e.userMessage(), Toast.LENGTH_SHORT).show();
                }
            });
        }
    };

    private void applyMine(Message m, Reaction r, boolean add) {
        if (add) {
            if (r.me) return;
            r.me = true;
            r.count++;
            if (!m.reactions.contains(r)) m.reactions.add(r);
        } else {
            if (!r.me) return;
            r.me = false;
            r.count--;
            if (r.count <= 0) m.reactions.remove(r);
        }
        adapter.notifyDataSetChanged();
    }

    // ---- image attachments ---------------------------------------------------------

    private void updateAttachButton() {
        boolean on = canAttach && editing == null;
        attach.setEnabled(on);
        attach.setAlpha(on ? 1f : 0.35f);
    }

    // ---- voice messages ------------------------------------------------------------------

    /** Voice messages start from the + menu. */
    private VoiceRecorder recorder;
    private View voiceBar;
    private TextView voiceTime;
    private View voiceLevel;
    private static final int REQ_MIC = 77;

    private void startVoice() {
        if (recorder != null) return;
        if (slowmode() > 0 && slowLeft() > 0) {
            Toast.makeText(this, "Slowmode is on. Wait " + ((slowLeft() + 999) / 1000) + " s", Toast.LENGTH_SHORT).show();
            return;
        }
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            return;
        }
        java.io.File dir = new java.io.File(getCacheDir(), "voice");
        //noinspection ResultOfMethodCallIgnored
        dir.mkdirs();
        recorder = new VoiceRecorder(new java.io.File(dir, "voice-message-" + System.currentTimeMillis() + ".ogg"), new VoiceRecorder.Listener() {
            @Override public void onLevel(long ms, float level) {
                if (voiceTime == null) return;
                voiceTime.setText(AudioPlayer.fmt(ms));
                ViewGroup.LayoutParams lp = voiceLevel.getLayoutParams();
                lp.width = (int) (density * (4 + 60 * level));
                voiceLevel.setLayoutParams(lp);
            }
            @Override public void onStopped(String error) {
                if (error != null) {
                    Toast.makeText(ChatActivity.this, "Recording failed: " + error, Toast.LENGTH_LONG).show();
                    cancelVoice();
                } else finishVoice(); // 10-minute limit reached
            }
        });
        showVoiceBar(true);
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        recorder.start();
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_MIC && results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) startVoice();
        else if (code == REQ_MIC) Toast.makeText(this, "12Cord needs the microphone to record voice messages", Toast.LENGTH_LONG).show();
        if (code == REQ_CALL_MIC) {
            boolean ok = results.length > 0 && results[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
            if (!ok) Toast.makeText(this, "12Cord needs the microphone for calls", Toast.LENGTH_LONG).show();
            else startCall();
        }
    }

    private void showVoiceBar(boolean on) {
        View inputRow = (View) input.getParent();
        if (on && voiceBar == null) {
            LinearLayout bar = new LinearLayout(this);
            bar.setTag("voice_bar");
            bar.setGravity(Gravity.CENTER_VERTICAL);
            bar.setBackgroundColor(com.fivecord.util.Palette.get().bg);
            int p = (int) (8 * density);
            bar.setPadding(p * 2, p, p, p);
            ImageView dot = new ImageView(this);
            dot.setImageDrawable(com.fivecord.util.Icons.get(this, R.drawable.mi_fiber_manual_record, com.fivecord.util.Palette.get().danger, 18));
            bar.addView(dot);
            voiceTime = new TextView(this);
            voiceTime.setText("0:00");
            voiceTime.setTextColor(com.fivecord.util.Palette.get().textBright);
            voiceTime.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            voiceTime.setPadding(p, 0, p, 0);
            bar.addView(voiceTime);
            voiceLevel = new View(this);
            android.graphics.drawable.GradientDrawable lv = new android.graphics.drawable.GradientDrawable();
            lv.setColor(com.fivecord.util.Palette.get().accent);
            lv.setCornerRadius(3 * density);
            voiceLevel.setBackground(lv);
            bar.addView(voiceLevel, new LinearLayout.LayoutParams((int) (4 * density), (int) (6 * density)));
            View spring = new View(this);
            bar.addView(spring, new LinearLayout.LayoutParams(0, 1, 1));
            ImageButton trash = new ImageButton(this);
            trash.setTag("voice_cancel");
            trash.setContentDescription("Delete recording");
            trash.setBackground(null);
            trash.setImageDrawable(com.fivecord.util.Icons.get(this, R.drawable.mi_delete, com.fivecord.util.Palette.get().textMuted, 26));
            trash.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { cancelVoice(); } });
            bar.addView(trash, new LinearLayout.LayoutParams((int) (52 * density), (int) (48 * density)));
            ImageButton go = new ImageButton(this);
            go.setTag("voice_send");
            go.setContentDescription("Send voice message");
            go.setBackground(null);
            go.setImageDrawable(com.fivecord.util.Icons.get(this, R.drawable.mi_send, com.fivecord.util.Palette.get().accentLight, 26));
            go.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { finishVoice(); } });
            bar.addView(go, new LinearLayout.LayoutParams((int) (52 * density), (int) (48 * density)));
            ViewGroup root = (ViewGroup) inputRow.getParent();
            root.addView(bar, root.indexOfChild(inputRow), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, inputRow.getHeight() > 0 ? inputRow.getHeight() : ViewGroup.LayoutParams.WRAP_CONTENT));
            voiceBar = bar;
        }
        if (voiceBar != null) voiceBar.setVisibility(on ? View.VISIBLE : View.GONE);
        inputRow.setVisibility(on ? View.GONE : View.VISIBLE);
    }

    private void cancelVoice() {
        VoiceRecorder r = recorder;
        recorder = null;
        if (r != null) r.cancel();
        showVoiceBar(false);
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void finishVoice() {
        final VoiceRecorder r = recorder;
        recorder = null;
        showVoiceBar(false);
        getWindow().clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (r == null) return;
        r.finish(new VoiceRecorder.Done() {
            @Override public void done(VoiceRecorder.Result res) {
                if (res == null) {
                    Toast.makeText(ChatActivity.this, "Recording failed: " + r.error(), Toast.LENGTH_LONG).show();
                    return;
                }
                if (res.seconds < 0.5f) {
                    //noinspection ResultOfMethodCallIgnored
                    res.file.delete();
                    Toast.makeText(ChatActivity.this, "Too short. Talk a little longer, then tap send.", Toast.LENGTH_SHORT).show();
                    return;
                }
                if (!isFinishing()) sendVoice(res);
            }
        });
    }

    /**
     * Discord's voice message flow: ask for an upload slot (POST /attachments), PUT the Ogg file
     * there, then post a message flagged IS_VOICE_MESSAGE with its length and waveform.
     */
    private void sendVoice(final VoiceRecorder.Result res) {
        if (store.me == null) { Toast.makeText(this, "Still connecting, try again in a moment", Toast.LENGTH_SHORT).show(); return; }
        if (!atLatest) loadInitial();
        final Message local = new Message();
        local.id = local.nonce = Snowflake.now();
        local.channelId = channelId;
        local.guildId = guildId;
        local.author = store.me;
        local.content = "";
        local.pending = true;
        local.referenced = replyTo;
        local.flags = 1 << 13;
        Attachment ph = new Attachment();
        ph.filename = "Sending voice message…";
        ph.contentType = "application/x-5cord-uploading";
        ph.size = res.file.length();
        local.attachments.add(ph);
        messages.add(local);
        adapter.notifyDataSetChanged();
        list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1);
        empty.setVisibility(View.GONE);
        final Message replyFor = replyTo;
        setMode(null, null);
        if (slowmode() > 0) { slowUntil.put(channelId, SystemClock.elapsedRealtime() + slowmode() * 1000L); updateSlowmode(); }
        final Runnable failed = new Runnable() { @Override public void run() {
            messages.remove(local);
            adapter.notifyDataSetChanged();
            slowUntil.remove(channelId);
            updateSlowmode();
            if (replyFor != null && replyTo == null) setMode(replyFor, null);
        }};
        try {
            JSONObject req = new JSONObject().put("files", new JSONArray().put(new JSONObject()
                    .put("filename", "voice-message.ogg").put("file_size", res.file.length()).put("id", "0").put("is_clip", false)));
            app.api.post("/channels/" + channelId + "/attachments", req, new Api.Callback() {
                @Override public void onResult(String body) {
                    try {
                        JSONObject slot = new JSONObject(body).getJSONArray("attachments").getJSONObject(0);
                        final String uploaded = slot.getString("upload_filename");
                        app.api.putFile(slot.getString("upload_url"), res.file, "audio/ogg", new Api.Callback() {
                            @Override public void onResult(String b) { postVoice(local, res, uploaded, replyFor, failed); }
                            @Override public void onError(ApiException e) {
                                failed.run();
                                Toast.makeText(ChatActivity.this, "Voice message not sent: " + e.userMessage(), Toast.LENGTH_LONG).show();
                            }
                        });
                    } catch (Exception e) {
                        failed.run();
                        Toast.makeText(ChatActivity.this, "Voice message not sent", Toast.LENGTH_LONG).show();
                    }
                }
                @Override public void onError(ApiException e) {
                    failed.run();
                    Toast.makeText(ChatActivity.this, "Voice message not sent: " + e.userMessage(), Toast.LENGTH_LONG).show();
                }
            });
        } catch (Exception e) { failed.run(); }
    }

    private void postVoice(final Message local, final VoiceRecorder.Result res, String uploaded, Message replyFor, final Runnable failed) {
        try {
            JSONObject att = new JSONObject().put("id", "0").put("channel_id", channelId).put("filename", "voice-message.ogg")
                    .put("uploaded_filename", uploaded).put("duration_secs", Math.round(res.seconds * 100) / 100.0)
                    .put("waveform", res.waveform);
            JSONObject body = new JSONObject().put("flags", 1 << 13).put("channel_id", channelId).put("content", "")
                    .put("nonce", local.nonce).put("type", 0).put("sticker_ids", new JSONArray())
                    .put("attachments", new JSONArray().put(att));
            Message keep = replyTo;
            replyTo = replyFor;
            putReply(body);
            replyTo = keep;
            app.api.post("/channels/" + channelId + "/messages", body, new Api.Callback() {
                @Override public void onResult(String r) {
                    //noinspection ResultOfMethodCallIgnored
                    res.file.delete();
                    try {
                        Message m = Message.parse(new JSONObject(r));
                        int i = messages.indexOf(local);
                        if (i >= 0) { if (indexOf(m.id) >= 0) messages.remove(i); else messages.set(i, m); }
                        adapter.notifyDataSetChanged();
                    } catch (Exception ignored) {}
                }
                @Override public void onError(ApiException e) {
                    failed.run();
                    Toast.makeText(ChatActivity.this, "Voice message not sent: " + e.userMessage(), Toast.LENGTH_LONG).show();
                }
            });
        } catch (Exception e) { failed.run(); }
    }

    private long uploadLimit() { return store.hasNitro() ? 50L * 1024 * 1024 : ImagePrep.MAX_UPLOAD; }

    private void chooseAttachment() {
        final boolean hasCamera = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE).resolveActivity(getPackageManager()) != null;
        BottomSheet sheet = new BottomSheet(this).title("Attach");
        sheet.add(R.drawable.mi_photo_library, "Photos & videos");
        if (hasCamera) sheet.add(R.drawable.mi_photo_camera, "Take photo");
        sheet.add(R.drawable.mi_insert_drive_file, "File");
        // voice messages go out on their own, so only when nothing else is waiting to be sent
        if (pending.isEmpty() && preparingCount == 0) sheet.add(R.drawable.mi_mic, "Voice message");
        sheet.show(new BottomSheet.OnPick() {
            @Override public void onPick(String it) {
                if ("Voice message".equals(it)) { startVoice(); return; }
                if (pending.size() + preparingCount >= MAX_FILES) {
                    Toast.makeText(ChatActivity.this, "You can attach up to " + MAX_FILES + " files", Toast.LENGTH_SHORT).show();
                    return;
                }
                if ("Take photo".equals(it)) takePhoto();
                else if ("File".equals(it)) pick(true);
                else pickMedia(MAX_FILES - pending.size() - preparingCount);
            }
        });
    }

    /** Android's photo picker (no storage permission; the app only sees what you pick). */
    private void pickMedia(int max) {
        if (photoPickerAvailable()) {
            Intent i = new Intent(android.provider.MediaStore.ACTION_PICK_IMAGES);
            if (max > 1) i.putExtra(android.provider.MediaStore.EXTRA_PICK_IMAGES_MAX,
                    Math.min(max, android.provider.MediaStore.getPickImagesMaxLimit()));
            try { startActivityForResult(i, REQ_PICK); return; } catch (Exception ignored) {}
        }
        pick(false);
    }

    /** Android 13+, or Android 12 with the photo picker from a Google Play system update. */
    @android.annotation.SuppressLint("NewApi")
    static boolean photoPickerAvailable() {
        if (android.os.Build.VERSION.SDK_INT >= 33) return true;
        return android.os.ext.SdkExtensions.getExtensionVersion(android.os.Build.VERSION_CODES.R) >= 2;
    }

    private void pick(boolean anyFile) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType(anyFile ? "*/*" : "image/*");
        if (!anyFile) i.putExtra(Intent.EXTRA_MIME_TYPES, new String[] { "image/*", "video/*" });
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, anyFile ? "Attach file" : "Attach photo or video"), REQ_PICK);
        } catch (Exception e) {
            Toast.makeText(this, "No gallery or file app found", Toast.LENGTH_SHORT).show();
        }
    }

    private void takePhoto() {
        cameraUri = CameraProvider.newPhoto(this);
        Intent i = new Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE);
        i.putExtra(android.provider.MediaStore.EXTRA_OUTPUT, cameraUri);
        // the system copies EXTRA_OUTPUT into ClipData and grants the camera app these flags
        i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivityForResult(i, REQ_CAMERA);
        } catch (Exception e) {
            cameraUri = null;
            Toast.makeText(this, "No camera app found", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (cameraUri != null) out.putString("camera_uri", cameraUri.toString());
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == SlashCommands.REQ_COMMAND_FILE) {
            if (res == RESULT_OK && data != null) SlashCommands.onFilePicked(this, data.getData());
        } else if (req == REQ_FIND && res == RESULT_OK && data != null && data.getStringExtra(SearchActivity.RESULT_MESSAGE) != null) {
            jumpTo(data.getStringExtra(SearchActivity.RESULT_MESSAGE));
        } else if (req == REQ_PICK && res == RESULT_OK && data != null) {
            List<Uri> uris = new ArrayList<>();
            android.content.ClipData clip = data.getClipData();
            if (clip != null) {
                for (int i = 0; i < clip.getItemCount(); i++) {
                    Uri u = clip.getItemAt(i).getUri();
                    if (u != null && !uris.contains(u)) uris.add(u);
                }
            }
            if (uris.isEmpty() && data.getData() != null) uris.add(data.getData());
            attach(uris);
        } else if (req == REQ_CAMERA) {
            final Uri u = cameraUri;
            cameraUri = null;
            if (u == null) return;
            if (res != RESULT_OK) {
                try { //noinspection ResultOfMethodCallIgnored
                    CameraProvider.file(this, u).delete();
                } catch (Exception ignored) {}
                return;
            }
            // Some camera apps ignore EXTRA_OUTPUT and only return a small preview bitmap.
            Object preview = data != null && data.getExtras() != null ? data.getExtras().get("data") : null;
            try {
                java.io.File f = CameraProvider.file(this, u);
                if (f.length() == 0 && preview instanceof android.graphics.Bitmap) {
                    java.io.FileOutputStream out = new java.io.FileOutputStream(f);
                    try { ((android.graphics.Bitmap) preview).compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, out); }
                    finally { out.close(); }
                }
            } catch (Exception ignored) {}
            attach(Collections.singletonList(u));
        }
    }

    /** For tests and the share sheet: attach one file. */
    public void attachImage(Uri uri) { attach(Collections.singletonList(uri)); }

    /** Prepare (resize/rotate images, copy other files) off the main thread, then show them above the input. */
    public void attach(List<Uri> uris) {
        if (uris.isEmpty()) return;
        if (!canAttach || editing != null) {
            Toast.makeText(this, "You can't attach files here", Toast.LENGTH_SHORT).show();
            return;
        }
        int room = MAX_FILES - pending.size() - preparingCount;
        if (uris.size() > room) {
            Toast.makeText(this, "Only " + MAX_FILES + " files per message; extra ones were skipped", Toast.LENGTH_LONG).show();
            uris = uris.subList(0, Math.max(0, room));
        }
        final Context ctx = getApplicationContext();
        final long limit = uploadLimit();
        final int gen = attachGen;
        for (final Uri uri : uris) {
            preparingCount++;
            PREP.execute(new Runnable() { @Override public void run() {
                ImagePrep.Result r = null;
                String err = null;
                if (gen == attachGen) {
                    try {
                        r = ImagePrep.prepareAny(ctx, uri, limit);
                    } catch (OutOfMemoryError e) {
                        err = "Not enough memory to prepare this file";
                    } catch (SecurityException e) {
                        err = "No permission to read this file";
                    } catch (Exception e) {
                        err = e.getMessage() != null ? e.getMessage() : "Couldn't read this file";
                    }
                    if ("content".equals(uri.getScheme()) && (ctx.getPackageName() + ".camera").equals(uri.getAuthority())) {
                        try { //noinspection ResultOfMethodCallIgnored
                            CameraProvider.file(ctx, uri).delete();
                        } catch (Exception ignored) {}
                    }
                }
                final ImagePrep.Result fr = r;
                final String ferr = err;
                handler.post(new Runnable() { @Override public void run() {
                    if (gen != attachGen || isFinishing()) { // removed meanwhile
                        if (fr != null) fr.discard();
                        return;
                    }
                    preparingCount--;
                    if (fr != null) pending.add(fr);
                    else Toast.makeText(ChatActivity.this, ferr, Toast.LENGTH_LONG).show();
                    refreshAttachBar();
                }});
            }});
        }
        refreshAttachBar();
    }

    /** Test hooks: the last alt text editor and alt text shown. */
    public static volatile android.app.AlertDialog lastDescribe, lastAlt;

    /** Alt text for a file about to be sent: read out by screen readers, shown under "ALT". */
    private void describe(final ImagePrep.Result r) {
        final EditText et = new EditText(this);
        et.setHint("Describe this for people who can't see it");
        et.setText(r.description != null ? r.description : "");
        et.setSelection(et.getText().length());
        et.setFilters(new android.text.InputFilter[]{ new android.text.InputFilter.LengthFilter(1024) });
        et.setTag("describe_input");
        int p = (int) (20 * density);
        FrameLayout box = new FrameLayout(this);
        box.setPadding(p, p / 2, p, 0);
        box.addView(et);
        lastDescribe = new android.app.AlertDialog.Builder(this).setTitle("Description (alt text)").setView(box)
                .setPositiveButton("Save", new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) {
                        String t = et.getText().toString().trim();
                        r.description = t.isEmpty() ? null : t;
                        refreshAttachBar();
                    }
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private void refreshAttachBar() {
        if (attachBar == null) return;
        attachList.removeAllViews();
        if (pending.isEmpty() && preparingCount == 0) {
            attachBar.setVisibility(View.GONE);
            return;
        }
        attachBar.setVisibility(View.VISIBLE);
        int size = (int) (64 * density);
        long total = 0;
        for (final ImagePrep.Result r : pending) {
            total += r.length();
            FrameLayout cell = new FrameLayout(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.rightMargin = (int) (8 * density);
            cell.setLayoutParams(lp);
            cell.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg_darker));
            cell.setContentDescription(r.fileName);
            if (r.thumb != null) {
                ImageView iv = new ImageView(this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setImageBitmap(r.thumb);
                cell.addView(iv, new FrameLayout.LayoutParams(size, size));
            } else {
                TextView t = new TextView(this);
                int dot = r.fileName.lastIndexOf('.');
                String ext = dot > 0 && r.fileName.length() - dot <= 6 ? r.fileName.substring(dot + 1).toUpperCase(java.util.Locale.ROOT) : "FILE";
                t.setText(ext + "\n" + r.fileName);
                t.setCompoundDrawables(null, com.fivecord.util.Icons.get(this, R.drawable.mi_insert_drive_file,
                        com.fivecord.util.Palette.c(R.color.text_muted), 20), null, null);
                t.setTextColor(com.fivecord.util.Palette.c(R.color.text));
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                t.setGravity(Gravity.CENTER);
                t.setMaxLines(3);
                t.setEllipsize(android.text.TextUtils.TruncateAt.END);
                int pad = (int) (4 * density);
                t.setPadding(pad, pad, pad, pad);
                cell.addView(t, new FrameLayout.LayoutParams(size, size));
            }
            ImageView x = new ImageView(this);
            x.setImageResource(R.drawable.mi_close);
            int xp = (int) (4 * density);
            x.setPadding(xp, xp, xp, xp);
            x.setContentDescription("Remove " + r.fileName);
            android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
            bg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            bg.setColor(0xCC000000);
            x.setBackgroundDrawable(bg);
            int xs = (int) (24 * density);
            FrameLayout.LayoutParams xl = new FrameLayout.LayoutParams(xs, xs, Gravity.TOP | Gravity.RIGHT);
            cell.addView(x, xl);
            final boolean spoiler = r.fileName.startsWith("SPOILER_");
            if (spoiler) {
                TextView sp = new TextView(this);
                sp.setText("SPOILER");
                sp.setTextColor(Color.WHITE);
                sp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                sp.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                sp.setBackgroundColor(0xCC000000);
                sp.setGravity(Gravity.CENTER);
                cell.addView(sp, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (18 * density), Gravity.BOTTOM));
            }
            x.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    pending.remove(r);
                    r.discard();
                    refreshAttachBar();
                }
            });
            if (r.description != null) {
                TextView alt = new TextView(this);
                alt.setText("ALT");
                alt.setTextColor(Color.WHITE);
                alt.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10);
                alt.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                alt.setBackgroundColor(0xCC000000);
                int ap = (int) (3 * density);
                alt.setPadding(ap, 0, ap, 0);
                alt.setTag("pending_alt");
                cell.addView(alt, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.LEFT));
            }
            cell.setTag("pending_" + r.fileName);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    new BottomSheet(ChatActivity.this).title(r.fileName)
                            .add(R.drawable.mi_visibility_off, spoiler ? "Remove spoiler" : "Mark as spoiler")
                            .add(R.drawable.mi_edit, r.description != null ? "Edit description (alt text)" : "Add description (alt text)")
                            .add(R.drawable.mi_delete, "Remove attachment")
                            .show(new BottomSheet.OnPick() {
                                @Override public void onPick(String a) {
                                    if (a.startsWith("Remove attachment")) { pending.remove(r); r.discard(); }
                                    else if (a.contains("description")) { describe(r); return; }
                                    else r.fileName = spoiler ? r.fileName.substring("SPOILER_".length()) : "SPOILER_" + r.fileName;
                                    refreshAttachBar();
                                }
                            });
                }
            });
            attachList.addView(cell);
        }
        for (int i = 0; i < preparingCount; i++) {
            FrameLayout cell = new FrameLayout(this);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(size, size);
            lp.rightMargin = (int) (8 * density);
            cell.setLayoutParams(lp);
            cell.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg_darker));
            ProgressBar pb = new ProgressBar(this);
            int ps = (int) (28 * density);
            cell.addView(pb, new FrameLayout.LayoutParams(ps, ps, Gravity.CENTER));
            attachList.addView(cell);
        }
        String info = pending.size() == 1 ? pending.get(0).fileName + " · " + ImagePrep.humanSize(total)
                : pending.size() + " files · " + ImagePrep.humanSize(total);
        if (pending.size() == 1 && pending.get(0).width > 0) info += " · " + pending.get(0).width + "×" + pending.get(0).height + (pending.get(0).resized ? " (resized)" : "");
        if (pending.isEmpty()) info = "Preparing…";
        else if (preparingCount > 0) info += " · preparing " + preparingCount + "…";
        attachText.setText(info);
    }

    private void clearAttachment() {
        attachGen++;
        preparingCount = 0;
        for (ImagePrep.Result r : pending) r.discard();
        pending.clear();
        refreshAttachBar();
    }

    /** For tests: whether a prepared file is waiting to be sent. */
    public boolean hasPendingImage() { return !pending.isEmpty(); }

    /** For tests: how many files are attached and ready. */
    public int pendingCount() { return pending.size(); }

    private void showMenu(final Message m) {
        if (m.pending) return;
        final boolean mine = store.me != null && m.author != null && store.me.id.equals(m.author.id);
        Channel c = store.channel(channelId);
        boolean canSend = input.isEnabled();
        BottomSheet sheet = new BottomSheet(this);
        String preview = Markdown.plain(m.content);
        if (m.author != null) sheet.title(store.displayName(guildId, m.author, m.nick) + (preview.length() > 0 ? ": " + preview : ""));
        if (canSend && !m.isSystem()) sheet.add(R.drawable.mi_reply, "Reply");
        if (!m.isSystem() && canReact()) {
            sheet.add(R.drawable.mi_add_reaction, "Add reaction");
            sheet.add(R.drawable.mi_auto_awesome, "Add super reaction");
        }
        sheet.add(R.drawable.mi_content_copy, "Copy text");
        boolean moderate = c != null && !c.isPrivate() && (c.myPerms == -1 || Perms.has(c.myPerms, Perms.MANAGE_MESSAGES));
        boolean canPin = c == null || c.isPrivate() || moderate || Perms.has(c.myPerms, Perms.PIN_MESSAGES);
        if (canPin && !m.isSystem()) sheet.add(R.drawable.mi_push_pin, m.pinned ? "Unpin" : "Pin");
        if (m.threadId != null) sheet.add(R.drawable.mi_chat_bubble_outline, "Open thread");
        else if (c != null && c.isText() && !m.isSystem()
                && (c.myPerms == -1 || Perms.has(c.myPerms, ThreadsActivity.CREATE_PUBLIC_THREADS))) sheet.add(R.drawable.mi_chat_bubble_outline, "Create thread");
        if (!m.isSystem()) sheet.add(R.drawable.mi_forward, "Forward");
        sheet.add(R.drawable.mi_mark_chat_unread, "Mark unread");
        sheet.add(R.drawable.mi_link, "Copy message link");
        final boolean saved = new com.fivecord.Bookmarks(this).has(m.id);
        sheet.add(saved ? R.drawable.mi_bookmark : R.drawable.mi_bookmark_border, saved ? "Remove bookmark" : "Bookmark");
        final com.fivecord.Reminders.Item reminder = com.fivecord.Reminders.get(this, m.id);
        sheet.add(R.drawable.mi_schedule, reminder != null ? "Reminder: " + TimeFmt.reminder(reminder.due) : "Remind me");
        sheet.add(R.drawable.mi_translate, "Translate");
        if (m.editedTimestamp != null) sheet.add(R.drawable.mi_history, "Edit history");
        if (app.prefs.copyIds()) sheet.add(R.drawable.mi_content_copy, "Copy message ID");
        if (canSend && !m.isSystem()) sheet.add(R.drawable.mi_smart_button, "Apps");
        if (mine && !m.isSystem()) sheet.add(R.drawable.mi_edit, "Edit");
        if (mine || moderate) sheet.add(R.drawable.mi_delete, "Delete");
        sheet.show(new BottomSheet.OnPick() {
            @Override public void onPick(String a) {
                if (a.equals("Reply")) { setMode(m, null); input.requestFocus(); }
                else if (a.equals("Add reaction")) reactionHandler.addReaction(m);
                else if (a.equals("Add super reaction")) reactionHandler.addSuperReaction(m);
                else if (a.equals("Copy text")) {
                    ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("message", m.content));
                    Toast.makeText(ChatActivity.this, "Copied", Toast.LENGTH_SHORT).show();
                } else if (a.equals("Edit")) {
                    setMode(null, m);
                    input.setText(m.content);
                    input.setSelection(input.length());
                    input.requestFocus();
                } else if (a.equals("Delete")) confirmDelete(m);
                else if (a.equals("Pin") || a.equals("Unpin")) setPinned(m, a.equals("Pin"));
                else if (a.equals("Open thread")) openThread(m.threadId, m.threadName);
                else if (a.equals("Create thread")) createThread(m);
                else if (a.equals("Forward")) Actions.forward(ChatActivity.this, m, guildId);
                else if (a.equals("Mark unread")) {
                    Actions.markUnread(ChatActivity.this, m);
                    // don't ack again until something new arrives; show the NEW line here
                    for (int i = messages.size() - 1; i >= 0; i--) if (!messages.get(i).pending) { lastAckedId = messages.get(i).id; break; }
                    unreadAfter = store.channel(channelId) != null ? store.channel(channelId).lastReadId : null;
                    adapter.notifyDataSetChanged();
                }
                else if (a.equals("Copy message link")) Actions.copy(ChatActivity.this, "Message link", Actions.jumpLink(guildId, channelId, m.id));
                else if (a.equals("Copy message ID")) Actions.copy(ChatActivity.this, "Message ID", m.id);
                else if (a.equals("Bookmark") || a.equals("Remove bookmark")) {
                    m.guildId = m.guildId != null ? m.guildId : guildId;
                    boolean on = new com.fivecord.Bookmarks(ChatActivity.this).toggle(m);
                    Toast.makeText(ChatActivity.this, on ? "Bookmarked (find it under Bookmarks on the main screen)" : "Bookmark removed", Toast.LENGTH_SHORT).show();
                } else if (a.equals("Remind me") || a.startsWith("Reminder: ")) remindMenu(m, reminder != null);
                else if (a.equals("Translate")) Actions.translate(ChatActivity.this, m.content);
                else if (a.equals("Edit history")) showEditHistory(m);
                else if (a.equals("Apps")) SlashCommands.apps(ChatActivity.this, SlashCommands.MESSAGE_CMD, guildId, channelId, m.id);
            }
        });
    }

    /** "Remind me": Discord's reminder times, saved on Discord with an alarm on this phone. */
    private void remindMenu(final Message m, boolean has) {
        BottomSheet s = new BottomSheet(this).title(has ? "Change reminder" : "Remind me about this message");
        long now = System.currentTimeMillis();
        for (String c : com.fivecord.Reminders.CHOICES) s.add(R.drawable.mi_schedule, c + "  \u00B7  " + TimeFmt.reminder(com.fivecord.Reminders.dueFor(c, now)));
        if (has) s.add(R.drawable.mi_check, "Mark done");
        s.show(new BottomSheet.OnPick() {
            @Override public void onPick(String a) {
                if (a.equals("Mark done")) {
                    com.fivecord.Reminders.remove(ChatActivity.this, m.channelId, m.id, new Api.Callback() {
                        @Override public void onResult(String r) { Toast.makeText(ChatActivity.this, "Reminder done", Toast.LENGTH_SHORT).show(); }
                        @Override public void onError(ApiException e) { Toast.makeText(ChatActivity.this, e.userMessage(), Toast.LENGTH_SHORT).show(); }
                    });
                    return;
                }
                String choice = a.contains("  \u00B7  ") ? a.substring(0, a.indexOf("  \u00B7  ")) : a;
                final long due = com.fivecord.Reminders.dueFor(choice, System.currentTimeMillis());
                if (m.channelId == null) m.channelId = channelId;
                com.fivecord.Reminders.set(ChatActivity.this, m, guildId, placeTitle(), due, new Api.Callback() {
                    @Override public void onResult(String r) {
                        Toast.makeText(ChatActivity.this, "I'll remind you " + TimeFmt.reminder(due), Toast.LENGTH_SHORT).show();
                    }
                    @Override public void onError(ApiException e) {
                        Toast.makeText(ChatActivity.this, "Couldn't set the reminder: " + e.userMessage(), Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    /** Edits 5Cord saw while it was open (Discord doesn't keep old versions), and when it was last edited. */
    private void showEditHistory(Message m) {
        List<String[]> h = store.editHistory(m.id);
        StringBuilder sb = new StringBuilder();
        sb.append("Last edited ").append(TimeFmt.full(this, TimeFmt.parseIso(m.editedTimestamp))).append("\n\n");
        if (h.isEmpty()) sb.append("12Cord didn't see the earlier versions. Discord doesn't keep them, so 12Cord remembers edits made while the chat is open.");
        else {
            for (int i = 0; i < h.size(); i++) {
                String[] v = h.get(i);
                sb.append(i == 0 ? "Original" : "Edit " + i).append(v[1] != null ? " \u00B7 " + v[1] : "").append("\n");
                sb.append(v[0].isEmpty() ? "(empty)" : v[0]).append("\n\n");
            }
            sb.append("Now\n").append(m.content);
        }
        new AlertDialog.Builder(this).setTitle("Edit history").setMessage(sb.toString().trim()).setPositiveButton("OK", null).show();
    }

    private void setPinned(final Message m, final boolean pin) {
        String path = "/channels/" + channelId + "/pins/" + m.id;
        Api.Callback cb = new Api.Callback() {
            @Override public void onResult(String r) {
                m.pinned = pin;
                Toast.makeText(ChatActivity.this, pin ? "Pinned" : "Unpinned", Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(ApiException e) {
                Toast.makeText(ChatActivity.this, (pin ? "Couldn't pin: " : "Couldn't unpin: ") + e.userMessage(), Toast.LENGTH_LONG).show();
            }
        };
        if (pin) app.api.put(path, null, cb); else app.api.delete(path, cb);
    }

    private void confirmDelete(final Message m) {
        new AlertDialog.Builder(this)
                .setTitle("Delete message?")
                .setMessage(Markdown.plain(m.content))
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        app.api.delete("/channels/" + channelId + "/messages/" + m.id, new Api.Callback() {
                            @Override public void onResult(String r) { listener.onMessageDelete(channelId, m.id); }
                            @Override public void onError(ApiException e) {
                                Toast.makeText(ChatActivity.this, "Delete failed: " + e.userMessage(), Toast.LENGTH_LONG).show();
                            }
                        });
                    }
                }).show();
    }

    @Override public boolean onCreateOptionsMenu(Menu m) {
        getMenuInflater().inflate(R.menu.chat, m);
        Channel c = store.channel(channelId);
        if (c != null && (c.type == Channel.DM || c.type == Channel.GROUP_DM)) {
            com.fivecord.voice.Calls k = com.fivecord.voice.Calls.get();
            boolean here = k.active() && channelId.equals(k.channelId());
            boolean join = k.joinable(channelId);
            MenuItem call = m.add(0, MENU_CALL, 0, here ? "Open call" : join ? "Join call" : "Start voice call");
            call.setIcon(com.fivecord.util.Icons.get(this, R.drawable.mi_call,
                    here || join ? 0xFF3BA55D : com.fivecord.util.Palette.get().appBarText, 24));
            call.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        } else if (c != null && c.isVoice()) {
            com.fivecord.voice.Calls k = com.fivecord.voice.Calls.get();
            boolean here = k.active() && channelId.equals(k.channelId());
            MenuItem call = m.add(0, MENU_CALL, 0, here ? "Open call" : c.type == Channel.GUILD_STAGE ? "Join stage" : "Join voice");
            call.setIcon(com.fivecord.util.Icons.get(this, R.drawable.mi_phone_in_talk,
                    here ? 0xFF3BA55D : com.fivecord.util.Palette.get().appBarText, 24));
            call.setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        }
        if (c != null && c.isText()) m.add(0, MENU_THREADS, 0, "Threads");
        if (c != null && c.isThread()) m.add(0, MENU_JOIN, 0, c.joined ? "Leave thread" : "Join thread");
        if (c != null && !c.isPrivate() && !c.isThread()) m.add(0, MENU_INVITE, 0, "Invite people");
        if (c != null && c.type == Channel.GROUP_DM) {
            m.add(0, MENU_ADD, 0, "Add friends");
            m.add(0, MENU_RENAME, 0, "Change group name");
            m.add(0, MENU_LEAVE, 0, "Leave group");
        }
        if (c != null) m.add(0, MENU_MUTE, 0, c.muted ? "Unmute" : "Mute");
        m.add(0, MENU_UNREAD, 0, "Jump to first unread");
        if (canPoll()) m.add(0, MENU_POLL, 0, "Create poll");
        return true;
    }

    @Override public boolean onPrepareOptionsMenu(Menu m) {
        Channel c = store.channel(channelId);
        MenuItem j = m.findItem(MENU_JOIN);
        if (j != null && c != null) j.setTitle(c.joined ? "Leave thread" : "Join thread");
        return super.onPrepareOptionsMenu(m);
    }

    private static final int MENU_THREADS = 101, MENU_JOIN = 102, MENU_INVITE = 103, MENU_ADD = 104, MENU_RENAME = 105,
            MENU_LEAVE = 106, MENU_MUTE = 107, MENU_UNREAD = 108, MENU_SHOT = 109, MENU_POLL = 110, MENU_CALL = 111;

    private void setJoined(final boolean join) {
        String path = "/channels/" + channelId + "/thread-members/@me";
        Api.Callback cb = new Api.Callback() {
            @Override public void onResult(String r) {
                store.threadMembership(channelId, join);
                Toast.makeText(ChatActivity.this, join ? "Joined thread" : "Left thread", Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(ApiException e) {
                Toast.makeText(ChatActivity.this, "Couldn't " + (join ? "join" : "leave") + ": " + e.userMessage(), Toast.LENGTH_LONG).show();
            }
        };
        if (join) app.api.put(path, null, cb); else app.api.delete(path, cb);
    }

    /** Open the thread started from a message (it may not be in the store yet). */
    void openThread(String threadId, String name) {
        Channel t = store.channel(threadId);
        if (t == null) {
            t = new Channel();
            t.id = threadId;
            t.name = name;
            t.type = Channel.PUBLIC_THREAD;
            t.guildId = guildId;
            t.parentId = channelId;
            store.cacheThread(t);
        }
        ChatActivity.open(this, t);
    }

    private void createThread(final Message m) {
        final EditText name = new EditText(this);
        String suggestion = Markdown.plain(m.content).replace('\n', ' ').trim();
        if (suggestion.length() == 0) suggestion = "Thread";
        if (suggestion.length() > 40) suggestion = suggestion.substring(0, 40).trim() + "…";
        name.setText(suggestion);
        name.setSingleLine(true);
        name.setSelectAllOnFocus(true);
        name.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
        LinearLayout box = new LinearLayout(this);
        int pad = (int) (16 * density);
        box.setPadding(pad, pad / 2, pad, 0);
        box.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        new AlertDialog.Builder(this).setTitle("Create thread").setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Create", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String n = name.getText().toString().trim();
                        if (n.length() == 0) return;
                        try {
                            JSONObject body = new JSONObject().put("name", n.length() > 100 ? n.substring(0, 100) : n)
                                    .put("auto_archive_duration", 1440);
                            app.api.post("/channels/" + channelId + "/messages/" + m.id + "/threads", body, new Api.Callback() {
                                @Override public void onResult(String r) {
                                    try {
                                        Channel t = Channel.parse(new JSONObject(r), guildId);
                                        t.joined = true;
                                        store.threadUpsert(t);
                                        m.threadId = t.id;
                                        m.threadName = t.name;
                                        adapter.notifyDataSetChanged();
                                        ChatActivity.open(ChatActivity.this, t);
                                    } catch (Exception ignored) {}
                                }
                                @Override public void onError(ApiException e) {
                                    Toast.makeText(ChatActivity.this, "Couldn't create thread: " + e.userMessage(), Toast.LENGTH_LONG).show();
                                }
                            });
                        } catch (Exception ignored) {}
                    }
                }).show();
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home) { finish(); return true; }
        if (id == R.id.action_refresh) { loadInitial(); return true; }
        if (id == R.id.action_members) { MembersActivity.open(this, channelId, guildId); return true; }
        if (id == MENU_THREADS) { Channel c = store.channel(channelId); if (c != null) ThreadsActivity.open(this, c); return true; }
        if (id == MENU_JOIN) { Channel c = store.channel(channelId); if (c != null) setJoined(!c.joined); return true; }
        Channel mc = store.channel(channelId);
        if (id == MENU_INVITE && mc != null) { Actions.createInvite(this, mc); return true; }
        if (id == MENU_ADD && mc != null) { Actions.pickFriends(this, mc); return true; }
        if (id == MENU_RENAME && mc != null) { Actions.renameGroup(this, mc); return true; }
        if (id == MENU_LEAVE && mc != null) { Actions.closeOrLeave(this, mc); return true; }
        if (id == MENU_MUTE && mc != null) {
            Actions.mute(this, mc.guildId, mc.id, mc.muted, mc.isPrivate() ? mc.title() : "#" + mc.name);
            invalidateOptionsMenu();
            return true;
        }
        if (id == MENU_UNREAD) { jumpToUnread(); return true; }
        if (id == MENU_POLL) { Polls.create(this, channelId); return true; }
        if (id == MENU_CALL) { startCall(); return true; }
        if (id == R.id.action_pins) { SearchActivity.openPins(this, channelId, guildId, REQ_FIND); return true; }
        if (id == R.id.action_search) { SearchActivity.openSearch(this, channelId, guildId, REQ_FIND); return true; }
        if (id == R.id.action_bottom) {
            if (!atLatest) loadInitial();
            else list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    /**
     * AutoMod refused a message: say so in the chat (only I see it, as on Discord). The text
     * stays in the box so it can be changed and sent again.
     */
    private void autoModNotice(String text) {
        Message n = new Message();
        n.id = Snowflake.now();
        n.channelId = channelId;
        n.guildId = guildId;
        n.flags = Message.FLAG_EPHEMERAL;
        User bot = new User();
        bot.id = "1008776202191634432";
        bot.username = "AutoMod";
        bot.bot = true;
        n.author = bot;
        n.content = "Your message was blocked by this server's AutoMod. It contains something the server doesn't allow, "
                + "so it wasn't sent. Your text is still in the box if you want to change it.";
        messages.add(n);
        adapter.notifyDataSetChanged();
        list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1);
    }

    private static final int REQ_CALL_MIC = 77;

    /** "Join" on a call card. */
    private final Runnable joinCall = new Runnable() { @Override public void run() { startCall(); } };

    /** Call button: open the running call, or join/start one (asking for the mic on Android 6+). */
    private void startCall() {
        com.fivecord.voice.Calls k = com.fivecord.voice.Calls.get();
        if (k.active() && channelId.equals(k.channelId())) { CallActivity.open(this); return; }
        if (android.os.Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, REQ_CALL_MIC);
            return;
        }
        Channel vc = store.channel(channelId);
        if (vc != null && vc.isVoice()) { if (k.joinChannel(vc)) CallActivity.open(this); return; }
        if (k.start(channelId)) CallActivity.open(this);
    }

    // ---- rendering -----------------------------------------------------------------

    private CharSequence render(Message m) {
        if (m.rendered != null) return m.rendered;
        CharSequence out;
        if (m.isSystem()) {
            String who = store.displayName(guildId, m.author, m.nick);
            String t;
            switch (m.type) {
                case 1: t = who + " added someone to the group."; break;
                case 2: t = who + " removed someone from the group."; break;
                case 3: t = ""; break;                  // drawn as a call card (CallCard)
                case 4: t = who + " changed the channel name: " + m.content; break;
                case 5: t = who + " changed the channel icon."; break;
                case 6: t = who + " pinned a message."; break;
                case 7: t = who + " joined the server."; break;
                case 8: case 9: case 10: case 11: t = who + " boosted the server!"; break;
                case 18: t = who + " started a thread: " + m.content; break;
                case 24: t = ""; break;                 // AutoMod alert: drawn as a card (MessageExtras.autoMod)
                case 12: t = who + " added a channel to follow: " + m.content; break;
                default: t = m.content != null && m.content.length() > 0 ? m.content : "(" + who + ": unsupported message type " + m.type + ")";
            }
            SpannableStringBuilder sb = new SpannableStringBuilder(t);
            sb.setSpan(new StyleSpan(Typeface.ITALIC), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(com.fivecord.util.Palette.get().textMuted), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out = sb;
        } else {
            CharSequence r = md.render(m);
            if (m.editedTimestamp != null) {
                SpannableStringBuilder sb = new SpannableStringBuilder(r);
                int st = sb.length();
                sb.append(" (edited)");
                final Message em = m;
                sb.setSpan(new android.text.style.ClickableSpan() {
                    @Override public void onClick(View w) { showEditHistory(em); }
                    @Override public void updateDrawState(android.text.TextPaint tp) { tp.setUnderlineText(false); }
                }, st + 1, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new ForegroundColorSpan(com.fivecord.util.Palette.get().textMuted), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                sb.setSpan(new RelativeSizeSpan(0.75f), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                r = sb;
            }
            out = r;
        }
        m.rendered = out;
        return out;
    }

    private final View.OnClickListener profileClick = new View.OnClickListener() {
        @Override public void onClick(View v) {
            Object t = v.getTag(R.id.tag_message);
            if (t instanceof Message && ((Message) t).author != null) ProfileSheet.show(ChatActivity.this, ((Message) t).author, guildId);
        }
    };

    private final View.OnLongClickListener rowLongClick = new View.OnLongClickListener() {
        @Override public boolean onLongClick(View v) {
            Object t = v.getTag();
            if (t instanceof Message) showMenu((Message) t);
            return true;
        }
    };

    /** Compact chat (Settings): no profile pictures and less space around names. */
    private boolean compact;

    private final class MessageAdapter extends BaseAdapter {
        @Override public int getCount() { return messages.size(); }
        @Override public Message getItem(int p) { return messages.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) {
                v = LayoutInflater.from(ChatActivity.this).inflate(R.layout.item_message, parent, false);
                v.setOnLongClickListener(rowLongClick);
                v.findViewById(R.id.avatar).setOnClickListener(profileClick);
                v.findViewById(R.id.author).setOnClickListener(profileClick);
                ((TextView) v.findViewById(R.id.content)).setOnTouchListener(LinkTouch.INSTANCE);
            }
            Message m = messages.get(pos);
            Message prev = shotMode ? shotPrev : pos > 0 ? messages.get(pos - 1) : null;
            v.setTag(m);
            v.findViewById(R.id.avatar).setTag(R.id.tag_message, m);
            v.findViewById(R.id.author).setTag(R.id.tag_message, m);
            TextView reply = (TextView) v.findViewById(R.id.reply);
            View headerRow = v.findViewById(R.id.header);
            TextView author = (TextView) v.findViewById(R.id.author);
            TextView time = (TextView) v.findViewById(R.id.time);
            TextView content = (TextView) v.findViewById(R.id.content);
            LinearLayout atts = (LinearLayout) v.findViewById(R.id.attachments);
            ImageView avatar = (ImageView) v.findViewById(R.id.avatar);

            boolean firstNew = unreadAfter != null && !m.pending && Snowflake.compare(m.id, unreadAfter) > 0
                    && (prev == null ? reachedTop : Snowflake.compare(prev.id, unreadAfter) <= 0)
                    && !(m.author != null && store.me != null && m.author.id.equals(store.me.id));
            v.findViewById(R.id.new_divider).setVisibility(firstNew ? View.VISIBLE : View.GONE);
            boolean grouped = !firstNew && prev != null && m.referenced == null && m.type != 19 && !m.isSystem() && !prev.isSystem()
                    && prev.author != null && m.author != null && prev.author.id.equals(m.author.id)
                    && Snowflake.time(m.id) - Snowflake.time(prev.id) < GROUP_MS;

            if (m.referenced != null || m.type == 19) {
                reply.setVisibility(View.VISIBLE);
                if (m.referenced != null) {
                    String rn = store.displayName(guildId, m.referenced.author, m.referenced.nick);
                    String rc = Markdown.plain(m.referenced.content);
                    if (rc.length() == 0 && !m.referenced.attachments.isEmpty()) rc = "[attachment]";
                    reply.setText("@" + rn + ": " + rc);
                    replyIcon(reply, R.drawable.mi_reply);
                    final String refId = m.referenced.id;
                    reply.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View x) { if (refId != null) jumpTo(refId); }
                    });
                } else {
                    reply.setText("Original message was deleted");
                    replyIcon(reply, R.drawable.mi_reply);
                    reply.setOnClickListener(null);
                    reply.setClickable(false);
                }
            } else if (m.interactionName != null && m.interactionUser != null) {
                // a bot's answer to a slash command: "↪ Name used /command"
                reply.setVisibility(View.VISIBLE);
                reply.setText(m.interactionUser + " used /" + m.interactionName);
                replyIcon(reply, R.drawable.mi_terminal);
                reply.setOnClickListener(null);
                reply.setClickable(false);
            } else reply.setVisibility(View.GONE);

            if (!showAvatars) {
                avatar.setVisibility(View.GONE);
            } else {
                boolean noAvatar = grouped || (m.isSystem() && m.type != 3) || m.author == null;
                LinearLayout.LayoutParams alp = (LinearLayout.LayoutParams) avatar.getLayoutParams();
                // grouped rows: keep the indent (width) but not the height, so they stay compact
                int h = noAvatar ? 0 : avatarPx, top = noAvatar ? 0 : (int) (8 * density);
                if (alp.height != h || alp.topMargin != top) { alp.height = h; alp.topMargin = top; avatar.setLayoutParams(alp); }
                if (noAvatar) {
                    avatar.setVisibility(View.INVISIBLE);
                    avatar.setTag(R.id.tag_image_url, null);
                    avatar.setImageDrawable(null);
                } else {
                    avatar.setVisibility(View.VISIBLE);
                    String au = m.memberAvatar != null && guildId != null
                            ? User.cdn + "/guilds/" + guildId + "/users/" + m.author.id + "/avatars/" + m.memberAvatar + ".png?size=128"
                            : m.author.avatarOrDefault(128);
                    app.images.load(avatar, au, avatarPx, avatarPx, true);
                }
            }
            if (grouped) headerRow.setVisibility(View.GONE);
            else {
                headerRow.setVisibility(View.VISIBLE);
                LinearLayout.LayoutParams hlp = (LinearLayout.LayoutParams) headerRow.getLayoutParams();
                int ht = (int) ((compact ? 3 : 8) * density);
                if (hlp.topMargin != ht) { hlp.topMargin = ht; headerRow.setLayoutParams(hlp); }
                author.setText(store.displayName(guildId, m.author, m.nick) + (m.author != null && m.author.bot ? " [BOT]" : ""));
                int color = m.author == null ? 0 : store.roleColor(guildId, m.author.id, m.memberRoles);
                author.setTextColor(color != 0 ? color : com.fivecord.util.Palette.c(R.color.text_bright));
                time.setText(m.pending ? "Sending…" : TimeFmt.message(ChatActivity.this, Snowflake.time(m.id)));
                author.requestLayout(); // recycled rows: re-measure (old TextView ellipsize bug)
            }
            CharSequence text = render(m);
            content.setText(text);
            content.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
            EmojiSpan.bind(content, app.images);
            v.setAlpha(m.pending ? 0.55f : 1f);
            if (m.id.equals(highlightId)) {
                v.setBackgroundColor(com.fivecord.util.Palette.alpha(com.fivecord.util.Palette.get().accent, 0x33));
            } else if (!m.isSystem() && store.mentionsMe(m) && (store.me == null || m.author == null || !store.me.id.equals(m.author.id))) {
                v.setBackgroundColor(com.fivecord.util.Palette.c(R.color.mention_row));
            } else {
                v.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
            }
            v.setPadding((int) ((compact ? 10 : 14) * density), (int) ((compact ? 1 : 2) * density), (int) ((compact ? 10 : 14) * density),
                    (int) ((grouped || compact ? 1 : 4) * density) + (compact && !grouped ? (int) density : 0));

            if (hiddenBlocked(m)) {
                // messages from people I blocked fold into "N blocked messages · Show", as on Discord
                headerRow.setVisibility(View.GONE);
                content.setVisibility(View.GONE);
                atts.setVisibility(View.GONE);
                v.findViewById(R.id.reactions).setVisibility(View.GONE);
                if (showAvatars) {
                    avatar.setVisibility(View.GONE);
                }
                if (!shotMode && pos > 0 && hiddenBlocked(prev)) {
                    reply.setVisibility(View.GONE);
                    v.setPadding(0, 0, 0, 0);
                    return v;
                }
                final List<String> run = new ArrayList<>();
                for (int j = pos; j < messages.size() && hiddenBlocked(messages.get(j)); j++) run.add(messages.get(j).id);
                reply.setVisibility(View.VISIBLE);
                reply.setText(run.size() + (run.size() == 1 ? " blocked message" : " blocked messages") + " · Show");
                replyIcon(reply, R.drawable.mi_block);
                reply.setTag("blocked_" + m.id);
                reply.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View x) { shownBlocked.addAll(run); adapter.notifyDataSetChanged(); }
                });
                return v;
            }
            reply.setTag(null);
            if (showAvatars && avatar.getVisibility() == View.GONE) avatar.setVisibility(View.INVISIBLE);
            extras.bind(m, atts, (FlowLayout) v.findViewById(R.id.reactions));
            if (m.type == 3) {
                atts.addView(CallCard.make(ChatActivity.this, m, store, joinCall), 0);
                atts.setVisibility(View.VISIBLE);
            }
            return v;
        }
    }

    /** The small icon in front of a reply / command / blocked line (a picture, not a text arrow). */
    private void replyIcon(TextView t, int res) {
        com.fivecord.util.Icons.left(t, res, com.fivecord.util.Palette.get().textMuted, 15);
        t.setCompoundDrawablePadding((int) (5 * density));
    }

    // ---- top bar picture (DMs and group DMs) ----------------------------------------------

    /** The DM's other person (for the status dot), or null. */
    private String headerUser;
    private android.graphics.drawable.Drawable headerPic;

    /** Receives the loaded (round) picture and puts it in the top bar. */
    private final class HeaderSink extends ImageView {
        HeaderSink() { super(ChatActivity.this); }
        @Override public void setImageDrawable(android.graphics.drawable.Drawable d) {
            super.setImageDrawable(d);
            if (d != null) { headerPic = d; updateHeaderIcon(); }
        }
    }

    private HeaderSink headerSink;

    /** DMs show the person's picture with their status dot; group DMs show the group picture, like Discord. */
    private void setupHeaderIcon() {
        Channel c = store.channel(channelId);
        if (c == null || !c.isPrivate()) return;
        int px = (int) (32 * density);
        headerSink = new HeaderSink();
        headerSink.setTag("header_pic");
        if (c.type == Channel.DM && !c.recipients.isEmpty()) {
            final User u = c.recipients.get(0);
            headerUser = u.id;
            // tap the picture or the name in the top bar: their profile
            int tbId = getResources().getIdentifier("action_bar", "id", "android");
            View tb = tbId != 0 ? getWindow().getDecorView().findViewById(tbId) : null;
            if (tb != null) {
                tb.setTag(R.id.tag_message, "header_profile");
                tb.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { ProfileSheet.show(ChatActivity.this, u, null); }
                });
            }
            app.images.load(headerSink, u.avatarOrDefault(64), px, px, true);
        } else if (c.icon != null) {
            app.images.load(headerSink, User.cdn + "/channel-icons/" + c.id + "/" + c.icon + ".png?size=64", px, px, true);
        } else if (!c.recipients.isEmpty()) {
            List<String> urls = new ArrayList<>();
            for (User u : c.recipients) urls.add(u.avatarOrDefault(64));
            app.images.loadCollage(headerSink, urls, px);
        } else return;
        if (headerPic == null) {
            headerPic = com.fivecord.util.Dot.drawable(this, com.fivecord.util.Palette.get().bgDarker, 32);
            updateHeaderIcon();
        }
    }

    /** Test hook: what's shown as the top bar picture. */
    public android.graphics.drawable.Drawable headerIcon;

    private void updateHeaderIcon() {
        if (headerPic == null || getActionBar() == null) return;
        int px = (int) (32 * density);
        android.graphics.drawable.Drawable pic = headerPic.mutate();
        java.util.List<android.graphics.drawable.Drawable> layers = new ArrayList<>();
        layers.add(pic);
        if (headerUser != null) {
            String st = store.presence(headerUser);
            if (st != null && !"offline".equals(st) && !"invisible".equals(st)) {
                int ring = com.fivecord.util.Palette.get().appBar;
                android.graphics.drawable.GradientDrawable dot = com.fivecord.util.Dot.drawable(this, MembersActivity.statusColor(st), 12);
                dot.setStroke((int) (2 * density), ring);
                layers.add(dot);
            }
        }
        android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(layers.toArray(new android.graphics.drawable.Drawable[0]));
        ld.setLayerInset(0, 0, 0, 0, 0);
        if (layers.size() > 1) {
            int d = (int) (12 * density);
            ld.setLayerInset(1, px - d, px - d, 0, 0);
        }
        // A little room between the picture and the name next to it.
        final int gap = (int) (8 * density);
        android.graphics.drawable.Drawable sized = new android.graphics.drawable.InsetDrawable(ld, 0, 0, gap, 0) {
            @Override public int getIntrinsicWidth() { return (int) (32 * density) + gap; }
            @Override public int getIntrinsicHeight() { return (int) (32 * density); }
        };
        headerIcon = sized;
        com.fivecord.util.ThemeChrome.keepColors.put(sized, Boolean.TRUE);
        getActionBar().setDisplayShowHomeEnabled(true);
        getActionBar().setDisplayUseLogoEnabled(false);
        getActionBar().setIcon(sized);
    }

    /** Blocked people's messages I've chosen to see (this app run). */
    private static final java.util.Set<String> shownBlocked = new java.util.HashSet<>();

    private boolean hiddenBlocked(Message m) {
        if (m == null || m.author == null || m.pending || shownBlocked.contains(m.id)) return false;
        Store.Relationship r = store.relationship(m.author.id);
        return r != null && r.type == Store.Relationship.BLOCKED;
    }
}
