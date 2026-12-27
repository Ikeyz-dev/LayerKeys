package com.innocentdigitals.layerkeys

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Quick live mixer for one patch, opened by pressing and holding its tile on the Play screen.
 * Faders change each sound's volume instantly. The saved patch is untouched until you tap Save to patch,
 * and Reset to saved goes back to the volumes stored in the patch.
 */
@Composable
fun MixPanel(vm: MainViewModel, modifier: Modifier = Modifier) {
    val p = LocalLk.current
    val id = vm.mixPatchId ?: return
    val patch = vm.patches.firstOrNull { it.id == id }
    if (patch == null) {
        LaunchedEffect(Unit) { vm.closeMix() }
        return
    }
    val edited = vm.hasMix(id)

    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Mix: ${patch.name}", fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (edited) "Changed live. The saved patch is untouched until you tap Save to patch." else "Move a fader to change that sound. You hear it as you drag.",
                    fontSize = 11.sp, color = p.muted
                )
            }
            Button(onClick = { vm.closeMix() }) { Text("Done") }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (patch.layers.isEmpty()) {
                Text("This patch has no sounds yet.", fontSize = 13.sp, color = p.muted)
            }
            val rows = patch.layers.withIndex().chunked(5)
            rows.forEach { rowItems ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    rowItems.forEach { (_, layer) ->
                        val vol = vm.effectiveVolume(layer)
                        MixStrip(
                            layer = layer, vol = vol, changed = vm.mixOverrides.containsKey(layer.id), tall = rows.size == 1,
                            modifier = Modifier.weight(1f),
                            onVol = { vm.setMixVolume(layer, it) },
                            onCommit = { vm.commitMix() }
                        )
                    }
                    repeat(5 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = { vm.resetMix(id) }, enabled = edited, modifier = Modifier.weight(1f)) { Text("Reset to saved") }
            OutlinedButton(onClick = { vm.saveMixToPatch(id) }, enabled = edited, modifier = Modifier.weight(1f)) { Text("Save to patch") }
        }
    }
}

@Composable
private fun MixStrip(
    layer: Layer, vol: Float, changed: Boolean, tall: Boolean, modifier: Modifier,
    onVol: (Float) -> Unit, onCommit: () -> Unit
) {
    val p = LocalLk.current
    val shape = RoundedCornerShape(12.dp)
    val col = typeColor(layer.type)
    Column(
        modifier
            .clip(shape)
            .background(p.surface)
            .border(if (changed) 2.dp else 1.dp, if (changed) p.accent else p.border, shape)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(Modifier.clip(RoundedCornerShape(6.dp)).background(if (layer.enabled) col else p.border).padding(horizontal = 5.dp, vertical = 1.dp)) {
            Text(typeTag(layer.type), fontSize = 9.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
        }
        VFader(vol, 1.5f, if (layer.enabled) col else p.muted, onVol, onCommit, Modifier.padding(vertical = 4.dp), height = if (tall) 150.dp else 100.dp)
        Text("${(vol * 100).roundToInt()}%", fontSize = 11.sp, color = if (changed) p.accent else p.muted)
        Text(
            if (layer.enabled) layer.presetName.ifBlank { "Layer" } else "Off",
            fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center
        )
        if (changed) Text("saved ${(layer.volume * 100).roundToInt()}%", fontSize = 9.sp, color = p.muted)
    }
}
