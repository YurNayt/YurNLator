package com.winlator.cmod.container

import android.content.Context
import android.util.Log
import com.winlator.cmod.contents.ContentsManager
import com.winlator.cmod.core.FileUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.util.Locale
import java.util.UUID
import kotlin.coroutines.resume

/** Owns settings-copy jobs independently of the Fragment or Activity that started them. */
class ContainerCopyCoordinator(context: Context) {
    enum class Status {
        RUNNING, SUCCEEDED, SUCCEEDED_WITHOUT_SAVES, NAME_TAKEN, SOURCE_ACTIVE, NO_SPACE,
        SAVES_FAILED, SHORTCUTS_FAILED, COMPONENTS_FAILED, SHORTCUT_PLAN_CHANGED, FAILED, CANCELLED
    }
    enum class StartDisposition { STARTED, NAME_TAKEN, INVALID_NAME }

    data class Operation(
        val operationId: String,
        val sourceContainerId: Int,
        val name: String,
        val status: Status,
        val createdContainerId: Int? = null,
        val skippedShortcuts: List<String> = emptyList(),
        val acknowledged: Boolean = false
    )

    data class StartAttempt(val disposition: StartDisposition, val operationId: String?)

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private val activeNames = HashSet<String>()
    private val jobs = HashMap<String, Job>()
    private val handles = HashMap<String, ContainerManager.ContainerCreationHandle>()
    private val mutableOperations = MutableStateFlow<List<Operation>>(emptyList())
    val operations: StateFlow<List<Operation>> = mutableOperations.asStateFlow()

    fun start(sourceContainerId: Int, requestedName: String, editedSettings: String?,
              copySaves: Boolean, copyWindowsComponents: Boolean, shortcutPlan: ContainerShortcutCopy.Plan?,
              componentPlan: ContainerComponentCopy.Plan?): StartAttempt {
        val name = requestedName.trim()
        if (name.isEmpty()) return StartAttempt(StartDisposition.INVALID_NAME, null)
        val key = name.lowercase(Locale.ROOT)
        synchronized(lock) {
            if (key in activeNames) {
                return StartAttempt(StartDisposition.NAME_TAKEN, null)
            }
            activeNames.add(key)
            val operation = Operation(
                UUID.randomUUID().toString(), sourceContainerId, name, Status.RUNNING
            )
            appendOperation(operation)
            val job = scope.launch(start = CoroutineStart.LAZY) {
                runCopy(operation, editedSettings, copySaves, copyWindowsComponents, shortcutPlan, componentPlan)
            }
            jobs[operation.operationId] = job
            job.invokeOnCompletion { cause ->
                synchronized(lock) {
                    activeNames.remove(key)
                    jobs.remove(operation.operationId)
                    handles.remove(operation.operationId)
                }
                if (cause is CancellationException) {
                    completeIfRunning(operation.operationId, Status.CANCELLED)
                }
            }
            job.start()
            return StartAttempt(StartDisposition.STARTED, operation.operationId)
        }
    }

    /** Requests cancellation when the preparation has not reached its publication step. */
    fun cancel(operationId: String): Boolean {
        synchronized(lock) {
            val job = jobs[operationId] ?: return false
            val handle = handles[operationId]
            return if (handle != null) handle.cancel() else {
                job.cancel(CancellationException("Container copy cancelled"))
                true
            }
        }
    }

    /** Claims a terminal result so multiple visible screens do not show it twice. */
    fun claimResult(operationId: String): Operation? {
        synchronized(lock) {
            val current = mutableOperations.value.firstOrNull { it.operationId == operationId } ?: return null
            if (current.status == Status.RUNNING || current.acknowledged) return null
            val updated = current.copy(acknowledged = true)
            mutableOperations.value = mutableOperations.value.map {
                if (it.operationId == operationId) updated else it
            }
            return updated
        }
    }

