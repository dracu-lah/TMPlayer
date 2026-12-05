package com.tmplayer.data

/**
 * iOS has no "Choose your own picture" yet (its Fix this video is its own screen): this stands in so
 * the shared code compiles, and says the picture could not be had.
 */
@Suppress("UNUSED_PARAMETER")
internal fun encodeOwnPoster(bytes: ByteArray, picture: CustomPoster.Probe.Picture): ByteArray? = null
