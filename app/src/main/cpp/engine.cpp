// LayerKeys native engine: TinySoundFont (layered synth) + Oboe (low-latency output)
#include <cstring>
#include <cstdint>
#include <jni.h>
#include <android/log.h>
#include <oboe/Oboe.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <map>
#include <memory>
#include <mutex>
#include <string>
#include <thread>
#include <vector>

#define TSF_IMPLEMENTATION
#include "tsf.h"
#include "fx.h"
#include "synth.h"
#include "sampler.h"
#include "playermix.h"
#include "recorder.h"

#define LOG_TAG "LayerKeys"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int kChunk = 256;  // frames rendered per inner pass

// Overrides the release time of the voices a key just started on a SoundFont layer.
static void sfSetRelease(tsf* f, int key, float rel) {
    struct tsf_voice *v = f->voices, *e = v + f->voiceNum;
    for (; v != e; v++) {
        if (v->playingPreset != -1 && v->playingChannel == 0 && v->playingKey == key && v->ampenv.segment < TSF_SEGMENT_RELEASE) {
            v->ampenv.parameters.release = rel;
            v->modenv.parameters.release = rel;
        }
    }
}

struct Layer {
    float releaseSec = -1.f;   // < 0: sound's own release; otherwise override in seconds (0 = kill)
    bool sustainPedal = true;  // false: the sustain pedal does not affect this layer
    tsf* font = nullptr;                    // SoundFont layer
    std::shared_ptr<SynthLayer> synth;      // or synth layer
    std::shared_ptr<SamplerLayer> sampler;  // or multisample sampler layer
    float gainL = 1.f, gainR = 1.f;
    float sendC = 0.f, sendD = 0.f, sendR = 0.f;
    int transpose = 0, keyLo = 0, keyHi = 127, velLo = 1, velHi = 127;

    void noteOn(int k, float v) {
        if (font) {
            tsf_channel_note_on(font, 0, k, v);
            if (releaseSec >= 0.f) sfSetRelease(font, k, std::max(0.012f, releaseSec));
        } else if (synth) synth->noteOn(k, v);
        else if (sampler) sampler->noteOn(k, v);
    }
    void noteOff(int k) {
        if (font) tsf_channel_note_off(font, 0, k);
        else if (synth) synth->noteOff(k);
        else if (sampler) sampler->noteOff(k);
    }
    void pitch(int v) {
        if (font) tsf_channel_set_pitchwheel(font, 0, v);
        else if (synth) synth->setPitchBend(v);
        else if (sampler) sampler->setPitchBend(v);
    }
    void cc(int c, int v) {
        if (c == 64 && !sustainPedal) return;
        if (font) tsf_channel_midi_control(font, 0, c, v);
        else if (synth) synth->controlChange(c, v);
        else if (sampler) sampler->controlChange(c, v);
    }
    void releaseAll() {
        if (font) {
            tsf_channel_midi_control(font, 0, 64, 0);
            tsf_channel_note_off_all(font, 0);
        } else if (synth) {
            synth->releaseAll();
        } else if (sampler) {
            sampler->releaseAll();
        }
    }
    void soundsOff() {
        if (font) {
            tsf_channel_midi_control(font, 0, 64, 0);
            tsf_channel_sounds_off_all(font, 0);
        } else if (synth) {
            synth->killAll();
        } else if (sampler) {
            sampler->killAll();
        }
    }
    int voices() const {
        if (font) return tsf_active_voice_count(font);
        if (synth) return synth->activeVoices();
        if (sampler) return sampler->activeVoices();
        return 0;
    }
    void render(float* buf, int n) {
        if (font) tsf_render_float(font, buf, n, 0);
        else if (synth) synth->render(buf, n);
        else if (sampler) sampler->render(buf, n);
        else std::memset(buf, 0, sizeof(float) * 2 * (size_t)n);
    }
};

struct PatchData {
    std::vector<Layer> layers;
    std::unique_ptr<FxChain> fx;
    bool finished = false;   // fading patch with nothing left to play
    int tailLeft = -1;       // frames of effect tail left to render once voices are gone
    ~PatchData() {
        for (auto& l : layers) if (l.font) tsf_close(l.font);
    }
};

struct LayerSpec {
    std::string path;
    int preset = 0;
    float volume = 1.f, pan = 0.f;
    int transpose = 0, keyLo = 0, keyHi = 127, velLo = 1, velHi = 127;
    int type = 0;                         // 0 = SoundFont, 1 = synth
    std::vector<float> extra;             // kSynthStride floats: synth params + sends
};

enum EvtType : uint8_t { E_NOTE_ON, E_NOTE_OFF, E_PITCH, E_CC, E_ALL_OFF };
struct Evt { uint8_t type; int a; int b; };

// Multi-producer (mutex) / single-consumer (audio thread, lock-free) ring buffer.
class EventQueue {
public:
    void push(uint8_t type, int a, int b) {
        std::lock_guard<std::mutex> lk(producerMutex_);
        uint32_t h = head_.load(std::memory_order_relaxed);
        uint32_t t = tail_.load(std::memory_order_acquire);
        if (h - t >= kSize) return;  // full: drop
        buf_[h % kSize] = Evt{type, a, b};
        head_.store(h + 1, std::memory_order_release);
    }
    bool pop(Evt& e) {
        uint32_t t = tail_.load(std::memory_order_relaxed);
        uint32_t h = head_.load(std::memory_order_acquire);
        if (t == h) return false;
        e = buf_[t % kSize];
        tail_.store(t + 1, std::memory_order_release);
        return true;
    }
private:
    static constexpr uint32_t kSize = 2048;  // power of two
    Evt buf_[kSize];
    std::atomic<uint32_t> head_{0}, tail_{0};
    std::mutex producerMutex_;
};

