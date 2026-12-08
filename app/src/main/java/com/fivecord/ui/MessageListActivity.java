package com.fivecord.ui;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Message;
import com.fivecord.util.LinkTouch;
import com.fivecord.util.Markdown;
import com.fivecord.util.Snowflake;
import com.fivecord.util.TimeFmt;

import java.util.ArrayList;
import java.util.List;

/** A list of messages from anywhere (mentions inbox, bookmarks); tapping one jumps to it. */
public abstract class MessageListActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    protected App app;
    protected Store store;
    protected Markdown md;
    protected MessageExtras extras;
    protected final List<Message> items = new ArrayList<>();
    protected final BaseAdapter adapter = new Adapter();
    protected ListView list;
    protected TextView empty;
    protected ProgressBar progress;
    protected float density;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.get(this);
        store = app.store;
        density = getResources().getDisplayMetrics().density;
        md = new Markdown(this, store);
        extras = new MessageExtras(this, md, null);
        extras.maxW = getResources().getDisplayMetrics().widthPixels - dp(84);
        extras.maxH = dp(200);
        getActionBar().setDisplayHomeAsUpEnabled(true);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg));
        list = new ListView(this);
        list.setDivider(null);
        list.setAdapter(adapter);
        root.addView(list);
        empty = new TextView(this);
        empty.setGravity(Gravity.CENTER);
        empty.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        empty.setTextSize(16);
        empty.setPadding(dp(32), 0, dp(32), 0);
        empty.setVisibility(View.GONE);
        root.addView(empty, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        progress = new ProgressBar(this);
        root.addView(progress, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        setContentView(root);
        list.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { open(items.get(pos)); }
        });
        list.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override public boolean onItemLongClick(AdapterView<?> p, View v, int pos, long id) { onLongPress(items.get(pos)); return true; }
        });
    }

    protected void onLongPress(Message m) {}

    protected int dp(float v) { return (int) (v * density); }

    protected void show(List<Message> ms, String emptyText) {
        progress.setVisibility(View.GONE);
        items.clear();
        items.addAll(ms);
        adapter.notifyDataSetChanged();
        empty.setText(emptyText);
        empty.setVisibility(items.isEmpty() ? View.VISIBLE : View.GONE);
    }

    protected void open(Message m) {
        Channel c = store.channel(m.channelId);
        if (c == null) { Actions.toast(this, "That channel isn't available"); return; }
        Intent i = ChatActivity.intent(this, m.channelId, c.guildId, c.title());
        i.putExtra(ChatActivity.EXTRA_JUMP, m.id);
        startActivity(i);
    }

    /** "#channel · Server" or "@name" for a message's location. */
    protected String where(Message m) {
        Channel c = store.channel(m.channelId);
        if (c == null) return null;
        if (c.isPrivate()) return c.title();
        Guild g = store.guild(c.guildId);
        return "#" + c.name + (g != null ? " · " + g.name : "");
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return items.size(); }
        @Override public Object getItem(int i) { return items.get(i); }
        @Override public long getItemId(int i) { return i; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            if (v == null) {
                v = LayoutInflater.from(MessageListActivity.this).inflate(R.layout.item_message, parent, false);
                v.findViewById(R.id.content).setOnTouchListener(LinkTouch.INSTANCE);
            }
            Message m = items.get(pos);
            Channel c = store.channel(m.channelId);
            String gid = m.guildId != null ? m.guildId : c != null ? c.guildId : null;
            TextView reply = (TextView) v.findViewById(R.id.reply);
            String w = where(m);
            reply.setVisibility(w != null ? View.VISIBLE : View.GONE);
            reply.setText(w);
            ImageView av = (ImageView) v.findViewById(R.id.avatar);
            av.setVisibility(View.VISIBLE);
            av.setImageDrawable(null);
            int px = dp(40);
            if (m.author != null) app.images.load(av, m.author.avatarOrDefault(80), px, px, true);
            ((TextView) v.findViewById(R.id.author)).setText(store.displayName(gid, m.author, m.nick));
            ((TextView) v.findViewById(R.id.time)).setText(TimeFmt.message(MessageListActivity.this, Snowflake.time(m.id)));
            TextView content = (TextView) v.findViewById(R.id.content);
            CharSequence text = md.render(m.content != null ? m.content : "", gid);
            content.setText(text);
            content.setVisibility(TextUtils.isEmpty(text) ? View.GONE : View.VISIBLE);
            com.fivecord.util.EmojiSpan.bind(content, app.images);
            extras.guildId = gid;
            extras.bind(m, (LinearLayout) v.findViewById(R.id.attachments), (FlowLayout) v.findViewById(R.id.reactions));
            v.findViewById(R.id.reactions).setVisibility(View.GONE);
            v.setBackground(com.fivecord.util.Palette.drawable(R.drawable.row_bg));
            v.setPadding(dp(14), dp(6), dp(14), dp(6));
            return v;
        }
    }
}
