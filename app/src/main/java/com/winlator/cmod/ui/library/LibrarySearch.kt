package com.winlator.cmod.ui.library

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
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
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr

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

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LibraryLandscapeSearchField(search: LibrarySearchState, modifier: Modifier) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val keyboardVisible = WindowInsets.isImeVisible
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(search, keyboardVisible, windowFocused) {
        // In legacy back dispatch the IME can consume the gesture before the activity sees it.
        if (windowFocused) search.onKeyboardVisibilityChanged(keyboardVisible)
    }
    LaunchedEffect(focusRequester) {
        focusRequester.requestFocus()
        keyboard?.show()
    }
    DisposableEffect(keyboard) {
        onDispose { keyboard?.hide() }
    }
    val colors = MaterialTheme.colorScheme
    OutlinedTextField(
        value = search.text,
        onValueChange = { search.text = it },
        modifier = modifier.focusRequester(focusRequester),
        singleLine = true,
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
            focusedTextColor = colors.onSurface,
            unfocusedTextColor = colors.onSurface,
            focusedPlaceholderColor = colors.onSurfaceVariant,
            unfocusedPlaceholderColor = colors.onSurfaceVariant,
            focusedLeadingIconColor = colors.onSurface,
            unfocusedLeadingIconColor = colors.onSurface,
            focusedTrailingIconColor = colors.onSurface,
            unfocusedTrailingIconColor = colors.onSurface,
        )
    )
}