struct Config {
    int deviceId = 0;
    int perfMode = 0;   // 0 low latency, 1 none, 2 power saving
    int sharing = 0;    // 0 exclusive, 1 shared
    int api = 0;        // 0 auto, 1 AAudio, 2 OpenSL ES
    int sampleRate = 0; // 0 = device native
    int bursts = 2;
    bool adaptive = true;
};

class Engine : public oboe::AudioStreamDataCallback,
               public oboe::AudioStreamErrorCallback,
               public std::enable_shared_from_this<Engine> {
public:
    // ---------- stream control ----------
    bool start(const Config& cfg) {
        std::lock_guard<std::mutex> lk(streamMutex_);
        wantRunning_ = true;
        return startLocked(cfg);
    }

    void stop() {
        std::lock_guard<std::mutex> lk(streamMutex_);
        wantRunning_ = false;
        closeLocked();
    }

    bool isRunning() {
        std::lock_guard<std::mutex> lk(streamMutex_);
        return stream_ != nullptr;
    }

    std::string info() {
        std::lock_guard<std::mutex> lk(streamMutex_);
        if (!stream_) return "Audio engine stopped";
        const char* api = stream_->getAudioApi() == oboe::AudioApi::AAudio ? "AAudio" : "OpenSL ES";
        const char* share = stream_->getSharingMode() == oboe::SharingMode::Exclusive ? "Exclusive" : "Shared";
        const char* perf = "None";
        if (stream_->getPerformanceMode() == oboe::PerformanceMode::LowLatency) perf = "Low latency";
        else if (stream_->getPerformanceMode() == oboe::PerformanceMode::PowerSaving) perf = "Power saving";
        int sr = stream_->getSampleRate();
        int burst = stream_->getFramesPerBurst();
        int buf = stream_->getBufferSizeInFrames();
        double ms = sr > 0 ? (buf * 1000.0 / sr) : 0.0;
        int xr = 0;
        auto x = stream_->getXRunCount();
        if (x) xr = x.value();
        char out[400];
        snprintf(out, sizeof(out),
                 "%s | %s | %s\n%d Hz | burst %d | buffer %d frames (~%.1f ms)\nUnderruns: %d | Voices: %d",
                 api, share, perf, sr, burst, buf, ms, xr, activeVoices_.load());
        return std::string(out);
    }

    // ---------- soundfonts ----------
    tsf* getBase(const std::string& path) {
        std::lock_guard<std::mutex> lk(cacheMutex_);
        auto it = cache_.find(path);
        if (it != cache_.end()) return it->second;
        tsf* f = tsf_load_filename(path.c_str());
        if (!f) { LOGE("Failed to load soundfont %s", path.c_str()); return nullptr; }
        cache_[path] = f;
        LOGI("Loaded soundfont %s (%d presets)", path.c_str(), tsf_get_presetcount(f));
        return f;
    }

    bool isCached(const std::string& path) {
        std::lock_guard<std::mutex> lk(cacheMutex_);
        return cache_.find(path) != cache_.end();
    }

    void clearCache() {
        std::lock_guard<std::mutex> lk(cacheMutex_);
        for (auto& kv : cache_) tsf_close(kv.second);  // refcounted: live layers keep the data
        cache_.clear();
    }

    // ---------- patch ----------
    // smooth = true: the outgoing patch keeps ringing out through its release envelopes
    // (no cut-off); smooth = false: it is dropped immediately (used for editor previews).
    void setPatch(const std::vector<LayerSpec>& specs, const FxParams& fxp, int maxVoices, bool smooth) {
        auto np = std::make_unique<PatchData>();
        int sr = sampleRate_.load();
        bool useC = false, useD = false, useR = false;
        for (const auto& s : specs) {
            Layer l;
            if (s.type == 2) {
                std::shared_ptr<Instrument> inst;
                {
                    std::lock_guard<std::mutex> lk(samplerMutex_);
                    auto it = instruments_.find(s.path);
                    if (it != instruments_.end()) inst = it->second;
                }
                if (!inst) continue;
                auto sm = std::make_shared<SamplerLayer>();
                sm->init(inst, sr, std::max(8, std::min(32, maxVoices)));
                l.sampler = sm;
            } else if (s.type == 1) {
                auto sy = std::make_shared<SynthLayer>();
                std::vector<float> pr = s.extra;
                pr.resize(kSynthStride, 0.f);
                sy->init(pr.data(), sr, std::max(4, std::min(16, maxVoices / 4)));
                l.synth = sy;
            } else {
                tsf* base = getBase(s.path);
                if (!base) continue;
                tsf* c = tsf_copy(base);
                if (!c) continue;
                tsf_set_output(c, TSF_STEREO_INTERLEAVED, sr, 0.0f);
                tsf_set_max_voices(c, std::max(4, maxVoices));
                int count = tsf_get_presetcount(c);
                int pi = std::max(0, std::min(s.preset, count - 1));
                tsf_channel_set_presetindex(c, 0, pi);
                l.font = c;
            }
            float pan = std::max(-1.f, std::min(1.f, s.pan));
            l.gainL = s.volume * (pan > 0.f ? 1.f - pan : 1.f);
            l.gainR = s.volume * (pan < 0.f ? 1.f + pan : 1.f);
            l.transpose = s.transpose;
            l.keyLo = s.keyLo; l.keyHi = s.keyHi;
            l.velLo = s.velLo; l.velHi = s.velHi;
            if (s.extra.size() >= (size_t)kSynthStride) {
                l.releaseSec = s.extra[32];
                l.sustainPedal = s.extra[33] > 0.5f;
                if (l.synth) l.synth->setReleaseOverride(l.releaseSec);
                if (l.sampler) l.sampler->setReleaseOverride(l.releaseSec);
                l.sendC = std::max(0.f, std::min(1.f, s.extra[29]));
                l.sendD = std::max(0.f, std::min(1.f, s.extra[30]));
                l.sendR = std::max(0.f, std::min(1.f, s.extra[31]));
            }
            if (l.sendC > 0.001f) useC = true;
            if (l.sendD > 0.001f) useD = true;
            if (l.sendR > 0.001f) useR = true;
            np->layers.push_back(l);
        }
        if (useC || useD || useR) {
            np->fx = std::make_unique<FxChain>();
            np->fx->init(sr, fxp, useC, useD, useR);
        }
        std::vector<std::unique_ptr<PatchData>> drop;
        {
            std::lock_guard<std::mutex> lk(patchMutex_);
            std::unique_ptr<PatchData> old = std::move(patch_);
            patch_ = std::move(np);
            // discard fading patches that already finished
            for (auto it = fading_.begin(); it != fading_.end();) {
                if ((*it)->finished) { drop.push_back(std::move(*it)); it = fading_.erase(it); }
                else ++it;
            }
            if (old) {
                if (smooth) {
                    for (auto& l : old->layers) l.releaseAll();  // release, do not cut
                    fading_.push_back(std::move(old));
                    while (fading_.size() > 3) {                      // cap CPU use
                        drop.push_back(std::move(fading_.front()));
                        fading_.erase(fading_.begin());
                    }
                } else {
                    drop.push_back(std::move(old));
                    for (auto& f : fading_) drop.push_back(std::move(f));
                    fading_.clear();
                }
            }
        }
        // dropped patches are freed here, outside the lock
    }

    // ---------- sampler instruments ----------
    void samplerLoadSample(const std::string& key, std::vector<int16_t>&& pcm, int64_t frames, int rate) {
        auto sd = std::make_shared<SampleData>();
        sd->pcm = std::move(pcm);
        sd->frames = frames;
        sd->rate = rate > 0 ? rate : 44100;
        std::lock_guard<std::mutex> lk(samplerMutex_);
        samples_[key] = sd;
    }
    bool samplerAddZone(const std::string& inst, const std::string& sampleKey, const float* p, bool loop, bool oneShot) {
        std::lock_guard<std::mutex> lk(samplerMutex_);
        auto sit = samples_.find(sampleKey);
        if (sit == samples_.end()) return false;
        auto& ip = instruments_[inst];
        if (!ip) ip = std::make_shared<Instrument>();
        Zone z;
        z.data = sit->second;
        z.rootKey = (int)p[0]; z.keyLo = (int)p[1]; z.keyHi = (int)p[2];
        z.velLo = (int)p[3]; z.velHi = (int)p[4];
        z.tuneCents = p[5]; z.gain = p[6]; z.pan = p[7];
        z.start = (int64_t)p[8]; z.end = (int64_t)p[9];
        z.loopStart = (int64_t)p[10]; z.loopEnd = (int64_t)p[11];
        z.attack = p[12]; z.decay = p[13]; z.sustain = p[14]; z.release = p[15];
        z.loop = loop; z.oneShot = oneShot;
        ip->zones.push_back(z);
        return true;
    }
    bool samplerHas(const std::string& inst) {
        std::lock_guard<std::mutex> lk(samplerMutex_);
        auto it = instruments_.find(inst);
        return it != instruments_.end() && it->second && !it->second->zones.empty();
    }
    void samplerClear(const std::string& inst) {
        std::lock_guard<std::mutex> lk(samplerMutex_);
        instruments_.erase(inst);
        std::string prefix = inst + "/";
        for (auto it = samples_.begin(); it != samples_.end();) {
            if (it->first.compare(0, prefix.size(), prefix) == 0) it = samples_.erase(it); else ++it;
        }
    }
    void samplerClearAll() {
        std::lock_guard<std::mutex> lk(samplerMutex_);
        instruments_.clear();
        samples_.clear();
    }

    // ---------- audio player (stems / loops) ----------
    int playerAdd(std::vector<int16_t>&& pcm, int64_t frames, int rate) {
        auto t = std::make_shared<Track>();
        t->pcm = std::move(pcm);
        t->frames = frames;
        t->srcRate = rate > 0 ? rate : 44100;
        {
            std::lock_guard<std::mutex> lk(playerMutex_);
            t->id = nextTrackId_++;
            tracks_.push_back(t);
        }
        return t->id;
    }

    void playerRemove(int id) {
        std::shared_ptr<Track> gone;
        {
            std::lock_guard<std::mutex> lk(playerMutex_);
            for (auto it = tracks_.begin(); it != tracks_.end(); ++it)
                if ((*it)->id == id) { gone = *it; tracks_.erase(it); break; }
        }
    }

    void playerClear() {
        std::vector<std::shared_ptr<Track>> gone;
        {
            std::lock_guard<std::mutex> lk(playerMutex_);
            gone.swap(tracks_);
            playing_.store(false);
            playFrames_.store(0);
            seekTo_.store(0);
        }
    }

    void playerSet(int id, float vol, bool mute, bool loop) {
        std::lock_guard<std::mutex> lk(playerMutex_);
        for (auto& t : tracks_)
            if (t->id == id) { t->volume.store(vol); t->muted.store(mute); t->loop.store(loop); }
    }

    void playerPlay(bool play) { playing_.store(play); }
    /** Start playing after delayMs (sample-accurate count-in from a tap). */
    void playerStartAt(float delayMs) {
        startDelay_.store((int64_t)((double)std::max(0.f, delayMs) * (double)sampleRate_.load() / 1000.0));
        playing_.store(true);
    }
    void playerJump(float targetSec, float quantSec, float offsetSec) {
        const double sr = (double)sampleRate_.load();
        mixer_.requestJump((double)targetSec * sr, quantSec < 0.f ? -1.0 : (double)quantSec * sr, (double)offsetSec * sr);
    }
    bool playerJumpPending() { return mixer_.jumpPending(); }
    void playerSections(const std::vector<double>& startsSec, const std::vector<int>& actions, double endSec, bool on) {
        const double sr = (double)sampleRate_.load();
        std::vector<double> st(startsSec.size());
        for (size_t i = 0; i < st.size(); i++) st[i] = startsSec[i] * sr;
        mixer_.setSections(st, actions, endSec * sr, on);
    }
    void playerStop() { playing_.store(false); startDelay_.store(0); mixer_.cancelJump(); playFrames_.store(0); seekTo_.store(0); }
    void playerSeek(double sec) {
        int64_t f = (int64_t)(std::max(0.0, sec) * sampleRate_.load());
        mixer_.cancelJump();
        playFrames_.store(f);
        seekTo_.store(f);
    }
    double playerPosition() { return (double)playFrames_.load() / std::max(1, sampleRate_.load()); }
    bool playerPlaying() { return playing_.load(); }
    std::atomic<float> playerGain_{0.8f};
    std::atomic<float> tempo_{1.f};
    std::atomic<bool> metroOn_{false};
    std::atomic<float> metroBpm_{100.f}, metroVol_{0.6f};
    std::atomic<int> metroBeats_{4}, metroSub_{1}, metroSound_{0};

    // ---------- events ----------
    EventQueue events;
    Recorder rec_;
    bool recStart(const std::string& path, bool includeMetro) { return rec_.start(path, sampleRate_.load(), includeMetro); }
    float recSeconds() { return (float)((double)rec_.frames() / (double)std::max(1, sampleRate_.load())); }
    std::atomic<float> masterGain_{0.8f};
    std::atomic<int> globalTranspose_{0};

    // ---------- audio callbacks ----------
    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData, int32_t numFrames) override {
        float* out = static_cast<float*>(audioData);
        std::memset(out, 0, sizeof(float) * 2 * numFrames);

        if (cfgAdaptive_.load()) adaptBuffer(stream);

        {
            std::unique_lock<std::mutex> lk(patchMutex_, std::try_to_lock);
            if (lk.owns_lock()) {
                Evt e;
                while (events.pop(e)) handle(e);

                bool hasCurrent = patch_ && !patch_->layers.empty();
                if (hasCurrent || !fading_.empty()) {
                    int done = 0;
                    while (done < numFrames) {
                        int n = std::min(kChunk, numFrames - done);
                        float* o = out + done * 2;
                        if (hasCurrent) mixPatch(*patch_, o, n);
                        for (auto& fp : fading_) if (!fp->finished) mixPatch(*fp, o, n);
                        done += n;
                    }
                    float g = masterGain_.load();
                    int total = numFrames * 2;
                    for (int i = 0; i < total; i++) out[i] *= g;
                }
                int voices = 0;
                if (hasCurrent) for (auto& l : patch_->layers) voices += l.voices();
                for (auto& fp : fading_) {
                    if (fp->finished) continue;
                    int fv = 0;
                    for (auto& l : fp->layers) fv += l.voices();
                    if (fv == 0) {
                        if (!fp->fx || !fp->fx->any()) {
                            fp->finished = true;
                        } else {
                            if (fp->tailLeft < 0) fp->tailLeft = sampleRate_.load() * 3;
                            fp->tailLeft -= numFrames;
                            if (fp->tailLeft <= 0) fp->finished = true;
                        }
                    } else {
                        fp->tailLeft = -1;
                    }
                    voices += fv;
                }
                activeVoices_.store(voices);
            }
        }

        mixPlayer(out, numFrames, stream->getSampleRate());
        const bool recOn = rec_.isActive();
        if (recOn && !rec_.includeMetro()) rec_.push(out, numFrames);
        mixMetro(out, numFrames, stream->getSampleRate());
        if (recOn && rec_.includeMetro()) rec_.push(out, numFrames);

        int total = numFrames * 2;
        for (int i = 0; i < total; i++) {
            float v = out[i];
            out[i] = v > 1.f ? 1.f : (v < -1.f ? -1.f : v);
        }
        return oboe::DataCallbackResult::Continue;
    }

    void onErrorAfterClose(oboe::AudioStream*, oboe::Result error) override {
        LOGE("Stream error: %s", oboe::convertToText(error));
        if (!wantRunning_.load()) return;
        auto self = shared_from_this();
        std::thread([self, error]() {
            std::lock_guard<std::mutex> lk(self->streamMutex_);
            if (!self->wantRunning_.load()) return;
            Config c = self->cfg_;
            if (error == oboe::Result::ErrorDisconnected) c.deviceId = 0;  // fall back to default route
            self->startLocked(c);
        }).detach();
    }

