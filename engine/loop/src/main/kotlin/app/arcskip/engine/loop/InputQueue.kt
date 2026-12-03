package app.arcskip.engine.loop

import java.util.concurrent.atomic.AtomicInteger

/** What the UI thread asks the game thread to do. Plain ints so they travel through [InputQueue] without allocating. */
object Command {
    /** A tap for player 0 (the only player in solo play, P1 in Split-Orbit). */
    const val TAP_P1 = 0
    const val TAP_P2 = 1
    const val PAUSE = 2
    const val MODE_TOGGLE = 3

    /** Leave the menu (or restart a run in progress, or retry after a death) with a fresh run. */
    const val START = 4

    /** Abandon the run, if any, and go back to the menu. */
    const val MENU = 5

    /** The player took the revive offer (the ad was watched): continue the held run. */
    const val REVIVE = 6

    /** The player declined or ran out of time on the revive offer: record the run as it ended. */
    const val DECLINE_REVIVE = 7
}

/**
 * Single-producer, single-consumer ring of ints: the UI thread offers, the game thread polls. Lock-free and
 * allocation-free. It exists so every state change (taps, pause, mode switch) is applied on the game thread, in
 * order, at a frame boundary, and the state machines there need no locks.
 */
class InputQueue(capacityPow2: Int = 64) {
    private val cap = capacityPow2
    private val mask = capacityPow2 - 1
    private val buf = IntArray(capacityPow2)
    private val head = AtomicInteger(0) // next slot to read; written by the consumer only
    private val tail = AtomicInteger(0) // next slot to write; written by the producer only

    init {
        require(capacityPow2 > 0 && capacityPow2 and (capacityPow2 - 1) == 0) { "capacity must be a power of two" }
    }

    /** Returns false (and drops the value) when full. A full queue means the game thread stalled; losing a tap is fine. */
    fun offer(v: Int): Boolean {
        val t = tail.get()
        if (t - head.get() >= cap) return false
        buf[t and mask] = v
        tail.set(t + 1) // release: the slot is written before the new tail is visible
        return true
    }

    /** The oldest value, or [EMPTY]. */
    fun poll(): Int {
        val h = head.get()
        if (h == tail.get()) return EMPTY
        val v = buf[h and mask]
        head.set(h + 1)
        return v
    }

    companion object {
        const val EMPTY = Int.MIN_VALUE
    }
}
