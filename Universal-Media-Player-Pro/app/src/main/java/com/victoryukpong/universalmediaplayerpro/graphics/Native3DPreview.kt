package com.victoryukpong.universalmediaplayerpro.graphics

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

@Composable
fun Native3DPreview(modifier: Modifier = Modifier) {
    AndroidView(
        modifier = modifier,
        factory = { context -> ReplayGlSurfaceView(context) }
    )
}
