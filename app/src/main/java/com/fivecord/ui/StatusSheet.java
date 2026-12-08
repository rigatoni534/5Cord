package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.drawable.GradientDrawable;
import android.text.InputFilter;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Emoji;
import com.fivecord.model.Sticker;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;

import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/**
 * "You" menu: pick online / idle / do not disturb / invisible, set or clear a custom status,
 * and reach your profile. Every change is one user action: the account setting is saved with
 * PATCH /users/@me/settings and this session's presence follows over the gateway (op 3).
 */
public final class StatusSheet {
    private StatusSheet() {}

    static final String[] STATUSES = { "online", "idle", "dnd", "invisible" };
    static final String[] LABELS = { "Online", "Idle", "Do Not Disturb", "Invisible" };
    /** For tests: the custom status dialog shown most recently. */
    public static volatile AlertDialog lastDialog;

    public static String label(String status) {
        for (int i = 0; i < STATUSES.length; i++) if (STATUSES[i].equals(status)) return LABELS[i];
        return "Online";
    }

    /** Coloured status dot for menus (invisible = grey ring). */
    public static GradientDrawable dot(Activity act, String status, int sizeDp) {
        float d = act.getResources().getDisplayMetrics().density;
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        int px = (int) (sizeDp * d);
        g.setSize(px, px);
        if ("invisible".equals(status)) {
            g.setColor(0);
            g.setStroke((int) (3 * d), MembersActivity.statusColor("offline"));
        } else g.setColor(MembersActivity.statusColor(status));
        return g;
    }

    public static void show(final Activity act) {
        final App app = App.get(act);
        final Store store = app.store;
        if (store.me == null) return;
        BottomSheet sheet = new BottomSheet(act);
        String custom = Store.customStatusText(store.myCustomText, store.myCustomEmoji);
        sheet.title(store.me.displayName() + " · " + label(store.myStatus) + (custom != null ? " · " + custom : ""));
        for (int i = 0; i < STATUSES.length; i++) sheet.add(dot(act, STATUSES[i], 14), LABELS[i]);
        sheet.add(R.drawable.mi_emoji_emotions, custom != null ? "Edit custom status" : "Set a custom status");
        if (custom != null) sheet.add(R.drawable.mi_close, "Clear custom status");
        sheet.add(R.drawable.mi_people, "Friends");
        sheet.add(R.drawable.mi_account_circle, "View profile");
        sheet.add(R.drawable.mi_edit, "Edit profile");
        sheet.add(R.drawable.mi_group, "Switch account");
        sheet.show(new BottomSheet.OnPick() {
            @Override public void onPick(String label) {
                for (int i = 0; i < LABELS.length; i++) if (LABELS[i].equals(label)) { setStatus(act, STATUSES[i]); return; }
                if (label.endsWith("custom status") && label.startsWith("Clear")) setCustom(act, null, null, 0);
                else if (label.endsWith("custom status")) customDialog(act);
                else if (label.equals("Friends")) act.startActivity(new android.content.Intent(act, FriendsActivity.class));
                else if (label.equals("View profile")) ProfileSheet.show(act, store.me, null);
                else if (label.equals("Edit profile")) act.startActivity(new android.content.Intent(act, EditProfileActivity.class));
                else if (label.equals("Switch account")) accounts(act);
            }
        });
    }

    /** Saved accounts: tap one to switch, or add another. */
    public static void accounts(final Activity act) {
        final App app = App.get(act);
        final java.util.Map<String, String> tokens = new java.util.HashMap<>();
        BottomSheet sheet = new BottomSheet(act).title("Accounts");
        String current = app.accountId();
        for (org.json.JSONObject a : app.accounts()) {
            String name = a.optString("global_name", "");
            String user = a.optString("username", "?");
            String label = (name.isEmpty() ? user : name + " (" + user + ")");
            boolean isCurrent = a.optString("id").equals(current);
            if (isCurrent) label += " · current";
            tokens.put(label, isCurrent ? null : a.optString("token"));
            sheet.add(isCurrent ? R.drawable.mi_check : R.drawable.mi_account_circle, label);
        }
        sheet.add(R.drawable.mi_person_add, "Add an account");
        sheet.show(new BottomSheet.OnPick() {
            @Override public void onPick(String label) {
                if (label.equals("Add an account")) {
                    act.startActivity(new android.content.Intent(act, LoginActivity.class).putExtra(LoginActivity.EXTRA_ADD_ACCOUNT, true));
                    return;
                }
                String tok = tokens.get(label);
                if (tok == null) return;
                app.switchAccount(tok);
                android.content.Intent i = new android.content.Intent(act, MainActivity.class);
                i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
                act.startActivity(i);
            }
        });
    }

    static void setStatus(final Activity act, final String status) {
        final App app = App.get(act);
        final Store store = app.store;
        final String before = store.myStatus;
        if (status.equals(before)) return;
        store.myStatus(status, store.myCustomText, store.myCustomEmoji);
        app.gateway.setPresence(status, store.myCustomText, store.myCustomEmoji);
        try {
            app.api.patch("/users/@me/settings", new JSONObject().put("status", status), new Api.Callback() {
                @Override public void onResult(String body) {}
                @Override public void onError(ApiException e) {
                    // this session keeps the new status; other devices may not see it
                    Toast.makeText(act, "Couldn't save your status: " + e.userMessage(), Toast.LENGTH_LONG).show();
                }
            });
        } catch (Exception ignored) {}
    }

