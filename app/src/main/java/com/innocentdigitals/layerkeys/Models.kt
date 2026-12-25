package com.innocentdigitals.layerkeys

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class SynthParams(
    val wave1: Int = 2, val oct1: Int = 0,
    val wave2: Int = 2, val oct2: Int = 0,
    val detune2: Float = 7f, val mix2: Float = 0.6f, val sub: Float = 0.2f, val noise: Float = 0f,
    val pulseWidth: Float = 0.5f,
    val filterType: Int = 0, val cutoff: Float = 2500f, val resonance: Float = 0.25f,
    val envAmount: Float = 0.3f, val keyTrack: Float = 0.3f,
    val fA: Float = 0.01f, val fD: Float = 0.4f, val fS: Float = 0.3f, val fR: Float = 0.4f,
    val aA: Float = 0.01f, val aD: Float = 0.3f, val aS: Float = 0.8f, val aR: Float = 0.3f,
    val lfoWave: Int = 0, val lfoRate: Float = 5f, val lfoPitch: Float = 0f,
    val lfoFilter: Float = 0f, val lfoAmp: Float = 0f,
    val ampVel: Float = 0.5f, val filterVel: Float = 0.3f
) {
    /** Flat layout shared with the native synth (index order matters). */
    fun fill(dst: FloatArray, off: Int) {
        val v = floatArrayOf(
            wave1.toFloat(), oct1.toFloat(), wave2.toFloat(), oct2.toFloat(), detune2, mix2, sub, noise, pulseWidth,
            filterType.toFloat(), cutoff, resonance, envAmount, keyTrack,
            fA, fD, fS, fR, aA, aD, aS, aR,
            lfoWave.toFloat(), lfoRate, lfoPitch, lfoFilter, lfoAmp, ampVel, filterVel
        )
        for (i in v.indices) dst[off + i] = v[i]
    }

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("wave1", wave1); o.put("oct1", oct1); o.put("wave2", wave2); o.put("oct2", oct2)
        o.put("detune2", detune2.toDouble()); o.put("mix2", mix2.toDouble()); o.put("sub", sub.toDouble()); o.put("noise", noise.toDouble())
        o.put("pulseWidth", pulseWidth.toDouble())
        o.put("filterType", filterType); o.put("cutoff", cutoff.toDouble()); o.put("resonance", resonance.toDouble())
        o.put("envAmount", envAmount.toDouble()); o.put("keyTrack", keyTrack.toDouble())
        o.put("fA", fA.toDouble()); o.put("fD", fD.toDouble()); o.put("fS", fS.toDouble()); o.put("fR", fR.toDouble())
        o.put("aA", aA.toDouble()); o.put("aD", aD.toDouble()); o.put("aS", aS.toDouble()); o.put("aR", aR.toDouble())
        o.put("lfoWave", lfoWave); o.put("lfoRate", lfoRate.toDouble()); o.put("lfoPitch", lfoPitch.toDouble())
        o.put("lfoFilter", lfoFilter.toDouble()); o.put("lfoAmp", lfoAmp.toDouble())
        o.put("ampVel", ampVel.toDouble()); o.put("filterVel", filterVel.toDouble())
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): SynthParams {
            if (o == null) return SynthParams()
            val d = SynthParams()
            fun f(k: String, def: Float) = o.optDouble(k, def.toDouble()).toFloat()
            return SynthParams(
                o.optInt("wave1", d.wave1), o.optInt("oct1", d.oct1), o.optInt("wave2", d.wave2), o.optInt("oct2", d.oct2),
                f("detune2", d.detune2), f("mix2", d.mix2), f("sub", d.sub), f("noise", d.noise), f("pulseWidth", d.pulseWidth),
                o.optInt("filterType", d.filterType), f("cutoff", d.cutoff), f("resonance", d.resonance),
                f("envAmount", d.envAmount), f("keyTrack", d.keyTrack),
                f("fA", d.fA), f("fD", d.fD), f("fS", d.fS), f("fR", d.fR),
                f("aA", d.aA), f("aD", d.aD), f("aS", d.aS), f("aR", d.aR),
                o.optInt("lfoWave", d.lfoWave), f("lfoRate", d.lfoRate), f("lfoPitch", d.lfoPitch),
                f("lfoFilter", d.lfoFilter), f("lfoAmp", d.lfoAmp),
                f("ampVel", d.ampVel), f("filterVel", d.filterVel)
            )
        }
    }
}

