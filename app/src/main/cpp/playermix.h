// Stem / loop player mixer with live tempo change that preserves pitch (WSOLA time-stretch).
// All tracks share ONE schedule of grains and ONE alignment offset, so stems stay in sync with each other.
#pragma once
#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <memory>
#include <mutex>
#include <vector>

struct Track {
    int id = 0;
    std::vector<int16_t> pcm;  // interleaved stereo
    int64_t frames = 0;
    int srcRate = 44100;
    std::atomic<float> volume{1.f};
    std::atomic<bool> muted{false};
    std::atomic<bool> loop{true};
    float curGain = 1.f;
};

class PlayerMixer {
public:
    static constexpr int kHs = 1024;     // synthesis hop (output frames)
    static constexpr int kW = 2048;      // grain length (50% overlap)
    static constexpr int kDelta = 400;   // alignment search range (+/- frames)
    static constexpr int kDec = 2;       // search decimation

    PlayerMixer()
        : ola_(2 * kW, 0.f), ready_(2 * kHs, 0.f), grain_(2 * kW, 0.f), win_(kW),
          refT_(kHs / kDec + 1), refR_((kHs + 2 * kDelta) / kDec + 2) {
        for (int j = 0; j < kW; j++) win_[j] = 0.5f - 0.5f * std::cos(6.2831853f * (float)j / (float)kW);
        act_.reserve(64);
    }

    /** Jump to a song position (frames at the output rate) and drop any pending audio. */
    void reset(double songFrames) {
        ana_ = songFrames < 0 ? 0 : songFrames;
        havePrev_ = false;
        readyPos_ = kHs;
        std::fill(ola_.begin(), ola_.end(), 0.f);
        pos_ = (int64_t)ana_;
    }

    int64_t positionFrames() const { return pos_; }

    // ---- live jumps (thread-safe; may be called from any thread) ----
    /** Jump to targetFrames at the next multiple of quantFrames on the grid (offsetFrames = first downbeat).
     *  quantFrames == 0: as soon as possible. quantFrames < 0: when the current section ends. */
    void requestJump(double targetFrames, double quantFrames, double offsetFrames) {
        jumpTarget_.store(targetFrames);
        jumpQuant_.store(quantFrames);
        jumpOffset_.store(offsetFrames);
        jumpPending_.store(true, std::memory_order_release);
    }
    void cancelJump() { jumpPending_.store(false); }
    bool jumpPending() const { return jumpPending_.load(std::memory_order_acquire); }

    /** Section table (frames at the output rate). actions: 0 loop, 1 next, 2 stop, 3 play x2 then next, 4 play x4 then next. */
    void setSections(const std::vector<double>& starts, const std::vector<int>& actions, double endFrames, bool enabled) {
        std::lock_guard<std::mutex> lk(secMutex_);
        pStarts_ = starts; pActions_ = actions; pEnd_ = endFrames; pOn_ = enabled;
        secVersion_.fetch_add(1);
    }

    /** Where playback should rewind to after it stopped by itself (0, or the start of a "stop" section). */
    double takeRewind() { double r = rewind_; rewind_ = 0.0; return r; }

    /** Adds n stereo frames to out. Returns false once the song has finished (nothing left to play). */
    bool render(const std::vector<std::shared_ptr<Track>>& tracks, float* out, int n, int outRate, float tempo, float gain) {
        int produced = 0;
        while (produced < n) {
            if (readyPos_ >= kHs) {
                if (!produceHop(tracks, outRate, tempo, gain)) return false;
            }
            int take = std::min(n - produced, kHs - readyPos_);
            const float* src = ready_.data() + 2 * (size_t)readyPos_;
            float* dst = out + 2 * (size_t)produced;
            for (int i = 0; i < 2 * take; i++) dst[i] += src[i];
            readyPos_ += take;
            produced += take;
        }
        return true;
    }

private:
    struct Act {
        const Track* t;
        float g;
        double ratio;
        int64_t len;
        bool loop;
    };

