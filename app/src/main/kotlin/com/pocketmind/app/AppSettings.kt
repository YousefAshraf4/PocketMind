package com.pocketmind.app

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _guardrails = MutableStateFlow(prefs.getBoolean("guardrails", false))
    /** Off until the user turns it on. */
    val guardrails: StateFlow<Boolean> = _guardrails
    fun setGuardrails(on: Boolean) { prefs.edit().putBoolean("guardrails", on).apply(); _guardrails.value = on }

    private val _modelId = MutableStateFlow(prefs.getString("model", null))
    val modelId: StateFlow<String?> = _modelId
    fun setModel(id: String?) { prefs.edit().putString("model", id).apply(); _modelId.value = id }

    /** Proves that a shortcut came from one of PocketMind's own widgets. */
    val shortcutToken: String = prefs.getString("shortcut_token", null)
        ?: java.util.UUID.randomUUID().toString().also { prefs.edit().putString("shortcut_token", it).apply() }

    /**
     * A graphics driver can crash the whole app while a model loads. This is written before trying
     * and cleared after, so if the app comes back and finds it set, it uses the processor instead.
     */
    fun gpuFailed(modelId: String) = prefs.getBoolean("gpu_trying_$modelId", false)
    fun setGpuTrying(modelId: String, trying: Boolean) { prefs.edit().putBoolean("gpu_trying_$modelId", trying).commit() }

    fun downloadId(modelId: String) = prefs.getLong("download_$modelId", -1)
    fun setDownloadId(modelId: String, id: Long?) {
        prefs.edit().apply { if (id == null) remove("download_$modelId") else putLong("download_$modelId", id) }.commit()
    }
}
