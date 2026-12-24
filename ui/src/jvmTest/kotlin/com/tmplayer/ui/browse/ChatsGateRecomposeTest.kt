package com.tmplayer.ui.browse

import androidx.compose.runtime.SideEffect
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewModelScope
import com.tmplayer.data.AddedChats
import com.tmplayer.data.AddedChoice
import com.tmplayer.data.ChatGate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** The shells call the gate and the setup, which return a value: what they read composes the shell. */
@OptIn(ExperimentalCoroutinesApi::class)
class ChatsGateRecomposeTest {
    @get:Rule val compose = createComposeRule()
    private val main = java.util.concurrent.Executors.newSingleThreadExecutor().asCoroutineDispatcher()

    @Before fun setUp() {
        Dispatchers.setMain(main)
        AddedChats.set(AddedChoice())
        ChatGate.set(null)
    }

    @After fun tearDown() {
        ChatGate.set(null)
        Dispatchers.resetMain()
        main.close()
    }

    @Test
    fun `a new unread count composes the shell no times`() {
        val account = ChatListBehaviourTest.FakeAccount(5)
        val model = runBlocking(main) { ChatListViewModel(null, source = account) }
        var shell = 0
        try {
            compose.setContent {
                rememberChatsGate(model, setupPending = false)
                rememberSetupFlow(model, setupPending = false, replay = false)
                SideEffect { shell++ }
            }
            fun unread() = (model.state.value as? com.tmplayer.ui.components.UiState.Content)
                ?.value?.chats?.firstOrNull { it.id == 2L }?.unreadCount
            compose.waitUntil(10_000) { unread() == 0 && account.unreadCounts.subscriptionCount.value > 0 }
            compose.waitForIdle()
            val before = shell
            account.unreadCounts.tryEmit(2L to 7)
            compose.waitUntil(10_000) { unread() == 7 }
            compose.waitForIdle()
            assertEquals(0, shell - before)
        } finally {
            runBlocking { model.viewModelScope.coroutineContext.job.cancelAndJoin() }
        }
    }
}
