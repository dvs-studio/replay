package com.victoryukpong.universalmediaplayerpro.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    fun run(done: String, block: (isCancelled: () -> Boolean) -> Unit) {
        if (job?.isActive == true) {
            message = "Another file operation is still running."
            return
        }
        busy = true
        message = "Working…"
        job = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { runCatching { block { !isActive } } }
                message = result.fold({ done }, { it.message ?: "The operation failed." })
            } finally {
                busy = false
                reload++
            }
        }
    }

    fun stop() {
        job?.cancel()
        message = "Stopped."
    }
}
