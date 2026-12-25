package com.tmplayer.player

import com.tmplayer.data.Accounts
import com.tmplayer.data.OwnedSessions
import com.tmplayer.data.Td

/**
 * What Reload does and to which file. Only the file the message proves this video is may be
 * deleted: after the process died the intent's id is the last run's and can name another video's
 * file, even one of the same size. With no proof nothing is deleted, and the player only retries.
 */
internal suspend fun reloadTarget(
    chatId: Long,
    messageId: Long,
    storedFileId: Int,
    sizeBytes: Long,
    plan: suspend (fileId: Int) -> Reload.Plan,
): Pair<Reload.Plan, Int> {
    val owner = Accounts.stamp
    val proven = Td.provenFileId(chatId, messageId, storedFileId, sizeBytes)
    // The wait can outlast the profile: the next one's client gets no delete.
    if (proven == null || !OwnedSessions.mayAct(owner)) return Reload.Plan.PlainRetry to storedFileId
    return plan(proven) to proven
}
