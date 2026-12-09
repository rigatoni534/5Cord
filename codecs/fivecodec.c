/*
 * 5Cord codec pack: a small video/audio player on top of FFmpeg (LGPL) and dav1d (BSD), for
 * files Android 5 can't decode itself (HEVC/H.265 on phones without it, AV1, VP9 in MP4, AC-3,
 * E-AC-3, ALAC, Opus in MP4, ProRes, WMV and more).
 *
 *   demux thread  -> packet queues (video, audio)
 *   video thread  -> decode, drop late frames, scale to RGB565 -> frame ring
 *   render thread -> waits for the clock, draws into the Surface (rotating phone videos)
 *   audio         -> pulled by Java (AudioTrack) with nReadAudio; Java reports the playback head,
 *                    which is the clock video follows. Without sound a wall clock is used.
 *
 * JNI: com.fivecord.codec.NativePlayer. One player per handle.
 */
#include <jni.h>
#include <android/native_window_jni.h>
#include <android/bitmap.h>
#include <android/log.h>
#include <pthread.h>
#include <math.h>
#include <string.h>
#include <stdlib.h>
#include <time.h>
#include <unistd.h>
#include <errno.h>

#include <libavformat/avformat.h>
#include <libavcodec/avcodec.h>
#include <libswscale/swscale.h>
#include <libswresample/swresample.h>
#include <libavutil/display.h>
#include <libavutil/imgutils.h>
#include <libavutil/opt.h>
#include <libavutil/time.h>
#include <libavutil/channel_layout.h>

#define TAG "5Cord/codec"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

#define NFRAMES 3
#define PACK_VERSION "1"

/* ---- packet queue ----------------------------------------------------------------- */

typedef struct PktNode { AVPacket *pkt; int serial; struct PktNode *next; } PktNode;

typedef struct {
    PktNode *first, *last;
    int count;
    int64_t bytes;
    int serial;
    pthread_mutex_t mu;
    pthread_cond_t cond;
} PktQueue;

static void q_init(PktQueue *q) {
    memset(q, 0, sizeof(*q));
    pthread_mutex_init(&q->mu, NULL);
    pthread_cond_init(&q->cond, NULL);
}

/* takes ownership of pkt; NULL means "end of stream, drain the decoder" */
static void q_put(PktQueue *q, AVPacket *pkt) {
    PktNode *n = av_mallocz(sizeof(PktNode));
    if (!n) { av_packet_free(&pkt); return; }
    n->pkt = pkt;
    pthread_mutex_lock(&q->mu);
    n->serial = q->serial;
    if (q->last) q->last->next = n; else q->first = n;
    q->last = n;
    q->count++;
    if (pkt) q->bytes += pkt->size;
    pthread_cond_broadcast(&q->cond);
    pthread_mutex_unlock(&q->mu);
}

static void q_flush(PktQueue *q) {
    pthread_mutex_lock(&q->mu);
    PktNode *n = q->first;
    while (n) { PktNode *x = n->next; av_packet_free(&n->pkt); av_free(n); n = x; }
    q->first = q->last = NULL;
    q->count = 0;
    q->bytes = 0;
    q->serial++;
    pthread_cond_broadcast(&q->cond);
    pthread_mutex_unlock(&q->mu);
}

static void timed_wait(pthread_cond_t *c, pthread_mutex_t *m, int ms) {
    struct timespec ts;
    clock_gettime(CLOCK_REALTIME, &ts);
    ts.tv_nsec += (long) ms * 1000000L;
    ts.tv_sec += ts.tv_nsec / 1000000000L;
    ts.tv_nsec %= 1000000000L;
    pthread_cond_timedwait(c, m, &ts);
}

/* 1: got one (*out may be NULL = drain), 0: nothing yet */
static int q_get(PktQueue *q, AVPacket **out, int *serial, int wait_ms) {
    int got = 0;
    pthread_mutex_lock(&q->mu);
    if (!q->first && wait_ms > 0) timed_wait(&q->cond, &q->mu, wait_ms);
    PktNode *n = q->first;
    if (n) {
        q->first = n->next;
        if (!q->first) q->last = NULL;
        q->count--;
        if (n->pkt) q->bytes -= n->pkt->size;
        *out = n->pkt;
        *serial = n->serial;
        av_free(n);
        got = 1;
    }
    pthread_mutex_unlock(&q->mu);
    return got;
}

static int q_serial(PktQueue *q) {
    pthread_mutex_lock(&q->mu);
    int s = q->serial;
    pthread_mutex_unlock(&q->mu);
    return s;
}

/* ---- player ----------------------------------------------------------------------- */

typedef struct { uint8_t *data; int size; double pts; int serial; } VFrame;

