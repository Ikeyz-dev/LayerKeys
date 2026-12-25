package com.innocentdigitals.layerkeys

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
fun PatchesScreen(vm: MainViewModel) {
    val d = vm.draft
    if (d != null) EditorScreen(vm, d)
    else if (vm.layoutEditId != null) LayoutEditorScreen(vm)
    else if (vm.perfEditId != null) PerformanceEditorScreen(vm)
    else LibraryScreen(vm)
}

@Composable
fun TestKeyboard() {
    var octave by remember { mutableIntStateOf(4) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Test keys, octave $octave", fontSize = 12.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { octave = (octave - 1).coerceAtLeast(0) }) { Text("-") }
            TextButton(onClick = { octave = (octave + 1).coerceAtMost(8) }) { Text("+") }
        }
        Row(Modifier.fillMaxWidth().height(60.dp)) {
            for (n in 0..11) {
                val black = n == 1 || n == 3 || n == 6 || n == 8 || n == 10
                val key = (octave + 1) * 12 + n
                Box(
                    Modifier
                        .weight(1f)
                        .height(60.dp)
                        .padding(1.dp)
                        .background(if (black) Color(0xFF333333) else Color.White, RoundedCornerShape(4.dp))
                        .pointerInput(key) {
                            detectTapGestures(onPress = {
                                AudioEngine.noteOn(key, 100)
                                tryAwaitRelease()
                                AudioEngine.noteOff(key)
                            })
                        }
                )
            }
        }
    }
}

@Composable
fun PresetPicker(vm: MainViewModel, onPick: (String, Int, String) -> Unit, onDismiss: () -> Unit) {
    var sf by remember { mutableStateOf<String?>(null) }
    var names by remember { mutableStateOf<List<String>?>(null) }
    var filter by remember { mutableStateOf("") }

    LaunchedEffect(sf) {
        val s = sf
        if (s != null) {
            names = null
            names = vm.loadPresetNames(s)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        title = { Text(if (sf == null) "Choose SoundFont" else "Choose preset") },
        text = {
            val current = sf
            if (current == null) {
                if (vm.soundFonts.isEmpty()) {
                    Text("No SoundFonts imported yet. Close this and tap Import .sf2 first.")
                } else {
                    LazyColumn(Modifier.heightIn(max = 360.dp)) {
                        items(vm.soundFonts) { f ->
                            TextButton(onClick = { sf = f }, modifier = Modifier.fillMaxWidth()) {
                                Text(f, textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            } else {
                val list = names
                if (list == null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator()
                        Text("   Loading SoundFont...")
                    }
                } else {
                    Column {
                        OutlinedTextField(value = filter, onValueChange = { filter = it }, label = { Text("Search") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        LazyColumn(Modifier.heightIn(max = 320.dp)) {
                            itemsIndexed(list) { i, n ->
                                if (filter.isBlank() || n.contains(filter, ignoreCase = true)) {
                                    TextButton(onClick = { onPick(current, i, n) }, modifier = Modifier.fillMaxWidth()) {
                                        Text("${i + 1}. $n", textAlign = TextAlign.Start, modifier = Modifier.fillMaxWidth())
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    )
}
