#include "ring_buffer.h"

#include <chrono>
#include <cstring>

#include "log_util.h"

namespace {

bool copyPlane(uint8_t* dst, int planeW, int planeH,
               const uint8_t* src, int rowStride, int pixelStride, size_t srcCap) {
    if (!dst || !src || planeW <= 0 || planeH <= 0 || rowStride <= 0 || pixelStride <= 0) {
        return false;
    }
    const size_t minLastIdx = static_cast<size_t>(planeH - 1) * static_cast<size_t>(rowStride) +
                              static_cast<size_t>(planeW - 1) * static_cast<size_t>(pixelStride);
    if (minLastIdx >= srcCap) {
        return false;
    }
    if (pixelStride == 1) {
        if (rowStride == planeW) {
            memcpy(dst, src, static_cast<size_t>(planeW) * static_cast<size_t>(planeH));
        } else {
            for (int y = 0; y < planeH; ++y) {
                memcpy(dst + static_cast<size_t>(y) * static_cast<size_t>(planeW),
                       src + static_cast<size_t>(y) * static_cast<size_t>(rowStride),
                       static_cast<size_t>(planeW));
            }
        }
        return true;
    }
    for (int y = 0; y < planeH; ++y) {
        const uint8_t* srcRow = src + static_cast<size_t>(y) * static_cast<size_t>(rowStride);
        uint8_t* dstRow = dst + static_cast<size_t>(y) * static_cast<size_t>(planeW);
        for (int x = 0; x < planeW; ++x) {
            dstRow[x] = srcRow[static_cast<size_t>(x) * static_cast<size_t>(pixelStride)];
        }
    }
    return true;
}

}  // namespace

bool RingBuffer::init(int width, int height, int slots, int format) {
    if (width <= 0 || height <= 0 || slots <= 0) {
        free();
        return false;
    }
    if (format == FORMAT_YUV420 && ((width & 1) != 0 || (height & 1) != 0 || width < 2 || height < 2)) {
        LOGE("RingBuffer: YUV420 requires even dimensions >= 2x2 (got %dx%d)", width, height);
        free();
        return false;
    }
    {
        std::lock_guard<std::mutex> l(m_);
        if (width_ == width && height_ == height && slots_ == slots && format_ == format &&
            static_cast<int>(buf_.size()) == slots) {
            head_ = tail_ = count_ = 0;
            gen_++;
            dropped_.store(0);
            return true;
        }
    }

    const size_t newFrameBytes = (format == FORMAT_YUV420)
        ? (static_cast<size_t>(width) * static_cast<size_t>(height) +
           2 * static_cast<size_t>(width / 2) * static_cast<size_t>(height / 2))
        : (static_cast<size_t>(width) * static_cast<size_t>(height) * 2);

    std::vector<std::shared_ptr<uint8_t>> newBuf(slots);
    for (int i = 0; i < slots; i++) {
        uint8_t* raw = new (std::nothrow) uint8_t[newFrameBytes];
        if (!raw) {
            LOGE("RingBuffer: OOM at slot %d (%zu bytes each)", i, newFrameBytes);
            free();
            return false;
        }
        newBuf[i] = std::shared_ptr<uint8_t>(raw, std::default_delete<uint8_t[]>());
    }

    {
        std::lock_guard<std::mutex> l(m_);
        width_ = width;
        height_ = height;
        slots_ = slots;
        format_ = format;
        frameBytes_ = newFrameBytes;
        buf_ = std::move(newBuf);
        ts_.assign(slots, 0);
        stab_.assign(slots, StabMeshData{});
        head_ = tail_ = count_ = 0;
        gen_++;
        dropped_.store(0);
    }
    LOGI("RingBuffer: fmt=%d %dx%d %d slots x %.1f MB",
         format, width, height, slots, newFrameBytes / (1024.0 * 1024.0));
    return true;
}

void RingBuffer::clear() {
    std::lock_guard<std::mutex> l(m_);
    head_ = tail_ = count_ = 0;
    gen_++;
    dropped_.store(0);
}

void RingBuffer::free() {
    std::lock_guard<std::mutex> l(m_);
    buf_.clear();
    poppedBuf_.reset();
    ts_.clear();
    stab_.clear();
    head_ = tail_ = count_ = 0;
    slots_ = 0;
    width_ = 0;
    height_ = 0;
    format_ = FORMAT_RAW16;
    frameBytes_ = 0;
    gen_++;
}

