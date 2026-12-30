package org.allpick.ocrscanner

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.VisibleForTesting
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
import java.util.concurrent.CopyOnWriteArraySet

/**
 * Manages the unified Allpick Ad-Free subscription ("allpick_ad_free") with
 * "monthly" and "yearly" base plans via Google Play Billing Library 8.0.0.
 */
object AdFreeBillingManager {

    const val PRODUCT_ID_AD_FREE = "allpick_ad_free"
    const val BASE_PLAN_MONTHLY = "monthly"
    const val BASE_PLAN_YEARLY = "yearly"

    private const val PREFS_NAME = "allpick_billing_prefs"
    private const val KEY_IS_AD_FREE = "is_ad_free"
    private const val PURCHASE_IN_FLIGHT_TIMEOUT_MS = 15_000L
    private val ACK_RETRY_DELAYS_MS = longArrayOf(1_500L, 4_000L, 9_000L)

    @VisibleForTesting
    internal data class OfferCandidate(
        val basePlanId: String,
        val offerId: String?,
        val offerToken: String
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArraySet<(Boolean) -> Unit>()
    private val priceListeners = CopyOnWriteArraySet<() -> Unit>()
    private val connectionLock = Any()
    private val pendingConnectCallbacks = mutableListOf<(Boolean) -> Unit>()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var billingClient: BillingClient? = null

    @Volatile
    private var isConnecting: Boolean = false

    @Volatile
    private var purchaseInFlight: Boolean = false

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

    @Volatile
    private var pendingMessageCallback: ((String) -> Unit)? = null

    private val purchaseInFlightResetRunnable = Runnable {
        synchronized(connectionLock) {
            purchaseInFlight = false
            pendingMessageCallback = null
        }
    }

    private val purchasesUpdatedListener = PurchasesUpdatedListener { billingResult, purchases ->
        val ctx = appContext ?: return@PurchasesUpdatedListener
        val callback = clearPurchaseInFlightAndTakeCallback()
        handlePurchasesUpdatedInternal(ctx, billingResult.responseCode, purchases, callback)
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
        if (adFree) {
            AdManager.clearCachedAds()
        }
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

    fun addPriceListener(listener: () -> Unit) {
        priceListeners.add(listener)
    }

    fun removePriceListener(listener: () -> Unit) {
        priceListeners.remove(listener)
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
                if (adFreeProductDetails == null) {
                    queryProductDetails()
                }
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
        val appCtx = activity.applicationContext ?: activity
        appContext = appCtx

        if (isAdFree(appCtx)) {
            deliverMessage(onMessage, activity.getString(R.string.billing_already_subscribed))
            return
        }

        if (isRobolectric()) {
            deliverMessage(onMessage, activity.getString(R.string.billing_not_ready))
            return
        }

        val client = ensureClient(appCtx)
        if (!client.isReady) {
            connectIfNeeded(appCtx, onReady = null)
            deliverMessage(onMessage, activity.getString(R.string.billing_not_ready))
            return
        }

        val details = adFreeProductDetails
        val offerToken = when (basePlanId) {
            BASE_PLAN_MONTHLY -> monthlyOfferToken
            BASE_PLAN_YEARLY -> yearlyOfferToken
            else -> findBestOffer(details?.subscriptionOfferDetails.orEmpty(), basePlanId)?.offerToken
        }

        if (details == null || offerToken.isNullOrBlank()) {
            queryProductDetails()
            deliverMessage(onMessage, activity.getString(R.string.billing_not_ready))
            return
        }

        synchronized(connectionLock) {
            if (purchaseInFlight) return
            purchaseInFlight = true
            pendingMessageCallback = onMessage
        }
        mainHandler.removeCallbacks(purchaseInFlightResetRunnable)
        mainHandler.postDelayed(purchaseInFlightResetRunnable, PURCHASE_IN_FLIGHT_TIMEOUT_MS)

        val productDetailsParams = BillingFlowParams.ProductDetailsParams.newBuilder()
            .setProductDetails(details)
            .setOfferToken(offerToken)
            .build()

        val flowParams = BillingFlowParams.newBuilder()
            .setProductDetailsParamsList(listOf(productDetailsParams))
            .build()

        try {
            val result = client.launchBillingFlow(activity, flowParams)
            if (result.responseCode != BillingClient.BillingResponseCode.OK) {
                clearPurchaseInFlightAndTakeCallback()
                when (result.responseCode) {
                    BillingClient.BillingResponseCode.USER_CANCELED -> Unit
                    BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                        refreshPurchases(appCtx)
                        deliverMessage(onMessage, activity.getString(R.string.billing_already_subscribed))
                    }
                    else -> {
                        deliverMessage(onMessage, activity.getString(R.string.billing_launch_failed))
                    }
                }
            }
        } catch (_: Throwable) {
            clearPurchaseInFlightAndTakeCallback()
            deliverMessage(onMessage, activity.getString(R.string.billing_launch_failed))
        }
    }

    @VisibleForTesting
    internal fun handlePurchasesUpdatedForTest(
        context: Context,
        responseCode: Int,
        purchases: List<Purchase>?,
        onMessage: ((String) -> Unit)? = null
    ) {
        val appCtx = context.applicationContext ?: context
        appContext = appCtx
        clearPurchaseInFlightAndTakeCallback()
        handlePurchasesUpdatedInternal(appCtx, responseCode, purchases, onMessage)
    }

    @VisibleForTesting
    internal fun applyQueriedPurchasesForTest(
        context: Context,
        responseCode: Int,
        purchases: List<Purchase>?
    ) {
        val appCtx = context.applicationContext ?: context
        appContext = appCtx
        applyQueriedPurchasesInternal(appCtx, responseCode, purchases)
    }

    @VisibleForTesting
    internal fun selectOfferForBasePlanForTest(
        offers: List<OfferCandidate>,
        basePlanId: String
    ): OfferCandidate? {
        return offers.firstOrNull { it.basePlanId == basePlanId && it.offerId == null }
            ?: offers.firstOrNull { it.basePlanId == basePlanId }
    }

    @VisibleForTesting
    internal fun setCachedPricesForTest(monthly: String?, yearly: String?) {
        monthlyFormattedPrice = monthly
        yearlyFormattedPrice = yearly
        notifyPriceListeners()
    }

    @VisibleForTesting
    internal fun resetForTest(context: Context) {
        clearPurchaseInFlightAndTakeCallback()
        monthlyFormattedPrice = null
        yearlyFormattedPrice = null
        setAdFree(context, false)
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
        if (isRobolectric()) {
            onReady?.invoke(false)
            return
        }
        val client = ensureClient(appCtx)
        val shouldStartConnection: Boolean
        synchronized(connectionLock) {
            if (client.isReady) {
                shouldStartConnection = false
            } else {
                if (onReady != null) {
                    pendingConnectCallbacks.add(onReady)
                }
                if (isConnecting) {
                    return
                }
                isConnecting = true
                shouldStartConnection = true
            }
        }

        if (!shouldStartConnection) {
            if (adFreeProductDetails == null) {
                queryProductDetails()
            }
            onReady?.invoke(true)
            return
        }

        try {
            client.startConnection(object : BillingClientStateListener {
                override fun onBillingSetupFinished(billingResult: BillingResult) {
                    val ok = billingResult.responseCode == BillingClient.BillingResponseCode.OK
                    val callbacks = drainConnectCallbacks()
                    if (ok) {
                        queryProductDetails()
                        if (callbacks.isEmpty()) {
                            queryActivePurchases(appCtx, null)
                        }
                    }
                    invokeConnectCallbacks(callbacks, ok)
                }

                override fun onBillingServiceDisconnected() {
                    val callbacks = drainConnectCallbacks()
                    invokeConnectCallbacks(callbacks, false)
                }
            })
        } catch (_: Throwable) {
            val callbacks = drainConnectCallbacks()
            invokeConnectCallbacks(callbacks, false)
        }
    }

    private fun drainConnectCallbacks(): List<(Boolean) -> Unit> {
        synchronized(connectionLock) {
            isConnecting = false
            val callbacks = pendingConnectCallbacks.toList()
            pendingConnectCallbacks.clear()
            return callbacks
        }
    }

    private fun invokeConnectCallbacks(callbacks: List<(Boolean) -> Unit>, connected: Boolean) {
        for (cb in callbacks) {
            try {
                cb(connected)
            } catch (_: Throwable) {
            }
        }
    }

    private fun clearPurchaseInFlightAndTakeCallback(): ((String) -> Unit)? {
        mainHandler.removeCallbacks(purchaseInFlightResetRunnable)
        synchronized(connectionLock) {
            purchaseInFlight = false
            val cb = pendingMessageCallback
            pendingMessageCallback = null
            return cb
        }
    }

    private fun handlePurchasesUpdatedInternal(
        ctx: Context,
        responseCode: Int,
        purchases: List<Purchase>?,
        callback: ((String) -> Unit)?
    ) {
        when (responseCode) {
            BillingClient.BillingResponseCode.OK -> {
                var granted = false
                var hasPending = false
                for (purchase in purchases.orEmpty()) {
                    if (!purchase.products.contains(PRODUCT_ID_AD_FREE)) continue
                    when (purchase.purchaseState) {
                        Purchase.PurchaseState.PURCHASED -> {
                            granted = true
                            acknowledgeWithRetry(purchase, attempt = 0)
                        }
                        Purchase.PurchaseState.PENDING -> {
                            hasPending = true
                        }
                    }
                }
                if (granted) {
                    setAdFree(ctx, true)
                    deliverMessage(callback, ctx.getString(R.string.billing_purchase_success))
                } else if (hasPending) {
                    deliverMessage(callback, ctx.getString(R.string.billing_purchase_pending))
                }
            }
            BillingClient.BillingResponseCode.ITEM_ALREADY_OWNED -> {
                refreshPurchases(ctx)
                deliverMessage(callback, ctx.getString(R.string.billing_already_subscribed))
            }
            BillingClient.BillingResponseCode.USER_CANCELED -> {
                // Silent on user cancel
            }
            else -> {
                deliverMessage(callback, ctx.getString(R.string.billing_purchase_failed))
            }
        }
    }

    private fun applyQueriedPurchasesInternal(
        appCtx: Context,
        responseCode: Int,
        purchases: List<Purchase>?
    ): Boolean {
        if (responseCode != BillingClient.BillingResponseCode.OK) {
            return isAdFree(appCtx)
        }
        var hasActive = false
        for (purchase in purchases.orEmpty()) {
            if (purchase.products.contains(PRODUCT_ID_AD_FREE) &&
                purchase.purchaseState == Purchase.PurchaseState.PURCHASED
            ) {
                hasActive = true
                acknowledgeWithRetry(purchase, attempt = 0)
            }
        }
        setAdFree(appCtx, hasActive)
        return hasActive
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

                notifyPriceListeners()
            }
        } catch (_: Throwable) {
        }
    }

    private fun findBestOffer(
        offers: List<ProductDetails.SubscriptionOfferDetails>,
        basePlanId: String
    ): ProductDetails.SubscriptionOfferDetails? {
        return offers.firstOrNull { it.basePlanId == basePlanId && it.offerId == null }
            ?: offers.firstOrNull { it.basePlanId == basePlanId }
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
                val active = applyQueriedPurchasesInternal(appCtx, billingResult.responseCode, purchases)
                onComplete?.let { cb -> runOnMain { cb(active) } }
            }
        } catch (_: Throwable) {
            onComplete?.let { cb -> runOnMain { cb(isAdFree(appCtx)) } }
        }
    }

    private fun acknowledgeWithRetry(purchase: Purchase, attempt: Int = 0) {
        if (isRobolectric()) return
        if (purchase.purchaseState != Purchase.PurchaseState.PURCHASED || purchase.isAcknowledged) return
        val client = billingClient
        if (client == null || !client.isReady) {
            if (attempt < ACK_RETRY_DELAYS_MS.size) {
                val delayMs = ACK_RETRY_DELAYS_MS[attempt]
                mainHandler.postDelayed({
                    appContext?.let { ctx ->
                        connectIfNeeded(ctx) { connected ->
                            if (connected) {
                                acknowledgeWithRetry(purchase, attempt + 1)
                            }
                        }
                    }
                }, delayMs)
            }
            return
        }

        val ackParams = AcknowledgePurchaseParams.newBuilder()
            .setPurchaseToken(purchase.purchaseToken)
            .build()

        try {
            client.acknowledgePurchase(ackParams) { ackResult ->
                if (ackResult.responseCode != BillingClient.BillingResponseCode.OK &&
                    attempt < ACK_RETRY_DELAYS_MS.size
                ) {
                    val delayMs = ACK_RETRY_DELAYS_MS[attempt]
                    mainHandler.postDelayed({
                        acknowledgeWithRetry(purchase, attempt + 1)
                    }, delayMs)
                }
            }
        } catch (_: Throwable) {
            if (attempt < ACK_RETRY_DELAYS_MS.size) {
                val delayMs = ACK_RETRY_DELAYS_MS[attempt]
                mainHandler.postDelayed({
                    acknowledgeWithRetry(purchase, attempt + 1)
                }, delayMs)
            }
        }
    }

    private fun notifyListeners(adFree: Boolean) {
        runOnMain {
            for (listener in listeners) {
                try {
                    listener(adFree)
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun notifyPriceListeners() {
        runOnMain {
            for (listener in priceListeners) {
                try {
                    listener()
                } catch (_: Throwable) {
                }
            }
        }
    }

    private fun deliverMessage(callback: ((String) -> Unit)?, message: String) {
        if (callback == null) return
        runOnMain { callback(message) }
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
