package com.winlator.cmod

import com.winlator.cmod.ui.uiStr
import com.winlator.cmod.R
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.contents.ContentProfile
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.ProtonVersions
import com.winlator.cmod.core.RemoteFetch
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.winlator.cmod.session.WineSessionLease
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.collect
import com.winlator.cmod.ui.container.ContainerDialogs
import com.winlator.cmod.ui.container.ContainerSavesDialog
import com.winlator.cmod.ui.container.ContainerCreateComposeFragment
import com.winlator.cmod.ui.container.containerCopyResultMessage
import com.winlator.cmod.ui.containers.ContainerUiModel
import com.winlator.cmod.ui.containers.ContainersCallbacks
import com.winlator.cmod.ui.containers.ContainersComposeHost
import com.winlator.cmod.ui.settings.loadWineRuntimeOptions
import com.winlator.cmod.ui.settings.installWineRuntimeComponent

/**
 * "Containers" tab of the main screen. In Ludashi 4.1 this fragment only redirected
 * to the library; YurNLator shows the containers list here (same actions as
 * Settings > Containers: run, edit, duplicate, remove, info, add).
 */
class ContainersFragment : Fragment(), ContainersCallbacks {
    private var host: ContainersComposeHost? = null
    private var latestContainers = emptyList<ContainerUiModel>()
    private val refreshState = ContainersRefreshState()
    private val updatingContainers = mutableSetOf<Int>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val h = ContainersComposeHost(requireContext(), this)
        host = h
        return h.createView()
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // Copy results arrive through the coordinator. Closing its dialog alone changes no cards.
    private var copying = false
    private val backStackListener = androidx.fragment.app.FragmentManager.OnBackStackChangedListener {
        if (isAdded && view != null && parentFragmentManager.backStackEntryCount == 0) {
            if (!copying) refresh()
            copying = false
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        parentFragmentManager.addOnBackStackChangedListener(backStackListener)
        val coordinator = (requireActivity().application as YurnApp).containerCopyCoordinator
        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                coordinator.operations.collect { operations ->
                    operations.filter { it.status != com.winlator.cmod.container.ContainerCopyCoordinator.Status.RUNNING }
                        .filter { !it.acknowledged }
                        .forEach { operation ->
                            val result = coordinator.claimResult(operation.operationId) ?: return@forEach
                            if (result.createdContainerId != null) refresh()
                            val ctx = context ?: return@forEach
                            Toast.makeText(ctx, containerCopyResultMessage(result), Toast.LENGTH_LONG).show()
                        }
                }
            }
        }
    }

    override fun onDestroyView() {
        parentFragmentManager.removeOnBackStackChangedListener(backStackListener)
        host = null
        latestContainers = emptyList()
        refreshState.invalidate()
        super.onDestroyView()
    }

    private fun refresh() {
        val ctx = context ?: return
        val currentHost = host ?: return
        val generation = refreshState.begin()
        val manager = ContainerManager(ctx)
        val containers = manager.containers.toList()
        val rows = containers.map { c ->
            ContainerUiModel(c.id, c.name, c.wineVersion.orEmpty(), c.screenSize.orEmpty(), updatingRuntime = c.id in updatingContainers)
        } + manager.invalidContainers.map { c ->
            ContainerUiModel(c.id, c.name, c.wineVersion.orEmpty(), c.screenSize.orEmpty(), configurationValid = false)
        }
        latestContainers = refreshState.keepRuntimeUpdates(latestContainers, rows)
        currentHost.submitList(latestContainers)
        // Then look for newer Proton / Wine builds using the saved catalogs.
        viewLifecycleOwner.lifecycleScope.launch {
            val updates = withContext(Dispatchers.IO) { runCatching { protonUpdates(ctx, containers) }.getOrNull() }
            if (!refreshState.isCurrent(generation) || updates == null) return@launch
            latestContainers = refreshState.applyProtonUpdates(latestContainers, updates)
            currentHost.submitList(latestContainers)
        }
    }

    /** container id -> name of a newer build of its Wine / Proton line. */
    private suspend fun protonUpdates(ctx: android.content.Context, containers: List<com.winlator.cmod.container.Container>): Map<Int, ContainerRuntimeUpdate> {
        val runtimeOptions = loadWineRuntimeOptions(ctx, allowNetwork = false)
        val manager = ContentsManager(ctx)
        val prefs = androidx.preference.PreferenceManager.getDefaultSharedPreferences(ctx)
        val url = prefs.getString("downloadable_contents_url", ContentsManager.REMOTE_PROFILES) ?: ContentsManager.REMOTE_PROFILES
        manager.setRemoteProfiles(RemoteFetch.cached(ctx, url) ?: "[]")
        val runtimes = listOf(ContentProfile.ContentType.CONTENT_TYPE_WINE, ContentProfile.ContentType.CONTENT_TYPE_PROTON)
            .flatMap { manager.getProfiles(it).orEmpty() }
        val catalog = ProtonVersions.Catalog(runtimeOptions.map { it.label })
        return containers.mapNotNull { c ->
            val current = runtimeOptions.firstOrNull { it.id == c.wineVersion }?.label
                ?: runtimes.firstOrNull { ContentsManager.getEntryName(it) == c.wineVersion }?.let { it.catalogName ?: it.verName }
                ?: c.wineVersion
            catalog.newerThan(current.orEmpty())?.let { newer ->
                runtimeOptions.firstOrNull { it.label == newer }?.let { c.id to ContainerRuntimeUpdate(it.id, it.label) }
            }
        }.toMap()
    }

    override fun onUpdateWine(containerId: Int, runtimeId: String) {
        val ctx = context?.applicationContext ?: return
        if (!updatingContainers.add(containerId)) return
        // Keep the affected cards on a software layer through the final refresh.
        // This view is discarded on leaving Containers, unlike the activity window.
        if (Build.VERSION.SDK_INT == 36 && Build.MANUFACTURER.equals("meizu", true) &&
            Build.MODEL.equals("MEIZU 21", true) && Build.SOC_MODEL.equals("SM8650", true)) {
            view?.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
        }
        refresh()
        viewLifecycleOwner.lifecycleScope.launch {
            val success = withContext(Dispatchers.IO) {
                runCatching {
                    val manager = ContainerManager(ctx)
                    val container = manager.getContainerById(containerId) ?: return@runCatching false
                    val option = loadWineRuntimeOptions(ctx, allowNetwork = false).firstOrNull { it.id == runtimeId }
                        ?: return@runCatching false
                    val installedId = installWineRuntimeComponent(ctx, option) ?: return@runCatching false
                    val contents = ContentsManager(ctx).apply { syncContents() }
                    manager.switchWineVersion(container, installedId, contents)
                }.getOrDefault(false)
            }
            updatingContainers.remove(containerId)
            refresh()
            if (isAdded) Toast.makeText(ctx, if (success) uiStr(R.string.l_ctr_runtime_update_done) else uiStr(R.string.l_ctr_runtime_update_failed), Toast.LENGTH_LONG).show()
        }
    }

    /**
     * Opens the Compose container editor as a full-screen layer above everything (toolbar and
     * bottom bar included), so nothing below changes size or jumps while it fades in and out.
     */
    private fun openEditor(fragment: Fragment, copy: Boolean = false) {
        copying = copy
        parentFragmentManager.beginTransaction()
            .setReorderingAllowed(true)
            // The editor animates after its data is ready. Copy uses a separate dialog window.
            .setCustomAnimations(0, 0, 0, if (copy) 0 else R.anim.pop_exit)
            .addToBackStack(null)
            // Cover both navigation bars inside the frame that already handles system insets.
            .add(R.id.MainWindowContent, fragment)
            .commit()
    }

    override fun onAdd() = openEditor(ContainerCreateComposeFragment())

    override fun onEdit(containerId: Int) = openEditor(ContainerCreateComposeFragment.forEdit(containerId))

    private var waitingForExit: kotlinx.coroutines.Job? = null

    override fun onRun(containerId: Int) {
        if (waitingForExit?.isActive == true) return
        // The list can already be resumed while Android still has the old display in onStop.
        if (WineSessionLease.isClosing()) {
            waitingForExit = viewLifecycleOwner.lifecycleScope.launch {
                val deadline = android.os.SystemClock.elapsedRealtime() + 5000
                while (WineSessionLease.isClosing() && android.os.SystemClock.elapsedRealtime() < deadline) delay(50)
                if (isResumed) openContainer(containerId)
            }
        } else openContainer(containerId)
    }

    private fun openContainer(containerId: Int) {
        val ctx = requireContext()
        if (!XrActivity.isEnabled(ctx)) {
            startActivity(Intent(ctx, XServerDisplayActivity::class.java).putExtra("container_id", containerId))
        } else {
            XrActivity.openIntent(requireActivity(), containerId, null)
        }
    }

    override fun onDuplicate(containerId: Int) =
        openEditor(ContainerCreateComposeFragment.forCopy(containerId), copy = true)

    override fun onRecover(containerId: Int) {
        val ctx = context ?: return
        val app = ctx.applicationContext
        val scope = viewLifecycleOwner.lifecycleScope
        scope.launch {
            val options = withContext(Dispatchers.IO) {
                runCatching {
                    val backup = ContainerManager(app).recoveryBackup(containerId)
                    val runtimes = if (backup != null) emptyList() else loadWineRuntimeOptions(app, allowNetwork = false)
                        .filter { it.installed }.map { it.id to it.label }
                    backup to runtimes
                }.getOrNull()
            }
            if (options == null) {
                Toast.makeText(ctx, uiStr(R.string.l_ctr_recover_failed), Toast.LENGTH_LONG).show()
                return@launch
            }
            val (backup, runtimes) = options
            ContainerDialogs.recover(ctx, containerId, backup, runtimes) { runtime, name ->
                scope.launch {
                    val ok = withContext(Dispatchers.IO) {
                        runCatching {
                            ContainerManager(app).recoverConfiguration(containerId, runtime, name, backup != null)
                        }.getOrDefault(false)
                    }
                    refresh()
                    val message = if (ok) R.string.l_ctr_recover_ok else R.string.l_ctr_recover_failed
                    Toast.makeText(ctx, uiStr(message), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onRemove(containerId: Int) {
        val ctx = requireContext()
        val manager = ContainerManager(ctx)
        val containerName = manager.getContainerById(containerId)?.name ?: "Container-$containerId"
        ContainerDialogs.remove(ctx, containerName) {
            manager.removeContainerAsync(containerId) { removed ->
                refresh()
                Toast.makeText(
                    ctx,
                    if (removed) uiStr(R.string.l_cs_container_removed) else uiStr(R.string.l_cs_container_remove_failed),
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private var exportId = 0
    private val exportConfig = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri == null) return@registerForActivityResult
        val id = exportId
        val app = requireContext().applicationContext
        lifecycleScope.launch {
            val success = withContext(Dispatchers.IO) {
                runCatching {
                    val file = requireNotNull(ContainerManager(app).getContainerById(id)).configFile
                    file.inputStream().use { input ->
                        requireNotNull(app.contentResolver.openOutputStream(uri, "wt")).use { output -> input.copyTo(output) }
                    }
                }.isSuccess
            }
            Toast.makeText(app, uiStr(if (success) R.string.l_pre_saved else R.string.fm_save_error), Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        exportId = savedInstanceState?.getInt("exportId") ?: 0
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("exportId", exportId)
    }

    override fun onInfo(containerId: Int) {
        val ctx = requireContext()
        val container = ContainerManager(ctx).getContainerById(containerId) ?: return
        ContainerDialogs.info(ctx, container,
            onRepair = { checkWineRegistry(container) },
            onSaves = { ContainerSavesDialog.show(ctx, container) },
            onOpenFolder = { (activity as? MainActivity)?.openContainerFolder(container.rootDir) },
            onExport = {
                exportId = containerId
                try {
                    exportConfig.launch("container-$containerId.json")
                } catch (_: android.content.ActivityNotFoundException) {
                    Toast.makeText(ctx, uiStr(R.string.l_fm_folder_picker_unavailable), Toast.LENGTH_SHORT).show()
                }
            })
    }

    private fun checkWineRegistry(container: com.winlator.cmod.container.Container) {
        val ctx = context ?: return
        val scope = viewLifecycleOwner.lifecycleScope
        scope.launch {
            val damaged = withContext(Dispatchers.IO) {
                runCatching {
                    com.winlator.cmod.container.RegistryRecovery.damaged(java.io.File(container.rootDir, ".wine"))
                }.getOrNull()
            }
            when {
                damaged == null -> Toast.makeText(ctx, uiStr(R.string.l_registry_failed), Toast.LENGTH_LONG).show()
                damaged.isEmpty() -> repairWine(container)
                else -> ContainerDialogs.registry(ctx, damaged) {
                    scope.launch {
                        val ok = withContext(Dispatchers.IO) {
                            ContainerManager(ctx.applicationContext).repairRegistry(container.id, container.wineVersion, damaged)
                        }
                        val message = if (ok) R.string.l_registry_ok else R.string.l_registry_failed
                        Toast.makeText(ctx, uiStr(message), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
    }

    /**
     * Copies the system DLLs of the container's own Wine / Proton again and lets Wine update the
     * prefix on the next start. For containers switched between versions while the app resolved
     * catalog Proton builds to the built-in Proton 9 (they got Proton 9 files under Proton 11).
     */
    private fun repairWine(container: com.winlator.cmod.container.Container) {
        val ctx = context?.applicationContext ?: return
        Toast.makeText(ctx, uiStr(R.string.l_cs_repairing_1_s, container.name), Toast.LENGTH_SHORT).show()
        viewLifecycleOwner.lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    val contents = ContentsManager(ctx).apply { syncContents() }
                    ContainerManager(ctx).switchWineVersion(container, container.wineVersion, contents)
                }.getOrDefault(false)
            }
            Toast.makeText(ctx, if (ok) "Done: Wine updates the container on the next start" else "Could not repair: is this Wine / Proton still installed?", Toast.LENGTH_LONG).show()
        }
    }
}
