package com.victoryukpong.universalmediaplayerpro.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.victoryukpong.universalmediaplayerpro.storage.FileManagerHelpers
import com.victoryukpong.universalmediaplayerpro.storage.ZipPreset
import java.io.File

/** Name and preset for a new ZIP; anything but Default explains itself before it starts. */
@Composable
internal fun ZipDialog(sources: List<File>, onDismiss: () -> Unit, onStart: (String, ZipPreset) -> Unit) {
    var name by remember {
        mutableStateOf(sources.singleOrNull()?.let { if (it.isDirectory) it.name else it.nameWithoutExtension } ?: "Archive")
    }
    var preset by remember { mutableStateOf(ZipPreset.DEFAULT) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Compress ${sources.size} item(s)") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                OutlinedTextField(value = name, onValueChange = { name = it }, singleLine = true, label = { Text("ZIP name") })
                ZipPreset.entries.forEach { option ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = preset == option, onClick = { preset = option }),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = preset == option, onClick = null, modifier = Modifier.padding(8.dp))
                        Text(option.label)
                    }
                }
                preset.note?.let {
                    Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                        Text(it, Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = FileManagerHelpers.isSafeFileName(name), onClick = { onStart(name.trim(), preset) }) { Text("Compress") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
