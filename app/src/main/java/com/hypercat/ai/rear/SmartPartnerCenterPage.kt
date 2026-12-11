package com.hypercat.ai.rear

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.ui.viewinterop.AndroidView
import android.widget.VideoView
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File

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
    var generating by remember { mutableStateOf(false) }
    var selectedKind by remember { mutableStateOf(CardKind.SMART_PARTNER) }
    var previewCard by remember { mutableStateOf<SmartPartnerCard?>(null) }
    var editingCard by remember { mutableStateOf<SmartPartnerCard?>(null) }
    var editInstruction by remember { mutableStateOf("") }
    var pendingExportId by remember { mutableStateOf<String?>(null) }
    var mediaCard by remember { mutableStateOf<SmartPartnerCard?>(null) }
    var nicknameDraft by remember { mutableStateOf("") }
    var addressDraft by remember { mutableStateOf("") }
    var personaDraft by remember { mutableStateOf("性格亲切、活泼，善于自然交流。") }
    var voiceDraft by remember { mutableStateOf("default") }
    var mediaAssets by remember { mutableStateOf<List<PartnerAsset>>(emptyList()) }
    var selectedMediaAsset by remember { mutableStateOf<PartnerAsset?>(null) }
    var artworkPrompt by remember { mutableStateOf("完整全身二次元角色立绘，保持角色外观一致，干净背景，适合手机背屏显示。") }
    var motionPrompt by remember { mutableStateOf("角色自然眨眼、轻轻挥手、身体微微摆动，镜头固定，保持脸部、发型和服装一致。") }
    var mediaBusy by remember { mutableStateOf(false) }
    var mediaStatus by remember { mutableStateOf("") }
    var showPartnerWizard by remember { mutableStateOf(false) }
    var partnerWizardEditing by remember { mutableStateOf(false) }
    var wizardStep by remember { mutableStateOf(0) }
    var showAiAppDialog by remember { mutableStateOf(false) }
    var actionCard by remember { mutableStateOf<SmartPartnerCard?>(null) }
    var keyDialog by remember { mutableStateOf(false) }
    var apiKeyDraft by remember { mutableStateOf(RunwayApiKeyStore(context).get()) }
    val assetStore = remember { SmartPartnerAssetStore(context) }
    val runwayProvider = remember { RunwayCharacterProvider({ RunwayApiKeyStore(context).get() }, File(context.filesDir, "smart_partner_generation")) }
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
    val sourceImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val targetCard = mediaCard
        if (uri != null && targetCard != null) {
            runCatching { assetStore.importSourceImage(targetCard.packageDir, uri) }
                .onSuccess {
                    mediaAssets = assetStore.list(targetCard.packageDir)
                    selectedMediaAsset = it
                    mediaStatus = "参考形象已导入，可以开始生成静态形象。"
                }
                .onFailure { mediaStatus = "导入参考图失败：" + (it.message ?: "读取失败") }
        }
    }
    val visibleCards = cards.filter { card ->
        when (selectedKind) {
            CardKind.SMART_PARTNER -> card.kind == CardKind.SMART_PARTNER || card.kind == CardKind.XIAOMI_MAML
            CardKind.AI_APPLICATION -> card.kind == CardKind.AI_APPLICATION
            else -> false
        }
    }
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text("妙享背屏", style = MaterialTheme.typography.headlineSmall)
                Text("管理智能伙伴与 AI 应用卡片", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { selectedKind = CardKind.SMART_PARTNER; editingCard = null },
                    modifier = Modifier.weight(1f), enabled = selectedKind != CardKind.SMART_PARTNER) {
                    Text("智能伙伴")
                }
                Button(onClick = { selectedKind = CardKind.AI_APPLICATION; editingCard = null },
                    modifier = Modifier.weight(1f), enabled = selectedKind != CardKind.AI_APPLICATION) {
                    Text("AI 应用卡")
                }
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (selectedKind == CardKind.SMART_PARTNER) "智能伙伴" else "AI 应用卡",
                        style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (selectedKind == CardKind.SMART_PARTNER)
                            "创建有形象、有动作和个性资料的背屏伙伴。"
                        else "独立创建和管理 AI 应用卡，不与伙伴形象混合。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = {
                            if (selectedKind == CardKind.SMART_PARTNER) {
                                val draft = runCatching {
                                    store.saveGenerated(CardDraft(
                                        "新智能伙伴", "待完善的智能伙伴",
                                        "<!doctype html><html><head><meta charset='utf-8'></head><body><main>Smart Partner</main></body></html>",
                                        kind = CardKind.SMART_PARTNER
                                    ))
                                }.getOrElse {
                                    importStatus = "创建失败：${it.message ?: "本地保存失败"}"
                                    return@Button
                                }
                                mediaCard = draft
                                partnerWizardEditing = false
                                description = ""
                                mediaAssets = assetStore.list(draft.packageDir)
                                selectedMediaAsset = null
                                nicknameDraft = ""
                                addressDraft = ""
                                personaDraft = "性格亲切、活泼，善于自然交流。"
                                voiceDraft = "default"
                                wizardStep = 0
                                mediaStatus = "先导入参考图片，再生成伙伴形象。"
                                showPartnerWizard = true
                            } else {
                                name = ""
                                description = ""
                                editingCard = null
                                editInstruction = ""
                                showAiAppDialog = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (selectedKind == CardKind.SMART_PARTNER) "创建智能伙伴" else "创建 AI 应用卡") }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                            Text("导入卡片")
                        }
                        OutlinedButton(onClick = {
                            keyDialog = true
                            apiKeyDraft = RunwayApiKeyStore(context).get()
                        }, modifier = Modifier.weight(1f)) { Text("生成服务设置") }
                    }
                }
            }
        }
        item {
            Text(
                if (selectedKind == CardKind.SMART_PARTNER) "我的智能伙伴（${visibleCards.size}）"
                else "我的 AI 应用卡（${visibleCards.size}）",
                style = MaterialTheme.typography.titleMedium
            )
        }
        if (visibleCards.isEmpty()) item {
            Text(
                if (selectedKind == CardKind.SMART_PARTNER) "还没有智能伙伴，点击上方按钮开始创建。"
                else "还没有 AI 应用卡，点击上方按钮创建或导入。",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium
            )
        }
        items(visibleCards, key = { it.id }) { card ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(card.name, style = MaterialTheme.typography.titleSmall)
                        Text("v${card.version}", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Text(card.description, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                    Text("本地卡片 · 尚未注册到妙享背屏", style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { actionCard = card }, modifier = Modifier.fillMaxWidth()) {
                        Text("管理")
                    }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { importLauncher.launch(arrayOf("*/*")) }, modifier = Modifier.weight(1f)) {
                    Text("导入 .mtz / MAML")
                }
                OutlinedButton(onClick = {
                    keyDialog = true
                    apiKeyDraft = RunwayApiKeyStore(context).get()
                }, modifier = Modifier.weight(1f)) { Text("创作服务设置") }
            }
            if (importStatus.isNotBlank()) Text(importStatus, style = MaterialTheme.typography.bodySmall)
        }
        item { Spacer(Modifier.height(24.dp)) }
    }

    if (showPartnerWizard) {
        val card = mediaCard
        AlertDialog(
            onDismissRequest = {
                if (!mediaBusy) {
                    showPartnerWizard = false
                    if (!partnerWizardEditing) card?.let { runCatching { store.deleteLocalCard(it.id) } }
                    cards = store.list()
                    mediaCard = null
                }
            },
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("创建智能伙伴")
                    Text(
                        when (wizardStep) {
                            0 -> "第 1 步 · 生成角色形象"
                            1 -> "第 2 步 · 生成动态动作"
                            else -> "第 3 步 · 设置伙伴资料"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().height(480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (card == null) {
                        Text("伙伴草稿不可用，请关闭后重新创建。")
                    } else if (wizardStep == 0) {
                        Text("选择一张参考图片，AI 会以它为基础生成新的伙伴形象。对结果不满意，可以修改描述后重新生成。")
                        OutlinedButton(
                            enabled = !mediaBusy,
                            onClick = { sourceImageLauncher.launch(arrayOf("image/png", "image/jpeg", "image/webp")) },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (mediaAssets.any { it.kind == PartnerAssetKind.SOURCE_IMAGE }) "更换参考图片" else "选择参考图片") }
                        OutlinedTextField(
                            value = artworkPrompt,
                            onValueChange = { artworkPrompt = it.take(1000) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("希望生成的角色形象") },
                            minLines = 3
                        )
                        Button(
                            enabled = !mediaBusy && artworkPrompt.isNotBlank() &&
                                mediaAssets.any { it.kind == PartnerAssetKind.SOURCE_IMAGE },
                            onClick = {
                                val referenceAsset = mediaAssets.lastOrNull { it.kind == PartnerAssetKind.SOURCE_IMAGE }
                                    ?: return@Button
                                val reference = File(card.packageDir, referenceAsset.relativePath)
                                mediaBusy = true
                                mediaStatus = "正在生成角色形象…"
                                scope.launch {
                                    try {
                                        val result = runwayProvider.generate(
                                            ArtworkGenerationRequest(artworkPrompt.trim(), referenceImage = reference, aspectRatio = "1080:1440")
                                        )
                                        val saved = assetStore.saveGenerated(
                                            card.packageDir, result.getOrThrow(), PartnerAssetKind.GENERATED_IMAGE, artworkPrompt
                                        )
                                        mediaAssets = assetStore.list(card.packageDir)
                                        selectedMediaAsset = saved
                                        mediaStatus = "新形象已生成。可以重新生成，或确认当前形象进入下一步。"
                                    } catch (error: Exception) {
                                        mediaStatus = "形象生成失败：${error.message ?: "请检查服务配置和额度"}"
                                    } finally { mediaBusy = false }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (mediaBusy) "正在生成…" else "生成 / 重新生成形象") }
                        selectedMediaAsset?.takeIf { it.kind == PartnerAssetKind.GENERATED_IMAGE }?.let { asset ->
                            val imageFile = File(card.packageDir, asset.relativePath)
                            val bitmap = remember(asset.relativePath) { BitmapFactory.decodeFile(imageFile.absolutePath) }
                            if (bitmap != null) Image(
                                bitmap.asImageBitmap(), contentDescription = "AI 生成的伙伴形象",
                                modifier = Modifier.fillMaxWidth().height(230.dp), contentScale = ContentScale.Fit
                            )
                            Text("当前形象：${asset.relativePath.substringAfterLast('/')}",
                                style = MaterialTheme.typography.labelSmall)
                        }
                        mediaAssets.filter { it.kind == PartnerAssetKind.GENERATED_IMAGE }.forEach { asset ->
                            OutlinedButton(
                                enabled = !mediaBusy,
                                onClick = { selectedMediaAsset = asset },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text((if (selectedMediaAsset?.id == asset.id) "✓ " else "") + "选择历史形象 · ${asset.relativePath.substringAfterLast('/')}") }
                        }
                    } else if (wizardStep == 1) {
                        Text("确认静态形象后，再让 AI 生成真正的视频动作。视频将以当前选中的静态形象作为首帧。")
                        val imageAsset = selectedMediaAsset?.takeIf { it.kind == PartnerAssetKind.GENERATED_IMAGE }
                        if (imageAsset != null && card != null) {
                            val imageFile = File(card.packageDir, imageAsset.relativePath)
                            val bitmap = remember(imageAsset.relativePath) { BitmapFactory.decodeFile(imageFile.absolutePath) }
                            if (bitmap != null) Image(
                                bitmap.asImageBitmap(), contentDescription = "已确认的静态形象",
                                modifier = Modifier.fillMaxWidth().height(190.dp), contentScale = ContentScale.Fit
                            )
                        }
                        OutlinedTextField(
                            value = motionPrompt,
                            onValueChange = { motionPrompt = it.take(1000) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("希望角色做什么动作") },
                            minLines = 3
                        )
                        Button(
                            enabled = !mediaBusy && imageAsset != null && motionPrompt.isNotBlank(),
                            onClick = {
                                val imageAssetNow = selectedMediaAsset ?: return@Button
                                val imageFile = File(card.packageDir, imageAssetNow.relativePath)
                                mediaBusy = true
                                mediaStatus = "正在生成动态视频…"
                                scope.launch {
                                    try {
                                        val result = runwayProvider.animate(MotionGenerationRequest(motionPrompt.trim(), imageFile, 5, "720:1280"))
                                        assetStore.saveGenerated(card.packageDir, result.getOrThrow(), PartnerAssetKind.GENERATED_MOTION, motionPrompt)
                                        mediaAssets = assetStore.list(card.packageDir)
                                        selectedMediaAsset = imageAssetNow
                                        mediaStatus = "动态视频已生成并保存。"
                                    } catch (error: Exception) {
                                        mediaStatus = "动态生成失败：${error.message ?: "请检查服务配置和额度"}"
                                    } finally { mediaBusy = false }
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text(if (mediaBusy) "正在生成…" else "生成 / 重新生成动态视频") }
                        mediaAssets.filter { it.kind == PartnerAssetKind.GENERATED_MOTION }.forEach { asset ->
                            val videoFile = File(card.packageDir, asset.relativePath)
                            if (videoFile.isFile) {
                                Text("动态预览", style = MaterialTheme.typography.labelMedium)
                                AndroidView(
                                    factory = { viewContext ->
                                        VideoView(viewContext).apply {
                                            setVideoPath(videoFile.absolutePath)
                                            setOnPreparedListener { player -> player.isLooping = true; start() }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth().height(190.dp),
                                    update = { video -> if (!video.isPlaying) video.start() }
                                )
                            }
                        }
                    } else {
                        Text("最后完善伙伴资料。确认后，形象、视频和资料会一起保存在同一个伙伴卡片中。")
                        OutlinedTextField(value = nicknameDraft, onValueChange = { nicknameDraft = it.take(48) },
                            modifier = Modifier.fillMaxWidth(), label = { Text("伙伴昵称") }, singleLine = true)
                        OutlinedTextField(value = description, onValueChange = { description = it.take(500) },
                            modifier = Modifier.fillMaxWidth(), label = { Text("伙伴简介") }, minLines = 2)
                        OutlinedTextField(value = addressDraft, onValueChange = { addressDraft = it.take(48) },
                            modifier = Modifier.fillMaxWidth(), label = { Text("伙伴怎么称呼你") }, singleLine = true)
                        OutlinedTextField(value = personaDraft, onValueChange = { personaDraft = it.take(500) },
                            modifier = Modifier.fillMaxWidth(), label = { Text("性格与人设") }, minLines = 2)
                        OutlinedTextField(value = voiceDraft, onValueChange = { voiceDraft = it.take(64) },
                            modifier = Modifier.fillMaxWidth(), label = { Text("语音 ID") }, singleLine = true)
                    }
                    if (mediaStatus.isNotBlank()) Text(mediaStatus, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary)
                }
            },
            confirmButton = {
                when (wizardStep) {
                    0 -> TextButton(
                        enabled = !mediaBusy && selectedMediaAsset?.kind == PartnerAssetKind.GENERATED_IMAGE,
                        onClick = { wizardStep = 1; mediaStatus = "" }
                    ) { Text("确认形象，下一步") }
                    1 -> TextButton(
                        enabled = !mediaBusy && mediaAssets.any { it.kind == PartnerAssetKind.GENERATED_MOTION },
                        onClick = { wizardStep = 2; mediaStatus = "" }
                    ) { Text("确认动态，下一步") }
                    else -> TextButton(
                        enabled = !mediaBusy && nicknameDraft.isNotBlank(),
                        onClick = {
                            val target = card ?: return@TextButton
                            runCatching {
                                store.updateGeneratedProfile(
                                    target.id, nicknameDraft.trim(),
                                    description.trim().ifBlank { personaDraft.trim() },
                                    addressDraft.trim(), personaDraft.trim(), voiceDraft.trim()
                                )
                            }.onSuccess {
                                cards = store.list()
                                showPartnerWizard = false
                                partnerWizardEditing = false
                                mediaCard = null
                                mediaStatus = ""
                                importStatus = "智能伙伴已保存：${nicknameDraft.trim()}（本地卡片）"
                            }.onFailure {
                                mediaStatus = "保存伙伴资料失败：${it.message ?: "写入失败"}"
                            }
                        }
                    ) { Text("完成并保存伙伴") }
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (wizardStep > 0) TextButton(enabled = !mediaBusy, onClick = { wizardStep--; mediaStatus = "" }) { Text("上一步") }
                    TextButton(enabled = !mediaBusy, onClick = {
                        showPartnerWizard = false
                        if (!partnerWizardEditing) card?.let { runCatching { store.deleteLocalCard(it.id) } }
                        cards = store.list()
                        mediaCard = null
                        mediaStatus = ""
                    }) { Text("取消") }
                }
            }
        )
    }

    if (showAiAppDialog) {
        AlertDialog(
            onDismissRequest = { if (!generating) showAiAppDialog = false },
            title = { Text(if (editingCard == null) "创建 AI 应用卡" else "修改 AI 应用卡") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().height(360.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(value = name, onValueChange = { name = it.take(48) },
                        modifier = Modifier.fillMaxWidth(), label = { Text("应用名称") }, singleLine = true)
                    OutlinedTextField(value = description, onValueChange = { description = it.take(500) },
                        modifier = Modifier.fillMaxWidth(), label = { Text("应用功能描述") }, minLines = 3)
                    if (editingCard != null) OutlinedTextField(value = editInstruction, onValueChange = { editInstruction = it.take(500) },
                        modifier = Modifier.fillMaxWidth(), label = { Text("本次修改要求") }, minLines = 2)
                    Text("AI 应用卡独立于智能伙伴；生成内容保存为 HyperCat 本地卡片。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !generating && name.isNotBlank() &&
                        (if (editingCard != null) editInstruction.isNotBlank() else description.isNotBlank()),
                    onClick = {
                        val safeName = name.trim()
                        val safeDescription = description.trim()
                        val currentEdit = editingCard
                        val requestedChange = if (currentEdit != null) editInstruction.trim() else safeDescription
                        generating = true
                        scope.launch {
                            try {
                                val oldHtml = currentEdit?.let { File(it.packageDir, it.entry).readText().take(256_000) }
                                val html = onGenerateCard(safeName, requestedChange, CardKind.AI_APPLICATION, oldHtml)
                                    .removePrefix("```html").removePrefix("```").removeSuffix("```").trim()
                                val draftDescription = safeDescription.ifBlank { currentEdit?.description.orEmpty() }
                                val draft = CardDraft(safeName, draftDescription, html, kind = CardKind.AI_APPLICATION)
                                val saved = if (currentEdit != null) store.updateGenerated(currentEdit.id, draft) else store.saveGenerated(draft)
                                cards = store.list()
                                editingCard = null
                                editInstruction = ""
                                showAiAppDialog = false
                                name = ""
                                description = ""
                                importStatus = if (currentEdit != null) "已修改并保存：${saved.name}" else "AI 应用卡已生成：${saved.name}"
                            } catch (error: Exception) {
                                importStatus = "AI 应用卡生成失败：${error.message ?: "请检查模型配置"}"
                            } finally { generating = false }
                        }
                    }
                ) { Text(if (generating) "正在生成…" else if (editingCard != null) "保存修改" else "生成 AI 应用卡") }
            },
            dismissButton = { TextButton(enabled = !generating, onClick = { showAiAppDialog = false; editingCard = null }) { Text("取消") } }
        )
    }

    actionCard?.let { card ->
        AlertDialog(
            onDismissRequest = { actionCard = null },
            title = { Text("管理：${card.name}") },
            text = { Text("选择要执行的卡片操作。删除仅删除 HyperCat 本地副本，不会删除系统已安装内容。") },
            confirmButton = {
                TextButton(onClick = { previewCard = card; actionCard = null }) { Text("预览") }
            },
            dismissButton = {
                Column(horizontalAlignment = androidx.compose.ui.Alignment.End) {
                    if (card.source == CardSource.GENERATED) TextButton(onClick = {
                        actionCard = null
                        if (card.kind == CardKind.AI_APPLICATION) {
                            editingCard = card
                            name = card.name
                            description = card.description
                            editInstruction = ""
                            showAiAppDialog = true
                        } else if (card.kind == CardKind.SMART_PARTNER) {
                            mediaCard = card
                            partnerWizardEditing = true
                            mediaAssets = assetStore.list(card.packageDir)
                            selectedMediaAsset = mediaAssets.lastOrNull { it.kind == PartnerAssetKind.GENERATED_IMAGE }
                                ?: mediaAssets.lastOrNull { it.kind == PartnerAssetKind.SOURCE_IMAGE }
                            val profile = runCatching {
                                val file = File(card.packageDir, "smart-partner-profile.json")
                                if (file.isFile && file.length() <= 32_768) org.json.JSONObject(file.readText()) else org.json.JSONObject()
                            }.getOrDefault(org.json.JSONObject())
                            nicknameDraft = profile.optString("nickname", card.name)
                            addressDraft = profile.optString("userAddress", "")
                            personaDraft = profile.optString("persona", "性格亲切、活泼，善于自然交流。")
                            voiceDraft = profile.optString("voiceId", "default")
                            description = card.description
                            wizardStep = 0
                            mediaStatus = "正在编辑已有伙伴，可以重新生成形象或动作，也可以直接进入资料步骤。"
                            showPartnerWizard = true
                        }
                    }) { Text("编辑") }
                    TextButton(onClick = {
                        pendingExportId = card.id
                        val safeFileName = card.name.replace(Regex("[^A-Za-z0-9._-]"), "_").take(32).ifBlank { "rear-card" }
                        exportLauncher.launch("$safeFileName.zip")
                        actionCard = null
                    }) { Text("导出 ZIP") }
                    TextButton(onClick = {
                        runCatching { store.deleteLocalCard(card.id) }
                            .onSuccess {
                                cards = store.list()
                                if (previewCard?.id == card.id) previewCard = null
                                importStatus = "已删除本地卡片副本（不会影响系统已安装卡片）"
                            }
                            .onFailure { importStatus = "删除失败：${it.message}" }
                        actionCard = null
                    }) { Text("删除本地副本") }
                    TextButton(onClick = { actionCard = null }) { Text("关闭") }
                }
            }
        )
    }

    if (keyDialog) {
        AlertDialog(
            onDismissRequest = { keyDialog = false },
            title = { Text("图像与视频生成服务") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("使用 Runway Dev 的图像生成与图生视频接口。API Key 仅保存在本机 Android 加密存储中。生成会消耗服务商额度。")
                    OutlinedTextField(
                        value = apiKeyDraft,
                        onValueChange = { apiKeyDraft = it.take(512) },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("Runway API Key") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    RunwayApiKeyStore(context).save(apiKeyDraft)
                    keyDialog = false
                    importStatus = if (apiKeyDraft.isBlank()) "已清除 Runway API Key。" else "Runway API Key 已加密保存。"
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = {
                    RunwayApiKeyStore(context).clear()
                    apiKeyDraft = ""
                    keyDialog = false
                    importStatus = "已清除 Runway API Key。"
                }) { Text("清除密钥") }
            }
        )
    }


    previewCard?.let { card ->
        val previewBitmap = remember(card.id) {
            runCatching {
                val generatedArtwork = assetStore.list(card.packageDir)
                    .lastOrNull { it.kind == PartnerAssetKind.GENERATED_IMAGE }
                    ?.let { File(card.packageDir, it.relativePath) }
                    ?.takeIf { it.isFile }
                val candidates = listOfNotNull(generatedArtwork) + card.packageDir.walkTopDown()
                    .maxDepth(10)
                    .filter { file ->
                        file.isFile && file.length() in 1..(8L * 1024L * 1024L) &&
                            file.extension.lowercase() in setOf("png", "jpg", "jpeg", "webp")
                    }
                    .toList()
                    .sortedBy { file ->
                        val path = file.relativeTo(card.packageDir).invariantSeparatorsPath.lowercase()
                        when {
                            path.contains("preview") || path.contains("snapshot") -> 0
                            path.contains("avatar") || path.contains("partner") || path.contains("companion") -> 1
                            path.contains("rearscreen") -> 2
                            path.contains("icon") || path.contains("cover") || path.contains("thumb") -> 3
                            else -> 4
                        }
                    }
                    .distinctBy { it.absolutePath }
                candidates.firstNotNullOfOrNull { file ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(file.absolutePath, bounds)
                    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) null else {
                        var sample = 1
                        while (bounds.outWidth / sample > 1200 || bounds.outHeight / sample > 1200) sample *= 2
                        BitmapFactory.decodeFile(file.absolutePath, BitmapFactory.Options().apply {
                            inSampleSize = sample
                            inPreferredConfig = Bitmap.Config.ARGB_8888
                        })
                    }
                }
            }.getOrNull()
        }
        AlertDialog(
            onDismissRequest = { previewCard = null },
            title = { Text("伙伴形象：${card.name}") },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth().height(320.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (previewBitmap != null) {
                        Image(
                            bitmap = previewBitmap.asImageBitmap(),
                            contentDescription = "${card.name} 伙伴形象预览",
                            modifier = Modifier.fillMaxWidth().height(280.dp),
                            contentScale = ContentScale.Fit
                        )
                    } else {
                        Text(
                            "这个卡片包中没有找到可直接展示的伙伴预览图片。请检查 .mtz 是否包含 preview、snapshot 或 rearscreen 图片资源。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(card.description, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = { previewCard = null }) { Text("关闭") }
            }
        )
    }
}
