package app.abrain.voice

import kotlin.math.sqrt

/** Normalized microphone RMS with a small noise floor; never includes assistant playback. */
internal fun callInputLevel(samples: ShortArray, count: Int): Float {
    if (count <= 0) return 0f
    var power = 0.0
    for (i in 0 until count) {
        val sample = samples[i].toDouble() / 32768.0
        power += sample * sample
    }
    return ((sqrt(power / count).toFloat() - 0.008f) * 9f).coerceIn(0f, 1f)
}
