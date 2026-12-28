package com.tmplayer.data

/** What a round over a line that will not come up is decided on, read fresh each time it is asked. */
internal data class LineFacts(
    val auth: AuthState,
    val link: TelegramLink,
    val network: NetworkFacts,
    val foreground: Boolean,
    val proxyOn: Boolean,
) {
    /** On view, no proxy, a network up, and still no line. */
    val worthChecking: Boolean
        get() = foreground && !proxyOn && ConnectAdvice.reach(link, network) == Reach.TelegramNotAnswering
}

/** The one client a round is about, with the little a round may do to it. */
internal interface LineClient {
    var evidence: LineEvidence

    fun facts(): LineFacts

    /** False once another client took this one's place: nothing is done to it then. */
    fun isCurrent(): Boolean

    suspend fun stillSignedIn(): Boolean

    /** Every connection dropped and opened again, which also clears TDLib's backoff. */
    suspend fun reopen()

    /** A new client over the same database: the session and the account stay. */
    fun startFresh()

    /** The line was checked and this was found. */
    fun checked(found: LineEvidence, facts: LineFacts) = Unit
}

/**
 * One look at a line that will not come up (HX23, GitHub #71), run for as long as it stays down
 * ([AuthStall.repeatWhile]): the line is checked, a signed in session gets a new client once, and
 * after that its connections are reopened, so TDLib tries again now rather than after a backoff
 * that reaches minutes. Never a sign out, never the database, the proxy or `online`.
 */
internal object LineRound {

    suspend fun run(client: LineClient, probe: suspend () -> LineEvidence, flowing: () -> Boolean) {
        if (!client.isCurrent()) return
        val before = client.facts()
        if (!before.foreground) return
        // Asked whatever the line looks like: a proxy or a network that is gone hides no ended session.
        if (before.auth is AuthState.Ready && !client.stillSignedIn()) return
        if (!before.worthChecking) return
        val found = probe()
        val facts = client.facts()
        if (!client.isCurrent() || !facts.worthChecking) return
        val evidence = client.evidence.copy(internet = found.internet, telegram = found.telegram, bytesFlowing = flowing())
        client.evidence = evidence
        client.checked(evidence, facts)
        when (SessionCheck.afterProbe(facts.auth is AuthState.Ready, facts.foreground, facts.proxyOn, evidence)) {
            LineAction.FreshClient -> {
                client.evidence = evidence.copy(freshClientTried = true)
                client.startFresh()
            }
            LineAction.Reopen -> client.reopen()
            LineAction.Wait -> Unit
        }
    }
}
