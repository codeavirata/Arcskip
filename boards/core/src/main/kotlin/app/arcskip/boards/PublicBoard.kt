package app.arcskip.boards

import app.arcskip.wire.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/*
 * The in-app leaderboard's side of the public board API (the Cloudflare Worker in cloudflare/leaderboard, or any server that speaks the
 * same two calls). Plain java.net so it runs in the app and in the tests that talk to a real local server.
 *
 *   GET  {base}/api/leaderboard?scope=day|week|all[&board=assisted]&limit=50&player=ID
 *        -> {"entries":[{"rank":1,"name":"Nova","score":120,"founder":true?}, ...],"me":{"rank":..,"name":..,"score":..}|null,"total":N}
 *   POST {base}/api/feedback
 *        {"player","stars":1-5,"comment","build"} -> {"ok":true}   private feedback for the developer, never shown to players
 *   POST {base}/api/score
 *        {"player","name","score","streak","ticks","sim","seed","build","replay","rev"?,"late"?} -> {"ok":true,"rank":N}   or 4xx {"ok":false,"error":".."}
 *
 * This board is separate from the Play Games board and from the verified-run upload in [HttpUploadTransport]. The score here is sent with
 * its replay so a stricter server can re-simulate it later; today's Worker applies plausibility checks only.
 */

/** [founder]: the server has checked with Google Play that this pilot bought the Founder's Pack (and the purchase was not refunded). */
class PublicRow(val rank: Int, val name: String, val score: Int, val assisted: Boolean = false, val founder: Boolean = false)

class PublicBoard(val rows: List<PublicRow>, val me: PublicRow?, val total: Int)

sealed class BoardFetch {
    class Ok(val board: PublicBoard) : BoardFetch()
    class Failed(val reason: String) : BoardFetch()
}

enum class SubmitResult { ACCEPTED, REJECTED, RETRY }

class PublicBoardClient(
    private val baseUrl: String,
    allowCleartext: Boolean = false,
    private val connectMs: Int = 8_000,
    private val readMs: Int = 12_000,
) {
    init {
        require(baseUrl.startsWith("https://") || (allowCleartext && baseUrl.startsWith("http://"))) { "https required" }
        require(!baseUrl.endsWith("/")) { "no trailing slash" }
    }

    /** Blocking: call from a worker thread. */
    fun top(scope: String, playerId: String, limit: Int = 50, assisted: Boolean = false): BoardFetch {
        val url = baseUrl + "/api/leaderboard?scope=" + enc(scope) + (if (assisted) "&board=assisted" else "") + "&limit=" + limit.coerceIn(1, 100) + "&player=" + enc(playerId)
        val c = open(url)
        try {
            c.requestMethod = "GET"
            val code = c.responseCode
            val text = readBody(c, code)
            if (code != 200) return BoardFetch.Failed("The server answered $code.")
            return try { BoardFetch.Ok(parse(text)) } catch (e: Exception) { BoardFetch.Failed("The server's answer was not understood.") }
        } catch (e: IOException) {
            return BoardFetch.Failed("No connection. Check your internet and try again.")
        } finally {
            c.disconnect()
        }
    }

    /** [bodyJson] is the full request body (see [scoreBody]). Blocking. 2xx accepted, 4xx rejected for good, anything else try later. */
    fun submit(bodyJson: String): SubmitResult {
        val c = open("$baseUrl/api/score")
        return try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val bytes = bodyJson.toByteArray(Charsets.UTF_8)
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            readBody(c, code)
            when {
                code in 200..299 -> SubmitResult.ACCEPTED
                code == 408 || code == 429 || code >= 500 -> SubmitResult.RETRY
                code in 400..499 -> SubmitResult.REJECTED
                else -> SubmitResult.RETRY
            }
        } catch (e: IOException) {
            SubmitResult.RETRY
        } finally {
            c.disconnect()
        }
    }

    /** Sends private feedback ([bodyJson] built with [feedbackBody]). Blocking. True when the server stored it. */
    fun sendFeedback(bodyJson: String): Boolean {
        val c = open("$baseUrl/api/feedback")
        return try {
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            val bytes = bodyJson.toByteArray(Charsets.UTF_8)
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            readBody(c, code)
            code in 200..299
        } catch (e: IOException) {
            false
        } finally {
            c.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = connectMs
        c.readTimeout = readMs
        c.instanceFollowRedirects = false
        c.useCaches = false
        c.setRequestProperty("Accept", "application/json")
        return c
    }

    private fun readBody(c: HttpURLConnection, code: Int): String {
        val s = (if (code >= 400) c.errorStream else c.inputStream) ?: return ""
        return s.use { it.readNBytes(MAX_BODY).toString(Charsets.UTF_8) }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    companion object {
        private const val MAX_BODY = 256 * 1024

        /** The feedback request body: stars 1 to 5, a comment of at most 600 characters. */
        fun feedbackBody(playerId: String, stars: Int, comment: String, build: Int): String =
            "{\"player\":" + Json.quote(playerId) + ",\"stars\":" + stars.coerceIn(1, 5) + ",\"comment\":" + Json.quote(comment.take(600)) + ",\"build\":" + build + "}"

        fun parse(text: String): PublicBoard {
            val root = Json.parseObject(text).root
            val rows = ArrayList<PublicRow>()
            val list = root["entries"] as? List<*> ?: throw IllegalArgumentException("entries")
            for (e in list) rows.add(row(e as? Map<*, *> ?: throw IllegalArgumentException("entry")))
            val me = (root["me"] as? Map<*, *>)?.let { row(it) }
            val total = (root["total"] as? Long)?.toInt() ?: rows.size
            return PublicBoard(rows, me, total)
        }

        private fun row(m: Map<*, *>): PublicRow {
            val rank = (m["rank"] as? Long)?.toInt() ?: throw IllegalArgumentException("rank")
            val score = (m["score"] as? Long)?.toInt() ?: throw IllegalArgumentException("score")
            val name = (m["name"] as? String)?.take(24) ?: "?"
            return PublicRow(rank, name, score, (m["assisted"] as? Boolean) == true, (m["founder"] as? Boolean) == true)
        }

        /**
         * The request body for a finished run. [replayJson] may be empty to leave it out. [late] marks a run that was played a while ago (it waited
         * on the phone for a connection): the server then counts it for the all-time board only, never for today's or this week's.
         */
        fun scoreBody(playerId: String, name: String, score: Int, streak: Int, ticks: Int, sim: String, seedId: String, build: Int, replayJson: String, revives: Int = 0, late: Boolean = false, playedUtc: Long = 0L): String {
            val sb = StringBuilder(256 + replayJson.length)
            sb.append("{\"player\":").append(Json.quote(playerId))
            sb.append(",\"name\":").append(Json.quote(name))
            sb.append(",\"score\":").append(score)
            sb.append(",\"streak\":").append(streak)
            sb.append(",\"ticks\":").append(ticks)
            sb.append(",\"sim\":").append(Json.quote(sim))
            sb.append(",\"seed\":").append(Json.quote(seedId))
            sb.append(",\"build\":").append(build)
            if (revives > 0) sb.append(",\"rev\":").append(revives.coerceAtMost(200))
            if (late) {
                sb.append(",\"late\":1")
                if (playedUtc > 0) sb.append(",\"at\":").append(playedUtc)
            }
            if (replayJson.isNotEmpty()) sb.append(",\"replay\":").append(Json.quote(replayJson))
            sb.append('}')
            return sb.toString()
        }
    }
}
