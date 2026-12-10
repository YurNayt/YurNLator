package com.winlator.cmod.ui.container

import com.winlator.cmod.R
import com.winlator.cmod.container.ContainerCopyCoordinator
import com.winlator.cmod.ui.uiStr

internal fun containerCopyResultMessage(operation: ContainerCopyCoordinator.Operation): String =
    when (operation.status) {
        ContainerCopyCoordinator.Status.SUCCEEDED -> uiStr(R.string.l_cc_created, operation.name)
        ContainerCopyCoordinator.Status.NAME_TAKEN -> uiStr(R.string.l_ed_container_name_taken)
        ContainerCopyCoordinator.Status.FAILED -> uiStr(R.string.l_cc_failed)
        ContainerCopyCoordinator.Status.CANCELLED -> uiStr(R.string.l_cc_cancelled)
        ContainerCopyCoordinator.Status.RUNNING -> ""
    }
