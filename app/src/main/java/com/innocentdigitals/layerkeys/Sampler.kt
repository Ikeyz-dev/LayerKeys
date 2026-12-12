package com.innocentdigitals.layerkeys

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import kotlin.math.max
import kotlin.math.pow

/** One playable zone of a sampler instrument (SFZ region or auto-mapped WAV). */
data class ZoneDef(
    val file: String,
    val root: Int,
    val keyLo: Int,
    val keyHi: Int,
    val velLo: Int = 1,
    val velHi: Int = 127,
    val tune: Float = 0f,
    val gainDb: Float = 0f,
    val pan: Float = 0f,
    val start: Long = 0,
    val end: Long = 0,
    val loop: Boolean = false,
    val oneShot: Boolean = false,
    val loopStart: Long = 0,
    val loopEnd: Long = 0,
    val attack: Float = 0.002f,
    val decay: Float = 0f,
    val sustain: Float = 1f,
    val release: Float = 0.25f
)

/** App-private folders of imported sampler instruments (an .sfz plus its samples, or a set of WAVs). */
class InstrumentManager(private val ctx: Context) {
    private val root = File(ctx.filesDir, "instruments").apply { mkdirs() }

    fun list(): List<String> = root.listFiles()?.filter { it.isDirectory }?.map { it.name }?.sorted() ?: emptyList()
    fun dir(name: String): File = File(root, name)
    fun exists(name: String): Boolean = name.isNotEmpty() && dir(name).isDirectory && (dir(name).listFiles()?.isNotEmpty() == true)
    fun delete(name: String) { dir(name).deleteRecursively() }

    fun displayName(uri: Uri): String? = try {
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && c.moveToFirst()) c.getString(idx) else null
        }
    } catch (e: Exception) {
        null
    }

    fun suggestName(uris: List<Uri>): String {
        val names = uris.mapNotNull { displayName(it) }
        val sfz = names.firstOrNull { it.lowercase().endsWith(".sfz") }
        if (sfz != null) return sfz.substringBeforeLast('.')
        if (names.isEmpty()) return "Sampler"
        var prefix = names[0].substringBeforeLast('.')
        for (n in names) {
            val b = n.substringBeforeLast('.')
            var i = 0
            while (i < prefix.length && i < b.length && prefix[i] == b[i]) i++
            prefix = prefix.substring(0, i)
        }
        prefix = prefix.trimEnd('_', '-', ' ', '.', '0', '1', '2', '3', '4', '5', '6', '7', '8', '9')
        return if (prefix.length >= 3) prefix else "Sampler"
    }

    /** Copies the picked files into the instrument folder. Returns how many were copied. */
    fun import(name: String, uris: List<Uri>): Int {
        val safe = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifEmpty { "Sampler" }
        val d = dir(safe)
        d.deleteRecursively()
        d.mkdirs()
        var n = 0
        for (u in uris) {
            val fn = (displayName(u) ?: "file_$n").replace(Regex("[^A-Za-z0-9._ -]"), "_")
            val input = ctx.contentResolver.openInputStream(u) ?: continue
            input.use { ins -> File(d, fn).outputStream().use { outs -> ins.copyTo(outs, 1 shl 16) } }
            n++
        }
        return n
    }

    fun safeName(name: String): String = name.replace(Regex("[^A-Za-z0-9._ -]"), "_").trim().ifEmpty { "Sampler" }
}

object InstrumentLoader {
    private val AUDIO_EXT = setOf("wav", "flac", "ogg", "mp3", "m4a", "aac")

    private fun noteToMidi(s: String): Int? {
        val t = s.trim().lowercase()
        t.toIntOrNull()?.let { return it }
        val m = Regex("^([a-g])([#b]?)(-?\\d)$").find(t) ?: return null
        val base = mapOf('c' to 0, 'd' to 2, 'e' to 4, 'f' to 5, 'g' to 7, 'a' to 9, 'b' to 11)[m.groupValues[1][0]] ?: return null
        val acc = when (m.groupValues[2]) { "#" -> 1; "b" -> -1; else -> 0 }
        return (m.groupValues[3].toInt() + 1) * 12 + base + acc
    }

