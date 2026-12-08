package com.fivecord.util.anim;

import android.graphics.Canvas;
import android.graphics.Movie;

/** GIF frames from the platform decoder (android.graphics.Movie, drawn on a software canvas). */
public final class GifFrames implements AnimDrawable.Frames {
    private final Movie movie;

    private GifFrames(Movie m) { movie = m; }

    public static GifFrames decode(byte[] data) {
        try {
            Movie m = Movie.decodeByteArray(data, 0, data.length);
            if (m == null || m.width() <= 0 || m.height() <= 0) return null;
            return new GifFrames(m);
        } catch (Throwable e) {
            return null;
        }
    }

    @Override public int width() { return movie.width(); }
    @Override public int height() { return movie.height(); }
    @Override public long duration() { return movie.duration(); }

    @Override public void render(Canvas c, long t) {
        synchronized (movie) { // one Movie can be shared by several drawables
            movie.setTime((int) t);
            movie.draw(c, 0, 0);
        }
    }

    /** Movie doesn't expose frame delays; 30 fps is enough to hit every GIF frame closely. */
    @Override public long nextDelay(long t) { return 33; }
}
