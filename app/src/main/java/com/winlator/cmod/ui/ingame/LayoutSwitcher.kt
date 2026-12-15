package com.winlator.cmod.ui.ingame

import android.annotation.SuppressLint
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.widget.*
import com.winlator.cmod.R
import com.winlator.cmod.inputcontrols.*
import com.winlator.cmod.ui.theme.AccentButtons
import com.winlator.cmod.ui.theme.WinlatorLegacyTheme
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.widget.InputControlsView
import kotlin.math.roundToInt

/** A sibling of the touch overlay, so taps and drags here never become game input. */
@SuppressLint("ClickableViewAccessibility")
class LayoutSwitcher(private val root: FrameLayout, private val controls: InputControlsView,
                     private val manager: InputControlsManager, private val touch: TouchControls) {
    private val context = root.context
    private val prefs = context.getSharedPreferences("layout_switch_position", android.content.Context.MODE_PRIVATE)
    private fun dp(value: Int) = (value * root.resources.displayMetrics.density).roundToInt()
    private var group: LayoutSet? = null
    val setId get() = group?.id ?: 0
    private var popup: PopupWindow? = null
    private val button = ImageButton(context)
    private val size = dp(48)
    private val margin = dp(8)
    private val rangeX get() = (root.width - size - 2 * margin).coerceAtLeast(1)
    private val rangeY get() = (root.height - size - 2 * margin).coerceAtLeast(1)

    init {
        button.visibility = View.GONE
        button.setImageResource(R.drawable.ic_sidebar_controls)
        button.contentDescription = uiStr(R.string.layout_switch_title)
        button.elevation = dp(5).toFloat()
        button.alpha = .88f
        AccentButtons.square(button)
        root.addView(button, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.LEFT))
        root.addOnLayoutChangeListener { _, _, _, right, bottom, _, _, oldRight, oldBottom ->
            if (right != oldRight || bottom != oldBottom) {
                popup?.dismiss()
                position()
            }
        }
        button.setOnClickListener { open() }
        var x = 0f
        var y = 0f
        var startX = 0f
        var startY = 0f
        var dragging = false
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        button.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    x = e.rawX
                    y = e.rawY
                    startX = v.x
                    startY = v.y
                    dragging = false
                    v.parent.requestDisallowInterceptTouchEvent(true)
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - x
                    val dy = e.rawY - y
                    if (dx * dx + dy * dy > slop * slop) dragging = true
                    if (dragging) {
                        v.x = (startX + dx).coerceIn(margin.toFloat(), (margin + rangeX).toFloat())
                        v.y = (startY + dy).coerceIn(margin.toFloat(), (margin + rangeY).toFloat())
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) prefs.edit().putFloat("x", (v.x - margin) / rangeX)
                        .putFloat("y", (v.y - margin) / rangeY).apply()
                    else v.performClick()
                }
                MotionEvent.ACTION_CANCEL -> position()
            }
            true
        }
    }

    private fun position() {
        button.x = margin + rangeX * prefs.getFloat("x", .5f)
        button.y = margin + rangeY * prefs.getFloat("y", .06f)
    }

    fun syncVisibility() {
        val show = group != null && controls.isShowTouchscreenControls && controls.visibility == View.VISIBLE
        if (!show) popup?.dismiss()
        button.visibility = if (show) View.VISIBLE else View.GONE
    }

    fun select(id: Int, restore: Boolean, preferred: Int) {
        popup?.dismiss()
        manager.getProfiles(true)
        group = LayoutSets.find(context, id, manager)?.takeIf { it.slots.isNotEmpty() }
        val slots = group?.slots.orEmpty()
        val target = slots.firstOrNull { it.id == preferred } ?: slots.firstOrNull()
        val profile = if (id == 0) null else manager.getProfile(target?.id ?: id) ?: manager.getProfile(3)
        if (restore) touch.restoreSaved(profile)
        else if (profile == null) touch.hide() else touch.show(profile)
        position()
        syncVisibility()
    }

    fun dismiss() { popup?.dismiss() }

    private fun open() {
        val set = group ?: return
        if (popup?.isShowing == true) return
        controls.cancelLayoutTouches()
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(5), dp(4), dp(5), dp(4))
        }
        val scroll = ScrollView(context).apply {
            addView(column)
            AccentButtons.card(this)
        }
        val window = PopupWindow(scroll, minOf(dp(180), root.width - 2 * margin), WRAP_CONTENT, true)
        popup = window
        window.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        window.isOutsideTouchable = true
        window.elevation = dp(8).toFloat()
        window.setOnDismissListener { popup = null }
        column.addView(TextView(context).apply {
            text = set.name
            setTextColor(WinlatorLegacyTheme.onSurfaceVariant(context))
            setPadding(dp(8), dp(2), dp(8), dp(2))
            textSize = 12f
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxLines = 1
        })
        for (slot in set.slots) {
            val current = controls.profile?.id == slot.id
            column.addView(TextView(context).apply {
                text = if (current) "✓  ${slot.label}" else slot.label
                gravity = Gravity.CENTER_VERTICAL
                textSize = 14f
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
                minHeight = dp(38)
                setPadding(dp(8), dp(2), dp(8), dp(2))
                if (current) AccentButtons.filled(this) else setTextColor(WinlatorLegacyTheme.onSurface(context))
                setOnClickListener {
                    window.dismiss()
                    manager.getProfile(slot.id)?.let {
                        if (!it.isElementsLoaded && controls.width > 0) it.loadElements(controls)
                        touch.show(it)
                    }
                    touch.startTimeout()
                }
            })
        }
        val maxHeight = window.getMaxAvailableHeight(button, dp(4))
        column.measure(View.MeasureSpec.makeMeasureSpec(window.width, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val desired = column.measuredHeight
        if (maxHeight < desired && root.height > desired + margin * 2) {
            // A button in the middle of a landscape display has little room above or below.
            window.height = minOf(desired, root.height - margin * 2)
            window.showAtLocation(root, Gravity.CENTER, 0, 0)
        } else {
            window.height = minOf(desired, maxHeight)
            window.showAsDropDown(button, (size - window.width) / 2, dp(4))
        }
    }
}
