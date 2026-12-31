package io.github.yourname.casapilot

import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import io.github.yourname.casapilot.browser.BrowserController
import io.github.yourname.casapilot.ui.CasaPilotApp
import io.github.yourname.casapilot.ui.theme.CasaPilotTheme

class MainActivity : ComponentActivity() {

    private lateinit var browser: BrowserController
    private lateinit var rootContainer: FrameLayout
    private lateinit var composeView: ComposeView

    private var fullscreenContainer: FrameLayout? = null
    private var fullscreenCallback: WebChromeClient.CustomViewCallback? = null
    private var savedOrientation: Int = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    private var lastBackPress = 0L
    private var backLongPressTriggered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        window.navigationBarColor = android.graphics.Color.TRANSPARENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }

        rootContainer = FrameLayout(this).apply {
            setBackgroundColor(0xFF080B12.toInt())
        }
        browser = BrowserController(this)
        browser.onShowCustomView = { view, callback -> enterFullscreen(view, callback) }
        browser.onHideCustomView = { exitFullscreen() }

        composeView = ComposeView(this).apply {
            setContent {
                CasaPilotTheme {
                    CasaPilotApp(browser)
                }
            }
        }
        rootContainer.addView(
            composeView,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(rootContainer)

        composeView.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) {
                updateEdgeGestureExclusion()
            }
        }
        composeView.post { updateEdgeGestureExclusion() }

        ViewCompat.setOnApplyWindowInsetsListener(rootContainer) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            browser.updateSystemInsets(bars.top, bars.bottom, bars.left, bars.right)
            insets
        }
        ViewCompat.requestApplyInsets(rootContainer)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (fullscreenContainer != null) {
                    exitFullscreen()
                    return
                }
                if (browser.drawerOpen) {
                    browser.drawerOpen = false
                    return
                }
                if (browser.goBack()) return

                val now = SystemClock.uptimeMillis()
                if (now - lastBackPress <= 2000L) {
                    finish()
                    return
                }
                lastBackPress = now
                Toast.makeText(
                    this@MainActivity,
                    R.string.back_again_to_exit,
                    Toast.LENGTH_SHORT
                ).show()
            }
        })
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode == KeyEvent.KEYCODE_BACK) {
            if (event.action == KeyEvent.ACTION_DOWN) {
                if (fullscreenContainer == null && event.repeatCount >= 4) {
                    backLongPressTriggered = true
                    browser.drawerOpen = true
                    return true
                }
            } else if (event.action == KeyEvent.ACTION_UP && backLongPressTriggered) {
                backLongPressTriggered = false
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    fun applyImmersiveMode(enabled: Boolean) {
        if (fullscreenContainer != null) return
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(rootContainer)
    }

    fun updateSystemBarIcons(darkIcons: Boolean) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.isAppearanceLightStatusBars = darkIcons
        controller.isAppearanceLightNavigationBars = darkIcons
    }

    fun setRootBackground(color: Int) {
        rootContainer.setBackgroundColor(color)
    }

    fun updateEdgeGestureExclusion() {
        if (!::composeView.isInitialized) return
        val width = composeView.width
        val height = composeView.height
        if (width <= 0 || height <= 0) return
        val rects = if (browser.handleHidden) {
            emptyList()
        } else {
            val density = resources.displayMetrics.density
            val edgeWidth = (EDGE_GESTURE_EXCLUSION_WIDTH_DP * density).toInt().coerceAtLeast(1)
            val left = if (browser.handleOnRight) (width - edgeWidth).coerceAtLeast(0) else 0
            listOf(Rect(left, 0, (left + edgeWidth).coerceAtMost(width), height))
        }
        ViewCompat.setSystemGestureExclusionRects(composeView, rects)
    }

    override fun onConfigurationChanged(newConfig: android.content.res.Configuration) {
        super.onConfigurationChanged(newConfig)
        composeView.post { updateEdgeGestureExclusion() }
    }

    private fun enterFullscreen(view: View, callback: WebChromeClient.CustomViewCallback) {
        if (fullscreenContainer != null) {
            callback.onCustomViewHidden()
            return
        }
        val parent = view.parent
        if (parent is ViewGroup) {
            parent.removeView(view)
        }
        val container = FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
        }
        container.addView(
            view,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        savedOrientation = requestedOrientation
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR

        fullscreenContainer = container
        fullscreenCallback = callback
        rootContainer.addView(
            container,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        composeView.visibility = View.GONE
        browser.setFullscreenVideo(true)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun exitFullscreen() {
        val container = fullscreenContainer ?: return
        val callback = fullscreenCallback
        fullscreenContainer = null
        fullscreenCallback = null

        container.removeAllViews()
        (container.parent as? ViewGroup)?.removeView(container)
        composeView.visibility = View.VISIBLE
        requestedOrientation = savedOrientation
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        browser.setFullscreenVideo(false)

        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (browser.immersive) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
        ViewCompat.requestApplyInsets(rootContainer)
        callback?.onCustomViewHidden()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        browser.onActivityResult(requestCode, resultCode, data)
    }

    override fun onResume() {
        super.onResume()
        browser.onResume()
    }

    override fun onPause() {
        browser.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        browser.destroy()
        super.onDestroy()
    }

    companion object {
        private const val EDGE_GESTURE_EXCLUSION_WIDTH_DP = 28f
    }
}
