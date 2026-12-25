package com.innocentdigitals.layerkeys

import android.content.Context

data class AppSettings(
    val perfMode: Int = 0,        // 0 low latency, 1 none, 2 power saving
    val sharing: Int = 0,         // 0 exclusive, 1 shared
    val api: Int = 0,             // 0 auto, 1 AAudio, 2 OpenSL ES
    val sampleRate: Int = 0,      // 0 = device native
    val bursts: Int = 2,          // buffer size in bursts (1 = lowest latency)
    val adaptive: Boolean = true, // auto-grow buffer on underruns
    val maxVoices: Int = 32,      // per layer
    val masterGain: Float = 0.8f,
    val keepAwake: Boolean = true,
    val preload: Boolean = false,
    val programChange: Boolean = true,
    val outputDeviceId: Int = 0,
    val midiDevice: String = "",
    val backgroundPlay: Boolean = true,
    val theme: Int = 1,           // 0 Stage Red, 1 Midnight Blue, 2 Studio Grey
    val haptics: Boolean = true,
    val transpose: Int = 0,       // global transpose in semitones, kept when patches change
    val metroBpm: Int = 100,
    val metroBeats: Int = 4,
    val metroSub: Int = 1,        // 1 none, 2 eighths, 3 triplets, 4 sixteenths
    val metroSound: Int = 0,      // 0 click, 1 wood, 2 beep
    val metroVol: Float = 0.6f,
    val metroCountIn: Int = 0,    // bars of count-in before the stems start
    val metroFollow: Boolean = false, // follow the stems' tempo
    val recMetro: Boolean = false,    // include the metronome in recordings
    val launchQuant: Int = 2,         // 0 now, 1 beat, 2 bar, 3 two bars, 4 four bars, 5 end of section
    val sectionLoops: Boolean = true  // follow section actions (loop / next / stop)
)

class SettingsStore(ctx: Context) {
    private val sp = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)

    fun load(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            perfMode = sp.getInt("perfMode", d.perfMode),
            sharing = sp.getInt("sharing", d.sharing),
            api = sp.getInt("api", d.api),
            sampleRate = sp.getInt("sampleRate", d.sampleRate),
            bursts = sp.getInt("bursts", d.bursts),
            adaptive = sp.getBoolean("adaptive", d.adaptive),
            maxVoices = sp.getInt("maxVoices", d.maxVoices),
            masterGain = sp.getFloat("masterGain", d.masterGain),
            keepAwake = sp.getBoolean("keepAwake", d.keepAwake),
            preload = sp.getBoolean("preload", d.preload),
            programChange = sp.getBoolean("programChange", d.programChange),
            outputDeviceId = sp.getInt("outputDeviceId", d.outputDeviceId),
            midiDevice = sp.getString("midiDevice", d.midiDevice) ?: "",
            backgroundPlay = sp.getBoolean("backgroundPlay", d.backgroundPlay),
            theme = sp.getInt("theme", d.theme),
            haptics = sp.getBoolean("haptics", d.haptics),
            transpose = sp.getInt("transpose", d.transpose),
            metroBpm = sp.getInt("metroBpm", d.metroBpm),
            metroBeats = sp.getInt("metroBeats", d.metroBeats),
            metroSub = sp.getInt("metroSub", d.metroSub),
            metroSound = sp.getInt("metroSound", d.metroSound),
            metroVol = sp.getFloat("metroVol", d.metroVol),
            metroCountIn = sp.getInt("metroCountIn", d.metroCountIn),
            metroFollow = sp.getBoolean("metroFollow", d.metroFollow),
            recMetro = sp.getBoolean("recMetro", d.recMetro),
            launchQuant = sp.getInt("launchQuant", d.launchQuant),
            sectionLoops = sp.getBoolean("sectionLoops", d.sectionLoops)
        )
    }

    fun save(s: AppSettings) {
        sp.edit()
            .putInt("perfMode", s.perfMode)
            .putInt("sharing", s.sharing)
            .putInt("api", s.api)
            .putInt("sampleRate", s.sampleRate)
            .putInt("bursts", s.bursts)
            .putBoolean("adaptive", s.adaptive)
            .putInt("maxVoices", s.maxVoices)
            .putFloat("masterGain", s.masterGain)
            .putBoolean("keepAwake", s.keepAwake)
            .putBoolean("preload", s.preload)
            .putBoolean("programChange", s.programChange)
            .putInt("outputDeviceId", s.outputDeviceId)
            .putString("midiDevice", s.midiDevice)
            .putBoolean("backgroundPlay", s.backgroundPlay)
            .putInt("theme", s.theme)
            .putBoolean("haptics", s.haptics)
            .putInt("transpose", s.transpose)
            .putInt("metroBpm", s.metroBpm)
            .putInt("metroBeats", s.metroBeats)
            .putInt("metroSub", s.metroSub)
            .putInt("metroSound", s.metroSound)
            .putFloat("metroVol", s.metroVol)
            .putInt("metroCountIn", s.metroCountIn)
            .putBoolean("metroFollow", s.metroFollow)
            .putBoolean("recMetro", s.recMetro)
            .putInt("launchQuant", s.launchQuant)
            .putBoolean("sectionLoops", s.sectionLoops)
            .apply()
    }

    var setupDone: Boolean
        get() = sp.getBoolean("setupDone", false)
        set(v) { sp.edit().putBoolean("setupDone", v).apply() }

    var lastMode: Int
        get() = sp.getInt("lastMode", 0)
        set(v) { sp.edit().putInt("lastMode", v).apply() }

    var lastPerformanceId: String?
        get() = sp.getString("lastPerformanceId", null)
        set(v) { sp.edit().putString("lastPerformanceId", v).apply() }

    var lastSetListId: String?
        get() = sp.getString("lastSetListId", null)
        set(v) { sp.edit().putString("lastSetListId", v).apply() }

    var lastPatchId: String?
        get() = sp.getString("lastPatchId", null)
        set(v) { sp.edit().putString("lastPatchId", v).apply() }
}
