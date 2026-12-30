package org.allpick.ocrscanner

import android.app.Activity
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Clean MaterialAlertDialog offering Monthly and Yearly Ad-Free subscription plans,
 * active subscription status badge, Manage Subscription link, and Restore Purchases action.
 */
object AdFreeDialog {

    private data class PlanCardViews(
        val card: LinearLayout,
        val priceView: TextView
    )

    fun show(activity: Activity): AlertDialog? {
        if (activity.isFinishing || activity.isDestroyed) return null

        val appCtx = activity.applicationContext ?: activity
        val d = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()
        val mainHandler = Handler(Looper.getMainLooper())

        val initiallySubscribed = AdFreeBillingManager.isAdFree(activity)
        var actionInFlight = false
        var restoreInFlight = false
        val unlockActionRunnable = Runnable { actionInFlight = false }

        val scrollView = ScrollView(activity).apply {
            isFillViewport = true
        }

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }

        val activeBadge = TextView(activity).apply {
            tag = "active_badge"
            text = activity.getString(R.string.ad_free_active_badge)
            setTextColor(Color.parseColor("#065F46"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#ECFDF5"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#10B981"))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(8)
            }
        }
        container.addView(activeBadge)

        val manageBtn = TextView(activity).apply {
            tag = "btn_manage_subscription"
            text = activity.getString(R.string.btn_manage_subscription)
            setTextColor(Color.parseColor("#0F172A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            gravity = Gravity.CENTER
            isClickable = true
            isFocusable = true
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#F1F5F9"))
                cornerRadius = dp(10).toFloat()
                setStroke(dp(1), Color.parseColor("#94A3B8"))
            }
            setPadding(dp(12), dp(10), dp(12), dp(10))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(12)
            }
            setOnClickListener {
                openManageSubscriptions(activity)
            }
        }
        container.addView(manageBtn)

        val subtitleTv = TextView(activity).apply {
            text = activity.getString(R.string.ad_free_dialog_subtitle)
            setTextColor(Color.parseColor("#475569"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f)
            setLineSpacing(dp(3).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = dp(14)
            }
        }
        container.addView(subtitleTv)

        val monthlyViews = buildPlanCard(
            activity = activity,
            cardTag = "card_monthly",
            priceTag = "price_monthly",
            dp = { dp(it) },
            title = activity.getString(R.string.ad_free_plan_monthly_title),
            price = AdFreeBillingManager.getMonthlyPriceText(activity),
            description = activity.getString(R.string.ad_free_plan_monthly_desc),
            badgeText = null,
            highlighted = false
        ) {
            if (AdFreeBillingManager.isAdFree(activity) || actionInFlight) return@buildPlanCard
            actionInFlight = true
            mainHandler.removeCallbacks(unlockActionRunnable)
            mainHandler.postDelayed(unlockActionRunnable, 1_500L)
            AdFreeBillingManager.launchSubscription(
                activity = activity,
                basePlanId = AdFreeBillingManager.BASE_PLAN_MONTHLY
            ) { message ->
                mainHandler.removeCallbacks(unlockActionRunnable)
                actionInFlight = false
                if (!activity.isFinishing && !activity.isDestroyed) {
                    Toast.makeText(appCtx, message, Toast.LENGTH_LONG).show()
                }
            }
        }
        container.addView(monthlyViews.card)

        val yearlyViews = buildPlanCard(
            activity = activity,
            cardTag = "card_yearly",
            priceTag = "price_yearly",
            dp = { dp(it) },
            title = activity.getString(R.string.ad_free_plan_yearly_title),
            price = AdFreeBillingManager.getYearlyPriceText(activity),
            description = activity.getString(R.string.ad_free_plan_yearly_desc),
            badgeText = activity.getString(R.string.ad_free_badge_50_off),
            highlighted = true
        ) {
            if (AdFreeBillingManager.isAdFree(activity) || actionInFlight) return@buildPlanCard
            actionInFlight = true
            mainHandler.removeCallbacks(unlockActionRunnable)
            mainHandler.postDelayed(unlockActionRunnable, 1_500L)
            AdFreeBillingManager.launchSubscription(
                activity = activity,
                basePlanId = AdFreeBillingManager.BASE_PLAN_YEARLY
            ) { message ->
                mainHandler.removeCallbacks(unlockActionRunnable)
                actionInFlight = false
                if (!activity.isFinishing && !activity.isDestroyed) {
                    Toast.makeText(appCtx, message, Toast.LENGTH_LONG).show()
                }
            }
        }
        (yearlyViews.card.layoutParams as LinearLayout.LayoutParams).topMargin = dp(10)
        container.addView(yearlyViews.card)

        val noteTv = TextView(activity).apply {
            tag = "auto_renew_note"
            text = activity.getString(R.string.ad_free_dialog_note)
            setTextColor(Color.parseColor("#64748B"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f)
            setLineSpacing(dp(2).toFloat(), 1f)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = dp(12)
            }
        }
        container.addView(noteTv)

        fun applySubscribedUi(subscribed: Boolean) {
            activeBadge.visibility = if (subscribed) View.VISIBLE else View.GONE
            manageBtn.visibility = if (subscribed) View.VISIBLE else View.GONE
            val canSubscribe = !subscribed
            monthlyViews.card.isEnabled = canSubscribe
            monthlyViews.card.isClickable = canSubscribe
            monthlyViews.card.isFocusable = canSubscribe
            monthlyViews.card.alpha = if (canSubscribe) 1f else 0.55f
            yearlyViews.card.isEnabled = canSubscribe
            yearlyViews.card.isClickable = canSubscribe
            yearlyViews.card.isFocusable = canSubscribe
            yearlyViews.card.alpha = if (canSubscribe) 1f else 0.55f
        }
        applySubscribedUi(initiallySubscribed)

        scrollView.addView(container)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.ad_free_dialog_title)
            .setView(scrollView)
            .setNeutralButton(R.string.ad_free_restore_purchases, null)
            .setNegativeButton(R.string.action_close, null)
            .create()

        val listener: (Boolean) -> Unit = { nowAdFree ->
            if (!activity.isFinishing && !activity.isDestroyed) {
                actionInFlight = false
                applySubscribedUi(nowAdFree)
                if (nowAdFree && dialog.isShowing && !initiallySubscribed) {
                    dialog.dismiss()
                }
            }
        }

        val priceListener: () -> Unit = {
            if (!activity.isFinishing && !activity.isDestroyed) {
                monthlyViews.priceView.text = AdFreeBillingManager.getMonthlyPriceText(activity)
                yearlyViews.priceView.text = AdFreeBillingManager.getYearlyPriceText(activity)
            }
        }

        AdFreeBillingManager.addListener(listener)
        AdFreeBillingManager.addPriceListener(priceListener)
        dialog.setOnDismissListener {
            mainHandler.removeCallbacks(unlockActionRunnable)
            AdFreeBillingManager.removeListener(listener)
            AdFreeBillingManager.removePriceListener(priceListener)
        }

        AdFreeBillingManager.refreshPurchases(activity)
        dialog.show()

        val restoreBtn = dialog.getButton(DialogInterface.BUTTON_NEUTRAL)
        restoreBtn?.setOnClickListener {
            if (restoreInFlight) return@setOnClickListener
            restoreInFlight = true
            restoreBtn.isEnabled = false
            AdFreeBillingManager.refreshPurchases(activity) { restored ->
                restoreInFlight = false
                if (!activity.isFinishing && !activity.isDestroyed) {
                    restoreBtn.isEnabled = true
                    val msgRes = if (restored) {
                        R.string.billing_restore_success
                    } else {
                        R.string.billing_restore_none
                    }
                    Toast.makeText(appCtx, appCtx.getString(msgRes), Toast.LENGTH_LONG).show()
                    if (restored && dialog.isShowing) {
                        dialog.dismiss()
                    }
                }
            }
        }

        return dialog
    }

