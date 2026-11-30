package com.hypercat.ai.proxy

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.hypercat.ai.MainActivity
import com.hypercat.ai.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs mihomo in-process and exposes a VPN tunnel limited to HyperCat AI itself.
 * Mihomo's outbound sockets are protected from the VPN to prevent routing loops.
 */
class MihomoVpnService : VpnService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var tunDescriptor: ParcelFileDescriptor? = null
    private var coreStarted = false

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                ProxyRuntimeStore.update(this, ProxyRuntimeStatus.STOPPING, "正在断开代理…")
                serviceScope.launch { stopProxy() }
            }
            ACTION_START, null -> {
                try {
                    startAsForeground()
                    ProxyRuntimeStore.update(this, ProxyRuntimeStatus.STARTING, "正在启动 mihomo 内核…")
                    serviceScope.launch { startProxy() }
                } catch (error: Throwable) {
                    Log.e(TAG, "Unable to enter foreground before starting VPN", error)
                    ProxyRuntimeStore.update(
                        this,
                        ProxyRuntimeStatus.ERROR,
                        "启动失败（前台服务阶段）：${error.javaClass.simpleName}: ${error.message ?: "无详细信息"}"
                    )
                    stopForegroundCompat()
                    stopSelf(startId)
                }
            }
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    private suspend fun startProxy() {
        var stage = "读取配置"
        try {
            val profile = ProxyProfileStore.profileFile(this)
            require(ProxyProfileStore.hasProfile(this)) { "请先导入 Clash/Mihomo YAML 配置或订阅" }

            stage = "校验 Mihomo 配置"
            ProxyRuntimeStore.update(this, ProxyRuntimeStatus.STARTING, "正在校验 Mihomo 配置…")
            MihomoCore.validate(this, profile)

            stage = "初始化 Mihomo 内核"
            ProxyRuntimeStore.update(this, ProxyRuntimeStatus.STARTING, "正在初始化 Mihomo 内核…")
            MihomoCore.setup(this, profile)

            stage = "建立 Android VPN 隧道"
            ProxyRuntimeStore.update(this, ProxyRuntimeStatus.STARTING, "正在建立 Android VPN 隧道…")
            val trafficMode = ProxyTrafficScopeStore.mode(this)
            val selectedPackages = ProxyTrafficScopeStore.selectedPackages(this)
            val builder = Builder()
                .setSession("HyperCat AI · Agent 代理")
                .setMtu(1500)
                .addAddress("172.19.0.1", 30)
                .addRoute("0.0.0.0", 0)
                .addDnsServer("1.1.1.1")
                .addDnsServer("8.8.8.8")

            // Android supports either an allow-list or a deny-list, never both.
            // Selected mode keeps HyperCat AI included for its model/API requests.
            when (trafficMode) {
                ProxyTrafficMode.HYPERCAT_ONLY -> builder.addAllowedApplication(packageName)
                ProxyTrafficMode.SELECTED_APPS -> {
                    builder.addAllowedApplication(packageName)
                    selectedPackages.forEach { appPackage ->
                        if (appPackage != packageName) {
                            runCatching { builder.addAllowedApplication(appPackage) }
                                .onFailure { Log.w(TAG, "Skipping unavailable app package=$appPackage", it) }
                        }
                    }
                }
                ProxyTrafficMode.ALL_APPS -> Unit // No app filter: Android routes all app traffic.
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                builder.addAddress("fdfe:dcba:9876::1", 126)
                builder.addRoute("::", 0)
            }

            val descriptor = builder.establish()
                ?: error("Android 未能建立 VPN 隧道，请检查系统 VPN 授权或其他 VPN 是否正在运行")
            tunDescriptor = descriptor
            stage = "启动 Mihomo TUN"
            ProxyRuntimeStore.update(this, ProxyRuntimeStatus.STARTING, "正在启动 Mihomo TUN…")
            val fd = descriptor.detachFd()
            MihomoNativeBridge.startTun(
                fd,
                this,
                "HyperCat AI",
                "system",
                "172.19.0.1/30,fdfe:dcba:9876::1/126",
                "1.1.1.1,8.8.8.8",
                1500
            )
            coreStarted = true
            val scopeLabel = when (trafficMode) {
                ProxyTrafficMode.HYPERCAT_ONLY -> "仅 HyperCat AI"
                ProxyTrafficMode.SELECTED_APPS -> "HyperCat AI + ${selectedPackages.size} 个指定应用"
                ProxyTrafficMode.ALL_APPS -> "全部应用"
            }
            ProxyRuntimeStore.update(this, ProxyRuntimeStatus.CONNECTED, "代理已启动 · 流量范围：$scopeLabel")
            updateNotification("代理已连接 · $scopeLabel 经过代理")
        } catch (error: Throwable) {
            Log.e(TAG, "Failed to start mihomo VPN at stage=$stage", error)
            runCatching { if (MihomoNativeBridge.isLoaded()) MihomoNativeBridge.stopTun() }
            runCatching { tunDescriptor?.close() }
            tunDescriptor = null
            coreStarted = false
            val detail = "启动失败（$stage）：${error.javaClass.simpleName}: ${error.message ?: "无详细错误信息"}"
            ProxyRuntimeStore.update(this, ProxyRuntimeStatus.ERROR, detail)
            stopForegroundCompat()
            stopSelf()
        }
    }

    private suspend fun stopProxy() {
        withContext(Dispatchers.IO) {
            runCatching {
                if (MihomoNativeBridge.isLoaded() && coreStarted) MihomoNativeBridge.stopTun()
            }.onFailure { Log.w(TAG, "Error stopping mihomo", it) }
            runCatching { tunDescriptor?.close() }
            tunDescriptor = null
            coreStarted = false
        }
        ProxyRuntimeStore.update(this, ProxyRuntimeStatus.STOPPED, "代理已断开")
        stopForegroundCompat()
        stopSelf()
    }

    override fun onRevoke() {
        ProxyRuntimeStore.update(this, ProxyRuntimeStatus.STOPPING, "系统已撤销 VPN 授权")
        serviceScope.launch { stopProxy() }
        super.onRevoke()
    }

    override fun onDestroy() {
        if (coreStarted) runCatching { if (MihomoNativeBridge.isLoaded()) MihomoNativeBridge.stopTun() }
        runCatching { tunDescriptor?.close() }
        tunDescriptor = null
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun startAsForeground() {
        val notification = buildNotification("正在启动 mihomo 内核…")
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification(message: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(message))
    }

    private fun buildNotification(message: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = PendingIntent.getService(
            this, 1, Intent(this, MihomoVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("HyperCat AI · Clash 代理")
            .setContentText(message)
            .setContentIntent(openIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, "断开", stopIntent)
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Agent 代理连接", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun stopForegroundCompat() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            stopForeground(STOP_FOREGROUND_REMOVE)
        } else {
            @Suppress("DEPRECATION")
            stopForeground(true)
        }
    }

    companion object {
        private const val TAG = "HyperCatMihomo"
        private const val CHANNEL_ID = "hypercat_mihomo_proxy"
        private const val NOTIFICATION_ID = 7412
        const val ACTION_START = "com.hypercat.ai.proxy.START"
        const val ACTION_STOP = "com.hypercat.ai.proxy.STOP"

        fun start(context: android.content.Context) {
            val intent = Intent(context, MihomoVpnService::class.java).setAction(ACTION_START)
            ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: android.content.Context) {
            val intent = Intent(context, MihomoVpnService::class.java).setAction(ACTION_STOP)
            context.startService(intent)
        }
    }
}
