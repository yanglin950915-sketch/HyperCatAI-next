package com.hypercat.ai.avatar

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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

/** Simple, phone-first entry point: describe or import, then save a local draft. */
@Composable
fun AvatarWorkshopPage(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var prompt by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("我的虚拟形象") }
    val prefs = remember { context.getSharedPreferences("hypercat_agent_config", android.content.Context.MODE_PRIVATE) }
    var imageModel by remember { mutableStateOf(prefs.getString("image_generation_model", "").orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("描述角色，或直接导入一张角色图片。") }
    var projects by remember { mutableStateOf(AvatarWorkshopStore.list(context)) }
    var previewPath by remember { mutableStateOf<String?>(null) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<AvatarDraftProject?>(null) }
    var renameDraft by remember { mutableStateOf("") }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            busy = true
            status = "正在导入图片…"
            runCatching {
                val bytes = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("无法读取图片") }
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("不支持的图片格式")
                val png = java.io.ByteArrayOutputStream().use { out -> bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out); out.toByteArray() }
                withContext(Dispatchers.IO) { AvatarWorkshopStore.importImage(context, png, name, prompt) }
            }.onSuccess {
                previewPath = it.imagePath
                projects = AvatarWorkshopStore.list(context)
                status = "素材工程已保存。下一步需要拆分图层并完成 Live2D 绑定。"
            }.onFailure { status = it.message ?: "导入失败" }
            busy = false
        }
    }

    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("创建虚拟形象", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("AI 生成或导入图片，素材会保存在手机本地。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(value = name, onValueChange = { name = it.take(32) }, label = { Text("角色名称") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = prompt, onValueChange = { prompt = it.take(1000) }, label = { Text("描述角色") }, placeholder = { Text("例如：银色长发、蓝色眼睛、温柔的科幻少女…") }, minLines = 3, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = imageModel, onValueChange = { imageModel = it; prefs.edit().putString("image_generation_model", it.trim()).apply() }, label = { Text("图片模型名称（可选）") }, placeholder = { Text("留空则尝试当前模型") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(
            enabled = !busy && prompt.isNotBlank(),
            onClick = {
                scope.launch {
                    busy = true
                    status = "正在请求线上图片模型…"
                    runCatching {
                        val bytes = withContext(Dispatchers.IO) { AvatarImageGenerationClient.generate(context, prompt) }
                        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: error("生成结果不是有效图片")
                        val png = java.io.ByteArrayOutputStream().use { out -> bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out); out.toByteArray() }
                        withContext(Dispatchers.IO) { AvatarWorkshopStore.importImage(context, png, name, prompt) }
                    }.onSuccess {
                        previewPath = it.imagePath
                        projects = AvatarWorkshopStore.list(context)
                        status = "角色素材已保存到手机。当前是立绘工程，还不是可运行的 Live2D 模型。"
                    }.onFailure { status = it.message ?: "生成失败" }
                    busy = false
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (busy) "处理中…" else "AI 生成角色素材") }
        OutlinedButton(enabled = !busy, onClick = { importLauncher.launch(arrayOf("image/*")) }, modifier = Modifier.fillMaxWidth()) {
            Text("从手机导入图片")
        }
        if (editingId != null) {
            OutlinedButton(onClick = {
                runCatching { AvatarWorkshopStore.update(context, editingId!!, name, prompt) }
                    .onSuccess { projects = AvatarWorkshopStore.list(context); status = "工程修改已保存" }
                    .onFailure { status = it.message ?: "保存失败" }
            }, modifier = Modifier.fillMaxWidth()) { Text("保存工程修改") }
        }
        Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        previewPath?.let { path ->
            val bitmap = remember(path) { BitmapFactory.decodeFile(path) }
            if (bitmap != null) Image(bitmap.asImageBitmap(), contentDescription = "角色素材预览",
                modifier = Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(RoundedCornerShape(16.dp)),
                contentScale = ContentScale.Fit)
        }
        HorizontalDivider()
        Text("本地素材工程（${projects.size}）", fontWeight = FontWeight.SemiBold)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.weight(1f, fill = false)) {
            items(projects, key = { it.id }) { project ->
                Card {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        val bitmap = remember(project.imagePath) { BitmapFactory.decodeFile(project.imagePath) }
                        if (bitmap != null) Image(bitmap.asImageBitmap(), null, Modifier.size(56.dp).clip(RoundedCornerShape(8.dp)), contentScale = ContentScale.Crop)
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(project.name, fontWeight = FontWeight.Medium)
                            Text("素材工程 · 待拆分和绑定", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = {
                            editingId = project.id
                            name = project.name
                            prompt = project.prompt
                            previewPath = project.imagePath
                            status = "已载入工程，可修改名称和描述后保存"
                        }) { Text("编辑") }
                        TextButton(onClick = { renameTarget = project; renameDraft = project.name }) { Text("重命名") }
                        TextButton(onClick = {
                            AvatarWorkshopStore.delete(context, project.id)
                            projects = AvatarWorkshopStore.list(context)
                            if (previewPath == project.imagePath) previewPath = null
                        }) { Text("删除") }
                    }
                }
            }
        }
    }
    renameTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("重命名角色工程") },
            text = { OutlinedTextField(value = renameDraft, onValueChange = { renameDraft = it.take(32) }, singleLine = true, label = { Text("角色名称") }) },
            confirmButton = { TextButton(onClick = {
                runCatching { AvatarWorkshopStore.rename(context, target.id, renameDraft) }
                    .onSuccess { projects = AvatarWorkshopStore.list(context); status = "名称已更新" }
                    .onFailure { status = it.message ?: "重命名失败" }
                renameTarget = null
            }) { Text("保存") } },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("取消") } }
        )
    }
}
