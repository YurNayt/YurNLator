package com.winlator.cmod.ui.container

import com.winlator.cmod.R
import com.winlator.cmod.container.ContainerCopyCoordinator
import com.winlator.cmod.ui.uiStr

internal fun containerCopyResultMessage(operation: ContainerCopyCoordinator.Operation): String {
    val message = when (operation.status) {
        ContainerCopyCoordinator.Status.SUCCEEDED -> uiStr(R.string.l_cc_created, operation.name)
        ContainerCopyCoordinator.Status.SUCCEEDED_WITHOUT_SAVES -> uiStr(R.string.l_cc_no_saves, operation.name)
        ContainerCopyCoordinator.Status.NAME_TAKEN -> uiStr(R.string.l_ed_container_name_taken)
        ContainerCopyCoordinator.Status.SOURCE_ACTIVE -> uiStr(R.string.l_cc_source_active)
        ContainerCopyCoordinator.Status.NO_SPACE -> uiStr(R.string.l_cc_saves_no_space)
        ContainerCopyCoordinator.Status.SAVES_FAILED -> uiStr(R.string.l_cc_saves_failed)
        ContainerCopyCoordinator.Status.SHORTCUTS_FAILED -> uiStr(R.string.l_cc_shortcuts_failed)
        ContainerCopyCoordinator.Status.COMPONENTS_FAILED -> uiStr(R.string.l_cc_components_failed)
        ContainerCopyCoordinator.Status.SHORTCUT_PLAN_CHANGED -> uiStr(R.string.l_cc_shortcut_plan_changed)
        ContainerCopyCoordinator.Status.FAILED -> uiStr(R.string.l_cc_failed)
        ContainerCopyCoordinator.Status.CANCELLED -> uiStr(R.string.l_cc_cancelled)
        ContainerCopyCoordinator.Status.RUNNING -> ""
    }
    return if (operation.createdContainerId != null && operation.skippedShortcuts.isNotEmpty()) {
        "$message\n" + uiStr(R.string.l_cc_shortcuts_skipped, operation.skippedShortcuts.joinToString())
    } else message
}
