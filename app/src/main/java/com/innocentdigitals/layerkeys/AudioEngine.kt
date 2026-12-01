package com.innocentdigitals.layerkeys

object AudioEngine {
    init {
        System.loadLibrary("layerkeys")
    }

    private external fun nStart(deviceId: Int, perf: Int, sharing: Int, api: Int, sampleRate: Int, bursts: Int, adaptive: Boolean): Boolean
    private external fun nStop()
    private external fun nInfo(): String
    private external fun nLoadSoundFont(path: String): Int
    private external fun nIsCached(path: String): Boolean
    private external fun nPresetNames(path: String): Array<String>
    private external fun nSetPatch(
        paths: Array<String>, presets: IntArray, vols: FloatArray, pans: FloatArray, transp: IntArray,
        keyLo: IntArray, keyHi: IntArray, velLo: IntArray, velHi: IntArray, maxVoices: Int
    ): Boolean
    private external fun nClearCache()

    external fun noteOn(key: Int, vel: Int)
    external fun noteOff(key: Int)
    external fun pitchBend(value14: Int)
    external fun controlChange(cc: Int, value: Int)
    external fun allNotesOff()
    external fun setMasterGain(gain: Float)

    fun start(s: AppSettings): Boolean =
        nStart(s.outputDeviceId, s.perfMode, s.sharing, s.api, s.sampleRate, s.bursts, s.adaptive)

    fun stop() = nStop()
    fun info(): String = nInfo()
    fun loadSoundFont(path: String): Int = nLoadSoundFont(path)
    fun isCached(path: String): Boolean = nIsCached(path)
    fun presetNames(path: String): List<String> = nPresetNames(path).toList()
    fun clearCache() = nClearCache()

    fun setPatch(patch: Patch?, pathOf: (String) -> String, exists: (String) -> Boolean, maxVoices: Int) {
        val layers = patch?.layers?.filter { it.enabled && exists(it.sf) } ?: emptyList()
        nSetPatch(
            Array(layers.size) { pathOf(layers[it].sf) },
            IntArray(layers.size) { layers[it].preset },
            FloatArray(layers.size) { layers[it].volume },
            FloatArray(layers.size) { layers[it].pan },
            IntArray(layers.size) { layers[it].transpose },
            IntArray(layers.size) { layers[it].keyLow },
            IntArray(layers.size) { layers[it].keyHigh },
            IntArray(layers.size) { layers[it].velLow },
            IntArray(layers.size) { layers[it].velHigh },
            maxVoices
        )
    }
}
