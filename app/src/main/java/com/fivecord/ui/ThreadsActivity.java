package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.Bundle;
import com.fivecord.util.Icons;
import android.graphics.Color;
import android.widget.ImageView;
import android.widget.ImageButton;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Message;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Markdown;
import com.fivecord.util.Perms;
import com.fivecord.util.Snowflake;
import com.fivecord.util.TimeFmt;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Posts of a forum channel, or the threads of a text channel (active, then archived).
 * Also where new posts / threads are started.
 */
public final class ThreadsActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    private static final String EXTRA_CHANNEL = "channel_id";
    private static final int PAGE = 25;
    /** Discord's thread permissions. */
    static final long CREATE_PUBLIC_THREADS = 1L << 35;

    private App app;
    private Store store;
    private Channel parent;
    private final List<Channel> threads = new ArrayList<>();
    private final Map<String, Message> firstMessages = new HashMap<>();
    private final Adapter adapter = new Adapter();
    private TextView status;
    private ProgressBar progress;
    private float density;
    private boolean loading, hasMore;
    private int offset;
    private String archivedBefore;
    private boolean archivedPhase;
    /** For tests: the dialog shown most recently. */
    public static volatile AlertDialog lastDialog;

    public static void open(Context ctx, Channel parent) {
        ctx.startActivity(new Intent(ctx, ThreadsActivity.class).putExtra(EXTRA_CHANNEL, parent.id));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.get(this);
        store = app.store;
        density = getResources().getDisplayMetrics().density;
        parent = store.channel(getIntent().getStringExtra(EXTRA_CHANNEL));
        if (parent == null) { finish(); return; }
        getActionBar().setDisplayHomeAsUpEnabled(true);
        getActionBar().setTitle((parent.isForum() ? "" : "#") + parent.name);
        getActionBar().setIcon(Icons.get(this, parent.isForum() ? R.drawable.mi_forum : R.drawable.mi_tag, com.fivecord.util.Palette.get().appBarText, 24));
        getActionBar().setSubtitle(parent.isForum() ? "Forum posts" : "Threads");

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        status = new TextView(this);
        status.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        status.setPadding(dp(14), dp(8), dp(14), dp(8));
        status.setVisibility(View.GONE);
        col.addView(status);
        if (parent.isForum() && parent.topic != null && parent.topic.length() > 0) {
            TextView guide = new TextView(this);
            guide.setText(new Markdown(this, store).render(parent.topic, parent.guildId));
            guide.setTextColor(com.fivecord.util.Palette.c(R.color.text));
            guide.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            guide.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg_dark));
            guide.setPadding(dp(14), dp(8), dp(14), dp(8));
            guide.setMaxLines(4);
            guide.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(guide);
        }
        ListView list = new ListView(this);
        list.setDivider(new android.graphics.drawable.ColorDrawable(com.fivecord.util.Palette.c(R.color.bg_dark)));
        list.setDividerHeight(dp(1));
        list.setCacheColorHint(0);
        list.setAdapter(adapter);
        col.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(col);
        progress = new ProgressBar(this);
        root.addView(progress, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        if (canCreate()) {
            // Material floating action button for the screen's main action
            ImageButton fab = new ImageButton(this);
            fab.setTag("fab");
            fab.setBackground(com.fivecord.util.Palette.drawable(R.drawable.fab_bg));
            fab.setImageDrawable(Icons.get(this, R.drawable.mi_add, com.fivecord.util.Palette.get().onAccent, 24));
            fab.setScaleType(ImageView.ScaleType.CENTER);
            fab.setElevation(dp(6));
            fab.setContentDescription(parent.isForum() ? "New post" : "New thread");
            fab.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { if (parent.isForum()) newPost(); else newThread(); }
            });
            FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM | Gravity.RIGHT);
            fl.setMargins(dp(16), dp(16), dp(16), dp(16));
            root.addView(fab, fl);
            list.setClipToPadding(false);
            list.setPadding(0, 0, 0, dp(88));
        }
        setContentView(root);

        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { openThread(threads.get(pos)); }
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int s) {}
            @Override public void onScroll(AbsListView v, int first, int visible, int total) {
                if (!loading && hasMore && total > 0 && first + visible >= total - 2) loadMore();
            }
        });
        reload();
    }

    private int dp(float v) { return (int) (v * density); }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    private boolean canCreate() {
        long p = parent.myPerms;
        if (p == -1) return true;
        return parent.isForum() ? Perms.has(p, Perms.SEND_MESSAGES) : Perms.has(p, CREATE_PUBLIC_THREADS);
    }

    // ---- loading -------------------------------------------------------------------

    private void reload() {
        threads.clear();
        firstMessages.clear();
        offset = 0;
        archivedBefore = null;
        archivedPhase = false;
        hasMore = true;
        adapter.notifyDataSetChanged();
        if (!parent.isForum()) {
            // active threads come from the gateway; archived ones page in from the API
            threads.addAll(store.threadsOf(parent.id, false));
            archivedPhase = true;
            adapter.notifyDataSetChanged();
        }
        loadMore();
    }

    private void loadMore() {
        loading = true;
        progress.setVisibility(threads.isEmpty() ? View.VISIBLE : View.GONE);
        String path;
        if (parent.isForum()) {
            path = "/channels/" + parent.id + "/threads/search?archived=false&sort_by=last_message_time&sort_order=desc&limit=" + PAGE
                    + "&offset=" + offset;
        } else {
            path = "/channels/" + parent.id + "/threads/archived/public?limit=" + PAGE + (archivedBefore != null ? "&before=" + archivedBefore : "");
        }
        app.api.get(path, new Api.Callback() {
            @Override public void onResult(String body) {
                loading = false;
                progress.setVisibility(View.GONE);
                if (isFinishing()) return;
                try {
                    JSONObject o = new JSONObject(body);
                    Set<String> mine = new HashSet<>();
                    JSONArray mem = o.optJSONArray("members");
                    if (mem != null) for (int i = 0; i < mem.length(); i++) {
                        JSONObject m = mem.optJSONObject(i);
                        if (m != null) mine.add(m.optString("id"));
                    }
                    JSONArray fm = o.optJSONArray("first_messages");
                    if (fm != null) for (int i = 0; i < fm.length(); i++) {
                        Message m = Message.parse(fm.getJSONObject(i));
                        firstMessages.put(m.channelId != null ? m.channelId : m.id, m);
                    }
                    Set<String> have = new HashSet<>();
                    for (Channel t : threads) have.add(t.id);
                    JSONArray ta = o.optJSONArray("threads");
                    int n = ta != null ? ta.length() : 0;
                    for (int i = 0; i < n; i++) {
                        Channel t = Channel.parse(ta.getJSONObject(i), parent.guildId);
                        if (mine.contains(t.id)) t.joined = true;
                        if (have.add(t.id)) threads.add(t);
                        if (!parent.isForum()) archivedBefore = isoOf(t);
                    }
                    offset += n;
                    hasMore = o.optBoolean("has_more", false) && n > 0;
                    adapter.notifyDataSetChanged();
                    if (threads.isEmpty()) showStatus(parent.isForum() ? "No posts yet." : "No threads yet.");
                    else showStatus(null);
                } catch (Exception e) {
                    hasMore = false;
                    showStatus("Couldn't read the list");
                }
            }
            @Override public void onError(ApiException e) {
                loading = false;
                hasMore = false;
                progress.setVisibility(View.GONE);
                if (parent.isForum() && threads.isEmpty()) {
                    // fall back to the active posts the gateway told us about
                    threads.addAll(store.threadsOf(parent.id, false));
                    adapter.notifyDataSetChanged();
                }
                showStatus(threads.isEmpty() ? "Couldn't load: " + e.userMessage() : null);
            }
        });
    }

    private static String isoOf(Channel t) {
        if (t.archiveTimestamp <= 0) return null;
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", java.util.Locale.US);
        f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        return f.format(new java.util.Date(t.archiveTimestamp));
    }

    private void showStatus(String s) {
        status.setVisibility(s == null ? View.GONE : View.VISIBLE);
        status.setText(s);
    }

    private void openThread(Channel t) {
        store.cacheThread(t);
        ChatActivity.open(this, t);
    }

    // ---- creating ------------------------------------------------------------------

    private EditText field(String hint, boolean multi) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
        e.setHintTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        if (multi) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(3);
            e.setGravity(Gravity.TOP);
        } else {
            e.setSingleLine(true);
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        }
        return e;
    }

    private void newThread() {
        final EditText name = field("Thread name", false);
        LinearLayout box = new LinearLayout(this);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        box.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        lastDialog = new AlertDialog.Builder(this).setTitle("New thread").setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Create", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String n = name.getText().toString().trim();
                        if (n.length() == 0) return;
                        try {
                            JSONObject body = new JSONObject().put("name", n.length() > 100 ? n.substring(0, 100) : n)
                                    .put("type", Channel.PUBLIC_THREAD).put("auto_archive_duration", 1440);
                            create("/channels/" + parent.id + "/threads", body);
                        } catch (Exception ignored) {}
                    }
                }).show();
    }

    private void newPost() {
        final EditText title = field("Post title", false);
        final EditText text = field("Write your post", true);
        final List<String> tagIds = new ArrayList<>();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(8), dp(16), 0);
        box.addView(title);
        box.addView(text);
        final TextView tags = new TextView(this);
        final List<Channel.Tag> usable = new ArrayList<>();
        long p = parent.myPerms;
        boolean mod = p == -1 || Perms.has(p, Perms.MANAGE_THREADS);
        for (Channel.Tag t : parent.availableTags) if (!t.moderated || mod) usable.add(t);
        if (!usable.isEmpty()) {
            tags.setText(parent.requireTag ? "Tags (pick at least one): none" : "Tags: none — tap to choose");
            tags.setTextColor(com.fivecord.util.Palette.c(R.color.text_link));
            tags.setPadding(0, dp(12), 0, dp(12));
            tags.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { pickTags(usable, tagIds, tags); }
            });
            box.addView(tags);
        }
        final AlertDialog dlg = new AlertDialog.Builder(this).setTitle("New post").setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Post", null).create();
        dlg.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface di) {
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        String n = title.getText().toString().trim();
                        String c = text.getText().toString().trim();
                        if (n.length() == 0) { title.setError("Give your post a title"); return; }
                        if (c.length() == 0) { text.setError("Write something"); return; }
                        if (parent.requireTag && tagIds.isEmpty() && !usable.isEmpty()) {
                            Toast.makeText(ThreadsActivity.this, "This forum needs at least one tag", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        try {
                            JSONArray at = new JSONArray();
                            for (String id : tagIds) at.put(id);
                            JSONObject body = new JSONObject().put("name", n.length() > 100 ? n.substring(0, 100) : n)
                                    .put("message", new JSONObject().put("content", c.length() > 2000 ? c.substring(0, 2000) : c))
                                    .put("applied_tags", at)
                                    .put("auto_archive_duration", 4320);
                            create("/channels/" + parent.id + "/threads", body);
                            dlg.dismiss();
                        } catch (Exception ignored) {}
                    }
                });
            }
        });
        dlg.show();
        lastDialog = dlg;
    }

    private void pickTags(final List<Channel.Tag> usable, final List<String> chosen, final TextView label) {
        String[] names = new String[usable.size()];
        final boolean[] on = new boolean[usable.size()];
        for (int i = 0; i < usable.size(); i++) {
            Channel.Tag t = usable.get(i);
            names[i] = (t.emoji != null ? t.emoji + " " : "") + t.name;
            on[i] = chosen.contains(t.id);
        }
        new AlertDialog.Builder(this).setTitle("Tags (up to 5)")
                .setMultiChoiceItems(names, on, new DialogInterface.OnMultiChoiceClickListener() {
                    @Override public void onClick(DialogInterface d, int which, boolean checked) { on[which] = checked; }
                })
                .setPositiveButton("Done", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        chosen.clear();
                        StringBuilder sb = new StringBuilder();
                        for (int i = 0; i < on.length && chosen.size() < 5; i++) if (on[i]) {
                            chosen.add(usable.get(i).id);
                            if (sb.length() > 0) sb.append(", ");
                            sb.append(usable.get(i).name);
                        }
                        label.setText("Tags: " + (sb.length() == 0 ? "none — tap to choose" : sb));
                    }
                }).show();
    }

    private void create(String path, JSONObject body) {
        progress.setVisibility(View.VISIBLE);
        app.api.post(path, body, new Api.Callback() {
            @Override public void onResult(String r) {
                progress.setVisibility(View.GONE);
                try {
                    Channel t = Channel.parse(new JSONObject(r), parent.guildId);
                    t.joined = true;
                    store.threadUpsert(t);
                    openThread(t);
                    reload();
                } catch (Exception e) {
                    Toast.makeText(ThreadsActivity.this, "Created, but couldn't open it", Toast.LENGTH_SHORT).show();
                }
            }
            @Override public void onError(ApiException e) {
                progress.setVisibility(View.GONE);
                Toast.makeText(ThreadsActivity.this, "Couldn't create: " + e.userMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    // ---- rows ----------------------------------------------------------------------

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return threads.size(); }
        @Override public Object getItem(int i) { return threads.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int pos, View v, ViewGroup parentView) {
            if (v == null) {
                LinearLayout l = new LinearLayout(ThreadsActivity.this);
                l.setOrientation(LinearLayout.VERTICAL);
                l.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
                l.setPadding(dp(14), dp(10), dp(14), dp(10));
                TextView title = new TextView(ThreadsActivity.this);
                title.setTag("title");
                title.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
                title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
                title.setTypeface(null, android.graphics.Typeface.BOLD);
                title.setMaxLines(2);
                title.setEllipsize(TextUtils.TruncateAt.END);
                l.addView(title);
                TextView tags = new TextView(ThreadsActivity.this);
                tags.setTag("tags");
                tags.setTextColor(com.fivecord.util.Palette.c(R.color.text_link));
                tags.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                l.addView(tags);
                TextView preview = new TextView(ThreadsActivity.this);
                preview.setTag("preview");
                preview.setTextColor(com.fivecord.util.Palette.c(R.color.text));
                preview.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
                preview.setMaxLines(3);
                preview.setEllipsize(TextUtils.TruncateAt.END);
                l.addView(preview);
                TextView meta = new TextView(ThreadsActivity.this);
                meta.setTag("meta");
                meta.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
                meta.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                l.addView(meta);
                v = l;
            }
            Channel t = threads.get(pos);
            ((TextView) v.findViewWithTag("title")).setText(t.name);
            TextView tags = (TextView) v.findViewWithTag("tags");
            StringBuilder ts = new StringBuilder();
            for (String id : t.appliedTags) {
                Channel.Tag tag = parent.tag(id);
                if (tag == null) continue;
                if (ts.length() > 0) ts.append("  ");
                if (tag.emoji != null) ts.append(tag.emoji).append(' ');
                ts.append(tag.name);
            }
            tags.setText(ts);
            Icons.left(tags, R.drawable.mi_label, com.fivecord.util.Palette.c(R.color.text_muted), 14);
            tags.setVisibility(ts.length() == 0 ? View.GONE : View.VISIBLE);
            TextView preview = (TextView) v.findViewWithTag("preview");
            Message first = firstMessages.get(t.id);
            if (first != null) {
                String who = store.displayName(parent.guildId, first.author, first.nick);
                String text = Markdown.plain(first.content);
                if (text.length() == 0 && !first.attachments.isEmpty()) text = "[attachment]";
                preview.setText(who + ": " + text);
                preview.setVisibility(View.VISIBLE);
            } else preview.setVisibility(View.GONE);
            StringBuilder meta = new StringBuilder();
            meta.append(t.messageCount).append(t.messageCount == 1 ? " message" : " messages");
            String last = t.lastMessageId != null ? t.lastMessageId : t.id;
            meta.append("  ·  ").append(TimeFmt.message(ThreadsActivity.this, Snowflake.time(last)));
            if (t.locked) meta.append("  ·  locked");
            else if (t.archived) meta.append("  ·  archived");
            if (t.joined) meta.append("  ·  joined");
            TextView mt = (TextView) v.findViewWithTag("meta");
            mt.setText(meta);
            Icons.left(mt, t.locked ? R.drawable.mi_lock : R.drawable.mi_chat_bubble_outline,
                    com.fivecord.util.Palette.c(R.color.text_muted), 14);
            return v;
        }
    }
}
