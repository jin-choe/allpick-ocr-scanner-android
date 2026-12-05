package org.allpick.ocrscanner

import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import kotlin.math.max

/**
 * Android 15/16 Edge-to-Edge WindowInsets helper.
 *
 * - Draws behind system bars via WindowCompat.setDecorFitsSystemWindows(window, false)
 * - Configures status and navigation bar icon contrast for the app's header/footer colors
 * - Applies systemBars() | displayCutout() (and optional ime()) padding relative to the
 *   view's initial padding so repeated WindowInsets dispatches never compound padding.
 */
object SystemBarsHelper {

    /**
     * @param isLightStatusBar false for dark status bar background (white icons),
     *                         true for light status bar background (dark icons).
     * @param isLightNavigationBar true for light navigation bar background (dark icons),
     *                             false for dark navigation bar background (white icons).
     */
    fun enableEdgeToEdge(
        window: Window,
        isLightStatusBar: Boolean = false,
        isLightNavigationBar: Boolean = true
    ) {
        WindowCompat.setDecorFitsSystemWindows(window, false)

        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = Color.TRANSPARENT
            window.navigationBarColor =
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O || !isLightNavigationBar) {
                    Color.TRANSPARENT
                } else {
                    Color.parseColor("#66000000")
                }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                } else {
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }

        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.isAppearanceLightStatusBars = isLightStatusBar
        controller.isAppearanceLightNavigationBars = isLightNavigationBar
    }

    /**
     * Applies WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
     * padding to [view] using its initial padding captured once (no compounding on re-dispatch).
     */
    fun applyInsets(
        view: View,
        applyTop: Boolean = false,
        applyBottom: Boolean = false,
        applyLeft: Boolean = true,
        applyRight: Boolean = true,
        includeIme: Boolean = false
    ) {
        val initialLeft = view.paddingLeft
        val initialTop = view.paddingTop
        val initialRight = view.paddingRight
        val initialBottom = view.paddingBottom

        ViewCompat.setOnApplyWindowInsetsListener(view) { v, windowInsets ->
            val bars = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            val imeBottom = if (includeIme) {
                windowInsets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            } else {
                0
            }

            val leftInset = if (applyLeft) bars.left else 0
            val topInset = if (applyTop) bars.top else 0
            val rightInset = if (applyRight) bars.right else 0
            val bottomInset = if (applyBottom) max(bars.bottom, imeBottom) else 0

            v.setPadding(
                initialLeft + leftInset,
                initialTop + topInset,
                initialRight + rightInset,
                initialBottom + bottomInset
            )
            windowInsets
        }

        if (view.isAttachedToWindow) {
            ViewCompat.requestApplyInsets(view)
        } else {
            view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    v.removeOnAttachStateChangeListener(this)
                    ViewCompat.requestApplyInsets(v)
                }

                override fun onViewDetachedFromWindow(v: View) = Unit
            })
        }
    }
}
