package com.tmplayer.demo

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * The pure part of a demo download (CP35): one HTTPS fetch of a sample video into [File], checked
 * against the size and SHA-256 the app ships with, with no service, no Android and no state.
 * The body goes to `<target>.part` and is renamed only when everything matches; whatever else
 * happens (a bad status, a wrong type, a wrong hash, too many bytes, a cancel, an exception) the
 * `.part` is deleted, so a failure never leaves a file behind.
 */
object DemoFetch {

    /** A sample is a 60 s excerpt of about 20 MB; a body past this is not one. */
    const val MAX_BYTES = 30L * 1024 * 1024

    private const val BUFFER = 64 * 1024
    private const val TIMEOUT_MS = 20_000

    /** Why a fetch gave nothing. */
    enum class Reason { Network, NotFound, Status, WrongType, TooBig, Size, Hash, Cancelled, Insecure }

    sealed interface Result {
        data class Done(val file: File) : Result

        data class Failed(val reason: Reason) : Result
    }

    /**
     * Fetches [url] into [target]. [cancelled] is polled before each read, so a cancel lands
     * within one buffer; [onProgress] gets the bytes so far and the length (the expected size
     * when the server sends none). [allowHttp] is for a test's local server only.
     */
    fun fetch(
        url: String,
        sha256: String,
        sizeBytes: Long,
        target: File,
        cancelled: () -> Boolean,
        onProgress: (done: Long, total: Long) -> Unit = { _, _ -> },
        allowHttp: Boolean = false,
    ): Result {
        if (!allowHttp && !url.startsWith("https://")) return Result.Failed(Reason.Insecure)
        if (cancelled()) return Result.Failed(Reason.Cancelled)
        val part = File(target.parentFile, target.name + ".part")
        var connection: HttpURLConnection? = null
        try {
            target.parentFile?.mkdirs()
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = TIMEOUT_MS
                readTimeout = TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("Accept", "video/mp4")
            }
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_NOT_FOUND) return Result.Failed(Reason.NotFound)
            if (status != HttpURLConnection.HTTP_OK) return Result.Failed(Reason.Status)
            val type = connection.contentType.orEmpty().substringBefore(';').trim().lowercase()
            if (type != "video/mp4") return Result.Failed(Reason.WrongType)
            val announced = connection.contentLengthLong
            if (announced > MAX_BYTES || announced > sizeBytes) return Result.Failed(Reason.TooBig)
            val total = if (announced > 0) announced else sizeBytes
            val digest = MessageDigest.getInstance("SHA-256")
            var done = 0L
            connection.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buffer = ByteArray(BUFFER)
                    while (true) {
                        if (cancelled()) return Result.Failed(Reason.Cancelled)
                        val read = input.read(buffer)
                        if (read < 0) break
                        done += read
                        // The size is known, so more bytes than it is not the video, however long it runs.
                        if (done > sizeBytes || done > MAX_BYTES) return Result.Failed(Reason.TooBig)
                        digest.update(buffer, 0, read)
                        out.write(buffer, 0, read)
                        onProgress(done, total)
                    }
                }
            }
            if (done != sizeBytes) return Result.Failed(Reason.Size)
            if (!digest.digest().toHex().equals(sha256, ignoreCase = true)) return Result.Failed(Reason.Hash)
            // Last look before the file appears: a demo that was left meanwhile gets nothing.
            if (cancelled()) return Result.Failed(Reason.Cancelled)
            target.delete()
            if (!part.renameTo(target)) return Result.Failed(Reason.Network)
            return Result.Done(target)
        } catch (_: IOException) {
            return Result.Failed(if (cancelled()) Reason.Cancelled else Reason.Network)
        } finally {
            connection?.disconnect()
            part.delete()
        }
    }

    private fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}