typedef struct Player {
    AVFormatContext *fmt;
    int vidx, aidx;
    AVCodecContext *vdec, *adec;
    struct SwsContext *sws;
    SwrContext *swr;
    double start;          /* stream start time, seconds */
    int vw, vh, rotation;  /* coded size, clockwise rotation to show it upright */
    int ow, oh;            /* scaled size before rotation */
    int dw, dh;            /* displayed size */
    int out_rate, out_ch;
    int64_t duration_ms;
    char info[768];

    ANativeWindow *win;
    pthread_mutex_t winmu;

    PktQueue vq, aq;
    VFrame frames[NFRAMES];
    int rindex, windex, fcount;
    pthread_mutex_t fmu;
    pthread_cond_t fcond;

    pthread_t demux_t, video_t, render_t;
    int started;
    volatile int abort_req, paused, eof, video_done, audio_done, audio_enabled;

    pthread_mutex_t mu;    /* clocks and seeking */
    pthread_cond_t cond;
    int seek_req;
    int64_t seek_us;
    double seek_target;    /* frames before this are skipped after a seek */
    double audio_end_pts;  /* pts at the end of what Java has been given */
    int64_t audio_written; /* samples given to Java since the last discontinuity */
    double aclock, aclock_time;
    int aclock_valid;
    double wall_base, wall_start;
    double last_vpts;
    double first_wait;

    /* audio decoding state (only touched from the Java audio thread) */
    AVFrame *aframe;
    int a_serial;
    double a_frame_end;
    uint8_t *abuf;
    int abuf_size;

    uint8_t *last;         /* last shown picture, RGB565 dw x dh, for screenshots */
    pthread_mutex_t lastmu;
    int dropped, shown;
} Player;

static double now_s(void) { return av_gettime_relative() / 1e6; }

static double clock_locked(Player *p) {
    if (p->audio_enabled && p->aidx >= 0) {
        if (!p->aclock_valid) return NAN;
        double c = p->aclock;
        if (!p->paused) {
            double ex = now_s() - p->aclock_time;
            /* don't run far ahead if Java stalls; once the sound has ended (and played out),
               the picture carries on with a plain clock */
            if (ex > 0.25 && !p->audio_done) ex = 0.25;
            c += ex;
        }
        return c;
    }
    if (p->paused) return p->wall_base;
    return p->wall_base + (now_s() - p->wall_start);
}

static double master_clock(Player *p) {
    pthread_mutex_lock(&p->mu);
    double c = clock_locked(p);
    pthread_mutex_unlock(&p->mu);
    return c;
}

static double ts_of(Player *p, AVStream *st, int64_t ts) {
    if (ts == AV_NOPTS_VALUE) return NAN;
    return ts * av_q2d(st->time_base) - p->start;
}

/* ---- sizes ------------------------------------------------------------------------ */

static void compute_sizes(Player *p, int maxw, int maxh) {
    if (p->vidx < 0) return;
    AVRational sar = p->fmt->streams[p->vidx]->codecpar->sample_aspect_ratio;
    double w = p->vw, h = p->vh;
    if (sar.num > 0 && sar.den > 0) w = w * sar.num / sar.den;
    int rot = p->rotation == 90 || p->rotation == 270;
    double sw = rot ? h : w, sh = rot ? w : h; /* as shown */
    if (maxw <= 0) maxw = 1280;
    if (maxh <= 0) maxh = 1280;
    double s = fmin(1.0, fmin(maxw / sw, maxh / sh));
    int dw = ((int) (sw * s)) & ~1, dh = ((int) (sh * s)) & ~1;
    if (dw < 2) dw = 2;
    if (dh < 2) dh = 2;
    p->dw = dw;
    p->dh = dh;
    p->ow = rot ? dh : dw;
    p->oh = rot ? dw : dh;
}

/* ---- open ------------------------------------------------------------------------- */

static AVCodecContext *open_decoder(AVStream *st, int threads) {
    const AVCodec *codec = NULL;
    if (st->codecpar->codec_id == AV_CODEC_ID_AV1) codec = avcodec_find_decoder_by_name("libdav1d");
    if (!codec) codec = avcodec_find_decoder(st->codecpar->codec_id);
    if (!codec) return NULL;
    AVCodecContext *c = avcodec_alloc_context3(codec);
    if (!c) return NULL;
    if (avcodec_parameters_to_context(c, st->codecpar) < 0) { avcodec_free_context(&c); return NULL; }
    c->pkt_timebase = st->time_base;
    if (threads > 0) {
        c->thread_count = threads;
        c->thread_type = FF_THREAD_FRAME | FF_THREAD_SLICE;
    }
    if (avcodec_open2(c, codec, NULL) < 0) { avcodec_free_context(&c); return NULL; }
    return c;
}

