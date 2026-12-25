package com.innocentdigitals.layerkeys

object AudioEngine {
    init {
        System.loadLibrary("layerkeys")
    }

    private external fun nStart(deviceId: Int, perf: Int, sharing: Int, api: Int, sampleRate: Int, bursts: Int, adaptive: Boolean): Boolean
    private external fun nStop()
    private external fun nIsRunning(): Boolean
    private external fun nInfo(): String
    private external fun nLoadSoundFont(path: String): Int
    private external fun nIsCached(path: String): Boolean
    private external fun nPresetNames(path: String): Array<String>
    private external fun nSetPatch(
        paths: Array<String>, presets: IntArray, vols: FloatArray, pans: FloatArray, transp: IntArray,
        keyLo: IntArray, keyHi: IntArray, velLo: IntArray, velHi: IntArray,
        types: IntArray, extra: FloatArray, fx: FloatArray, maxVoices: Int, smooth: Boolean
    ): Boolean
    private external fun nClearCache()
    private external fun nSetLayerLive(
        slot: Int, vol: Float, pan: Float, ftype: Int, cut: Float, res: Float, sc: Float, sd: Float, sr: Float,
        rel: Float, atk: Float, sustain: Boolean, transpose: Int, keyLo: Int, keyHi: Int, velLo: Int, velHi: Int
    )
    private external fun nSetSynthLive(slot: Int, params: FloatArray)
    private external fun nSetFxLive(fx: FloatArray)

    private external fun nSamplerLoadSample(key: String, samples: ShortArray, frames: Int, rate: Int)
    private external fun nSamplerAddZone(inst: String, sample: String, p: FloatArray, loop: Boolean, oneShot: Boolean): Boolean
    private external fun nSamplerHas(inst: String): Boolean
    private external fun nSamplerClear(inst: String)
    private external fun nSamplerClearAll()

    private external fun nPlayerLoad(samples: ShortArray, frames: Int, rate: Int): Int
    private external fun nPlayerRemove(id: Int)
    private external fun nPlayerClear()
    private external fun nPlayerSet(id: Int, vol: Float, mute: Boolean, loop: Boolean)
    private external fun nPlayerPlay(play: Boolean)
    private external fun nPlayerStop()
    private external fun nPlayerSeek(sec: Float)
    private external fun nPlayerPosition(): Float
    private external fun nPlayerPlaying(): Boolean
    private external fun nPlayerMaster(gain: Float)
    private external fun nPlayerTempo(tempo: Float)
    private external fun nPlayerStartAt(delayMs: Float)
    private external fun nPlayerJump(target: Float, quant: Float, offset: Float)
    private external fun nPlayerJumpPending(): Boolean
    private external fun nPlayerSections(starts: FloatArray, actions: IntArray, endSec: Float, on: Boolean)
    private external fun nMetroConfig(bpm: Float, beats: Int, sub: Int, sound: Int, vol: Float)
    private external fun nMetroEnable(on: Boolean)
    private external fun nRecStart(path: String, includeMetro: Boolean): Boolean
    private external fun nRecStop(): Long
    private external fun nRecActive(): Boolean
    private external fun nRecSeconds(): Float

    external fun noteOn(key: Int, vel: Int)
    external fun noteOff(key: Int)
    external fun pitchBend(value14: Int)
    external fun controlChange(cc: Int, value: Int)
    external fun allNotesOff()
    external fun setMasterGain(gain: Float)
    external fun setTranspose(semitones: Int)

    fun start(s: AppSettings): Boolean =
        nStart(s.outputDeviceId, s.perfMode, s.sharing, s.api, s.sampleRate, s.bursts, s.adaptive)

    fun stop() = nStop()
    fun isRunning(): Boolean = nIsRunning()
    fun info(): String = nInfo()
    fun loadSoundFont(path: String): Int = nLoadSoundFont(path)
    fun isCached(path: String): Boolean = nIsCached(path)
    fun presetNames(path: String): List<String> = nPresetNames(path).toList()
    fun clearCache() = nClearCache()

    // ---- sampler instruments ----
    fun samplerLoadSample(key: String, samples: ShortArray, frames: Int, rate: Int) = nSamplerLoadSample(key, samples, frames, rate)
    fun samplerAddZone(inst: String, sample: String, p: FloatArray, loop: Boolean, oneShot: Boolean): Boolean =
        nSamplerAddZone(inst, sample, p, loop, oneShot)
    fun samplerHas(inst: String): Boolean = nSamplerHas(inst)
    fun samplerClear(inst: String) = nSamplerClear(inst)
    fun samplerClearAll() = nSamplerClearAll()

