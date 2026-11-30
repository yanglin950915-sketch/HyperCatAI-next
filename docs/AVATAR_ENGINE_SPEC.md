# HyperCat AI 虚拟形象运行时与 Agent 交互规范

## 目标

虚拟形象是 HyperCat AI Agent 的可视化人格，不是独立的形象应用。主屏、设置预览与小米背屏共用 Agent 语义状态和互动事件；模型文件、角色选择、缓存与渲染实例彼此独立。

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
- MAML 卡片使用根级全屏透明 `Button interceptTouch="true"` / `Trigger` 接收触摸；不依赖公开语法未定义的外层 `Layer`。它只发出 `focus_panel` 事件唤起交互面板，不直接运行 Agent。小米主题官方语法列出 `down` / `up` / `move` / `double` 按钮事件，并展示 `IntentCommand broadcast="true"`。由于按钮截获触摸，MAML 卡片里的 Live2D WebView 只负责绘制和状态显示，不宣称它同时接收手指触摸。目标背屏宿主仍须实机确认触摸命中与反馈显示。
- 官方 MAML 语法证明的是 MAML 引擎存在按钮与广播语法，不证明 Xiaomi 17 Pro 背屏卡片宿主一定执行该模板，也不证明广播一定能送达第三方 APK。卡片宿主、触摸覆盖范围、广播发送 UID/包名必须在目标机上验证。
- `focus_panel` 入口只发布一个用户主动请求的通知，不直接执行 Agent 命令；它要求 MAML 使用显式目标包 `com.hypercat.ai`，并做短间隔限流，不再依赖未被小米公开文档保证的宿主发送包名。会改变状态的 Agent/媒体事件仍要求 Android 14/API 34 以上系统提供的 `sentFromPackage` 与 `sentFromUid` 同时通过白名单校验。禁止按 Intent extras 冒充发送身份。
- Android 13/API 33 及以下的状态变更事件仍 fail-closed；只读/显示型 `focus_panel` 通知入口不需要调用该身份 API。不以反射、隐藏 API、Root 或伪造系统身份绕过。
- 原生背屏 Activity 的触摸由其 WebView `NativeBridge` 处理；MAML 卡片与原生 Activity 是两条不同入口，之后才汇入同一个 Agent 调度器。
- 口型：优先使用可用的 TTS 播放状态/波形驱动；无法获取波形时使用轻量说话动画。
- 视线：触摸位置与宿主提供的 gaze 坐标只影响渲染层，不直接改写 Agent 会话。

当前背屏旧卡片仍使用历史 `pet_*` Intent/Provider 字段作为兼容协议。后续统一命名时必须保留旧字段读取或迁移映射，不能直接删除，否则用户已部署的卡片会失去触摸和状态同步。

## 背屏资源打包

- `app/build.gradle.kts` 将 `../rearscreen` 加入 APK assets；用户无需另行下载或手动导入背屏资源 ZIP。更新 APK 不会自动替换已经投放的系统卡片；必须在 HyperCat AI 中重新部署目标卡片，并在系统背屏卡片管理中重新应用。
- 用户开启背屏投放并选择目标卡片后，`RearCardPackageBuilder` 从 APK assets 组装 MAML 部署文件，并将 APK 内置的 Live2D Haru 模型一并打包。
- `RearProjectionController` 通过 Shizuku 将生成的卡片部署到用户明确选择的主题卡片目录。
- 运行时生成的 MAML ZIP 是系统主题卡片格式，不是应用安装依赖；构建流水线只发布 APK。

## 焦点通知交互面板

