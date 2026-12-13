#include <jni.h>

#include <android/native_window.h>
#include <android/native_window_jni.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cmath>
#include <condition_variable>
#include <cstring>
#include <mutex>
#include <thread>
#include <vector>

#include "audio_capture.h"
#include "dng_writer.h"
#include "encoder.h"
#include "gl_debayer.h"
#include "log_util.h"
#include "ring_buffer.h"

namespace {

constexpr int WF_COLS = 240;
constexpr int WF_ROWS = 128;

RingBuffer g_ring;
VideoEncoder g_encoder;
AudioCapture g_audio;
GlDebayer g_gl;
DngWriter g_dng;
std::thread g_renderThread;
std::atomic<bool> g_running{false};
std::atomic<bool> g_encoding{false};
std::atomic<bool> g_dngActive{false};
std::atomic<bool> g_audioEnabled{false};
std::atomic<int64_t> g_framesEncoded{0};
// Sensor timestamp (CLOCK_BOOTTIME ns) of the first encoded video frame, or
// -1 if encoding hasn't produced one yet. Written only by the render thread;
// read by the render thread (audio rebasing) and by stopEncoder()'s final
// audio flush, which runs on the JNI caller's thread after the render thread
// has already detached the encoder window (no concurrent writers by then).
std::atomic<int64_t> g_firstPts{-1};

// Commands handed to the render thread (EGL/GL state is thread-bound, so all
// surface + texture changes execute there, between frames).
std::mutex g_cmdM;
std::condition_variable g_ackCv;
ANativeWindow* g_pendingPreview = nullptr;
bool g_previewChange = false;
bool g_previewDetached = true;
struct SrcCfg {
    int w = 0, h = 0, slots = 0;
    float black = 64, white = 1023;
    int cfa = 0;
    int format = RingBuffer::FORMAT_RAW16;
};
SrcCfg g_pendingSrc;
bool g_srcChange = false;
ANativeWindow* g_pendingEncWindow = nullptr;
int g_encW = 0, g_encH = 0;
bool g_encAttach = false, g_encDetach = false, g_encDetached = true;
bool g_resetPts = false;

struct PendingLut {
    std::vector<float> data;
    std::vector<uint8_t> dataU8;
    int size = 0;
    bool isRgb8 = false;
};
PendingLut g_pendingLut;
bool g_lutChange = false;
bool g_lutClear = false;

std::mutex g_stillApiM;
std::condition_variable g_stillCv;
bool g_stillReq = false;
bool g_stillDone = false;
bool g_stillOk = false;
float g_stillCropAspect = 0.0f;
bool g_stillWantRaw = false;
std::vector<uint8_t> g_stillRgba;
std::vector<uint8_t> g_stillRawCopy;
int g_stillW = 0;
int g_stillH = 0;
SrcCfg g_stillRawCfg;

struct PendingShading { std::vector<float> data; int cols = 0, rows = 0; };
PendingShading g_pendingShading;
bool g_shadingChange = false;
bool g_shadingClear = false;

std::mutex g_lookM;
LookParams g_look;
std::atomic<bool> g_wfEnabled{false};

std::mutex g_wfM;
uint8_t g_wfBins[WF_COLS * WF_ROWS];
std::atomic<int64_t> g_wfSeq{0};

// Render-thread-local copy of the active source config (for the waveform & clip detector).
SrcCfg g_src;
float g_observedClip[3] = {-1.f, -1.f, -1.f};
float g_lastClipWhite = -1.f;

// Fast per-channel hardware clip-ceiling detector (~6,912 Bayer quads/frame).
// Many Android HALs report SENSOR_INFO_WHITE_LEVEL (e.g. 1023/4095/16383) higher than
// the actual RAW16 saturation plateau, causing Green to clip silently below 1.0 and
// turn overexposed highlights heavy purple after WB + color matrix. Detecting a real
// saturation pile-up at the top of the histogram lets highlight reconstruction lock
// onto the true hardware ceiling while ignoring isolated hot pixels and non-clipped walls.
void detectRawClipNorm(const uint8_t* raw, const SrcCfg& s,
                       float effBlack, float effWhite,
                       float observedClip[3], float outClipNorm[3]) {
    outClipNorm[0] = 1.0f;
    outClipNorm[1] = 1.0f;
    outClipNorm[2] = 1.0f;
    const float range = effWhite - effBlack;
    if (!raw || s.w < 8 || s.h < 8 || range <= 16.0f) return;

    constexpr int kBins = 512;
    constexpr int kSampleW = 96;
    constexpr int kSampleH = 72;
    uint16_t hist[3][kBins];
    double binSum[3][kBins];
    memset(hist, 0, sizeof(hist));
    memset(binSum, 0, sizeof(binSum));

    const uint16_t* px = reinterpret_cast<const uint16_t*>(raw);
    const int availW = std::max(2, (s.w - 4) & ~1);
    const int availH = std::max(2, (s.h - 4) & ~1);
    const float binScale = float(kBins - 1) / range;

    for (int ry = 0; ry < kSampleH; ++ry) {
        const int y = 2 + (((ry * availH) / kSampleH) & ~1);
        const uint16_t* row0 = px + (size_t)y * (size_t)s.w;
        const uint16_t* row1 = row0 + (size_t)s.w;
        for (int rx = 0; rx < kSampleW; ++rx) {
            const int x = 2 + (((rx * availW) / kSampleW) & ~1);
            const uint16_t p00 = row0[x];
            const uint16_t p10 = row0[x + 1];
            const uint16_t p01 = row1[x];
            const uint16_t p11 = row1[x + 1];

            uint16_t ch[3];
            if (s.cfa == 0) {           // RGGB
                ch[0] = p00; ch[1] = std::max(p10, p01); ch[2] = p11;
            } else if (s.cfa == 1) {    // GRBG
                ch[0] = p10; ch[1] = std::max(p00, p11); ch[2] = p01;
            } else if (s.cfa == 2) {    // GBRG
                ch[0] = p01; ch[1] = std::max(p00, p11); ch[2] = p10;
            } else {                    // BGGR
                ch[0] = p11; ch[1] = std::max(p10, p01); ch[2] = p00;
            }

            for (int c = 0; c < 3; ++c) {
                const float v = std::clamp(float(ch[c]), effBlack, effWhite);
                const int b = std::clamp(int((v - effBlack) * binScale), 0, kBins - 1);
                hist[c][b]++;
                binSum[c][b] += double(v);
            }
        }
    }

    for (int c = 0; c < 3; ++c) {
        int aboveCount = 0;
        for (int b = kBins - 1; b >= 28; --b) {
            const int top2 = int(hist[c][b]) + int(hist[c][b - 1]);
            const int top3 = top2 + int(hist[c][b - 2]);
            if (top3 >= 12) {
                const double sum3 = binSum[c][b] + binSum[c][b - 1] + binSum[c][b - 2];
                const float peakVal = float(sum3 / double(top3));

                // Never stay latched below genuine observed signal on a brighter frame.
                if (observedClip[c] > 0.f && peakVal > observedClip[c]) {
                    observedClip[c] = (peakVal >= effWhite - range * 0.015f) ? effWhite : peakVal;
                }

                int below6 = 0;
                for (int k = 3; k <= 8 && (b - k) >= 0; ++k) {
                    below6 += int(hist[c][b - k]);
                }

                // Branch A: clip ceiling >= ~55% of reported white (handles hard rail + PRNU jitter).
                // Branch B: lower bit-depth container mismatch (e.g. 10-bit in 12/14-bit buffer)
                // requiring an unmistakable sharp digital wall at the top 1-2 bins.
                const bool highPlateau = (b >= 280) && (top3 >= 16) && (aboveCount <= 8) &&
                                         (top3 * 5 >= below6 * 6);
                const bool lowBitWall = (b < 280) && (top2 >= 24) && (aboveCount <= 8) &&
                                        (top2 >= below6 * 4);
                if (highPlateau || lowBitWall) {
                    if (observedClip[c] <= 0.f) {
                        observedClip[c] = peakVal;
                        LOGI("detectRawClipNorm: ch=%d hardware clip plateau at %.0f / %.0f (norm=%.3f)",
                             c, peakVal, effWhite, (peakVal - effBlack) / range);
                    } else if (peakVal > observedClip[c]) {
                        observedClip[c] = peakVal;
                    }
                }
                break;
            }
            aboveCount += int(hist[c][b]);
        }

        const float effClip = (observedClip[c] > effBlack + 16.f && observedClip[c] < effWhite)
                                  ? observedClip[c]
                                  : effWhite;
        outClipNorm[c] = std::clamp((effClip - effBlack) / range, 0.05f, 1.0f);
    }
}

void computeWaveform(const uint8_t* raw, const SrcCfg& s) {
    static uint8_t local[WF_COLS * WF_ROWS];
    memset(local, 0, sizeof(local));
    const int rowsSampled = 96;
    if (s.format == RingBuffer::FORMAT_YUV420) {
        for (int c = 0; c < WF_COLS; c++) {
            const int x = (c * s.w) / WF_COLS;
            for (int r = 0; r < rowsSampled; r++) {
                const int y = (r * s.h) / rowsSampled;
                float e = static_cast<float>(raw[(size_t)y * s.w + x]) / 255.0f;
                int bin = std::clamp((int)(e * (WF_ROWS - 1)), 0, WF_ROWS - 1);
                uint8_t* cell = &local[(size_t)bin * WF_COLS + c];
                int nv = *cell + 40;
                *cell = nv > 255 ? 255 : (uint8_t)nv;
            }
        }
    } else {
        const uint16_t* px = reinterpret_cast<const uint16_t*>(raw);
        // Green-pixel offset inside the 2x2 CFA cell.
        const int gx = (s.cfa == 0 || s.cfa == 3) ? 1 : 0;
        const float inv = 1.0f / (s.white - s.black > 0 ? s.white - s.black : 1.0f);
        const float logDen = log2f(s.white - s.black + 1.0f);
        for (int c = 0; c < WF_COLS; c++) {
            const int x = ((c * s.w / WF_COLS) & ~1) + gx;
            for (int r = 0; r < rowsSampled; r++) {
                const int y = (r * s.h / rowsSampled) & ~1;
                float v = ((float)px[(size_t)y * s.w + x] - s.black) * inv;
                v = v < 0 ? 0 : (v > 1 ? 1 : v);
                // Same differential flat-log the shader applies.
                float e = log2f(v * (s.white - s.black) + 1.0f) / logDen;
                int bin = std::clamp((int)(e * (WF_ROWS - 1)), 0, WF_ROWS - 1);
                uint8_t* cell = &local[(size_t)bin * WF_COLS + c];
                int nv = *cell + 40;
                *cell = nv > 255 ? 255 : (uint8_t)nv;
            }
        }
    }
    {
        std::lock_guard<std::mutex> l(g_wfM);
        memcpy(g_wfBins, local, sizeof(g_wfBins));
    }
    g_wfSeq.fetch_add(1, std::memory_order_release);
}

// Pops whatever the audio capture thread has produced and feeds it to the
// video encoder: the AAC format (once, to add the muxer track) and any
// queued samples, rebased to the video's firstPts timebase. Called every
// render loop iteration while encoding audio, regardless of whether a video
// frame popped this tick, so the bounded AudioCapture queue never backs up
// during a ring stall.
void pumpAudio() {
    AMediaFormat* fmt = g_audio.takeFormat();
    if (fmt) {
        g_encoder.addAudioTrack(fmt);
        AMediaFormat_delete(fmt);
    }
    const int64_t fp = g_firstPts.load(std::memory_order_relaxed);
    AudioSample sample;
    while (g_audio.popSample(&sample)) {
        if (fp < 0) continue;  // pre-roll before the first encoded video frame
        const int64_t muxPtsUs = sample.ptsUs - fp / 1000;
        if (muxPtsUs < 0) continue;  // still pre-roll after rebasing
        g_encoder.writeAudioSample(sample.data.data(), sample.data.size(), muxPtsUs,
                                    sample.flags);
    }
}

void processCommands() {
    std::unique_lock<std::mutex> l(g_cmdM);
    if (g_srcChange) {
        SrcCfg cfg = g_pendingSrc;
        g_srcChange = false;
        l.unlock();
        g_ring.init(cfg.w, cfg.h, cfg.slots, cfg.format);
        g_gl.configureSource(cfg.w, cfg.h, cfg.black, cfg.white, cfg.cfa, cfg.format);
        g_src = cfg;
        g_observedClip[0] = g_observedClip[1] = g_observedClip[2] = -1.f;
        g_lastClipWhite = cfg.white;
        l.lock();
    }
    if (g_previewChange) {
        ANativeWindow* w = g_pendingPreview;
        g_pendingPreview = nullptr;
        g_previewChange = false;
        l.unlock();
        g_gl.setPreviewWindow(w);
        l.lock();
        g_previewDetached = !g_gl.hasPreview();
        g_ackCv.notify_all();
    }
    if (g_encAttach) {
        ANativeWindow* w = g_pendingEncWindow;
        int ew = g_encW, eh = g_encH;
        g_encAttach = false;
        l.unlock();
        if (g_gl.setEncoderWindow(w, ew, eh)) {
            l.lock();
            g_encDetached = false;
        } else {
            g_encoding.store(false);
            l.lock();
        }
    }
    if (g_encDetach) {
        g_encDetach = false;
        l.unlock();
        g_gl.clearEncoderWindow();
        l.lock();
        g_encDetached = true;
        g_ackCv.notify_all();
    }
    if (g_resetPts) {
        g_firstPts.store(-1, std::memory_order_relaxed);
        g_resetPts = false;
    }
    if (g_lutChange) {
        PendingLut lut = std::move(g_pendingLut);
        g_pendingLut = PendingLut{};
        g_lutChange = false;
        l.unlock();
        if (lut.isRgb8) {
            g_gl.uploadLutRgb8(lut.dataU8.data(), lut.size);
        } else {
            g_gl.uploadLut(lut.data.data(), lut.size);
        }
        l.lock();
    }
    if (g_lutClear) {
        g_lutClear = false;
        l.unlock();
        g_gl.clearLut();
        l.lock();
    }
    if (g_shadingChange) {
        PendingShading sh = std::move(g_pendingShading);
        g_pendingShading = PendingShading{};
        g_shadingChange = false;
        l.unlock();
        g_gl.uploadShadingMap(sh.data.data(), sh.cols, sh.rows);
        l.lock();
    }
    if (g_shadingClear) {
        g_shadingClear = false;
        l.unlock();
        g_gl.clearShadingMap();
        l.lock();
    }
}

void renderLoop() {
    if (!g_gl.initContext()) {
        LOGE("renderLoop: no GL context, preview/encode disabled");
        return;
    }
    int64_t frameIdx = 0;
    while (g_running.load(std::memory_order_acquire)) {
        processCommands();
        if (g_audioEnabled.load(std::memory_order_relaxed)) pumpAudio();
        uint8_t* data = nullptr;
        int64_t ts = 0;
        if (!g_ring.pop(&data, &ts, 50)) continue;

        const bool encodeThis = g_encoding.load(std::memory_order_acquire) && g_gl.hasEncoder();
        const bool dngThis = g_dngActive.load(std::memory_order_acquire);
        bool captureStillThis = false;
        float stillCrop = 0.0f;
        bool stillWantRaw = false;
        {
            std::lock_guard<std::mutex> l(g_cmdM);
            if (g_stillReq && !g_stillDone) {
                captureStillThis = true;
                stillCrop = g_stillCropAspect;
                stillWantRaw = g_stillWantRaw;
            }
        }
        // The encoder/DNG writer has priority: shed the viewfinder draw when
        // the ring starts backing up so recording never drops below sensor rate.
        const bool drawPreviewThis = g_gl.hasPreview() && (!(encodeThis || dngThis) || g_ring.count() <= 2);
        if (drawPreviewThis || encodeThis || dngThis || captureStillThis) {
            g_gl.uploadFrame(data);
            if (dngThis && g_src.format == RingBuffer::FORMAT_RAW16) g_dng.push(data);
            LookParams look;
            {
                std::lock_guard<std::mutex> l(g_lookM);
                look = g_look;
            }
            const float effBlack = (look.dynamicBlack >= 0.0f) ? look.dynamicBlack : g_src.black;
            const float effWhite = (look.dynamicWhite > effBlack + 1.0f) ? look.dynamicWhite : g_src.white;
            if (g_src.format == RingBuffer::FORMAT_RAW16) {
                if (std::fabs(effWhite - g_lastClipWhite) > 8.0f) {
                    g_observedClip[0] = g_observedClip[1] = g_observedClip[2] = -1.f;
                    g_lastClipWhite = effWhite;
                }
                detectRawClipNorm(data, g_src, effBlack, effWhite, g_observedClip, look.rawClipNorm);
            } else {
                look.rawClipNorm[0] = look.rawClipNorm[1] = look.rawClipNorm[2] = 1.0f;
            }
            if (drawPreviewThis) g_gl.drawPreview(look);
            if (captureStillThis) {
                std::vector<uint8_t> rgba;
                int sw = 0, sh = 0;
                bool ok = g_gl.captureStill(look, stillCrop, rgba, sw, sh);
                std::vector<uint8_t> rawCopy;
                if (ok && stillWantRaw && g_src.format == RingBuffer::FORMAT_RAW16 &&
                    g_src.w > 0 && g_src.h > 0) {
                    const size_t rawBytes = static_cast<size_t>(g_src.w) * static_cast<size_t>(g_src.h) * 2;
                    rawCopy.resize(rawBytes);
                    memcpy(rawCopy.data(), data, rawBytes);
                }
                SrcCfg stillCfg = g_src;
                stillCfg.black = effBlack;
                const float minClipNorm = std::min(look.rawClipNorm[0],
                                                   std::min(look.rawClipNorm[1], look.rawClipNorm[2]));
                stillCfg.white = effBlack + (effWhite - effBlack) * minClipNorm;
                {
                    std::lock_guard<std::mutex> l(g_cmdM);
                    g_stillRgba = std::move(rgba);
                    g_stillRawCopy = std::move(rawCopy);
                    g_stillW = sw;
                    g_stillH = sh;
                    g_stillRawCfg = stillCfg;
                    g_stillOk = ok;
                    g_stillDone = true;
                    g_stillReq = false;
                }
                g_stillCv.notify_all();
            }
            if (encodeThis) {
                int64_t fp = g_firstPts.load(std::memory_order_relaxed);
                if (fp < 0) {
                    fp = ts;
                    g_firstPts.store(fp, std::memory_order_relaxed);
                }
                if (g_gl.drawEncoder(look, ts - fp)) {
                    g_framesEncoded.fetch_add(1, std::memory_order_relaxed);
                }
                g_encoder.drain(false);
            }
        }
        if (g_wfEnabled.load(std::memory_order_relaxed) && (frameIdx % 3 == 0)) {
            computeWaveform(data, g_src);
        }
        g_ring.popDone();
        frameIdx++;
    }
    g_gl.destroyContext();
    {
        std::lock_guard<std::mutex> l(g_cmdM);
        g_previewDetached = true;
        g_encDetached = true;
        if (g_stillReq && !g_stillDone) {
            g_stillOk = false;
            g_stillDone = true;
            g_stillReq = false;
        }
    }
    g_ackCv.notify_all();
    g_stillCv.notify_all();
    LOGI("renderLoop: exited after %lld encoded frames", (long long)g_framesEncoded.load());
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_cinemacamera_camera_NativePipeline_init(JNIEnv*, jobject, jint width, jint height,
                                                 jint ringSlots, jint whiteLevel,
                                                 jint blackLevel, jint cfaPattern,
                                                 jint sourceFormat) {
    SrcCfg cfg{width, height, ringSlots, (float)blackLevel, (float)whiteLevel, cfaPattern, sourceFormat};
    {
        std::lock_guard<std::mutex> l(g_lookM);
        g_look.dynamicBlack = -1.f;
        g_look.dynamicWhite = -1.f;
    }
    if (!g_running.load()) {
        if (!g_ring.init(width, height, ringSlots, sourceFormat)) return JNI_FALSE;
        {
            std::lock_guard<std::mutex> l(g_cmdM);
            g_pendingSrc = cfg;
            g_srcChange = true;  // render thread configures the texture once GL is up
        }
        g_running.store(true, std::memory_order_release);
        g_renderThread = std::thread(renderLoop);
        return JNI_TRUE;
    }
    // Reconfigure (sensor/size/format switch). Contract: camera stream is stopped, so
    // no pushFrame races the ring re-init on the render thread.
    {
        std::lock_guard<std::mutex> l(g_cmdM);
        g_pendingSrc = cfg;
        g_srcChange = true;
    }
    g_ring.wake();
    return JNI_TRUE;
}

JNIEXPORT jboolean JNICALL
Java_com_cinemacamera_camera_NativePipeline_pushFrame(JNIEnv* env, jobject, jobject buffer,
                                                      jint rowStrideBytes, jlong timestampNs) {
    auto* src = static_cast<uint8_t*>(env->GetDirectBufferAddress(buffer));
    if (!src) return JNI_FALSE;
    return g_ring.push(src, rowStrideBytes, timestampNs) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jboolean JNICALL
Java_com_cinemacamera_camera_NativePipeline_pushYuvFrame(
        JNIEnv* env, jobject,
        jobject yBuf, jint yRowStride, jint yPixelStride,
        jobject uBuf, jint uRowStride, jint uPixelStride,
        jobject vBuf, jint vRowStride, jint vPixelStride,
        jlong timestampNs) {
    auto* ySrc = static_cast<uint8_t*>(env->GetDirectBufferAddress(yBuf));
    auto* uSrc = static_cast<uint8_t*>(env->GetDirectBufferAddress(uBuf));
    auto* vSrc = static_cast<uint8_t*>(env->GetDirectBufferAddress(vBuf));
    const jlong yCap = yBuf ? env->GetDirectBufferCapacity(yBuf) : 0;
    const jlong uCap = uBuf ? env->GetDirectBufferCapacity(uBuf) : 0;
    const jlong vCap = vBuf ? env->GetDirectBufferCapacity(vBuf) : 0;
    if (!ySrc || !uSrc || !vSrc || yCap <= 0 || uCap <= 0 || vCap <= 0) return JNI_FALSE;
    return g_ring.pushYuv(ySrc, yRowStride, yPixelStride, static_cast<size_t>(yCap),
                          uSrc, uRowStride, uPixelStride, static_cast<size_t>(uCap),
                          vSrc, vRowStride, vPixelStride, static_cast<size_t>(vCap),
                          timestampNs)
        ? JNI_TRUE
        : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setPreviewSurface(JNIEnv* env, jobject,
                                                              jobject surface) {
    ANativeWindow* window = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    std::unique_lock<std::mutex> l(g_cmdM);
    if (g_pendingPreview) ANativeWindow_release(g_pendingPreview);
    g_pendingPreview = window;
    g_previewChange = true;
    if (window == nullptr && g_running.load(std::memory_order_acquire)) {
        g_previewDetached = false;
        g_ring.wake();
        // Wait briefly so EGL detaches from the SurfaceView before surfaceDestroyed() returns
        // (avoids SurfaceFlinger/BufferQueue stalls on Android 17 / vivo without risking ANR).
        g_ackCv.wait_for(l, std::chrono::milliseconds(200), [] {
            return g_previewDetached || !g_running.load(std::memory_order_acquire);
        });
    } else {
        l.unlock();
        g_ring.wake();
    }
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setLook(JNIEnv*, jobject, jint logProfile,
                                                    jboolean falseColor, jboolean zebras,
                                                    jfloat zebraHi, jboolean peaking,
                                                    jfloat peakGain, jboolean waveform) {
    {
        std::lock_guard<std::mutex> l(g_lookM);
        g_look.logProfile = logProfile;
        g_look.falseColor = falseColor;
        g_look.zebras = zebras;
        g_look.zebraHi = zebraHi;
        g_look.peaking = peaking;
        g_look.peakGain = peakGain;
    }
    g_wfEnabled.store(waveform, std::memory_order_relaxed);
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setColorMatrix(JNIEnv* env, jobject, jfloatArray m) {
    if (env->GetArrayLength(m) < 9) return;
    jfloat* buf = env->GetFloatArrayElements(m, nullptr);
    {
        std::lock_guard<std::mutex> l(g_lookM);
        memcpy(g_look.colorMat, buf, sizeof(g_look.colorMat));
    }
    env->ReleaseFloatArrayElements(m, buf, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setWbGain(JNIEnv* env, jobject, jfloatArray g) {
    if (env->GetArrayLength(g) < 3) return;
    jfloat* buf = env->GetFloatArrayElements(g, nullptr);
    {
        std::lock_guard<std::mutex> l(g_lookM);
        memcpy(g_look.wbGain, buf, sizeof(g_look.wbGain));
    }
    env->ReleaseFloatArrayElements(g, buf, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setSensorLevels(JNIEnv*, jobject, jfloat blackLevel,
                                                            jfloat whiteLevel) {
    std::lock_guard<std::mutex> l(g_lookM);
    g_look.dynamicBlack = blackLevel;
    g_look.dynamicWhite = whiteLevel;
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setLut(JNIEnv* env, jobject, jfloatArray data,
                                                   jint size) {
    jsize len = env->GetArrayLength(data);
    jfloat* buf = env->GetFloatArrayElements(data, nullptr);
    {
        std::lock_guard<std::mutex> l(g_cmdM);
        g_pendingLut.data.assign(buf, buf + len);
        g_pendingLut.dataU8.clear();
        g_pendingLut.size = size;
        g_pendingLut.isRgb8 = false;
        g_lutChange = true;
        g_lutClear = false;
    }
    env->ReleaseFloatArrayElements(data, buf, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setLutRgb8(JNIEnv* env, jobject, jbyteArray data,
                                                       jint size) {
    jsize len = env->GetArrayLength(data);
    jbyte* buf = env->GetByteArrayElements(data, nullptr);
    {
        std::lock_guard<std::mutex> l(g_cmdM);
        g_pendingLut.dataU8.assign(reinterpret_cast<uint8_t*>(buf),
                                   reinterpret_cast<uint8_t*>(buf) + len);
        g_pendingLut.data.clear();
        g_pendingLut.size = size;
        g_pendingLut.isRgb8 = true;
        g_lutChange = true;
        g_lutClear = false;
    }
    env->ReleaseByteArrayElements(data, buf, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setFilmLook(
        JNIEnv*, jobject,
        jboolean filmEnabled, jfloat evOffset, jfloat autoKeyTarget, jboolean autoKeyOn,
        jfloat vignette, jfloat halStrength, jfloat halThr,
        jfloat halTintR, jfloat halTintG, jfloat halTintB,
        jfloat grain, jfloat grainSize, jboolean mono,
        jfloat monoMixR, jfloat monoMixG, jfloat monoMixB,
        jfloat lutStrength, jboolean bakeFilmInVideo) {
    std::lock_guard<std::mutex> l(g_lookM);
    g_look.filmEnabled = filmEnabled ? 1 : 0;
    g_look.filmEvOffset = evOffset;
    g_look.filmAutoKeyTarget = autoKeyTarget;
    g_look.filmAutoKeyOn = autoKeyOn ? 1 : 0;
    g_look.filmVignette = vignette;
    g_look.filmHalStrength = halStrength;
    g_look.filmHalThr = halThr;
    g_look.filmHalTint[0] = halTintR;
    g_look.filmHalTint[1] = halTintG;
    g_look.filmHalTint[2] = halTintB;
    g_look.filmGrain = grain;
    g_look.filmGrainSize = grainSize;
    g_look.filmMono = mono ? 1 : 0;
    g_look.filmMonoMix[0] = monoMixR;
    g_look.filmMonoMix[1] = monoMixG;
    g_look.filmMonoMix[2] = monoMixB;
    g_look.filmLutStrength = lutStrength;
    g_look.bakeFilmInVideo = (bakeFilmInVideo == JNI_TRUE);
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_clearLut(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> l(g_cmdM);
    g_pendingLut.data.clear();
    g_pendingLut.dataU8.clear();
    g_lutChange = false;
    g_lutClear = true;
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setProcessing(JNIEnv*, jobject, jint hotPixel,
                                                          jfloat sharpen, jfloat denoise,
                                                          jboolean lensShading) {
    std::lock_guard<std::mutex> l(g_lookM);
    g_look.hotPixel = hotPixel;
    g_look.sharpen = sharpen;
    g_look.denoise = denoise;
    g_look.lensShadingOn = lensShading ? 1 : 0;
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setDigitalZoom(JNIEnv*, jobject, jfloat zoom) {
    std::lock_guard<std::mutex> l(g_lookM);
    float z = zoom;
    if (z < 1.0f) z = 1.0f;
    if (z > 16.0f) z = 16.0f;
    g_look.digitalZoom = z;
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setPreviewRotation(JNIEnv*, jobject, jint degrees) {
    std::lock_guard<std::mutex> l(g_lookM);
    int r = ((degrees % 360) + 360) % 360;
    g_look.previewRotDeg = r;
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setCropAspect(JNIEnv*, jobject, jfloat aspect) {
    std::lock_guard<std::mutex> l(g_lookM);
    g_look.cropAspect = (aspect > 0.05f) ? aspect : 0.0f;
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setShadingMap(JNIEnv* env, jobject, jfloatArray data,
                                                          jint cols, jint rows) {
    jsize len = env->GetArrayLength(data);
    jfloat* buf = env->GetFloatArrayElements(data, nullptr);
    {
        std::lock_guard<std::mutex> l(g_cmdM);
        g_pendingShading.data.assign(buf, buf + len);
        g_pendingShading.cols = cols;
        g_pendingShading.rows = rows;
        g_shadingChange = true;
        g_shadingClear = false;
    }
    env->ReleaseFloatArrayElements(data, buf, JNI_ABORT);
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_clearShadingMap(JNIEnv*, jobject) {
    std::lock_guard<std::mutex> l(g_cmdM);
    g_pendingShading.data.clear();
    g_shadingChange = false;
    g_shadingClear = true;
}

JNIEXPORT jlong JNICALL
Java_com_cinemacamera_camera_NativePipeline_getWaveform(JNIEnv* env, jobject, jbyteArray out) {
    if (env->GetArrayLength(out) < WF_COLS * WF_ROWS) return -1;
    int64_t seq = g_wfSeq.load(std::memory_order_acquire);
    std::lock_guard<std::mutex> l(g_wfM);
    env->SetByteArrayRegion(out, 0, WF_COLS * WF_ROWS,
                            reinterpret_cast<const jbyte*>(g_wfBins));
    return seq;
}

JNIEXPORT jboolean JNICALL
Java_com_cinemacamera_camera_NativePipeline_startEncoder(JNIEnv* env, jobject, jstring jpath,
                                                         jint outW, jint outH, jint fps,
                                                         jint bitrateBps, jboolean audioEnabled,
                                                         jstring jcodec, jint orientationHint) {
    if (g_encoding.load() || !g_running.load()) return JNI_FALSE;
    const char* path = env->GetStringUTFChars(jpath, nullptr);
    const char* codec = env->GetStringUTFChars(jcodec, nullptr);

    bool audioOk = false;
    if (audioEnabled) {
        audioOk = g_audio.start();
        if (!audioOk) {
            LOGW("Encoder: audio capture failed to start; recording video-only");
        }
    }

    bool ok = g_encoder.start(path, outW, outH, fps, bitrateBps, audioOk, codec, orientationHint);
    env->ReleaseStringUTFChars(jpath, path);
    env->ReleaseStringUTFChars(jcodec, codec);
    if (!ok) {
        if (audioOk) g_audio.stop();
        g_encoder.stop();
        return JNI_FALSE;
    }
    g_audioEnabled.store(audioOk, std::memory_order_release);
    g_framesEncoded.store(0);
    {
        std::lock_guard<std::mutex> l(g_cmdM);
        g_pendingEncWindow = g_encoder.inputWindow();
        g_encW = outW;
        g_encH = outH;
        g_encAttach = true;
        g_resetPts = true;
    }
    g_encoding.store(true, std::memory_order_release);
    return JNI_TRUE;
}

JNIEXPORT jlong JNICALL
Java_com_cinemacamera_camera_NativePipeline_stopEncoder(JNIEnv*, jobject) {
    if (!g_encoding.load()) return 0;
    g_encoding.store(false, std::memory_order_release);
    {
        std::unique_lock<std::mutex> l(g_cmdM);
        g_encDetach = true;
        g_ackCv.wait_for(l, std::chrono::milliseconds(1000), [] { return g_encDetached; });
    }
    if (g_audioEnabled.exchange(false)) {
        g_audio.stop();  // signal stop -> join capture thread (self-flushes its AAC encoder)
        pumpAudio();     // drain whatever's left in the audio queue into the muxer
    }
    return g_encoder.stop();  // existing video EOS drain + muxer stop
}

JNIEXPORT jfloatArray JNICALL
Java_com_cinemacamera_camera_NativePipeline_getAudioLevels(JNIEnv* env, jobject) {
    float l = 0.0f, r = 0.0f;
    g_audio.getLevels(&l, &r);
    jfloatArray arr = env->NewFloatArray(2);
    jfloat vals[2] = {l, r};
    env->SetFloatArrayRegion(arr, 0, 2, vals);
    return arr;
}

JNIEXPORT jlong JNICALL
Java_com_cinemacamera_camera_NativePipeline_framesEncoded(JNIEnv*, jobject) {
    return g_framesEncoded.load(std::memory_order_relaxed);
}

JNIEXPORT jlong JNICALL
Java_com_cinemacamera_camera_NativePipeline_framesDropped(JNIEnv*, jobject) {
    return g_ring.dropped();
}

JNIEXPORT jboolean JNICALL
Java_com_cinemacamera_camera_NativePipeline_startDngSequence(
        JNIEnv* env, jobject, jstring jdir, jstring jstem, jint width, jint height, jint cfa,
        jint black, jint white, jfloatArray jcolorMatrix1, jint illuminant1, jfloatArray jneutral,
        jstring jmodel, jint orientationTag) {
    if (g_dngActive.load() || !g_running.load()) return JNI_FALSE;
    if (g_src.format != RingBuffer::FORMAT_RAW16) return JNI_FALSE;
    if (env->GetArrayLength(jcolorMatrix1) < 9 || env->GetArrayLength(jneutral) < 3) return JNI_FALSE;

    const char* dir = env->GetStringUTFChars(jdir, nullptr);
    const char* stem = env->GetStringUTFChars(jstem, nullptr);
    const char* model = env->GetStringUTFChars(jmodel, nullptr);
    jfloat* colorMatrix1 = env->GetFloatArrayElements(jcolorMatrix1, nullptr);
    jfloat* neutral = env->GetFloatArrayElements(jneutral, nullptr);

    bool ok = g_dng.start(dir, stem, width, height, cfa, black, white, colorMatrix1, illuminant1,
                          neutral, model, orientationTag);

    env->ReleaseFloatArrayElements(jneutral, neutral, JNI_ABORT);
    env->ReleaseFloatArrayElements(jcolorMatrix1, colorMatrix1, JNI_ABORT);
    env->ReleaseStringUTFChars(jmodel, model);
    env->ReleaseStringUTFChars(jstem, stem);
    env->ReleaseStringUTFChars(jdir, dir);

    if (ok) g_dngActive.store(true, std::memory_order_release);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jlong JNICALL
Java_com_cinemacamera_camera_NativePipeline_stopDngSequence(JNIEnv*, jobject) {
    if (!g_dngActive.load()) return 0;
    g_dngActive.store(false, std::memory_order_release);
    return g_dng.stop();
}

JNIEXPORT jlong JNICALL
Java_com_cinemacamera_camera_NativePipeline_dngFramesWritten(JNIEnv*, jobject) {
    return g_dng.framesWritten();
}

JNIEXPORT jlong JNICALL
Java_com_cinemacamera_camera_NativePipeline_dngFramesDropped(JNIEnv*, jobject) {
    return g_dng.dropped();
}

JNIEXPORT jbyteArray JNICALL
Java_com_cinemacamera_camera_NativePipeline_captureStill(
        JNIEnv* env, jobject, jstring jdngPath, jfloat cropAspect, jintArray joutDims,
        jfloatArray jdngCm1, jint dngIllum, jfloatArray jdngNeutral, jstring jdngModel,
        jint dngOrientationTag) {
    std::lock_guard<std::mutex> apiLock(g_stillApiM);
    if (!g_running.load(std::memory_order_acquire)) return nullptr;

    std::vector<uint8_t> rgba;
    std::vector<uint8_t> rawCopy;
    SrcCfg rawCfg{};
    int w = 0, h = 0;
    bool ok = false;

    {
        std::unique_lock<std::mutex> l(g_cmdM);
        g_stillReq = true;
        g_stillDone = false;
        g_stillOk = false;
        g_stillCropAspect = cropAspect;
        g_stillWantRaw = (jdngPath != nullptr);
        g_stillCv.wait_for(l, std::chrono::milliseconds(3000), [] {
            return g_stillDone || !g_running.load(std::memory_order_acquire);
        });
        ok = g_stillOk;
        w = g_stillW;
        h = g_stillH;
        rawCfg = g_stillRawCfg;
        rgba = std::move(g_stillRgba);
        rawCopy = std::move(g_stillRawCopy);
        g_stillReq = false;
        g_stillDone = false;
    }

    if (!ok || rgba.empty() || w <= 0 || h <= 0) return nullptr;

    if (jdngPath != nullptr && !rawCopy.empty() && jdngCm1 != nullptr && jdngNeutral != nullptr &&
        jdngModel != nullptr && env->GetArrayLength(jdngCm1) >= 9 && env->GetArrayLength(jdngNeutral) >= 3) {
        const char* dngPath = env->GetStringUTFChars(jdngPath, nullptr);
        const char* model = env->GetStringUTFChars(jdngModel, nullptr);
        jfloat* cm1 = env->GetFloatArrayElements(jdngCm1, nullptr);
        jfloat* neu = env->GetFloatArrayElements(jdngNeutral, nullptr);
        DngWriter::writeSingleFrame(dngPath, rawCopy.data(), rawCfg.w, rawCfg.h, rawCfg.cfa,
                                    (int)rawCfg.black, (int)rawCfg.white, cm1, dngIllum, neu, model,
                                    dngOrientationTag);
        env->ReleaseFloatArrayElements(jdngNeutral, neu, JNI_ABORT);
        env->ReleaseFloatArrayElements(jdngCm1, cm1, JNI_ABORT);
        env->ReleaseStringUTFChars(jdngModel, model);
        env->ReleaseStringUTFChars(jdngPath, dngPath);
    }

    if (joutDims != nullptr && env->GetArrayLength(joutDims) >= 2) {
        jint dims[2] = {w, h};
        env->SetIntArrayRegion(joutDims, 0, 2, dims);
    }

    jbyteArray outArr = env->NewByteArray(static_cast<jsize>(rgba.size()));
    if (!outArr) return nullptr;
    env->SetByteArrayRegion(outArr, 0, static_cast<jsize>(rgba.size()),
                            reinterpret_cast<const jbyte*>(rgba.data()));
    return outArr;
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_release(JNIEnv* env, jobject obj) {
    if (g_encoding.load()) {
        Java_com_cinemacamera_camera_NativePipeline_stopEncoder(env, obj);
    }
    if (g_dngActive.load()) {
        Java_com_cinemacamera_camera_NativePipeline_stopDngSequence(env, obj);
    }
    g_running.store(false, std::memory_order_release);
    g_ring.wake();
    if (g_renderThread.joinable()) g_renderThread.join();
    g_ring.free();
    {
        std::lock_guard<std::mutex> l(g_cmdM);
        if (g_pendingPreview) {
            ANativeWindow_release(g_pendingPreview);
            g_pendingPreview = nullptr;
        }
        g_previewChange = false;
        g_previewDetached = true;
        g_srcChange = false;
        g_encAttach = false;
        g_encDetach = false;
        g_encDetached = true;
        g_stillReq = false;
        g_stillDone = false;
        g_lutChange = false;
        g_lutClear = false;
        g_shadingChange = false;
        g_shadingClear = false;
    }
}

}  // extern "C"
