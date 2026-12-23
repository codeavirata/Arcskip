package app.arcskip.boards

import app.arcskip.wire.Json
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.Base64
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManager
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/*
 * The app's side of the server-held Ruby wallet (cloudflare/leaderboard/src/wallet.js). The server owns the balance; the app keeps a
 * mirror for instant screens, queues what the player did (earned a reward, spent Rubies, paid a pack) and sends it signed.
 *
 *   POST /api/wallet/register  {"player","key"}                   -> {"key"}      the phone proposes the key and keeps it before it asks, so a lost
 *                                                                                 answer is repaired by asking again with the same key
 *   POST /api/wallet/sync      {"player","v":2,"ops":[...]}  + x-ts, x-nonce, x-sig
 *                                                                 -> {"balance","applied":[ids],"rejected":[{"id","why"}],"play":bool,"founder":bool}
 *
 * x-sig = hex HMAC-SHA256(key, "POST\n/api/wallet/sync\n" + ts + "\n" + nonce + "\n" + sha256hex(body)). A captured request cannot be
 * changed (the signature breaks), repeated (the nonce is used once) or kept for later (5 minutes of validity). The connection itself
 * is pinned ([PinnedTls]) so a proxy that the phone was made to trust cannot read the key or the traffic in the first place.
 */

/** One thing the player did that the wallet must hear about. [id] makes it apply once, however often it is sent. */
class WalletOp(
    val id: String,
    val kind: String,
    val key: String? = null,
    val amt: Int = 0,
    val why: String? = null,
    val product: String? = null,
    val token: String? = null,
) {
    fun toJson(): String {
        val sb = StringBuilder("{\"id\":").append(Json.quote(id)).append(",\"k\":").append(Json.quote(kind))
        if (key != null) sb.append(",\"key\":").append(Json.quote(key))
        if (kind == "spend" || kind == "open") sb.append(",\"amt\":").append(amt)
        if (why != null) sb.append(",\"why\":").append(Json.quote(why))
        if (product != null) sb.append(",\"product\":").append(Json.quote(product))
        if (token != null) sb.append(",\"token\":").append(Json.quote(token))
        return sb.append('}').toString()
    }

    companion object {
        fun earn(id: String) = WalletOp(id, "earn", key = id)
        fun exchange(id: String) = WalletOp(id, "exchange")
        fun spend(id: String, amt: Int, why: String) = WalletOp(id, "spend", amt = amt, why = why)
        fun claim(id: String, product: String, token: String) = WalletOp(id, "claim", product = product, token = token)
        /** "This player owns the Founder's Pack (Play purchase [token])": the server checks it with Google and marks the player a Founder on the board. */
        fun founder(id: String, product: String, token: String) = WalletOp(id, "founder", product = product, token = token)

        /** The Rubies this phone holds when the server's balance takes over: credited once, so nothing bought or earned before that day is lost. */
        fun open(balance: Long) = WalletOp("open", "open", amt = balance.coerceIn(0L, 1_000_000L).toInt())

        fun parse(m: Map<*, *>): WalletOp? {
            val id = m["id"] as? String ?: return null
            val k = m["k"] as? String ?: return null
            return WalletOp(id, k, m["key"] as? String, (m["amt"] as? Long)?.toInt() ?: 0, m["why"] as? String, m["product"] as? String, m["token"] as? String)
        }
    }
}

class WalletHttp(val code: Int, val body: String)

/** One HTTPS POST. [code] 0 means no connection. */
interface WalletTransport {
    fun post(path: String, headers: Map<String, String>, body: String): WalletHttp
}

/** What the app keeps between launches: the signing key and the operations the server has not confirmed yet. */
interface WalletStorage {
    var key: String?
    var pendingJson: String
    /** The key this phone made up and offers at registration, kept until the server has taken it. */
    var offeredKey: String?
    /** True once the server took over the Rubies this phone held ([WalletOp.open]). Until then its balance must not replace the phone's. */
    var opened: Boolean
}

sealed class WalletOutcome {
    /** The server answered. [balance] is its truth; [play] says whether it can verify Google Play purchases (if not, the app keeps its local Rubies). */
    class Synced(
        val balance: Long, val play: Boolean, val applied: Set<String>, val rejected: Map<String, String>, val founder: Boolean = false,
        /** The phone may show [balance] as its own: the server is in charge, has taken over what the phone held, and nothing is waiting to be sent. */
        val adopt: Boolean = false,
    ) : WalletOutcome()
    object Offline : WalletOutcome()
    class Failed(val reason: String) : WalletOutcome()
}

