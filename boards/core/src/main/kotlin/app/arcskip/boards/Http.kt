package app.arcskip.boards

import app.arcskip.wire.Json
import app.arcskip.wire.RunIds
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/*
 * The phone's side of the HTTP contract (backend/server): plain java.net, no Android classes, so the same code runs in the
 * app and in the tests that talk to the real server. Android supplies only the two things the JDK cannot: a Play Games
 * server auth code and a place to keep the session token.
 */

/** A bearer token for the server, or null when the player is not signed in. Blocking; call it from a worker thread. */
interface SessionSource {
    fun token(): String?
    /** The server said 401: forget the cached token so the next [token] signs in again. */
    fun invalidate()
}

/** Plays the part of Play Games' `requestServerSideAccess`: a one-time code the server exchanges for the player's identity. Null when not signed in. */
fun interface AuthCodeSource { fun authCode(): String? }

class StoredSession(val token: String, val expiresUtcSec: Long, val playerId: String? = null)

interface SessionStore {
    fun load(): StoredSession?
    fun save(s: StoredSession?)
}

class InMemorySessionStore : SessionStore {
    private var s: StoredSession? = null
    override fun load() = s
    override fun save(s: StoredSession?) { this.s = s }
}

class LoginReply(val token: String, val expiresInSec: Long, val playerId: String? = null)

object LoginParser {
    fun parse(body: String?): LoginReply? {
        if (body == null) return null
        return try {
            val m = Json.parseObject(body).root
            val t = m["token"] as? String ?: return null
            val e = (m["expires_in"] as? Number)?.toLong() ?: return null
            if (t.isEmpty() || e <= 0) null else LoginReply(t, e, (m["player_id"] as? String)?.takeIf { it.isNotEmpty() && it.length <= 64 })
        } catch (e: Exception) {
            null
        }
    }
}

/**
 * Keeps one session token. A token with more than [refreshBeforeSec] left is used as is; a nearer one is replaced when
 * a login works and kept when it does not, so a server outage never signs a player out. [login] returns null on any
 * failure (offline, refused code).
 */
class SessionManager(
    private val codes: AuthCodeSource,
    private val login: (String) -> LoginReply?,
    private val store: SessionStore,
    private val nowUtcSec: () -> Long,
    private val refreshBeforeSec: Long = 86_400,
) : SessionSource {
    @Synchronized
    override fun token(): String? {
        val now = nowUtcSec()
        val cur = store.load()
        if (cur != null && cur.expiresUtcSec - now > refreshBeforeSec) return cur.token
        val code = try { codes.authCode() } catch (e: Exception) { null }
        val reply = if (code == null) null else try { login(code) } catch (e: Exception) { null }
        if (reply != null) {
            store.save(StoredSession(reply.token, now + reply.expiresInSec, reply.playerId))
            return reply.token
        }
        return if (cur != null && cur.expiresUtcSec > now) cur.token else null
    }

    @Synchronized
    override fun invalidate() { store.save(null) }

    /** The player id the server gave at the last sign-in (the ad network's {USER_ID}), or null. */
    @Synchronized
    fun playerId(): String? = store.load()?.playerId
}

private fun HttpURLConnection.drain(): TransportReply {
    val code = responseCode
    val stream = if (code >= 400) errorStream else inputStream
    val body = stream?.use { it.readNBytes(MAX_REPLY + 1) }
    val text = if (body == null || body.size > MAX_REPLY) null else String(body, Charsets.UTF_8)
    return TransportReply(code, text, getHeaderField("Retry-After")?.trim()?.toIntOrNull())
}

private const val MAX_REPLY = 64 * 1024

private fun post(url: String, bearer: String?, body: String, connectMs: Int, readMs: Int): TransportReply {
    val c = URL(url).openConnection() as HttpURLConnection
    return try {
        c.requestMethod = "POST"
        c.connectTimeout = connectMs
        c.readTimeout = readMs
        c.instanceFollowRedirects = false
        c.useCaches = false
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        c.setRequestProperty("Accept", "application/json")
        if (bearer != null) c.setRequestProperty("Authorization", "Bearer $bearer")
        val bytes = body.toByteArray(Charsets.UTF_8)
        c.setFixedLengthStreamingMode(bytes.size)
        c.outputStream.use { it.write(bytes) }
        c.drain()
    } catch (e: IOException) {
        TransportReply(0, null)
    } finally {
        c.disconnect()
    }
}

internal fun get(url: String, bearer: String, connectMs: Int, readMs: Int): TransportReply {
    val c = URL(url).openConnection() as HttpURLConnection
    return try {
        c.requestMethod = "GET"
        c.connectTimeout = connectMs
        c.readTimeout = readMs
        c.instanceFollowRedirects = false
        c.useCaches = false
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("Authorization", "Bearer $bearer")
        c.drain()
    } catch (e: IOException) {
        TransportReply(0, null)
    } finally {
        c.disconnect()
    }
}

/**
 * [UploadTransport] over HTTPS. [baseUrl] has no trailing slash. Cleartext HTTP is refused unless [allowCleartext] (tests and
 * a local dev server only). A missing session is reported as 401, which the worker treats as "try again later".
 */
class HttpUploadTransport(
    private val baseUrl: String,
    private val session: SessionSource,
    allowCleartext: Boolean = false,
    private val connectTimeoutMs: Int = 10_000,
    private val readTimeoutMs: Int = 20_000,
) : UploadTransport {
    init {
        require(baseUrl.startsWith("https://") || (allowCleartext && baseUrl.startsWith("http://"))) { "https required" }
        require(!baseUrl.endsWith("/")) { "no trailing slash" }
    }

    override fun upload(runId: String, envelopeJson: String): TransportReply = send("/v1/runs", envelopeJson)

    override fun refreshReceipt(runId: String): TransportReply =
        if (!RunIds.isValid(runId)) TransportReply(400, null) else send("/v1/runs/$runId/receipt", "")

    private fun send(path: String, body: String): TransportReply {
        val tok = session.token() ?: return TransportReply(401, null)
        val r = post(baseUrl + path, tok, body, connectTimeoutMs, readTimeoutMs)
        if (r.code == 401) session.invalidate()
        return r
    }
}

/** POST /v1/login with a Play Games server auth code. Null on any failure. */
class HttpLogin(private val baseUrl: String, allowCleartext: Boolean = false, private val timeoutMs: Int = 10_000) : (String) -> LoginReply? {
    init { require(baseUrl.startsWith("https://") || (allowCleartext && baseUrl.startsWith("http://"))) { "https required" } }

    override fun invoke(authCode: String): LoginReply? {
        val r = post("$baseUrl/v1/login", null, "{\"auth_code\":" + Json.quote(authCode) + "}", timeoutMs, timeoutMs)
        return if (r.code == 200) LoginParser.parse(r.body) else null
    }
}
