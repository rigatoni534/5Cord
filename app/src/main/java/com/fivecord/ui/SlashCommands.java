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
        JSONObject raw;
    }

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
                if (c == null || c.optInt("type", 1) != 1 || have.contains(c.optString("id"))) continue;
                Cmd x = new Cmd();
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
        for (Cmd c : all) if (c.name.startsWith(q)) { out.add(c); if (out.size() >= max) return out; }
        for (Cmd c : all) if (!c.name.startsWith(q) && c.name.contains(q) && q.length() > 0) { out.add(c); if (out.size() >= max) break; }
        return out;
    }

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
                TextView t = new TextView(act);
                t.setText("Files can't be sent with commands in 5Cord yet");
                t.setTextColor(Palette.get().textMuted);
                col.addView(t);
                fields.add(new Field() { @Override public Object value() { return null; } });
            } else {
                final EditText e = new EditText(act);
                e.setSingleLine(type != STRING);
                e.setInputType(type == INTEGER ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED
                        : type == NUMBER ? InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_SIGNED | InputType.TYPE_NUMBER_FLAG_DECIMAL
                        : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
                e.setTag("opt_" + o.optString("name"));
                col.addView(e);
                fields.add(new Field() {
                    @Override public Object value() {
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

    private static void sendCommand(Activity act, Cmd cmd, String group, String sub, List<JSONObject> defs, List<Object> vals,
                                    String guildId, String channelId) {
        try {
            JSONArray options = new JSONArray();
            for (int i = 0; i < defs.size(); i++) {
                options.put(new JSONObject().put("type", defs.get(i).optInt("type")).put("name", defs.get(i).optString("name")).put("value", vals.get(i)));
            }
            if (sub != null) {
                JSONObject s = new JSONObject().put("type", SUB).put("name", sub).put("options", options);
                options = new JSONArray().put(s);
                if (group != null) options = new JSONArray().put(new JSONObject().put("type", GROUP).put("name", group).put("options", options));
            }
            JSONObject data = new JSONObject();
            data.put("version", cmd.version);
            data.put("id", cmd.id);
            data.put("name", cmd.name);
            data.put("type", 1);
            data.put("options", options);
            data.put("application_command", cmd.raw);
            data.put("attachments", new JSONArray());
            JSONObject p = new JSONObject();
            p.put("type", 2);
            p.put("data", data);
            Components.send(act, p, cmd.appId, channelId, null);
        } catch (Exception e) {
            Toast.makeText(act, "Couldn't send the command", Toast.LENGTH_SHORT).show();
        }
    }
}