    static inline void readStereo(const Act& a, double p, float& l, float& r) {
        const int16_t* d = a.t->pcm.data();
        int64_t len = a.len;
        if (a.loop) {
            if (p >= (double)len) p = std::fmod(p, (double)len);
            else if (p < 0.0) { p = std::fmod(p, (double)len); if (p < 0.0) p += (double)len; }
        } else if (p < 0.0 || p >= (double)(len - 1)) {
            l = r = 0.f;
            return;
        }
        int64_t i0 = (int64_t)p;
        int64_t i1 = i0 + 1;
        if (i1 >= len) i1 = a.loop ? 0 : len - 1;
        float fr = (float)(p - (double)i0);
        float l0 = d[i0 * 2], l1 = d[i1 * 2], r0 = d[i0 * 2 + 1], r1 = d[i1 * 2 + 1];
        l = (l0 + (l1 - l0) * fr) * (1.f / 32768.f);
        r = (r0 + (r1 - r0) * fr) * (1.f / 32768.f);
    }

    float sumMono(double outPos) const {
        float s = 0.f;
        for (const auto& a : act_) {
            if (a.g == 0.f) continue;
            float l, r;
            readStereo(a, outPos * a.ratio, l, r);
            s += 0.5f * a.g * (l + r);
        }
        return s;
    }

