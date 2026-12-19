package com.lxpure.music.core.karaoke

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Build
import java.security.MessageDigest
import kotlin.math.roundToInt

/** Snapshot of the currently active output route, used for latency profiles and mic routing. */
data class ActiveAudioDeviceInfo(
    val profileKey: String,
    val displayName: String,
    val transport: String,
    val isBluetooth: Boolean,
    val isWiredOrUsb: Boolean,
    val defaultLatencyMs: Int,
)

/**
 * Detects the active Android output device fingerprint and measures hardware output latency.
 * Safe on all API levels >= 26; newer device types are guarded with [Build.VERSION.SDK_INT].
 */
object AndroidLatencyDetector {
    private enum class DeviceKind(
        val transport: String,
        val defaultLatencyMs: Int,
        val priority: Int,
        val fallbackName: String,
    ) {
        BLE("BLUETOOTH_LE", 65, 5, "蓝牙 LE 耳机"),
        A2DP("BLUETOOTH_A2DP", 170, 4, "蓝牙耳机"),
        USB("USB_HEADSET", 25, 3, "USB 耳机"),
        WIRED("WIRED_HEADSET", 20, 2, "有线耳机"),
        SPEAKER("SPEAKER", 45, 1, "扬声器"),
    }

    fun detectActiveOutputDevice(audioManager: AudioManager): ActiveAudioDeviceInfo {
        val outputs = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).toList()
        }.getOrDefault(emptyList())
        val candidate = outputs
            .mapNotNull { device -> classify(device)?.let { kind -> device to kind } }
            .sortedWith(
                compareByDescending<Pair<AudioDeviceInfo, DeviceKind>> { it.second.priority }
                    .thenBy { it.first.id }
            )
            .firstOrNull()
        if (candidate == null) {
            return ActiveAudioDeviceInfo(
                profileKey = "android_speaker_default",
                displayName = DeviceKind.SPEAKER.fallbackName,
                transport = DeviceKind.SPEAKER.transport,
                isBluetooth = false,
                isWiredOrUsb = false,
                defaultLatencyMs = DeviceKind.SPEAKER.defaultLatencyMs,
            )
        }
        val (device, kind) = candidate
        val productName = runCatching { device.productName?.toString().orEmpty() }.getOrDefault("").trim()
        val address = addressOf(device)
        val displayName = productName.ifBlank { kind.fallbackName }
        val fingerprint = "${kind.transport}|$productName|${address.ifBlank { "id:${device.id}" }}"
        val profileKey = "android_${kind.transport.lowercase()}_${sha256Hex(fingerprint).take(16)}"
        return ActiveAudioDeviceInfo(
            profileKey = profileKey,
            displayName = displayName,
            transport = kind.transport,
            isBluetooth = kind == DeviceKind.BLE || kind == DeviceKind.A2DP,
            isWiredOrUsb = kind == DeviceKind.WIRED || kind == DeviceKind.USB,
            defaultLatencyMs = kind.defaultLatencyMs,
        )
    }

    /**
     * Best-effort hardware output latency estimate from [AudioTrack.getTimestamp].
     * Returns null when timestamps are unavailable or implausible so callers fall back to
     * [ActiveAudioDeviceInfo.defaultLatencyMs].
     */
    fun probeOutputLatencyMs(audioTrack: AudioTrack): Int? {
        return try {
            if (audioTrack.playState != AudioTrack.PLAYSTATE_PLAYING) return null
            val sampleRate = audioTrack.sampleRate
            if (sampleRate <= 0) return null
            val timestamp = AudioTimestamp()
            var hasTimestamp = false
            for (attempt in 0 until 3) {
                if (audioTrack.getTimestamp(timestamp) && timestamp.framePosition > 0L && timestamp.nanoTime > 0L) {
                    hasTimestamp = true
                    break
                }
                Thread.sleep(15)
            }
            if (!hasTimestamp) return null
            val headFrames = audioTrack.playbackHeadPosition.toLong()
            val aheadFrames = headFrames - timestamp.framePosition
            if (aheadFrames > 0L) {
                val ms = (aheadFrames * 1000.0 / sampleRate).roundToInt()
                return ms.takeIf { it in 1..500 }
            }
            val futureNanos = timestamp.nanoTime - System.nanoTime()
            val ms = (futureNanos / 1_000_000.0).roundToInt()
            ms.takeIf { it in 1..500 }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Finds the built-in microphone so Bluetooth playback can keep recording through the
     * phone mic instead of switching the headset into low-quality 8kHz SCO mode.
     */
    fun findBuiltInMic(audioManager: AudioManager): AudioDeviceInfo? {
        val inputs = runCatching {
            audioManager.getDevices(AudioManager.GET_DEVICES_INPUTS)
        }.getOrNull() ?: return null
        return inputs
            .filter { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
            .minByOrNull { it.id }
    }

    @Suppress("DEPRECATION")
    private fun classify(device: AudioDeviceInfo): DeviceKind? {
        return when (device.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
            -> DeviceKind.A2DP

            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE,
            AudioDeviceInfo.TYPE_USB_ACCESSORY,
            -> DeviceKind.USB

            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
            -> DeviceKind.WIRED

            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> DeviceKind.SPEAKER

            else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) classifyBle(device.type) else null
        }
    }

    private fun classifyBle(type: Int): DeviceKind? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            return when (type) {
                AudioDeviceInfo.TYPE_BLE_HEADSET,
                AudioDeviceInfo.TYPE_BLE_SPEAKER,
                -> DeviceKind.BLE

                else -> null
            }
        }
        return null
    }

    private fun addressOf(device: AudioDeviceInfo): String {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { device.address }.getOrNull().orEmpty().trim()
        } else {
            ""
        }
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (byte in digest) {
            val value = byte.toInt() and 0xff
            sb.append(HEX[value ushr 4]).append(HEX[value and 0x0f])
        }
        return sb.toString()
    }

    private const val HEX = "0123456789abcdef"
}
