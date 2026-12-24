package com.tmplayer.ui.browse

import com.tmplayer.data.Account
import com.tmplayer.data.AuthState
import com.tmplayer.data.ChatFolderSummary
import com.tmplayer.data.ChatRepository
import com.tmplayer.data.ChatSummary
import com.tmplayer.data.ChatSync
import com.tmplayer.data.FolderMembership
import com.tmplayer.data.Td
import com.tmplayer.data.TdSession
import dev.g000sha256.tdl.dto.ChatListArchive
import dev.g000sha256.tdl.dto.ChatListFolder
import dev.g000sha256.tdl.dto.ChatListMain
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapNotNull

/**
 * Where [ChatListViewModel] reads the chat list from: TDLib ([TdChatListSource]) in the apps, a
 * scripted account in the tests, so that loading, updates and an account switch can be driven.
 */
interface ChatListSource {
    /** Waits for a signed in client. */
    suspend fun authorized(): ChatListSession

    /** The same with a connection, or null when none came in time. */
    suspend fun connected(): ChatListSession?

    /** Returns once the client is not signed in any more. */
    suspend fun awaitSignedOut()

    /** The ids of the account's folders. */
    fun folderIds(): List<Int>

    /** The account's folders as last listed; empty before Telegram has said. */
    fun folderSummaries(): List<ChatFolderSummary> = emptyList()

    /** Each folder list Telegram sends, an empty one meaning there are none; nothing before the first. */
    val folderLists: Flow<List<ChatFolderSummary>> get() = emptyFlow()
}

/** A chat's new place in the main list ([archived] false) or the archive; [order] 0 is out of it. */
data class ChatPositionChange(val chatId: Long, val order: Long, val isPinned: Boolean, val archived: Boolean)

/** One signed in client, as much of it as the chat list needs. */
interface ChatListSession {
    val generation: Long
    fun isCurrent(): Boolean
    suspend fun me(): Account?
    /** [only] null reads every chat listed (see [com.tmplayer.data.ChatListLoad.cached]). */
    suspend fun cached(limit: Int, known: List<ChatSummary>, archiveLimit: Int, only: Set<Long>?): ChatSync
    suspend fun sync(limit: Int, known: List<ChatSummary>, only: Set<Long>?): ChatSync
    suspend fun order(limit: Int): List<Long>
    suspend fun membership(): FolderMembership

    /** The signed in account's Telegram user id, 0 while not known: who the folder book is of. */
    suspend fun myId(): Long = 0L

    /** [membership] of these folders only, for the ones [folderChanges] named. */
    suspend fun folderMembers(ids: Set<Int>): FolderMembership = membership()

    /** The id of a folder a chat entered, left or moved in, each time TDLib says so. */
    val folderChanges: Flow<Int> get() = emptyFlow()
    /** Throws what Telegram refused it with, a flood wait included. */
    suspend fun summary(chatId: Long): ChatSummary?

    val titles: Flow<Pair<Long, String>>

    /** Chat id, mini thumbnail, photo file id. */
    val photos: Flow<Triple<Long, ByteArray?, Int>>
    val positions: Flow<ChatPositionChange>
    val unreadCounts: Flow<Pair<Long, Int>>
    val mutes: Flow<Pair<Long, Boolean>>
}

/** The live TDLib client. */
object TdChatListSource : ChatListSource {
    override suspend fun authorized(): ChatListSession = TdChatListSession(Td.awaitAuthorizedSession())

    override suspend fun connected(): ChatListSession? = Td.awaitConnectedSessionOrNull()?.let(::TdChatListSession)

    override suspend fun awaitSignedOut() {
        Td.auth.first { it !is AuthState.Ready }
    }

    override fun folderIds(): List<Int> = Td.folders.value.map { it.id }

    override fun folderSummaries(): List<ChatFolderSummary> = Td.folders.value

    override val folderLists get() = combine(Td.foldersRead, Td.folders) { read, folders -> folders.takeIf { read } }
        .filterNotNull()
}

private class TdChatListSession(private val session: TdSession) : ChatListSession {
    private val client = session.client
    private val repository = ChatRepository(client)

    override val generation get() = session.generation
    override fun isCurrent() = session.isCurrent()
    override suspend fun me() = Td.me(session)
    override suspend fun cached(limit: Int, known: List<ChatSummary>, archiveLimit: Int, only: Set<Long>?) =
        repository.cachedChats(limit, known, archiveLimit, only)

    override suspend fun sync(limit: Int, known: List<ChatSummary>, only: Set<Long>?) =
        repository.syncChats(limit, known, only)
    override suspend fun order(limit: Int) = repository.chatOrder(limit)
    override suspend fun membership() = repository.folderMembership()
    override suspend fun myId() = Td.myId()
    override suspend fun summary(chatId: Long) = repository.summaryOrThrow(chatId)
    override suspend fun folderMembers(ids: Set<Int>) = repository.folderMembership(ids)

    // Every one of these is a view of TDLib's one stream of updates, and a start brings thousands.
    // Read off the caller's thread, so the main thread sees only the updates that match.
    override val folderChanges get() = readTogether(
        client.chatAddedToListUpdates.mapNotNull { (it.chatList as? ChatListFolder)?.chatFolderId },
        client.chatRemovedFromListUpdates.mapNotNull { (it.chatList as? ChatListFolder)?.chatFolderId },
        client.chatPositionUpdates.mapNotNull { (it.position.list as? ChatListFolder)?.chatFolderId },
    )

    override val titles get() = client.chatTitleUpdates.map { it.chatId to it.title }.readOffCaller()
    override val photos get() = client.chatPhotoUpdates.map {
        Triple(it.chatId, it.photo?.minithumbnail?.data, it.photo?.small?.id ?: 0)
    }.readOffCaller()
    override val positions get() = client.chatPositionUpdates.mapNotNull { update ->
        val list = update.position.list
        if (list !is ChatListMain && list !is ChatListArchive) return@mapNotNull null
        ChatPositionChange(update.chatId, update.position.order, update.position.isPinned, list is ChatListArchive)
    }.readOffCaller()
    override val unreadCounts get() = client.chatReadInboxUpdates.map { it.chatId to it.unreadCount }.readOffCaller()
    override val mutes get() = client.chatNotificationSettingsUpdates.map {
        it.chatId to (!it.notificationSettings.useDefaultMuteFor && it.notificationSettings.muteFor > 0)
    }.readOffCaller()
}

/**
 * This flow filtered on a background thread, in its own order, and listening from the moment it is
 * collected: `flowOn` would subscribe a dispatch later, and TDLib's updates are not replayed.
 */
internal fun <T> Flow<T>.readOffCaller(): Flow<T> = readTogether(this)

/**
 * [readOffCaller] for several sources as one flow. `merge` would not do: it starts its collectors a
 * dispatch after it is collected, however each source is read.
 */
internal fun <T> readTogether(vararg sources: Flow<T>): Flow<T> = flow {
    coroutineScope {
        val matched = Channel<T>(Channel.UNLIMITED)
        // Undispatched: each subscription is made before this returns, everything after it on Default.
        val reading = sources.map { source ->
            launch(Dispatchers.Default, CoroutineStart.UNDISPATCHED) { source.collect { matched.send(it) } }
        }
        launch {
            reading.joinAll()
            matched.close()
        }
        for (update in matched) emit(update)
    }
}
