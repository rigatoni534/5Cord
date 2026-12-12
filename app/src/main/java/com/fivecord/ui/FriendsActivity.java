package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.Store.Relationship;
import com.fivecord.model.User;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.Icons;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** Friends: online / all / pending requests / blocked, plus "add friend" by username. */
public final class FriendsActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    static final int ONLINE = 0, ALL = 1, PENDING = 2, BLOCKED = 3;
    private static final String[] TAB_NAMES = { "Online", "All", "Pending", "Blocked" };

    private App app;
    private Store store;
    private float density;
    private int tab = ONLINE;
    private final List<Relationship> rows = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private final TextView[] tabs = new TextView[4];
    private final View[] bars = new View[4];
    private TextView empty;
    /** For tests: the add-friend / confirm dialog shown most recently. */
    public static volatile AlertDialog lastDialog;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.get(this);
        store = app.store;
        density = getResources().getDisplayMetrics().density;
        getActionBar().setDisplayHomeAsUpEnabled(true);
        getActionBar().setTitle("Friends");
        if (b != null) tab = b.getInt("tab", ONLINE);
        else if (getIntent().hasExtra("tab")) tab = getIntent().getIntExtra("tab", ONLINE);
        else if (store.incomingRequests() > 0) tab = PENDING;

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);

        // Material tab strip under the app bar
        LinearLayout strip = new LinearLayout(this);
        strip.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg_darker));
        strip.setElevation(dp(4));
        for (int i = 0; i < 4; i++) {
            final int which = i;
            FrameLayout cell = new FrameLayout(this);
            cell.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
            cell.setTag("tab_" + i);
            TextView t = new TextView(this);
            t.setGravity(Gravity.CENTER);
            t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            t.setAllCaps(true);
            t.setSingleLine(true);
            cell.addView(t, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            View bar = new View(this);
            bar.setBackgroundColor(com.fivecord.util.Palette.c(R.color.accent_light));
            cell.addView(bar, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(2), Gravity.BOTTOM));
            cell.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { selectTab(which); } });
            tabs[i] = t;
            bars[i] = bar;
            strip.addView(cell, new LinearLayout.LayoutParams(0, dp(48), 1f));
        }
        col.addView(strip);

        ListView list = new ListView(this);
        list.setDivider(null);
        list.setCacheColorHint(0);
        list.setAdapter(adapter);
        list.setClipToPadding(false);
        list.setPadding(0, dp(4), 0, dp(88));
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) {
                Relationship r = rows.get(pos);
                if (r.user != null) ProfileSheet.show(FriendsActivity.this, r.user, null);
            }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) { more(rows.get(pos)); return true; }
        });
        col.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(col);

        empty = new TextView(this);
        empty.setGravity(Gravity.CENTER);
        empty.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        empty.setPadding(dp(32), dp(96), dp(32), dp(32));
        root.addView(empty, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageButton fab = new ImageButton(this);
        fab.setTag("fab");
        fab.setBackground(com.fivecord.util.Palette.drawable(R.drawable.fab_bg));
        fab.setImageDrawable(Icons.get(this, R.drawable.mi_person_add, com.fivecord.util.Palette.get().onAccent, 24));
        fab.setScaleType(ImageView.ScaleType.CENTER);
        fab.setElevation(dp(6));
        fab.setContentDescription("Add friend");
        fab.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { addDialog(); } });
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(dp(56), dp(56), Gravity.BOTTOM | Gravity.RIGHT);
        fl.setMargins(dp(16), dp(16), dp(16), dp(16));
        root.addView(fab, fl);
        setContentView(root);
        selectTab(tab);
    }

    private int dp(float v) { return (int) (v * density); }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putInt("tab", tab);
    }

    private final Store.Listener listener = new Store.Listener() {
        @Override public void onRelationships() { refresh(); }
        @Override public void onPresence(String userId) { if (tab == ONLINE || tab == ALL) refresh(); }
        @Override public void onStateChanged() { refresh(); }
    };

    @Override protected void onResume() {
        super.onResume();
        store.addListener(listener);
        refresh();
    }

    @Override protected void onPause() {
        super.onPause();
        store.removeListener(listener);
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    void selectTab(int t) {
        tab = t;
        for (int i = 0; i < 4; i++) {
            tabs[i].setTextColor(com.fivecord.util.Palette.c(i == t ? R.color.text_bright : R.color.text_muted));
            bars[i].setVisibility(i == t ? View.VISIBLE : View.INVISIBLE);
        }
        refresh();
    }

    public int rowCount() { return rows.size(); }

    void refresh() {
        int pending = store.incomingRequests();
        for (int i = 0; i < 4; i++) tabs[i].setText(i == PENDING && pending > 0 ? TAB_NAMES[i] + " " + pending : TAB_NAMES[i]);
        rows.clear();
        for (Relationship r : store.relationships.values()) {
            switch (tab) {
                case ONLINE: if (r.type == Relationship.FRIEND && !"offline".equals(store.presence(r.id))) rows.add(r); break;
                case ALL: if (r.type == Relationship.FRIEND) rows.add(r); break;
                case PENDING: if (r.type == Relationship.INCOMING || r.type == Relationship.OUTGOING) rows.add(r); break;
                default: if (r.type == Relationship.BLOCKED) rows.add(r);
            }
        }
        Collections.sort(rows, new Comparator<Relationship>() {
            @Override public int compare(Relationship a, Relationship b) {
                if (a.type != b.type) return a.type == Relationship.INCOMING ? -1 : b.type == Relationship.INCOMING ? 1 : a.type - b.type;
                return a.name().toLowerCase(Locale.ROOT).compareTo(b.name().toLowerCase(Locale.ROOT));
            }
        });
        adapter.notifyDataSetChanged();
        if (!rows.isEmpty()) empty.setVisibility(View.GONE);
        else {
            empty.setVisibility(View.VISIBLE);
            if (!store.ready) empty.setText("Connecting to Discord…");
            else empty.setText(tab == ONLINE ? "No friends are online right now."
                    : tab == ALL ? "No friends yet. Tap + to add someone by username."
                    : tab == PENDING ? "No pending friend requests." : "You haven't blocked anyone.");
        }
        int online = 0;
        for (Relationship r : store.relationships.values()) if (r.type == Relationship.FRIEND && !"offline".equals(store.presence(r.id))) online++;
        getActionBar().setSubtitle(online + " online");
    }

    // ---- actions (each one is a single tap by the user) -----------------------------

    private void accept(final Relationship r) {
        if (r.user == null) return;
        addById(this, r.user, null, null);
    }

    /** Send a friend request to a user by id, or accept theirs if they already sent one. */
    static void addById(final Activity act, final User u, final Runnable ok, final Runnable failed) {
        final App app = App.get(act);
        app.api.put("/users/@me/relationships/" + u.id, new JSONObject(), new Api.Callback() {
            @Override public void onResult(String body) {
                Relationship old = app.store.relationship(u.id);
                Relationship r = new Relationship();
                r.id = u.id;
                r.user = u;
                r.type = old != null && old.type == Relationship.INCOMING ? Relationship.FRIEND : Relationship.OUTGOING;
                if (old != null) r.nickname = old.nickname;
                app.store.relationshipAdd(r);
                if (ok != null) ok.run();
            }
            @Override public void onError(ApiException e) {
                Toast.makeText(act, friendError(e), Toast.LENGTH_LONG).show();
                if (failed != null) failed.run();
            }
        });
    }

    /** Static versions for the profile sheet: remove / ignore / cancel / unblock, and block. */
    static void removeRel(final Activity act, final String userId, final String done) {
        final App app = App.get(act);
        app.api.delete("/users/@me/relationships/" + userId, new Api.Callback() {
            @Override public void onResult(String body) {
                app.store.relationshipRemove(userId);
                if (done != null) Toast.makeText(act, done, Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(ApiException e) { Toast.makeText(act, friendError(e), Toast.LENGTH_LONG).show(); }
        });
    }

    /** Friend nickname: only you see it (friends list, DMs). Empty clears it. */
    static void editNickname(final Activity act, final User u) {
        final App app = App.get(act);
        Relationship r = app.store.relationship(u.id);
        Actions.prompt(act, "Friend nickname", "Only you can see this. It shows in your friends list and DMs. Leave empty to remove it.",
                r != null ? r.nickname : null, u.displayName(), "Save", new Actions.Text() {
            @Override public void got(String s) {
                final String n = s.trim();
                try {
                    app.api.patch("/users/@me/relationships/" + u.id, new JSONObject().put("nickname", n.isEmpty() ? JSONObject.NULL : n), new Api.Callback() {
                        @Override public void onResult(String body) {
                            app.store.relationshipUpdate(u.id, 0, n.isEmpty() ? null : n);
                            Toast.makeText(act, n.isEmpty() ? "Nickname removed" : "Nickname saved", Toast.LENGTH_SHORT).show();
                        }
                        @Override public void onError(ApiException e) { Toast.makeText(act, friendError(e), Toast.LENGTH_LONG).show(); }
                    });
                } catch (Exception ignored) {}
            }
        });
    }

    static void blockUser(final Activity act, final User u) {
        final App app = App.get(act);
        try {
            app.api.put("/users/@me/relationships/" + u.id, new JSONObject().put("type", Relationship.BLOCKED), new Api.Callback() {
                @Override public void onResult(String body) {
                    Relationship b = new Relationship();
                    b.id = u.id; b.user = u; b.type = Relationship.BLOCKED;
                    app.store.relationshipAdd(b);
                    Toast.makeText(act, "Blocked " + u.displayName(), Toast.LENGTH_SHORT).show();
                }
                @Override public void onError(ApiException e) { Toast.makeText(act, friendError(e), Toast.LENGTH_LONG).show(); }
            });
        } catch (Exception ignored) {}
    }

    /** Remove a friend, ignore / cancel a request, or unblock: all the same DELETE. */
    private void remove(final Relationship r, final String done) {
        app.api.delete("/users/@me/relationships/" + r.id, new Api.Callback() {
            @Override public void onResult(String body) {
                store.relationshipRemove(r.id);
                if (done != null) Toast.makeText(FriendsActivity.this, done, Toast.LENGTH_SHORT).show();
            }
            @Override public void onError(ApiException e) {
                Toast.makeText(FriendsActivity.this, friendError(e), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void block(final Relationship r) {
        try {
            app.api.put("/users/@me/relationships/" + r.id, new JSONObject().put("type", Relationship.BLOCKED), new Api.Callback() {
                @Override public void onResult(String body) {
                    Relationship b = new Relationship();
                    b.id = r.id; b.user = r.user; b.type = Relationship.BLOCKED;
                    store.relationshipAdd(b);
                }
                @Override public void onError(ApiException e) {
                    Toast.makeText(FriendsActivity.this, friendError(e), Toast.LENGTH_LONG).show();
                }
            });
        } catch (Exception ignored) {}
    }

    private void confirm(String title, String msg, String yes, final Runnable go) {
        AlertDialog d = new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
                .setNegativeButton("Cancel", null)
                .setPositiveButton(yes, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) { go.run(); }
                }).create();
        d.show();
        lastDialog = d;
    }

    void more(final Relationship r) {
        BottomSheet sheet = new BottomSheet(this).title(r.name());
        if (r.user != null && r.type != Relationship.BLOCKED) sheet.add(R.drawable.mi_chat, "Message");
        if (r.user != null) sheet.add(R.drawable.mi_account_circle, "View profile");
        if (r.type == Relationship.FRIEND && r.user != null) sheet.add(R.drawable.mi_badge, "Friend nickname");
        if (r.type == Relationship.FRIEND) sheet.add(R.drawable.mi_close, "Remove friend");
        if (r.type == Relationship.INCOMING) { sheet.add(R.drawable.mi_check, "Accept"); sheet.add(R.drawable.mi_close, "Ignore"); }
        if (r.type == Relationship.OUTGOING) sheet.add(R.drawable.mi_close, "Cancel request");
        if (r.type == Relationship.BLOCKED) sheet.add(R.drawable.mi_close, "Unblock");
        else sheet.add(R.drawable.mi_block, "Block");
        sheet.show(new BottomSheet.OnPick() {
            @Override public void onPick(String label) {
                switch (label) {
                    case "Message": ProfileSheet.openDm(FriendsActivity.this, r.user, null); break;
                    case "View profile": ProfileSheet.show(FriendsActivity.this, r.user, null); break;
                    case "Friend nickname": editNickname(FriendsActivity.this, r.user); break;
                    case "Remove friend":
                        confirm("Remove '" + r.name() + "'", "Are you sure you want to remove " + r.name() + " from your friends?", "Remove friend",
                                new Runnable() { @Override public void run() { remove(r, "Removed " + r.name()); } });
                        break;
                    case "Accept": accept(r); break;
                    case "Ignore": remove(r, null); break;
                    case "Cancel request": remove(r, null); break;
                    case "Unblock": remove(r, "Unblocked " + r.name()); break;
                    case "Block":
                        confirm("Block " + r.name() + "?", "They won't be able to message you or send you friend requests, and they'll be removed from your friends.", "Block",
                                new Runnable() { @Override public void run() { block(r); } });
                        break;
                    default:
                }
            }
        });
    }

    void addDialog() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        TextView hint = new TextView(this);
        hint.setText("You can add friends with their Discord username.");
        hint.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        box.addView(hint);
        final EditText name = new EditText(this);
        name.setHint("Username");
        name.setSingleLine(true);
        name.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        box.addView(name);
        final AlertDialog d = new AlertDialog.Builder(this).setTitle("Add friend").setView(box)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Send request", null).create();
        d.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface di) {
                d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { sendRequest(d, name); }
                });
            }
        });
        d.show();
        lastDialog = d;
    }

    private void sendRequest(final AlertDialog d, final EditText field) {
        String raw = field.getText().toString().trim();
        if (raw.startsWith("@")) raw = raw.substring(1);
        if (raw.isEmpty()) { field.setError("Enter a username"); return; }
        final String shown = raw;
        JSONObject body = new JSONObject();
        try {
            int hash = raw.lastIndexOf('#');
            if (hash > 0 && raw.length() - hash == 5) { // legacy name#1234
                body.put("username", raw.substring(0, hash));
                body.put("discriminator", Integer.parseInt(raw.substring(hash + 1)));
            } else {
                body.put("username", raw.toLowerCase(Locale.ROOT));
                body.put("discriminator", JSONObject.NULL);
            }
        } catch (Exception e) { field.setError("That doesn't look like a username"); return; }
        final View send = d.getButton(AlertDialog.BUTTON_POSITIVE);
        send.setEnabled(false);
        app.api.post("/users/@me/relationships", body, new Api.Callback() {
            @Override public void onResult(String r) {
                d.dismiss();
                Toast.makeText(FriendsActivity.this, "Friend request sent to " + shown, Toast.LENGTH_SHORT).show();
                selectTab(PENDING);
            }
            @Override public void onError(ApiException e) {
                send.setEnabled(true);
                field.setError(friendError(e));
            }
        });
    }

    static String friendError(ApiException e) {
        switch (e.code) {
            case 80000: return "This user isn't accepting friend requests.";
            case 80001: return "You can't send this user a friend request.";
            case 80004: return "No user with that username. Check the spelling and capitals.";
            case 80007: return "You're already friends.";
            default:
        }
        if (e.status == 400 && e.code == 0) return "Discord wants a captcha check for this. Send the request from the official app or website.";
        return e.userMessage();
    }

    // ---- list --------------------------------------------------------------------

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return rows.size(); }
        @Override public Object getItem(int p) { return rows.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) v = LayoutInflater.from(FriendsActivity.this).inflate(R.layout.item_friend, parent, false);
            final Relationship r = rows.get(pos);
            ImageView av = (ImageView) v.findViewById(R.id.avatar);
            TextView name = (TextView) v.findViewById(R.id.name);
            TextView sub = (TextView) v.findViewById(R.id.sub);
            ImageButton a1 = (ImageButton) v.findViewById(R.id.action1);
            ImageButton a2 = (ImageButton) v.findViewById(R.id.action2);
            if (r.user != null) app.images.load(av, r.user.avatarOrDefault(128), dp(40), dp(40), true);
            else { av.setTag(R.id.tag_image_url, null); av.setImageResource(R.drawable.guild_bg); }
            name.setText(r.name());
            String status = store.presence(r.id);
            String uname = r.user != null && r.user.username != null ? r.user.username : "";
            int muted = com.fivecord.util.Palette.c(R.color.text_muted);
            switch (r.type) {
                case Relationship.FRIEND: {
                    String act = store.activity(r.id);
                    sub.setText(act != null && !"offline".equals(status) ? act : StatusSheet.label(status.equals("offline") ? "invisible" : status).replace("Invisible", "Offline"));
                    MembersActivity.styleDot(v.findViewById(R.id.status), status, com.fivecord.util.Palette.c(R.color.bg));
                    setAction(a1, R.drawable.mi_chat, muted, "Message " + r.name(), new View.OnClickListener() {
                        @Override public void onClick(View x) { ProfileSheet.openDm(FriendsActivity.this, r.user, null); }
                    });
                    setAction(a2, R.drawable.mi_more_vert, muted, "More", new View.OnClickListener() {
                        @Override public void onClick(View x) { more(r); }
                    });
                    break;
                }
                case Relationship.INCOMING:
                case Relationship.OUTGOING: {
                    boolean in = r.type == Relationship.INCOMING;
                    sub.setText((in ? "Incoming friend request" : "Outgoing friend request") + (uname.isEmpty() ? "" : " · " + uname));
                    v.findViewById(R.id.status).setVisibility(View.GONE);
                    if (in) setAction(a1, R.drawable.mi_check, 0xFF23A55A, "Accept", new View.OnClickListener() {
                        @Override public void onClick(View x) { accept(r); }
                    });
                    else a1.setVisibility(View.GONE);
                    setAction(a2, R.drawable.mi_close, 0xFFF23F43, in ? "Ignore" : "Cancel request", new View.OnClickListener() {
                        @Override public void onClick(View x) { remove(r, null); }
                    });
                    break;
                }
                default: {
                    sub.setText("Blocked" + (uname.isEmpty() ? "" : " · " + uname));
                    v.findViewById(R.id.status).setVisibility(View.GONE);
                    a1.setVisibility(View.GONE);
                    setAction(a2, R.drawable.mi_more_vert, muted, "More", new View.OnClickListener() {
                        @Override public void onClick(View x) { more(r); }
                    });
                }
            }
            return v;
        }

        private void setAction(ImageButton b, int icon, int color, String desc, View.OnClickListener l) {
            b.setVisibility(View.VISIBLE);
            b.setImageDrawable(Icons.get(FriendsActivity.this, icon, color, 24));
            b.setContentDescription(desc);
            b.setOnClickListener(l);
        }
    }
}
