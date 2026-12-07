package app.arcskip.monetization.android

import android.app.Activity
import android.content.Context
import android.util.Log
import app.arcskip.monetization.BillingCodes
import app.arcskip.monetization.BillingOutcome
import app.arcskip.monetization.BillingPort
import app.arcskip.monetization.PlayPurchase
import app.arcskip.monetization.PlayQuery
import app.arcskip.monetization.Products
import app.arcskip.monetization.RubyPacks
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.ConsumeParams
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams

/**
 * [BillingPort] over Play Billing Library 8 (one-time products only). The listener callbacks arrive on the main thread.
 * The call names follow the Play Billing 8 migration guide for the parts it shows (pending-purchase params, automatic
 * reconnection, QueryProductDetailsResult); the rest is the library's long-standing API. Not run against the real library:
 * [BillingCodeAudit] is the runtime check that the response and state codes the game relies on still match.
 */
class PlayBilling(
    context: Context,
    /** A purchase arrived from a flow, a pending purchase completed, or another device bought something. The host re-runs PurchaseCoordinator.refresh. */
    private val onPurchasesChanged: () -> Unit,
) : BillingPort {
    private var flowCallback: ((BillingOutcome) -> Unit)? = null
    private val details = HashMap<String, ProductDetails>()
    private val prices = HashMap<String, String>()

    private val client: BillingClient = BillingClient.newBuilder(context.applicationContext)
        .setListener { result, purchases ->
            val cb = flowCallback
            flowCallback = null
            var outcome = BillingCodes.outcome(result.responseCode)
            if (outcome == BillingOutcome.OK && purchases?.any { it.purchaseState == Purchase.PurchaseState.PENDING } == true) outcome = BillingOutcome.PENDING
            cb?.invoke(outcome)
            if (result.responseCode == BillingClient.BillingResponseCode.OK || result.responseCode == BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED) onPurchasesChanged()
        }
        .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
        .enableAutoServiceReconnection()
        .build()

    val auditProblems: List<String> = BillingCodeAudit.mismatches()

    /** Starts the connection; [onDone] gets true when Play Billing is usable. A mismatching code table disables selling. */
    fun connect(onDone: (Boolean) -> Unit) {
        if (auditProblems.isNotEmpty()) { Log.e(TAG, "Billing codes differ from the library: $auditProblems"); return onDone(false) }
        client.startConnection(object : BillingClientStateListener {
            override fun onBillingSetupFinished(result: BillingResult) {
                val ok = result.responseCode == BillingClient.BillingResponseCode.OK
                if (ok) loadProducts()
                onDone(ok)
            }
            override fun onBillingServiceDisconnected() { /* automatic reconnection is on; the next call retries */ }
        })
    }

    private fun loadProducts() {
        val products = (Products.ALL + RubyPacks.IDS).map { QueryProductDetailsParams.Product.newBuilder().setProductId(it).setProductType(BillingClient.ProductType.INAPP).build() }
        client.queryProductDetailsAsync(QueryProductDetailsParams.newBuilder().setProductList(products).build()) { result, found ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) return@queryProductDetailsAsync
            for (d in found.productDetailsList) {
                details[d.productId] = d
                d.oneTimePurchaseOfferDetails?.let { prices[d.productId] = it.formattedPrice }
            }
        }
    }

    /** The price text Play shows for a product (local currency), or null until Play has answered. */
    fun priceOf(productId: String): String? = prices[productId]

    override fun queryOwned(onResult: (PlayQuery) -> Unit) {
        if (!client.isReady) return onResult(PlayQuery(false, emptyList()))
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) { result, purchases ->
            onResult(PlayQuery(result.responseCode == BillingClient.BillingResponseCode.OK, purchases.flatMap { map(it) }))
        }
    }

    override fun acknowledge(tokens: List<String>, onDone: () -> Unit) {
        if (tokens.isEmpty() || !client.isReady) return onDone()
        var left = tokens.size
        for (t in tokens) {
            client.acknowledgePurchase(AcknowledgePurchaseParams.newBuilder().setPurchaseToken(t).build()) { r ->
                if (r.responseCode != BillingClient.BillingResponseCode.OK) Log.w(TAG, "acknowledge failed ${r.responseCode}; the next refresh retries")
                if (--left == 0) onDone()
            }
        }
    }

    /**
     * Ruby packs bought and not yet consumed: [grant] is called for each (product id, event id, token) and must apply the Rubies idempotently
     * and call the given consume function once they are safely stored; only then is the purchase consumed, so a crash in between grants again, never loses. 
     */
    fun claimRubyPacks(grant: (productId: String, eventId: String, purchaseToken: String, consume: () -> Unit) -> Unit) {
        if (!client.isReady) return
        client.queryPurchasesAsync(QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build()) { result, purchases ->
            if (result.responseCode != BillingClient.BillingResponseCode.OK) return@queryPurchasesAsync
            for (p in purchases) {
                if (p.purchaseState != Purchase.PurchaseState.PURCHASED) continue
                val pack = p.products.firstNotNullOfOrNull { RubyPacks.of(it) } ?: continue
                // The caller credits (locally, or through the server wallet, which asks Google itself) and calls consume once that is safe.
                val consume = {
                    client.consumeAsync(ConsumeParams.newBuilder().setPurchaseToken(p.purchaseToken).build()) { r, _ ->
                        if (r.responseCode != BillingClient.BillingResponseCode.OK) Log.w(TAG, "consume failed ${r.responseCode}; the next claim retries (no double grant)")
                    }
                    Unit
                }
                grant(pack.productId, RubyPacks.eventId(p.orderId, p.purchaseToken), p.purchaseToken, consume)
            }
        }
    }

    /** Opens Play's purchase sheet. [onOutcome] is told when the sheet closes (PENDING for a payment that is not final yet). */
    fun buy(activity: Activity, productId: String, onOutcome: (BillingOutcome) -> Unit) {
        val d = details[productId]
        if (d == null || !client.isReady) return onOutcome(BillingOutcome.UNAVAILABLE)
        flowCallback = onOutcome
        val params = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(BillingFlowParams.ProductDetailsParams.newBuilder().setProductDetails(d).build()))
            .build()
        val r = client.launchBillingFlow(activity, params)
        if (r.responseCode != BillingClient.BillingResponseCode.OK) {
            flowCallback = null
            onOutcome(BillingCodes.outcome(r.responseCode))
        }
    }

    fun close() { client.endConnection() }

    private fun map(p: Purchase): List<PlayPurchase> = BillingCodes.purchases(p.products, p.purchaseToken, p.orderId, p.purchaseState, p.isAcknowledged)

    private companion object { const val TAG = "ArcSkipBilling" }
}

