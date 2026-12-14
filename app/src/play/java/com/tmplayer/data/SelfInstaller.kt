package com.tmplayer.data

import android.content.Context
import com.tmplayer.i18n.L
import com.tmplayer.i18n.Translator
import java.io.File

/**
 * Google Play build stand-in for [SelfInstaller]: Play delivers updates through Play In-App
 * Updates (`StoreUpdates`), so the Play artifact ships no self-install code.
 */
object SelfInstaller {

    sealed interface Result {
        data object Installed : Result
        data object HandedOver : Result
        data object Cancelled : Result
        data object NeedsViewer : Result
        data class Failed(val message: String) : Result
    }

    @Suppress("UNUSED_PARAMETER")
    fun addBeforeInstall(hook: suspend () -> Unit) = Unit

    @Suppress("UNUSED_PARAMETER")
    fun removeBeforeInstall(hook: suspend () -> Unit) = Unit

    @Suppress("UNUSED_PARAMETER")
    suspend fun canUpdateSilently(context: Context): Boolean = false

    fun spaceWords(context: Context, apkBytes: Long): String {
        val needed = AutoInstall.spaceNeeded(apkBytes)
        val free = DiskSpace.read(context, context.cacheDir).freeBytes.coerceAtLeast(0L)
        val fmt = Translator.messages.formatter
        return L.updateNeedsSpace(needed = fmt.bytes(needed), free = fmt.bytes(free))
    }

    @Suppress("UNUSED_PARAMETER")
    suspend fun install(
        context: Context,
        file: File,
        release: Release,
        foreground: Boolean,
    ): Result {
        val _ = runCatching { file.delete() }
        return Result.NeedsViewer
    }
}
