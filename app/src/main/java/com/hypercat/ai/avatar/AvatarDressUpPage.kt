package com.hypercat.ai.avatar

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONObject

private enum class WardrobeCategory(val title: String) {
    HAIR("发型"), HAIR_COLOR("发色"), EYES("眼睛"), OUTFIT("服装"),
    OUTFIT_COLOR("服装颜色"), SKIN("肤色"), ACCESSORY("配饰"), BACKGROUND("背景")
}

private data class WardrobeOption(val label: String, val value: String, val color: String? = null)

private fun loadWardrobeCatalog(context: android.content.Context): Map<String, List<WardrobeOption>> =
    runCatching {
        val json = context.assets.open("avatar_wardrobe/catalog.json").bufferedReader().use { it.readText() }
        val root = JSONObject(json)
        require(root.optInt("schemaVersion") == 1) { "不支持的素材目录版本" }
        val categories = root.optJSONArray("categories") ?: error("素材目录缺少分类")
        buildMap {
            for (i in 0 until categories.length()) {
                val category = categories.optJSONObject(i) ?: continue
                val id = category.optString("id")
                val items = category.optJSONArray("options") ?: continue
                val parsed = buildList {
                    for (j in 0 until items.length()) {
                        val item = items.optJSONObject(j) ?: continue
                        val value = item.optString("value")
                        if (value.isNotBlank()) add(WardrobeOption(
                            item.optString("label", value).take(24), value,
                            item.optString("color").takeIf { it.matches(Regex("^#[0-9A-Fa-f]{6}$")) }
                        ))
                    }
                }
                if (id.isNotBlank() && parsed.isNotEmpty()) put(id, parsed)
            }
        }
    }.getOrDefault(emptyMap())

