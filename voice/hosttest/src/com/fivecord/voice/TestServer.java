package com.fivecord.voice;

/** Host test only: the MLS external sender role the voice gateway plays. */
final class TestServer {
    static native long create(long groupId);
    static native void destroy(long h);
    static native byte[] externalSender(long h);
    static native byte[] proposeAdd(long h, int epoch, byte[] keyPackage);
    static native byte[][] splitCommitWelcome(long h, byte[] commitWelcome);
}
