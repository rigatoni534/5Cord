package com.fivecord.ui;

import android.app.Activity;
import com.fivecord.ui.kit.M3Dialog;
import android.content.DialogInterface;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.LayerDrawable;
import android.text.InputFilter;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.model.Message;
import com.fivecord.model.Poll;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Icons;
import com.fivecord.util.Snowflake;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Discord polls: the card shown in a message (results + voting) and the create dialog. */
public final class Polls {
    private Polls() {}

    public static final long SEND_POLLS = 1L << 49;

    /** The poll card under a message. onChanged re-renders the row after a vote. */
    static View card(final Activity act, final Message m, final Runnable onChanged) {
        final Poll p = m.poll;
        final float d = act.getResources().getDisplayMetrics().density;
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(com.fivecord.util.Palette.drawable(R.drawable.embed_bg));
        box.setPadding((int) (12 * d), (int) (10 * d), (int) (12 * d), (int) (10 * d));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = (int) (4 * d);
        box.setLayoutParams(lp);
        box.setTag("poll");

        TextView q = new TextView(act);
        q.setText(p.question);
        q.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
        q.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        q.setTypeface(Typeface.DEFAULT_BOLD);
        box.addView(q);
        final boolean ended = p.ended();
        final boolean voted = !p.mine.isEmpty();
        final boolean showResults = ended || voted;
        TextView hint = small(act, ended ? "Poll closed" : voted ? "You voted" : p.multiselect ? "Select one or more answers" : "Select one answer");
        box.addView(hint);

        final Set<Integer> picked = new HashSet<>();
        final Button vote = new Button(act);
        int total = p.total();
        for (final Poll.Answer a : p.answers) {
            final TextView row = new TextView(act);
            int count = p.counts.containsKey(a.id) ? p.counts.get(a.id) : 0;
            int pct = total > 0 ? Math.round(count * 100f / total) : 0;
            String label = (a.emoji != null ? a.emoji + "  " : "") + a.text;
            row.setText(showResults ? label + "   " + pct + "% (" + count + ")" : label);
            row.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
            row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setMinHeight((int) (44 * d));
            row.setPadding((int) (12 * d), 0, (int) (12 * d), 0);
            row.setTag("poll_answer_" + a.id);
            // a bar filled to the answer's share of the votes
            ColorDrawable fill = new ColorDrawable(p.mine.contains(a.id) ? com.fivecord.util.Palette.alpha(com.fivecord.util.Palette.get().accent, 0x66) : com.fivecord.util.Palette.alpha(com.fivecord.util.Palette.get().secondary, 0x33));
            ClipDrawable clip = new ClipDrawable(fill, Gravity.LEFT, ClipDrawable.HORIZONTAL);
            clip.setLevel(showResults ? pct * 100 : 0);
            row.setBackground(new LayerDrawable(new android.graphics.drawable.Drawable[]{
                    com.fivecord.util.Palette.drawable(R.drawable.input_bg), clip }));
            if (p.mine.contains(a.id)) Icons.right(row, R.drawable.mi_check_circle, com.fivecord.util.Palette.get().accent, 20);
            LinearLayout.LayoutParams rl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rl.topMargin = (int) (6 * d);
            box.addView(row, rl);
            if (!ended && !voted) row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (!p.multiselect) { submit(act, m, java.util.Collections.singletonList(a.id), onChanged); return; }
                    if (!picked.remove(a.id)) picked.add(a.id);
                    Icons.right(row, picked.contains(a.id) ? R.drawable.mi_check_circle : 0, com.fivecord.util.Palette.get().accent, 20);
                    vote.setEnabled(!picked.isEmpty());
                }
            });
        }
        long left = p.expiry - System.currentTimeMillis();
        String foot = total + (total == 1 ? " vote" : " votes")
                + (ended ? "" : left > 0 ? " · " + timeLeft(left) + " left" : "");
        box.addView(small(act, foot));
        if (!ended && voted) {
            Button remove = new Button(act);
            remove.setText("Remove vote");
            remove.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { submit(act, m, new ArrayList<Integer>(), onChanged); }
            });
            box.addView(remove);
        } else if (!ended && p.multiselect) {
            vote.setText("Vote");
            vote.setEnabled(false);
            vote.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { submit(act, m, new ArrayList<>(picked), onChanged); }
            });
            box.addView(vote);
        }
        return box;
    }

    private static TextView small(Activity act, String s) {
        TextView t = new TextView(act);
        t.setText(s);
        t.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        t.setPadding(0, (int) (4 * act.getResources().getDisplayMetrics().density), 0, 0);
        return t;
    }

    static String timeLeft(long ms) {
        long h = ms / 3600000L;
        if (h >= 48) return (h / 24) + "d";
        if (h >= 1) return h + "h";
        return Math.max(1, ms / 60000L) + "m";
    }

    /** PUT /channels/{c}/polls/{m}/answers/@me; the gateway's vote events update the counts. */
    private static void submit(final Activity act, final Message m, final List<Integer> ids, final Runnable onChanged) {
        try {
            JSONArray a = new JSONArray();
            for (int id : ids) a.put(String.valueOf(id));
            final Set<Integer> before = new HashSet<>(m.poll.mine);
            // optimistic: show it now
            for (int id : before) m.poll.vote(id, false, true);
            for (int id : ids) m.poll.vote(id, true, true);
            if (onChanged != null) onChanged.run();
            App.get(act).api.put("/channels/" + m.channelId + "/polls/" + m.id + "/answers/@me", new JSONObject().put("answer_ids", a), new Api.Callback() {
                @Override public void onResult(String b) {}
                @Override public void onError(ApiException e) {
                    for (int id : ids) m.poll.vote(id, false, true);
                    for (int id : before) m.poll.vote(id, true, true);
                    if (onChanged != null) onChanged.run();
                    Toast.makeText(act, "Vote not counted: " + e.userMessage(), Toast.LENGTH_LONG).show();
                }
            });
        } catch (Exception ignored) {}
    }

    // ---- create ---------------------------------------------------------------------------

    static final String[] DURATIONS = { "1 hour", "4 hours", "8 hours", "24 hours", "3 days", "1 week", "2 weeks" };
    static final int[] HOURS = { 1, 4, 8, 24, 72, 168, 336 };

    static void create(final Activity act, final String channelId) {
        final float d = act.getResources().getDisplayMetrics().density;
        ScrollView sv = new ScrollView(act);
        final LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (20 * d), (int) (8 * d), (int) (20 * d), 0);
        sv.addView(col);
        final EditText question = new EditText(act);
        question.setHint("What question do you want to ask?");
        question.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(300) });
        col.addView(question);
        final List<EditText> answers = new ArrayList<>();
        final LinearLayout answerBox = new LinearLayout(act);
        answerBox.setOrientation(LinearLayout.VERTICAL);
        col.addView(answerBox);
        final Runnable addAnswer = new Runnable() { @Override public void run() {
            EditText e = new EditText(act);
            e.setHint("Answer " + (answers.size() + 1));
            e.setSingleLine(true);
            e.setFilters(new InputFilter[]{ new InputFilter.LengthFilter(55) });
            answers.add(e);
            answerBox.addView(e);
        }};
        addAnswer.run();
        addAnswer.run();
        final Button more = new Button(act);
        more.setText("Add another answer");
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                addAnswer.run();
                if (answers.size() >= 10) more.setVisibility(View.GONE);
            }
        });
        col.addView(more);
        TextView dl = new TextView(act);
        dl.setText("Duration");
        dl.setPadding(0, (int) (8 * d), 0, 0);
        col.addView(dl);
        final Spinner dur = new Spinner(act);
        ArrayAdapter<String> da = new ArrayAdapter<>(act, android.R.layout.simple_spinner_item, DURATIONS);
        da.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        dur.setAdapter(da);
        dur.setSelection(3);
        col.addView(dur);
        final CheckBox multi = new CheckBox(act);
        multi.setText("Allow multiple answers");
        col.addView(multi);
        new M3Dialog.Builder(act).setTitle("Create a poll").setView(sv)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Post", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) {
                        try {
                            JSONArray as = new JSONArray();
                            for (EditText e : answers) {
                                String t = e.getText().toString().trim();
                                if (!t.isEmpty()) as.put(new JSONObject().put("poll_media", new JSONObject().put("text", t)));
                            }
                            String qt = question.getText().toString().trim();
                            if (qt.isEmpty() || as.length() < 1) { Actions.toast(act, "A poll needs a question and an answer"); return; }
                            JSONObject poll = new JSONObject()
                                    .put("question", new JSONObject().put("text", qt))
                                    .put("answers", as)
                                    .put("duration", HOURS[dur.getSelectedItemPosition()])
                                    .put("allow_multiselect", multi.isChecked())
                                    .put("layout_type", 1);
                            JSONObject body = new JSONObject().put("poll", poll).put("nonce", Snowflake.now()).put("tts", false).put("content", "");
                            App.get(act).api.post("/channels/" + channelId + "/messages", body, Actions.done(act, null));
                        } catch (Exception ignored) {}
                    }
                }).show();
    }
}
