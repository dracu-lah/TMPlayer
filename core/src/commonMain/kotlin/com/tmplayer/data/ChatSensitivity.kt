package com.tmplayer.data

import dev.g000sha256.tdl.TdlClient
import dev.g000sha256.tdl.TdlResult
import dev.g000sha256.tdl.dto.ChatTypeSupergroup
import dev.g000sha256.tdl.dto.RestrictionInfo

/**
 * Whether Telegram marks a chat itself 18+ (LG6): a channel or group carries the flag on its
 * supergroup's restriction info, the chat object has none. Every [MediaMapper.fromMessage] and
 * [MediaMapper.screen] caller asks here, so no screen forgets the blur.
 *
 * Fail closed: when TDLib cannot answer (a failed read), the chat counts as marked, so a blur is
 * never lost to a hiccup; it costs a blurred tile the viewer can reveal. A failed answer is not
 * cached. A good answer is kept per chat for [TTL_MS], so a stream of new messages costs no extra
 * TDLib round trip each.
 */
object ChatSensitivity {

    private const val TTL_MS = 10 * 60_000L
    private const val MAX_CHATS = 512

    private class Entry(val sensitive: Boolean, val at: Long)

    private val known = LinkedHashMap<Long, Entry>()

    /** One TDLib read, or that it failed. */
    internal sealed interface Read<out T> {
        data class Ok<T>(val value: T) : Read<T>
        data object Failed : Read<Nothing>
    }

    private fun <T> TdlResult<T>.read(): Read<T> = when (this) {
        is TdlResult.Success -> Read.Ok(result)
        is TdlResult.Failure -> Read.Failed
    }

    suspend fun of(td: TdlClient, chatId: Long, now: () -> Long = System::currentTimeMillis): Boolean = of(
        chatId,
        now,
        { (td.getChat(chatId).read() as? Read.Ok)?.let { Read.Ok((it.value.type as? ChatTypeSupergroup)?.supergroupId) } ?: Read.Failed },
        { id -> td.getSupergroup(id).read().let { if (it is Read.Ok) Read.Ok(it.value.restrictionInfo) else Read.Failed } },
    )

    /**
     * The lookup with its two reads handed in, so a test can fail either one: [supergroupOf] gives
     * the chat's supergroup id (null for a private or basic group chat), [restriction] that
     * supergroup's restriction info (null when it has none).
     */
    internal suspend fun of(
        chatId: Long,
        now: () -> Long,
        supergroupOf: suspend () -> Read<Long?>,
        restriction: suspend (Long) -> Read<RestrictionInfo?>,
    ): Boolean {
        val t = now()
        synchronized(known) { known[chatId]?.takeIf { t - it.at < TTL_MS }?.let { return it.sensitive } }
        val groupId = when (val c = supergroupOf()) {
            is Read.Failed -> return FAIL_CLOSED
            is Read.Ok -> c.value
        }
        val answer = if (groupId == null) false else when (val g = restriction(groupId)) {
            is Read.Failed -> return FAIL_CLOSED
            is Read.Ok -> g.value?.hasSensitiveContent ?: false
        }
        synchronized(known) {
            known[chatId] = Entry(answer, t)
            if (known.size > MAX_CHATS) known.remove(known.keys.first())
        }
        return answer
    }

    internal fun forgetAll() = synchronized(known) { known.clear() }

    private const val FAIL_CLOSED = true
}
