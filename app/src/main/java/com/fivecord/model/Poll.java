package com.fivecord.model;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A message poll: question, up to 10 answers, expiry and vote counts. */
public final class Poll {
    public static final class Answer { public int id; public String text, emoji; }

    public String question;
    public final List<Answer> answers = new ArrayList<>();
    public long expiry;            // ms, 0 = none
    public boolean multiselect, finalized;
    public final Map<Integer, Integer> counts = new HashMap<>();
    public final Set<Integer> mine = new HashSet<>();

    public static Poll parse(JSONObject o) {
        if (o == null) return null;
        Poll p = new Poll();
        JSONObject q = o.optJSONObject("question");
        p.question = q != null ? q.optString("text", "") : "";
        JSONArray a = o.optJSONArray("answers");
        if (a != null) for (int i = 0; i < a.length(); i++) {
            JSONObject ao = a.optJSONObject(i);
            if (ao == null) continue;
            Answer x = new Answer();
            x.id = ao.optInt("answer_id", i + 1);
            JSONObject pm = ao.optJSONObject("poll_media");
            if (pm != null) {
                x.text = pm.optString("text", "");
                JSONObject e = pm.optJSONObject("emoji");
                if (e != null && User.str(e, "id") == null) x.emoji = User.str(e, "name");
            }
            p.answers.add(x);
        }
        String exp = User.str(o, "expiry");
        if (exp != null) p.expiry = com.fivecord.util.TimeFmt.parseIso(exp);
        p.multiselect = o.optBoolean("allow_multiselect", false);
        JSONObject r = o.optJSONObject("results");
        if (r != null) {
            p.finalized = r.optBoolean("is_finalized", false);
            JSONArray c = r.optJSONArray("answer_counts");
            if (c != null) for (int i = 0; i < c.length(); i++) {
                JSONObject co = c.optJSONObject(i);
                if (co == null) continue;
                p.counts.put(co.optInt("id"), co.optInt("count"));
                if (co.optBoolean("me_voted", false)) p.mine.add(co.optInt("id"));
            }
        }
        return p;
    }

    public boolean ended() { return finalized || (expiry > 0 && expiry < System.currentTimeMillis()); }

    public int total() {
        int n = 0;
        for (int c : counts.values()) n += c;
        return n;
    }

    /** Apply a MESSAGE_POLL_VOTE_ADD / REMOVE (mine = it was my vote). */
    public void vote(int answerId, boolean add, boolean byMe) {
        Integer c = counts.get(answerId);
        int n = (c == null ? 0 : c) + (add ? 1 : -1);
        counts.put(answerId, Math.max(0, n));
        if (byMe) { if (add) mine.add(answerId); else mine.remove(answerId); }
    }
}
