package com.victoryukpong.universalmediaplayerpro.preview.engine

import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Selectable 3D preview backend behind a stable adapter interface so rollback is trivial. */
enum class PreviewBackend(val label: String) {
    FILAMENT_GLTF("PBR (Filament)"),
    NATIVE_GLES("Fast (GLES)"),
    WEB_FULL_PREVIEW("Web Preview")
}

/**
 * Bone visualization style requested across both Filament and native OpenGL ES viewers.
 * - [THIN_LINE]: ultra-thin hairline borderline segments with minimal pin dots (not boxy/square).
 * - [BENDY_SMOOTH_SQUARE]: smooth rounded/chamfered square sections curving across joint hints.
 */
enum class BoneStyle(val label: String, val code: Int) {
    OFF("Bones Off", 0),
    THIN_LINE("Thin Line", 1),
    BENDY_SMOOTH_SQUARE("Bendy", 2)
}

/** One animation clip exposed by any preview engine backend. */
data class AnimationClipInfo(
    val index: Int,
    val name: String,
    val durationSeconds: Float
)

/** Common state reported by a 3D preview backend to the Compose host screen. */
data class ModelPreviewState(
    val backend: PreviewBackend,
    val ready: Boolean = false,
    val statusMessage: String = "Loading…",
    val errorMessage: String? = null,
    val warnings: List<String> = emptyList(),
    val animationClips: List<AnimationClipInfo> = emptyList(),
    val boneCount: Int = 0,
    val hasSkins: Boolean = false,
    val hasMorphTargets: Boolean = false
)

/**
 * Adapter contract isolating preview engine implementations from the rest of UMP Pro.
 * File explorer, navigation, storage, settings, and permissions do not depend on engine internals.
 */
interface ModelPreviewEngine {
    val backend: PreviewBackend
    fun supportsExtension(extension: String): Boolean
}

/** Parsed summary of glTF/GLB JSON features & extensions for honest error/status reporting. */
data class GlbInspection(
    val version: String = "2.0",
    val extensionsRequired: List<String> = emptyList(),
    val extensionsUsed: List<String> = emptyList(),
    val unsupportedRequired: List<String> = emptyList(),
    val skinCount: Int = 0,
    val animationCount: Int = 0,
    val morphTargetCount: Int = 0,
    val materialCount: Int = 0,
    val hasAlphaMask: Boolean = false,
    val hasAlphaBlend: Boolean = false
)

object GlbExtensionInspector {
    /** Extensions handled natively by Filament 1.82.0 gltfio. */
    val FILAMENT_SUPPORTED_EXTENSIONS = setOf(
        "KHR_materials_pbrSpecularGlossiness",
        "KHR_materials_unlit",
        "KHR_materials_clearcoat",
        "KHR_materials_sheen",
        "KHR_materials_transmission",
        "KHR_materials_volume",
        "KHR_materials_ior",
        "KHR_materials_specular",
        "KHR_materials_emissive_strength",
        "KHR_materials_variants",
        "KHR_materials_anisotropy",
        "KHR_materials_iridescence",
        "KHR_texture_transform",
        "KHR_texture_basisu",
        "KHR_draco_mesh_compression",
        "KHR_lights_punctual",
        "KHR_mesh_quantization",
        "EXT_meshopt_compression",
        "EXT_mesh_gpu_instancing",
        "EXT_texture_webp"
    )

    fun extractJsonFromGlbOrGltf(bytes: ByteArray, isGlb: Boolean): String? {
        if (!isGlb) return String(bytes, Charsets.UTF_8)
        if (bytes.size < 20) return null
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val magic = buf.getInt(0)
        val version = buf.getInt(4)
        if (magic != 0x46546C67 || version != 2) return null
        var offset = 12
        while (offset + 8 <= bytes.size) {
            val chunkLen = buf.getInt(offset)
            val chunkType = buf.getInt(offset + 4)
            offset += 8
            if (chunkLen < 0 || offset + chunkLen > bytes.size) break
            if (chunkType == 0x4E4F534A) { // "JSON"
                return String(bytes, offset, chunkLen, Charsets.UTF_8)
            }
            offset += chunkLen
        }
        return null
    }

    fun inspect(bytes: ByteArray, isGlb: Boolean): GlbInspection {
        val jsonText = extractJsonFromGlbOrGltf(bytes, isGlb) ?: return GlbInspection()
        return runCatching {
            val root = JSONObject(jsonText)
            val version = root.optJSONObject("asset")?.optString("version", "2.0") ?: "2.0"
            val req = root.optJSONArray("extensionsRequired")?.let { arr ->
                List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
            }.orEmpty()
            val used = root.optJSONArray("extensionsUsed")?.let { arr ->
                List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
            }.orEmpty()
            val unsupported = req.filterNot { it in FILAMENT_SUPPORTED_EXTENSIONS }
            val materials = root.optJSONArray("materials")
            var hasMask = false
            var hasBlend = false
            if (materials != null) {
                for (i in 0 until materials.length()) {
                    when (materials.optJSONObject(i)?.optString("alphaMode")) {
                        "MASK" -> hasMask = true
                        "BLEND" -> hasBlend = true
                    }
                }
            }
            val meshes = root.optJSONArray("meshes")
            var morphTargets = 0
            if (meshes != null) {
                for (i in 0 until meshes.length()) {
                    val prims = meshes.optJSONObject(i)?.optJSONArray("primitives") ?: continue
                    for (p in 0 until prims.length()) {
                        morphTargets += prims.optJSONObject(p)?.optJSONArray("targets")?.length() ?: 0
                    }
                }
            }
            GlbInspection(
                version = version,
                extensionsRequired = req,
                extensionsUsed = used,
                unsupportedRequired = unsupported,
                skinCount = root.optJSONArray("skins")?.length() ?: 0,
                animationCount = root.optJSONArray("animations")?.length() ?: 0,
                morphTargetCount = morphTargets,
                materialCount = materials?.length() ?: 0,
                hasAlphaMask = hasMask,
                hasAlphaBlend = hasBlend
            )
        }.getOrDefault(GlbInspection())
    }
}