/** Patch-level effect settings (the effects are fed by each layer's send levels). */
data class FxParams(
    val chorusRate: Float = 0.8f, val chorusDepth: Float = 3f,
    val delayTime: Float = 380f, val delayFeedback: Float = 0.35f, val delayDamp: Float = 0.4f,
    val reverbSize: Float = 0.6f, val reverbDamp: Float = 0.5f,
    val returnLevel: Float = 1f
) {
    fun toArray(): FloatArray = floatArrayOf(
        chorusRate, chorusDepth, delayTime, delayFeedback, delayDamp, reverbSize, reverbDamp, returnLevel
    )

    fun toJson(): JSONObject {
        val o = JSONObject()
        o.put("chorusRate", chorusRate.toDouble()); o.put("chorusDepth", chorusDepth.toDouble())
        o.put("delayTime", delayTime.toDouble()); o.put("delayFeedback", delayFeedback.toDouble()); o.put("delayDamp", delayDamp.toDouble())
        o.put("reverbSize", reverbSize.toDouble()); o.put("reverbDamp", reverbDamp.toDouble())
        o.put("returnLevel", returnLevel.toDouble())
        return o
    }

    companion object {
        fun fromJson(o: JSONObject?): FxParams {
            if (o == null) return FxParams()
            val d = FxParams()
            fun f(k: String, def: Float) = o.optDouble(k, def.toDouble()).toFloat()
            return FxParams(
                f("chorusRate", d.chorusRate), f("chorusDepth", d.chorusDepth),
                f("delayTime", d.delayTime), f("delayFeedback", d.delayFeedback), f("delayDamp", d.delayDamp),
                f("reverbSize", d.reverbSize), f("reverbDamp", d.reverbDamp), f("returnLevel", d.returnLevel)
            )
        }
    }
}

data class Layer(
    val sf: String,
    val preset: Int,
    val presetName: String,
    val volume: Float = 1f,
    val pan: Float = 0f,
    val transpose: Int = 0,
    val keyLow: Int = 0,
    val keyHigh: Int = 127,
    val velLow: Int = 1,
    val velHigh: Int = 127,
    val enabled: Boolean = true,
    val type: Int = 0,                       // 0 = SoundFont, 1 = built-in synth
    val synth: SynthParams = SynthParams(),
    val sendChorus: Float = 0f,
    val sendDelay: Float = 0f,
    val sendReverb: Float = 0f,
    val releaseSec: Float = -1f,           // < 0 = sound's own release, 0 = kill, > 0 = custom seconds
    val sustainPedal: Boolean = true,       // does the sustain pedal affect this layer?
    val id: String = UUID.randomUUID().toString(),   // stable handle for live editing
    val filterType: Int = 0,                // 0 off, 1 low-pass, 2 high-pass (applies to this layer only)
    val cutoff: Float = 8000f,
    val resonance: Float = 0.1f,
    val attackSec: Float = -1f              // < 0 = sound's own attack, 0 = instant, > 0 = custom seconds
)

data class Patch(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val layers: List<Layer> = emptyList(),
    val fx: FxParams = FxParams()
)

data class Tile(
    val patchId: String,
    val color: Int = -1,   // index into TILE_COLORS, -1 = default
    val wide: Boolean = false
)

data class SetList(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val columns: Int = 3,
    val tiles: List<Tile> = emptyList()
)

/** A named part of the song (Intro, Verse, Chorus...). It runs until the next section starts. */
data class Section(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val startSec: Float,
    val action: Int = 0   // 0 loop, 1 play through to next, 2 stop at end, 3 play twice then next, 4 play 4 times then next
)

/** Beat grid and sections of the stems currently in the player. */
data class SongInfo(
    val bpm: Float = 0f,          // original tempo (0 = unknown)
    val beats: Int = 4,           // beats per bar
    val offsetSec: Float = 0f,    // time of the first downbeat
    val sections: List<Section> = emptyList()
)

object SongJson {
    fun sectionsToJson(list: List<Section>): JSONArray {
        val arr = JSONArray()
        for (s in list) {
            val o = JSONObject()
            o.put("id", s.id); o.put("name", s.name); o.put("start", s.startSec.toDouble()); o.put("action", s.action)
            arr.put(o)
        }
        return arr
    }