static void describe(Player *p) {
    char v[256] = "video=none", a[256] = "audio=none";
    if (p->vidx >= 0) {
        AVCodecParameters *cp = p->fmt->streams[p->vidx]->codecpar;
        snprintf(v, sizeof v, "video=%s %dx%d%s%s", avcodec_get_name(cp->codec_id), cp->width, cp->height,
                 p->vdec ? "" : " (no decoder)", p->rotation ? " rotated" : "");
    }
    if (p->aidx >= 0) {
        AVCodecParameters *cp = p->fmt->streams[p->aidx]->codecpar;
        snprintf(a, sizeof a, "audio=%s %dHz %dch%s", avcodec_get_name(cp->codec_id), cp->sample_rate,
                 cp->ch_layout.nb_channels, p->adec ? "" : " (no decoder)");
    }
    snprintf(p->info, sizeof p->info, "%s; %s; container=%s", v, a, p->fmt->iformat ? p->fmt->iformat->name : "?");
}

static int cpu_count(void) {
    long n = sysconf(_SC_NPROCESSORS_CONF);
    return n < 1 ? 1 : n > 8 ? 8 : (int) n;
}

static Player *player_open(const char *path, char *err, int errlen) {
    Player *p = av_mallocz(sizeof(Player));
    if (!p) return NULL;
    p->vidx = p->aidx = -1;
    pthread_mutex_init(&p->winmu, NULL);
    pthread_mutex_init(&p->fmu, NULL);
    pthread_cond_init(&p->fcond, NULL);
    pthread_mutex_init(&p->mu, NULL);
    pthread_cond_init(&p->cond, NULL);
    pthread_mutex_init(&p->lastmu, NULL);
    q_init(&p->vq);
    q_init(&p->aq);
    p->last_vpts = 0;
    p->seek_target = -1e9;

    int r = avformat_open_input(&p->fmt, path, NULL, NULL);
    if (r < 0) { av_strerror(r, err, errlen); av_free(p); return NULL; }
    avformat_find_stream_info(p->fmt, NULL);
    p->start = p->fmt->start_time != AV_NOPTS_VALUE ? p->fmt->start_time / (double) AV_TIME_BASE : 0;
    p->duration_ms = p->fmt->duration != AV_NOPTS_VALUE ? p->fmt->duration / 1000 : 0;

    int v = av_find_best_stream(p->fmt, AVMEDIA_TYPE_VIDEO, -1, -1, NULL, 0);
    if (v >= 0 && !(p->fmt->streams[v]->disposition & AV_DISPOSITION_ATTACHED_PIC)) {
        AVStream *st = p->fmt->streams[v];
        p->vidx = v;
        p->vw = st->codecpar->width;
        p->vh = st->codecpar->height;
        const AVPacketSideData *sd = av_packet_side_data_get(st->codecpar->coded_side_data,
                st->codecpar->nb_coded_side_data, AV_PKT_DATA_DISPLAYMATRIX);
        if (sd && sd->size >= 9 * 4) {
            double rot = -av_display_rotation_get((const int32_t *) sd->data); /* clockwise */
            int ri = ((int) lround(rot / 90.0) * 90) % 360;
            if (ri < 0) ri += 360;
            p->rotation = ri;
        }
        p->vdec = open_decoder(st, cpu_count());
    }
    int a = av_find_best_stream(p->fmt, AVMEDIA_TYPE_AUDIO, -1, v, NULL, 0);
    if (a >= 0) {
        p->aidx = a;
        p->adec = open_decoder(p->fmt->streams[a], 1);
    }
    describe(p);
    if (p->vidx >= 0 && !p->vdec) p->vidx = -1;
    if (p->aidx >= 0 && !p->adec) p->aidx = -1;
    if (p->vidx < 0 && p->aidx < 0) {
        snprintf(err, errlen, "nothing playable (%s)", p->info);
        avformat_close_input(&p->fmt);
        av_free(p);
        return NULL;
    }
    if (p->aidx >= 0) {
        AVCodecParameters *cp = p->fmt->streams[p->aidx]->codecpar;
        int rate = cp->sample_rate;
        p->out_rate = rate >= 8000 && rate <= 48000 ? rate : 48000;
        p->out_ch = cp->ch_layout.nb_channels == 1 ? 1 : 2;
        AVChannelLayout out_layout;
        av_channel_layout_default(&out_layout, p->out_ch);
        AVChannelLayout in_layout;
        if (p->adec->ch_layout.nb_channels > 0) av_channel_layout_copy(&in_layout, &p->adec->ch_layout);
        else av_channel_layout_default(&in_layout, cp->ch_layout.nb_channels > 0 ? cp->ch_layout.nb_channels : 2);
        swr_alloc_set_opts2(&p->swr, &out_layout, AV_SAMPLE_FMT_S16, p->out_rate,
                            &in_layout, p->adec->sample_fmt, p->adec->sample_rate > 0 ? p->adec->sample_rate : rate, 0, NULL);
        av_channel_layout_uninit(&in_layout);
        if (!p->swr || swr_init(p->swr) < 0) {
            LOGE("swr_init failed; playing without sound");
            swr_free(&p->swr);
            avcodec_free_context(&p->adec);
            p->aidx = -1;
        }
        p->aframe = av_frame_alloc();
    }
    p->audio_enabled = p->aidx >= 0;
    compute_sizes(p, 1280, 1280);
    LOGI("open %s: %s", path, p->info);
    return p;
}

