package com.innocentdigitals.layerkeys

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

private fun bpmText(v: Float): String = if (v <= 0f) "" else if (v == v.toInt().toFloat()) v.toInt().toString() else "%.1f".format(v)

/** Compact "- value +" control with a label; tap the value to reset. */
@Composable
fun StepperChip(
    label: String, value: String, highlight: Boolean,
    onMinus: () -> Unit, onPlus: () -> Unit, onReset: () -> Unit, modifier: Modifier = Modifier
) {
    val p = LocalLk.current
    Column(
        modifier
            .background(p.surface, RoundedCornerShape(12.dp))
            .border(1.dp, p.border, RoundedCornerShape(12.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) {
        Text(label, fontSize = 10.sp, color = p.muted)
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = onMinus, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(40.dp)) { Text("-", fontSize = 16.sp) }
            Box(
                Modifier.weight(1f).pointerInput(Unit) { detectTapGestures(onTap = { onReset() }) }.padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = if (highlight) p.accent else p.text)
            }
            OutlinedButton(onClick = onPlus, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(40.dp)) { Text("+", fontSize = 16.sp) }
        }
    }
}

/** Quick metronome strip for the Perform page. */
@Composable
fun MetroQuick(vm: MainViewModel) {
    val p = LocalLk.current
    val view = LocalView.current
    val bpm = vm.effectiveMetroBpm().roundToInt()
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (vm.metroOn) {
            Button(onClick = { vm.toggleMetro() }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Metronome on", fontSize = 13.sp) }
        } else {
            OutlinedButton(onClick = { vm.toggleMetro() }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Metronome", fontSize = 13.sp) }
        }
        Text("  ${vm.settings.metroBeats}/4", fontSize = 12.sp, color = p.muted, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { vm.changeMetroBpm(-1) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(40.dp)) { Text("-", fontSize = 16.sp) }
        Text("$bpm", fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(50.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        OutlinedButton(onClick = { vm.changeMetroBpm(1) }, contentPadding = PaddingValues(0.dp), modifier = Modifier.width(40.dp)) { Text("+", fontSize = 16.sp) }
    }
}

@Composable
fun TempoCard(vm: MainViewModel) {
    val p = LocalLk.current
    val pct = (PlayerSession.tempo * 100f).roundToInt()
    val bpm = vm.currentStemBpm()
    var text by remember(PlayerSession.owner, vm.activePerformanceId) { mutableStateOf(bpmText(bpm)) }
    LkCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Tempo", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(
                "$pct%" + if (bpm > 0f) "   ${(bpm * PlayerSession.tempo).roundToInt()} BPM" else "",
                fontWeight = FontWeight.Bold, color = if (pct != 100) p.accent else p.text
            )
        }
        Slider(value = PlayerSession.tempo, onValueChange = { vm.setTempo(it) }, valueRange = 0.5f..1.5f)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            for ((label, d) in listOf("-5" to -5, "-1" to -1, "+1" to 1, "+5" to 5)) {
                OutlinedButton(onClick = { vm.changeTempo(d) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text(label, fontSize = 13.sp) }
            }
            OutlinedButton(onClick = { vm.resetTempo() }, modifier = Modifier.weight(1.3f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text("100%", fontSize = 13.sp) }
        }
        OutlinedTextField(
            value = text,
            onValueChange = { t ->
                text = t
                val v = t.toFloatOrNull()
                if (t.isEmpty()) vm.setStemBpm(0f) else if (v != null) vm.setStemBpm(v)
            },
            label = { Text("Original tempo of the stems in BPM (optional)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
        )
        Text(
            "Speeds up or slows down the stems without changing their pitch. Patch cues still land on the same musical moments.",
            fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
fun MetronomeCard(vm: MainViewModel) {
    val p = LocalLk.current
    val s = vm.settings
    val bpm = vm.effectiveMetroBpm().roundToInt()
    LkCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Metronome", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("$bpm BPM", fontWeight = FontWeight.Bold)
        }
        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (vm.metroOn) {
                Button(onClick = { vm.toggleMetro() }, modifier = Modifier.weight(1f)) { Text("Stop") }
            } else {
                Button(onClick = { vm.toggleMetro() }, modifier = Modifier.weight(1f)) { Text("Start") }
            }
            OutlinedButton(onClick = { vm.tapTempo() }, modifier = Modifier.weight(1f)) { Text("Tap tempo") }
        }
        Slider(
            value = s.metroBpm.toFloat(),
            onValueChange = { vm.updateSettings(s.copy(metroBpm = it.roundToInt().coerceIn(30, 300), metroFollow = false)) },
            valueRange = 30f..300f,
            enabled = !s.metroFollow
        )
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            for ((label, d) in listOf("-5" to -5, "-1" to -1, "+1" to 1, "+5" to 5)) {
                OutlinedButton(onClick = { vm.changeMetroBpm(d) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text(label, fontSize = 13.sp) }
            }
        }
        Text("Beats per bar", fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        val beatOpts = listOf(2, 3, 4, 5, 6, 7)
        ChoiceRow(beatOpts.map { it.toString() }, beatOpts.indexOf(s.metroBeats).coerceAtLeast(0)) { vm.updateSettings(s.copy(metroBeats = beatOpts[it])) }
        Text("Subdivision", fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        ChoiceRow(listOf("None", "8ths", "Triplets", "16ths"), s.metroSub - 1) { vm.updateSettings(s.copy(metroSub = it + 1)) }
        Text("Sound", fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        ChoiceRow(listOf("Click", "Wood", "Beep"), s.metroSound) { vm.updateSettings(s.copy(metroSound = it)) }
        Text("Volume ${(s.metroVol * 100).roundToInt()}%", fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        Slider(value = s.metroVol, onValueChange = { vm.updateSettings(s.copy(metroVol = it)) }, valueRange = 0f..1f)
        Text("Count-in before the stems start", fontSize = 12.sp)
        ChoiceRow(listOf("Off", "1 bar", "2 bars"), s.metroCountIn) { vm.updateSettings(s.copy(metroCountIn = it)) }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Follow the stems' tempo", fontSize = 14.sp)
                Text("Needs the original BPM set in the Tempo card", fontSize = 11.sp, color = p.muted)
            }
            Switch(checked = s.metroFollow, onCheckedChange = { vm.updateSettings(s.copy(metroFollow = it)) })
        }
    }
}
