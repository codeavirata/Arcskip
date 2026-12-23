package app.arcskip.boards

/**
 * A run that is over but waits on the Game Over card for the player's answer to the "continue" offer. It is not in any record yet, so it is
 * written down while it waits: if the app is closed there, the next start records it as it ended.
 */
class HeldRun(val run: SavedScore, /** The planet the run ended on, for the "BEST" marker. */ val endIdx: Int)

/** One line of facts and the replay under it. A text it cannot read gives null: the run is then lost, as it would have been without it. */
object HeldRunCodec {
    fun encode(h: HeldRun): String {
        val r = h.run
        return listOf("1", r.runId, r.mode, r.score, r.streak, r.ticks, r.sim, r.seed, r.revives, r.createdUtc, h.endIdx).joinToString("|") + "\n" + r.replay
    }

    fun decode(text: String?): HeldRun? {
        if (text == null) return null
        val nl = text.indexOf('\n')
        if (nl < 0) return null
        val f = text.substring(0, nl).split('|')
        if (f.size != 11 || f[0] != "1") return null
        return try {
            HeldRun(SavedScore(f[1], f[2], f[3].toInt(), f[4].toInt(), f[5].toInt(), f[6], f[7], f[8].toInt(), f[9].toLong(), text.substring(nl + 1)), f[10].toInt())
        } catch (e: NumberFormatException) {
            null
        }
    }
}
