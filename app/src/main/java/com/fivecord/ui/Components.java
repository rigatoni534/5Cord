package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Attachment;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Message;
import com.fivecord.model.Role;
import com.fivecord.model.User;
import com.fivecord.net.ApiException;
import com.fivecord.net.Api;
import com.fivecord.util.Icons;
import com.fivecord.util.LinkTouch;
import com.fivecord.util.Markdown;
import com.fivecord.util.Palette;
import com.fivecord.util.Snowflake;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Bot message components: buttons, select menus and the Components V2 layout blocks (text,
 * sections, containers, media galleries, separators), plus the interactions they send and the
 * modals (forms) bots answer with. Every interaction is a tap by the user.
 */
public final class Components {
    static final int ROW = 1, BUTTON = 2, STRING_SELECT = 3, TEXT_INPUT = 4, USER_SELECT = 5, ROLE_SELECT = 6,
            MENTIONABLE_SELECT = 7, CHANNEL_SELECT = 8, SECTION = 9, TEXT = 10, THUMBNAIL = 11, GALLERY = 12,
            FILE = 13, SEPARATOR = 14, CONTAINER = 17, LABEL = 18;

    private final Activity act;
    private final App app;
    private final Markdown md;
    private final float density;
    String guildId;

    Components(Activity act, Markdown md) {
        this.act = act;
        this.app = App.get(act);
        this.md = md;
        this.density = act.getResources().getDisplayMetrics().density;
    }

    private int dp(float v) { return (int) (v * density); }

    /** Adds the message's components (and the ephemeral / "thinking" notes) under its content. */
    void render(final Message m, LinearLayout into, int maxW) {
        if ((m.flags & Message.FLAG_LOADING) != 0 && (m.content == null || m.content.isEmpty())) {
            TextView t = small((m.author != null ? m.author.displayName() : "The app") + " is thinking…", Palette.get().textMuted);
            t.setTypeface(null, android.graphics.Typeface.ITALIC);
            into.addView(t);
        }
        if (m.components != null) {
            boolean live = act instanceof ChatActivity && !m.pending;
            for (int i = 0; i < m.components.length(); i++) {
                View v = block(m, m.components.optJSONObject(i), maxW, live);
                if (v != null) into.addView(v);
            }
        }
        if (m.isEphemeral()) into.addView(ephemeralNote(m));
    }

