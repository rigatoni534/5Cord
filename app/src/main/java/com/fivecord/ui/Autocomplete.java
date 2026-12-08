package com.fivecord.ui;

import android.app.Activity;
import android.os.Handler;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Emoji;
import com.fivecord.model.Guild;
import com.fivecord.model.Message;
import com.fivecord.model.Role;
import com.fivecord.model.User;
import com.fivecord.util.EmojiData;
import com.fivecord.util.Perms;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Suggestions above the message box while typing @mentions, #channels and :emoji:.
 * Picked mentions are shown as readable "@Name" text and turned into &lt;@id&gt; on send.
 */
final class Autocomplete implements TextWatcher {
    interface Source { List<Message> loadedMessages(); }

    private static final int MAX = 12;

    private final Activity act;
    private final App app;
    private final Store store;
    private final EditText input;
    private final ListView list;
    private final String guildId, channelId;
    private final Source source;
    private final Map<String, Emoji> pickedEmoji;
    /** "@Name" / "#name" as typed → what Discord needs. */
    private final Map<String, String> mentions = new HashMap<>();
    private final List<Object> items = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private final Handler handler = new Handler();
    private final Set<String> asked = new HashSet<>();
    private final float density;
    private int tokenStart = -1;
    private char trigger;
    private String query = "";
    private boolean inserting;

    private static final class Special {
        final String text, hint;
        Special(String text, String hint) { this.text = text; this.hint = hint; }
    }

