package com.fivecord.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import com.fivecord.R;
import com.fivecord.net.Http;
import com.fivecord.util.LinkTouch;

import java.io.File;
import java.io.FileOutputStream;

import okhttp3.Request;
import okhttp3.Response;

/**
 * Picture viewer as a popup over the chat: dimmed background, pinch to zoom, swipe up or down to
 * close, tap to hide the bar. Save, share and open the original from the bar. Loads a
 * screen-sized copy (via Discord's media proxy) to stay within memory.
 */
public final class ImageActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    private static final String EXTRA_URL = "url", EXTRA_ORIGINAL = "original", EXTRA_NAME = "name";
    private ZoomImageView image;
    private ProgressBar progress;
    private TextView error;
    private Bitmap bitmap;
    private ViewerChrome chrome;
    private volatile boolean destroyed;
    /** Test hook. */
    public static volatile ImageActivity lastShown;

    public static void open(Context ctx, String url, String original, String name) {
        Intent i = new Intent(ctx, ImageActivity.class);
        i.putExtra(EXTRA_URL, url);
        i.putExtra(EXTRA_ORIGINAL, original);
        i.putExtra(EXTRA_NAME, name);
        ctx.startActivity(i);
    }

    public boolean loaded() { return bitmap != null; }
    public ViewerChrome chrome() { return chrome; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        lastShown = this;
        String name = getIntent().getStringExtra(EXTRA_NAME);
        final String original = getIntent().getStringExtra(EXTRA_ORIGINAL);
        chrome = new ViewerChrome(this, name != null && !name.startsWith("SPOILER_") ? name : "Image");
        image = new ZoomImageView(this);
        image.setTag("viewer_image");
        chrome.content.addView(image, new FrameLayout.LayoutParams(-1, -1));
        progress = new ProgressBar(this);
        chrome.content.addView(progress, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        error = new TextView(this);
        error.setTextColor(0xFFDBDEE1);
        error.setGravity(Gravity.CENTER);
        error.setVisibility(View.GONE);
        chrome.content.addView(error, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        image.host = chrome.dragHost(image);

        chrome.action(R.drawable.mi_save_alt, "Save to gallery", new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (bitmap == null) return;
                com.fivecord.util.Gallery.save(ImageActivity.this, bitmap);
            }
        });
        chrome.action(R.drawable.mi_share, "Share", new View.OnClickListener() {
            @Override public void onClick(View v) { share(); }
        });
        if (original != null) chrome.action(R.drawable.mi_open_in_new, "Open original", new View.OnClickListener() {
            @Override public void onClick(View v) { LinkTouch.open(ImageActivity.this, original); }
        });
        setContentView(chrome.root);

        final String url = getIntent().getStringExtra(EXTRA_URL);
        final int max = Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels);
        new Thread(new Runnable() { @Override public void run() {
            Bitmap bm = null;
            String err = null;
            try {
                Response r = Http.client(ImageActivity.this).newCall(new Request.Builder().url(url).build()).execute();
                if (!r.isSuccessful()) { err = "HTTP " + r.code(); r.close(); }
                else {
                    byte[] data = r.body().bytes();
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    BitmapFactory.decodeByteArray(data, 0, data.length, o);
                    int s = 1;
                    while (o.outWidth / (s * 2) >= max || o.outHeight / (s * 2) >= max) s *= 2;
                    o = new BitmapFactory.Options();
                    o.inSampleSize = s;
                    bm = BitmapFactory.decodeByteArray(data, 0, data.length, o);
                    if (bm == null) err = "Unsupported image format";
                }
            } catch (OutOfMemoryError e) {
                err = "Image too large for this device";
            } catch (Exception e) {
                err = "Couldn't load image: " + e.getMessage();
            }
            final Bitmap fb = bm;
            final String fe = err;
            runOnUiThread(new Runnable() { @Override public void run() {
                if (destroyed) { if (fb != null) fb.recycle(); return; }
                progress.setVisibility(View.GONE);
                if (fb != null) { bitmap = fb; image.setImageBitmap(fb); }
                else { error.setText(fe); error.setVisibility(View.VISIBLE); }
            }});
        }}, "image").start();
    }

    private void share() {
        if (bitmap == null) return;
        try {
            File f = new File(com.fivecord.util.CameraProvider.dir(this), "5cord_share.jpg");
            FileOutputStream out = new FileOutputStream(f);
            bitmap.compress(Bitmap.CompressFormat.JPEG, 92, out);
            out.close();
            android.net.Uri uri = com.fivecord.util.CameraProvider.shotUri(this, f.getName());
            Intent s = new Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, uri)
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(s, "Share image"));
        } catch (Exception e) {
            Toast.makeText(this, "Couldn't share: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        destroyed = true;
        image.setImageDrawable(null);
        if (bitmap != null) bitmap.recycle();
    }
}
