# HyperCat AI 虚拟形象运行时与 Agent 交互规范

## 目标

虚拟形象是 HyperCat AI Agent 的可视化人格，不是独立的形象应用。主屏、设置预览与小米背屏共用角色身份、情绪和交互事件；Agent 是状态与对话的唯一业务来源。

## 当前实现

- Android 主屏使用 Jetpack Compose 承载应用内虚拟形象。
- 应用内渲染器独立位于 `app/src/main/assets/main_live2d/`，由 `Live2DView` 加载；应用模型独立位于 `avatar/`。
- 背屏原生 Activity 与小米背屏 MAML 均使用 `rearscreen/web/live2d/` 的背屏渲染器；MAML 部署包模型位于 `web/models/active/`，来源为独立的 `rear_avatar/` 资源树。
- 两套资源可以采用相同角色 ID，但模型文件目录、渲染页面、WebGL 实例和选择配置完全独立：主屏加载 `main_live2d/` + `avatar/`，背屏加载 `web/live2d/` + `rear_avatar/`。两边只通过 Agent 语义状态与互动事件同步，不复用对方的模型文件或渲染实例。
- 默认直接显示完整 Live2D 二次元角色，不再以简笔画或轻量 Canvas 形象作为默认回退。
- 背屏 MAML 模板位于仓库 `rearscreen/`，由 Gradle 作为 Android assets 打入 APK。

## 内置模型资源约定

- 默认角色采用 Live2D 官方原创角色 Haru 样例。
- 构建任务从固定 commit 的 `Live2D/CubismWebSamples` 获取 `Samples/Resources/Haru`，包括模型入口、MOC3、高清纹理、物理、表情、动作和音频资源。
- 构建产物将模型写入 APK assets 的 `avatar/default/`；首次安装无需网络下载或导入模型 ZIP。
- `Live2DModelStore.current()` 只读取应用内 `avatar_id`，`currentRear()` 只读取背屏 `rear_avatar_id`；背屏未配置时使用自己的默认角色，不继承应用内选择。
- 构建任务分别生成 `avatar/` 与 `rear_avatar/` 两套物理资源树；背屏部署器只从 `rear_avatar/` 读取模型并打入 MAML 部署包。
- 模型素材使用必须遵守 Live2D Free Material License Agreement 与 Cubism Sample Data Terms of Use，并保留版权声明。素材来源和许可说明见 `THIRD_PARTY_NOTICES.md` 与 `LICENSES/live2d-haru-sample-NOTICE.txt`。


## Agent 与形象的交互协议

Agent 不直接操作 WebGL、模型骨骼或贴图。Android 层把业务状态转换为统一语义：

- 情绪：`neutral`、`happy`、`sad`、`angry`、`shy`、`thinking`。
- 表现状态：待机、思考、回复、朗读、聆听、错误。
- MAML 卡片由全屏透明 MAML `Button` / `Trigger` 独占触摸输入（`interceptTouch=true`）；`down` / `up` 是官方文档列出的按钮事件，`up` 时用 `IntentCommand broadcast=true` 发出 Agent 互动事件。由于该按钮会截获触摸，MAML 卡片里的 Live2D WebView 只负责绘制和状态显示，不宣称它同时接收手指触摸。
- WebView 子节点上的自定义 `Trigger action="avatar_*"` 并非官方列出的 Button 事件，也没有已确认的 JS→MAML 触发桥，已从 MAML 卡片输入链路移除。原生背屏 Activity 则继续由 WebView `NativeBridge` 处理触摸，二者不可混为一条链路。
- Android `RearAvatarInteractionReceiver` 读取系统提供的广播发送 UID；当前仅暂列 Theme Manager 两个候选包名。官方公开 MAML 语法没有说明 HyperOS 背屏卡片实际由哪个进程发送广播，必须用目标机日志确认 UID/包名；未匹配时接收端拒绝事件，不会绕过校验自动放行。
- 原生背屏 Activity 的触摸仍使用 NativeBridge；MAML 卡片与原生 Activity 两条入口汇入同一个 Agent 调度器。
- 口型：优先使用可用的 TTS 播放状态/波形驱动；无法获取波形时使用轻量说话动画。
- 视线：触摸位置与宿主提供的 gaze 坐标只影响渲染层，不直接改写 Agent 会话。

当前背屏旧卡片仍使用历史 `pet_*` Intent/Provider 字段作为兼容协议。后续统一命名时必须保留旧字段读取或迁移映射，不能直接删除，否则用户已部署的卡片会失去触摸和状态同步。

## 背屏资源打包

- `app/build.gradle.kts` 将 `../rearscreen` 加入 APK assets；用户无需另行下载或手动导入背屏资源 ZIP。
- 用户开启背屏投放并选择目标卡片后，`RearCardPackageBuilder` 从 APK assets 组装 MAML 部署文件，并将 APK 内置的 Live2D Haru 模型一并打包。
- `RearProjectionController` 通过 Shizuku 将生成的卡片部署到用户明确选择的主题卡片目录。
- 运行时生成的 MAML ZIP 是系统主题卡片格式，不是应用安装依赖；构建流水线只发布 APK。

## 互动闭环

1. 用户在主屏或背屏轻触、长按或拖动形象。
2. 渲染层发出语义事件，不直接调用模型 API。
3. Android 事件分发层校验来源、去重并将事件写入当前 Agent 会话。
4. Agent 回复后更新统一状态仓库。
5. 主屏 Live2D 与背屏 MAML 同步更新情绪、回复文本和说话状态。

## 验收标准

- 无模型时首次安装即可显示内置虚拟形象，不出现空白黑屏或要求导入背屏 ZIP。
- 应用内虚拟形象和背屏虚拟形象可独立选择角色；Agent 状态同步不应导致模型资源或角色选择串用。
- MAML 卡片轻触与长按能回传 Agent 并显示即时按压反馈；拖动只有在目标卡片运行时确认支持并实现后才列为验收项。
- Agent 思考、回复、朗读和错误状态能同步到形象。
- 资源部署失败时明确报告失败，不将“ZIP 已生成”误报为“背屏显示成功”。
- 目标小米机型需实机验证 MAML 透明 Button 是否覆盖正确、Theme Manager 实际广播 UID 是否在可信名单、接收器是否入队，以及 Agent 回复是否回传；CI 编译成功不代表上述实机链路已验收。
