package com.fivecord.ui;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Role;
import com.fivecord.model.User;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.EmojiSpan;
import com.fivecord.util.LinkTouch;
import com.fivecord.util.Markdown;
import com.fivecord.util.Snowflake;
import com.fivecord.util.TimeFmt;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/** User profile bottom sheet: banner, avatar, names, pronouns, bio, roles, mutual servers. */
public final class ProfileSheet {
    private final Activity act;
    private final App app;
    private final Store store;
    private final User user;
    private final String guildId;
    private final float density;
    private Dialog dialog;
    /** Test hook: the dialog of the profile most recently shown. */
    public static volatile Dialog lastDialog;
    private View banner;
    private ImageView bannerImg;
    private TextView pronouns, bio, since;
    private LinearLayout mutualBox;
    private ImageView decoImg, effectImg;
    private FrameLayout topFrame;
    private ImageView avatarImg;
    private LinearLayout rolesBox, connections;
    private FlowLayout badges;
    private LinearLayout card;

    public static void show(Activity act, User u, String guildId) {
        if (u == null) return;
        new ProfileSheet(act, u, guildId).open();
    }

    private ProfileSheet(Activity act, User u, String guildId) {
        this.act = act;
        this.app = App.get(act);
        this.store = app.store;
        this.user = u;
        this.guildId = guildId;
        this.density = act.getResources().getDisplayMetrics().density;
    }

    private int dp(float v) { return (int) (v * density); }

