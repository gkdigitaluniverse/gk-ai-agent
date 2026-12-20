package com.gkhackter.aiagent.controller

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Full-Duplex Low-Latency Android Audio Pipeline for Gemini Live API:
 * - Input: 16kHz Mono 16-bit PCM via VOICE_COMMUNICATION + AcousticEchoCanceler (100ms chunks)
 * - Output: 24kHz Mono 16-bit PCM via AudioTrack.MODE_STREAM
 * - Barge-In: instant flush of AudioTrack buffer on interrupted/toolCallCancellation
 * - Default muted during unattended school/night scheduled runs to save ~1,920 tokens/min.
 */
class FullDuplexAudioEngine(
    private val scope: CoroutineScope,
    private val onPcmChunk16k: (ByteArray) -> Unit
) {
    private var audioRecord: AudioRecord? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var audioTrack: AudioTrack? = null
    private var captureJob: Job? = null
    private val isMuted = AtomicBoolean(true)
    private val isRunning = AtomicBoolean(false)

    @SuppressLint("MissingPermission")
    fun start(startUnmuted: Boolean) {
        stop()
        isMuted.set(!startUnmuted)
        isRunning.set(true)

        initPlaybackTrack()
        initRecorder()

        captureJob = scope.launch(Dispatchers.IO) {
            val chunkBytes = ByteArray(CHUNK_100MS_BYTES)
            while (isActive && isRunning.get()) {
                val rec = audioRecord ?: break
                val read = rec.read(chunkBytes, 0, chunkBytes.size)
                if (read > 0 && !isMuted.get()) {
                    onPcmChunk16k(chunkBytes.copyOf(read))
                }
            }
        }
    }

    fun setMuted(muted: Boolean) {
        isMuted.set(muted)
    }

    fun isMuted(): Boolean = isMuted.get()

    fun playPcm24k(pcmBytes: ByteArray) {
        val track = audioTrack ?: return
        try {
            if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                track.play()
            }
            track.write(pcmBytes, 0, pcmBytes.size)
        } catch (_: Throwable) {
        }
    }

    /** Instant Barge-In stop and buffer flush when user speaks over the AI. */
    fun flushOutputOnBargeIn() {
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.play()
        } catch (_: Throwable) {
        }
    }

    fun stop() {
        isRunning.set(false)
        captureJob?.cancel()
        captureJob = null
        try {
            echoCanceler?.release()
        } catch (_: Throwable) {
        }
        echoCanceler = null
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

    @SuppressLint("MissingPermission")
    private fun initRecorder() {
        val minBuf = AudioRecord.getMinBufferSize(
            INPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(CHUNK_100MS_BYTES * 2)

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
                rec.startRecording()
                audioRecord = rec
            }
        } catch (_: Throwable) {
        }
    }

    private fun initPlaybackTrack() {
        val minBuf = AudioTrack.getMinBufferSize(
            OUTPUT_SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4800)

        try {
            audioTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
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
            audioTrack?.play()
        } catch (_: Throwable) {
        }
    }

    companion object {
        const val INPUT_SAMPLE_RATE = 16_000
        const val OUTPUT_SAMPLE_RATE = 24_000
        // 16000 samples/sec * 2 bytes/sample * 0.1 sec = 3200 bytes per 100ms chunk
        const val CHUNK_100MS_BYTES = 3200
    }
}