    /** expiresMs 0 = don't clear. text and emoji null = clear the custom status. */
    static void setCustom(final Activity act, final String text, final String emoji, long expiresMs) {
        final App app = App.get(act);
        final Store store = app.store;
        final String oldText = store.myCustomText, oldEmoji = store.myCustomEmoji;
        store.myStatus(null, text, emoji);
        app.gateway.setPresence(store.myStatus, text, emoji);
        try {
            Object cs = JSONObject.NULL;
            if (text != null || emoji != null) {
                JSONObject o = new JSONObject();
                if (text != null) o.put("text", text);
                if (emoji != null) o.put("emoji_name", emoji);
                if (expiresMs > 0) o.put("expires_at", iso(expiresMs));
                cs = o;
            }
            app.api.patch("/users/@me/settings", new JSONObject().put("custom_status", cs), new Api.Callback() {
                @Override public void onResult(String body) {}
                @Override public void onError(ApiException e) {
                    store.myStatus(null, oldText, oldEmoji);
                    app.gateway.setPresence(store.myStatus, oldText, oldEmoji);
                    Toast.makeText(act, "Couldn't save your custom status: " + e.userMessage(), Toast.LENGTH_LONG).show();
                }
            });
        } catch (Exception ignored) {}
    }

    static String iso(long ms) {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
        f.setTimeZone(TimeZone.getTimeZone("UTC"));
        return f.format(new Date(ms));
    }

    static void customDialog(final Activity act) {
        final App app = App.get(act);
        final Store store = app.store;
        float d = act.getResources().getDisplayMetrics().density;
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (20 * d), (int) (8 * d), (int) (20 * d), 0);

        LinearLayout row = new LinearLayout(act);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        final Button emojiBtn = new Button(act, null, android.R.attr.borderlessButtonStyle);
        final String[] emoji = { store.myCustomEmoji };
        emojiBtn.setText(emoji[0] != null ? emoji[0] : "");
        emojiBtn.setTextSize(22);
        if (emoji[0] == null) emojiBtn.setCompoundDrawables(com.fivecord.util.Icons.get(act, R.drawable.mi_emoji_emotions,
                act.getResources().getColor(R.color.text_muted), 24), null, null, null);
        emojiBtn.setContentDescription("Pick an emoji");
        row.addView(emojiBtn, new LinearLayout.LayoutParams((int) (56 * d), (int) (56 * d)));
        final EditText text = new EditText(act);
        text.setHint("What's on your mind?");
        text.setSingleLine(true);
        text.setFilters(new InputFilter[] { new InputFilter.LengthFilter(128) });
        if (store.myCustomText != null) { text.setText(store.myCustomText); text.setSelection(text.length()); }
        row.addView(text, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        col.addView(row);

        TextView clearLabel = new TextView(act);
        clearLabel.setText("Clear after");
        clearLabel.setTextColor(act.getResources().getColor(R.color.text_muted));
        clearLabel.setPadding(0, (int) (12 * d), 0, 0);
        col.addView(clearLabel);
        final Spinner after = new Spinner(act);
        final String[] choices = { "Today", "4 hours", "1 hour", "30 minutes", "Don't clear" };
        ArrayAdapter<String> ad = new ArrayAdapter<>(act, android.R.layout.simple_spinner_item, choices);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        after.setAdapter(ad);
        after.setSelection(4);
        col.addView(after);

        emojiBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new EmojiPicker(act, null, false, new EmojiPicker.Listener() {
                    @Override public void onEmoji(Emoji e) {
                        if (e.isCustom()) {
                            Toast.makeText(act, "Pick a standard emoji for your status.", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        emoji[0] = e.name;
                        emojiBtn.setCompoundDrawables(null, null, null, null);
                        emojiBtn.setText(e.name);
                    }
                    @Override public void onSticker(Sticker s) {}
                }).show();
            }
        });

        AlertDialog dlg = new AlertDialog.Builder(act)
                .setTitle("Set a custom status")
                .setView(col)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) {
                        String t = text.getText().toString().trim();
                        String tx = t.isEmpty() ? null : t;
                        long exp = expiry(after.getSelectedItemPosition());
                        setCustom(act, tx, emoji[0], tx == null && emoji[0] == null ? 0 : exp);
                    }
                }).create();
        dlg.show();
        lastDialog = dlg;
    }

    /** Matches the order of the "Clear after" choices. */
    static long expiry(int choice) {
        long now = System.currentTimeMillis();
        switch (choice) {
            case 0: {
                Calendar c = Calendar.getInstance();
                c.add(Calendar.DAY_OF_YEAR, 1);
                c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
                return c.getTimeInMillis();
            }
            case 1: return now + 4 * 3600_000L;
            case 2: return now + 3600_000L;
            case 3: return now + 30 * 60_000L;
            default: return 0;
        }
    }
}