    private fun openManageSubscriptions(activity: Activity) {
        try {
            val url = "https://play.google.com/store/account/subscriptions" +
                "?sku=${AdFreeBillingManager.PRODUCT_ID_AD_FREE}&package=${activity.packageName}"
            activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Throwable) {
        }
    }

    private fun buildPlanCard(
        activity: Activity,
        cardTag: String,
        priceTag: String,
        dp: (Int) -> Int,
        title: String,
        price: String,
        description: String,
        badgeText: String?,
        highlighted: Boolean,
        onClick: () -> Unit
    ): PlanCardViews {
        val card = LinearLayout(activity).apply {
            tag = cardTag
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
            background = GradientDrawable().apply {
                setColor(
                    if (highlighted) Color.parseColor("#EFF6FF") else Color.parseColor("#F8FAFC")
                )
                cornerRadius = dp(14).toFloat()
                setStroke(
                    dp(if (highlighted) 2 else 1),
                    if (highlighted) Color.parseColor("#1D4ED8") else Color.parseColor("#CBD5E1")
                )
            }
            setPadding(dp(16), dp(14), dp(16), dp(14))
            isClickable = true
            isFocusable = true
            setOnClickListener { onClick() }
        }

        val headerRow = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

        val titleTv = TextView(activity).apply {
            text = title
            setTextColor(Color.parseColor("#0F172A"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            setTypeface(typeface, Typeface.BOLD)
            layoutParams = LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1f
            )
        }
        headerRow.addView(titleTv)

        if (!badgeText.isNullOrBlank()) {
            val badgeTv = TextView(activity).apply {
                text = badgeText
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTypeface(typeface, Typeface.BOLD)
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#059669"))
                    cornerRadius = dp(99).toFloat()
                }
                setPadding(dp(9), dp(3), dp(9), dp(3))
            }
            headerRow.addView(badgeTv)
        }

        val priceTv = TextView(activity).apply {
            tag = priceTag
            text = price
            setTextColor(
                if (highlighted) Color.parseColor("#1D4ED8") else Color.parseColor("#0F172A")
            )
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
            setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(4), 0, dp(2))
        }

        val descTv = TextView(activity).apply {
            text = description
            setTextColor(Color.parseColor("#475569"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        }

        card.addView(headerRow)
        card.addView(priceTv)
        card.addView(descTv)
        return PlanCardViews(card = card, priceView = priceTv)
    }
}
