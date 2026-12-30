package dev.fonebrew.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Whether Android still lets Fonebrew work out of sight. Since Android 15 an app gets about six hours of
 * that a day, and is closed if it doesn't stop by itself when they are over. Opening the app starts them
 * afresh. So when Android says the time is up, work stops at the next place where nothing is half done,
 * a notification says so, and it goes on when the app is opened.
 */
class BackgroundTime {
    private val _usedUp = MutableStateFlow(false)
    val usedUp: StateFlow<Boolean> = _usedUp.asStateFlow()

    fun ranOut() { _usedUp.value = true }

    /** The app is on screen. True when work had been waiting for that. */
    fun startsAfresh(): Boolean = _usedUp.compareAndSet(expect = true, update = false)

    /** Returns at once unless the time is up, and then when the app is opened. */
    suspend fun whenAllowed() { _usedUp.first { !it } }
}

/**
 * Waits for the person. A question may stand all night, and holding the phone awake for it would use up the
 * time Android gives the work itself, so after [patience] this lets go, and takes hold again with the answer.
 */
suspend fun <T> lettingGo(hold: (Boolean) -> Unit, patience: Long = QUESTION_PATIENCE_MS, answer: suspend CoroutineScope.() -> T): T = coroutineScope {
    var let = false
    val soon = launch { delay(patience); let = true; hold(false) }
    val a = answer()
    soon.cancel()
    if (let) hold(true)
    a
}

const val QUESTION_PATIENCE_MS = 10 * 60_000L
