# 虚拟形象自由搭配系统

## 用户体验

普通用户无需图片生成、图片上传、抠图、PSD 或云端建模。进入「设置 → 更多设置 → AI 创建」后，选择角色素材、填写名称和性格，预览后选择「保存并应用」或「放弃」。已保存形象支持再次编辑和删除。

## 当前素材目录

`app/src/main/assets/avatar_wardrobe/catalog.json` 是版本化目录，包含：
- `schemaVersion`：目录结构版本。
- `catalogVersion`：素材内容版本。
- `rendererVersion`：所需绘制器能力版本。
- 分类及每个可选素材的稳定 ID、名称和值。

应用更新可增加目录选项和相应的绘制层资源。对于新造型类型，需同步扩展 `AvatarDressUpPainter`；对于纯颜色/配色选项，可只扩展目录。现有用户配置按 ID 和属性值保存，更新目录时不重置已保存角色。

## 分层绘制顺序

当前本地绘制器独立绘制后发、身体、手臂、颈部、服装、裙摆/外套细节、手、脸、耳朵、刘海、眼睛、眉毛、腮红、嘴和配饰。形象配置保存在应用私有目录 `files/avatar_dressup/profiles.json`，预渲染 PNG 用于 MAML 卡片。最多保存 100 个形象。

## 主屏与背屏

- `Live2DModelStore` 将保存的搭配作为可选择的角色配置。
- `Live2DView` 对搭配形象使用本地矢量渲染器，接收 Agent mood/speaking 状态，支持眨眼与说话嘴型。
- `RearCardPackageBuilder` 将五种状态图片放入 MAML 包，避免在小米卡片 WebView 中依赖手机私有文件路径。
- MAML 页面根据 Agent mood 选择对应图片；卡片更新后仍需要用户按系统提示重新应用。
- 真正 Cubism 模型（日和、真央及用户高级导入模型）仍由 Cubism Web Runtime 渲染。

## 当前能力边界

自由搭配形象是本地矢量分层渲染，不会自动生成 `.moc3`，也不等同于完整 Live2D 骨骼、网格变形和物理绑定。背屏卡片使用预渲染状态图，应用内渲染支持基础眨眼/口型反馈。不得把该形象标记为完整 Cubism 模型。

## 维护与验收

1. 新增目录选项时检查 JSON 结构、唯一 ID 和 rendererVersion。
2. 保存、重启、重新载入、删除、重新应用均需测试。
3. 检查主屏渲染、Agent 情绪状态和背屏五种图像切换。
4. 对 Xiaomi 17 Pro / 17 Pro Max、Xiaomi 18 Pro / 18 Pro Max 实机验证背屏资源重新应用。
5. 新增素材不得覆盖或删除用户私有形象配置。
