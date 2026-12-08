package com.fivecord.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.model.User;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;

import org.json.JSONObject;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * "You've been invited to join a server" card for discord.gg links in messages. Each invite
 * is looked up once per app run (results cached, concurrent lookups merged), so scrolling
 * a chat never repeats requests.
 */
final class InviteCard {
    private InviteCard() {}

    private static final LruCache<String, Object> cache = new LruCache<>(64); // JSONObject or "x" (invalid)
    private static final Map<String, List<WeakReference<LinearLayout>>> waiting = new HashMap<>();

    static View make(final Activity act, final String code) {
        float d = act.getResources().getDisplayMetrics().density;
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(com.fivecord.util.Palette.drawable(R.drawable.embed_bg));
        card.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (4 * d);
        card.setLayoutParams(lp);
        card.setTag("invite_" + code);
        Object c = cache.get(code);
        if (c instanceof JSONObject) fill(act, card, code, (JSONObject) c);
        else if (c != null) invalid(act, card);
        else {
            header(act, card, "Loading invite…");
            List<WeakReference<LinearLayout>> l = waiting.get(code);
            boolean first = l == null;
            if (first) { l = new ArrayList<>(); waiting.put(code, l); }
            l.add(new WeakReference<>(card));
            if (first) fetch(act, code);
        }
        return card;
    }

    private static void fetch(final Activity act, final String code) {
        App.get(act).api.get("/invites/" + code + "?with_counts=true&with_expiration=true", new Api.Callback() {
            @Override public void onResult(String body) {
                try { done(act, code, new JSONObject(body)); } catch (Exception e) { done(act, code, null); }
            }
            @Override public void onError(ApiException e) {
                if (e.status == 404 || e.status == 400) done(act, code, null);
                else waiting.remove(code); // network trouble: try again next time it's shown
            }
        });
    }

    private static void done(Activity act, String code, JSONObject o) {
        cache.put(code, o != null ? o : "x");
        List<WeakReference<LinearLayout>> l = waiting.remove(code);
        if (l == null) return;
        for (WeakReference<LinearLayout> r : l) {
            LinearLayout card = r.get();
            if (card == null || !("invite_" + code).equals(card.getTag())) continue;
            card.removeAllViews();
            if (o != null) fill(act, card, code, o); else invalid(act, card);
        }
    }

    private static void header(Activity act, LinearLayout card, String s) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(t);
    }

    private static void invalid(Activity act, LinearLayout card) {
        header(act, card, "INVITE");
        TextView t = new TextView(act);
        t.setText("Invalid or expired invite");
        t.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        card.addView(t);
    }

    private static void fill(final Activity act, LinearLayout card, final String code, JSONObject o) {
        float d = act.getResources().getDisplayMetrics().density;
        App app = App.get(act);
        JSONObject g = o.optJSONObject("guild");
        JSONObject ch = o.optJSONObject("channel");
        String gid = g != null ? User.str(g, "id") : null;
        boolean member = gid != null && app.store.guild(gid) != null;
        header(act, card, "YOU'VE BEEN INVITED TO JOIN A " + (g != null ? "SERVER" : "GROUP DM"));
        LinearLayout row = new LinearLayout(act);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, (int) (8 * d), 0, 0);
        ImageView icon = new ImageView(act);
        int px = (int) (44 * d);
        String ih = g != null ? User.str(g, "icon") : null;
        if (ih != null) app.images.load(icon, User.cdn + "/icons/" + gid + "/" + ih + ".png?size=96", px, px, true);
        else icon.setImageResource(R.drawable.guild_bg);
        row.addView(icon, new LinearLayout.LayoutParams(px, px));
        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding((int) (12 * d), 0, (int) (8 * d), 0);
        TextView name = new TextView(act);
        name.setText(g != null ? g.optString("name") : ch != null ? ch.optString("name", "Group DM") : "Invite");
        name.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        texts.addView(name);
        if (o.has("approximate_member_count")) {
            TextView counts = new TextView(act);
            counts.setText(o.optInt("approximate_presence_count") + " Online · " + o.optInt("approximate_member_count") + " Members");
            counts.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
            counts.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            texts.addView(counts);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        Button join = new Button(act);
        join.setText(member ? "Joined" : "Join");
        join.setEnabled(!member);
        join.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Actions.openInvite(act, code); }
        });
        card.addView(row);
        LinearLayout.LayoutParams jl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (40 * d));
        jl.topMargin = (int) (10 * d);
        join.setBackgroundColor(member ? com.fivecord.util.Palette.get().secondary : com.fivecord.util.Palette.get().success);
        join.setTextColor(0xFFFFFFFF);
        card.addView(join, jl);
    }
}
