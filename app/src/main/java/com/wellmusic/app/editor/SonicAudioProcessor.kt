package com.wellmusic.app.editor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt

/**
 * Pure-Kotlin PCM DSP processor supporting independent Pitch, Tempo, and Combined modes
 * using linear resampling + WSOLA (Waveform Similarity Overlap-Add).
 */
object SonicAudioProcessor {

    fun process(
        samples: ShortArray,
        channels: Int,
        sampleRate: Int,
        pitchRatio: Float,
        tempoRatio: Float,
        onProgress: (Float) -> Unit = {},
    ): ShortArray {
        if (samples.isEmpty() || channels <= 0) return samples
        val safePitch = pitchRatio.coerceIn(0.5f, 2.0f)
        val safeTempo = tempoRatio.coerceIn(0.5f, 2.0f)

        val pitchChanged = abs(safePitch - 1.0f) > 0.005f
        val tempoChanged = abs(safeTempo - 1.0f) > 0.005f
        if (!pitchChanged && !tempoChanged) {
            onProgress(1f)
            return samples
        }

        // Combined mode (pitchRatio == tempoRatio): pure resampling gives cleanest Nightcore / Slowed
        if (abs(safePitch - safeTempo) <= 0.005f) {
            val out = resample(samples, channels, safePitch)
            onProgress(1f)
            return out
        }

        var current = samples
        if (pitchChanged) {
            current = resample(current, channels, safePitch)
        }
        onProgress(0.45f)

        val wsolaSpeed = (safeTempo / safePitch).coerceIn(0.25f, 4.0f)
        if (abs(wsolaSpeed - 1.0f) > 0.005f) {
            current = timeStretchWsola(current, channels, wsolaSpeed, sampleRate) { p ->
                onProgress(0.45f + p * 0.55f)
            }
        }
        onProgress(1f)
        return current
    }

    fun resample(samples: ShortArray, channels: Int, factor: Float): ShortArray {
        val inFrames = samples.size / channels
        if (inFrames < 2) return samples
        val outFrames = (inFrames / factor).roundToInt().coerceAtLeast(1)
        val output = ShortArray(outFrames * channels)

        for (outFrame in 0 until outFrames) {
            val srcPos = outFrame * factor.toDouble()
            val idx0 = srcPos.toInt().coerceIn(0, inFrames - 1)
            val idx1 = (idx0 + 1).coerceAtMost(inFrames - 1)
            val frac = (srcPos - idx0).toFloat()

            val baseOut = outFrame * channels
            val base0 = idx0 * channels
            val base1 = idx1 * channels
            for (ch in 0 until channels) {
                val s0 = samples[base0 + ch].toFloat()
                val s1 = samples[base1 + ch].toFloat()
                val interp = s0 + (s1 - s0) * frac
                output[baseOut + ch] = interp.roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
            }
        }
        return output
    }

    private fun timeStretchWsola(
        samples: ShortArray,
        channels: Int,
        speed: Float,
        sampleRate: Int,
        onProgress: (Float) -> Unit = {},
    ): ShortArray {
        val inFrames = samples.size / channels
        val windowFrames = ((sampleRate * 0.040f).roundToInt()).coerceIn(256, 4096)
        val synthesisHop = windowFrames / 2
        val searchRadius = ((sampleRate * 0.010f).roundToInt()).coerceIn(32, synthesisHop)

        if (inFrames <= windowFrames * 2) {
            return resample(samples, channels, speed)
        }

        val hann = FloatArray(windowFrames) { i ->
            (0.5 * (1.0 - cos(2.0 * PI * i / (windowFrames - 1)))).toFloat()
        }

        val estimatedOutFrames = (inFrames / speed).roundToInt().coerceAtLeast(windowFrames) + windowFrames
        val accum = FloatArray(estimatedOutFrames * channels)
        val norm = FloatArray(estimatedOutFrames)

        var inPos = 0.0
        var outPos = 0
        val stepIn = synthesisHop * speed.toDouble()

        while (inPos.toInt() + windowFrames < inFrames && outPos + windowFrames < estimatedOutFrames) {
            val nominalIn = inPos.toInt()
            val bestOffset = if (outPos == 0) {
                0
            } else {
                findBestOffset(
                    samples = samples,
                    accum = accum,
                    channels = channels,
                    nominalIn = nominalIn,
                    outPos = outPos,
                    overlapFrames = synthesisHop,
                    searchRadius = searchRadius,
                    inFrames = inFrames,
                )
            }

            val chosenIn = (nominalIn + bestOffset).coerceIn(0, inFrames - windowFrames)
            for (i in 0 until windowFrames) {
                val w = hann[i]
                val outF = outPos + i
                norm[outF] += w
                val inBase = (chosenIn + i) * channels
                val outBase = outF * channels
                for (ch in 0 until channels) {
                    accum[outBase + ch] += samples[inBase + ch] * w
                }
            }

            inPos += stepIn
            outPos += synthesisHop
            onProgress((inPos / inFrames).toFloat().coerceIn(0f, 1f))
        }

        val finalFrames = (outPos + synthesisHop).coerceAtMost(estimatedOutFrames)
        val output = ShortArray(finalFrames * channels)
        for (f in 0 until finalFrames) {
            val weight = norm[f].takeIf { it > 1e-4f } ?: 1f
            val base = f * channels
            for (ch in 0 until channels) {
                val v = (accum[base + ch] / weight).roundToInt()
                    .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                output[base + ch] = v.toShort()
            }
        }
        return output
    }

    private fun findBestOffset(
        samples: ShortArray,
        accum: FloatArray,
        channels: Int,
        nominalIn: Int,
        outPos: Int,
        overlapFrames: Int,
        searchRadius: Int,
        inFrames: Int,
    ): Int {
        var bestOffset = 0
        var bestScore = Float.NEGATIVE_INFINITY
        val step = 2

        for (offset in -searchRadius..searchRadius step step) {
            val cand = nominalIn + offset
            if (cand < 0 || cand + overlapFrames >= inFrames) continue

            var dot = 0f
            for (i in 0 until overlapFrames step 2) {
                val inIdx = (cand + i) * channels
                val outIdx = (outPos + i) * channels
                dot += samples[inIdx] * accum[outIdx]
            }
            if (dot > bestScore) {
                bestScore = dot
                bestOffset = offset
            }
        }
        return bestOffset
    }
}
