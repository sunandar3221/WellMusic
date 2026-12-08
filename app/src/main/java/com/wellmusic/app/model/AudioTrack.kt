package com.wellmusic.app.model

import android.net.Uri
import kotlin.math.pow

data class AudioTrack(
    val id: Long,
    val uri: Uri,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val mimeType: String,
    val albumId: Long,
    val dateAddedSec: Long = 0L,
) {
    val formatBadge: String
        get() = when {
            mimeType.contains("flac", ignoreCase = true) -> "FLAC"
            mimeType.contains("wav", ignoreCase = true) || mimeType.contains("x-wav", ignoreCase = true) -> "WAV"
            mimeType.contains("opus", ignoreCase = true) -> "OPUS"
            mimeType.contains("ogg", ignoreCase = true) -> "OGG"
            mimeType.contains("mp4", ignoreCase = true) || mimeType.contains("m4a", ignoreCase = true) -> "M4A"
            mimeType.contains("aac", ignoreCase = true) -> "AAC"
            mimeType.contains("mpeg", ignoreCase = true) || mimeType.contains("mp3", ignoreCase = true) -> "MP3"
            else -> mimeType.substringAfter("/", "AUDIO").uppercase().take(4)
        }
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE,
}

enum class SortOrder(val label: String) {
    TITLE("Judul"),
    ARTIST("Artis"),
    RECENT("Terbaru"),
}

data class AudioEffectParams(
    val pitchSemitones: Float = 0f,
    val tempo: Float = 1.0f,
    val linkPitchAndTempo: Boolean = false,
) {
    val pitchRatio: Float
        get() = (2.0.pow((pitchSemitones / 12.0))).toFloat().coerceIn(0.5f, 2.0f)

    val effectiveTempo: Float
        get() = tempo.coerceIn(0.5f, 2.0f)

    val isModified: Boolean
        get() = kotlin.math.abs(pitchSemitones) > 0.05f || kotlin.math.abs(tempo - 1.0f) > 0.01f
}
