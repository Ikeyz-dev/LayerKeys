// Multisample sampler: plays zones (WAV samples mapped over key/velocity ranges), SFZ-style.
#pragma once
#include <algorithm>
#include <cmath>
#include <cstdint>
#include <memory>
#include <vector>

struct SampleData {
    std::vector<int16_t> pcm;  // interleaved stereo
    int64_t frames = 0;
    int rate = 44100;
};

struct Zone {
    std::shared_ptr<SampleData> data;
    int rootKey = 60, keyLo = 0, keyHi = 127, velLo = 1, velHi = 127;
    float tuneCents = 0.f, gain = 1.f, pan = 0.f;
    int64_t start = 0, end = 0;               // end = 0 means the whole sample
    bool loop = false, oneShot = false;
    int64_t loopStart = 0, loopEnd = 0;
    float attack = 0.002f, decay = 0.f, sustain = 1.f, release = 0.25f;
};

struct Instrument {
    std::vector<Zone> zones;
};

class SamplerLayer {
public:
    void init(std::shared_ptr<Instrument> inst, int sr, int voiceCount) {
        inst_ = std::move(inst);
        sr_ = sr;
        voices_.assign((size_t)std::max(2, voiceCount), Voice());
    }

    /** Per-layer release override in seconds (negative = use each zone's own release). */
    void setReleaseOverride(float sec) { relOverride_ = sec; }
    /** Per-layer attack override in seconds (negative = use each zone's own attack). */
    void setAttackOverride(float sec) { attOverride_ = sec; }

    void noteOn(int key, float vel) {
        if (!inst_) return;
        int v127 = (int)(vel * 127.f + 0.5f);
        for (const auto& z : inst_->zones) {
            if (key < z.keyLo || key > z.keyHi || v127 < z.velLo || v127 > z.velHi) continue;
            if (!z.data || z.data->frames < 2) continue;
            startVoice(z, key, vel);
        }
    }

    void noteOff(int key) {
        for (auto& v : voices_) {
            if (v.active && v.gate && v.key == key && !v.z->oneShot) {
                if (sustainOn_) v.sustained = true; else release(v);
            }
        }
    }

    void releaseAll() {
        sustainOn_ = false;
        for (auto& v : voices_) if (v.active && v.gate) release(v);
    }

    void killAll() {
        sustainOn_ = false;
        for (auto& v : voices_) { v.active = false; v.gate = false; }
    }

    void setPitchBend(int v14) { bend_ = ((float)v14 - 8192.f) / 8192.f * 2.f; }

    void controlChange(int cc, int val) {
        if (cc == 64) {
            if (val >= 64) sustainOn_ = true;
            else {
                sustainOn_ = false;
                for (auto& v : voices_) if (v.active && v.sustained) { v.sustained = false; release(v); }
            }
        } else if (cc == 123) releaseAll();
        else if (cc == 120) killAll();
    }

    int activeVoices() const {
        int c = 0;
        for (auto& v : voices_) if (v.active) c++;
        return c;
    }

