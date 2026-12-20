package com.victoryukpong.universalmediaplayerpro.graphics

object NativeRenderer {
    @Volatile var loadError: String? = null
        private set
    init {
        try { System.loadLibrary("ump_renderer") }
        catch (error: UnsatisfiedLinkError) { loadError = error.message ?: "Native renderer library is unavailable" }
    }
    external fun nativeCreate(): String
    external fun nativeResize(width: Int, height: Int)
    external fun nativeRender()
    external fun nativeDestroy()
}
