package com.chen.classtable

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import android.os.Build
import android.view.View
import android.view.Window
import android.view.WindowManager
import android.widget.ScrollView
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.util.WeakHashMap

/**
 * Project-wide system bar and content inset policy.
 *
 * Android 9+ is edge-to-edge. Android 5-8.1 keeps conventional system bars and does not apply
 * manual content insets, so platform decor fitting remains the single owner of that space.
 */
object SystemBarInsets {

    private const val MIN_EDGE_TO_EDGE_API = Build.VERSION_CODES.P

    data class Values(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    ) {
        companion object {
            val ZERO = Values(0, 0, 0, 0)
        }
    }

    private data class PaddingSnapshot(
        val left: Int,
        val top: Int,
        val right: Int,
        val bottom: Int
    )

    /**
     * Declares which sides of a view are allowed to consume system insets.
     *
     * A view can be split across surfaces, for example a page consumes the top inset while the
     * bottom navigation consumes the bottom inset. Every target owns a single snapshot of its XML
     * padding, so repeated inset dispatch replaces the generated padding instead of adding to it.
     */
    data class PaddingTarget(
        val view: View,
        val left: Boolean = true,
        val top: Boolean = true,
        val right: Boolean = true,
        val bottom: Boolean = true
    )

    private val basePaddings = WeakHashMap<View, PaddingSnapshot>()

    fun supportsEdgeToEdge(): Boolean = Build.VERSION.SDK_INT >= MIN_EDGE_TO_EDGE_API

    /** Called once by BaseActivity after AppCompat has initialized its window. */
    fun configureActivityWindow(activity: ComponentActivity) {
        if (supportsEdgeToEdge()) {
            val style = SystemBarStyle.auto(
                lightScrim = Color.TRANSPARENT,
                darkScrim = Color.TRANSPARENT
            ) { isNightMode(activity) }
            activity.enableEdgeToEdge(
                statusBarStyle = style,
                navigationBarStyle = style
            )
            configureEdgeToEdgeDecor(activity.window)
        } else {
            configureLegacyWindow(activity.window)
        }
    }

    /** Dialog windows cannot use Activity.enableEdgeToEdge(), but follow the same policy. */
    fun configureDialogWindow(window: Window) {
        if (supportsEdgeToEdge()) {
            // Dialogs do not have Activity.enableEdgeToEdge(), so they must own this call.
            WindowCompat.setDecorFitsSystemWindows(window, false)
            configureEdgeToEdgeDecor(window)
        } else {
            configureLegacyWindow(window)
        }
    }