    void render(float* out, int n) {
        std::fill(out, out + 2 * (size_t)n, 0.f);
        const float bendRatio = std::exp2(bend_ / 12.f);
        for (auto& v : voices_) {
            if (!v.active) continue;
            const Zone& z = *v.z;
            const int16_t* d = z.data->pcm.data();
            const int64_t frames = z.data->frames;
            int64_t endF = (z.end > 0 && z.end < frames) ? z.end : frames;
            const bool looping = z.loop && z.loopEnd > z.loopStart + 1 && z.loopEnd <= frames;
            const double inc = v.inc * bendRatio;
            for (int i = 0; i < n; i++) {
                // envelope
                switch (v.stage) {
                    case 0: v.level += v.aInc; if (v.level >= 1.f) { v.level = 1.f; v.stage = (v.sus >= 0.999f) ? 2 : 1; } break;
                    case 1: v.level = v.sus + (v.level - v.sus) * v.dCoef;
                            if (std::fabs(v.level - v.sus) < 0.0005f) { v.level = v.sus; v.stage = 2; } break;
                    case 2: v.level = v.sus; break;
                    case 3: v.level *= v.rCoef; if (v.level < 0.0003f) { v.level = 0.f; v.stage = 4; } break;
                    default: break;
                }
                if (v.stage == 4) { v.active = false; break; }

                if (looping && v.pos >= (double)z.loopEnd) v.pos -= (double)(z.loopEnd - z.loopStart);
                int64_t i0 = (int64_t)v.pos;
                if (!looping && i0 >= endF - 1) { v.active = false; break; }
                int64_t i1 = i0 + 1;
                if (looping && i1 >= z.loopEnd) i1 = z.loopStart;
                else if (i1 >= endF) i1 = endF - 1;
                float fr = (float)(v.pos - (double)i0);
                float l = ((float)d[i0 * 2] + ((float)d[i1 * 2] - (float)d[i0 * 2]) * fr) * (1.f / 32768.f);
                float r = ((float)d[i0 * 2 + 1] + ((float)d[i1 * 2 + 1] - (float)d[i0 * 2 + 1]) * fr) * (1.f / 32768.f);
                out[2 * i] += l * v.gL * v.level;
                out[2 * i + 1] += r * v.gR * v.level;
                v.pos += inc;
            }
        }
    }

private:
    struct Voice {
        bool active = false, gate = false, sustained = false;
        int key = 0;
        uint32_t age = 0;
        const Zone* z = nullptr;
        double pos = 0.0, inc = 1.0;
        int stage = 4;
        float level = 0.f, sus = 1.f, aInc = 1.f, dCoef = 0.f, rCoef = 0.99f;
        float gL = 1.f, gR = 1.f;
    };

    void release(Voice& v) {
        v.gate = false;
        v.sustained = false;
        if (v.stage < 3) v.stage = 3;
    }

    void startVoice(const Zone& z, int key, float vel) {
        Voice* v = nullptr;
        for (auto& x : voices_) if (!x.active) { v = &x; break; }
        if (!v) {
            uint32_t oldest = 0xFFFFFFFFu;
            for (auto& x : voices_) if (x.stage == 3 && x.age < oldest) { oldest = x.age; v = &x; }
            if (!v) {
                oldest = 0xFFFFFFFFu;
                for (auto& x : voices_) if (x.age < oldest) { oldest = x.age; v = &x; }
            }
        }
        if (!v) return;
        const float sr = (float)sr_;
        v->active = true;
        v->gate = true;
        v->sustained = false;
        v->key = key;
        v->age = ++counter_;
        v->z = &z;
        v->pos = (double)std::max<int64_t>(0, z.start);
        double semis = (double)(key - z.rootKey) + (double)z.tuneCents / 100.0;
        v->inc = std::exp2(semis / 12.0) * ((double)z.data->rate / (double)sr_);
        v->stage = 0;
        v->level = 0.f;
        v->sus = std::max(0.f, std::min(1.f, z.sustain));
        const float atk = attOverride_ >= 0.f ? std::max(0.002f, attOverride_) : std::max(0.002f, z.attack);
        v->aInc = 1.f / (atk * sr);
        v->dCoef = z.decay > 0.001f ? std::exp(-4.6f / (z.decay * sr)) : 0.f;
        const float rel = relOverride_ >= 0.f ? std::max(0.012f, relOverride_) : std::max(0.02f, z.release);
        v->rCoef = std::exp(-4.6f / (rel * sr));
        float pan = std::max(-1.f, std::min(1.f, z.pan));
        float va = vel * vel * 0.5f + vel * 0.5f;
        v->gL = z.gain * va * (pan > 0.f ? 1.f - pan : 1.f);
        v->gR = z.gain * va * (pan < 0.f ? 1.f + pan : 1.f);
    }

    std::shared_ptr<Instrument> inst_;
    std::vector<Voice> voices_;
    int sr_ = 48000;
    uint32_t counter_ = 0;
    bool sustainOn_ = false;
    float bend_ = 0.f;
    float relOverride_ = -1.f;
    float attOverride_ = -1.f;
};