- MAML 的新入口只在用户触摸后发送显式目标 `focus_panel` 广播，应用收到后显示交互通知；该显示型入口不再依赖未确认的主题宿主包名。应用启动、待机和 Agent 回复不会首次自动弹出交互面板。
- 焦点通知使用 Android 本地 `NotificationManager.notify()`，不是 MIPush。OS2/OS3 协议版本支持时均附加 `miui.focus.param`、`miui.focus.actions`、`miui.focus.pics` 和显式 `PendingIntent.getBroadcast()`；OS2 参数携带状态栏 ticker，OS3 且岛能力可用时才增加 `param_island`、大岛/小岛字段。`filterWhenNoPermission=false` 用于权限未开通时退化为普通通知。`canShowFocus` 结果与协议版本分别记录，不能把代码携带参数等同于小米已授权或保证上岛。焦点通知权限仍需按小米流程邮件申请并由平台配置。
- OS2 支持焦点通知模板，OS3 在系统岛能力可用时支持超级岛字段；应用权限关闭时依官方 `filterWhenNoPermission=false` 退化普通通知。通知参数包含 `updatable=true` 和 `reopen="reopen"`，用于持续更新及同 ID cancel 后重新展示。模板方案审批和目标机展示仍须实机验收。
- 通知按钮携带 sessionId、modelId 快照和唯一 interactionId；接收器通过应用内部不可变 PendingIntent 调用统一背屏 Dispatcher。Dispatcher 以持久化思考锁和唯一 WorkManager KEEP 队列拒绝并发重复触发；Worker 完成后释放锁，网络重试期间保留锁。Worker 仍以应用当前模型配置为准，不允许通知参数覆盖 endpoint 或密钥。
- 通知 ID 固定，Agent 思考/回复只更新已经由用户触摸唤起的活动面板；后台 Agent 事件不得首次创建面板。面板状态以 `panel_active` 持久化，用户点击收起或从通知栏侧划清除时同步关闭，之后即使 Worker 完成也不得重新弹出；下次必须由新的背屏 `focus_panel` 触摸重新打开。
- 思考期间通知文案显示“Agent 正在思考”，并暂时移除“和我互动”Action（包括 Android Notification Action 与小米 actions/hintInfo）；Worker 终态释放思考锁后，仅在面板仍活动时刷新一次通知以恢复交互 Action。网络重试期间保留锁，不提前恢复按钮。该状态联动不代表已等待 TTS 播报完成。
- 通知设置 Android `setTimeoutAfter(720min)` 并同步小米协议 timeout；通知超时仍是系统生命周期约束，不承诺无限期常驻。侧划清除通过 `deleteIntent` 关闭面板状态；系统超时是否触发该回调需在目标机验证。岛 timeout 为 3600 秒。
- `RemoteViews` 不用于伪造超级岛主体；小米文档仅明确 `miui.focus.rvBar` / `rvBarNight` 用于自定义状态栏 RemoteViews。

## 四段链路审计（当前实现与缺口）

1. **MAML 触摸识别**：按小米官方主题语法使用根级 Button 的 down/up 事件与 `interceptTouch`；全屏 Button 截获触摸，因此 WebView 不会同时接收指针事件。新卡片触摸只负责唤起交互面板。
2. **卡片向应用传递事件**：IntentCommand 发显式包限定广播；Android Receiver 仅在 API 34+ 使用系统提供的发送包名/UID 校验。Theme Manager 包名仍是候选，必须通过目标机诊断记录确认，不能预设可信。ContentProvider 的读取端另用 Binder 调用 UID 校验。
3. **应用唤起 Agent**：用户点击超级岛/通知里的“和我互动”后，应用内部 PendingIntent 广播携带会话 ID、模型标识快照和唯一交互 ID，再进入 Receiver → Dispatcher → WorkManager → Worker。Worker 调用 `RearAgentRuntime` 与 `AgentOrchestrator.submit()`。当前背屏 planner 仍只返回 `DirectAnswer`，**尚未接入主聊天的模型工具调用解析、工具执行器和逐项审批 UI**，不能宣称已具备完整手机操作能力。
4. **Agent 结果回传背屏**：Worker 将回复与表情/阶段写入 AvatarStateStore，并更新同一通知 ID；MAML Provider/Binder 的待机状态同步保留，但不再承担复杂交互回调。通知更新及 MAML 刷新均须实机验证。

上述代码路径各有静态依据，但宿主触摸、真实广播身份、Provider 查询权限与卡片最终显示均需目标机逐段验收。APK 编译成功或静态 CI 通过，不等于闭环已验收。

- 无模型时首次安装即可显示内置虚拟形象，不出现空白黑屏或要求导入背屏 ZIP。
- 应用内虚拟形象和背屏虚拟形象可独立选择角色；Agent 状态同步不应导致模型资源或角色选择串用。
- MAML 卡片轻触与长按只有在目标卡片运行时确认触发、广播到达并通过发送方验证后，才算回传 Agent；拖动不列为当前验收项。
- Agent 思考、回复、朗读和错误状态能同步到形象。
- 资源部署失败时明确报告失败，不将“ZIP 已生成”误报为“背屏显示成功”。
- 目标小米机型需实机验证 MAML 透明 Button 是否覆盖正确、显式广播是否到达接收器、通知权限查询结果、超级岛是否被系统接受，以及 Agent 回复是否回传；CI 编译成功不代表上述实机链路已验收。
