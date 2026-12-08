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
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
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
    private static final String EXTRA_CHANNEL = "channel_id", EXTRA_GUILD = "guild_id", EXTRA_TITLE = "title";
    private static final int PAGE = 50;
    private static final int MAX_KEEP = 400;
    private static final long GROUP_MS = 7 * 60 * 1000;
    private static final long ACK_MIN_INTERVAL = 3000;
    private static final int REQ_PICK_IMAGE = 41;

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
    private ImageView attachThumb;
    private TextView attachText;
    /** Image picked and prepared, waiting for Send. */
    private ImagePrep.Result pendingImage;
    private int preparing; // generation counter: a newer pick or remove cancels an older one
    private boolean canAttach, showAvatars;
    private int avatarPx;
    private Markdown md;
    private MessageExtras extras;
    private ImageButton emojiBtn;
    private final Handler handler = new Handler();
    private boolean loadingOlder, reachedTop, loaded, resumed, wasDisconnected;
    private Message replyTo, editing;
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

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.get(this);
        if (!app.loggedIn()) { startActivity(new Intent(this, LoginActivity.class)); finish(); return; }
        store = app.store;
        md = new Markdown(this, store);
        channelId = getIntent().getStringExtra(EXTRA_CHANNEL);
        guildId = getIntent().getStringExtra(EXTRA_GUILD);
        density = getResources().getDisplayMetrics().density;
        int screenW = getResources().getDisplayMetrics().widthPixels;
        showAvatars = app.prefs.dmAvatars();
        avatarPx = (int) (40 * density);
        thumbMaxW = Math.min(screenW - (int) ((showAvatars ? 90 : 40) * density), (int) (300 * density));
        thumbMaxH = (int) (240 * density);

        extras = new MessageExtras(this, md, reactionHandler);
        extras.maxW = thumbMaxW;
        extras.maxH = thumbMaxH;
        extras.guildId = guildId;
        new Thread(new Runnable() { @Override public void run() { EmojiData.get(ChatActivity.this); } }, "emoji-preload").start();
        setContentView(R.layout.activity_chat);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        getActionBar().setTitle(getIntent().getStringExtra(EXTRA_TITLE));
        Guild g = store.guild(guildId);
        if (g != null) getActionBar().setSubtitle(g.name);

        list = (ListView) findViewById(R.id.messages);
        status = (TextView) findViewById(R.id.status);
        empty = (TextView) findViewById(R.id.empty);
        progress = findViewById(R.id.progress);
        modeBar = findViewById(R.id.mode_bar);
        modeText = (TextView) findViewById(R.id.mode_text);
        input = (EditText) findViewById(R.id.input);
        send = (ImageButton) findViewById(R.id.send);
        attach = (ImageButton) findViewById(R.id.attach);
        attachBar = findViewById(R.id.attach_bar);
        attachThumb = (ImageView) findViewById(R.id.attach_thumb);
        attachText = (TextView) findViewById(R.id.attach_text);

        header = new TextView(this);
        header.setGravity(Gravity.CENTER);
        header.setPadding(0, (int) (14 * density), 0, (int) (14 * density));
        header.setTextColor(getResources().getColor(R.color.text_muted));
        header.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        list.addHeaderView(header, null, false);
        list.setAdapter(adapter);
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int s) {}
            @Override public void onScroll(AbsListView v, int first, int visible, int total) {
                if (loaded && first <= 1 && !loadingOlder && !reachedTop && !messages.isEmpty()) loadOlder();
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
            @Override public void onClick(View v) { pickImage(); }
        });
        findViewById(R.id.attach_remove).setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { clearAttachment(); }
        });
        updatePermissions();
        loadInitial();
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        store.addListener(listener);
        store.openChannelId = channelId;
        app.notifier.cancel(channelId);
        updateStatus();
        scheduleAck();
    }

    @Override protected void onPause() {
        super.onPause();
        resumed = false;
        store.removeListener(listener);
        if (channelId.equals(store.openChannelId)) store.openChannelId = null;
        handler.removeCallbacks(ackRunnable);
    }

    @Override public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            app.images.trim();
            for (Message m : messages) m.rendered = null;
        }
    }

    // ---- loading -------------------------------------------------------------

    private void loadInitial() {
        loaded = false;
        progress.setVisibility(View.VISIBLE);
        empty.setVisibility(View.GONE);
        header.setText("");
        app.api.get("/channels/" + channelId + "/messages?limit=" + PAGE, new Api.Callback() {
            @Override public void onResult(String body) {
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
                progress.setVisibility(View.GONE);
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

    private final Store.Listener listener = new Store.Listener() {
        @Override public void onStateChanged() {
            updateStatus();
            if (store.state == Store.ConnState.CONNECTED) {
                if (wasDisconnected) { wasDisconnected = false; fillGap(); }
            } else if (store.state == Store.ConnState.DISCONNECTED) wasDisconnected = true;
        }
        @Override public void onMessageCreate(Message m) {
            if (!channelId.equals(m.channelId) || !loaded) return;
            if (indexOf(m.id) >= 0) return;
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
        @Override public void onMessageUpdate(Message m, boolean hasContent) {
            if (!channelId.equals(m.channelId)) return;
            int i = indexOf(m.id);
            if (i < 0) return;
            Message old = messages.get(i);
            List<Attachment> merged = new ArrayList<>();
            if (hasContent) {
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
        @Override public void onReaction(String cid, String mid, Emoji e, String userId, int kind) {
            if (!channelId.equals(cid)) return;
            int i = indexOf(mid);
            if (i < 0) return;
            Message m = messages.get(i);
            boolean mine = store.me != null && store.me.id.equals(userId);
            if (kind == Store.REACTION_REMOVE_ALL) m.reactions.clear();
            else if (kind == Store.REACTION_REMOVE_EMOJI) m.reactions.remove(m.reaction(e));
            else {
                Reaction r = m.reaction(e);
                if (kind == Store.REACTION_ADD) {
                    if (mine && r != null && r.me) return; // our own optimistic update already counted it
                    if (r == null) { r = new Reaction(); r.emoji = e; m.reactions.add(r); }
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
            }
        }
        @Override public void onChannelsChanged(String gid) {
            if (gid != null && gid.equals(guildId)) updatePermissions();
        }
    };

    private void updateStatus() {
        String s = MainActivity.statusText(app);
        status.setText(s);
        status.setVisibility(s == null ? View.GONE : View.VISIBLE);
        if (s != null) wasDisconnected = true;
    }

    private void updatePermissions() {
        Channel c = store.channel(channelId);
        boolean canSend = c == null || c.isPrivate() || c.myPerms == -1 || Perms.has(c.myPerms, Perms.SEND_MESSAGES);
        canAttach = canSend && (c == null || c.isPrivate() || c.myPerms == -1 || Perms.has(c.myPerms, Perms.ATTACH_FILES));
        input.setEnabled(canSend);
        send.setEnabled(canSend);
        send.setAlpha(canSend ? 1f : 0.4f);
        if (!canAttach) clearAttachment();
        updateAttachButton();
        input.setHint(canSend ? getString(R.string.message_hint) + " " + getIntent().getStringExtra(EXTRA_TITLE) : getString(R.string.no_send_perm));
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
    }

    private void send() {
        final String text = convertEmoji(input.getText().toString().trim());
        if (preparing > 0 && pendingImage == null && attachBar.getVisibility() == View.VISIBLE) {
            Toast.makeText(this, "Still preparing the image…", Toast.LENGTH_SHORT).show();
            return;
        }
        if (text.length() == 0 && (pendingImage == null || editing != null)) return;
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
            final ImagePrep.Result img = pendingImage;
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
            if (img != null) {
                Attachment ph = new Attachment();
                ph.filename = "Uploading " + img.fileName + "…";
                ph.contentType = "application/x-5cord-uploading";
                ph.size = img.data.length;
                local.attachments.add(ph);
                JSONArray atts = new JSONArray();
                JSONObject a0 = new JSONObject();
                a0.put("id", 0);
                a0.put("filename", img.fileName);
                atts.put(a0);
                body.put("attachments", atts);
            }
            if (replyTo != null) {
                JSONObject ref = new JSONObject();
                ref.put("message_id", replyTo.id);
                ref.put("channel_id", channelId);
                if (guildId != null) ref.put("guild_id", guildId);
                ref.put("fail_if_not_exists", false);
                body.put("message_reference", ref);
            }
            messages.add(local);
            adapter.notifyDataSetChanged();
            list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1);
            empty.setVisibility(View.GONE);
            input.setText("");
            setMode(null, null);
            if (img != null) hideAttachment(); // keep img itself until the upload succeeds
            Api.Callback cb = new Api.Callback() {
                @Override public void onResult(String r) {
                    try {
                        Message m = Message.parse(new JSONObject(r));
                        int i = messages.indexOf(local);
                        if (i >= 0) {
                            if (indexOf(m.id) >= 0) messages.remove(i); else messages.set(i, m);
                            adapter.notifyDataSetChanged();
                        }
                    } catch (Exception ignored) {}
                }
                @Override public void onError(ApiException e) {
                    messages.remove(local);
                    adapter.notifyDataSetChanged();
                    if (input.length() == 0) input.setText(text);
                    if (img != null && pendingImage == null && attachBar.getVisibility() == View.GONE && editing == null) {
                        showAttachment(img); // give the picture back so Send can retry
                        if (replyFor != null && replyTo == null) setMode(replyFor, null);
                    }
                    Toast.makeText(ChatActivity.this, "Not sent: " + e.userMessage(), Toast.LENGTH_LONG).show();
                }
            };
            if (img != null) app.api.upload("/channels/" + channelId + "/messages", body, img.fileName, img.mime, img.data, cb);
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
        new EmojiPicker(this, guildId, input.isEnabled() && editing == null, new EmojiPicker.Listener() {
            @Override public void onEmoji(Emoji e) {
                String ins;
                if (e.isCustom()) { pickedEmoji.put(e.name, e); ins = ":" + e.name + ":"; }
                else ins = e.name;
                int st = Math.max(0, input.getSelectionStart()), en = Math.max(0, input.getSelectionEnd());
                input.getText().replace(Math.min(st, en), Math.max(st, en), ins);
                input.requestFocus();
            }
            @Override public void onSticker(Sticker sk) { sendSticker(sk); }
        }).show();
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
            if (replyTo != null) {
                JSONObject ref = new JSONObject();
                ref.put("message_id", replyTo.id);
                ref.put("channel_id", channelId);
                if (guildId != null) ref.put("guild_id", guildId);
                ref.put("fail_if_not_exists", false);
                body.put("message_reference", ref);
            }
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
            String path = "/channels/" + channelId + "/messages/" + m.id + "/reactions/" + r.emoji.reactionKey() + "/@me";
            Api.Callback cb = new Api.Callback() {
                @Override public void onResult(String body) {}
                @Override public void onError(ApiException e) {
                    applyMine(m, r, !adding);
                    Toast.makeText(ChatActivity.this, "Reaction failed: " + e.userMessage(), Toast.LENGTH_SHORT).show();
                }
            };
            if (adding) app.api.put(path, null, cb); else app.api.delete(path, cb);
        }

        @Override public void addReaction(final Message m) {
            if (!canReact()) { Toast.makeText(ChatActivity.this, "You can't add reactions here", Toast.LENGTH_SHORT).show(); return; }
            new EmojiPicker(ChatActivity.this, guildId, false, new EmojiPicker.Listener() {
                @Override public void onEmoji(Emoji e) {
                    Reaction r = m.reaction(e);
                    if (r != null && r.me) return;
                    if (r == null) { r = new Reaction(); r.emoji = e; }
                    toggle(m, r);
                }
                @Override public void onSticker(Sticker s) {}
            }).show();
        }

        @Override public void showWho(Message m, final Reaction r) {
            app.api.get("/channels/" + channelId + "/messages/" + m.id + "/reactions/" + r.emoji.reactionKey() + "?limit=50", new Api.Callback() {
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
                            .setTitle((r.emoji.isCustom() ? ":" + r.emoji.name + ":" : r.emoji.name) + "  " + r.count)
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

    private void pickImage() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(Intent.createChooser(i, "Attach image"), REQ_PICK_IMAGE);
        } catch (Exception e) {
            Toast.makeText(this, "No gallery or file app found", Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK_IMAGE && res == RESULT_OK && data != null && data.getData() != null) attachImage(data.getData());
    }

    /** Prepare (resize/rotate) the picked image off the main thread, then show it above the input. */
    public void attachImage(final Uri uri) {
        if (!canAttach || editing != null) {
            Toast.makeText(this, "You can't attach files here", Toast.LENGTH_SHORT).show();
            return;
        }
        final int gen = ++preparing;
        pendingImage = null;
        attachBar.setVisibility(View.VISIBLE);
        attachThumb.setImageDrawable(null);
        attachText.setText("Preparing image…");
        final Context ctx = getApplicationContext();
        new Thread(new Runnable() { @Override public void run() {
            ImagePrep.Result r = null;
            String err = null;
            try {
                r = ImagePrep.prepare(ctx, uri);
            } catch (OutOfMemoryError e) {
                err = "Not enough memory to prepare this image";
            } catch (SecurityException e) {
                err = "No permission to read this file";
            } catch (Exception e) {
                err = e.getMessage() != null ? e.getMessage() : "Couldn't read this image";
            }
            final ImagePrep.Result fr = r;
            final String ferr = err;
            handler.post(new Runnable() { @Override public void run() {
                if (gen != preparing || isFinishing()) return; // superseded or removed
                if (fr == null) {
                    clearAttachment();
                    Toast.makeText(ChatActivity.this, ferr, Toast.LENGTH_LONG).show();
                } else showAttachment(fr);
            }});
        }}, "image-prep").start();
    }

    private void showAttachment(ImagePrep.Result r) {
        pendingImage = r;
        attachBar.setVisibility(View.VISIBLE);
        attachThumb.setImageBitmap(r.thumb);
        String info = r.fileName + "\n" + ImagePrep.humanSize(r.data.length);
        if (r.width > 0) info += " · " + r.width + "×" + r.height;
        if (r.resized) info += " (resized)";
        attachText.setText(info);
    }

    private void hideAttachment() {
        preparing++;
        pendingImage = null;
        attachThumb.setImageDrawable(null);
        attachBar.setVisibility(View.GONE);
    }

    private void clearAttachment() {
        if (attachBar == null) return;
        hideAttachment();
    }

    /** For tests: whether a prepared image is waiting to be sent. */
    public boolean hasPendingImage() { return pendingImage != null; }

    private void showMenu(final Message m) {
        if (m.pending) return;
        final boolean mine = store.me != null && m.author != null && store.me.id.equals(m.author.id);
        final List<String> items = new ArrayList<>();
        Channel c = store.channel(channelId);
        boolean canSend = input.isEnabled();
        if (canSend && !m.isSystem()) items.add("Reply");
        if (!m.isSystem() && canReact()) items.add("Add reaction");
        items.add("Copy text");
        if (mine && !m.isSystem()) items.add("Edit");
        if (mine) items.add("Delete");
        new AlertDialog.Builder(this)
                .setItems(items.toArray(new String[0]), new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        String a = items.get(which);
                        if (a.equals("Reply")) { setMode(m, null); input.requestFocus(); }
                        else if (a.equals("Add reaction")) reactionHandler.addReaction(m);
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
                    }
                }).show();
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
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == android.R.id.home) { finish(); return true; }
        if (id == R.id.action_refresh) { loadInitial(); return true; }
        if (id == R.id.action_members) { MembersActivity.open(this, channelId, guildId); return true; }
        if (id == R.id.action_bottom) { list.setSelection(adapter.getCount() + list.getHeaderViewsCount() - 1); return true; }
        return super.onOptionsItemSelected(item);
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
                case 3: t = who + " started a call."; break;
                case 4: t = who + " changed the channel name: " + m.content; break;
                case 5: t = who + " changed the channel icon."; break;
                case 6: t = who + " pinned a message."; break;
                case 7: t = who + " joined the server."; break;
                case 8: case 9: case 10: case 11: t = who + " boosted the server!"; break;
                case 18: t = who + " started a thread: " + m.content; break;
                default: t = m.content != null && m.content.length() > 0 ? m.content : "(" + who + ": unsupported message type " + m.type + ")";
            }
            SpannableStringBuilder sb = new SpannableStringBuilder(t);
            sb.setSpan(new StyleSpan(Typeface.ITALIC), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            sb.setSpan(new ForegroundColorSpan(0xFF949BA4), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            out = sb;
        } else {
            CharSequence r = md.render(m);
            if (m.editedTimestamp != null) {
                SpannableStringBuilder sb = new SpannableStringBuilder(r);
                int st = sb.length();
                sb.append(" (edited)");
                sb.setSpan(new ForegroundColorSpan(0xFF949BA4), st, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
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
            Message prev = pos > 0 ? messages.get(pos - 1) : null;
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

            boolean grouped = prev != null && m.referenced == null && m.type != 19 && !m.isSystem() && !prev.isSystem()
                    && prev.author != null && m.author != null && prev.author.id.equals(m.author.id)
                    && Snowflake.time(m.id) - Snowflake.time(prev.id) < GROUP_MS;

            if (m.referenced != null || m.type == 19) {
                reply.setVisibility(View.VISIBLE);
                if (m.referenced != null) {
                    String rn = store.displayName(guildId, m.referenced.author, m.referenced.nick);
                    String rc = Markdown.plain(m.referenced.content);
                    if (rc.length() == 0 && !m.referenced.attachments.isEmpty()) rc = "[attachment]";
                    reply.setText("↪ @" + rn + ": " + rc);
                } else reply.setText("↪ Original message was deleted");
            } else reply.setVisibility(View.GONE);

            if (!showAvatars) {
                avatar.setVisibility(View.GONE);
            } else {
                boolean noAvatar = grouped || m.isSystem() || m.author == null;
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
                author.setText(store.displayName(guildId, m.author, m.nick) + (m.author != null && m.author.bot ? " [BOT]" : ""));
                int color = m.author == null ? 0 : store.roleColor(guildId, m.author.id, m.memberRoles);
                author.setTextColor(color != 0 ? color : getResources().getColor(R.color.text_bright));
                time.setText(m.pending ? "Sending…" : TimeFmt.message(ChatActivity.this, Snowflake.time(m.id)));
                author.requestLayout(); // recycled rows: re-measure (old TextView ellipsize bug)
            }
            CharSequence text = render(m);
            content.setText(text);
            content.setVisibility(text.length() == 0 ? View.GONE : View.VISIBLE);
            EmojiSpan.bind(content, app.images);
            v.setAlpha(m.pending ? 0.55f : 1f);
            if (!m.isSystem() && store.mentionsMe(m) && (store.me == null || m.author == null || !store.me.id.equals(m.author.id))) {
                v.setBackgroundColor(getResources().getColor(R.color.mention_row));
            } else {
                v.setBackgroundResource(R.drawable.row_bg);
            }
            v.setPadding((int) (14 * density), (int) (2 * density), (int) (14 * density), (int) ((grouped ? 2 : 4) * density));

            extras.bind(m, atts, (FlowLayout) v.findViewById(R.id.reactions));
            return v;
        }
    }
}
