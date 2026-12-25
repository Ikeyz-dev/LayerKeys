package com.innocentdigitals.layerkeys

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.floor
import kotlin.math.roundToInt

/** A time you can type: "48", "48.5", "0:48" or "1:05.25". Applied when you press Done or leave the field. */
@Composable
fun TimeField(label: String, valueSec: Float, modifier: Modifier = Modifier, onValue: (Float) -> Unit) {
    var text by remember(valueSec) { mutableStateOf(fmtCue2(valueSec)) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current

    fun commit() {
        val v = parseTime(text)
        if (v != null && v >= 0f) {
            if (Math.abs(v - valueSec) > 0.0005f) onValue(v) else text = fmtCue2(valueSec)
        } else {
            text = fmtCue2(valueSec)
        }
    }

    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit(); focus.clearFocus() }),
        modifier = modifier.onFocusChanged {
            if (focused && !it.isFocused) commit()
            focused = it.isFocused
        }
    )
}

private val LAUNCH_LABELS = listOf("Now", "Beat", "Bar", "2 bars", "4 bars", "Section end")
private val NAME_CHIPS = listOf("Intro", "Verse", "Pre-chorus", "Chorus", "Bridge", "Solo", "Break", "Outro")

fun barBeatText(pos: Float, song: SongInfo): String {
    if (song.bpm <= 0f) return ""
    val beat = 60f / song.bpm
    val idx = floor((pos - song.offsetSec) / beat).toInt()
    if (idx < 0) return "Pre-roll"
    return "Bar ${idx / song.beats + 1}  Beat ${idx % song.beats + 1}"
}

private fun sectionColor(i: Int): Color = Color(TILE_COLORS[i % TILE_COLORS.size])

/** Compact play / stop line for the stems (used on the Perform page in Scenario mode). */
@Composable
fun MiniTransport(vm: MainViewModel) {
    val p = LocalLk.current
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = { vm.playerToggle() }, contentPadding = PaddingValues(horizontal = 18.dp)) {
            Text(if (PlayerSession.playing) "Pause" else "Play stems")
        }
        OutlinedButton(onClick = { vm.playerStopAll() }, modifier = Modifier.padding(start = 6.dp), contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Stop") }
        Text(
            "  ${fmtTime(PlayerSession.position)} / ${fmtTime(PlayerSession.duration)}",
            fontSize = 12.sp, color = p.muted
        )
    }
}

/**
 * Live controls for the stems: a TAP pad plus one pad per section.
 *  - tap a section: it enters at the next beat/bar (Launch setting), so it is always in time;
 *  - tap TAP while a section is queued: it enters right on your tap, at your tempo;
 *  - tap TAP while playing: the stems follow your tapped tempo;
 *  - tap TAP in time while stopped (one bar of beats): the stems start on the next beat.
 * Section pads fire on a clean tap only (finger lifted without moving), and the pad area scrolls
 * vertically, so scrolling through them never launches anything.
 */
