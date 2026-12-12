package com.fivecord.ui;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.Store;
import com.fivecord.model.Channel;
import com.fivecord.model.Guild;
import com.fivecord.model.Role;
import com.fivecord.model.User;
import com.fivecord.net.ApiException;
import com.fivecord.net.Api;
import com.fivecord.util.Palette;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Slash commands: the apps' commands for this server or DM (fetched once when you type "/"),
 * and a form for their options. Sending one is an interaction, the same as on Discord.
 */
final class SlashCommands {
    static final class Cmd {
        String id, appId, version, name, description, appName;
        /** 1 slash command, 2 user command (Apps on a profile), 3 message command (Apps on a message). */
        int type = 1;
        JSONObject raw;
    }

    static final int CHAT_INPUT = 1, USER_CMD = 2, MESSAGE_CMD = 3;

    static final int SUB = 1, GROUP = 2, STRING = 3, INTEGER = 4, BOOLEAN = 5, USER = 6, CHANNEL = 7, ROLE = 8,
            MENTIONABLE = 9, NUMBER = 10, ATTACHMENT = 11;

    /** Command lists by "g:<guild>" or "c:<channel>", for this app run. */
    private static final Map<String, List<Cmd>> cache = new HashMap<>();
    private static final java.util.Set<String> loading = new java.util.HashSet<>();

    private static String key(String guildId, String channelId) { return guildId != null ? "g:" + guildId : "c:" + channelId; }

    /** The cached commands, or null while they load (then done runs once they're in). */
    static List<Cmd> get(Activity act, String guildId, String channelId, final Runnable done) {
        final String k = key(guildId, channelId);
        List<Cmd> l = cache.get(k);
        if (l != null || loading.contains(k)) return l;
        loading.add(k);
        final App app = App.get(act);
        final List<Cmd> out = new ArrayList<>();
        String path = guildId != null ? "/guilds/" + guildId + "/application-command-index" : "/channels/" + channelId + "/application-command-index";
        app.api.get(path, new Api.Callback() {
            @Override public void onResult(String body) {
                parse(body, out);
                // apps you added to your account work everywhere
                app.api.get("/users/@me/application-command-index", new Api.Callback() {
                    @Override public void onResult(String b2) { parse(b2, out); finish(); }
                    @Override public void onError(ApiException e) { finish(); }
                    void finish() {
                        java.util.Collections.sort(out, new java.util.Comparator<Cmd>() {
                            @Override public int compare(Cmd a, Cmd b) { return a.name.compareTo(b.name); }
                        });
                        cache.put(k, out);
                        loading.remove(k);
                        if (done != null) done.run();
                    }
                });
            }
            @Override public void onError(ApiException e) {
                cache.put(k, out);
                loading.remove(k);
                if (done != null) done.run();
            }
        });
        return null;
    }

    static void parse(String body, List<Cmd> out) {
        try {
            JSONObject o = new JSONObject(body);
            Map<String, String> apps = new HashMap<>();
            JSONArray aa = o.optJSONArray("applications");
            if (aa != null) for (int i = 0; i < aa.length(); i++) {
                JSONObject a = aa.optJSONObject(i);
                if (a != null) apps.put(a.optString("id"), a.optString("name"));
            }
            java.util.Set<String> have = new java.util.HashSet<>();
            for (Cmd c : out) have.add(c.id);
            JSONArray cc = o.optJSONArray("application_commands");
            if (cc != null) for (int i = 0; i < cc.length(); i++) {
                JSONObject c = cc.optJSONObject(i);
                int type = c != null ? c.optInt("type", 1) : 0;
                if (c == null || type < 1 || type > 3 || have.contains(c.optString("id"))) continue;
                Cmd x = new Cmd();
                x.type = type;
                x.raw = c;
                x.id = c.optString("id");
                x.appId = c.optString("application_id");
                x.version = c.optString("version");
                x.name = c.optString("name");
                x.description = User.str(c, "description");
                x.appName = apps.get(x.appId);
                out.add(x);
            }
        } catch (Exception ignored) {}
    }

    static List<Cmd> match(List<Cmd> all, String q, int max) {
        q = q.toLowerCase(Locale.ROOT);
        List<Cmd> out = new ArrayList<>();
        for (Cmd c : all) if (c.type == CHAT_INPUT && c.name.startsWith(q)) { out.add(c); if (out.size() >= max) return out; }
        for (Cmd c : all) if (c.type == CHAT_INPUT && !c.name.startsWith(q) && c.name.contains(q) && q.length() > 0) { out.add(c); if (out.size() >= max) break; }
        return out;
    }

