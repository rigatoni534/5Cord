package com.fivecord.voice;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * DAVE (Discord's audio/video end-to-end encryption) session state machine for one call,
 * following libdave's reference DaveSessionManager. The voice gateway is the MLS external
 * sender; this class answers its opcodes 21–31 and hands key ratchets to the media engine.
 *
 * Plain Java on purpose (no Android classes) so the host test drives exactly this code.
 * Not thread-safe: call everything from the voice connection's thread.
 */
public final class Dave {
    /** What Dave needs to send back to the voice gateway. */
    public interface Out {
        void binary(int op, byte[] payload);      // 26 key package, 28 commit + welcome
        void transitionReady(int transitionId);   // op 23
        void invalidCommitWelcome(int transitionId); // op 31
    }

    private static final int INIT_TRANSITION = 0;

    private final long session;
    private final long media;
    private final String self;
    private final long groupId;
    private final Out out;
    private final Set<String> users = new LinkedHashSet<>();
    private final Map<Integer, Integer> transitions = new HashMap<>();
    private int latestVersion;
    private int version;                         // the version currently applied to media

    public Dave(long media, String selfUserId, long groupId, Out out) {
        this.session = VoiceNative.daveCreate();
        this.media = media;
        this.self = selfUserId;
        this.groupId = groupId;
        this.out = out;
    }

    public static int maxVersion() { return VoiceNative.daveMaxVersion(); }

    public void close() { VoiceNative.daveDestroy(session); }

    /** The DAVE version media is using now (0 = not end-to-end encrypted). */
    public int version() { return version; }

    public Set<String> users() { return users; }

    // ---- roster (voice gateway ops 11 / 13) --------------------------------

    public void userJoined(String userId) {
        if (userId == null || userId.equals(self) || !users.add(userId)) return;
        VoiceNative.daveAddUser(session, userId);
        ratchet(userId, latestVersion);
    }

    public void userLeft(String userId) {
        if (userId == null || !users.remove(userId)) return;
        VoiceNative.daveRemoveUser(session, userId);
        if (media != 0) VoiceNative.mediaRemoveUser(media, userId);
    }

    // ---- voice gateway -> client ------------------------------------------

    /** Op 4 Session Description's dave_protocol_version. */
    public void onSelectProtocolAck(int protocolVersion) { init(protocolVersion); }

    /** Op 21. */
    public void onPrepareTransition(int transitionId, int protocolVersion) {
        prepareRatchets(transitionId, protocolVersion);
        if (transitionId != INIT_TRANSITION) out.transitionReady(transitionId);
    }

    /** Op 22. */
    public void onExecuteTransition(int transitionId) { execute(transitionId); }

    /** Op 24. */
    public void onPrepareEpoch(long epoch, int protocolVersion) {
        if (epoch == 1) {
            VoiceNative.daveInit(session, protocolVersion, groupId, self);
            sendKeyPackage();
        }
    }

    /** Op 25. */
    public void onExternalSender(byte[] pkg) { VoiceNative.daveExternalSender(session, pkg); }

    /** Op 27. */
    public void onProposals(byte[] proposals) {
        byte[] commitWelcome = VoiceNative.daveProposals(session, proposals);
        if (commitWelcome != null) out.binary(28, commitWelcome);
    }

    /** Op 29: transition id + commit. */
    public void onAnnounceCommit(int transitionId, byte[] commit) {
        int r = VoiceNative.daveCommit(session, commit);
        if (r == 1) return;
        if (r == 0) {
            prepareRatchets(transitionId, VoiceNative.daveVersion(session));
            if (transitionId != INIT_TRANSITION) out.transitionReady(transitionId);
        } else {
            out.invalidCommitWelcome(transitionId);
            init(VoiceNative.daveVersion(session));
        }
    }

    /** Op 30: transition id + welcome. */
    public void onWelcome(int transitionId, byte[] welcome) {
        if (VoiceNative.daveWelcome(session, welcome) == 0) {
            prepareRatchets(transitionId, VoiceNative.daveVersion(session));
            if (transitionId != INIT_TRANSITION) out.transitionReady(transitionId);
        } else {
            out.invalidCommitWelcome(transitionId);
            sendKeyPackage();
        }
    }

    // ---- internals ----------------------------------------------------------

    private void init(int protocolVersion) {
        if (protocolVersion > 0) {
            VoiceNative.daveInit(session, protocolVersion, groupId, self);
            sendKeyPackage();
        } else {
            prepareRatchets(INIT_TRANSITION, 0);
            execute(INIT_TRANSITION);
        }
    }

    private void sendKeyPackage() {
        byte[] kp = VoiceNative.daveKeyPackage(session);
        if (kp != null) out.binary(26, kp);
    }

    private void prepareRatchets(int transitionId, int protocolVersion) {
        for (String u : users) ratchet(u, protocolVersion);
        if (transitionId == INIT_TRANSITION) ratchet(self, protocolVersion);
        else transitions.put(transitionId, protocolVersion);
        latestVersion = protocolVersion;
    }

    private void execute(int transitionId) {
        Integer v = transitions.remove(transitionId);
        if (v == null) {
            // The init transition is applied straight away in prepareRatchets.
            if (transitionId == INIT_TRANSITION) version = latestVersion;
            return;
        }
        if (v == 0) VoiceNative.daveReset(session);
        ratchet(self, v);
    }

    private void ratchet(String userId, int protocolVersion) {
        boolean isSelf = userId.equals(self);
        if (isSelf) version = protocolVersion;
        if (media != 0) VoiceNative.mediaRatchet(media, session, userId, isSelf, protocolVersion);
    }
}
