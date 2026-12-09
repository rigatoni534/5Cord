package com.fivecord.ui;

import android.app.Activity;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Message;
import com.fivecord.model.User;
import com.fivecord.util.Icons;
import com.fivecord.util.Palette;
import com.fivecord.util.Snowflake;
import com.fivecord.util.TimeFmt;
import com.fivecord.voice.Calls;

import java.util.ArrayList;
import java.util.List;

/**
 * A DM / group DM call message (type 3) as a card: a phone badge (green while the call is on,
 * red when I missed it), how long it lasted, who was in it, and Join while it's still going.
 */
final class CallCard {
    private CallCard() {}

    static final int GREEN = 0xFF3BA55D, RED = 0xFFED4245;

    static View make(Activity act, Message m, Store store, final Runnable join) {
        final float d = act.getResources().getDisplayMetrics().density;
        Palette p = Palette.get();
        String me = store.me != null ? store.me.id : null;
        boolean mine = me != null && m.author != null && me.equals(m.author.id);
        List<String> ps = m.callParticipants != null ? m.callParticipants : new ArrayList<String>();
        Calls calls = Calls.get();
        java.util.Set<String> inNow = calls.inVoice(m.channelId);
        boolean ongoing = m.callEnded == null && (!inNow.isEmpty() || Snowflake.time(m.id) > System.currentTimeMillis() - 60000);
        boolean missed = !ongoing && !mine && me != null && !ps.contains(me);
        long started = Snowflake.time(m.id);
        long ended = m.callEnded != null ? TimeFmt.parseIso(m.callEnded) : 0;
        String who = store.displayName(null, m.author, m.nick);

        String title, sub;
        int badge;
        if (ongoing) {
            title = "Ongoing call";
            sub = (mine ? "You" : who) + " started a call";
            badge = GREEN;
        } else if (missed) {
            title = "Missed call";
            sub = "You missed a call from " + who;
            badge = RED;
        } else {
            title = ended > started ? "Call · " + TimeFmt.callLength(ended - started) : "Call";
            sub = (mine ? "You" : who) + " started a call" + (ended > started ? " that lasted " + TimeFmt.callLength(ended - started) : "");
            badge = p.textMuted;
        }

        LinearLayout box = new LinearLayout(act);
        box.setTag("call_card");
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        box.setBackground(Palette.drawable(R.drawable.embed_bg));
        box.setPadding((int) (10 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = (int) (4 * d);
        box.setLayoutParams(blp);

        ImageView icon = new ImageView(act);
        icon.setScaleType(ImageView.ScaleType.CENTER);
        icon.setImageDrawable(Icons.get(act, missed ? R.drawable.mi_call_end : ongoing ? R.drawable.mi_phone_in_talk : R.drawable.mi_call,
                ongoing || missed ? 0xFFFFFFFF : p.textBright, 22));
        icon.setBackground(Palette.round(ongoing || missed ? badge : Palette.alpha(p.textMuted, 0x40), 20 * d));
        box.addView(icon, new LinearLayout.LayoutParams((int) (40 * d), (int) (40 * d)));

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (10 * d), 0, (int) (8 * d), 0);
        TextView t = new TextView(act);
        t.setTag("call_card_title");
        t.setText(title);
        t.setTextColor(missed ? RED : ongoing ? GREEN : p.textBright);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setSingleLine(true);
        col.addView(t);
        TextView s = new TextView(act);
        s.setTag("call_card_text");
        s.setText(sub);
        s.setTextColor(p.text);
        s.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        col.addView(s);

        // who was in it (or is in it now): small pictures and names
        List<String> people = new ArrayList<>(ongoing && !inNow.isEmpty() ? inNow : ps);
        if (!people.isEmpty()) {
            LinearLayout row = new LinearLayout(act);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(0, (int) (5 * d), 0, 0);
            FrameLayout faces = new FrameLayout(act);
            int px = (int) (20 * d), shown = Math.min(4, people.size());
            List<String> names = new ArrayList<>();
            for (int i = 0; i < people.size(); i++) {
                String id = people.get(i);
                User u = store.knownUser(id);
                names.add(me != null && me.equals(id) ? "you" : u != null ? store.displayName(null, u, null) : "someone");
                if (i >= shown) continue;
                ImageView f = new ImageView(act);
                f.setBackground(Palette.round(p.bgDarker, px));
                f.setPadding((int) d, (int) d, (int) d, (int) d);
                FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(px, px);
                flp.leftMargin = (int) (i * 14 * d);
                faces.addView(f, flp);
                if (u != null) App.get().images.load(f, u.avatarOrDefault(64), px, px, true);
            }
            row.addView(faces, new LinearLayout.LayoutParams((int) (((shown - 1) * 14 + 20) * d), px));
            TextView n = new TextView(act);
            n.setText(names.size() <= 3 ? TextUtils.join(", ", names) : names.get(0) + ", " + names.get(1) + " and " + (names.size() - 2) + " others");
            n.setTextColor(p.textMuted);
            n.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            n.setSingleLine(true);
            n.setEllipsize(TextUtils.TruncateAt.END);
            n.setPadding((int) (6 * d), 0, 0, 0);
            row.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
            col.addView(row);
        }
        box.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));

        if (ongoing && join != null && calls.joinable(m.channelId)) {
            TextView b = new TextView(act);
            b.setTag("call_card_join");
            b.setText("Join");
            b.setTextColor(0xFFFFFFFF);
            b.setTypeface(Typeface.DEFAULT_BOLD);
            b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            b.setGravity(Gravity.CENTER);
            b.setPadding((int) (16 * d), 0, (int) (16 * d), 0);
            b.setBackground(Palette.round(GREEN, 4 * d));
            b.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { join.run(); } });
            box.addView(b, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, (int) (36 * d)));
        }
        return box;
    }
}
