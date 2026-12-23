package app.arcskip.ui

import app.arcskip.policy.RubyRewards
import app.arcskip.policy.SectorBook
import app.arcskip.sim.Tuning

/** Counts a finished run in the on-device record: runs, best score and streak, the Daily streak and the sector medals. */
object RunBook {
    /** Days since 1970, UTC. */
    fun today(): Long = System.currentTimeMillis() / 86_400_000L

    /** Records the run and returns the free Rubies it earned as (event id, amount). A practice Daily run counts for nothing but the streak and the number of runs. */
    fun record(store: UiStore, score: Int, streak: Int, daily: Boolean, practice: Boolean, continues: Int, book: SectorBook = SectorBook(Tuning.TIER_FROM)): List<Pair<String, Long>> {
        if (streak > store.bestStreak) store.bestStreak = streak
        store.runs = store.runs + 1
        if (!daily && score > store.best) store.best = score
        if (daily && practice) return emptyList()
        val today = today()
        if (daily) store.noteDailyRun(today)
        val before = book.decode(store.sectorMedals)
        val after = book.apply(before, score, continues == 0, store.dailyStreakOn(today))
        store.sectorMedals = book.encode(after)
        val rewards = ArrayList(RubyRewards.forMedals(book, before, after))
        if (daily) RubyRewards.forDailyStreak(store.dailyStreakOn(today), today)?.let { rewards.add(it) }
        return rewards
    }
}
