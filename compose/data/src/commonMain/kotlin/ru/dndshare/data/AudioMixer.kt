package ru.dndshare.data

import kotlin.math.*

enum class AudioPhase { Idle, Loading, Playing, Paused, Ended, Failed }

interface AudioChannel {
    val phase: AudioPhase
    val position: Double
    val duration: Double
    fun open(url: String, start: Double, volume: Float)
    fun volume(level: Float)
    fun pause()
    fun resume()
    fun seek(seconds: Double)
    fun close()
}

fun interface AudioFactory {
    fun channel(): AudioChannel
}

/** Two outputs are enough. Keep the audible source while the replacement buffers. */
class AudioMixer(factory: AudioFactory) {
    private var current = factory.channel()
    private var previous = factory.channel()
    private var fraction = 1f
    private var fade = 0f
    private var level = .8f
    private var previousPosition = 0.0
    private var target = 0.0
    private var transition = false
    val phase get() = current.phase
    val seconds get() = if (phase == AudioPhase.Loading) target else current.position
    val duration get() = current.duration

    fun play(url: String, offset: Double, volume: Float, crossfade: Float, elapsed: Double = 0.0) {
        require(url.startsWith("https://") && offset.isFinite() && offset >= 0.0)
        if (phase == AudioPhase.Loading && transition) {
            current.close()
        } else {
            previous.close()
            val active = current
            current = previous
            previous = active
        }
        level = volume.coerceIn(0f,1f)
        target = offset
        fade = crossfade.coerceIn(0f,15f)
        transition = previous.phase == AudioPhase.Playing
        fraction = when {
            !transition -> 1f
            fade <= 0f -> 0f
            else -> (elapsed.toFloat()/fade).coerceIn(0f,1f)
        }
        previousPosition = offset
        current.open(url,offset,level*fraction)
    }

    fun tick() {
        if (!transition || phase != AudioPhase.Playing) return
        val now = current.position
        fraction = if (fade <= 0f || previous.phase != AudioPhase.Playing) 1f else
            (fraction + max(0.0, now - previousPosition).toFloat() / fade).coerceIn(0f,1f)
        previousPosition = now
        applyVolume()
        if (fraction >= 1f) { previous.close(); transition = false }
    }

    private fun applyVolume() {
        current.volume(level * fraction)
        if (transition) previous.volume(level * (1f - fraction))
    }

    fun volume(value: Float) { level = value.coerceIn(0f,1f); applyVolume() }
    fun pause() {
        previous.close()
        transition = false
        fraction = 1f
        current.pause()
        applyVolume()
    }
    fun resume() = current.resume()
    fun seek(value: Double) {
        if (value.isFinite()) {
            target = value.coerceIn(0.0, max(0.0, duration))
            previousPosition = target
            current.seek(target)
        }
    }
    fun close() { transition = false; current.close(); previous.close() }
}
