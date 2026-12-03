package app.arcskip.backend.boards

import app.arcskip.testkit.Harness
import app.arcskip.wire.PgsScore
import app.arcskip.wire.RankedRun
import app.arcskip.wire.ReceiptTag
import java.time.LocalDate
import java.time.ZoneOffset

fun main(): Unit = kotlin.system.exitProcess(BoardsBackendTests.run())

object BoardsBackendTests {
    private val h = Harness("boards backend tests")
    private val secret = ByteArray(32) { (it * 3 + 7).toByte() }

    private fun sec(y: Int, m: Int, d: Int, hh: Int = 0, mm: Int = 0, ss: Int = 0): Long = LocalDate.of(y, m, d).atStartOfDay(ZoneOffset.UTC).toEpochSecond() + hh * 3600L + mm * 60L + ss
    private fun dayId(y: Int, m: Int, d: Int) = "D%04d%02d%02d".format(y, m, d)

    private fun run(
        p: String, seed: String, score: Int, streak: Int = 0, t: Long, mode: String = "DAILY", shadow: Boolean = false, banned: Boolean = false, planet: Int = 0, id: String = "r-$p-$score-$t",
    ) = RankedRun(p, id, mode, seed, score, streak, t, shadow, banned, planet)

    // week 2026-W49 starts Monday 2026-11-30
    private val W49 = "2026-W49"
    private val monday = sec(2026, 11, 30)

