package com.fivecord.ui;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.provider.MediaStore;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.App;
import com.fivecord.R;
import com.fivecord.model.Message;
import com.fivecord.util.CameraProvider;
import com.fivecord.util.Markdown;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 5Cord screenshots. Two kinds:
 *  - Messages: the chosen messages drawn cleanly on their own (no input bar, no app bar),
 *    optionally with names and pictures hidden, with a small header saying where they're from.
 *  - Raw screen: exactly what the app shows right now, app bar included.
 * Then: save to the gallery, share, or (in a chat) attach to a message.
 */
public final class Screenshot {
    private Screenshot() {}

    /** For tests: the preview of the last screenshot. */
    public static volatile Dialog lastPreview;
    public static volatile Bitmap lastBitmap;

    /** From a chat: ask which kind, starting with message m (may be null). */
    static void start(final ChatActivity act, final Message m) {
        new BottomSheet(act).title("Screenshot")
                .add(R.drawable.mi_chat, "Messages (clean)")
                .add(R.drawable.mi_crop_free, "Raw screen")
                .show(new BottomSheet.OnPick() {
                    @Override public void onPick(String a) {
                        if (a.startsWith("Raw")) {
                            // let the sheet close before capturing
                            new Handler().postDelayed(new Runnable() { @Override public void run() { raw(act); } }, 350);
                        } else pickMessages(act, m);
                    }
                });
    }

