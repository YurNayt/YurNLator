package com.winlator.cmod.ui.shortcut

import android.os.Bundle
import androidx.fragment.app.Fragment
import com.winlator.cmod.container.Shortcut

/** Delivers successful shortcut renames between sibling screens without coupling their classes. */
object ShortcutRenameEvent {
    const val REQUEST_KEY = "com.winlator.cmod.shortcut.RENAMED"
    const val RECORD_ID = "record_id"
    const val SHORTCUT_PATH = "shortcut_path"

    @JvmStatic
    fun publish(fragment: Fragment, shortcut: Shortcut) {
        fragment.parentFragmentManager.setFragmentResult(
            REQUEST_KEY,
            Bundle().apply {
                putString(RECORD_ID, shortcut.recordId)
                putString(SHORTCUT_PATH, shortcut.file?.path)
            }
        )
    }
}
