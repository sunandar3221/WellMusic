package com.wellmusic.app.player

import com.wellmusic.app.model.AudioEffectParams
import com.wellmusic.app.model.AudioTrack
import com.wellmusic.app.model.RepeatMode

data class PlaybackState(
    val queue: List<AudioTrack> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val effectParams: AudioEffectParams = AudioEffectParams(),
    val errorMessage: String? = null,
) {
    val currentTrack: AudioTrack?
        get() = queue.getOrNull(currentIndex)
}
