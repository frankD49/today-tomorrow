package com.kosd.today.billing

import android.app.Activity
import android.content.Context
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.ProductDetailsResponseListener
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesResponseListener
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryProductDetailsResult
import com.android.billingclient.api.QueryPurchasesParams
import com.kosd.today.data.Preferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Play Billing wrapper for the non-consumable "ToDo TODAY Plus" unlock.
 *
 * Ownership model: a successful Play query is cached in [Preferences] so Plus
 * keeps working offline; every billing reconnect and every "Restore purchase"
 * tap re-queries Play and reconciles the cache.
 */
class BillingManager(private val context: Context, private val preferences: Preferences) {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val appContext = context.applicationContext

    private val _entitled = MutableStateFlow(false)
    val entitled: StateFlow<Boolean> = _entitled.asStateFlow()

    private val _price = MutableStateFlow<String?>(null)
    val price: StateFlow<String?> = _price.asStateFlow()

    private val _status = MutableStateFlow<String?>(null)
    val status: StateFlow<String?> = _status.asStateFlow()

    private var client: BillingClient? = null
    private var productDetails: ProductDetails? = null
    private var connected = false

    private val purchasesListener = PurchasesUpdatedListener { result, purchases ->
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK -> purchases?.forEach(::handlePurchase)
            BillingClient.BillingResponseCode.USER_CANCELED -> _status.value = null
            else -> _status.value = "Purchase failed (${result.debugMessage})"
        }
    }

    /** Connects to Play (if needed), refreshes ownership, and loads the price. */
    suspend fun start() {
        // Serve the cached entitlement immediately so Plus works offline.
        _entitled.value = preferences.flow.first().plusEntitled
        ensureClient()
        connect()
        refreshOwnership()
        loadPrice()
    }

    /** Re-queries Play for ownership — used on reconnect and "Restore purchase". */
    suspend fun refreshOwnership() {
        val billing = client ?: return
        if (!connected) { connect(); if (!connected) return }
        val purchases = queryPurchases(billing)
        val owns = purchases.any {
            it.products.contains(PRODUCT_ID) && it.purchaseState == Purchase.PurchaseState.PURCHASED
        }
        purchases.filter { it.purchaseState == Purchase.PurchaseState.PURCHASED && !it.isAcknowledged }
            .forEach(::acknowledge)
        setEntitled(owns)
    }

    /** Launches the Play purchase sheet for TODAY Plus. */
    fun purchase(activity: Activity) {
        val billing = client ?: run { _status.value = "Billing unavailable"; return }
        val details = productDetails ?: run {
            scope.launch {
                loadPrice()
                val d = productDetails
                if (d == null) _status.value = "Product unavailable" else launchFlow(activity, d)
            }
            return
        }
        launchFlow(activity, details)
    }

    private fun launchFlow(activity: Activity, details: ProductDetails) {
        val params = BillingFlowParams.newBuilder().setProductDetailsParamsList(listOf(
            BillingFlowParams.ProductDetailsParams.newBuilder()
                .setProductDetails(details)
                .build())).build()
        val result = client?.launchBillingFlow(activity, params)
        if (result?.responseCode != BillingClient.BillingResponseCode.OK) {
            _status.value = "Could not open purchase (${result?.debugMessage ?: "unavailable"})"
        }
    }

    private fun handlePurchase(purchase: Purchase) {
        if (!purchase.products.contains(PRODUCT_ID)) return
        if (purchase.purchaseState == Purchase.PurchaseState.PURCHASED) {
            if (!purchase.isAcknowledged) acknowledge(purchase)
            setEntitled(true)
        }
    }

    private fun acknowledge(purchase: Purchase) {
        val billing = client ?: return
        billing.acknowledgePurchase(
            AcknowledgePurchaseParams.newBuilder().setPurchaseToken(purchase.purchaseToken).build(),
            object : com.android.billingclient.api.AcknowledgePurchaseResponseListener {
                override fun onAcknowledgePurchaseResponse(result: BillingResult) {}
            })
    }

    private fun setEntitled(value: Boolean) {
        _entitled.value = value
        scope.launch { preferences.setPlusEntitled(value) }
    }

    private suspend fun loadPrice() {
        val billing = client ?: return
        if (!connected) { connect(); if (!connected) return }
        val params = QueryProductDetailsParams.newBuilder().setProductList(listOf(
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(PRODUCT_ID)
                .setProductType(BillingClient.ProductType.INAPP)
                .build())).build()
        val result = suspendCancellableCoroutine { cont ->
            billing.queryProductDetailsAsync(params, object : ProductDetailsResponseListener {
                override fun onProductDetailsResponse(
                    billingResult: BillingResult,
                    queryResult: QueryProductDetailsResult
                ) {
                    if (cont.isActive) {
                        cont.resume(
                            if (billingResult.responseCode == BillingClient.BillingResponseCode.OK)
                                queryResult.productDetailsList else emptyList()
                        )
                    }
                }
            })
        }
        productDetails = result.firstOrNull()
        _price.value = productDetails?.oneTimePurchaseOfferDetails?.formattedPrice
    }

    private suspend fun queryPurchases(billing: BillingClient): List<Purchase> =
        suspendCancellableCoroutine { cont ->
            billing.queryPurchasesAsync(
                QueryPurchasesParams.newBuilder().setProductType(BillingClient.ProductType.INAPP).build(),
                object : PurchasesResponseListener {
                    override fun onQueryPurchasesResponse(billingResult: BillingResult, purchasesList: List<Purchase>) {
                        if (cont.isActive) cont.resume(if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) purchasesList else emptyList())
                    }
                })
        }

    private fun ensureClient() {
        if (client != null) return
        client = BillingClient.newBuilder(appContext)
            .setListener(purchasesListener)
            .enablePendingPurchases(PendingPurchasesParams.newBuilder().enableOneTimeProducts().build())
            .build()
    }

    private suspend fun connect() = withContext(Dispatchers.IO) {
        if (connected) return@withContext
        suspendCancellableCoroutine { cont ->
            client?.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(result: BillingResult) {
                    connected = result.responseCode == BillingClient.BillingResponseCode.OK
                    if (cont.isActive) cont.resume(Unit)
                }
                override fun onBillingServiceDisconnected() { connected = false }
            })
        }
    }

    companion object {
        const val PRODUCT_ID = "today_plus"
    }
}
