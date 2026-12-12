package com.innocentdigitals.layerkeys

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
fun PatchesScreen(vm: MainViewModel) {
    val d = vm.draft
    if (d != null) EditorScreen(vm, d)
    else if (vm.layoutEditId != null) LayoutEditorScreen(vm)
    else if (vm.perfEditId != null) PerformanceEditorScreen(vm)
    else PatchListScreen(vm)
}

@Composable
fun PatchListScreen(vm: MainViewModel) {
    val sfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.importSoundFonts(uris)
    }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) vm.exportPatches(uri)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importPatches(uri)
    }
    val instLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        vm.stageInstrument(uris)
    }
    var confirmInstDelete by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf<Patch?>(null) }
    var confirmSfDelete by remember { mutableStateOf<String?>(null) }

    LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            Text("Patches", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
            if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 6.dp))
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.newPatch() }, modifier = Modifier.weight(1f)) { Text("New patch") }
                OutlinedButton(onClick = { sfLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) { Text("Import .sf2") }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { exportLauncher.launch("layerkeys-patches.json") }, modifier = Modifier.weight(1f)) { Text("Export patches") }
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) { Text("Import patches") }
            }
            OutlinedButton(onClick = { instLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text("Import sampler instrument (.sfz + samples, or WAVs)")
            }
        }

        item {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Scenarios (${vm.setLists.size})", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { vm.newSetList() }) { Text("New scenario") }
            }
        }
        items(vm.setLists, key = { "sl_" + it.id }) { sl ->
            val active = sl.id == vm.activeSetListId
            Column(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(12.dp)
            ) {
                Text(sl.name + if (active) "  (showing on Perform)" else "", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("${sl.tiles.size} patch(es), ${sl.columns} columns", fontSize = 12.sp)
                Row {
                    TextButton(onClick = { vm.selectSetList(sl.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Use") }
                    TextButton(onClick = { vm.openLayout(sl.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Edit layout") }
                    TextButton(onClick = { vm.duplicateSetList(sl.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Copy") }
                    TextButton(onClick = { vm.deleteSetList(sl.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Delete") }
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Performances (${vm.performances.size})", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = { vm.newPerformance() }) { Text("New performance") }
            }
            Text(
                "A performance has its own stems and patch changes that follow them. Scenarios have no automation.",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        items(vm.performances, key = { "pf_" + it.id }) { pf ->
            Column(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(12.dp)
            ) {
                Text(pf.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text("${pf.tracks.size} stem(s), ${pf.cues.size} cue(s)", fontSize = 12.sp)
                Row {
                    TextButton(onClick = { vm.editPerformance(pf.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Edit") }
                    TextButton(onClick = { vm.duplicatePerformance(pf.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Copy") }
                    TextButton(onClick = { vm.deletePerformance(pf.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Delete") }
                }
            }
        }

        item { Text("Patch library (${vm.patches.size})", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp)) }
        if (vm.patches.isEmpty()) {
            item { Text("None yet. Import a SoundFont, then tap New patch.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(vm.patches, key = { it.id }) { p ->
            Column(
                Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(12.dp)
            ) {
                Text(p.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    "${p.layers.size} layer(s): " + p.layers.joinToString(", ") { it.presetName }.take(80),
                    fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                    TextButton(onClick = { vm.editPatch(p.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Edit") }
                    TextButton(onClick = { vm.duplicatePatch(p.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Copy") }
                    TextButton(onClick = { vm.movePatch(p.id, -1) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Up") }
                    TextButton(onClick = { vm.movePatch(p.id, 1) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Down") }
                    TextButton(onClick = { confirmDelete = p }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Delete") }
                }
            }
        }

        item { Text("SoundFonts (${vm.soundFonts.size})", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp)) }
        if (vm.soundFonts.isEmpty()) {
            item { Text("No SoundFonts imported. Use Import .sf2 (SF2 only, not SF3).", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        items(vm.soundFonts, key = { it }) { f ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("$f (${vm.sfManager.sizeMb(f)} MB)", modifier = Modifier.weight(1f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { confirmSfDelete = f }) { Text("Remove") }
            }
        }
        item { Text("Sampler instruments (${vm.instruments.size})", fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp)) }
        if (vm.instruments.isEmpty()) {
            item {
                Text(
                    "None yet. Select an .sfz and all its sample files together, or a set of WAVs named by note (C3.wav, F#2.wav).",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(vm.instruments, key = { "inst_" + it }) { n ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(n, modifier = Modifier.weight(1f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { confirmInstDelete = n }) { Text("Remove") }
            }
        }
        item { Box(Modifier.height(24.dp)) }
    }

    if (vm.pendingInstrumentUris != null) {
        AlertDialog(
            onDismissRequest = { vm.cancelInstrumentImport() },
            title = { Text("Import sampler instrument") },
            text = {
                Column {
                    Text("${vm.pendingInstrumentUris?.size ?: 0} file(s) selected. Name this instrument:", fontSize = 13.sp)
                    OutlinedTextField(
                        value = vm.pendingInstrumentName,
                        onValueChange = { vm.pendingInstrumentName = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                }
            },
            confirmButton = { TextButton(onClick = { vm.confirmInstrumentImport() }) { Text("Import") } },
            dismissButton = { TextButton(onClick = { vm.cancelInstrumentImport() }) { Text("Cancel") } }
        )
    }
    val cid = confirmInstDelete
    if (cid != null) {
        AlertDialog(
            onDismissRequest = { confirmInstDelete = null },
            title = { Text("Remove instrument?") },
            text = { Text("Layers using \"$cid\" will be silent until you pick another instrument.") },
            confirmButton = { TextButton(onClick = { vm.deleteInstrument(cid); confirmInstDelete = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmInstDelete = null }) { Text("Cancel") } }
        )
    }

    val cd = confirmDelete
    if (cd != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete patch?") },
            text = { Text("\"${cd.name}\" will be removed.") },
            confirmButton = { TextButton(onClick = { vm.deletePatch(cd.id); confirmDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } }
        )
    }
    val cs = confirmSfDelete
    if (cs != null) {
        AlertDialog(
            onDismissRequest = { confirmSfDelete = null },
            title = { Text("Remove SoundFont?") },
            text = { Text("Layers using \"$cs\" will be silent until you pick another SoundFont.") },
            confirmButton = { TextButton(onClick = { vm.deleteSoundFont(cs); confirmSfDelete = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmSfDelete = null }) { Text("Cancel") } }
        )
    }
}

@Composable
fun EditorScreen(vm: MainViewModel, patch: Patch) {
    var picker by remember { mutableStateOf(false) }
    var replaceIndex by remember { mutableStateOf(-1) }
    var synthIndex by remember { mutableIntStateOf(-1) }
    var instPicker by remember { mutableStateOf(false) }
    var instReplace by remember { mutableIntStateOf(-1) }

    val si = synthIndex
    if (si in patch.layers.indices && patch.layers[si].type == 1) {
        SynthEditor(
            layer = patch.layers[si],
            onChange = { nl ->
                val d = vm.draft ?: patch
                if (si in d.layers.indices) vm.updateDraft(d.copy(layers = d.layers.toMutableList().also { it[si] = nl }), preview = false)
            },
            onCommit = { vm.updateDraft(vm.draft ?: patch, preview = true) },
            onClose = { synthIndex = -1 }
        )
        return
    }

    Column(Modifier.fillMaxSize()) {
        if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            item {
                OutlinedTextField(
                    value = patch.name,
                    onValueChange = { vm.updateDraft(patch.copy(name = it), preview = false) },
                    label = { Text("Patch name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                )
            }
            item {
                PatchFxCard(
                    fx = patch.fx,
                    onChange = { nf -> vm.updateDraft((vm.draft ?: patch).copy(fx = nf), preview = false) },
                    onCommit = { vm.updateDraft(vm.draft ?: patch, preview = true) }
                )
            }
            itemsIndexed(patch.layers) { i, layer ->
                LayerCard(
                    layer = layer,
                    missing = (layer.type == 0 && !vm.sfManager.exists(layer.sf)) || (layer.type == 2 && !vm.instManager.exists(layer.sf)),
                    onChange = { nl -> vm.updateDraft(patch.copy(layers = patch.layers.toMutableList().also { it[i] = nl }), preview = false) },
                    onCommit = { vm.updateDraft(vm.draft ?: patch, preview = true) },
                    onToggle = { nl -> vm.updateDraft(patch.copy(layers = patch.layers.toMutableList().also { it[i] = nl })) },
                    onPickPreset = { if (layer.type == 2) { instReplace = i; instPicker = true } else { replaceIndex = i; picker = true } },
                    onEditSynth = { synthIndex = i },
                    onDelete = { vm.updateDraft(patch.copy(layers = patch.layers.toMutableList().also { it.removeAt(i) })) }
                )
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { replaceIndex = -1; picker = true }, modifier = Modifier.weight(1f)) { Text("+ SoundFont layer") }
                    Button(
                        onClick = {
                            val cur = vm.draft ?: patch
                            val (nm, sp) = SynthPresets.all[1]
                            vm.updateDraft(cur.copy(layers = cur.layers + Layer(sf = "", preset = 0, presetName = nm, type = 1, synth = sp)))
                            synthIndex = cur.layers.size
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text("+ Synth layer") }
                }
            }
            item {
                OutlinedButton(onClick = { instReplace = -1; instPicker = true }, modifier = Modifier.fillMaxWidth()) { Text("+ Sampler layer") }
            }
        }
        TestKeyboard()
        Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.cancelDraft() }, modifier = Modifier.weight(1f)) { Text("Cancel") }
            Button(onClick = { vm.saveDraft() }, modifier = Modifier.weight(1f)) { Text("Save patch") }
        }
    }

    if (instPicker) {
        AlertDialog(
            onDismissRequest = { instPicker = false },
            title = { Text("Choose sampler instrument") },
            text = {
                if (vm.instruments.isEmpty()) {
                    Text("No sampler instruments imported yet. Close this and use Import sampler instrument first.")
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(vm.instruments) { n ->
                            TextButton(
                                onClick = {
                                    instPicker = false
                                    val cur = vm.draft ?: patch
                                    if (instReplace in cur.layers.indices) {
                                        val old = cur.layers[instReplace]
                                        vm.updateDraft(cur.copy(layers = cur.layers.toMutableList().also { it[instReplace] = old.copy(sf = n, presetName = n) }))
                                    } else {
                                        vm.updateDraft(cur.copy(layers = cur.layers + Layer(sf = n, preset = 0, presetName = n, type = 2)))
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(n, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth()) }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { instPicker = false }) { Text("Close") } }
        )
    }

    if (picker) {
        PresetPicker(
            vm = vm,
            onPick = { sf, idx, name ->
                picker = false
                val cur = vm.draft ?: patch
                if (replaceIndex in cur.layers.indices) {
                    val old = cur.layers[replaceIndex]
                    vm.updateDraft(cur.copy(layers = cur.layers.toMutableList().also { it[replaceIndex] = old.copy(sf = sf, preset = idx, presetName = name) }))
                } else {
                    vm.updateDraft(cur.copy(layers = cur.layers + Layer(sf = sf, preset = idx, presetName = name)))
                }
            },
            onDismiss = { picker = false }
        )
    }
}

@Composable
fun LayerCard(
    layer: Layer,
    missing: Boolean,
    onChange: (Layer) -> Unit,
    onCommit: () -> Unit,
    onToggle: (Layer) -> Unit,
    onPickPreset: () -> Unit,
    onEditSynth: () -> Unit,
    onDelete: () -> Unit
) {
    var splits by remember { mutableStateOf(false) }
    var fxOpen by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(12.dp)).padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(layer.presetName.ifBlank { "Preset ${layer.preset + 1}" }, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    (if (layer.type == 1) "Built-in synth" else if (layer.type == 2) "Sampler instrument" else layer.sf) + if (missing) "  (MISSING FILE)" else "",
                    fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (missing) Color(0xFFFF6B6B) else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Switch(checked = layer.enabled, onCheckedChange = { onToggle(layer.copy(enabled = it)) })
        }
        Row {
            if (layer.type == 1) {
                TextButton(onClick = onEditSynth, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Edit synth") }
            } else {
                TextButton(onClick = onPickPreset, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(if (layer.type == 2) "Change instrument" else "Change sound") }
            }
            TextButton(onClick = onDelete, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Remove") }
        }
        if (!expanded) {
            Text(
                "Volume ${(layer.volume * 100).roundToInt()}%  |  Pan ${if (layer.pan < -0.02f) "L" else if (layer.pan > 0.02f) "R" else "C"}  |  Transpose ${layer.transpose}",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        TextButton(onClick = { expanded = !expanded }, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Text(if (expanded) "Hide mixer" else "Mixer, effects and splits")
        }
        if (expanded) {
        Text("Volume ${(layer.volume * 100).roundToInt()}%", fontSize = 12.sp)
        Slider(value = layer.volume, onValueChange = { onChange(layer.copy(volume = it)) }, onValueChangeFinished = onCommit, valueRange = 0f..1.5f)
        val panText = if (layer.pan < -0.02f) "L${(-layer.pan * 100).roundToInt()}" else if (layer.pan > 0.02f) "R${(layer.pan * 100).roundToInt()}" else "Center"
        Text("Pan $panText", fontSize = 12.sp)
        Slider(value = layer.pan, onValueChange = { onChange(layer.copy(pan = it)) }, onValueChangeFinished = onCommit, valueRange = -1f..1f)

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Transpose ${if (layer.transpose > 0) "+" else ""}${layer.transpose}", fontSize = 12.sp, modifier = Modifier.weight(1f))
            for (step in listOf(-12, -1, 1, 12)) {
                OutlinedButton(
                    onClick = { onToggle(layer.copy(transpose = (layer.transpose + step).coerceIn(-36, 36))) },
                    contentPadding = PaddingValues(horizontal = 6.dp),
                    modifier = Modifier.padding(start = 4.dp)
                ) { Text(if (step > 0) "+$step" else "$step", fontSize = 12.sp) }
            }
        }

        TextButton(onClick = { fxOpen = !fxOpen }, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Text(if (fxOpen) "Hide effects, release and sustain" else "Effects, release and sustain")
        }
        if (fxOpen) {
            Text("Release (how long the sound rings after you lift the key)", fontSize = 12.sp)
            val relMode = if (layer.releaseSec < 0f) 0 else if (layer.releaseSec == 0f) 1 else 2
            ChoiceRow(listOf("Sound default", "Kill", "Custom"), relMode) { m ->
                onChange(layer.copy(releaseSec = when (m) { 0 -> -1f; 1 -> 0f; else -> if (layer.releaseSec > 0f) layer.releaseSec else 1.5f }))
                onCommit()
            }
            if (relMode == 2) {
                LogSlider(
                    "Release time", layer.releaseSec, 0.05f, 12f,
                    { if (it < 1f) "${(it * 1000).roundToInt()} ms" else "%.1f s".format(it) },
                    { onChange(layer.copy(releaseSec = it)) }, onCommit
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                Column(Modifier.weight(1f)) {
                    Text("Sustain pedal", fontSize = 13.sp)
                    Text("Off = the pedal does not hold this layer", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = layer.sustainPedal, onCheckedChange = { onChange(layer.copy(sustainPedal = it)); onCommit() })
            }
            Text("Chorus ${(layer.sendChorus * 100).roundToInt()}%", fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
            Slider(value = layer.sendChorus, onValueChange = { onChange(layer.copy(sendChorus = it)) }, onValueChangeFinished = onCommit, valueRange = 0f..1f)
            Text("Delay ${(layer.sendDelay * 100).roundToInt()}%", fontSize = 12.sp)
            Slider(value = layer.sendDelay, onValueChange = { onChange(layer.copy(sendDelay = it)) }, onValueChangeFinished = onCommit, valueRange = 0f..1f)
            Text("Reverb ${(layer.sendReverb * 100).roundToInt()}%", fontSize = 12.sp)
            Slider(value = layer.sendReverb, onValueChange = { onChange(layer.copy(sendReverb = it)) }, onValueChangeFinished = onCommit, valueRange = 0f..1f)
        }

        TextButton(onClick = { splits = !splits }, contentPadding = PaddingValues(horizontal = 0.dp)) {
            Text(if (splits) "Hide key / velocity range" else "Key / velocity range (splits)")
        }
        if (splits) {
            Text("Lowest key: ${noteName(layer.keyLow)}", fontSize = 12.sp)
            Slider(
                value = layer.keyLow.toFloat(),
                onValueChange = { onChange(layer.copy(keyLow = it.roundToInt().coerceAtMost(layer.keyHigh))) },
                onValueChangeFinished = onCommit, valueRange = 0f..127f
            )
            Text("Highest key: ${noteName(layer.keyHigh)}", fontSize = 12.sp)
            Slider(
                value = layer.keyHigh.toFloat(),
                onValueChange = { onChange(layer.copy(keyHigh = it.roundToInt().coerceAtLeast(layer.keyLow))) },
                onValueChangeFinished = onCommit, valueRange = 0f..127f
            )
            Text("Lowest velocity: ${layer.velLow}", fontSize = 12.sp)
            Slider(
                value = layer.velLow.toFloat(),
                onValueChange = { onChange(layer.copy(velLow = it.roundToInt().coerceIn(1, layer.velHigh))) },
                onValueChangeFinished = onCommit, valueRange = 1f..127f
            )
            Text("Highest velocity: ${layer.velHigh}", fontSize = 12.sp)
            Slider(
                value = layer.velHigh.toFloat(),
                onValueChange = { onChange(layer.copy(velHigh = it.roundToInt().coerceAtLeast(layer.velLow))) },
                onValueChangeFinished = onCommit, valueRange = 1f..127f
            )
        }
        }
    }
}

@Composable
fun TestKeyboard() {
    var octave by remember { mutableIntStateOf(4) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Test keys, octave $octave", fontSize = 12.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { octave = (octave - 1).coerceAtLeast(0) }) { Text("-") }
            TextButton(onClick = { octave = (octave + 1).coerceAtMost(8) }) { Text("+") }
        }
        Row(Modifier.fillMaxWidth().height(60.dp)) {
            for (n in 0..11) {
                val black = n == 1 || n == 3 || n == 6 || n == 8 || n == 10
                val key = (octave + 1) * 12 + n
                Box(
                    Modifier
                        .weight(1f)
                        .height(60.dp)
                        .padding(1.dp)
                        .background(if (black) Color(0xFF333333) else Color.White, RoundedCornerShape(4.dp))
                        .pointerInput(key) {
                            detectTapGestures(onPress = {
                                AudioEngine.noteOn(key, 100)
                                tryAwaitRelease()
                                AudioEngine.noteOff(key)
                            })
                        }
                )
            }
        }
    }
}

@Composable
fun PresetPicker(vm: MainViewModel, onPick: (String, Int, String) -> Unit, onDismiss: () -> Unit) {
    var sf by remember { mutableStateOf<String?>(null) }
    var names by remember { mutableStateOf<List<String>?>(null) }
    var filter by remember { mutableStateOf("") }

    LaunchedEffect(sf) {
        val s = sf
        if (s != null) {
            names = null
            names = vm.loadPresetNames(s)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text(if (sf == null) "Choose SoundFont" else "Choose preset") },
        text = {
            val current = sf
            if (current == null) {
                if (vm.soundFonts.isEmpty()) {
                    Text("No SoundFonts imported yet. Close this and tap Import .sf2 first.")
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(vm.soundFonts) { f ->
                            TextButton(onClick = { sf = f }, modifier = Modifier.fillMaxWidth()) {
                                Text(f, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            } else {
                val list = names
                if (list == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text("   Loading SoundFont...")
                    }
                } else {
                    Column {
                        OutlinedTextField(value = filter, onValueChange = { filter = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            itemsIndexed(list) { i, n ->
                                if (filter.isBlank() || n.contains(filter, ignoreCase = true)) {
                                    TextButton(onClick = { onPick(current, i, n) }, modifier = Modifier.fillMaxWidth()) {
                                        Text("${i + 1}. $n", textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    )
}
