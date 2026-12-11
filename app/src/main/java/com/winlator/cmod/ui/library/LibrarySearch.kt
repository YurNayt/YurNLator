package com.winlator.cmod.ui.library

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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.ui.MainWindowViewport
import com.winlator.cmod.ui.theme.WinlatorThemeManager
import com.winlator.cmod.ui.theme.WinlatorThemeType

internal class LibrarySearchState(private val onActiveChanged: (Boolean) -> Unit) {
    var active by mutableStateOf(false)
        private set
    var text by mutableStateOf("")
    var headerInsetPx by mutableIntStateOf(0)
    private var keyboardWasVisible = false
    var onClosed: Runnable? = null

    fun open() {
        if (active) return
        onActiveChanged(true)
        active = true
    }

    fun close(): Boolean {
        if (!active) return false
        active = false
        text = ""
        keyboardWasVisible = false
        onActiveChanged(false)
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
    DisposableEffect(activity, search) {
        val window = activity.window
        val decor = window.decorView
        val viewport = activity.findViewById<MainWindowViewport>(R.id.MainWindowContent)
        viewport?.setSearchHeaderInsetListener { search.headerInsetPx = it }
        // MainWindowContent consumes the IME inset before Compose. Read it on the decor,
        // so Back intercepted by the keyboard still closes this same search session.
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
            viewport?.setSearchHeaderInsetListener(null)
            search.headerInsetPx = 0
            search.close()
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
