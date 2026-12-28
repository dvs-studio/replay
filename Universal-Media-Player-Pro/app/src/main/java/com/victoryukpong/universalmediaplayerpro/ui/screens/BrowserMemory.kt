package com.victoryukpong.universalmediaplayerpro.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.victoryukpong.universalmediaplayerpro.storage.RenameStep
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Browser state that must survive opening a viewer or switching tabs, which removes the browser
 * from the screen. File operations run here so that leaving the browser does not cancel them.
 */
internal object BrowserMemory {
    var deviceTab by mutableStateOf(true)
    var path by mutableStateOf<String?>(null)
    var clipboard by mutableStateOf<List<String>>(emptyList())
    var clipboardMoves by mutableStateOf(false)
    var message by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var reload by mutableIntStateOf(0)
    /** 0..1 while an operation that can measure itself is running. */
    var progress by mutableStateOf<Float?>(null)
    /** The last batch rename, so it can be reversed: folder path and the steps that undo it. */
    var renameUndo by mutableStateOf<Pair<String, List<RenameStep>>?>(null)

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    /** A String returned by [block] replaces [done] as the message. */
    fun run(done: String, block: (isCancelled: () -> Boolean) -> Any?) {
        if (job?.isActive == true) {
            message = "Another file operation is still running."
            return
        }
        busy = true
        message = "Working…"
        job = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { runCatching { block { !isActive } } }
                message = result.fold({ it as? String ?: done }, { it.message ?: "The operation failed." })
            } finally {
                busy = false
                progress = null
                reload++
            }
        }
    }

    fun stop() {
        job?.cancel()
        message = "Stopped."
    }
}
