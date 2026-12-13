package com.winlator.cmod

import com.winlator.cmod.ui.containers.ContainerUiModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ContainersRefreshStateTest {
    @Test fun delayedProtonResultCannotReplaceNewerRefresh() {
        val state = ContainersRefreshState()
        val oldRequest = state.begin()
        val currentRequest = state.begin()
        assertFalse(state.isCurrent(oldRequest))
        assertTrue(state.isCurrent(currentRequest))

        val latestList = listOf(
            ContainerUiModel(1, "Renamed", "Proton 11", "1280x720"),
            ContainerUiModel(3, "New copy", "Proton 11", "1280x720")
        )
        val displayed = if (state.isCurrent(oldRequest)) {
            state.applyProtonUpdates(latestList, mapOf(1 to ContainerRuntimeUpdate("stale", "Stale version")))
        } else latestList

        assertEquals(listOf(1, 3), displayed.map { it.id })
        assertEquals("Renamed", displayed.first().name)
        assertEquals(null, displayed.first().updateLabel)
    }

    @Test fun currentProtonResultIsMergedByContainerIdIntoLatestList() {
        val state = ContainersRefreshState()
        val request = state.begin()
        val latestList = listOf(
            ContainerUiModel(4, "Copy renamed", "Proton 11", "1280x720"),
            ContainerUiModel(8, "Broken config", "", "", configurationValid = false)
        )

        assertTrue(state.isCurrent(request))
        val result = state.applyProtonUpdates(latestList, mapOf(
            4 to ContainerRuntimeUpdate("proton-11.1", "Proton 11.1"),
            8 to ContainerRuntimeUpdate("wrong", "Wrong match")
        ))
        assertEquals("Copy renamed", result[0].name)
        assertEquals("Proton 11.1", result[0].updateLabel)
        assertEquals("proton-11.1", result[0].updateRuntimeId)
        assertEquals("Broken config", result[1].name)
        assertEquals(null, result[1].updateLabel)
    }

    @Test fun destroyedViewInvalidatesPendingResult() {
        val state = ContainersRefreshState()
        val request = state.begin()
        state.invalidate()
        assertFalse(state.isCurrent(request))
    }
}
