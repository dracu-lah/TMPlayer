package com.tmplayer.player

import androidx.media3.extractor.ExtractorsFactory

// Matroska's WebVTT under its WebM name on iOS, in place of upstream's MatroskaWebVtt.kt, which swaps
// Media3's Matroska extractor for one that rebuilds the cues. No Media3 extractor runs on iOS, the video
// engine (AVPlayer or mpv) reads the container itself, so there is nothing to swap. The name is upstream's,
// so the activity compiles unchanged.

/** The extractors as given: on iOS there is no Matroska extractor to change. */
class MatroskaWebVtt(
    private val delegate: ExtractorsFactory,
    @Suppress("UNUSED_PARAMETER") matroskaFlags: Int = 0,
) : ExtractorsFactory by delegate
