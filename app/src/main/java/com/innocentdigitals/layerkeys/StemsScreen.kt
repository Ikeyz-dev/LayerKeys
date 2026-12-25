package com.innocentdigitals.layerkeys

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

/** Stems tab: a live launcher (timeline, section pads, TAP) and a Setup view for importing, tempo, sections and recordings. */
@Composable
fun StemsScreen(vm: MainViewModel) {
    val p = LocalLk.current
    var setup by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Stems", fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            for ((i, label) in listOf("Live", "Setup").withIndex()) {
                val sel = (i == 1) == setup
                val cb = rememberUpdatedState(i == 1)
                Box(
                    Modifier
                        .padding(start = 6.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(if (sel) p.accent else p.surface)
                        .border(1.dp, if (sel) p.accent else p.border, RoundedCornerShape(999.dp))
                        .pointerInput(Unit) { detectTapGestures(onTap = { setup = cb.value }) }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) { Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (sel) p.onAccent else p.muted) }
            }
        }
        Box(Modifier.weight(1f)) {
            if (setup) PlayerScreen(vm) else StemsLive(vm) { setup = true }
        }
    }
}

@Composable
private fun StemsLive(vm: MainViewModel, openSetup: () -> Unit) {
    val p = LocalLk.current
    LaunchedEffect(Unit) {
        while (true) {
            vm.pollPlayer()
            delay(100)
        }
    }
    val song = PlayerSession.song
    val hasTracks = PlayerSession.tracks.isNotEmpty()
    val title = if (PlayerSession.owner == 1) (vm.activePerformance()?.name ?: "Performance") else "Free player"
    val curIdx = vm.sectionIndexAt(PlayerSession.position)

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        Text(
            (if (song.bpm > 0f) "${(song.bpm * PlayerSession.tempo).roundToInt()} BPM  ·  ${song.beats}/4" else "Tempo not set") +
                "   " + barBeatText(PlayerSession.position, song),
            fontSize = 12.sp, color = p.muted
        )
        if (!hasTracks) {
            LkCard(Modifier.padding(top = 12.dp)) {
                Text("No stems loaded", fontWeight = FontWeight.SemiBold)
                Text("Import your audio, add it to the player, and mark the sections. All of that is in Setup.", fontSize = 12.sp, color = p.muted)
                Button(onClick = openSetup, modifier = Modifier.padding(top = 8.dp)) { Text("Open Setup") }
            }
            return@Column
        }
        Spacer(Modifier.height(8.dp))
        SectionTimeline(song, PlayerSession.position, PlayerSession.duration, if (PlayerSession.playing) curIdx else -1)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Button(onClick = { vm.playerToggle() }, enabled = !vm.perfPreparing) { Text(if (PlayerSession.playing) "Pause" else "Play") }
            OutlinedButton(onClick = { vm.playerStopAll() }, modifier = Modifier.padding(start = 6.dp)) { Text("Stop") }
            Text("  ${fmtTime(PlayerSession.position)} / ${fmtTime(PlayerSession.duration)}", fontSize = 12.sp, color = p.muted)
        }
        if (song.sections.isEmpty()) {
            Text("No sections yet. Mark them in Setup, then they appear here as pads.", fontSize = 12.sp, color = p.muted, modifier = Modifier.padding(top = 8.dp))
        }
        LiveSectionBar(vm, 320.dp)

        // tempo
        val pct = (PlayerSession.tempo * 100f).roundToInt()
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StepperChip(
                "Tempo", "$pct%", pct != 100,
                { vm.changeTempo(-1) }, { vm.changeTempo(1) }, { vm.resetTempo() }, Modifier.weight(1f)
            )
            StepperChip(
                "Stem volume", "${(PlayerSession.master * 100).roundToInt()}%", false,
                { vm.setPlayerMaster((PlayerSession.master - 0.05f).coerceAtLeast(0f)) },
                { vm.setPlayerMaster((PlayerSession.master + 0.05f).coerceAtMost(1.5f)) },
                { vm.setPlayerMaster(0.8f) }, Modifier.weight(1f)
            )
        }

        // stem mutes: tap a pad to mute or unmute that stem
        Text("Stems", fontSize = 12.sp, color = p.muted, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            PlayerSession.tracks.chunked(2).forEach { rowItems ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowItems.forEach { t ->
                        val tcb = rememberUpdatedState(t)
                        Box(
                            Modifier
                                .weight(1f)
                                .height(44.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (t.muted) p.danger.copy(alpha = 0.35f) else p.surface)
                                .border(1.dp, if (t.muted) p.danger else p.border, RoundedCornerShape(12.dp))
                                .pointerInput(Unit) {
                                    detectTapGestures(onTap = { val cur = tcb.value; vm.updateTrack(cur.copy(muted = !cur.muted)) })
                                }
                                .padding(horizontal = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                (if (t.muted) "Muted: " else "") + t.file.substringBeforeLast('.'),
                                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (t.muted) p.danger else p.text
                            )
                        }
                    }
                    repeat(2 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}
