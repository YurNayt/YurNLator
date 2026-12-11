package com.winlator.cmod.ui.container

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.winlator.cmod.YurnApp
import com.winlator.cmod.container.ContainerCopyCoordinator
import com.winlator.cmod.container.ContainerComponentCopy
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.ContainerShortcutCopy
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import androidx.fragment.app.Fragment
import com.winlator.cmod.ui.theme.WinZTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.IOException

class ContainerCreateComposeFragment : Fragment() {
    private var closePendingUntilResumed = false

    companion object {
        private const val ARG_EDIT_CONTAINER_ID = "edit_container_id"
        private const val ARG_COPY_FROM_CONTAINER_ID = "copy_from_container_id"

        @JvmStatic
        fun forEdit(containerId: Int): ContainerCreateComposeFragment = ContainerCreateComposeFragment().apply {
            arguments = Bundle().apply { putInt(ARG_EDIT_CONTAINER_ID, containerId) }
        }

        @JvmStatic
        fun forCopy(containerId: Int): ContainerCreateComposeFragment = ContainerCreateComposeFragment().apply {
            arguments = Bundle().apply { putInt(ARG_COPY_FROM_CONTAINER_ID, containerId) }
        }
    }

    private fun closeEditorSafely() {
        if (!isAdded) {
            closePendingUntilResumed = true
            return
        }
        val fragmentManager = parentFragmentManager
        if (fragmentManager.isStateSaved) {
            closePendingUntilResumed = true
            return
        }
        closePendingUntilResumed = false
        fragmentManager.popBackStack()
    }

    private fun closeEditorIfPending() {
        if (closePendingUntilResumed && isAdded && !parentFragmentManager.isStateSaved) {
            closePendingUntilResumed = false
            parentFragmentManager.popBackStack()
        }
    }

    override fun onStart() {
        super.onStart()
        closeEditorIfPending()
    }

