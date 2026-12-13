package com.fivecord.util;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.widget.Toast;

import java.io.OutputStream;

/**
 * Saves pictures to Pictures/12Cord through MediaStore (scoped storage: no storage permission).
 * The entry stays pending until it's fully written, so the gallery never shows half a file.
 */
public final class Gallery {
    private Gallery() {}

    public static Uri save(Activity act, Bitmap b) {
        ContentResolver cr = act.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.Images.Media.DISPLAY_NAME, "12Cord_" + System.currentTimeMillis() + ".png");
        v.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        v.put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/12Cord");
        v.put(MediaStore.Images.Media.IS_PENDING, 1);
        Uri uri = null;
        try {
            uri = cr.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), v);
            if (uri == null) throw new Exception("no gallery");
            OutputStream out = cr.openOutputStream(uri);
            try {
                if (!b.compress(Bitmap.CompressFormat.PNG, 100, out)) throw new Exception("encode");
            } finally {
                if (out != null) out.close();
            }
            v.clear();
            v.put(MediaStore.Images.Media.IS_PENDING, 0);
            cr.update(uri, v, null, null);
            Toast.makeText(act, "Saved to Pictures/12Cord", Toast.LENGTH_SHORT).show();
            return uri;
        } catch (Exception e) {
            if (uri != null) try { cr.delete(uri, null, null); } catch (Exception ignored) {}
            Toast.makeText(act, "Couldn't save to the gallery", Toast.LENGTH_SHORT).show();
            return null;
        }
    }
}