bool RingBuffer::push(const uint8_t* src, int rowStrideBytes, int64_t timestampNs,
                      const StabMeshData* stab) {
    if (!src) return false;
    int slot = 0;
    int localW = 0;
    int localH = 0;
    size_t localFrameBytes = 0;
    uint64_t localGen = 0;
    std::shared_ptr<uint8_t> slotBuf;
    {
        std::lock_guard<std::mutex> l(m_);
        if (slots_ == 0 || buf_.empty() || format_ != FORMAT_RAW16) return false;
        if (count_ == slots_) {
            dropped_.fetch_add(1, std::memory_order_relaxed);
            return false;
        }
        slot = head_;
        slotBuf = buf_[slot];
        localW = width_;
        localH = height_;
        localFrameBytes = frameBytes_;
        localGen = gen_;
    }
    if (!slotBuf) return false;
    uint8_t* dst = slotBuf.get();
    const int rowBytes = localW * 2;
    if (rowStrideBytes == rowBytes) {
        memcpy(dst, src, localFrameBytes);
    } else if (rowStrideBytes > rowBytes) {
        for (int y = 0; y < localH; y++) {
            memcpy(dst + static_cast<size_t>(y) * rowBytes,
                   src + static_cast<size_t>(y) * rowStrideBytes, rowBytes);
        }
    } else {
        return false;
    }
    {
        std::lock_guard<std::mutex> l(m_);
        if (localGen != gen_ || slots_ == 0 || count_ >= slots_) {
            return false;
        }
        ts_[slot] = timestampNs;
        stab_[slot] = stab ? *stab : StabMeshData{};
        head_ = (head_ + 1) % slots_;
        count_++;
    }
    cv_.notify_one();
    return true;
}

bool RingBuffer::pushYuv(const uint8_t* ySrc, int yRowStride, int yPixelStride, size_t yCap,
                         const uint8_t* uSrc, int uRowStride, int uPixelStride, size_t uCap,
                         const uint8_t* vSrc, int vRowStride, int vPixelStride, size_t vCap,
                         int64_t timestampNs,
                         const StabMeshData* stab) {
    if (!ySrc || !uSrc || !vSrc) return false;
    int slot = 0;
    int localW = 0;
    int localH = 0;
    uint64_t localGen = 0;
    std::shared_ptr<uint8_t> slotBuf;
    {
        std::lock_guard<std::mutex> l(m_);
        if (slots_ == 0 || buf_.empty() || format_ != FORMAT_YUV420) return false;
        if (count_ == slots_) {
            dropped_.fetch_add(1, std::memory_order_relaxed);
            return false;
        }
        slot = head_;
        slotBuf = buf_[slot];
        localW = width_;
        localH = height_;
        localGen = gen_;
    }
    if (!slotBuf || (localW & 1) != 0 || (localH & 1) != 0) return false;

    const int cw = localW / 2;
    const int ch = localH / 2;
    const size_t yBytes = static_cast<size_t>(localW) * static_cast<size_t>(localH);
    const size_t uvBytes = static_cast<size_t>(cw) * static_cast<size_t>(ch);
    uint8_t* dstY = slotBuf.get();
    uint8_t* dstU = dstY + yBytes;
    uint8_t* dstV = dstU + uvBytes;

    if (!copyPlane(dstY, localW, localH, ySrc, yRowStride, yPixelStride, yCap) ||
        !copyPlane(dstU, cw, ch, uSrc, uRowStride, uPixelStride, uCap) ||
        !copyPlane(dstV, cw, ch, vSrc, vRowStride, vPixelStride, vCap)) {
        return false;
    }

    {
        std::lock_guard<std::mutex> l(m_);
        if (localGen != gen_ || slots_ == 0 || count_ >= slots_) {
            return false;
        }
        ts_[slot] = timestampNs;
        stab_[slot] = stab ? *stab : StabMeshData{};
        head_ = (head_ + 1) % slots_;
        count_++;
    }
    cv_.notify_one();
    return true;
}

bool RingBuffer::pop(uint8_t** data, int64_t* timestampNs, int timeoutMs,
                     StabMeshData* outStab) {
    std::unique_lock<std::mutex> l(m_);
    if (!cv_.wait_for(l, std::chrono::milliseconds(timeoutMs), [this] { return count_ > 0; })) {
        return false;
    }
    if (slots_ == 0 || buf_.empty()) return false;
    poppedBuf_ = buf_[tail_];
    poppedGen_ = gen_;
    *data = poppedBuf_.get();
    *timestampNs = ts_[tail_];
    if (outStab) {
        *outStab = (tail_ < static_cast<int>(stab_.size())) ? stab_[tail_] : StabMeshData{};
    }
    return *data != nullptr;
}

bool RingBuffer::popLatest(uint8_t** data, int64_t* timestampNs, int timeoutMs,
                           StabMeshData* outStab) {
    std::unique_lock<std::mutex> l(m_);
    if (!cv_.wait_for(l, std::chrono::milliseconds(timeoutMs), [this] { return count_ > 0; })) {
        return false;
    }
    if (slots_ == 0 || buf_.empty()) return false;
    if (count_ > 1) {
        const int skip = count_ - 1;
        tail_ = (tail_ + skip) % slots_;
        count_ = 1;
    }
    poppedBuf_ = buf_[tail_];
    poppedGen_ = gen_;
    *data = poppedBuf_.get();
    *timestampNs = ts_[tail_];
    if (outStab) {
        *outStab = (tail_ < static_cast<int>(stab_.size())) ? stab_[tail_] : StabMeshData{};
    }
    return *data != nullptr;
}

void RingBuffer::popDone() {
    std::lock_guard<std::mutex> l(m_);
    poppedBuf_.reset();
    if (poppedGen_ == gen_ && slots_ > 0 && count_ > 0) {
        tail_ = (tail_ + 1) % slots_;
        count_--;
    }
}

void RingBuffer::wake() { cv_.notify_all(); }

int RingBuffer::count() {
    std::lock_guard<std::mutex> l(m_);
    return count_;
}
