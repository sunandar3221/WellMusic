package com.wellmusic.app.player

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.PlaybackParams
import android.os.Build
import androidx.core.content.ContextCompat
import com.wellmusic.app.model.AudioEffectParams
import com.wellmusic.app.model.AudioTrack
import com.wellmusic.app.model.RepeatMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

class WellAudioController private constructor(private val appContext: Context) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val _state = MutableStateFlow(PlaybackState())
    val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var tickerJob: Job? = null
    @Volatile
    private var isSeeking = false
    @Volatile
    private var seekGuardUntilMs = 0L
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var focusRequest: AudioFocusRequest? = null
    private var noisyReceiverRegistered = false

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY && _state.value.isPlaying) {
                pause()
            }
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS,
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> pause()
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> mediaPlayer?.setVolume(0.35f, 0.35f)
            AudioManager.AUDIOFOCUS_GAIN -> mediaPlayer?.setVolume(1.0f, 1.0f)
        }
    }

    fun playTrack(track: AudioTrack, queue: List<AudioTrack>) {
        val idx = queue.indexOfFirst { it.id == track.id }.let { if (it >= 0) it else 0 }
        val activeQueue = if (queue.isEmpty()) listOf(track) else queue
        _state.update {
            it.copy(
                queue = activeQueue,
                currentIndex = idx,
                positionMs = 0L,
                durationMs = track.durationMs,
                errorMessage = null,
            )
        }
        startMediaPlayer(track)
    }

    private fun startMediaPlayer(track: AudioTrack) {
        releasePlayerOnly()
        if (!requestAudioFocus()) {
            _state.update { it.copy(isPlaying = false, errorMessage = "Gagal mendapatkan fokus audio") }
            return
        }
        registerNoisyReceiver()

        val player = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            setOnCompletionListener {
                onTrackCompleted()
            }
            setOnSeekCompleteListener { mp ->
                isSeeking = false
                val pos = runCatching { mp.currentPosition.toLong() }.getOrDefault(_state.value.positionMs)
                _state.update { it.copy(positionMs = pos) }
                MusicService.startOrUpdate(appContext)
            }
            setOnErrorListener { _, what, extra ->
                _state.update { it.copy(isPlaying = false, errorMessage = "Error pemutar ($what/$extra)") }
                true
            }
        }

        runCatching {
            player.setDataSource(appContext, track.uri)
            player.prepare()
            applyPlaybackParams(player, _state.value.effectParams, startPlaying = true)
            player.start()
            mediaPlayer = player
            _state.update {
                it.copy(
                    isPlaying = true,
                    durationMs = player.duration.toLong().coerceAtLeast(track.durationMs),
                    positionMs = 0L,
                    errorMessage = null,
                )
            }
            startTicker()
            MusicService.startOrUpdate(appContext)
        }.onFailure { err ->
            player.release()
            _state.update { it.copy(isPlaying = false, errorMessage = err.message ?: "Gagal memutar audio") }
        }
    }

    fun togglePlayPause() {
        val player = mediaPlayer
        if (player == null) {
            _state.value.currentTrack?.let { startMediaPlayer(it) }
            return
        }
        if (_state.value.isPlaying) {
            pause()
        } else {
            if (!requestAudioFocus()) return
            runCatching {
                player.start()
                applyPlaybackParams(player, _state.value.effectParams, startPlaying = true)
                _state.update { it.copy(isPlaying = true, errorMessage = null) }
                startTicker()
                MusicService.startOrUpdate(appContext)
            }
        }
    }

    fun pause() {
        val player = mediaPlayer ?: return
        runCatching {
            if (player.isPlaying) player.pause()
        }
        tickerJob?.cancel()
        _state.update { it.copy(isPlaying = false) }
        MusicService.startOrUpdate(appContext)
    }

    fun seekTo(positionMs: Long) {
        val player = mediaPlayer ?: return
        val clamped = positionMs.coerceIn(0L, _state.value.durationMs.coerceAtLeast(0L))
        isSeeking = true
        seekGuardUntilMs = System.currentTimeMillis() + 700L
        _state.update { it.copy(positionMs = clamped) }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                player.seekTo(clamped, MediaPlayer.SEEK_CLOSEST)
            } else {
                player.seekTo(clamped.toInt())
            }
            MusicService.startOrUpdate(appContext)
        }.onFailure {
            isSeeking = false
        }
    }

    fun next() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        val nextIndex = when {
            s.shuffleEnabled && s.queue.size > 1 -> {
                var candidate = Random.nextInt(s.queue.size)
                while (candidate == s.currentIndex) candidate = Random.nextInt(s.queue.size)
                candidate
            }
            s.currentIndex + 1 < s.queue.size -> s.currentIndex + 1
            s.repeatMode == RepeatMode.ALL -> 0
            else -> return
        }
        val track = s.queue[nextIndex]
        _state.update { it.copy(currentIndex = nextIndex, positionMs = 0L, durationMs = track.durationMs) }
        startMediaPlayer(track)
    }

    fun previous() {
        val s = _state.value
        if (s.queue.isEmpty()) return
        if (s.positionMs > 3000L) {
            seekTo(0L)
            return
        }
        val prevIndex = if (s.currentIndex - 1 >= 0) s.currentIndex - 1 else s.queue.lastIndex
        val track = s.queue[prevIndex]
        _state.update { it.copy(currentIndex = prevIndex, positionMs = 0L, durationMs = track.durationMs) }
        startMediaPlayer(track)
    }

    fun toggleShuffle() {
        _state.update { it.copy(shuffleEnabled = !it.shuffleEnabled) }
    }

    fun cycleRepeat() {
        _state.update {
            val nextMode = when (it.repeatMode) {
                RepeatMode.OFF -> RepeatMode.ALL
                RepeatMode.ALL -> RepeatMode.ONE
                RepeatMode.ONE -> RepeatMode.OFF
            }
            it.copy(repeatMode = nextMode)
        }
    }

    fun updateEffectParams(params: AudioEffectParams) {
        _state.update { it.copy(effectParams = params) }
        val player = mediaPlayer ?: return
        applyPlaybackParams(player, params, startPlaying = _state.value.isPlaying)
    }

    fun resetEffects() {
        updateEffectParams(AudioEffectParams())
    }

    private fun applyPlaybackParams(player: MediaPlayer, params: AudioEffectParams, startPlaying: Boolean) {
        runCatching {
            val wasPlaying = player.isPlaying
            val p = PlaybackParams()
                .setPitch(params.pitchRatio.coerceIn(0.5f, 2.0f))
                .setSpeed(params.effectiveTempo.coerceIn(0.5f, 2.0f))
            player.playbackParams = p
            if (!startPlaying && !wasPlaying && player.isPlaying) {
                player.pause()
            }
        }
    }

    private fun onTrackCompleted() {
        val s = _state.value
        if (s.repeatMode == RepeatMode.ONE) {
            seekTo(0L)
            mediaPlayer?.start()
            return
        }
        val hasNext = s.currentIndex + 1 < s.queue.size || s.repeatMode == RepeatMode.ALL || s.shuffleEnabled
        if (hasNext) {
            next()
        } else {
            tickerJob?.cancel()
            _state.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
            MusicService.startOrUpdate(appContext)
        }
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            while (isActive) {
                val player = mediaPlayer
                if (player != null && _state.value.isPlaying && !(isSeeking && System.currentTimeMillis() < seekGuardUntilMs)) {
                    val pos = runCatching { player.currentPosition.toLong() }.getOrDefault(_state.value.positionMs)
                    _state.update { it.copy(positionMs = pos) }
                }
                delay(250L)
            }
        }
    }

    private fun requestAudioFocus(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setOnAudioFocusChangeListener(focusListener)
                .build()
                .also { focusRequest = it }
            audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        } else {
            @Suppress("DEPRECATION")
            audioManager.requestAudioFocus(
                focusListener,
                AudioManager.STREAM_MUSIC,
                AudioManager.AUDIOFOCUS_GAIN,
            ) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
        }
    }

    private fun registerNoisyReceiver() {
        if (noisyReceiverRegistered) return
        ContextCompat.registerReceiver(
            appContext,
            noisyReceiver,
            IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        noisyReceiverRegistered = true
    }

    private fun releasePlayerOnly() {
        tickerJob?.cancel()
        mediaPlayer?.runCatching {
            if (isPlaying) stop()
            release()
        }
        mediaPlayer = null
    }

    fun release() {
        releasePlayerOnly()
        if (noisyReceiverRegistered) {
            runCatching { appContext.unregisterReceiver(noisyReceiver) }
            noisyReceiverRegistered = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
        } else {
            @Suppress("DEPRECATION")
            audioManager.abandonAudioFocus(focusListener)
        }
    }

    companion object {
        @Volatile
        private var instance: WellAudioController? = null

        fun getInstance(context: Context): WellAudioController {
            return instance ?: synchronized(this) {
                instance ?: WellAudioController(context.applicationContext).also { instance = it }
            }
        }
    }
}