    fun sectionsFromJson(arr: JSONArray?): List<Section> {
        if (arr == null) return emptyList()
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Section(o.optString("id", UUID.randomUUID().toString()), o.optString("name", "Section"), o.optDouble("start", 0.0).toFloat(), o.optInt("action", 0))
        }.sortedBy { it.startSec }
    }

    fun toJson(s: SongInfo): String {
        val o = JSONObject()
        o.put("bpm", s.bpm.toDouble()); o.put("beats", s.beats); o.put("offset", s.offsetSec.toDouble())
        o.put("sections", sectionsToJson(s.sections))
        return o.toString()
    }

    fun fromJson(text: String?): SongInfo {
        if (text == null) return SongInfo()
        return try {
            val o = JSONObject(text)
            SongInfo(o.optDouble("bpm", 0.0).toFloat(), o.optInt("beats", 4).coerceIn(1, 12), o.optDouble("offset", 0.0).toFloat(), sectionsFromJson(o.optJSONArray("sections")))
        } catch (e: Exception) {
            SongInfo()
        }
    }
}

/** One stem/loop used by a performance. */
data class PerfTrack(
    val file: String,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val loop: Boolean = false
)

/** At [timeSec] on the stems' clock, switch to [patchId]. */
data class Cue(
    val id: String = UUID.randomUUID().toString(),
    val timeSec: Float,
    val patchId: String
)

/** Performance ("machine") mode: its own stems plus patch changes that follow the stems. */
data class Performance(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val tracks: List<PerfTrack> = emptyList(),
    val cues: List<Cue> = emptyList(),
    val bpm: Float = 0f,          // original tempo of the stems (0 = unknown)
    val beats: Int = 4,
    val offsetSec: Float = 0f,
    val sections: List<Section> = emptyList()
) {
    fun song() = SongInfo(bpm, beats, offsetSec, sections)
    fun withSong(s: SongInfo) = copy(bpm = s.bpm, beats = s.beats, offsetSec = s.offsetSec, sections = s.sections)
}

val TILE_COLORS = longArrayOf(
    0xFF6C63FF, 0xFF00A894, 0xFFE67E22, 0xFFD64545,
    0xFF3498DB, 0xFF9B59B6, 0xFFC9A400, 0xFF2E9E5B
)

object PatchJson {
    fun toJson(patches: List<Patch>, setLists: List<SetList> = emptyList(), performances: List<Performance> = emptyList()): String {
        val root = JSONObject()
        root.put("performances", performancesToJson(performances))
        root.put("version", 3)
        root.put("setlists", setListsToJson(setLists))
        val arr = JSONArray()
        for (p in patches) {
            val po = JSONObject()
            po.put("id", p.id)
            po.put("name", p.name)
            val la = JSONArray()
            for (l in p.layers) {
                val lo = JSONObject()
                lo.put("sf", l.sf)
                lo.put("preset", l.preset)
                lo.put("presetName", l.presetName)
                lo.put("volume", l.volume.toDouble())
                lo.put("pan", l.pan.toDouble())
                lo.put("transpose", l.transpose)
                lo.put("keyLow", l.keyLow)
                lo.put("keyHigh", l.keyHigh)
                lo.put("velLow", l.velLow)
                lo.put("velHigh", l.velHigh)
                lo.put("enabled", l.enabled)
                lo.put("type", l.type)
                if (l.type == 1) lo.put("synth", l.synth.toJson())
                lo.put("sendChorus", l.sendChorus.toDouble())
                lo.put("sendDelay", l.sendDelay.toDouble())
                lo.put("sendReverb", l.sendReverb.toDouble())
                lo.put("releaseSec", l.releaseSec.toDouble())
                lo.put("sustainPedal", l.sustainPedal)
                lo.put("id", l.id)
                lo.put("filterType", l.filterType)
                lo.put("cutoff", l.cutoff.toDouble())
                lo.put("resonance", l.resonance.toDouble())
                lo.put("attackSec", l.attackSec.toDouble())
                la.put(lo)
            }
            po.put("layers", la)
            po.put("fx", p.fx.toJson())
            arr.put(po)
        }
        root.put("patches", arr)
        return root.toString(2)
    }

    fun setListsToJson(lists: List<SetList>): JSONArray {
        val arr = JSONArray()
        for (sl in lists) {
            val o = JSONObject()
            o.put("id", sl.id)
            o.put("name", sl.name)
            o.put("columns", sl.columns)
            val ta = JSONArray()
            for (t in sl.tiles) {
                val to = JSONObject()
                to.put("patchId", t.patchId)
                to.put("color", t.color)
                to.put("wide", t.wide)
                ta.put(to)
            }
            o.put("tiles", ta)
            arr.put(o)
        }
        return arr
    }

