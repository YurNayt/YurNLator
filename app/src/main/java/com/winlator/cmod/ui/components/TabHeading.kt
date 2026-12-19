package com.winlator.cmod.ui.components

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import com.winlator.cmod.R
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.ui.theme.ThemedText as Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun TabHeading(
    title: String,
    color: Color = MaterialTheme.colorScheme.onBackground,
    maxLines: Int = 1,
    navigation: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    // A 32 dp headline centred in a 48 dp touch row starts at the same 22 dp as Stores.
    Row(Modifier.fillMaxWidth().padding(top = 14.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically) {
        navigation?.invoke()
        Text(title, Modifier.weight(1f), color = color, style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold, maxLines = maxLines, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

@Composable
internal fun SettingsPageHeading(title: String, onBack: () -> Unit) {
    TabHeading(title, maxLines = 2, navigation = {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, uiStr(R.string.l_lib_back))
        }
    })
}