    bool produceHop(const std::vector<std::shared_ptr<Track>>& tracks, int outRate, float tempo, float gain) {
        tempo = std::max(0.5f, std::min(1.5f, tempo));
        const double A = ana_;

        act_.clear();
        bool anyLoop = false;
        double longestOut = 0.0;
        for (const auto& t : tracks) {
            if (t->frames < 2) continue;
            Act a;
            a.t = t.get();
            a.ratio = (double)t->srcRate / (double)outRate;
            a.len = t->frames;
            a.loop = t->loop.load();
            a.g = t->muted.load() ? 0.f : t->volume.load() * gain;
            if (a.loop) anyLoop = true;
            else longestOut = std::max(longestOut, (double)a.len / a.ratio);
            act_.push_back(a);
        }
        rewind_ = 0.0;
        if (act_.empty() || (!anyLoop && A >= longestOut)) return false;

        // refresh the section table (changed from the UI thread) without blocking the audio thread
        if (secVersion_.load() != localVer_ && secMutex_.try_lock()) {
            secStart_ = pStarts_; secAct_ = pActions_; secEnd_ = pEnd_; secOn_ = pOn_;
            localVer_ = secVersion_.load();
            secMutex_.unlock();
        }

        const double span = (double)kHs * (double)tempo;
        int secIdx = -1;
        if (secOn_ && !secStart_.empty()) {
            for (size_t i = 0; i < secStart_.size(); i++) if (secStart_[i] <= A + 0.5) secIdx = (int)i;
        }
        if (secIdx != curSec_) { curSec_ = secIdx; playsDone_ = 0; }
        const double secEndPos = secIdx >= 0 ? ((size_t)secIdx + 1 < secStart_.size() ? secStart_[(size_t)secIdx + 1] : secEnd_) : 0.0;

        bool jumped = false;
        double jumpS = 0.0, jumpD = 0.0;
        if (jumpPending_.load(std::memory_order_acquire)) {
            const double q = jumpQuant_.load();
            double B = A;
            bool known = true;
            if (q < 0.0) {                               // launch when the current section ends
                if (secIdx >= 0) B = secEndPos; else B = A;
            } else if (q > 0.0) {                        // next grid point at or after A
                const double off = jumpOffset_.load();
                double k = std::ceil((A - off) / q - 1e-9);
                B = off + k * q;
                if (B < A) B = A;
            }
            if (known && B < A + span) {
                jumpD = std::max(0.0, (B - A) / (double)tempo);
                jumpS = jumpTarget_.load() - jumpD * (double)tempo;
                jumped = true;
                jumpPending_.store(false);
            }
        }
        if (!jumped && secIdx >= 0 && A < secEndPos && A + span >= secEndPos) {
            const int act = secAct_[(size_t)secIdx];
            bool wrap = false;
            if (act == 0) wrap = true;
            else if (act == 3 || act == 4) { playsDone_++; wrap = playsDone_ < (act == 3 ? 2 : 4); }
            else if (act == 2) { rewind_ = secStart_[(size_t)secIdx]; return false; }
            if (wrap) {
                jumpD = std::max(0.0, (secEndPos - A) / (double)tempo);
                jumpS = secStart_[(size_t)secIdx] - jumpD * (double)tempo;
                jumped = true;
            }
        }

        // Choose the grain start: nominal position A, shifted by the offset whose waveform best continues
        // the previous grain (measured on the mix of all tracks, so every track uses the same offset).
        double S = jumped ? jumpS : A;
        if (!jumped && havePrev_) {
            const int nT = kHs / kDec;
            const double T0 = prev_ + (double)kHs;
            for (int j = 0; j < nT; j++) refT_[j] = sumMono(T0 + (double)(j * kDec));
            const int nR = (kHs + 2 * kDelta) / kDec;
            const double R0 = A - (double)kDelta;
            for (int i = 0; i < nR; i++) refR_[i] = sumMono(R0 + (double)(i * kDec));
            const int nCand = (2 * kDelta) / kDec + 1;
            const int center = nCand / 2;
            float best = -1e30f;
            int bestD = center;
            for (int k = 0; k < nCand; k++) {
                int d = center + ((k + 1) / 2) * ((k & 1) ? 1 : -1);
                if (d < 0 || d >= nCand) continue;
                float dot = 0.f, en = 1e-9f;
                const float* rr = refR_.data() + d;
                for (int j = 0; j < nT; j++) { dot += refT_[j] * rr[j]; en += rr[j] * rr[j]; }
                float score = dot / std::sqrt(en);
                if (score > best + 1e-9f) { best = score; bestD = d; }
            }
            S = R0 + (double)(bestD * kDec);
        }

        if (jumped) {   // quick crossfade: the old audio fades out, the new section enters at full level
            const int L = std::max(8, std::min(96, (int)jumpD));
            for (int j = 0; j < kHs; j++) {
                float f = j < L ? 1.f - (float)j / (float)L : 0.f;
                ola_[2 * j] *= f;
                ola_[2 * j + 1] *= f;
            }
        }
        std::fill(grain_.begin(), grain_.end(), 0.f);
        for (const auto& a : act_) {
            if (a.g == 0.f) continue;
            double p = S * a.ratio;
            for (int j = 0; j < kW; j++) {
                float l, r;
                readStereo(a, p + (double)j * a.ratio, l, r);
                float w = ((jumped && j < kHs) ? 1.f : win_[j]) * a.g;
                grain_[2 * j] += l * w;
                grain_[2 * j + 1] += r * w;
            }
        }
        for (int i = 0; i < 2 * kW; i++) ola_[i] += grain_[i];
        std::memcpy(ready_.data(), ola_.data(), sizeof(float) * 2 * kHs);
        readyPos_ = 0;
        std::memmove(ola_.data(), ola_.data() + 2 * kHs, sizeof(float) * 2 * kHs);
        std::memset(ola_.data() + 2 * kHs, 0, sizeof(float) * 2 * kHs);

        prev_ = S;
        havePrev_ = true;
        pos_ = jumped ? (int64_t)(S + jumpD * (double)tempo) : (int64_t)A;
        ana_ = S + (double)kHs * (double)tempo;
        if (!jumped) ana_ = A + (double)kHs * (double)tempo;
        return true;
    }

    std::vector<float> ola_, ready_, grain_, win_, refT_, refR_;
    std::vector<Act> act_;
    std::atomic<bool> jumpPending_{false};
    std::atomic<double> jumpTarget_{0.0}, jumpQuant_{0.0}, jumpOffset_{0.0};
    std::mutex secMutex_;
    std::vector<double> pStarts_;
    std::vector<int> pActions_;
    double pEnd_ = 0.0;
    bool pOn_ = false;
    std::atomic<int> secVersion_{0};
    int localVer_ = 0;
    std::vector<double> secStart_;
    std::vector<int> secAct_;
    double secEnd_ = 0.0;
    bool secOn_ = false;
    int curSec_ = -1, playsDone_ = 0;
    double rewind_ = 0.0;
    double ana_ = 0.0, prev_ = 0.0;
    bool havePrev_ = false;
    int readyPos_ = kHs;
    int64_t pos_ = 0;
};
