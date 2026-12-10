package com.winlator.cmod.ui.container

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.activity.compose.BackHandler
import com.winlator.cmod.YurnApp
import com.winlator.cmod.container.ContainerCopyCoordinator
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import androidx.fragment.app.Fragment
import com.winlator.cmod.ui.theme.WinZTheme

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
                var nameConflict by rememberSaveable(copyFromId) { mutableStateOf(false) }
                var nameCheckRevision by remember { mutableStateOf(0) }
                val nameTaken = remember(copyName, nameConflict, nameCheckRevision) {
                    nameConflict || manager.isContainerNameTaken(copyName)
                }
                val copyCoordinator = remember {
                    (context.applicationContext as YurnApp).containerCopyCoordinator
                }
                BackHandler(enabled = copyFromId != null && !showCopyDialog) {
                    showCopyDialog = true
                }

                if (copyFromId != null && copySource == null) {
                    AlertDialog(
                        onDismissRequest = ::closeEditorSafely,
                        title = { Text(uiStr(R.string.l_cs_container_config_unavailable)) },
                        confirmButton = {
                            TextButton(onClick = ::closeEditorSafely) { Text(uiStr(R.string.l_qm_cancel)) }
                        }
                    )
                } else if (copyFromId != null && showCopyDialog) {
                    ContainerCopyDialog(
                        name = copyName,
                        nameTaken = nameTaken,
                        onNameChanged = {
                            copyName = it
                            nameConflict = false
                            nameCheckRevision++
                        },
                        onCreate = {
                            when (copyCoordinator.start(copyFromId, copyName).disposition) {
                                ContainerCopyCoordinator.StartDisposition.STARTED -> closeEditorSafely()
                                ContainerCopyCoordinator.StartDisposition.NAME_TAKEN -> nameConflict = true
                                ContainerCopyCoordinator.StartDisposition.INVALID_NAME -> nameConflict = true
                            }
                        },
                        onEditSettings = { showCopyDialog = false },
                        onCancel = ::closeEditorSafely
                    )
                } else {
                    ContainerEditorV2(
                        editId = editId,
                        copyFromId = copyFromId,
                        initialName = copyName.takeIf { copyFromId != null },
                        onBack = ::closeEditorSafely,
                        onCopyEditBack = { editedName ->
                            copyName = editedName
                            nameConflict = false
                            showCopyDialog = true
                        },
                        onCreated = ::closeEditorSafely
                    )
                }
            }
        }
        }
    }
}