    /** Capture the whole window as it is. */
    public static void raw(final Activity act) {
        if (act.getWindow().getDecorView().getWidth() == 0) return;
        if (Windows.showsSensitive(act)) {
            // passwords, your token, login email or a 2FA code are on screen: ask first
            lastConfirm = new AlertDialog.Builder(act).setTitle("Sensitive information on screen")
                    .setMessage("This screen shows private details (like a password, your token, your email or a login code). "
                            + "Anyone you share the screenshot with could see them. Take it anyway?")
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton("Take screenshot", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface di, int w) {
                            // let this question disappear before capturing
                            new Handler().postDelayed(new Runnable() { @Override public void run() {
                                preview(act, Windows.capture(act));
                            }}, 350);
                        }
                    }).show();
            return;
        }
        preview(act, Windows.capture(act));
    }

    /** Tests: every window on screen as one picture. */
    public static Bitmap captureForTests(Activity act) { return Windows.capture(act); }

    /** Test hook: the "sensitive information" question, if one was asked. */
    public static volatile AlertDialog lastConfirm;

    // ---- clean messages ---------------------------------------------------------------

    private static void pickMessages(final ChatActivity act, Message start) {
        final List<Message> all = act.loadedMessages();
        if (all.isEmpty()) return;
        // the 60 newest loaded messages, newest last
        final List<Message> choices = new ArrayList<>(all.subList(Math.max(0, all.size() - 60), all.size()));
        for (int i = choices.size() - 1; i >= 0; i--) if (choices.get(i).pending) choices.remove(i);
        if (choices.isEmpty()) return;
        String[] labels = new String[choices.size()];
        App app = App.get(act);
        for (int i = 0; i < labels.length; i++) {
            Message x = choices.get(i);
            String who = app.store.displayName(act.guildId(), x.author, x.nick);
            String txt = Markdown.plain(x.content);
            if (txt.isEmpty() && !x.attachments.isEmpty()) txt = "[attachment]";
            if (txt.isEmpty() && !x.stickers.isEmpty()) txt = "[sticker]";
            if (txt.isEmpty() && x.poll != null) txt = "[poll] " + x.poll.question;
            labels[i] = who + ": " + (txt.length() > 80 ? txt.substring(0, 80) + "…" : txt);
        }
        float d = act.getResources().getDisplayMetrics().density;
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        final CheckBox anon = new CheckBox(act);
        anon.setText("Hide names and profile pictures");
        anon.setTag("anon");
        col.addView(anon);
        final ListView lv = new ListView(act);
        lv.setChoiceMode(ListView.CHOICE_MODE_MULTIPLE);
        lv.setAdapter(new ArrayAdapter<>(act, android.R.layout.simple_list_item_multiple_choice, labels));
        int pre = choices.size() - 1;
        if (start != null) for (int i = 0; i < choices.size(); i++) if (choices.get(i).id.equals(start.id)) pre = i;
        lv.setItemChecked(pre, true);
        col.addView(lv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, (int) (340 * d)));
        lv.setSelection(Math.max(0, pre - 3));
        col.setPadding((int) (8 * d), 0, (int) (8 * d), 0);
        new AlertDialog.Builder(act).setTitle("Pick messages").setView(col)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Next", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) {
                        List<Message> sel = new ArrayList<>();
                        for (int i = 0; i < choices.size(); i++) if (lv.isItemChecked(i)) sel.add(choices.get(i));
                        if (sel.isEmpty()) return;
                        renderMessages(act, sel, anon.isChecked());
                    }
                }).show();
    }

    /** Lay the messages out off screen with the chat's own row views, then draw them. */
    public static void renderMessages(final ChatActivity act, final List<Message> sel, final boolean anon) {
        final float d = act.getResources().getDisplayMetrics().density;
        final int width = act.getResources().getDisplayMetrics().widthPixels;
        final LinearLayout page = new LinearLayout(act);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(com.fivecord.util.Palette.c(R.color.bg));
        page.setPadding(0, (int) (8 * d), 0, (int) (8 * d));
        TextView head = new TextView(act);
        head.setText(act.placeTitle());
        head.setTextColor(com.fivecord.util.Palette.c(R.color.text_muted));
        head.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        head.setTypeface(Typeface.DEFAULT_BOLD);
        head.setPadding((int) (14 * d), (int) (4 * d), (int) (14 * d), (int) (4 * d));
        page.addView(head);
        Map<String, String> aliases = new HashMap<>();
        Message prev = null;
        for (Message m : sel) {
            View row = act.renderRow(m, page, prev);
            prev = m;
            if (anon) anonymize(act, row, m, aliases);
            row.findViewById(R.id.new_divider).setVisibility(View.GONE);
            page.addView(row);
        }
        TextView foot = new TextView(act);
        foot.setText("5Cord");
        foot.setGravity(Gravity.RIGHT);
        foot.setTextColor(com.fivecord.util.Palette.alpha(com.fivecord.util.Palette.get().text, 0x66));
        foot.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        foot.setPadding((int) (14 * d), (int) (6 * d), (int) (14 * d), 0);
        page.addView(foot);
        final Toast wait = Toast.makeText(act, "Preparing screenshot…", Toast.LENGTH_SHORT);
        wait.show();
        // give cached pictures (avatars, images, sticker frames) a moment to land in the views
        new Handler().postDelayed(new Runnable() { @Override public void run() {
            page.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            int h = Math.min(page.getMeasuredHeight(), 8000);
            page.layout(0, 0, width, h);
            Bitmap b;
            try { b = Bitmap.createBitmap(width, Math.max(1, h), Bitmap.Config.ARGB_8888); }
            catch (OutOfMemoryError e) { Toast.makeText(act, "Too many messages for one picture", Toast.LENGTH_LONG).show(); return; }
            page.draw(new Canvas(b));
            wait.cancel();
            preview(act, b);
        }}, 900);
    }

    /** "User A", "User B"… and no pictures; replies and mentions keep only the alias too. */
    private static void anonymize(Activity act, View row, Message m, Map<String, String> aliases) {
        String key = m.author != null ? m.author.id : "?";
        String alias = aliases.get(key);
        if (alias == null) { alias = "User " + (char) ('A' + Math.min(25, aliases.size())); aliases.put(key, alias); }
        TextView author = (TextView) row.findViewById(R.id.author);
        if (author != null) { author.setText(alias); author.setTextColor(com.fivecord.util.Palette.c(R.color.text_bright)); }
        ImageView av = (ImageView) row.findViewById(R.id.avatar);
        if (av != null && av.getVisibility() == View.VISIBLE) {
            av.setTag(R.id.tag_image_url, null);
            av.setImageResource(R.drawable.guild_bg);
        }
        View reply = row.findViewById(R.id.reply);
        if (reply != null) reply.setVisibility(View.GONE);
    }

    // ---- preview / save / share ------------------------------------------------------

    private static void preview(final Activity act, final Bitmap b) {
        lastBitmap = b;
        final File f;
        try {
            f = new File(CameraProvider.dir(act), "5cord_" + System.currentTimeMillis() + ".png");
            FileOutputStream out = new FileOutputStream(f);
            b.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.close();
        } catch (Exception e) {
            Toast.makeText(act, "Couldn't save the screenshot", Toast.LENGTH_LONG).show();
            return;
        }
        cleanup(act, f);
        final Uri uri = CameraProvider.shotUri(act, f.getName());
        ImageView iv = new ImageView(act);
        iv.setImageBitmap(b);
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setBackgroundColor(0xFF000000);
        float d = act.getResources().getDisplayMetrics().density;
        iv.setMaxHeight((int) (420 * d));
        AlertDialog.Builder bld = new AlertDialog.Builder(act).setTitle("Screenshot").setView(iv)
                .setNegativeButton("Save", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) { save(act, b); }
                })
                .setNeutralButton("Share", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface di, int w) {
                        Intent s = new Intent(Intent.ACTION_SEND).setType("image/png").putExtra(Intent.EXTRA_STREAM, uri)
                                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        act.startActivity(Intent.createChooser(s, "Share screenshot"));
                    }
                });
        if (act instanceof ChatActivity) bld.setPositiveButton("Send here", new DialogInterface.OnClickListener() {
            @Override public void onClick(DialogInterface di, int w) { ((ChatActivity) act).attach(Collections.singletonList(uri)); }
        });
        lastPreview = bld.show();
    }

    static void save(Activity act, Bitmap b) {
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT <= 28
                && act.checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            act.requestPermissions(new String[]{ Manifest.permission.WRITE_EXTERNAL_STORAGE }, 77);
            Toast.makeText(act, "Allow storage access, then tap Save again (or use Share)", Toast.LENGTH_LONG).show();
            return;
        }
        try {
            String url = MediaStore.Images.Media.insertImage(act.getContentResolver(), b, "5Cord " + System.currentTimeMillis(), "Screenshot from 5Cord");
            Toast.makeText(act, url != null ? "Saved to your gallery" : "Couldn't save to the gallery", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(act, "Couldn't save to the gallery", Toast.LENGTH_SHORT).show();
        }
    }

    /** Keep only the 5 newest screenshots in the private folder. */
    private static void cleanup(Activity act, File keep) {
        File[] fs = CameraProvider.dir(act).listFiles();
        if (fs == null) return;
        List<File> shots = new ArrayList<>();
        for (File f : fs) if (f.getName().startsWith("5cord_") && !f.equals(keep)) shots.add(f);
        Collections.sort(shots, new java.util.Comparator<File>() {
            @Override public int compare(File a, File b) { return Long.compare(b.lastModified(), a.lastModified()); }
        });
        for (int i = 4; i < shots.size(); i++) //noinspection ResultOfMethodCallIgnored
            shots.get(i).delete();
    }
}
