package com.winlator.cmod.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.ui.components.MotionSheet
import com.winlator.cmod.ui.components.SequentialScrollColumn
import com.winlator.cmod.ui.components.rememberScrollViewport

@Composable
internal fun EditorConfigurationRow(title: String, summary: String, onClick: () -> Unit) {
    SettingsCard {
        Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), color = Color.Transparent) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Outlined.KeyboardArrowDown, null)
            }
        }
    }
}

@Composable
internal fun EditorConfigurationSheet(
    title: String,
    onDismiss: () -> Unit,
    onApply: () -> Unit,
    content: @Composable () -> Unit
) {
    val landscape = rememberEditorLandscape()
    val viewport = rememberScrollViewport()
    MotionSheet(
        onDismissRequest = onDismiss,
        fillWindowWidth = true,
        showCloseButtonInSideSheet = false,
        swipeDismissAtTop = { viewport.isAtTop },
        header = {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (landscape) ConfigurationSheetActions(onDismiss, onApply)
            }
        }
    ) { _ ->
        Column(
            Modifier.fillMaxHeight().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SequentialScrollColumn(Modifier.weight(1f), viewport = viewport) { content() }
            if (!landscape) ConfigurationSheetActions(onDismiss, onApply, modifier = Modifier.align(Alignment.End))
        }
    }
}
