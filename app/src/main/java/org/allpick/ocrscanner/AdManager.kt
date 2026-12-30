package org.allpick.ocrscanner

import android.app.Activity
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.ads.AdError
import com.google.android.gms.ads.AdRequest
import com.google.android.gms.ads.FullScreenContentCallback
import com.google.android.gms.ads.LoadAdError
import com.google.android.gms.ads.interstitial.InterstitialAd
import com.google.android.gms.ads.interstitial.InterstitialAdLoadCallback
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Unified Pre-Use + Post-Use interstitial ad manager.
 * Always respects AdFreeBillingManager.isAdFree(context) and Robolectric test environments.
 */
object AdManager {

    private const val PRE_USE_COOLDOWN_MS = 30_000L
    private const val POST_USE_COOLDOWN_MS = 45_000L
    private const val PRE_USE_WAIT_TIMEOUT_MS = 2_200L

    private class PendingWaiter(
        val onAdResult: (InterstitialAd?) -> Unit,
        val cancelWithoutProceed: () -> Unit
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val pendingWaiters = CopyOnWriteArrayList<PendingWaiter>()

    @Volatile
    private var interstitialAd: InterstitialAd? = null

    @Volatile
    private var isLoading: Boolean = false

    @Volatile
    private var lastShownElapsedMs: Long = 0L

    fun preloadInterstitial(context: Context) {
        if (isRobolectric()) return
        val appCtx = context.applicationContext ?: context
        if (AdFreeBillingManager.isAdFree(appCtx)) {
            clearCachedAds()
            return
        }
        if (interstitialAd != null || isLoading) return

        isLoading = true
        runOnMain {
            if (AdFreeBillingManager.isAdFree(appCtx)) {
                isLoading = false
                clearCachedAds()
                return@runOnMain
            }
            try {
                InterstitialAd.load(
                    appCtx,
                    BuildConfig.ADMOB_INTERSTITIAL_ID,
                    AdRequest.Builder().build(),
                    object : InterstitialAdLoadCallback() {
                        override fun onAdLoaded(ad: InterstitialAd) {
                            isLoading = false
                            if (AdFreeBillingManager.isAdFree(appCtx)) {
                                interstitialAd = null
                                notifyPendingWaiters(null)
                                return
                            }
                            interstitialAd = ad
                            notifyPendingWaiters(ad)
                        }

                        override fun onAdFailedToLoad(error: LoadAdError) {
                            isLoading = false
                            interstitialAd = null
                            notifyPendingWaiters(null)
                        }
                    }
                )
            } catch (_: Throwable) {
                isLoading = false
                interstitialAd = null
                notifyPendingWaiters(null)
            }
        }
    }

    fun clearCachedAds() {
        interstitialAd = null
        notifyPendingWaiters(null)
    }

    /**
     * Pre-Use interstitial gate:
     * - Immediately proceeds when Robolectric, Ad-Free, or Activity is finishing/destroyed.
     * - First use (lastShownElapsedMs == 0L) has 0 cooldown; subsequent uses wait PRE_USE_COOLDOWN_MS (30s).
     * - If an ad is not yet ready, preloads and waits up to 2200ms before proceeding so UX never hangs.
     */
    fun showBeforeAction(activity: Activity, onProceed: () -> Unit) {
        val proceeded = AtomicBoolean(false)
        fun proceedOnce() {
            if (proceeded.compareAndSet(false, true)) {
                runOnMain {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        onProceed()
                    }
                }
            }
        }

        if (isRobolectric() ||
            AdFreeBillingManager.isAdFree(activity) ||
            activity.isFinishing ||
            activity.isDestroyed
        ) {
            proceedOnce()
            return
        }

        val now = SystemClock.elapsedRealtime()
        val isFirstUse = lastShownElapsedMs == 0L
        if (!isFirstUse && now - lastShownElapsedMs < PRE_USE_COOLDOWN_MS) {
            preloadInterstitial(activity)
            proceedOnce()
            return
        }

        val readyAd = interstitialAd
        if (readyAd != null) {
            interstitialAd = null
            showInterstitialNow(activity, readyAd) { proceedOnce() }
            return
        }

        val waiterRef = AtomicReference<PendingWaiter?>(null)
        val timeoutRunnable = Runnable {
            waiterRef.get()?.let { pendingWaiters.remove(it) }
            proceedOnce()
        }

        val waiter = PendingWaiter(
            onAdResult = { loadedAd ->
                mainHandler.removeCallbacks(timeoutRunnable)
                if (proceeded.get()) {
                    // Already timed out and proceeded; leave loadedAd cached if still present.
                } else if (loadedAd != null &&
                    !AdFreeBillingManager.isAdFree(activity) &&
                    !activity.isFinishing &&
                    !activity.isDestroyed
                ) {
                    if (interstitialAd === loadedAd) {
                        interstitialAd = null
                    }
                    showInterstitialNow(activity, loadedAd) { proceedOnce() }
                } else {
                    proceedOnce()
                }
            },
            cancelWithoutProceed = {
                mainHandler.removeCallbacks(timeoutRunnable)
                proceeded.set(true)
            }
        )

        waiterRef.set(waiter)
        pendingWaiters.add(waiter)
        mainHandler.postDelayed(timeoutRunnable, PRE_USE_WAIT_TIMEOUT_MS)
        preloadInterstitial(activity)
    }

