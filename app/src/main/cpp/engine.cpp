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

#define LOG_TAG "LayerKeys"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int kChunk = 256;  // frames rendered per inner pass

struct Layer {
    tsf* font = nullptr;
    float gainL = 1.f, gainR = 1.f;
    int transpose = 0, keyLo = 0, keyHi = 127, velLo = 1, velHi = 127;
};

struct PatchData {
    std::vector<Layer> layers;
    ~PatchData() {
        for (auto& l : layers) if (l.font) tsf_close(l.font);
    }
};

struct LayerSpec {
    std::string path;
    int preset = 0;
    float volume = 1.f, pan = 0.f;
    int transpose = 0, keyLo = 0, keyHi = 127, velLo = 1, velHi = 127;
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
    void setPatch(const std::vector<LayerSpec>& specs, int maxVoices) {
        auto np = std::make_unique<PatchData>();
        int sr = sampleRate_.load();
        for (const auto& s : specs) {
            tsf* base = getBase(s.path);
            if (!base) continue;
            tsf* c = tsf_copy(base);
            if (!c) continue;
            tsf_set_output(c, TSF_STEREO_INTERLEAVED, sr, 0.0f);
            tsf_set_max_voices(c, std::max(4, maxVoices));
            int count = tsf_get_presetcount(c);
            int pi = std::max(0, std::min(s.preset, count - 1));
            tsf_channel_set_presetindex(c, 0, pi);
            Layer l;
            l.font = c;
            float pan = std::max(-1.f, std::min(1.f, s.pan));
            l.gainL = s.volume * (pan > 0.f ? 1.f - pan : 1.f);
            l.gainR = s.volume * (pan < 0.f ? 1.f + pan : 1.f);
            l.transpose = s.transpose;
            l.keyLo = s.keyLo; l.keyHi = s.keyHi;
            l.velLo = s.velLo; l.velHi = s.velHi;
            np->layers.push_back(l);
        }
        std::unique_ptr<PatchData> old;
        {
            std::lock_guard<std::mutex> lk(patchMutex_);
            old = std::move(patch_);
            patch_ = std::move(np);
        }
        // old patch freed here, outside the lock
    }

    // ---------- events ----------
    EventQueue events;
    std::atomic<float> masterGain_{0.8f};

    // ---------- audio callbacks ----------
    oboe::DataCallbackResult onAudioReady(oboe::AudioStream* stream, void* audioData, int32_t numFrames) override {
        float* out = static_cast<float*>(audioData);
        std::memset(out, 0, sizeof(float) * 2 * numFrames);

        if (cfgAdaptive_.load()) adaptBuffer(stream);

        std::unique_lock<std::mutex> lk(patchMutex_, std::try_to_lock);
        if (!lk.owns_lock()) return oboe::DataCallbackResult::Continue;

        Evt e;
        while (events.pop(e)) handle(e);

        if (!patch_ || patch_->layers.empty()) { activeVoices_.store(0); return oboe::DataCallbackResult::Continue; }

        int done = 0;
        while (done < numFrames) {
            int n = std::min(kChunk, numFrames - done);
            float* o = out + done * 2;
            for (auto& l : patch_->layers) {
                tsf_render_float(l.font, tmp_, n, 0);
                for (int i = 0; i < n; i++) {
                    o[2 * i] += tmp_[2 * i] * l.gainL;
                    o[2 * i + 1] += tmp_[2 * i + 1] * l.gainR;
                }
            }
            done += n;
        }
        float g = masterGain_.load();
        int total = numFrames * 2;
        for (int i = 0; i < total; i++) {
            float v = out[i] * g;
            out[i] = v > 1.f ? 1.f : (v < -1.f ? -1.f : v);
        }
        int voices = 0;
        for (auto& l : patch_->layers) voices += tsf_active_voice_count(l.font);
        activeVoices_.store(voices);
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
    void handle(const Evt& e) {
        if (!patch_) return;
        for (auto& l : patch_->layers) {
            switch (e.type) {
                case E_NOTE_ON: {
                    if (e.a < l.keyLo || e.a > l.keyHi || e.b < l.velLo || e.b > l.velHi) break;
                    int k = std::max(0, std::min(127, e.a + l.transpose));
                    tsf_channel_note_on(l.font, 0, k, e.b / 127.0f);
                    break;
                }
                case E_NOTE_OFF: {
                    int k = std::max(0, std::min(127, e.a + l.transpose));
                    tsf_channel_note_off(l.font, 0, k);
                    break;
                }
                case E_PITCH: tsf_channel_set_pitchwheel(l.font, 0, e.a); break;
                case E_CC: tsf_channel_midi_control(l.font, 0, e.a, e.b); break;
                case E_ALL_OFF:
                    tsf_channel_midi_control(l.font, 0, 64, 0);
                    tsf_channel_sounds_off_all(l.font, 0);
                    break;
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
        sampleRate_.store(sr);
        int burst = stream_->getFramesPerBurst();
        stream_->setBufferSizeInFrames(burst * std::max(1, std::min(8, cfg.bursts)));

        {
            std::lock_guard<std::mutex> lk(patchMutex_);
            if (patch_) for (auto& l : patch_->layers) tsf_set_output(l.font, TSF_STEREO_INTERLEAVED, sr, 0.0f);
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
    std::unique_ptr<PatchData> patch_;

    std::mutex cacheMutex_;
    std::map<std::string, tsf*> cache_;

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
                                                            jintArray velHi, jint maxVoices) {
    jsize n = env->GetArrayLength(paths);
    std::vector<LayerSpec> specs((size_t)n);
    std::vector<jint> pr((size_t)n), tr((size_t)n), kl((size_t)n), kh((size_t)n), vl((size_t)n), vh((size_t)n);
    std::vector<jfloat> vo((size_t)n), pa((size_t)n);
    if (n > 0) {
        env->GetIntArrayRegion(presets, 0, n, pr.data());
        env->GetIntArrayRegion(transp, 0, n, tr.data());
        env->GetIntArrayRegion(keyLo, 0, n, kl.data());
        env->GetIntArrayRegion(keyHi, 0, n, kh.data());
        env->GetIntArrayRegion(velLo, 0, n, vl.data());
        env->GetIntArrayRegion(velHi, 0, n, vh.data());
        env->GetFloatArrayRegion(vols, 0, n, vo.data());
        env->GetFloatArrayRegion(pans, 0, n, pa.data());
    }
    for (jsize i = 0; i < n; i++) {
        jstring s = (jstring)env->GetObjectArrayElement(paths, i);
        specs[i].path = toStd(env, s);
        env->DeleteLocalRef(s);
        specs[i].preset = pr[i]; specs[i].transpose = tr[i];
        specs[i].keyLo = kl[i]; specs[i].keyHi = kh[i];
        specs[i].velLo = vl[i]; specs[i].velHi = vh[i];
        specs[i].volume = vo[i]; specs[i].pan = pa[i];
    }
    g_engine->setPatch(specs, maxVoices);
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
JNIEXPORT void JNICALL Java_com_innocentdigitals_layerkeys_AudioEngine_nClearCache(JNIEnv*, jobject) {
    g_engine->clearCache();
}

}  // extern "C"
