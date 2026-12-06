package app.arcskip.monetization

import app.arcskip.policy.Entitlements

/*
 * Play Billing entitlements (Remove Forced Ads, Founder's Pack). Zero pay-to-win: a purchase changes ad pacing and
 * unlocks cosmetics, nothing else, and this module cannot see the sim. The Android adapter feeds it the purchase
 * lists that BillingClient returns; everything decided here is plain data in, plain data out.
 */

object Products {
    const val REMOVE_ADS = "remove_forced_ads"
    const val FOUNDERS_PACK = "founders_pack"
    val ALL = listOf(REMOVE_ADS, FOUNDERS_PACK)

    /** Cosmetics only. Never shards, never anything the sim reads. */
    val FOUNDERS_COSMETICS = listOf("orb.founder", "trail.founder", "pal.founder")
}

/**
 * Ruby packs: consumable in-app products (create them in the Play Console as managed products with these ids and the INR prices
 * 49, 99, 199 and 499). They are separate from [Products.ALL] on purpose: they never become an entitlement, they are granted once
 * (idempotent by order id) and then consumed so they can be bought again.
 */
object RubyPacks {
    class Pack(val productId: String, val rubies: Long, val inr: Int)
    val ALL = listOf(Pack("rubies_50", 50, 49), Pack("rubies_110", 110, 99), Pack("rubies_240", 240, 199), Pack("rubies_650", 650, 499))
    val IDS: List<String> = ALL.map { it.productId }
    fun of(productId: String): Pack? = ALL.firstOrNull { it.productId == productId }
    /** Stable per purchase, so the same order grants once even if it is seen again after a crash or on a second device. */
    fun eventId(orderId: String?, token: String): String = "iap:ruby:" + (orderId ?: token.takeLast(24))
}

enum class PurchaseState { PURCHASED, PENDING, UNSPECIFIED }

class PlayPurchase(
    val productId: String,
    val purchaseToken: String,
    val orderId: String?,
    val state: PurchaseState,
    val acknowledged: Boolean,
)

/** Result of asking Play what the user owns. [ok] false means the query itself failed (offline, service gone). */
class PlayQuery(val ok: Boolean, val purchases: List<PlayPurchase>)

/** A one-off economy event; the ledger is idempotent by [eventId], so applying it twice adds nothing. */
class CosmeticGrant(val eventId: String, val cosmeticIds: List<String>)

class Reconciled(
    val entitlements: Entitlements,
    /** Purchase tokens to acknowledge now (granted first, acknowledged second). */
    val acknowledge: List<String>,
    val grants: List<CosmeticGrant>,
    /** Purchases that exist but are not payable yet (e.g. cash payment pending): no entitlement. */
    val pendingProducts: List<String>,
)

object EntitlementLedger {
    /**
     * Combine what this device had, what the server says and what Play says right now.
     *  - server known + Play ok: server's record plus anything Play shows as purchased (a fresh purchase the server has
     *    not verified yet is honoured; a refund shows up as absent in both and is revoked);
     *  - server known, Play failed: the server's record;
     *  - no server record, Play ok: Play;
     *  - neither: keep what the device had. Missing information never takes a purchase away.
     */
    fun reconcile(local: Entitlements, server: Entitlements?, play: PlayQuery, nowUtc: Long): Reconciled {
        val owned = HashSet<String>()
        val pending = ArrayList<String>()
        val ack = ArrayList<String>()
        val grants = ArrayList<CosmeticGrant>()
        if (play.ok) {
            for (p in play.purchases) {
                if (p.productId !in Products.ALL) continue
                when (p.state) {
                    PurchaseState.PURCHASED -> {
                        owned.add(p.productId)
                        if (p.productId == Products.FOUNDERS_PACK) grants.add(CosmeticGrant(foundersEventId(p), Products.FOUNDERS_COSMETICS))
                        if (!p.acknowledged) ack.add(p.purchaseToken)
                    }
                    PurchaseState.PENDING -> pending.add(p.productId)
                    PurchaseState.UNSPECIFIED -> {}
                }
            }
        }
        val removeAds: Boolean
        val founders: Boolean
        val verified: Long
        if (server != null) {
            removeAds = server.removeAds || (play.ok && Products.REMOVE_ADS in owned)
            founders = server.foundersPack || (play.ok && Products.FOUNDERS_PACK in owned)
            verified = if (play.ok) nowUtc else server.verifiedAtUtc
        } else if (play.ok) {
            removeAds = Products.REMOVE_ADS in owned
            founders = Products.FOUNDERS_PACK in owned
            verified = nowUtc
        } else {
            removeAds = local.removeAds
            founders = local.foundersPack
            verified = local.verifiedAtUtc
        }
        // The pack's cosmetics follow the entitlement even when only the server knows about it: same event id either way.
        if (founders && grants.isEmpty()) grants.add(CosmeticGrant("iap:founders", Products.FOUNDERS_COSMETICS))
        return Reconciled(Entitlements(removeAds, founders, verified), ack, grants, pending)
    }