    private void open() {
        dialog = new Dialog(act, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        ScrollView sv = new ScrollView(act);
        // the card, with the profile effect (Nitro) drawn over it; touches go through the effect
        FrameLayout frame = new FrameLayout(act);
        sv.addView(frame);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        frame.addView(col);
        effectImg = new ImageView(act);
        effectImg.setTag("profile_effect");
        effectImg.setAdjustViewBounds(true);
        effectImg.setScaleType(ImageView.ScaleType.FIT_START);
        effectImg.setVisibility(View.GONE);
        frame.addView(effectImg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP));
        card = col;

        FrameLayout top = new FrameLayout(act);
        banner = new View(act);
        banner.setBackgroundColor(com.fivecord.util.Palette.get().accent);
        top.addView(banner, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(100)));
        bannerImg = new ImageView(act);
        bannerImg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        top.addView(bannerImg, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(100)));
        FrameLayout avWrap = new FrameLayout(act);
        final ImageView av = new ImageView(act);
        avatarImg = av;
        av.setBackground(com.fivecord.util.Palette.drawable(R.drawable.guild_bg_selected));
        av.setPadding(dp(4), dp(4), dp(4), dp(4));
        avWrap.addView(av, new FrameLayout.LayoutParams(dp(88), dp(88)));
        View dot = new View(act);
        avWrap.addView(dot, new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.BOTTOM | Gravity.RIGHT));
        FrameLayout.LayoutParams alp = new FrameLayout.LayoutParams(dp(88), dp(88));
        alp.leftMargin = dp(16);
        alp.topMargin = dp(56);
        top.addView(avWrap, alp);
        // avatar decoration: a frame 1.2x the picture (80dp -> 96dp), centred on it
        decoImg = new ImageView(act);
        decoImg.setTag("avatar_decoration");
        decoImg.setVisibility(View.GONE);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(96), dp(96));
        dlp.leftMargin = dp(12);
        dlp.topMargin = dp(52);
        top.addView(decoImg, dlp);
        topFrame = top;
        showDecoration(user.decoration);
        col.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(148)));
        app.images.load(av, user.avatarOrDefault(256), dp(80), dp(80), true);
        boolean isMe = store.me != null && store.me.id.equals(user.id);
        MembersActivity.styleDot(dot, store.presence(user.id), com.fivecord.util.Palette.c(R.color.bg_dark));

        LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(8), dp(16), dp(16));
        col.addView(body);

        String nick = null;
        Store.Member mem = guildId != null ? store.member(guildId, user.id) : null;
        if (mem != null) nick = mem.nick;
        body.addView(text(nick != null ? nick : user.displayName(), 22, com.fivecord.util.Palette.get().textBright, true));
        String handle = user.username + (user.discriminator != null && !"0".equals(user.discriminator) ? "#" + user.discriminator : "");
        String fnick = User.friendNicks.get(user.id);
        body.addView(text(handle + (user.bot ? "  [BOT]" : "") + (fnick != null && !isMe ? "  ·  you call them " + fnick : ""), 15, com.fivecord.util.Palette.get().subtle, false));
        // badges: 5Cord's own first, then Discord's once the profile loads
        badges = new FlowLayout(act);
        badges.setTag("profile_badges");
        badges.setPadding(0, dp(6), 0, 0);
        for (ClientBadges.Badge cb : ClientBadges.of(user)) {
            ImageView iv = new ImageView(act);
            iv.setImageResource(cb.icon);
            badge(iv, cb.name, null);
        }
        body.addView(badges);
        pronouns = text("", 14, com.fivecord.util.Palette.get().subtle, false);
        pronouns.setVisibility(View.GONE);
        body.addView(pronouns);
        String act1 = store.activity(user.id);
        if (act1 != null) {
            TextView a = text(act1, 14, com.fivecord.util.Palette.get().text, false);
            a.setPadding(0, dp(6), 0, 0);
            body.addView(a);
        }

        body.addView(section("About me"));
        bio = text("", 15, com.fivecord.util.Palette.c(R.color.text), false);
        bio.setOnTouchListener(LinkTouch.INSTANCE);
        body.addView(bio);
        body.addView(section("Member since"));
        since = text("Discord: " + TimeFmt.stamp(act, Snowflake.time(user.id), 'd'), 14, com.fivecord.util.Palette.get().text, false);
        body.addView(since);
        rolesBox = new LinearLayout(act);
        rolesBox.setOrientation(LinearLayout.VERTICAL);
        body.addView(rolesBox);
        mutualBox = new LinearLayout(act);
        mutualBox.setOrientation(LinearLayout.VERTICAL);
        mutualBox.setTag("profile_mutuals");
        body.addView(mutualBox);
        connections = new LinearLayout(act);
        connections.setOrientation(LinearLayout.VERTICAL);
        connections.setTag("profile_connections");
        body.addView(connections);
        showRoles(mem != null ? mem.roles : null);

        LinearLayout buttons = new LinearLayout(act);
        buttons.setPadding(0, dp(16), 0, 0);
        if (isMe) {
            Button edit = button("Edit profile");
            edit.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                dialog.dismiss();
                act.startActivity(new Intent(act, EditProfileActivity.class).putExtra("guild_id", guildId));
            }});
            buttons.addView(edit, new LinearLayout.LayoutParams(0, dp(48), 1));
        } else if (!user.bot || true) {
            Button msg = button("Message");
            msg.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openDm(); } });
            buttons.addView(msg, new LinearLayout.LayoutParams(0, dp(48), 1));
            Store.Relationship rel = store.relationship(user.id);
            int rt = rel != null ? rel.type : 0;
            if (!user.bot && rt != Store.Relationship.FRIEND && rt != Store.Relationship.BLOCKED) {
                final Button fr = button(rt == Store.Relationship.INCOMING ? "Accept request" : rt == Store.Relationship.OUTGOING ? "Request sent" : "Add friend");
                fr.setEnabled(rt != Store.Relationship.OUTGOING);
                fr.setBackgroundColor(rt == Store.Relationship.OUTGOING ? com.fivecord.util.Palette.get().secondary : com.fivecord.util.Palette.get().success);
                final String done = rt == Store.Relationship.INCOMING ? "Friends" : "Request sent";
                fr.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                    fr.setEnabled(false);
                    FriendsActivity.addById(act, user, new Runnable() { @Override public void run() { fr.setText(done); } },
                            new Runnable() { @Override public void run() { fr.setEnabled(true); } });
                }});
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(48), 1);
                lp.leftMargin = dp(8);
                buttons.addView(fr, lp);
            }
        }
        body.addView(buttons);
        LinearLayout extra = new LinearLayout(act);
        extra.setPadding(0, dp(8), 0, 0);
        if (!isMe) {
            Button note = button("Note");
            note.setTag("note");
            note.setBackgroundColor(com.fivecord.util.Palette.get().secondary);
            note.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                Actions.editNote(act, user);
            }});
            extra.addView(note, new LinearLayout.LayoutParams(0, dp(40), 1));
        }
        if (app.prefs.copyIds()) {
            Button cid = button("Copy user ID");
            cid.setBackgroundColor(com.fivecord.util.Palette.get().secondary);
            cid.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                Actions.copy(act, "User ID", user.id);
            }});
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1);
            if (extra.getChildCount() > 0) lp.leftMargin = dp(8);
            extra.addView(cid, lp);
        }
        if (!isMe && !user.bot) {
            Button more = button("More");
            more.setTag("profile_more");
            more.setBackgroundColor(com.fivecord.util.Palette.get().secondary);
            more.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { moreMenu(); } });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), 1);
            if (extra.getChildCount() > 0) lp.leftMargin = dp(8);
            extra.addView(more, lp);
        }
        if (extra.getChildCount() > 0) body.addView(extra);

        sv.setBackground(BottomSheet.sheetBackground(act));
        sv.setClipToOutline(true);
        dialog.setContentView(sv);
        Window w = dialog.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
        }
        dialog.show();
        lastDialog = dialog;
        load();
    }

    private void load() {
        String path = "/users/" + user.id + "/profile?with_mutual_guilds=true&with_mutual_friends=true"
                + (guildId != null ? "&guild_id=" + guildId : "");
        app.api.get(path, new Api.Callback() {
            @Override public void onResult(String body) {
                if (!dialog.isShowing()) return;
                try {
                    JSONObject o = new JSONObject(body);
                    JSONObject u = o.optJSONObject("user");
                    JSONObject up = o.optJSONObject("user_profile");
                    JSONObject gm = o.optJSONObject("guild_member");
                    JSONObject gmp = o.optJSONObject("guild_member_profile");
                    String b = pick(gmp, up, u, "bio");
                    String pr = pick(gmp, up, null, "pronouns");
                    int accent = up != null && !up.isNull("accent_color") ? up.optInt("accent_color") : u != null && !u.isNull("accent_color") ? u.optInt("accent_color") : -1;
                    if (accent >= 0) banner.setBackgroundColor(0xFF000000 | accent);
                    String bannerHash = u != null ? User.str(u, "banner") : null;
                    if (bannerHash != null && app.prefs.compactImages()) {
                        int w = act.getResources().getDisplayMetrics().widthPixels;
                        app.images.load(bannerImg, User.cdn + "/banners/" + user.id + "/" + bannerHash + ".png?size=600", w, dp(100), false);
                    }
                    if (pr != null) { pronouns.setText(pr); pronouns.setVisibility(View.VISIBLE); }
                    String gav = gm != null ? User.str(gm, "avatar") : null;
                    if (gav != null && guildId != null)
                        app.images.load(avatarImg, User.cdn + "/guilds/" + guildId + "/users/" + user.id + "/avatars/" + gav + ".png?size=256", dp(80), dp(80), true);
                    String deco = User.decorationOf(gm);
                    if (deco == null) deco = User.decorationOf(u);
                    if (deco != null) showDecoration(deco);
                    JSONObject eff = gmp != null && gmp.optJSONObject("profile_effect") != null ? gmp.optJSONObject("profile_effect")
                            : up != null ? up.optJSONObject("profile_effect") : null;
                    if (eff != null && User.str(eff, "id") != null) showEffect(eff.optString("id"));
                    showBadges(o.optJSONArray("badges"));
                    showBadges(o.optJSONArray("guild_badges"));
                    showConnections(o.optJSONArray("connected_accounts"));
                    JSONArray theme = gmp != null && gmp.optJSONArray("theme_colors") != null ? gmp.optJSONArray("theme_colors")
                            : up != null ? up.optJSONArray("theme_colors") : null;
                    if (theme != null && theme.length() >= 2) applyTheme(0xFF000000 | theme.optInt(0), 0xFF000000 | theme.optInt(1));
                    if (b != null) {
                        bio.setText(new Markdown(act, store).render(b, guildId));
                        EmojiSpan.bind(bio, app.images);
                    } else bio.setText("—");
                    if (gm != null) {
                        long joined = TimeFmt.parseIso(User.str(gm, "joined_at"));
                        if (joined > 0) since.setText(since.getText() + "\nThis server: " + TimeFmt.stamp(act, joined, 'd'));
                        JSONArray r = gm.optJSONArray("roles");
                        if (r != null) {
                            List<String> roles = new ArrayList<>();
                            for (int i = 0; i < r.length(); i++) roles.add(r.optString(i));
                            showRoles(roles);
                        }
                    }
                    if (!(store.me != null && store.me.id.equals(user.id))) showMutuals(o.optJSONArray("mutual_guilds"), o.optJSONArray("mutual_friends"));
                } catch (Exception ignored) {}
            }
            @Override public void onError(ApiException e) {
                if (dialog.isShowing()) bio.setText(e.status == 403 || e.status == 404 ? "Profile details are only visible if you share a server." : "Couldn't load profile (" + e.userMessage() + ")");
            }
        });
    }

    // ---- mutual servers and friends ------------------------------------------------------------

    private void showMutuals(JSONArray mg, JSONArray mf) {
        mutualBox.removeAllViews();
        final List<Guild> guilds = new ArrayList<>();
        if (mg != null) for (int i = 0; i < mg.length(); i++) {
            JSONObject x = mg.optJSONObject(i);
            Guild g = x != null ? store.guild(x.optString("id")) : null;
            if (g != null) guilds.add(g);
        }
        final List<User> friends = new ArrayList<>();
        if (mf != null) for (int i = 0; i < mf.length(); i++) {
            User f = User.parse(mf.optJSONObject(i));
            if (f != null) friends.add(f);
        }
        if (!guilds.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (Guild g : guilds) { if (names.length() > 0) names.append(", "); names.append(g.name); }
            mutualRow(R.drawable.mi_group, guilds.size() + " mutual server" + (guilds.size() == 1 ? "" : "s"), names.toString(), "mutual_servers", new Runnable() {
                @Override public void run() {
                    BottomSheet sh = new BottomSheet(act).title("Mutual servers");
                    for (Guild g : guilds) sh.add(R.drawable.mi_group, g.name);
                    sh.show(new BottomSheet.OnPick() { @Override public void onPick(String label) {
                        for (Guild g : guilds) if (g.name.equals(label)) {
                            dialog.dismiss();
                            act.startActivity(new Intent(act, MainActivity.class).putExtra(MainActivity.EXTRA_GUILD, g.id)
                                    .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP));
                            return;
                        }
                    }});
                }
            });
        }
        if (!friends.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (User f : friends) { if (names.length() > 0) names.append(", "); names.append(f.shownName()); }
            mutualRow(R.drawable.mi_people, friends.size() + " mutual friend" + (friends.size() == 1 ? "" : "s"), names.toString(), "mutual_friends", new Runnable() {
                @Override public void run() {
                    BottomSheet sh = new BottomSheet(act).title("Mutual friends");
                    for (User f : friends) sh.add(R.drawable.mi_account_circle, f.shownName());
                    sh.show(new BottomSheet.OnPick() { @Override public void onPick(String label) {
                        for (User f : friends) if (f.shownName().equals(label)) { dialog.dismiss(); show(act, f, null); return; }
                    }});
                }
            });
        }
    }

    private void mutualRow(int icon, String title, String names, String tag, final Runnable open) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(10), dp(8), dp(10), dp(8));
        row.setBackground(com.fivecord.util.Palette.drawable(R.drawable.embed_bg));
        row.setTag(tag);
        TextView t = text(title, 15, com.fivecord.util.Palette.get().textBright, true);
        com.fivecord.util.Icons.left(t, icon, com.fivecord.util.Palette.get().textMuted, 18);
        row.addView(t);
        TextView n = text(names, 13, com.fivecord.util.Palette.get().textMuted, false);
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(n);
        row.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { open.run(); } });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(8);
        mutualBox.addView(row, lp);
    }

    // ---- avatar decoration and profile effect (Nitro / Shop items, shown only) ----------------------

    private void showDecoration(String asset) {
        if (asset == null || !app.prefs.compactImages()) return;
        decoImg.setVisibility(View.VISIBLE);
        app.images.get(User.decorationUrl(asset, 240, false), dp(96), dp(96), bitmapInto(decoImg));
    }

    /** Profile effect configs (id -> still picture), fetched once per run. */
    private static final java.util.Map<String, String> effectStills = new java.util.HashMap<>();
    private static boolean effectsLoaded;

    private void showEffect(final String id) {
        if (!app.prefs.compactImages()) return;
        if (effectsLoaded) { drawEffect(effectStills.get(id)); return; }
        app.api.get("/user-profile-effects", new Api.Callback() {
            @Override public void onResult(String body) {
                try {
                    JSONArray a = new JSONObject(body).optJSONArray("profile_effect_configs");
                    for (int i = 0; a != null && i < a.length(); i++) {
                        JSONObject c = a.getJSONObject(i);
                        String still = User.str(c, "reducedMotionSrc");
                        if (still == null) still = User.str(c, "staticFrameSrc");
                        if (still == null) still = User.str(c, "thumbnailPreviewSrc");
                        if (still != null) effectStills.put(c.optString("id"), still);
                    }
                    effectsLoaded = true;
                } catch (Exception ignored) {}
                if (dialog.isShowing()) drawEffect(effectStills.get(id));
            }
            @Override public void onError(ApiException e) {}
        });
    }

    private void drawEffect(String url) {
        if (url == null) return;
        if (url.startsWith("/")) url = User.cdn + url;
        final int w = act.getResources().getDisplayMetrics().widthPixels;
        app.images.get(url, w, w * 2, new com.fivecord.util.ImageLoader.Got() {
            @Override public void got(android.graphics.Bitmap b) {
                if (b == null) return;
                effectImg.setImageBitmap(b);
                effectImg.setVisibility(View.VISIBLE);
            }
        });
    }

    // ---- badges ---------------------------------------------------------------------------

    /** A badge picture; tap shows its name, long-press opens its link (like Discord). */
    private void badge(ImageView iv, final String name, final String link) {
        iv.setContentDescription(name);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setPadding(dp(2), dp(2), dp(2), dp(2));
        iv.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Toast.makeText(act, name, Toast.LENGTH_SHORT).show(); }
        });
        if (link != null) iv.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { LinkTouch.open(act, link); return true; }
        });
        badges.addView(iv, new ViewGroup.LayoutParams(dp(26), dp(26)));
    }

    private void showBadges(JSONArray a) {
        if (a == null) return;
        for (int i = 0; i < a.length(); i++) {
            JSONObject b = a.optJSONObject(i);
            if (b == null || User.str(b, "icon") == null) continue;
            ImageView iv = new ImageView(act);
            app.images.get(User.cdn + "/badge-icons/" + b.optString("icon") + ".png", dp(26), dp(26), bitmapInto(iv));
            badge(iv, b.optString("description", b.optString("id")), User.str(b, "link"));
        }
    }

    private static com.fivecord.util.ImageLoader.Got bitmapInto(final ImageView iv) {
        return new com.fivecord.util.ImageLoader.Got() { @Override public void got(android.graphics.Bitmap b) { iv.setImageBitmap(b); } };
    }

    // ---- connections ----------------------------------------------------------------------

    private void showConnections(JSONArray a) {
        connections.removeAllViews();
        if (a == null || a.length() == 0) return;
        connections.addView(section("Connections"));
        for (int i = 0; i < a.length(); i++) {
            JSONObject c = a.optJSONObject(i);
            if (c == null) continue;
            String type = c.optString("type"), name = c.optString("name"), id = c.optString("id");
            final String url = connectionUrl(type, name, id);
            LinearLayout row = new LinearLayout(act);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(8), dp(10), dp(8));
            row.setBackground(com.fivecord.util.Palette.drawable(R.drawable.embed_bg));
            TextView t = text("", 15, com.fivecord.util.Palette.get().textBright, false);
            android.text.SpannableStringBuilder sb = new android.text.SpannableStringBuilder(platform(type));
            sb.setSpan(new android.text.style.ForegroundColorSpan(com.fivecord.util.Palette.get().textMuted), 0, sb.length(), 0);
            sb.append("  ").append(name);
            t.setText(sb);
            com.fivecord.util.Icons.left(t, c.optBoolean("verified") ? R.drawable.mi_check_circle : R.drawable.mi_link,
                    com.fivecord.util.Palette.get().textMuted, 18);
            row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            if (url != null) {
                ImageView open = new ImageView(act);
                open.setImageDrawable(com.fivecord.util.Icons.get(act, R.drawable.mi_open_in_new, com.fivecord.util.Palette.get().textMuted, 18));
                row.addView(open);
                row.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { LinkTouch.open(act, url); } });
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(6);
            row.setTag("connection_" + type);
            connections.addView(row, lp);
        }
    }

    static String platform(String type) {
        switch (type) {
            case "github": return "GitHub";
            case "youtube": return "YouTube";
            case "twitch": return "Twitch";
            case "twitter": return "X";
            case "reddit": return "Reddit";
            case "steam": return "Steam";
            case "spotify": return "Spotify";
            case "xbox": return "Xbox";
            case "playstation": return "PlayStation";
            case "battlenet": return "Battle.net";
            case "epicgames": return "Epic Games";
            case "riotgames": return "Riot Games";
            case "leagueoflegends": return "League of Legends";
            case "tiktok": return "TikTok";
            case "instagram": return "Instagram";
            case "bluesky": return "Bluesky";
            case "mastodon": return "Mastodon";
            case "facebook": return "Facebook";
            case "ebay": return "eBay";
            case "paypal": return "PayPal";
            case "crunchyroll": return "Crunchyroll";
            case "roblox": return "Roblox";
            case "domain": return "Website";
            default: return type.isEmpty() ? "Account" : Character.toUpperCase(type.charAt(0)) + type.substring(1);
        }
    }

    static String connectionUrl(String type, String name, String id) {
        String n = android.net.Uri.encode(name);
        switch (type) {
            case "github": return "https://github.com/" + n;
            case "youtube": return "https://www.youtube.com/channel/" + id;
            case "twitch": return "https://www.twitch.tv/" + n;
            case "twitter": return "https://x.com/" + n;
            case "reddit": return "https://www.reddit.com/u/" + n;
            case "steam": return "https://steamcommunity.com/profiles/" + id;
            case "spotify": return "https://open.spotify.com/user/" + id;
            case "tiktok": return "https://www.tiktok.com/@" + n;
            case "instagram": return "https://www.instagram.com/" + n;
            case "bluesky": return "https://bsky.app/profile/" + n;
            case "roblox": return "https://www.roblox.com/users/" + id + "/profile";
            case "domain": return "https://" + name;
            default: return null;
        }
    }

    // ---- profile theme (Nitro) ----------------------------------------------------------------

    /** Test hook: the theme colors applied, if any. */
    public static volatile int[] lastTheme;

    /** Nitro profile themes: the card is a gradient from the primary to the accent color. */
    private void applyTheme(int primary, int accent) {
        lastTheme = new int[]{primary, accent};
        int base = com.fivecord.util.Palette.c(R.color.bg_dark);
        // a little of the theme's own darkness/lightness keeps text readable, like Discord's overlay
        int top = com.fivecord.util.Palette.blend(primary, base, 0.25f), bottom = com.fivecord.util.Palette.blend(accent, base, 0.25f);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM, new int[]{top, bottom});
        float r = 16 * density;
        g.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        View sv = (View) card.getParent();
        sv.setBackground(g);
        if (bannerImg.getDrawable() == null) banner.setBackgroundColor(primary);
    }

    // ---- friend actions ------------------------------------------------------------------------

    private void moreMenu() {
        final Store.Relationship rel = store.relationship(user.id);
        final int rt = rel != null ? rel.type : 0;
        BottomSheet sh = new BottomSheet(act).title(user.displayName());
        if (rt == 0) sh.add(R.drawable.mi_person_add, "Add friend");
        if (rt == Store.Relationship.INCOMING) { sh.add(R.drawable.mi_check, "Accept friend request"); sh.add(R.drawable.mi_close, "Ignore friend request"); }
        if (rt == Store.Relationship.OUTGOING) sh.add(R.drawable.mi_close, "Cancel friend request");
        if (rt == Store.Relationship.FRIEND) sh.add(R.drawable.mi_badge, "Friend nickname");
        if (rt == Store.Relationship.FRIEND) sh.add(R.drawable.mi_close, "Remove friend");
        if (rt == Store.Relationship.BLOCKED) sh.add(R.drawable.mi_block, "Unblock");
        else sh.add(R.drawable.mi_block, "Block");
        sh.add(R.drawable.mi_content_copy, "Copy username");
        if (store.openChannelId != null) sh.add(R.drawable.mi_smart_button, "Apps");
        final Guild mg = guildId != null ? store.guild(guildId) : null;
        final List<String> mod = new ArrayList<>();
        if (mg != null && Moderation.above(store, mg, user.id, theirRoles)) Moderation.addActions(store, mg, user.id, mod);
        for (String m : mod) sh.add(m.equals("Timeout") ? R.drawable.mi_hourglass_empty : m.equals("Kick") ? R.drawable.mi_person_remove : R.drawable.mi_gavel, m);
        sh.show(new BottomSheet.OnPick() {
            @Override public void onPick(String a) {
                if (mod.contains(a)) { Moderation.run(act, mg, user, a); return; }
                switch (a) {
                    case "Add friend": case "Accept friend request":
                        FriendsActivity.addById(act, user, new Runnable() { @Override public void run() {
                            Toast.makeText(act, rt == Store.Relationship.INCOMING ? "You're now friends" : "Friend request sent", Toast.LENGTH_SHORT).show();
                        }}, null);
                        break;
                    case "Friend nickname": FriendsActivity.editNickname(act, user); break;
                    case "Ignore friend request": FriendsActivity.removeRel(act, user.id, "Request ignored"); break;
                    case "Cancel friend request": FriendsActivity.removeRel(act, user.id, "Request cancelled"); break;
                    case "Remove friend":
                        confirm("Remove " + user.displayName() + "?", "They won't be told, and you'll need a new request to be friends again.", "Remove",
                                new Runnable() { @Override public void run() { FriendsActivity.removeRel(act, user.id, "Removed from friends"); } });
                        break;
                    case "Block":
                        confirm("Block " + user.displayName() + "?", "They won't be able to message you, and their messages will be hidden.", "Block",
                                new Runnable() { @Override public void run() { FriendsActivity.blockUser(act, user); } });
                        break;
                    case "Unblock": FriendsActivity.removeRel(act, user.id, "Unblocked"); break;
                    case "Copy username": Actions.copy(act, "Username", user.username); break;
                    case "Apps": {
                        Channel oc = store.channel(store.openChannelId);
                        SlashCommands.apps(act, SlashCommands.USER_CMD, oc != null ? oc.guildId : guildId, store.openChannelId, user.id);
                        break;
                    }
                    default:
                }
            }
        });
    }

    /** Test hook. */
    public static volatile com.fivecord.ui.kit.M3Dialog lastConfirm;

    private void confirm(String title, String msg, String yes, final Runnable go) {
        lastConfirm = new com.fivecord.ui.kit.M3Dialog.Builder(act).setTitle(title).setMessage(msg)
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(yes, new android.content.DialogInterface.OnClickListener() {
                    @Override public void onClick(android.content.DialogInterface d, int w) { go.run(); }
                }).show();
    }

    private static String pick(JSONObject a, JSONObject b, JSONObject c, String k) {
        String v = User.str(a, k);
        if (v == null) v = User.str(b, k);
        if (v == null) v = User.str(c, k);
        return v;
    }

    /** Their roles in this server (for "can I moderate them"). */
    private List<String> theirRoles;

    private void showRoles(List<String> roleIds) {
        if (roleIds != null) theirRoles = roleIds;
        rolesBox.removeAllViews();
        Guild g = store.guild(guildId);
        if (g == null || roleIds == null || roleIds.isEmpty()) return;
        List<Role> roles = new ArrayList<>();
        for (String id : roleIds) { Role r = g.roles.get(id); if (r != null && !r.id.equals(g.id)) roles.add(r); }
        if (roles.isEmpty()) return;
        Collections.sort(roles, new Comparator<Role>() { @Override public int compare(Role a, Role b) { return b.position - a.position; } });
        rolesBox.addView(section("Roles"));
        FlowLayout flow = new FlowLayout(act);
        for (Role r : roles) {
            TextView t = text(com.fivecord.util.Dot.prefix(act, r.color != 0 ? 0xFF000000 | r.color : com.fivecord.util.Palette.get().textMuted, 9, r.name),
                    13, com.fivecord.util.Palette.get().text, false);
            t.setBackground(com.fivecord.util.Palette.drawable(R.drawable.react_bg));
            t.setPadding(dp(8), dp(4), dp(8), dp(4));
            flow.addView(t);
        }
        rolesBox.addView(flow);
    }

    private void openDm() {
        openDm(act, user, new Runnable() { @Override public void run() { dialog.dismiss(); } });
    }

    /** Open (or create) the DM with a user. Reuses a known DM without a request. */
    /** Open the DM with someone and ring them. */
    public static void callUser(final Activity act, final User user) {
        openDmThen(act, user, true);
    }

    public static void openDm(final Activity act, final User user, final Runnable onOpened) {
        if (onOpened != null) onOpened.run();
        openDmThen(act, user, false);
    }

    private static void openDmThen(final Activity act, final User user, final boolean call) {
        final App app = App.get(act);
        final Store store = app.store;
        for (Channel c : store.privates) {
            if (c.type == Channel.DM && c.recipients.size() == 1 && c.recipients.get(0).id.equals(user.id)) {
                act.startActivity(ChatActivity.intent(act, c.id, c.guildId, c.title()).putExtra(ChatActivity.EXTRA_CALL, call));
                return;
            }
        }
        try {
            app.api.post("/users/@me/channels", new JSONObject().put("recipient_id", user.id), new Api.Callback() {
                @Override public void onResult(String body) {
                    try {
                        Channel c = Channel.parse(new JSONObject(body), null);
                        if (c.recipients.isEmpty()) c.recipients.add(user);
                        if (store.channel(c.id) == null) store.channelUpsert(c);
                        act.startActivity(ChatActivity.intent(act, c.id, c.guildId, c.title()).putExtra(ChatActivity.EXTRA_CALL, call));
                    } catch (Exception ignored) {}
                }
                @Override public void onError(ApiException e) {
                    Toast.makeText(act, "Couldn't open DM: " + e.userMessage(), Toast.LENGTH_LONG).show();
                }
            });
        } catch (Exception ignored) {}
    }

    private TextView section(String s) {
        TextView t = text(s.toUpperCase(), 12, com.fivecord.util.Palette.get().subtle, true);
        t.setPadding(0, dp(14), 0, dp(4));
        return t;
    }

    private TextView text(CharSequence s, int sp, int color, boolean bold) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    private Button button(String s) {
        Button b = new Button(act);
        b.setText(s);
        b.setTextColor(com.fivecord.util.Palette.get().onAccent);
        b.setBackgroundColor(com.fivecord.util.Palette.get().accent);
        return b;
    }

}
