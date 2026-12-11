package com.hypercat.ai.rear

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Divider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

/**
 * First usable local Smart Partner workbench. Xiaomi system registration is deliberately
 * not simulated: the status text distinguishes local card management from system deployment.
 */
@Composable
fun SmartPartnerCenterPage(modifier: Modifier = Modifier, onGenerateCard: suspend (String, String, CardKind, String?) -> String) {
    val context = LocalContext.current
    val store = remember { SmartPartnerCardStore(context) }
    var cards by remember { mutableStateOf(store.list()) }
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var importStatus by remember { mutableStateOf("") }
    var capability by remember { mutableStateOf<CardCapability?>(null) }
    var rootChecking by remember { mutableStateOf(false) }
    var generating by remember { mutableStateOf(false) }
    var selectedKind by remember { mutableStateOf(CardKind.SMART_PARTNER) }
    var selectedBackend by remember { mutableStateOf(RearPrivilegeBackend.SHIZUKU) }
    var diagnosticOutput by remember { mutableStateOf("") }
    var diagnosticBusy by remember { mutableStateOf(false) }
    var previewCard by remember { mutableStateOf<SmartPartnerCard?>(null) }
    var editingCard by remember { mutableStateOf<SmartPartnerCard?>(null) }
    var editInstruction by remember { mutableStateOf("") }
    var pendingExportId by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val cardId = pendingExportId
        pendingExportId = null
        if (uri != null && cardId != null) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.use { store.exportBundle(cardId, it) }
                    ?: error("无法创建导出文件")
            }.onSuccess { importStatus = "卡片 ZIP 已导出；仍需通过已验证的小米系统流程安装。" }
                .onFailure { importStatus = "导出失败：${it.message ?: "文件写入异常"}" }
        }
    }
    val diagnosticExportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if (uri != null && diagnosticOutput.isNotBlank()) {
            runCatching {
                context.contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                    it.write("HyperCat AI 背屏系统诊断报告\n")
                    it.write("生成时间：${java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(java.util.Date())}\n")
                    it.write("设备：${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}\n")
                    it.write("系统：${android.os.Build.VERSION.RELEASE} / API ${android.os.Build.VERSION.SDK_INT}\n")
                    it.write("诊断后端：${selectedBackend.name}\n\n")
                    it.write(diagnosticOutput)
                } ?: error("无法创建报告文件")
            }.onSuccess { importStatus = "诊断报告已保存，可将 TXT 文件发给开发者。" }
                .onFailure { importStatus = "诊断报告导出失败：${it.message ?: "文件写入异常"}" }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.use(store::importBundle)
                    ?: error("无法读取所选文件")
            }.onSuccess {
                cards = store.list()
                importStatus = "已导入：${it.name}（本地卡片库）"
            }.onFailure {
                importStatus = "导入失败：${it.message ?: "文件格式不支持"}"
            }
        }
    }
    LaunchedEffect(Unit) {
        capability = withContext(Dispatchers.IO) { RearCardCapabilityProbe.inspect(context) }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("背屏卡片中心", style = MaterialTheme.typography.headlineSmall)
                Text("导入 HyperCat / Xiaomi MAML 卡片包，或用当前模型生成新卡片。", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("设备接入状态", style = MaterialTheme.typography.titleMedium)
                    Text(
                        capability?.let {
                            "Root：${if (it.rootAvailable) "已授权" else "待检测"} · Shizuku：${if (it.shizukuPermissionGranted) "已授权" else if (it.shizukuBinderAvailable) "服务已连接/待授权" else if (it.shizukuInstalled) "未连接" else "未安装"}"
                        } ?: "正在检查权限…",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    capability?.notes?.forEach { Text("· $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    OutlinedButton(
                        enabled = !rootChecking,
                        onClick = {
                            rootChecking = true
                            scope.launch {
                                val granted = withContext(Dispatchers.IO) { store.requestRootAuthorization() }
                                capability = capability?.copy(rootAvailable = granted)
                                rootChecking = false
                                importStatus = if (granted) "Root 授权检测成功" else "Root 未授权或检测超时"
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (rootChecking) "正在检测 Root…" else "检测 Root 授权") }
                    OutlinedButton(
                        enabled = capability?.shizukuBinderAvailable == true && capability?.shizukuPermissionGranted != true,
                        onClick = {
                            runCatching {
                                val clazz = Class.forName("rikka.shizuku.Shizuku")
                                clazz.getMethod("requestPermission", Int::class.javaPrimitiveType!!).invoke(null, 7314)
                            }.onSuccess { importStatus = "已发起 Shizuku 授权，请在系统弹窗中允许后刷新状态。" }
                                .onFailure { importStatus = "Shizuku 授权请求失败：${it.message}" }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("请求 Shizuku 授权") }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                capability = withContext(Dispatchers.IO) { RearCardCapabilityProbe.inspect(context) }
                                importStatus = "权限状态已刷新"
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("刷新权限状态") }
                    Divider()
                    Text("特权后端", style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            enabled = capability?.rootAvailable == true,
                            onClick = { selectedBackend = RearPrivilegeBackend.ROOT },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (selectedBackend == RearPrivilegeBackend.ROOT) "✓ Root" else "Root") }
                        OutlinedButton(
                            enabled = capability?.shizukuPermissionGranted == true,
                            onClick = { selectedBackend = RearPrivilegeBackend.SHIZUKU },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (selectedBackend == RearPrivilegeBackend.SHIZUKU) "✓ Shizuku" else "Shizuku") }
                    }
                    Text("授权后可运行只读深度探测：系统包与组件、Binder 服务、权限、卡片目录、预置清单及登记文件。Root 与 Shizuku 使用相同的诊断项目，不会自动切换权限后端。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(
                        enabled = !diagnosticBusy && when (selectedBackend) {
                            RearPrivilegeBackend.ROOT -> capability?.rootAvailable == true
                            RearPrivilegeBackend.SHIZUKU -> capability?.shizukuPermissionGranted == true
                        },
                        onClick = {
                            diagnosticBusy = true
                            scope.launch {
                                diagnosticOutput = withContext(Dispatchers.IO) {
                                    RearSystemDiagnostics.runAll(context, selectedBackend)
                                }
                                diagnosticBusy = false
                                importStatus = "完整诊断完成：已采集系统包、组件、Binder 服务、卡片目录和双屏信息。请导出完整 TXT 报告。"
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (diagnosticBusy) "正在执行完整诊断…" else "一键完整诊断（推荐）") }
                    Text("完整诊断会按顺序读取所有只读项目；单项失败会保留在报告中，不会中断其余项目。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("系统组件与接口探测", style = MaterialTheme.typography.titleSmall)
                    val diagnosticActions = listOf(
                        "system_packages" to "扫描相关系统包",
                        "miui_properties" to "读取 HyperOS 与设备属性",
                        "display_service" to "读取双屏与 Display 状态",
                        "binder_services" to "扫描 Binder 系统服务",
                        "target_package_details" to "读取关键系统包详情与版本",
                        "subscreen_components" to "枚举背屏中心组件与权限",
                        "theme_manager_components" to "枚举主题管理器组件与权限",
                        "theme_manager_storage" to "扫描主题管理器可访问目录",
                        "card_storage_paths" to "检查系统卡片资源目录",
                        "card_catalog_files" to "定位卡片清单与登记文件",
                        "card_sample_inspection" to "读取系统卡片样本结构与 XML"
                    )
                    diagnosticActions.forEach { (id, label) ->
                        OutlinedButton(
                            enabled = !diagnosticBusy && when (selectedBackend) {
                                RearPrivilegeBackend.ROOT -> capability?.rootAvailable == true
                                RearPrivilegeBackend.SHIZUKU -> capability?.shizukuPermissionGranted == true
                            },
                            onClick = {
                                diagnosticBusy = true
                                scope.launch {
                                    val section = runCatching {
                                        RearSystemDiagnostics.run(context, selectedBackend, id)
                                    }.getOrElse { "诊断失败：${it.message ?: "权限或系统接口不可用"}" }
                                    diagnosticOutput = diagnosticOutput + "\n\n===== ${label} =====\n" + section
                                    diagnosticBusy = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (diagnosticBusy) "正在读取…" else label) }
                    }
                    if (diagnosticOutput.isNotBlank()) {
                        OutlinedButton(
                            onClick = { diagnosticExportLauncher.launch("HyperCat-背屏诊断报告.txt") },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("导出诊断报告（TXT）") }
                        androidx.compose.foundation.text.selection.SelectionContainer {
                            Text(diagnosticOutput, style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant,
                                    RoundedCornerShape(12.dp)).padding(10.dp))
                        }
                    }
                    Text("系统卡片注册接口尚未通过本机 HyperOS 版本验证；本页不会伪报已部署到背屏。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("创建卡片", style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { selectedKind = CardKind.AI_APPLICATION },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (selectedKind == CardKind.AI_APPLICATION) "✓ AI 应用卡" else "AI 应用卡") }
                        OutlinedButton(
                            onClick = { selectedKind = CardKind.SMART_PARTNER },
                            modifier = Modifier.weight(1f)
                        ) { Text(if (selectedKind == CardKind.SMART_PARTNER) "✓ 智能伙伴" else "智能伙伴") }
                    }
                    OutlinedTextField(value = name, onValueChange = { name = it.take(48) },
                        modifier = Modifier.fillMaxWidth(), label = { Text("卡片名称") }, singleLine = true)
                    OutlinedTextField(value = description, onValueChange = { description = it.take(500) },
                        modifier = Modifier.fillMaxWidth(), label = { Text("描述你希望它做什么") }, minLines = 3)
                    if (editingCard != null) {
                        OutlinedTextField(value = editInstruction, onValueChange = { editInstruction = it.take(500) },
                            modifier = Modifier.fillMaxWidth(), label = { Text("本次修改要求") }, minLines = 2)
                        Text("正在修改：${editingCard?.name} · 保存后版本号自动递增",
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        TextButton(onClick = {
                            editingCard = null
                            editInstruction = ""
                            name = ""
                            description = ""
                        }) { Text("取消修改") }
                    }
                    Button(
                        enabled = !generating,
                        onClick = {
                            val safeName = name.trim()
                            val safeDescription = description.trim()
                            val currentEdit = editingCard
                            val requestedChange = if (currentEdit != null) editInstruction.trim() else safeDescription
                            if (safeName.isNotBlank() && requestedChange.isNotBlank()) {
                                generating = true
                                scope.launch {
                                    try {
                                        val oldHtml = currentEdit?.let { java.io.File(it.packageDir, it.entry).readText().take(256_000) }
                                        val html = onGenerateCard(safeName, requestedChange, selectedKind, oldHtml)
                                            .removePrefix("```html").removePrefix("```").removeSuffix("```").trim()
                                        val draftDescription = if (currentEdit != null) safeDescription.ifBlank { currentEdit.description } else safeDescription
                                        val draft = CardDraft(safeName, draftDescription, html, kind = selectedKind)
                                        val card = if (currentEdit != null) store.updateGenerated(currentEdit.id, draft) else store.saveGenerated(draft)
                                        cards = store.list()
                                        editingCard = null
                                        editInstruction = ""
                                        name = ""
                                        description = ""
                                        importStatus = if (currentEdit != null) "已修改并保存：${card.name}（版本 ${card.version}）" else "AI 已生成卡片：${card.name}"
                                    } catch (error: Exception) {
                                        importStatus = "AI 生成/修改失败：${error.message ?: "请检查模型配置"}"
                                    } finally { generating = false }
                                }
                            } else importStatus = if (currentEdit != null) "请填写本次修改要求。" else "请填写卡片名称和功能描述。"
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (generating) "正在生成…" else if (editingCard != null) "AI 修改并保存卡片" else if (selectedKind == CardKind.AI_APPLICATION) "AI 生成应用卡" else "AI 生成智能伙伴卡片") }
                    Text("卡片由当前配置的推理模型生成，并保存为可编辑的 HyperCat 卡片包。Agent 交互桥接及小米系统注册仍需完成后续适配。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        item {
            OutlinedButton(onClick = { importLauncher.launch(arrayOf("application/zip", "application/octet-stream")) },
                modifier = Modifier.fillMaxWidth()) { Text("导入 HyperCat / Xiaomi AI / MAML 卡片包") }
            if (importStatus.isNotBlank()) Text(importStatus, style = MaterialTheme.typography.bodySmall)
        }
        item { Text("我的智能伙伴（${cards.size}）", style = MaterialTheme.typography.titleMedium) }
        if (cards.isEmpty()) item {
            Text("还没有卡片。可以创建新卡片草稿，或导入兼容的 HyperCat 卡片包。",
                color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
        }
        items(cards, key = { it.id }) { card ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(card.name, style = MaterialTheme.typography.titleSmall)
                        Text(when (card.kind) { CardKind.AI_APPLICATION -> "AI 应用卡"; CardKind.SMART_PARTNER -> "智能伙伴"; CardKind.XIAOMI_MAML -> "小米 MAML" }, style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary)
                    }
                    Text(card.description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("版本 ${card.version} · 本地保存 · 尚未注册到妙享背屏",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (card.source in setOf(CardSource.GENERATED, CardSource.XIAOMI_AI, CardSource.XIAOMI_MAML)) {
                            OutlinedButton(onClick = { previewCard = card }, modifier = Modifier.weight(1f)) { Text("安全预览") }
                        }
                        if (card.source == CardSource.GENERATED) {
                            OutlinedButton(onClick = {
                                editingCard = card
                                name = card.name
                                description = card.description
                                selectedKind = card.kind
                                editInstruction = ""
                            }, modifier = Modifier.weight(1f)) { Text("AI 修改") }
                        }
                        OutlinedButton(onClick = {
                            pendingExportId = card.id
                            val safeFileName = card.name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(32).ifBlank { "rear-card" }
                            exportLauncher.launch("$safeFileName.zip")
                        }, modifier = Modifier.weight(1f)) { Text("导出 ZIP") }
                        OutlinedButton(
                            onClick = {
                                runCatching { store.deleteLocalCard(card.id) }
                                    .onSuccess {
                                        cards = store.list()
                                        if (previewCard?.id == card.id) previewCard = null
                                        importStatus = if (it) "已删除本地卡片副本（不会影响系统已安装卡片）" else "本地卡片文件不存在"
                                    }
                                    .onFailure { importStatus = "删除失败：${it.message}" }
                            },
                            modifier = Modifier.weight(1f)
                        ) { Text("删除本地副本") }
                    }
                }
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    previewCard?.let { card ->
        val html = remember(card.id) {
            runCatching { java.io.File(card.packageDir, card.entry).readText().take(256_000) }
                .getOrElse { "<html><body><h3>无法读取卡片预览</h3></body></html>" }
        }
        AlertDialog(
            onDismissRequest = { previewCard = null },
            title = { Text("预览：${card.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("预览运行在隔离 WebView 中：JavaScript、文件访问和网络请求均已关闭。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AndroidView(
                        modifier = Modifier.fillMaxWidth().height(280.dp),
                        factory = { viewContext ->
                            WebView(viewContext).apply {
                                settings.javaScriptEnabled = false
                                settings.domStorageEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.blockNetworkLoads = true
                                settings.loadsImagesAutomatically = true
                                settings.setSupportZoom(false)
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean = true
                                }
                                loadDataWithBaseURL(null, html, "text/html", "UTF-8", null)
                            }
                        },
                        update = { }
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { previewCard = null }) { Text("关闭") }
            }
        )
    }
}
