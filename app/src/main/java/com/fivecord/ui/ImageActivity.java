package com.fivecord.ui;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import com.fivecord.net.Http;
import com.fivecord.util.LinkTouch;

import okhttp3.Request;
import okhttp3.Response;

/** Full-size viewer. Loads a screen-sized copy (via Discord's media proxy) to stay within memory. */
public final class ImageActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context base) {
        super.attachBaseContext(com.fivecord.util.Look.wrap(base));
    }

    private static final String EXTRA_URL = "url", EXTRA_ORIGINAL = "original", EXTRA_NAME = "name";
    private ZoomImageView image;
    private ProgressBar progress;
    private TextView error;
    private Bitmap bitmap;
    private volatile boolean destroyed;

    public static void open(Context ctx, String url, String original, String name) {
        Intent i = new Intent(ctx, ImageActivity.class);
        i.putExtra(EXTRA_URL, url);
        i.putExtra(EXTRA_ORIGINAL, original);
        i.putExtra(EXTRA_NAME, name);
        ctx.startActivity(i);
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        float d = getResources().getDisplayMetrics().density;
        FrameLayout root = new FrameLayout(this);
        image = new ZoomImageView(this);
        root.addView(image, new FrameLayout.LayoutParams(-1, -1));
        progress = new ProgressBar(this);
        root.addView(progress, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        error = new TextView(this);
        error.setTextColor(0xFFDBDEE1);
        error.setGravity(Gravity.CENTER);
        error.setVisibility(View.GONE);
        root.addView(error, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER));
        Button browser = new Button(this);
        browser.setText("Open original");
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(-2, (int) (52 * d), Gravity.BOTTOM | Gravity.RIGHT);
        lp.setMargins(0, 0, (int) (12 * d), (int) (12 * d));
        root.addView(browser, lp);
        browser.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String o = getIntent().getStringExtra(EXTRA_ORIGINAL);
                if (o != null) LinkTouch.open(ImageActivity.this, o);
            }
        });
        setContentView(root);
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

    @Override protected void onDestroy() {
        super.onDestroy();
        destroyed = true;
        image.setImageDrawable(null);
        if (bitmap != null) bitmap.recycle();
    }
}
