package com.fivecord.ui;

import android.Manifest;
import android.app.Activity;
import android.content.ClipData;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.R;
import com.fivecord.util.Icons;
import com.fivecord.util.Palette;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 5Cord's own photo and video picker: a grid of your gallery, newest first, with an album
 * filter and multi-select (up to 10), like Discord's. Returns the picks as ClipData. Needs the
 * storage/photos permission; without it, "Other apps…" opens the system picker.
 */
public final class MediaPickerActivity extends Activity {
    @Override protected void attachBaseContext(Context base) { super.attachBaseContext(com.fivecord.util.Look.wrap(base)); }

    public static final String EXTRA_MAX = "max";
    private static final int REQ_PERM = 31, REQ_OTHER = 32;

    static final class Item {
        long id, dateKey;
        boolean video;
        long duration;
        String bucket;
        Uri uri() {
            return ContentUris.withAppendedId(video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
        }
    }

    private final List<Item> all = new ArrayList<>(), shown = new ArrayList<>();
    private final List<Item> picked = new ArrayList<>();
    private final Adapter adapter = new Adapter();
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> thumbs = new LruCache<String, Bitmap>(6 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private GridView grid;
    private TextView empty;
    private Button send;
    private Spinner albums;
    private int max = 10, cell;
    private float density;
    /** Test hook. */
    public static volatile MediaPickerActivity lastShown;

    public int count() { return shown.size(); }
    public void pickForTests(int i) { toggle(shown.get(i)); }
    public void doneForTests() { done(); }

    public static Intent intent(Context ctx, int max) {
        return new Intent(ctx, MediaPickerActivity.class).putExtra(EXTRA_MAX, max);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        lastShown = this;
        density = getResources().getDisplayMetrics().density;
        max = Math.max(1, getIntent().getIntExtra(EXTRA_MAX, 10));
        getActionBar().setDisplayHomeAsUpEnabled(true);
        getActionBar().setTitle("Photos & videos");

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        albums = new Spinner(this);
        albums.setTag("picker_albums");
        root.addView(albums, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)));
        FrameLayout mid = new FrameLayout(this);
        grid = new GridView(this);
        int w = getResources().getDisplayMetrics().widthPixels;
        int cols = Math.max(3, w / dp(110));
        cell = (w - dp(2) * (cols + 1)) / cols;
        grid.setNumColumns(cols);
        grid.setColumnWidth(cell);
        grid.setHorizontalSpacing(dp(2));
        grid.setVerticalSpacing(dp(2));
        grid.setPadding(dp(2), dp(2), dp(2), dp(2));
        grid.setStretchMode(GridView.NO_STRETCH);
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override public void onItemClick(AdapterView<?> p, View v, int pos, long id) { toggle(shown.get(pos)); }
        });
        mid.addView(grid);
        empty = new TextView(this);
        empty.setGravity(Gravity.CENTER);
        empty.setTextColor(Palette.get().textMuted);
        empty.setPadding(dp(24), dp(24), dp(24), dp(24));
        mid.addView(empty, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        root.addView(mid, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));
        bar.setBackgroundColor(Palette.get().bgDark);
        Button other = new Button(this, null, android.R.attr.borderlessButtonStyle);
        other.setText("Other apps…");
        other.setTextColor(Palette.get().textMuted);
        other.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { otherApps(); } });
        bar.addView(other, new LinearLayout.LayoutParams(0, dp(44), 1));
        send = new Button(this);
        send.setTag("picker_done");
        send.setTextColor(Palette.get().onAccent);
        GradientDrawable sb = new GradientDrawable();
        sb.setColor(Palette.get().accent);
        sb.setCornerRadius(dp(22));
        send.setBackground(sb);
        send.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { done(); } });
        bar.addView(send, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        root.addView(bar);
        setContentView(root);
        updateSend();

        if (hasPermission()) load();
        else if (Build.VERSION.SDK_INT >= 23) requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE}, REQ_PERM);
        else noPermission();
    }

    private int dp(float v) { return (int) (v * density); }

    private boolean hasPermission() {
        return Build.VERSION.SDK_INT < 23 || checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    @Override public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code != REQ_PERM) return;
        if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED) load(); else noPermission();
    }

    private void noPermission() {
        empty.setText("5Cord needs access to your photos to show them here.\nTap \"Other apps…\" to pick with another app instead.");
        empty.setVisibility(View.VISIBLE);
    }

    @Override public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == android.R.id.home) { finish(); return true; }
        return super.onOptionsItemSelected(item);
    }

    private void otherApps() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("image/*");
        i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"});
        i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(Intent.createChooser(i, "Attach photo or video"), REQ_OTHER); }
        catch (Exception e) { Toast.makeText(this, "No gallery app found", Toast.LENGTH_SHORT).show(); }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_OTHER && res == RESULT_OK && data != null) { setResult(RESULT_OK, data); finish(); }
    }

    // ---- loading ----------------------------------------------------------------------------

    private void load() {
        empty.setText("Loading…");
        empty.setVisibility(View.VISIBLE);
        pool.execute(new Runnable() { @Override public void run() {
            final List<Item> items = new ArrayList<>();
            query(getContentResolver(), false, items);
            query(getContentResolver(), true, items);
            java.util.Collections.sort(items, new java.util.Comparator<Item>() {
                @Override public int compare(Item a, Item b) { return Long.compare(b.dateKey, a.dateKey); } // newest first
            });
            main.post(new Runnable() { @Override public void run() {
                if (isFinishing()) return;
                all.clear();
                all.addAll(items);
                buildAlbums();
            }});
        }});
    }

    private static void query(ContentResolver cr, boolean video, List<Item> out) {
        Uri u = video ? MediaStore.Video.Media.EXTERNAL_CONTENT_URI : MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
        String[] cols = video
                ? new String[]{MediaStore.Video.Media._ID, MediaStore.Video.Media.DATE_ADDED, MediaStore.Video.Media.BUCKET_DISPLAY_NAME, MediaStore.Video.Media.DURATION}
                : new String[]{MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED, MediaStore.Images.Media.BUCKET_DISPLAY_NAME};
        Cursor c = null;
        try {
            c = cr.query(u, cols, null, null, cols[1] + " DESC");
            if (c == null) return;
            int n = 0;
            while (c.moveToNext() && n++ < 3000) {
                Item it = new Item();
                it.id = c.getLong(0);
                it.dateKey = c.getLong(1);
                it.bucket = c.getString(2);
                it.video = video;
                it.duration = video ? c.getLong(3) : 0;
                out.add(it);
            }
        } catch (Exception ignored) {
        } finally {
            if (c != null) c.close();
        }
    }

    private void buildAlbums() {
        final List<String> names = new ArrayList<>();
        names.add("All photos & videos");
        Map<String, Integer> counts = new LinkedHashMap<>();
        int videos = 0;
        for (Item it : all) {
            if (it.video) videos++;
            if (it.bucket != null) counts.put(it.bucket, counts.containsKey(it.bucket) ? counts.get(it.bucket) + 1 : 1);
        }
        if (videos > 0) names.add("Videos");
        names.addAll(counts.keySet());
        ArrayAdapter<String> ad = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        ad.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        albums.setAdapter(ad);
        albums.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) { filter(pos == 0 ? null : names.get(pos), pos); }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });
        filter(null, 0);
    }

    private void filter(String album, int pos) {
        shown.clear();
        boolean videosOnly = album != null && pos == 1 && "Videos".equals(album);
        for (Item it : all) {
            if (videosOnly ? it.video : album == null || album.equals(it.bucket)) shown.add(it);
        }
        adapter.notifyDataSetChanged();
        grid.setSelection(0);
        empty.setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        empty.setText("No photos or videos here yet.");
    }

    // ---- picking ----------------------------------------------------------------------------

    private void toggle(Item it) {
        if (picked.contains(it)) picked.remove(it);
        else if (picked.size() >= max) { Toast.makeText(this, "You can pick up to " + max, Toast.LENGTH_SHORT).show(); return; }
        else picked.add(it);
        adapter.notifyDataSetChanged();
        updateSend();
    }

    private void updateSend() {
        send.setText(picked.isEmpty() ? "Pick" : "Attach " + picked.size());
        send.setEnabled(!picked.isEmpty());
        send.setAlpha(picked.isEmpty() ? 0.5f : 1f);
        send.setPadding(dp(20), 0, dp(20), 0);
    }

    private void done() {
        if (picked.isEmpty()) return;
        ClipData clip = null;
        for (Item it : picked) {
            if (clip == null) clip = ClipData.newRawUri("media", it.uri());
            else clip.addItem(new ClipData.Item(it.uri()));
        }
        Intent r = new Intent();
        r.setClipData(clip);
        r.setData(picked.get(0).uri());
        r.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        setResult(RESULT_OK, r);
        finish();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        pool.shutdownNow();
        thumbs.evictAll();
    }

    // ---- grid -------------------------------------------------------------------------------

    private final class Adapter extends BaseAdapter {
        @Override public int getCount() { return shown.size(); }
        @Override public Object getItem(int p) { return shown.get(p); }
        @Override public long getItemId(int p) { return p; }

        @Override public View getView(int pos, View v, ViewGroup parent) {
            FrameLayout f = (FrameLayout) v;
            if (f == null) {
                f = new FrameLayout(MediaPickerActivity.this);
                f.setLayoutParams(new GridView.LayoutParams(cell, cell));
                ImageView iv = new ImageView(MediaPickerActivity.this);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackgroundColor(Palette.get().bgDarker);
                f.addView(iv, new FrameLayout.LayoutParams(-1, -1));
                TextView len = new TextView(MediaPickerActivity.this);
                len.setTextColor(Color.WHITE);
                len.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
                len.setBackgroundResource(R.drawable.badge_dark);
                len.setPadding(dp(4), dp(1), dp(4), dp(1));
                FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.LEFT);
                llp.setMargins(dp(4), dp(4), dp(4), dp(4));
                f.addView(len, llp);
                TextView mark = new TextView(MediaPickerActivity.this);
                mark.setGravity(Gravity.CENTER);
                mark.setTextColor(Color.WHITE);
                mark.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
                mark.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
                FrameLayout.LayoutParams mlp = new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.TOP | Gravity.RIGHT);
                mlp.setMargins(dp(5), dp(5), dp(5), dp(5));
                f.addView(mark, mlp);
            }
            Item it = shown.get(pos);
            ImageView iv = (ImageView) f.getChildAt(0);
            TextView len = (TextView) f.getChildAt(1);
            TextView mark = (TextView) f.getChildAt(2);
            bind(iv, it);
            len.setVisibility(it.video ? View.VISIBLE : View.GONE);
            if (it.video) {
                len.setText(AudioPlayer.fmt(it.duration));
                len.setCompoundDrawablesWithIntrinsicBounds(null, null, null, null);
                len.setCompoundDrawables(Icons.get(MediaPickerActivity.this, R.drawable.mi_videocam, Color.WHITE, 12), null, null, null);
            }
            int n = picked.indexOf(it);
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            g.setColor(n >= 0 ? Palette.get().accent : 0x55000000);
            g.setStroke(dp(2), Color.WHITE);
            mark.setBackground(g);
            mark.setText(n >= 0 ? String.valueOf(n + 1) : "");
            iv.setAlpha(n >= 0 ? 0.75f : 1f);
            f.setContentDescription((it.video ? "Video " : "Photo ") + (n >= 0 ? "picked" : ""));
            return f;
        }
    }

    private void bind(final ImageView iv, final Item it) {
        final String key = (it.video ? "v" : "i") + it.id;
        iv.setTag(key);
        Bitmap b = thumbs.get(key);
        if (b != null) { iv.setImageBitmap(b); return; }
        iv.setImageDrawable(null);
        final WeakReference<ImageView> ref = new WeakReference<>(iv);
        final ContentResolver cr = getContentResolver();
        pool.execute(new Runnable() { @Override public void run() {
            ImageView v = ref.get();
            if (v == null || !key.equals(v.getTag())) return;
            Bitmap bm = null;
            try {
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inPreferredConfig = Bitmap.Config.RGB_565;
                bm = it.video ? MediaStore.Video.Thumbnails.getThumbnail(cr, it.id, MediaStore.Video.Thumbnails.MINI_KIND, o)
                        : MediaStore.Images.Thumbnails.getThumbnail(cr, it.id, MediaStore.Images.Thumbnails.MINI_KIND, o);
            } catch (Throwable ignored) {}
            if (bm == null) return;
            thumbs.put(key, bm);
            final Bitmap fb = bm;
            main.post(new Runnable() { @Override public void run() {
                ImageView v2 = ref.get();
                if (v2 != null && key.equals(v2.getTag())) v2.setImageBitmap(fb);
            }});
        }});
    }
}
