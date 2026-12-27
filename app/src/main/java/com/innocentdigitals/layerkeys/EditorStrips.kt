package com.innocentdigitals.layerkeys

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

fun typeColor(t: Int): Color = when (t) { 1 -> Color(0xFFE67E22); 2 -> Color(0xFF00A894); else -> Color(0xFF6C63FF) }
fun typeTag(t: Int): String = when (t) { 1 -> "SYNTH"; 2 -> "SAMPLER"; else -> "SF" }

/** Vertical fader: touch or drag anywhere on it to set the level. */
@Composable
fun VFader(value: Float, max: Float, color: Color, onChange: (Float) -> Unit, onCommit: () -> Unit, modifier: Modifier = Modifier, height: Dp = 150.dp) {
    val p = LocalLk.current
    val change = rememberUpdatedState(onChange)
    val commit = rememberUpdatedState(onCommit)
    val t = (value / max).coerceIn(0f, 1f)
    Box(
        modifier
            .width(40.dp)
            .height(height)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = { off -> change.value(((1f - off.y / size.height).coerceIn(0f, 1f)) * max) },
                    onDragEnd = { commit.value() },
                    onDragCancel = { commit.value() },
                    onVerticalDrag = { ch, _ ->
                        ch.consume()
                        change.value(((1f - ch.position.y / size.height).coerceIn(0f, 1f)) * max)
                    }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val trackW = 8.dp.toPx()
            val x = (size.width - trackW) / 2f
            drawRoundRect(p.border, Offset(x, 0f), Size(trackW, size.height), CornerRadius(trackW / 2f))
            val fillH = size.height * t
            drawRoundRect(color, Offset(x, size.height - fillH), Size(trackW, fillH), CornerRadius(trackW / 2f))
            val thumbH = 14.dp.toPx()
            val ty = (size.height - fillH - thumbH / 2f).coerceIn(0f, size.height - thumbH)
            drawRoundRect(p.text, Offset(2.dp.toPx(), ty), Size(size.width - 4.dp.toPx(), thumbH), CornerRadius(5.dp.toPx()))
        }
    }
}

@Composable
private fun LayerStrip(
    layer: Layer, selected: Boolean, missing: Boolean,
    onSelect: () -> Unit, onVolume: (Float) -> Unit, onCommit: () -> Unit, onToggle: () -> Unit
) {
    val p = LocalLk.current
    val shape = RoundedCornerShape(14.dp)
    val col = typeColor(layer.type)
    val select = rememberUpdatedState(onSelect)
    val toggle = rememberUpdatedState(onToggle)
    Column(
        Modifier
            .width(88.dp)
            .clip(shape)
            .background(p.surface)
            .border(if (selected) 2.dp else 1.dp, if (selected) p.accent else p.border, shape)
            .pointerInput(Unit) { detectTapGestures(onTap = { select.value() }) }
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.clip(RoundedCornerShape(6.dp)).background(if (layer.enabled) col else p.border).padding(horizontal = 6.dp, vertical = 1.dp)) {
            Text(typeTag(layer.type), fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
        }
        VFader(layer.volume, 1.5f, if (layer.enabled) col else p.muted, onVolume, onCommit, Modifier.padding(vertical = 6.dp))
        Text("${(layer.volume * 100).roundToInt()}%", fontSize = 11.sp, color = p.muted)
        Text(
            layer.presetName.ifBlank { "Layer" }, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            color = if (missing) p.danger else p.text
        )
        Box(
            Modifier
                .padding(top = 6.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (layer.enabled) p.surfaceHigh else p.danger)
                .pointerInput(Unit) { detectTapGestures(onTap = { toggle.value() }) }
                .padding(horizontal = 14.dp, vertical = 5.dp)
        ) {
            Text(if (layer.enabled) "On" else "Muted", fontSize = 11.sp, color = if (layer.enabled) p.text else Color.White)
        }
    }
}

@Composable
fun TabPills(labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val p = LocalLk.current
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { i, l ->
            val sel = i == selected
            val cb = rememberUpdatedState(onSelect)
            Box(
                Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(if (sel) p.accent else p.surface)
                    .border(1.dp, if (sel) p.accent else p.border, RoundedCornerShape(999.dp))
                    .pointerInput(Unit) { detectTapGestures(onTap = { cb.value(i) }) }
                    .padding(horizontal = 14.dp, vertical = 7.dp)
            ) { Text(l, fontSize = 13.sp, color = if (sel) p.onAccent else p.muted, fontWeight = FontWeight.SemiBold) }
        }
    }
}

