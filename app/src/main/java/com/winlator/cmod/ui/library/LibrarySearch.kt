package com.winlator.cmod.ui.library

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.ui.theme.WinZTheme
import com.winlator.cmod.ui.theme.WinlatorThemeManager
import com.winlator.cmod.ui.theme.WinlatorThemeType

internal class LibrarySearchState {
    var active by mutableStateOf(false)
        private set
    var text by mutableStateOf("")
    private var keyboardWasVisible = false

    fun open() { active = true }

    fun close(): Boolean {
        if (!active) return false
        active = false
        text = ""
        keyboardWasVisible = false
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
        val previousMode = window.attributes.softInputMode
        val resizeMode = (previousMode and WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST.inv()) or
            WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
        if (previousMode != resizeMode) window.setSoftInputMode(resizeMode)
        activity.updateSystemBars()

        // MainWindowContent consumes the IME inset before Compose. Read it on the decor,
        // so Back intercepted by the keyboard still closes this same search session.
        val observer = ViewTreeObserver.OnPreDrawListener {
            if (decor.hasWindowFocus()) {
                ViewCompat.getRootWindowInsets(decor)?.let { insets ->
                    val ime = WindowInsetsCompat.Type.ime()
                    search.onKeyboardVisibilityChanged(insets.isVisible(ime) || insets.getInsets(ime).bottom > 0)
                }
            }
            true
        }
        decor.viewTreeObserver.addOnPreDrawListener(observer)
        onDispose {
            if (decor.viewTreeObserver.isAlive) decor.viewTreeObserver.removeOnPreDrawListener(observer)
            ViewCompat.getWindowInsetsController(decor)?.hide(WindowInsetsCompat.Type.ime())
            if (previousMode != resizeMode && window.attributes.softInputMode == resizeMode) {
                window.setSoftInputMode(previousMode)
            }
        }
    }
}

@Composable
internal fun PortraitSearchToolbar(activity: MainActivity, search: LibrarySearchState) {
    DisposableEffect(activity, search) {
        val toolbar = activity.findViewById<View>(R.id.Toolbar)
        val overlay = activity.findViewById<FrameLayout>(R.id.FLOverlayContainer)
        if (toolbar == null || overlay == null) return@DisposableEffect onDispose { }

        val previousAccessibility = toolbar.importantForAccessibility
        toolbar.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        val fieldHost = ComposeView(activity).apply {
            setContent {
                WinZTheme {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).padding(horizontal = 8.dp),
                        contentAlignment = Alignment.Center) {
                        LibrarySearchField(search, Modifier.fillMaxWidth())
                    }
                }
            }
        }
        // Both views start at the same top edge of FLMainArea. The original toolbar keeps
        // measuring the fragment below it and the overlay adds no system-bar padding.
        val height = toolbar.height.takeIf { it > 0 } ?: toolbar.layoutParams.height
        overlay.addView(fieldHost, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, height, Gravity.TOP))
        onDispose {
            overlay.removeView(fieldHost)
            fieldHost.disposeComposition()
            toolbar.importantForAccessibility = previousAccessibility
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
    val background = if (white) Color(0xFFFAFBFD) else colors.surface
    val foreground = if (white) Color(0xFF17191E) else colors.onSurface
    val hint = if (white) Color(0xFF525B69) else colors.onSurfaceVariant
    val focusColor = if (white) Color(0xFF234E83) else colors.primary
    val outline = if (white) Color(0xFF626D7B) else colors.outline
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
            focusedContainerColor = background,
            unfocusedContainerColor = background,
            focusedTextColor = foreground,
            unfocusedTextColor = foreground,
            focusedPlaceholderColor = hint,
            unfocusedPlaceholderColor = hint,
            focusedLeadingIconColor = foreground,
            unfocusedLeadingIconColor = foreground,
            focusedTrailingIconColor = foreground,
            unfocusedTrailingIconColor = foreground,
            cursorColor = focusColor,
            focusedBorderColor = focusColor,
            unfocusedBorderColor = outline,
            selectionColors = if (white) TextSelectionColors(focusColor, focusColor.copy(alpha = .24f))
                else LocalTextSelectionColors.current,
        )
    )
}
