package com.example.ui.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object FormatUtils {

    fun formatDuration(durationMs: Long): String {
        if (durationMs <= 0L) return "—"
        val totalSeconds = durationMs / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%02d:%02d", minutes, seconds)
        }
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = 1024.0
        val mb = kb * 1024.0
        val gb = mb * 1024.0
        return when {
            bytes >= gb -> String.format(Locale.US, "%.2f GB", bytes / gb)
            bytes >= mb -> String.format(Locale.US, "%.2f MB", bytes / mb)
            bytes >= kb -> String.format(Locale.US, "%.1f KB", bytes / kb)
            else -> String.format(Locale.US, "%d B", bytes)
        }
    }

    fun formatAudioSpecs(bitrateKbps: Int, sampleRateHz: Int): String {
        val parts = mutableListOf<String>()
        if (bitrateKbps > 0) parts.add(String.format(Locale.US, "%d kbps", bitrateKbps))
        if (sampleRateHz > 0) {
            val khz = sampleRateHz / 1000.0
            val formatted = if (sampleRateHz % 1000 == 0) {
                String.format(Locale.US, "%.0f kHz", khz)
            } else {
                String.format(Locale.US, "%.1f kHz", khz)
            }
            parts.add(formatted)
        }
        return parts.joinToString(" · ")
    }

    fun shortMimeLabel(mimeType: String): String = when (mimeType.lowercase()) {
        "image/jpeg", "image/jpg" -> "JPEG"
        "image/png" -> "PNG"
        "image/webp" -> "WEBP"
        else -> mimeType.substringAfter('/').uppercase().ifBlank { "IMG" }
    }

    fun formatTimestamp(epochMs: Long): String {
        val sdf = SimpleDateFormat("yyyy/MM/dd · HH:mm", Locale.US)
        return sdf.format(Date(epochMs))
    }

    fun shortHash(sha256: String): String {
        if (sha256.length <= 14) return sha256
        return "${sha256.take(6)}…${sha256.takeLast(6)}"
    }
}
