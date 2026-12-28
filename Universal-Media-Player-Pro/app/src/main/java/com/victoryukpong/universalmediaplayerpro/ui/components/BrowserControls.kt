package com.victoryukpong.universalmediaplayerpro.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.victoryukpong.universalmediaplayerpro.app.FolderView
import com.victoryukpong.universalmediaplayerpro.model.SortField
import com.victoryukpong.universalmediaplayerpro.model.SortOrder
import com.victoryukpong.universalmediaplayerpro.model.ViewMode

/** Sort menu and, in grid view, the tile size slider. Both are remembered per folder by the caller. */
@Composable
fun ViewControls(view: FolderView, onChange: (FolderView) -> Unit) {
    var sorting by remember { mutableStateOf(false) }
    var size by remember(view.tileSize) { mutableFloatStateOf(view.tileSize.toFloat()) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box {
            TextButton(onClick = { sorting = true }) {
                Text("Sort: ${view.sortField.label} ${if (view.sortOrder == SortOrder.ASC) "↑" else "↓"}")
            }
            DropdownMenu(expanded = sorting, onDismissRequest = { sorting = false }) {
                SortField.entries.forEach { field ->
                    DropdownMenuItem(text = { Text(field.label) }, onClick = {
                        sorting = false
                        // Choosing the current field again reverses the direction.
                        val order = if (field == view.sortField && view.sortOrder == SortOrder.ASC) SortOrder.DESC
                        else SortOrder.ASC
                        onChange(view.copy(sortField = field, sortOrder = order))
                    })
                }
            }
        }
        if (view.mode == ViewMode.GRID) {
            Text("Size", style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp))
            // Only the layout changes: tiles keep their small decoded picture and scale it.
            Slider(
                value = size, valueRange = 76f..260f,
                onValueChange = { size = it },
                onValueChangeFinished = { onChange(view.copy(tileSize = size.toInt())) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}
