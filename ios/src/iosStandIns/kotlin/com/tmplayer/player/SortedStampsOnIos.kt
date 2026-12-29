package com.tmplayer.player

import androidx.media3.exoplayer.mediacodec.MediaCodecAdapter

/** Android's repair of decode order stamps. No MediaCodec runs on iOS, so the factory is passed on as it is. */
@Suppress("FunctionName")
internal fun SortedStampsCodecAdapterFactory(delegate: MediaCodecAdapter.Factory): MediaCodecAdapter.Factory = delegate