/* ---- demux ------------------------------------------------------------------------ */

static void clear_frames(Player *p) {
    pthread_mutex_lock(&p->fmu);
    p->fcount = 0;
    p->rindex = p->windex = 0;
    pthread_cond_broadcast(&p->fcond);
    pthread_mutex_unlock(&p->fmu);
}

static void *demux_main(void *arg) {
    Player *p = arg;
    AVPacket *pkt = av_packet_alloc();
    while (!p->abort_req) {
        pthread_mutex_lock(&p->mu);
        int seek = p->seek_req;
        int64_t target = p->seek_us;
        p->seek_req = 0;
        pthread_mutex_unlock(&p->mu);
        if (seek) {
            int64_t ts = target + (int64_t) (p->start * AV_TIME_BASE);
            int r = avformat_seek_file(p->fmt, -1, INT64_MIN, ts, ts, 0);
            if (r < 0) LOGE("seek failed: %d", r);
            q_flush(&p->vq);
            q_flush(&p->aq);
            clear_frames(p);
            pthread_mutex_lock(&p->mu);
            p->seek_target = target / 1e6;
            p->eof = 0;
            p->video_done = 0;
            p->audio_done = 0;
            p->aclock_valid = 0;
            p->wall_base = target / 1e6;
            p->wall_start = now_s();
            p->last_vpts = target / 1e6;
            pthread_cond_broadcast(&p->cond);
            pthread_mutex_unlock(&p->mu);
        }
        int need_audio = p->aidx >= 0 && p->audio_enabled;
        int vfull = p->vidx < 0 || p->vq.count > 90 || p->vq.bytes > 12 * 1024 * 1024;
        int afull = !need_audio || p->aq.count > 200;
        if ((vfull && afull) || p->vq.bytes > 40 * 1024 * 1024 || p->eof) {
            usleep(10000);
            continue;
        }
        int r = av_read_frame(p->fmt, pkt);
        if (r < 0) {
            if (r == AVERROR(EAGAIN)) { usleep(5000); continue; }
            p->eof = 1;
            if (p->vidx >= 0) q_put(&p->vq, NULL);
            if (need_audio) q_put(&p->aq, NULL);
            continue;
        }
        if (pkt->stream_index == p->vidx || (pkt->stream_index == p->aidx && need_audio)) {
            PktQueue *q = pkt->stream_index == p->vidx ? &p->vq : &p->aq; /* before the move resets pkt */
            AVPacket *c = av_packet_alloc();
            if (!c) { av_packet_unref(pkt); continue; }
            av_packet_move_ref(c, pkt);
            q_put(q, c);
        } else {
            av_packet_unref(pkt);
        }
    }
    av_packet_free(&pkt);
    return NULL;
}

/* ---- video decode ----------------------------------------------------------------- */