private:
    void mixPlayer(float* out, int n, int outRate) {
        if (!playing_.load(std::memory_order_relaxed)) return;
        std::unique_lock<std::mutex> lk(playerMutex_, std::try_to_lock);
        if (!lk.owns_lock() || tracks_.empty()) return;
        int skip = 0;
        const int64_t delay = startDelay_.load();
        if (delay > 0) {
            if (delay >= n) { startDelay_.store(delay - n); return; }
            skip = (int)delay;
            startDelay_.store(0);
        }
        int64_t sk = seekTo_.exchange(-1);
        if (sk >= 0) mixer_.reset((double)sk);
        bool cont = mixer_.render(tracks_, out + 2 * (size_t)skip, n - skip, outRate, tempo_.load(), playerGain_.load());
        playFrames_.store(mixer_.positionFrames());
        if (!cont) {   // the song (or a "stop" section) ended: stop and rewind
            const double rw = mixer_.takeRewind();
            playing_.store(false);
            mixer_.reset(rw);
            playFrames_.store((int64_t)rw);
        }
    }

    // Metronome: sample-accurate clicks generated in the audio callback.
    void mixMetro(float* out, int n, int sr) {
        if (!metroOn_.load(std::memory_order_relaxed)) { metroWasOn_ = false; return; }
        if (!metroWasOn_) { metroWasOn_ = true; metroCount_ = 0.0; metroBeat_ = 0; metroSubIdx_ = 0; clickEnv_ = 0.f; }
        const float bpm = std::max(20.f, std::min(400.f, metroBpm_.load()));
        const int sub = std::max(1, std::min(4, metroSub_.load()));
        const int beats = std::max(1, std::min(16, metroBeats_.load()));
        const int sound = metroSound_.load();
        const float vol = metroVol_.load();
        const double spt = (double)sr * 60.0 / (double)bpm / (double)sub;
        static const float accentHz[3] = {1800.f, 1000.f, 1320.f};
        static const float normalHz[3] = {1200.f, 700.f, 880.f};
        static const float tau[3] = {0.007f, 0.016f, 0.035f};
        const int sd = std::max(0, std::min(2, sound));
        const float decay = std::exp(-1.f / (tau[sd] * (float)sr));
        for (int i = 0; i < n; i++) {
            if (metroCount_ <= 0.0) {
                bool mainBeat = (metroSubIdx_ == 0);
                bool accent = mainBeat && metroBeat_ == 0;
                clickFreq_ = accent ? accentHz[sd] : (mainBeat ? normalHz[sd] : normalHz[sd] * 0.8f);
                clickAmp_ = mainBeat ? (accent ? 1.f : 0.75f) : 0.4f;
                clickEnv_ = 1.f;
                clickPhase_ = 0.f;
                metroSubIdx_++;
                if (metroSubIdx_ >= sub) { metroSubIdx_ = 0; metroBeat_ = (metroBeat_ + 1) % beats; }
                metroCount_ += spt;
            }
            metroCount_ -= 1.0;
            if (clickEnv_ > 1e-4f) {
                float s = std::sin(6.2831853f * clickPhase_);
                if (sd == 1) {   // wood: add a short noise knock
                    noiseState_ = noiseState_ * 1664525u + 1013904223u;
                    s = 0.7f * s + 0.3f * ((float)(int32_t)noiseState_ * (1.f / 2147483648.f));
                }
                float v = s * clickEnv_ * clickAmp_ * vol;
                out[2 * i] += v;
                out[2 * i + 1] += v;
                clickPhase_ += clickFreq_ / (float)sr;
                if (clickPhase_ >= 1.f) clickPhase_ -= 1.f;
                clickEnv_ *= decay;
            }
        }
    }

    void mixPatch(PatchData& pd, float* o, int n) {
        FxChain* fx = pd.fx.get();
        if (fx) fx->clear(n);
        for (auto& l : pd.layers) {
            l.render(tmp_, n);
            for (int i = 0; i < n; i++) {
                float a = tmp_[2 * i] * l.gainL;
                float b = tmp_[2 * i + 1] * l.gainR;
                o[2 * i] += a;
                o[2 * i + 1] += b;
                if (fx) {
                    if (fx->useC && l.sendC > 0.f) { fx->busC[2 * i] += a * l.sendC; fx->busC[2 * i + 1] += b * l.sendC; }
                    if (fx->useD && l.sendD > 0.f) { fx->busD[2 * i] += a * l.sendD; fx->busD[2 * i + 1] += b * l.sendD; }
                    if (fx->useR && l.sendR > 0.f) { fx->busR[2 * i] += a * l.sendR; fx->busR[2 * i + 1] += b * l.sendR; }
                }
            }
        }
        if (fx) fx->process(o, n);
    }

    void handle(const Evt& e) {
        if (e.type == E_ALL_OFF) {  // panic also silences fading patches
            for (auto& fp : fading_)
                for (auto& l : fp->layers) l.soundsOff();
        }
        if (!patch_) return;
        // Global transpose: remembered per held key so the note-off always matches its note-on.
        int gt = 0;
        if (e.type == E_NOTE_ON) { gt = globalTranspose_.load(); held_[e.a & 127] = gt; }
        else if (e.type == E_NOTE_OFF) gt = held_[e.a & 127];
        for (auto& l : patch_->layers) {
            switch (e.type) {
                case E_NOTE_ON: {
                    if (e.a < l.keyLo || e.a > l.keyHi || e.b < l.velLo || e.b > l.velHi) break;
                    int k = std::max(0, std::min(127, e.a + l.transpose + gt));
                    l.noteOn(k, e.b / 127.0f);
                    break;
                }
                case E_NOTE_OFF: {
                    int k = std::max(0, std::min(127, e.a + l.transpose + gt));
                    l.noteOff(k);
                    break;
                }
                case E_PITCH: l.pitch(e.a); break;
                case E_CC: l.cc(e.a, e.b); break;
                case E_ALL_OFF: l.soundsOff(); break;
            }
        }
    }

    void adaptBuffer(oboe::AudioStream* stream) {
        auto x = stream->getXRunCount();
        if (!x) return;
        int32_t c = x.value();
        if (c > lastXRun_) {
            lastXRun_ = c;
            int32_t burst = stream->getFramesPerBurst();
            int32_t cur = stream->getBufferSizeInFrames();
            int32_t cap = std::min(stream->getBufferCapacityInFrames(), burst * 8);
            int32_t nw = std::min(cur + burst, cap);
            if (nw > cur) stream->setBufferSizeInFrames(nw);
        }
    }

    oboe::Result openWith(const Config& c) {
        oboe::AudioStreamBuilder b;
        b.setDirection(oboe::Direction::Output)
            ->setFormat(oboe::AudioFormat::Float)
            ->setChannelCount(2)
            ->setUsage(oboe::Usage::Media)
            ->setContentType(oboe::ContentType::Music)
            ->setDeviceId(c.deviceId);
        b.setPerformanceMode(c.perfMode == 0 ? oboe::PerformanceMode::LowLatency
                             : c.perfMode == 2 ? oboe::PerformanceMode::PowerSaving
                                               : oboe::PerformanceMode::None);
        b.setSharingMode(c.sharing == 0 ? oboe::SharingMode::Exclusive : oboe::SharingMode::Shared);
        b.setAudioApi(c.api == 1 ? oboe::AudioApi::AAudio
                      : c.api == 2 ? oboe::AudioApi::OpenSLES
                                   : oboe::AudioApi::Unspecified);
        if (c.sampleRate > 0) {
            b.setSampleRate(c.sampleRate);
            b.setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium);
        }
        b.setDataCallback(shared_from_this());
        b.setErrorCallback(shared_from_this());
        return b.openStream(stream_);
    }

    bool startLocked(Config cfg) {
        closeLocked();
        oboe::Result r = openWith(cfg);
        if (r != oboe::Result::OK && cfg.sharing == 0) { cfg.sharing = 1; closeLocked(); r = openWith(cfg); }
        if (r != oboe::Result::OK && cfg.api != 0) { cfg.api = 0; closeLocked(); r = openWith(cfg); }
        if (r != oboe::Result::OK && cfg.sampleRate != 0) { cfg.sampleRate = 0; closeLocked(); r = openWith(cfg); }
        if (r != oboe::Result::OK && cfg.deviceId != 0) { cfg.deviceId = 0; closeLocked(); r = openWith(cfg); }
        if (r != oboe::Result::OK) {
            LOGE("openStream failed: %s", oboe::convertToText(r));
            stream_.reset();
            return false;
        }
        cfg_ = cfg;
        cfgAdaptive_.store(cfg.adaptive);
        lastXRun_ = 0;

        int sr = stream_->getSampleRate();
        int oldSr = sampleRate_.exchange(sr);
        if (oldSr > 0 && oldSr != sr) {
            playFrames_.store(playFrames_.load() * sr / oldSr);
            seekTo_.store(playFrames_.load());
        }
        int burst = stream_->getFramesPerBurst();
        stream_->setBufferSizeInFrames(burst * std::max(1, std::min(8, cfg.bursts)));

        {
            std::lock_guard<std::mutex> lk(patchMutex_);
            if (patch_) for (auto& l : patch_->layers) if (l.font) tsf_set_output(l.font, TSF_STEREO_INTERLEAVED, sr, 0.0f);
        }
        r = stream_->requestStart();
        if (r != oboe::Result::OK) {
            LOGE("requestStart failed: %s", oboe::convertToText(r));
            closeLocked();
            return false;
        }
        LOGI("Stream started: %d Hz, burst %d", sr, burst);
        return true;
    }

    void closeLocked() {
        if (stream_) {
            stream_->requestStop();
            stream_->close();
            stream_.reset();
        }
    }

    std::mutex streamMutex_;
    std::shared_ptr<oboe::AudioStream> stream_;
    Config cfg_;
    std::atomic<bool> wantRunning_{false};
    std::atomic<bool> cfgAdaptive_{true};
    std::atomic<int> sampleRate_{48000};
    std::atomic<int> activeVoices_{0};
    int32_t lastXRun_ = 0;

    std::mutex patchMutex_;
    int held_[128] = {0};
    std::unique_ptr<PatchData> patch_;
    std::vector<std::unique_ptr<PatchData>> fading_;

    std::mutex cacheMutex_;
    std::map<std::string, tsf*> cache_;

    std::mutex samplerMutex_;
    std::map<std::string, std::shared_ptr<SampleData>> samples_;
    std::map<std::string, std::shared_ptr<Instrument>> instruments_;

    std::mutex playerMutex_;
    PlayerMixer mixer_;
    std::vector<std::shared_ptr<Track>> tracks_;
    int nextTrackId_ = 1;
    std::atomic<bool> playing_{false};
    std::atomic<int64_t> playFrames_{0};
    std::atomic<int64_t> seekTo_{-1};
    std::atomic<int64_t> startDelay_{0};

    // metronome state
    double metroCount_ = 0.0;
    int metroBeat_ = 0, metroSubIdx_ = 0;
    bool metroWasOn_ = false;
    float clickPhase_ = 0.f, clickEnv_ = 0.f, clickFreq_ = 1000.f, clickAmp_ = 1.f;
    uint32_t noiseState_ = 12345u;

    float tmp_[kChunk * 2];
};

