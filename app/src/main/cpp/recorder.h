// Records the app's final stereo mix to a 16-bit WAV file.
// The audio callback only copies frames into a lock-free ring; a writer thread does the disk I/O.
#pragma once
#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <string>
#include <thread>
#include <vector>

class Recorder {
public:
    Recorder() : ring_((size_t)kRing * 2, 0.f) {}
    ~Recorder() { stop(); }

    bool start(const std::string& path, int sampleRate, bool includeMetro) {
        stop();
        FILE* f = std::fopen(path.c_str(), "wb");
        if (!f) return false;
        f_ = f;
        sr_ = sampleRate;
        writeHeader(0);
        head_.store(0);
        tail_.store(0);
        written_.store(0);
        overruns_.store(0);
        includeMetro_.store(includeMetro);
        stopFlag_.store(false);
        active_.store(true, std::memory_order_release);
        thread_ = std::thread([this]() { loop(); });
        return true;
    }

    /** Stops, flushes and finalises the file. Returns the number of frames recorded. */
    int64_t stop() {
        if (!active_.load() && !thread_.joinable()) return written_.load();
        active_.store(false, std::memory_order_release);
        stopFlag_.store(true);
        if (thread_.joinable()) thread_.join();
        if (f_) {
            writeHeader(written_.load());
            std::fclose(f_);
            f_ = nullptr;
        }
        return written_.load();
    }

    bool isActive() const { return active_.load(std::memory_order_acquire); }
    bool includeMetro() const { return includeMetro_.load(std::memory_order_relaxed); }
    int64_t frames() const { return written_.load(); }
    uint32_t overruns() const { return overruns_.load(); }

    /** Audio thread: copy n stereo frames (clamped) into the ring. */
    void push(const float* in, int n) {
        uint32_t h = head_.load(std::memory_order_relaxed);
        uint32_t t = tail_.load(std::memory_order_acquire);
        for (int i = 0; i < n; i++) {
            if (h - t >= (uint32_t)kRing) { overruns_.fetch_add(1, std::memory_order_relaxed); break; }
            size_t idx = (size_t)(h & (kRing - 1)) * 2;
            float l = in[2 * i], r = in[2 * i + 1];
            ring_[idx] = l > 1.f ? 1.f : (l < -1.f ? -1.f : l);
            ring_[idx + 1] = r > 1.f ? 1.f : (r < -1.f ? -1.f : r);
            h++;
        }
        head_.store(h, std::memory_order_release);
    }

private:
    static constexpr int kRing = 1 << 17;  // frames (about 2.7 s at 48 kHz)

    void drain() {
        int16_t buf[4096 * 2];
        for (;;) {
            uint32_t h = head_.load(std::memory_order_acquire);
            uint32_t t = tail_.load(std::memory_order_relaxed);
            uint32_t avail = h - t;
            if (avail == 0) break;
            uint32_t n = std::min<uint32_t>(avail, 4096);
            for (uint32_t i = 0; i < n; i++) {
                size_t idx = (size_t)((t + i) & (kRing - 1)) * 2;
                buf[2 * i] = (int16_t)(ring_[idx] * 32767.f);
                buf[2 * i + 1] = (int16_t)(ring_[idx + 1] * 32767.f);
            }
            if (f_) std::fwrite(buf, sizeof(int16_t) * 2, n, f_);
            written_.fetch_add(n);
            tail_.store(t + n, std::memory_order_release);
        }
    }

    void loop() {
        while (!stopFlag_.load()) {
            drain();
            std::this_thread::sleep_for(std::chrono::milliseconds(25));
        }
        drain();
    }

    void writeHeader(int64_t frames) {
        if (!f_) return;
        std::fseek(f_, 0, SEEK_SET);
        uint32_t dataBytes = (uint32_t)(frames * 4);
        uint32_t riffSize = 36 + dataBytes;
        uint16_t fmt = 1, ch = 2, bits = 16, align = 4;
        uint32_t rate = (uint32_t)sr_, byteRate = (uint32_t)sr_ * 4, fmtLen = 16;
        std::fwrite("RIFF", 1, 4, f_); std::fwrite(&riffSize, 4, 1, f_);
        std::fwrite("WAVEfmt ", 1, 8, f_); std::fwrite(&fmtLen, 4, 1, f_);
        std::fwrite(&fmt, 2, 1, f_); std::fwrite(&ch, 2, 1, f_);
        std::fwrite(&rate, 4, 1, f_); std::fwrite(&byteRate, 4, 1, f_);
        std::fwrite(&align, 2, 1, f_); std::fwrite(&bits, 2, 1, f_);
        std::fwrite("data", 1, 4, f_); std::fwrite(&dataBytes, 4, 1, f_);
        std::fseek(f_, 0, SEEK_END);
    }

    std::vector<float> ring_;
    std::atomic<uint32_t> head_{0}, tail_{0};
    std::atomic<bool> active_{false}, stopFlag_{false}, includeMetro_{false};
    std::atomic<int64_t> written_{0};
    std::atomic<uint32_t> overruns_{0};
    std::thread thread_;
    FILE* f_ = nullptr;
    int sr_ = 48000;
};
