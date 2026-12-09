package org.allpick.ocrscanner

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.android.billingclient.api.AcknowledgePurchaseParams
import com.android.billingclient.api.BillingClient
import com.android.billingclient.api.BillingClientStateListener
import com.android.billingclient.api.BillingFlowParams
import com.android.billingclient.api.BillingResult
import com.android.billingclient.api.PendingPurchasesParams
import com.android.billingclient.api.ProductDetails
import com.android.billingclient.api.Purchase
import com.android.billingclient.api.PurchasesUpdatedListener
import com.android.billingclient.api.QueryProductDetailsParams
import com.android.billingclient.api.QueryPurchasesParams
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Manages the unified Allpick Ad-Free subscription ("allpick_ad_free") with
 * "monthly" and "yearly" base plans via Google Play Billing Library 7.1.1.
 */
object AdFreeBillingManager {

    const val PRODUCT_ID_AD_FREE = "allpick_ad_free"
    const val BASE_PLAN_MONTHLY = "monthly"
    const val BASE_PLAN_YEARLY = "yearly"

    private const val PREFS_NAME = "allpick_billing_prefs"
    private const val KEY_IS_AD_FREE = "is_ad_free"

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(Boolean) -> Unit>()
    private val pendingConnectCallbacks = CopyOnWriteArrayList<(Boolean) -> Unit>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var billingClient: BillingClient? = null

    @Volatile
    private var isConnecting: Boolean = false

    @Volatile
    private var adFreeProductDetails: ProductDetails? = null

    @Volatile
    private var monthlyOfferToken: String? = null

    @Volatile
    private var yearlyOfferToken: String? = null

    @Volatile
    private var monthlyFormattedPrice: String? = null

    @Volatile
    private var yearlyFormattedPrice: String? = null

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        val ctx = appContext ?: return@PurchasesUpdatedListener
        when (billingResult.responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                val list = purchases.orEmpty()
                if (list.isNotEmpty()) {
                    val wasAdFree = isAdFree(ctx)
                    processPurchases(ctx, list, allowRevoke = false)
                    if (!wasAdFree && isAdFree(ctx)) {
                        runOnMain {
                            Toast.makeText(
                                ctx,
                                ctx.getString(R.string.billing_purchase_success),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                queryActivePurchases(ctx, null)
            }
            else -> Unit
        }
    }

    fun init(context: Context) {
        val appCtx = context.applicationContext ?: context
        appContext = appCtx

        if (isRobolectric()) return

        ensureClient(appCtx)
        connectIfNeeded(appCtx, onReady = null)
    }

    fun isAdFree(context: Context): Boolean {
        val appCtx = context.applicationContext ?: context
        return appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_IS_AD_FREE, false)
    }

    internal fun setAdFree(context: Context, adFree: Boolean) {
        val appCtx = context.applicationContext ?: context
        val prefs = appCtx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val previous = prefs.getBoolean(KEY_IS_AD_FREE, false)
        prefs.edit().putBoolean(KEY_IS_AD_FREE, adFree).apply()
        if (previous != adFree) {
            notifyListeners(adFree)
        }
    }

    fun addListener(listener: (Boolean) -> Unit) {
        listeners.add(listener)
    }

    fun removeListener(listener: (Boolean) -> Unit) {
        listeners.remove(listener)
    }

    fun getMonthlyPriceText(context: Context): String {
        val dynamic = monthlyFormattedPrice
        return if (!dynamic.isNullOrBlank()) {
            context.getString(R.string.ad_free_price_monthly_dynamic, dynamic)
        } else {
            context.getString(R.string.ad_free_price_monthly_fallback)
        }
    }

    fun getYearlyPriceText(context: Context): String {
        val dynamic = yearlyFormattedPrice
        return if (!dynamic.isNullOrBlank()) {
            context.getString(R.string.ad_free_price_yearly_dynamic, dynamic)
        } else {
            context.getString(R.string.ad_free_price_yearly_fallback)
        }
    }

    fun refreshPurchases(context: Context, onComplete: ((Boolean) -> Unit)? = null) {
        val appCtx = context.applicationContext ?: context
        appContext = appCtx

        if (isRobolectric()) {
            val current = isAdFree(appCtx)
            if (onComplete != null) {
                runOnMain { onComplete(current) }
            }
            return
        }

        ensureClient(appCtx)
        connectIfNeeded(appCtx) { connected ->
            if (connected) {
                queryProductDetails()
                queryActivePurchases(appCtx, onComplete)
            } else {
                val current = isAdFree(appCtx)
                if (onComplete != null) {
                    runOnMain { onComplete(current) }
                }
            }
        }
    }

    fun launchSubscription(
        activity: Activity,
        basePlanId: String,
        onMessage: (String) -> Unit
    ) {
        if (isAdFree(activity)) {
            onMessage(activity.getString(R.string.billing_already_subscribed))
            return
        }

        if (isRobolectric()) {
            onMessage(activity.getString(R.string.billing_not_ready))
            return
        }

        val appCtx = activity.applicationContext ?: activity
        appContext = appCtx
        val client = ensureClient(appCtx)
        val details = adFreeProductDetails
        val offerToken = when (basePlanId) {
            BASE_PLAN_MONTHLY -> monthlyOfferToken
            BASE_PLAN_YEARLY -> yearlyOfferToken
            else -> null
        }

        if (!client.isReady || details == null || offerToken == null || offerToken.isBlank()) {
            connectIfNeeded(appCtx) { connected ->
                if (connected) {
                    queryProductDetails()
                    queryActivePurchases(appCtx, null)
                }
            }
            onMessage(activity.getString(R.string.billing_not_ready))
            return
        }

        val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productDetailsParams))
            .build()