    /**
     * Post-Use interstitial:
     * - Respects Ad-Free status and POST_USE_COOLDOWN_MS (45s).
     * - Shows immediately if cached and preloads the next ad.
     * - Always invokes onFinished once completed or skipped.
     */
    fun showAfterAction(activity: Activity, onFinished: () -> Unit = {}) {
        if (isRobolectric() ||
            AdFreeBillingManager.isAdFree(activity) ||
            activity.isFinishing ||
            activity.isDestroyed
        ) {
            onFinished()
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (lastShownElapsedMs != 0L && now - lastShownElapsedMs < POST_USE_COOLDOWN_MS) {
            preloadInterstitial(activity)
            onFinished()
            return
        }

        val readyAd = interstitialAd
        if (readyAd != null) {
            interstitialAd = null
            showInterstitialNow(activity, readyAd, onDone = onFinished)
        } else {
            preloadInterstitial(activity)
            onFinished()
        }
    }

    private fun showInterstitialNow(
        activity: Activity,
        ad: InterstitialAd,
        onDone: (() -> Unit)?
    ) {
        if (activity.isFinishing || activity.isDestroyed || AdFreeBillingManager.isAdFree(activity)) {
            onDone?.invoke()
            return
        }

        lastShownElapsedMs = SystemClock.elapsedRealtime()
        ad.fullScreenContentCallback = object : FullScreenContentCallback() {
            override fun onAdDismissedFullScreenContent() {
                ad.fullScreenContentCallback = null
                preloadInterstitial(activity)
                onDone?.invoke()
            }

            override fun onAdFailedToShowFullScreenContent(adError: AdError) {
                ad.fullScreenContentCallback = null
                preloadInterstitial(activity)
                onDone?.invoke()
            }
        }

        try {
            ad.show(activity)
        } catch (_: Throwable) {
            ad.fullScreenContentCallback = null
            preloadInterstitial(activity)
            onDone?.invoke()
        }
    }

    private fun notifyPendingWaiters(ad: InterstitialAd?) {
        runOnMain {
            val waiters = ArrayList(pendingWaiters)
            pendingWaiters.clear()
            if (waiters.isEmpty()) return@runOnMain
            // Only the first waiter consumes the result; cancel duplicate concurrent waiters
            // so rapid double-taps can never fire an action behind a showing interstitial.
            val first = waiters.first()
            for (i in 1 until waiters.size) {
                waiters[i].cancelWithoutProceed()
            }
            first.onAdResult(ad)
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
