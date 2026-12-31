package com.pocketmind.app

import android.app.ActivityManager
import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.StatFs
import com.pocketmind.core.DeviceSpecs
import com.pocketmind.core.ModelCatalog
import com.pocketmind.core.ModelSpec
import com.pocketmind.core.advertisedRamGb
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.security.MessageDigest

sealed interface ModelState {
    data object Missing : ModelState
    data class Downloading(val done: Long, val total: Long, val note: String? = null) : ModelState
    data object Checking : ModelState
    data object Ready : ModelState
    data class Failed(val reason: String) : ModelState
}

/** Downloads models once and keeps them on the phone. */
class ModelStore(private val context: Context, private val settings: AppSettings) {
    private val downloads = context.getSystemService(DownloadManager::class.java)
    private val folder = File(context.getExternalFilesDir(null) ?: context.filesDir, "models").apply { mkdirs() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val watching = mutableMapOf<String, Job>()

    private val _states = MutableStateFlow(ModelCatalog.models.associate { it.id to if (file(it).exists()) ModelState.Ready else ModelState.Missing })
    val states: StateFlow<Map<String, ModelState>> = _states

    init {
        // Pick up downloads that carried on while the app was closed.
        ModelCatalog.models.filter { !file(it).exists() && settings.downloadId(it.id) >= 0 }.forEach(::watch)
    }

    fun file(model: ModelSpec) = File(folder, "${model.id}.litertlm")
    private fun partial(model: ModelSpec) = File(folder, "${model.id}.download")
    private fun set(model: ModelSpec, state: ModelState) = _states.update { it + (model.id to state) }

    fun download(model: ModelSpec, useMobileData: Boolean) {
        cancel(model)
        val request = DownloadManager.Request(Uri.parse(model.url))
            .setTitle(model.name)
            .setDescription("AI model for PocketMind")
            .setAllowedOverMetered(useMobileData)
            .setAllowedOverRoaming(false)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationUri(Uri.fromFile(partial(model)))
        set(model, ModelState.Downloading(0, model.sizeBytes))
        settings.setDownloadId(model.id, downloads.enqueue(request))
        watch(model)
    }

    fun cancel(model: ModelSpec) {
        synchronized(watching) { watching.remove(model.id) }?.cancel()
        val id = settings.downloadId(model.id)
        if (id >= 0) downloads.remove(id)
        settings.setDownloadId(model.id, null)
        partial(model).delete()
        if (!file(model).exists()) set(model, ModelState.Missing)
    }

    fun delete(model: ModelSpec) {
        cancel(model)
        file(model).delete()
        set(model, ModelState.Missing)
    }

    /** Uses a model file that is already on the phone, for phones that never go online. */
    fun import(model: ModelSpec, source: Uri) {
        cancel(model)
        val job = scope.launch {
            val target = partial(model)
            try {
                val resolver = context.contentResolver
                val total = resolver.openAssetFileDescriptor(source, "r")?.use { it.length } ?: -1
                (resolver.openInputStream(source) ?: throw IOException("can't open the file")).use { input ->
                    target.outputStream().use { output ->
                        val buffer = ByteArray(1 shl 20)
                        var done = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            done += n
                            set(model, ModelState.Downloading(done, if (total > 0) total else model.sizeBytes, "Copying"))
                        }
                    }
                }
                finish(model, "This file is not ${model.name}, or it is damaged.")
            } catch (e: IOException) {
                target.delete()
                set(model, ModelState.Failed("The file could not be copied: ${e.message}"))
            }
        }
        synchronized(watching) { watching[model.id] = job }
    }

    private fun watch(model: ModelSpec) {
        val job = scope.launch {
            while (true) {
                val ended = downloads.query(DownloadManager.Query().setFilterById(settings.downloadId(model.id))).use { c ->
                    if (c == null || !c.moveToFirst()) {
                        settings.setDownloadId(model.id, null)
                        set(model, ModelState.Missing)
                        return@use true
                    }
                    fun long(column: String) = c.getLong(c.getColumnIndexOrThrow(column))
                    val reason = long(DownloadManager.COLUMN_REASON).toInt()
                    when (long(DownloadManager.COLUMN_STATUS).toInt()) {
                        DownloadManager.STATUS_SUCCESSFUL -> {
                            finish(model, "The download was damaged. Please try again.")
                            true
                        }
                        DownloadManager.STATUS_FAILED -> {
                            cancel(model, keepWatcher = true)
                            set(model, ModelState.Failed(failure(reason)))
                            true
                        }
                        else -> {
                            val note = when (reason) {
                                DownloadManager.PAUSED_QUEUED_FOR_WIFI -> "Waiting for Wi-Fi"
                                DownloadManager.PAUSED_WAITING_FOR_NETWORK -> "Waiting for a connection"
                                DownloadManager.PAUSED_WAITING_TO_RETRY -> "Trying again soon"
                                else -> null
                            }.takeIf { long(DownloadManager.COLUMN_STATUS).toInt() == DownloadManager.STATUS_PAUSED }
                            val total = long(DownloadManager.COLUMN_TOTAL_SIZE_BYTES).takeIf { it > 0 } ?: model.sizeBytes
                            set(model, ModelState.Downloading(long(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR), total, note))
                            false
                        }
                    }
                }
                if (ended) break
                delay(700)
            }
        }
        synchronized(watching) { watching.put(model.id, job) }?.cancel()
    }

    private fun cancel(model: ModelSpec, @Suppress("UNUSED_PARAMETER") keepWatcher: Boolean) {
        downloads.remove(settings.downloadId(model.id))
        settings.setDownloadId(model.id, null)
        partial(model).delete()
    }

    private fun failure(reason: Int) = when (reason) {
        DownloadManager.ERROR_INSUFFICIENT_SPACE -> "There is not enough free storage."
        in 400..599 -> "The download site refused the request (error $reason)."
        else -> "The download stopped. Check your connection and try again."
    }

    private fun finish(model: ModelSpec, damaged: String) {
        set(model, ModelState.Checking)
        val done = partial(model)
        val good = done.length() == model.sizeBytes && sha256(done) == model.sha256
        if (good && done.renameTo(file(model))) {
            settings.setDownloadId(model.id, null)
            set(model, ModelState.Ready)
        } else {
            cancel(model, keepWatcher = true)
            set(model, ModelState.Failed(damaged))
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 20)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun device(): DeviceSpecs {
        val memory = ActivityManager.MemoryInfo().also { context.getSystemService(ActivityManager::class.java).getMemoryInfo(it) }
        val ram = if (Build.VERSION.SDK_INT >= 34) memory.advertisedMem else memory.totalMem
        // Some phones block these files, in which case the speed is unknown.
        val khz = (0 until Runtime.getRuntime().availableProcessors()).mapNotNull { cpu ->
            runCatching { File("/sys/devices/system/cpu/cpu$cpu/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull()
        }.maxOrNull()
        val model = Build.MODEL
        val maker = Build.MANUFACTURER.replaceFirstChar { it.uppercase() }
        return DeviceSpecs(
            name = if (model.startsWith(maker, ignoreCase = true)) model else "$maker $model",
            ramGb = advertisedRamGb(ram),
            freeStorageBytes = StatFs(folder.path).availableBytes,
            maxCpuGhz = khz?.let { it / 1_000_000.0 },
            is64Bit = Build.SUPPORTED_64_BIT_ABIS.isNotEmpty(),
        )
    }
}
