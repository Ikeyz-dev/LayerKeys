@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.innocentdigitals.layerkeys

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

fun fmtTime(sec: Float): String {
    val s = sec.toInt().coerceAtLeast(0)
    return "%d:%02d".format(s / 60, s % 60)
}

private fun tap(view: android.view.View, on: Boolean) {
    if (on) view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP)
}

@Composable
fun AppRoot(vm: MainViewModel) {
    val p = LocalLk.current
    val view = LocalView.current
    val keepAwake = vm.settings.keepAwake
    DisposableEffect(keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { }
    }
    BackHandler(enabled = vm.locked) { }
    val screen = if (vm.locked) Screen.PERFORM else vm.screen

    Scaffold(
        containerColor = p.bg,
        bottomBar = { if (!vm.locked) LkBottomBar(vm) }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            Crossfade(targetState = screen, label = "screen") { sc ->
                when (sc) {
                    Screen.PERFORM -> PerformScreen(vm)
                    Screen.PATCHES -> PatchesScreen(vm)
                    Screen.PLAYER -> PlayerScreen(vm)
                    Screen.SETTINGS -> SettingsScreen(vm)
                }
            }
        }
    }

    val msg = vm.message
    if (msg != null) {
        AlertDialog(
            onDismissRequest = { vm.message = null },
            confirmButton = { TextButton(onClick = { vm.message = null }) { Text("OK") } },
            text = { Text(msg) }
        )
    }
}

@Composable
private fun LkBottomBar(vm: MainViewModel) {
    val p = LocalLk.current
    val view = LocalView.current
    Column(Modifier.fillMaxWidth().background(p.surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        Row(Modifier.fillMaxWidth()) {
            NavItem("Perform", Icons.Filled.Home, vm.screen == Screen.PERFORM, Modifier.weight(1f)) { tap(view, vm.settings.haptics); vm.navigate(Screen.PERFORM) }
            NavItem("Patches", Icons.Filled.Edit, vm.screen == Screen.PATCHES, Modifier.weight(1f)) { tap(view, vm.settings.haptics); vm.navigate(Screen.PATCHES) }
            NavItem("Player", Icons.Filled.PlayArrow, vm.screen == Screen.PLAYER, Modifier.weight(1f)) { tap(view, vm.settings.haptics); vm.navigate(Screen.PLAYER) }
            NavItem("Settings", Icons.Filled.Settings, vm.screen == Screen.SETTINGS, Modifier.weight(1f)) { tap(view, vm.settings.haptics); vm.navigate(Screen.SETTINGS) }
        }
    }
}

@Composable
private fun NavItem(label: String, icon: ImageVector, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val p = LocalLk.current
    val tint by animateColorAsState(if (selected) p.accent else p.muted, label = "navTint")
    Column(
        modifier.clickable(onClick = onClick),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.width(36.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(if (selected) p.accent else Color.Transparent))
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.padding(top = 8.dp).size(22.dp))
        Text(label, fontSize = 11.sp, color = tint, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
    }
}

@Composable
private fun ModeToggle(mode: Int, onChange: (Int) -> Unit) {
    val p = LocalLk.current
    Row(Modifier.clip(RoundedCornerShape(10.dp)).background(p.surfaceHigh).border(1.dp, p.border, RoundedCornerShape(10.dp))) {
        listOf("Scenarios", "Performance").forEachIndexed { i, label ->
            val sel = i == mode
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (sel) p.accent else Color.Transparent)
                    .clickable { onChange(i) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = if (sel) p.onAccent else p.muted)
            }
        }
    }
}

