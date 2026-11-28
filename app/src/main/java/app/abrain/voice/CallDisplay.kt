package app.abrain.voice

internal enum class CallDisplayMode {
    PORTRAIT, SUBTITLES;

    companion object {
        val Default = SUBTITLES
    }
}

internal fun CallDisplayMode.toggle(): CallDisplayMode = when (this) {
    CallDisplayMode.PORTRAIT -> CallDisplayMode.SUBTITLES
    CallDisplayMode.SUBTITLES -> CallDisplayMode.PORTRAIT
}

internal val CallDisplayMode.showsPortrait: Boolean
    get() = this == CallDisplayMode.PORTRAIT

internal val CallDisplayMode.showsSubtitles: Boolean
    get() = this == CallDisplayMode.SUBTITLES