    @Suppress("DEPRECATION")
    private fun configureEdgeToEdgeDecor(window: Window) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        window.clearFlags(
            WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS or
                WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION
        )
        window.statusBarColor = Color.TRANSPARENT
        window.navigationBarColor = Color.TRANSPARENT
        window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            } else {
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        applySystemBarAppearance(window, window.context)
    }

    @Suppress("DEPRECATION")
    private fun configureLegacyWindow(window: Window) {
        WindowCompat.setDecorFitsSystemWindows(window, true)
        window.statusBarColor = Color.BLACK
        window.navigationBarColor = Color.BLACK
        applySystemBarAppearance(window, window.context)
    }

    fun applySystemBarAppearance(activity: ComponentActivity) {
        applySystemBarAppearance(activity.window, activity)
    }

    fun applySystemBarAppearance(window: Window, context: Context) {
        val useDarkIcons = supportsEdgeToEdge() && !isNightMode(context)
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = useDarkIcons
            isAppearanceLightNavigationBars = useDarkIcons
        }
    }

    private fun isNightMode(context: Context): Boolean =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

    /**
     * Resolve status, navigation, cutout and IME independently, then take max() per side.
     * This avoids the common mistake of adding navigationBars.bottom and ime.bottom together.
     */
    fun resolve(windowInsets: WindowInsetsCompat, includeIme: Boolean): Values {
        if (!supportsEdgeToEdge()) return Values.ZERO
        val status = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars())
        val navigation = windowInsets.getInsets(WindowInsetsCompat.Type.navigationBars())
        val cutout = windowInsets.getInsets(WindowInsetsCompat.Type.displayCutout())
        val ime = if (includeIme && windowInsets.isVisible(WindowInsetsCompat.Type.ime())) {
            windowInsets.getInsets(WindowInsetsCompat.Type.ime())
        } else {
            Insets.NONE
        }
        return Values(
            left = maxOf(status.left, navigation.left, cutout.left, ime.left),
            top = maxOf(status.top, navigation.top, cutout.top, ime.top),
            right = maxOf(status.right, navigation.right, cutout.right, ime.right),
            bottom = maxOf(status.bottom, navigation.bottom, cutout.bottom, ime.bottom)
        )
    }

    /**
     * Add safe-area padding to a content container while preserving the XML padding.
     * WindowInsets are returned unchanged so other interested views can still observe them.
     */
    fun applyContentInsets(
        content: View,
        includeIme: Boolean = true,
        windowRoot: View = content,
        onInsetsApplied: ((Values) -> Unit)? = null
    ) {
        val insetTarget = if (content is ScrollView && content.childCount > 0) {
            content.getChildAt(0)
        } else {
            content
        }
        applyTargetedInsets(
            root = windowRoot,
            targets = listOf(PaddingTarget(insetTarget)),
            includeIme = includeIme,
            onInsetsApplied = onInsetsApplied
        )
    }

    /**
     * Toolbar pages keep the scroll view full-height so its content can draw behind the system
     * bars while scrolling. The toolbar itself provides the opaque top edge; only its content is
     * moved below the status bar/cutout.
     */
    fun applyToolbarPageInsets(
        windowRoot: View,
        contentRoot: View,
        toolbarContainer: View,
        scrollContent: View,
        includeIme: Boolean,
        onInsetsApplied: ((Values) -> Unit)? = null
    ) {
        val scrollTarget = if (scrollContent is ScrollView && scrollContent.childCount > 0) {
            scrollContent.getChildAt(0)
        } else {
            scrollContent
        }
        applyTargetedInsets(
            root = windowRoot,
            targets = listOf(
                PaddingTarget(
                    contentRoot,
                    top = false,
                    bottom = false
                ),
                PaddingTarget(
                    toolbarContainer,
                    left = false,
                    right = false,
                    bottom = false
                ),
                PaddingTarget(
                    scrollTarget,
                    top = false,
                    left = false,
                    right = false
                )
            ),
            includeIme = includeIme,
            onInsetsApplied = onInsetsApplied
        )
    }

    /**
     * Apply one resolved inset set to multiple views, allowing each view to opt into individual
     * edges. This is the only install point for a window's inset listener; fragments, pages and
     * child containers must not install another system-bar listener for the same surface.
     */
    fun applyTargetedInsets(
        root: View,
        targets: List<PaddingTarget>,
        includeIme: Boolean = true,
        onInsetsApplied: ((Values) -> Unit)? = null
    ) {
        if (!supportsEdgeToEdge()) return
        targets.forEach { target ->
            basePaddings.getOrPut(target.view) {
                PaddingSnapshot(
                    left = target.view.paddingLeft,
                    top = target.view.paddingTop,
                    right = target.view.paddingRight,
                    bottom = target.view.paddingBottom
                )
            }
        }
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, windowInsets ->
            val safe = resolve(windowInsets, includeIme)
            targets.forEach { target ->
                val base = basePaddings[target.view] ?: return@forEach
                target.view.setPadding(
                    base.left + if (target.left) safe.left else 0,
                    base.top + if (target.top) safe.top else 0,
                    base.right + if (target.right) safe.right else 0,
                    base.bottom + if (target.bottom) safe.bottom else 0
                )
            }
            onInsetsApplied?.invoke(safe)
            windowInsets
        }
        requestInsetsWhenAttached(root)
    }

    /**
     * The first dispatch can occur before a newly inflated root is attached and contains zero
     * navigation bar insets. Request another pass as soon as the root owns a real window.
     */
    private fun requestInsetsWhenAttached(root: View) {
        if (root.isAttachedToWindow) {
            ViewCompat.requestApplyInsets(root)
            return
        }
        root.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                view.removeOnAttachStateChangeListener(this)
                ViewCompat.requestApplyInsets(view)
            }

            override fun onViewDetachedFromWindow(view: View) {
                view.removeOnAttachStateChangeListener(this)
            }
        })
    }
}
