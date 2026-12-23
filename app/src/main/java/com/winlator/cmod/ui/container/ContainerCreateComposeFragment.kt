package com.winlator.cmod.ui.container

import com.winlator.cmod.ui.theme.AppearanceAlertDialog
import android.os.Bundle
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.ui.Motion
import com.winlator.cmod.ui.MotionKind
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.LinearProgressIndicator
import com.winlator.cmod.ui.theme.ThemedText as Text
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
        val editor = ComposeView(context).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        // Shown as a full-screen layer above the tabs: don't let touches reach the list below.
        isClickable = true
        isFocusable = true
        setContent {
            val (manager, suggestedName) = produceState<Pair<ContainerManager, String>?>(null, context, copyFromId) {
                value = withContext(Dispatchers.IO) {
                    val manager = ContainerManager(context)
                    val source = copyFromId?.let(manager::getContainerById)
                    manager to source?.let { manager.suggestCopyName(it.name) }.orEmpty()
                }
            }.value ?: return@setContent
            val copySource = remember(manager, copyFromId) { copyFromId?.let(manager::getContainerById) }
            WinZOverlayTheme {
                var showCopyDialog by rememberSaveable(copyFromId) { mutableStateOf(copyFromId != null) }
                var copyName by rememberSaveable(copyFromId) {
                    mutableStateOf(suggestedName)
                }
                var copyDraft by rememberSaveable(copyFromId) { mutableStateOf<String?>(null) }
                var copySaves by rememberSaveable(copyFromId) { mutableStateOf(false) }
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
                    val attempt = copyCoordinator.start(copyFromId, name, draft, copySaves, plan, packages)
                    showCopyDialog = true
                    when (attempt.disposition) {
                        ContainerCopyCoordinator.StartDisposition.STARTED -> operationId = attempt.operationId
                        ContainerCopyCoordinator.StartDisposition.NAME_TAKEN -> nameConflict = true
                        ContainerCopyCoordinator.StartDisposition.INVALID_NAME -> Unit
                    }
                }

                if (copyFromId != null && copySource == null) {
                    AppearanceAlertDialog(
                        onDismissRequest = ::closeEditorSafely,
                        title = { Text(uiStr(R.string.l_cs_container_config_unavailable)) },
                        confirmButton = {
                            TextButton(onClick = ::closeEditorSafely) { Text(uiStr(R.string.l_qm_cancel)) }
                        }
                    )
                } else if (operationId != null) {
                    AppearanceAlertDialog(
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
                    val taken = rememberContainerNameTaken(manager, copyName, nameCheckRevision)
                    ContainerCopyDialog(
                        name = copyName,
                        nameTaken = nameConflict || taken == true,
                        nameChecked = taken != null,
                        copySaves = copySaves,
                        onCopySavesChanged = { copySaves = it },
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
                    ContainerEditorEntrance { contents ->
                        ContainerEditorV2(
                            manager = manager,
                            contents = contents,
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
        // The main activity adds the editor beside its inset-aware content.
        // ContainersSettingsActivity already supplies a padded parent.
        if (container?.id != android.R.id.content) return editor
        return android.widget.FrameLayout(context).apply {
            com.winlator.cmod.ui.AppWindowMode.installContentInsets(this, true, false)
            addView(editor, ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
    }
}

@Composable
private fun ContainerEditorEntrance(content: @Composable (ContentsManager) -> Unit) {
    val context = LocalContext.current
    val contents = produceState<ContentsManager?>(null, context) {
        value = withContext(Dispatchers.IO) { ContentsManager(context).apply { syncContents() } }
    }.value ?: return
    // Keep the list visible while the first editor layout is measured.
    val progress = remember { Animatable(0f) }
    LaunchedEffect(progress) {
        withFrameNanos { }
        progress.animateTo(1f, Motion.tween(MotionKind.PAGE))
    }
    Box(Modifier.fillMaxSize().graphicsLayer {
        alpha = progress.value
        translationX = size.width * .08f * (1f - progress.value)
    }) {
        WinZTheme { content(contents) }
    }
}

// Name checks read container configs from disk. A new key drops the previous result immediately.
@Composable
internal fun rememberContainerNameTaken(manager: ContainerManager, name: String, revision: Int): Boolean? =
    key(manager, name, revision) {
        produceState<Boolean?>(null) {
            value = withContext(Dispatchers.IO) { manager.isContainerNameTaken(name) }
        }.value
    }
