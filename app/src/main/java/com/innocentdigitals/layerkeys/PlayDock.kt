package com.innocentdigitals.layerkeys

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
private fun DockChip(label: String, value: String, active: Boolean, open: Boolean, modifier: Modifier, onTap: () -> Unit) {
    val p = LocalLk.current
    val cb = rememberUpdatedState(onTap)
    Column(
        modifier
            .background(if (open) p.surfaceHigh else p.surface, RoundedCornerShape(12.dp))
            .border(if (open) 2.dp else 1.dp, if (open) p.accent else p.border, RoundedCornerShape(12.dp))
            .pointerInput(Unit) { detectTapGestures(onTap = { cb.value() }) }
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(label, fontSize = 10.sp, color = p.muted)
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = if (active) p.accent else p.text, maxLines = 1)
    }
}

/** Bottom dock of the Play screen: Transpose, Tempo, Metronome and Levels. Tap a chip to open its panel. */
@Composable
fun PlayDock(vm: MainViewModel) {
    val p = LocalLk.current
    val view = LocalView.current
    var open by remember { mutableIntStateOf(-1) }
    val tr = vm.settings.transpose
    val pct = (PlayerSession.tempo * 100f).roundToInt()
    val hasStems = PlayerSession.tracks.isNotEmpty()
    val metroBpm = vm.effectiveMetroBpm().roundToInt()

    fun haptic() {
        if (vm.settings.haptics) view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
    }

    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        AnimatedVisibility(visible = open >= 0) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .padding(bottom = 6.dp)
                    .background(p.surface, RoundedCornerShape(14.dp))
                    .border(1.dp, p.border, RoundedCornerShape(14.dp))
                    .padding(10.dp)
            ) {
                when (open) {
                    0 -> {
                        StepperChip(
                            "Transpose (semitones)", if (tr > 0) "+$tr" else "$tr", tr != 0,
                            { haptic(); vm.changeTranspose(-1) }, { haptic(); vm.changeTranspose(1) }, { vm.resetTranspose() }
                        )
                        Text("Shifts everything your keys play, on every patch, until you change it. Tap the number to reset.", fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(top = 4.dp))
                    }
                    1 -> {
                        if (!hasStems && vm.mode == 0) {
                            Text("Load stems in the Stems tab to change their tempo.", fontSize = 13.sp, color = p.muted)
                        } else {
                            StepperChip(
                                "Stem tempo", "$pct%", pct != 100,
                                { haptic(); vm.changeTempo(-1) }, { haptic(); vm.changeTempo(1) }, { vm.resetTempo() }
                            )
                            Slider(value = PlayerSession.tempo, onValueChange = { vm.setTempo(it) }, valueRange = 0.5f..1.5f)
                            val bpm = vm.currentStemBpm()
                            if (bpm > 0f) Text("${(bpm * PlayerSession.tempo).roundToInt()} BPM", fontSize = 12.sp, color = p.muted)
                        }
                    }
                    2 -> MetroQuick(vm)
                    3 -> {
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text("Keys ${(vm.settings.masterGain * 100).roundToInt()}%", fontSize = 12.sp, color = p.muted)
                                Slider(value = vm.settings.masterGain, onValueChange = { vm.updateSettings(vm.settings.copy(masterGain = it)) }, valueRange = 0f..1.5f)
                            }
                            Column(Modifier.weight(1f)) {
                                Text("Stems ${(PlayerSession.master * 100).roundToInt()}%", fontSize = 12.sp, color = p.muted)
                                Slider(value = PlayerSession.master, onValueChange = { vm.setPlayerMaster(it) }, valueRange = 0f..1.5f)
                            }
                        }
                    }
                    else -> {}
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.fillMaxWidth()) {
            DockChip("Transpose", if (tr > 0) "+$tr" else "$tr", tr != 0, open == 0, Modifier.weight(1f)) { haptic(); open = if (open == 0) -1 else 0 }
            DockChip("Tempo", "$pct%", pct != 100, open == 1, Modifier.weight(1f)) { haptic(); open = if (open == 1) -1 else 1 }
            DockChip("Metronome", if (vm.metroOn) "$metroBpm on" else "$metroBpm", vm.metroOn, open == 2, Modifier.weight(1f)) { haptic(); open = if (open == 2) -1 else 2 }
            DockChip("Levels", "Mix", false, open == 3, Modifier.weight(1f)) { haptic(); open = if (open == 3) -1 else 3 }
        }
    }
}