    /** Stable per purchase, so a restore on a second device grants once. */
    fun foundersEventId(p: PlayPurchase): String = "iap:founders:" + (p.orderId ?: shortHash(p.purchaseToken))

    private fun shortHash(s: String): String {
        var h = -0x340d631b7bdddcdbL
        for (c in s) h = (h xor c.code.toLong()) * 0x100000001b3L
        return java.lang.Long.toHexString(h)
    }
}

/** What BillingClient reported for a purchase flow, mapped from its response codes by the Android adapter. */
enum class BillingOutcome { OK, CANCELLED, ALREADY_OWNED, PENDING, UNAVAILABLE, ERROR }

/**
 * Play Billing's integer codes, copied here so the mapping below can be tested on a JVM. The Android adapter compares every
 * copy with the SDK's own constant when the billing client is first built (BillingCodeAudit) and refuses to sell on a mismatch.
 */
object BillingCodes {
    const val SERVICE_DISCONNECTED = -1
    const val FEATURE_NOT_SUPPORTED = -2
    const val OK = 0
    const val USER_CANCELED = 1
    const val SERVICE_UNAVAILABLE = 2
    const val BILLING_UNAVAILABLE = 3
    const val ITEM_UNAVAILABLE = 4
    const val DEVELOPER_ERROR = 5
    const val ERROR = 6
    const val ITEM_ALREADY_OWNED = 7
    const val ITEM_NOT_OWNED = 8
    const val NETWORK_ERROR = 12

    /** Purchase.PurchaseState */
    const val STATE_UNSPECIFIED = 0
    const val STATE_PURCHASED = 1
    const val STATE_PENDING = 2

    fun outcome(responseCode: Int): BillingOutcome = when (responseCode) {
        OK -> BillingOutcome.OK
        USER_CANCELED -> BillingOutcome.CANCELLED
        ITEM_ALREADY_OWNED -> BillingOutcome.ALREADY_OWNED
        SERVICE_UNAVAILABLE, BILLING_UNAVAILABLE, SERVICE_DISCONNECTED, NETWORK_ERROR, FEATURE_NOT_SUPPORTED -> BillingOutcome.UNAVAILABLE
        else -> BillingOutcome.ERROR
    }

    fun state(code: Int): PurchaseState = when (code) {
        STATE_PURCHASED -> PurchaseState.PURCHASED
        STATE_PENDING -> PurchaseState.PENDING
        else -> PurchaseState.UNSPECIFIED
    }

    /** One entry per product of ours in a Play purchase (a purchase can carry several); products we do not sell are dropped. */
    fun purchases(products: List<String>, token: String, orderId: String?, stateCode: Int, acknowledged: Boolean): List<PlayPurchase> =
        products.filter { it in Products.ALL }.map { PlayPurchase(it, token, orderId, state(stateCode), acknowledged) }
}

/** The two Play Billing calls the coordinator needs; the Android adapter implements them over BillingClient. */
interface BillingPort {
    fun queryOwned(onResult: (PlayQuery) -> Unit)
    fun acknowledge(tokens: List<String>, onDone: () -> Unit)
}

interface EntitlementStore {
    fun load(): Entitlements
    fun save(e: Entitlements)
}

/** Applies cosmetics to the player's collection. Must be idempotent by [CosmeticGrant.eventId]. */
fun interface CosmeticSink { fun grant(g: CosmeticGrant) }

/**
 * Keeps the device's entitlements in step with Play. Order matters and is fixed: grant the cosmetics, save the entitlement,
 * and only then acknowledge the purchase (Play refunds an unacknowledged purchase after three days). A crash between
 * steps repeats the earlier steps, which are idempotent, on the next [refresh]. Call from the UI thread.
 */
class PurchaseCoordinator(
    private val billing: BillingPort,
    private val store: EntitlementStore,
    private val sink: CosmeticSink,
    private val nowUtc: () -> Long,
) {
    var current: Entitlements = store.load()
        private set
    var onChanged: ((Entitlements) -> Unit)? = null
    /** What the game server says the player owns, once the server verifies purchases; null until then. */
    var serverView: Entitlements? = null
    var pendingProducts: List<String> = emptyList()
        private set

    fun refresh(done: () -> Unit = {}) {
        billing.queryOwned { q ->
            val r = EntitlementLedger.reconcile(current, serverView, q, nowUtc())
            pendingProducts = r.pendingProducts
            for (g in r.grants) sink.grant(g)
            val before = current
            current = r.entitlements
            store.save(current)
            if (current.removeAds != before.removeAds || current.foundersPack != before.foundersPack) onChanged?.invoke(current)
            if (r.acknowledge.isEmpty()) done() else billing.acknowledge(r.acknowledge, done)
        }
    }
}

/** What the coordinator and the ad host use when no ad SDK is configured (no keys, or a build without ads). */
object NullAdProvider : AdProvider {
    override fun isRewardedReady(p: RewardedPlacement) = false
    override fun showRewarded(p: RewardedPlacement, customData: String, events: RewardedEvents) = false
    override fun isInterstitialReady() = false
    override fun showInterstitial(events: InterstitialEvents) = false
    override fun setBannerVisible(visible: Boolean) {}
}
