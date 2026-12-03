package app.arcskip.adaptive

/**
 * Decides whether the sim may be ticked, for everything that is not the player dying: a fold or window change
 * mid-flight, the app leaving the foreground, and the player's own pause. Every way back to RUNNING goes
 * through a 3-second countdown.
 *
 * It is a pure state machine on wall-clock time. The sim is simply not ticked while a countdown runs, so the
 * tick count, and therefore the replay, is untouched. Game thread only.
 */
class ResumeGate(
    private val countdownMs: Int = 3000,
    /** A single frame can advance the countdown by at most this much, so a stall cannot skip it. */
    private val maxStepMs: Int = 100,
) {
    enum class Phase { RUNNING, COUNTDOWN, PAUSED_USER, PAUSED_HOST }

    var phase: Phase = Phase.RUNNING
        private set

    private var remainingNs = 0L
    private var lastNs = -1L
    private var resumed = false

    val simMayRun: Boolean get() = phase == Phase.RUNNING

    /** The digit to show: 3, 2, 1, or 0 when no countdown is running. */
    val secondsLeft: Int get() = if (phase == Phase.COUNTDOWN) ((remainingNs + 999_999_999L) / 1_000_000_000L).toInt() else 0

    /** Fraction of the countdown still to go, for a ring or fade. */
    val fractionLeft: Float get() = if (phase == Phase.COUNTDOWN) remainingNs.toFloat() / (countdownMs * 1_000_000L).toFloat() else 0f

    /** A new plan was swapped in. Only a significant change during a live run pauses. */
    fun onLayoutChanged(significant: Boolean, runInProgress: Boolean) {
        if (!significant || !runInProgress) return
        if (phase == Phase.RUNNING || phase == Phase.COUNTDOWN) startCountdown()
    }

    /** The app lost the screen (onPause, surface destroyed). */
    fun onHostStopped(runInProgress: Boolean) {
        if (runInProgress && (phase == Phase.RUNNING || phase == Phase.COUNTDOWN)) phase = Phase.PAUSED_HOST
    }

    fun onHostStarted() {
        if (phase == Phase.PAUSED_HOST) startCountdown()
    }

    fun userPause(runInProgress: Boolean) {
        if (runInProgress && (phase == Phase.RUNNING || phase == Phase.COUNTDOWN)) phase = Phase.PAUSED_USER
    }

    fun userResume() {
        if (phase == Phase.PAUSED_USER) startCountdown()
    }

    /** A new run starts: nothing carries over. */
    fun reset() {
        phase = Phase.RUNNING
        lastNs = -1L
        remainingNs = 0L
        resumed = false
    }

    /** Call once per rendered frame with the frame's time. */
    fun onFrame(nowNs: Long) {
        if (phase != Phase.COUNTDOWN) {
            lastNs = -1L
            return
        }
        if (lastNs < 0L) {
            lastNs = nowNs
            return
        }
        var dt = nowNs - lastNs
        lastNs = nowNs
        if (dt < 0L) dt = 0L
        val cap = maxStepMs * 1_000_000L
        if (dt > cap) dt = cap
        remainingNs -= dt
        if (remainingNs <= 0L) {
            remainingNs = 0L
            phase = Phase.RUNNING
            lastNs = -1L
            resumed = true
        }
    }

    /** True once after a countdown finished: the caller restarts the fixed-step clock and clears input. */
    fun consumeResumed(): Boolean {
        val r = resumed
        resumed = false
        return r
    }

    private fun startCountdown() {
        phase = Phase.COUNTDOWN
        remainingNs = countdownMs * 1_000_000L
        lastNs = -1L
    }
}