class WalletSync(
    private val transport: WalletTransport,
    private val storage: WalletStorage,
    private val playerId: String,
    private val clock: () -> Long = System::currentTimeMillis,
    private val nonce: () -> String = { Wallet.randomHex(16) },
) {
    /** Remembers an operation until the server confirms it. Same id twice keeps one. */
    @Synchronized
    fun enqueue(op: WalletOp) {
        val ops = load()
        if (ops.none { it.id == op.id }) { ops.add(op); save(ops) }
    }

    @Synchronized
    fun pendingCount(): Int = load().size

    /**
     * Sends everything queued plus [extra] (one-shot operations such as a purchase claim, which the caller retries itself) and returns what
     * the server said. Confirmed and finally refused operations leave the queue; a lost connection leaves them for next time.
     *
     * Until the server is in charge of the balance, packs are credited on the phone only and the server knows nothing about them. So the first
     * time it says it is in charge, [localBalance] (the Rubies on this phone) is handed over, before its number may replace the phone's and
     * before a purchase in [extra] is claimed (a pack credited first would be counted as part of what the phone already held).
     */
    @Synchronized
    fun flush(extra: List<WalletOp> = emptyList(), localBalance: (() -> Long)? = null): WalletOutcome {
        if (!storage.opened && localBalance != null) {
            val first = send(emptyList())
            if (first !is WalletOutcome.Synced) return first
            if (first.play) {
                if (load().isNotEmpty()) return first // a long queue goes out over several calls
                val handed = send(listOf(WalletOp.open(localBalance())))
                if (handed !is WalletOutcome.Synced) return handed
                if (OPEN_ID !in handed.applied && handed.rejected[OPEN_ID] != "open closed") return handed
                storage.opened = true
                if (extra.isEmpty()) return handed.withAdoption()
            } else if (extra.isEmpty()) return first
        }
        val out = send(extra)
        return if (out is WalletOutcome.Synced) out.withAdoption() else out
    }

    private fun WalletOutcome.Synced.withAdoption(): WalletOutcome.Synced =
        WalletOutcome.Synced(balance, play, applied, rejected, founder, adopt = play && storage.opened && load().isEmpty())

    private fun send(extra: List<WalletOp>): WalletOutcome {
        var key = storage.key
        if (key == null) {
            val offered = storage.offeredKey ?: Wallet.randomHex(32).also { storage.offeredKey = it }
            val r = transport.post("/api/wallet/register", emptyMap(), "{\"player\":" + Json.quote(playerId) + ",\"key\":" + Json.quote(offered) + "}")
            if (r.code == 0) return WalletOutcome.Offline
            if (r.code == 409) return WalletOutcome.Failed("registered")
            if (r.code !in 200..299) return if (r.code >= 500 || r.code == 429) WalletOutcome.Offline else WalletOutcome.Failed("register " + r.code)
            key = try { Json.parseObject(r.body).root["key"] as? String } catch (e: Exception) { null }
            if (key == null || !Regex("[0-9a-f]{64}").matches(key)) return WalletOutcome.Failed("bad key")
            storage.key = key
            storage.offeredKey = null
        }
        val queued = load()
        val send = ArrayList<WalletOp>(queued)
        for (e in extra) if (send.none { it.id == e.id }) send.add(e)
        val batch = send.take(MAX_OPS)
        val body = "{\"player\":" + Json.quote(playerId) + ",\"v\":2,\"ops\":[" + batch.joinToString(",") { it.toJson() } + "]}"
        val ts = clock().toString()
        val n = nonce()
        val headers = mapOf("x-ts" to ts, "x-nonce" to n, "x-sig" to Wallet.sign(key, "POST", "/api/wallet/sync", ts, n, body), "Content-Type" to "application/json; charset=utf-8")
        val r = transport.post("/api/wallet/sync", headers, body)
        if (r.code == 0) return WalletOutcome.Offline
        if (r.code == 429 || r.code >= 500) return WalletOutcome.Offline
        if (r.code != 200) return WalletOutcome.Failed("sync " + r.code)
        return try {
            val root = Json.parseObject(r.body).root
            val balance = root["balance"] as? Long ?: return WalletOutcome.Failed("no balance")
            val applied = (root["applied"] as? List<*>)?.mapNotNull { it as? String }?.toSet() ?: emptySet()
            val rejected = HashMap<String, String>()
            for (x in (root["rejected"] as? List<*>) ?: emptyList<Any?>()) {
                val m = x as? Map<*, *> ?: continue
                val id = m["id"] as? String ?: continue
                rejected[id] = (m["why"] as? String) ?: "?"
            }
            // done is done: confirmed, or refused for good. Only a wallet that is switched off keeps its queue.
            val finished = applied + rejected.filterValues { it != "wallet off" }.keys
            save(queued.filter { it.id !in finished }.toMutableList())
            WalletOutcome.Synced(balance, root["play"] as? Boolean ?: false, applied, rejected, root["founder"] as? Boolean ?: false)
        } catch (e: Exception) {
            WalletOutcome.Failed("unreadable")
        }
    }

    private fun load(): MutableList<WalletOp> {
        val text = storage.pendingJson
        if (text.isEmpty()) return ArrayList()
        return try {
            ((Json.parseObject("{\"ops\":$text}").root["ops"] as? List<*>) ?: emptyList<Any?>()).mapNotNull { (it as? Map<*, *>)?.let(WalletOp::parse) }.toMutableList()
        } catch (e: Exception) {
            ArrayList()
        }
    }

    private fun save(ops: MutableList<WalletOp>) {
        storage.pendingJson = if (ops.isEmpty()) "" else "[" + ops.joinToString(",") { it.toJson() } + "]"
    }

    companion object {
        const val MAX_OPS = 20
        private const val OPEN_ID = "open"
    }
}

