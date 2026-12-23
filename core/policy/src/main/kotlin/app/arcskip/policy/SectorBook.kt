package app.arcskip.policy

/**
 * The Sectors meta game: which medals the player holds on each of the 50 sectors, and which worlds are open. Pure logic over the sector start
 * scores ([from], the sim's tier table passed in as plain numbers so this module still cannot see the sim).
 *
 * Medals, per sector: 1 BRONZE = reached it (a run that used a continue counts), 2 SILVER = reached it in a run with no continue, 3 GOLD =
 * cleared it (got into the next sector, or 400 points past the last one) in a run with no continue.
 *
 * Worlds are groups of [PER_WORLD] sectors. World 1 is always open; every other world has a gate, and a run only earns medals in the worlds
 * that are open when it ends (the gates are about credit, not about what can be played: the game itself is never locked).
 *   World 2: SILVER on sector 10.   World 3: a Daily Seed streak of 3 days.   World 4: SILVER on all of world 2.   World 5: GOLD on 5 sectors of world 3.
 */
class SectorBook(private val from: IntArray) {
    val sectors: Int get() = from.size
    val worlds: Int get() = (from.size + PER_WORLD - 1) / PER_WORLD

    /** Index (0 based) of the deepest sector a score reaches. */
    fun sectorOf(score: Int): Int {
        var k = 0
        for (i in from.indices) if (score >= from[i]) k = i
        return k
    }

    /** The score that counts as clearing sector [k]. */
    fun clearAt(k: Int): Int = if (k + 1 < from.size) from[k + 1] else from[k] + LAST_SPAN

    fun worldOf(sector: Int): Int = sector / PER_WORLD

    /** The medals a single run is worth, before the gates are applied. */
    fun medalsFor(score: Int, clean: Boolean): IntArray {
        val m = IntArray(from.size)
        if (score <= 0) return m
        val top = sectorOf(score)
        for (k in 0..top) m[k] = if (!clean) BRONZE else if (score >= clearAt(k)) GOLD else SILVER
        return m
    }

    /** [old] with the run's medals added, only in worlds that are open (judged on the medals as they stand while the worlds are walked in order). */
    fun apply(old: IntArray, score: Int, clean: Boolean, dailyStreak: Int): IntArray {
        val run = medalsFor(score, clean)
        val out = fit(old)
        for (w in 0 until worlds) {
            if (!isOpen(w, out, dailyStreak)) break
            for (k in w * PER_WORLD until minOf(from.size, (w + 1) * PER_WORLD)) out[k] = maxOf(out[k], run[k])
        }
        return out
    }

    fun isOpen(world: Int, m: IntArray, dailyStreak: Int): Boolean {
        if (world <= 0) return true
        val (have, need) = gate(world, fit(m), dailyStreak)
        return have >= need
    }

    /** Progress towards opening [world]: (have, need). */
    fun gate(world: Int, m: IntArray, dailyStreak: Int): Pair<Int, Int> = when (world) {
        1 -> (if (get(m, 9) >= SILVER) 1 else 0) to 1
        2 -> dailyStreak.coerceAtMost(3) to 3
        3 -> (10 until 20).count { get(m, it) >= SILVER } to 10
        4 -> (20 until 30).count { get(m, it) >= GOLD }.coerceAtMost(5) to 5
        else -> 1 to 1
    }

    /** What the gate asks for, in words. */
    fun gateText(world: Int): String = when (world) {
        1 -> "Silver on Sector 10: reach it without a continue"
        2 -> "A Daily Seed streak of 3 days"
        3 -> "Silver on every sector of World 2"
        4 -> "Gold on 5 sectors of World 3: clear them without a continue"
        else -> ""
    }

    fun best(m: IntArray): Int { var b = 0; for (i in m.indices) if (m[i] > 0) b = i + 1; return b }

    fun encode(m: IntArray): String = m.joinToString("") { it.coerceIn(0, 3).toString() }

    fun decode(text: String?): IntArray {
        val m = IntArray(from.size)
        if (text != null) for (i in 0 until minOf(text.length, m.size)) m[i] = (text[i] - '0').coerceIn(0, 3)
        return m
    }

    private fun get(m: IntArray, k: Int): Int = if (k in m.indices) m[k] else 0
    private fun fit(m: IntArray): IntArray = if (m.size == from.size) m.copyOf() else IntArray(from.size).also { for (i in 0 until minOf(m.size, it.size)) it[i] = m[i] }

    companion object {
        const val PER_WORLD = 10
        const val LAST_SPAN = 400
        const val NONE = 0
        const val BRONZE = 1
        const val SILVER = 2
        const val GOLD = 3
    }
}

/**
 * The free Rubies the sector medals pay: [GOLD_IN_WORLD] for the first gold medal in each world, [WORLD_DONE] when every sector of a world
 * holds silver or better. Each is a ledger event id, so a second look at the same medals pays nothing. Pure: it only compares two medal sets.
 */
object RubyRewards {
    /** (event id, rubies) newly earned going from [before] to [after]. */
    fun forMedals(book: SectorBook, before: IntArray, after: IntArray): List<Pair<String, Long>> {
        val out = ArrayList<Pair<String, Long>>()
        for (w in 0 until book.worlds) {
            val lo = w * SectorBook.PER_WORLD
            val hi = minOf(book.sectors, lo + SectorBook.PER_WORLD)
            fun at(m: IntArray, k: Int) = if (k < m.size) m[k] else 0
            val goldBefore = (lo until hi).any { at(before, it) >= SectorBook.GOLD }
            val goldAfter = (lo until hi).any { at(after, it) >= SectorBook.GOLD }
            if (!goldBefore && goldAfter) out.add("gold:w$w" to Economy.RUBIES_GOLD_IN_WORLD)
            val doneBefore = (lo until hi).all { at(before, it) >= SectorBook.SILVER }
            val doneAfter = (lo until hi).all { at(after, it) >= SectorBook.SILVER }
            if (!doneBefore && doneAfter) out.add("world:w$w" to Economy.RUBIES_WORLD_DONE)
        }
        return out
    }

    /**
     * 3 Rubies for each full week of the Daily Seed streak (7, 14, 21 days ...). Null when [streakDays] is not a multiple of 7. The event carries
     * [today] (days since 1970), so a player who lost a streak is paid again for the weeks of the next one, and once only for each day.
     */
    fun forDailyStreak(streakDays: Int, today: Long): Pair<String, Long>? =
        if (streakDays >= 7 && streakDays % 7 == 0) ("streak:d$streakDays:$today" to Economy.RUBIES_DAILY_STREAK) else null
}