    fun setListsFromJson(arr: JSONArray?): List<SetList> {
        if (arr == null) return emptyList()
        val out = ArrayList<SetList>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val ta = o.optJSONArray("tiles") ?: JSONArray()
            val tiles = ArrayList<Tile>()
            for (j in 0 until ta.length()) {
                val to = ta.getJSONObject(j)
                tiles.add(Tile(to.optString("patchId"), to.optInt("color", -1), to.optBoolean("wide", false)))
            }
            out.add(
                SetList(
                    id = o.optString("id", UUID.randomUUID().toString()),
                    name = o.optString("name", "Scenario"),
                    columns = o.optInt("columns", 3).coerceIn(1, 6),
                    tiles = tiles.distinctBy { it.patchId }
                )
            )
        }
        return out
    }

    fun performancesToJson(list: List<Performance>): JSONArray {
        val arr = JSONArray()
        for (p in list) {
            val o = JSONObject()
            o.put("id", p.id)
            o.put("name", p.name)
            val ta = JSONArray()
            for (t in p.tracks) {
                val to = JSONObject()
                to.put("file", t.file); to.put("volume", t.volume.toDouble())
                to.put("muted", t.muted); to.put("loop", t.loop)
                ta.put(to)
            }
            o.put("tracks", ta)
            val ca = JSONArray()
            for (c in p.cues) {
                val co = JSONObject()
                co.put("id", c.id); co.put("time", c.timeSec.toDouble()); co.put("patchId", c.patchId)
                ca.put(co)
            }
            o.put("cues", ca)
            o.put("bpm", p.bpm.toDouble())
            o.put("beats", p.beats)
            o.put("offset", p.offsetSec.toDouble())
            o.put("sections", SongJson.sectionsToJson(p.sections))
            arr.put(o)
        }
        return arr
    }

    fun performancesFromJson(arr: JSONArray?): List<Performance> {
        if (arr == null) return emptyList()
        val out = ArrayList<Performance>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val ta = o.optJSONArray("tracks") ?: JSONArray()
            val tracks = (0 until ta.length()).map {
                val to = ta.getJSONObject(it)
                PerfTrack(to.optString("file"), to.optDouble("volume", 1.0).toFloat(), to.optBoolean("muted", false), to.optBoolean("loop", false))
            }
            val ca = o.optJSONArray("cues") ?: JSONArray()
            val cues = (0 until ca.length()).map {
                val co = ca.getJSONObject(it)
                Cue(co.optString("id", UUID.randomUUID().toString()), co.optDouble("time", 0.0).toFloat(), co.optString("patchId"))
            }
            out.add(Performance(o.optString("id", UUID.randomUUID().toString()), o.optString("name", "Performance"), tracks, cues.sortedBy { it.timeSec }, o.optDouble("bpm", 0.0).toFloat(),
                o.optInt("beats", 4).coerceIn(1, 12), o.optDouble("offset", 0.0).toFloat(), SongJson.sectionsFromJson(o.optJSONArray("sections"))))
        }
        return out
    }

    fun performancesFromText(text: String): List<Performance> =
        performancesFromJson(JSONObject(text).optJSONArray("performances"))

    fun setListsFromText(text: String): List<SetList> = setListsFromJson(JSONObject(text).optJSONArray("setlists"))

    fun fromJson(text: String): List<Patch> {
        val root = JSONObject(text)
        val arr = root.optJSONArray("patches") ?: return emptyList()
        val out = ArrayList<Patch>()
        for (i in 0 until arr.length()) {
            val po = arr.getJSONObject(i)
            val la = po.optJSONArray("layers") ?: JSONArray()
            val layers = ArrayList<Layer>()
            for (j in 0 until la.length()) {
                val lo = la.getJSONObject(j)
                layers.add(
                    Layer(
                        sf = lo.optString("sf"),
                        preset = lo.optInt("preset", 0),
                        presetName = lo.optString("presetName", ""),
                        volume = lo.optDouble("volume", 1.0).toFloat(),
                        pan = lo.optDouble("pan", 0.0).toFloat(),
                        transpose = lo.optInt("transpose", 0),
                        keyLow = lo.optInt("keyLow", 0),
                        keyHigh = lo.optInt("keyHigh", 127),
                        velLow = lo.optInt("velLow", 1),
                        velHigh = lo.optInt("velHigh", 127),
                        enabled = lo.optBoolean("enabled", true),
                        type = lo.optInt("type", 0),
                        synth = SynthParams.fromJson(lo.optJSONObject("synth")),
                        sendChorus = lo.optDouble("sendChorus", 0.0).toFloat(),
                        sendDelay = lo.optDouble("sendDelay", 0.0).toFloat(),
                        sendReverb = lo.optDouble("sendReverb", 0.0).toFloat(),
                        releaseSec = lo.optDouble("releaseSec", -1.0).toFloat(),
                        sustainPedal = lo.optBoolean("sustainPedal", true),
                        id = lo.optString("id", "").ifEmpty { UUID.randomUUID().toString() },
                        filterType = lo.optInt("filterType", 0),
                        cutoff = lo.optDouble("cutoff", 8000.0).toFloat(),
                        resonance = lo.optDouble("resonance", 0.1).toFloat(),
                        attackSec = lo.optDouble("attackSec", -1.0).toFloat()
                    )
                )
            }
            out.add(Patch(id = po.optString("id", UUID.randomUUID().toString()), name = po.optString("name", "Patch"), layers = layers, fx = FxParams.fromJson(po.optJSONObject("fx"))))
        }
        return out
    }
}

