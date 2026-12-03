package app.arcskip.backend.server

import app.arcskip.backend.SeedCheck
import app.arcskip.backend.ServerSeeds
import app.arcskip.backend.boards.Packing
import app.arcskip.backend.boards.WeekIds
import app.arcskip.wire.Json
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URLDecoder
import java.util.concurrent.Executors

/**
 * The HTTP surface (JDK com.sun.net.httpserver, plain HTTP: TLS is terminated in front of it).
 *
 *   POST /v1/runs                      upload envelope            -> UploadReply (200) or 4xx/5xx "not judged"
 *   POST /v1/runs/{runId}/receipt      fresh receipt for a run
 *   GET  /v1/manifest/{seedId}         signed Daily seed manifest, once the day has begun
 *   GET  /v1/daily/{seedId}/standing   rank, total and the three rival ghosts
 *   GET  /v1/league/standing           this week's pod rank and division
 *   GET  /v1/ads/reward?...            ad network server-to-server callback (token-authenticated, no bearer)
 *   POST /v1/login                     {"auth_code":...} -> {"token":...,"expires_in":...}; open, limited per address
 *   GET  /healthz
 */
class ArcSkipHttp(private val be: Backend, private val auth: Authenticator = be.sessions, port: Int = 0, host: String = "127.0.0.1") {
    private val server: HttpServer = HttpServer.create(InetSocketAddress(host, port), 0)
    private val pool = Executors.newFixedThreadPool(8)
    val port: Int get() = server.address.port

    init {
        server.executor = pool
        server.createContext("/") { x -> try { route(x) } catch (e: Exception) { send(x, 500, "{\"error\":\"internal\"}") } finally { x.close() } }
    }

    fun start() = server.start()
    fun stop() { server.stop(0); pool.shutdownNow() }

    private fun route(x: HttpExchange) {
        val path = x.requestURI.path
        val m = x.requestMethod
        when {
            path == "/healthz" && m == "GET" -> send(x, 200, "{\"ok\":true}")
            path == "/v1/login" && m == "POST" -> login(x)
            path == "/v1/ads/reward" && m == "GET" -> { val a = be.rewards.handle(query(x.requestURI.rawQuery)); send(x, a.http, Json.quote(a.body)) }
            path.startsWith("/v1/manifest/") && m == "GET" -> manifest(x, path.removePrefix("/v1/manifest/"))
            path.startsWith("/v1/") -> authed(x, path, m)
            else -> send(x, 404, "{\"error\":\"not_found\"}")
        }
    }

    private val loginLimiter = app.arcskip.backend.FixedWindowLimiter(30, 3600)

    /** Limited by the socket address; behind a proxy that is the proxy's, so the proxy should limit as well. */
    private fun login(x: HttpExchange) {
        val ex = be.exchanger ?: return send(x, 501, "{\"error\":\"login_not_configured\"}")
        val wait = loginLimiter.tryAcquire(x.remoteAddress.address.hostAddress, be.clock())
        if (wait != null) return send(x, 429, "{\"error\":\"slow_down\"}", wait)
        val body = readBody(x) ?: return send(x, 413, "{\"error\":\"too_large\"}")
        val code = try { Json.parseObject(body).root["auth_code"] as? String } catch (e: Exception) { null }
        val player = if (code.isNullOrEmpty() || code.length > 2048) null else try { ex.playerIdFor(code) } catch (e: Exception) { null }
        if (player == null) return send(x, 401, "{\"error\":\"bad_code\"}")
        val ttl = 30L * 86_400
        send(x, 200, "{\"expires_in\":$ttl,\"player_id\":" + Json.quote(player) + ",\"token\":" + Json.quote(be.sessions.issue(player, ttl)) + "}")
    }

