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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.Executors

enum class Screen { PERFORM, PATCHES, PLAYER, SETTINGS }

data class OutputDevice(val id: Int, val label: String)

class MainViewModel(app: Application) : AndroidViewModel(app), MidiHandler.Listener {

    private val ctx: Context = app.applicationContext
    private val settingsStore = SettingsStore(ctx)
    private val patchStore = PatchStore(ctx)
    private val setListStore = SetListStore(ctx)
    private val playerStore = PlayerStore(ctx)
    private val performanceStore = PerformanceStore(ctx)
    val sfManager = SoundFontManager(ctx)
    val audioLibrary = AudioLibrary(ctx)
    val instManager = InstrumentManager(ctx)
    private val recManager = RecordingManager(ctx)
    private val engineDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val midi = MidiHandler.get(ctx)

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
    val instruments = mutableStateListOf<String>()
    var pendingInstrumentUris by mutableStateOf<List<Uri>?>(null)
        private set
    var pendingInstrumentName by mutableStateOf("")
    var message by mutableStateOf<String?>(null)
    var streamInfo by mutableStateOf("Starting audio...")
        private set
    var loading by mutableStateOf(false)
        private set
    val midiDevices = mutableStateListOf<MidiDeviceEntry>()
    var midiConnected by mutableStateOf<String?>(null)
        private set
    val outputDevices = mutableStateListOf<OutputDevice>()

    // setlists
    val setLists = mutableStateListOf<SetList>()
    var activeSetListId by mutableStateOf<String?>(null)
        private set
    var layoutEditId by mutableStateOf<String?>(null)
        private set

    // stem / loop player
    val audioFiles = mutableStateListOf<String>()
    var playerBusy by mutableStateOf(false)
        private set

    // performances ("machine" mode) and app mode
    val performances = mutableStateListOf<Performance>()
    var activePerformanceId by mutableStateOf<String?>(null)
        private set
    var perfEditId by mutableStateOf<String?>(null)
        private set
    var mode by mutableStateOf(settingsStore.lastMode)   // 0 = scenarios, 1 = performances
        private set
    var locked by mutableStateOf(false)
    var perfPreparing by mutableStateOf(false)
        private set
    var perfCueIndex by mutableStateOf(-1)
        private set
    var metroOn by mutableStateOf(false)
        private set
    val recordings = mutableStateListOf<String>()

    // quick live mix: per-layer volume tweaks made on the Play screen (kept separately from the saved patch)
    val mixOverrides = mutableStateMapOf<String, Float>()
    var mixPatchId by mutableStateOf<String?>(null)
        private set
    private val mixPrefs = app.applicationContext.getSharedPreferences("mix", Context.MODE_PRIVATE)
    var libTab by mutableStateOf(0)
    var showSetup by mutableStateOf(false)
        private set
    var recording by mutableStateOf(false)
        private set
    var recSeconds by mutableStateOf(0f)
        private set
    private var currentRecName: String? = null
    private val tapTimes = ArrayList<Long>()
    private var countInJob: Job? = null
    private var countInTurnedMetroOn = false

    @Volatile private var tickCues: List<Cue> = emptyList()
    @Volatile private var lastCueIdx = -1
    @Volatile private var playerToken = 0
    @Volatile private var patchRequest = 0

