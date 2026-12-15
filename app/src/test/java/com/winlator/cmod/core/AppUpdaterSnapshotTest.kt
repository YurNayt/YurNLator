package com.winlator.cmod.core

import androidx.compose.runtime.snapshots.Snapshot
import org.junit.Assert.assertNull
import org.junit.Test

class AppUpdaterSnapshotTest {
    @Test
    fun firstSettingsCardReadInsideExistingSnapshot() {
        // A lazy settings item can be the first user of AppUpdater during cold startup.
        val snapshot = Snapshot.takeMutableSnapshot()
        try {
            snapshot.enter { assertNull(AppUpdater.transfer) }
        } finally {
            snapshot.dispose()
        }
    }
}
