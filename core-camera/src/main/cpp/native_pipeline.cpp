#include <jni.h>

#include <android/native_window.h>
#include <android/native_window_jni.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <climits>
#include <cmath>
#include <condition_variable>
#include <cstdlib>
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
int g_stillBurstFrames = 1;
bool g_stillEnableHdrStack = false;
std::vector<uint8_t> g_stillRgba;
std::vector<uint8_t> g_stillRawCopy;
int g_stillW = 0;
int g_stillH = 0;
SrcCfg g_stillRawCfg;

// Per-frame gyroscope shake metadata ring (timestampNs -> angular velocity rad/s)
// used by the lucky-frame anchor selector during burst still capture.
struct FrameShakeEntry {
    int64_t ts = 0;
    float shake = 0.0f;
};
constexpr int kShakeRingSize = 16;
std::mutex g_shakeM;
FrameShakeEntry g_shakeRing[kShakeRingSize];
int g_shakeHead = 0;
float g_lastKnownShake = 0.0f;

float lookupFrameShake(int64_t ts) {
    std::lock_guard<std::mutex> l(g_shakeM);
    int64_t bestDiff = INT64_MAX;
    float bestShake = g_lastKnownShake;
    for (int i = 0; i < kShakeRingSize; ++i) {
        if (g_shakeRing[i].ts == 0) continue;
        int64_t diff = std::llabs(g_shakeRing[i].ts - ts);
        if (diff < bestDiff) {
            bestDiff = diff;
            bestShake = g_shakeRing[i].shake;
        }
    }
    return bestShake;
}

constexpr int kProxyW = 96;
constexpr int kProxyH = 72;

// Extract a fast 96x72 normalized luma thumbnail from RAW16 or YUV420 for burst scoring & alignment.
void extractLumaProxy(const uint8_t* frame, const SrcCfg& s,
                      float effBlack, float effWhite,
                      float outProxy[kProxyW * kProxyH]) {
    if (!frame || s.w < 4 || s.h < 4) {
        memset(outProxy, 0, sizeof(float) * kProxyW * kProxyH);
        return;
    }
    if (s.format == RingBuffer::FORMAT_YUV420) {
        for (int py = 0; py < kProxyH; ++py) {
            const int y = (py * s.h) / kProxyH;
            const uint8_t* row = frame + (size_t)y * (size_t)s.w;
            for (int px = 0; px < kProxyW; ++px) {
                const int x = (px * s.w) / kProxyW;
                outProxy[py * kProxyW + px] = float(row[x]) * (1.0f / 255.0f);
            }
        }
    } else {
        const uint16_t* raw = reinterpret_cast<const uint16_t*>(frame);
        const int gx = (s.cfa == 0 || s.cfa == 3) ? 1 : 0;
        const float inv = 1.0f / std::max(effWhite - effBlack, 1.0f);
        for (int py = 0; py < kProxyH; ++py) {
            const int y = ((py * s.h) / kProxyH) & ~1;
            const uint16_t* row = raw + (size_t)y * (size_t)s.w;
            for (int px = 0; px < kProxyW; ++px) {
                const int x = (((px * s.w) / kProxyW) & ~1) + gx;
                float v = (float(row[std::min(x, s.w - 1)]) - effBlack) * inv;
                outProxy[py * kProxyW + px] = std::clamp(v, 0.0f, 1.0f);
            }
        }
    }
}

// Compute center-weighted Laplacian focus sharpness energy on the 96x72 luma proxy.
float computeLaplacianSharpness(const float proxy[kProxyW * kProxyH]) {
    double sum = 0.0;
    int count = 0;
    const int x0 = kProxyW / 5;
    const int x1 = kProxyW - x0;
    const int y0 = kProxyH / 5;
    const int y1 = kProxyH - y0;
    for (int y = y0; y < y1; ++y) {
        for (int x = x0; x < x1; ++x) {
            const int idx = y * kProxyW + x;
            const float lap = 4.0f * proxy[idx]
                - proxy[idx - 1] - proxy[idx + 1]
                - proxy[idx - kProxyW] - proxy[idx + kProxyW];
            sum += double(lap * lap);
            ++count;
        }
    }
    return count > 0 ? float(sum / double(count)) : 0.0f;
}