    private fun authed(x: HttpExchange, path: String, m: String) {
        val player = auth.playerOf(x.requestHeaders.getFirst("Authorization")) ?: return send(x, 401, "{\"error\":\"unauthorized\"}")
        val segs = path.removePrefix("/v1/").split('/')
        when {
            segs == listOf("runs") && m == "POST" -> {
                val body = readBody(x) ?: return send(x, 413, "{\"error\":\"too_large\"}")
                val r = be.validation.handleUpload(player, body)
                send(x, r.http, r.body(), r.retryAfterSec)
            }
            segs.size == 3 && segs[0] == "runs" && segs[2] == "receipt" && m == "POST" -> {
                val r = be.validation.refreshReceipt(player, segs[1])
                send(x, r.http, r.body(), r.retryAfterSec)
            }
            segs.size == 3 && segs[0] == "daily" && segs[2] == "standing" && m == "GET" -> daily(x, player, segs[1])
            segs == listOf("league", "standing") && m == "GET" -> league(x, player)
            else -> send(x, 404, "{\"error\":\"not_found\"}")
        }
    }

    private fun readBody(x: HttpExchange): String? {
        val limit = be.cfg.service.maxBodyBytes
        val bytes = x.requestBody.readNBytes(limit + 1)
        return if (bytes.size > limit) null else String(bytes, Charsets.UTF_8)
    }

    private fun manifest(x: HttpExchange, seedId: String) {
        val now = be.clock()
        val check = be.seeds.check(seedId)
        if (!seedId.startsWith("D") || check != SeedCheck.OK) return send(x, 404, "{\"error\":\"unknown_seed\"}")
        // the 00:00 job normally publishes; a request that arrives first publishes the same idempotent manifest
        val date = ServerSeeds.parseDailyDate(seedId)!!
        be.publisher.publish(date)
        val signed = be.publisher.fetch(seedId, now) ?: return send(x, 404, "{\"error\":\"not_yet\"}")
        send(x, 200, signed)
    }

    /** The private view and the public one have the same shape: nothing here says whether a score is hidden. */
    private fun daily(x: HttpExchange, player: String, seedId: String) {
        val st = be.boards.dailyStanding(seedId, player) ?: return send(x, 404, "{\"error\":\"no_score\"}")
        val rivals = be.boards.rivals(seedId, player)
        val sb = StringBuilder("{\"rank\":").append(st.rank).append(",\"rivals\":[")
        for ((i, g) in rivals.withIndex()) {
            if (i > 0) sb.append(',')
            sb.append("{\"planet\":").append(g.endPlanet).append(",\"rank\":").append(g.rank).append(",\"score\":").append(g.score).append(",\"streak\":").append(g.streak).append('}')
        }
        sb.append("],\"score\":").append(Packing.windowScore(st.packed)).append(",\"seed_id\":").append(Json.quote(seedId))
            .append(",\"top_permille\":").append(st.topPermille).append(",\"total\":").append(st.total).append('}')
        send(x, 200, sb.toString())
    }

    private fun league(x: HttpExchange, player: String) {
        val week = WeekIds.ofUtcSec(be.clock())
        val st = be.league.standing(week, player)
        val div = be.league.divisionOf(player)
        val sb = StringBuilder("{\"division\":").append(div.level).append(",\"division_name\":").append(Json.quote(div.label))
        if (st != null) sb.append(",\"rank\":").append(st.rank).append(",\"total\":").append(st.total)
        sb.append(",\"week\":").append(Json.quote(week)).append('}')
        send(x, 200, sb.toString())
    }

    private fun query(raw: String?): Map<String, String> {
        if (raw.isNullOrEmpty()) return emptyMap()
        val out = HashMap<String, String>()
        for (kv in raw.split('&')) {
            val i = kv.indexOf('=')
            if (i <= 0) continue
            out[URLDecoder.decode(kv.substring(0, i), Charsets.UTF_8)] = URLDecoder.decode(kv.substring(i + 1), Charsets.UTF_8)
        }
        return out
    }

    private fun send(x: HttpExchange, code: Int, body: String, retryAfter: Int? = null) {
        val b = body.toByteArray(Charsets.UTF_8)
        x.responseHeaders.add("Content-Type", "application/json; charset=utf-8")
        x.responseHeaders.add("Cache-Control", "no-store")
        if (retryAfter != null) x.responseHeaders.add("Retry-After", retryAfter.toString())
        x.sendResponseHeaders(code, if (b.isEmpty()) -1 else b.size.toLong())
        if (b.isNotEmpty()) x.responseBody.use { it.write(b) }
    }
}
