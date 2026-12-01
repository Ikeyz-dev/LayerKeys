package com.innocentdigitals.layerkeys

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AppRoot(vm: MainViewModel) {
    val view = LocalView.current
    val keepAwake = vm.settings.keepAwake
    DisposableEffect(keepAwake) {
        view.keepScreenOn = keepAwake
        onDispose { }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = vm.screen == Screen.PERFORM,
                    onClick = { vm.navigate(Screen.PERFORM) },
                    icon = { Icon(Icons.Filled.Home, contentDescription = null) },
                    label = { Text("Perform") }
                )
                NavigationBarItem(
                    selected = vm.screen == Screen.PATCHES,
                    onClick = { vm.navigate(Screen.PATCHES) },
                    icon = { Icon(Icons.Filled.Edit, contentDescription = null) },
                    label = { Text("Patches") }
                )
                NavigationBarItem(
                    selected = vm.screen == Screen.SETTINGS,
                    onClick = { vm.navigate(Screen.SETTINGS) },
                    icon = { Icon(Icons.Filled.Settings, contentDescription = null) },
                    label = { Text("Settings") }
                )
            }
        }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize()) {
            when (vm.screen) {
                Screen.PERFORM -> PerformScreen(vm)
                Screen.PATCHES -> PatchesScreen(vm)
                Screen.SETTINGS -> SettingsScreen(vm)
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

/** Read-only performance page: big tap targets, no edit controls. */
@Composable
fun PerformScreen(vm: MainViewModel) {
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
            Box(
                Modifier.size(12.dp).clip(CircleShape)
                    .background(if (vm.midiConnected != null) Color(0xFF2ECC71) else Color(0xFFE74C3C))
            )
            Text(
                "  " + (vm.midiConnected ?: "No MIDI keyboard"),
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                fontSize = 14.sp
            )
            TextButton(onClick = { vm.panic() }) { Text("Panic") }
        }
        Text(
            vm.streamInfo.lines().getOrNull(1) ?: "",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Vol", fontSize = 12.sp)
            Slider(
                value = vm.settings.masterGain,
                onValueChange = { vm.updateSettings(vm.settings.copy(masterGain = it)) },
                valueRange = 0f..1.5f,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
        }
        if (vm.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        Spacer(Modifier.height(8.dp))

        if (vm.patches.isEmpty()) {
            Text("No patches yet. Import a SoundFont and create a patch in the Patches tab.")
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(150.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                items(vm.patches, key = { it.id }) { p ->
                    val active = p.id == vm.activePatchId
                    val bg = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
                    val fg = if (active) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(110.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(bg)
                            .clickable { vm.selectPatch(p.id) }
                            .padding(14.dp)
                    ) {
                        Column(Modifier.align(Alignment.CenterStart)) {
                            Text(p.name, color = fg, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(
                                "${p.layers.size} layer" + if (p.layers.size == 1) "" else "s",
                                color = fg,
                                fontSize = 12.sp
                            )
                        }
                    }
                }
            }
        }
    }
}