std::shared_ptr<Engine> g_engine = std::make_shared<Engine>();

std::string toStd(JNIEnv* env, jstring s) {
    if (!s) return "";
    const char* c = env->GetStringUTFChars(s, nullptr);
    std::string r(c ? c : "");
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

std::string sanitize(const char* in) {
    std::string out;
    if (!in) return out;
    for (const char* p = in; *p; ++p) {
        unsigned char ch = (unsigned char)*p;
        out.push_back((ch < 0x20 || ch >= 0x7f) ? '?' : (char)ch);
    }
    return out;
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nStart(JNIEnv*, jobject, jint deviceId, jint perf, jint sharing,
                                                         jint api, jint sampleRate, jint bursts, jboolean adaptive) {
    Config c;
    c.deviceId = deviceId; c.perfMode = perf; c.sharing = sharing; c.api = api;
    c.sampleRate = sampleRate; c.bursts = bursts; c.adaptive = adaptive == JNI_TRUE;
    return g_engine->start(c) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nStop(JNIEnv*, jobject) { g_engine->stop(); }

JNIEXPORT jstring JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nInfo(JNIEnv* env, jobject) {
    return env->NewStringUTF(g_engine->info().c_str());
}

JNIEXPORT jint JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nLoadSoundFont(JNIEnv* env, jobject, jstring path) {
    tsf* f = g_engine->getBase(toStd(env, path));
    return f ? tsf_get_presetcount(f) : -1;
}

JNIEXPORT jboolean JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nIsCached(JNIEnv* env, jobject, jstring path) {
    return g_engine->isCached(toStd(env, path)) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jobjectArray JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nPresetNames(JNIEnv* env, jobject, jstring path) {
    tsf* f = g_engine->getBase(toStd(env, path));
    int n = f ? tsf_get_presetcount(f) : 0;
    jclass sc = env->FindClass("java/lang/String");
    jobjectArray arr = env->NewObjectArray(n, sc, nullptr);
    for (int i = 0; i < n; i++) {
        jstring s = env->NewStringUTF(sanitize(tsf_get_presetname(f, i)).c_str());
        env->SetObjectArrayElement(arr, i, s);
        env->DeleteLocalRef(s);
    }
    return arr;
}

JNIEXPORT jboolean JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nSetPatch(JNIEnv* env, jobject, jobjectArray paths, jintArray presets,
                                                            jfloatArray vols, jfloatArray pans, jintArray transp,
                                                            jintArray keyLo, jintArray keyHi, jintArray velLo,
                                                            jintArray velHi, jintArray types, jfloatArray extra,
                                                            jfloatArray fxArr, jint maxVoices, jboolean smooth) {
    jsize n = env->GetArrayLength(paths);
    std::vector<LayerSpec> specs((size_t)n);
    std::vector<jint> pr((size_t)n), tr((size_t)n), kl((size_t)n), kh((size_t)n), vl((size_t)n), vh((size_t)n), ty((size_t)n);
    std::vector<jfloat> vo((size_t)n), pa((size_t)n);
    std::vector<jfloat> ex((size_t)n * kSynthStride);
    if (n > 0) {
        env->GetIntArrayRegion(presets, 0, n, pr.data());
        env->GetIntArrayRegion(transp, 0, n, tr.data());
        env->GetIntArrayRegion(keyLo, 0, n, kl.data());
        env->GetIntArrayRegion(keyHi, 0, n, kh.data());
        env->GetIntArrayRegion(velLo, 0, n, vl.data());
        env->GetIntArrayRegion(velHi, 0, n, vh.data());
        env->GetIntArrayRegion(types, 0, n, ty.data());
        env->GetFloatArrayRegion(vols, 0, n, vo.data());
        env->GetFloatArrayRegion(pans, 0, n, pa.data());
        env->GetFloatArrayRegion(extra, 0, n * kSynthStride, ex.data());
    }
    for (jsize i = 0; i < n; i++) {
        jstring s = (jstring)env->GetObjectArrayElement(paths, i);
        specs[i].path = toStd(env, s);
        env->DeleteLocalRef(s);
        specs[i].preset = pr[i]; specs[i].transpose = tr[i];
        specs[i].keyLo = kl[i]; specs[i].keyHi = kh[i];
        specs[i].velLo = vl[i]; specs[i].velHi = vh[i];
        specs[i].volume = vo[i]; specs[i].pan = pa[i];
        specs[i].type = ty[i];
        specs[i].extra.assign(ex.begin() + (size_t)i * kSynthStride, ex.begin() + (size_t)(i + 1) * kSynthStride);
    }
    FxParams fxp;
    jfloat f[8] = {0};
    env->GetFloatArrayRegion(fxArr, 0, 8, f);
    fxp.chorusRate = f[0]; fxp.chorusDepthMs = f[1];
    fxp.delayTimeMs = f[2]; fxp.delayFeedback = f[3]; fxp.delayDamp = f[4];
    fxp.reverbSize = f[5]; fxp.reverbDamp = f[6]; fxp.returnLevel = f[7];
    g_engine->setPatch(specs, fxp, maxVoices, smooth == JNI_TRUE);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_noteOn(JNIEnv*, jobject, jint key, jint vel) {
    g_engine->events.push(E_NOTE_ON, key, vel);
}
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_noteOff(JNIEnv*, jobject, jint key) {
    g_engine->events.push(E_NOTE_OFF, key, 0);
}
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_pitchBend(JNIEnv*, jobject, jint v) {
    g_engine->events.push(E_PITCH, v, 0);
}
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_controlChange(JNIEnv*, jobject, jint cc, jint v) {
    g_engine->events.push(E_CC, cc, v);
}
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_allNotesOff(JNIEnv*, jobject) {
    g_engine->events.push(E_ALL_OFF, 0, 0);
}
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_setMasterGain(JNIEnv*, jobject, jfloat g) {
    g_engine->masterGain_.store(g);
}
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_setTranspose(JNIEnv*, jobject, jint semis) {
    g_engine->globalTranspose_.store(std::max(-24, std::min(24, (int)semis)));
}
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nClearCache(JNIEnv*, jobject) {
    g_engine->clearCache();
}

JNIEXPORT jboolean JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nIsRunning(JNIEnv*, jobject) {
    return g_engine->isRunning() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerLoad(JNIEnv* env, jobject, jshortArray samples, jint frames, jint rate) {
    if (frames <= 0) return -1;
    std::vector<int16_t> pcm((size_t)frames * 2);
    env->GetShortArrayRegion(samples, 0, frames * 2, reinterpret_cast<jshort*>(pcm.data()));
    return g_engine->playerAdd(std::move(pcm), frames, rate);
}
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerRemove(JNIEnv*, jobject, jint id) { g_engine->playerRemove(id); }
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerClear(JNIEnv*, jobject) { g_engine->playerClear(); }
JNIEXPORT void JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerSet(JNIEnv*, jobject, jint id, jfloat vol, jboolean mute, jboolean loop) {
    g_engine->playerSet(id, vol, mute == JNI_TRUE, loop == JNI_TRUE);
}
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerPlay(JNIEnv*, jobject, jboolean play) { g_engine->playerPlay(play == JNI_TRUE); }
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerStop(JNIEnv*, jobject) { g_engine->playerStop(); }
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerSeek(JNIEnv*, jobject, jfloat sec) { g_engine->playerSeek(sec); }
JNIEXPORT jfloat JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerPosition(JNIEnv*, jobject) { return (jfloat)g_engine->playerPosition(); }
JNIEXPORT jboolean JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerPlaying(JNIEnv*, jobject) { return g_engine->playerPlaying() ? JNI_TRUE : JNI_FALSE; }
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerMaster(JNIEnv*, jobject, jfloat g) { g_engine->playerGain_.store(g); }

JNIEXPORT void JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nSamplerLoadSample(JNIEnv* env, jobject, jstring key, jshortArray samples, jint frames, jint rate) {
    if (frames <= 0) return;
    std::vector<int16_t> pcm((size_t)frames * 2);
    env->GetShortArrayRegion(samples, 0, frames * 2, reinterpret_cast<jshort*>(pcm.data()));
    g_engine->samplerLoadSample(toStd(env, key), std::move(pcm), frames, rate);
}
JNIEXPORT jboolean JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nSamplerAddZone(JNIEnv* env, jobject, jstring inst, jstring sample, jfloatArray p, jboolean loop, jboolean oneShot) {
    jfloat v[16] = {0};
    env->GetFloatArrayRegion(p, 0, 16, v);
    return g_engine->samplerAddZone(toStd(env, inst), toStd(env, sample), v, loop == JNI_TRUE, oneShot == JNI_TRUE) ? JNI_TRUE : JNI_FALSE;
}
JNIEXPORT jboolean JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nSamplerHas(JNIEnv* env, jobject, jstring inst) {
    return g_engine->samplerHas(toStd(env, inst)) ? JNI_TRUE : JNI_FALSE;
}
JNIEXPORT void JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nSamplerClear(JNIEnv* env, jobject, jstring inst) { g_engine->samplerClear(toStd(env, inst)); }
JNIEXPORT void JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nSamplerClearAll(JNIEnv*, jobject) { g_engine->samplerClearAll(); }

JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerTempo(JNIEnv*, jobject, jfloat t) {
    g_engine->tempo_.store(std::max(0.5f, std::min(1.5f, (float)t)));
}
JNIEXPORT void JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nMetroConfig(JNIEnv*, jobject, jfloat bpm, jint beats, jint sub, jint sound, jfloat vol) {
    g_engine->metroBpm_.store(bpm);
    g_engine->metroBeats_.store(beats);
    g_engine->metroSub_.store(sub);
    g_engine->metroSound_.store(sound);
    g_engine->metroVol_.store(vol);
}
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nMetroEnable(JNIEnv*, jobject, jboolean on) {
    g_engine->metroOn_.store(on == JNI_TRUE);
}

JNIEXPORT jboolean JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nRecStart(JNIEnv* env, jobject, jstring path, jboolean includeMetro) {
    return g_engine->recStart(toStd(env, path), includeMetro == JNI_TRUE) ? JNI_TRUE : JNI_FALSE;
}
JNIEXPORT jlong JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nRecStop(JNIEnv*, jobject) { return (jlong)g_engine->rec_.stop(); }
JNIEXPORT jboolean JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nRecActive(JNIEnv*, jobject) { return g_engine->rec_.isActive() ? JNI_TRUE : JNI_FALSE; }
JNIEXPORT jfloat JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nRecSeconds(JNIEnv*, jobject) { return (jfloat)g_engine->recSeconds(); }

JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerStartAt(JNIEnv*, jobject, jfloat ms) { g_engine->playerStartAt(ms); }
JNIEXPORT void JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerJump(JNIEnv*, jobject, jfloat target, jfloat quant, jfloat offset) { g_engine->playerJump(target, quant, offset); }
JNIEXPORT jboolean JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerJumpPending(JNIEnv*, jobject) {
    return g_engine->playerJumpPending() ? JNI_TRUE : JNI_FALSE;
}
JNIEXPORT void JNICALL
Java_com_innocentdigitals_layerkeys_AudioEngine_nPlayerSections(JNIEnv* env, jobject, jfloatArray starts, jintArray actions, jfloat endSec, jboolean on) {
    jsize n = env->GetArrayLength(starts);
    std::vector<jfloat> st((size_t)n);
    std::vector<jint> ac((size_t)n);
    if (n > 0) {
        env->GetFloatArrayRegion(starts, 0, n, st.data());
        env->GetIntArrayRegion(actions, 0, n, ac.data());
    }
    std::vector<double> sd(st.begin(), st.end());
    std::vector<int> ai(ac.begin(), ac.end());
    g_engine->playerSections(sd, ai, (double)endSec, on == JNI_TRUE);
}

}  // extern "C"