/** Compares the code tables copied into monetization/core with the library's own constants, the way KeyAudit does for key codes. */
object BillingCodeAudit {
    fun mismatches(): List<String> {
        val bad = ArrayList<String>()
        fun chk(name: String, ours: Int, theirs: Int) { if (ours != theirs) bad.add("$name: ours $ours, library $theirs") }
        chk("OK", BillingCodes.OK, BillingClient.BillingResponseCode.OK)
        chk("USER_CANCELED", BillingCodes.USER_CANCELED, BillingClient.BillingResponseCode.USER_CANCELED)
        chk("SERVICE_UNAVAILABLE", BillingCodes.SERVICE_UNAVAILABLE, BillingClient.BillingResponseCode.SERVICE_UNAVAILABLE)
        chk("BILLING_UNAVAILABLE", BillingCodes.BILLING_UNAVAILABLE, BillingClient.BillingResponseCode.BILLING_UNAVAILABLE)
        chk("ITEM_UNAVAILABLE", BillingCodes.ITEM_UNAVAILABLE, BillingClient.BillingResponseCode.ITEM_UNAVAILABLE)
        chk("DEVELOPER_ERROR", BillingCodes.DEVELOPER_ERROR, BillingClient.BillingResponseCode.DEVELOPER_ERROR)
        chk("ERROR", BillingCodes.ERROR, BillingClient.BillingResponseCode.ERROR)
        chk("ITEM_ALREADY_OWNED", BillingCodes.ITEM_ALREADY_OWNED, BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED)
        chk("ITEM_NOT_OWNED", BillingCodes.ITEM_NOT_OWNED, BillingClient.BillingResponseCode.ITEM_NOT_OWNED)
        chk("NETWORK_ERROR", BillingCodes.NETWORK_ERROR, BillingClient.BillingResponseCode.NETWORK_ERROR)
        chk("SERVICE_DISCONNECTED", BillingCodes.SERVICE_DISCONNECTED, BillingClient.BillingResponseCode.SERVICE_DISCONNECTED)
        chk("FEATURE_NOT_SUPPORTED", BillingCodes.FEATURE_NOT_SUPPORTED, BillingClient.BillingResponseCode.FEATURE_NOT_SUPPORTED)
        chk("STATE_UNSPECIFIED", BillingCodes.STATE_UNSPECIFIED, Purchase.PurchaseState.UNSPECIFIED_STATE)
        chk("STATE_PURCHASED", BillingCodes.STATE_PURCHASED, Purchase.PurchaseState.PURCHASED)
        chk("STATE_PENDING", BillingCodes.STATE_PENDING, Purchase.PurchaseState.PENDING)
        return bad
    }
}
