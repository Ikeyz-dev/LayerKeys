package com.innocentdigitals.layerkeys

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/**
 * Performance editor: pick stems, play them, and drop patch cues on the timeline.
 * Cues are tied to the stems' clock, so patches always change at the same point in the audio.
 */
@Composable
fun PerformanceEditorScreen(vm: MainViewModel) {
    val p = LocalLk.current
    val pf = vm.performances.firstOrNull { it.id == vm.perfEditId }
    if (pf == null) {
        LaunchedEffect(Unit) { vm.closePerfEditor() }
        return
    }
    var addTrack by remember { mutableStateOf(false) }
    var tab by remember { mutableIntStateOf(0) }
    var pickCue by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        while (true) {
            vm.pollPlayer()
            delay(100)
        }
    }
    val dur = PlayerSession.duration

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = pf.name,
                onValueChange = { vm.updatePerformance(pf.copy(name = it)) },
                label = { Text("Performance name") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            Button(onClick = { vm.closePerfEditor() }, modifier = Modifier.padding(start = 8.dp)) { Text("Done") }
        }
        if (vm.perfPreparing || vm.playerBusy) LinearProgressIndicator(Modifier.fillMaxWidth())

        LazyColumn(Modifier.weight(1f).padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                LkCard {
                    Text("Playhead", fontWeight = FontWeight.SemiBold)
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                        Button(onClick = { vm.playerToggle() }, enabled = PlayerSession.tracks.isNotEmpty()) {
                            Text(if (PlayerSession.playing) "Pause" else "Play")
                        }
                        OutlinedButton(onClick = { vm.playerStopAll() }, modifier = Modifier.padding(start = 8.dp)) { Text("Stop") }
                        Text("  ${fmtCue(PlayerSession.position)} / ${fmtTime(dur)}", fontSize = 14.sp, modifier = Modifier.weight(1f))
                    }
                    Slider(
                        value = PlayerSession.position.coerceIn(0f, if (dur > 0f) dur else 1f),
                        onValueChange = { vm.playerSeek(it) },
                        valueRange = 0f..(if (dur > 0f) dur else 1f),
                        enabled = dur > 0f
                    )
                    Text(
                        "Play the stems, then tap Add cue to drop a patch change at the playhead. The cue patch is previewed as the playhead passes it.",
                        fontSize = 11.sp, color = p.muted
                    )
                }
            }

            item { TabPills(listOf("Stems", "Cues", "Sections and tempo"), tab) { tab = it } }
            if (tab == 2) {
            item { TempoCard(vm) }
            item { SectionsCard(vm) }
            }
            if (tab == 0) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                    Text("Stems (${pf.tracks.size})", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    OutlinedButton(onClick = { addTrack = true }) { Text("Add stem") }
                }
            }
            items(pf.tracks, key = { "t_" + it.file }) { t ->
                LkCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(t.file, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        TextButton(onClick = { vm.perfRemoveTrack(pf.id, t.file) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Remove") }
                    }
                    Slider(value = t.volume, onValueChange = { vm.perfUpdateTrack(pf.id, t.copy(volume = it)) }, valueRange = 0f..1.5f)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (t.muted) {
                            Button(onClick = { vm.perfUpdateTrack(pf.id, t.copy(muted = false)) }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Muted") }
                        } else {
                            OutlinedButton(onClick = { vm.perfUpdateTrack(pf.id, t.copy(muted = true)) }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Mute") }
                        }
                        Text("  Loop", modifier = Modifier.weight(1f), fontSize = 14.sp)
                        Switch(checked = t.loop, onCheckedChange = { vm.perfUpdateTrack(pf.id, t.copy(loop = it)) })
                    }
                }
            }

            }
            if (tab == 1) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text("Patch cues (${pf.cues.size})", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    Button(onClick = { vm.perfAddCue(pf.id) }) { Text("Add cue here") }
                }
            }
            if (pf.cues.isEmpty()) {
                item { Text("No cues yet. Put the first one at 0:00 to set the starting patch.", fontSize = 12.sp, color = p.muted) }
            }
            itemsIndexed(pf.cues, key = { _, c -> c.id }) { i, c ->
                val name = vm.patches.firstOrNull { it.id == c.patchId }?.name ?: "(missing patch)"
                LkCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TimeField("Time (m:ss.ss)", c.timeSec, Modifier.width(150.dp).padding(end = 8.dp)) { vm.perfUpdateCue(pf.id, c.copy(timeSec = it)) }
                        OutlinedButton(onClick = { pickCue = c.id }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 10.dp)) {
                            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                        for ((label, d) in listOf("-1s" to -1f, "-0.1" to -0.1f, "+0.1" to 0.1f, "+1s" to 1f)) {
                            OutlinedButton(
                                onClick = { vm.perfUpdateCue(pf.id, c.copy(timeSec = ((c.timeSec + d) * 10f).roundToInt() / 10f)) },
                                modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)
                            ) { Text(label, fontSize = 12.sp) }
                        }
                        OutlinedButton(
                            onClick = { vm.perfUpdateCue(pf.id, c.copy(timeSec = (PlayerSession.position * 10f).toInt() / 10f)) },
                            modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)
                        ) { Text("Now", fontSize = 12.sp) }
                    }
                    Row {
                        TextButton(onClick = { vm.perfJump(i) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Go to cue") }
                        TextButton(onClick = { vm.perfRemoveCue(pf.id, c.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Delete") }
                    }
                }
            }
            }
            item { Text("", modifier = Modifier.padding(12.dp)) }
        }
    }

    if (addTrack) {
        AlertDialog(
            onDismissRequest = { addTrack = false },
            title = { Text("Add a stem") },
            text = {
                if (vm.audioFiles.isEmpty()) {
                    Text("No audio imported yet. Import audio in Stems > Setup first.")
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(vm.audioFiles, key = { "a_" + it }) { f ->
                            TextButton(onClick = { vm.perfAddTrack(pf.id, f); addTrack = false }, modifier = Modifier.fillMaxWidth()) {
                                Text(f, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { addTrack = false }) { Text("Close") } }
        )
    }

    val pc = pickCue
    if (pc != null) {
        val cue = pf.cues.firstOrNull { it.id == pc }
        AlertDialog(
            onDismissRequest = { pickCue = null },
            title = { Text("Patch for this cue") },
            text = {
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(vm.patches, key = { "p_" + it.id }) { pt ->
                        TextButton(
                            onClick = { if (cue != null) vm.perfUpdateCue(pf.id, cue.copy(patchId = pt.id)); pickCue = null },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(pt.name, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth()) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { pickCue = null }) { Text("Close") } }
        )
    }
}
