package com.winlator.cmod.container

import android.content.Context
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
    enum class Status { RUNNING, SUCCEEDED, NAME_TAKEN, FAILED, CANCELLED }
    enum class StartDisposition { STARTED, NAME_TAKEN, INVALID_NAME }

    data class Operation(
        val operationId: String,
        val sourceContainerId: Int,
        val name: String,
        val status: Status,
        val createdContainerId: Int? = null,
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

    fun start(sourceContainerId: Int, requestedName: String): StartAttempt {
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
            val job = scope.launch(start = CoroutineStart.LAZY) { runCopy(operation, key) }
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

    private suspend fun runCopy(operation: Operation, nameKey: String) {
        try {
            val prepared = withContext(Dispatchers.IO) {
                val manager = ContainerManager(appContext)
                val source = manager.getContainerById(operation.sourceContainerId)
                    ?: throw IllegalStateException("Source container is unavailable")
                val sourceJson = FileUtils.readString(source.configFile)
                if (sourceJson.isNullOrBlank()) throw IllegalStateException("Source settings are unavailable")
                val data = ContainerSettingsCopy.prepare(JSONObject(sourceJson), operation.name)
                val contents = ContentsManager(appContext).apply { syncContents() }
                Triple(manager, data, contents)
            }
            val result = awaitCreation(operation.operationId, prepared.first, prepared.second, prepared.third)
            when (result.status) {
                ContainerManager.ContainerCreationStatus.CREATED -> complete(
                    operation.operationId, Status.SUCCEEDED, result.container.id
                )
                ContainerManager.ContainerCreationStatus.NAME_TAKEN -> complete(
                    operation.operationId, Status.NAME_TAKEN
                )
                ContainerManager.ContainerCreationStatus.CANCELLED -> complete(
                    operation.operationId, Status.CANCELLED
                )
                else -> complete(operation.operationId, Status.FAILED)
            }
        } catch (_: CancellationException) {
            complete(operation.operationId, Status.CANCELLED)
        } catch (_: Exception) {
            complete(operation.operationId, Status.FAILED)
        } finally {
            synchronized(lock) {
                activeNames.remove(nameKey)
                jobs.remove(operation.operationId)
                handles.remove(operation.operationId)
            }
        }
    }

    private suspend fun awaitCreation(
        operationId: String,
        manager: ContainerManager,
        data: JSONObject,
        contents: ContentsManager
    ): ContainerManager.ContainerCreationResult = suspendCancellableCoroutine { continuation ->
        var callbackFinished = false
        val handle = manager.createContainerFromSettingsAsync(data, contents) { result ->
            synchronized(lock) {
                callbackFinished = true
                handles.remove(operationId)
            }
            if (continuation.isActive) continuation.resume(result)
        }
        synchronized(lock) {
            if (!callbackFinished) handles[operationId] = handle
        }
        continuation.invokeOnCancellation {
            handle.cancel()
            synchronized(lock) { handles.remove(operationId) }
        }
    }

    private fun complete(operationId: String, status: Status, createdContainerId: Int? = null) {
        synchronized(lock) {
            mutableOperations.value = mutableOperations.value.map { operation ->
                if (operation.operationId == operationId) operation.copy(
                    status = status,
                    createdContainerId = createdContainerId,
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
