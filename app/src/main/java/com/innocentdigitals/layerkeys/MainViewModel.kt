package com.innocentdigitals.layerkeys

import android.app.Application
import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.Executors

enum class Screen { PERFORM, PATCHES, SETTINGS }

data class OutputDevice(val id: Int, val label: String)

class MainViewModel(app: Application) : AndroidViewModel(app), MidiHandler.Listener {

    private val ctx: Context = app.applicationContext
    private val settingsStore = SettingsStore(ctx)
    private val patchStore = PatchStore(ctx)
    val sfManager = SoundFontManager(ctx)
    private val engineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val midi = MidiHandler(ctx, this)

    var settings by mutableStateOf(settingsStore.load())
        private set
    val patches = mutableStateListOf<Patch>()
    var activePatchId by mutableStateOf<String?>(null)
        private set
    var draft by mutableStateOf<Patch?>(null)
        private set
    var screen by mutableStateOf(Screen.PERFORM)
        private set
    val soundFonts = mutableStateListOf<String>()
    var message by mutableStateOf<String?>(null)
    var streamInfo by mutableStateOf("Starting audio...")
        private set
    var loading by mutableStateOf(false)
        private set
    val midiDevices = mutableStateListOf<MidiDeviceEntry>()
    var midiConnected by mutableStateOf<String?>(null)
        private set
    val outputDevices = mutableStateListOf<OutputDevice>()

    @Volatile private var patchRequest = 0

