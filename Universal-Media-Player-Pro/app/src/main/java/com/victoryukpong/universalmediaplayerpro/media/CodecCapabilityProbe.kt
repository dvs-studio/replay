package com.victoryukpong.universalmediaplayerpro.media

import android.media.MediaCodecList
import android.os.Build

data class CodecCapability(
    val name: String,
    val mime: String,
    val encoder: Boolean,
    val hardwareAccelerated: Boolean,
    val supportedProfiles: List<Int>
)

object CodecCapabilityProbe {
    fun scan(): List<CodecCapability> {
        val codecList = MediaCodecList(MediaCodecList.ALL_CODECS)
        return codecList.codecInfos.flatMap { info ->
            info.supportedTypes.mapNotNull { mime ->
                try {
                    val caps = info.getCapabilitiesForType(mime)
                    CodecCapability(
                        name = info.name,
                        mime = mime,
                        encoder = info.isEncoder,
                        hardwareAccelerated = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            info.isHardwareAccelerated
                        } else false,
                        supportedProfiles = caps.profileLevels.map { it.profile }.distinct()
                    )
                } catch (_: Exception) {
                    null
                }
            }
        }
    }

    fun encodersFor(mime: String): List<CodecCapability> =
        scan().filter { it.encoder && it.mime.equals(mime, ignoreCase = true) }

    fun decodersFor(mime: String): List<CodecCapability> =
        scan().filter { !it.encoder && it.mime.equals(mime, ignoreCase = true) }

    fun hasEncoder(mime: String): Boolean = encodersFor(mime).isNotEmpty()
}
