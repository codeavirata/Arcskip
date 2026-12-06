package com.android.billingclient.api
import android.app.Activity
import android.content.Context
// Play Billing Library 8 (com.android.billingclient:billing). Verified from the migration guides: enablePendingPurchases(PendingPurchasesParams),
// enableAutoServiceReconnection(), queryProductDetailsAsync listener returns QueryProductDetailsResult (a fetched list and an unfetched list).
// Recalled, NOT verified in this session: the remaining names below follow the library's long-standing API.
class BillingResult { val responseCode: Int = 0; val debugMessage: String = "" }
class PendingPurchasesParams private constructor() {
    class Builder { fun enableOneTimeProducts(): Builder = this; fun build(): PendingPurchasesParams = PendingPurchasesParams() }
    companion object { @JvmStatic fun newBuilder(): Builder = Builder() }
}
class Purchase {
    val products: List<String> = emptyList()
    val purchaseToken: String = ""
    val orderId: String? = null
    val purchaseState: Int = 0
    val isAcknowledged: Boolean = false
    object PurchaseState { const val UNSPECIFIED_STATE = 0; const val PURCHASED = 1; const val PENDING = 2 }
}
fun interface PurchasesUpdatedListener { fun onPurchasesUpdated(result: BillingResult, purchases: List<Purchase>?) }
interface BillingClientStateListener { fun onBillingSetupFinished(result: BillingResult); fun onBillingServiceDisconnected() }
fun interface PurchasesResponseListener { fun onQueryPurchasesResponse(result: BillingResult, purchases: List<Purchase>) }
fun interface AcknowledgePurchaseResponseListener { fun onAcknowledgePurchaseResponse(result: BillingResult) }
class ProductDetails {
    val productId: String = ""
    class OneTimePurchaseOfferDetails { val formattedPrice: String = "" }
    val oneTimePurchaseOfferDetails: OneTimePurchaseOfferDetails? = null
}
class QueryProductDetailsResult { val productDetailsList: List<ProductDetails> = emptyList(); val unfetchedProductList: List<Any> = emptyList() }
fun interface ProductDetailsResponseListener { fun onProductDetailsResponse(result: BillingResult, details: QueryProductDetailsResult) }
class QueryProductDetailsParams private constructor() {
    class Product private constructor() {
        class Builder { fun setProductId(id: String): Builder = this; fun setProductType(t: String): Builder = this; fun build(): Product = Product() }
        companion object { @JvmStatic fun newBuilder(): Builder = Builder() }
    }
    class Builder { fun setProductList(l: List<Product>): Builder = this; fun build(): QueryProductDetailsParams = QueryProductDetailsParams() }
    companion object { @JvmStatic fun newBuilder(): Builder = Builder() }
}
class QueryPurchasesParams private constructor() {
    class Builder { fun setProductType(t: String): Builder = this; fun build(): QueryPurchasesParams = QueryPurchasesParams() }
    companion object { @JvmStatic fun newBuilder(): Builder = Builder() }
}
class AcknowledgePurchaseParams private constructor() {
    class Builder { fun setPurchaseToken(t: String): Builder = this; fun build(): AcknowledgePurchaseParams = AcknowledgePurchaseParams() }
    companion object { @JvmStatic fun newBuilder(): Builder = Builder() }
}
class ConsumeParams private constructor() {
    class Builder { fun setPurchaseToken(t: String): Builder = this; fun build(): ConsumeParams = ConsumeParams() }
    companion object { @JvmStatic fun newBuilder(): Builder = Builder() }
}
fun interface ConsumeResponseListener { fun onConsumeResponse(result: BillingResult, purchaseToken: String) }
class BillingFlowParams private constructor() {
    class ProductDetailsParams private constructor() {
        class Builder { fun setProductDetails(d: ProductDetails): Builder = this; fun build(): ProductDetailsParams = ProductDetailsParams() }
        companion object { @JvmStatic fun newBuilder(): Builder = Builder() }
    }
    class Builder { fun setProductDetailsParamsList(l: List<ProductDetailsParams>): Builder = this; fun build(): BillingFlowParams = BillingFlowParams() }
    companion object { @JvmStatic fun newBuilder(): Builder = Builder() }
}
abstract class BillingClient {
    object BillingResponseCode {
        const val SERVICE_DISCONNECTED = -1; const val FEATURE_NOT_SUPPORTED = -2; const val OK = 0; const val USER_CANCELED = 1
        const val SERVICE_UNAVAILABLE = 2; const val BILLING_UNAVAILABLE = 3; const val ITEM_UNAVAILABLE = 4; const val DEVELOPER_ERROR = 5
        const val ERROR = 6; const val ITEM_ALREADY_OWNED = 7; const val ITEM_NOT_OWNED = 8; const val NETWORK_ERROR = 12
    }
    object ProductType { const val INAPP = "inapp"; const val SUBS = "subs" }
    abstract val isReady: Boolean
    abstract fun startConnection(l: BillingClientStateListener)
    abstract fun endConnection()
    abstract fun queryProductDetailsAsync(params: QueryProductDetailsParams, l: ProductDetailsResponseListener)
    abstract fun queryPurchasesAsync(params: QueryPurchasesParams, l: PurchasesResponseListener)
    abstract fun launchBillingFlow(activity: Activity, params: BillingFlowParams): BillingResult
    abstract fun acknowledgePurchase(params: AcknowledgePurchaseParams, l: AcknowledgePurchaseResponseListener)
    abstract fun consumeAsync(params: ConsumeParams, l: ConsumeResponseListener)
    class Builder {
        fun setListener(l: PurchasesUpdatedListener): Builder = this
        fun enablePendingPurchases(p: PendingPurchasesParams): Builder = this
        fun enableAutoServiceReconnection(): Builder = this
        fun build(): BillingClient = throw NotImplementedError()
    }
    companion object { @JvmStatic fun newBuilder(context: Context): Builder = Builder() }
}
