package com.fivecord.ui;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Parcelable;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.User;
import com.fivecord.util.Perms;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * "Share to 12Cord" from other apps: pick a DM or channel, then the chat opens with the
 * shared text in the message box and the shared files attached, ready to review and send.
 * Nothing is sent without pressing Send.
 */
public final class ShareActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    private App app;
    private Store store;
    private final List<Channel> all = new ArrayList<>(), shown = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private EditText filter;
    private TextView empty;
    private String text;
    private final ArrayList<Uri> uris = new ArrayList<>();
    private float density;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.get(this);
        if (!app.loggedIn()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
            return;
        }
        store = app.store;
        density = getResources().getDisplayMetrics().density;
        readIntent(getIntent());
        if (text == null && uris.isEmpty()) { finish(); return; }

        getActionBar().setTitle("Share to…");
        String what = uris.isEmpty() ? "text" : uris.size() == 1 ? "1 file" : uris.size() + " files";
        if (text != null && !uris.isEmpty()) what += " and text";
        getActionBar().setSubtitle(what);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg));
        filter = new EditText(this);
        filter.setHint("Search channels and DMs");
        filter.setSingleLine(true);
        filter.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
        filter.setHintTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        filter.setBackground(com.fivecord.util.Palette.drawable(R.drawable.input_bg));
        int p = (int) (10 * density);
        filter.setPadding(p + 2, p, p + 2, p);
        LinearLayout.LayoutParams fl = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        fl.setMargins(p, p, p, p / 2);
        root.addView(filter, fl);
        empty = new TextView(this);
        empty.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        empty.setPadding(p * 2, p, p * 2, p);
        root.addView(empty);
        ListView list = new ListView(this);
        list.setDivider(null);
        list.setCacheColorHint(0);
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);

        filter.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { applyFilter(); }
        });
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> parent, View v, int pos, long id) { share(shown.get(pos)); }
        });
        rebuild();
    }

    @Override protected void onResume() {
        super.onResume();
        if (store != null) store.addListener(listener);
        if (store != null) rebuild();
    }

    @Override protected void onPause() {
        super.onPause();
        if (store != null) store.removeListener(listener);
    }

    private final Store.Listener listener = new Store.Listener() {
        @Override public void onGuildsChanged() { rebuild(); }
        @Override public void onStateChanged() { rebuild(); }
    };

    @SuppressWarnings("deprecation")
    private void readIntent(Intent i) {
        String action = i.getAction();
        CharSequence t = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        String subject = i.getStringExtra(Intent.EXTRA_SUBJECT);
        if (t != null && t.length() > 0) text = t.toString();
        if (text != null && subject != null && subject.length() > 0 && !text.contains(subject)) text = subject + "\n" + text;
        if (Intent.ACTION_SEND.equals(action)) {
            Parcelable p = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (p instanceof Uri) uris.add((Uri) p);
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Parcelable> l = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (l != null) for (Parcelable p : l) if (p instanceof Uri && !uris.contains(p)) uris.add((Uri) p);
        }
        // never pick up our own private files through a crafted share
        String own = getApplicationInfo().dataDir;
        for (int k = uris.size() - 1; k >= 0; k--) {
            Uri u = uris.get(k);
            if (!"file".equals(u.getScheme())) continue;
            String path;
            try { path = new java.io.File(u.getPath()).getCanonicalPath(); } catch (Exception e) { path = null; }
            if (path == null || path.equals(own) || path.startsWith(own + "/")) uris.remove(k);
        }
    }

    private void rebuild() {
        all.clear();
        all.addAll(store.privates);
        for (Guild g : store.guilds) {
            for (Channel c : g.channels) {
                if (!c.isText()) continue;
                if (c.myPerms != -1 && !(Perms.has(c.myPerms, Perms.VIEW_CHANNEL) && Perms.has(c.myPerms, Perms.SEND_MESSAGES))) continue;
                all.add(c);
            }
        }
        applyFilter();
    }

    private void applyFilter() {
        String q = filter.getText().toString().trim().toLowerCase(Locale.ROOT);
        shown.clear();
        for (Channel c : all) {
            if (q.length() == 0 || label(c).toLowerCase(Locale.ROOT).contains(q) || sub(c).toLowerCase(Locale.ROOT).contains(q)) shown.add(c);
        }
        adapter.notifyDataSetChanged();
        if (all.isEmpty()) empty.setText(store.state == Store.ConnState.CONNECTED ? "No channels you can post in." : "Connecting to Discord…");
        else empty.setText(shown.isEmpty() ? "No matches." : "");
        empty.setVisibility(empty.getText().length() == 0 ? View.GONE : View.VISIBLE);
    }

    private String label(Channel c) {
        if (c.type == Channel.DM && !c.recipients.isEmpty()) return c.recipients.get(0).displayName();
        return c.isPrivate() ? c.title() : "#" + c.name;
    }

    private String sub(Channel c) {
        if (c.isPrivate()) return c.type == Channel.GROUP_DM ? "Group DM" : "Direct message";
        Guild g = store.guild(c.guildId);
        return g != null ? g.name : "";
    }

    private void share(Channel c) {
        Intent i = ChatActivity.intent(this, c.id, c.guildId, c.title());
        if (text != null) i.putExtra(ChatActivity.EXTRA_SHARE_TEXT, text);
        if (!uris.isEmpty()) {
            i.putParcelableArrayListExtra(ChatActivity.EXTRA_SHARE_FILES, uris);
            // pass on our read access to the shared files
            ClipData clip = ClipData.newRawUri("shared", uris.get(0));
            for (int k = 1; k < uris.size(); k++) clip.addItem(new ClipData.Item(uris.get(k)));
            i.setClipData(clip);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        }
        startActivity(i);
        finish();
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int i) { return shown.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) v = LayoutInflater.from(ShareActivity.this).inflate(R.layout.item_channel, parent, false);
            Channel c = shown.get(pos);
            TextView name = (TextView) v.findViewById(R.id.name);
            TextView sub = (TextView) v.findViewById(R.id.sub);
            ImageView av = (ImageView) v.findViewById(R.id.avatar);
            v.findViewById(R.id.badge).setVisibility(View.GONE);
            name.setText(label(c));
            name.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright));
            sub.setVisibility(View.VISIBLE);
            sub.setText(sub(c));
            av.setVisibility(View.VISIBLE);
            int px = (int) (36 * density);
            if (c.type == Channel.DM && !c.recipients.isEmpty()) {
                app.images.load(av, c.recipients.get(0).avatarOrDefault(128), px, px, true);
            } else if (c.type == Channel.GROUP_DM && c.icon == null && !c.recipients.isEmpty()) {
                List<String> urls = new ArrayList<>();
                for (User u : c.recipients) urls.add(u.avatarOrDefault(128));
                app.images.loadCollage(av, urls, px);
            } else if (c.type == Channel.GROUP_DM) {
                app.images.load(av, User.cdn + "/channel-icons/" + c.id + "/" + c.icon + ".png?size=128", px, px, true);
            } else {
                Guild g = store.guild(c.guildId);
                String url = g != null ? g.iconUrl(64) : null;
                if (url != null) app.images.load(av, url, px, px, true);
                else { av.setTag(R.id.tag_image_url, null); av.setImageResource(R.drawable.guild_bg); }
            }
            return v;
        }
    }
}
