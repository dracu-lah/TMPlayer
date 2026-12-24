package com.tmplayer.data

import com.tmplayer.platform.Logger

/**
 * For a result that is otherwise dropped: a failed write or delete says so in the log. Only the
 * kind of failure is written, never its message, which can name a file, a title or a chat.
 */
fun <T> Result<T>.logFailure(tag: String, what: String): Result<T> =
    onFailure { Logger.w(tag, "$what failed: ${it::class.simpleName}") }
