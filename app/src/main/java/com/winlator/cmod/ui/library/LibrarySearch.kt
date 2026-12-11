package com.winlator.cmod.ui.library

import android.os.Handler
import android.os.Looper
import android.view.ViewTreeObserver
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.AppWindowMode
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.ui.theme.WinlatorThemeManager
import com.winlator.cmod.ui.theme.WinlatorThemeType

private const val SEARCH_CLOSE_TIMEOUT_MS = 300L

internal class LibrarySearchState(private val activity: MainActivity?) {
    var active by mutableStateOf(false)
        private set
    var text by mutableStateOf("")
    private val handler = Handler(Looper.getMainLooper())
    private val finishClosing = Runnable { finishClose() }
    private var closing = false
    var clearFieldFocus: (() -> Unit)? = null
    var onClosed: Runnable? = null

    fun open() {
        if (active) return
        activity?.setLibrarySearchActive(true)
        active = true
    }

    fun close(): Boolean {
        if (!active) return false
        if (closing) return true

        val decor = activity?.window?.decorView
        val ime = WindowInsetsCompat.Type.ime()
        val imeVisible = decor?.let { ViewCompat.getRootWindowInsets(it)?.isVisible(ime) } == true
        if (imeVisible) {
            closing = true
            handler.postDelayed(finishClosing, SEARCH_CLOSE_TIMEOUT_MS)
        }
        hideKeyboard()
        if (!imeVisible) finishClose()
        return true
    }

    fun onImeHidden() {
        // Finish outside the insets dispatch because closing also updates the window.
        if (closing) handler.post(finishClosing)
    }

    fun dispose() {
        if (!active) return
        if (!closing) hideKeyboard()
        finishClose()
    }

    private fun finishClose() {
        handler.removeCallbacks(finishClosing)
        if (!active) return
        closing = false
        active = false
        text = ""
        clearFieldFocus?.invoke()
        activity?.setLibrarySearchActive(false)
        onClosed?.run()
    }

    private fun hideKeyboard() {
        val window = activity?.window ?: return
        WindowCompat.getInsetsController(window, window.decorView).hide(WindowInsetsCompat.Type.ime())
    }
}

@Composable
internal fun LibrarySearchWindow(activity: MainActivity, search: LibrarySearchState) {
    DisposableEffect(activity, search) {
        val window = activity.window
        val decor = window.decorView
        var statusBarIntruded = false
        val observer = ViewTreeObserver.OnPreDrawListener {
            if (decor.hasWindowFocus()) {
                ViewCompat.getRootWindowInsets(decor)?.let { insets ->
                    val ime = WindowInsetsCompat.Type.ime()
                    val imeVisible = insets.isVisible(ime) || insets.getInsets(ime).bottom > 0
                    val statusBars = WindowInsetsCompat.Type.statusBars()
                    val topInsetAppeared = imeVisible && insets.isVisible(statusBars) &&
                        insets.getInsets(statusBars).top > 0
                    if (topInsetAppeared && !statusBarIntruded) {
                        AppWindowMode.hideStatusBar(window)
                    }
                    statusBarIntruded = topInsetAppeared
                }
            }
            true
        }
        decor.viewTreeObserver.addOnPreDrawListener(observer)
        onDispose {
            if (decor.viewTreeObserver.isAlive) decor.viewTreeObserver.removeOnPreDrawListener(observer)
            search.dispose()
        }
    }
}

@Composable
internal fun LibrarySearchField(search: LibrarySearchState, modifier: Modifier) {
    val focusRequester = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    DisposableEffect(search, focusManager) {
        search.clearFieldFocus = { focusManager.clearFocus(force = true) }
        onDispose { search.clearFieldFocus = null }
    }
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
