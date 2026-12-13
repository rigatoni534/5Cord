package com.fivecord.voice;

import android.content.Context;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.os.Process;
import android.util.Log;

/**
 * Mic and speaker for a call. The mic thread reads 20 ms frames (paced by AudioRecord),
 * optionally runs RNNoise on them, then a simple voice-activity gate, and hands frames to the native encoder; the speaker
 * thread pulls 20 ms of mixed audio and blocks on AudioTrack, so both run on the audio
 * clock rather than timers.
 */
public final class AudioIO {
    private static final String TAG = "12Cord/AudioIO";
    private static final int HANGOVER_FRAMES = 20;    // keep sending 400 ms after the voice stops

    private final AudioManager am;
    private final long media;
    private final int micRate;
    private final VoiceConnection conn;
    /** Tests: a tone (Hz) instead of the microphone (emulators run with -no-audio). */
    public static volatile int testToneHz;

    private volatile boolean running = true;
    private volatile boolean muted, deafened, denoise;
    private volatile float micLevel;
    private Thread mic, speaker;
    private int savedMode = AudioManager.MODE_NORMAL;
    private boolean savedSpeaker;

    /** The best mic rate this phone's VOICE_COMMUNICATION source accepts (48 kHz, else 16 kHz). */
    public static int pickMicRate() {
        for (int rate : new int[]{48000, 16000}) {
            int min = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            if (min <= 0) continue;
            AudioRecord r = null;
            try {
                r = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, rate,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, rate / 50 * 2 * 4));
                if (r.getState() == AudioRecord.STATE_INITIALIZED) return rate;
            } catch (Throwable ignored) {
            } finally {
                if (r != null) r.release();
            }
        }
        return 16000;
    }

    public AudioIO(Context ctx, long media, int micRate, VoiceConnection conn) {
        this.am = (AudioManager) ctx.getSystemService(Context.AUDIO_SERVICE);
        this.media = media;
        this.micRate = micRate;
        this.conn = conn;
    }

    public void start(boolean speakerOn) {
        savedMode = am.getMode();
        savedSpeaker = am.isSpeakerphoneOn();
        am.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT);
        am.setMode(AudioManager.MODE_IN_COMMUNICATION);
        setSpeaker(speakerOn);
        mic = new Thread(new Runnable() { @Override public void run() { micLoop(); } }, "call-mic");
        speaker = new Thread(new Runnable() { @Override public void run() { speakerLoop(); } }, "call-speaker");
        mic.start();
        speaker.start();
    }

    /** Stops both threads and waits for them, so the native engine can be freed afterwards. */
    public void stop() {
        running = false;
        for (Thread t : new Thread[]{mic, speaker}) {
            if (t == null) continue;
            try { t.join(1500); } catch (InterruptedException ignored) {}
        }
        am.setSpeakerphoneOn(savedSpeaker);
        am.setMode(savedMode);
        am.abandonAudioFocus(null);
    }

    /**
     * A second engine to mix into the speaker (the sound of a screen share being watched).
     * Setting 0 waits out any mix in progress, so that engine can be freed right after.
     */
    public void setExtra(long m) {
        synchronized (extraLock) { extra = m; }
    }
    private final Object extraLock = new Object();
    private volatile long extra;

    public void setMuted(boolean m) { muted = m; }
    public void setDeafened(boolean d) { deafened = d; }
    /** RNNoise on the mic before the voice gate (not on the test tone, which it would eat). */
    public void setNoiseSuppression(boolean on) { denoise = on; }
    public void setSpeaker(boolean on) {
        am.setMode(AudioManager.MODE_IN_COMMUNICATION);   // some Samsungs drop the route if the mode slipped
        am.setSpeakerphoneOn(on);
    }
    /** 0..1, for the "you're talking" ring. */
    public float micLevel() { return micLevel; }

    private void micLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        int frame = micRate / 50;
        int min = AudioRecord.getMinBufferSize(micRate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord rec = null;
        final int tone = testToneHz;
        if (tone == 0) {
            try {
                rec = new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION, micRate,
                        AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, frame * 2 * 4));
                if (rec.getState() != AudioRecord.STATE_INITIALIZED) throw new IllegalStateException("mic busy");
                rec.startRecording();
            } catch (Throwable t) {
                Log.w(TAG, "mic unavailable; listen-only", t);
                if (rec != null) rec.release();
                return;
            }
        }
        double phase = 0;
        short[] pcm = new short[frame];
        double floor = 300;          // running noise-floor estimate (RMS)
        int hang = 0;
        boolean talking = false;
        try {
            while (running) {
                int got = 0;
                if (rec == null) {                       // test tone, paced like a mic
                    for (int i = 0; i < frame; i++, phase += 2 * Math.PI * tone / micRate) pcm[i] = (short) (9000 * Math.sin(phase));
                    got = frame;
                    try { Thread.sleep(20); } catch (InterruptedException e) { break; }
                }
                while (got < frame && running) {
                    int n = rec.read(pcm, got, frame - got);
                    if (n <= 0) break;
                    got += n;
                }
                if (got < frame) continue;
                int vad = rec != null && denoise && !muted ? VoiceNative.mediaDenoise(media, pcm, micRate) : -1;
                double sum = 0;
                for (short s : pcm) sum += (double) s * s;
                double rms = Math.sqrt(sum / frame);
                micLevel = (float) Math.min(1, rms / 6000);
                // With noise suppression the hiss is gone, so the level gate only has to see the voice;
                // RNNoise's own voice probability keeps out what it let through (clicks, thumps).
                boolean voice = !muted && rms > Math.max(450, floor * 3) && (vad < 0 || vad >= 20);
                if (!voice) floor = rms < floor ? floor * 0.9 + rms * 0.1 : floor * 0.995 + rms * 0.005;
                if (voice) hang = HANGOVER_FRAMES;
                else if (hang > 0) hang--;
                boolean send = !muted && hang > 0;
                if (send && !talking) { talking = true; conn.setSpeaking(true); }
                if (!send && talking) {
                    talking = false;
                    VoiceNative.mediaSilence(media, 5);
                    conn.setSpeaking(false);
                }
                // Audio may only flow once the server has our Speaking op (else: invalid SSRC).
                VoiceNative.mediaSend(media, pcm, send && conn.speakingAnnounced());
            }
        } finally {
            if (talking) VoiceNative.mediaSilence(media, 5);
            if (rec != null) {
                try { rec.stop(); } catch (Throwable ignored) {}
                rec.release();
            }
        }
    }

    private void speakerLoop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO);
        int min = AudioTrack.getMinBufferSize(48000, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT);
        AudioTrack track = null;
        try {
            track = new AudioTrack(AudioManager.STREAM_VOICE_CALL, 48000, AudioFormat.CHANNEL_OUT_STEREO,
                    AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 1920 * 2 * 3), AudioTrack.MODE_STREAM);
            if (track.getState() != AudioTrack.STATE_INITIALIZED) throw new IllegalStateException("no output");
            track.play();
        } catch (Throwable t) {
            // No speaker: keep draining the jitter buffers on a 20 ms clock so the call stays sane.
            Log.w(TAG, "speaker unavailable", t);
            if (track != null) track.release();
            track = null;
        }
        short[] out = new short[1920], more = new short[1920];
        try {
            while (running) {
                VoiceNative.mediaMix(media, out);
                if (extra != 0) {
                    synchronized (extraLock) {
                        if (extra != 0) {
                            VoiceNative.mediaMix(extra, more);
                            for (int i = 0; i < out.length; i++) {
                                int v = out[i] + more[i];
                                out[i] = (short) (v > 32767 ? 32767 : v < -32768 ? -32768 : v);
                            }
                        }
                    }
                }
                if (deafened) java.util.Arrays.fill(out, (short) 0);
                if (track != null) track.write(out, 0, out.length);
                else try { Thread.sleep(20); } catch (InterruptedException e) { break; }
            }
        } finally {
            if (track != null) {
                try { track.stop(); } catch (Throwable ignored) {}
                track.release();
            }
        }
    }
}