@Composable
fun PerformScreen(vm: MainViewModel) {
    val p = LocalLk.current
    val view = LocalView.current
    LaunchedEffect(Unit) {
        while (true) {
            vm.pollPlayer()
            delay(if (PlayerSession.tracks.isNotEmpty()) 100 else 500)
        }
    }
    val ms = Regex("~([0-9.]+) ms").find(vm.streamInfo)?.groupValues?.get(1)

    Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            if (vm.locked) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(p.surfaceHigh)
                        .border(1.dp, p.border, RoundedCornerShape(10.dp))
                        .pointerInput(Unit) { detectTapGestures(onLongPress = { vm.locked = false }) }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                ) { Text("Locked. Hold to unlock", fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
            } else {
                ModeToggle(vm.mode) { vm.switchMode(it) }
            }
            Spacer(Modifier.weight(1f))
            if (!vm.locked) {
                OutlinedButton(onClick = { vm.locked = true }, contentPadding = PaddingValues(horizontal = 12.dp), modifier = Modifier.padding(end = 6.dp)) { Text("Lock", fontSize = 13.sp) }
            }
            Button(onClick = { vm.panic() }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Panic", fontSize = 13.sp) }
        }

        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 4.dp)) {
            Box(Modifier.size(9.dp).clip(CircleShape).background(if (vm.midiConnected != null) p.good else p.danger))
            Text(
                "  " + (vm.midiConnected ?: "No MIDI keyboard") + if (ms != null) "   $ms ms" else "",
                fontSize = 12.sp, color = p.muted, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f)
            )
            if (vm.recording) {
                Button(
                    onClick = { vm.toggleRecording() },
                    colors = ButtonDefaults.buttonColors(containerColor = p.danger),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) { Text("Stop  ${fmtTime(vm.recSeconds)}", fontSize = 12.sp) }
            } else {
                OutlinedButton(onClick = { vm.toggleRecording() }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Rec", fontSize = 12.sp) }
            }
        }

        NowPlaying(vm)

        Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val tr = vm.settings.transpose
            StepperChip(
                "Transpose", if (tr > 0) "+$tr" else "$tr", tr != 0,
                { tap(view, vm.settings.haptics); vm.changeTranspose(-1) },
                { tap(view, vm.settings.haptics); vm.changeTranspose(1) },
                { vm.resetTranspose() }, Modifier.weight(1f)
            )
            if (PlayerSession.tracks.isNotEmpty() || vm.mode == 1) {
                val pct = (PlayerSession.tempo * 100f).roundToInt()
                StepperChip(
                    "Tempo", "$pct%", pct != 100,
                    { tap(view, vm.settings.haptics); vm.changeTempo(-1) },
                    { tap(view, vm.settings.haptics); vm.changeTempo(1) },
                    { vm.resetTempo() }, Modifier.weight(1f)
                )
            }
        }
        MetroQuick(vm)

        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Keys ${(vm.settings.masterGain * 100).roundToInt()}%", fontSize = 11.sp, color = p.muted)
                Slider(value = vm.settings.masterGain, onValueChange = { vm.updateSettings(vm.settings.copy(masterGain = it)) }, valueRange = 0f..1.5f)
            }
            Column(Modifier.weight(1f)) {
                Text("Stems ${(PlayerSession.master * 100).roundToInt()}%", fontSize = 11.sp, color = p.muted)
                Slider(value = PlayerSession.master, onValueChange = { vm.setPlayerMaster(it) }, valueRange = 0f..1.5f)
            }
        }
        if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(bottom = 4.dp))

        if (vm.mode == 0 && PlayerSession.tracks.isNotEmpty()) {
            MiniTransport(vm)
            LiveSectionBar(vm)
            Spacer(Modifier.height(6.dp))
        }

        if (vm.mode == 0) ScenarioArea(vm, Modifier.weight(1f)) else PerformanceArea(vm, Modifier.weight(1f))
    }
}