        val result = client.launchBillingFlow(activity, flowParams)
        when (result.responseCode) {
            BillingClient.BillingResponseCode.OK,
            BillingClient.BillingResponseCode.USER_CANCELED -> Unit
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                refreshPurchases(activity)
                onMessage(activity.getString(R.string.billing_already_subscribed))
            }
            else -> {
                onMessage(activity.getString(R.string.billing_launch_failed))
            }
        }
    }

    private fun ensureClient(appCtx: Context): BillingClient {
        billingClient?.let { return it }
        synchronized(this) {
            billingClient?.let { return it }
            val pendingParams = PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .enablePrepaidPlans()
                .build()
            val created = BillingClient.newBuilder(appCtx)
                .setListener(purchasesUpdatedListener)
                .enablePendingPurchases(pendingParams)
                .build()
            billingClient = created
            return created
        }
    }

    private fun connectIfNeeded(appCtx: Context, onReady: ((Boolean) -> Unit)?) {
        val client = billingClient ?: ensureClient(appCtx)
        if (client.isReady) {
            if (adFreeProductDetails == null) {
                queryProductDetails()
            }
            onReady?.invoke(true)
            return
        }
        if (onReady != null) {
            pendingConnectCallbacks.add(onReady)
        }
        if (isConnecting) {
            return
        }
        isConnecting = true
        try {
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    isConnecting = false
                    val ok = billingResult.responseCode == BillingClient.BillingResponseCode.OK
                    if (ok) {
                        queryProductDetails()
                        queryActivePurchases(appCtx, null)
                    }
                    drainConnectCallbacks(ok)
                }

                override fun onBillingServiceDisconnected() {
                    isConnecting = false
                    drainConnectCallbacks(false)
                }
            })
        } catch (_: Throwable) {
            isConnecting = false
            drainConnectCallbacks(false)
        }
    }

    private fun drainConnectCallbacks(connected: Boolean) {
        val callbacks = ArrayList(pendingConnectCallbacks)
        pendingConnectCallbacks.clear()
        for (cb in callbacks) {
            cb(connected)
        }
    }

    private fun queryProductDetails() {
        val client = billingClient ?: return
        if (!client.isReady) return

        val productList = listOf(
            QueryProductDetailsParams.Product.newBuilder()
                .setProductId(PRODUCT_ID_AD_FREE)
                .setProductType(BillingClient.ProductType.SUBS)
                .build()
        )
        val params = QueryProductDetailsParams.newBuilder()
            .setProductList(productList)
            .build()

        try {
            client.queryProductDetailsAsync(params) { billingResult, queryResult ->
                if (billingResult.responseCode != BillingClient.BillingResponseCode.OK) {
                    return@queryProductDetailsAsync
                }
                val productDetailsList = queryResult.productDetailsList
                val details = productDetailsList.firstOrNull { it.productId == PRODUCT_ID_AD_FREE }
                    ?: return@queryProductDetailsAsync
                adFreeProductDetails = details

                val offers = details.subscriptionOfferDetails.orEmpty()
                val monthlyOffer = findBestOffer(offers, BASE_PLAN_MONTHLY)
                val yearlyOffer = findBestOffer(offers, BASE_PLAN_YEARLY)

                monthlyOfferToken = monthlyOffer?.offerToken
                yearlyOfferToken = yearlyOffer?.offerToken
                monthlyFormattedPrice =
                    monthlyOffer?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
                yearlyFormattedPrice =
                    yearlyOffer?.pricingPhases?.pricingPhaseList?.lastOrNull()?.formattedPrice
            }
        } catch (_: Throwable) {
        }
    }

    private fun findBestOffer(
        offers: List<ProductDetails.SubscriptionOfferDetails>,
        basePlanId: String
    ): ProductDetails.SubscriptionOfferDetails? {
        val matching = offers.filter { it.basePlanId == basePlanId }
        return matching.firstOrNull { it.offerId == null } ?: matching.firstOrNull()
    }

    private fun queryActivePurchases(appCtx: Context, onComplete: ((Boolean) -> Unit)?) {
        val client = billingClient ?: run {
            onComplete?.let { cb -> runOnMain { cb(isAdFree(appCtx)) } }
            return
        }
        if (!client.isReady) {
            onComplete?.let { cb -> runOnMain { cb(isAdFree(appCtx)) } }
            return
        }

        val params = QueryPurchasesParams.newBuilder()
            .setProductType(BillingClient.ProductType.SUBS)
            .build()

        try {
            client.queryPurchasesAsync(params) { billingResult, purchases ->
                if (billingResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    processPurchases(appCtx, purchases, allowRevoke = true)
                }
                val active = isAdFree(appCtx)
                onComplete?.let { cb -> runOnMain { cb(active) } }
            }
        } catch (_: Throwable) {
            onComplete?.let { cb -> runOnMain { cb(isAdFree(appCtx)) } }
        }
    }

    private fun processPurchases(
        appCtx: Context,
        purchases: List<Purchase>,
        allowRevoke: Boolean
    ) {
        val activeMatching = purchases.filter { purchase ->
            purchase.products.contains(PRODUCT_ID_AD_FREE) &&
                purchase.purchaseState == Purchase.PurchaseState.PURCHASED
        }

        for (purchase in activeMatching) {
            if (!purchase.isAcknowledged) {
                acknowledgePurchase(appCtx, purchase)
            }
        }

        if (activeMatching.isNotEmpty()) {
            setAdFree(appCtx, true)
        } else if (allowRevoke) {
            setAdFree(appCtx, false)
        }
    }

    private fun acknowledgePurchase(appCtx: Context, purchase: Purchase) {
        val client = billingClient ?: return
        if (!client.isReady) return

        val ackParams = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()

        try {
            client.acknowledgePurchase(ackParams) { ackResult ->
                if (ackResult.responseCode == BillingClient.BillingResponseCode.OK) {
                    setAdFree(appCtx, true)
                }
            }
        } catch (_: Throwable) {
        }
    }

    private fun notifyListeners(adFree: Boolean) {
        runOnMain {
            for (listener in listeners) {
                listener(adFree)
            }
        }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }

    private fun isRobolectric(): Boolean {
        return (Build.FINGERPRINT ?: "").contains("robolectric", ignoreCase = true)
    }
}