    /** Parses SFZ text into zones. Supports the common opcodes; ignores everything else. */
    fun parseSfz(text: String): List<ZoneDef> {
        val clean = text.lines().joinToString("\n") { it.substringBefore("//") }
        val tokens = clean.split(Regex("\\s+")).filter { it.isNotEmpty() }
        var global = HashMap<String, String>()
        var master = HashMap<String, String>()
        var group = HashMap<String, String>()
        var region: HashMap<String, String>? = null
        var control = HashMap<String, String>()
        var target: HashMap<String, String>? = null
        var lastKey: String? = null
        val regions = ArrayList<Map<String, String>>()

        fun finishRegion() {
            val r = region ?: return
            val m = HashMap<String, String>()
            m.putAll(global); m.putAll(master); m.putAll(group); m.putAll(r)
            regions.add(m)
            region = null
        }

        for (tok in tokens) {
            if (tok.startsWith("<") && tok.endsWith(">")) {
                when (tok.lowercase()) {
                    "<control>" -> { finishRegion(); control = HashMap(); target = control }
                    "<global>" -> { finishRegion(); global = HashMap(); master = HashMap(); group = HashMap(); target = global }
                    "<master>" -> { finishRegion(); master = HashMap(); group = HashMap(); target = master }
                    "<group>" -> { finishRegion(); group = HashMap(); target = group }
                    "<region>" -> { finishRegion(); region = HashMap(); target = region }
                    else -> { finishRegion(); target = null }
                }
                lastKey = null
            } else if (tok.contains("=")) {
                val k = tok.substringBefore("=").lowercase()
                val v = tok.substringAfter("=")
                target?.put(k, v)
                lastKey = k
            } else if (lastKey != null) {
                target?.let { it[lastKey!!] = (it[lastKey!!] ?: "") + " " + tok }
            }
        }
        finishRegion()

        val out = ArrayList<ZoneDef>()
        for (r in regions) {
            val sample = r["sample"]?.trim()?.replace('\\', '/') ?: continue
            if (sample.isEmpty()) continue
            if (r["trigger"]?.lowercase() == "release") continue
            val keyAll = r["key"]?.let { noteToMidi(it) }
            val lo = keyAll ?: r["lokey"]?.let { noteToMidi(it) } ?: 0
            val hi = keyAll ?: r["hikey"]?.let { noteToMidi(it) } ?: 127
            val root = keyAll ?: r["pitch_keycenter"]?.let { noteToMidi(it) } ?: 60
            val lovel = max(1, r["lovel"]?.toIntOrNull() ?: 1)
            val hivel = (r["hivel"]?.toIntOrNull() ?: 127).coerceAtMost(127)
            val tune = (r["tune"]?.toFloatOrNull() ?: 0f) + 100f * (r["transpose"]?.toFloatOrNull() ?: 0f)
            val mode = r["loop_mode"]?.lowercase()
            out.add(
                ZoneDef(
                    file = sample.substringAfterLast('/'),
                    root = root, keyLo = lo, keyHi = hi, velLo = lovel, velHi = hivel,
                    tune = tune,
                    gainDb = r["volume"]?.toFloatOrNull() ?: 0f,
                    pan = ((r["pan"]?.toFloatOrNull() ?: 0f) / 100f).coerceIn(-1f, 1f),
                    start = r["offset"]?.toLongOrNull() ?: 0L,
                    end = r["end"]?.toLongOrNull() ?: 0L,
                    loop = mode == "loop_continuous" || mode == "loop_sustain",
                    oneShot = mode == "one_shot",
                    loopStart = r["loop_start"]?.toLongOrNull() ?: 0L,
                    loopEnd = r["loop_end"]?.toLongOrNull() ?: 0L,
                    attack = r["ampeg_attack"]?.toFloatOrNull() ?: 0.002f,
                    decay = r["ampeg_decay"]?.toFloatOrNull() ?: 0f,
                    sustain = ((r["ampeg_sustain"]?.toFloatOrNull() ?: 100f) / 100f).coerceIn(0f, 1f),
                    release = r["ampeg_release"]?.toFloatOrNull() ?: 0.25f
                )
            )
        }
        return out
    }

