package com.victoryukpong.universalmediaplayerpro.graphics

object NativeRenderer {
    const val LOAD_MODE_FAST_GEOMETRY = 0
    const val LOAD_MODE_FULL = 1

    val STUDIO_HDRI_PRESETS = listOf("Softbox", "Warm", "Cool Rim", "Contrast")

    @Volatile var loadError: String? = null
        private set

    init {
        try {
            System.loadLibrary("ump_renderer")
        } catch (error: UnsatisfiedLinkError) {
            loadError = error.message ?: "Native renderer library is unavailable"
        }
    }

    external fun nativeCreate(): String
    external fun nativeResize(width: Int, height: Int)
    external fun nativeRender()
    external fun nativeDestroy()

    external fun nativeLoadModel(extension: String, data: ByteArray, mtlText: String?, loadMode: Int): String
    external fun nativeGetMissingTextures(): String
    external fun nativeGetAnimationCount(): Int
    external fun nativeSetAnimPlaying(playing: Boolean)

    external fun nativeUploadTexture(rgbaBytes: ByteArray, width: Int, height: Int)
    external fun nativeClearTexture()

    external fun nativeSetDofEnabled(enabled: Boolean)
    external fun nativeSetHdriPreset(presetIndex: Int)
    external fun nativeUploadHdriBytes(hdrBytes: ByteArray): String
    external fun nativeUploadHdriRgba(rgbaBytes: ByteArray, width: Int, height: Int)
    external fun nativeClearHdri()

    external fun nativeOrbit(deltaYaw: Float, deltaPitch: Float)
    external fun nativePan(deltaX: Float, deltaY: Float)
    external fun nativeZoom(scaleFactor: Float)
    external fun nativeResetCamera()

    external fun nativeRenderThumbnail(extension: String, data: ByteArray, size: Int): IntArray?
    external fun nativeFitCamera()
    external fun nativeUnloadScene()
    external fun nativeGetMaterialCount(): Int
    external fun nativeGetMaterialTextureRef(index: Int): String
    external fun nativeGetEmbeddedImage(index: Int): ByteArray?
    external fun nativeSetMaterialTexture(index: Int, rgbaBytes: ByteArray, width: Int, height: Int)

    external fun nativeSetShadingMode(mode: Int)
    external fun nativeSetGridVisible(visible: Boolean)
    external fun nativeSetTurntable(enabled: Boolean, speed: Float)
}