object Wallet {
    private val rnd = SecureRandom()

    fun randomHex(bytes: Int): String = ByteArray(bytes).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }

    fun sha256Hex(text: String): String = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun sign(keyHex: String, method: String, path: String, ts: String, nonce: String, body: String): String {
        val key = ByteArray(keyHex.length / 2) { keyHex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        val msg = listOf(method, path, ts, nonce, sha256Hex(body)).joinToString("\n")
        return mac.doFinal(msg.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}

/** HTTPS POST over java.net with an optional pinned trust ([PinnedTls]). */
class HttpsWalletTransport(
    private val baseUrl: String,
    private val sslFactory: SSLSocketFactory? = null,
    private val connectMs: Int = 8_000,
    private val readMs: Int = 12_000,
    allowCleartext: Boolean = false,
) : WalletTransport {
    init {
        require(baseUrl.startsWith("https://") || (allowCleartext && baseUrl.startsWith("http://"))) { "https required" }
        require(!baseUrl.endsWith("/")) { "no trailing slash" }
    }

    override fun post(path: String, headers: Map<String, String>, body: String): WalletHttp {
        val c = URL(baseUrl + path).openConnection() as HttpURLConnection
        return try {
            if (c is HttpsURLConnection && sslFactory != null) c.sslSocketFactory = sslFactory
            c.connectTimeout = connectMs
            c.readTimeout = readMs
            c.instanceFollowRedirects = false
            c.useCaches = false
            c.requestMethod = "POST"
            c.doOutput = true
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            for ((k, v) in headers) c.setRequestProperty(k, v)
            val bytes = body.toByteArray(Charsets.UTF_8)
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            val s = (if (code >= 400) c.errorStream else c.inputStream)
            WalletHttp(code, s?.use { it.readNBytes(64 * 1024).toString(Charsets.UTF_8) } ?: "")
        } catch (e: IOException) {
            WalletHttp(0, "")
        } finally {
            c.disconnect()
        }
    }
}

/**
 * Certificate pinning. A connection is accepted only when the platform's normal certificate check passes AND at least one certificate in the
 * chain has a public key whose SHA-256 is in [pins] (written "sha256/BASE64", as in OkHttp and Android's network security config). Pin the
 * intermediate CA as well as the leaf and keep a backup pin, so a routine certificate renewal does not lock every installed app out.
 */
object PinnedTls {
    fun pinOf(cert: X509Certificate): String =
        "sha256/" + Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(cert.publicKey.encoded))

    /** True when pinning is off (empty set) or some certificate of [chain] is pinned. */
    fun chainAllowed(chain: Array<out X509Certificate>, pins: Set<String>): Boolean = pins.isEmpty() || chain.any { pinOf(it) in pins }

    fun parsePins(csv: String): Set<String> = csv.split(',', ';', ' ').map { it.trim() }.filter { it.startsWith("sha256/") && it.length > 20 }.toSet()

    fun factory(pins: Set<String>): SSLSocketFactory {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as java.security.KeyStore?)
        val base = tmf.trustManagers.filterIsInstance<X509TrustManager>().first()
        val pinned = object : X509TrustManager {
            override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) = base.checkClientTrusted(chain, authType)
            override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
                base.checkServerTrusted(chain, authType)
                if (!chainAllowed(chain, pins)) throw java.security.cert.CertificateException("certificate is not pinned")
            }
            override fun getAcceptedIssuers(): Array<X509Certificate> = base.acceptedIssuers
        }
        val ctx = SSLContext.getInstance("TLS")
        ctx.init(null, arrayOf<TrustManager>(pinned), SecureRandom())
        return ctx.socketFactory
    }
}