    /** Auto-maps WAV files named after notes (C3.wav, F#2.flac, 60.wav) across the keyboard. */
    fun autoMap(files: List<File>): List<ZoneDef> {
        val parsed = ArrayList<Pair<Int, String>>()
        for (f in files) {
            val base = f.name.substringBeforeLast('.')
            val m = Regex("([A-Ga-g][#b]?-?\\d)").findAll(base).lastOrNull()?.value
            val root = (m?.let { noteToMidi(it) })
                ?: Regex("(\\d{1,3})$").find(base)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 0..127 }
            if (root != null) parsed.add(root to f.name)
        }
        if (parsed.isEmpty()) {
            return if (files.size == 1) listOf(ZoneDef(files[0].name, 60, 0, 127)) else emptyList()
        }
        val sorted = parsed.distinctBy { it.first }.sortedBy { it.first }
        val out = ArrayList<ZoneDef>()
        for (i in sorted.indices) {
            val lo = if (i == 0) 0 else (sorted[i - 1].first + sorted[i].first) / 2 + 1
            val hi = if (i == sorted.size - 1) 127 else (sorted[i].first + sorted[i + 1].first) / 2
            out.add(ZoneDef(sorted[i].second, sorted[i].first, lo, hi))
        }
        return out
    }

    /** Decodes the instrument's samples and uploads them to the native sampler. Returns an error message or null. */
    fun load(dir: File, name: String): String? {
        val files = dir.listFiles()?.filter { it.isFile } ?: return "Instrument folder is missing."
        val byName = HashMap<String, File>()
        for (f in files) byName[f.name.lowercase()] = f
        val sfz = files.firstOrNull { it.name.lowercase().endsWith(".sfz") }
        val zones: List<ZoneDef> = if (sfz != null) parseSfz(sfz.readText())
        else autoMap(files.filter { it.extension.lowercase() in AUDIO_EXT }.sortedBy { it.name })
        if (zones.isEmpty()) {
            return if (sfz != null) "No playable regions found in the .sfz file."
            else "Could not read note names from the file names. Name samples like C3.wav or F#2.wav, or import an .sfz file."
        }

        AudioEngine.samplerClear(name)
        val loaded = HashMap<String, Pair<Int, Int>>()  // sample file -> (frames, rate)
        var added = 0
        var missing = 0
        try {
            for (z in zones) {
                val f = byName[z.file.lowercase()]
                if (f == null) { missing++; continue }
                val key = "$name/${f.name}"
                if (!loaded.containsKey(f.name)) {
                    val d = AudioDecoder.decode(f)
                    AudioEngine.samplerLoadSample(key, d.samples, d.frames, d.sampleRate)
                    loaded[f.name] = d.frames to d.sampleRate
                }
                val frames = loaded.getValue(f.name).first
                var loopEnd = z.loopEnd
                if (z.loop && loopEnd <= 0) loopEnd = frames.toLong()
                val gain = 10.0.pow(z.gainDb / 20.0).toFloat()
                val p = floatArrayOf(
                    z.root.toFloat(), z.keyLo.toFloat(), z.keyHi.toFloat(), z.velLo.toFloat(), z.velHi.toFloat(),
                    z.tune, gain, z.pan, z.start.toFloat(), z.end.toFloat(), z.loopStart.toFloat(), loopEnd.toFloat(),
                    z.attack, z.decay, z.sustain, z.release
                )
                if (AudioEngine.samplerAddZone(name, key, p, z.loop, z.oneShot)) added++
            }
        } catch (e: Throwable) {
            AudioEngine.samplerClear(name)
            return "Could not load samples: ${e.message ?: e.javaClass.simpleName}"
        }
        if (added == 0) {
            AudioEngine.samplerClear(name)
            return "None of the samples referenced by the instrument were found. Select the .sfz and all its sample files together when importing."
        }
        return if (missing > 0) "Loaded $added zones, $missing skipped because their sample files were not imported." else null
    }
}