    private View ephemeralNote(final Message m) {
        TextView t = small("", Palette.get().textMuted);
        android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder("Only you can see this · ");
        int s = sb.length();
        sb.append("Dismiss message");
        sb.setSpan(new android.text.style.ForegroundColorSpan(Palette.get().link), s, sb.length(), 0);
        t.setText(sb);
        Icons.left(t, R.drawable.mi_visibility_off, Palette.get().textMuted, 16);
        t.setTag("dismiss_" + m.id);
        t.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { app.store.messageDelete(m.channelId, m.id); }
        });
        return t;
    }

    // ---- layout ---------------------------------------------------------------------------

    private View block(Message m, JSONObject c, int maxW, boolean live) {
        if (c == null) return null;
        switch (c.optInt("type")) {
            case ROW: {
                JSONArray kids = c.optJSONArray("components");
                if (kids == null || kids.length() == 0) return null;
                JSONObject first = kids.optJSONObject(0);
                int ft = first != null ? first.optInt("type") : 0;
                if (ft != BUTTON) return select(m, first, live);
                FlowLayout row = new FlowLayout(act);
                for (int i = 0; i < kids.length(); i++) {
                    View b = button(m, kids.optJSONObject(i), live);
                    if (b != null) row.addView(b);
                }
                row.setLayoutParams(topMargin(4));
                return row;
            }
            case BUTTON: return button(m, c, live);
            case STRING_SELECT: case USER_SELECT: case ROLE_SELECT: case MENTIONABLE_SELECT: case CHANNEL_SELECT:
                return select(m, c, live);
            case TEXT: {
                TextView t = new TextView(act);
                t.setText(md.render(c.optString("content", ""), guildId));
                t.setTextColor(Palette.get().text);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                t.setOnTouchListener(LinkTouch.INSTANCE);
                t.setLayoutParams(topMargin(2));
                com.fivecord.util.EmojiSpan.bind(t, app.images);
                return t;
            }
            case SECTION: {
                LinearLayout row = new LinearLayout(act);
                row.setLayoutParams(topMargin(2));
                LinearLayout col = new LinearLayout(act);
                col.setOrientation(LinearLayout.VERTICAL);
                JSONArray kids = c.optJSONArray("components");
                if (kids != null) for (int i = 0; i < kids.length(); i++) {
                    View v = block(m, kids.optJSONObject(i), maxW - dp(90), live);
                    if (v != null) col.addView(v);
                }
                row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
                View acc = block(m, c.optJSONObject("accessory"), dp(80), live);
                if (acc != null) {
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    lp.leftMargin = dp(8);
                    lp.gravity = Gravity.CENTER_VERTICAL;
                    acc.setLayoutParams(lp);
                    row.addView(acc);
                }
                return row;
            }
            case THUMBNAIL: {
                String url = mediaUrl(m, c.optJSONObject("media"));
                if (url == null) return null;
                return image(url, dp(80), dp(80), true);
            }
            case GALLERY: {
                JSONArray items = c.optJSONArray("items");
                if (items == null || items.length() == 0) return null;
                FlowLayout grid = new FlowLayout(act);
                grid.setLayoutParams(topMargin(4));
                int n = items.length();
                int side = n == 1 ? Math.min(maxW, dp(300)) : (Math.min(maxW, dp(300)) - dp(4)) / 2;
                for (int i = 0; i < n; i++) {
                    JSONObject it = items.optJSONObject(i);
                    String url = it != null ? mediaUrl(m, it.optJSONObject("media")) : null;
                    if (url != null) grid.addView(image(url, side, n == 1 ? side * 3 / 4 : side, false));
                }
                return grid;
            }
            case FILE: {
                Attachment a = attachmentFor(m, c.optJSONObject("file"));
                if (a == null) return null;
                TextView t = small(a.filename + (a.size > 0 ? "  (" + MessageExtras.size(a.size) + ")" : ""), Palette.get().link);
                t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                Icons.left(t, R.drawable.mi_insert_drive_file, Palette.get().textMuted, 22);
                final String url = a.url;
                t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { LinkTouch.open(act, url); } });
                return t;
            }
            case SEPARATOR: {
                boolean line = c.optBoolean("divider", true);
                int gap = c.optInt("spacing", 1) == 2 ? 12 : 6;
                View v = new View(act);
                v.setBackgroundColor(line ? Palette.alpha(Palette.get().textMuted, 0x40) : 0);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, line ? Math.max(1, dp(1)) : 0);
                lp.topMargin = lp.bottomMargin = dp(gap);
                v.setLayoutParams(lp);
                return v;
            }
            case CONTAINER: {
                LinearLayout box = new LinearLayout(act);
                box.setLayoutParams(topMargin(4));
                int accent = c.has("accent_color") && !c.isNull("accent_color") ? 0xFF000000 | c.optInt("accent_color") : 0;
                if (accent != 0) {
                    View bar = new View(act);
                    bar.setBackgroundColor(accent);
                    box.addView(bar, new LinearLayout.LayoutParams(dp(4), ViewGroup.LayoutParams.MATCH_PARENT));
                }
                LinearLayout col = new LinearLayout(act);
                col.setOrientation(LinearLayout.VERTICAL);
                col.setBackground(Palette.drawable(R.drawable.embed_bg));
                col.setPadding(dp(12), dp(8), dp(12), dp(10));
                JSONArray kids = c.optJSONArray("components");
                if (kids != null) for (int i = 0; i < kids.length(); i++) {
                    View v = block(m, kids.optJSONObject(i), maxW - dp(28), live);
                    if (v != null) col.addView(v);
                }
                box.addView(col, new LinearLayout.LayoutParams(Math.min(maxW, dp(420)), ViewGroup.LayoutParams.WRAP_CONTENT));
                return box;
            }
            default: return null;
        }
    }

    private LinearLayout.LayoutParams topMargin(int t) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(t);
        return lp;
    }

    private TextView small(CharSequence s, int color) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(0, dp(4), 0, dp(2));
        return t;
    }

    /** "attachment://name.png" points into the message's files; anything else is a URL. */
    private static String mediaUrl(Message m, JSONObject media) {
        if (media == null) return null;
        String u = User.str(media, "proxy_url");
        if (u == null) u = User.str(media, "url");
        if (u != null && u.startsWith("attachment://")) {
            Attachment a = byName(m, u.substring("attachment://".length()));
            return a != null ? a.url : null;
        }
        return u;
    }

    private static Attachment attachmentFor(Message m, JSONObject file) {
        if (file == null) return null;
        String u = User.str(file, "url");
        if (u != null && u.startsWith("attachment://")) return byName(m, u.substring("attachment://".length()));
        return null;
    }

    private static Attachment byName(Message m, String name) {
        for (Attachment a : m.attachments) if (name.equals(a.filename)) return a;
        return null;
    }

    private View image(final String url, int w, int h, boolean crop) {
        ImageView iv = new ImageView(act);
        iv.setScaleType(crop ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER);
        iv.setBackgroundColor(Palette.get().bgDarker);
        iv.setLayoutParams(new ViewGroup.LayoutParams(w, h));
        String sized = url.contains("discordapp") ? url + (url.contains("?") ? "&" : "?") + "width=" + w + "&height=" + h : url;
        app.images.load(iv, sized, w, h, false);
        iv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { ImageActivity.open(act, url, url, "image"); }
        });
        return iv;
    }

    // ---- buttons ---------------------------------------------------------------------------

    private View button(final Message m, final JSONObject c, boolean live) {
        if (c == null || c.optInt("type") != BUTTON) return null;
        final int style = c.optInt("style", 2);
        if (style == 6) return null; // premium (SKU) buttons: purchases aren't something 5Cord does
        final TextView b = new TextView(act);
        String label = c.optString("label", "");
        JSONObject em = c.optJSONObject("emoji");
        String uni = em != null && em.optString("id", "").isEmpty() ? em.optString("name", "") : "";
        b.setText((uni + " " + label).trim());
        b.setTextColor(style == 2 || style == 5 ? Palette.get().textBright : 0xFFFFFFFF);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(36));
        b.setMinWidth(dp(56));
        b.setPadding(dp(14), dp(6), dp(14), dp(6));
        int bg = style == 1 ? Palette.get().accent : style == 3 ? 0xFF248046 : style == 4 ? 0xFFDA373C
                : Palette.isLight(Palette.get().bg) ? 0xFFD4D7DC : 0xFF4E5058;
        b.setBackground(pressable(bg));
        if (em != null && !em.optString("id", "").isEmpty()) {
            final String url = "https://cdn.discordapp.com/emojis/" + em.optString("id") + ".png?size=48";
            app.images.get(url, dp(20), dp(20), new com.fivecord.util.ImageLoader.Got() {
                @Override public void got(android.graphics.Bitmap bm) {
                    android.graphics.drawable.BitmapDrawable d = new android.graphics.drawable.BitmapDrawable(act.getResources(), bm);
                    d.setBounds(0, 0, dp(20), dp(20));
                    b.setCompoundDrawables(d, null, b.getCompoundDrawables()[2], null);
                    b.setCompoundDrawablePadding(dp(6));
                }
            });
        }
        if (style == 5) {
            b.setCompoundDrawables(null, null, Icons.get(act, R.drawable.mi_exit_to_app, Palette.get().textMuted, 16), null);
            b.setCompoundDrawablePadding(dp(6));
        }
        boolean disabled = c.optBoolean("disabled", false) || !live;
        b.setEnabled(!disabled);
        b.setAlpha(disabled ? 0.5f : 1f);
        String cid = User.str(c, "custom_id");
        b.setTag(cid != null ? "button_" + cid : "button_link");
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (style == 5) { LinkTouch.open(act, c.optString("url")); return; }
                try {
                    JSONObject data = new JSONObject();
                    data.put("component_type", BUTTON);
                    data.put("custom_id", c.optString("custom_id"));
                    componentInteraction(m, data, b);
                } catch (Exception ignored) {}
            }
        });
        return b;
    }

    private GradientDrawable round(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(4));
        g.setColor(color);
        return g;
    }

    private StateListDrawable pressable(int color) {
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, round(Palette.darken(color, 0.18f)));
        s.addState(new int[0], round(color));
        return s;
    }

    // ---- select menus ------------------------------------------------------------------------

    private static final class Opt {
        String value, label, description;
        boolean picked;
    }

    private View select(final Message m, final JSONObject c, boolean live) {
        if (c == null) return null;
        final int type = c.optInt("type");
        final TextView box = new TextView(act);
        String ph = User.str(c, "placeholder");
        box.setText(ph != null ? ph : "Make a selection");
        box.setTextColor(Palette.get().textMuted);
        box.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        box.setMinHeight(dp(42));
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setPadding(dp(12), dp(6), dp(10), dp(6));
        GradientDrawable g = round(Palette.get().bgDarker);
        g.setStroke(Math.max(1, dp(1)), Palette.alpha(Palette.get().textMuted, 0x50));
        box.setBackground(g);
        box.setCompoundDrawables(null, null, Icons.get(act, R.drawable.mi_expand_more, Palette.get().textMuted, 22), null);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Math.min(dp(400), act.getResources().getDisplayMetrics().widthPixels - dp(90)),
                ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(4);
        box.setLayoutParams(lp);
        boolean disabled = c.optBoolean("disabled", false) || !live;
        box.setEnabled(!disabled);
        box.setAlpha(disabled ? 0.5f : 1f);
        box.setTag("select_" + c.optString("custom_id"));
        box.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pick(m, c, type, box); }
        });
        return box;
    }

    /** The choices of a select menu: its own options, or (user/role/channel menus) what 5Cord knows. */
    private List<Opt> options(Message m, JSONObject c, int type) {
        List<Opt> out = new ArrayList<>();
        if (type == STRING_SELECT) {
            JSONArray a = c.optJSONArray("options");
            if (a != null) for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.optJSONObject(i);
                if (o == null) continue;
                Opt x = new Opt();
                x.value = o.optString("value");
                JSONObject em = o.optJSONObject("emoji");
                String uni = em != null && em.optString("id", "").isEmpty() ? em.optString("name", "") + " " : "";
                x.label = uni + o.optString("label", x.value);
                x.description = User.str(o, "description");
                x.picked = o.optBoolean("default", false);
                out.add(x);
            }
            return out;
        }
        Store store = app.store;
        Guild g = store.guild(guildId);
        if ((type == USER_SELECT || type == MENTIONABLE_SELECT)) {
            List<User> users = new ArrayList<>();
            if (g != null) users.addAll(store.searchMembers(g.id, "", 50));
            else {
                Channel ch = store.channel(m.channelId);
                if (ch != null) users.addAll(ch.recipients);
            }
            if (store.me != null && !users.contains(store.me)) users.add(0, store.me);
            for (User u : users) {
                Opt x = new Opt();
                x.value = u.id;
                x.label = "@" + store.displayName(guildId, u, null);
                x.description = u.username;
                out.add(x);
            }
        }
        if ((type == ROLE_SELECT || type == MENTIONABLE_SELECT) && g != null) {
            List<Role> roles = new ArrayList<>(g.roles.values());
            java.util.Collections.sort(roles, new java.util.Comparator<Role>() {
                @Override public int compare(Role a, Role b) { return b.position - a.position; }
            });
            for (Role r : roles) {
                if (r.id.equals(g.id)) continue; // @everyone
                Opt x = new Opt();
                x.value = r.id;
                x.label = "@" + r.name;
                out.add(x);
            }
        }
        if (type == CHANNEL_SELECT && g != null) {
            for (Channel ch : store.channelRows(g)) {
                if (ch.type == Channel.GUILD_CATEGORY) continue;
                Opt x = new Opt();
                x.value = ch.id;
                x.label = "#" + ch.name;
                out.add(x);
            }
        }
        return out;
    }

    private void pick(final Message m, final JSONObject c, final int type, final View anchor) {
        final List<Opt> opts = options(m, c, type);
        if (opts.isEmpty()) {
            Toast.makeText(act, "Nothing to pick from yet", Toast.LENGTH_SHORT).show();
            return;
        }
        final int min = c.optInt("min_values", 1), max = Math.min(c.optInt("max_values", 1), opts.size());
        String[] labels = new String[opts.size()];
        for (int i = 0; i < opts.size(); i++) {
            Opt o = opts.get(i);
            labels[i] = o.description != null ? o.label + "\n" + o.description : o.label;
        }
        AlertDialog.Builder ab = new AlertDialog.Builder(act);
        String ph = User.str(c, "placeholder");
        ab.setTitle(ph != null ? ph : "Make a selection");
        if (max <= 1) {
            ab.setItems(labels, new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int which) {
                    List<String> v = new ArrayList<>();
                    v.add(opts.get(which).value);
                    sendSelect(m, c, type, v, anchor);
                }
            });
            if (min == 0) ab.setNeutralButton("Clear", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) { sendSelect(m, c, type, new ArrayList<String>(), anchor); }
            });
        } else {
            final boolean[] checked = new boolean[opts.size()];
            for (int i = 0; i < checked.length; i++) checked[i] = opts.get(i).picked;
            ab.setMultiChoiceItems(labels, checked, new DialogInterface.OnMultiChoiceClickListener() {
                @Override public void onClick(DialogInterface d, int which, boolean on) { checked[which] = on; }
            });
            ab.setPositiveButton("Done", new DialogInterface.OnClickListener() {
                @Override public void onClick(DialogInterface d, int w) {
                    List<String> v = new ArrayList<>();
                    for (int i = 0; i < checked.length; i++) if (checked[i]) v.add(opts.get(i).value);
                    if (v.size() < min || v.size() > max) {
                        Toast.makeText(act, min == max ? "Pick " + min : "Pick " + min + " to " + max, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    sendSelect(m, c, type, v, anchor);
                }
            });
            ab.setNegativeButton(android.R.string.cancel, null);
        }
        lastDialog = ab.show();
    }

    /** Test hook: the last select menu or modal shown. */
    public static AlertDialog lastDialog;

    private void sendSelect(Message m, JSONObject c, int type, List<String> values, View anchor) {
        try {
            JSONObject data = new JSONObject();
            data.put("component_type", type);
            data.put("custom_id", c.optString("custom_id"));
            data.put("type", type);
            data.put("values", new JSONArray(values));
            componentInteraction(m, data, anchor);
        } catch (Exception ignored) {}
    }

    // ---- interactions ----------------------------------------------------------------------

    /** Interactions waiting for INTERACTION_SUCCESS / FAILURE, by nonce. */
    private static final Map<String, View> pending = new HashMap<>();
    private static final Handler main = new Handler(Looper.getMainLooper());

    private void componentInteraction(Message m, JSONObject data, View busy) throws Exception {
        JSONObject p = new JSONObject();
        p.put("type", 3);
        p.put("message_flags", m.flags);
        p.put("message_id", m.id);
        p.put("data", data);
        String app_ = m.applicationId != null ? m.applicationId : m.author != null ? m.author.id : null;
        send(act, p, app_, m.channelId, busy);
    }

    /** POSTs an interaction (multipart with payload_json, as Discord's own clients do). */
    static String send(final Activity act, JSONObject p, String applicationId, String channelId, final View busy) throws Exception {
        return send(act, p, applicationId, channelId, busy, new ArrayList<Api.Part>());
    }

    /** Sends an interaction (with files for attachment options); returns its nonce, or null if not sent. */
    static String send(final Activity act, JSONObject p, String applicationId, String channelId, final View busy, List<Api.Part> parts) throws Exception {
        App app = App.get(act);
        String session = app.gateway.sessionId();
        if (session == null && App.gatewayDisabledForTests) session = "test-session";
        if (session == null) {
            Toast.makeText(act, "Still connecting, try again in a moment", Toast.LENGTH_SHORT).show();
            return null;
        }
        Channel ch = app.store.channel(channelId);
        final String nonce = Snowflake.now();
        p.put("nonce", nonce);
        p.put("application_id", applicationId);
        p.put("channel_id", channelId);
        if (ch != null && ch.guildId != null) p.put("guild_id", ch.guildId);
        p.put("session_id", session);
        if (busy != null) {
            busy.setEnabled(false);
            busy.setAlpha(0.5f);
            pending.put(nonce, busy);
            main.postDelayed(new Runnable() { @Override public void run() { done(nonce); } }, 15000);
        }
        final boolean quiet = p.optInt("type") == 4;   // autocomplete: failures just show no suggestions
        app.api.upload("/interactions", p, parts, new Api.Callback() {
            @Override public void onResult(String body) {}
            @Override public void onError(ApiException e) {
                done(nonce);
                if (!quiet) Toast.makeText(act, "That didn't work: " + e.userMessage(), Toast.LENGTH_LONG).show();
            }
        });
        return nonce;
    }

    private static void done(String nonce) {
        View v = pending.remove(nonce);
        if (v != null) { v.setEnabled(true); v.setAlpha(1f); }
    }

    /** Gateway INTERACTION_SUCCESS / INTERACTION_FAILURE / INTERACTION_MODAL_CREATE, on the main thread. */
    static void onEvent(Activity act, String event, JSONObject d) {
        String nonce = User.str(d, "nonce");
        if ("INTERACTION_FAILURE".equals(event)) {
            boolean mine = nonce != null && pending.containsKey(nonce);
            if (nonce != null) done(nonce);
            if (act != null && mine) Toast.makeText(act, "This interaction failed", Toast.LENGTH_SHORT).show();
        } else if ("INTERACTION_SUCCESS".equals(event)) {
            if (nonce != null) done(nonce);
        } else if ("APPLICATION_COMMAND_AUTOCOMPLETE_RESPONSE".equals(event)) {
            SlashCommands.onAutocomplete(d);
        } else if ("INTERACTION_MODAL_CREATE".equals(event)) {
            if (nonce != null) done(nonce);
            if (act != null) modal(act, d);
        }
    }

    // ---- modals -----------------------------------------------------------------------------

    /** A bot's form: text inputs (short or paragraph). Submitting sends a modal interaction. */
    static void modal(final Activity act, final JSONObject d) {
        final float dn = act.getResources().getDisplayMetrics().density;
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (20 * dn), (int) (8 * dn), (int) (20 * dn), 0);
        final List<JSONObject> inputs = new ArrayList<>();
        final List<EditText> fields = new ArrayList<>();
        JSONArray rows = d.optJSONArray("components");
        if (rows != null) for (int i = 0; i < rows.length(); i++) {
            JSONObject r = rows.optJSONObject(i);
            if (r == null) continue;
            String labelText = null;
            JSONObject in = null;
            if (r.optInt("type") == LABEL) {
                labelText = User.str(r, "label");
                in = r.optJSONObject("component");
            } else if (r.optInt("type") == ROW) {
                JSONArray k = r.optJSONArray("components");
                in = k != null ? k.optJSONObject(0) : null;
            } else if (r.optInt("type") == TEXT) {
                TextView t = new TextView(act);
                t.setText(r.optString("content"));
                t.setTextColor(Palette.get().text);
                col.addView(t);
                continue;
            }
            if (in == null || in.optInt("type") != TEXT_INPUT) continue;
            if (labelText == null) labelText = in.optString("label", "");
            TextView l = new TextView(act);
            l.setText(labelText.toUpperCase(java.util.Locale.ROOT) + (in.optBoolean("required", true) ? " *" : ""));
            l.setTextColor(Palette.get().textMuted);
            l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            l.setPadding(0, (int) (10 * dn), 0, 0);
            col.addView(l);
            EditText e = new EditText(act);
            e.setText(in.optString("value", ""));
            String ph = User.str(in, "placeholder");
            if (ph != null) e.setHint(ph);
            boolean para = in.optInt("style", 1) == 2;
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | (para ? InputType.TYPE_TEXT_FLAG_MULTI_LINE : 0));
            if (para) e.setMinLines(3);
            int maxLen = in.optInt("max_length", 4000);
            e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(maxLen)});
            e.setTag("modal_" + in.optString("custom_id"));
            col.addView(e);
            inputs.add(in);
            fields.add(e);
        }
        ScrollView sv = new ScrollView(act);
        sv.addView(col);
        final AlertDialog dlg = new AlertDialog.Builder(act)
                .setTitle(d.optString("title", "Form"))
                .setView(sv)
                .setPositiveButton("Submit", null)
                .setNegativeButton(android.R.string.cancel, null)
                .create();
        dlg.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface x) {
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try {
                            JSONArray out = new JSONArray();
                            for (int i = 0; i < inputs.size(); i++) {
                                JSONObject in = inputs.get(i);
                                String val = fields.get(i).getText().toString();
                                int minLen = in.optInt("min_length", 0);
                                if ((in.optBoolean("required", true) && val.trim().isEmpty()) || val.length() < minLen) {
                                    fields.get(i).setError(minLen > 0 ? "At least " + minLen + " characters" : "Required");
                                    return;
                                }
                                JSONObject ti = new JSONObject();
                                ti.put("type", TEXT_INPUT);
                                ti.put("custom_id", in.optString("custom_id"));
                                ti.put("value", val);
                                out.put(new JSONObject().put("type", ROW).put("components", new JSONArray().put(ti)));
                            }
                            JSONObject data = new JSONObject();
                            data.put("id", d.optString("id"));
                            data.put("custom_id", d.optString("custom_id"));
                            data.put("components", out);
                            JSONObject p = new JSONObject();
                            p.put("type", 5);
                            p.put("data", data);
                            JSONObject ap = d.optJSONObject("application");
                            send(act, p, ap != null ? ap.optString("id") : User.str(d, "application_id"), d.optString("channel_id"), null);
                            dlg.dismiss();
                        } catch (Exception ignored) {}
                    }
                });
            }
        });
        dlg.show();
        lastDialog = dlg;
    }
}