    Autocomplete(Activity act, EditText input, ListView list, String guildId, String channelId,
                 Map<String, Emoji> pickedEmoji, Source source) {
        this.act = act;
        this.app = App.get(act);
        this.store = app.store;
        this.input = input;
        this.list = list;
        this.guildId = guildId;
        this.channelId = channelId;
        this.pickedEmoji = pickedEmoji;
        this.source = source;
        this.density = act.getResources().getDisplayMetrics().density;
        list.setAdapter(adapter);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { pick(items.get(pos)); }
        });
        input.addTextChangedListener(this);
    }

    // ---- TextWatcher ---------------------------------------------------------------

    @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
    @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
    @Override public void afterTextChanged(Editable s) {
        if (inserting) return;
        // run after the cursor has moved (setText puts it at 0 first)
        handler.removeCallbacks(deferred);
        handler.post(deferred);
    }

    private final Runnable deferred = new Runnable() { @Override public void run() { refresh(); } };

    /** Re-run the lookup (e.g. after member search results arrive). */
    void refresh() {
        int cur = input.getSelectionEnd();
        String text = input.getText().toString();
        if (cur < 0 || cur > text.length()) cur = text.length();
        tokenStart = -1;
        if (text.startsWith("/") && cur > 0 && !text.substring(0, cur).matches("(?s).*\\s.*")) {
            // slash commands: "/name" at the very start of the message
            items.clear();
            List<SlashCommands.Cmd> cmds = SlashCommands.get(act, guildId, channelId, deferred);
            if (cmds == null) { items.add(new Special("Loading commands…", "")); }
            else items.addAll(SlashCommands.match(cmds, text.substring(1, cur), MAX));
            if (items.isEmpty()) { hide(); return; }
            tokenStart = 0;
            trigger = '/';
            show();
            return;
        }
        for (int i = cur - 1; i >= 0 && cur - i <= 33; i--) {
            char c = text.charAt(i);
            if (c == '@' || c == '#' || c == ':') {
                if (i == 0 || Character.isWhitespace(text.charAt(i - 1))) {
                    tokenStart = i;
                    trigger = c;
                }
                break;
            }
            if (Character.isWhitespace(c)) break;
        }
        if (tokenStart < 0) { hide(); return; }
        query = text.substring(tokenStart + 1, cur);
        if (trigger == ':' && query.length() < 2) { hide(); return; }
        items.clear();
        if (trigger == '@') mentionsFor(query.toLowerCase(Locale.ROOT));
        else if (trigger == '#') channelsFor(query.toLowerCase(Locale.ROOT));
        else emojiFor(query.toLowerCase(Locale.ROOT));
        if (items.isEmpty()) { hide(); return; }
        show();
    }

    private void show() {
        adapter.notifyDataSetChanged();
        ViewGroup.LayoutParams lp = list.getLayoutParams();
        lp.height = (int) (Math.min(items.size(), 4) * 44 * density + Math.min(items.size(), 4));
        list.setLayoutParams(lp);
        list.setVisibility(View.VISIBLE);
        list.setSelection(0);
    }

    void hide() {
        if (list.getVisibility() != View.GONE) list.setVisibility(View.GONE);
        items.clear();
        adapter.notifyDataSetChanged();
    }

    boolean isShowing() { return list.getVisibility() == View.VISIBLE; }

    // ---- sources -------------------------------------------------------------------

    private void mentionsFor(String q) {
        Set<String> seen = new HashSet<>();
        Channel c = store.channel(channelId);
        if (guildId == null) {
            if (c != null) for (User u : c.recipients) addUser(u, q, seen);
            if (store.me != null) addUser(store.me, q, seen);
            return;
        }
        // people who spoke recently in this channel come first
        List<Message> msgs = source.loadedMessages();
        for (int i = msgs.size() - 1; i >= 0 && items.size() < MAX; i--) addUser(msgs.get(i).author, q, seen);
        Store.MemberList ml = store.memberList(guildId);
        if (ml != null) for (Store.ListItem it : ml.items) {
            if (items.size() >= MAX) break;
            if (it != null && it.user != null) addUser(it.user, q, seen);
        }
        for (User u : store.searchMembers(guildId, q, MAX)) addUser(u, q, seen);
        Guild g = store.guild(guildId);
        if (g != null) {
            List<Role> roles = new ArrayList<>(g.roles.values());
            Collections.sort(roles, new Comparator<Role>() {
                @Override public int compare(Role a, Role b) { return b.position - a.position; }
            });
            boolean everyone = c == null || c.myPerms == -1 || Perms.has(c.myPerms, Perms.MENTION_EVERYONE);
            for (Role r : roles) {
                if (items.size() >= MAX) break;
                if (r.id.equals(guildId) || !(r.mentionable || everyone)) continue;
                if (r.name.toLowerCase(Locale.ROOT).startsWith(q)) items.add(r);
            }
            if ("everyone".startsWith(q)) items.add(new Special("@everyone", "Notify everyone who can see this channel"));
            if ("here".startsWith(q)) items.add(new Special("@here", "Notify everyone online"));
        }
        // ask the gateway for members we haven't seen; debounced, once per query
        if (q.length() >= 1 && !asked.contains(q) && items.size() < 5) {
            handler.removeCallbacks(search);
            pendingSearch = q;
            handler.postDelayed(search, 500);
        }
    }

    private String pendingSearch;
    private final Runnable search = new Runnable() {
        @Override public void run() {
            if (pendingSearch == null || asked.size() > 50) return;
            asked.add(pendingSearch);
            app.gateway.searchMembers(guildId, pendingSearch);
        }
    };

    private void addUser(User u, String q, Set<String> seen) {
        if (u == null || items.size() >= MAX || seen.contains(u.id)) return;
        Store.Member mem = store.member(guildId, u.id);
        boolean ok = q.length() == 0
                || (mem != null && mem.nick != null && mem.nick.toLowerCase(Locale.ROOT).startsWith(q))
                || (u.globalName != null && u.globalName.toLowerCase(Locale.ROOT).startsWith(q))
                || (u.username != null && u.username.toLowerCase(Locale.ROOT).startsWith(q));
        if (!ok) return;
        seen.add(u.id);
        items.add(u);
    }

    private void channelsFor(String q) {
        if (guildId == null) return;
        Guild g = store.guild(guildId);
        if (g == null) return;
        List<Channel> starts = new ArrayList<>(), contains = new ArrayList<>();
        for (Channel c : g.channels) {
            if (!c.isText()) continue;
            if (c.myPerms != -1 && !Perms.has(c.myPerms, Perms.VIEW_CHANNEL)) continue;
            String n = c.name != null ? c.name.toLowerCase(Locale.ROOT) : "";
            if (n.startsWith(q)) starts.add(c); else if (q.length() > 0 && n.contains(q)) contains.add(c);
        }
        starts.addAll(contains);
        for (Channel c : starts) { if (items.size() >= MAX) break; items.add(c); }
    }

    private void emojiFor(String q) {
        // custom emoji first: this server's, then others when allowed
        List<Guild> guilds = new ArrayList<>(store.guilds);
        Guild here = guildId != null ? store.guild(guildId) : null;
        if (here != null) { guilds.remove(here); guilds.add(0, here); }
        for (Guild g : guilds) {
            for (Emoji e : g.emojis) {
                if (items.size() >= 6) break;
                if (e.name != null && e.name.toLowerCase(Locale.ROOT).startsWith(q) && store.canUse(e, guildId)) items.add(e);
            }
        }
        EmojiData data = EmojiData.peek();
        if (data == null) {
            final Activity a = act;
            new Thread(new Runnable() { @Override public void run() {
                EmojiData.get(a.getApplicationContext());
                a.runOnUiThread(new Runnable() { @Override public void run() { refresh(); } });
            }}, "emoji-load").start();
            return;
        }
        for (EmojiData.Entry e : data.search(q, MAX - items.size())) items.add(e);
    }

    // ---- picking -------------------------------------------------------------------

    private void pick(Object o) {
        if (o instanceof SlashCommands.Cmd) {
            inserting = true;
            input.setText("");
            inserting = false;
            hide();
            SlashCommands.open(act, (SlashCommands.Cmd) o, guildId, channelId);
            return;
        }
        if (trigger == '/') return; // "Loading commands…"
        String ins;
        if (o instanceof User) {
            User u = (User) o;
            String name = store.displayName(guildId, u, null);
            ins = "@" + name;
            mentions.put(ins, "<@" + u.id + ">");
        } else if (o instanceof Role) {
            Role r = (Role) o;
            ins = "@" + r.name;
            mentions.put(ins, "<@&" + r.id + ">");
        } else if (o instanceof Special) {
            ins = ((Special) o).text;
        } else if (o instanceof Channel) {
            Channel c = (Channel) o;
            ins = "#" + c.name;
            mentions.put(ins, "<#" + c.id + ">");
        } else if (o instanceof Emoji) {
            Emoji e = (Emoji) o;
            pickedEmoji.put(e.name, e);
            ins = ":" + e.name + ":";
        } else {
            ins = ((EmojiData.Entry) o).ch;
        }
        int end = input.getSelectionEnd();
        if (tokenStart < 0 || end < tokenStart) return;
        inserting = true;
        input.getText().replace(tokenStart, end, ins + " ");
        inserting = false;
        hide();
    }

    /** Turn picked "@Name" / "#name" text into real mentions, longest names first. */
    String convert(String text) {
        if (mentions.isEmpty()) return text;
        List<String> keys = new ArrayList<>(mentions.keySet());
        Collections.sort(keys, new Comparator<String>() {
            @Override public int compare(String a, String b) { return b.length() - a.length(); }
        });
        for (String k : keys) text = text.replace(k, mentions.get(k));
        return text;
    }

    void clearPicked() { mentions.clear(); }

    // ---- rows ----------------------------------------------------------------------

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int i) { return items.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) v = row();
            ImageView icon = (ImageView) v.findViewWithTag("icon");
            TextView glyph = (TextView) v.findViewWithTag("glyph");
            TextView name = (TextView) v.findViewWithTag("name");
            TextView hint = (TextView) v.findViewWithTag("hint");
            Object o = items.get(pos);
            icon.setVisibility(View.GONE);
            glyph.setVisibility(View.GONE);
            icon.setImageDrawable(null);
            hint.setText("");
            name.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
            int px = (int) (28 * density);
            if (o instanceof User) {
                User u = (User) o;
                icon.setVisibility(View.VISIBLE);
                app.images.load(icon, u.avatarOrDefault(64), px, px, true);
                name.setText(store.displayName(guildId, u, null));
                hint.setText(u.username);
            } else if (o instanceof Role) {
                Role r = (Role) o;
                glyph.setVisibility(View.VISIBLE);
                glyph.setText("@");
                name.setText(r.name);
                if (r.color != 0) name.setTextColor(0xFF000000 | r.color);
                hint.setText("Role");
            } else if (o instanceof Special) {
                glyph.setVisibility(View.VISIBLE);
                glyph.setText("@");
                name.setText(((Special) o).text);
                hint.setText(((Special) o).hint);
            } else if (o instanceof Channel) {
                glyph.setVisibility(View.VISIBLE);
                glyph.setText("#");
                name.setText(((Channel) o).name);
            } else if (o instanceof SlashCommands.Cmd) {
                SlashCommands.Cmd c = (SlashCommands.Cmd) o;
                glyph.setVisibility(View.VISIBLE);
                glyph.setText("/");
                name.setText(c.name);
                hint.setText(c.description != null && !c.description.isEmpty() ? c.description : c.appName != null ? c.appName : "");
            } else if (o instanceof Emoji) {
                Emoji e = (Emoji) o;
                icon.setVisibility(View.VISIBLE);
                app.images.loadAlpha(icon, e.url(64), px, px);
                name.setText(":" + e.name + ":");
                Guild g = store.guild(e.guildId);
                if (g != null) hint.setText(g.name);
            } else {
                EmojiData.Entry e = (EmojiData.Entry) o;
                glyph.setVisibility(View.VISIBLE);
                glyph.setText(e.ch);
                name.setText(":" + e.names[0] + ":");
            }
            return v;
        }

        private View row() {
            LinearLayout l = new LinearLayout(act);
            l.setOrientation(LinearLayout.HORIZONTAL);
            l.setGravity(Gravity.CENTER_VERTICAL);
            l.setMinimumHeight((int) (44 * density));
            int pad = (int) (12 * density);
            l.setPadding(pad, 0, pad, 0);
            l.setLayoutParams(new ListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (44 * density)));
            int s = (int) (28 * density);
            ImageView iv = new ImageView(act);
            iv.setTag("icon");
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            l.addView(iv, new LinearLayout.LayoutParams(s, s));
            TextView g = new TextView(act);
            g.setTag("glyph");
            g.setGravity(Gravity.CENTER);
            g.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
            g.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
            l.addView(g, new LinearLayout.LayoutParams(s, s));
            TextView n = new TextView(act);
            n.setTag("name");
            n.setSingleLine(true);
            n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            LinearLayout.LayoutParams nl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            nl.leftMargin = (int) (10 * density);
            l.addView(n, nl);
            TextView h = new TextView(act);
            h.setTag("hint");
            h.setSingleLine(true);
            h.setEllipsize(android.text.TextUtils.TruncateAt.END);
            h.setGravity(Gravity.RIGHT);
            h.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            h.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
            LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            hl.leftMargin = (int) (10 * density);
            l.addView(h, hl);
            return l;
        }
    }
}
