package app.arcskip.engine.render

/**
 * What the sound (and anything else that only listens) is told, from the game thread, as the run unfolds. Every call must return at once and
 * allocate nothing: the renderer calls them from inside the frame.
 */
interface GameCues {
    fun runStarted()
    fun launched()
    fun locked(skip: Boolean, fever: Boolean)
    fun died()
    /** The score changed: the music layers follow it. */
    fun score(score: Int)
}
