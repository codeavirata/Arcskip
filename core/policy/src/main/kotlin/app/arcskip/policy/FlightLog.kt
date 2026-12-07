package app.arcskip.policy

/** What ended a run, for the Run Report and the Flight Log. */
enum class DeathCause(val label: String) {
    RING("Ring collapsed"), DRIFT("Drifted away"), ROCK("Asteroid or rotor"), BELT("Asteroid belt"), HOLE("Black hole"), PIRATE("Pirates"), CAP("Time cap")
}

/**
 * The Pro player's lifetime Flight Log: how they throw and what ends their runs. Plain counters, so it is a few bytes and survives any
 * update. [sweet] counts releases inside the Sweet Spot arc out of all [releases].
 */
class FlightLog(
    val runs: Int = 0,
    val catches: Long = 0,
    val releases: Long = 0,
    val sweet: Long = 0,
    val bestStreak: Int = 0,
    val bestSector: Int = 0,
    val lost: Map<DeathCause, Int> = emptyMap(),
) {
    /** Share of throws that were inside the arc, 0 to 100. */
    val sweetPct: Int get() = if (releases <= 0) 0 else (sweet * 100 / releases).toInt()

    fun lostTo(c: DeathCause): Int = lost[c] ?: 0

    /** The cause that ended the most runs, or null before the first run. */
    fun topCause(): DeathCause? = lost.entries.filter { it.value > 0 }.maxWithOrNull(compareBy<Map.Entry<DeathCause, Int>> { it.value }.thenBy { -it.key.ordinal })?.key

    /** One finished run. Counters only ever grow; a negative or absurd input is clamped, so a bug upstream cannot poison the log. */
    fun add(sector: Int, catches: Int, streak: Int, releases: Int, sweet: Int, cause: DeathCause): FlightLog {
        val rel = releases.coerceIn(0, 100_000)
        return FlightLog(
            runs = (runs + 1).coerceAtMost(1_000_000),
            catches = this.catches + catches.coerceIn(0, 100_000),
            releases = this.releases + rel,
            sweet = this.sweet + sweet.coerceIn(0, rel),
            bestStreak = maxOf(bestStreak, streak.coerceIn(0, 100_000)),
            bestSector = maxOf(bestSector, sector.coerceIn(0, 50)),
            lost = lost + (cause to (lostTo(cause) + 1)),
        )
    }
}

object FlightLogCodec {
    fun encode(f: FlightLog): String =
        "1;" + f.runs + ";" + f.catches + ";" + f.releases + ";" + f.sweet + ";" + f.bestStreak + ";" + f.bestSector + ";" +
            DeathCause.values().filter { f.lostTo(it) > 0 }.joinToString(",") { it.name + ":" + f.lostTo(it) }

    /** Anything unreadable gives an empty log, never a crash. */
    fun decode(text: String?): FlightLog {
        if (text.isNullOrEmpty()) return FlightLog()
        val p = text.split(';')
        if (p.size < 8 || p[0] != "1") return FlightLog()
        return try {
            val lost = HashMap<DeathCause, Int>()
            for (e in p[7].split(',').filter { it.isNotEmpty() }) {
                val i = e.indexOf(':')
                if (i > 0) lost[DeathCause.valueOf(e.substring(0, i))] = e.substring(i + 1).toInt().coerceAtLeast(0)
            }
            FlightLog(p[1].toInt().coerceAtLeast(0), p[2].toLong().coerceAtLeast(0), p[3].toLong().coerceAtLeast(0), p[4].toLong().coerceAtLeast(0), p[5].toInt().coerceAtLeast(0), p[6].toInt().coerceIn(0, 50), lost)
        } catch (e: Exception) {
            FlightLog()
        }
    }
}