static void *video_main(void *arg) {
    Player *p = arg;
    AVStream *st = p->fmt->streams[p->vidx];
    AVFrame *f = av_frame_alloc();
    int serial = q_serial(&p->vq);
    int late_run = 0;
    while (!p->abort_req) {
        int r = avcodec_receive_frame(p->vdec, f);
        if (r == 0) {
            double pts = ts_of(p, st, f->best_effort_timestamp);
            if (isnan(pts)) pts = p->last_vpts + 1.0 / 30;
            pthread_mutex_lock(&p->mu);
            double target = p->seek_target;
            double clk = clock_locked(p);
            pthread_mutex_unlock(&p->mu);
            if (pts < target - 0.001) { av_frame_unref(f); continue; }
            /* too late to show: skip the scaling, and let the decoder skip non-reference frames */
            if (!isnan(clk) && pts < clk - 0.12) {
                p->dropped++;
                if (++late_run > 4) p->vdec->skip_frame = AVDISCARD_NONREF;
                av_frame_unref(f);
                continue;
            }
            late_run = 0;
            p->vdec->skip_frame = AVDISCARD_DEFAULT;
            /* a free slot */
            pthread_mutex_lock(&p->fmu);
            while (p->fcount >= NFRAMES && !p->abort_req && serial == q_serial(&p->vq)) timed_wait(&p->fcond, &p->fmu, 50);
            pthread_mutex_unlock(&p->fmu);
            if (p->abort_req) break;
            if (serial != q_serial(&p->vq)) { av_frame_unref(f); continue; }
            int ow = p->ow, oh = p->oh;
            p->sws = sws_getCachedContext(p->sws, f->width, f->height, f->format, ow, oh,
                                          AV_PIX_FMT_RGB565LE, SWS_FAST_BILINEAR, NULL, NULL, NULL);
            VFrame *vf = &p->frames[p->windex];
            int need = ow * oh * 2;
            if (vf->size < need) { av_free(vf->data); vf->data = av_malloc(need); vf->size = vf->data ? need : 0; }
            if (p->sws && vf->data) {
                uint8_t *dst[4] = { vf->data, NULL, NULL, NULL };
                int dstride[4] = { ow * 2, 0, 0, 0 };
                sws_scale(p->sws, (const uint8_t *const *) f->data, f->linesize, 0, f->height, dst, dstride);
                vf->pts = pts;
                vf->serial = serial;
                pthread_mutex_lock(&p->fmu);
                p->windex = (p->windex + 1) % NFRAMES;
                p->fcount++;
                pthread_cond_broadcast(&p->fcond);
                pthread_mutex_unlock(&p->fmu);
            }
            av_frame_unref(f);
            continue;
        }
        if (r == AVERROR_EOF) p->video_done = 1;
        else if (r != AVERROR(EAGAIN)) { LOGE("video decode error %d", r); }
        AVPacket *pkt = NULL;
        int ps;
        if (!q_get(&p->vq, &pkt, &ps, 100)) continue;
        if (ps != serial) {
            avcodec_flush_buffers(p->vdec);
            serial = ps;
            p->video_done = 0;
        }
        if (ps != q_serial(&p->vq)) { av_packet_free(&pkt); continue; }
        if (p->video_done && pkt) { av_packet_free(&pkt); continue; }
        r = avcodec_send_packet(p->vdec, pkt);
        if (r < 0 && r != AVERROR(EAGAIN) && r != AVERROR_EOF) LOGE("send_packet %d", r);
        av_packet_free(&pkt);
    }
    av_frame_free(&f);
    return NULL;
}

/* ---- render ----------------------------------------------------------------------- */

static void blit(Player *p, const uint8_t *src, ANativeWindow_Buffer *b) {
    int ow = p->ow, oh = p->oh, dw = p->dw, dh = p->dh;
    uint16_t *dst = b->bits;
    const uint16_t *s = (const uint16_t *) src;
    int stride = b->stride;
    if (b->width < dw || b->height < dh) return;
    switch (p->rotation) {
        case 90:   /* dst(x, y) = src(y, oh-1-x) */
            for (int by = 0; by < dh; by += 16)
                for (int bx = 0; bx < dw; bx += 16)
                    for (int y = by; y < by + 16 && y < dh; y++)
                        for (int x = bx; x < bx + 16 && x < dw; x++)
                            dst[y * stride + x] = s[(oh - 1 - x) * ow + y];
            break;
        case 270:  /* dst(x, y) = src(ow-1-y, x) */
            for (int by = 0; by < dh; by += 16)
                for (int bx = 0; bx < dw; bx += 16)
                    for (int y = by; y < by + 16 && y < dh; y++)
                        for (int x = bx; x < bx + 16 && x < dw; x++)
                            dst[y * stride + x] = s[x * ow + (ow - 1 - y)];
            break;
        case 180:
            for (int y = 0; y < dh; y++)
                for (int x = 0; x < dw; x++)
                    dst[y * stride + x] = s[(oh - 1 - y) * ow + (ow - 1 - x)];
            break;
        default:
            for (int y = 0; y < dh; y++) memcpy(dst + y * stride, s + y * ow, dw * 2);
    }
}

static void show(Player *p, VFrame *vf) {
    pthread_mutex_lock(&p->winmu);
    if (p->win) {
        ANativeWindow_Buffer b;
        if (ANativeWindow_lock(p->win, &b, NULL) == 0) {
            blit(p, vf->data, &b);
            pthread_mutex_lock(&p->lastmu);
            int need = p->dw * p->dh * 2;
            if (!p->last) p->last = av_malloc(need);
            if (p->last && b.width >= p->dw)
                for (int y = 0; y < p->dh; y++)
                    memcpy(p->last + y * p->dw * 2, (uint16_t *) b.bits + y * b.stride, p->dw * 2);
            pthread_mutex_unlock(&p->lastmu);
            ANativeWindow_unlockAndPost(p->win);
        }
    }
    pthread_mutex_unlock(&p->winmu);
    p->shown++;
}