    init {
        patches.addAll(patchStore.load())
        activePatchId = settingsStore.lastPatchId?.takeIf { id -> patches.any { it.id == id } } ?: patches.firstOrNull()?.id
        refreshSoundFonts()
        refreshOutputs()
        audioManager.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) { refreshOutputs() }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) { refreshOutputs() }
        }, mainHandler)
        startEngine()
        applyPatch(activePatch())
        midi.start()
        refreshMidi()
        autoConnectMidi()
        if (settings.preload) preload()
    }

    // ---------------- navigation ----------------
    fun navigate(target: Screen) {
        if (target == screen) return
        val leavingEditor = screen == Screen.PATCHES && draft != null
        screen = target
        if (leavingEditor) applyPatch(activePatch())
        if (target == Screen.PATCHES && draft != null) applyPatch(draft)
    }

    // ---------------- engine ----------------
    fun startEngine() {
        val s = settings
        viewModelScope.launch(engineDispatcher) {
            AudioEngine.setMasterGain(s.masterGain)
            val ok = AudioEngine.start(s)
            val info = AudioEngine.info()
            withContext(Dispatchers.Main) {
                streamInfo = info
                if (!ok) message = "Audio failed to start. Try another output device or Shared mode in Settings."
            }
        }
    }

    fun refreshInfo() {
        viewModelScope.launch(engineDispatcher) {
            val info = AudioEngine.info()
            withContext(Dispatchers.Main) { streamInfo = info }
        }
    }

    fun updateSettings(n: AppSettings) {
        val old = settings
        settings = n
        settingsStore.save(n)
        if (n.masterGain != old.masterGain) AudioEngine.setMasterGain(n.masterGain)
        val restart = old.perfMode != n.perfMode || old.sharing != n.sharing || old.api != n.api ||
            old.sampleRate != n.sampleRate || old.bursts != n.bursts || old.adaptive != n.adaptive ||
            old.outputDeviceId != n.outputDeviceId
        if (restart) startEngine()
        if (old.maxVoices != n.maxVoices) applyPatch(if (draft != null && screen == Screen.PATCHES) draft else activePatch())
    }

    fun panic() = AudioEngine.allNotesOff()

    fun freeMemory() {
        viewModelScope.launch(engineDispatcher) {
            AudioEngine.clearCache()
            withContext(Dispatchers.Main) { toast("Unused SoundFonts unloaded") }
        }
    }

    private fun preload() {
        val names = patches.flatMap { p -> p.layers.map { it.sf } }.toSet().filter { sfManager.exists(it) }
        if (names.isEmpty()) return
        viewModelScope.launch(engineDispatcher) {
            withContext(Dispatchers.Main) { loading = true }
            for (n in names) AudioEngine.loadSoundFont(sfManager.path(n))
            withContext(Dispatchers.Main) { loading = false }
        }
    }

    // ---------------- patches ----------------
    fun activePatch(): Patch? = patches.firstOrNull { it.id == activePatchId }

    private fun applyPatch(p: Patch?) {
        val req = ++patchRequest
        val maxV = settings.maxVoices
        viewModelScope.launch(engineDispatcher) {
            if (req != patchRequest) return@launch
            val needsLoad = p?.layers?.any { it.enabled && sfManager.exists(it.sf) && !AudioEngine.isCached(sfManager.path(it.sf)) } ?: false
            if (needsLoad) withContext(Dispatchers.Main) { loading = true }
            AudioEngine.setPatch(p, { sfManager.path(it) }, { sfManager.exists(it) }, maxV)
            if (needsLoad) withContext(Dispatchers.Main) { loading = false }
        }
    }

    fun selectPatch(id: String) {
        val p = patches.firstOrNull { it.id == id } ?: return
        activePatchId = id
        settingsStore.lastPatchId = id
        applyPatch(p)
    }

    private fun selectPatchByIndex(i: Int) {
        if (i in patches.indices && draft == null) selectPatch(patches[i].id)
    }

    private fun persist() {
        val snapshot = patches.toList()
        viewModelScope.launch(Dispatchers.IO) { patchStore.save(snapshot) }
    }

    fun newPatch() {
        val p = Patch(name = "Patch ${patches.size + 1}")
        draft = p
        applyPatch(p)
    }

    fun editPatch(id: String) {
        val p = patches.firstOrNull { it.id == id } ?: return
        draft = p
        applyPatch(p)
    }

    fun updateDraft(p: Patch, preview: Boolean = true) {
        draft = p
        if (preview) applyPatch(p)
    }

    fun saveDraft() {
        val d = draft ?: return
        val i = patches.indexOfFirst { it.id == d.id }
        if (i >= 0) patches[i] = d else patches.add(d)
        persist()
        draft = null
        if (activePatchId == null) {
            activePatchId = d.id
            settingsStore.lastPatchId = d.id
        }
        applyPatch(activePatch())
    }

    fun cancelDraft() {
        draft = null
        applyPatch(activePatch())
    }

    fun deletePatch(id: String) {
        patches.removeAll { it.id == id }
        if (activePatchId == id) {
            activePatchId = patches.firstOrNull()?.id
            settingsStore.lastPatchId = activePatchId
            applyPatch(activePatch())
        }
        persist()
    }

    fun duplicatePatch(id: String) {
        val p = patches.firstOrNull { it.id == id } ?: return
        val i = patches.indexOf(p)
        patches.add(i + 1, p.copy(id = UUID.randomUUID().toString(), name = p.name + " copy"))
        persist()
    }

    fun movePatch(id: String, delta: Int) {
        val i = patches.indexOfFirst { it.id == id }
        val j = i + delta
        if (i < 0 || j !in patches.indices) return
        val p = patches.removeAt(i)
        patches.add(j, p)
        persist()
    }

    suspend fun loadPresetNames(sf: String): List<String> {
        withContext(Dispatchers.Main) { loading = true }
        val names = withContext(engineDispatcher) { AudioEngine.presetNames(sfManager.path(sf)) }
        withContext(Dispatchers.Main) { loading = false }
        return names
    }

    // ---------------- soundfonts ----------------
    fun refreshSoundFonts() {
        soundFonts.clear()
        soundFonts.addAll(sfManager.list())
    }

    fun importSoundFonts(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) { loading = true }
            var ok = 0
            var bad = 0
            for (u in uris) {
                try {
                    if (sfManager.import(u) != null) ok++ else bad++
                } catch (e: Exception) {
                    bad++
                }
            }
            withContext(Dispatchers.Main) {
                loading = false
                refreshSoundFonts()
                toast("Imported $ok SoundFont(s)" + if (bad > 0) ", $bad skipped (not a valid .sf2)" else "")
            }
        }
    }

    fun deleteSoundFont(name: String) {
        sfManager.delete(name)
        refreshSoundFonts()
        viewModelScope.launch(engineDispatcher) { AudioEngine.clearCache() }
        applyPatch(if (draft != null && screen == Screen.PATCHES) draft else activePatch())
    }

    fun exportPatches(uri: Uri) {
        val json = PatchJson.toJson(patches.toList())
        viewModelScope.launch(Dispatchers.IO) {
            try {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                withContext(Dispatchers.Main) { toast("Patches exported") }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { toast("Export failed: ${e.message}") }
            }
        }
    }

    fun importPatches(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                val list = PatchJson.fromJson(text).map { it.copy(id = UUID.randomUUID().toString()) }
                withContext(Dispatchers.Main) {
                    patches.addAll(list)
                    if (activePatchId == null) activePatchId = patches.firstOrNull()?.id
                    persist()
                    toast("Imported ${list.size} patch(es)")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { toast("Import failed: not a LayerKeys patch file") }
            }
        }
    }

    // ---------------- MIDI ----------------
    fun refreshMidi() {
        midiDevices.clear()
        midiDevices.addAll(midi.listDevices())
    }

    fun connectMidi(entry: MidiDeviceEntry) = midi.connect(entry)

    fun disconnectMidi() {
        midi.disconnect()
        midiConnected = null
    }

    private fun autoConnectMidi() {
        if (midiConnected != null) return
        val saved = settings.midiDevice
        val match = if (saved.isNotEmpty()) midiDevices.firstOrNull { it.name == saved }
        else midiDevices.singleOrNull { it.kind == "USB" }
        if (match != null) midi.connect(match)
    }

    override fun onProgramChange(program: Int) {
        if (!settings.programChange) return
        mainHandler.post { selectPatchByIndex(program) }
    }

    override fun onDevicesChanged() {
        refreshMidi()
        autoConnectMidi()
    }

    override fun onConnection(name: String?, error: String?) {
        mainHandler.post {
            midiConnected = name
            if (name != null && settings.midiDevice != name) updateSettings(settings.copy(midiDevice = name))
            if (error != null) message = error
        }
    }

    // ---------------- audio outputs ----------------
    fun refreshOutputs() {
        val list = ArrayList<OutputDevice>()
        list.add(OutputDevice(0, "System default"))
        for (d in audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)) {
            val label = when (d.type) {
                AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> "Phone speaker"
                AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired headphones"
                AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_ACCESSORY -> "USB audio"
                AudioDeviceInfo.TYPE_BLUETOOTH_A2DP -> "Bluetooth (high latency)"
                AudioDeviceInfo.TYPE_HDMI -> "HDMI"
                AudioDeviceInfo.TYPE_LINE_ANALOG, AudioDeviceInfo.TYPE_LINE_DIGITAL -> "Line out"
                else -> null
            }
            if (label != null) list.add(OutputDevice(d.id, "$label: ${d.productName}"))
        }
        outputDevices.clear()
        outputDevices.addAll(list)
    }

    private fun toast(t: String) {
        mainHandler.post { Toast.makeText(ctx, t, Toast.LENGTH_SHORT).show() }
    }

    override fun onCleared() {
        midi.stop()
        AudioEngine.stop()
        super.onCleared()
    }
}