    private suspend fun runCopy(operation: Operation, editedSettings: String?,
                                copySaves: Boolean, copyWindowsComponents: Boolean, shortcutPlan: ContainerShortcutCopy.Plan?,
                                componentPlan: ContainerComponentCopy.Plan?) {
        try {
            val prepared = withContext(Dispatchers.IO) {
                val manager = ContainerManager(appContext)
                val source = manager.getContainerById(operation.sourceContainerId)
                    ?: throw IllegalStateException("Source container is unavailable")
                val sourceJson = FileUtils.readString(source.configFile)
                if (sourceJson.isNullOrBlank()) throw IllegalStateException("Source settings are unavailable")
                val sourceSettings = JSONObject(sourceJson)
                if (!sourceSettings.has("wineVersion")) sourceSettings.put("wineVersion", source.wineVersion)
                val data = ContainerSettingsCopy.prepareForCopy(
                    sourceSettings, editedSettings?.let { JSONObject(it) }, operation.name, copyWindowsComponents
                )
                val contents = ContentsManager(appContext).apply { syncContents() }
                Triple(manager, data, contents)
            }
            val savesFromId = if (copySaves) operation.sourceContainerId else 0
            val result = awaitCreation(operation.operationId, prepared.first, prepared.second, prepared.third,
                savesFromId, shortcutPlan, componentPlan)
            val status = when (result.status) {
                ContainerManager.ContainerCreationStatus.CREATED -> Status.SUCCEEDED
                ContainerManager.ContainerCreationStatus.CREATED_WITHOUT_SAVES -> Status.SUCCEEDED_WITHOUT_SAVES
                ContainerManager.ContainerCreationStatus.NAME_TAKEN -> Status.NAME_TAKEN
                ContainerManager.ContainerCreationStatus.SOURCE_ACTIVE -> Status.SOURCE_ACTIVE
                ContainerManager.ContainerCreationStatus.NO_SPACE -> Status.NO_SPACE
                ContainerManager.ContainerCreationStatus.SAVES_FAILED -> Status.SAVES_FAILED
                ContainerManager.ContainerCreationStatus.SHORTCUTS_FAILED -> Status.SHORTCUTS_FAILED
                ContainerManager.ContainerCreationStatus.COMPONENTS_FAILED -> Status.COMPONENTS_FAILED
                ContainerManager.ContainerCreationStatus.SHORTCUT_PLAN_CHANGED -> Status.SHORTCUT_PLAN_CHANGED
                ContainerManager.ContainerCreationStatus.CANCELLED -> Status.CANCELLED
                else -> Status.FAILED
            }
            complete(operation.operationId, status, result.container?.id, result.skippedShortcuts)
        } catch (_: CancellationException) {
            complete(operation.operationId, Status.CANCELLED)
        } catch (error: Exception) {
            Log.e("ContainerCopy", "Could not copy container ${operation.sourceContainerId}", error)
            complete(operation.operationId, Status.FAILED)
        }
    }

    private suspend fun awaitCreation(
        operationId: String,
        manager: ContainerManager,
        data: JSONObject,
        contents: ContentsManager,
        savesFromId: Int,
        shortcutPlan: ContainerShortcutCopy.Plan?,
        componentPlan: ContainerComponentCopy.Plan?
    ): ContainerManager.ContainerCreationResult = suspendCancellableCoroutine { continuation ->
        val handle = synchronized(lock) {
            if (!continuation.isActive) return@suspendCancellableCoroutine
            manager.createContainerFromSettingsAsync(data, contents, savesFromId, shortcutPlan, componentPlan) { result ->
                if (continuation.isActive) continuation.resume(result)
            }.also {
                handles[operationId] = it
            }
        }
        continuation.invokeOnCancellation {
            handle.cancel()
        }
    }

    private fun complete(operationId: String, status: Status, createdContainerId: Int? = null,
                         skippedShortcuts: List<String> = emptyList()) {
        synchronized(lock) {
            mutableOperations.value = mutableOperations.value.map { operation ->
                if (operation.operationId == operationId) operation.copy(
                    status = status,
                    createdContainerId = createdContainerId,
                    skippedShortcuts = skippedShortcuts,
                    acknowledged = false
                ) else operation
            }
        }
    }

    private fun completeIfRunning(operationId: String, status: Status) {
        synchronized(lock) {
            mutableOperations.value = mutableOperations.value.map { operation ->
                if (operation.operationId == operationId && operation.status == Status.RUNNING)
                    operation.copy(status = status, acknowledged = false)
                else operation
            }
        }
    }

    private fun appendOperation(operation: Operation) {
        val previous = mutableOperations.value
        val combined = previous + operation
        val running = combined.filter { it.status == Status.RUNNING }
        val finished = combined.filter { it.status != Status.RUNNING }.takeLast(32)
        mutableOperations.value = (finished + running).sortedBy { combined.indexOf(it) }
    }
}