static void *render_main(void *arg) {
    Player *p = arg;
    p->first_wait = now_s();
    while (!p->abort_req) {
        pthread_mutex_lock(&p->fmu);
        if (p->fcount == 0 || p->paused) timed_wait(&p->fcond, &p->fmu, 30);
        if (p->fcount == 0 || p->paused) { pthread_mutex_unlock(&p->fmu); continue; }
        VFrame *vf = &p->frames[p->rindex];
        int more = p->fcount > 1;
        pthread_mutex_unlock(&p->fmu);
        int drop = vf->serial != q_serial(&p->vq);
        if (!drop) {
            double clk = master_clock(p);
            if (isnan(clk)) {
                /* sound hasn't started yet: show the first picture, then wait (not forever) */
                if (p->shown > 0 && now_s() - p->first_wait < 2.0) { usleep(10000); continue; }
                if (p->shown > 0) {
                    pthread_mutex_lock(&p->mu);
                    if (!p->aclock_valid) { p->aclock = vf->pts; p->aclock_time = now_s(); p->aclock_valid = 1; }
                    pthread_mutex_unlock(&p->mu);
                    continue;
                }
                clk = vf->pts;
            }
            double diff = vf->pts - clk;
            if (diff > 0.010) { usleep((useconds_t) (fmin(diff, 0.04) * 1e6)); continue; }
            if (diff < -0.15 && more) { drop = 1; p->dropped++; }
            else {
                show(p, vf);
                pthread_mutex_lock(&p->mu);
                p->last_vpts = vf->pts;
                pthread_mutex_unlock(&p->mu);
                p->first_wait = now_s();
            }
        }
        pthread_mutex_lock(&p->fmu);
        if (p->fcount > 0) {
            p->rindex = (p->rindex + 1) % NFRAMES;
            p->fcount--;
        }
        pthread_cond_broadcast(&p->fcond);
        pthread_mutex_unlock(&p->fmu);
    }
    return NULL;
}

/* ---- audio (pulled by Java) ------------------------------------------------------- */

/* >0 bytes written, 0 nothing yet, -1 finished, -2 discontinuity (seek: start a fresh AudioTrack) */
static int read_audio(Player *p, uint8_t *out, int cap) {
    if (p->aidx < 0 || !p->audio_enabled) return -1;
    AVStream *st = p->fmt->streams[p->aidx];
    int bps = 2 * p->out_ch;
    int cap_samples = cap / bps;
    for (int guard = 0; guard < 64 && !p->abort_req; guard++) {
        int qs = q_serial(&p->aq);
        if (qs != p->a_serial) {
            avcodec_flush_buffers(p->adec);
            swr_init(p->swr);
            p->a_serial = qs;
            pthread_mutex_lock(&p->mu);
            p->audio_written = 0;
            p->aclock_valid = 0;
            p->audio_done = 0;
            pthread_mutex_unlock(&p->mu);
            return -2;
        }
        /* leftovers in the resampler first */
        int n = swr_convert(p->swr, &out, cap_samples, NULL, 0);
        if (n > 0) {
            double rem = swr_get_delay(p->swr, p->out_rate) / (double) p->out_rate;
            pthread_mutex_lock(&p->mu);
            p->audio_written += n;
            p->audio_end_pts = p->a_frame_end - rem;
            pthread_mutex_unlock(&p->mu);
            return n * bps;
        }
        int r = avcodec_receive_frame(p->adec, p->aframe);
        if (r == 0) {
            AVFrame *f = p->aframe;
            double pts = ts_of(p, st, f->best_effort_timestamp);
            double dur = f->sample_rate > 0 ? f->nb_samples / (double) f->sample_rate : 0;
            if (isnan(pts)) pts = p->a_frame_end;
            if (pts + dur < p->seek_target) { av_frame_unref(f); continue; }
            p->a_frame_end = pts + dur;
            n = swr_convert(p->swr, &out, cap_samples, (const uint8_t **) f->extended_data, f->nb_samples);
            av_frame_unref(f);
            if (n <= 0) continue;
            double rem = swr_get_delay(p->swr, p->out_rate) / (double) p->out_rate;
            pthread_mutex_lock(&p->mu);
            p->audio_written += n;
            p->audio_end_pts = p->a_frame_end - rem;
            pthread_mutex_unlock(&p->mu);
            return n * bps;
        }
        if (r == AVERROR_EOF) { p->audio_done = 1; return -1; }
        AVPacket *pkt = NULL;
        int ps;
        if (!q_get(&p->aq, &pkt, &ps, 60)) return 0;
        if (ps != p->a_serial) { av_packet_free(&pkt); continue; }
        r = avcodec_send_packet(p->adec, pkt);
        if (r < 0 && r != AVERROR(EAGAIN) && r != AVERROR_EOF) LOGE("audio send_packet %d", r);
        av_packet_free(&pkt);
    }
    return 0;
}

/* ---- JNI -------------------------------------------------------------------------- */

#define JFN(name) Java_com_fivecord_codec_NativePlayer_##name
#define P ((Player *) (intptr_t) h)

JNIEXPORT jstring JNICALL JFN(nVersion)(JNIEnv *env, jclass cls) {
    char v[160];
    snprintf(v, sizeof v, "pack " PACK_VERSION "; FFmpeg %s; dav1d", av_version_info());
    return (*env)->NewStringUTF(env, v);
}

