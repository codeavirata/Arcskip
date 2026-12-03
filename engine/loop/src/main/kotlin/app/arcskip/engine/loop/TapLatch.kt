package app.arcskip.engine.loop

import java.util.concurrent.atomic.AtomicBoolean

/**
 * One-slot input latch. The UI thread calls [press] from its touch handler; the game thread reads it with
 * [peek] at a tick boundary and calls [consume] only if the sim took the tap. Presses that arrive while a tap
 * is already waiting merge into it, so spamming cannot queue extra releases.
 */
class TapLatch {
    private val pending = AtomicBoolean(false)

    fun press() = pending.set(true)

    fun peek(): Boolean = pending.get()

    fun consume() = pending.set(false)

    /** Drop any waiting tap, for example when a new run starts so a stale press cannot fire at tick 0. */
    fun clear() = pending.set(false)
}
