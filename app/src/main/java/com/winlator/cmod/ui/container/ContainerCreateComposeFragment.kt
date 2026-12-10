package com.winlator.cmod.ui.container

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.fragment.app.Fragment
import com.winlator.cmod.ui.theme.WinZTheme

class ContainerCreateComposeFragment : Fragment() {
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

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = ComposeView(requireContext()).apply {
        val editId = arguments?.getInt(ARG_EDIT_CONTAINER_ID, -1)?.takeIf { it > 0 }
        val copyFromId = arguments?.getInt(ARG_COPY_FROM_CONTAINER_ID, -1)?.takeIf { it > 0 }
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        // Shown as a full-screen layer above the tabs: don't let touches reach the list below.
        isClickable = true
        isFocusable = true
        setContent {
            WinZTheme {
                ContainerEditorV2(
                    editId = editId,
                    copyFromId = copyFromId,
                    onBack = { parentFragmentManager.popBackStack() },
                    onCreated = { parentFragmentManager.popBackStack() }
                )
            }
        }
    }
}