    init {
        h.test("packing: score, then streak, then earlier time; fields round-trip; everything fits below 2^53") {
            val a = Packing.window(100, 3, 500)
            h.check(Packing.window(101, 0, 80_000) > a, "a higher score wins over everything")
            h.check(Packing.window(100, 4, 80_000) > a, "same score: a longer streak wins")
            h.check(Packing.window(100, 3, 499) > a, "same score and streak: the earlier time wins")
            h.check(Packing.window(100, 3, 501) < a, "later loses")
            h.eq(Packing.windowScore(a), 100, "score"); h.eq(Packing.windowStreak(a), 3, "streak"); h.eq(Packing.windowSecondsSinceOpen(a), 500L, "time")
            val top = Packing.window(Packing.MAX_SCORE_W, Packing.MAX_STREAK, 0)
            h.check(top < (1L shl 53) && top > 0, "25 + 8 + 20 bits fit a double exactly ($top)")
            h.eq(Packing.windowScore(Packing.window(Int.MAX_VALUE, 1, 1)), Packing.MAX_SCORE_W, "score clamps")
            h.eq(Packing.windowStreak(Packing.window(1, 999, 1)), 255, "streak clamps to 8 bits")
            h.eq(Packing.windowSecondsSinceOpen(Packing.window(1, 1, 604_800)), 604_800L, "a full week fits 20 bits")
            h.eq(Packing.windowSecondsSinceOpen(Packing.window(1, 1, -5)), 0L, "negative time clamps")
            h.eq(Packing.window(-4, -1, 3), Packing.window(0, 0, 3), "negatives clamp")
            h.eq(Packing.ALLTIME_EPOCH_SEC, sec(2026, 1, 1), "all-time epoch is 2026-01-01 UTC")
            val t = sec(2026, 12, 2, 12)
            val b = Packing.allTime(250, 7, t)
            h.eq(Packing.allTimeScore(b), 250, "all-time score"); h.eq(Packing.allTimeStreak(b), 7, "all-time streak"); h.eq(Packing.allTimeUtcSec(b), t, "all-time time")
            h.check(Packing.allTime(250, 7, t - 1) > b, "earlier wins on the all-time board too")
            h.check(Packing.allTime(251, 0, t + 1_000_000) > b, "score first")
            h.eq(Packing.allTimeScore(Packing.allTime(1_000_000, 0, t)), 65_535, "16-bit score clamps")
            h.check(Packing.allTime(Packing.MAX_SCORE_A, 255, Packing.ALLTIME_EPOCH_SEC) < (1L shl 53), "16 + 8 + 29 bits fit a double")
            h.check(Packing.allTime(1, 0, Packing.ALLTIME_EPOCH_SEC + (1L shl 29) + 5) > 0, "17 years later still packs")
        }

        h.test("in-memory redis behaves like the commands it stands in for") {
            var now = 100L
            val r = InMemoryRedis { now }
            r.zset("z", "a", 10); r.zset("z", "b", 10); r.zset("z", "c", 5); r.zset("z", "d", 20)
            h.eq(r.zrevrange("z", 0, -1).map { it.first }, listOf("d", "b", "a", "c"), "equal scores: higher member first, as Redis")
            h.eq(r.zrevrank("z", "b"), 1L, "rank"); h.eq(r.zrevrank("z", "zz"), null, "missing")
            h.eq(r.zrevrange("z", 1, 2).map { it.first }, listOf("b", "a"), "slice")
            h.eq(r.zrevrange("z", -2, -1).map { it.first }, listOf("a", "c"), "negative indices")
            h.eq(r.zrevrange("z", 9, 12), emptyList<Pair<String, Long>>(), "past the end")
            h.eq(r.zcountAbove("z", 10), 1L, "strictly above"); h.eq(r.zcard("z"), 4L, "card")
            h.check(!r.zaddGt("z", "a", 10) && !r.zaddGt("z", "a", 9), "GT refuses equal and lower")
            h.check(r.zaddGt("z", "a", 11) && r.zscore("z", "a") == 11L, "GT takes higher")
            h.check(r.zaddGt("z", "new", 1), "GT adds a new member")
            h.check(r.zrem("z", "new") && !r.zrem("z", "new"), "ZREM")
            var threw = false
            try { r.zset("z", "big", 1L shl 53) } catch (e: IllegalArgumentException) { threw = true }
            h.check(threw, "a score of 2^53 is refused")
            h.check(r.setNx("k", "1") && !r.setNx("k", "2") && r.get("k") == "1", "SET NX")
            h.eq(r.incr("n"), 1L, "incr"); h.eq(r.incr("n"), 2L, "incr again")
            r.hset("h", mapOf("a" to "1")); r.hset("h", mapOf("b" to "2"))
            h.eq(r.hgetall("h"), mapOf("a" to "1", "b" to "2"), "hash merge"); h.eq(r.hget("h", "a"), "1", "hget")
            h.check(r.sadd("s", "x") && !r.sadd("s", "x") && r.scard("s") == 1L && r.srem("s", "x") && r.scard("s") == 0L, "sets")
            r.expireAt("h", 150)
            h.eq(r.hget("h", "a"), "1", "alive before expiry"); now = 150
            h.eq(r.hgetall("h"), emptyMap<String, String>(), "gone at expiry")
        }

        h.test("daily board: rank, percentile, tie-breaks, higher-only updates, ghosts") {
            val r = InMemoryRedis(); val b = Boards(r)
            val d = dayId(2026, 12, 2); val t0 = sec(2026, 12, 2, 8)
            b.record(run("a", d, 100, 2, t0, planet = 11)); b.record(run("b", d, 100, 5, t0 + 50, planet = 12)); b.record(run("c", d, 100, 5, t0 + 20, planet = 13))
            b.record(run("e", d, 140, 0, t0 + 90, planet = 14)); b.record(run("f", d, 90, 9, t0 + 10, planet = 15))
            val order = b.top(Keys.daily(d), 10).map { it.second }
            h.eq(order, listOf("e", "c", "b", "a", "f"), "score, then streak, then earlier")
            h.eq(b.dailyStanding(d, "a")!!.rank, 4L, "rank of a"); h.eq(b.dailyStanding(d, "a")!!.total, 5L, "total")
            b.record(run("a", d, 95, 9, t0 + 200)); h.eq(b.dailyStanding(d, "a")!!.rank, 4L, "a worse later run changes nothing")
            h.eq(r.zscore(Keys.daily(d), "a"), Packing.window(100, 2, t0 - sec(2026, 12, 2)), "stored value is the best run")
            b.record(run("a", d, 100, 6, t0 + 300, planet = 11)); h.eq(b.dailyStanding(d, "a")!!.rank, 2L, "same score, longer streak moves above c and b")
            h.eq(b.dailyStanding(d, "nobody"), null, "unranked")
            // percentile: rank 34 of 1000 reads as 3.4%
            val s = Standing(34, 1000, 0, false); h.eq(s.topPermille, 34L, "3.4 percent"); h.eq(Standing(1, 1000, 0, false).topPermille, 1L, "top of a thousand")
            h.eq(Standing(1, 1, 0, false).topPermille, 1000L, "alone on the board is the whole board"); h.eq(Standing(1, 0, 0, false).topPermille, 1000L, "empty board")
            // ghost: end planet, kept for the best run only
            h.eq(r.hgetall(Keys.ghost(d, "e")), mapOf("planet" to "14", "score" to "140", "streak" to "0"), "ghost of e")
            b.record(run("e", d, 120, 0, t0 + 500, planet = 99)); h.eq(r.hget(Keys.ghost(d, "e"), "planet"), "14", "a worse run leaves the ghost alone")
            // rivals: the three just above, nearest first
            val rv = b.rivals(d, "f")
            h.eq(rv.map { it.score }, listOf(100, 100, 100), "scores of the three above")
            h.eq(rv.map { it.rank }, listOf(4L, 3L, 2L), "their ranks, nearest first")
            h.eq(rv.size, 3, "three rivals")
            h.eq(b.rivals(d, "e"), emptyList<Ghost>(), "nobody above the leader")
            h.eq(b.rivals(d, "c").size, 2, "only e and a are above c")
            h.eq(b.rivals(d, "ghosts-nobody"), emptyList<Ghost>(), "unranked player has no rivals")
            h.check(b.rivals(d, "f").all { it.endPlanet in 11..14 }, "planets from the ghost hashes")
            // board and ghost expire after the day plus the keep period
            var clock = sec(2026, 12, 2, 9)
            val r2 = InMemoryRedis { clock }
            Boards(r2).record(run("z", d, 5, 0, t0, planet = 3))
            h.eq(r2.zcard(Keys.daily(d)), 1L, "there while the day is live"); h.eq(r2.hget(Keys.ghost(d, "z"), "planet"), "3", "ghost too")
            clock = sec(2026, 12, 2) + 86_400 + 4 * 86_400 - 1; h.eq(r2.zcard(Keys.daily(d)), 1L, "still there a second before the keep period ends")
            clock += 1; h.eq(r2.zcard(Keys.daily(d)), 0L, "gone after the keep period"); h.eq(r2.hgetall(Keys.ghost(d, "z")), emptyMap<String, String>(), "ghost gone with it")
        }

        h.test("all-time and regional boards: both modes count, region needs a valid code, late uploads rank by the run's own time") {
            val r = InMemoryRedis()
            val b = Boards(r, { p -> when (p) { "in1", "in2" -> "in"; "bad" -> "IND"; else -> null } })
            val t = sec(2026, 12, 2, 8)
            b.record(run("in1", dayId(2026, 12, 2), 80, 1, t)); b.record(run("in2", "F2345ABCDEFGH", 80, 1, t - 10, mode = "FREE")); b.record(run("us1", "F2345ABCDEFGH", 70, 0, t, mode = "FREE")); b.record(run("bad", "F2345ABCDEFGH", 60, 0, t, mode = "FREE"))
            h.eq(b.top(Keys.ALL_TIME, 10).map { it.second }, listOf("in2", "in1", "us1", "bad"), "free and daily runs on one board, earlier first on a tie")
            h.eq(b.top(Keys.region("in"), 10).map { it.second }, listOf("in2", "in1"), "regional board")
            h.eq(r.zcard(Keys.region("ind"), ), 0L, "an invalid code makes no board"); h.eq(b.regionStanding("in", "us1"), null, "not in the region")
            h.eq(b.allTimeStanding("us1")!!.rank, 3L, "all-time rank")
            h.eq(r.zcard(Keys.daily("F2345ABCDEFGH")), 0L, "free runs have no daily board")
        }

        h.test("shadow runs: invisible to others, yet the owner sees where the score would rank; a ban removes and later restores everything") {
            val r = InMemoryRedis(); val b = Boards(r)
            val d = dayId(2026, 12, 2); val t = sec(2026, 12, 2, 8)
            b.record(run("a", d, 100, 0, t)); b.record(run("b", d, 80, 0, t)); b.record(run("c", d, 60, 0, t))
            b.record(run("q", d, 90, 0, t, shadow = true, planet = 7))
            h.eq(b.top(Keys.daily(d), 10).map { it.second }, listOf("a", "b", "c"), "the board does not show q")
            h.eq(b.dailyStanding(d, "b")!!.total, 3L, "nor counts q")
            val own = b.dailyStanding(d, "q")!!
            h.check(own.shadow && own.rank == 2L && own.total == 4L, "q sees rank 2 of 4 (${own.rank} of ${own.total})")
            h.eq(r.hgetall(Keys.ghost(d, "q")), emptyMap<String, String>(), "no ghost for a hidden run")
            h.eq(b.allTimeStanding("q")!!.shadow, true, "all-time view is private too")
            h.eq(b.rivals(d, "q").map { it.score }, listOf(100), "q's score of 90 would sit below a (100) and above b (80): one rival")
            // a ban takes b off everything and drops the ghost
            b.record(run("b", d, 70, 0, t + 5, banned = true, shadow = true))
            h.eq(b.top(Keys.daily(d), 10).map { it.second }, listOf("a", "c"), "b is off the daily board")
            h.check(b.top(Keys.ALL_TIME, 10).none { it.second == "b" }, "and the all-time board")
            h.eq(r.hgetall(Keys.ghost(d, "b")), emptyMap<String, String>(), "ghost removed")
            h.eq(b.dailyStanding(d, "b")!!.shadow, true, "b still has a private view")
            h.eq(b.dailyStanding(d, "b")!!.rank, 2L, "b's best (80) would rank second")
            h.eq(b.dailyStanding(d, "c")!!.rank, 2L, "everyone else moved up")
            // lifted: the next clean run restores b's earlier bests
            b.record(run("b", d, 10, 0, t + 900))
            h.eq(b.top(Keys.daily(d), 10).map { it.second }, listOf("a", "b", "c"), "b is back with the 80")
            h.eq(b.dailyStanding(d, "b")!!.shadow, false, "public again")
            // hiding twice or restoring twice is harmless
            b.hide("nobody"); b.restore("nobody")
        }

        h.test("iso weeks: 2026-W49 starts on Monday 30 November; a year can have 53 weeks; impossible ids are refused") {
            h.eq(WeekIds.ofUtcSec(sec(2026, 12, 2, 12)), "2026-W49", "the week of the doc's example")
            h.eq(WeekIds.ofUtcSec(monday), W49, "Monday 00:00:00 opens it"); h.eq(WeekIds.ofUtcSec(monday - 1), "2026-W48", "one second earlier is the previous week")
            h.eq(WeekIds.ofUtcSec(monday + 7 * 86_400 - 1), W49, "Sunday 23:59:59 is still in it"); h.eq(WeekIds.ofUtcSec(monday + 7 * 86_400), "2026-W50", "next Monday")
            h.eq(WeekIds.of(LocalDate.of(2027, 1, 1)), "2026-W53", "1 January 2027 belongs to week 53 of 2026")
            h.eq(WeekIds.of(LocalDate.of(2024, 12, 30)), "2025-W01", "30 December 2024 belongs to week 1 of 2025")
            h.eq(WeekIds.startUtcSec(W49), monday, "start"); h.eq(WeekIds.endUtcSec(W49), monday + 7 * 86_400, "end")
            h.eq(WeekIds.startUtcSec("2026-W53"), sec(2026, 12, 28), "week 53 starts 28 December")
            h.eq(WeekIds.startUtcSec("2027-W53"), null, "2027 has 52 weeks"); h.eq(WeekIds.startUtcSec("2026-W00"), null, "week 0"); h.eq(WeekIds.startUtcSec("nonsense"), null, "garbage")
        }

        h.test("movement rule: k = min(5, n/6), no demotion from Asteroid, no promotion from Singularity, hidden members never promote") {
            fun pod(n: Int, shadowFrom: Int = n) = (1..n).map { Member("p$it", it > shadowFrom) }
            fun ups(m: List<Movement>) = m.count { it.to.level > it.from.level }
            fun downs(m: List<Movement>) = m.count { it.to.level < it.from.level }
            for ((n, k) in listOf(0 to 0, 5 to 0, 6 to 1, 11 to 1, 12 to 2, 17 to 2, 18 to 3, 24 to 4, 29 to 4, 30 to 5, 40 to 5)) {
                h.eq(LeagueRules.quota(n), k, "quota for $n")
                val m = LeagueRules.move(Division.PLANETARY, pod(n))
                h.check(ups(m) == k && downs(m) == k, "n=$n: $k up and $k down (got ${ups(m)}/${downs(m)})")
            }
            val m = LeagueRules.move(Division.PLANETARY, pod(30))
            h.eq(m.take(5).map { it.to }, List(5) { Division.SOLAR }, "top five promoted"); h.eq(m.drop(25).map { it.to }, List(5) { Division.LUNAR }, "bottom five demoted")
            h.eq(m[5].to, Division.PLANETARY, "sixth stays"); h.eq(m[24].to, Division.PLANETARY, "25th stays"); h.eq(m[0].rank, 1, "ranks are 1-based")
            val a = LeagueRules.move(Division.ASTEROID, pod(30))
            h.eq(downs(a), 0, "Asteroid has no demotion"); h.eq(ups(a), 5, "but promotes")
            val s = LeagueRules.move(Division.SINGULARITY, pod(30))
            h.eq(ups(s), 0, "Singularity has no promotion"); h.eq(s.count { it.badge }, 5, "its top five earn the badge"); h.eq(downs(s), 5, "and the bottom five drop")
            h.eq(LeagueRules.move(Division.SOLAR, pod(30)).count { it.badge }, 0, "no badge elsewhere")
            val hid = LeagueRules.move(Division.SOLAR, listOf(Member("a", false), Member("b", true), Member("c", true)) + (4..12).map { Member("p$it", true) })
            h.eq(hid.filter { it.to.level > it.from.level }.map { it.playerId }, listOf("a"), "only the public member takes a promotion slot")
            h.eq(hid.takeLast(2).map { it.to }, List(2) { Division.PLANETARY }, "hidden members at the bottom are demoted")
            h.eq(Division.ASTEROID.down(), Division.ASTEROID, "floor"); h.eq(Division.SINGULARITY.up(), Division.SINGULARITY, "ceiling")
            h.eq(Division.values().map { it.label }, listOf("Asteroid", "Lunar", "Planetary", "Solar", "Nebula", "Supernova", "Singularity"), "division names")
        }

        h.test("league: placement is lazy and by division; a day counts its best run, the week its best five days; ties break by streak then time") {
            val r = InMemoryRedis(); val lg = League(r)
            val mon = dayId(2026, 11, 30); val tue = dayId(2026, 12, 1); val wed = dayId(2026, 12, 2)
            h.check(lg.onDailyRun(run("a", mon, 50, 1, monday + 3600)), "counts")
            h.eq(lg.podOf(W49, "a"), "1-1", "a new player starts in Asteroid")
            h.eq(lg.podOf(W49, "b"), null, "not placed until a run")
            lg.onDailyRun(run("a", mon, 80, 2, monday + 7200)); lg.onDailyRun(run("a", mon, 60, 9, monday + 9000))
            h.eq(r.zscore(Keys.league(W49, "1-1"), "a"), Packing.window(80, 9, 7200), "one day: best score 80, best streak 9 across runs, reached at 7200 s")
            lg.onDailyRun(run("a", tue, 40, 0, monday + 90_000))
            h.eq(Packing.windowScore(r.zscore(Keys.league(W49, "1-1"), "a")!!), 120, "two days add up")
            // best 5 of 7
            val days = (0..6).map { dayId(2026, 11, 30 + it).let { id -> if (it < 1) id else dayId(2026, 12, it) } }
            val scores = intArrayOf(10, 20, 30, 40, 50, 60, 70)
            for (i in 0..6) lg.onDailyRun(run("c", days[i], scores[i], i, monday + i * 86_400L + 100))
            h.eq(Packing.windowScore(r.zscore(Keys.league(W49, "1-1"), "c")!!), 70 + 60 + 50 + 40 + 30, "the best five of seven days")
            h.eq(Packing.windowStreak(r.zscore(Keys.league(W49, "1-1"), "c")!!), 6, "best streak of the week")
            // when the total last grew: a low run after the peak does not move the time
            val before = r.zscore(Keys.league(W49, "1-1"), "c")!!
            lg.onDailyRun(run("c", days[6], 5, 0, monday + 6 * 86_400L + 500)); h.eq(r.zscore(Keys.league(W49, "1-1"), "c"), before, "a lower run changes nothing")
            // equal totals: streak, then earlier
            lg.onDailyRun(run("d", wed, 100, 4, monday + 5000)); lg.onDailyRun(run("e", wed, 100, 4, monday + 4000)); lg.onDailyRun(run("f", wed, 100, 7, monday + 6000))
            val order = r.zrevrange(Keys.league(W49, "1-1"), 0, -1).map { it.first }
            h.eq(order.indexOf("f") < order.indexOf("e") && order.indexOf("e") < order.indexOf("d"), true, "f (streak 7) above e (earlier) above d")
            h.eq(lg.standing(W49, "f")!!.rank, order.indexOf("f") + 1L, "standing agrees")
            h.eq(lg.standing(W49, "f")!!.total, 5L, "five members in the pod")
        }

        h.test("league: what does not count — free runs, quarantined runs, other weeks, the last minute, a settled week") {
            val r = InMemoryRedis(); val lg = League(r)
            val wed = dayId(2026, 12, 2)
            h.check(!lg.onDailyRun(run("x", "F2345ABCDEFGH", 50, 0, monday + 100, mode = "FREE")), "free play")
            h.check(!lg.onDailyRun(run("x", wed, 50, 0, monday + 100, shadow = true)), "a quarantined run")
            h.eq(lg.podOf(W49, "x"), null, "neither placed the player")
            h.check(!lg.onDailyRun(run("x", dayId(2026, 11, 29), 50, 0, monday + 100)), "a Sunday seed from last week uploaded this week")
            h.check(!lg.onDailyRun(run("x", "Dxxxxxxxx", 50, 0, monday + 100)), "garbage seed")
            val end = monday + 7 * 86_400
            h.check(lg.onDailyRun(run("x", dayId(2026, 12, 6), 50, 0, end - 61)), "one second before 23:59:00 counts")
            h.check(!lg.onDailyRun(run("y", dayId(2026, 12, 6), 50, 0, end - 60)), "23:59:00 is closed")
            h.check(!lg.onDailyRun(run("y", dayId(2026, 12, 6), 50, 0, end + 100)), "next week")
            // a banned player is placed and scored, but out of sight
            h.check(lg.onDailyRun(run("bn", wed, 500, 0, monday + 100, shadow = true, banned = true)), "a banned player's run is recorded")
            val pod = lg.podOf(W49, "bn")!!
            h.eq(r.zcard(Keys.league(W49, pod)), 1L, "only x is visible"); h.eq(r.zscore(Keys.leagueShadow(W49, pod), "bn") != null, true, "bn sits in the hidden table")
            val st = lg.standing(W49, "bn")!!
            h.check(st.shadow && st.rank == 1L, "bn sees itself at rank 1 (its score is higher), privately")
            lg.settle(W49, end)
            h.check(lg.settled(W49), "settled")
            h.check(!lg.onDailyRun(run("late", dayId(2026, 12, 6), 50, 0, end - 100)), "a settled week takes no more runs")
        }

        h.test("league pods: 30 members, then a new pod; a pod also closes 36 hours after it opened; divisions never mix") {
            val r = InMemoryRedis(); val lg = League(r)
            val d = dayId(2026, 11, 30)
            for (i in 1..30) lg.onDailyRun(run("p$i", d, i, 0, monday + 100 + i))
            h.eq((1..30).map { lg.podOf(W49, "p$it") }.toSet(), setOf("1-1"), "first thirty share a pod")
            lg.onDailyRun(run("p31", d, 31, 0, monday + 200))
            h.eq(lg.podOf(W49, "p31"), "1-2", "the thirty-first opens the next pod")
            h.eq(r.scard("league:members:$W49:1-1"), 30L, "full pod stays at 30")
            // 36 hours
            val r2 = InMemoryRedis(); val l2 = League(r2)
            l2.onDailyRun(run("a", d, 5, 0, monday + 100))
            l2.onDailyRun(run("b", dayId(2026, 12, 1), 5, 0, monday + 100 + 36 * 3600 - 1)); h.eq(l2.podOf(W49, "b"), "1-1", "just inside 36 hours")
            l2.onDailyRun(run("c", dayId(2026, 12, 1), 5, 0, monday + 100 + 36 * 3600)); h.eq(l2.podOf(W49, "c"), "1-2", "exactly 36 hours later opens a new pod")
            l2.onDailyRun(run("d", dayId(2026, 12, 1), 5, 0, monday + 100 + 37 * 3600)); h.eq(l2.podOf(W49, "d"), "1-2", "and it keeps filling")
            // divisions
            r2.set("league:division:z", "4"); l2.onDailyRun(run("z", d, 5, 0, monday + 500)); h.eq(l2.podOf(W49, "z"), "4-1", "a Solar player gets a Solar pod")
            h.eq(r2.hget("league:pod:$W49:4-1", "division"), "4", "pod records its division")
        }

        h.test("settlement: movement is applied once, from the pod's division, and a crash half way is repaired by running again") {
            val r = InMemoryRedis(); val lg = League(r)
            val d = dayId(2026, 11, 30)
            for (i in 1..30) lg.onDailyRun(run("p%02d".format(i), d, i * 10, 0, monday + 100 + i))
            val end = monday + 7 * 86_400
            h.eq(lg.settle(W49, end - 31), null, "too early: 23:59:29")
            val s = lg.settle(W49, end - 30)!!
            h.eq(s.pods.size, 1, "one pod"); val pod = s.pods[0]
            h.eq(pod.size, 30, "size"); h.eq(pod.k, 5, "k")
            h.eq(pod.movements.take(5).map { it.playerId }, (30 downTo 26).map { "p%02d".format(it) }, "the five best")
            h.check(pod.movements.take(5).all { it.to == Division.LUNAR }, "promoted to Lunar")
            h.check(pod.movements.drop(5).all { it.to == Division.ASTEROID }, "Asteroid players below the line stay (no demotion)")
            h.eq(r.get("league:division:p30"), "2", "stored division of the winner"); h.eq(r.get("league:division:p01"), "1", "stored division of the last")
            val again = lg.settle(W49, end + 500)!!
            h.eq(again.pods[0].movements.map { it.to }, pod.movements.map { it.to }, "second call returns the same result")
            h.eq(r.get("league:division:p30"), "2", "and the winner is not promoted twice")
            // crash: marker lost after divisions were already written
            r.del("league:settled:$W49")
            val repaired = lg.settle(W49, end + 900)!!
            h.eq(repaired.pods[0].movements.map { it.to }, pod.movements.map { it.to }, "recomputed from the pod's own division")
            h.eq(r.get("league:division:p30"), "2", "still Lunar, not Planetary")
            h.eq(lg.load(W49).pods[0].movements.size, 30, "stored result loads")
            // next week the winners meet in Lunar pods
            val next = dayId(2026, 12, 7)
            lg.onDailyRun(run("p30", next, 10, 0, end + 100))
            h.eq(lg.podOf("2026-W50", "p30"), "2-1", "promoted players join a Lunar pod")
            h.eq(lg.podOf("2026-W50", "p01"), null, "not placed until they play")
            lg.onDailyRun(run("p01", next, 10, 0, end + 200)); h.eq(lg.podOf("2026-W50", "p01"), "1-1", "Asteroid player in an Asteroid pod")
        }

        h.test("settlement edge cases: Singularity badges, undersized pods, hidden members last, silent members, unknown weeks") {
            val r = InMemoryRedis(); val lg = League(r)
            val d = dayId(2026, 11, 30); val end = monday + 7 * 86_400
            for (i in 1..30) r.set("league:division:s%02d".format(i), "7")
            for (i in 1..30) lg.onDailyRun(run("s%02d".format(i), d, i * 10, 0, monday + 100 + i))
            for (i in 1..11) lg.onDailyRun(run("u%02d".format(i), d, i * 10, 0, monday + 500 + i))
            for (i in 1..12) lg.onDailyRun(run("b%02d".format(i), d, 1000 + i, 0, monday + 700 + i, shadow = true, banned = true))
            val s = lg.settle(W49, end)!!
            val sing = s.pods.first { it.division == Division.SINGULARITY }
            h.eq(sing.movements.count { it.badge }, 5, "badges for the top five"); h.check(sing.movements.none { it.to.level > it.from.level }, "nobody promoted from Singularity")
            h.eq(sing.movements.takeLast(5).map { it.to }, List(5) { Division.SUPERNOVA }, "bottom five fall to Supernova")
            val small = s.pods.filter { it.division == Division.ASTEROID }
            h.eq(small.sumOf { it.size }, 23, "11 + 12 Asteroid players across pods")
            val pods = small.sortedBy { it.podId }
            h.eq(pods.map { it.size }, listOf(23), "one pod holds them all")
            val m = pods[0].movements
            h.eq(pods[0].k, 3, "23 members: k = 3")
            h.check(m.take(11).all { !r.zscore(Keys.leagueShadow(W49, pods[0].podId), it.playerId).let { z -> z != null } }, "public players come first")
            h.eq(m.take(3).map { it.playerId }, listOf("u11", "u10", "u09"), "the top three public players are promoted")
            h.check(m.take(3).all { it.to == Division.LUNAR }, "to Lunar")
            h.eq(m.drop(11).count { it.to.level > it.from.level }, 0, "hidden members never take a promotion slot")
            h.eq(m.takeLast(3).map { it.playerId }.all { it.startsWith("b") }, true, "the hidden ones sit at the bottom")
            h.eq(m.takeLast(3).count { it.to.level < it.from.level }, 0, "in Asteroid they cannot fall further")
            // a member placed but never scored ranks after everyone
            val r2 = InMemoryRedis(); val l2 = League(r2)
            l2.onDailyRun(run("a", d, 50, 0, monday + 100)); l2.ensurePod(W49, "ghosty", monday + 200)
            val out = l2.settle(W49, end)!!.pods[0]
            h.eq(out.movements.map { it.playerId }, listOf("a", "ghosty"), "silent member last")
            h.eq(League(InMemoryRedis()).settle("2026-W99", end), null, "unknown week")
            h.eq(League(InMemoryRedis()).settle(W49, end)!!.pods.size, 0, "an empty week settles to nothing")
        }

        h.test("play games audit: a clean entry needs a receipt this server issued for this player and this exact score") {
            fun tag(rid: Long, player: String, score: Int, streak: Int, exp: Long = 1_800_000_000L): String {
                val ridBytes = ByteArray(8) { k -> (rid shr (8 * k)).toByte() }
                return ReceiptTag.issue(secret, ridBytes, exp, PgsScore.pack(score, streak), player)
            }
            fun hex(v: Long) = (0 until 8).joinToString("") { k -> "%02x".format(((v shr (8 * k)) and 0xFF).toInt()) }
            val book = HashMap<String, ReceiptView>()
            book[hex(1)] = ReceiptView("alice", PgsScore.pack(120, 3), false)
            book[hex(2)] = ReceiptView("bob", PgsScore.pack(90, 1), true)
            book[hex(4)] = ReceiptView("dan", PgsScore.pack(77, 0), false)
            val look = ReceiptLookup { book[it] }
            fun e(p: String, sc: Int, st: Int, tg: String?, board: String = "all") = PgsEntry(board, p, PgsScore.pack(sc, st), tg)
            val entries = listOf(
                e("alice", 120, 3, tag(1, "alice", 120, 3)),                    // clean
                e("bob", 90, 1, tag(2, "bob", 90, 1)),                          // shadow receipt
                e("carol", 200, 0, null),                                       // no tag
                e("carol", 50, 0, "garbage"),                                   // not a receipt
                e("eve", 120, 3, tag(1, "alice", 120, 3)),                      // alice's receipt on eve
                e("alice", 999, 0, tag(1, "alice", 120, 3), "daily"),           // higher score than the receipt
                e("frank", 60, 0, tag(3, "frank", 60, 0)),                      // valid MAC, never issued here
                e("dan", 77, 0, tag(4, "dan", 77, 0)),                          // clean
            )
            val rep = PgsAudit.audit(entries, secret, look)
            h.eq(rep.hidePlayers, listOf("bob", "carol", "eve", "frank").let { it + "alice" }.sorted(), "players to hide (alice only for the inflated daily score)")
            h.eq(rep.reasonsFor("bob"), setOf(AuditReason.SHADOW_RECEIPT), "bob: shadow receipt")
            h.eq(rep.reasonsFor("carol"), setOf(AuditReason.NO_RECEIPT), "carol: no receipt")
            h.eq(rep.reasonsFor("eve"), setOf(AuditReason.BAD_RECEIPT), "eve: someone else's receipt")
            h.eq(rep.reasonsFor("alice"), setOf(AuditReason.BAD_RECEIPT), "alice: receipt for a lower score")
            h.eq(rep.reasonsFor("frank"), setOf(AuditReason.UNKNOWN_RECEIPT), "frank: not in the book")
            h.eq(rep.reasonsFor("dan"), emptySet<AuditReason>(), "dan is clean")
            h.eq(rep.findings.count { it.entry.playerId == "alice" }, 1, "the clean alice entry produced nothing")
            h.eq(rep.toCsv().lines().first(), "player_id,reasons", "csv header"); h.check(rep.toCsv().contains("bob,SHADOW_RECEIPT"), "csv row")
            val tampered = PgsAudit.audit(listOf(e("dan", 77, 0, tag(4, "dan", 77, 0))), secret) { ReceiptView("dan", PgsScore.pack(78, 0), false) }
            h.eq(tampered.reasonsFor("dan"), setOf(AuditReason.SCORE_MISMATCH), "a book entry that disagrees with the receipt")
            h.eq(PgsAudit.audit(emptyList(), secret, look).hidePlayers, emptyList<String>(), "nothing to audit")
            h.eq(PgsAudit.audit(entries, ByteArray(32) { 1 }, look).hidePlayers, listOf("alice", "bob", "carol", "dan", "eve", "frank"), "with the wrong secret even the clean entries fail")
        }
    }

    fun run() = h.run()
}
