package com.fivecord.codec;

import android.graphics.Bitmap;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioTrack;
import android.view.Surface;

import java.io.IOException;

/**
 * Plays a local file with the codec pack (FFmpeg + dav1d, see /codecs in the source): the picture
 * is drawn straight into a Surface by native threads, the sound is pulled here into an AudioTrack,
 * and the native side keeps the picture in step with what the AudioTrack has played.
 * Only usable after {@link Codecs#load} succeeded.
 */
public final class NativePlayer {
    static native String nVersion();
    private static native long nOpen(String path, String[] err);
    private static native String nInfo(long h);
    private static native long nDuration(long h);
    private static native boolean nHasVideo(long h);
    private static native boolean nHasAudio(long h);
    private static native int nAudioRate(long h);
    private static native int nAudioChannels(long h);
    private static native int nWidth(long h);
    private static native int nHeight(long h);
    private static native int nDropped(long h);
    private static native int nShown(long h);
    private static native void nSetSurface(long h, Surface s, int maxW, int maxH);
    private static native void nStart(long h);
    private static native void nPause(long h, boolean pause);
    private static native void nSeek(long h, long ms);
    private static native long nPosition(long h);
    private static native boolean nEnded(long h);
    private static native int nReadAudio(long h, byte[] buf);
    private static native void nAudioHead(long h, long head);
    private static native void nDisableAudio(long h);
    private static native boolean nGrab(long h, Bitmap bmp);
    private static native void nClose(long h);

    private long h;
    private volatile boolean paused, closed, started, muted;
    private Thread audio;
    private final Object lock = new Object();

    private NativePlayer(long h) { this.h = h; }

    /** Opens a file; throws with FFmpeg's reason if nothing in it can be played. */
    public static NativePlayer open(String path) throws IOException {
        String[] err = new String[1];
        long h = nOpen(path, err);
        if (h == 0) throw new IOException(err[0] != null ? err[0] : "can't open");
        return new NativePlayer(h);
    }

    public String info() { synchronized (lock) { return closed ? "" : nInfo(h); } }
    public long duration() { synchronized (lock) { return closed ? 0 : nDuration(h); } }
    public boolean hasVideo() { synchronized (lock) { return !closed && nHasVideo(h); } }
    public boolean hasAudio() { synchronized (lock) { return !closed && nHasAudio(h); } }
    /** Shown size (rotation applied), after {@link #setSurface}. */
    public int width() { synchronized (lock) { return closed ? 0 : nWidth(h); } }
    public int height() { synchronized (lock) { return closed ? 0 : nHeight(h); } }
    public int dropped() { synchronized (lock) { return closed ? 0 : nDropped(h); } }
    public int shown() { synchronized (lock) { return closed ? 0 : nShown(h); } }
    public boolean isStarted() { return started; }
    public boolean isPlaying() { return started && !paused && !closed; }

    /** The surface to draw into; the picture is scaled to fit maxW x maxH. Null when it goes away. */
    public void setSurface(Surface s, int maxW, int maxH) {
        synchronized (lock) { if (!closed) nSetSurface(h, s, maxW, maxH); }
    }

    /** Starts playing; {@code sound} false plays muted (looping GIF-style videos). */
    public void start(boolean sound) {
        synchronized (lock) {
            if (closed || started) return;
            started = true;
            muted = !sound;
            if (!sound || !nHasAudio(h)) nDisableAudio(h);
            nStart(h);
        }
        if (sound && hasAudio()) {
            audio = new Thread(new Runnable() { @Override public void run() { audioLoop(); } }, "codec-audio");
            audio.start();
        }
    }

    public void pause() { synchronized (lock) { if (!closed) { paused = true; nPause(h, true); } } }
    public void resume() { synchronized (lock) { if (!closed) { paused = false; nPause(h, false); } } }
    public void seekTo(long ms) { synchronized (lock) { if (!closed) nSeek(h, ms); } }
    public long position() { synchronized (lock) { return closed ? 0 : nPosition(h); } }
    public boolean ended() { synchronized (lock) { return !closed && started && nEnded(h); } }

