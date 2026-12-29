/*
 * Copyright (C) 2026 Paranoid Android
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.lineageos.settings.tetris.battery

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.lineageos.settings.tetris.prefs.ChargeTone
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Pure-Kotlin PCM audio synthesizer providing:
 *  - 5 distinct custom charge alarm tones (zero external audio blobs needed)
 *  - 30-second Speaker Cleaner acoustic sweeps (Water: 165 Hz ejection pulse; Dust: 320–1200 Hz burst)
 */
object ToneSynthesizer {

    private const val SAMPLE_RATE = 44_100

    suspend fun playChargeTone(tone: ChargeTone) = withContext(Dispatchers.IO) {
        val notes: List<Pair<Double, Int>> = when (tone) {
            ChargeTone.CRYSTAL_CHIME -> listOf(880.0 to 160, 1174.66 to 160, 1760.0 to 280)
            ChargeTone.PULSE_ARPEGGIO -> listOf(523.25 to 110, 659.25 to 110, 783.99 to 110, 1046.5 to 260)
            ChargeTone.HARMONIC_BELL -> listOf(659.25 to 220, 987.77 to 320)
            ChargeTone.ZEN_GONG -> listOf(392.0 to 460, 587.33 to 360)
            ChargeTone.CYBER_PING -> listOf(1200.0 to 90, 0.0 to 60, 1500.0 to 90, 0.0 to 60, 1800.0 to 200)
        }

        val totalSamples = notes.sumOf { (_, ms) -> (SAMPLE_RATE * ms) / 1000 }
        val pcm = ShortArray(totalSamples)
        var offset = 0
        for ((freq, ms) in notes) {
            val count = (SAMPLE_RATE * ms) / 1000
            for (i in 0 until count) {
                if (freq > 0.0) {
                    val t = i.toDouble() / SAMPLE_RATE
                    val env = exp(-4.5 * (i.toDouble() / count)) * minOf(1.0, i / 200.0)
                    val sample = (sin(2.0 * PI * freq * t) + 0.35 * sin(2.0 * PI * freq * 2.0 * t)) * 0.55 * env
                    pcm[offset + i] = (sample * Short.MAX_VALUE).toInt().coerceIn(-32767, 32767).toShort()
                }
            }
            offset += count
        }

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()

        val track = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(pcm.size * 2)
            .build()

        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            val durationMs = notes.sumOf { it.second }.toLong() + 80L
            Thread.sleep(durationMs)
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }

    enum class CleanerMode(val label: String, val summary: String) {
        WATER("Water Eject", "165 Hz rhythmic low-frequency pulse to dislodge moisture"),
        DUST("Dust Shake", "320–1200 Hz resonant frequency sweep to clear fine dust"),
    }

    suspend fun runSpeakerCleaner(
        mode: CleanerMode,
        durationSeconds: Int = 30,
        onTick: (remainingSeconds: Int, progress: Float) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val chunkMs = 200
        val chunkSamples = (SAMPLE_RATE * chunkMs) / 1000
        val totalChunks = (durationSeconds * 1000) / chunkMs
        val buffer = ShortArray(chunkSamples)

        val attrs = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
            .build()
        val format = AudioFormat.Builder()
            .setSampleRate(SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build()
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
        ).coerceAtLeast(chunkSamples * 4)

        val track = AudioTrack.Builder()
            .setAudioAttributes(attrs)
            .setAudioFormat(format)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setBufferSizeInBytes(minBuf)
            .build()

        var phase = 0.0
        try {
            track.play()
            for (chunk in 0 until totalChunks) {
                if (!isActive) break
                val elapsedSec = (chunk * chunkMs) / 1000f
                val remaining = (durationSeconds - elapsedSec.toInt()).coerceAtLeast(0)
                val progress = (chunk.toFloat() / totalChunks).coerceIn(0f, 1f)
                onTick(remaining, progress)

                val freq = when (mode) {
                    CleanerMode.WATER -> 165.0 + 18.0 * sin(2.0 * PI * elapsedSec * 1.4)
                    CleanerMode.DUST -> 320.0 + ((elapsedSec % 3.0) / 3.0) * 880.0
                }
                val pulseEnv = when (mode) {
                    CleanerMode.WATER -> if ((chunk % 4) == 3) 0.35 else 0.92
                    CleanerMode.DUST -> 0.85
                }
                val phaseInc = 2.0 * PI * freq / SAMPLE_RATE
                for (i in 0 until chunkSamples) {
                    phase += phaseInc
                    if (phase > 2.0 * PI) phase -= 2.0 * PI
                    buffer[i] = (sin(phase) * pulseEnv * 28000.0).toInt().toShort()
                }
                track.write(buffer, 0, chunkSamples)
            }
            if (isActive) onTick(0, 1f)
        } finally {
            runCatching { track.stop() }
            runCatching { track.release() }
        }
    }
}
