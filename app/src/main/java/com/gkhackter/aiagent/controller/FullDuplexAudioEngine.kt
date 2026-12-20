package com.gkhackter.aiagent.controller

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import com.gkhackter.aiagent.agent.AgentRuntimeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/**
 * Crash-proof Low-Latency Full-Duplex Audio Engine (GK v4.3):
 * - Fixes OEM (Realme/Oppo/Xiaomi) AudioRecord silent-drop after first AudioTrack playback by:
 *   1. Preferring VOICE_RECOGNITION audio source (designed to coexist with USAGE_MEDIA playback
 *      and screen recorders), with automatic fallback to MIC -> VOICE_COMMUNICATION.
 *   2. Running an inline Mic-Health Watchdog inside the capture loop: if read <= 0 or digital-zero
 *      frames persist for >2.5s while unmuted and AI is idle, automatically re-initializes AudioRecord
 *      on the next healthy AudioSource so GK NEVER goes deaf mid-conversation!
 * - Output: 24kHz Mono 16-bit PCM via USAGE_MEDIA + CONTENT_TYPE_SPEECH with clip-safe 1.45x boost.
 * - Library / Silent Mode: Silences speaker output while captions stream live on screen.
 */
class FullDuplexAudioEngine(
    private val scope: CoroutineScope,
    private val onPcmChunk16k: (ByteArray) -> Unit,
    private val onAutoMuteChanged: ((Boolean) -> Unit)? = null
) {
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var audioTrack: AudioTrack? = null
    private var captureJob: Job? = null
    private var playbackJob: Job? = null
    private var playbackChannel: Channel<ByteArray>? = null

    private val isUserMuted = AtomicBoolean(true)
    private val isRunning = AtomicBoolean(false)
    private val aiSpeakingUntilMs = AtomicLong(0L)
    private val lastReportedAutoMute = AtomicBoolean(false)
    private var currentSourceIndex = 0

    @SuppressLint("MissingPermission")
    fun start(startUnmuted: Boolean) {
        stop()
        isUserMuted.set(!startUnmuted)
        aiSpeakingUntilMs.set(0L)
        lastReportedAutoMute.set(false)
        currentSourceIndex = 0
        isRunning.set(true)

        initPlaybackTrack()
        initRecorder(preferredStartIndex = 0)

        val channel = Channel<ByteArray>(capacity = Channel.UNLIMITED)
        playbackChannel = channel

        playbackJob = scope.launch(Dispatchers.IO) {
            for (pcm in channel) {
                if (!isRunning.get()) break
                if (AgentRuntimeState.isSilentLibraryMode.value) {
                    AgentRuntimeState.setAudioAmplitude(0.15f)
                    continue
                }
                val track = audioTrack ?: continue
                try {
                    if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        track.play()
                    }
                    val boosted = boostPcm16Gain(pcm, GAIN_MULTIPLIER)
                    AgentRuntimeState.setAudioAmplitude(computeNormalizedRms(boosted))
                    markAiSpeakingActive(ECHO_TAIL_GUARD_MS + 120L)
                    track.write(boosted, 0, boosted.size)
                    aiSpeakingUntilMs.set(System.currentTimeMillis() + ECHO_TAIL_GUARD_MS)
                } catch (_: Throwable) {
                }
            }
        }

        captureJob = scope.launch(Dispatchers.IO) {
            val chunkBytes = ByteArray(CHUNK_20MS_BYTES)
            var consecutiveReadErrors = 0
            var consecutiveZeroFrames = 0

            while (isActive && isRunning.get()) {
                val rec = audioRecord
                if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                    delay(250L)
                    if (isRunning.get()) {
                        reinitRecorderWithNextSource()
                    }
                    continue
                }

                val read = try {
                    rec.read(chunkBytes, 0, chunkBytes.size)
                } catch (_: Throwable) {
                    -1
                }

                if (read <= 0) {
                    consecutiveReadErrors++
                    if (consecutiveReadErrors >= 6) {
                        consecutiveReadErrors = 0
                        consecutiveZeroFrames = 0
                        reinitRecorderWithNextSource()
                        delay(150L)
                    } else {
                        delay(40L)
                    }
                    continue
                }

                consecutiveReadErrors = 0
                val now = System.currentTimeMillis()
                val aiSpeakingNow = !AgentRuntimeState.isSilentLibraryMode.value &&
                    now < aiSpeakingUntilMs.get()
                if (aiSpeakingNow != lastReportedAutoMute.getAndSet(aiSpeakingNow)) {
                    onAutoMuteChanged?.invoke(aiSpeakingNow)
                }

                if (!isUserMuted.get() && !aiSpeakingNow) {
                    val copy = chunkBytes.copyOf(read)
                    val rms = computeNormalizedRms(copy)
                    if (rms == 0f && isAllZeroBytes(copy)) {
                        consecutiveZeroFrames++
                        // ~2.5 seconds of pure digital silence (125 x 20ms) indicates OEM mic-drop
                        if (consecutiveZeroFrames >= 125) {
                            consecutiveZeroFrames = 0
                            reinitRecorderWithNextSource()
                            delay(120L)
                            continue
                        }
                    } else {
                        consecutiveZeroFrames = 0
                    }
                    AgentRuntimeState.setAudioAmplitude(rms)
                    onPcmChunk16k(copy)
                } else {
                    consecutiveZeroFrames = 0
                }
            }
        }
    }

    fun setMuted(muted: Boolean) {
        isUserMuted.set(muted)
        if (muted) AgentRuntimeState.setAudioAmplitude(0f)
    }

    fun isMuted(): Boolean = isUserMuted.get()

    fun isAiSpeaking(): Boolean = !AgentRuntimeState.isSilentLibraryMode.value &&
        System.currentTimeMillis() < aiSpeakingUntilMs.get()

    fun playPcm24k(pcmBytes: ByteArray) {
        if (!isRunning.get() || pcmBytes.isEmpty()) return
        if (AgentRuntimeState.isSilentLibraryMode.value) return
        markAiSpeakingActive(ECHO_TAIL_GUARD_MS + 120L)
        playbackChannel?.trySend(pcmBytes)
    }

    fun flushOutputOnBargeIn() {
        aiSpeakingUntilMs.set(0L)
        val ch = playbackChannel
        if (ch != null) {
            while (ch.tryReceive().isSuccess) {
                // discard
            }
        }
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.play()
        } catch (_: Throwable) {
        }
        AgentRuntimeState.setAudioAmplitude(0f)
        if (lastReportedAutoMute.getAndSet(false)) {
            onAutoMuteChanged?.invoke(false)
        }
    }

    fun stop() {
        isRunning.set(false)
        aiSpeakingUntilMs.set(0L)
        AgentRuntimeState.setAudioAmplitude(0f)
        captureJob?.cancel()
        captureJob = null
        playbackJob?.cancel()
        playbackJob = null
        playbackChannel?.close()
        playbackChannel = null

        releaseRecorderOnly()
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Throwable) {
        }
        audioTrack = null
    }

    private fun isAllZeroBytes(data: ByteArray): Boolean {
        var i = 0
        while (i < data.size) {
            if (data[i].toInt() != 0) return false
            i += 4
        }
        return true
    }

    private fun computeNormalizedRms(pcm: ByteArray): Float {
        if (pcm.size < 2) return 0f
        var sumSq = 0.0
        var count = 0
        var i = 0
        while (i + 1 < pcm.size) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = ((hi shl 8) or lo).toDouble()
            sumSq += sample * sample
            count++
            i += 4
        }
        if (count == 0) return 0f
        val rms = sqrt(sumSq / count)
        return (rms / 9000.0).toFloat().coerceIn(0f, 1f)
    }

    private fun markAiSpeakingActive(guardMs: Long) {
        val target = System.currentTimeMillis() + guardMs
        while (true) {
            val prev = aiSpeakingUntilMs.get()
            if (prev >= target) break
            if (aiSpeakingUntilMs.compareAndSet(prev, target)) break
        }
        if (!lastReportedAutoMute.getAndSet(true)) {
            onAutoMuteChanged?.invoke(true)
        }
    }

    private fun boostPcm16Gain(pcm: ByteArray, gain: Float): ByteArray {
        val out = ByteArray(pcm.size)
        var i = 0
        while (i + 1 < pcm.size) {
            val lo = pcm[i].toInt() and 0xFF
            val hi = pcm[i + 1].toInt()
            val sample = (hi shl 8) or lo
            val boosted = (sample * gain).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i] = (boosted and 0xFF).toByte()
            out[i + 1] = ((boosted shr 8) and 0xFF).toByte()
            i += 2
        }
        return out
    }

    private fun releaseRecorderOnly() {
        try {
            echoCanceler?.release()
        } catch (_: Throwable) {
        }
        echoCanceler = null
        try {
            noiseSuppressor?.release()
        } catch (_: Throwable) {
        }
        noiseSuppressor = null
        try {
            audioRecord?.stop()
            audioRecord?.release()
        } catch (_: Throwable) {
        }
        audioRecord = null
    }

    @SuppressLint("MissingPermission")
    private fun reinitRecorderWithNextSource() {
        releaseRecorderOnly()
        currentSourceIndex = (currentSourceIndex + 1) % AUDIO_SOURCES.size
        initRecorder(preferredStartIndex = currentSourceIndex)
    }

    @SuppressLint("MissingPermission")
    private fun initRecorder(preferredStartIndex: Int) {
        val minBuf = AudioRecord.getMinBufferSize(
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(CHUNK_20MS_BYTES * 6)

        for (offset in AUDIO_SOURCES.indices) {
            val idx = (preferredStartIndex + offset) % AUDIO_SOURCES.size
            val source = AUDIO_SOURCES[idx]
            try {
                val rec = AudioRecord(
                    source,
                    INPUT_SAMPLE_RATE,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
                if (rec.state == AudioRecord.STATE_INITIALIZED) {
                    if (AcousticEchoCanceler.isAvailable()) {
                        echoCanceler = AcousticEchoCanceler.create(rec.audioSessionId)?.apply {
                            enabled = true
                        }
                    }
                    if (NoiseSuppressor.isAvailable()) {
                        noiseSuppressor = NoiseSuppressor.create(rec.audioSessionId)?.apply {
                            enabled = true
                        }
                    }
                    rec.startRecording()
                    audioRecord = rec
                    currentSourceIndex = idx
                    return
                } else {
                    rec.release()
                }
            } catch (_: Throwable) {
            }
        }
    }

    private fun initPlaybackTrack() {
        val minBuf = AudioTrack.getMinBufferSize(
            OUTPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(9600)

        try {
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(OUTPUT_SAMPLE_RATE)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            track.setVolume(AudioTrack.getMaxVolume())
            track.play()
            audioTrack = track
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val INPUT_SAMPLE_RATE = 16_000
        const val OUTPUT_SAMPLE_RATE = 24_000
        const val CHUNK_20MS_BYTES = 640
        const val ECHO_TAIL_GUARD_MS = 220L
        const val GAIN_MULTIPLIER = 1.45f

        // VOICE_RECOGNITION coexists cleanly with USAGE_MEDIA playback & screen recorders on OEM Android
        private val AUDIO_SOURCES = intArrayOf(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            MediaRecorder.AudioSource.MIC,
            MediaRecorder.AudioSource.VOICE_COMMUNICATION
        )
    }
}