    /** smooth = true lets the previous patch ring out through its release instead of cutting off. */
    fun setPatch(patch: Patch?, pathOf: (Layer) -> String, exists: (Layer) -> Boolean, maxVoices: Int, smooth: Boolean) {
        val layers = patch?.layers?.filter { it.enabled && exists(it) } ?: emptyList()
        val extra = FloatArray(layers.size * 40)
        for (i in layers.indices) {
            val l = layers[i]
            if (l.type == 1) l.synth.fill(extra, i * 40)
            extra[i * 40 + 29] = l.sendChorus
            extra[i * 40 + 30] = l.sendDelay
            extra[i * 40 + 31] = l.sendReverb
            extra[i * 40 + 32] = l.releaseSec
            extra[i * 40 + 33] = if (l.sustainPedal) 1f else 0f
            extra[i * 40 + 34] = l.filterType.toFloat()
            extra[i * 40 + 35] = l.cutoff
            extra[i * 40 + 36] = l.resonance
            extra[i * 40 + 37] = l.attackSec
        }
        nSetPatch(
            Array(layers.size) { if (layers[it].type == 1) "" else pathOf(layers[it]) },
            IntArray(layers.size) { layers[it].preset },
            FloatArray(layers.size) { layers[it].volume },
            FloatArray(layers.size) { layers[it].pan },
            IntArray(layers.size) { layers[it].transpose },
            IntArray(layers.size) { layers[it].keyLow },
            IntArray(layers.size) { layers[it].keyHigh },
            IntArray(layers.size) { layers[it].velLow },
            IntArray(layers.size) { layers[it].velHigh },
            IntArray(layers.size) { layers[it].type },
            extra,
            (patch?.fx ?: FxParams()).toArray(),
            maxVoices,
            smooth
        )
        slotMap = layers.mapIndexed { i, l -> l.id to i }.toMap()
    }

    // ---- live editing: changes are heard immediately, without rebuilding the patch ----
    @Volatile private var slotMap: Map<String, Int> = emptyMap()

    fun liveLayer(l: Layer) {
        val s = slotMap[l.id] ?: return
        nSetLayerLive(
            s, l.volume, l.pan, l.filterType, l.cutoff, l.resonance, l.sendChorus, l.sendDelay, l.sendReverb,
            l.releaseSec, l.attackSec, l.sustainPedal, l.transpose, l.keyLow, l.keyHigh, l.velLow, l.velHigh
        )
    }

    fun liveSynth(l: Layer) {
        val s = slotMap[l.id] ?: return
        if (l.type != 1) return
        val a = FloatArray(40)
        l.synth.fill(a, 0)
        nSetSynthLive(s, a)
    }

    fun liveFx(fx: FxParams) = nSetFxLive(fx.toArray())

    // ---- stem / loop player ----
    fun playerLoad(samples: ShortArray, frames: Int, rate: Int): Int = nPlayerLoad(samples, frames, rate)
    fun playerRemove(id: Int) = nPlayerRemove(id)
    fun playerClear() = nPlayerClear()
    fun playerSet(id: Int, vol: Float, mute: Boolean, loop: Boolean) = nPlayerSet(id, vol, mute, loop)
    fun playerPlay(play: Boolean) = nPlayerPlay(play)
    fun playerStop() = nPlayerStop()
    fun playerSeek(sec: Float) = nPlayerSeek(sec)
    fun playerPosition(): Float = nPlayerPosition()
    fun playerPlaying(): Boolean = nPlayerPlaying()
    fun playerMaster(gain: Float) = nPlayerMaster(gain)
    /** Playback speed 0.5..1.5 without changing pitch. */
    fun playerTempo(tempo: Float) = nPlayerTempo(tempo)
    /** Start playing after delayMs, sample-accurately (tap count-in). */
    fun playerStartAt(delayMs: Float) = nPlayerStartAt(delayMs)
    /** Jump to targetSec at the next multiple of quantSec on the grid (0 = now, negative = when the section ends). */
    fun playerJump(targetSec: Float, quantSec: Float, offsetSec: Float) = nPlayerJump(targetSec, quantSec, offsetSec)
    fun playerJumpPending(): Boolean = nPlayerJumpPending()
    fun playerSections(starts: FloatArray, actions: IntArray, endSec: Float, on: Boolean) = nPlayerSections(starts, actions, endSec, on)

    // ---- metronome ----
    fun metroConfig(bpm: Float, beats: Int, sub: Int, sound: Int, vol: Float) = nMetroConfig(bpm, beats, sub, sound, vol)
    fun metroEnable(on: Boolean) = nMetroEnable(on)

    // ---- recording of the app's output ----
    fun recStart(path: String, includeMetro: Boolean): Boolean = nRecStart(path, includeMetro)
    fun recStop(): Long = nRecStop()
    fun recActive(): Boolean = nRecActive()
    fun recSeconds(): Float = nRecSeconds()
}
