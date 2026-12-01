package com.hypercat.ai.avatar

import android.graphics.BitmapFactory
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.min

/** Simple phone-first polygon cutout tool. It creates transparent PNG layers, not a rigged model. */
@Composable
fun AvatarLayerEditorDialog(
    project: AvatarDraftProject,
    onDismiss: () -> Unit,
    onLayerSaved: (AvatarDraftLayer) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val bitmap = remember(project.imagePath) {
        BitmapFactory.decodeFile(project.imagePath)?.asImageBitmap()
    }
    val points = remember(project.id) { mutableStateListOf<Offset>() }
    var layerName by remember(project.id) { mutableStateOf("新图层") }
    var layers by remember(project.id) { mutableStateOf(AvatarWorkshopStore.listLayers(context, project.id)) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("用手指沿一个部件的边缘画一圈，松手后保存为透明 PNG 图层。") }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("手动拆分图层", style = MaterialTheme.typography.titleLarge)
                Text(project.name, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (bitmap == null) {
                    Text("源图片无法读取，请重新导入素材。", color = MaterialTheme.colorScheme.error)
                } else {
                    Canvas(
                        Modifier.fillMaxWidth().height(300.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(0xFF20232A))
                            .pointerInput(bitmap) {
                                detectDragGestures(
                                    onDragStart = { position ->
                                        points.clear()
                                        toNormalized(position, size.width.toFloat(), size.height.toFloat(), bitmap)?.let(points::add)
                                    },
                                    onDrag = { change, _ ->
                                        change.consume()
                                        toNormalized(change.position, size.width.toFloat(), size.height.toFloat(), bitmap)?.let { next ->
                                            val previous = points.lastOrNull()
                                            if (previous == null || (previous - next).getDistance() > 0.0025f) points.add(next)
                                        }
                                    }
                                )
                            }
                    ) {
                        val rect = fittedRect(size.width, size.height, bitmap)
                        drawImage(
                            bitmap,
                            dstOffset = IntOffset(rect.left.toInt(), rect.top.toInt()),
                            dstSize = IntSize(rect.width.toInt().coerceAtLeast(1), rect.height.toInt().coerceAtLeast(1))
                        )
                        if (points.isNotEmpty()) {
                            val path = Path()
                            points.forEachIndexed { index, point ->
                                val p = Offset(rect.left + point.x * rect.width, rect.top + point.y * rect.height)
                                if (index == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
                            }
                            if (points.size >= 3) path.close()
                            drawPath(path, Color(0xFF45D6FF), style = Stroke(width = 3.dp.toPx()))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { points.clear() }, enabled = points.isNotEmpty() && !busy, modifier = Modifier.weight(1f)) {
                            Text("清除选区")
                        }
                        OutlinedButton(onClick = { if (points.isNotEmpty()) points.removeAt(points.lastIndex) }, enabled = points.isNotEmpty() && !busy, modifier = Modifier.weight(1f)) {
                            Text("撤销一点")
                        }
                    }
                    OutlinedTextField(
                        value = layerName,
                        onValueChange = { layerName = it.take(40) },
                        label = { Text("图层名称") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Button(
                        enabled = !busy && bitmap != null && points.size >= 3 && layerName.isNotBlank(),
                        onClick = {
                            val snapshot = points.map { it.x to it.y }
                            busy = true
                            scope.launch {
                                runCatching {
                                    withContext(Dispatchers.IO) {
                                        AvatarWorkshopStore.addPolygonLayer(context, project.id, layerName, snapshot)
                                    }
                                }.onSuccess { layer ->
                                    layers = AvatarWorkshopStore.listLayers(context, project.id)
                                    points.clear()
                                    message = "已保存透明图层：${layer.name}"
                                    onLayerSaved(layer)
                                }.onFailure { message = it.message ?: "图层保存失败" }
                                busy = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (busy) "正在保存…" else "保存透明图层") }
                }
                Text(message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Text("已拆分图层（${layers.size}）", style = MaterialTheme.typography.titleSmall)
                LazyColumn(Modifier.heightIn(max = 140.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(layers, key = { it.id }) { layer ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(layer.name, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                            TextButton(onClick = {
                                AvatarWorkshopStore.moveLayer(context, project.id, layer.id, -1)
                                layers = AvatarWorkshopStore.listLayers(context, project.id)
                            }, enabled = !busy && layer.order > 0) { Text("上移") }
                            TextButton(onClick = {
                                AvatarWorkshopStore.moveLayer(context, project.id, layer.id, 1)
                                layers = AvatarWorkshopStore.listLayers(context, project.id)
                            }, enabled = !busy && layer.order < layers.lastIndex) { Text("下移") }
                            TextButton(onClick = {
                                AvatarWorkshopStore.deleteLayer(context, project.id, layer.id)
                                layers = AvatarWorkshopStore.listLayers(context, project.id)
                                message = "已删除图层"
                            }, enabled = !busy) { Text("删除") }
                        }
                    }
                }
                Text(
                    "说明：这是本地手动轮廓抠图，会保留原图位置并生成透明 PNG。它不会自动识别眼睛、头发等部件，也不会补全被遮挡的内容；完成分层后仍需绑定和 Cubism 编译。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) { Text("关闭") }
                }
            }
        }
    }
}

private fun fittedRect(width: Float, height: Float, bitmap: ImageBitmap): Rect {
    val scale = min(width / bitmap.width, height / bitmap.height)
    val drawWidth = bitmap.width * scale
    val drawHeight = bitmap.height * scale
    return Rect((width - drawWidth) / 2f, (height - drawHeight) / 2f, (width + drawWidth) / 2f, (height + drawHeight) / 2f)
}

private fun toNormalized(position: Offset, width: Float, height: Float, bitmap: ImageBitmap): Offset? {
    val rect = fittedRect(width, height, bitmap)
    if (position.x !in rect.left..rect.right || position.y !in rect.top..rect.bottom) return null
    return Offset(
        ((position.x - rect.left) / rect.width).coerceIn(0f, 1f),
        ((position.y - rect.top) / rect.height).coerceIn(0f, 1f)
    )
}
