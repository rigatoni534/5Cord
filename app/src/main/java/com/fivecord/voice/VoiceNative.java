package com.fivecord.voice;

/**
 * JNI bindings for libfivevoice.so (built by voice/build.sh): the DAVE MLS session plus the
 * media engine (UDP/RTP transport, Opus, DAVE frame encryption, jitter buffer and mixing).
 * Handles are native pointers; 0 means "none".
 */
public final class VoiceNative {
    private VoiceNative() {}

    private static volatile Boolean loaded;

    /** Loads the library once; false if this device can't (wrong ABI, missing file). */
    public static synchronized boolean load() {
        if (loaded == null) {
            try {
                System.loadLibrary("fivevoice");
                loaded = true;
            } catch (Throwable t) {
                loaded = false;
            }
        }
        return loaded;
    }

    // ---- DAVE MLS session -------------------------------------------------
    public static native int daveMaxVersion();
    public static native long daveCreate();
    public static native void daveDestroy(long s);
    public static native void daveInit(long s, int version, long groupId, String selfUserId);
    public static native void daveReset(long s);
    public static native int daveVersion(long s);
    public static native void daveExternalSender(long s, byte[] pkg);
    public static native void daveAddUser(long s, String userId);
    public static native void daveRemoveUser(long s, String userId);
    public static native byte[] daveKeyPackage(long s);
    /** Op 27 payload in; op 28 payload (commit + welcome) out, or null. */
    public static native byte[] daveProposals(long s, byte[] proposals);
    /** 0 roster updated, 1 ignored, -1 failed. */
    public static native int daveCommit(long s, byte[] commit);
    /** 0 joined, -1 failed. */
    public static native int daveWelcome(long s, byte[] welcome);

    // ---- media engine -----------------------------------------------------
    /** micRate: the AudioRecord rate (48000 or 16000); frames are micRate/50 mono samples. */
    public static native long mediaCreate(int micRate);
    public static native void mediaDestroy(long m);
    /** UDP IP discovery (blocking). Returns "ip:port" as the voice server sees us, or null. */
    public static native String mediaConnect(long m, String ip, int port, int ssrc);
    public static native boolean mediaStart(long m, String mode, byte[] secretKey);
    /** Returns the Opus bytes sent (0 when transmit is false or nothing went out). */
    public static native int mediaSend(long m, short[] pcm, boolean transmit);
    public static native void mediaSilence(long m, int frames);
    /** RNNoise in place on one 20 ms mic frame (micRate/50 samples). Returns voice probability 0..100, or -1. */
    public static native int mediaDenoise(long m, short[] pcm, int rate);
    /** 20 ms of everyone mixed: 960 stereo frames (1920 shorts). */
    public static native void mediaMix(long m, short[] out);
    public static native void mediaSsrc(long m, int ssrc, String userId);
    public static native void mediaRemoveUser(long m, String userId);
    /** Hand a user's key ratchet to the encryptor (self) or their decryptor; version 0 = passthrough. */
    public static native void mediaRatchet(long m, long session, String userId, boolean self, int version);
    /** [received, sent, dropped, dave failures, ms since last send or -1]. */
    public static native int[] mediaStats(long m);
    public static native int[] mediaSpeaking(long m);

    // ---- video (H.264 frames in Annex B; coding is MediaCodec's job) ----
    public static native void mediaVideoSetup(long m, int videoSsrc);
    /** Returns RTP packets sent, or -1. cvo: rotation / 90 (RTP video-orientation byte). */
    public static native int mediaVideoSend(long m, byte[] frame, int len, int rtpTs90k, int cvo);
    public static native boolean mediaKeyframeWanted(long m);
    public static native void mediaRequestKeyframe(long m, int ssrc);
    /** ssrc u32, rtp ts u32, flags u8 (1 key), rotation/90 u8, 2 spare, then the frame; null on timeout. */
    public static native byte[] mediaVideoNext(long m, int timeoutMs);
    public static native void mediaVideoClose(long m);
    /** [framesIn, dropped, plisSent, keyReqsIn, packetsSent, packetsIn, daveFails, nacksSent, rtxIn, nacksIn, rtxSent] */
    public static native int[] mediaVideoStats(long m);
    /** RTX: for our own video ssrc, where to resend on NACK; for someone else's, where their resends come from. */
    public static native void mediaVideoRtx(long m, int rtx, int ssrc);
    public static native void mediaVideoForget(long m, int ssrc);
}