@Composable
fun AvatarWorkshopPage(
    modifier: Modifier = Modifier,
    onSelectModel: ((Live2DModel) -> Unit)? = null
) {
    val context = LocalContext.current
    val activeModel by Live2DModelStore.state.collectAsState()
    var draft by remember { mutableStateOf(AvatarDressUpProfile()) }
    var selectedId by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(WardrobeCategory.HAIR) }
    var profiles by remember { mutableStateOf(AvatarDressUpStore.list(context)) }
    var showAdvanced by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("选择素材，自由搭配你的虚拟形象。") }
    var showSaved by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(activeModel.id) {
        activeModel.dressUpProfile?.let { if (selectedId.isBlank()) { draft = it; selectedId = it.id } }
    }

    val catalogOptions = remember { loadWardrobeCatalog(context) }
    val options = catalogOptions[category.name.lowercase()].orEmpty()

    fun applyOption(option: WardrobeOption) {
        draft = when (category) {
            WardrobeCategory.HAIR -> draft.copy(hairStyle = option.value)
            WardrobeCategory.HAIR_COLOR -> draft.copy(hairColor = option.value)
            WardrobeCategory.EYES -> draft.copy(eyeColor = option.value)
            WardrobeCategory.OUTFIT -> draft.copy(outfitStyle = option.value)
            WardrobeCategory.OUTFIT_COLOR -> draft.copy(outfitColor = option.value)
            WardrobeCategory.SKIN -> draft.copy(skinColor = option.value)
            WardrobeCategory.ACCESSORY -> draft.copy(accessory = option.value)
            WardrobeCategory.BACKGROUND -> draft.copy(backgroundColor = option.value)
        }
    }
    fun selected(option: WardrobeOption): Boolean = when (category) {
        WardrobeCategory.HAIR -> draft.hairStyle == option.value
        WardrobeCategory.HAIR_COLOR -> draft.hairColor == option.value
        WardrobeCategory.EYES -> draft.eyeColor == option.value
        WardrobeCategory.OUTFIT -> draft.outfitStyle == option.value
        WardrobeCategory.OUTFIT_COLOR -> draft.outfitColor == option.value
        WardrobeCategory.SKIN -> draft.skinColor == option.value
        WardrobeCategory.ACCESSORY -> draft.accessory == option.value
        WardrobeCategory.BACKGROUND -> draft.backgroundColor == option.value
    }

    Column(modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("虚拟形象工作室", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text("像游戏捏脸一样搭配角色，不需要上传图片。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = { showSaved = !showSaved }) { Text(if (showSaved) "返回搭配" else "我的形象 ${profiles.size}") }
        }

        if (!showSaved) {
            Text("基础角色", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("hiyori" to "日和", "mao" to "真央").forEach { (id, label) ->
                    OutlinedButton(
                        onClick = {
                            val model = Live2DModelStore.characters.first { it.id == id }
                            if (onSelectModel != null) onSelectModel.invoke(model) else Live2DModelStore.select(context, id)
                            status = "已切换到基础角色「$label」。"
                        },
                        modifier = Modifier.weight(1f)
                    ) { Text(if (activeModel.id == id) "$label · 使用中" else label) }
                }
            }
            Surface(
                modifier = Modifier.fillMaxWidth().weight(1f, fill = false),
                shape = RoundedCornerShape(22.dp),
                color = runCatching { Color(android.graphics.Color.parseColor(draft.backgroundColor)) }.getOrDefault(Color(0xFFF4EEF7))
            ) {
                Box(Modifier.fillMaxWidth().heightIn(min = 250.dp, max = 350.dp).padding(12.dp), contentAlignment = Alignment.Center) {
                    AvatarDressUpRenderer(draft, modifier = Modifier.fillMaxHeight().widthIn(max = 220.dp))
                }
            }
            OutlinedTextField(
                value = draft.name, onValueChange = { draft = draft.copy(name = it.take(32)) },
                label = { Text("形象名称") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = draft.personality, onValueChange = { draft = draft.copy(personality = it.take(500)) },
                label = { Text("性格介绍（可选）") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                WardrobeCategory.entries.forEach { item ->
                    FilterChip(selected = category == item, onClick = { category = item }, label = { Text(item.title) })
                }
            }
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 2.dp)) {
                items(options, key = { it.value }) { option ->
                    if (option.color != null) {
                        val swatch = runCatching { Color(android.graphics.Color.parseColor(option.color)) }.getOrDefault(Color.Gray)
                        FilterChip(
                            selected = selected(option), onClick = { applyOption(option) },
                            label = { Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Box(Modifier.size(18.dp).background(swatch, RoundedCornerShape(50)))
                                Text(option.label)
                            } }
                        )
                    } else {
                        FilterChip(selected = selected(option), onClick = { applyOption(option) }, label = { Text(option.label) })
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    draft = AvatarDressUpProfile()
                    selectedId = ""
                    status = "已放弃当前修改。"
                }, modifier = Modifier.weight(1f)) { Text("放弃") }
                Button(onClick = {
                    runCatching {
                        busy = true
                        val saved = AvatarDressUpStore.save(context, draft.copy(id = selectedId))
                        selectedId = saved.id
                        draft = saved
                        profiles = AvatarDressUpStore.list(context)
                        Live2DModelStore.reload(context)
                        val model = Live2DModelStore.characters.firstOrNull { it.id == saved.id }
                            ?: error("形象保存成功，但角色列表刷新失败")
                        if (onSelectModel != null) onSelectModel.invoke(model) else Live2DModelStore.select(context, model.id)
                        status = "已保存并应用「${saved.name}」。应用内与支持的背屏渲染将使用这套搭配。"
                    }.onFailure { status = it.message ?: "保存失败" }
                    busy = false
                }, enabled = !busy && draft.name.isNotBlank(), modifier = Modifier.weight(1f)) {
                    Text(if (busy) "保存中…" else "保存并应用")
                }
            }
            Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            TextButton(onClick = { showAdvanced = !showAdvanced }, modifier = Modifier.align(Alignment.Start)) {
                Text(if (showAdvanced) "收起高级工具" else "高级工具：导入图片 / Live2D 模型")
            }
            if (showAdvanced) {
                Text("高级入口保留原有图片素材工程、PSD 导出和真正的 Cubism 模型 ZIP 导入功能。", style = MaterialTheme.typography.bodySmall)
                OutlinedButton(onClick = { showAdvanced = false; showAdvanced = true; status = "请从高级工具入口打开旧版素材工坊。" }) {
                    Text("打开高级素材工坊")
                }
                // Keep the old workflow accessible without making it the default path.
                AvatarWorkshopAdvancedPage(
                    modifier = Modifier.fillMaxWidth().heightIn(min = 300.dp, max = 520.dp),
                    onSelectModel = onSelectModel
                )
            }
        } else {
            Text("已保存的形象", fontWeight = FontWeight.SemiBold)
            if (profiles.isEmpty()) Text("还没有保存的自定义形象。", color = MaterialTheme.colorScheme.onSurfaceVariant)
            profiles.forEach { profile ->
                Card {
                    Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(68.dp).background(Color(android.graphics.Color.parseColor(profile.backgroundColor)), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                            AvatarDressUpRenderer(profile, modifier = Modifier.fillMaxHeight().width(45.dp))
                        }
                        Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                            Text(profile.name, fontWeight = FontWeight.Medium)
                            Text(profile.personality, maxLines = 2, style = MaterialTheme.typography.labelSmall)
                        }
                        TextButton(onClick = {
                            draft = profile
                            selectedId = profile.id
                            showSaved = false
                            status = "已载入「${profile.name}」，可继续调整。"
                        }) { Text("编辑") }
                        TextButton(onClick = {
                            runCatching {
                                val wasActive = Live2DModelStore.current(context).id == profile.id
                                AvatarDressUpStore.delete(context, profile.id)
                                if (selectedId == profile.id) { selectedId = ""; draft = AvatarDressUpProfile() }
                                profiles = AvatarDressUpStore.list(context)
                                Live2DModelStore.reload(context)
                                if (wasActive) {
                                    val fallback = Live2DModelStore.current(context)
                                    if (onSelectModel != null) onSelectModel.invoke(fallback) else Live2DModelStore.select(context, fallback.id)
                                }
                                status = "已删除「${profile.name}」。"
                            }.onFailure { status = it.message ?: "删除失败" }
                        }) { Text("删除") }
                    }
                }
            }
            OutlinedButton(onClick = { showSaved = false; draft = AvatarDressUpProfile(); selectedId = "" }) { Text("新建形象") }
        }
    }
}

/** Advanced image/model import remains available, but is no longer the ordinary creation flow. */

@Composable
fun AvatarWorkshopAdvancedPageEntry(
    modifier: Modifier = Modifier,
    onSelectModel: ((Live2DModel) -> Unit)? = null
) {
    AvatarWorkshopAdvancedPage(modifier = modifier, onSelectModel = onSelectModel)
}