@Composable
fun LiveSectionBar(vm: MainViewModel, gridMaxHeight: Dp = 150.dp) {
    val p = LocalLk.current
    val view = LocalView.current
    val song = PlayerSession.song
    val q = LAUNCH_LABELS[vm.settings.launchQuant.coerceIn(0, 5)]
    val curIdx = vm.sectionIndexAt(PlayerSession.position)
    val need = maxOf(2, song.beats)
    val hint = when {
        PlayerSession.playing && vm.queuedSection != null -> "enter now"
        PlayerSession.playing -> "my tempo"
        vm.tapCount > 0 -> "${vm.tapCount} of $need"
        else -> "count-in"
    }

    Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .weight(1f)
                    .height(52.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(p.accent)
                    .pointerInput(Unit) {
                        detectTapGestures(onPress = {
                            if (vm.settings.haptics) view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                            vm.tapPad()
                            tryAwaitRelease()
                        })
                    },
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("TAP", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = p.onAccent)
                    Text(hint, fontSize = 10.sp, color = p.onAccent)
                }
            }
            Spacer(Modifier.width(8.dp))
            Column(Modifier.width(132.dp)) {
                OutlinedButton(onClick = { vm.cycleLaunchQuant() }, contentPadding = PaddingValues(horizontal = 6.dp), modifier = Modifier.fillMaxWidth()) {
                    Text("Launch: $q", fontSize = 12.sp, maxLines = 1)
                }
                Text(barBeatText(PlayerSession.position, song), fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (song.sections.isNotEmpty()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = gridMaxHeight)
                    .verticalScroll(rememberScrollState())
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                song.sections.withIndex().chunked(3).forEach { rowItems ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        rowItems.forEach { (i, sec) ->
                            SectionPad(
                                name = sec.name,
                                color = sectionColor(i),
                                current = PlayerSession.playing && i == curIdx,
                                queued = vm.queuedSection == sec.id,
                                selected = !PlayerSession.playing && vm.selectedSection == sec.id,
                                modifier = Modifier.weight(1f)
                            ) {
                                if (vm.settings.haptics) view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
                                vm.launchSection(sec.id)
                            }
                        }
                        repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionPad(name: String, color: Color, current: Boolean, queued: Boolean, selected: Boolean, modifier: Modifier, onTap: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    val tapCb = rememberUpdatedState(onTap)
    val blink = rememberInfiniteTransition(label = "queued")
    val a by blink.animateFloat(0.25f, 1f, infiniteRepeatable(tween(380), RepeatMode.Reverse), label = "blinkAlpha")
    val borderMod = when {
        queued -> Modifier.border(3.dp, Color.White.copy(alpha = a), shape)
        selected -> Modifier.border(2.dp, color, shape)
        else -> Modifier
    }
    Box(
        modifier
            .height(48.dp)
            .clip(shape)
            .background(if (current) color else color.copy(alpha = 0.3f))
            .then(borderMod)
            .pointerInput(Unit) {
                // a clean tap only: dragging or scrolling over the pad does nothing
                detectTapGestures(onTap = { tapCb.value() })
            }
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(name, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** The song as a coloured strip with a moving playhead (display only). */
@Composable
fun SectionTimeline(song: SongInfo, position: Float, duration: Float, currentIdx: Int) {
    val p = LocalLk.current
    if (duration <= 0f) return
    val secs = song.sections
    BoxWithConstraints(Modifier.fillMaxWidth().height(38.dp).clip(RoundedCornerShape(10.dp)).background(p.surface)) {
        val full = maxWidth
        Row(Modifier.fillMaxSize()) {
            if (secs.isEmpty()) {
                Box(Modifier.weight(1f).fillMaxHeight().background(p.border))
            } else {
                val first = secs.first().startSec
                if (first > 0.05f) Box(Modifier.weight(first).fillMaxHeight().background(p.border))
                secs.forEachIndexed { i, s ->
                    val end = if (i + 1 < secs.size) secs[i + 1].startSec else duration
                    val w = (end - s.startSec).coerceAtLeast(0.001f)
                    Box(
                        Modifier.weight(w).fillMaxHeight().background(sectionColor(i).copy(alpha = if (i == currentIdx) 1f else 0.5f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(s.name, fontSize = 10.sp, color = Color.White, maxLines = 1, overflow = TextOverflow.Clip)
                    }
                }
            }
        }
        val frac = (position / duration).coerceIn(0f, 1f)
        Box(Modifier.offset(x = full * frac).width(3.dp).fillMaxHeight().background(Color.White))
    }
}

/** Editor: beat grid, launch quantization and the list of sections. */
@Composable
fun SectionsCard(vm: MainViewModel) {
    val p = LocalLk.current
    val song = PlayerSession.song
    val s = vm.settings
    val beatOpts = listOf(2, 3, 4, 5, 6, 7)

    LkCard {
        Text("Sections and beat grid", fontWeight = FontWeight.SemiBold)
        Text(
            "Split the stems into parts (Intro, Verse, Chorus...) that you can loop and jump between live. For jumps that land in time, set the original BPM in the Tempo card and mark where beat 1 is.",
            fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(top = 2.dp)
        )
        Text("Beats per bar", fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
        ChoiceRow(beatOpts.map { it.toString() }, beatOpts.indexOf(song.beats).coerceAtLeast(0)) { vm.updateSong(song.copy(beats = beatOpts[it])) }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            TimeField("First downbeat (m:ss.ss)", song.offsetSec, Modifier.weight(1f).padding(end = 8.dp)) { vm.updateSong(song.copy(offsetSec = it)) }
            OutlinedButton(onClick = { vm.updateSong(song.copy(offsetSec = ((PlayerSession.position * 100f).roundToInt() / 100f))) }, contentPadding = PaddingValues(horizontal = 10.dp)) {
                Text("Set to playhead", fontSize = 12.sp)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            for ((label, d) in listOf("-50ms" to -0.05f, "-10ms" to -0.01f, "+10ms" to 0.01f, "+50ms" to 0.05f)) {
                OutlinedButton(
                    onClick = { vm.updateSong(song.copy(offsetSec = (song.offsetSec + d).coerceAtLeast(0f))) },
                    modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)
                ) { Text(label, fontSize = 12.sp) }
            }
        }

        Text("Launch quantization (when a tapped section enters)", fontSize = 12.sp, modifier = Modifier.padding(top = 10.dp))
        ChoiceRow(listOf("Now", "Beat", "Bar", "2 bar", "4 bar", "End"), s.launchQuant) { vm.updateSettings(s.copy(launchQuant = it)) }
        Text("End = the section you tap waits until the current one finishes.", fontSize = 11.sp, color = p.muted)

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Follow section actions", fontSize = 14.sp)
                Text("Off plays straight through, ignoring loops", fontSize = 11.sp, color = p.muted)
            }
            Switch(checked = s.sectionLoops, onCheckedChange = { vm.updateSettings(s.copy(sectionLoops = it)) })
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 10.dp)) {
            Text("Sections (${song.sections.size})", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Button(onClick = { vm.addSectionAtPlayhead() }, enabled = PlayerSession.tracks.isNotEmpty(), contentPadding = PaddingValues(horizontal = 12.dp)) {
                Text("Add at playhead", fontSize = 13.sp)
            }
        }
        if (song.sections.isEmpty()) {
            Text("Play the stems, then tap Add at playhead where each part begins.", fontSize = 12.sp, color = p.muted, modifier = Modifier.padding(top = 4.dp))
        }

        song.sections.forEachIndexed { i, sec ->
            Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(sectionColor(i)))
                    OutlinedTextField(
                        value = sec.name,
                        onValueChange = { vm.updateSection(sec.copy(name = it)) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).padding(start = 8.dp)
                    )
                    TextButton(onClick = { vm.removeSection(sec.id) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Delete") }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (n in NAME_CHIPS) {
                        TextButton(onClick = { vm.updateSection(sec.copy(name = n)) }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(n, fontSize = 12.sp) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
                    TimeField("Start time (m:ss.ss)", sec.startSec, Modifier.weight(1f)) { vm.updateSection(sec.copy(startSec = it)) }
                    Text(barBeatText(sec.startSec, song), fontSize = 12.sp, color = p.muted, modifier = Modifier.padding(start = 8.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                    val bar = vm.barSeconds()
                    val beat = vm.beatSeconds()
                    OutlinedButton(onClick = { vm.updateSection(sec.copy(startSec = sec.startSec - bar)) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text("-bar", fontSize = 12.sp) }
                    OutlinedButton(onClick = { vm.updateSection(sec.copy(startSec = sec.startSec - beat)) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text("-beat", fontSize = 12.sp) }
                    OutlinedButton(onClick = { vm.updateSection(sec.copy(startSec = sec.startSec + beat)) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text("+beat", fontSize = 12.sp) }
                    OutlinedButton(onClick = { vm.updateSection(sec.copy(startSec = sec.startSec + bar)) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text("+bar", fontSize = 12.sp) }
                    OutlinedButton(onClick = { vm.updateSection(sec.copy(startSec = (PlayerSession.position * 100f).roundToInt() / 100f)) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text("Now", fontSize = 12.sp) }
                    OutlinedButton(onClick = { vm.playerSeek(sec.startSec) }, modifier = Modifier.weight(1f), contentPadding = PaddingValues(horizontal = 2.dp)) { Text("Go", fontSize = 12.sp) }
                }
                Text("When it ends", fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(top = 6.dp))
                ChoiceRow(listOf("Loop", "Next", "Stop", "x2", "x4"), sec.action) { vm.updateSection(sec.copy(action = it)) }
            }
        }
        if (song.sections.isNotEmpty()) {
            Text(
                "Loop = repeat until you jump elsewhere. Next = play on into the following section. Stop = stop at its end. x2 / x4 = play that many times, then continue.",
                fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}
