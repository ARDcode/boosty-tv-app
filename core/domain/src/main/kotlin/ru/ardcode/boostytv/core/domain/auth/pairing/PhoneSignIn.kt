package ru.ardcode.boostytv.core.domain.auth.pairing

import ru.ardcode.boostytv.core.domain.auth.SocialCode
import ru.ardcode.boostytv.core.domain.auth.SocialProvider
import ru.ardcode.boostytv.core.model.Session

/** A TV on the home network whose sign-in screen is open. */
data class WaitingTv(val host: String, val port: Int) {
    /** The same text the TV shows, so two TVs can be told apart. */
    val address: String get() = "$host:$port"
}

sealed interface TvSearchResult {
    data class Found(val tvs: List<WaitingTv>) : TvSearchResult

    /** The phone itself is not on a home network. */
    data object NoNetwork : TvSearchResult
}

/** The phone's side of [PairingService]. Works with every TV that shows the QR code. */
interface TvConnection {
    /** Looks through the phone's own network once. */
    suspend fun find(): TvSearchResult

    /** Whether the TV at this address is waiting. An address outside the home network is refused. */
    suspend fun check(host: String, port: Int): WaitingTv?

    /**
     * Lets [tv] finish signing in, so its session never crosses the network.
     * For Google only: earlier TV versions take any code for Google's.
     * @throws TvConnectionException with a user-facing message.
     */
    suspend fun sendCode(tv: WaitingTv, code: SocialCode)

    /**
     * Hands over a finished sign-in, sealed the way the browser bookmark does it.
     * @throws TvConnectionException with a user-facing message.
     */
    suspend fun sendSession(tv: WaitingTv, session: Session)
}

/** Only a safe, user-facing message; never include the code. */
class TvConnectionException(message: String) : Exception(message)

/** Sign-in in the phone's browser that ends in this app instead of a page to copy from. */
interface BrowserSignIn {
    /**
     * Starts waiting and returns the address to open in the browser. A new
     * call replaces the previous attempt. [onResult] runs once, off the main thread.
     */
    suspend fun start(provider: SocialProvider, onResult: (Result) -> Unit): String

    fun stop()

    sealed interface Result {
        data class Code(val code: SocialCode) : Result
        data object Cancelled : Result
        data class Failed(val error: String) : Result
    }
}
