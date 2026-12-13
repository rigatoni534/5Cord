package com.fivecord.voice;

import android.graphics.SurfaceTexture;
import android.hardware.Camera;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.util.Log;

import java.nio.ByteBuffer;
import java.util.List;

/**
 * Your camera in a call: the camera's preview frames (NV21) go to the phone's hardware H.264
 * encoder, and each encoded frame to the native side, which encrypts (DAVE) and packetizes it.
 * The preview itself is drawn by the call screen's TextureView, so the camera only runs while
 * that screen is open. Everything happens on one "video-send" thread.
 */
@SuppressWarnings("deprecation")   // android.hardware.Camera: Camera2 is "legacy" on a Galaxy S4 anyway
public final class VideoSender {
    private static final String TAG = "12Cord/VideoTx";
    public static final int BITRATE = 800_000, FPS = 20;
    private static final int KEY_INTERVAL_S = 3;

    /** Tests (emulators have no camera): a moving test pattern instead of the camera. */
    public static volatile boolean testPattern;

    /** For tests: how the last colour-order check came out ("normal", "swapped", "unknown"). */
    public static String chromaProbe() { return ChromaProbe.last; }

    public interface Listener {
        /** Running (width x height as encoded), or failed with a reason to show. */
        void onCameraStarted(int width, int height);
        void onCameraFailed(String reason);
    }

    private final long media;
    private final Handler h;
    private final HandlerThread thread;
    private final Listener listener;

    // video-send thread
    private Camera camera;
    private MediaCodec encoder;
    private int width, height, colorFormat, cvo;
    /** This encoder reads V before U (see ChromaProbe): feed it NV21 order. */
    private boolean swapUV;
    private byte[] config, scratch;
    private long lastFrameNs, lastKeyNs;
    private final int tsBase = new java.util.Random().nextInt();
    private boolean front = true;
    private SurfaceTexture preview;
    private int displayRotation;
    private boolean running;
    public final java.util.concurrent.atomic.AtomicInteger framesSent = new java.util.concurrent.atomic.AtomicInteger();

    public VideoSender(long media, Listener listener) {
        this.media = media;
        this.listener = listener;
        thread = new HandlerThread("video-send", Process.THREAD_PRIORITY_DISPLAY);
        thread.start();
        h = new Handler(thread.getLooper());
    }

    public static boolean hasCamera() {
        return testPattern || Camera.getNumberOfCameras() > 0;
    }

    public static boolean hasTwoCameras() { return Camera.getNumberOfCameras() > 1; }

    /** Start (or restart) on this preview texture. displayRotation: 0/90/180/270 of the screen. */
    public void start(final SurfaceTexture st, final int displayRotation) {
        h.post(new Runnable() { @Override public void run() {
            closeCamera();
            preview = st;
            VideoSender.this.displayRotation = displayRotation;
            open();
        }});
    }

    public void switchCamera() {
        h.post(new Runnable() { @Override public void run() {
            if (!running || testPattern) return;
            front = !front;
            closeCamera();
            open();
        }});
    }

    public void setDisplayRotation(final int r) {
        h.post(new Runnable() { @Override public void run() {
            displayRotation = r;
            if (camera != null) applyRotation(currentInfo());
        }});
    }

    public boolean front() { return front; }

    /** Stops the camera and encoder and waits, so the engine can go away afterwards. */
    public void stop() {
        final Object done = new Object();
        final boolean[] fin = {false};
        h.post(new Runnable() { @Override public void run() {
            closeCamera();
            synchronized (done) { fin[0] = true; done.notifyAll(); }
        }});
        synchronized (done) {
            long until = System.currentTimeMillis() + 3000;
            while (!fin[0] && System.currentTimeMillis() < until) {
                try { done.wait(200); } catch (InterruptedException e) { break; }
            }
        }
        thread.quitSafely();
    }

    // ---- video-send thread ----------------------------------------------------------

    private int cameraId = -1;

    private Camera.CameraInfo currentInfo() {
        Camera.CameraInfo info = new Camera.CameraInfo();
        Camera.getCameraInfo(cameraId, info);
        return info;
    }

