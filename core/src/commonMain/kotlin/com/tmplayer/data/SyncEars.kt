package com.tmplayer.data

import dev.g000sha256.tdl.dto.MessageContent
import dev.g000sha256.tdl.dto.MessageDocument

/**
 * What Telegram says about the sync chat, turned into "read the file" ([SyncScheduler.hear]), apart
 * from TDLib so it is tested with a fake: the known file message edited, or a new document with the
 * file's tag, asks for a read. A write of this device's own comes back the same way and is known by
 * the file it uploaded ([wrote]), or two devices would answer each other for ever.
 *
 * A second guard for that: a read asked for here writes at most [ECHO_WRITES] times in
 * [ECHO_WINDOW_MS] ([mayWrite]), so two devices whose merges never agree go quiet.
 */
class SyncEars(
    private val clock: () -> Long,
    /** The chat the sync file is kept in. */
    private val syncChat: suspend () -> Long,
    /** The file's message as last seen, 0 before there is one. */
    private val fileMessage: suspend () -> Long,
    /** Returns once no sync is under way: a write's update can arrive before the write is recorded. */
    private val afterRun: suspend () -> Unit,
    private val ask: () -> Unit,
) {
    private val own = ArrayDeque<String>()
    private val echoes = ArrayDeque<Long>()

    /** A message of [chatId] was edited or posted, now holding [content]. */
    suspend fun heard(chatId: Long, messageId: Long, content: MessageContent?) {
        if (chatId != syncChat()) return
        if (messageId != fileMessage() && !isSyncFile(content)) return
        afterRun()
        val stamp = stampOf(content)
        if (stamp.isNotEmpty() && synchronized(own) { stamp in own }) return
        ask()
    }

    /** This device uploaded the file Telegram knows as [stamp] ([stampOf]). */
    fun wrote(stamp: String) {
        if (stamp.isEmpty()) return
        synchronized(own) {
            own.addLast(stamp)
            while (own.size > OWN_KEPT) own.removeFirst()
        }
    }

    /** Whether a read asked for here may still write what it merged. */
    fun mayWrite(): Boolean = synchronized(echoes) {
        val old = clock() - ECHO_WINDOW_MS
        while (echoes.isNotEmpty() && echoes.first() <= old) echoes.removeFirst()
        echoes.size < ECHO_WRITES
    }

    /** A read asked for here wrote the file. */
    fun echoWrote() {
        synchronized(echoes) { echoes.addLast(clock()) }
    }

    private var owedAt: Long? = null

    /**
     * A change noticed after another device's file was held back by the echo's budget. True once in
     * [ECHO_WINDOW_MS], for it to be asked for as any other change: more, and two devices whose
     * merges never agree would not go quiet.
     */
    fun owePush(): Boolean = synchronized(echoes) {
        val last = owedAt
        if (last != null && clock() - last < ECHO_WINDOW_MS) return false
        owedAt = clock()
        true
    }

    /** Another profile: what was written and counted was the last one's. */
    fun reset() {
        synchronized(own) { own.clear() }
        synchronized(echoes) {
            echoes.clear()
            owedAt = null
        }
    }

    companion object {
        const val ECHO_WRITES = 3
        const val ECHO_WINDOW_MS = 10 * 60 * 1000L
        private const val OWN_KEPT = 8

        /** Whether [content] is a sync file, by its caption and name. */
        fun isSyncFile(content: MessageContent?): Boolean {
            val document = content as? MessageDocument ?: return false
            return document.caption?.text?.trimStart()?.startsWith(ResumeSync.FILE_TAG) == true &&
                document.document?.fileName.orEmpty().startsWith(ResumeSync.FILE_STEM)
        }

        /** What tells one uploaded file from another on every device; empty when [content] has none. */
        fun stampOf(content: MessageContent?): String =
            (content as? MessageDocument)?.document?.document?.remote?.uniqueId.orEmpty()
    }
}
