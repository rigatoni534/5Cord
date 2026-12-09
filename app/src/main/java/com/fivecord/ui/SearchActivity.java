package com.fivecord.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Message;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.LinkTouch;
import com.fivecord.util.Markdown;
import com.fivecord.util.Snowflake;
import com.fivecord.util.TimeFmt;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * Pinned messages of a channel, or message search (this channel, or the whole server).
 * Tapping a result jumps to it in the chat.
 */
public final class SearchActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    static final String EXTRA_CHANNEL = "channel_id", EXTRA_GUILD = "guild_id", EXTRA_PINS = "pins", EXTRA_QUERY = "query";

    /** Discord's search filters, as chips under the box: label → query parameter. */
    static final String[][] FILTERS = {
            {"From me", "author_id=ME"}, {"Mentions me", "mentions=ME"}, {"Pinned", "pinned=true"},
            {"Has link", "has=link"}, {"Has image", "has=image"}, {"Has video", "has=video"}, {"Has file", "has=file"},
            {"Has embed", "has=embed"}, {"Has sticker", "has=sticker"}, {"Has poll", "has=poll"}, {"Has sound", "has=sound"},
    };
    private final java.util.Set<String> filters = new java.util.LinkedHashSet<>();

    /** Search messages in a server (channelId may be null) or a DM, from the search-everything screen. */
    public static void openScoped(Activity a, String channelId, String guildId, String q) {
        a.startActivity(new Intent(a, SearchActivity.class).putExtra(EXTRA_CHANNEL, channelId).putExtra(EXTRA_GUILD, guildId)
                .putExtra(EXTRA_QUERY, q));
    }
    static final String RESULT_MESSAGE = "message_id";
    private static final int PAGE = 25;

    private App app;
    private Store store;
    private String channelId, guildId;
    private boolean pins;
    private Markdown md;
    private MessageExtras extras;
    private final List<Message> results = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private final Handler handler = new Handler();
    private EditText query;
    private CheckBox thisChannel;
    private TextView status;
    private ProgressBar progress;
    private ListView list;
    private float density;
    private int total, gen;
    private boolean loading;
    private String lastQuery;

    public static void openPins(Activity a, String channelId, String guildId, int req) {
        a.startActivityForResult(new Intent(a, SearchActivity.class).putExtra(EXTRA_CHANNEL, channelId)
                .putExtra(EXTRA_GUILD, guildId).putExtra(EXTRA_PINS, true), req);
    }

    public static void openSearch(Activity a, String channelId, String guildId, int req) {
        a.startActivityForResult(new Intent(a, SearchActivity.class).putExtra(EXTRA_CHANNEL, channelId)
                .putExtra(EXTRA_GUILD, guildId), req);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.get(this);
        store = app.store;
        channelId = getIntent().getStringExtra(EXTRA_CHANNEL);
        guildId = getIntent().getStringExtra(EXTRA_GUILD);
        pins = getIntent().getBooleanExtra(EXTRA_PINS, false);
        density = getResources().getDisplayMetrics().density;
        md = new Markdown(this, store);
        extras = new MessageExtras(this, md, null);
        extras.guildId = guildId;
        extras.maxW = getResources().getDisplayMetrics().widthPixels - dp(84);
        extras.maxH = dp(200);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        getActionBar().setTitle(pins ? "Pinned messages" : "Search");
        Channel c = store.channel(channelId);
        if (c != null) getActionBar().setSubtitle(c.title());
        else if (store.guild(guildId) != null) getActionBar().setSubtitle(store.guild(guildId).name);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg));
        if (!pins) {
            LinearLayout bar = new LinearLayout(this);
            bar.setOrientation(LinearLayout.VERTICAL);
            bar.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg_dark));
            bar.setPadding(dp(10), dp(8), dp(10), dp(4));
            query = new EditText(this);
            query.setId(R.id.search_query);
            query.setHint("Search messages");
            query.setSingleLine(true);
            query.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
            query.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
            query.setHintTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
            query.setBackground(com.fivecord.util.Palette.drawable(R.drawable.input_bg));
            query.setPadding(dp(12), dp(10), dp(12), dp(10));
            query.setOnEditorActionListener(new TextView.OnEditorActionListener() {
                @Override public boolean onEditorAction(TextView v, int action, KeyEvent e) {
                    search(0);
                    return true;
                }
            });
            bar.addView(query);
            // filter chips (tap to turn on/off), like Discord's from:/has:/mentions:/pinned:
            android.widget.HorizontalScrollView hs = new android.widget.HorizontalScrollView(this);
            hs.setHorizontalScrollBarEnabled(false);
            LinearLayout chips = new LinearLayout(this);
            chips.setPadding(0, dp(6), 0, dp(2));
            for (final String[] f : FILTERS) {
                final TextView chip = new TextView(this);
                chip.setText(f[0]);
                chip.setTag("filter_" + f[0]);
                chip.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
                chip.setPadding(dp(12), dp(6), dp(12), dp(6));
                styleChip(chip, false);
                chip.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        boolean on = !filters.contains(f[1]);
                        if (on) filters.add(f[1]); else filters.remove(f[1]);
                        styleChip(chip, on);
                        if (query.length() > 0 || !filters.isEmpty()) search(0);
                    }
                });
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                clp.rightMargin = dp(6);
                chips.addView(chip, clp);
            }
            hs.addView(chips);
            bar.addView(hs);
            if (guildId != null && channelId != null) {
                thisChannel = new CheckBox(this);
                thisChannel.setText("Only in this channel");
                thisChannel.setChecked(true);
                thisChannel.setTextColor(com.fivecord.util.Palette.c(R.color.text));
                thisChannel.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { if (lastQuery != null) search(0); }
                });
                bar.addView(thisChannel);
            }
            root.addView(bar);
        }
        status = new TextView(this);
        status.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        status.setPadding(dp(14), dp(6), dp(14), dp(6));
        status.setVisibility(View.GONE);
        root.addView(status);
        FrameLayout body = new FrameLayout(this);
        list = new ListView(this);
        list.setDivider(null);
        list.setCacheColorHint(0);
        list.setAdapter(adapter);
        body.addView(list);
        progress = new ProgressBar(this);
        progress.setVisibility(View.GONE);
        body.addView(progress, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        String pre = getIntent().getStringExtra(EXTRA_QUERY);
        if (pre != null && query != null) {
            query.setText(pre);
            query.setSelection(query.length());
            if (pre.trim().length() > 0) query.post(new Runnable() { @Override public void run() { search(0); } });
        }

        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { open(results.get(pos)); }
        });
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override public void onScrollStateChanged(AbsListView v, int s) {}
            @Override public void onScroll(AbsListView v, int first, int visible, int count) {
                if (!pins && !loading && lastQuery != null && count > 0 && first + visible >= count - 2 && results.size() < total) {
                    search(results.size());
                }
            }
        });
        if (pins) loadPins();
        else {
            query.requestFocus();
            getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        }
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    private int dp(float v) { return (int) (v * density); }

    private void open(Message m) {
        if (m.channelId == null || m.channelId.equals(channelId)) {
            setResult(RESULT_OK, new Intent().putExtra(RESULT_MESSAGE, m.id));
            finish();
            return;
        }
        Channel c = store.channel(m.channelId);
        Intent i = ChatActivity.intent(this, m.channelId, m.guildId != null ? m.guildId : guildId, c != null ? c.title() : "Chat");
        i.putExtra(ChatActivity.EXTRA_JUMP, m.id);
        startActivity(i);
    }

    // ---- pins ----------------------------------------------------------------------

    private void loadPins() {
        progress.setVisibility(View.VISIBLE);
        app.api.get("/channels/" + channelId + "/pins", new Api.Callback() {
            @Override public void onResult(String body) {
                progress.setVisibility(View.GONE);
                results.clear();
                try {
                    JSONArray arr = new JSONArray(body);
                    for (int i = 0; i < arr.length(); i++) results.add(Message.parse(arr.getJSONObject(i)));
                } catch (Exception ignored) {}
                adapter.notifyDataSetChanged();
                showStatus(results.isEmpty() ? "This channel doesn't have any pinned messages yet." : null);
            }
            @Override public void onError(ApiException e) {
                progress.setVisibility(View.GONE);
                showStatus("Couldn't load pins: " + e.userMessage());
            }
        });
    }

    // ---- search --------------------------------------------------------------------

    private void search(final int offset) {
        String q = offset == 0 ? query.getText().toString().trim() : lastQuery;
        if (q == null || (q.length() == 0 && filters.isEmpty())) return;
        if (offset == 0) {
            lastQuery = q;
            results.clear();
            total = 0;
            adapter.notifyDataSetChanged();
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(query.getWindowToken(), 0);
        }
        final int g = ++gen;
        loading = true;
        progress.setVisibility(offset == 0 ? View.VISIBLE : View.GONE);
        showStatus(offset == 0 ? "Searching…" : "Loading more…");
        String path;
        try {
            String enc = URLEncoder.encode(q, "UTF-8").replace("+", "%20");
            if (guildId != null) {
                path = "/guilds/" + guildId + "/messages/search?content=" + enc;
                if (channelId != null && (thisChannel == null || thisChannel.isChecked())) path += "&channel_id=" + channelId;
            } else {
                path = "/channels/" + channelId + "/messages/search?content=" + enc;
            }
            if (q.isEmpty()) path = path.replace("content=&", "").replace("?content=", "?");
            String me = store.me != null ? store.me.id : "";
            for (String f : filters) path += (path.endsWith("?") ? "" : "&") + f.replace("ME", me);
        } catch (Exception e) { return; }
        if (offset > 0) path += "&offset=" + offset;
        request(path, g, offset, 0);
    }

    private void styleChip(TextView chip, boolean on) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(dp(16));
        g.setColor(on ? com.fivecord.util.Palette.get().accent : com.fivecord.util.Palette.get().bgDarker);
        chip.setBackground(g);
        chip.setTextColor(on ? com.fivecord.util.Palette.get().onAccent : com.fivecord.util.Palette.get().text);
    }

    private void request(final String path, final int g, final int offset, final int attempt) {
        app.api.get(path, new Api.Callback() {
            @Override public void onResult(String body) {
                if (g != gen || isFinishing()) return;
                try {
                    JSONObject o = new JSONObject(body);
                    if (!o.has("messages")) {
                        // 202: Discord is still indexing this channel; it says when to ask again
                        double wait = o.optDouble("retry_after", 2);
                        if (attempt < 4) {
                            showStatus("Discord is indexing this channel, retrying…");
                            handler.postDelayed(new Runnable() { @Override public void run() {
                                if (g == gen && !isFinishing()) request(path, g, offset, attempt + 1);
                            }}, (long) (Math.max(1, Math.min(wait, 15)) * 1000));
                            return;
                        }
                        done("Search isn't ready yet. Try again in a minute.");
                        return;
                    }
                    total = o.optInt("total_results", 0);
                    JSONArray arr = o.getJSONArray("messages");
                    for (int i = 0; i < arr.length(); i++) {
                        Object x = arr.get(i);
                        JSONObject mo = x instanceof JSONArray ? pickHit((JSONArray) x) : (JSONObject) x;
                        if (mo != null) results.add(Message.parse(mo));
                    }
                    adapter.notifyDataSetChanged();
                    if (results.size() >= total || arr.length() == 0) total = results.size();
                    done(total == 0 ? "No results." : total + (total == 1 ? " result" : " results"));
                } catch (Exception e) {
                    done("Couldn't read search results");
                }
            }
            @Override public void onError(ApiException e) {
                if (g != gen) return;
                done("Search failed: " + e.userMessage());
            }
        });
    }

    private static JSONObject pickHit(JSONArray group) {
        for (int j = 0; j < group.length(); j++) {
            JSONObject m = group.optJSONObject(j);
            if (m != null && m.optBoolean("hit", false)) return m;
        }
        return group.optJSONObject(0);
    }

    private void done(String msg) {
        loading = false;
        progress.setVisibility(View.GONE);
        showStatus(msg);
    }

    private void showStatus(String s) {
        status.setVisibility(s == null ? View.GONE : View.VISIBLE);
        status.setText(s);
    }

    // ---- rows ----------------------------------------------------------------------

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return results.size(); }
        @Override public Object getItem(int i) { return results.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) {
                v = LayoutInflater.from(SearchActivity.this).inflate(R.layout.item_message, parent, false);
                v.findViewById(R.id.content).setOnTouchListener(LinkTouch.INSTANCE);
            }
            Message m = results.get(pos);
            String gid = m.guildId != null ? m.guildId : guildId;
            TextView reply = (TextView) v.findViewById(R.id.reply);
            Channel c = store.channel(m.channelId);
            if (!pins && c != null && !m.channelId.equals(channelId)) {
                reply.setVisibility(View.VISIBLE);
                reply.setText("#" + c.name);
            } else reply.setVisibility(View.GONE);
            ImageView av = (ImageView) v.findViewById(R.id.avatar);
            av.setVisibility(View.VISIBLE);
            av.setImageDrawable(null);
            int px = dp(40);
            if (m.author != null) app.images.load(av, m.author.avatarOrDefault(80), px, px, true);
            ((TextView) v.findViewById(R.id.author)).setText(store.displayName(gid, m.author, m.nick));
            ((TextView) v.findViewById(R.id.time)).setText(TimeFmt.message(SearchActivity.this, Snowflake.time(m.id)));
            TextView content = (TextView) v.findViewById(R.id.content);
            CharSequence text = md.render(m.content != null ? m.content : "", gid);
            content.setText(text);
            content.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
            com.fivecord.util.EmojiSpan.bind(content, app.images);
            extras.guildId = gid;
            extras.bind(m, (LinearLayout) v.findViewById(R.id.attachments), (FlowLayout) v.findViewById(R.id.reactions));
            v.findViewById(R.id.reactions).setVisibility(View.GONE);
            v.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
            v.setPadding(dp(14), dp(6), dp(14), dp(6));
            return v;
        }
    }
}