JNIEXPORT jlong JNICALL JFN(nOpen)(JNIEnv *env, jclass cls, jstring jpath, jobjectArray err) {
    const char *path = (*env)->GetStringUTFChars(env, jpath, NULL);
    char e[256] = "";
    Player *p = player_open(path, e, sizeof e);
    (*env)->ReleaseStringUTFChars(env, jpath, path);
    if (!p && err && (*env)->GetArrayLength(env, err) > 0)
        (*env)->SetObjectArrayElement(env, err, 0, (*env)->NewStringUTF(env, e));
    return (jlong) (intptr_t) p;
}

JNIEXPORT jstring JNICALL JFN(nInfo)(JNIEnv *env, jclass cls, jlong h) { return (*env)->NewStringUTF(env, P->info); }
JNIEXPORT jlong JNICALL JFN(nDuration)(JNIEnv *env, jclass cls, jlong h) { return P->duration_ms; }
JNIEXPORT jboolean JNICALL JFN(nHasVideo)(JNIEnv *env, jclass cls, jlong h) { return P->vidx >= 0; }
JNIEXPORT jboolean JNICALL JFN(nHasAudio)(JNIEnv *env, jclass cls, jlong h) { return P->aidx >= 0 && P->audio_enabled; }
JNIEXPORT jint JNICALL JFN(nAudioRate)(JNIEnv *env, jclass cls, jlong h) { return P->out_rate; }
JNIEXPORT jint JNICALL JFN(nAudioChannels)(JNIEnv *env, jclass cls, jlong h) { return P->out_ch; }
JNIEXPORT jint JNICALL JFN(nWidth)(JNIEnv *env, jclass cls, jlong h) { return P->dw; }
JNIEXPORT jint JNICALL JFN(nHeight)(JNIEnv *env, jclass cls, jlong h) { return P->dh; }
JNIEXPORT jint JNICALL JFN(nDropped)(JNIEnv *env, jclass cls, jlong h) { return P->dropped; }
JNIEXPORT jint JNICALL JFN(nShown)(JNIEnv *env, jclass cls, jlong h) { return P->shown; }

/** Shown size of a video that fits maxW x maxH (rotation applied). */
JNIEXPORT void JNICALL JFN(nSetSurface)(JNIEnv *env, jclass cls, jlong h, jobject surface, jint maxw, jint maxh) {
    Player *p = P;
    pthread_mutex_lock(&p->winmu);
    if (p->win) { ANativeWindow_release(p->win); p->win = NULL; }
    if (surface) {
        p->win = ANativeWindow_fromSurface(env, surface);
        if (p->win && p->vidx >= 0) {
            if (!p->started) {
                compute_sizes(p, maxw, maxh);
                pthread_mutex_lock(&p->lastmu);
                av_freep(&p->last);
                pthread_mutex_unlock(&p->lastmu);
            }
            ANativeWindow_setBuffersGeometry(p->win, p->dw, p->dh, WINDOW_FORMAT_RGB_565);
        }
    }
    pthread_mutex_unlock(&p->winmu);
}

JNIEXPORT void JNICALL JFN(nStart)(JNIEnv *env, jclass cls, jlong h) {
    Player *p = P;
    if (p->started) return;
    p->started = 1;
    p->wall_base = 0;
    p->wall_start = now_s();
    pthread_create(&p->demux_t, NULL, demux_main, p);
    if (p->vidx >= 0) {
        pthread_create(&p->video_t, NULL, video_main, p);
        pthread_create(&p->render_t, NULL, render_main, p);
    }
}

JNIEXPORT void JNICALL JFN(nPause)(JNIEnv *env, jclass cls, jlong h, jboolean pause) {
    Player *p = P;
    pthread_mutex_lock(&p->mu);
    if (pause && !p->paused) {
        p->wall_base = clock_locked(p);
        if (isnan(p->wall_base)) p->wall_base = p->last_vpts;
        if (p->aclock_valid) { p->aclock = clock_locked(p); p->aclock_time = now_s(); }
        p->paused = 1;
    } else if (!pause && p->paused) {
        p->wall_start = now_s();
        p->aclock_time = now_s();
        p->paused = 0;
    }
    pthread_cond_broadcast(&p->cond);
    pthread_mutex_unlock(&p->mu);
    pthread_mutex_lock(&p->fmu);
    pthread_cond_broadcast(&p->fcond);
    pthread_mutex_unlock(&p->fmu);
}

JNIEXPORT void JNICALL JFN(nSeek)(JNIEnv *env, jclass cls, jlong h, jlong ms) {
    Player *p = P;
    pthread_mutex_lock(&p->mu);
    p->seek_req = 1;
    p->seek_us = ms < 0 ? 0 : ms * 1000;
    pthread_mutex_unlock(&p->mu);
}

