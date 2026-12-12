package com.fivecord.ui;

import android.app.Activity;
import android.os.Bundle;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.service.NotifyActions;
import com.fivecord.util.Icons;
import com.fivecord.util.Palette;

import java.util.List;

/**
 * Reply from a notification on Android 5 and 6 (they can't type inside the notification):
 * a small popup over whatever's on screen with the last messages and a text box.
 */
public final class QuickReplyActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    public static final String EXTRA_TITLE = "title";
    /** Test hook. */
    public static volatile QuickReplyActivity last;
    private String channelId;
    private EditText input;
    private boolean sending;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        last = this;
        channelId = getIntent().getStringExtra(NotifyActions.EXTRA_CHANNEL);
        if (channelId == null) { finish(); return; }
        float d = getResources().getDisplayMetrics().density;
        Palette p = Palette.get();
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (16 * d), (int) (14 * d), (int) (16 * d), (int) (12 * d));
        col.setBackground(Palette.round(p.bg, 8 * d));
        TextView title = new TextView(this);
        title.setText(getIntent().getStringExtra(EXTRA_TITLE));
        title.setTextColor(p.textBright);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        title.setSingleLine(true);
        col.addView(title);
        List<String> lines = App.get(this).notifier.lines(channelId);
        TextView msgs = new TextView(this);
        msgs.setTag("quick_reply_lines");
        StringBuilder sb = new StringBuilder();
        for (String l : lines) { if (sb.length() > 0) sb.append('\n'); sb.append(l); }
        msgs.setText(sb);
        msgs.setTextColor(p.text);
        msgs.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        msgs.setPadding(0, (int) (8 * d), 0, (int) (10 * d));
        msgs.setMaxLines(8);
        col.addView(msgs);
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        input = new EditText(this);
        input.setTag("quick_reply_input");
        input.setHint("Reply");
        input.setTextColor(p.textBright);
        input.setHintTextColor(p.textMuted);
        input.setBackground(Palette.drawable(R.drawable.input_bg));
        input.setPadding((int) (12 * d), (int) (8 * d), (int) (12 * d), (int) (8 * d));
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        input.setMaxLines(4);
        input.setImeOptions(EditorInfo.IME_ACTION_SEND);
        row.addView(input, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        ImageView send = new ImageView(this);
        send.setTag("quick_reply_send");
        send.setScaleType(ImageView.ScaleType.CENTER);
        send.setImageDrawable(Icons.get(this, R.drawable.mi_send, p.accent, 24));
        send.setContentDescription("Send");
        send.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { send(); } });
        row.addView(send, new LinearLayout.LayoutParams((int) (48 * d), (int) (48 * d)));
        col.addView(row);
        TextView open = new TextView(this);
        open.setText("Open chat");
        open.setTextColor(p.accent);
        open.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        open.setPadding(0, (int) (10 * d), 0, 0);
        open.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            startActivity(ChatActivity.intent(QuickReplyActivity.this, channelId, getIntent().getStringExtra("guild_id"),
                    getIntent().getStringExtra(EXTRA_TITLE)));
            finish();
        }});
        col.addView(open);
        setContentView(col);
        getWindow().setLayout((int) (Math.min(getResources().getDisplayMetrics().widthPixels - 32 * d, 420 * d)),
                WindowManager.LayoutParams.WRAP_CONTENT);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        input.requestFocus();
    }

    private void send() {
        String t = input.getText().toString().trim();
        if (t.isEmpty() || sending) return;
        sending = true;
        input.setEnabled(false);
        NotifyActions.send(this, channelId, t, new NotifyActions.Done() {
            @Override public void done(boolean ok) {
                sending = false;
                if (ok) finish(); else input.setEnabled(true);
            }
        });
    }
}