    private void open() {
        running = true;
        try {
            if (testPattern) {
                width = 320;
                height = 240;
                cvo = 0;
                startEncoder();
                listener.onCameraStarted(width, height);
                h.post(pattern);
                return;
            }
            int want = front ? Camera.CameraInfo.CAMERA_FACING_FRONT : Camera.CameraInfo.CAMERA_FACING_BACK;
            cameraId = -1;
            for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
                Camera.CameraInfo info = new Camera.CameraInfo();
                Camera.getCameraInfo(i, info);
                if (info.facing == want) { cameraId = i; break; }
            }
            if (cameraId < 0) { cameraId = 0; front = false; }
            camera = Camera.open(cameraId);
            Camera.Parameters p = camera.getParameters();
            Camera.Size size = pickSize(p.getSupportedPreviewSizes());
            width = size.width;
            height = size.height;
            p.setPreviewSize(width, height);
            p.setPreviewFormat(android.graphics.ImageFormat.NV21);
            int[] fps = pickFps(p.getSupportedPreviewFpsRange());
            if (fps != null) p.setPreviewFpsRange(fps[0], fps[1]);
            List<String> focus = p.getSupportedFocusModes();
            if (focus != null && focus.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO)) {
                p.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_VIDEO);
            }
            p.setRecordingHint(true);
            camera.setParameters(p);
            applyRotation(currentInfo());
            camera.setPreviewTexture(preview);
            startEncoder();
            int frame = width * height * 3 / 2;
            for (int i = 0; i < 3; i++) camera.addCallbackBuffer(new byte[frame]);
            camera.setPreviewCallbackWithBuffer(new Camera.PreviewCallback() {
                @Override public void onPreviewFrame(byte[] data, Camera c) {
                    if (running && data != null) frame(data);
                    if (camera != null && data != null) camera.addCallbackBuffer(data);
                }
            });
            camera.startPreview();
            listener.onCameraStarted(width, height);
        } catch (Exception e) {
            Log.w(TAG, "camera", e);
            closeCamera();
            listener.onCameraFailed(e instanceof RuntimeException && String.valueOf(e.getMessage()).contains("connect")
                    ? "The camera is in use by another app" : "Couldn't start the camera");
        }
    }

    private void applyRotation(Camera.CameraInfo info) {
        int disp;
        if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
            disp = (360 - (info.orientation + displayRotation) % 360) % 360;   // the preview is mirrored
            cvo = ((info.orientation + displayRotation) % 360) / 90;
        } else {
            disp = (info.orientation - displayRotation + 360) % 360;
            cvo = ((info.orientation - displayRotation + 360) % 360) / 90;
        }
        // The far end turns the picture by the RTP video-orientation byte; we send it unrotated.
        try { camera.setDisplayOrientation(disp); } catch (Exception ignored) {}
    }

    /** 640x480 if the camera has it (sizes stay 16-aligned, which old encoders insist on). */
    private static Camera.Size pickSize(List<Camera.Size> sizes) {
        Camera.Size best = null;
        for (Camera.Size s : sizes) {
            if (s.width == 640 && s.height == 480) return s;
        }
        for (Camera.Size s : sizes) {
            if (s.width % 16 != 0 || s.height % 16 != 0 || s.width > 960) continue;
            if (best == null || Math.abs(s.width - 640) < Math.abs(best.width - 640)) best = s;
        }
        return best != null ? best : sizes.get(0);
    }

    private static int[] pickFps(List<int[]> ranges) {
        if (ranges == null || ranges.isEmpty()) return null;
        int[] best = null;
        for (int[] r : ranges) {
            if (r[1] > FPS * 1000) continue;
            if (best == null || r[1] > best[1] || (r[1] == best[1] && r[0] < best[0])) best = r;
        }
        if (best != null) return best;
        for (int[] r : ranges) if (best == null || r[1] < best[1]) best = r;
        return best;
    }

    private void startEncoder() throws Exception {
        String name = null;
        colorFormat = 0;
        MediaCodecInfo[] infos = new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos();
        for (int pass = 0; pass < 2 && name == null; pass++) {
            for (MediaCodecInfo ci : infos) {
                if (!ci.isEncoder()) continue;
                boolean soft = ci.getName().startsWith("OMX.google.") || ci.getName().startsWith("c2.android.");
                if (pass == 0 && soft) continue;             // hardware first
                for (String t : ci.getSupportedTypes()) {
                    if (!"video/avc".equalsIgnoreCase(t)) continue;
                    int[] cf = ci.getCapabilitiesForType(t).colorFormats;
                    for (int c : cf) if (c == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) colorFormat = c;
                    if (colorFormat == 0) for (int c : cf) if (c == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar) colorFormat = c;
                    if (colorFormat != 0) { name = ci.getName(); break; }
                }
                if (name != null) break;
            }
        }
        if (name == null) throw new IllegalStateException("no H.264 encoder");
        swapUV = ChromaProbe.swapped(name, colorFormat, width, height);
        encoder = MediaCodec.createByCodecName(name);
        MediaFormat f = MediaFormat.createVideoFormat("video/avc", width, height);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, colorFormat);
        f.setInteger(MediaFormat.KEY_BIT_RATE, BITRATE);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, FPS);
        f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, KEY_INTERVAL_S);
        encoder.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
        encoder.start();
        scratch = new byte[width * height * 3 / 2];
        config = null;
        Log.i(TAG, "encoder " + name + " " + width + "x" + height + " color " + colorFormat + (swapUV ? " (U/V swapped)" : ""));
    }

    private void frame(byte[] nv21) {
        long now = System.nanoTime();
        if (now - lastFrameNs < (1_000_000_000L / FPS) - 5_000_000L) return;   // cap the frame rate
        lastFrameNs = now;
        if (encoder == null) return;
        try {
            if (VoiceNative.mediaKeyframeWanted(media) && now - lastKeyNs > 500_000_000L) {
                lastKeyNs = now;
                Bundle b = new Bundle();
                b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
                encoder.setParameters(b);
            }
            int idx = encoder.dequeueInputBuffer(0);
            if (idx >= 0) {
                int ySize = width * height, q = ySize / 4;
                System.arraycopy(nv21, 0, scratch, 0, ySize);
                // Camera gives NV21 (V, U pairs). swapUV: this encoder wants it the other way round.
                int u = swapUV ? 0 : 1, v = swapUV ? 1 : 0;
                if (colorFormat == MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420SemiPlanar) {
                    if (swapUV) System.arraycopy(nv21, ySize, scratch, ySize, 2 * q);
                    else for (int i = ySize; i + 1 < ySize + 2 * q; i += 2) {   // VU -> UV
                        scratch[i] = nv21[i + 1];
                        scratch[i + 1] = nv21[i];
                    }
                } else {                                                    // I420: U plane, V plane
                    for (int i = 0; i < q; i++) {
                        scratch[ySize + i] = nv21[ySize + 2 * i + u];
                        scratch[ySize + q + i] = nv21[ySize + 2 * i + v];
                    }
                }
                ByteBuffer in = encoder.getInputBuffers()[idx];
                in.clear();
                int n = Math.min(scratch.length, in.remaining());
                in.put(scratch, 0, n);
                encoder.queueInputBuffer(idx, 0, n, now / 1000, 0);
            }
            drain();
        } catch (Exception e) {
            Log.w(TAG, "encode", e);
        }
    }

    private byte[] out = new byte[64 * 1024];

    private void drain() {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        for (int guard = 0; guard < 8; guard++) {
            int idx = encoder.dequeueOutputBuffer(info, 0);
            if (idx < 0) {
                if (idx == MediaCodec.INFO_TRY_AGAIN_LATER) break;
                continue;
            }
            ByteBuffer b = encoder.getOutputBuffers()[idx];
            b.position(info.offset);
            b.limit(info.offset + info.size);
            if ((info.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) {
                config = new byte[info.size];
                b.get(config);
            } else if (info.size > 0) {
                boolean key = (info.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
                int pre = key && config != null ? config.length : 0;
                if (out.length < pre + info.size) out = new byte[(pre + info.size) * 3 / 2];
                if (pre > 0) System.arraycopy(config, 0, out, 0, pre);
                b.get(out, pre, info.size);
                int ts = tsBase + (int) (info.presentationTimeUs * 90 / 1000);
                if (VoiceNative.mediaVideoSend(media, out, pre + info.size, ts, cvo) > 0) framesSent.incrementAndGet();
            }
            encoder.releaseOutputBuffer(idx, false);
        }
    }

    private int patternTick;
    private final Runnable pattern = new Runnable() { @Override public void run() {
        if (!running || !testPattern) return;
        byte[] f = new byte[width * height * 3 / 2];
        int t = patternTick++;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) f[y * width + x] = (byte) (((x + t * 4) ^ y) & 0xFF);
        }
        java.util.Arrays.fill(f, width * height, f.length, (byte) 128);
        lastFrameNs = 0;
        frame(f);
        h.postDelayed(this, 1000 / FPS);
    }};

    private void closeCamera() {
        running = false;
        h.removeCallbacks(pattern);
        if (camera != null) {
            try { camera.setPreviewCallbackWithBuffer(null); } catch (Exception ignored) {}
            try { camera.stopPreview(); } catch (Exception ignored) {}
            try { camera.release(); } catch (Exception ignored) {}
            camera = null;
        }
        if (encoder != null) {
            try { encoder.stop(); } catch (Exception ignored) {}
            try { encoder.release(); } catch (Exception ignored) {}
            encoder = null;
        }
    }
}
