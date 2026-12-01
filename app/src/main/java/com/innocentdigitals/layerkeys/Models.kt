package com.innocentdigitals.layerkeys

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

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
    val enabled: Boolean = true
)

data class Patch(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val layers: List<Layer> = emptyList()
)

object PatchJson {
    fun toJson(patches: List<Patch>): String {
        val root = JSONObject()
        root.put("version", 1)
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
                la.put(lo)
            }
            po.put("layers", la)
            arr.put(po)
        }
        root.put("patches", arr)
        return root.toString(2)
    }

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
                        enabled = lo.optBoolean("enabled", true)
                    )
                )
            }
            out.add(Patch(id = po.optString("id", UUID.randomUUID().toString()), name = po.optString("name", "Patch"), layers = layers))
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