    init {
        patches.addAll(patchStore.load())
        if (patches.isNotEmpty()) persist()   // makes sure every layer has a stable id saved
        loadMix()
        loadSetLists()
        performances.addAll(performanceStore.load())
        activePerformanceId = settingsStore.lastPerformanceId?.takeIf { id -> performances.any { it.id == id } } ?: performances.firstOrNull()?.id
        activePatchId = settingsStore.lastPatchId?.takeIf { id -> patches.any { it.id == id } }
            ?: activeSetList()?.tiles?.firstOrNull()?.patchId
            ?: patches.firstOrNull()?.id
        showSetup = !settingsStore.setupDone && patches.isEmpty()
        refreshSoundFonts()
        refreshInstruments()
        refreshRecordings()
        refreshAudioFiles()
        refreshOutputs()
        audioManager.registerAudioDeviceCallback(object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) { refreshOutputs() }
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) { refreshOutputs() }
        }, mainHandler)

        // The engine may already be running (process kept alive in the background): do not interrupt it.
        val wasRunning = AudioEngine.isRunning()
        if (wasRunning) {
            refreshInfo()
        } else {
            startEngine()
            applyPatch(activePatch(), smooth = false)
        }
        AudioEngine.playerMaster(PlayerSession.master)
        AudioEngine.setTranspose(settings.transpose)
        AudioEngine.playerTempo(PlayerSession.tempo)
        pushMetro()
        pushSections()

        midi.listener = this
        midi.start()
        midiConnected = midi.connectedName
        refreshMidi()
        autoConnectMidi()

        if (settings.backgroundPlay) PlaybackService.start(ctx)
        if (settings.preload) preload()
        startTicker()
        if (!PlayerSession.restored) {
            PlayerSession.restored = true
            val ap = activePerformance()
            if (mode == 1 && ap != null) activatePerformance(ap) else loadFreeSession()
        } else {
            tickCues = if (mode == 1) (activePerformance()?.cues ?: emptyList()) else emptyList()
        }
    }

    // ---------------- navigation ----------------
    fun navigate(target: Screen) {
        if (target == screen) return
        val leavingEditor = screen == Screen.PATCHES && draft != null
        screen = target
        if (leavingEditor) applyPatch(activePatch(), smooth = false)
        if (target == Screen.PATCHES && draft != null) applyPatch(draft, smooth = false)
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
                else applyPatch(if (draft != null && screen == Screen.PATCHES) draft else activePatch(), smooth = false)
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
        if (n.transpose != old.transpose) AudioEngine.setTranspose(n.transpose)
        if (n.sectionLoops != old.sectionLoops) pushSections()
        if (n.metroBpm != old.metroBpm || n.metroBeats != old.metroBeats || n.metroSub != old.metroSub ||
            n.metroSound != old.metroSound || n.metroVol != old.metroVol || n.metroFollow != old.metroFollow
        ) pushMetro()
        val restart = old.perfMode != n.perfMode || old.sharing != n.sharing || old.api != n.api ||
            old.sampleRate != n.sampleRate || old.bursts != n.bursts || old.adaptive != n.adaptive ||
            old.outputDeviceId != n.outputDeviceId
        if (restart) startEngine()
        if (old.maxVoices != n.maxVoices) applyPatch(if (draft != null && screen == Screen.PATCHES) draft else activePatch(), smooth = false)
        if (old.backgroundPlay != n.backgroundPlay) {
            if (n.backgroundPlay) PlaybackService.start(ctx) else PlaybackService.stop(ctx)
        }
    }

    fun panic() = AudioEngine.allNotesOff()

    /** Transposes everything the keys play, across all patches, until changed. */
    fun changeTranspose(delta: Int) {
        val n = (settings.transpose + delta).coerceIn(-12, 12)
        if (n != settings.transpose) updateSettings(settings.copy(transpose = n))
    }

    fun resetTranspose() {
        if (settings.transpose != 0) updateSettings(settings.copy(transpose = 0))
    }

    fun freeMemory() {
        viewModelScope.launch(engineDispatcher) {
            AudioEngine.clearCache()
            AudioEngine.samplerClearAll()
            withContext(Dispatchers.Main) { toast("Unused SoundFonts and instruments unloaded") }
        }
    }

    private fun preload() {
        val names = patches.flatMap { p -> p.layers.filter { it.type == 0 }.map { it.sf } }.toSet().filter { sfManager.exists(it) }
        if (names.isEmpty()) return
        viewModelScope.launch(engineDispatcher) {
            withContext(Dispatchers.Main) { loading = true }
            for (n in names) AudioEngine.loadSoundFont(sfManager.path(n))
            withContext(Dispatchers.Main) { loading = false }
        }
    }

    // ---------------- patches ----------------
    fun activePatch(): Patch? = patches.firstOrNull { it.id == activePatchId }

    private fun applyPatch(patchIn: Patch?, smooth: Boolean) {
        val p = patchIn?.let { withMix(it) }
        val req = ++patchRequest
        val maxV = settings.maxVoices
        viewModelScope.launch(engineDispatcher) {
            if (req != patchRequest) return@launch
            val sfNeeds = p?.layers?.any { it.enabled && it.type == 0 && sfManager.exists(it.sf) && !AudioEngine.isCached(sfManager.path(it.sf)) } ?: false
            val instNeeds = p?.layers?.filter { it.enabled && it.type == 2 && instManager.exists(it.sf) && !AudioEngine.samplerHas(it.sf) }?.map { it.sf }?.toSet() ?: emptySet()
            val needsLoad = sfNeeds || instNeeds.isNotEmpty()
            if (needsLoad) withContext(Dispatchers.Main) { loading = true }
            for (n in instNeeds) {
                val err = InstrumentLoader.load(instManager.dir(n), n)
                if (err != null) withContext(Dispatchers.Main) { toast(err) }
            }
            AudioEngine.setPatch(
                p,
                { l -> if (l.type == 2) l.sf else sfManager.path(l.sf) },
                { l -> when (l.type) { 0 -> sfManager.exists(l.sf); 1 -> true; else -> instManager.exists(l.sf) && AudioEngine.samplerHas(l.sf) } },
                maxV, smooth
            )
            // the patch was rebuilt from a snapshot: re-send the editor's current values so nothing you moved meanwhile is lost
            val d = draft
            if (d != null && p != null && p.id == d.id) {
                d.layers.forEach { AudioEngine.liveLayer(it); AudioEngine.liveSynth(it) }
                AudioEngine.liveFx(d.fx)
            }
            // re-send any live-mix volumes the player moved while the patch was being rebuilt
            if (p != null && draft?.id != p.id) {
                p.layers.forEach { l -> mixOverrides[l.id]?.let { v -> AudioEngine.liveLayer(l.copy(volume = v)) } }
            }
            if (needsLoad) withContext(Dispatchers.Main) { loading = false }
        }
    }

    // ---------------- quick live mix ----------------
    private fun withMix(p: Patch): Patch {
        if (mixOverrides.isEmpty() || draft?.id == p.id) return p
        return p.copy(layers = p.layers.map { l -> mixOverrides[l.id]?.let { l.copy(volume = it) } ?: l })
    }

    private fun loadMix() {
        try {
            val o = org.json.JSONObject(mixPrefs.getString("overrides", "{}") ?: "{}")
            val ids = patches.flatMap { it.layers.map { l -> l.id } }.toSet()
            for (k in o.keys()) if (k in ids) mixOverrides[k] = o.getDouble(k).toFloat()
        } catch (e: Exception) { }
    }

    private fun saveMix() {
        val o = org.json.JSONObject()
        for ((k, v) in mixOverrides) o.put(k, v.toDouble())
        mixPrefs.edit().putString("overrides", o.toString()).apply()
    }

    fun effectiveVolume(l: Layer): Float = mixOverrides[l.id] ?: l.volume

    fun hasMix(patchId: String): Boolean =
        patches.firstOrNull { it.id == patchId }?.layers?.any { mixOverrides.containsKey(it.id) } == true

    /** Press and hold a tile: switch to that patch and open its live mixer. */
    fun openMix(patchId: String) {
        if (patches.none { it.id == patchId }) return
        selectPatch(patchId)
        mixPatchId = patchId
    }

    fun closeMix() { mixPatchId = null }

    fun setMixVolume(layer: Layer, v: Float) {
        val value = v.coerceIn(0f, 1.5f)
        if (Math.abs(value - layer.volume) < 0.005f) mixOverrides.remove(layer.id) else mixOverrides[layer.id] = value
        AudioEngine.liveLayer(layer.copy(volume = value))
    }

    fun commitMix() = saveMix()

    /** Back to the volumes saved in the patch. */
    fun resetMix(patchId: String) {
        val pt = patches.firstOrNull { it.id == patchId } ?: return
        pt.layers.forEach { mixOverrides.remove(it.id); AudioEngine.liveLayer(it) }
        saveMix()
        toast("Back to the saved mix")
    }

    /** Make the tweaked volumes the patch's saved volumes. */
    fun saveMixToPatch(patchId: String) {
        val i = patches.indexOfFirst { it.id == patchId }
        if (i < 0) return
        val pt = patches[i]
        patches[i] = pt.copy(layers = pt.layers.map { l -> mixOverrides[l.id]?.let { l.copy(volume = it) } ?: l })
        pt.layers.forEach { mixOverrides.remove(it.id) }
        persist()
        saveMix()
        toast("Mix saved to the patch")
    }

    /** Performance switch: the previous patch's notes ring out instead of cutting off. */
    fun selectPatch(id: String) {
        val p = patches.firstOrNull { it.id == id } ?: return
        activePatchId = id
        settingsStore.lastPatchId = id
        applyPatch(p, smooth = true)
    }

    private fun selectPatchByIndex(i: Int) {
        val tiles = activeSetList()?.tiles ?: return
        if (i in tiles.indices && draft == null) selectPatch(tiles[i].patchId)
    }

    private fun persist() {
        val snapshot = patches.toList()
        viewModelScope.launch(Dispatchers.IO) { patchStore.save(snapshot) }
    }

    fun newPatch() {
        val p = Patch(name = "Patch ${patches.size + 1}")
        draft = p
        applyPatch(p, smooth = false)
    }

    fun editPatch(id: String) {
        val p = patches.firstOrNull { it.id == id } ?: return
        draft = p
        applyPatch(p, smooth = false)
    }

    fun updateDraft(p: Patch, preview: Boolean = true) {
        draft = p
        if (preview) applyPatch(p, smooth = false)
    }

    fun saveDraft() {
        val d = draft ?: return
        val i = patches.indexOfFirst { it.id == d.id }
        if (i >= 0) {
            patches[i] = d
        } else {
            patches.add(d)
            addTileToActive(d.id)
        }
        d.layers.forEach { mixOverrides.remove(it.id) }
        saveMix()
        persist()
        draft = null
        if (activePatchId == null) {
            activePatchId = d.id
            settingsStore.lastPatchId = d.id
        }
        applyPatch(activePatch(), smooth = false)
    }

    fun cancelDraft() {
        draft = null
        applyPatch(activePatch(), smooth = false)
    }

    fun deletePatch(id: String) {
        patches.firstOrNull { it.id == id }?.layers?.forEach { mixOverrides.remove(it.id) }
        saveMix()
        patches.removeAll { it.id == id }
        for (i in setLists.indices) {
            val sl = setLists[i]
            if (sl.tiles.any { it.patchId == id }) setLists[i] = sl.copy(tiles = sl.tiles.filter { it.patchId != id })
        }
        persistSetLists()
        for (i in performances.indices) {
            val pf = performances[i]
            if (pf.cues.any { it.patchId == id }) performances[i] = pf.copy(cues = pf.cues.filter { it.patchId != id })
        }
        persistPerformances()
        if (activePatchId == id) {
            activePatchId = activeSetList()?.tiles?.firstOrNull()?.patchId ?: patches.firstOrNull()?.id
            settingsStore.lastPatchId = activePatchId
            applyPatch(activePatch(), smooth = false)
        }
        persist()
    }

    fun duplicatePatch(id: String) {
        val p = patches.firstOrNull { it.id == id } ?: return
        val i = patches.indexOf(p)
        val copy = p.copy(id = UUID.randomUUID().toString(), name = p.name + " copy")
        patches.add(i + 1, copy)
        addTileToActive(copy.id)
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

    // ---------------- setlists ----------------
    private fun loadSetLists() {
        val loaded = setListStore.load()
        val ids = patches.map { it.id }.toSet()
        setLists.addAll(loaded.map { sl -> sl.copy(tiles = sl.tiles.filter { it.patchId in ids }) })
        if (setLists.isEmpty()) {
            setLists.add(SetList(name = "Main", tiles = patches.map { Tile(it.id) }))
            persistSetLists()
        }
        activeSetListId = settingsStore.lastSetListId?.takeIf { id -> setLists.any { it.id == id } } ?: setLists.first().id
    }

    private fun persistSetLists() {
        val snapshot = setLists.toList()
        viewModelScope.launch(Dispatchers.IO) { setListStore.save(snapshot) }
    }

    fun activeSetList(): SetList? = setLists.firstOrNull { it.id == activeSetListId }

    fun selectSetList(id: String) {
        if (setLists.none { it.id == id }) return
        activeSetListId = id
        settingsStore.lastSetListId = id
        if (settings.preload) {
            val sl = activeSetList() ?: return
            val sfs = sl.tiles.mapNotNull { t -> patches.firstOrNull { it.id == t.patchId } }
                .flatMap { p -> p.layers.filter { it.type == 0 }.map { it.sf } }.toSet().filter { sfManager.exists(it) }
            viewModelScope.launch(engineDispatcher) {
                for (n in sfs) AudioEngine.loadSoundFont(sfManager.path(n))
            }
        }
    }

    fun updateSetList(sl: SetList) {
        val i = setLists.indexOfFirst { it.id == sl.id }
        if (i >= 0) setLists[i] = sl
        persistSetLists()
    }

    fun newSetList() {
        val sl = SetList(name = "Scenario ${setLists.size + 1}")
        setLists.add(sl)
        selectSetList(sl.id)
        layoutEditId = sl.id
        persistSetLists()
    }

    fun duplicateSetList(id: String) {
        val sl = setLists.firstOrNull { it.id == id } ?: return
        val copy = sl.copy(id = UUID.randomUUID().toString(), name = sl.name + " copy")
        setLists.add(setLists.indexOf(sl) + 1, copy)
        persistSetLists()
    }

    fun deleteSetList(id: String) {
        if (setLists.size <= 1) {
            toast("Keep at least one scenario")
            return
        }
        setLists.removeAll { it.id == id }
        if (layoutEditId == id) layoutEditId = null
        if (activeSetListId == id) selectSetList(setLists.first().id)
        persistSetLists()
    }

    fun openLayout(id: String) { layoutEditId = id }
    fun closeLayout() { layoutEditId = null }

    fun addTileToActive(patchId: String) {
        val sl = activeSetList() ?: return
        if (sl.tiles.any { it.patchId == patchId }) return
        updateSetList(sl.copy(tiles = sl.tiles + Tile(patchId)))
    }

    // ---------------- first-run setup ----------------
    fun finishSetup() {
        settingsStore.setupDone = true
        showSetup = false
    }

    /** A ready-to-play patch using the built-in synth, so a new user hears something immediately. */
    fun createStarterPatch() {
        if (patches.any { it.name == "Warm Pad" && it.layers.firstOrNull()?.type == 1 }) {
            toast("Starter patch already exists")
            return
        }
        val (nm, sp) = SynthPresets.all[1]
        val pt = Patch(name = "Warm Pad", layers = listOf(Layer(sf = "", preset = 0, presetName = nm, type = 1, synth = sp, sendReverb = 0.3f)))
        patches.add(pt)
        addTileToActive(pt.id)
        persist()
        selectPatch(pt.id)
        toast("Starter patch ready. Play your keyboard!")
    }

    // ---------------- sampler instruments ----------------
    fun refreshInstruments() {
        instruments.clear()
        instruments.addAll(instManager.list())
    }

    fun stageInstrument(uris: List<Uri>) {
        if (uris.isEmpty()) return
        pendingInstrumentUris = uris
        pendingInstrumentName = instManager.suggestName(uris)
    }

    fun cancelInstrumentImport() { pendingInstrumentUris = null }

    fun confirmInstrumentImport() {
        val uris = pendingInstrumentUris ?: return
        val name = instManager.safeName(pendingInstrumentName)
        pendingInstrumentUris = null
        viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) { loading = true }
            try {
                AudioEngine.samplerClear(name)
                val n = instManager.import(name, uris)
                val err = withContext(engineDispatcher) { InstrumentLoader.load(instManager.dir(name), name) }
                withContext(Dispatchers.Main) {
                    refreshInstruments()
                    if (err != null && !AudioEngine.samplerHas(name)) {
                        instManager.delete(name)
                        refreshInstruments()
                        message = err
                    } else {
                        toast("Imported \"$name\" ($n files)" + if (err != null) ". $err" else "")
                    }
                }
            } catch (e: Throwable) {
                withContext(Dispatchers.Main) { message = "Import failed: ${e.message ?: e.javaClass.simpleName}" }
            } finally {
                withContext(Dispatchers.Main) { loading = false }
            }
        }
    }

    fun deleteInstrument(name: String) {
        instManager.delete(name)
        refreshInstruments()
        viewModelScope.launch(engineDispatcher) { AudioEngine.samplerClear(name) }
        applyPatch(if (draft != null && screen == Screen.PATCHES) draft else activePatch(), smooth = false)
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
        applyPatch(if (draft != null && screen == Screen.PATCHES) draft else activePatch(), smooth = false)
    }

    fun exportPatches(uri: Uri) {
        val json = PatchJson.toJson(patches.toList(), setLists.toList(), performances.toList())
        viewModelScope.launch(Dispatchers.IO) {
            try {
                ctx.contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray()) }
                withContext(Dispatchers.Main) { toast("Patches, scenarios and performances exported") }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { toast("Export failed: ${e.message}") }
            }
        }
    }

    fun importPatches(uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: ""
                val parsed = PatchJson.fromJson(text)
                val importedLists = PatchJson.setListsFromText(text)
                val importedPerfs = PatchJson.performancesFromText(text)
                val idMap = parsed.associate { it.id to UUID.randomUUID().toString() }
                val newPerfs = importedPerfs.map { pf ->
                    pf.copy(
                        id = UUID.randomUUID().toString(),
                        cues = pf.cues.mapNotNull { c -> idMap[c.patchId]?.let { c.copy(id = UUID.randomUUID().toString(), patchId = it) } }
                    )
                }
                val newPatches = parsed.map { it.copy(id = idMap.getValue(it.id)) }
                val newLists = importedLists.map { sl ->
                    sl.copy(
                        id = UUID.randomUUID().toString(),
                        tiles = sl.tiles.mapNotNull { t -> idMap[t.patchId]?.let { t.copy(patchId = it) } }
                    )
                }
                withContext(Dispatchers.Main) {
                    patches.addAll(newPatches)
                    if (newLists.isEmpty()) {
                        newPatches.forEach { addTileToActive(it.id) }
                    } else {
                        setLists.addAll(newLists)
                        persistSetLists()
                    }
                    if (activePatchId == null) activePatchId = patches.firstOrNull()?.id
                    if (newPerfs.isNotEmpty()) {
                        performances.addAll(newPerfs)
                        if (activePerformanceId == null) activePerformanceId = performances.firstOrNull()?.id
                        persistPerformances()
                    }
                    persist()
                    toast("Imported ${newPatches.size} patch(es)" + if (newLists.isNotEmpty()) " and ${newLists.size} scenario(s)" else "")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { toast("Import failed: not a LayerKeys patch file") }
            }
        }
    }

    // ---------------- stem / loop player ----------------
    fun refreshAudioFiles() {
        audioFiles.clear()
        audioFiles.addAll(audioLibrary.list())
    }

    fun importAudio(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch(Dispatchers.IO) {
            withContext(Dispatchers.Main) { playerBusy = true }
            var ok = 0
            for (u in uris) {
                try { if (audioLibrary.import(u) != null) ok++ } catch (e: Exception) { }
            }
            withContext(Dispatchers.Main) {
                playerBusy = false
                refreshAudioFiles()
                toast("Imported $ok audio file(s)")
            }
        }
    }

    fun deleteAudio(name: String) {
        PlayerSession.tracks.filter { it.file == name }.forEach { removeTrack(it.id) }
        audioLibrary.delete(name)
        refreshAudioFiles()
    }

    private suspend fun loadTrack(file: String, volume: Float, muted: Boolean, loop: Boolean, token: Int) {
        withContext(Dispatchers.Main) { playerBusy = true }
        try {
            val d = withContext(Dispatchers.IO) { AudioDecoder.decode(audioLibrary.file(file)) }
            val id = withContext(Dispatchers.IO) { AudioEngine.playerLoad(d.samples, d.frames, d.sampleRate) }
            if (id < 0) throw IllegalStateException("engine rejected the audio")
            if (token != playerToken) {
                AudioEngine.playerRemove(id)   // the player was reassigned while this file was decoding
            } else {
                AudioEngine.playerSet(id, volume, muted, loop)
                val dur = d.frames.toFloat() / d.sampleRate
                withContext(Dispatchers.Main) {
                    PlayerSession.tracks.add(PlayerTrack(id, file, dur, volume, muted, loop))
                    saveTracks()
                    pushSections()
                }
            }
        } catch (e: Throwable) {
            withContext(Dispatchers.Main) { message = "Could not load $file: ${e.message ?: e.javaClass.simpleName}" }
        } finally {
            withContext(Dispatchers.Main) { playerBusy = false }
        }
    }

    fun addTrack(file: String) {
        if (PlayerSession.tracks.any { it.file == file }) {
            toast("$file is already in the player")
            return
        }
        val tok = playerToken
        viewModelScope.launch { loadTrack(file, 1f, false, true, tok) }
    }

    private fun loadFreeSession() {
        PlayerSession.owner = 0
        PlayerSession.song = playerStore.song()
        pushSections()
        PlayerSession.master = playerStore.master()
        AudioEngine.playerMaster(PlayerSession.master)
        val tok = ++playerToken
        val saved = playerStore.load().filter { audioLibrary.exists(it.file) }
        if (saved.isEmpty()) return
        viewModelScope.launch {
            for (t in saved) loadTrack(t.file, t.volume, t.muted, t.loop, tok)
        }
    }

    private fun saveTracks() {
        if (PlayerSession.owner == 0) playerStore.save(PlayerSession.tracks.toList(), PlayerSession.master)
    }

    fun removeTrack(id: Int) {
        AudioEngine.playerRemove(id)
        PlayerSession.tracks.removeAll { it.id == id }
        pushSections()
        if (PlayerSession.tracks.isEmpty()) {
            AudioEngine.playerStop()
            PlayerSession.playing = false
            PlayerSession.position = 0f
        }
        saveTracks()
    }

    fun updateTrack(t: PlayerTrack) {
        val i = PlayerSession.tracks.indexOfFirst { it.id == t.id }
        if (i < 0) return
        PlayerSession.tracks[i] = t
        AudioEngine.playerSet(t.id, t.volume, t.muted, t.loop)
        saveTracks()
    }

    fun setPlayerMaster(g: Float) {
        PlayerSession.master = g
        AudioEngine.playerMaster(g)
        saveTracks()
    }

    fun playerToggle() {
        if (PlayerSession.tracks.isEmpty()) return
        if (countInJob != null) { cancelCountIn(); return }
        if (!PlayerSession.playing && settings.metroCountIn > 0) { startCountIn(); return }
        val p = !PlayerSession.playing
        AudioEngine.playerPlay(p)
        PlayerSession.playing = p
    }

    fun playerStopAll() {
        queuedSection = null
        cancelCountIn()
        AudioEngine.playerStop()
        PlayerSession.playing = false
        PlayerSession.position = 0f
    }

    fun playerSeek(sec: Float) {
        AudioEngine.playerSeek(sec)
        PlayerSession.position = sec
    }

    fun pollPlayer() {
        if (queuedSection != null && !AudioEngine.playerJumpPending()) queuedSection = null
        if (tapNs.isNotEmpty() && System.nanoTime() - tapNs.last() > 2_200_000_000L) { tapNs.clear(); tapCount = 0 }
        val rec = AudioEngine.recActive()
        if (rec != recording) recording = rec
        if (rec) recSeconds = AudioEngine.recSeconds()
        PlayerSession.playing = AudioEngine.playerPlaying()
        PlayerSession.position = AudioEngine.playerPosition()
    }

    // ---------------- recording ----------------
    fun refreshRecordings() {
        recordings.clear()
        recordings.addAll(recManager.list())
    }

    fun recordingFile(name: String) = recManager.file(name)
    fun recordingSizeMb(name: String) = recManager.sizeMb(name)

    fun toggleRecording() {
        if (AudioEngine.recActive()) stopRecording() else startRecording()
    }

    private fun startRecording() {
        val f = recManager.newFile()
        if (AudioEngine.recStart(f.absolutePath, settings.recMetro)) {
            currentRecName = f.name
            recording = true
            recSeconds = 0f
        } else {
            message = "Could not start recording (storage unavailable?)."
        }
    }

    fun stopRecording() {
        if (!AudioEngine.recActive()) { recording = false; return }
        val frames = AudioEngine.recStop()
        recording = false
        refreshRecordings()
        toast(if (frames > 0) "Recording saved (${currentRecName ?: ""})" else "Recording was empty")
        currentRecName = null
    }

    fun deleteRecording(name: String) {
        recManager.delete(name)
        refreshRecordings()
    }

    fun exportRecording(name: String, uri: Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                ctx.contentResolver.openOutputStream(uri)?.use { out ->
                    recManager.file(name).inputStream().use { it.copyTo(out, 1 shl 16) }
                }
                withContext(Dispatchers.Main) { toast("Recording saved") }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { toast("Save failed: ${e.message}") }
            }
        }
    }

    /** Copies a recording into the audio library so it can be played as a stem. */
    fun addRecordingToLibrary(name: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val dest = audioLibrary.file(name)
                recManager.file(name).copyTo(dest, overwrite = true)
                withContext(Dispatchers.Main) {
                    refreshAudioFiles()
                    toast("Added to the audio library")
                }
            } catch (e: Exception) {
                withContext(Dispatchers.Main) { toast("Could not add: ${e.message}") }
            }
        }
    }

    // ---------------- tempo (speed without pitch change) and metronome ----------------
    fun setTempo(t: Float) {
        val v = t.coerceIn(0.5f, 1.5f)
        PlayerSession.tempo = v
        AudioEngine.playerTempo(v)
        if (settings.metroFollow) pushMetro()
    }

    fun changeTempo(deltaPercent: Int) = setTempo(((PlayerSession.tempo * 100f).roundToInt() + deltaPercent) / 100f)
    fun resetTempo() = setTempo(1f)

    /** Original tempo of the stems currently in the player (performance or free player), 0 if not set. */
    fun currentStemBpm(): Float = PlayerSession.song.bpm

    fun setStemBpm(v: Float) = updateSong(PlayerSession.song.copy(bpm = v.coerceIn(0f, 400f)))

    /** Saves the beat grid / sections with the performance or the free player, and tells the engine. */
    fun updateSong(new: SongInfo) {
        val sorted = new.copy(sections = new.sections.sortedBy { it.startSec })
        PlayerSession.song = sorted
        if (PlayerSession.owner == 1) {
            activePerformance()?.let { updatePerformance(it.withSong(sorted), resetCue = false) }
        } else {
            playerStore.saveSong(sorted)
        }
        pushSections()
        if (settings.metroFollow) pushMetro()
    }

    fun pushSections() {
        val sc = PlayerSession.song.sections
        AudioEngine.playerSections(
            FloatArray(sc.size) { sc[it].startSec },
            IntArray(sc.size) { sc[it].action },
            PlayerSession.duration,
            settings.sectionLoops && sc.isNotEmpty()
        )
    }

    // ---------------- live sections, quantized launching and tap tempo ----------------
    var queuedSection by mutableStateOf<String?>(null)
        private set
    var selectedSection by mutableStateOf<String?>(null)
        private set
    var tapCount by mutableStateOf(0)
        private set
    private val tapNs = ArrayList<Long>()

    private fun quantSeconds(): Float {
        val s = PlayerSession.song
        if (settings.launchQuant == 5) return -1f
        val beat = if (s.bpm > 0f) 60f / s.bpm else return 0f
        return when (settings.launchQuant) {
            1 -> beat
            2 -> beat * s.beats
            3 -> beat * s.beats * 2
            4 -> beat * s.beats * 4
            else -> 0f
        }
    }

    fun sectionIndexAt(pos: Float): Int {
        var idx = -1
        val sc = PlayerSession.song.sections
        for (i in sc.indices) if (sc[i].startSec <= pos + 0.02f) idx = i
        return idx
    }

    /** Tap a section: while playing it enters on the next grid point (set by Launch quantization); when stopped it is cued. */
    fun launchSection(id: String) {
        val sec = PlayerSession.song.sections.firstOrNull { it.id == id } ?: return
        selectedSection = id
        if (!PlayerSession.playing) {
            AudioEngine.playerSeek(sec.startSec)
            PlayerSession.position = sec.startSec
            return
        }
        AudioEngine.playerJump(sec.startSec, quantSeconds(), PlayerSession.song.offsetSec)
        queuedSection = id
    }

    fun cycleLaunchQuant() = updateSettings(settings.copy(launchQuant = (settings.launchQuant + 1) % 6))

    /**
     * The TAP pad. Tap in time with the music:
     *  - while playing, the stems follow your tapped tempo, and a queued section enters right on your tap;
     *  - while stopped, tap one bar of beats and the stems start on the next beat at your tempo.
     */
    fun tapPad() {
        if (PlayerSession.tracks.isEmpty()) return
        val now = System.nanoTime()
        if (tapNs.isNotEmpty() && now - tapNs.last() > 2_000_000_000L) tapNs.clear()
        tapNs.add(now)
        if (tapNs.size > 8) tapNs.removeAt(0)
        tapCount = tapNs.size
        val song = PlayerSession.song
        val beatMs: Float? = if (tapNs.size >= 2) (tapNs.last() - tapNs.first()) / 1_000_000f / (tapNs.size - 1) else null

        if (PlayerSession.playing) {
            if (beatMs != null && song.bpm > 0f) setTempo(60000f / beatMs / song.bpm)
            val q = queuedSection
            if (q != null) {
                song.sections.firstOrNull { it.id == q }?.let { AudioEngine.playerJump(it.startSec, 0f, 0f) }
            }
            return
        }

        val need = maxOf(2, song.beats)
        if (tapNs.size >= need && beatMs != null) {
            if (song.bpm > 0f) setTempo(60000f / beatMs / song.bpm)
            val start = song.sections.firstOrNull { it.id == selectedSection }?.startSec
            if (start != null) {
                AudioEngine.playerSeek(start)
                PlayerSession.position = start
            }
            AudioEngine.playerStartAt(beatMs)    // the music enters one beat after your last tap
            PlayerSession.playing = true
            tapNs.clear()
            tapCount = 0
        }
    }

    // section editing
    private val sectionNames = listOf("Intro", "Verse", "Pre-chorus", "Chorus", "Verse 2", "Bridge", "Chorus 2", "Solo", "Outro")

    fun addSectionAtPlayhead() {
        val s = PlayerSession.song
        var t = PlayerSession.position
        if (s.bpm > 0f) {
            val beat = 60f / s.bpm
            t = Math.round((t - s.offsetSec) / beat) * beat + s.offsetSec
        }
        t = (Math.round(t.coerceAtLeast(0f) * 100f) / 100f)
        val name = sectionNames[s.sections.size % sectionNames.size]
        updateSong(s.copy(sections = s.sections + Section(name = name, startSec = t)))
    }

    fun updateSection(sec: Section) {
        val s = PlayerSession.song
        updateSong(s.copy(sections = s.sections.map { if (it.id == sec.id) sec.copy(startSec = sec.startSec.coerceAtLeast(0f)) else it }))
    }

    fun removeSection(id: String) {
        val s = PlayerSession.song
        updateSong(s.copy(sections = s.sections.filter { it.id != id }))
    }

    fun barSeconds(): Float {
        val s = PlayerSession.song
        return if (s.bpm > 0f) 60f / s.bpm * s.beats else 2f
    }

    fun beatSeconds(): Float {
        val s = PlayerSession.song
        return if (s.bpm > 0f) 60f / s.bpm else 0.5f
    }

    fun effectiveMetroBpm(): Float {
        val sb = currentStemBpm()
        return if (settings.metroFollow && sb > 0f) sb * PlayerSession.tempo else settings.metroBpm.toFloat()
    }

    private fun pushMetro() {
        AudioEngine.metroConfig(effectiveMetroBpm().coerceIn(20f, 400f), settings.metroBeats, settings.metroSub, settings.metroSound, settings.metroVol)
        AudioEngine.metroEnable(metroOn)
    }

    fun setMetro(on: Boolean) {
        metroOn = on
        pushMetro()
    }

    fun toggleMetro() = setMetro(!metroOn)

    fun changeMetroBpm(delta: Int) {
        updateSettings(settings.copy(metroBpm = (settings.metroBpm + delta).coerceIn(30, 300), metroFollow = false))
    }

    fun tapTempo() {
        val now = System.currentTimeMillis()
        if (tapTimes.isNotEmpty() && now - tapTimes.last() > 2500) tapTimes.clear()
        tapTimes.add(now)
        if (tapTimes.size > 6) tapTimes.removeAt(0)
        if (tapTimes.size >= 2) {
            val avg = (tapTimes.last() - tapTimes.first()).toFloat() / (tapTimes.size - 1)
            val bpm = (60000f / avg).roundToInt().coerceIn(30, 300)
            updateSettings(settings.copy(metroBpm = bpm, metroFollow = false))
        }
    }

    private fun startCountIn() {
        val beats = settings.metroBeats * settings.metroCountIn
        val ms = (60000f / effectiveMetroBpm().coerceAtLeast(20f) * beats).toLong()
        countInTurnedMetroOn = !metroOn
        setMetro(true)
        countInJob = viewModelScope.launch {
            delay(ms)
            if (countInTurnedMetroOn) setMetro(false)
            countInJob = null
            AudioEngine.playerPlay(true)
            PlayerSession.playing = true
        }
    }

    private fun cancelCountIn() {
        if (countInJob != null) {
            countInJob?.cancel()
            countInJob = null
            if (countInTurnedMetroOn) setMetro(false)
        }
    }

    // ---------------- performances / modes ----------------
    private fun persistPerformances() {
        val snap = performances.toList()
        viewModelScope.launch(Dispatchers.IO) { performanceStore.save(snap) }
    }

    fun activePerformance(): Performance? = performances.firstOrNull { it.id == activePerformanceId }

    fun switchMode(m: Int) {
        if (m == mode) return
        mixPatchId = null
        mode = m
        settingsStore.lastMode = m
        perfCueIndex = -1
        if (m == 1) {
            val ap = activePerformance()
            if (ap != null) activatePerformance(ap) else deactivatePerformanceKeepFree()
        } else {
            deactivatePerformance()
        }
    }

    private fun clearPlayerNow() {
        AudioEngine.playerStop()
        AudioEngine.playerClear()
        PlayerSession.tracks.clear()
        PlayerSession.playing = false
        PlayerSession.position = 0f
    }

    private fun deactivatePerformanceKeepFree() {
        tickCues = emptyList()
        lastCueIdx = -1
    }

    private fun deactivatePerformance() {
        setTempo(1f)
        tickCues = emptyList()
        lastCueIdx = -1
        perfCueIndex = -1
        ++playerToken
        clearPlayerNow()
        loadFreeSession()
    }

    /** Loads the performance's stems into the player and pre-loads its patches so cues switch instantly. */
    private fun activatePerformance(perf: Performance) {
        PlayerSession.owner = 1
        PlayerSession.song = perf.song()
        setTempo(1f)
        val tok = ++playerToken
        clearPlayerNow()
        tickCues = perf.cues.sortedBy { it.timeSec }
        lastCueIdx = -1
        perfCueIndex = -1
        val sfs = perf.cues.mapNotNull { c -> patches.firstOrNull { it.id == c.patchId } }
            .flatMap { p -> p.layers.filter { it.type == 0 }.map { it.sf } }.toSet().filter { sfManager.exists(it) }
        viewModelScope.launch {
            perfPreparing = true
            val insts = perf.cues.mapNotNull { c -> patches.firstOrNull { it.id == c.patchId } }
                .flatMap { pt -> pt.layers.filter { it.type == 2 }.map { it.sf } }.toSet().filter { instManager.exists(it) }
            withContext(engineDispatcher) {
                for (n in sfs) AudioEngine.loadSoundFont(sfManager.path(n))
                for (n in insts) if (!AudioEngine.samplerHas(n)) InstrumentLoader.load(instManager.dir(n), n)
            }
            for (t in perf.tracks) {
                if (tok != playerToken) break
                if (audioLibrary.exists(t.file)) loadTrack(t.file, t.volume, t.muted, t.loop, tok)
            }
            if (tok == playerToken) perfPreparing = false
        }
    }

    fun selectPerformance(id: String) {
        val p = performances.firstOrNull { it.id == id } ?: return
        activePerformanceId = id
        settingsStore.lastPerformanceId = id
        if (mode == 1) activatePerformance(p)
    }

    fun newPerformance() {
        val p = Performance(name = "Performance ${performances.size + 1}")
        performances.add(p)
        activePerformanceId = p.id
        settingsStore.lastPerformanceId = p.id
        persistPerformances()
        editPerformance(p.id)
    }

    fun editPerformance(id: String) {
        val p = performances.firstOrNull { it.id == id } ?: return
        perfEditId = id
        activePerformanceId = id
        settingsStore.lastPerformanceId = id
        activatePerformance(p)
    }

    fun closePerfEditor() {
        perfEditId = null
        val ap = activePerformance()
        if (mode == 1 && ap != null) activatePerformance(ap) else if (mode == 0) deactivatePerformance()
    }

    fun duplicatePerformance(id: String) {
        val p = performances.firstOrNull { it.id == id } ?: return
        val copy = p.copy(id = UUID.randomUUID().toString(), name = p.name + " copy", cues = p.cues.map { it.copy(id = UUID.randomUUID().toString()) })
        performances.add(performances.indexOf(p) + 1, copy)
        persistPerformances()
    }

    fun deletePerformance(id: String) {
        performances.removeAll { it.id == id }
        if (perfEditId == id) perfEditId = null
        if (activePerformanceId == id) {
            activePerformanceId = performances.firstOrNull()?.id
            settingsStore.lastPerformanceId = activePerformanceId
            if (mode == 1) {
                val ap = activePerformance()
                if (ap != null) activatePerformance(ap) else deactivatePerformance()
            }
        }
        persistPerformances()
    }

    /** Replace a performance (name, tracks or cues changed in the editor). */
    fun updatePerformance(p: Performance, resetCue: Boolean = true) {
        val i = performances.indexOfFirst { it.id == p.id }
        if (i < 0) return
        val sorted = p.copy(cues = p.cues.sortedBy { it.timeSec })
        performances[i] = sorted
        persistPerformances()
        if (sorted.id == activePerformanceId) {
            tickCues = sorted.cues
            if (resetCue) lastCueIdx = -1
        }
    }

    fun perfAddTrack(perfId: String, file: String) {
        val p = performances.firstOrNull { it.id == perfId } ?: return
        if (p.tracks.any { it.file == file }) {
            toast("$file is already in this performance")
            return
        }
        updatePerformance(p.copy(tracks = p.tracks + PerfTrack(file)))
        val tok = playerToken
        viewModelScope.launch { loadTrack(file, 1f, false, false, tok) }
    }

    fun perfRemoveTrack(perfId: String, file: String) {
        val p = performances.firstOrNull { it.id == perfId } ?: return
        updatePerformance(p.copy(tracks = p.tracks.filter { it.file != file }))
        PlayerSession.tracks.filter { it.file == file }.forEach {
            AudioEngine.playerRemove(it.id)
            PlayerSession.tracks.remove(it)
        }
        pushSections()
    }

    fun perfUpdateTrack(perfId: String, t: PerfTrack) {
        val p = performances.firstOrNull { it.id == perfId } ?: return
        updatePerformance(p.copy(tracks = p.tracks.map { if (it.file == t.file) t else it }))
        val i = PlayerSession.tracks.indexOfFirst { it.file == t.file }
        if (i >= 0) {
            val pt = PlayerSession.tracks[i].copy(volume = t.volume, muted = t.muted, loop = t.loop)
            PlayerSession.tracks[i] = pt
            AudioEngine.playerSet(pt.id, pt.volume, pt.muted, pt.loop)
        }
    }

    /** Adds a cue at the current playhead. */
    fun perfAddCue(perfId: String) {
        val p = performances.firstOrNull { it.id == perfId } ?: return
        val patchId = activePatchId ?: patches.firstOrNull()?.id ?: run {
            toast("Create a patch first")
            return
        }
        val t = (AudioEngine.playerPosition() * 10f).toInt() / 10f
        updatePerformance(p.copy(cues = p.cues + Cue(timeSec = t, patchId = patchId)))
    }

    fun perfUpdateCue(perfId: String, c: Cue) {
        val p = performances.firstOrNull { it.id == perfId } ?: return
        updatePerformance(p.copy(cues = p.cues.map { if (it.id == c.id) c.copy(timeSec = c.timeSec.coerceAtLeast(0f)) else it }))
    }

    fun perfRemoveCue(perfId: String, cueId: String) {
        val p = performances.firstOrNull { it.id == perfId } ?: return
        updatePerformance(p.copy(cues = p.cues.filter { it.id != cueId }))
    }

    fun perfJump(i: Int) {
        val c = tickCues.getOrNull(i) ?: return
        AudioEngine.playerSeek(c.timeSec)
        PlayerSession.position = c.timeSec
    }

    fun perfStep(delta: Int) {
        val n = tickCues.size
        if (n == 0) return
        perfJump((perfCueIndex.coerceAtLeast(0) + delta).coerceIn(0, n - 1))
    }

    /** Watches the stems' clock and fires patch changes exactly when their cue time arrives. */
    private fun startTicker() {
        viewModelScope.launch(Dispatchers.Default) {
            while (true) {
                delay(10)
                val cues = tickCues
                if (cues.isEmpty()) continue
                val pos = AudioEngine.playerPosition() + 0.04f   // small lead so the patch is ready on the beat
                var idx = 0
                for (i in cues.indices) if (cues[i].timeSec <= pos) idx = i
                if (idx != lastCueIdx) {
                    lastCueIdx = idx
                    val c = cues[idx]
                    withContext(Dispatchers.Main) {
                        perfCueIndex = idx
                        selectPatch(c.patchId)
                    }
                }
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
        if (midi.connectedName != null) return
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
        mainHandler.post {
            refreshMidi()
            autoConnectMidi()
        }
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

    fun quitApp() {
        if (AudioEngine.recActive()) AudioEngine.recStop()
        AudioEngine.playerStop()
        AudioEngine.stop()
        midi.stop()
        PlaybackService.stop(ctx)
    }

    override fun onCleared() {
        midi.listener = null
        if (!settings.backgroundPlay) {
            if (AudioEngine.recActive()) AudioEngine.recStop()
            AudioEngine.playerStop()
            AudioEngine.stop()
            midi.stop()
            PlaybackService.stop(ctx)
        }
        // With background play on, the foreground service keeps the engine, MIDI and stems alive.
        super.onCleared()
    }
}
