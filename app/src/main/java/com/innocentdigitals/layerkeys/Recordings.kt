package com.innocentdigitals.layerkeys

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Recordings of the app's output, stored as WAV files in app-private storage. */
class RecordingManager(ctx: Context) {
    private val dir = File(ctx.filesDir, "recordings").apply { mkdirs() }

    fun list(): List<String> =
        dir.listFiles()?.filter { it.isFile && it.name.endsWith(".wav") }?.sortedByDescending { it.lastModified() }?.map { it.name } ?: emptyList()

    fun file(name: String): File = File(dir, name)
    fun delete(name: String): Boolean = File(dir, name).delete()
    fun sizeMb(name: String): Float = File(dir, name).length() / (1024f * 1024f)

    fun newFile(): File {
        val stamp = SimpleDateFormat("yyyy-MM-dd HH-mm-ss", Locale.US).format(Date())
        return File(dir, "LayerKeys $stamp.wav")
    }
}