    override fun onResume() {
        super.onResume()
        closeEditorIfPending()
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        val editId = arguments?.getInt(ARG_EDIT_CONTAINER_ID, -1)?.takeIf { it > 0 }
        val copyFromId = arguments?.getInt(ARG_COPY_FROM_CONTAINER_ID, -1)?.takeIf { it > 0 }
        val manager = ContainerManager(context)
        val copySource = copyFromId?.let(manager::getContainerById)
        return ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        // Shown as a full-screen layer above the tabs: don't let touches reach the list below.
        isClickable = true
        isFocusable = true
        setContent {
            WinZTheme {
                var showCopyDialog by rememberSaveable(copyFromId) { mutableStateOf(copyFromId != null) }
                var copyName by rememberSaveable(copyFromId) {
                    mutableStateOf(copySource?.let { manager.suggestCopyName(it.name) }.orEmpty())
                }
                var copyDraft by rememberSaveable(copyFromId) { mutableStateOf<String?>(null) }
                var copySaves by rememberSaveable(copyFromId) { mutableStateOf(false) }
                var copyWindowsComponents by rememberSaveable(copyFromId) { mutableStateOf(true) }
                var copyExtraComponents by rememberSaveable(copyFromId) { mutableStateOf(false) }
                var deselectedComponents by rememberSaveable(copyFromId) { mutableStateOf(arrayListOf<String>()) }
                var copyShortcuts by rememberSaveable(copyFromId) { mutableStateOf(false) }
                var deselectedShortcuts by rememberSaveable(copyFromId) { mutableStateOf(arrayListOf<String>()) }
                var operationId by rememberSaveable(copyFromId) { mutableStateOf<String?>(null) }
                var cancelling by rememberSaveable(copyFromId) { mutableStateOf(false) }
                var nameConflict by rememberSaveable(copyFromId) { mutableStateOf(false) }
                var nameCheckRevision by remember { mutableStateOf(0) }
                var previewRevision by remember { mutableStateOf(0) }
                var componentPreviewRevision by remember { mutableStateOf(0) }
                val componentPreview by produceState<Result<ContainerComponentCopy.Plan>?>(null,
                    copyExtraComponents, componentPreviewRevision) {
                    value = null
                    if (copyExtraComponents && copySource != null) {
                        value = withContext(Dispatchers.IO) {
                            runCatching { ContainerComponentCopy.preview(context, copySource) }
                        }
                    }
                }
                val shortcutPreview by produceState<Result<ContainerShortcutCopy.Plan>?>(null, copyShortcuts, previewRevision) {
                    value = null
                    if (copyShortcuts && copySource != null) {
                        value = withContext(Dispatchers.IO) {
                            try {
                                Result.success(ContainerShortcutCopy.preview(copySource) { ensureActive() })
                            } catch (error: IOException) {
                                Result.failure(error)
                            } catch (error: SecurityException) {
                                Result.failure(error)
                            }
                        }
                    }
                }
                val nameTaken = remember(copyName, nameConflict, nameCheckRevision) {
                    nameConflict || manager.isContainerNameTaken(copyName)
                }
                val copyCoordinator = remember {
                    (context.applicationContext as YurnApp).containerCopyCoordinator
                }
                val operations by copyCoordinator.operations.collectAsState()
                val runningOperation = operationId?.let { id ->
                    operations.firstOrNull { it.operationId == id }
                        ?: copyCoordinator.operations.value.firstOrNull { it.operationId == id }
                }
                LaunchedEffect(operationId, runningOperation?.status) {
                    if (operationId == null || runningOperation?.status == ContainerCopyCoordinator.Status.RUNNING) {
                        return@LaunchedEffect
                    }
                    operationId = null
                    cancelling = false
                    when (runningOperation?.status) {
                        ContainerCopyCoordinator.Status.SUCCEEDED,
                        ContainerCopyCoordinator.Status.SUCCEEDED_WITHOUT_SAVES -> closeEditorSafely()
                        ContainerCopyCoordinator.Status.NAME_TAKEN -> nameConflict = true
                        ContainerCopyCoordinator.Status.SHORTCUT_PLAN_CHANGED -> previewRevision++
                        else -> Unit
                    }
                }
                fun startCopy(name: String, draft: String?) {
                    if (copyFromId == null) return
                    val plan = if (copyShortcuts) {
                        val preview = shortcutPreview?.getOrNull() ?: return
                        preview.without(deselectedShortcuts.toSet())
                            .takeIf { it.entries.isNotEmpty() || it.skipped.isNotEmpty() }
                    } else null
                    val packages = if (copyExtraComponents) {
                        val preview = componentPreview?.getOrNull() ?: return
                        preview.without(deselectedComponents.toSet()).takeIf { it.names.isNotEmpty() }
                    } else null
                    copyName = name
                    copyDraft = draft
                    val attempt = copyCoordinator.start(copyFromId, name, draft, copySaves, copyWindowsComponents, plan, packages)
                    showCopyDialog = true
                    when (attempt.disposition) {
                        ContainerCopyCoordinator.StartDisposition.STARTED -> operationId = attempt.operationId
                        ContainerCopyCoordinator.StartDisposition.NAME_TAKEN -> nameConflict = true
                        ContainerCopyCoordinator.StartDisposition.INVALID_NAME -> Unit
                    }
                }

                if (copyFromId != null && copySource == null) {
                    AlertDialog(
                        onDismissRequest = ::closeEditorSafely,
                        title = { Text(uiStr(R.string.l_cs_container_config_unavailable)) },
                        confirmButton = {
                            TextButton(onClick = ::closeEditorSafely) { Text(uiStr(R.string.l_qm_cancel)) }
                        }
                    )
                } else if (operationId != null) {
                    AlertDialog(
                        onDismissRequest = ::closeEditorSafely,
                        title = { Text(uiStr(R.string.l_ed_creating)) },
                        text = { LinearProgressIndicator() },
                        confirmButton = {
                            TextButton(onClick = ::closeEditorSafely) { Text(uiStr(R.string.l_cc_continue_in_background)) }
                        },
                        dismissButton = {
                            TextButton(
                                enabled = !cancelling,
                                onClick = {
                                    operationId?.let { cancelling = copyCoordinator.cancel(it) }
                                }
                            ) { Text(uiStr(R.string.l_qm_cancel)) }
                        }
                    )
                } else if (copyFromId != null && showCopyDialog) {
                    ContainerCopyDialog(
                        name = copyName,
                        nameTaken = nameTaken,
                        copySaves = copySaves,
                        onCopySavesChanged = { copySaves = it },
                        copyWindowsComponents = copyWindowsComponents,
                        onCopyWindowsComponentsChanged = { copyWindowsComponents = it },
                        copyExtraComponents = copyExtraComponents,
                        onCopyExtraComponentsChanged = { copyExtraComponents = it },
                        componentPreview = componentPreview,
                        deselectedComponents = deselectedComponents.toSet(),
                        onComponentSelectionChanged = { deselectedComponents = ArrayList(it) },
                        copyShortcuts = copyShortcuts,
                        onCopyShortcutsChanged = { copyShortcuts = it },
                        shortcutPreview = shortcutPreview,
                        deselectedShortcuts = deselectedShortcuts.toSet(),
                        onShortcutSelectionChanged = { deselectedShortcuts = ArrayList(it) },
                        onRefreshShortcuts = { previewRevision++ },
                        onRefreshComponents = { componentPreviewRevision++ },
                        onNameChanged = {
                            copyName = it
                            nameConflict = false
                            nameCheckRevision++
                        },
                        onCreate = { startCopy(copyName, copyDraft) },
                        onEditSettings = { showCopyDialog = false },
                        onCancel = ::closeEditorSafely
                    )
                } else {
                    ContainerEditorV2(
                        editId = editId,
                        copyFromId = copyFromId,
                        initialName = copyName.takeIf { copyFromId != null },
                        copyDraft = copyDraft,
                        onBack = ::closeEditorSafely,
                        onCopyEditBack = { editedName, draft ->
                            copyName = editedName
                            copyDraft = draft
                            nameConflict = false
                            showCopyDialog = true
                        },
                        onCopyCreate = { name, draft ->
                            if (copyShortcuts) {
                                copyName = name
                                copyDraft = draft
                                nameConflict = false
                                showCopyDialog = true
                            } else startCopy(name, draft)
                        },
                        onCreated = ::closeEditorSafely
                    )
                }
            }
        }
        }
    }
}
