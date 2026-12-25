package com.innocentdigitals.layerkeys

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private fun layerSummary(p: Patch): String {
    if (p.layers.isEmpty()) return "No layers yet"
    return p.layers.joinToString("  ·  ") {
        (when (it.type) { 1 -> "SYN "; 2 -> "SMP "; else -> "SF " }) + it.presetName
    }
}

@Composable
private fun LibPill(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalLk.current
    val cb = rememberUpdatedState(onClick)
    Box(
        Modifier
            .clip(RoundedCornerShape(999.dp))
            .background(if (selected) p.accent else p.surface)
            .border(1.dp, if (selected) p.accent else p.border, RoundedCornerShape(999.dp))
            .pointerInput(Unit) { detectTapGestures(onTap = { cb.value() }) }
            .padding(horizontal = 14.dp, vertical = 8.dp)
    ) { Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (selected) p.onAccent else p.muted) }
}

/** One home for everything you own: patches, scenarios, performances and sounds. */
@Composable
fun LibraryScreen(vm: MainViewModel) {
    val p = LocalLk.current
    var query by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf<Pair<String, () -> Unit>?>(null) }

    val sfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.importSoundFonts(it) }
    val instLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.stageInstrument(it) }
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> if (uri != null) vm.exportPatches(uri) }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) vm.importPatches(uri) }

    val q = query.trim().lowercase()
    fun match(s: String) = q.isEmpty() || s.lowercase().contains(q)
    val tab = vm.libTab

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Library", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            when (tab) {
                0 -> Button(onClick = { vm.newPatch() }) { Text("New patch") }
                1 -> Button(onClick = { vm.newSetList() }) { Text("New scenario") }
                2 -> Button(onClick = { vm.newPerformance() }) { Text("New performance") }
                else -> Button(onClick = { sfLauncher.launch(arrayOf("*/*")) }) { Text("Import .sf2") }
            }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it }, singleLine = true,
            label = { Text("Search") }, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
        )
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            LibPill("Patches ${vm.patches.size}", tab == 0) { vm.libTab = 0 }
            LibPill("Scenarios ${vm.setLists.size}", tab == 1) { vm.libTab = 1 }
            LibPill("Performances ${vm.performances.size}", tab == 2) { vm.libTab = 2 }
            LibPill("Sounds ${vm.soundFonts.size + vm.instruments.size}", tab == 3) { vm.libTab = 3 }
        }
        if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (tab) {
                0 -> {
                    val list = vm.patches.filter { match(it.name) || match(layerSummary(it)) }
                    if (list.isEmpty()) item { EmptyHint(if (vm.patches.isEmpty()) "No patches yet. Tap New patch to layer your first sound." else "No patches match your search.") }
                    items(list, key = { "p_" + it.id }) { pt ->
                        LkCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(pt.name, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(layerSummary(pt), fontSize = 12.sp, color = p.muted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                Button(onClick = { vm.editPatch(pt.id) }, contentPadding = PaddingValues(horizontal = 16.dp)) { Text("Edit") }
                            }
                            Row {
                                TextButton(onClick = { vm.duplicatePatch(pt.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Copy") }
                                TextButton(onClick = { vm.movePatch(pt.id, -1) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Up") }
                                TextButton(onClick = { vm.movePatch(pt.id, 1) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Down") }
                                TextButton(onClick = { confirm = "Delete patch \"${pt.name}\"?" to { vm.deletePatch(pt.id) } }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Delete") }
                            }
                        }
                    }
                    item {
                        LkCard {
                            Text("Backup", fontWeight = FontWeight.SemiBold)
                            Text("Export patches, scenarios and performances to a file, or load them from one.", fontSize = 12.sp, color = p.muted)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 6.dp)) {
                                OutlinedButton(onClick = { exportLauncher.launch("layerkeys-patches.json") }, modifier = Modifier.weight(1f)) { Text("Export") }
                                OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) { Text("Import") }
                            }
                        }
                    }
                }
                1 -> {
                    val list = vm.setLists.filter { match(it.name) }
                    if (list.isEmpty()) item { EmptyHint("No scenarios match your search.") }
                    items(list, key = { "sl_" + it.id }) { sl ->
                        val active = sl.id == vm.activeSetListId
                        LkCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(sl.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    Text("${sl.tiles.size} patches · ${sl.columns} columns" + if (active) " · showing on Play" else "", fontSize = 12.sp, color = p.muted)
                                }
                                Button(onClick = { vm.openLayout(sl.id) }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Layout") }
                            }
                            Row {
                                TextButton(onClick = { vm.selectSetList(sl.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Use") }
                                TextButton(onClick = { vm.duplicateSetList(sl.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Copy") }
                                TextButton(onClick = { confirm = "Delete scenario \"${sl.name}\"?" to { vm.deleteSetList(sl.id) } }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Delete") }
                            }
                        }
                    }
                    item { Text("A scenario is a layout of patches for a moment, such as worship or praise. It has no automation.", fontSize = 12.sp, color = p.muted) }
                }
                2 -> {
                    val list = vm.performances.filter { match(it.name) }
                    if (list.isEmpty()) item { EmptyHint(if (vm.performances.isEmpty()) "No performances yet. A performance has its own stems and patch changes that follow them." else "No performances match your search.") }
                    items(list, key = { "pf_" + it.id }) { pf ->
                        LkCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(pf.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                    Text("${pf.tracks.size} stems · ${pf.cues.size} cues · ${pf.sections.size} sections", fontSize = 12.sp, color = p.muted)
                                }
                                Button(onClick = { vm.editPerformance(pf.id) }, contentPadding = PaddingValues(horizontal = 16.dp)) { Text("Edit") }
                            }
                            Row {
                                TextButton(onClick = { vm.duplicatePerformance(pf.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Copy") }
                                TextButton(onClick = { confirm = "Delete performance \"${pf.name}\"?" to { vm.deletePerformance(pf.id) } }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Delete") }
                            }
                        }
                    }
                }
                else -> {
                    item { Text("SoundFonts", fontWeight = FontWeight.Bold) }
                    val sfs = vm.soundFonts.filter { match(it) }
                    if (sfs.isEmpty()) item { EmptyHint("No SoundFonts. Tap Import .sf2 (SF2 only, not SF3).") }
                    items(sfs, key = { "sf_" + it }) { f ->
                        LkCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(f, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    Text("${vm.sfManager.sizeMb(f)} MB", fontSize = 11.sp, color = p.muted)
                                }
                                TextButton(onClick = { confirm = "Remove SoundFont \"$f\"? Layers using it will be silent." to { vm.deleteSoundFont(f) } }) { Text("Remove") }
                            }
                        }
                    }
                    item {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("Sampler instruments", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = { instLauncher.launch(arrayOf("*/*")) }) { Text("Import") }
                        }
                        Text("Pick an .sfz and all its sample files together, or WAVs named by note (C3.wav).", fontSize = 11.sp, color = p.muted)
                    }
                    val insts = vm.instruments.filter { match(it) }
                    if (insts.isEmpty()) item { EmptyHint("No sampler instruments yet.") }
                    items(insts, key = { "inst_" + it }) { n ->
                        LkCard {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(n, modifier = Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                TextButton(onClick = { confirm = "Remove instrument \"$n\"? Layers using it will be silent." to { vm.deleteInstrument(n) } }) { Text("Remove") }
                            }
                        }
                    }
                    item { Text("Sounds are loaded into RAM when used (about twice their file size).", fontSize = 11.sp, color = p.muted) }
                }
            }
            item { Box(Modifier.height(16.dp)) }
        }
    }

    if (vm.pendingInstrumentUris != null) {
        AlertDialog(
            onDismissRequest = { vm.cancelInstrumentImport() },
            title = { Text("Import sampler instrument") },
            text = {
                Column {
                    Text("${vm.pendingInstrumentUris?.size ?: 0} file(s) selected. Name this instrument:", fontSize = 13.sp)
                    OutlinedTextField(
                        value = vm.pendingInstrumentName, onValueChange = { vm.pendingInstrumentName = it },
                        singleLine = true, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                }
            },
            confirmButton = { TextButton(onClick = { vm.confirmInstrumentImport() }) { Text("Import") } },
            dismissButton = { TextButton(onClick = { vm.cancelInstrumentImport() }) { Text("Cancel") } }
        )
    }
    val c = confirm
    if (c != null) {
        AlertDialog(
            onDismissRequest = { confirm = null },
            text = { Text(c.first) },
            confirmButton = { TextButton(onClick = { c.second(); confirm = null }) { Text("Yes") } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun EmptyHint(text: String) {
    val p = LocalLk.current
    Text(text, fontSize = 13.sp, color = p.muted, modifier = Modifier.padding(vertical = 8.dp))
}
