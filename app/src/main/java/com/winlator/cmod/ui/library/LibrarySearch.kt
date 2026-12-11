package com.winlator.cmod.ui.library

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.PopupWindow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.UiStrings
import com.winlator.cmod.ui.theme.WinlatorLegacyTheme
import kotlin.math.roundToInt

internal class LibrarySearchState(private val onActiveChanged: (Boolean) -> Unit) {
    var active by mutableStateOf(false)
        private set
    var text by mutableStateOf("")

    fun open() {
        if (active) return
        onActiveChanged(true)
        active = true
    }

    fun close(): Boolean {
        if (!active) return false
        active = false
        text = ""
        onActiveChanged(false)
        return true
    }
}

/** Gives the keyboard a window of its own while keeping the existing library and its scroll state in place. */
@Composable
internal fun LibrarySearchWindow(activity: MainActivity, search: LibrarySearchState) {
    val configuration = LocalConfiguration.current
    val availableWidth = configuration.screenWidthDp
    val orientation = configuration.orientation
    DisposableEffect(activity, search, availableWidth, orientation) {
        val decor = activity.window.decorView
        fun dp(value: Int) = (value * activity.resources.displayMetrics.density).roundToInt()
        val foreground = WinlatorLegacyTheme.onSurface(activity)
        val secondary = WinlatorLegacyTheme.onSurfaceVariant(activity)
        val input = EditText(activity).apply {
            setSingleLine(true)
            setText(search.text)
            setSelection(length())
            hint = UiStrings.get(R.string.l_sc_search_games)
            setTextColor(foreground)
            setHintTextColor(secondary)
            background = null
            setPadding(dp(6), 0, dp(6), 0)
            imeOptions = EditorInfo.IME_ACTION_SEARCH or EditorInfo.IME_FLAG_NO_EXTRACT_UI or EditorInfo.IME_FLAG_NO_FULLSCREEN
        }
        fun icon(drawable: Int, description: CharSequence, action: () -> Unit) = ImageButton(activity).apply {
            setImageResource(drawable)
            setColorFilter(foreground)
            contentDescription = description
            background = null
            setOnClickListener { action() }
        }
        val close = icon(R.drawable.ui_ic_back, UiStrings.get(R.string.l_lib_back)) { search.close() }
        val clear = icon(android.R.drawable.ic_menu_close_clear_cancel,
            activity.getText(androidx.appcompat.R.string.abc_searchview_description_clear)) { input.setText("") }
        val row = LinearLayout(activity).apply {
            this.orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = GradientDrawable().apply {
                setColor(WinlatorLegacyTheme.surface(activity))
                cornerRadius = dp(14).toFloat()
                setStroke(dp(1), secondary)
            }
            addView(close, LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(input, LinearLayout.LayoutParams(0, dp(52), 1f))
            addView(clear, LinearLayout.LayoutParams(dp(48), dp(48)))
        }

        val popup = PopupWindow(row, dp((availableWidth - 24).coerceIn(1, 520)),
            ViewGroup.LayoutParams.WRAP_CONTENT, true).apply {
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            elevation = dp(8).toFloat()
            inputMethodMode = PopupWindow.INPUT_METHOD_NEEDED
            val adjustment = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
                WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING
            else WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            softInputMode = adjustment or WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) setTouchModal(false)
            setOnDismissListener { search.close() }
        }

        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                search.text = s?.toString().orEmpty()
            }
            override fun afterTextChanged(s: Editable?) = Unit
        }
        input.addTextChangedListener(watcher)
        input.setOnEditorActionListener { _, action, _ -> action == EditorInfo.IME_ACTION_SEARCH }
        val keyboard = activity.getSystemService(InputMethodManager::class.java)
        var keyboardWasVisible = false
        val observer = ViewTreeObserver.OnPreDrawListener {
            if (row.hasWindowFocus()) {
                ViewCompat.getRootWindowInsets(row)?.let { insets ->
                    val ime = WindowInsetsCompat.Type.ime()
                    val visible = insets.isVisible(ime) || insets.getInsets(ime).bottom > 0
                    if (!visible && keyboardWasVisible) search.close()
                    keyboardWasVisible = visible
                }
            }
            true
        }
        input.requestFocus()
        popup.showAtLocation(decor, Gravity.TOP or Gravity.CENTER_HORIZONTAL, 0, dp(6))
        row.viewTreeObserver.addOnPreDrawListener(observer)
        input.post {
            if (popup.isShowing) keyboard?.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
        }

        onDispose {
            input.removeTextChangedListener(watcher)
            if (row.viewTreeObserver.isAlive) row.viewTreeObserver.removeOnPreDrawListener(observer)
            popup.setOnDismissListener(null)
            if (popup.isShowing) {
                keyboard?.hideSoftInputFromWindow(input.windowToken, 0)
                popup.dismiss()
            }
        }
    }
}
