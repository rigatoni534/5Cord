package com.fivecord.ui;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Base64;
import android.util.TypedValue;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.Store;
import com.fivecord.model.Guild;
import com.fivecord.model.User;
import com.fivecord.net.Api;
import com.fivecord.net.ApiException;
import com.fivecord.util.ImagePrep;
import com.fivecord.util.Perms;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Edit your own profile: picture, display name, pronouns, bio, and this server's nickname. */
public final class EditProfileActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    private static final int REQ_AVATAR = 7;
    private App app;
    private Store store;
    private String guildId;
    private ImageView avatar;
    private EditText displayName, pronouns, bio, nick;
    private String origName = "", origPronouns = "", origBio = "", origNick = "";
    private String newAvatarData;   // data: URI once a new picture was picked
    private boolean saving;
    private float density;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        app = App.get(this);
        store = app.store;
        if (store.me == null) { Toast.makeText(this, "Not connected yet", Toast.LENGTH_SHORT).show(); finish(); return; }
        guildId = getIntent().getStringExtra("guild_id");
        density = getResources().getDisplayMetrics().density;
        getActionBar().setDisplayHomeAsUpEnabled(true);
        getActionBar().setTitle("Edit profile");

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(16), dp(16), dp(16), dp(24));
        sv.addView(col);

        LinearLayout avRow = new LinearLayout(this);
        avRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
        avatar = new ImageView(this);
        avRow.addView(avatar, new LinearLayout.LayoutParams(dp(80), dp(80)));
        Button change = new Button(this);
        change.setText("Change picture");
        change.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
            try { startActivityForResult(Intent.createChooser(i, "Profile picture"), REQ_AVATAR); }
            catch (Exception e) { Toast.makeText(EditProfileActivity.this, "No gallery app found", Toast.LENGTH_SHORT).show(); }
        }});
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(48));
        clp.leftMargin = dp(16);
        avRow.addView(change, clp);
        col.addView(avRow);
        app.images.load(avatar, store.me.avatarOrDefault(256), dp(80), dp(80), true);

        displayName = field(col, "Display name", "How your name shows to everyone", 32, false);
        origName = store.me.globalName != null ? store.me.globalName : "";
        displayName.setText(origName);
        pronouns = field(col, "Pronouns", "e.g. they/them", 40, false);
        bio = field(col, "About me", "Tell people a bit about yourself", 190, true);
        Guild g = store.guild(guildId);
        if (g != null) {
            nick = field(col, "Nickname in " + g.name, "Leave empty to use your display name", 32, false);
            Store.Member m = store.member(guildId, store.me.id);
            origNick = g.myNick != null ? g.myNick : m != null && m.nick != null ? m.nick : "";
            nick.setText(origNick);
            boolean canNick = g.ownerId != null && g.ownerId.equals(store.me.id);
            if (!canNick) {
                long perms = store.guildPerms(g);
                canNick = perms == -1 || Perms.has(perms, Perms.CHANGE_NICKNAME);
            }
            if (!canNick) { nick.setEnabled(false); nick.setHint("You can't change your nickname here"); }
        }
        TextView note = new TextView(this);
        note.setText("Username and email changes need your password, so do those in the official app or website.");
        note.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        note.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        note.setPadding(0, dp(16), 0, 0);
        col.addView(note);
        setContentView(sv);
        loadProfile();
    }

    private int dp(float v) { return (int) (v * density); }

    private EditText field(LinearLayout col, String label, String hint, int max, boolean multi) {
        TextView l = new TextView(this);
        l.setText(label.toUpperCase());
        l.setTextColor(com.fivecord.util.Palette.get().subtle);
        l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        l.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        l.setPadding(0, dp(18), 0, dp(6));
        col.addView(l);
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setTextColor(com.fivecord.util.Palette.get().textBright);
        e.setHintTextColor(com.fivecord.util.Palette.get().textMuted);
        e.setBackground(com.fivecord.util.Palette.drawable(R.drawable.input_bg));
        e.setPadding(dp(12), dp(10), dp(12), dp(10));
        e.setMinHeight(dp(48));
        e.setFilters(new InputFilter[]{new InputFilter.LengthFilter(max)});
        if (multi) { e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES); e.setMinLines(3); }
        else e.setSingleLine(true);
        col.addView(e);
        return e;
    }

    private void loadProfile() {
        app.api.get("/users/" + store.me.id + "/profile", new Api.Callback() {
            @Override public void onResult(String body) {
                try {
                    JSONObject o = new JSONObject(body);
                    JSONObject up = o.optJSONObject("user_profile");
                    JSONObject u = o.optJSONObject("user");
                    origPronouns = up != null && User.str(up, "pronouns") != null ? User.str(up, "pronouns") : "";
                    String bi = up != null ? User.str(up, "bio") : null;
                    if (bi == null && u != null) bi = User.str(u, "bio");
                    origBio = bi != null ? bi : "";
                    pronouns.setText(origPronouns);
                    bio.setText(origBio);
                } catch (Exception ignored) {}
            }
            @Override public void onError(ApiException e) {}
        });
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_AVATAR || res != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        new Thread(new Runnable() { @Override public void run() {
            String err = null;
            Bitmap square = null;
            String uriData = null;
            try {
                ImagePrep.Result r = ImagePrep.prepare(EditProfileActivity.this, uri);
                Bitmap bm = BitmapFactory.decodeByteArray(r.data, 0, r.data.length);
                if (bm == null) throw new Exception("Couldn't read this image");
                int s = Math.min(bm.getWidth(), bm.getHeight());
                Bitmap crop = Bitmap.createBitmap(bm, (bm.getWidth() - s) / 2, (bm.getHeight() - s) / 2, s, s);
                square = Bitmap.createScaledBitmap(crop, 512, 512, true);
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                square.compress(Bitmap.CompressFormat.JPEG, 90, out);
                uriData = "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP);
            } catch (Throwable t) {
                err = t.getMessage() != null ? t.getMessage() : "Couldn't read this image";
            }
            final String fe = err, fd = uriData;
            final Bitmap fs = square;
            runOnUiThread(new Runnable() { @Override public void run() {
                if (fe != null) { Toast.makeText(EditProfileActivity.this, fe, Toast.LENGTH_LONG).show(); return; }
                newAvatarData = fd;
                avatar.setImageBitmap(fs);
            }});
        }}, "avatar-prep").start();
    }

    @Override public boolean onCreateOptionsMenu(Menu m) {
        m.add(0, 1, 0, "Save").setShowAsAction(MenuItem.SHOW_AS_ACTION_ALWAYS);
        return true;
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        if (item.getItemId() == 1) { save(); return true; }
        return super.onOptionsItemSelected(item);
    }

    /** Send only what changed, one request at a time; stop at the first error. */
    private void save() {
        if (saving) return;
        final List<Object[]> steps = new ArrayList<>(); // {method, path, body}
        try {
            JSONObject me = new JSONObject();
            String dn = displayName.getText().toString().trim();
            if (!dn.equals(origName)) me.put("global_name", dn.length() == 0 ? JSONObject.NULL : dn);
            if (newAvatarData != null) me.put("avatar", newAvatarData);
            if (me.length() > 0) steps.add(new Object[]{"PATCH", "/users/@me", me});
            JSONObject prof = new JSONObject();
            String pr = pronouns.getText().toString().trim(), bi = bio.getText().toString().trim();
            if (!pr.equals(origPronouns)) prof.put("pronouns", pr);
            if (!bi.equals(origBio)) prof.put("bio", bi);
            if (prof.length() > 0) steps.add(new Object[]{"PATCH", "/users/@me/profile", prof});
            if (nick != null && nick.isEnabled() && !nick.getText().toString().trim().equals(origNick)) {
                String n = nick.getText().toString().trim();
                steps.add(new Object[]{"PATCH", "/guilds/" + guildId + "/members/@me", new JSONObject().put("nick", n.length() == 0 ? JSONObject.NULL : n)});
            }
        } catch (Exception ignored) {}
        if (steps.isEmpty()) { finish(); return; }
        saving = true;
        Toast.makeText(this, "Saving…", Toast.LENGTH_SHORT).show();
        runStep(steps, 0);
    }

    private void runStep(final List<Object[]> steps, final int i) {
        if (i >= steps.size()) {
            saving = false;
            Toast.makeText(this, "Profile saved", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        Object[] s = steps.get(i);
        app.api.enqueue((String) s[0], (String) s[1], (JSONObject) s[2], new Api.Callback() {
            @Override public void onResult(String body) {
                if (((String) steps.get(i)[1]).equals("/users/@me")) {
                    try {
                        User u = User.parse(new JSONObject(body));
                        if (u != null && store.me != null) { store.me.globalName = u.globalName; store.me.avatar = u.avatar; }
                    } catch (Exception ignored) {}
                }
                runStep(steps, i + 1);
            }
            @Override public void onError(ApiException e) {
                saving = false;
                Toast.makeText(EditProfileActivity.this, "Couldn't save: " + e.userMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }
}