    // ---- context-menu commands (Apps) ---------------------------------------------------------

    /**
     * "Apps" on a message (type 3) or a user (type 2): list this place's commands of that type and
     * run the one picked on the target. Loads the command list first if needed.
     */
    static void apps(final Activity act, final int type, final String guildId, final String channelId, final String targetId) {
        if (channelId == null) { Toast.makeText(act, "Open a chat first", Toast.LENGTH_SHORT).show(); return; }
        List<Cmd> all = get(act, guildId, channelId, new Runnable() {
            @Override public void run() { if (!act.isFinishing()) apps(act, type, guildId, channelId, targetId); }
        });
        if (all == null) { Toast.makeText(act, "Loading apps…", Toast.LENGTH_SHORT).show(); return; }
        final List<Cmd> cmds = new ArrayList<>();
        for (Cmd c : all) if (c.type == type) cmds.add(c);
        if (cmds.isEmpty()) {
            Toast.makeText(act, type == MESSAGE_CMD ? "No apps here work on messages" : "No apps here work on users", Toast.LENGTH_SHORT).show();
            return;
        }
        BottomSheet sh = new BottomSheet(act).title("Apps");
        final List<String> labels = new ArrayList<>();
        for (Cmd c : cmds) {
            String l = c.name + (c.appName != null ? "  ·  " + c.appName : "");
            labels.add(l);
            sh.add(com.fivecord.R.drawable.mi_smart_button, l);
        }
        sh.show(new BottomSheet.OnPick() { @Override public void onPick(String label) {
            int i = labels.indexOf(label);
            if (i >= 0) runContext(act, cmds.get(i), guildId, channelId, targetId);
        }});
    }

    static void runContext(Activity act, Cmd cmd, String guildId, String channelId, String targetId) {
        try {
            JSONObject data = new JSONObject();
            data.put("version", cmd.version);
            data.put("id", cmd.id);
            data.put("name", cmd.name);
            data.put("type", cmd.type);
            data.put("target_id", targetId);
            data.put("application_command", cmd.raw);
            data.put("options", new JSONArray());
            data.put("attachments", new JSONArray());
            Components.send(act, new JSONObject().put("type", 2).put("data", data), cmd.appId, channelId, null);
        } catch (Exception e) {
            Toast.makeText(act, "Couldn't run the app", Toast.LENGTH_SHORT).show();
        }
    }

    // ---- option autocomplete (the bot suggests values as you type) ------------------------------

    interface Choices { void got(JSONArray choices); }

    /** Waiting autocomplete requests by nonce. */
    private static final Map<String, Choices> waiting = new HashMap<>();

    /** Gateway APPLICATION_COMMAND_AUTOCOMPLETE_RESPONSE, main thread. */
    static void onAutocomplete(JSONObject d) {
        Choices c = waiting.remove(User.str(d, "nonce"));
        if (c != null) c.got(d.optJSONArray("choices"));
    }

    /** Test hook: the payload of the last autocomplete request. */
    static volatile JSONObject lastAutocomplete;

    // ---- the form ------------------------------------------------------------------------