// Coarse-to-fine 2D translational block matching (+/-6 proxy pixels = +/-6.25% FOV)
// with parabolic sub-pixel refinement; returns UV shift to sample cur at ref coordinates.
void estimateTranslationUv(const float refProxy[kProxyW * kProxyH],
                           const float curProxy[kProxyW * kProxyH],
                           float& outDxUv, float& outDyUv, float& outNormSad) {
    constexpr int kRadius = 6;
    constexpr int kMarginX = 12;
    constexpr int kMarginY = 10;
    auto evalSad = [&](int dx, int dy) -> float {
        double sum = 0.0;
        int n = 0;
        for (int y = kMarginY; y < kProxyH - kMarginY; ++y) {
            const int cy = y + dy;
            const float* rRow = refProxy + y * kProxyW;
            const float* cRow = curProxy + cy * kProxyW;
            for (int x = kMarginX; x < kProxyW - kMarginX; ++x) {
                sum += std::fabs(double(rRow[x]) - double(cRow[x + dx]));
                ++n;
            }
        }
        return n > 0 ? float(sum / double(n)) : 1.0f;
    };

    int bestDx = 0, bestDy = 0;
    float bestSad = evalSad(0, 0);
    // Coarse step 2 search
    for (int dy = -kRadius; dy <= kRadius; dy += 2) {
        for (int dx = -kRadius; dx <= kRadius; dx += 2) {
            float sad = evalSad(dx, dy);
            if (sad < bestSad) {
                bestSad = sad;
                bestDx = dx;
                bestDy = dy;
            }
        }
    }
    // Fine 3x3 integer refinement around coarse winner
    const int cx = bestDx;
    const int cy = bestDy;
    for (int dy = std::max(-kRadius, cy - 1); dy <= std::min(kRadius, cy + 1); ++dy) {
        for (int dx = std::max(-kRadius, cx - 1); dx <= std::min(kRadius, cx + 1); ++dx) {
            float sad = evalSad(dx, dy);
            if (sad < bestSad) {
                bestSad = sad;
                bestDx = dx;
                bestDy = dy;
            }
        }
    }

    // Parabolic sub-pixel refinement along X and Y
    float subX = float(bestDx);
    float subY = float(bestDy);
    if (bestDx > -kRadius && bestDx < kRadius) {
        float l = evalSad(bestDx - 1, bestDy);
        float r = evalSad(bestDx + 1, bestDy);
        float denom = 2.0f * (l - 2.0f * bestSad + r);
        if (denom > 1e-5f) subX += std::clamp((l - r) / denom, -0.5f, 0.5f);
    }
    if (bestDy > -kRadius && bestDy < kRadius) {
        float u = evalSad(bestDx, bestDy - 1);
        float d = evalSad(bestDx, bestDy + 1);
        float denom = 2.0f * (u - 2.0f * bestSad + d);
        if (denom > 1e-5f) subY += std::clamp((u - d) / denom, -0.5f, 0.5f);
    }

    outDxUv = subX / float(kProxyW);
    outDyUv = subY / float(kProxyH);
    outNormSad = bestSad;
}

struct BurstFrameItem {
    std::vector<uint8_t> bytes;
    int64_t ts = 0;
    float shake = 0.0f;
    float sharpness = 0.0f;
    float proxy[kProxyW * kProxyH];
};

int selectLuckyBurstAnchor(const std::vector<BurstFrameItem>& frames) {
    if (frames.size() <= 1) return 0;
    float maxShake = 0.05f;
    float maxSharp = 1e-4f;
    for (const auto& f : frames) {
        if (f.shake > maxShake) maxShake = f.shake;
        if (f.sharpness > maxSharp) maxSharp = f.sharpness;
    }
    int bestIdx = 0;
    float bestScore = -1e9f;
    for (size_t i = 0; i < frames.size(); ++i) {
        float calmNorm = 1.0f - std::clamp(std::max(frames[i].shake, 0.0f) / maxShake, 0.0f, 1.0f);
        float sharpNorm = std::clamp(std::max(frames[i].sharpness, 0.0f) / maxSharp, 0.0f, 1.0f);
        float combined = calmNorm * 0.70f + sharpNorm * 0.30f;
        if (combined > bestScore) {
            bestScore = combined;
            bestIdx = static_cast<int>(i);
        }
    }
    return bestIdx;
}

struct PendingShading { std::vector<float> data; int cols = 0, rows = 0; };
PendingShading g_pendingShading;
bool g_shadingChange = false;
bool g_shadingClear = false;

