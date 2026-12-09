package com.winlator.cmod.ui.shortcut

import android.widget.Toast
import androidx.activity.ComponentDialog
import androidx.fragment.app.Fragment
import com.winlator.cmod.R
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import com.winlator.cmod.ui.components.showEdgeToEdge

object ShortcutSettingsComposeDialog {
    @JvmStatic
    fun show(
        fragment: Fragment,
        shortcut: Shortcut,
        onShortcutChanged: (Shortcut) -> Unit,
        onEditorClosed: () -> Unit = {}
    ) {
        val context = fragment.requireContext()
        val recordId = shortcut.recordId
        if (recordId.isBlank()) {
            Toast.makeText(context, R.string.shortcut_not_available, Toast.LENGTH_LONG).show()
            return
        }
        val fresh = runCatching {
            ContainerManager(context).loadShortcuts().firstOrNull { it.recordId == recordId }
        }.getOrNull()
        val file = fresh?.file
        if (fresh == null || file == null || !file.isFile || !file.name.endsWith(".desktop", ignoreCase = true)) {
            Toast.makeText(context, R.string.shortcut_not_available, Toast.LENGTH_LONG).show()
            return
        }

        // Resolve by persistent identity so a stale caller path cannot reopen an obsolete shortcut.
        val dialog = ComponentDialog(context)
        dialog.showEdgeToEdge {
            ShortcutEditorV2(fragment, fresh, onShortcutChanged, onEditorClosed, dialog::dismiss)
        }
    }
}
