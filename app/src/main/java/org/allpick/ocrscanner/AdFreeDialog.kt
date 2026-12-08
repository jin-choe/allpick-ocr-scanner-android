package org.allpick.ocrscanner

import android.app.Activity
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/**
 * Clean MaterialAlertDialog offering Monthly and Yearly Ad-Free subscription plans,
 * active subscription status badge, and Restore Purchases action.
 */
object AdFreeDialog {

    fun show(activity: Activity) {
        if (activity.isFinishing || activity.isDestroyed) return

        val d = activity.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * d).toInt()

        val isSubscribed = AdFreeBillingManager.isAdFree(activity)

        val scrollView = ScrollView(activity).apply {
            isFillViewport = true
        }

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(8))
        }

        if (isSubscribed) {
            val activeBadge = TextView(activity).apply {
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
                    bottomMargin = dp(12)
                }
            }
            container.addView(activeBadge)
        }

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

        val monthlyCard = buildPlanCard(
            activity = activity,
            dp = { dp(it) },
            title = activity.getString(R.string.ad_free_plan_monthly_title),
            price = AdFreeBillingManager.getMonthlyPriceText(activity),
            description = activity.getString(R.string.ad_free_plan_monthly_desc),
            badgeText = null,
            highlighted = false
        ) {
            AdFreeBillingManager.launchSubscription(
                activity = activity,
                basePlanId = AdFreeBillingManager.BASE_PLAN_MONTHLY
            ) { message ->
                Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
            }
        }
        container.addView(monthlyCard)

        val yearlyCard = buildPlanCard(
            activity = activity,
            dp = { dp(it) },
            title = activity.getString(R.string.ad_free_plan_yearly_title),
            price = AdFreeBillingManager.getYearlyPriceText(activity),
            description = activity.getString(R.string.ad_free_plan_yearly_desc),
            badgeText = activity.getString(R.string.ad_free_badge_50_off),
            highlighted = true
        ) {
            AdFreeBillingManager.launchSubscription(
                activity = activity,
                basePlanId = AdFreeBillingManager.BASE_PLAN_YEARLY
            ) { message ->
                Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
            }
        }
        (yearlyCard.layoutParams as LinearLayout.LayoutParams).topMargin = dp(10)
        container.addView(yearlyCard)

        val noteTv = TextView(activity).apply {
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

        scrollView.addView(container)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.ad_free_dialog_title)
            .setView(scrollView)
            .setNeutralButton(R.string.ad_free_restore_purchases) { _, _ ->
                AdFreeBillingManager.refreshPurchases(activity) { restored ->
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        val msgRes = if (restored) {
                            R.string.billing_restore_success
                        } else {
                            R.string.billing_restore_none
                        }
                        Toast.makeText(activity, msgRes, Toast.LENGTH_LONG).show()
                    }
                }
            }
            .setNegativeButton(R.string.action_close, null)
            .create()

        val listener: (Boolean) -> Unit = { nowAdFree ->
            if (nowAdFree && dialog.isShowing && !isSubscribed) {
                dialog.dismiss()
            }
        }
        AdFreeBillingManager.addListener(listener)
        dialog.setOnDismissListener {
            AdFreeBillingManager.removeListener(listener)
        }
        dialog.show()
    }

    private fun buildPlanCard(
        activity: Activity,
        dp: (Int) -> Int,
        title: String,
        price: String,
        description: String,
        badgeText: String?,
        highlighted: Boolean,
        onClick: () -> Unit
    ): LinearLayout {
        val card = LinearLayout(activity).apply {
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
        return card
    }
}
