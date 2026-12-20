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
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.math.sqrt

/**
 * Low-Latency Loudspeaker + Auto-Mute Echo-Free + Library Silent Mode Audio Pipeline:
 * - Output: 24kHz Mono 16-bit PCM via USAGE_MEDIA + CONTENT_TYPE_SPEECH (full loudspeaker volume!)
 *   with clip-safe 1.45x software gain boost and non-blocking Channel queue.
 * - Library / Silent Mode: When enabled, silences speaker output cleanly while AI live captions
 *   continue streaming on screen.
 * - Auto-Mute while AI speaks: Automatically mutes microphone capture whenever AI is speaking
 *   (plus a 500ms echo-tail cooldown) so the AI NEVER hears its own loudspeaker voice or commands.
 * - Live Amplitude Telemetry: Feeds 0..1 RMS level into AgentRuntimeState for Jarvis Orb waveforms.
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

    @SuppressLint("MissingPermission")
    fun start(startUnmuted: Boolean) {
        stop()
        isUserMuted.set(!startUnmuted)
        aiSpeakingUntilMs.set(0L)
        lastReportedAutoMute.set(false)
        isRunning.set(true)

        initPlaybackTrack()
        initRecorder()

        val channel = Channel<ByteArray>(capacity = Channel.UNLIMITED)
        playbackChannel = channel

        playbackJob = scope.launch(Dispatchers.IO) {
            for (pcm in channel) {
                if (!isRunning.get()) break
                // Library / Silent mode: drop speaker write silently while captions stay visible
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
                    val chunkDurationMs = ((boosted.size / 2) * 1000L / OUTPUT_SAMPLE_RATE).coerceAtLeast(20L)
                    extendAiSpeakingWindow(chunkDurationMs + ECHO_TAIL_GUARD_MS)
                    track.write(boosted, 0, boosted.size)
                } catch (_: Throwable) {
                }
            }
        }

        captureJob = scope.launch(Dispatchers.IO) {
            val chunkBytes = ByteArray(CHUNK_50MS_BYTES)
            while (isActive && isRunning.get()) {
                val rec = audioRecord ?: break
                val read = try {
                    rec.read(chunkBytes, 0, chunkBytes.size)
                } catch (_: Throwable) {
                    -1
                }
                if (read > 0) {
                    val now = System.currentTimeMillis()
                    val aiSpeakingNow = !AgentRuntimeState.isSilentLibraryMode.value &&
                        now < aiSpeakingUntilMs.get()
                    if (aiSpeakingNow != lastReportedAutoMute.getAndSet(aiSpeakingNow)) {
                        onAutoMuteChanged?.invoke(aiSpeakingNow)
                    }
                    if (!isUserMuted.get() && !aiSpeakingNow) {
                        val copy = chunkBytes.copyOf(read)
                        AgentRuntimeState.setAudioAmplitude(computeNormalizedRms(copy))
                        onPcmChunk16k(copy)
                    }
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
        val chunkDurationMs = ((pcmBytes.size / 2) * 1000L / OUTPUT_SAMPLE_RATE).coerceAtLeast(20L)
        extendAiSpeakingWindow(chunkDurationMs + ECHO_TAIL_GUARD_MS)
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
        try {
            audioTrack?.stop()
            audioTrack?.release()
        } catch (_: Throwable) {
        }
        audioTrack = null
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
            i += 4 // subsample 2x for minimal CPU overhead
        }
        if (count == 0) return 0f
        val rms = sqrt(sumSq / count)
        return (rms / 9000.0).toFloat().coerceIn(0f, 1f)
    }

    private fun extendAiSpeakingWindow(durationWithGuardMs: Long) {
        val now = System.currentTimeMillis()
        while (true) {
            val prev = aiSpeakingUntilMs.get()
            val base = if (prev > now) prev else now
            val next = base + durationWithGuardMs
            val capped = next.coerceAtMost(now + 8_000L)
            if (aiSpeakingUntilMs.compareAndSet(prev, capped)) break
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

    @SuppressLint("MissingPermission")
    private fun initRecorder() {
        val minBuf = AudioRecord.getMinBufferSize(
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(CHUNK_50MS_BYTES * 4)

        try {
            val rec = AudioRecord(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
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
            } else {
                rec.release()
            }
        } catch (_: Throwable) {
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
        const val CHUNK_50MS_BYTES = 1600
        const val ECHO_TAIL_GUARD_MS = 500L
        const val GAIN_MULTIPLIER = 1.45f
    }
}
