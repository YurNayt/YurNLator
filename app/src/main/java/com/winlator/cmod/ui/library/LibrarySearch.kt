package com.winlator.cmod.ui.library

import android.content.res.Configuration
import android.os.Build
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.ui.theme.WinlatorThemeManager
import com.winlator.cmod.ui.theme.WinlatorThemeType

internal class LibrarySearchState {
    var active by mutableStateOf(false)
        private set
    var text by mutableStateOf("")
    private var keyboardWasVisible = false
    var onClosed: Runnable? = null

    fun open() { active = true }

    fun close(): Boolean {
        if (!active) return false
        active = false
        text = ""
        keyboardWasVisible = false
        onClosed?.run()
        return true
    }

    fun onKeyboardVisibilityChanged(visible: Boolean) {
        if (!active) return
        if (!visible && keyboardWasVisible) close()
        else keyboardWasVisible = visible
    }
}

@Composable
internal fun LibrarySearchWindow(activity: MainActivity, search: LibrarySearchState) {
    val portrait = LocalConfiguration.current.orientation == Configuration.ORIENTATION_PORTRAIT
    DisposableEffect(activity, search, portrait) {
        val window = activity.window
        val decor = window.decorView
        val previousMode = window.attributes.softInputMode
        // The root already applies the IME's bottom inset. On modern Android keep the
        // portrait window in place while the keyboard opens instead of resizing it as well.
        val adjustment = if (portrait && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R)
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING else WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        val searchMode = (previousMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv()) or adjustment
        if (previousMode != searchMode) window.setSoftInputMode(searchMode)
        activity.updateSystemBars()

        // MainWindowContent consumes the IME inset before Compose. Read it on the decor,
        // so Back intercepted by the keyboard still closes this same search session.
        var statusBarIntruded = false
        val observer = ViewTreeObserver.OnPreDrawListener {
            if (decor.hasWindowFocus()) {
                ViewCompat.getRootWindowInsets(decor)?.let { insets ->
                    val ime = WindowInsetsCompat.Type.ime()
                    val imeVisible = insets.isVisible(ime) || insets.getInsets(ime).bottom > 0
                    val statusBars = WindowInsetsCompat.Type.statusBars()
                    val topInsetAppeared = portrait && imeVisible && insets.isVisible(statusBars) &&
                        insets.getInsets(statusBars).top > 0
                    if (topInsetAppeared && !statusBarIntruded) {
                        WindowCompat.setDecorFitsSystemWindows(window, false)
                        WindowCompat.getInsetsController(window, decor).hide(statusBars)
                    }
                    statusBarIntruded = topInsetAppeared
                    search.onKeyboardVisibilityChanged(imeVisible)
                }
            }
            true
        }
        decor.viewTreeObserver.addOnPreDrawListener(observer)
        onDispose {
            if (decor.viewTreeObserver.isAlive) decor.viewTreeObserver.removeOnPreDrawListener(observer)
            ViewCompat.getWindowInsetsController(decor)?.hide(WindowInsetsCompat.Type.ime())
            if (previousMode != searchMode && window.attributes.softInputMode == searchMode) {
                window.setSoftInputMode(previousMode)
            }
        }
    }
}

@Composable
internal fun LibrarySearchField(search: LibrarySearchState, modifier: Modifier) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(focusRequester) {
        focusRequester.requestFocus()
        keyboard?.show()
    }

    val colors = MaterialTheme.colorScheme
    val white = WinlatorThemeManager.currentTheme() == WinlatorThemeType.WHITE
    val foreground = if (white) Color.Black else colors.onSurface
    val hint = if (white) Color(0xFF424242) else colors.onSurfaceVariant
    OutlinedTextField(
        value = search.text,
        onValueChange = { search.text = it },
        modifier = modifier.focusRequester(focusRequester),
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        // Filtering is live. Keep the query active when the IME's Search key is pressed.
        keyboardActions = KeyboardActions(onSearch = { }),
        placeholder = { Text(uiStr(R.string.l_sc_search_games)) },
        leadingIcon = {
            IconButton(onClick = { search.close() }) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiStr(R.string.l_lib_back))
            }
        },
        trailingIcon = {
            if (search.text.isNotEmpty()) {
                IconButton(onClick = { search.text = "" }) {
                    Icon(Icons.Outlined.Close, stringResource(androidx.appcompat.R.string.abc_searchview_description_clear))
                }
            }
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = colors.surface,
            unfocusedContainerColor = colors.surface,
            focusedTextColor = foreground,
            unfocusedTextColor = foreground,
            focusedPlaceholderColor = hint,
            unfocusedPlaceholderColor = hint,
            focusedLeadingIconColor = foreground,
            unfocusedLeadingIconColor = foreground,
            focusedTrailingIconColor = foreground,
            unfocusedTrailingIconColor = foreground,
        )
    )
}
