package com.fivecord.ui;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.User;
import com.fivecord.util.Icons;
import com.fivecord.util.Palette;

import java.util.List;

/**
 * Tapping a voice channel: a sheet like Discord's with who's in it and two big buttons,
 * Join Voice (or Join Stage) and Open Chat (the channel's text chat).
 */
public final class VoiceSheet {
    private VoiceSheet() {}

    /** Test hook. */
    public static volatile Dialog lastShown;

    public static void show(final Activity act, final Channel c) {
        final float d = act.getResources().getDisplayMetrics().density;
        final Dialog dlg = new Dialog(act, android.R.style.Theme_Material_Dialog_NoActionBar);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (16 * d), (int) (6 * d), (int) (16 * d), (int) (16 * d));
        col.setBackground(BottomSheet.sheetBackground(act));
        View handle = new View(act);
        GradientDrawable hd = new GradientDrawable();
        hd.setColor(Palette.alpha(Palette.get().textMuted, 0x80));
        hd.setCornerRadius(2 * d);
        handle.setBackground(hd);
        LinearLayout.LayoutParams hl = new LinearLayout.LayoutParams((int) (36 * d), (int) (4 * d));
        hl.gravity = Gravity.CENTER_HORIZONTAL;
        hl.bottomMargin = (int) (10 * d);
        col.addView(handle, hl);

        TextView title = new TextView(act);
        title.setText(c.name);
        title.setTextColor(Palette.get().textBright);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        Icons.left(title, c.type == Channel.GUILD_STAGE ? R.drawable.mi_mic : R.drawable.mi_volume_up, Palette.get().textMuted, 22);
        col.addView(title);

        Store store = App.get(act).store;
        Guild g = store.guild(c.guildId);
        List<Guild.Voice> in = g != null ? g.voiceIn(c.id) : java.util.Collections.<Guild.Voice>emptyList();
        TextView who = new TextView(act);
        who.setTextColor(Palette.get().textMuted);
        who.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        who.setPadding(0, (int) (4 * d), 0, (int) (12 * d));
        if (in.isEmpty()) who.setText("No one's here right now");
        else {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < in.size() && i < 4; i++) {
                Guild.Voice v = in.get(i);
                User u = v.user != null ? v.user : store.knownUser(v.userId);
                Store.Member mem = store.member(c.guildId, v.userId);
                String n = mem != null && mem.nick != null ? mem.nick : v.nick != null ? v.nick : u != null ? u.displayName() : "Someone";
                if (sb.length() > 0) sb.append(", ");
                sb.append(n);
            }
            if (in.size() > 4) sb.append(" and ").append(in.size() - 4).append(" more");
            who.setText(sb + (in.size() == 1 ? " is in voice" : " are in voice"));
        }
        String topic = g != null ? g.stageTopics.get(c.id) : null;
        if (topic != null) {
            TextView tp = new TextView(act);
            tp.setText("Live: " + topic);
            tp.setTag("stage_topic");
            tp.setTextColor(Palette.get().success);
            tp.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            tp.setPadding(0, 0, 0, (int) (10 * d));
            col.addView(tp, 2);
        }
        col.addView(who);

        final com.fivecord.voice.Calls calls = com.fivecord.voice.Calls.get();
        final boolean here = calls.active() && c.id.equals(calls.channelId());
        boolean stage = c.type == Channel.GUILD_STAGE;
        boolean allowed = c.myPerms == -1 || com.fivecord.util.Perms.has(c.myPerms, com.fivecord.util.Perms.CONNECT);
        View join = big(act, here ? "Open call" : stage ? "Join Stage" : "Join Voice",
                allowed ? R.drawable.mi_phone_in_talk : R.drawable.mi_lock, Palette.get().success, 0xFFFFFFFF);
        join.setTag("voice_join");
        if (!allowed) join.setAlpha(0.6f);
        join.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (here) { dlg.dismiss(); CallActivity.open(act); return; }
                if (android.os.Build.VERSION.SDK_INT >= 23 && act.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)
                        != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                    // listen now; talking needs the mic permission (asked for here)
                    act.requestPermissions(new String[]{android.Manifest.permission.RECORD_AUDIO}, 78);
                    calls.setMuted(true);
                }
                if (calls.joinChannel(c)) { dlg.dismiss(); CallActivity.open(act); }
            }
        });
        col.addView(join);
        int gray = Palette.isLight(Palette.get().bg) ? 0xFFD4D7DC : 0xFF4E5058;
        View chat = big(act, "Open Chat", R.drawable.mi_chat, gray, Palette.get().textBright);
        chat.setTag("voice_chat");
        chat.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                dlg.dismiss();
                ChatActivity.open(act, c);
            }
        });
        LinearLayout.LayoutParams clp = (LinearLayout.LayoutParams) chat.getLayoutParams();
        clp.topMargin = (int) (10 * d);
        col.addView(chat);

        dlg.setContentView(col);
        dlg.setCanceledOnTouchOutside(true);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setWindowAnimations(android.R.style.Animation_InputMethod);
        }
        dlg.show();
        lastShown = dlg;
    }

    /** A wide, rounded button with an icon and a label. */
    private static View big(Activity act, String label, int icon, int bg, int fg) {
        float d = act.getResources().getDisplayMetrics().density;
        LinearLayout b = new LinearLayout(act);
        b.setGravity(Gravity.CENTER);
        StateListDrawable s = new StateListDrawable();
        s.addState(new int[]{android.R.attr.state_pressed}, round(Palette.darken(bg, 0.15f), 10 * d));
        s.addState(new int[0], round(bg, 10 * d));
        b.setBackground(s);
        b.setClickable(true);
        ImageView iv = new ImageView(act);
        iv.setImageDrawable(Icons.get(act, icon, fg, 22));
        b.addView(iv);
        TextView t = new TextView(act);
        t.setText(label);
        t.setTextColor(fg);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        t.setPadding((int) (10 * d), 0, 0, 0);
        b.addView(t);
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (52 * d)));
        b.setContentDescription(label);
        return b;
    }

    private static GradientDrawable round(int color, float r) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(r);
        return g;
    }
}
