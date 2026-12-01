package com.hypercat.ai.avatar

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/** Phone-first avatar workshop. Draft artwork and runnable Cubism models stay separate. */
@Composable
fun AvatarWorkshopAdvancedPage(
    modifier: Modifier = Modifier,
    onSelectModel: ((Live2DModel) -> Unit)? = null
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("hypercat_agent_config", android.content.Context.MODE_PRIVATE) }
    val models by Live2DModelStore.modelsState.collectAsState()
    val selectedModel by Live2DModelStore.state.collectAsState()
    val installedModels = models.filterNot { it.id == "hiyori" || it.id == "mao" }
    var prompt by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("我的虚拟形象") }
    var imageModel by remember { mutableStateOf(prefs.getString("image_generation_model", "").orEmpty()) }
    var imageEndpoint by remember { mutableStateOf(prefs.getString("image_generation_endpoint", "").orEmpty()) }
    var showAdvanced by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("描述角色生成素材，或导入现成 Live2D 模型。") }
    var runtimeReady by remember { mutableStateOf(false) }
    var runtimeError by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(selectedModel.id) { runtimeReady = false; runtimeError = null }
    var projects by remember { mutableStateOf(AvatarWorkshopStore.list(context)) }
    var previewPath by remember { mutableStateOf<String?>(null) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    var personalityDraft by remember { mutableStateOf("") }
    var editingModel by remember { mutableStateOf<Live2DModel?>(null) }
    var deletingModel by remember { mutableStateOf<Live2DModel?>(null) }
    var pendingExportId by remember { mutableStateOf<String?>(null) }
    var pendingPsdExportId by remember { mutableStateOf<String?>(null) }
    var layerProject by remember { mutableStateOf<AvatarDraftProject?>(null) }

    val exportProjectLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val projectId = pendingExportId
        pendingExportId = null
        if (uri != null && projectId != null) scope.launch {
            busy = true
            status = "正在导出素材工程…"
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        AvatarWorkshopStore.exportProject(context, projectId, output)
                    } ?: error("无法创建导出文件")
                }
            }.onSuccess { status = "素材工程 ZIP 已导出，可备份或转移到其他设备" }
                .onFailure { status = it.message ?: "导出失败" }
            busy = false
        }
    }

    val exportPsdLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val projectId = pendingPsdExportId
        pendingPsdExportId = null
        if (uri != null && projectId != null) scope.launch {
            busy = true
            status = "正在生成分层 PSD…"
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        AvatarPsdExporter.export(context, projectId, output)
                    } ?: error("无法创建 PSD 文件")
                }
            }.onSuccess { status = "分层 PSD 已导出，可在支持 PSD 的编辑器中继续修整并导入 Cubism Editor" }
                .onFailure { status = it.message ?: "PSD 导出失败" }
            busy = false
        }
    }

    val importImageLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            status = "正在导入图片…"
            runCatching {
                val png = withContext(Dispatchers.IO) {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { AvatarImageDecoder.readLimited(it) }
                        ?: error("无法读取图片")
                    AvatarImageDecoder.normalizePng(bytes)
                }
                withContext(Dispatchers.IO) { AvatarWorkshopStore.importImage(context, png, name, prompt) }
            }.onSuccess {
                previewPath = it.imagePath
                projects = AvatarWorkshopStore.list(context)
                status = "素材工程已保存。它还不是可运行的 Live2D 模型。"
            }.onFailure { status = it.message ?: "导入失败" }
            busy = false
        }
    }
    val importProjectLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            status = "正在导入素材工程 ZIP…"
            val archive = File.createTempFile("hypercat-project-", ".zip", context.cacheDir)
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        archive.outputStream().buffered().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var total = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= 120L * 1024 * 1024) { "素材工程 ZIP 不能超过 120 MB" }
                                output.write(buffer, 0, count)
                            }
                        }
                    } ?: error("无法读取素材工程")
                    AvatarWorkshopStore.importProjectArchive(context, archive)
                }
            }.onSuccess {
                projects = AvatarWorkshopStore.list(context)
                previewPath = it.imagePath
                name = it.name
                prompt = it.prompt
                status = "素材工程及其透明图层已导入，可继续编辑或导出 PSD"
            }.onFailure { status = it.message ?: "素材工程导入失败" }
            archive.delete()
            busy = false
        }
    }

    val importModelLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            status = "正在检查 Live2D 模型文件…"
            val archive = File.createTempFile("hypercat-avatar-", ".zip", context.cacheDir)
            runCatching {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        archive.outputStream().buffered().use { output ->
                            val buffer = ByteArray(16 * 1024)
                            var total = 0L
                            while (true) {
                                val count = input.read(buffer)
                                if (count < 0) break
                                total += count
                                require(total <= 120L * 1024 * 1024) { "模型压缩包不能超过 120 MB" }
                                output.write(buffer, 0, count)
                            }
                        }
                    } ?: error("无法读取模型压缩包")
                }
                val imported = withContext(Dispatchers.IO) {
                    Live2DModelPackageImporter.install(context, archive, name, prompt)
                }
                Live2DModelStore.reload(context)
                status = "模型验证通过，已加入角色列表。可以预览并设为当前角色。"
                imported
            }.onSuccess { imported ->
                if (onSelectModel != null) onSelectModel.invoke(imported) else Live2DModelStore.select(context, imported.id)
            }.onFailure { status = it.message ?: "模型导入失败" }
            archive.delete()
            busy = false
        }
    }

    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("虚拟形象工坊", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("先创建素材；真正的 Live2D 模型可从模型 ZIP 导入。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(value = name, onValueChange = { name = it.take(32) }, label = { Text("角色名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = prompt, onValueChange = { prompt = it.take(1000) }, label = { Text("角色描述") }, placeholder = { Text("例如：银色长发、蓝色眼睛、温柔的科幻少女…") }, minLines = 2, modifier = Modifier.fillMaxWidth())

        TextButton(onClick = { showAdvanced = !showAdvanced }) { Text(if (showAdvanced) "收起高级设置" else "高级设置（可选）") }
        if (showAdvanced) {
            OutlinedTextField(
                value = imageModel,
                onValueChange = { imageModel = it; prefs.edit().putString("image_generation_model", it.trim()).apply() },
                label = { Text("图片模型名称（可选）") },
                placeholder = { Text("留空则尝试当前模型") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = imageEndpoint,
                onValueChange = { imageEndpoint = it; prefs.edit().putString("image_generation_endpoint", it.trim()).apply() },
                label = { Text("独立图片生成接口地址") },
                placeholder = { Text("留空则使用当前模型服务地址") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Button(
            enabled = !busy && prompt.isNotBlank(),
            onClick = {
                scope.launch {
                    busy = true
                    status = "正在请求线上图片模型…"
                    runCatching {
                        val bytes = withContext(Dispatchers.IO) { AvatarImageGenerationClient.generate(context, prompt) }
                        val png = withContext(Dispatchers.IO) { AvatarImageDecoder.normalizePng(bytes) }
                        withContext(Dispatchers.IO) { AvatarWorkshopStore.importImage(context, png, name, prompt) }
                    }.onSuccess {
                        previewPath = it.imagePath
                        projects = AvatarWorkshopStore.list(context)
                        status = "立绘素材已保存。还需拆分图层、绑定和编译，才能成为 Live2D。"
                    }.onFailure { status = it.message ?: "生成失败" }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "处理中…" else "AI 生成角色素材") }
        OutlinedButton(enabled = !busy, onClick = { importImageLauncher.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text("导入图片素材")
        }
        OutlinedButton(enabled = !busy, onClick = {
            importProjectLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream"))
        }, modifier = Modifier.fillMaxWidth()) {
            Text("导入素材工程 ZIP")
        }
        OutlinedButton(enabled = !busy, onClick = { importModelLauncher.launch(arrayOf("application/zip", "application/x-zip-compressed", "application/octet-stream")) }, modifier = Modifier.fillMaxWidth()) {
            Text("导入真正的 Live2D 模型 ZIP")
        }
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text("当前角色预览：" + selectedModel.displayName, fontWeight = FontWeight.SemiBold)
        Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f), modifier = Modifier.fillMaxWidth()) {
            Live2DView(
                model = selectedModel,
                modifier = Modifier.fillMaxWidth().height(250.dp),
                onState = { render ->
                    if (runtimeReady != render.ready) runtimeReady = render.ready
                    if (runtimeError != render.error) runtimeError = render.error
                }
            )
        }
        Text(
            if (runtimeError != null) "模型运行时加载失败：" + runtimeError else if (runtimeReady) "Cubism 运行时已成功加载当前角色" else "正在加载模型…",
            style = MaterialTheme.typography.labelSmall,
            color = if (runtimeError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
        )
        previewPath?.let { path ->
            val bitmap = remember(path) { BitmapFactory.decodeFile(path) }
            if (bitmap != null) Image(bitmap.asImageBitmap(), contentDescription = "角色素材预览",
                modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(16.dp)),
                contentScale = ContentScale.Fit)
        }
        HorizontalDivider()
        Text("已安装 Live2D 角色（${installedModels.size}）", fontWeight = FontWeight.SemiBold)
        if (installedModels.isEmpty()) {
            Text("尚无自定义模型。导入包含 .model3.json、.moc3 和纹理的模型 ZIP 后，会显示在这里。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 240.dp)) {
            items(installedModels, key = { it.id }) { model ->
                Card {
                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(model.displayName, fontWeight = FontWeight.Medium)
                                Text(
                                    when {
                                        selectedModel.id != model.id -> "已导入 · 尚未验证运行时"
                                        runtimeError != null -> "运行时加载失败"
                                        runtimeReady -> "Cubism 运行时已加载"
                                        else -> "当前角色 · 正在验证运行时"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selectedModel.id == model.id && runtimeError != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { if (onSelectModel != null) onSelectModel.invoke(model) else Live2DModelStore.select(context, model.id); status = "已切换到 ${model.displayName}" }) {
                                Text(if (selectedModel.id == model.id) "使用中" else "设为当前")
                            }
                        }
                        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                            TextButton(onClick = {
                                editingModel = model
                                renameDraft = model.displayName
                                personalityDraft = model.personality
                            }) { Text("编辑资料") }
                            TextButton(onClick = { deletingModel = model }) { Text("删除") }
                        }
                    }
                }
            }
        }
        HorizontalDivider()
        Text("本地素材工程（${projects.size}）", fontWeight = FontWeight.SemiBold)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.heightIn(max = 260.dp)) {
            items(projects, key = { it.id }) { project ->
                Card {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        val bitmap = remember(project.imagePath) { BitmapFactory.decodeFile(project.imagePath) }
                        if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.size(52.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                        Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                            Text(project.name, fontWeight = FontWeight.Medium)
                            Text("素材工程 · 尚未编译成 Live2D", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = {
                            editingId = project.id
                            name = project.name
                            prompt = project.prompt
                            previewPath = project.imagePath
                            status = "已载入素材工程；可修改名称和描述后保存"
                        }) { Text("编辑") }
                        TextButton(enabled = !busy, onClick = { layerProject = project }) { Text("拆分") }
                        TextButton(enabled = !busy, onClick = {
                            pendingExportId = project.id
                            exportProjectLauncher.launch(project.name.replace(Regex("[\\\\/:*?\\\"<>|]"), "_") + ".zip")
                        }) { Text("导出") }
                        TextButton(enabled = !busy && AvatarWorkshopStore.listLayers(context, project.id).isNotEmpty(), onClick = {
                            pendingPsdExportId = project.id
                            exportPsdLauncher.launch(project.name.replace(Regex("[\\\\/:*?\\\"<>|]"), "_") + ".psd")
                        }) { Text("PSD") }
                        TextButton(enabled = !busy, onClick = {
                            AvatarWorkshopStore.delete(context, project.id)
                            projects = AvatarWorkshopStore.list(context)
                            if (previewPath == project.imagePath) previewPath = null
                            if (editingId == project.id) editingId = null
                        }) { Text("删除") }
                    }
                }
            }
        }
        if (editingId != null) {
            OutlinedButton(onClick = {
                runCatching { AvatarWorkshopStore.update(context, editingId!!, name, prompt) }
                    .onSuccess { projects = AvatarWorkshopStore.list(context); status = "素材工程资料已保存" }
                    .onFailure { status = it.message ?: "保存失败" }
                editingId = null
            }, modifier = Modifier.fillMaxWidth()) { Text("保存工程资料") }
        }
    }
    editingModel?.let { target ->
        AlertDialog(
            onDismissRequest = { editingModel = null },
            title = { Text("编辑角色资料") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = renameDraft, onValueChange = { renameDraft = it.take(32) }, label = { Text("角色名称") }, singleLine = true)
                    OutlinedTextField(value = personalityDraft, onValueChange = { personalityDraft = it.take(500) }, label = { Text("性格介绍") }, minLines = 3)
                }
            },
            confirmButton = { TextButton(onClick = {
                runCatching { Live2DModelStore.renameUserModel(context, target.id, renameDraft, personalityDraft) }
                    .onSuccess {
                        status = "角色资料已更新"
                        if (selectedModel.id == target.id) onSelectModel?.invoke(Live2DModelStore.current(context))
                    }
                    .onFailure { status = it.message ?: "保存失败" }
                editingModel = null
            }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { editingModel = null }) { Text("取消") } }
        )
    }
    deletingModel?.let { target ->
        AlertDialog(
            onDismissRequest = { deletingModel = null },
            title = { Text("删除这个角色？") },
            text = { Text("“${target.displayName}”的模型文件会从本机删除。此操作不可撤销。") },
            confirmButton = { TextButton(onClick = {
                runCatching { Live2DModelStore.deleteUserModel(context, target.id) }
                    .onSuccess {
                        status = "角色已删除"
                        if (selectedModel.id == target.id) onSelectModel?.invoke(Live2DModelStore.current(context))
                    }
                    .onFailure { status = it.message ?: "删除失败" }
                deletingModel = null
            }) { Text("删除") } },
            dismissButton = { TextButton(onClick = { deletingModel = null }) { Text("取消") } }
        )
    }
    layerProject?.let { project ->
        AvatarLayerEditorDialog(
            project = project,
            onDismiss = { layerProject = null },
            onLayerSaved = { layer ->
                status = "已拆分透明图层：${layer.name}。可继续拆分其他部件，或导出完整素材工程。"
            }
        )
    }
}