/** The patch editor: layers as mixer strips with a tabbed detail panel for the selected one. */
@Composable
fun EditorScreen(vm: MainViewModel, patch: Patch) {
    val p = LocalLk.current
    var picker by remember { mutableStateOf(false) }
    var replaceIndex by remember { mutableIntStateOf(-1) }
    var synthIndex by remember { mutableIntStateOf(-1) }
    var instPicker by remember { mutableStateOf(false) }
    var instReplace by remember { mutableIntStateOf(-1) }
    var addDialog by remember { mutableStateOf(false) }
    var sel by remember { mutableIntStateOf(0) }       // selected layer; -2 = patch effects
    var tab by remember { mutableIntStateOf(0) }

    val si = synthIndex
    if (si in patch.layers.indices && patch.layers[si].type == 1) {
        SynthEditor(
            layer = patch.layers[si],
            onChange = { nl ->
                val d = vm.draft ?: patch
                if (si in d.layers.indices) {
                    vm.updateDraft(d.copy(layers = d.layers.toMutableList().also { it[si] = nl }), preview = false)
                    AudioEngine.liveSynth(nl)   // hear every knob move as it happens
                }
            },
            onCommit = { },
            onClose = { synthIndex = -1 }
        )
        return
    }
    if (sel >= patch.layers.size) sel = patch.layers.size - 1
    if (sel == -1 && patch.layers.isNotEmpty()) sel = 0

    // structural = the patch has to be rebuilt (layer switched on/off). Everything else is heard live.
    fun setLayer(i: Int, nl: Layer, structural: Boolean) {
        val d = vm.draft ?: patch
        if (i in d.layers.indices) {
            vm.updateDraft(d.copy(layers = d.layers.toMutableList().also { it[i] = nl }), structural)
            if (!structural) AudioEngine.liveLayer(nl)
        }
    }
    fun commit() { }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { vm.cancelDraft() }) { Text("Cancel") }
            OutlinedTextField(
                value = patch.name,
                onValueChange = { vm.updateDraft((vm.draft ?: patch).copy(name = it), preview = false) },
                singleLine = true,
                label = { Text("Patch name") },
                modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
            )
            Button(onClick = { vm.saveDraft() }) { Text("Save") }
        }
        if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        // mixer strips
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            patch.layers.forEachIndexed { i, l ->
                LayerStrip(
                    layer = l, selected = sel == i,
                    missing = (l.type == 0 && !vm.sfManager.exists(l.sf)) || (l.type == 2 && !vm.instManager.exists(l.sf)),
                    onSelect = { sel = i },
                    onVolume = { v -> setLayer(i, l.copy(volume = v), false) },
                    onCommit = { commit() },
                    onToggle = { setLayer(i, l.copy(enabled = !l.enabled), true) }
                )
            }
            // patch effects strip
            Column(
                Modifier
                    .width(88.dp).height(278.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.surface)
                    .border(if (sel == -2) 2.dp else 1.dp, if (sel == -2) p.accent else p.border, RoundedCornerShape(14.dp))
                    .pointerInput(Unit) { detectTapGestures(onTap = { sel = -2 }) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("FX", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = if (sel == -2) p.accent else p.text)
                Text("whole patch", fontSize = 11.sp, color = p.muted)
            }
            Column(
                Modifier
                    .width(88.dp).height(278.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, p.border, RoundedCornerShape(14.dp))
                    .pointerInput(Unit) { detectTapGestures(onTap = { addDialog = true }) },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("+", fontSize = 28.sp, color = p.accent)
                Text("Layer", fontSize = 12.sp, color = p.muted)
            }
        }

        // detail panel
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp)) {
            if (sel == -2) {
                PatchFxCard(
                    fx = patch.fx,
                    onChange = { nf ->
                        vm.updateDraft((vm.draft ?: patch).copy(fx = nf), preview = false)
                        AudioEngine.liveFx(nf)
                    },
                    onCommit = { commit() },
                    startOpen = true
                )
            } else if (sel in patch.layers.indices) {
                val l = patch.layers[sel]
                TabPills(listOf("Mix", "Sound", "Range", "Filter", "Envelope", "Effects"), tab) { tab = it }
                Column(Modifier.padding(top = 8.dp)) {
                    when (tab) {
                        0 -> {
                            ParamSlider("Volume", l.volume, 0f..1.5f, { "${(it * 100).roundToInt()}%" }, { setLayer(sel, l.copy(volume = it), false) }, { commit() })
                            val panText = if (l.pan < -0.02f) "L${(-l.pan * 100).roundToInt()}" else if (l.pan > 0.02f) "R${(l.pan * 100).roundToInt()}" else "Center"
                            ParamSlider("Pan", l.pan, -1f..1f, { panText }, { setLayer(sel, l.copy(pan = it), false) }, { commit() })
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 4.dp)) {
                                Text("Transpose ${if (l.transpose > 0) "+" else ""}${l.transpose}", fontSize = 13.sp, modifier = Modifier.weight(1f))
                                for (step in listOf(-12, -1, 1, 12)) {
                                    OutlinedButton(
                                        onClick = { setLayer(sel, l.copy(transpose = (l.transpose + step).coerceIn(-36, 36)), false) },
                                        contentPadding = PaddingValues(horizontal = 6.dp),
                                        modifier = Modifier.padding(start = 4.dp)
                                    ) { Text(if (step > 0) "+$step" else "$step", fontSize = 12.sp) }
                                }
                            }
                        }
                        1 -> {
                            Text(
                                (if (l.type == 1) "Built-in synth: " else if (l.type == 2) "Sampler instrument: " else "SoundFont: ") + l.presetName,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (l.type == 0) Text(l.sf, fontSize = 12.sp, color = p.muted)
                            if ((l.type == 0 && !vm.sfManager.exists(l.sf)) || (l.type == 2 && !vm.instManager.exists(l.sf))) {
                                Text("The file for this sound is missing. Pick another sound.", fontSize = 12.sp, color = p.danger)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                                if (l.type == 1) {
                                    Button(onClick = { synthIndex = sel }) { Text("Edit synth") }
                                } else {
                                    Button(onClick = {
                                        if (l.type == 2) { instReplace = sel; instPicker = true } else { replaceIndex = sel; picker = true }
                                    }) { Text(if (l.type == 2) "Change instrument" else "Change sound") }
                                }
                                OutlinedButton(onClick = {
                                    val d = vm.draft ?: patch
                                    vm.updateDraft(d.copy(layers = d.layers.toMutableList().also { it.removeAt(sel) }))
                                    sel = (sel - 1).coerceAtLeast(0)
                                }) { Text("Remove layer") }
                            }
                        }
                        2 -> {
                            ParamSlider("Lowest key", l.keyLow.toFloat(), 0f..127f, { noteName(it.roundToInt()) },
                                { setLayer(sel, l.copy(keyLow = it.roundToInt().coerceAtMost(l.keyHigh)), false) }, { commit() })
                            ParamSlider("Highest key", l.keyHigh.toFloat(), 0f..127f, { noteName(it.roundToInt()) },
                                { setLayer(sel, l.copy(keyHigh = it.roundToInt().coerceAtLeast(l.keyLow)), false) }, { commit() })
                            ParamSlider("Lowest velocity", l.velLow.toFloat(), 1f..127f, { it.roundToInt().toString() },
                                { setLayer(sel, l.copy(velLow = it.roundToInt().coerceIn(1, l.velHigh)), false) }, { commit() })
                            ParamSlider("Highest velocity", l.velHigh.toFloat(), 1f..127f, { it.roundToInt().toString() },
                                { setLayer(sel, l.copy(velHigh = it.roundToInt().coerceAtLeast(l.velLow)), false) }, { commit() })
                            Text("Use key ranges to split the keyboard, and velocity ranges to switch layers by how hard you play.", fontSize = 11.sp, color = p.muted)
                        }
                        3 -> {
                            Text("Shapes the tone of this sound only. You hear it as you turn the knobs.", fontSize = 12.sp, color = p.muted)
                            ChoiceRow(listOf("Off", "Low-pass", "High-pass"), l.filterType) { setLayer(sel, l.copy(filterType = it), false) }
                            if (l.filterType != 0) {
                                KnobRow {
                                    LogKnob("Cutoff", l.cutoff, 20f, 20000f, { "${it.roundToInt()} Hz" }, { setLayer(sel, l.copy(cutoff = it), false) }, { })
                                    LinKnob("Resonance", l.resonance, 0f, 1f, { "${(it * 100).roundToInt()}%" }, { setLayer(sel, l.copy(resonance = it), false) }, { })
                                }
                                Text(
                                    if (l.filterType == 1) "Low-pass removes the highs: lower the cutoff for a darker, softer sound."
                                    else "High-pass removes the lows: raise the cutoff to thin the sound out.",
                                    fontSize = 11.sp, color = p.muted
                                )
                            }
                        }
                        4 -> {
                            Text("Attack: how fast the sound fades in when you press a key", fontSize = 12.sp)
                            val atkMode = if (l.attackSec < 0f) 0 else if (l.attackSec == 0f) 1 else 2
                            ChoiceRow(listOf("Sound default", "Instant", "Custom"), atkMode) { m ->
                                setLayer(sel, l.copy(attackSec = when (m) { 0 -> -1f; 1 -> 0f; else -> if (l.attackSec > 0f) l.attackSec else 0.5f }), false)
                            }
                            if (atkMode == 2) {
                                LogSlider(
                                    "Attack time", l.attackSec, 0.01f, 8f,
                                    { if (it < 1f) "${(it * 1000).roundToInt()} ms" else "%.1f s".format(it) },
                                    { setLayer(sel, l.copy(attackSec = it), false) }, { commit() }
                                )
                            }
                            Text("Slow attacks give soft pads and swells.", fontSize = 11.sp, color = p.muted)
                            Text("Release: how long the sound rings after you lift the key", fontSize = 12.sp, modifier = Modifier.padding(top = 14.dp))
                            val relMode = if (l.releaseSec < 0f) 0 else if (l.releaseSec == 0f) 1 else 2
                            ChoiceRow(listOf("Sound default", "Kill", "Custom"), relMode) { m ->
                                setLayer(sel, l.copy(releaseSec = when (m) { 0 -> -1f; 1 -> 0f; else -> if (l.releaseSec > 0f) l.releaseSec else 1.5f }), false)
                            }
                            if (relMode == 2) {
                                LogSlider(
                                    "Release time", l.releaseSec, 0.05f, 12f,
                                    { if (it < 1f) "${(it * 1000).roundToInt()} ms" else "%.1f s".format(it) },
                                    { setLayer(sel, l.copy(releaseSec = it), false) }, { commit() }
                                )
                            }
                            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                                Column(Modifier.weight(1f)) {
                                    Text("Sustain pedal", fontSize = 14.sp)
                                    Text("Off = the pedal does not hold this layer", fontSize = 11.sp, color = p.muted)
                                }
                                Switch(checked = l.sustainPedal, onCheckedChange = { setLayer(sel, l.copy(sustainPedal = it), false) })
                            }
                        }
                        else -> {
                            ParamSlider("Chorus", l.sendChorus, 0f..1f, { "${(it * 100).roundToInt()}%" }, { setLayer(sel, l.copy(sendChorus = it), false) }, { commit() })
                            ParamSlider("Delay", l.sendDelay, 0f..1f, { "${(it * 100).roundToInt()}%" }, { setLayer(sel, l.copy(sendDelay = it), false) }, { commit() })
                            ParamSlider("Reverb", l.sendReverb, 0f..1f, { "${(it * 100).roundToInt()}%" }, { setLayer(sel, l.copy(sendReverb = it), false) }, { commit() })
                            Text("How much of this layer goes into the patch effects. Set the effect sounds on the FX strip.", fontSize = 11.sp, color = p.muted)
                        }
                    }
                }
            } else {
                LkCard {
                    Text("No layers yet", fontWeight = FontWeight.SemiBold)
                    Text("Tap + Layer to add a SoundFont, the built-in synth, or a sampler instrument.", fontSize = 12.sp, color = p.muted)
                }
            }
        }
        TestKeyboard()
    }

    if (addDialog) {
        AlertDialog(
            onDismissRequest = { addDialog = false },
            title = { Text("Add a layer") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { addDialog = false; replaceIndex = -1; picker = true }, modifier = Modifier.fillMaxWidth()) { Text("SoundFont") }
                    Button(
                        onClick = {
                            addDialog = false
                            val cur = vm.draft ?: patch
                            val (nm, sp) = SynthPresets.all[1]
                            vm.updateDraft(cur.copy(layers = cur.layers + Layer(sf = "", preset = 0, presetName = nm, type = 1, synth = sp)))
                            sel = cur.layers.size
                            synthIndex = cur.layers.size
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Built-in synth") }
                    OutlinedButton(onClick = { addDialog = false; instReplace = -1; instPicker = true }, modifier = Modifier.fillMaxWidth()) { Text("Sampler instrument") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { addDialog = false }) { Text("Close") } }
        )
    }

    if (instPicker) {
        AlertDialog(
            onDismissRequest = { instPicker = false },
            title = { Text("Choose sampler instrument") },
            text = {
                if (vm.instruments.isEmpty()) {
                    Text("No sampler instruments yet. Close this and import one in Library > Sounds.")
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
                                        sel = cur.layers.size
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
                    sel = cur.layers.size
                }
            },
            onDismiss = { picker = false }
        )
    }
}
