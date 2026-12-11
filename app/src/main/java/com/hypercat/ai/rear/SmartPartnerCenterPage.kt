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
@Composab                    if (selectedKind == CardKind.SMART_PARTNER && editingCard == null) {
                            Column(
                                modifier = Modifier.fillMaxWidth().height(520.dp).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text("形象生成", style = MaterialTheme.typography.titleMedium)
                                Text("先导入或选择一张参考图片，再根据提示词生成新的静态形象。静态形象确认后，再进入第二阶段生成动作视频。", style = MaterialTheme.typography.bodySmall)
                                OutlinedButton(
                                    enabled = !mediaBusy,
                                    onClick = { sourceImageLauncher.launch(arrayOf("image/png", "image/jpeg", "image/webp")) },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("导入参考图片") }
                                OutlinedTextField(
                                    value = artworkPrompt,
                                    onValueChange = { artworkPrompt = it.take(1000) },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("静态形象描述") },
                                    minLines = 3
                                )
                                Button(
                                    enabled = !mediaBusy && artworkPrompt.isNotBlank() &&
                                        selectedMediaAsset?.kind != PartnerAssetKind.GENERATED_MOTION &&
                                        selectedMediaAsset != null,
                                    onClick = {
                                        mediaBusy = true
                                        mediaStatus = "正在提交静态形象生成任务…"
                                        scope.launch {
                                            try {
                                                val reference = selectedMediaAsset
                                                    ?.takeIf { it.kind != PartnerAssetKind.GENERATED_MOTION }
                                                    ?.let { File(draftWorkspace, it.relativePath) }
                                                    ?: error("请先导入或选择一张参考图片")
                                                val result = runwayProvider.generate(
                                                    ArtworkGenerationRequest(artworkPrompt.trim(), referenceImage = reference, aspectRatio = "1080:1440")
                                                )
                                                val saved = assetStore.saveGenerated(
                                                    draftWorkspace, result.getOrThrow(), PartnerAssetKind.GENERATED_IMAGE, artworkPrompt
                                                )
                                                mediaAssets = assetStore.list(draftWorkspace)
                                                selectedMediaAsset = saved
                                                mediaStatus = "静态形象已生成并保存。确认形象后，可继续生成动态动作。"
                                            } catch (error: Exception) {
                                                mediaStatus = "静态形象生成失败：" + (error.message ?: "请检查 API Key、网络和服务商额度")
                                            } finally { mediaBusy = false }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (mediaBusy) "正在生成…" else "生成静态形象") }
            
                                selectedMediaAsset?.let { asset ->
                                    val selectedFile = File(draftWorkspace, asset.relativePath)
                                    if (asset.kind != PartnerAssetKind.GENERATED_MOTION && selectedFile.isFile) {
                                        val bitmap = remember(asset.relativePath) { BitmapFactory.decodeFile(selectedFile.absolutePath) }
                                        if (bitmap != null) {
                                            Image(
                                                bitmap.asImageBitmap(),
                                                contentDescription = "静态形象预览",
                                                modifier = Modifier.fillMaxWidth().height(220.dp),
                                                contentScale = ContentScale.Fit
                                            )
                                        }
                                    }
                                    Text("当前选择：" + asset.kind.name, style = MaterialTheme.typography.labelSmall)
                                }
            
                                mediaAssets.filter { it.kind == PartnerAssetKind.SOURCE_IMAGE || it.kind == PartnerAssetKind.GENERATED_IMAGE }.forEach { asset ->
                                    OutlinedButton(
                                        enabled = !mediaBusy,
                                        onClick = { selectedMediaAsset = asset },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text((if (selectedMediaAsset?.id == asset.id) "✓ " else "") +
                                            (if (asset.kind == PartnerAssetKind.GENERATED_IMAGE) "已生成形象 · " else "参考原图 · ") + asset.relativePath.substringAfterLast('/'))
                                    }
                                }
                                Text("动态动作", style = MaterialTheme.typography.titleMedium)
                                Text("只使用已生成的静态形象作为视频首帧，不会把 CSS 动画或帧循环当作 AI 视频。", style = MaterialTheme.typography.bodySmall)
                                OutlinedTextField(
                                    value = motionPrompt,
                                    onValueChange = { motionPrompt = it.take(1000) },
                                    modifier = Modifier.fillMaxWidth(),
                                    label = { Text("动作描述") },
                                    minLines = 3
                                )
                                Button(
                                    enabled = !mediaBusy && selectedMediaAsset?.kind == PartnerAssetKind.GENERATED_IMAGE && motionPrompt.isNotBlank(),
                                    onClick = {
                                        val imageAsset = selectedMediaAsset ?: return@Button
                                        val imageFile = File(draftWorkspace, imageAsset.relativePath)
                                        mediaBusy = true
                                        mediaStatus = "正在提交图生视频任务…"
                                        scope.launch {
                                            try {
                                                val result = runwayProvider.animate(
                                                    MotionGenerationRequest(motionPrompt.trim(), imageFile, 5, "720:1280")
                                                )
                                                val saved = assetStore.saveGenerated(
                                                    draftWorkspace, result.getOrThrow(), PartnerAssetKind.GENERATED_MOTION, motionPrompt
                                                )
                                                mediaAssets = assetStore.list(draftWorkspace)
                                                selectedMediaAsset = imageAsset
                                                mediaStatus = "动态视频已生成并保存。"
                                            } catch (error: Exception) {
                                                mediaStatus = "动态视频生成失败：" + (error.message ?: "请检查 API Key、网络和服务商额度")
                                            } finally { mediaBusy = false }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text(if (mediaBusy) "正在生成…" else "根据当前静态形象生成动作视频（5 秒）") }
            
                                mediaAssets.filter { it.kind == PartnerAssetKind.GENERATED_MOTION }.forEach { asset ->
                                    val videoFile = File(draftWorkspace, asset.relativePath)
                                    if (videoFile.isFile) {
                                        Text("动态预览 · " + videoFile.name, style = MaterialTheme.typography.labelMedium)
                                        AndroidView(
                                            factory = { viewContext ->
                                                VideoView(viewContext).apply {
                                                    setVideoPath(videoFile.absolutePath)
                                                    setOnPreparedListener { player -> player.isLooping = true; start() }
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth().height(220.dp),
                                            update = { video -> if (!video.isPlaying) video.start() }
                                        )
                                    }
                                }
                                if (mediaStatus.isNotBlank()) {
                                    Text(mediaStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                                Text("形象与动作会随智能伙伴一起保存。",
                                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        Button(
                            enabled = !mediaBusy && !generating && name.isNotBlank() &&
                                mediaAssets.any { it.kind == PartnerAssetKind.GENERATED_IMAGE } &&
                                mediaAssets.any { it.kind == PartnerAssetKind.GENERATED_MOTION },
                            onClick = {
                                val safeName = name.trim()
                                val safeDescription = description.trim().ifBlank { personaDraft }
                                runCatching {
                                    val escapedName = safeName.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                                    val escapedDescription = safeDescription.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                                    val card = store.saveGenerated(CardDraft(
                                        safeName,
                                        safeDescription,
                                        "<!doctype html><html><head><meta charset='utf-8'><meta name='viewport' content='width=device-width,initial-scale=1'></head><body><main><h1>" + escapedName + "</h1><p>" + escapedDescription + "</p><p>nickname=" + nicknameDraft + "; address=" + addressDraft + "; voice=" + voiceDraft + "</p></main></body></html>",
                                        kind = CardKind.SMART_PARTNER
                                    ))
                                    val sourceAssets = File(draftWorkspace, "assets/partner")
                                    val targetAssets = File(card.packageDir, "assets/partner").apply { mkdirs() }
                                    sourceAssets.listFiles()?.filter { it.isFile }?.forEach { it.copyTo(File(targetAssets, it.name), overwrite = true) }
                                    File(draftWorkspace, "partner-assets.json").takeIf { it.isFile }?.copyTo(File(card.packageDir, "partner-assets.json"), overwrite = true)
                                    card
                                }.onSuccess { card ->
                                    cards = store.list()
                                    name = ""; description = ""; nicknameDraft = ""; addressDraft = ""; personaDraft = ""; voiceDraft = "default"
                                    mediaAssets = emptyList(); selectedMediaAsset = null
                                    draftWorkspace.deleteRecursively(); draftWorkspace.mkdirs()
                                    importStatus = "智能伙伴已保存：${card.name}。形象和动态动作已打包。"
                                }.onFailure { importStatus = "保存伙伴失败：" + (it.message ?: "本地保存失败") }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("保存智能伙伴") }
                        Text("完成静态形象和动态动作后即可保存伙伴。", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
文件")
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
        if (uri != null) {
            runCatching { assetStore.importSourceImage(draftWorkspace, uri) }
                .onSuccess {
                    mediaAssets = assetStore.list(draftWorkspace)
                    selectedMediaAsset = it
                    mediaStatus = "参考形象已导入，可以开始生成静态形象。"
                }
                .onFailure { mediaStatus = "导入参考图失败：" + (it.message ?: "读取失败") }
        }
    }
    LazyColumn(
        modifier = modifier.fillMaxSize().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("背屏卡片中心", style = MaterialTheme.typography.headlineSmall)
                Text("支持导入小米 .mtz 智能伙伴、HyperCat 与 MAML 卡片包，或用当前模型生成新卡片。", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        item {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(if (selectedKind == CardKind.SMART_PARTNER) "创建智能伙伴" else "创建 AI 应用卡", style = MaterialTheme.typography.titleMedium)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { selectedKind = CardButton(onClick = {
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
        item {
        mediaCard?.let { card ->
            Card(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)
            ) {
                        Column(
                            modifier = Modifier.fillMaxWidth().height(520.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text("第一阶段 · 静态形象", style = MaterialTheme.typography.titleMedium)
                            Text("先导入或选择一张参考图片，再根据提示词生成新的静态形象。静态形象确认后，再进入第二阶段生成动作视频。", style = MaterialTheme.typography.bodySmall)
                            OutlinedButton(
                                enabled = !mediaBusy,
                                onClick = { sourceImageLauncher.launch(arrayOf("image/png", "image/jpeg", "image/webp")) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("导入参考图片") }
                            OutlinedTextField(
                                value = artworkPrompt,
                                onValueChange = { artworkPrompt = it.take(1000) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("静态形象描述") },
                                minLines = 3
                            )
                            Button(
                                enabled = !mediaBusy && artworkPrompt.isNotBlank() &&
                                    selectedMediaAsset?.kind != PartnerAssetKind.GENERATED_MOTION &&
                                    selectedMediaAsset != null,
                                onClick = {
                                    mediaBusy = true
                                    mediaStatus = "正在提交静态形象生成任务…"
                                    scope.launch {
                                        try {
                                            val reference = selectedMediaAsset
                                                ?.takeIf { it.kind != PartnerAssetKind.GENERATED_MOTION }
                                                ?.let { File(card.packageDir, it.relativePath) }
                                                ?: error("请先导入或选择一张参考图片")
                                            val result = runwayProvider.generate(
                                                ArtworkGenerationRequest(artworkPrompt.trim(), referenceImage = reference, aspectRatio = "1080:1440")
                                            )
                                            val saved = assetStore.saveGenerated(
                                                draftWorkspace, result.getOrThrow(), PartnerAssetKind.GENERATED_IMAGE, artworkPrompt
                                            )
                                            mediaAssets = assetStore.list(draftWorkspace)
                                            selectedMediaAsset = saved
                                            mediaStatus = "静态形象已生成并保存。确认形象后，可继续生成动态动作。"
                                        } catch (error: Exception) {
                                            mediaStatus = "静态形象生成失败：" + (error.message ?: "请检查 API Key、网络和服务商额度")
                                        } finally { mediaBusy = false }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (mediaBusy) "正在生成…" else "生成静态形象") }
        
                            selectedMediaAsset?.let { asset ->
                                val selectedFile = File(draftWorkspace, asset.relativePath)
                                if (asset.kind != PartnerAssetKind.GENERATED_MOTION && selectedFile.isFile) {
                                    val bitmap = remember(asset.relativePath) { BitmapFactory.decodeFile(selectedFile.absolutePath) }
                                    if (bitmap != null) {
                                        Image(
                                            bitmap.asImageBitmap(),
                                            contentDescription = "静态形象预览",
                                            modifier = Modifier.fillMaxWidth().height(220.dp),
                                            contentScale = ContentScale.Fit
                                        )
                                    }
                                }
                                Text("当前选择：" + asset.kind.name, style = MaterialTheme.typography.labelSmall)
                            }
        
                            mediaAssets.filter { it.kind == PartnerAssetKind.SOURCE_IMAGE || it.kind == PartnerAssetKind.GENERATED_IMAGE }.forEach { asset ->
                                OutlinedButton(
                                    enabled = !mediaBusy,
                                    onClick = { selectedMediaAsset = asset },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text((if (selectedMediaAsset?.id == asset.id) "✓ " else "") +
                                        (if (asset.kind == PartnerAssetKind.GENERATED_IMAGE) "已生成形象 · " else "参考原图 · ") + asset.relativePath.substringAfterLast('/'))
                                }
                            }
                            Text("第二阶段 · 动态动作", style = MaterialTheme.typography.titleMedium)
                            Text("只使用已生成的静态形象作为视频首帧，不会把 CSS 动画或帧循环当作 AI 视频。", style = MaterialTheme.typography.bodySmall)
                            OutlinedTextField(
                                value = motionPrompt,
                                onValueChange = { motionPrompt = it.take(1000) },
                                modifier = Modifier.fillMaxWidth(),
                                label = { Text("动作描述") },
                                minLines = 3
                            )
                            Button(
                                enabled = !mediaBusy && selectedMediaAsset?.kind == PartnerAssetKind.GENERATED_IMAGE && motionPrompt.isNotBlank(),
                                onClick = {
                                    val imageAsset = selectedMediaAsset ?: return@Button
                                    val imageFile = File(draftWorkspace, imageAsset.relativePath)
                                    mediaBusy = true
                                    mediaStatus = "正在提交图生视频任务…"
                                    scope.launch {
                                        try {
                                            val result = runwayProvider.animate(
                                                MotionGenerationRequest(motionPrompt.trim(), imageFile, 5, "720:1280")
                                            )
                                            val saved = assetStore.saveGenerated(
                                                card.packageDir, result.getOrThrow(), PartnerAssetKind.GENERATED_MOTION, motionPrompt
                                            )
                                            mediaAssets = assetStore.list(card.packageDir)
                                            selectedMediaAsset = imageAsset
                                            mediaStatus = "动态视频已生成并保存。"
                                        } catch (error: Exception) {
                                            mediaStatus = "动态视频生成失败：" + (error.message ?: "请检查 API Key、网络和服务商额度")
                                        } finally { mediaBusy = false }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (mediaBusy) "正在生成…" else "根据当前静态形象生成动作视频（5 秒）") }
        
                            mediaAssets.filter { it.kind == PartnerAssetKind.GENERATED_MOTION }.forEach { asset ->
                                val videoFile = File(card.packageDir, asset.relativePath)
                                if (videoFile.isFile) {
                                    Text("动态预览 · " + videoFile.name, style = MaterialTheme.typography.labelMedium)
                                    AndroidView(
                                        factory = { viewContext ->
                                            VideoView(viewContext).apply {
                                                setVideoPath(videoFile.absolutePath)
                                                setOnPreparedListener { player -> player.isLooping = true; start() }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth().height(220.dp),
                                        update = { video -> if (!video.isPlaying) video.start() }
                                    )
                                }
                            }
                            if (mediaStatus.isNotBlank()) {
                                Text(mediaStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                            Text("生成结果保存在当前伙伴卡片的 assets/partner 目录，可随卡片 ZIP 一并导出。",
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
            }
        }
        }
        item { Spacer(Modifier.height(24.dp)) }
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
