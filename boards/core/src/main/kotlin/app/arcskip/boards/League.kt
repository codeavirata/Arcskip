package app.arcskip.boards

import app.arcskip.wire.Json

/** This week's weekly-league position as the server reports it (`GET /v1/league/standing`). [rank] and [total] are null until the player has a score this week. */
class LeagueStanding(val division: Int, val divisionName: String, val rank: Int?, val total: Int?, val week: String)

sealed class LeagueResult {
    class Ok(val standing: LeagueStanding) : LeagueResult()
    /** No sign-in (Play Games not signed in, or the server not reachable for login). */
    object SignedOut : LeagueResult()
    class Failed(val reason: String) : LeagueResult()
}

object LeagueParser {
    fun parse(body: String?): LeagueStanding? {
        if (body == null) return null
        return try {
            val m = Json.parseObject(body).root
            val div = (m["division"] as? Number)?.toInt() ?: return null
            val name = (m["division_name"] as? String)?.take(24) ?: return null
            val week = (m["week"] as? String)?.take(12) ?: return null
            LeagueStanding(div, name, (m["rank"] as? Number)?.toInt(), (m["total"] as? Number)?.toInt(), week)
        } catch (e: Exception) {
            null
        }
    }
}

/** Reads the weekly league standing. Blocking: call it from a worker thread. [baseUrl] is the game server (https, no trailing slash). */
class LeagueClient(private val baseUrl: String, private val session: SessionSource) {
    fun standing(): LeagueResult {
        val tok = session.token() ?: return LeagueResult.SignedOut
        val r = get("$baseUrl/v1/league/standing", tok, 10_000, 15_000)
        if (r.code == 401) { session.invalidate(); return LeagueResult.SignedOut }
        if (r.code != 200) return LeagueResult.Failed(if (r.code == 0) "offline" else "server " + r.code)
        return LeagueParser.parse(r.body)?.let { LeagueResult.Ok(it) } ?: LeagueResult.Failed("unreadable answer")
    }
}
