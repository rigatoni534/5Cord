package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Message;
import com.fivecord.model.User;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Icons;
import com.fivecord.util.Markdown;
import com.fivecord.util.Palette;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Discord's Message requests: DMs from people you aren't friends with wait here (and likely spam
 * in its own Spam tab) until you accept them. Accept moves the DM into your list; Ignore deletes the
 * request. Nothing here happens on its own: every action is a tap.
 */
public final class MessageRequestsActivity extends Activity {
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(com.fivecord.util.Look.wrap(base)); }

    private App app;
    private Store store;
    private float density;
    private boolean spamTab;
    private final List<Channel> rows = new ArrayList<>();
    private final Map<String, String> previews = new HashMap<>();
    private final Adapter adapter = new Adapter();
    private TextView empty, tabRequests, tabSpam;
    /** Test hook. */
    public static volatile MessageRequestsActivity lastShown;

    public static void open(Activity a) { a.startActivity(new Intent(a, MessageRequestsActivity.class)); }

    public int count() { return rows.size(); }
    public void setSpamTabForTests(boolean s) { setTab(s); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        lastShown = this;
        app = App.get(this);
        store = app.store;
        density = getResources().getDisplayMetrics().density;
        getActionBar().setDisplayHomeAsUpEnabled(true);
        getActionBar().setTitle("Message requests");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        LinearLayout tabs = new LinearLayout(this);
        tabs.setBackgroundColor(Palette.get().bgDark);
        tabs.setPadding(dp(10), dp(8), dp(10), dp(8));
        tabRequests = tab("Requests", false);
        tabSpam = tab("Spam", true);
        tabs.addView(tabRequests);
        tabs.addView(tabSpam);
        root.addView(tabs);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { ChatActivity.open(MessageRequestsActivity.this, rows.get(pos)); }
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        empty = new TextView(this);
        empty.setGravity(Gravity.CENTER);
        empty.setTextColor(Palette.get().textMuted);
        empty.setPadding(dp(24), dp(24), dp(24), dp(24));
        root.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        setTab(false);
    }

    private TextView tab(String label, final boolean spam) {
        TextView t = new TextView(this);
        t.setText(label);
        t.setTag("tab_" + label.toLowerCase(java.util.Locale.ROOT));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        t.setPadding(dp(16), dp(6), dp(16), dp(6));
        t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { setTab(spam); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.rightMargin = dp(6);
        t.setLayoutParams(lp);
        return t;
    }

    private int dp(float v) { return (int) (v * density); }

    @Override protected void onResume() {
        super.onResume();
        store.addListener(listener);
        fill();
    }

    @Override protected void onPause() {
        super.onPause();
        store.removeListener(listener);
    }

    private final Store.Listener listener = new Store.Listener() {
        @Override public void onChannelsChanged(String gid) { if (gid == null) fill(); }
    };

    private void setTab(boolean spam) {
        spamTab = spam;
        for (TextView t : new TextView[] { tabRequests, tabSpam }) {
            boolean on = (t == tabSpam) == spam;
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(16));
            g.setColor(on ? Palette.get().accent : Palette.get().bgDarker);
            t.setBackground(g);
            t.setTextColor(on ? Palette.get().onAccent : Palette.get().text);
        }
        fill();
    }

    private void fill() {
        rows.clear();
        rows.addAll(store.messageRequests(spamTab));
        int n = store.messageRequests(false).size(), s = store.messageRequests(true).size();
        tabRequests.setText(n > 0 ? "Requests (" + n + ")" : "Requests");
        tabSpam.setText(s > 0 ? "Spam (" + s + ")" : "Spam");
        empty.setText(spamTab ? "No spam. Requests that look like spam land here."
                : "No pending requests. When someone you aren't friends with messages you, it waits here until you accept.");
        empty.setVisibility(rows.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
        invalidateOptionsMenu();
        loadPreviews();
    }

    /** One request for up to 25 previews (Discord's supplemental data for requests). */
    private void loadPreviews() {
        StringBuilder q = new StringBuilder();
        int n = 0;
        for (Channel c : rows) {
            if (previews.containsKey(c.id) || n >= 25) continue;
            q.append(q.length() == 0 ? "?" : "&").append("channel_ids=").append(c.id);
            previews.put(c.id, null);
            n++;
        }
        if (n == 0) return;
        app.api.get("/users/@me/message-requests/supplemental-data" + q, new Api.Callback() {
            @Override public void onResult(String body) {
                try {
                    JSONArray a = new JSONArray(body);
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject o = a.getJSONObject(i);
                        JSONObject mp = o.optJSONObject("message_preview");
                        if (mp == null) continue;
                        Message m = Message.parse(mp);
                        String t = Markdown.plain(m.content);
                        if (t.length() == 0 && !m.attachments.isEmpty()) t = "Sent an attachment";
                        if (t.length() == 0 && !m.stickers.isEmpty()) t = "Sent a sticker";
                        previews.put(o.optString("channel_id"), t);
                    }
                } catch (Exception ignored) {}
                adapter.notifyDataSetChanged();
            }
            @Override public void onError(ApiException e) {}
        });
    }

    // ---- actions (shared with the chat banner) ----------------------------------------

    public interface Done { void done(boolean ok); }

    /** PUT /channels/{id}/recipients/@me with consent_status ACCEPTED (2). */
    public static void accept(final Activity a, final Channel c, final Done done) {
        final App app = App.get(a);
        JSONObject body = new JSONObject();
        try { body.put("consent_status", 2); } catch (Exception ignored) {}
        app.api.put("/channels/" + c.id + "/recipients/@me", body, new Api.Callback() {
            @Override public void onResult(String b) {
                app.store.requestAccepted(c.id);
                Toast.makeText(a, "Request accepted. You can reply now.", Toast.LENGTH_SHORT).show();
                if (done != null) done.done(true);
            }
            @Override public void onError(ApiException e) {
                Toast.makeText(a, "Couldn't accept: " + e.userMessage(), Toast.LENGTH_SHORT).show();
                if (done != null) done.done(false);
            }
        });
    }

    /** DELETE /channels/{id}/recipients/@me: rejects and removes the request. */
    /** Test hook: the last "Ignore request?" dialog. */
    public static volatile AlertDialog lastConfirm;

    public static void ignore(final Activity a, final Channel c, final Done done) {
        lastConfirm = new AlertDialog.Builder(a)
                .setTitle("Ignore request?")
                .setMessage("The request from " + c.title() + " is removed. They aren't told.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Ignore", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        final App app = App.get(a);
                        app.api.delete("/channels/" + c.id + "/recipients/@me", new Api.Callback() {
                            @Override public void onResult(String b) {
                                app.store.channelDelete(c.id);
                                if (done != null) done.done(true);
                            }
                            @Override public void onError(ApiException e) {
                                Toast.makeText(a, "Couldn't ignore: " + e.userMessage(), Toast.LENGTH_SHORT).show();
                                if (done != null) done.done(false);
                            }
                        });
                    }
                }).show();
    }

    /** PUT /channels/recipients/@me/batch-reject, 50 at a time. */
    private void ignoreAll() {
        final List<String> ids = new ArrayList<>();
        for (Channel c : rows) ids.add(c.id);
        if (ids.isEmpty()) return;
        new AlertDialog.Builder(this)
                .setTitle(spamTab ? "Delete all spam?" : "Ignore all requests?")
                .setMessage(ids.size() + (ids.size() == 1 ? " request is" : " requests are") + " removed. Nobody is told.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton(spamTab ? "Delete all" : "Ignore all", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { rejectBatch(ids, 0); }
                }).show();
    }

    private void rejectBatch(final List<String> ids, final int from) {
        if (from >= ids.size()) return;
        final List<String> part = ids.subList(from, Math.min(ids.size(), from + 50));
        JSONObject body = new JSONObject();
        try { body.put("channel_ids", new JSONArray(part)); } catch (Exception ignored) {}
        app.api.put("/channels/recipients/@me/batch-reject", body, new Api.Callback() {
            @Override public void onResult(String b) {
                for (String id : new ArrayList<>(part)) store.channelDelete(id);
                rejectBatch(ids, from + 50);
            }
            @Override public void onError(ApiException e) {
                Toast.makeText(MessageRequestsActivity.this, e.userMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    @Override public boolean onCreateOptionsMenu(Menu m) {
        if (!rows.isEmpty()) m.add(0, 1, 0, spamTab ? "Delete all spam" : "Ignore all");
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        if (item.getItemId() == 1) { ignoreAll(); return true; }
        return super.onOptionsItemSelected(item);
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            final Channel c = rows.get(pos);
            LinearLayout row = new LinearLayout(MessageRequestsActivity.this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(16), dp(8), dp(8), dp(8));
            row.setMinimumHeight(dp(64));
            row.setBackground(Palette.drawable(R.drawable.row_bg));
            row.setTag("request_" + c.id);
            ImageView iv = new ImageView(MessageRequestsActivity.this);
            int px = dp(40);
            row.addView(iv, new LinearLayout.LayoutParams(px, px));
            User u = c.type == Channel.DM && !c.recipients.isEmpty() ? c.recipients.get(0) : null;
            if (u != null) app.images.load(iv, u.avatarOrDefault(64), px, px, true);
            else iv.setImageDrawable(Icons.get(MessageRequestsActivity.this, R.drawable.mi_group, Palette.get().textMuted, 24));
            LinearLayout col = new LinearLayout(MessageRequestsActivity.this);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams cl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            cl.leftMargin = dp(12);
            row.addView(col, cl);
            TextView t1 = new TextView(MessageRequestsActivity.this);
            t1.setText(c.title());
            t1.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
            t1.setTextColor(Palette.get().textBright);
            t1.setSingleLine(true);
            t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(t1);
            TextView t2 = new TextView(MessageRequestsActivity.this);
            String p = previews.get(c.id);
            t2.setText(p != null ? p : u != null ? u.username : "Group DM");
            t2.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            t2.setTextColor(Palette.get().textMuted);
            t2.setMaxLines(2);
            t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(t2);
            row.addView(action(R.drawable.mi_close, spamTab ? "Delete" : "Ignore", Palette.get().textMuted, "request_ignore", new View.OnClickListener() {
                @Override public void onClick(View v) { ignore(MessageRequestsActivity.this, c, null); }
            }));
            row.addView(action(R.drawable.mi_check, "Accept", Palette.get().success, "request_accept", new View.OnClickListener() {
                @Override public void onClick(View v) { accept(MessageRequestsActivity.this, c, null); }
            }));
            return row;
        }

        private View action(int icon, String desc, int color, String tag, View.OnClickListener l) {
            ImageButton b = new ImageButton(MessageRequestsActivity.this);
            b.setImageDrawable(Icons.get(MessageRequestsActivity.this, icon, color, 22));
            b.setBackgroundResource(R.drawable.row_bg);
            b.setContentDescription(desc);
            b.setTag(tag);
            b.setFocusable(false);
            b.setOnClickListener(l);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(44), dp(44));
            lp.leftMargin = dp(4);
            b.setLayoutParams(lp);
            return b;
        }
    }
}
