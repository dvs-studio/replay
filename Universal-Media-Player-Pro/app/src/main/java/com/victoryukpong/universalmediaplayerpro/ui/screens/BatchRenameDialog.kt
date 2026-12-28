package com.victoryukpong.universalmediaplayerpro.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.victoryukpong.universalmediaplayerpro.model.FileEntry
import com.victoryukpong.universalmediaplayerpro.storage.CaseMode
import com.victoryukpong.universalmediaplayerpro.storage.NumberOrder
import com.victoryukpong.universalmediaplayerpro.storage.NumberStyle
import com.victoryukpong.universalmediaplayerpro.storage.RenameEngine
import com.victoryukpong.universalmediaplayerpro.storage.RenameRules
import com.victoryukpong.universalmediaplayerpro.storage.RenameSource
import com.victoryukpong.universalmediaplayerpro.storage.RenameStep

/** Batch and rule-based renaming with a live preview. Nothing changes until Rename is tapped. */
@Composable
internal fun BatchRenameDialog(
    targets: List<FileEntry>,
    existing: List<String>,
    onDismiss: () -> Unit,
    onApply: (List<RenameStep>) -> Unit
) {
    var rules by remember { mutableStateOf(RenameRules()) }
    var advanced by remember { mutableStateOf(false) }
    val sources = remember(targets) {
        targets.map { RenameSource(it.displayName, it.isDirectory, it.createdMs, it.lastModifiedMs, it.sizeBytes) }
    }
    val plan = remember(sources, rules, existing) { RenameEngine.plan(sources, rules, existing) }
    val problems = plan.count { it.problem != null }
    val changes = plan.count { it.from != it.to }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Rename ${targets.size} item(s)", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Button(enabled = problems == 0 && changes > 0, onClick = { onApply(plan) }) { Text("Rename") }
                }
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Chips {
                        FilterChip(selected = false, onClick = {
                            // Keep every name and put a running number in front, e.g. for a book series.
                            rules = RenameRules(numberStyle = NumberStyle.DIGITS, padding = 2, separator = " - ", order = rules.order)
                        }, label = { Text("Number in front") })
                        FilterChip(selected = false, onClick = {
                            rules = RenameRules(keepName = false, newName = rules.newName.ifEmpty { "File" },
                                numberStyle = NumberStyle.DIGITS, numberFirst = false, order = rules.order)
                        }, label = { Text("Same name + number") })
                        FilterChip(selected = false, onClick = { rules = RenameRules() }, label = { Text("Reset") })
                    }
                    Chips {
                        FilterChip(selected = rules.keepName, onClick = { rules = rules.copy(keepName = true) }, label = { Text("Keep names") })
                        FilterChip(selected = !rules.keepName, onClick = { rules = rules.copy(keepName = false) }, label = { Text("New name") })
                    }
                    if (!rules.keepName) Field("New name", rules.newName) { rules = rules.copy(newName = it) }
                    Field("Prefix (before the name)", rules.prefix) { rules = rules.copy(prefix = it) }
                    Field("Suffix (after the name)", rules.suffix) { rules = rules.copy(suffix = it) }

                    Text("Numbering", style = MaterialTheme.typography.labelLarge)
                    Chips {
                        NumberStyle.entries.forEach {
                            FilterChip(selected = rules.numberStyle == it, onClick = { rules = rules.copy(numberStyle = it) }, label = { Text(it.label) })
                        }
                    }
                    if (rules.numberStyle != NumberStyle.NONE) {
                        Chips {
                            FilterChip(selected = rules.numberFirst, onClick = { rules = rules.copy(numberFirst = true) }, label = { Text("Before name") })
                            FilterChip(selected = !rules.numberFirst, onClick = { rules = rules.copy(numberFirst = false) }, label = { Text("After name") })
                        }
                        Text("Number in order of", style = MaterialTheme.typography.labelSmall)
                        Chips {
                            NumberOrder.entries.forEach {
                                FilterChip(selected = rules.order == it, onClick = { rules = rules.copy(order = it) }, label = { Text(it.label) })
                            }
                        }
                        if (rules.order == NumberOrder.CREATED) {
                            Text("Some storage does not keep a creation date; the modified date is used then.", style = MaterialTheme.typography.labelSmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            NumberField("Start", rules.start, Modifier.weight(1f)) { rules = rules.copy(start = it) }
                            NumberField("Step", rules.step, Modifier.weight(1f)) { rules = rules.copy(step = it) }
                            NumberField("Digits", rules.padding, Modifier.weight(1f)) { rules = rules.copy(padding = it) }
                        }
                        Field("Separator", rules.separator) { rules = rules.copy(separator = it) }
                    }

                    FilterChip(selected = advanced, onClick = { advanced = !advanced }, label = { Text("Advanced: midfix, eraser, case") })
                    if (advanced) {
                        Field("Midfix (inserted inside the name)", rules.midfix) { rules = rules.copy(midfix = it) }
                        NumberField("Midfix position (empty = end)", rules.midfixAt) { rules = rules.copy(midfixAt = it) }
                        Field("Erase these texts (comma separated)", rules.erase) { rules = rules.copy(erase = it) }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            NumberField("Erase first", rules.eraseFirst, Modifier.weight(1f)) { rules = rules.copy(eraseFirst = it.coerceAtLeast(0)) }
                            NumberField("Erase last", rules.eraseLast, Modifier.weight(1f)) { rules = rules.copy(eraseLast = it.coerceAtLeast(0)) }
                        }
                        Chips {
                            FilterChip(selected = rules.eraseDigits, onClick = { rules = rules.copy(eraseDigits = !rules.eraseDigits) }, label = { Text("Erase digits") })
                            CaseMode.entries.forEach {
                                FilterChip(selected = rules.caseMode == it, onClick = { rules = rules.copy(caseMode = it) }, label = { Text(it.label) })
                            }
                        }
                    }

                    Text(
                        if (problems > 0) "Preview: $problems name(s) need fixing" else "Preview: $changes will change",
                        style = MaterialTheme.typography.labelLarge
                    )
                    plan.take(PREVIEW_ROWS).forEach { step ->
                        Column(Modifier.fillMaxWidth()) {
                            Text(step.from, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("→ ${step.to}", style = MaterialTheme.typography.bodySmall)
                            step.problem?.let { Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error) }
                        }
                    }
                    if (plan.size > PREVIEW_ROWS) Text("…and ${plan.size - PREVIEW_ROWS} more", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private const val PREVIEW_ROWS = 60

@Composable
private fun Chips(content: @Composable () -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) { content() }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit) {
    OutlinedTextField(value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}

@Composable
private fun NumberField(label: String, value: Int, modifier: Modifier = Modifier.fillMaxWidth(), onChange: (Int) -> Unit) {
    // Keeps what is typed, so the field can be cleared while editing.
    var text by remember(value < 0) { mutableStateOf(if (value < 0) "" else value.toString()) }
    if (value >= 0 && text.toIntOrNull() != value && !(text.isEmpty() && value == 0)) text = value.toString()
    OutlinedTextField(
        value = text,
        onValueChange = { typed ->
            text = typed.filter { it.isDigit() }.take(6)
            onChange(text.toIntOrNull() ?: if (label.startsWith("Midfix")) -1 else 0)
        },
        label = { Text(label) }, singleLine = true, modifier = modifier,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
    )
}
