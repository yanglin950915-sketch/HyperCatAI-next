package com.hypercat.ai.proxy

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class ProxyRuntimeStatus { STOPPED, STARTING, CONNECTED, STOPPING, ERROR }

data class ProxyRuntimeSnapshot(
    val status: ProxyRuntimeStatus = ProxyRuntimeStatus.STOPPED,
    val detail: String = "尚未连接",
    val updatedAt: Long = 0L
)

object ProxyRuntimeStore {
    private const val PREFS = "hypercat_proxy_runtime"
    private val mutableState = MutableStateFlow(ProxyRuntimeSnapshot())
    val state: StateFlow<ProxyRuntimeSnapshot> = mutableState.asStateFlow()

    fun restore(context: Context) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val status = runCatching {
            ProxyRuntimeStatus.valueOf(prefs.getString("status", "STOPPED") ?: "STOPPED")
        }.getOrDefault(ProxyRuntimeStatus.STOPPED)
        mutableState.value = ProxyRuntimeSnapshot(
            status = if (status == ProxyRuntimeStatus.CONNECTED || status == ProxyRuntimeStatus.STARTING) ProxyRuntimeStatus.STOPPED else status,
            detail = if (status == ProxyRuntimeStatus.CONNECTED || status == ProxyRuntimeStatus.STARTING)
                "应用进程已恢复；请重新连接代理" else prefs.getString("detail", "尚未连接").orEmpty(),
            updatedAt = System.currentTimeMillis()
        )
    }

    fun update(context: Context, status: ProxyRuntimeStatus, detail: String) {
        val snapshot = ProxyRuntimeSnapshot(status, detail.take(500), System.currentTimeMillis())
        mutableState.value = snapshot
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("status", status.name)
            .putString("detail", snapshot.detail)
            .putLong("updated_at", snapshot.updatedAt)
            .apply()
    }
}
