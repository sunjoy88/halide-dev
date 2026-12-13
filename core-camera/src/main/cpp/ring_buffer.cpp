#include "ring_buffer.h"

#include <chrono>
#include <cstring>

#include "log_util.h"

bool RingBuffer::init(int width, int height, int slots) {
    if (width <= 0 || height <= 0 || slots <= 0) {
        free();
        return false;
    }
    {
        std::lock_guard<std::mutex> l(m_);
        if (width_ == width && height_ == height && slots_ == slots &&
            static_cast<int>(buf_.size()) == slots) {
            head_ = tail_ = count_ = 0;
            gen_++;
            dropped_.store(0);
            return true;
        }
    }

    const size_t newFrameBytes = static_cast<size_t>(width) * static_cast<size_t>(height) * 2;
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
        frameBytes_ = newFrameBytes;
        buf_ = std::move(newBuf);
        ts_.assign(slots, 0);
        head_ = tail_ = count_ = 0;
        gen_++;
        dropped_.store(0);
    }
    LOGI("RingBuffer: %d slots x %zu MB", slots, newFrameBytes / (1024 * 1024));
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
    head_ = tail_ = count_ = 0;
    slots_ = 0;
    width_ = 0;
    height_ = 0;
    frameBytes_ = 0;
    gen_++;
}

bool RingBuffer::push(const uint8_t* src, int rowStrideBytes, int64_t timestampNs) {
    if (!src) return false;
    int slot = 0;
    int localW = 0;
    int localH = 0;
    size_t localFrameBytes = 0;
    uint64_t localGen = 0;
    std::shared_ptr<uint8_t> slotBuf;
    {
        std::lock_guard<std::mutex> l(m_);
        if (slots_ == 0 || buf_.empty()) return false;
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
        head_ = (head_ + 1) % slots_;
        count_++;
    }
    cv_.notify_one();
    return true;
}

bool RingBuffer::pop(uint8_t** data, int64_t* timestampNs, int timeoutMs) {
    std::unique_lock<std::mutex> l(m_);
    if (!cv_.wait_for(l, std::chrono::milliseconds(timeoutMs), [this] { return count_ > 0; })) {
        return false;
    }
    if (slots_ == 0 || buf_.empty()) return false;
    poppedBuf_ = buf_[tail_];
    poppedGen_ = gen_;
    *data = poppedBuf_.get();
    *timestampNs = ts_[tail_];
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
