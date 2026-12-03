package app.arcskip.engine.render

/** What the screens layered over the game need to know: which of four situations the game is in. */
object UiState {
    const val MENU = 0
    const val PLAYING = 1
    const val PAUSED = 2
    const val OVER = 3
}

/** Told on the UI thread when the situation changes. [outcome]: 0 solo or undecided, 1 P1 won, 2 P2 won, 3 draw. */
fun interface UiStateListener {
    fun onUiState(state: Int, score: Int, streak: Int, outcome: Int, score2: Int, duel: Boolean)
}
