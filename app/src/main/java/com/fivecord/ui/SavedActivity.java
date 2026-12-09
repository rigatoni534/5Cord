package com.fivecord.ui;

import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;

import com.fivecord.R;
import com.fivecord.Reminders;
import com.fivecord.model.Message;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.TimeFmt;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Discord's reminders (inbox): messages you asked to be reminded about, soonest first, from
 * GET /users/@me/saved-messages. Tap to jump to one; long-press to mark it done or change the time.
 */
public final class SavedActivity extends MessageListActivity {
    private final Map<String, Long> due = new HashMap<>();
    /** Test hook. */
    public static volatile SavedActivity lastShown;

    public int count() { return items.size(); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        lastShown = this;
        getActionBar().setTitle("Reminders");
        load();
    }

    private void load() {
        progress.setVisibility(android.view.View.VISIBLE);
        app.api.get("/users/@me/saved-messages", new Api.Callback() {
            @Override public void onResult(String body) {
                final List<Message> l = new ArrayList<>();
                Set<String> ids = new HashSet<>();
                due.clear();
                try {
                    JSONObject o = new JSONObject(body);
                    JSONArray a = o.optJSONArray("results");
                    if (a != null) for (int i = 0; i < a.length(); i++) {
                        JSONObject it = a.getJSONObject(i);
                        JSONObject sd = it.optJSONObject("save_data");
                        JSONObject mo = it.optJSONObject("message");
                        if (sd == null || mo == null || sd.isNull("due_at")) continue;
                        Message m = Message.parse(mo);
                        if (m.channelId == null) m.channelId = sd.optString("channel_id");
                        if (m.guildId == null && !sd.isNull("guild_id")) m.guildId = sd.optString("guild_id", null);
                        long d = TimeFmt.parseIso(sd.optString("due_at"));
                        due.put(m.id, d);
                        ids.add(m.id);
                        l.add(m);
                        // keep the phone's alarms in step with Discord (reminders made on other devices too)
                        if (d > System.currentTimeMillis() && Reminders.get(SavedActivity.this, m.id) == null) Reminders.fromSaved(SavedActivity.this, it);
                    }
                } catch (Exception ignored) {}
                Reminders.keepOnly(SavedActivity.this, ids);
                Collections.sort(l, new Comparator<Message>() {
                    @Override public int compare(Message x, Message y) { return Long.compare(due.get(x.id), due.get(y.id)); }
                });
                show(l, "No reminders.\nLong-press a message and pick \"Remind me\".");
            }
            @Override public void onError(ApiException e) { show(new ArrayList<Message>(), e.userMessage()); }
        });
    }

    @Override protected String where(Message m) {
        Long d = due.get(m.id);
        String w = super.where(m);
        if (d == null) return w;
        String when = d <= System.currentTimeMillis() ? "Overdue · " + TimeFmt.reminder(d) : "Due " + TimeFmt.reminder(d);
        return w != null ? when + "  ·  " + w : when;
    }

    @Override protected void onLongPress(final Message m) {
        BottomSheet s = new BottomSheet(this).title("Reminder");
        s.add(R.drawable.mi_check, "Mark done");
        long now = System.currentTimeMillis();
        for (String c : Reminders.CHOICES) s.add(R.drawable.mi_schedule, c + "  ·  " + TimeFmt.reminder(Reminders.dueFor(c, now)));
        s.show(new BottomSheet.OnPick() {
            @Override public void onPick(String a) {
                Api.Callback reload = new Api.Callback() {
                    @Override public void onResult(String r) { load(); }
                    @Override public void onError(ApiException e) { Actions.toast(SavedActivity.this, e.userMessage()); }
                };
                if (a.equals("Mark done")) { Reminders.remove(SavedActivity.this, m.channelId, m.id, reload); return; }
                String choice = a.substring(0, a.indexOf("  ·  "));
                com.fivecord.model.Channel c = store.channel(m.channelId);
                Reminders.set(SavedActivity.this, m, m.guildId, c != null ? (c.isPrivate() ? c.title() : "#" + c.name) : null,
                        Reminders.dueFor(choice, System.currentTimeMillis()), reload);
            }
        });
    }

    @Override public boolean onCreateOptionsMenu(Menu m) {
        m.add(0, 1, 0, "Refresh").setIcon(R.drawable.mi_refresh).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == 1) { load(); return true; }
        return super.onOptionsItemSelected(item);
    }
}
