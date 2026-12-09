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
//
// Nothing here talks to Discord on its own: packets go out only when Java
// hands over a captured frame, so the send rate is the mic's 50 frames/s.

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
const uint8_t PT_OPUS = 0x78;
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

struct Engine {
    int fd = -1;
    sockaddr_in dst{};
    uint32_t ssrc = 0;
    uint16_t seq = 0;
    uint32_t ts = 0;
    uint32_t nonce = 0;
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

    ~Engine() {
        running = false;
        if (fd >= 0) shutdown(fd, SHUT_RDWR);
        if (rx.joinable()) rx.join();
        if (fd >= 0) close(fd);
        if (aead) { EVP_AEAD_CTX_cleanup(&sealCtx); EVP_AEAD_CTX_cleanup(&openCtx); }
        if (enc) opus_encoder_destroy(enc);
        if (encryptor) daveEncryptorDestroy(encryptor);
        for (auto& d : decryptors) daveDecryptorDestroy(d.second);
        for (auto& s : sources) delete s.second;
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
        uint8_t n[24] = {0};
        uint32_t nv = nonce++;
        put32(n, nv);
        size_t out = 0;
        size_t room = sizeof(pkt) - 12 - 4;
        if (!EVP_AEAD_CTX_seal(&sealCtx, pkt + 12, &out, room, n, nonceLen(),
                               payload, plen, pkt, 12)) return;
        memcpy(pkt + 12 + out, n, 4);
        size_t total = 12 + out + 4;
        if (sendto(fd, pkt, total, 0, (sockaddr*) &dst, sizeof(dst)) > 0) {
            sent++;
            lastSend = nowMs();
        }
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
            if ((buf[1] & 0x7F) != PT_OPUS) continue;            // RTCP and anything else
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
