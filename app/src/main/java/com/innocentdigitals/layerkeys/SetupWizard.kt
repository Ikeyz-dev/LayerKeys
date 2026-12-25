package com.innocentdigitals.layerkeys

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** First-run setup: look, keyboard, audio output, first sound. Everything can be skipped and changed later. */
@Composable
fun SetupWizard(vm: MainViewModel) {
    val p = LocalLk.current
    var step by remember { mutableIntStateOf(0) }
    val last = 3
    val sfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.importSoundFonts(it) }

    Column(Modifier.fillMaxSize().background(p.bg).padding(20.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(top = 8.dp)) {
            for (i in 0..last) {
                Box(Modifier.size(if (i == step) 10.dp else 7.dp).clip(CircleShape).background(if (i == step) p.accent else p.border))
            }
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 20.dp)) {
            when (step) {
                0 -> {
                    Text("Welcome to LayerKeys", fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    Text("Layer sounds, switch patches in a tap, and play along with your stems. Let's get you playing in a minute.", fontSize = 14.sp, color = p.muted, modifier = Modifier.padding(top = 8.dp, bottom = 16.dp))
                    Text("Pick a look", fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for ((i, th) in LK_THEMES.withIndex()) {
                            val sel = vm.settings.theme == i
                            Column(
                                Modifier
                                    .weight(1f)
                                    .background(th.bg, RoundedCornerShape(12.dp))
                                    .border(if (sel) 3.dp else 1.dp, if (sel) th.accent else th.border, RoundedCornerShape(12.dp))
                                    .clickable { vm.updateSettings(vm.settings.copy(theme = i)) }
                                    .padding(10.dp)
                            ) {
                                Box(Modifier.fillMaxWidth().height(8.dp).background(th.accent, RoundedCornerShape(4.dp)))
                                Box(Modifier.padding(top = 6.dp).fillMaxWidth().height(22.dp).background(th.display, RoundedCornerShape(6.dp)))
                                Text(th.name, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = th.text, modifier = Modifier.padding(top = 6.dp))
                            }
                        }
                    }
                }
                1 -> {
                    Text("Connect your keyboard", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("Plug your USB MIDI keyboard into the phone with an OTG cable, then pick it below. A powered USB hub helps if the phone struggles to power it.", fontSize = 14.sp, color = p.muted, modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
                    Text(
                        if (vm.midiConnected != null) "Connected: ${vm.midiConnected}" else "Not connected yet",
                        fontWeight = FontWeight.SemiBold, color = if (vm.midiConnected != null) p.good else p.text
                    )
                    if (vm.midiDevices.isEmpty()) Text("No MIDI devices found.", fontSize = 13.sp, color = p.muted, modifier = Modifier.padding(top = 6.dp))
                    for (d in vm.midiDevices) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = vm.midiConnected == d.name, onClick = { vm.connectMidi(d) })
                            Text("${d.name} (${d.kind})", fontSize = 14.sp)
                        }
                    }
                    OutlinedButton(onClick = { vm.refreshMidi() }, modifier = Modifier.padding(top = 8.dp)) { Text("Refresh") }
                    Text("No keyboard? Skip this: you can still try sounds with the on-screen keys in the patch editor.", fontSize = 12.sp, color = p.muted, modifier = Modifier.padding(top = 10.dp))
                }
                2 -> {
                    Text("Where should the sound come out?", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("A wired headset or USB audio interface gives the lowest delay. Bluetooth adds noticeable delay when you play.", fontSize = 14.sp, color = p.muted, modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
                    for (d in vm.outputDevices) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = vm.settings.outputDeviceId == d.id, onClick = { vm.updateSettings(vm.settings.copy(outputDeviceId = d.id)) })
                            Text(d.label, fontSize = 14.sp)
                        }
                    }
                    Text("Fine tuning (buffer size, exclusive mode) is in Settings.", fontSize = 12.sp, color = p.muted, modifier = Modifier.padding(top = 10.dp))
                }
                else -> {
                    Text("Add your first sounds", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Text("Import a SoundFont (.sf2) for realistic instruments, or start right away with the built-in synth.", fontSize = 14.sp, color = p.muted, modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
                    Button(onClick = { sfLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.fillMaxWidth()) { Text("Import a SoundFont (.sf2)") }
                    Text("${vm.soundFonts.size} SoundFont(s) imported", fontSize = 12.sp, color = p.muted, modifier = Modifier.padding(top = 4.dp))
                    OutlinedButton(onClick = { vm.createStarterPatch() }, modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) { Text("Create a starter patch (built-in synth)") }
                    Text("Then play your keyboard. You can build layered patches any time in the Library tab.", fontSize = 12.sp, color = p.muted, modifier = Modifier.padding(top = 10.dp))
                }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (step > 0) OutlinedButton(onClick = { step -= 1 }) { Text("Back") }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = { vm.finishSetup() }) { Text("Skip setup") }
            Button(onClick = { if (step < last) step += 1 else vm.finishSetup() }) { Text(if (step < last) "Next" else "Start playing") }
        }
    }
}
