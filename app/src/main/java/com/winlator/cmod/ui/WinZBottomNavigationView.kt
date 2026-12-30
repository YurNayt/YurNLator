package com.winlator.cmod.ui

import com.winlator.cmod.ui.theme.WinlatorThemeManager
import com.winlator.cmod.ui.theme.applyLabelOutline
import com.winlator.cmod.ui.theme.avoidRectStroke
import androidx.core.view.descendants
import android.animation.ValueAnimator
import android.view.animation.DecelerateInterpolator
import android.content.Context
import android.content.ContextWrapper
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Path
import android.widget.FrameLayout
import android.graphics.drawable.GradientDrawable
import android.util.AttributeSet
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.core.graphics.ColorUtils
import androidx.core.view.ViewCompat
import androidx.compose.ui.unit.dp
import androidx.preference.PreferenceManager
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.winlator.cmod.ContainersFragment
import com.winlator.cmod.FileManagerFragment
import com.winlator.cmod.InputControlsFragment
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.SettingsFragment
import com.winlator.cmod.ShortcutsFragment
import com.winlator.cmod.store.StoresFragment
import com.winlator.cmod.ui.theme.WinlatorLegacyTheme
import com.winlator.cmod.ui.theme.accentOutlineColor

internal val NavigationIconHighlightWidth = 56.dp
internal val NavigationIconHighlightHeight = 32.dp
internal const val NavigationIconHighlightAlpha = 0.14f

@Composable
internal fun bottomNavigationContentInset(): Dp {
    val inset = WinZBottomNavigationView.contentInsetPx(LocalContext.current, LocalConfiguration.current.orientation)
    return with(LocalDensity.current) { inset.toDp() }
}

// Draw outside the navigation view without unclipping its children or the main screens.
class MainWindowLayout(context: Context, attrs: AttributeSet) : FrameLayout(context, attrs) {
    private var wallpaper: android.graphics.Bitmap? = null
    private val wallpaperPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val destination = android.graphics.RectF()
    private var wallpaperRotation = 0

    // Crop once across the tabs and rail, even when their content insets differ.
    internal fun setLandscapeWallpaper(image: android.graphics.Bitmap?, opacity: Int, rotation: Int) {
        val alpha = opacity.coerceIn(0, 100) * 255 / 100
        if (wallpaper === image && wallpaperPaint.alpha == alpha && wallpaperRotation == rotation) return
        wallpaperRotation = rotation
        wallpaper = image
        wallpaperPaint.alpha = alpha
        setWillNotDraw(image == null)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val image = wallpaper ?: return
        com.winlator.cmod.ui.theme.drawWallpaper(canvas, image, width.toFloat(), height.toFloat(),
            wallpaperRotation, wallpaperPaint, destination)
    }

    override fun drawChild(canvas: Canvas, child: View, drawingTime: Long): Boolean {
        if (child is WinZBottomNavigationView && child.visibility == View.VISIBLE) {
            child.drawPanelShadow(canvas)
        }
        return super.drawChild(canvas, child, drawingTime)
    }
}

class WinZBottomNavigationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = com.google.android.material.R.attr.bottomNavigationStyle
) : BottomNavigationView(context, attrs, defStyleAttr) {

    private val preferences = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
    private val themeListener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ ->
        post { if (isAttachedToWindow) refreshPalette() }
    }
    private val panelBackground = GradientDrawable()
    private val iconBounds = Rect()
    private var highlightedId = View.NO_ID
    private var highlightX = 0f
    private val highlightMotion = ValueAnimator().apply {
        duration = 150L
        interpolator = DecelerateInterpolator()
        addUpdateListener {
            highlightX = it.animatedValue as Float
            invalidate()
        }
    }
    private val iconHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    private val shadowPath = Path()
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private var shadowIntensity = 0f

    init {
        elevation = 0f
        backgroundTintList = null
        background = panelBackground
        clipToOutline = true
        itemRippleColor = null
        itemBackground = null
        ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
            view.setPadding(0, 0, 0, 0)
            insets
        }
        setPadding(0, 0, 0, 0)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        preferences.registerOnSharedPreferenceChangeListener(themeListener)
        refreshPalette()
        setPadding(0, 0, 0, 0)
        ViewCompat.requestApplyInsets(this)
        post { restoreForCurrentOrientation() }
    }

    override fun onDetachedFromWindow() {
        highlightMotion.cancel()
        highlightedId = View.NO_ID
        preferences.unregisterOnSharedPreferenceChangeListener(themeListener)
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(windowVisibility: Int) {
        super.onWindowVisibilityChanged(windowVisibility)
        if (windowVisibility == View.VISIBLE) {
            post { restoreForCurrentOrientation() }
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus) {
            invalidate()
            post { restoreForCurrentOrientation() }
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        highlightMotion.cancel()
        highlightedId = View.NO_ID
        refreshPalette()
        post {
            if (newConfig.orientation == Configuration.ORIENTATION_PORTRAIT) {
                restoreForCurrentOrientation()
            }
        }
    }

    private fun refreshPalette() {
        val primary = WinlatorLegacyTheme.primary(context)
        val density = resources.displayMetrics.density
        val checked = intArrayOf(android.R.attr.state_checked)
        val inactiveColor = WinlatorLegacyTheme.onSurfaceVariant(context)
        itemIconTintList = ColorStateList(
            arrayOf(checked, intArrayOf()),
            intArrayOf(primary, inactiveColor)
        )
        itemTextColor = ColorStateList.valueOf(inactiveColor)
        val appearance = WinlatorThemeManager.appearance(context)
        descendants.filterIsInstance<android.widget.TextView>().forEach { it.applyLabelOutline(appearance) }
        panelBackground.cornerRadius = if (avoidRectStroke && appearance.panelRadius == 0) .25f else appearance.panelRadius * density
        val panelColor = appearance.panelColor.takeIf { it != 0 } ?: WinlatorLegacyTheme.background(context)
        panelBackground.setColor(ColorUtils.setAlphaComponent(panelColor, (255 * WinlatorLegacyTheme.navigationOpacity(context) / 100f).toInt()))
        iconHighlightPaint.color = ColorUtils.setAlphaComponent(
            primary, (255 * NavigationIconHighlightAlpha).toInt()
        )
        shadowPaint.color = appearance.panelShadowColor
        shadowIntensity = if (appearance.panelShadowEnabled) appearance.panelShadowIntensity / 100f else 0f
        outlinePaint.strokeWidth = if (appearance.panelOutlineEnabled) appearance.panelOutlineWidth * density else 0f
        outlinePaint.color = if (appearance.panelOutlineCustomColor) appearance.panelOutlineColor
            else accentOutlineColor(WinlatorLegacyTheme.outlineVariant(context), primary)
        invalidateOutline()
        invalidate()
        (parent as? View)?.invalidate()
    }

    internal fun drawPanelShadow(canvas: Canvas) {
        if (shadowIntensity <= 0f || width == 0 || height == 0) return
        val density = resources.displayMetrics.density
        val radius = panelBackground.cornerRadius
        shadowPath.rewind()
        shadowPath.addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), radius, radius, Path.Direction.CW)
        val saved = canvas.save()
        canvas.translate(x, y)
        canvas.clipOutPath(shadowPath)
        canvas.translate(0f, 1.5f * density)
        val baseAlpha = shadowPaint.alpha
        for (i in 0 until 6) {
            shadowPaint.strokeWidth = (i + 1) * 1.5f * density
            shadowPaint.alpha = (baseAlpha * alpha * shadowIntensity * (6 - i) * .05f).toInt()
            canvas.drawPath(shadowPath, shadowPaint)
        }
        shadowPaint.alpha = baseAlpha
        canvas.restoreToCount(saved)
    }

    override fun dispatchDraw(canvas: Canvas) {
        val density = resources.displayMetrics.density
        drawSelectedIconHighlight(canvas, density)
        super.dispatchDraw(canvas)
        if (outlinePaint.strokeWidth == 0f) return
        val inset = outlinePaint.strokeWidth / 2f
        val radius = (panelBackground.cornerRadius - inset).coerceAtLeast(0f)
        if (avoidRectStroke && radius == 0f) {
            val w = width.toFloat()
            val h = height.toFloat()
            val edge = outlinePaint.strokeWidth.coerceAtMost(minOf(w, h) / 2f)
            outlinePaint.style = Paint.Style.FILL
            canvas.drawRect(0f, 0f, w, edge, outlinePaint)
            canvas.drawRect(0f, h - edge, w, h, outlinePaint)
            canvas.drawRect(0f, edge, edge, h - edge, outlinePaint)
            canvas.drawRect(w - edge, edge, w, h - edge, outlinePaint)
            outlinePaint.style = Paint.Style.STROKE
        } else {
            canvas.drawRoundRect(inset, inset, width - inset, height - inset, radius, radius, outlinePaint)
        }
    }

    private fun drawSelectedIconHighlight(canvas: Canvas, density: Float) {
        val item = findViewById<View>(selectedItemId) ?: return
        val icon = item.findViewById<View>(com.google.android.material.R.id.navigation_bar_item_icon_view) ?: return
        if (item.visibility != View.VISIBLE || icon.width == 0) return
        icon.getDrawingRect(iconBounds)
        offsetDescendantRectToMyCoords(icon, iconBounds)
        val halfWidth = minOf(NavigationIconHighlightWidth.value * density, item.width - 8f * density) / 2f
        if (halfWidth <= 0f) return
        val halfHeight = NavigationIconHighlightHeight.value * density / 2f
        val target = iconBounds.exactCenterX()
        if (highlightedId != selectedItemId) {
            // A second tap continues from the position currently on screen.
            highlightMotion.cancel()
            if (highlightedId != View.NO_ID && ValueAnimator.areAnimatorsEnabled()) {
                highlightMotion.setFloatValues(highlightX, target)
                highlightMotion.start()
            }
            highlightedId = selectedItemId
        }
        if (!highlightMotion.isStarted) highlightX = target
        val x = highlightX
        val y = iconBounds.exactCenterY()
        canvas.drawRoundRect(
            x - halfWidth, y - halfHeight, x + halfWidth, y + halfHeight,
            halfHeight, halfHeight, iconHighlightPaint
        )
    }

    private fun restoreForCurrentOrientation() {
        if (resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) return
        val activity = context.findMainActivity() ?: return
        val fragments = activity.supportFragmentManager
        if (fragments.findFragmentById(R.id.FLOverlayContainer) != null) return
        val current = fragments.findFragmentById(R.id.FLFragmentContainer)
        val topLevel = current is ShortcutsFragment ||
            current is ContainersFragment ||
            current is InputControlsFragment ||
            current is SettingsFragment ||
            current is StoresFragment ||
            current is FileManagerFragment ||
            current is com.winlator.cmod.bench.BenchFragment
        if (topLevel && visibility != View.VISIBLE) activity.setBottomNavigationVisible(true)
    }

    companion object {
        /** Space at the end of a scrollable page, so its last item can move above the panel. */
        @JvmStatic
        fun contentInsetPx(context: Context, orientation: Int): Int {
            if (orientation == Configuration.ORIENTATION_LANDSCAPE || context.findMainActivity() == null) return 0
            return with(context.resources) {
                getDimensionPixelSize(R.dimen.bottom_navigation_height) +
                    getDimensionPixelSize(R.dimen.bottom_navigation_bottom_margin) +
                    getDimensionPixelSize(R.dimen.bottom_navigation_content_gap)
            }
        }
    }
}

private tailrec fun Context.findMainActivity(): MainActivity? = when (this) {
    is MainActivity -> this
    is ContextWrapper -> baseContext.findMainActivity()
    else -> null
}
