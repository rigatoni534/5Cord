package com.fivecord.ui;

import android.os.Bundle;
import android.view.Menu;
import android.view.MenuItem;

import com.fivecord.R;
import com.fivecord.model.Message;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** Discord's inbox "Mentions" tab: recent messages that mentioned me (GET /users/@me/mentions). */
public final class MentionsActivity extends MessageListActivity {
    private boolean everyone = true, roles = true;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getActionBar().setTitle("Mentions");
        load();
    }

    private void load() {
        progress.setVisibility(android.view.View.VISIBLE);
        app.api.get("/users/@me/mentions?limit=25&roles=" + roles + "&everyone=" + everyone, new Api.Callback() {
            @Override public void onResult(String body) {
                List<Message> l = new ArrayList<>();
                try {
                    JSONArray a = new JSONArray(body);
                    for (int i = 0; i < a.length(); i++) l.add(Message.parse(a.getJSONObject(i)));
                } catch (Exception ignored) {}
                show(l, "Nothing here yet. When someone @mentions you, it shows up here.");
            }
            @Override public void onError(ApiException e) { show(new ArrayList<Message>(), e.userMessage()); }
        });
    }

    @Override public boolean onCreateOptionsMenu(Menu m) {
        m.add(0, 1, 0, "Include @everyone and @here").setCheckable(true).setChecked(everyone);
        m.add(0, 2, 0, "Include role mentions").setCheckable(true).setChecked(roles);
        m.add(0, 3, 0, "Refresh").setIcon(R.drawable.mi_refresh).setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case 1: everyone = !everyone; item.setChecked(everyone); load(); return true;
            case 2: roles = !roles; item.setChecked(roles); load(); return true;
            case 3: load(); return true;
            default: return super.onOptionsItemSelected(item);
        }
    }
}
