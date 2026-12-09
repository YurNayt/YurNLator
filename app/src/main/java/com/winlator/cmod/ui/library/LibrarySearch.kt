package com.winlator.cmod.ui.library

import android.os.Build
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.compose.BackHandler
import androidx.annotation.RequiresApi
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
import androidx.compose.ui.res.stringResource
import com.winlator.cmod.MainActivity
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr

internal class LibrarySearchState {
    var active by mutableStateOf(false)
        private set
    var text by mutableStateOf("")

    fun open() { active = true }

    fun close(): Boolean {
        if (!active) return false
        active = false
        text = ""
        return true
    }
}

@Composable
internal fun LibraryLandscapeSearchBack(activity: MainActivity?, enabled: Boolean, search: LibrarySearchState) {
    BackHandler(enabled) { search.close() }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && enabled && activity != null) {
        DisposableEffect(activity, search) {
            val unregister = registerSearchBack(activity, search)
            onDispose { unregister() }
        }
    }
}

@RequiresApi(33)
private fun registerSearchBack(activity: MainActivity, search: LibrarySearchState): () -> Unit {
    val dispatcher = activity.onBackInvokedDispatcher
    val callback = OnBackInvokedCallback { search.close() }
    dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_OVERLAY, callback)
    return { dispatcher.unregisterOnBackInvokedCallback(callback) }
}

@Composable
internal fun LibraryLandscapeSearchField(search: LibrarySearchState, modifier: Modifier) {
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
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
