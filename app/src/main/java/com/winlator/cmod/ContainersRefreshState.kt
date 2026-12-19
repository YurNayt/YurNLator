package com.winlator.cmod

import com.winlator.cmod.ui.containers.ContainerUiModel

/** Generation gate and ID-based overlay for asynchronous Proton catalog results. */
internal class ContainersRefreshState {
    private var generation = 0L

    fun begin(): Long = ++generation

    fun invalidate() {
        generation++
    }

    fun isCurrent(requestGeneration: Long): Boolean = requestGeneration == generation

    fun keepRuntimeUpdates(previous: List<ContainerUiModel>, rows: List<ContainerUiModel>): List<ContainerUiModel> {
        val byId = previous.associateBy { it.id }
        return rows.map { row ->
            val old = byId[row.id]
            if (old == null || !row.configurationValid || row.wineVersion != old.wineVersion) row
            else row.copy(updateLabel = old.updateLabel, updateRuntimeId = old.updateRuntimeId)
        }
    }

    fun applyProtonUpdates(
        current: List<ContainerUiModel>,
        updatesByContainerId: Map<Int, ContainerRuntimeUpdate>
    ): List<ContainerUiModel> = current.map { item ->
        if (!item.configurationValid) item
        else updatesByContainerId[item.id]?.let { item.copy(updateLabel = it.label, updateRuntimeId = it.runtimeId) }
            ?: item.copy(updateLabel = null, updateRuntimeId = null)
    }
}

internal data class ContainerRuntimeUpdate(val runtimeId: String, val label: String)
