package com.winlator.cmod.ui.theme

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.text.TextPaint
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.AttributeSet
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.winlator.cmod.R

private fun ripple(color: Int, contentColor: Int): RippleDrawable {
    val rippleColor = Color.argb(28, Color.red(color), Color.green(color), Color.blue(color))
    return RippleDrawable(ColorStateList.valueOf(rippleColor), ColorDrawable(contentColor), null)
}

private fun roundedDrawable(context: Context, color: Int, radiusDp: Float): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = radiusDp * context.resources.displayMetrics.density
    }

/** A card with a thin outline (like the containers' cards), pressable. */
internal fun outlinedCard(context: Context, rippleBase: Int, fill: Int, stroke: Int, radiusDp: Float): RippleDrawable {
    val d = context.resources.displayMetrics.density
    val rippleColor = Color.argb(28, Color.red(rippleBase), Color.green(rippleBase), Color.blue(rippleBase))
    val content = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = radiusDp * d
        setStroke(Math.max(1, Math.round(d)), stroke)
    }
    return RippleDrawable(ColorStateList.valueOf(rippleColor), content, roundedDrawable(context, Color.WHITE, radiusDp))
}

private fun roundedRipple(context: Context, color: Int, contentColor: Int, radiusDp: Float): RippleDrawable {
    val rippleColor = Color.argb(28, Color.red(color), Color.green(color), Color.blue(color))
    return RippleDrawable(
        ColorStateList.valueOf(rippleColor),
        roundedDrawable(context, contentColor, radiusDp),
        roundedDrawable(context, Color.WHITE, radiusDp)
    )
}

class ThemedFileManagerLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    override fun onFinishInflate() {
        super.onFinishInflate()
        applyTheme()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyTheme()
    }

    private fun applyTheme() {
        val bg = WinlatorLegacyTheme.background(context)
        val surface = WinlatorLegacyTheme.surface(context)
        val surfaceVariant = WinlatorLegacyTheme.surfaceVariant(context)
        val onBg = WinlatorLegacyTheme.onBackground(context)
        val muted = WinlatorLegacyTheme.onSurfaceVariant(context)
        val primary = WinlatorLegacyTheme.primary(context)
        val onPrimary = WinlatorLegacyTheme.onPrimary(context)
        val outline = WinlatorLegacyTheme.outlineVariant(context)

        setBackgroundColor(bg)
        findViewById<View>(R.id.FileManagerContent)?.setBackgroundColor(bg)
        findViewById<View>(R.id.FileManagerHeader)?.setBackgroundColor(bg)
        findViewById<RecyclerView>(R.id.RecyclerViewFiles)?.setBackgroundColor(bg)
        findViewById<View>(R.id.FileManagerDivider)?.setBackgroundColor(outline)
        findViewById<View>(R.id.FileManagerPathCard)?.background = outlinedCard(context, primary, surface, outline, WinlatorLegacyTheme.cornerRadius(context))
        findViewById<View>(R.id.DriveOptionsPanel)?.background = outlinedCard(context, primary, surface, outline, WinlatorLegacyTheme.cornerRadius(context))
        findViewById<View>(R.id.FileManagerStorageCard)?.background = outlinedCard(context, primary, surface, outline, WinlatorLegacyTheme.cornerRadius(context))
        findViewById<TextView>(R.id.TVFileManagerTitle)?.apply { setTextColor(onBg); applyLabelOutline(WinlatorThemeManager.appearance(context)) }
        findViewById<TextView>(R.id.TVDriveName)?.apply { setTextColor(onBg); applyLabelOutline(WinlatorThemeManager.appearance(context)) }
        findViewById<TextView>(R.id.TVDriveStorageLabel)?.apply { setTextColor(muted); applyLabelOutline(WinlatorThemeManager.appearance(context)) }
        findViewById<TextView>(R.id.TVDriveStorage)?.apply { setTextColor(onBg); applyLabelOutline(WinlatorThemeManager.appearance(context)) }
        findViewById<ImageView>(R.id.IVDriveIcon)?.imageTintList = ColorStateList.valueOf(onBg)
        findViewById<ImageView>(R.id.IVDriveArrow)?.imageTintList = ColorStateList.valueOf(muted)

        findViewById<ProgressBar>(R.id.PBDriveStorage)?.let { progress ->
            progress.progressTintList = ColorStateList.valueOf(primary)
            progress.progressBackgroundTintList = ColorStateList.valueOf(surfaceVariant)
        }

        findViewById<ImageButton>(R.id.BTUpDir)?.let { button ->
            button.imageTintList = ColorStateList.valueOf(onBg)
            button.background = ripple(primary, Color.TRANSPARENT)
        }
        findViewById<View>(R.id.LLDriveSelect)?.background = outlinedCard(context, primary, surface, outline, WinlatorLegacyTheme.cornerRadius(context))
        findViewById<ImageButton>(R.id.BTFileSearch)?.let { button ->
            button.background = outlinedCard(context, primary, surface, outline, WinlatorLegacyTheme.cornerRadius(context))
            button.imageTintList = ColorStateList.valueOf(onBg)
        }

        findViewById<FloatingActionButton>(R.id.fabPaste)?.let { fab ->
            fab.backgroundTintList = ColorStateList.valueOf(primary)
            fab.imageTintList = ColorStateList.valueOf(onPrimary)
        }
    }
}