JNIEXPORT jlong JNICALL JFN(nPosition)(JNIEnv *env, jclass cls, jlong h) {
    Player *p = P;
    pthread_mutex_lock(&p->mu);
    double c = clock_locked(p);
    if (isnan(c)) c = p->last_vpts;
    if (p->seek_req) c = p->seek_us / 1e6;
    pthread_mutex_unlock(&p->mu);
    return c < 0 ? 0 : (jlong) (c * 1000);
}

JNIEXPORT jboolean JNICALL JFN(nEnded)(JNIEnv *env, jclass cls, jlong h) {
    Player *p = P;
    if (!p->eof) return JNI_FALSE;
    int v = p->vidx < 0 || (p->video_done && p->fcount == 0 && p->vq.count == 0);
    int a = p->aidx < 0 || !p->audio_enabled || p->audio_done;
    return v && a;
}

JNIEXPORT jint JNICALL JFN(nReadAudio)(JNIEnv *env, jclass cls, jlong h, jbyteArray buf) {
    Player *p = P;
    int cap = (*env)->GetArrayLength(env, buf);
    if (p->abuf_size < cap) { av_free(p->abuf); p->abuf = av_malloc(cap); p->abuf_size = p->abuf ? cap : 0; }
    if (!p->abuf) return -1;
    int n = read_audio(p, p->abuf, cap);
    if (n > 0) (*env)->SetByteArrayRegion(env, buf, 0, n, (jbyte *) p->abuf);
    return n;
}

/** Java's AudioTrack has played {@code head} samples since the last discontinuity. */
JNIEXPORT void JNICALL JFN(nAudioHead)(JNIEnv *env, jclass cls, jlong h, jlong head) {
    Player *p = P;
    pthread_mutex_lock(&p->mu);
    if (p->audio_written > 0 && p->out_rate > 0) {
        p->aclock = p->audio_end_pts - (double) (p->audio_written - head) / p->out_rate;
        p->aclock_time = now_s();
        p->aclock_valid = 1;
    }
    pthread_mutex_unlock(&p->mu);
}

/** No sound (the AudioTrack couldn't open, or the sound ended first): follow a wall clock. */
JNIEXPORT void JNICALL JFN(nDisableAudio)(JNIEnv *env, jclass cls, jlong h) {
    Player *p = P;
    pthread_mutex_lock(&p->mu);
    double c = clock_locked(p);
    p->wall_base = isnan(c) ? p->last_vpts : c;
    p->wall_start = now_s();
    p->audio_enabled = 0;
    pthread_mutex_unlock(&p->mu);
    q_flush(&p->aq);
}

/** Copies the last shown picture into an RGB_565 bitmap of nWidth x nHeight. */
JNIEXPORT jboolean JNICALL JFN(nGrab)(JNIEnv *env, jclass cls, jlong h, jobject bmp) {
    Player *p = P;
    AndroidBitmapInfo info;
    void *px;
    if (AndroidBitmap_getInfo(env, bmp, &info) < 0 || info.format != ANDROID_BITMAP_FORMAT_RGB_565) return JNI_FALSE;
    if ((int) info.width != p->dw || (int) info.height != p->dh) return JNI_FALSE;
    jboolean ok = JNI_FALSE;
    pthread_mutex_lock(&p->lastmu);
    if (p->last && AndroidBitmap_lockPixels(env, bmp, &px) == 0) {
        for (int y = 0; y < p->dh; y++) memcpy((uint8_t *) px + y * info.stride, p->last + y * p->dw * 2, p->dw * 2);
        AndroidBitmap_unlockPixels(env, bmp);
        ok = JNI_TRUE;
    }
    pthread_mutex_unlock(&p->lastmu);
    return ok;
}

JNIEXPORT void JNICALL JFN(nClose)(JNIEnv *env, jclass cls, jlong h) {
    Player *p = P;
    if (!p) return;
    p->abort_req = 1;
    pthread_mutex_lock(&p->fmu);
    pthread_cond_broadcast(&p->fcond);
    pthread_mutex_unlock(&p->fmu);
    q_flush(&p->vq);
    q_flush(&p->aq);
    if (p->started) {
        pthread_join(p->demux_t, NULL);
        if (p->vidx >= 0) { pthread_join(p->video_t, NULL); pthread_join(p->render_t, NULL); }
    }
    q_flush(&p->vq);
    q_flush(&p->aq);
    pthread_mutex_lock(&p->winmu);
    if (p->win) ANativeWindow_release(p->win);
    p->win = NULL;
    pthread_mutex_unlock(&p->winmu);
    for (int i = 0; i < NFRAMES; i++) av_free(p->frames[i].data);
    av_free(p->last);
    av_free(p->abuf);
    sws_freeContext(p->sws);
    swr_free(&p->swr);
    av_frame_free(&p->aframe);
    avcodec_free_context(&p->vdec);
    avcodec_free_context(&p->adec);
    avformat_close_input(&p->fmt);
    av_free(p);
}
