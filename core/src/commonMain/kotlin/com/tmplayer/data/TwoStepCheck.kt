package com.tmplayer.data

import com.tmplayer.platform.Logger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Telegram's answer to whether the account has two-step verification. */
sealed interface TwoStepState {
    data class Known(val telegramId: Long, val on: Boolean) : TwoStepState
    data object Offline : TwoStepState

    /** The profile's sign in has ended: nothing can be asked on it. */
    data object Ended : TwoStepState
    data object Failed : TwoStepState
}

/** Telegram's answer to a typed two-step password. Only [Right] ever opens anything. */
sealed interface TwoStepAnswer {
    data object Right : TwoStepAnswer
    data object Wrong : TwoStepAnswer

    /** Too many tries: [text] says Telegram's own wait. */
    data class Wait(val text: String) : TwoStepAnswer
    data object NotOn : TwoStepAnswer
    data object Offline : TwoStepAnswer
    data object Ended : TwoStepAnswer
    data object Failed : TwoStepAnswer
}

/**
 * The reset of a forgotten profile PIN asks Telegram these two things, on the profile's own
 * session. The password goes to Telegram and nowhere else: never stored, logged or reported.
 */
interface TwoStepCheck {
    suspend fun isOn(owner: AccountStamp): TwoStepState
    suspend fun check(owner: AccountStamp, expectedId: Long, password: String): TwoStepAnswer
}

/** The calls of one session. Each throws [TdlError] for Telegram's refusal. All read only. */
interface TwoStepCalls {
    suspend fun myId(): Long
    suspend fun hasPassword(): Boolean

    /** `getRecoveryEmailAddress`, the call TDLib documents for checking a password. */
    suspend fun tryPassword(password: String)
}

/** The owner's session: [Open], signed out ([Ended]), or not to be had ([Away]). */
sealed interface TwoStepLink {
    class Open(val calls: TwoStepCalls) : TwoStepLink
    data object Ended : TwoStepLink
    data object Away : TwoStepLink
}

class SessionTwoStepCheck(
    private val link: suspend (AccountStamp) -> TwoStepLink = ::tdLink,
    private val mayAct: (AccountStamp) -> Boolean = { OwnedSessions.mayAct(it) },
    private val timeoutMs: Long = TIMEOUT_MS,
) : TwoStepCheck {

    override suspend fun isOn(owner: AccountStamp): TwoStepState = guarded(TwoStepState.Offline, { TwoStepState.Failed }) {
        when (val link = link(owner)) {
            TwoStepLink.Ended -> TwoStepState.Ended
            TwoStepLink.Away -> TwoStepState.Offline
            is TwoStepLink.Open -> {
                val id = link.calls.myId()
                val on = link.calls.hasPassword()
                if (id > 0 && mayAct(owner)) TwoStepState.Known(id, on) else TwoStepState.Failed
            }
        }
    }

    /**
     * TDLib answers yes to any text when the account has no two-step password, so the flag is read
     * before the check and again after it, and both must be true. Every doubt is a no.
     */
    override suspend fun check(owner: AccountStamp, expectedId: Long, password: String): TwoStepAnswer =
        guarded<TwoStepAnswer>(TwoStepAnswer.Offline, ::refused) {
            when (val link = link(owner)) {
                TwoStepLink.Ended -> TwoStepAnswer.Ended
                TwoStepLink.Away -> TwoStepAnswer.Offline
                is TwoStepLink.Open -> {
                    val calls = link.calls
                    fun doubt() = TwoStepAnswer.Failed
                    if (expectedId <= 0 || !mayAct(owner) || calls.myId() != expectedId) {
                        doubt()
                    } else if (!calls.hasPassword()) {
                        TwoStepAnswer.NotOn
                    } else {
                        calls.tryPassword(password)
                        when {
                            !calls.hasPassword() -> TwoStepAnswer.NotOn
                            calls.myId() != expectedId || !mayAct(owner) -> doubt()
                            else -> TwoStepAnswer.Right
                        }
                    }
                }
            }
        }

    private fun refused(error: TdlError?): TwoStepAnswer = when {
        error == null -> TwoStepAnswer.Failed
        error.message == "PASSWORD_HASH_INVALID" -> TwoStepAnswer.Wrong
        Td.noteFailure(error.message) != null -> TwoStepAnswer.Wait(Failures.humanise(error.message))
        else -> TwoStepAnswer.Failed
    }

    /** [block] under the time limit; a timeout gives [late], a refusal or anything thrown [failed]. */
    private suspend fun <T : Any> guarded(late: T, failed: (TdlError?) -> T, block: suspend () -> T): T = try {
        withTimeoutOrNull(timeoutMs) { block() } ?: late
    } catch (e: CancellationException) {
        throw e
    } catch (e: TdlError) {
        failed(e)
    } catch (e: Exception) {
        // The type only: a message could repeat what was sent.
        Logger.w(TAG, "the two-step check failed: ${e::class.simpleName}")
        failed(null)
    }

    companion object {
        const val TIMEOUT_MS = 20_000L
        private const val TAG = "TwoStep"
    }
}

/** The live client of [owner]'s profile, once it is signed in and connected, or signed out. */
private suspend fun tdLink(owner: AccountStamp): TwoStepLink {
    val auth = combine(Td.auth, Td.sessions) { auth, session -> auth.takeIf { session?.owner == owner } }
        .first { it != null && it !is AuthState.Connecting && it !is AuthState.Failed }
    if (auth !is AuthState.Ready) return TwoStepLink.Ended
    val session = Td.sessionFor(owner) ?: return TwoStepLink.Away
    val client = session.client
    return TwoStepLink.Open(object : TwoStepCalls {
        override suspend fun myId(): Long = client.getMe().value().id
        override suspend fun hasPassword(): Boolean = client.getPasswordState().value().hasPassword
        override suspend fun tryPassword(password: String) {
            val _ = client.getRecoveryEmailAddress(password).value()
        }
    })
}