    /** The picture on screen now (for screenshots), or null. */
    public Bitmap grab() {
        synchronized (lock) {
            if (closed) return null;
            int w = nWidth(h), hh = nHeight(h);
            if (w <= 0 || hh <= 0) return null;
            Bitmap b = Bitmap.createBitmap(w, hh, Bitmap.Config.RGB_565);
            return nGrab(h, b) ? b : null;
        }
    }

    public void close() {
        Thread a;
        synchronized (lock) {
            if (closed) return;
            closed = true;
            a = audio;
        }
        if (a != null) {
            a.interrupt();
            try { a.join(2000); } catch (InterruptedException ignored) {}
        }
        synchronized (lock) { nClose(h); h = 0; }
    }

    private AudioTrack newTrack(int rate, int ch) {
        int cfg = ch == 1 ? AudioFormat.CHANNEL_OUT_MONO : AudioFormat.CHANNEL_OUT_STEREO;
        int min = AudioTrack.getMinBufferSize(rate, cfg, AudioFormat.ENCODING_PCM_16BIT);
        if (min <= 0) return null;
        int size = Math.max(min * 2, rate * ch * 2 / 5); // ~200 ms
        try {
            @SuppressWarnings("deprecation")
            AudioTrack t = new AudioTrack(AudioManager.STREAM_MUSIC, rate, cfg, AudioFormat.ENCODING_PCM_16BIT, size, AudioTrack.MODE_STREAM);
            if (t.getState() != AudioTrack.STATE_INITIALIZED) { t.release(); return null; }
            return t;
        } catch (Exception e) {
            return null;
        }
    }

    /** Pulls PCM from the decoder into an AudioTrack and reports what has been heard. */
    private void audioLoop() {
        android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_AUDIO);
        int rate, ch;
        synchronized (lock) { if (closed) return; rate = nAudioRate(h); ch = nAudioChannels(h); }
        byte[] buf = new byte[16384];
        AudioTrack t = null;
        try {
            while (!closed) {
                if (paused) {
                    if (t != null && t.getPlayState() == AudioTrack.PLAYSTATE_PLAYING) t.pause();
                    try { Thread.sleep(20); } catch (InterruptedException e) { break; }
                    continue;
                }
                if (t == null) {
                    t = newTrack(rate, ch);
                    if (t == null) { synchronized (lock) { if (!closed) nDisableAudio(h); } return; }
                }
                if (t.getPlayState() != AudioTrack.PLAYSTATE_PLAYING) t.play();
                int n;
                synchronized (lock) { if (closed) break; }
                n = nReadAudio(h, buf); // blocks briefly; not under the lock so pause/seek stay quick
                if (n == -2) { t.pause(); t.flush(); t.release(); t = null; continue; }
                if (n == -1) {
                    // the sound has ended: keep telling the picture what is still playing out, then
                    // wait (a seek back brings more sound, announced by -2)
                    if (t.getPlayState() == AudioTrack.PLAYSTATE_PLAYING)
                        synchronized (lock) { if (!closed) nAudioHead(h, t.getPlaybackHeadPosition() & 0xFFFFFFFFL); }
                    try { Thread.sleep(30); } catch (InterruptedException e) { break; }
                    continue;
                }
                if (n == 0) continue;
                int off = 0;
                while (off < n && !closed) {
                    int w = t.write(buf, off, n - off);
                    if (w <= 0) break;
                    off += w;
                }
                synchronized (lock) { if (!closed) nAudioHead(h, t.getPlaybackHeadPosition() & 0xFFFFFFFFL); }
            }
        } finally {
            if (t != null) { try { t.pause(); t.flush(); t.release(); } catch (Exception ignored) {} }
        }
    }
}