class PatchStore(ctx: Context) {
    private val file = File(ctx.filesDir, "patches.json")

    fun load(): List<Patch> = try {
        if (file.exists()) PatchJson.fromJson(file.readText()) else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    fun save(list: List<Patch>) {
        try {
            val tmp = File(file.parentFile, "patches.json.tmp")
            tmp.writeText(PatchJson.toJson(list))
            if (!tmp.renameTo(file)) file.writeText(PatchJson.toJson(list))
        } catch (e: Exception) {
            // ignore
        }
    }
}

fun noteName(n: Int): String {
    val names = arrayOf("C", "C#", "D", "D#", "E", "F", "F#", "G", "G#", "A", "A#", "B")
    return names[n % 12] + (n / 12 - 1)
}

class SetListStore(ctx: Context) {
    private val file = File(ctx.filesDir, "setlists.json")

    fun load(): List<SetList> = try {
        if (file.exists()) PatchJson.setListsFromJson(JSONObject(file.readText()).optJSONArray("setlists")) else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    fun save(list: List<SetList>) {
        try {
            val root = JSONObject()
            root.put("setlists", PatchJson.setListsToJson(list))
            val tmp = File(file.parentFile, "setlists.json.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) file.writeText(root.toString())
        } catch (e: Exception) {
            // ignore
        }
    }
}

class PerformanceStore(ctx: Context) {
    private val file = File(ctx.filesDir, "performances.json")

    fun load(): List<Performance> = try {
        if (file.exists()) PatchJson.performancesFromText(file.readText()) else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    fun save(list: List<Performance>) {
        try {
            val root = JSONObject()
            root.put("performances", PatchJson.performancesToJson(list))
            val tmp = File(file.parentFile, "performances.json.tmp")
            tmp.writeText(root.toString())
            if (!tmp.renameTo(file)) file.writeText(root.toString())
        } catch (e: Exception) {
            // ignore
        }
    }
}

/** Accepts 48, 48.5, 0:48, 0:48.25, 1:05.5 (comma works as a decimal point). Returns null if it can't be read. */
fun parseTime(input: String): Float? {
    val t = input.trim().replace(',', '.')
    if (t.isEmpty()) return null
    return try {
        val parts = t.split(":")
        when (parts.size) {
            1 -> parts[0].toFloat()
            2 -> parts[0].trim().toInt() * 60f + parts[1].toFloat()
            else -> null
        }
    } catch (e: NumberFormatException) {
        null
    }
}

/** m:ss.ss (two decimals) for exact editing. */
fun fmtCue2(sec: Float): String {
    val t = if (sec < 0f) 0f else sec
    val m = (t / 60f).toInt()
    val s = t - m * 60f
    return "%d:%05.2f".format(m, s)
}

fun fmtCue(sec: Float): String {
    val t = if (sec < 0f) 0f else sec
    val m = (t / 60f).toInt()
    val s = t - m * 60f
    return "%d:%04.1f".format(m, s)
}
