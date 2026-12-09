// libfivevoice: the native half of 5Cord voice calls.
//
// Java (com.fivecord.voice.VoiceNative) runs the voice gateway websocket and
// the DAVE state machine; this library owns everything that touches audio
// frames or keys:
//   - DAVE MLS session (libdave C API), one per call
//   - UDP socket, IP discovery, RTP, transport AEAD
//     (aead_aes256_gcm_rtpsize / aead_xchacha20_poly1305_rtpsize, BoringSSL)
//   - Opus encode (mic) and decode (per remote ssrc), jitter buffer, mixing
//   - DAVE frame encryptor (self) and per-user decryptors
//   - video: H.264 RTP packetizing (single NAL / FU-A) and depacketizing
//     (single NAL / STAP-A / FU-A), frame assembly, RTCP keyframe requests
//     (PLI/FIR) both ways and sender reports. Coding itself is Android's
//     MediaCodec (hardware) on the Java side; frames cross JNI as Annex B.
//
// Nothing here talks to Discord on its own: packets go out only when Java
// hands over a captured frame, so the send rate is the mic's 50 frames/s.

#include "rnnoise.h"
#include <jni.h>
#include <android/log.h>

#include <arpa/inet.h>
#include <errno.h>
#include <netinet/in.h>
#include <string.h>
#include <sys/socket.h>
#include <time.h>
#include <unistd.h>

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <deque>
#include <map>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#include <dave/dave.h>
#include <openssl/aead.h>
#include <opus.h>

#define TAG "fivevoice"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)

