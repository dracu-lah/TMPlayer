package com.tmplayer.player

import androidx.media3.extractor.ExtractorsFactory

// Android splits E-AC3 samples that hold several Dolby frames before Media3's sink and the device's
// decoder read them (Eac3Frames). iOS uses neither, the video engine reads the file itself. The
// names are Android's, so the activity compiles unchanged.

/** The extractors as they are: no track is ever named by them on iOS. */
class Eac3Frames(private val delegate: ExtractorsFactory) : ExtractorsFactory by delegate

/** iOS has no Media3 sound sink, so no clock jump is ever reported. */
class SoundClockJumps {
    fun heard(@Suppress("UNUSED_PARAMETER") error: Exception) {}
}