    /** Pick a subcommand (if any), then fill in the options and send. */
    static void open(final Activity act, final Cmd cmd, final String guildId, final String channelId) {
        JSONArray opts = cmd.raw.optJSONArray("options");
        final List<String[]> paths = new ArrayList<>();   // {group, sub, description}
        final List<JSONArray> pathOpts = new ArrayList<>();
        if (opts != null) for (int i = 0; i < opts.length(); i++) {
            JSONObject o = opts.optJSONObject(i);
            if (o == null) continue;
            if (o.optInt("type") == SUB) {
                paths.add(new String[]{null, o.optString("name"), o.optString("description")});
                pathOpts.add(o.optJSONArray("options"));
            } else if (o.optInt("type") == GROUP) {
                JSONArray subs = o.optJSONArray("options");
                if (subs != null) for (int j = 0; j < subs.length(); j++) {
                    JSONObject s = subs.optJSONObject(j);
                    if (s == null) continue;
                    paths.add(new String[]{o.optString("name"), s.optString("name"), s.optString("description")});
                    pathOpts.add(s.optJSONArray("options"));
                }
            }
        }
        if (paths.isEmpty()) { form(act, cmd, null, null, opts, guildId, channelId); return; }
        String[] labels = new String[paths.size()];
        for (int i = 0; i < labels.length; i++) {
            String[] p = paths.get(i);
            labels[i] = "/" + cmd.name + (p[0] != null ? " " + p[0] : "") + " " + p[1] + (p[2] != null && !p[2].isEmpty() ? "\n" + p[2] : "");
        }
        Components.lastDialog = new AlertDialog.Builder(act).setTitle("/" + cmd.name)
                .setItems(labels, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        form(act, cmd, paths.get(w)[0], paths.get(w)[1], pathOpts.get(w), guildId, channelId);
                    }
                }).show();
    }

    private interface Field { Object value(); }

    /** A file picked for an attachment option, waiting for Send. */
    static final class PickedFile {
        String name, mime;
        byte[] data;
    }

    /** Where the next picked file goes (ChatActivity hands the result back here). */
    private static TextView pickLabel;
    private static PickedFile[] pickSlot;
    static final int REQ_COMMAND_FILE = 44;

    /** ChatActivity.onActivityResult: a file for an attachment option. */
    static void onFilePicked(final Activity act, final android.net.Uri uri) {
        final TextView label = pickLabel;
        final PickedFile[] slot = pickSlot;
        if (label == null || slot == null || uri == null) return;
        label.setText("Reading…");
        new Thread(new Runnable() { @Override public void run() {
            final PickedFile f = new PickedFile();
            String err = null;
            try {
                android.content.ContentResolver cr = act.getContentResolver();
                f.mime = cr.getType(uri);
                // file:// links (some file managers) have no provider: use the path's name and extension
                String last = uri.getLastPathSegment();
                f.name = last != null && last.length() > 0 ? last : "file";
                if (f.mime == null) {
                    String ext = android.webkit.MimeTypeMap.getFileExtensionFromUrl(android.net.Uri.encode(f.name));
                    if (ext != null) f.mime = android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext.toLowerCase(Locale.ROOT));
                }
                android.database.Cursor cur = cr.query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME, android.provider.OpenableColumns.SIZE}, null, null, null);
                long size = -1;
                if (cur != null) {
                    if (cur.moveToFirst()) {
                        if (!cur.isNull(0)) f.name = cur.getString(0);
                        if (!cur.isNull(1)) size = cur.getLong(1);
                    }
                    cur.close();
                }
                if (size > 10L * 1024 * 1024) throw new Exception("Files over 10 MB can't be sent here");
                java.io.InputStream in = cr.openInputStream(uri);
                if (in == null) throw new Exception("Couldn't open the file");
                java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int n;
                while ((n = in.read(buf)) > 0) {
                    out.write(buf, 0, n);
                    if (out.size() > 10L * 1024 * 1024) { in.close(); throw new Exception("Files over 10 MB can't be sent here"); }
                }
                in.close();
                f.data = out.toByteArray();
            } catch (Throwable t) { err = t.getMessage() != null ? t.getMessage() : "Couldn't read the file"; }
            final String fe = err;
            act.runOnUiThread(new Runnable() { @Override public void run() {
                if (fe != null) { label.setText("No file chosen"); Toast.makeText(act, fe, Toast.LENGTH_LONG).show(); return; }
                slot[0] = f;
                label.setText(f.name + "  ·  " + android.text.format.Formatter.formatShortFileSize(act, f.data.length));
            }});
        }}, "command-file").start();
    }

    private static void form(final Activity act, final Cmd cmd, final String group, final String sub, JSONArray opts,
                             final String guildId, final String channelId) {
        final float dn = act.getResources().getDisplayMetrics().density;
        final String title = "/" + cmd.name + (group != null ? " " + group : "") + (sub != null ? " " + sub : "");
        final List<JSONObject> defs = new ArrayList<>();
        if (opts != null) for (int i = 0; i < opts.length(); i++) {
            JSONObject o = opts.optJSONObject(i);
            if (o != null) defs.add(o);
        }
        if (defs.isEmpty()) { sendCommand(act, cmd, group, sub, new ArrayList<JSONObject>(), new ArrayList<Object>(), guildId, channelId); return; }
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding((int) (20 * dn), (int) (6 * dn), (int) (20 * dn), 0);
        if (cmd.description != null) {
            TextView d = new TextView(act);
            d.setText(cmd.description + (cmd.appName != null ? "\n" + cmd.appName : ""));
            d.setTextColor(Palette.get().textMuted);
            d.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            col.addView(d);
        }
        final List<Field> fields = new ArrayList<>();
        final List<Field>[] fieldsRef = new List[]{fields};
        for (final JSONObject o : defs) {
            final int type = o.optInt("type");
            TextView l = new TextView(act);
            l.setText(o.optString("name") + (o.optBoolean("required") ? " *" : "") + (o.has("description") ? "  ·  " + o.optString("description") : ""));
            l.setTextColor(Palette.get().textMuted);
            l.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            l.setPadding(0, (int) (12 * dn), 0, 0);
            col.addView(l);
            JSONArray choices = o.optJSONArray("choices");
            if (choices != null && choices.length() > 0) {
                final List<Object> vals = new ArrayList<>();
                List<String> names = new ArrayList<>();
                vals.add(null);
                names.add("—");
                for (int i = 0; i < choices.length(); i++) {
                    JSONObject ch = choices.optJSONObject(i);
                    if (ch == null) continue;
                    vals.add(ch.opt("value"));
                    names.add(ch.optString("name"));
                }
                final Spinner sp = spinner(act, names);
                sp.setTag("opt_" + o.optString("name"));
                col.addView(sp);
                fields.add(new Field() { @Override public Object value() { return vals.get(sp.getSelectedItemPosition()); } });
            } else if (type == BOOLEAN) {
                final CheckBox cb = new CheckBox(act);
                cb.setText("Yes");
                cb.setTextColor(Palette.get().text);
                cb.setTag("opt_" + o.optString("name"));
                col.addView(cb);
                final boolean req = o.optBoolean("required");
                fields.add(new Field() { @Override public Object value() { return cb.isChecked() ? Boolean.TRUE : req ? Boolean.FALSE : null; } });
            } else if (type == USER || type == ROLE || type == CHANNEL || type == MENTIONABLE) {
                final List<String> ids = new ArrayList<>();
                List<String> names = new ArrayList<>();
                ids.add(null);
                names.add("—");
                targets(App.get(act).store, type, guildId, channelId, ids, names);
                final Spinner sp = spinner(act, names);
                sp.setTag("opt_" + o.optString("name"));
                col.addView(sp);
                fields.add(new Field() { @Override public Object value() { return ids.get(sp.getSelectedItemPosition()); } });
            } else if (type == ATTACHMENT) {
                LinearLayout row = new LinearLayout(act);
                row.setGravity(android.view.Gravity.CENTER_VERTICAL);
                final TextView t = new TextView(act);
                t.setText("No file chosen");
                t.setTextColor(Palette.get().text);
                row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
                android.widget.Button pick = new android.widget.Button(act);
                pick.setText("Choose file");
                pick.setTag("opt_" + o.optString("name"));
                final PickedFile[] slot = new PickedFile[1];
                pick.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                    pickLabel = t;
                    pickSlot = slot;
                    android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_GET_CONTENT)
                            .setType("*/*").addCategory(android.content.Intent.CATEGORY_OPENABLE);
                    try { act.startActivityForResult(android.content.Intent.createChooser(i, "Choose a file"), REQ_COMMAND_FILE); }
                    catch (Exception e) { Toast.makeText(act, "No file app found", Toast.LENGTH_SHORT).show(); }
                }});
                row.addView(pick);
                col.addView(row);
                fields.add(new Field() { @Override public Object value() { return slot[0]; } });
            } else {
                final EditText e = new EditText(act);
                e.setSingleLine(type != STRING);
                e.setInputType(type == INTEGER ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED
                        : type == NUMBER ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL
                        : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
                e.setTag("opt_" + o.optString("name"));
                col.addView(e);
                // bot-suggested values: the chosen suggestion's value is sent, its name is shown
                final Object[] chosen = new Object[2];   // {shown name, value}
                if (o.optBoolean("autocomplete")) {
                    final LinearLayout sugg = new LinearLayout(act);
                    sugg.setOrientation(LinearLayout.VERTICAL);
                    sugg.setTag("suggest_" + o.optString("name"));
                    col.addView(sugg);
                    e.addTextChangedListener(new android.text.TextWatcher() {
                        final android.os.Handler h = new android.os.Handler();
                        final Runnable ask = new Runnable() { @Override public void run() {
                            if (!act.isFinishing() && e.isShown()) autocomplete(act, cmd, group, sub, defs, fieldsRef[0], o, e.getText().toString(), sugg, e, chosen, guildId, channelId);
                        }};
                        @Override public void beforeTextChanged(CharSequence x, int a, int b, int c) {}
                        @Override public void onTextChanged(CharSequence x, int a, int b, int c) {}
                        @Override public void afterTextChanged(android.text.Editable x) {
                            if (chosen[0] != null && chosen[0].equals(x.toString())) return;   // set by picking
                            chosen[0] = null;
                            chosen[1] = null;
                            // wait for a pause in typing: one request per pause, not per key
                            h.removeCallbacks(ask);
                            h.postDelayed(ask, 450);
                        }
                    });
                }
                fields.add(new Field() {
                    @Override public Object value() {
                        if (chosen[1] != null) return chosen[1];
                        String s = e.getText().toString().trim();
                        if (s.isEmpty()) return null;
                        try {
                            if (type == INTEGER) return Long.parseLong(s);
                            if (type == NUMBER) return Double.parseDouble(s);
                        } catch (NumberFormatException x) { return x; }
                        return s;
                    }
                });
            }
        }
        ScrollView sv = new ScrollView(act);
        sv.addView(col);
        final AlertDialog dlg = new AlertDialog.Builder(act).setTitle(title).setView(sv)
                .setPositiveButton("Send", null).setNegativeButton(android.R.string.cancel, null).create();
        dlg.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override public void onShow(DialogInterface x) {
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        List<JSONObject> used = new ArrayList<>();
                        List<Object> vals = new ArrayList<>();
                        for (int i = 0; i < defs.size(); i++) {
                            Object val = fields.get(i).value();
                            JSONObject d = defs.get(i);
                            if (val instanceof NumberFormatException) {
                                Toast.makeText(act, d.optString("name") + " needs a number", Toast.LENGTH_SHORT).show();
                                return;
                            }
                            if (val == null) {
                                if (d.optBoolean("required")) {
                                    Toast.makeText(act, d.optString("name") + " is required", Toast.LENGTH_SHORT).show();
                                    return;
                                }
                                continue;
                            }
                            used.add(d);
                            vals.add(val);
                        }
                        sendCommand(act, cmd, group, sub, used, vals, guildId, channelId);
                        dlg.dismiss();
                    }
                });
            }
        });
        dlg.show();
        Components.lastDialog = dlg;
    }

    private static Spinner spinner(Activity act, List<String> names) {
        Spinner sp = new Spinner(act);
        ArrayAdapter<String> ad = new ArrayAdapter<>(act, android.R.layout.simple_spinner_item, names);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        sp.setAdapter(ad);
        return sp;
    }

    private static void targets(Store store, int type, String guildId, String channelId, List<String> ids, List<String> names) {
        Guild g = store.guild(guildId);
        if (type == USER || type == MENTIONABLE) {
            List<User> users = new ArrayList<>();
            if (store.me != null) users.add(store.me);
            if (g != null) for (User u : store.searchMembers(g.id, "", 50)) if (!users.contains(u)) users.add(u);
            Channel c = store.channel(channelId);
            if (c != null) for (User u : c.recipients) if (!users.contains(u)) users.add(u);
            for (User u : users) { ids.add(u.id); names.add("@" + store.displayName(guildId, u, null)); }
        }
        if ((type == ROLE || type == MENTIONABLE) && g != null) {
            for (Role r : g.roles.values()) {
                if (r.id.equals(g.id)) continue;
                ids.add(r.id);
                names.add("@" + r.name);
            }
        }
        if (type == CHANNEL && g != null) {
            for (Channel c : store.channelRows(g)) {
                if (c.type == Channel.GUILD_CATEGORY) continue;
                ids.add(c.id);
                names.add("#" + c.name);
            }
        }
    }

    /** The options array for these values (attachment options point at their file's index). */
    private static JSONArray optionsJson(List<JSONObject> defs, List<Object> vals, JSONArray attachments, List<Api.Part> parts,
                                         JSONObject focused) throws Exception {
        JSONArray options = new JSONArray();
        for (int i = 0; i < defs.size(); i++) {
            Object v = vals.get(i);
            JSONObject d = defs.get(i);
            if (v instanceof PickedFile) {
                PickedFile f = (PickedFile) v;
                String idx = String.valueOf(parts.size());
                parts.add(new Api.Part(f.name, f.mime, f.data, null));
                attachments.put(new JSONObject().put("id", idx).put("filename", f.name));
                v = idx;
            }
            JSONObject opt = new JSONObject().put("type", d.optInt("type")).put("name", d.optString("name")).put("value", v);
            if (d == focused) opt.put("focused", true);
            options.put(opt);
        }
        return options;
    }

    private static JSONArray wrapSub(JSONArray options, String group, String sub) throws Exception {
        if (sub != null) {
            JSONObject s = new JSONObject().put("type", SUB).put("name", sub).put("options", options);
            options = new JSONArray().put(s);
            if (group != null) options = new JSONArray().put(new JSONObject().put("type", GROUP).put("name", group).put("options", options));
        }
        return options;
    }

    /** Ask the bot for suggestions for one option, given what's typed so far (interaction type 4). */
    private static void autocomplete(final Activity act, Cmd cmd, String group, String sub, List<JSONObject> defs, List<Field> fields,
                                     JSONObject focused, String typed, final LinearLayout sugg, final EditText e, final Object[] chosen,
                                     String guildId, String channelId) {
        try {
            List<JSONObject> used = new ArrayList<>();
            List<Object> vals = new ArrayList<>();
            for (int i = 0; i < defs.size(); i++) {
                JSONObject d = defs.get(i);
                Object v = d == focused ? typed : fields.get(i).value();
                if (v == null || v instanceof NumberFormatException || v instanceof PickedFile) continue;
                used.add(d);
                vals.add(v);
            }
            JSONArray options = wrapSub(optionsJson(used, vals, new JSONArray(), new ArrayList<Api.Part>(), focused), group, sub);
            JSONObject data = new JSONObject();
            data.put("version", cmd.version);
            data.put("id", cmd.id);
            data.put("name", cmd.name);
            data.put("type", 1);
            data.put("options", options);
            data.put("application_command", cmd.raw);
            data.put("attachments", new JSONArray());
            JSONObject p = new JSONObject().put("type", 4).put("data", data);
            lastAutocomplete = p;
            String nonce = Components.send(act, p, cmd.appId, channelId, null);
            if (nonce == null) return;
            waiting.clear();   // only the newest request's answer matters
            waiting.put(nonce, new Choices() { @Override public void got(JSONArray choices) {
                sugg.removeAllViews();
                if (choices == null) return;
                float dn = act.getResources().getDisplayMetrics().density;
                for (int i = 0; i < choices.length() && i < 25; i++) {
                    final JSONObject ch = choices.optJSONObject(i);
                    if (ch == null) continue;
                    TextView t = new TextView(act);
                    t.setText(ch.optString("name"));
                    t.setTextColor(Palette.get().textBright);
                    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
                    t.setPadding((int) (8 * dn), (int) (10 * dn), (int) (8 * dn), (int) (10 * dn));
                    t.setBackground(Palette.drawable(com.fivecord.R.drawable.embed_bg));
                    t.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                        chosen[0] = ch.optString("name");
                        chosen[1] = ch.opt("value");
                        e.setText(ch.optString("name"));
                        e.setSelection(e.length());
                        sugg.removeAllViews();
                    }});
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                    lp.topMargin = (int) (2 * dn);
                    sugg.addView(t, lp);
                }
            }});
        } catch (Exception ignored) {}
    }

    private static void sendCommand(Activity act, Cmd cmd, String group, String sub, List<JSONObject> defs, List<Object> vals,
                                    String guildId, String channelId) {
        try {
            JSONArray attachments = new JSONArray();
            List<Api.Part> parts = new ArrayList<>();
            JSONArray options = optionsJson(defs, vals, attachments, parts, null);
            options = wrapSub(options, group, sub);
            JSONObject data = new JSONObject();
            data.put("version", cmd.version);
            data.put("id", cmd.id);
            data.put("name", cmd.name);
            data.put("type", 1);
            data.put("options", options);
            data.put("application_command", cmd.raw);
            data.put("attachments", attachments);
            JSONObject p = new JSONObject();
            p.put("type", 2);
            p.put("data", data);
            Components.send(act, p, cmd.appId, channelId, null, parts);
        } catch (Exception e) {
            Toast.makeText(act, "Couldn't send the command", Toast.LENGTH_SHORT).show();
        }
    }
}
