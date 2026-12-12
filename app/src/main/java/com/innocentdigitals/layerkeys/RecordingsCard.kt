package com.innocentdigitals.layerkeys

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider

/** Record everything the app plays (keys, stems, optionally the metronome) and export it. */
@Composable
fun RecordingsCard(vm: MainViewModel) {
    val p = LocalLk.current
    val ctx = LocalContext.current
    var saveName by remember { mutableStateOf<String?>(null) }
    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/wav")) { uri ->
        val n = saveName
        if (uri != null && n != null) vm.exportRecording(n, uri)
        saveName = null
    }

    LkCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Recordings (${vm.recordings.size})", fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            if (vm.recording) {
                Button(
                    onClick = { vm.toggleRecording() },
                    colors = ButtonDefaults.buttonColors(containerColor = p.danger),
                    contentPadding = PaddingValues(horizontal = 14.dp)
                ) { Text("Stop  ${fmtTime(vm.recSeconds)}") }
            } else {
                Button(onClick = { vm.toggleRecording() }, contentPadding = PaddingValues(horizontal = 14.dp)) { Text("Record") }
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
            Column(Modifier.weight(1f)) {
                Text("Include the metronome", fontSize = 14.sp)
                Text("Off keeps the click out of your recording", fontSize = 11.sp, color = p.muted)
            }
            Switch(checked = vm.settings.recMetro, onCheckedChange = { vm.updateSettings(vm.settings.copy(recMetro = it)) })
        }
        Text(
            "Records exactly what you hear: keys, stems and effects, as a 16-bit stereo WAV.",
            fontSize = 11.sp, color = p.muted, modifier = Modifier.padding(top = 4.dp)
        )
        for (n in vm.recordings) {
            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Text(n, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("%.1f MB".format(vm.recordingSizeMb(n)), fontSize = 11.sp, color = p.muted)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = {
                            val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".fileprovider", vm.recordingFile(n))
                            val i = Intent(Intent.ACTION_SEND).apply {
                                type = "audio/wav"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(i, "Share recording"))
                        },
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) { Text("Share", fontSize = 12.sp) }
                    OutlinedButton(
                        onClick = { saveName = n; saveLauncher.launch(n) },
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) { Text("Save as", fontSize = 12.sp) }
                    OutlinedButton(onClick = { vm.addRecordingToLibrary(n) }, contentPadding = PaddingValues(horizontal = 10.dp)) { Text("Use as stem", fontSize = 12.sp) }
                    TextButton(onClick = { vm.deleteRecording(n) }, contentPadding = PaddingValues(horizontal = 6.dp)) { Text("Delete", fontSize = 12.sp) }
                }
            }
        }
    }
}
