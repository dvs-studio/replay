package com.victoryukpong.universalmediaplayerpro

import com.victoryukpong.universalmediaplayerpro.media.DecoderRegistry
import com.victoryukpong.universalmediaplayerpro.model.DecoderRoute
import com.victoryukpong.universalmediaplayerpro.model.MediaKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream

class DecoderRegistryTest {
    @Test
    fun mtlIsSidecarAndExcludedFromGallery() {
        val kind = DecoderRegistry.classify("robot.mtl", "text/plain", false)
        assertEquals(MediaKind.MATERIAL_SIDECAR, kind)
        assertFalse(DecoderRegistry.isGalleryPreviewable(kind))
    }

    @Test
    fun classifiesSupported3DModelsToNativeGles() {
        listOf("glb", "gltf", "obj", "stl", "ply", "bvh", "dae", "fbx", "x", "3ds", "lwo").forEach { ext ->
            val kind = DecoderRegistry.classify("sample.$ext", "application/octet-stream", false)
            assertEquals(MediaKind.MODEL_3D, kind)
            assertEquals(DecoderRoute.NATIVE_3D_GLES, DecoderRegistry.routeFor("sample.$ext", null, kind))
        }
    }

    @Test
    fun unimplemented3DModelsUseExternalFallback() {
        listOf("usdz", "3dm", "amf").forEach { ext ->
            val kind = DecoderRegistry.classify("sample.$ext", "application/octet-stream", false)
            assertEquals(MediaKind.MODEL_3D, kind)
            assertEquals(DecoderRoute.EXTERNAL_FALLBACK, DecoderRegistry.routeFor("sample.$ext", null, kind))
        }
    }

    @Test
    fun detectsApngChunkBeforeIdat() {
        val header = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x08, // length
            'a'.code.toByte(), 'c'.code.toByte(), 'T'.code.toByte(), 'L'.code.toByte(),
            0x00, 0x00, 0x00, 0x02, 0x00, 0x00, 0x00, 0x00,
            0x00, 0x00, 0x00, 0x00 // CRC placeholder
        )
        assertTrue(DecoderRegistry.sniffIsApng(ByteArrayInputStream(header)))
    }

    @Test
    fun staticPngDoesNotMatchApng() {
        val header = byteArrayOf(
            0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x00,
            'I'.code.toByte(), 'D'.code.toByte(), 'A'.code.toByte(), 'T'.code.toByte(),
            0x00, 0x00, 0x00, 0x00
        )
        assertFalse(DecoderRegistry.sniffIsApng(ByteArrayInputStream(header)))
    }

    @Test
    fun htmlRoutesToApacheExternalHandoff() {
        val kind = DecoderRegistry.classify("index.html", "text/html", false)
        assertEquals(MediaKind.HTML, kind)
        assertEquals(DecoderRoute.APACHE_HTML_EXTERNAL, DecoderRegistry.routeFor("index.html", "text/html", kind))
    }
}
