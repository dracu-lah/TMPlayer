package com.tmplayer.player

import com.tmplayer.online.SubtitleTarget

/**
 * The video as the online subtitle search is told of it, the same as on the desktop: the file's own
 * name ([title] only where it has none) and the caption, which often names the show and episode a
 * bare "E05.mkv" does not.
 */
internal fun onlineSubtitleTarget(fileName: String, title: String, caption: String, sizeBytes: Long): SubtitleTarget =
    SubtitleTarget(fileName = fileName.ifBlank { title }, sizeBytes = sizeBytes, caption = caption.ifBlank { null })