std::mutex g_lookM;
LookParams g_look;
bool g_temporalResetPending = true;
std::atomic<bool> g_wfEnabled{false};

// Per-frame stabilization mesh staged on the ImageReader thread immediately before pushFrame/pushYuvFrame.
std::mutex g_stagedStabM;
StabMeshData g_stagedStabMesh;

// Render-thread-local online visual-inertial OIS residual estimator state.
float g_prevStabProxy[kProxyW * kProxyH];
bool g_hasPrevStabProxy = false;
float g_oisResidualGain = 0.32f;

std::mutex g_wfM;
uint8_t g_wfBins[WF_COLS * WF_ROWS];
std::atomic<int64_t> g_wfSeq{0};

// Render-thread-local copy of the active source config (for the waveform & clip detector).
SrcCfg g_src;
float g_observedClip[3] = {-1.f, -1.f, -1.f};
float g_lastClipNorm[3] = {1.f, 1.f, 1.f};
int g_clipWarmupLeft = 8;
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
        g_lastClipNorm[0] = g_lastClipNorm[1] = g_lastClipNorm[2] = 1.f;
        g_clipWarmupLeft = 8;
        g_lastClipWhite = cfg.white;
        g_hasPrevStabProxy = false;
        g_oisResidualGain = 0.32f;
        {
            std::lock_guard<std::mutex> ll(g_lookM);
            g_temporalResetPending = true;
        }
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
    auto lastPreviewDrawTime = std::chrono::steady_clock::now() - std::chrono::seconds(1);
    constexpr auto kMaxPreviewInterval = std::chrono::milliseconds(66);
    int64_t prevOisPrimeIdx = -10;
    while (g_running.load(std::memory_order_acquire)) {
        processCommands();
        if (g_audioEnabled.load(std::memory_order_relaxed)) pumpAudio();
        bool pendingStill = false;
        {
            std::lock_guard<std::mutex> l(g_cmdM);
            pendingStill = g_stillReq && !g_stillDone;
        }
        const bool needAllFrames =
            g_encoding.load(std::memory_order_acquire) ||
            g_dngActive.load(std::memory_order_acquire) ||
            pendingStill;
        uint8_t* data = nullptr;
        int64_t ts = 0;
        StabMeshData frameStab;
        // During idle live preview, jump to the newest frame so panning stays responsive.
        // During recording / DNG / burst capture, preserve FIFO ordering for every frame.
        const bool gotFrame = needAllFrames
            ? g_ring.pop(&data, &ts, 50, &frameStab)
            : g_ring.popLatest(&data, &ts, 50, &frameStab);
        if (!gotFrame) continue;

        const bool encodeThis = g_encoding.load(std::memory_order_acquire) && g_gl.hasEncoder();
        const bool dngThis = g_dngActive.load(std::memory_order_acquire);
        bool captureStillThis = false;
        float stillCrop = 0.0f;
        bool stillWantRaw = false;
        int stillBurstFrames = 1;
        bool stillEnableHdrStack = false;
        {
            std::lock_guard<std::mutex> l(g_cmdM);
            if (g_stillReq && !g_stillDone) {
                captureStillThis = true;
                stillCrop = g_stillCropAspect;
                stillWantRaw = g_stillWantRaw;
                stillBurstFrames = std::clamp(g_stillBurstFrames, 1, 6);
                stillEnableHdrStack = g_stillEnableHdrStack;
            }
        }
        bool poppedCurrentDone = false;
        const int ringDepth = g_ring.count();
        const auto now = std::chrono::steady_clock::now();
        const bool previewOverdue = (now - lastPreviewDrawTime) >= kMaxPreviewInterval;
        // Keep the encoder flowing while guaranteeing the viewfinder never freezes
        // (shed at most every other preview frame under sustained recording load).
        const bool drawPreviewThis = g_gl.hasPreview() &&
            (!(encodeThis || dngThis) || ringDepth <= 2 || previewOverdue);
        if (drawPreviewThis || encodeThis || dngThis || captureStillThis) {
            g_gl.uploadFrame(data);
            if (dngThis && g_src.format == RingBuffer::FORMAT_RAW16) g_dng.push(data);
            LookParams look;
            {
                std::lock_guard<std::mutex> l(g_lookM);
                look = g_look;
                look.temporalReset = g_temporalResetPending;
                g_temporalResetPending = false;
            }
            const float effBlack = (look.dynamicBlack >= 0.0f) ? look.dynamicBlack : g_src.black;
            const float effWhite = (look.dynamicWhite > effBlack + 1.0f) ? look.dynamicWhite : g_src.white;
            if (g_src.format == RingBuffer::FORMAT_RAW16) {
                if (std::fabs(effWhite - g_lastClipWhite) > 8.0f) {
                    g_observedClip[0] = g_observedClip[1] = g_observedClip[2] = -1.f;
                    g_lastClipNorm[0] = g_lastClipNorm[1] = g_lastClipNorm[2] = 1.f;
                    g_clipWarmupLeft = 8;
                    g_lastClipWhite = effWhite;
                }
                const bool runClipCheck = g_clipWarmupLeft > 0 ||
                    (((frameIdx % 8) == 0) && (!(encodeThis || dngThis) || ringDepth <= 3));
                if (runClipCheck) {
                    detectRawClipNorm(data, g_src, effBlack, effWhite, g_observedClip, g_lastClipNorm);
                    if (g_clipWarmupLeft > 0) --g_clipWarmupLeft;
                }
                look.rawClipNorm[0] = g_lastClipNorm[0];
                look.rawClipNorm[1] = g_lastClipNorm[1];
                look.rawClipNorm[2] = g_lastClipNorm[2];
            } else {
                look.rawClipNorm[0] = look.rawClipNorm[1] = look.rawClipNorm[2] = 1.0f;
            }

            // Online visual-inertial OIS residual gain estimator: when hardware OIS is active
            // and the HAL doesn't expose STATISTICS_OIS_SAMPLES, compare real 96x72 optical flow
            // against gyro delta so GPU EIS cancels strictly residual shake without fighting OIS.
            // Runs on exact consecutive frame pairs at ~1/4 cadence (and skips when recording
            // queue is backed up) so optical flow never lags camera motion or blocks encoding.
            if (frameStab.enabled && frameStab.oisActive && !frameStab.hasOisTelemetry &&
                (drawPreviewThis || encodeThis) && !captureStillThis) {
                const bool allowOisCpu = !((encodeThis || dngThis) && ringDepth > 2);
                const int slotMod = static_cast<int>(frameIdx & 3);
                if (allowOisCpu && slotMod == 0) {
                    extractLumaProxy(data, g_src, effBlack, effWhite, g_prevStabProxy);
                    g_hasPrevStabProxy = true;
                    prevOisPrimeIdx = frameIdx;
                } else if (allowOisCpu && slotMod == 1 && g_hasPrevStabProxy &&
                           (frameIdx == prevOisPrimeIdx + 1)) {
                    const float gyroMag = std::hypot(frameStab.frameGyroDu, frameStab.frameGyroDv);
                    if (gyroMag >= 0.0025f && gyroMag <= 0.08f) {
                        float curProxy[kProxyW * kProxyH];
                        extractLumaProxy(data, g_src, effBlack, effWhite, curProxy);
                        float obsDu = 0.0f, obsDv = 0.0f, normSad = 1.0f;
                        estimateTranslationUv(g_prevStabProxy, curProxy, obsDu, obsDv, normSad);
                        if (normSad < 0.14f) {
                            const float proj = (obsDu * frameStab.frameGyroDu +
                                                obsDv * frameStab.frameGyroDv) /
                                               (gyroMag * gyroMag);
                            const float targetGain = std::clamp(proj, 0.08f, 1.0f);
                            const float alpha = (targetGain > g_oisResidualGain) ? 0.25f : 0.12f;
                            g_oisResidualGain = std::clamp(
                                g_oisResidualGain + (targetGain - g_oisResidualGain) * alpha,
                                0.08f, 1.0f);
                        }
                    }
                    g_hasPrevStabProxy = false;
                } else if (!allowOisCpu) {
                    g_hasPrevStabProxy = false;
                }

                // Scale translational shift by estimated residual gain (keeping 100% roll untouched).
                float meanU = 0.0f, meanV = 0.0f;
                for (int r = 0; r < kStabMeshRows; ++r) {
                    meanU += frameStab.rowParams[r * 4 + 0];
                    meanV += frameStab.rowParams[r * 4 + 1];
                }
                meanU /= float(kStabMeshRows);
                meanV /= float(kStabMeshRows);
                const float skewGain = std::clamp(g_oisResidualGain * 1.15f + 0.15f, 0.25f, 1.0f);
                for (int r = 0; r < kStabMeshRows; ++r) {
                    const float du = frameStab.rowParams[r * 4 + 0] - meanU;
                    const float dv = frameStab.rowParams[r * 4 + 1] - meanV;
                    frameStab.rowParams[r * 4 + 0] = meanU * g_oisResidualGain + du * skewGain;
                    frameStab.rowParams[r * 4 + 1] = meanV * g_oisResidualGain + dv * skewGain;
                }
            } else if (!frameStab.enabled || captureStillThis) {
                g_hasPrevStabProxy = false;
                if (!frameStab.enabled) g_oisResidualGain = 0.32f;
            }
            look.stabMesh = frameStab;

            if (drawPreviewThis && g_gl.drawPreview(look)) {
                lastPreviewDrawTime = now;
            }
            if (captureStillThis) {
                std::vector<uint8_t> rgba;
                int sw = 0, sh = 0;
                bool ok = false;
                std::vector<uint8_t> rawCopy;

                const size_t frameBytes = (g_src.format == RingBuffer::FORMAT_YUV420)
                    ? (static_cast<size_t>(g_src.w) * static_cast<size_t>(g_src.h) * 3 / 2)
                    : (static_cast<size_t>(g_src.w) * static_cast<size_t>(g_src.h) * 2);

                if (stillBurstFrames > 1 && frameBytes > 0 && !encodeThis && !dngThis) {
                    std::vector<BurstFrameItem> burst;
                    burst.reserve(static_cast<size_t>(stillBurstFrames));
                    const auto tStart = std::chrono::steady_clock::now();

                    // Frame 0 (already popped)
                    {
                        BurstFrameItem item;
                        item.bytes.resize(frameBytes);
                        memcpy(item.bytes.data(), data, frameBytes);
                        item.ts = ts;
                        item.shake = lookupFrameShake(ts);
                        extractLumaProxy(item.bytes.data(), g_src, effBlack, effWhite, item.proxy);
                        item.sharpness = computeLaplacianSharpness(item.proxy);
                        burst.push_back(std::move(item));
                    }
                    // Release slot 0 before popping subsequent burst frames so the ring never stalls.
                    g_ring.popDone();
                    poppedCurrentDone = true;

                    while (static_cast<int>(burst.size()) < stillBurstFrames &&
                           g_running.load(std::memory_order_acquire)) {
                        const auto elapsedMs = std::chrono::duration_cast<std::chrono::milliseconds>(
                            std::chrono::steady_clock::now() - tStart).count();
                        if (elapsedMs >= 550) break;
                        const int waitMs = std::min(120, static_cast<int>(550 - elapsedMs));
                        uint8_t* bData = nullptr;
                        int64_t bTs = 0;
                        if (!g_ring.pop(&bData, &bTs, waitMs)) break;
                        BurstFrameItem item;
                        item.bytes.resize(frameBytes);
                        memcpy(item.bytes.data(), bData, frameBytes);
                        g_ring.popDone();
                        item.ts = bTs;
                        item.shake = lookupFrameShake(bTs);
                        extractLumaProxy(item.bytes.data(), g_src, effBlack, effWhite, item.proxy);
                        item.sharpness = computeLaplacianSharpness(item.proxy);
                        burst.push_back(std::move(item));
                    }

                    const int anchorIdx = selectLuckyBurstAnchor(burst);
                    const auto& anchor = burst[anchorIdx];
                    if (stillWantRaw && g_src.format == RingBuffer::FORMAT_RAW16) {
                        rawCopy = anchor.bytes;
                    }

                    if (stillEnableHdrStack && burst.size() >= 2) {
                        g_gl.uploadFrame(anchor.bytes.data());
                        bool stackOk = g_gl.beginBurstStack(look);
                        int mergedCount = 1;
                        if (stackOk) {
                            for (size_t i = 0; i < burst.size(); ++i) {
                                if (static_cast<int>(i) == anchorIdx) continue;
                                float dxUv = 0.f, dyUv = 0.f, normSad = 1.f;
                                estimateTranslationUv(anchor.proxy, burst[i].proxy, dxUv, dyUv, normSad);
                                if (normSad < 0.22f) {
                                    g_gl.uploadFrame(burst[i].bytes.data());
                                    if (g_gl.accumulateBurstFrame(look, dxUv, dyUv)) {
                                        ++mergedCount;
                                    }
                                }
                            }
                            ok = g_gl.finalizeBurstStill(look, stillCrop, rgba, sw, sh);
                            LOGI("Burst HDR still: collected=%zu anchor=%d merged=%d ok=%d",
                                 burst.size(), anchorIdx, mergedCount, ok ? 1 : 0);
                        }
                        if (!ok) {
                            g_gl.uploadFrame(anchor.bytes.data());
                            ok = g_gl.captureStill(look, stillCrop, rgba, sw, sh);
                        }
                    } else {
                        g_gl.uploadFrame(anchor.bytes.data());
                        ok = g_gl.captureStill(look, stillCrop, rgba, sw, sh);
                        LOGI("Lucky-frame still: collected=%zu anchor=%d shake=%.3f ok=%d",
                             burst.size(), anchorIdx, anchor.shake, ok ? 1 : 0);
                    }
                } else {
                    ok = g_gl.captureStill(look, stillCrop, rgba, sw, sh);
                    if (ok && stillWantRaw && g_src.format == RingBuffer::FORMAT_RAW16 &&
                        g_src.w > 0 && g_src.h > 0) {
                        rawCopy.resize(frameBytes);
                        memcpy(rawCopy.data(), data, frameBytes);
                    }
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
        if (!poppedCurrentDone) {
            const int wfStride = (encodeThis || dngThis) ? 6 : 3;
            if (g_wfEnabled.load(std::memory_order_relaxed) && (frameIdx % wfStride == 0)) {
                computeWaveform(data, g_src);
            }
            g_ring.popDone();
        }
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
    StabMeshData localStab;
    {
        std::lock_guard<std::mutex> l(g_stagedStabM);
        localStab = g_stagedStabMesh;
    }
    return g_ring.push(src, rowStrideBytes, timestampNs, &localStab) ? JNI_TRUE : JNI_FALSE;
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
    StabMeshData localStab;
    {
        std::lock_guard<std::mutex> l(g_stagedStabM);
        localStab = g_stagedStabMesh;
    }
    return g_ring.pushYuv(ySrc, yRowStride, yPixelStride, static_cast<size_t>(yCap),
                          uSrc, uRowStride, uPixelStride, static_cast<size_t>(uCap),
                          vSrc, vRowStride, vPixelStride, static_cast<size_t>(vCap),
                          timestampNs, &localStab)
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
Java_com_cinemacamera_camera_NativePipeline_setNoiseProfile(JNIEnv*, jobject,
                                                            jfloat shotNoise,
                                                            jfloat readNoise,
                                                            jfloat lumaStrength,
                                                            jfloat chromaStrength,
                                                            jfloat temporalMaxAlpha,
                                                            jfloat rawPreDenoise) {
    std::lock_guard<std::mutex> l(g_lookM);
    auto safeClamp = [](float v, float lo, float hi) -> float {
        return std::isfinite(v) ? std::clamp(v, lo, hi) : lo;
    };
    g_look.noiseShotS = safeClamp(shotNoise, 1e-7f, 0.25f);
    g_look.noiseReadO = safeClamp(readNoise, 0.0f, 0.05f);
    g_look.lumaDenoise = safeClamp(lumaStrength, 0.0f, 1.0f);
    g_look.chromaDenoise = safeClamp(chromaStrength, 0.0f, 1.0f);
    const float nextTemp = safeClamp(temporalMaxAlpha, 0.0f, 0.85f);
    if (nextTemp <= 0.001f && g_look.temporalMaxAlpha > 0.001f) {
        g_temporalResetPending = true;
    }
    g_look.temporalMaxAlpha = nextTemp;
    g_look.rawPreDenoise = safeClamp(rawPreDenoise, 0.0f, 1.0f);
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setFrameMotionDelta(JNIEnv*, jobject,
                                                                jfloat deltaU,
                                                                jfloat deltaV,
                                                                jboolean resetTemporal) {
    std::lock_guard<std::mutex> l(g_lookM);
    g_look.frameDeltaU = std::isfinite(deltaU) ? std::clamp(deltaU, -0.12f, 0.12f) : 0.0f;
    g_look.frameDeltaV = std::isfinite(deltaV) ? std::clamp(deltaV, -0.12f, 0.12f) : 0.0f;
    if (resetTemporal == JNI_TRUE) {
        g_temporalResetPending = true;
    }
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
Java_com_cinemacamera_camera_NativePipeline_setStabilizationTransform(
        JNIEnv*, jobject, jfloat shiftX, jfloat shiftY, jfloat rollRad, jfloat cropScale) {
    std::lock_guard<std::mutex> l(g_lookM);
    if (cropScale <= 1.001f) {
        g_look.stabShiftX = 0.0f;
        g_look.stabShiftY = 0.0f;
        g_look.stabRollRad = 0.0f;
        g_look.stabCropScale = 1.0f;
    } else {
        g_look.stabShiftX = std::clamp(shiftX, -0.15f, 0.15f);
        g_look.stabShiftY = std::clamp(shiftY, -0.15f, 0.15f);
        g_look.stabRollRad = std::clamp(rollRad, -0.15f, 0.15f);
        g_look.stabCropScale = std::clamp(cropScale, 1.0f, 1.35f);
    }
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setFrameStabilizationMesh(
        JNIEnv* env, jobject, jfloatArray rowParams, jfloat cropScale, jfloat sensorAspect,
        jboolean enabled, jboolean oisActive, jboolean hasOisTelemetry,
        jfloat frameGyroDu, jfloat frameGyroDv) {
    StabMeshData mesh;
    const bool active = (enabled == JNI_TRUE) && std::isfinite(cropScale) && cropScale > 1.001f;
    mesh.enabled = active;
    mesh.cropScale = active ? std::clamp(cropScale, 1.0f, 1.35f) : 1.0f;
    mesh.sensorAspect = std::isfinite(sensorAspect) ? std::clamp(sensorAspect, 0.5f, 3.0f) : (4.0f / 3.0f);
    mesh.oisActive = (oisActive == JNI_TRUE);
    mesh.hasOisTelemetry = (hasOisTelemetry == JNI_TRUE);
    mesh.frameGyroDu = std::isfinite(frameGyroDu) ? std::clamp(frameGyroDu, -0.15f, 0.15f) : 0.0f;
    mesh.frameGyroDv = std::isfinite(frameGyroDv) ? std::clamp(frameGyroDv, -0.15f, 0.15f) : 0.0f;

    if (active && rowParams != nullptr && env->GetArrayLength(rowParams) >= kStabMeshRows * 4) {
        jfloat* buf = env->GetFloatArrayElements(rowParams, nullptr);
        if (buf != nullptr) {
            for (int r = 0; r < kStabMeshRows; ++r) {
                const int b = r * 4;
                const float su = std::isfinite(buf[b + 0]) ? std::clamp(buf[b + 0], -0.20f, 0.20f) : 0.0f;
                const float sv = std::isfinite(buf[b + 1]) ? std::clamp(buf[b + 1], -0.20f, 0.20f) : 0.0f;
                const float rr = std::isfinite(buf[b + 2]) ? std::clamp(buf[b + 2], -0.18f, 0.18f) : 0.0f;
                const float cs = std::isfinite(buf[b + 3]) ? std::clamp(buf[b + 3], 1.0f, 1.35f) : mesh.cropScale;
                mesh.rowParams[b + 0] = su;
                mesh.rowParams[b + 1] = sv;
                mesh.rowParams[b + 2] = rr;
                mesh.rowParams[b + 3] = cs;
            }
            env->ReleaseFloatArrayElements(rowParams, buf, JNI_ABORT);
        }
    }

    std::lock_guard<std::mutex> l(g_stagedStabM);
    g_stagedStabMesh = mesh;
}

JNIEXPORT void JNICALL
Java_com_cinemacamera_camera_NativePipeline_setLatestFrameShake(
        JNIEnv*, jobject, jlong timestampNs, jfloat shakeRadPerSec) {
    std::lock_guard<std::mutex> l(g_shakeM);
    const float safeShake = std::isfinite(shakeRadPerSec) ? std::max(0.0f, shakeRadPerSec) : 0.0f;
    g_shakeRing[g_shakeHead] = FrameShakeEntry{timestampNs, safeShake};
    g_shakeHead = (g_shakeHead + 1) % kShakeRingSize;
    g_lastKnownShake = safeShake;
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
        jint dngOrientationTag, jint burstFrames, jboolean enableHdrStack) {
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
        g_stillBurstFrames = std::clamp(static_cast<int>(burstFrames), 1, 6);
        g_stillEnableHdrStack = (enableHdrStack == JNI_TRUE);
        g_stillCv.wait_for(l, std::chrono::milliseconds(3500), [] {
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