class ThemedFileRowLayout @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : LinearLayout(context, attrs, defStyleAttr) {

    override fun onFinishInflate() {
        super.onFinishInflate()
        applyTheme()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        applyTheme()
    }

    private fun applyTheme() {
        val surface = WinlatorLegacyTheme.surface(context)
        val onSurface = WinlatorLegacyTheme.onSurface(context)
        val muted = WinlatorLegacyTheme.onSurfaceVariant(context)
        val primary = WinlatorLegacyTheme.primary(context)
        val outline = WinlatorLegacyTheme.outlineVariant(context)

        // The row is an outlined card; its type tile and icon are coloured by the adapter (per
        // file type, or an .exe's own icon untinted), so they're not touched here.
        background = null
        findViewById<View>(R.id.FileRowCard)?.background = outlinedCard(context, primary, surface, outline, WinlatorLegacyTheme.cornerRadius(context))
        findViewById<TextView>(R.id.TVFileName)?.apply { setTextColor(onSurface); applyLabelOutline(WinlatorThemeManager.appearance(context)) }
        findViewById<TextView>(R.id.TVFileDetails)?.apply { setTextColor(muted); applyLabelOutline(WinlatorThemeManager.appearance(context)) }
        findViewById<ImageView>(R.id.IVFileChevron)?.imageTintList = ColorStateList.valueOf(muted)
        findViewById<ImageView>(R.id.BTFileMenu)?.imageTintList = ColorStateList.valueOf(muted)
    }
}

/** The app's accent buttons for the older (View) screens: rounded squares like everywhere else. */
object AccentButtons {
    private const val RADIUS_DP = 12f

    /** An icon button filled with the accent colour, its icon in the colour that reads on it. */
    @JvmStatic
    fun square(button: ImageButton) {
        val c = button.context
        button.background = roundedRipple(c, WinlatorLegacyTheme.onPrimary(c), WinlatorLegacyTheme.primary(c), RADIUS_DP)
        button.imageTintList = ColorStateList.valueOf(WinlatorLegacyTheme.onPrimary(c))
    }

    /** A text button filled with the accent colour. */
    @JvmStatic
    fun filled(view: TextView) {
        val c = view.context
        view.background = roundedRipple(c, WinlatorLegacyTheme.onPrimary(c), WinlatorLegacyTheme.primary(c), RADIUS_DP)
        view.setTextColor(WinlatorLegacyTheme.onPrimary(c))
    }

    /** A text button outlined in the accent colour (a second action beside a filled one). */
    @JvmStatic
    fun outlined(view: TextView) {
        val c = view.context
        view.background = outlinedCard(c, WinlatorLegacyTheme.primary(c), android.graphics.Color.TRANSPARENT,
            WinlatorLegacyTheme.primary(c), RADIUS_DP)
        view.setTextColor(WinlatorLegacyTheme.primary(c))
    }

    /** An outlined card behind a group of settings. */
    @JvmStatic
    fun card(view: View) {
        val c = view.context
        view.background = outlinedCard(c, WinlatorLegacyTheme.primary(c), WinlatorLegacyTheme.surface(c),
            WinlatorLegacyTheme.outlineVariant(c), 16f)
    }
}


// Draw behind the original layout so ellipses, baselines and accessibility stay unchanged.
// These labels are Android views, outside Compose's LocalDensity. Always scale the original size.
private val labelSizes = java.util.WeakHashMap<TextView, Float>()

internal fun TextView.applyLabelOutline(appearance: WinlatorAppearance) {
    val original = labelSizes.getOrPut(this) { textSize }
    val scaled = original * (appearance.fontScalePercent / 100f)
    if (textSize != scaled) setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX, scaled)
    if (background != null && background !is LabelOutline) return
    background = if (appearance.textOutlineEnabled) LabelOutline(this, appearance) else null
}

private class LabelOutline(
    private val label: TextView,
    private val appearance: WinlatorAppearance
) : Drawable() {
    private val original = TextPaint()

    override fun draw(canvas: Canvas) {
        val layout = label.layout ?: return
        if (layout.lineCount == 0) return
        val paint = layout.paint
        original.set(paint)
        val save = canvas.save()
        try {
            canvas.translate((label.compoundPaddingLeft - label.scrollX).toFloat(),
                (label.baseline - layout.getLineBaseline(0) - label.scrollY).toFloat())
            paint.style = Paint.Style.STROKE
            paint.strokeJoin = Paint.Join.ROUND
            paint.strokeWidth = appearance.textOutlineWidth * label.resources.displayMetrics.density
            paint.color = appearance.textOutlineColor.takeIf { it != 0 } ?: WinlatorLegacyTheme.background(label.context)
            layout.draw(canvas)
        } finally {
            paint.set(original)
            canvas.restoreToCount(save)
        }
    }

    override fun setAlpha(alpha: Int) = Unit
    override fun setColorFilter(colorFilter: ColorFilter?) = Unit
    @Deprecated("Deprecated in Android")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}