/** The "display": big current patch name, like the screen on a hardware keyboard. */
@Composable
private fun NowPlaying(vm: MainViewModel) {
    val p = LocalLk.current
    val patch = vm.activePatch()
    val sub: String
    val right: String
    if (vm.mode == 1) {
        val pf = vm.activePerformance()
        val n = pf?.cues?.size ?: 0
        right = if (n > 0 && vm.perfCueIndex >= 0) "Cue ${vm.perfCueIndex + 1}/$n" else (pf?.name ?: "")
        sub = patch?.layers?.joinToString(" + ") { it.presetName }?.take(70) ?: ""
    } else {
        val tiles = vm.activeSetList()?.tiles ?: emptyList()
        val idx = tiles.indexOfFirst { it.patchId == patch?.id }
        right = if (idx >= 0) "${idx + 1} / ${tiles.size}" else ""
        sub = patch?.layers?.joinToString(" + ") { it.presetName }?.take(70) ?: ""
    }
    Row(
        Modifier
            .fillMaxWidth()
            .background(p.display, RoundedCornerShape(14.dp))
            .border(1.dp, p.border, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(if (vm.mode == 1) "Performance" else "Now playing", fontSize = 11.sp, color = p.accent, fontWeight = FontWeight.SemiBold)
            Text(patch?.name ?: "No patch", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = p.displayText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(sub, fontSize = 12.sp, color = p.displayMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(right, fontSize = 13.sp, color = p.displayMuted)
    }
}

@Composable
private fun ScenarioArea(vm: MainViewModel, modifier: Modifier) {
    val p = LocalLk.current
    val lists = vm.setLists
    if (lists.isEmpty()) return
    val activeIdx = lists.indexOfFirst { it.id == vm.activeSetListId }.coerceAtLeast(0)
    val pager = rememberPagerState(initialPage = activeIdx, pageCount = { lists.size })

    LaunchedEffect(pager.currentPage) {
        val sl = lists.getOrNull(pager.currentPage)
        if (sl != null && sl.id != vm.activeSetListId) vm.selectSetList(sl.id)
    }
    LaunchedEffect(vm.activeSetListId, lists.size) {
        val i = lists.indexOfFirst { it.id == vm.activeSetListId }
        if (i >= 0 && i != pager.currentPage) pager.animateScrollToPage(i)
    }

    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Text(
                lists.getOrNull(pager.currentPage)?.name ?: "",
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            if (lists.size > 1) {
                for (i in lists.indices) {
                    Box(
                        Modifier.padding(horizontal = 3.dp).size(if (i == pager.currentPage) 9.dp else 6.dp).clip(CircleShape)
                            .background(if (i == pager.currentPage) p.accent else p.border)
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        HorizontalPager(
            state = pager,
            modifier = Modifier.weight(1f),
            userScrollEnabled = !vm.locked,
            key = { lists.getOrNull(it)?.id ?: it }
        ) { page ->
            val sl = lists.getOrNull(page)
            if (sl == null || sl.tiles.isEmpty()) {
                Text("This scenario is empty. Open the Patches tab, then Edit layout to add patches.", color = p.muted, modifier = Modifier.padding(8.dp))
            } else {
                TileGrid(vm, sl)
            }
        }
    }
}

@Composable
private fun TileGrid(vm: MainViewModel, sl: SetList) {
    val view = LocalView.current
    val cols = sl.columns.coerceIn(1, 6)
    LazyVerticalGrid(
        columns = GridCells.Fixed(cols),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        items(sl.tiles, key = { it.patchId }, span = { t -> GridItemSpan(if (t.wide) minOf(2, cols) else 1) }) { t ->
            val patch = vm.patches.firstOrNull { it.id == t.patchId }
            if (patch != null) {
                PatchTile(
                    name = patch.name,
                    sub = "${patch.layers.size} layer" + if (patch.layers.size == 1) "" else "s",
                    colorIdx = t.color,
                    active = patch.id == vm.activePatchId
                ) {
                    tap(view, vm.settings.haptics)
                    vm.selectPatch(patch.id)
                }
            }
        }
    }
}

@Composable
fun PatchTile(name: String, sub: String, colorIdx: Int, active: Boolean, onClick: () -> Unit) {
    val p = LocalLk.current
    var pressed by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (pressed) 0.95f else 1f, label = "tileScale")
    val custom = colorIdx in TILE_COLORS.indices
    val base = if (custom) Color(TILE_COLORS[colorIdx]) else p.surface
    val fill by animateColorAsState(if (active && !custom) p.accent else base, label = "tileFill")
    val shape = RoundedCornerShape(16.dp)
    val borderColor = if (active) (if (custom) Color.White else p.accent) else p.border
    val fg = when {
        active && !custom -> p.onAccent
        custom -> Color.White
        else -> p.text
    }
    val fgSub = when {
        active && !custom -> p.onAccent
        custom -> Color.White
        else -> p.muted
    }
    Box(
        Modifier
            .fillMaxWidth()
            .height(96.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(shape)
            .background(fill)
            .border(if (active) 3.dp else 1.dp, borderColor, shape)
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = { pressed = true; tryAwaitRelease(); pressed = false },
                    onTap = { onClick() }
                )
            }
            .padding(12.dp)
    ) {
        Column(Modifier.align(Alignment.CenterStart)) {
            Text(name, color = fg, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(sub, color = fgSub, fontSize = 11.sp)
        }
    }
}

@Composable
private fun PerformanceArea(vm: MainViewModel, modifier: Modifier) {
    val p = LocalLk.current
    val pf = vm.activePerformance()
    Column(modifier) {
        if (!vm.locked && vm.performances.size > 1) {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (x in vm.performances) {
                    if (x.id == vm.activePerformanceId) {
                        Button(onClick = { vm.selectPerformance(x.id) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(x.name, maxLines = 1) }
                    } else {
                        OutlinedButton(onClick = { vm.selectPerformance(x.id) }, contentPadding = PaddingValues(horizontal = 12.dp)) { Text(x.name, maxLines = 1) }
                    }
                }
            }
        }
        if (pf == null) {
            Text(
                "No performance yet. Open Patches, then Performances, then New performance.",
                color = p.muted, modifier = Modifier.padding(top = 12.dp)
            )
            return@Column
        }
        Text(pf.name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp))
        if (vm.perfPreparing) {
            LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
            Text("Preparing stems and patches...", fontSize = 12.sp, color = p.muted)
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
            Button(
                onClick = { vm.playerToggle() },
                enabled = !vm.perfPreparing && PlayerSession.tracks.isNotEmpty(),
                contentPadding = PaddingValues(horizontal = 20.dp)
            ) { Text(if (PlayerSession.playing) "Pause" else "Play") }
            OutlinedButton(onClick = { vm.playerStopAll() }, modifier = Modifier.padding(start = 6.dp), contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Stop") }
            OutlinedButton(onClick = { vm.perfStep(-1) }, modifier = Modifier.padding(start = 6.dp), contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Prev") }
            OutlinedButton(onClick = { vm.perfStep(1) }, modifier = Modifier.padding(start = 6.dp), contentPadding = PaddingValues(horizontal = 12.dp)) { Text("Next") }
            Text("  ${fmtTime(PlayerSession.position)} / ${fmtTime(PlayerSession.duration)}", fontSize = 12.sp, color = p.muted)
        }
        val dur = PlayerSession.duration
        Slider(
            value = PlayerSession.position.coerceIn(0f, if (dur > 0f) dur else 1f),
            onValueChange = { vm.playerSeek(it) },
            valueRange = 0f..(if (dur > 0f) dur else 1f),
            enabled = dur > 0f && !vm.locked
        )
        LiveSectionBar(vm)
        Spacer(Modifier.height(4.dp))
        if (pf.cues.isEmpty()) {
            Text("This performance has no cues yet. Edit it in Patches, then Performances.", fontSize = 12.sp, color = p.muted)
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            itemsIndexed(pf.cues, key = { _, c -> c.id }) { i, c ->
                val cur = i == vm.perfCueIndex
                val name = vm.patches.firstOrNull { it.id == c.patchId }?.name ?: "(missing patch)"
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (cur) p.accent else p.surface)
                        .border(1.dp, if (cur) p.accent else p.border, RoundedCornerShape(12.dp))
                        .clickable { vm.perfJump(i) }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(fmtCue(c.timeSec), fontSize = 14.sp, color = if (cur) p.onAccent else p.muted, modifier = Modifier.width(64.dp))
                    Text(name, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = if (cur) p.onAccent else p.text, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}