namespace {

const int RATE = 48000;
const int FRAME = 960;            // 20 ms at 48 kHz
const int RING = 32;              // jitter slots per source
const int START_DEPTH = 2;        // frames buffered before a source starts
const int MAX_DEPTH = 8;          // drop backlog beyond this (160 ms)
const int MAX_MISSING = 5;        // concealed frames before a source pauses
const uint8_t PT_OPUS = 0x78;      // 120, as declared in Select Protocol
const uint8_t PT_H264 = 103;
const uint8_t PT_RTX = 104;
const size_t VIDEO_MAX_PAYLOAD = 1100;  // per RTP packet, so packets stay well under 1280 bytes
const int VRING = 1024;                 // video packets kept per source while frames assemble
const size_t VQUEUE_MAX = 30;           // assembled frames waiting for the Java decoder (1 s at 30 fps)
const int GAP_WAIT_MS = 300;            // how long a hole may wait for a retransmission (NACK/RTX)
const int NACK_RETRY_MS = 90;           // ask again for a packet still missing after this long
const int NACK_TRIES = 3;
const int VHISTORY = 1024;              // sent video packets kept for retransmission
const uint8_t EXT_TWCC = 5, EXT_CVO = 4;  // one-byte RTP header extension ids Discord uses
const uint8_t SILENCE[3] = {0xF8, 0xFF, 0xFE};

int64_t nowMs() {
    timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t) ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

void put16(uint8_t* p, uint16_t v) { p[0] = v >> 8; p[1] = v; }
void put32(uint8_t* p, uint32_t v) { p[0] = v >> 24; p[1] = v >> 16; p[2] = v >> 8; p[3] = v; }
uint16_t get16(const uint8_t* p) { return (uint16_t) (p[0] << 8 | p[1]); }
uint32_t get32(const uint8_t* p) {
    return (uint32_t) p[0] << 24 | (uint32_t) p[1] << 16 | (uint32_t) p[2] << 8 | p[3];
}

std::string str(JNIEnv* env, jstring s) {
    if (!s) return std::string();
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string r(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

jbyteArray bytes(JNIEnv* env, const uint8_t* p, size_t n) {
    jbyteArray a = env->NewByteArray((jsize) n);
    if (a && n) env->SetByteArrayRegion(a, 0, (jsize) n, (const jbyte*) p);
    return a;
}

std::vector<uint8_t> vec(JNIEnv* env, jbyteArray a) {
    std::vector<uint8_t> v;
    if (!a) return v;
    v.resize(env->GetArrayLength(a));
    if (!v.empty()) env->GetByteArrayRegion(a, 0, (jsize) v.size(), (jbyte*) v.data());
    return v;
}

// ---------------------------------------------------------------- media

struct Slot {
    bool full = false;
    uint16_t seq = 0;
    std::vector<uint8_t> data;
};

struct Source {
    uint32_t ssrc = 0;
    OpusDecoder* dec = nullptr;
    Slot ring[RING];
    bool playing = false;
    uint16_t next = 0;
    int missing = 0;
    int64_t loudAt = 0;           // last time a decoded frame was above the speaking floor
    ~Source() { if (dec) opus_decoder_destroy(dec); }
};

// A received video packet, waiting for the rest of its frame.
struct VPkt {
    bool full = false;
    bool pad = false;             // padding only: takes a sequence number, carries no video
    uint16_t seq = 0;
    uint32_t ts = 0;
    bool marker = false;
    int cvo = -1;
    int64_t at = 0;
    std::vector<uint8_t> data;
};

struct VSource {
    uint32_t ssrc = 0;
    VPkt ring[VRING];
    bool haveLast = false;        // lastSeq = the last packet of the last frame handed on
    uint16_t lastSeq = 0;
    bool needKey = true;          // a frame was lost: drop until the next keyframe
    int64_t lastPli = 0;
    int64_t gapSince = 0;
    int rotation = 0;             // from the video-orientation extension (CVO), degrees
    bool haveMax = false;         // maxSeq = the newest sequence number seen
    uint16_t maxSeq = 0;
    uint16_t nackSeq[VRING] = {}; // per slot: which missing packet we asked for, when, how often
    int64_t nackAt[VRING] = {};
    uint8_t nackTries[VRING] = {};
};

// A video packet we sent, kept so a NACK can be answered with an RTX copy.
struct SentPkt {
    bool used = false;
    uint16_t seq = 0;
    uint32_t ts = 0;
    bool marker = false;
    int cvo = 0;
    int64_t resentAt = 0;
    std::vector<uint8_t> payload;
};

struct VFrame {
    uint32_t ssrc, ts;
    bool key;
    int rotation;
    std::vector<uint8_t> data;
};

bool isSpsStart(const std::vector<uint8_t>& d) {
    if (d.empty()) return false;
    int t = d[0] & 0x1F;
    if (t == 7) return true;
    if (t == 24 && d.size() > 3) return (d[3] & 0x1F) == 7;            // STAP-A starting with the SPS
    if (t == 28 && d.size() > 1) return (d[1] & 0x80) && ((d[1] & 0x1F) == 7 || (d[1] & 0x1F) == 5);
    return false;
}

struct Engine {
    int fd = -1;
    sockaddr_in dst{};
    uint32_t ssrc = 0;
    uint16_t seq = 0;
    uint32_t ts = 0;
    std::atomic<uint32_t> nonce{0};
    int mode = -1;                // 0 aes256-gcm, 1 xchacha20-poly1305
    EVP_AEAD_CTX sealCtx, openCtx;
    bool aead = false;

    OpusEncoder* enc = nullptr;
    int encRate = RATE;
    std::vector<int16_t> stereo;

    std::mutex sendMu;            // encryptor, encoder, counters
    DAVEEncryptorHandle encryptor = nullptr;

    std::mutex mu;                // sources, decryptors, ssrc map
    bool passthrough = true;      // DAVE version 0 until a ratchet says otherwise
    std::map<std::string, DAVEDecryptorHandle> decryptors;
    std::map<uint32_t, std::string> users;
    std::map<uint32_t, Source*> sources;

    std::thread rx;
    std::atomic<bool> running{false};
    std::atomic<int> recvd{0}, sent{0}, dropped{0}, daveFails{0};
    std::atomic<int64_t> lastSend{0};

    // video out (under sendMu)
    uint32_t vssrc = 0;
    std::atomic<uint32_t> vrtx{0};
    uint16_t vseq = 0, rtxSeq = 0;
    std::atomic<uint16_t> twcc{0};        // shared by first sends and retransmissions
    std::mutex histMu;
    SentPkt history[VHISTORY];
    std::atomic<int> nacksIn{0}, rtxSent{0};
    uint32_t vPackets = 0, vOctets = 0;
    int64_t lastSr = 0;
    std::vector<uint8_t> vbuf;
    std::atomic<bool> keyWanted{false};
    std::atomic<int> keyRequestsIn{0}, vSent{0};

    // video in (sources under mu, queue under vqMu)
    std::map<uint32_t, VSource*> vsources;
    std::mutex vqMu;
    std::condition_variable vqCv;
    std::deque<VFrame> vq;
    bool vqClosed = false;
    std::atomic<int> vFramesIn{0}, vFramesDropped{0}, plisSent{0};
    std::atomic<int> vPacketsIn{0}, vDaveFails{0}, nacksSent{0}, rtxIn{0};
    DenoiseState* denoiser = nullptr;      // RNNoise, mic thread only
    std::map<uint32_t, uint32_t> rtxOf;   // someone's RTX ssrc -> their video ssrc (under mu)

    ~Engine() {
        running = false;
        if (fd >= 0) shutdown(fd, SHUT_RDWR);
        if (rx.joinable()) rx.join();
        if (fd >= 0) close(fd);
        if (aead) { EVP_AEAD_CTX_cleanup(&sealCtx); EVP_AEAD_CTX_cleanup(&openCtx); }
        if (enc) opus_encoder_destroy(enc);
        if (denoiser) rnnoise_destroy(denoiser);
        if (encryptor) daveEncryptorDestroy(encryptor);
        for (auto& d : decryptors) daveDecryptorDestroy(d.second);
        for (auto& s : sources) delete s.second;
        for (auto& s : vsources) delete s.second;
    }

    void closeVideoQueue() {
        std::lock_guard<std::mutex> g(vqMu);
        vqClosed = true;
        vqCv.notify_all();
    }

    DAVEDecryptorHandle decryptorFor(const std::string& user) {
        auto it = decryptors.find(user);
        if (it != decryptors.end()) return it->second;
        DAVEDecryptorHandle d = daveDecryptorCreate();
        daveDecryptorTransitionToPassthroughMode(d, passthrough);
        decryptors[user] = d;
        return d;
    }

    size_t nonceLen() const { return mode == 1 ? 24 : 12; }

    // pkt[0..aad) is the clear header (also the AEAD's associated data); body is sealed after
    // it and the 4-byte nonce counter goes on the end. Thread-safe: the AEAD context is
    // read-only once keyed and the counter is atomic.
    bool sealAndSend(uint8_t* pkt, size_t cap, size_t aad, const uint8_t* body, size_t blen) {
        if (fd < 0 || !aead) return false;
        uint8_t n[24] = {0};
        put32(n, nonce++);
        size_t out = 0;
        if (cap < aad + 4 || !EVP_AEAD_CTX_seal(&sealCtx, pkt + aad, &out, cap - aad - 4, n, nonceLen(),
                                                 body, blen, pkt, aad)) return false;
        memcpy(pkt + aad + out, n, 4);
        return sendto(fd, pkt, aad + out + 4, 0, (sockaddr*) &dst, sizeof(dst)) > 0;
    }

    // RTP header + sealed payload + 4-byte nonce suffix.
    void sendFrame(const uint8_t* opus, size_t len) {
        if (fd < 0 || !aead) return;
        uint8_t frame[1500];
        const uint8_t* payload = opus;
        size_t plen = len;
        if (encryptor) {
            size_t cap = daveEncryptorGetMaxCiphertextByteSize(encryptor, DAVE_MEDIA_TYPE_AUDIO, len);
            if (cap > sizeof(frame)) return;
            size_t w = 0;
            int r = daveEncryptorEncrypt(encryptor, DAVE_MEDIA_TYPE_AUDIO, ssrc, opus, len,
                                         frame, sizeof(frame), &w);
            if (r != DAVE_ENCRYPTOR_RESULT_CODE_SUCCESS) { daveFails++; return; }
            payload = frame;
            plen = w;
        }
        uint8_t pkt[1600];
        pkt[0] = 0x80;
        pkt[1] = PT_OPUS;
        put16(pkt + 2, seq++);
        put32(pkt + 4, ts);
        put32(pkt + 8, ssrc);
        if (sealAndSend(pkt, sizeof(pkt), 12, payload, plen)) {
            sent++;
            lastSend = nowMs();
        }
    }

    // ---- video out ----------------------------------------------------------------

    // One RTP packet of video: header + one-byte extensions (transport-wide sequence number,
    // video orientation) + payload. head is the FU-A indicator/header (or nothing).
    void sendVideoPacket(const uint8_t* head, size_t hlen, const uint8_t* p, size_t n, bool marker,
                         uint32_t rtpTs, int cvo) {
        uint16_t seq = vseq++;
        {
            std::lock_guard<std::mutex> g(histMu);
            SentPkt& h = history[seq % VHISTORY];
            h.used = true;
            h.seq = seq;
            h.ts = rtpTs;
            h.marker = marker;
            h.cvo = cvo;
            h.resentAt = 0;
            h.payload.assign(head, head + hlen);
            h.payload.insert(h.payload.end(), p, p + n);
        }
        if (sealVideo(PT_H264, vssrc, seq, nullptr, 0, head, hlen, p, n, marker, rtpTs, cvo)) {
            vPackets++;
            vOctets += (uint32_t) (hlen + n);
            vSent++;
        }
    }

    // RTP + extensions (TWCC, CVO) + [prefix] + head + payload, sealed and sent.
    bool sealVideo(uint8_t pt, uint32_t ssrc_, uint16_t seq, const uint8_t* pre, size_t prelen,
                   const uint8_t* head, size_t hlen, const uint8_t* p, size_t n, bool marker,
                   uint32_t rtpTs, int cvo) {
        uint8_t body[VIDEO_MAX_PAYLOAD + 32];
        if (prelen + hlen + n + 16 > sizeof(body)) return false;
        size_t b = 0;
        uint16_t tw = twcc++;
        body[b++] = (uint8_t) (EXT_TWCC << 4 | 1);
        body[b++] = (uint8_t) (tw >> 8);
        body[b++] = (uint8_t) tw;
        body[b++] = (uint8_t) (EXT_CVO << 4 | 0);
        body[b++] = (uint8_t) cvo;
        while (b % 4) body[b++] = 0;
        size_t extWords = b / 4;
        if (prelen) { memcpy(body + b, pre, prelen); b += prelen; }
        if (hlen) { memcpy(body + b, head, hlen); b += hlen; }
        if (n) { memcpy(body + b, p, n); b += n; }
        uint8_t pkt[1400];
        pkt[0] = 0x90;                                        // V=2, X=1
        pkt[1] = (uint8_t) ((marker ? 0x80 : 0) | pt);
        put16(pkt + 2, seq);
        put32(pkt + 4, rtpTs);
        put32(pkt + 8, ssrc_);
        pkt[12] = 0xBE; pkt[13] = 0xDE;
        put16(pkt + 14, (uint16_t) extWords);
        return sealAndSend(pkt, sizeof(pkt), 16, body, b);
    }

    // A NACK for one of our packets: send it again on the RTX stream (RFC 4588).
    void resend(uint16_t seq) {
        if (!vrtx) return;
        SentPkt c;
        {
            std::lock_guard<std::mutex> g(histMu);
            SentPkt& h = history[seq % VHISTORY];
            if (!h.used || h.seq != seq) return;              // too old
            int64_t now = nowMs();
            if (h.resentAt && now - h.resentAt < 40) return;  // just did
            h.resentAt = now;
            c = h;
        }
        uint8_t osn[2] = {(uint8_t) (seq >> 8), (uint8_t) seq};
        uint16_t rs;
        { std::lock_guard<std::mutex> g(histMu); rs = rtxSeq++; }
        if (sealVideo(PT_RTX, vrtx, rs, osn, 2, nullptr, 0, c.payload.data(), c.payload.size(),
                      c.marker, c.ts, c.cvo)) rtxSent++;
    }

    // Generic NACK (RFC 4585) for the listed sequence numbers of `media`.
    void sendNack(uint32_t media, const std::vector<uint16_t>& lost) {
        size_t i = 0;
        while (i < lost.size()) {
            uint8_t pkt[1400], body[4 + 4 * 64];
            size_t b = 0;
            put32(body, media);
            b = 4;
            while (i < lost.size() && b < sizeof(body)) {
                uint16_t pid = lost[i++];
                uint16_t blp = 0;
                while (i < lost.size()) {
                    int d = (uint16_t) (lost[i] - pid);
                    if (d < 1 || d > 16) break;
                    blp |= (uint16_t) (1 << (d - 1));
                    i++;
                }
                put16(body + b, pid);
                put16(body + b + 2, blp);
                b += 4;
            }
            pkt[0] = 0x81; pkt[1] = 205; put16(pkt + 2, (uint16_t) (1 + b / 4)); put32(pkt + 4, ssrc);
            if (sealAndSend(pkt, sizeof(pkt), 8, body, b)) nacksSent++;
        }
    }

    // Ask for whatever is missing in [from, to) that we haven't just asked for. Called with mu held.
    void nackMissing(VSource* v, uint16_t from, uint16_t to) {
        int span = (uint16_t) (to - from);
        if (span <= 0 || span > 256) return;
        int64_t now = nowMs();
        std::vector<uint16_t> lost;
        for (uint16_t q = from; q != to; q++) {
            VPkt& p = v->ring[q % VRING];
            if (p.full && p.seq == q) continue;
            int i = q % VRING;
            if (v->nackSeq[i] != q || !v->nackAt[i]) { v->nackSeq[i] = q; v->nackTries[i] = 0; v->nackAt[i] = 0; }
            if (v->nackTries[i] >= NACK_TRIES || (v->nackAt[i] && now - v->nackAt[i] < NACK_RETRY_MS)) continue;
            v->nackAt[i] = now;
            v->nackTries[i]++;
            lost.push_back(q);
        }
        if (!lost.empty()) sendNack(v->ssrc, lost);
    }

    // A whole encoded frame (Annex B): DAVE-encrypt it, then packetize NAL by NAL.
    int sendVideo(const uint8_t* frame, size_t len, uint32_t rtpTs, int cvo) {
        if (fd < 0 || !aead || !vssrc) return -1;
        size_t cap = daveEncryptorGetMaxCiphertextByteSize(encryptor, DAVE_MEDIA_TYPE_VIDEO, len);
        if (vbuf.size() < cap) vbuf.resize(cap);
        size_t w = 0;
        int r = daveEncryptorEncrypt(encryptor, DAVE_MEDIA_TYPE_VIDEO, vssrc, frame, len, vbuf.data(), cap, &w);
        if (r != DAVE_ENCRYPTOR_RESULT_CODE_SUCCESS) { daveFails++; return -1; }
        const uint8_t* d = vbuf.data();
        // NAL boundaries, preferring 4-byte start codes (libdave writes those).
        std::vector<std::pair<size_t, size_t>> nals;
        size_t start = SIZE_MAX;
        for (size_t i = 0; i + 3 <= w;) {
            if (d[i] == 0 && d[i + 1] == 0 && d[i + 2] == 1) {
                size_t sc = (i > 0 && d[i - 1] == 0) ? i - 1 : i;
                if (start != SIZE_MAX && sc > start) nals.push_back({start, sc - start});
                start = i + 3;
                i += 3;
            } else {
                i++;
            }
        }
        if (start != SIZE_MAX && start < w) nals.push_back({start, w - start});
        int packets = 0;
        for (size_t k = 0; k < nals.size(); k++) {
            const uint8_t* nal = d + nals[k].first;
            size_t n = nals[k].second;
            bool lastNal = k + 1 == nals.size();
            if (n <= VIDEO_MAX_PAYLOAD) {
                sendVideoPacket(nullptr, 0, nal, n, lastNal, rtpTs, cvo);
                packets++;
                continue;
            }
            uint8_t head[2] = {(uint8_t) ((nal[0] & 0xE0) | 28), (uint8_t) (nal[0] & 0x1F)};
            size_t off = 1, chunk = VIDEO_MAX_PAYLOAD - 2;
            bool first = true;
            while (off < n) {
                size_t m = n - off < chunk ? n - off : chunk;
                bool end = off + m == n;
                head[1] = (uint8_t) ((nal[0] & 0x1F) | (first ? 0x80 : 0) | (end ? 0x40 : 0));
                sendVideoPacket(head, 2, nal + off, m, end && lastNal, rtpTs, cvo);
                packets++;
                off += m;
                first = false;
            }
        }
        int64_t now = nowMs();
        if (now - lastSr >= 5000) { lastSr = now; senderReport(rtpTs); }
        return packets;
    }

    // RTCP sender report for the video stream (receivers use it for timing and A/V sync).
    void senderReport(uint32_t rtpTs) {
        timespec rt;
        clock_gettime(CLOCK_REALTIME, &rt);
        uint32_t sec = (uint32_t) (rt.tv_sec + 2208988800u);
        uint32_t frac = (uint32_t) (((uint64_t) rt.tv_nsec << 32) / 1000000000u);
        uint8_t pkt[64], body[20];
        pkt[0] = 0x80; pkt[1] = 200; put16(pkt + 2, 6); put32(pkt + 4, vssrc);
        put32(body, sec); put32(body + 4, frac); put32(body + 8, rtpTs);
        put32(body + 12, vPackets); put32(body + 16, vOctets);
        sealAndSend(pkt, sizeof(pkt), 8, body, sizeof(body));
    }

    // RTCP PLI: ask whoever sends `media` for a keyframe.
    void sendPli(uint32_t media) {
        uint8_t pkt[48], body[4];
        pkt[0] = 0x81; pkt[1] = 206; put16(pkt + 2, 2); put32(pkt + 4, ssrc);
        put32(body, media);
        if (sealAndSend(pkt, sizeof(pkt), 8, body, sizeof(body))) plisSent++;
    }

    // ---- video in -----------------------------------------------------------------

    void onRtcp(const uint8_t* buf, size_t n) {
        uint8_t plain[1500];
        if (n < 8 + 4 + 16 || n - 8 - 4 > sizeof(plain)) return;
        uint8_t nn[24] = {0};
        memcpy(nn, buf + n - 4, 4);
        size_t plen = 0;
        if (!EVP_AEAD_CTX_open(&openCtx, plain, &plen, sizeof(plain), nn, nonceLen(),
                               buf + 8, n - 4 - 8, buf, 8)) return;
        // The first packet's header is clear (buf), its body and any compound packets follow in plain.
        uint8_t first[8];
        memcpy(first, buf, 8);
        const uint8_t* hdr = first;
        const uint8_t* body = plain;
        size_t bodyLen = 4 * (size_t) get16(first + 2) + 4 - 8;
        size_t at = 0;
        while (true) {
            if (bodyLen > plen - at) break;
            int fmt = hdr[0] & 0x1F, pt = hdr[1];
            uint32_t media = bodyLen >= 4 ? get32(body) : 0;
            if (pt == 206 && fmt == 1 && media == vssrc && vssrc) { keyWanted = true; keyRequestsIn++; }
            if (pt == 206 && fmt == 4 && bodyLen >= 8 && get32(body + 4) == vssrc && vssrc) { keyWanted = true; keyRequestsIn++; }
            if (pt == 205 && fmt == 1 && media == vssrc && vssrc) {
                for (size_t f = 4; f + 4 <= bodyLen; f += 4) {
                    uint16_t pid = get16(body + f), blp = get16(body + f + 2);
                    nacksIn++;
                    resend(pid);
                    for (int k = 0; k < 16; k++) if (blp & (1 << k)) resend((uint16_t) (pid + k + 1));
                }
            }
            at += bodyLen;
            if (plen - at < 8) break;
            hdr = plain + at;
            body = plain + at + 8;
            bodyLen = 4 * (size_t) get16(hdr + 2) + 4 - 8;
            at += 8;
        }
    }

    VSource* vsource(uint32_t id) {
        auto it = vsources.find(id);
        if (it != vsources.end()) return it->second;
        VSource* v = new VSource();
        v->ssrc = id;
        vsources[id] = v;
        return v;
    }

    void requestKey(VSource* v, bool force) {
        int64_t now = nowMs();
        v->needKey = true;
        if (!force && now - v->lastPli < 1000) return;
        v->lastPli = now;
        sendPli(v->ssrc);
    }

    // Called with mu held, after one more packet of this source landed in its ring.
    void assemble(VSource* v) {
        int64_t now = nowMs();
        for (int guard = 0; guard < 64; guard++) {
            if (!v->haveLast) {
                // Nothing handed on yet (or we lost track): start at the earliest keyframe start.
                bool found = false;
                uint16_t best = 0;
                for (auto& p : v->ring) {
                    if (!p.full || !isSpsStart(p.data)) continue;
                    if (!found || (int16_t) (p.seq - best) < 0) best = p.seq;
                    found = true;
                }
                if (!found) { requestKey(v, false); return; }
                v->haveLast = true;
                v->lastSeq = (uint16_t) (best - 1);
                v->needKey = true;
            }
            uint16_t s = (uint16_t) (v->lastSeq + 1);
            VPkt& head = v->ring[s % VRING];
            if (head.full && head.seq == s && head.pad) {      // padding between frames: step over it
                head.full = false;
                head.pad = false;
                v->lastSeq = s;
                continue;
            }
            if (!head.full || head.seq != s) {
                // A gap where the next frame should start. Ask for the missing packets again and
                // wait a little for them (or reordering); then resynchronise on a keyframe.
                bool later = v->haveMax && (int16_t) (v->maxSeq - s) > 0;
                if (!later) { v->gapSince = 0; return; }
                nackMissing(v, s, v->maxSeq);
                if (!v->gapSince) v->gapSince = now;
                if (now - v->gapSince < GAP_WAIT_MS) return;
                v->gapSince = 0;
                dropBefore(v, s, true);
                continue;
            }
            // Walk the frame: same timestamp, contiguous, ending at a marker.
            uint32_t fts = head.ts;
            uint16_t e = s;
            bool complete = false;
            for (int k = 0; k < VRING / 2; k++) {
                VPkt& p = v->ring[e % VRING];
                if (!p.full || p.seq != e) break;
                if (p.pad || p.ts != fts) { complete = true; e--; break; }   // next frame began without a marker
                if (p.marker) { complete = true; break; }
                e++;
            }
            if (!complete) {
                // Missing piece inside the frame: ask for it again and give it the same grace.
                bool later = v->haveMax && (int16_t) (v->maxSeq - e) > 0;
                if (!later) return;
                nackMissing(v, e, v->maxSeq);
                if (!v->gapSince) v->gapSince = now;
                if (now - v->gapSince < GAP_WAIT_MS) return;
                v->gapSince = 0;
                dropBefore(v, (uint16_t) (e + 1), true);
                continue;
            }
            v->gapSince = 0;
            deliver(v, s, e);
            v->lastSeq = e;
        }
    }

    // Lost packets: forget everything before `upTo` and resynchronise on a keyframe.
    void dropBefore(VSource* v, uint16_t upTo, bool lost) {
        for (uint16_t q = (uint16_t) (v->lastSeq + 1); q != upTo; q++) {
            VPkt& p = v->ring[q % VRING];
            if (p.full && p.seq == q) { p.full = false; p.pad = false; p.data.clear(); }
        }
        vFramesDropped++;
        v->haveLast = false;
        if (lost) requestKey(v, false);
    }

    void deliver(VSource* v, uint16_t a, uint16_t b) {
        std::vector<uint8_t> out;
        bool key = false, ok = true, inFu = false;
        static const uint8_t SC[4] = {0, 0, 0, 1};
        int cvo = -1;
        for (uint16_t q = a;; q++) {
            VPkt& p = v->ring[q % VRING];
            const uint8_t* d = p.data.data();
            size_t n = p.data.size();
            if (p.cvo >= 0) cvo = p.cvo;
            if (n >= 1) {
                int t = d[0] & 0x1F;
                if (t >= 1 && t <= 23) {
                    out.insert(out.end(), SC, SC + 4);
                    out.insert(out.end(), d, d + n);
                    if (t == 5) key = true;
                    inFu = false;
                } else if (t == 24) {
                    size_t off = 1;
                    while (off + 2 <= n) {
                        size_t sz = get16(d + off);
                        off += 2;
                        if (sz == 0 || off + sz > n) { ok = false; break; }
                        out.insert(out.end(), SC, SC + 4);
                        out.insert(out.end(), d + off, d + off + sz);
                        if ((d[off] & 0x1F) == 5) key = true;
                        off += sz;
                    }
                    inFu = false;
                } else if (t == 28 && n >= 2) {
                    uint8_t fu = d[1];
                    if (fu & 0x80) {
                        out.insert(out.end(), SC, SC + 4);
                        out.push_back((uint8_t) ((d[0] & 0xE0) | (fu & 0x1F)));
                        if ((fu & 0x1F) == 5) key = true;
                        inFu = true;
                    } else if (!inFu) {
                        ok = false;
                    }
                    out.insert(out.end(), d + 2, d + n);
                    if (fu & 0x40) inFu = false;
                } else {
                    ok = false;                                  // STAP-B, MTAP, FU-B: not used by WebRTC
                }
            }
            p.full = false;
            p.data.clear();
            if (q == b) break;
        }
        uint32_t fts = v->ring[b % VRING].ts;
        if (cvo >= 0) v->rotation = (cvo & 3) * 90;
        if (!ok || out.empty()) { vFramesDropped++; requestKey(v, false); return; }
        // DAVE: this user's decryptor (passthrough while the call isn't end-to-end encrypted).
        auto u = users.find(v->ssrc);
        std::vector<uint8_t> plainFrame;
        if (u == users.end()) {
            if (!passthrough) { vFramesDropped++; requestKey(v, false); return; }
            plainFrame.swap(out);
        } else {
            DAVEDecryptorHandle dec = decryptorFor(u->second);
            size_t cap = daveDecryptorGetMaxPlaintextByteSize(dec, DAVE_MEDIA_TYPE_VIDEO, out.size());
            plainFrame.resize(cap);
            size_t w = 0;
            if (daveDecryptorDecrypt(dec, DAVE_MEDIA_TYPE_VIDEO, out.data(), out.size(), plainFrame.data(),
                                     plainFrame.size(), &w) != DAVE_DECRYPTOR_RESULT_CODE_SUCCESS) {
                daveFails++;
                vDaveFails++;
                vFramesDropped++;
                requestKey(v, false);
                return;
            }
            plainFrame.resize(w);
        }
        if (v->needKey && !key) { vFramesDropped++; requestKey(v, false); return; }
        if (key) v->needKey = false;
        std::lock_guard<std::mutex> g(vqMu);
        if (vq.size() >= VQUEUE_MAX) {
            // The decoder fell behind: drop the backlog and restart this source from a keyframe.
            for (auto it = vq.begin(); it != vq.end();) {
                if (it->ssrc == v->ssrc) { it = vq.erase(it); vFramesDropped++; } else ++it;
            }
            if (!key) { requestKey(v, false); return; }
        }
        vq.push_back(VFrame{v->ssrc, fts, key, v->rotation, std::move(plainFrame)});
        vFramesIn++;
        vqCv.notify_one();
    }

    void onVideoPacket(const uint8_t* buf, size_t hdr, bool ext, const uint8_t* plain, size_t plen, size_t skip,
                       bool rtx) {
        uint16_t pseq = get16(buf + 2);
        uint32_t pts = get32(buf + 4);
        uint32_t pssrc = get32(buf + 8);
        bool marker = buf[1] & 0x80;
        size_t off = skip;
        if (rtx) {
            if (plen < skip + 2) return;                             // a padding-only probe
            pseq = get16(plain + skip);                              // the original sequence number
            off += 2;
        }
        int cvo = -1;
        if (ext && skip && get16(buf + hdr - 4) == 0xBEDE) {         // one-byte extensions
            for (size_t i = 0; i < skip;) {
                uint8_t b = plain[i];
                if (b == 0) { i++; continue; }
                int id = b >> 4, len = (b & 0x0F) + 1;
                if (id == 15) break;
                if (id == EXT_CVO && i + 1 < skip) cvo = plain[i + 1];
                i += 1 + len;
            }
        }
        std::lock_guard<std::mutex> g(mu);
        if (rtx) {
            auto r = rtxOf.find(pssrc);
            if (r != rtxOf.end()) pssrc = r->second;
            else if (vsources.count(pssrc - 1)) pssrc = pssrc - 1;  // Discord's default: rtx = ssrc + 1
            else return;
            rtxIn++;
        } else {
            vPacketsIn++;
        }
        VSource* v = vsource(pssrc);
        if (v->haveLast) {
            int16_t d = (int16_t) (pseq - v->lastSeq);
            if (d <= 0) return;                                      // late: that frame has gone
            if (d > VRING / 2) { dropBefore(v, pseq, true); v->haveMax = false; }   // far ahead: lost track
        }
        VPkt& p = v->ring[pseq % VRING];
        if (p.full && p.seq == pseq) return;                         // a copy we already have
        if (!v->haveMax || (int16_t) (pseq - v->maxSeq) > 0) {
            // Newest so far. Anything skipped over is probably lost: ask for it straight away.
            if (v->haveMax && (uint16_t) (pseq - v->maxSeq) > 1) nackMissing(v, (uint16_t) (v->maxSeq + 1), pseq);
            v->maxSeq = pseq;
            v->haveMax = true;
        }
        p.full = true;
        p.pad = plen == off;
        p.seq = pseq;
        p.ts = pts;
        p.marker = marker;
        p.cvo = cvo;
        p.at = nowMs();
        p.data.assign(plain + off, plain + plen);
        assemble(v);
    }

    void receiveLoop() {
        uint8_t buf[2048], plain[2048], frame[2048];
        while (running) {
            ssize_t n = recv(fd, buf, sizeof(buf), 0);
            if (n < 0) {
                if (errno == EAGAIN || errno == EWOULDBLOCK || errno == EINTR) continue;
                if (!running) break;
                LOGW("recv: %s", strerror(errno));
                usleep(20000);
                continue;
            }
            if (n < 12 + 4 + 16 || (buf[0] >> 6) != 2) continue;
            if (buf[1] >= 192 && buf[1] <= 223) { onRtcp(buf, (size_t) n); continue; }
            int pt = buf[1] & 0x7F;
            if (pt != PT_OPUS && pt != PT_H264 && pt != PT_RTX) continue;   // probes and anything else
            int cc = buf[0] & 0x0F;
            bool ext = buf[0] & 0x10;
            size_t hdr = 12 + 4 * cc + (ext ? 4 : 0);
            if ((size_t) n < hdr + 4 + 16) continue;
            uint16_t pseq = get16(buf + 2);
            uint32_t pssrc = get32(buf + 8);
            uint8_t nn[24] = {0};
            memcpy(nn, buf + n - 4, 4);
            size_t plen = 0;
            if (!EVP_AEAD_CTX_open(&openCtx, plain, &plen, sizeof(plain), nn, nonceLen(),
                                   buf + hdr, n - 4 - hdr, buf, hdr)) { dropped++; continue; }
            size_t skip = 0;
            if (ext) skip = 4 * (size_t) get16(buf + hdr - 2);   // extension body is encrypted
            if (buf[0] & 0x20) {                                  // RTP padding: count in the last byte
                size_t pad = plen ? plain[plen - 1] : 0;
                if (pad == 0 || pad > plen - skip) continue;
                plen -= pad;
            }
            if (pt == PT_H264 || pt == PT_RTX) { if (skip <= plen) onVideoPacket(buf, hdr, ext, plain, plen, skip, pt == PT_RTX); continue; }
            if (skip >= plen) continue;
            const uint8_t* opus = plain + skip;
            size_t olen = plen - skip;

            std::lock_guard<std::mutex> g(mu);
            auto u = users.find(pssrc);
            if (u == users.end()) {
                // No Speaking (op 5) for this ssrc yet; only plain frames are usable.
                if (!passthrough) { dropped++; continue; }
            } else {
                DAVEDecryptorHandle d = decryptorFor(u->second);
                size_t cap = daveDecryptorGetMaxPlaintextByteSize(d, DAVE_MEDIA_TYPE_AUDIO, olen);
                size_t w = 0;
                if (cap > sizeof(frame) ||
                    daveDecryptorDecrypt(d, DAVE_MEDIA_TYPE_AUDIO, opus, olen, frame,
                                         sizeof(frame), &w) != DAVE_DECRYPTOR_RESULT_CODE_SUCCESS) {
                    daveFails++;
                    continue;
                }
                opus = frame;
                olen = w;
            }
            Source* s = source(pssrc);
            if (!s) continue;
            Slot& slot = s->ring[pseq % RING];
            if (s->playing && (int16_t) (pseq - s->next) < 0) continue;  // too late
            slot.full = true;
            slot.seq = pseq;
            slot.data.assign(opus, opus + olen);
            recvd++;
        }
    }

    Source* source(uint32_t id) {
        auto it = sources.find(id);
        if (it != sources.end()) return it->second;
        int err = 0;
        OpusDecoder* d = opus_decoder_create(RATE, 2, &err);
        if (err != OPUS_OK) return nullptr;
        Source* s = new Source();
        s->ssrc = id;
        s->dec = d;
        sources[id] = s;
        return s;
    }

    int buffered(Source* s, uint16_t* lowest) {
        int count = 0;
        bool any = false;
        uint16_t lo = 0;
        for (auto& sl : s->ring) {
            if (!sl.full) continue;
            count++;
            if (!any || (int16_t) (sl.seq - lo) < 0) lo = sl.seq;
            any = true;
        }
        if (lowest) *lowest = lo;
        return count;
    }

    // One 20 ms stereo frame of everyone mixed together.
    void mix(int16_t* out) {
        static thread_local int32_t acc[FRAME * 2];
        static thread_local int16_t pcm[FRAME * 2];
        memset(acc, 0, sizeof(acc));
        std::lock_guard<std::mutex> g(mu);
        int64_t now = nowMs();
        for (auto& e : sources) {
            Source* s = e.second;
            uint16_t lo;
            int depth = buffered(s, &lo);
            if (!s->playing) {
                if (depth < START_DEPTH) continue;
                s->playing = true;
                s->next = lo;
                s->missing = 0;
            }
            while (depth > MAX_DEPTH) {                       // fell behind: skip ahead
                Slot& sl = s->ring[s->next % RING];
                if (sl.full && sl.seq == s->next) { sl.full = false; depth--; }
                s->next++;
            }
            Slot& sl = s->ring[s->next % RING];
            int got;
            if (sl.full && sl.seq == s->next) {
                got = opus_decode(s->dec, sl.data.data(), (opus_int32) sl.data.size(), pcm, FRAME, 0);
                sl.full = false;
                s->missing = 0;
            } else if (depth > 0 && s->missing < MAX_MISSING) {
                got = opus_decode(s->dec, nullptr, 0, pcm, FRAME, 0);   // conceal the gap
                s->missing++;
            } else {
                s->playing = false;                           // went quiet
                continue;
            }
            s->next++;
            if (got <= 0) continue;
            int64_t energy = 0;
            for (int i = 0; i < got * 2; i++) {
                acc[i] += pcm[i];
                energy += (int64_t) pcm[i] * pcm[i];
            }
            if (energy / (got * 2) > 250000) s->loudAt = now;      // ~ -36 dBFS
        }
        for (int i = 0; i < FRAME * 2; i++) {
            int32_t v = acc[i];
            out[i] = (int16_t) (v > 32767 ? 32767 : v < -32768 ? -32768 : v);
        }
    }
};

Engine* E(jlong h) { return reinterpret_cast<Engine*>(h); }
DAVESessionHandle S(jlong h) { return reinterpret_cast<DAVESessionHandle>(h); }

void onMlsFailure(const char* source, const char* reason, void*) {
    LOGW("MLS failure in %s: %s", source ? source : "?", reason ? reason : "?");
}

void onDaveLog(DAVELoggingSeverity sev, const char* file, int line, const char* msg) {
    if (sev >= DAVE_LOGGING_SEVERITY_WARNING)
        __android_log_print(ANDROID_LOG_WARN, "libdave", "%s:%d %s", file ? file : "", line, msg ? msg : "");
}

}  // namespace

#define JNI(ret, name) extern "C" JNIEXPORT ret JNICALL Java_com_fivecord_voice_VoiceNative_##name

// ---------------------------------------------------------------- DAVE session

JNI(jint, daveMaxVersion)(JNIEnv*, jclass) {
    return daveMaxSupportedProtocolVersion();
}

JNI(jlong, daveCreate)(JNIEnv*, jclass) {
    daveSetLogSinkCallback(onDaveLog);
    return reinterpret_cast<jlong>(daveSessionCreate(nullptr, "", onMlsFailure, nullptr));
}

JNI(void, daveDestroy)(JNIEnv*, jclass, jlong s) {
    if (s) daveSessionDestroy(S(s));
}

JNI(void, daveInit)(JNIEnv* env, jclass, jlong s, jint version, jlong groupId, jstring self) {
    daveSessionInit(S(s), (uint16_t) version, (uint64_t) groupId, str(env, self).c_str());
}

JNI(void, daveReset)(JNIEnv*, jclass, jlong s) {
    daveSessionReset(S(s));
}

JNI(jint, daveVersion)(JNIEnv*, jclass, jlong s) {
    return daveSessionGetProtocolVersion(S(s));
}

JNI(void, daveExternalSender)(JNIEnv* env, jclass, jlong s, jbyteArray pkg) {
    auto v = vec(env, pkg);
    daveSessionSetExternalSender(S(s), v.data(), v.size());
}

JNI(void, daveAddUser)(JNIEnv* env, jclass, jlong s, jstring user) {
    daveSessionAddRecognizedUser(S(s), str(env, user).c_str());
}

JNI(void, daveRemoveUser)(JNIEnv* env, jclass, jlong s, jstring user) {
    daveSessionRemoveRecognizedUser(S(s), str(env, user).c_str());
}

JNI(jbyteArray, daveKeyPackage)(JNIEnv* env, jclass, jlong s) {
    uint8_t* p = nullptr;
    size_t n = 0;
    daveSessionGetMarshalledKeyPackage(S(s), &p, &n);
    if (!p) return nullptr;
    jbyteArray r = bytes(env, p, n);
    daveFree(p);
    return r;
}

// Returns the commit + welcome to send back (op 28), or null.
JNI(jbyteArray, daveProposals)(JNIEnv* env, jclass, jlong s, jbyteArray proposals) {
    auto v = vec(env, proposals);
    uint8_t* p = nullptr;
    size_t n = 0;
    daveSessionProcessProposals(S(s), v.data(), v.size(), &p, &n);
    if (!p) return nullptr;
    jbyteArray r = n ? bytes(env, p, n) : nullptr;
    daveFree(p);
    return r;
}

// 0 joined / roster updated, 1 ignored, -1 failed.
JNI(jint, daveCommit)(JNIEnv* env, jclass, jlong s, jbyteArray commit) {
    auto v = vec(env, commit);
    DAVECommitResultHandle r = daveSessionProcessCommit(S(s), v.data(), v.size());
    if (!r) return -1;
    int out = daveCommitResultIsIgnored(r) ? 1 : daveCommitResultIsFailed(r) ? -1 : 0;
    daveCommitResultDestroy(r);
    return out;
}

// 0 joined, -1 failed.
JNI(jint, daveWelcome)(JNIEnv* env, jclass, jlong s, jbyteArray welcome) {
    auto v = vec(env, welcome);
    DAVEWelcomeResultHandle r = daveSessionProcessWelcome(S(s), v.data(), v.size());
    if (!r) return -1;
    daveWelcomeResultDestroy(r);
    return 0;
}

// ---------------------------------------------------------------- media engine

JNI(jlong, mediaCreate)(JNIEnv*, jclass, jint micRate) {
    Engine* e = new Engine();
    int err = 0;
    e->encRate = micRate;
    e->enc = opus_encoder_create(micRate, 2, OPUS_APPLICATION_VOIP, &err);
    if (err != OPUS_OK) { delete e; return 0; }
    opus_encoder_ctl(e->enc, OPUS_SET_BITRATE(64000));
    opus_encoder_ctl(e->enc, OPUS_SET_INBAND_FEC(1));
    opus_encoder_ctl(e->enc, OPUS_SET_PACKET_LOSS_PERC(5));
    opus_encoder_ctl(e->enc, OPUS_SET_COMPLEXITY(5));            // a Galaxy S4 core has plenty, but leave room
    e->stereo.resize(micRate / 50 * 2);
    e->encryptor = daveEncryptorCreate();
    daveEncryptorSetPassthroughMode(e->encryptor, true);
    return reinterpret_cast<jlong>(e);
}

JNI(void, mediaDestroy)(JNIEnv*, jclass, jlong m) {
    delete E(m);
}

// Wake anyone blocked in mediaVideoNext so their thread can finish before mediaDestroy.
JNI(void, mediaVideoClose)(JNIEnv*, jclass, jlong m) {
    E(m)->closeVideoQueue();
}

// IP discovery. Blocking (call off the main thread); returns "ip:port" or null.
JNI(jstring, mediaConnect)(JNIEnv* env, jclass, jlong m, jstring ip, jint port, jint ssrc) {
    Engine* e = E(m);
    std::string host = str(env, ip);
    e->ssrc = (uint32_t) ssrc;
    e->dst.sin_family = AF_INET;
    e->dst.sin_port = htons((uint16_t) port);
    if (inet_pton(AF_INET, host.c_str(), &e->dst.sin_addr) != 1) return nullptr;
    e->fd = socket(AF_INET, SOCK_DGRAM, 0);
    if (e->fd < 0) return nullptr;
    timeval tv{0, 300000};
    setsockopt(e->fd, SOL_SOCKET, SO_RCVTIMEO, &tv, sizeof(tv));
    // A screen share's keyframe arrives as a burst of a hundred-odd packets: give it room.
    int rcvbuf = 1 << 20;
    setsockopt(e->fd, SOL_SOCKET, SO_RCVBUF, &rcvbuf, sizeof(rcvbuf));
    if (connect(e->fd, (sockaddr*) &e->dst, sizeof(e->dst)) != 0) return nullptr;

    uint8_t req[74] = {0}, res[74];
    put16(req, 1);
    put16(req + 2, 70);
    put32(req + 4, e->ssrc);
    for (int attempt = 0; attempt < 6; attempt++) {
        send(e->fd, req, sizeof(req), 0);
        int64_t until = nowMs() + 1000;
        while (nowMs() < until) {
            ssize_t n = recv(e->fd, res, sizeof(res), 0);
            if (n == 74 && get16(res) == 2 && get32(res + 4) == e->ssrc) {
                char addr[65] = {0};
                memcpy(addr, res + 8, 64);
                char out[96];
                snprintf(out, sizeof(out), "%s:%u", addr, (unsigned) get16(res + 72));
                return env->NewStringUTF(out);
            }
        }
    }
    return nullptr;
}

// After Session Description (op 4): key the transport and start receiving.
JNI(jboolean, mediaStart)(JNIEnv* env, jclass, jlong m, jstring mode, jbyteArray key) {
    Engine* e = E(m);
    std::string md = str(env, mode);
    auto k = vec(env, key);
    const EVP_AEAD* a;
    if (md == "aead_aes256_gcm_rtpsize") { a = EVP_aead_aes_256_gcm(); e->mode = 0; }
    else if (md == "aead_xchacha20_poly1305_rtpsize") { a = EVP_aead_xchacha20_poly1305(); e->mode = 1; }
    else return JNI_FALSE;
    if (k.size() != EVP_AEAD_key_length(a)) return JNI_FALSE;
    if (e->aead) { EVP_AEAD_CTX_cleanup(&e->sealCtx); EVP_AEAD_CTX_cleanup(&e->openCtx); e->aead = false; }
    if (!EVP_AEAD_CTX_init(&e->sealCtx, a, k.data(), k.size(), EVP_AEAD_DEFAULT_TAG_LENGTH, nullptr))
        return JNI_FALSE;
    if (!EVP_AEAD_CTX_init(&e->openCtx, a, k.data(), k.size(), EVP_AEAD_DEFAULT_TAG_LENGTH, nullptr)) {
        EVP_AEAD_CTX_cleanup(&e->sealCtx);
        return JNI_FALSE;
    }
    e->aead = true;
    daveEncryptorAssignSsrcToCodec(e->encryptor, e->ssrc, DAVE_CODEC_OPUS);
    if (!e->running.exchange(true)) e->rx = std::thread([e] { e->receiveLoop(); });
    return JNI_TRUE;
}

// One mic frame (mono, micRate/50 samples). transmit=false only advances the
// RTP clock so the next burst carries the right timestamp.
JNI(jint, mediaSend)(JNIEnv* env, jclass, jlong m, jshortArray pcm, jboolean transmit) {
    Engine* e = E(m);
    std::lock_guard<std::mutex> g(e->sendMu);
    int n = e->encRate / 50;
    int sentNow = 0;
    if (transmit) {
        jshort* p = env->GetShortArrayElements(pcm, nullptr);
        for (int i = 0; i < n; i++) e->stereo[2 * i] = e->stereo[2 * i + 1] = p[i];
        env->ReleaseShortArrayElements(pcm, p, JNI_ABORT);
        uint8_t opus[1275];
        int len = opus_encode(e->enc, e->stereo.data(), n, opus, sizeof(opus));
        if (len > 0) { e->sendFrame(opus, (size_t) len); sentNow = len; }
    }
    e->ts += FRAME;
    return sentNow;
}

// Noise suppression (RNNoise) on one 20 ms mic frame, in place. RNNoise works on 10 ms at 48 kHz;
// a 16 kHz mic is stretched to 48 kHz and back. Returns the chance (0-100) that it's speech.
JNI(jint, mediaDenoise)(JNIEnv* env, jclass, jlong m, jshortArray pcm, jint rate) {
    Engine* e = E(m);
    if (rate != 48000 && rate != 16000) return -1;
    if (!e->denoiser) e->denoiser = rnnoise_create(nullptr);
    if (!e->denoiser) return -1;
    int n = rate / 50, up = 48000 / rate;
    jshort* p = env->GetShortArrayElements(pcm, nullptr);
    float buf[960], out[960];
    for (int i = 0; i < 960; i++) {
        if (up == 1) { buf[i] = p[i]; continue; }
        int k = i / up;                           // linear interpolation between mic samples
        float f = (float) (i % up) / up;
        float a = p[k], b = k + 1 < n ? p[k + 1] : p[k];
        buf[i] = a + (b - a) * f;
    }
    float vad = 0;
    for (int h = 0; h < 2; h++) vad = std::max(vad, rnnoise_process_frame(e->denoiser, out + 480 * h, buf + 480 * h));
    for (int i = 0; i < n; i++) {
        float v = 0;
        for (int j = 0; j < up; j++) v += out[i * up + j];
        v /= up;
        p[i] = (jshort) std::max(-32768.f, std::min(32767.f, v));
    }
    env->ReleaseShortArrayElements(pcm, p, 0);
    return (jint) (vad * 100);
}

// The five 0xF8FFFE frames Discord asks for at the end of a burst.
JNI(void, mediaSilence)(JNIEnv*, jclass, jlong m, jint count) {
    Engine* e = E(m);
    std::lock_guard<std::mutex> g(e->sendMu);
    for (int i = 0; i < count; i++) {
        e->sendFrame(SILENCE, sizeof(SILENCE));
        e->ts += FRAME;
    }
}

JNI(void, mediaMix)(JNIEnv* env, jclass, jlong m, jshortArray out) {
    static thread_local int16_t buf[FRAME * 2];
    E(m)->mix(buf);
    env->SetShortArrayRegion(out, 0, FRAME * 2, buf);
}

JNI(void, mediaSsrc)(JNIEnv* env, jclass, jlong m, jint ssrc, jstring user) {
    Engine* e = E(m);
    std::lock_guard<std::mutex> g(e->mu);
    std::string u = str(env, user);
    e->users[(uint32_t) ssrc] = u;
    e->decryptorFor(u);
}

JNI(void, mediaRemoveUser)(JNIEnv* env, jclass, jlong m, jstring user) {
    Engine* e = E(m);
    std::lock_guard<std::mutex> g(e->mu);
    std::string u = str(env, user);
    for (auto it = e->users.begin(); it != e->users.end();) {
        if (it->second == u) {
            auto s = e->sources.find(it->first);
            if (s != e->sources.end()) { delete s->second; e->sources.erase(s); }
            auto v = e->vsources.find(it->first);
            if (v != e->vsources.end()) { delete v->second; e->vsources.erase(v); }
            it = e->users.erase(it);
        } else {
            ++it;
        }
    }
    auto d = e->decryptors.find(u);
    if (d != e->decryptors.end()) { daveDecryptorDestroy(d->second); e->decryptors.erase(d); }
}

// Hand a user's key ratchet for the given DAVE version to the media path:
// self -> encryptor, anyone else -> their decryptor. Version 0 = passthrough.
JNI(void, mediaRatchet)(JNIEnv* env, jclass, jlong m, jlong s, jstring user, jboolean self, jint version) {
    Engine* e = E(m);
    std::string u = str(env, user);
    DAVEKeyRatchetHandle kr = version > 0 ? daveSessionGetKeyRatchet(S(s), u.c_str()) : nullptr;
    if (self) {
        std::lock_guard<std::mutex> g(e->sendMu);
        if (kr) daveEncryptorSetKeyRatchet(e->encryptor, kr);
        daveEncryptorSetPassthroughMode(e->encryptor, version == 0);
    } else {
        std::lock_guard<std::mutex> g(e->mu);
        e->passthrough = version == 0;
        DAVEDecryptorHandle d = e->decryptorFor(u);
        if (kr) daveDecryptorTransitionToKeyRatchet(d, kr);
        daveDecryptorTransitionToPassthroughMode(d, version == 0);
    }
    if (kr) daveKeyRatchetDestroy(kr);
}

// [received, sent, dropped, dave failures, ms since last send]
JNI(jintArray, mediaStats)(JNIEnv* env, jclass, jlong m) {
    Engine* e = E(m);
    int64_t last = e->lastSend.load();
    jint v[5] = {e->recvd.load(), e->sent.load(), e->dropped.load(), e->daveFails.load(),
                 (jint) (last ? nowMs() - last : -1)};
    jintArray a = env->NewIntArray(5);
    env->SetIntArrayRegion(a, 0, 5, v);
    return a;
}

// ssrcs that had audible audio in the last 400 ms (for speaking rings).
JNI(jintArray, mediaSpeaking)(JNIEnv* env, jclass, jlong m) {
    Engine* e = E(m);
    std::vector<jint> v;
    {
        std::lock_guard<std::mutex> g(e->mu);
        int64_t now = nowMs();
        for (auto& s : e->sources)
            if (s.second->loudAt && now - s.second->loudAt < 400) v.push_back((jint) s.first);
    }
    jintArray a = env->NewIntArray((jsize) v.size());
    if (!v.empty()) env->SetIntArrayRegion(a, 0, (jsize) v.size(), v.data());
    return a;
}

// ---------------------------------------------------------------- video

// Our video stream (from Ready): ssrc for packets, and DAVE frames as H.264.
// RTX streams: for our own video ssrc, the ssrc to answer NACKs on; for someone else's, where
// their retransmissions come from.
JNI(void, mediaVideoRtx)(JNIEnv*, jclass, jlong m, jint rtx, jint ssrc) {
    Engine* e = E(m);
    if (!rtx || !ssrc) return;
    {
        std::lock_guard<std::mutex> g(e->sendMu);
        if ((uint32_t) ssrc == e->vssrc) { e->vrtx = (uint32_t) rtx; return; }
    }
    std::lock_guard<std::mutex> g(e->mu);
    e->rtxOf[(uint32_t) rtx] = (uint32_t) ssrc;
}

JNI(void, mediaVideoSetup)(JNIEnv*, jclass, jlong m, jint vssrc) {
    Engine* e = E(m);
    std::lock_guard<std::mutex> g(e->sendMu);
    e->vssrc = (uint32_t) vssrc;
    if (vssrc) daveEncryptorAssignSsrcToCodec(e->encryptor, e->vssrc, DAVE_CODEC_H264);
}

// One encoded frame (Annex B, SPS/PPS in front of keyframes). rtpTs on the 90 kHz clock;
// cvo = the video-orientation byte (rotation / 90 in the low two bits). Returns packets sent.
JNI(jint, mediaVideoSend)(JNIEnv* env, jclass, jlong m, jbyteArray frame, jint len, jint rtpTs, jint cvo) {
    Engine* e = E(m);
    jbyte* p = env->GetByteArrayElements(frame, nullptr);
    int r;
    {
        std::lock_guard<std::mutex> g(e->sendMu);
        r = e->sendVideo((const uint8_t*) p, (size_t) len, (uint32_t) rtpTs, cvo);
    }
    env->ReleaseByteArrayElements(frame, p, JNI_ABORT);
    return r;
}

// Someone asked (RTCP PLI/FIR) for a keyframe of our video since the last call.
JNI(jboolean, mediaKeyframeWanted)(JNIEnv*, jclass, jlong m) {
    return E(m)->keyWanted.exchange(false) ? JNI_TRUE : JNI_FALSE;
}

// Our decoder needs a fresh keyframe from this sender (it just started, or it broke).
JNI(void, mediaRequestKeyframe)(JNIEnv*, jclass, jlong m, jint ssrc) {
    Engine* e = E(m);
    std::lock_guard<std::mutex> g(e->mu);
    e->requestKey(e->vsource((uint32_t) ssrc), true);
}

// Next assembled frame, or null after timeoutMs / once closed. Layout: ssrc u32, rtp ts u32,
// flags u8 (1 = keyframe), rotation/90 u8, 2 spare bytes, then the Annex B frame.
JNI(jbyteArray, mediaVideoNext)(JNIEnv* env, jclass, jlong m, jint timeoutMs) {
    Engine* e = E(m);
    VFrame f;
    {
        std::unique_lock<std::mutex> g(e->vqMu);
        if (e->vq.empty() && !e->vqClosed)
            e->vqCv.wait_for(g, std::chrono::milliseconds(timeoutMs));
        if (e->vq.empty() || e->vqClosed) return nullptr;
        f = std::move(e->vq.front());
        e->vq.pop_front();
    }
    jbyteArray a = env->NewByteArray((jsize) (12 + f.data.size()));
    if (!a) return nullptr;
    uint8_t h[12] = {0};
    put32(h, f.ssrc);
    put32(h + 4, f.ts);
    h[8] = f.key ? 1 : 0;
    h[9] = (uint8_t) (f.rotation / 90);
    env->SetByteArrayRegion(a, 0, 12, (const jbyte*) h);
    if (!f.data.empty()) env->SetByteArrayRegion(a, 12, (jsize) f.data.size(), (const jbyte*) f.data.data());
    return a;
}

// [frames in, frames dropped, PLIs sent, keyframe requests received, video packets sent]
JNI(jintArray, mediaVideoStats)(JNIEnv* env, jclass, jlong m) {
    Engine* e = E(m);
    jint v[11] = {e->vFramesIn.load(), e->vFramesDropped.load(), e->plisSent.load(),
                  e->keyRequestsIn.load(), e->vSent.load(), e->vPacketsIn.load(), e->vDaveFails.load(),
                  e->nacksSent.load(), e->rtxIn.load(), e->nacksIn.load(), e->rtxSent.load()};
    jintArray a = env->NewIntArray(11);
    env->SetIntArrayRegion(a, 0, 11, v);
    return a;
}

// Stop tracking a video stream (its sender turned the camera off).
JNI(void, mediaVideoForget)(JNIEnv*, jclass, jlong m, jint ssrc) {
    Engine* e = E(m);
    std::lock_guard<std::mutex> g(e->mu);
    auto it = e->vsources.find((uint32_t) ssrc);
    if (it != e->vsources.end()) { delete it->second; e->vsources.erase(it); }
}
