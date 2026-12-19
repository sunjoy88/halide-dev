#pragma once

#include <atomic>
#include <condition_variable>
#include <cstdint>
#include <memory>
#include <mutex>
#include <vector>

static constexpr int kStabMeshRows = 17;

// Frame-locked 17-row rolling-shutter stabilization mesh attached atomically to each RingBuffer slot.
struct StabMeshData {
    float rowParams[kStabMeshRows * 4]; // [shiftU, shiftV, rollRad, cropScale] per sensor row slice
    float cropScale = 1.0f;
    float sensorAspect = 4.0f / 3.0f;
    bool enabled = false;
    bool oisActive = false;
    bool hasOisTelemetry = false;
    float frameGyroDu = 0.0f;
    float frameGyroDv = 0.0f;

    StabMeshData() {
        for (int i = 0; i < kStabMeshRows; ++i) {
            rowParams[i * 4 + 0] = 0.0f;
            rowParams[i * 4 + 1] = 0.0f;
            rowParams[i * 4 + 2] = 0.0f;
            rowParams[i * 4 + 3] = 1.0f;
        }
    }
};

// Preallocated SPSC ring of camera frames (RAW16 Bayer or tightly packed I420 YUV420).
// Producer = camera ImageReader thread (memcpy out of HAL buffer, never blocks).
// Consumer = GL/encoder thread. All slot memory is native heap — invisible to the JVM GC.
class RingBuffer {
public:
    static constexpr int FORMAT_RAW16 = 0;
    static constexpr int FORMAT_YUV420 = 1;

    bool init(int width, int height, int slots, int format = FORMAT_RAW16);
    void clear();
    void free();

    // Copies one RAW16 frame in. Returns false (and counts a drop) when full.
    bool push(const uint8_t* src, int rowStrideBytes, int64_t timestampNs,
              const StabMeshData* stab = nullptr);

    // Packs one YUV_420_888 frame into contiguous I420 (Y + U + V) in the ring.
    bool pushYuv(const uint8_t* ySrc, int yRowStride, int yPixelStride, size_t yCap,
                 const uint8_t* uSrc, int uRowStride, int uPixelStride, size_t uCap,
                 const uint8_t* vSrc, int vRowStride, int vPixelStride, size_t vCap,
                 int64_t timestampNs,
                 const StabMeshData* stab = nullptr);

    // Blocks up to timeoutMs for a frame. Caller must popDone() after use.
    bool pop(uint8_t** data, int64_t* timestampNs, int timeoutMs,
             StabMeshData* outStab = nullptr);
    // Same as pop(), but discards older queued frames so live preview stays at the newest frame.
    bool popLatest(uint8_t** data, int64_t* timestampNs, int timeoutMs,
                   StabMeshData* outStab = nullptr);
    void popDone();
    void wake();

    int count();
    int64_t dropped() const { return dropped_.load(std::memory_order_relaxed); }

private:
    int width_ = 0, height_ = 0, slots_ = 0;
    int format_ = FORMAT_RAW16;
    size_t frameBytes_ = 0;
    uint64_t gen_ = 0;
    uint64_t poppedGen_ = 0;
    std::vector<std::shared_ptr<uint8_t>> buf_;
    std::shared_ptr<uint8_t> poppedBuf_;
    std::vector<int64_t> ts_;
    std::vector<StabMeshData> stab_;
    int head_ = 0, tail_ = 0, count_ = 0;
    std::mutex m_;
    std::condition_variable cv_;
    std::atomic<int64_t> dropped_{0};
};
