# HyperCat AI

**HyperCat AI 是一款面向 Android 的 AI Agent 助手，并将二次元虚拟形象作为 Agent 的可视化交互界面。** 用户可以在主屏完成对话、语音交互和工具操作；在受支持的小米 Pro 背屏设备上，还可以将虚拟形象投放到背屏，作为主应用的第二交互终端。

> 背屏能力与实时语音能力受机型、系统版本、服务商协议及权限影响。本文会区分应用已有功能、实验性能力和仍需实机验证的项目，不将构建成功等同于设备功能已验证。

## 项目状态

| 项目 | 当前信息 |
| --- | --- |
| 最新版本 | **0.9.171（开发中）** |
| versionCode | **187** |
| Android 最低版本 | Android 8.0（API 26） |
| compileSdk / targetSdk | 35 / 35 |
| 主要技术 | Kotlin、Jetpack Compose、Coroutines、Android 系统 API |
| 应用 ID | `com.hypercat.ai` |
| 默认分支 | `main` |

- 源码仓库：[HyperCatAI-next](https://github.com/yanglin950915-sketch/HyperCatAI-next)
- 正式版下载：[GitHub Releases](https://github.com/yanglin950915-sketch/HyperCatAI-next/releases)
- 自动构建：[GitHub Actions](https://github.com/yanglin950915-sketch/HyperCatAI-next/actions)

## 功能概览

### AI Agent 与对话

- 支持兼容 OpenAI API 格式的模型服务，可配置和切换模型服务。
- 模型推理与 TTS 语音服务分别配置。
- 支持多轮对话、历史会话管理、消息分享及附件处理。
- 简单问题优先简洁作答；复杂任务根据需要提供说明。
- 支持将 Android 系统能力接入 Agent 工作流；具体操作仍以应用实现、系统权限和用户确认流程为准。

### 记忆与个性化

- 支持从对话中整理可复用的偏好和上下文。
- 提供应用内记忆相关配置入口。
- 记忆用于改善跨会话的连续性；可用范围和管理方式以当前应用界面为准。

### 语音、视觉与通话

- 支持 Android 系统语音识别输入及回复朗读。
- 提供 AI 语音通话界面。
- 支持摄像头预览和视觉模型分析；需要相应设备权限及可用模型服务。
- 语音识别、TTS 和视觉分析的可用性取决于 Android 系统服务、设备实现和第三方服务兼容性。

#### Realtime 实时语音（实验性）

- 实时语音链路采用 PCM16 全双工音频会话，管理麦克风采集、音频播放、音频焦点和会话释放。
- 当前适配器面向 OpenAI Realtime 兼容的 WebSocket 协议；必须使用服务商明确支持的 `wss://` 地址、模型名称和 API Key。普通 Chat Completions 或 SSE 接口不能代替 Realtime WebSocket 接口。
- 音频链路按 24 kHz、单声道 PCM16 配置，并使用服务端 VAD；本地音量检测用于辅助插话提示。
- AEC、NS、AGC 等处理是否生效，取决于 Android 设备及厂商音频实现。
- 自动化测试或 CI 通过不代表所有机型上的回声消除、插话延迟和长时间通话均已实机验证。

### Android 系统工具

- 天气服务配置支持 Open-Meteo、高德和​​彩云天气等来源。
- 闹钟、日历等操作通过 Android 系统界面交由用户确认。
- 可选接入 Android 无障碍服务以支持相应的手机操作；必须由用户在系统设置中主动启用。
- 位置、麦克风、摄像头等权限按功能需要申请，未获授权时不会执行对应操作。

### Clash / Mihomo 应用代理

- 内置 Mihomo VPN 内核，支持 Clash/Mihomo YAML 订阅、代理组和节点选择。
- 流量范围支持「仅 HyperCat AI」「全部应用」「指定应用」三种模式。
- 指定应用模式通过 Android 已安装应用启动器列表选择应用，并始终保留 HyperCat AI 自身的模型/API 流量。
- 修改流量范围后需保存并重新启动 VPN 隧道；具体路由范围由 Android `VpnService.Builder` 的应用允许列表控制。
- 应用范围功能已加入开发分支，仍需通过 CI 构建及目标手机实测确认。

### 国内网页搜索服务

- 网页搜索统一接入百度千帆搜索、360 智搜、博查 Web Search，并保留 Bing 中国版与 DuckDuckGo 作为备用来源。
- 在「设置 → 国内服务适配」中可分别配置百度千帆、360 智搜和博查 API Key，也可手动指定搜索来源。
- 智能优先模式只调用已经配置密钥的国内服务；国内来源请求失败或无结果时，自动回退 Bing 中国版，再回退 DuckDuckGo。
- 搜索结果统一整理为标题、原始网页链接、摘要及服务商提供的发布时间，供 Agent 组织回答和引用来源。
- API Key 保存在应用私有配置中，不写入源码；请妥善保管密钥，并遵循各服务商的套餐、额度和使用条款。
- 服务商接口文档：[百度千帆](https://cloud.baidu.com/doc/qianfan-api/s/bmwbqlbad)、[360 智搜](https://ai.360.com/docs/77655138f0)、[博查](https://open.bochaai.com/)。

## 二次元虚拟形象与 Live2D

虚拟形象是 Agent 的可视化人格和交互入口，不是独立于 Agent 的另一套对话系统。

### 内置角色资源

- APK 构建时从固定版本的 Live2D 官方 Cubism Web Samples 获取内置角色资源。
- 当前内置角色只保留 **日和（Hiyori）和真央（Mao）** 两组资源。
- 模型入口、MOC3 和配套资源随应用构建打包；正常使用内置角色不需要用户另行导入模型 ZIP。
- 主屏预览、角色资料界面和背屏展示以应用内角色配置及共享状态为准。
- 构建过程会检查模型入口和 MOC3 文件是否齐全；资源下载失败或不完整时，构建会报错。

### 角色交互

应用设计支持将角色表现与 Agent 状态关联，例如待机、思考、回复、情绪表情和触摸反馈。具体动作、表情和口型效果以当前版本实际呈现为准；音频波形驱动等能力还受音频播放路径和系统权限限制。

### 虚拟形象工坊（0.9.171）

- 支持通过兼容的在线 `/images/generations` 服务生成角色立绘素材，也支持从手机导入图片；生成图片保存在本地素材工程中。
- 支持在手机上用手指沿部件轮廓圈选，生成带透明通道的 PNG 图层；图层记录原图坐标、尺寸和顺序，便于后续整理。
- 支持导出/导入素材工程 ZIP，包含源图、透明图层 PNG、原图坐标和工程元数据，可备份或转移设备。
- 支持将已拆分图层导出为带独立透明图层的 8-bit RGBA PSD，并保留原始立绘参考层，供支持 PSD 的图像编辑器和 Cubism Editor 后续整理。
- 支持导入 Cubism 模型 ZIP，检查 `.model3.json`、`.moc3`、纹理以及引用的动作/表情/物理等资源；当前角色预览会报告 Cubism WebView 运行时加载状态。
- **能力边界：** AI 生成立绘不等于 Live2D 模型；手动圈选是基础抠图，不会自动识别动漫语义部件、补全遮挡区域或自动绑定参数。Live2D 官方 Cubism Editor 的下载说明明确标注不支持手机/平板，官方编辑器运行环境为 Windows/macOS；Android SDK 是运行时而不是模型编辑/编译器。因此当前应用不声称能在手机上自动 rigging 或编译 `.moc3`，不会把素材 ZIP/PSD 标记为可运行模型。可先在手机准备图层和 PSD，待通过兼容的 Cubism Editor 导出 `.moc3` 后，再导入本应用运行。参见 [官方 Cubism Editor 下载说明](https://www.live2d.com/en/cubism/download/editor/) 和 [官方 SDK 平台支持表](https://docs.live2d.com/en/cubism-sdk-manual/platform/)。

### 素材与授权

内置模型来自 [Live2D Cubism Web Samples](https://github.com/Live2D/CubismWebSamples)。使用、修改、展示和再分发模型及相关素材前，请阅读并遵守 [Live2D 官方样例与素材使用条款](https://www.live2d.com/zh-CHS/learn/sample/model-terms/)及对应资源仓库的许可文件。第三方素材的版权归其权利人所有。

## 背屏投放

背屏是 Agent 的第二交互界面：角色状态和交互事件需要与主应用联动，而不是把一个独立宠物应用简单镜像到背屏。

### 目标设备

- Agent 主应用面向 Android 手机，不要求设备具备背屏。
- 背屏投放的目标机型为 **Xiaomi 17 Pro / 17 Pro Max、Xiaomi 18 Pro / 18 Pro Max**。
- 实际可用性取决于具体机型、HyperOS 版本、主题/背屏服务及系统权限；其他机型不保证兼容。

### 小米 18 Pro AI 背屏研究与兼容边界

- 参考小米 18 Pro 的 AI 背屏应用卡体系，研究资源包、AI 应用运行索引和 SubScreenCenter 卡片索引之间的关系；相关公开移植项目 [MiBackscreen](https://github.com/chuan2033/MiBackscreen) 依赖 LSPosed/系统级能力，其完整方案不能直接视为普通 APK 可用接口。
- HyperCat AI 当前采用独立 MAML 卡片资源 + 只读 ContentProvider 状态同步 + 显式广播事件桥接；Agent 调度仍由 HyperCat AI 自身负责，不依赖小米生成式背屏应用沙箱。
- 新增对 `com.xiaomi.subscreencenter` 与 `com.android.thememanager` 两个小米背屏/主题系统宿主的 UID、包名和系统应用标志校验，并记录最近一次背屏事件的发送方、动作及处理结果，便于区分「触摸未触发」「广播被拒绝」和「Agent 未入队」。
- 该改动仅扩展经过系统应用标志校验的可信宿主，不接受普通第三方应用伪造包名；实际发送 UID、系统版本差异和完整触摸链路仍需在 Xiaomi 17 Pro / 17 Pro Max 上实测。
- 不使用 Root、解锁 Bootloader 或刷机作为 HyperCat AI 普通安装包的前提；MiBackscreen 的 LSPosed/KernelSU 功能仅作为研究参考，不作为本应用的运行依赖。
- 小米 18 Pro GenAI Apps 的生成应用能力与第三方 Agent 网络/应用访问权限并不等价；HyperCat AI 不假设能直接调用小米私有 AI App Runtime。

### 投放方式与限制

- 背屏资源模板随应用源码/构建资源提供，由应用在设备侧组装卡片资源。
- 可选使用 Shizuku 辅助执行需要更高系统访问能力的本地部署操作；是否需要及其授权步骤以应用内提示为准。
- 文件写入或部署命令成功，不等于背屏卡片已经正常显示。必须在目标设备检查实际显示、触摸事件和状态同步。
- 背屏触摸、显示区域、摄像头开孔避让、后台限制及低功耗行为均可能因系统版本而异。

## 安装与使用

1. 前往 [Releases](https://github.com/yanglin950915-sketch/HyperCatAI-next/releases) 下载正式版 APK。
2. 在 Android 设备上安装，并按系统提示授予所需权限。
3. 在应用设置中配置模型服务地址、模型名称和 API Key。
4. 如需语音朗读，按需配置 TTS 服务；如需视觉分析，授予摄像头权限。
5. 如需背屏投放，在目标机型上按照应用内指引完成系统权限及可选 Shizuku 配置。

请勿将 API Key、签名密钥、密码或个人凭据提交到仓库、Issue 或公开日志。

## 隐私与权限

- 麦克风、摄像头和位置权限按功能需要申请。
- 无障碍服务必须由用户在 Android 系统设置中主动启用。
- 闹钟、日历等涉及系统数据的操作按应用流程交由用户确认。
- 模型服务请求会发送到用户自行配置的服务端；请阅读对应服务商的隐私政策，并谨慎处理敏感内容。
- API Key 和第三方凭据应妥善保管，不要写入源码或公开提交记录。
- 权限撤销后，相应功能可能无法继续使用。

## 开发与构建

### 环境要求

- Android Studio（支持当前 Android Gradle Plugin 的版本）
- JDK 17
- Android SDK 35
- Gradle Wrapper（使用仓库内提供的 Wrapper）

### 本地构建

仓库的 Gradle 构建配置要求提供稳定签名环境变量：

- `HYPERCAT_KEYSTORE_PATH`
- `HYPERCAT_KEYSTORE_PASSWORD`
- `HYPERCAT_KEY_ALIAS`
- `HYPERCAT_KEY_PASSWORD`

配置好签名环境后，可在仓库根目录运行：

```bash
./gradlew :app:assembleDebug
```

Windows 环境使用：

```powershell
.\\gradlew.bat :app:assembleDebug
```

构建前会准备内置 Live2D 样例资源，因此首次构建需要能够访问对应的 GitHub 资源地址。请勿把签名文件或签名密码提交到 Git。

### CI 与发布

GitHub Actions 用于执行 Android CI、构建及相关校验。CI 通过只表示对应自动化检查通过，不替代目标设备上的安装、权限、语音和背屏实测。正式 APK 和对应版本说明统一以 [GitHub Releases](https://github.com/yanglin950915-sketch/HyperCatAI-next/releases) 页面为准。

## 版本记录

### 0.9.171（开发中）

- 新增手机端虚拟形象素材工坊：在线生成/本地导入立绘、手绘轮廓抠图生成透明 PNG 图层。
- 手机端手绘轮廓抠图可生成透明 PNG 图层，并记录原图坐标/尺寸；素材工程支持 ZIP 导入/导出与跨设备备份。
- 支持导出含独立透明图层和原图参考层的 PSD，供后续专业编辑和 Cubism Editor 使用。
- 素材工程存储增加图片格式、大小、数量和路径校验，并使用原子写入保护索引。
- Live2D 导入列表区分“已导入”与“运行时已加载”，不再把结构检查通过误报为模型已成功运行。
- 图片生成接口增加 HTTP 响应体大小限制，避免异常响应占用过多手机内存。
- 版本号：`versionName 0.9.171`、`versionCode 190`。

### 0.9.168（开发中）

- 推理、ASR、TTS、视觉模型配置支持编辑显示名称和完整连接参数。
- 四类模型列表增加删除入口和二次确认；删除当前启用配置时清理失效引用。
- 模型切换弹窗支持直接修改模型显示名称和删除模型；改名保留服务商、API 地址、模型 ID、密钥和 Realtime 配置，并同步当前选中模型。
- Mihomo 节点代理页增加实时上下行速率、累计上传/下载流量，并以每秒采样、最多保留 60 个点的滚动曲线显示流量变化。
- 流量数据直接读取 Mihomo 内核统计接口，累计值标注为本次内核运行期间，避免误报为设备全周期用量。
- 订阅更新时读取服务商返回的 `subscription-userinfo` 响应头，显示到期时间、剩余流量、已用流量及上传/下载用量；未提供的数据明确标注为未提供。
- 节点选择改为 Mihomo 风格的可折叠策略组列表，组标题展示当前节点和节点数量，节点行紧凑显示选中状态与延迟测速。

### 0.9.167

- Mihomo VPN 新增流量范围：仅 HyperCat AI、全部应用、指定应用。
- 指定应用模式可选择已安装且具有启动入口的应用；HyperCat AI 始终包含在代理范围内。


### 0.9.166（开发中）

- 修复 Mihomo 原生库在 Android 安装后未出现在 `nativeLibraryDir`、导致 `Clash.load(nativeLibDir)` 找不到 `libclash.so` 的问题：启用 JNI 库解压，并在加载前检查 `libclash.so` 与 `libmihomo-jni.so`。
- 构建阶段校验 Mihomo AAR 中 arm64-v8a、armeabi-v7a、x86_64 三种 ABI 的两个原生库均存在。
- 新增 Mihomo 原生库缺失时的明确诊断，显示缺失文件和实际目录。
- 保留 Clash YAML 导入、HTTPS 订阅更新、Android VPNService、按应用分流及代理节点选择入口。
- 版本号：`versionName 0.9.166`、`versionCode 185`。
- Mihomo JNI bridge 使用 GPL-3.0；发布前必须完成第三方组件许可兼容审查，详见 `THIRD_PARTY_NOTICES.md`。


### 0.9.158

- 知识库资料支持列表管理、单条删除和全部清空。
- 修复长期记忆删除时旧笔记与加密结构化记忆副本不同步的问题。
- 新增只读 `agent_config_read` 工具，让 Agent 查看模型、搜索源、技能和插件配置摘要，不暴露密钥内容。

### 0.9.157

- 新增百度千帆、360 智搜、博查三种国内网页搜索 API。
- 自动模式按已配置的国内来源顺序尝试，失败后自动回退 Bing 中国版和 DuckDuckGo。
- 设置中增加各搜索服务的 API Key 配置、手动来源选择和官方申请文档。
- 统一搜索结果格式，向 Agent 提供标题、链接、摘要及可用发布时间。

- 统一 Agent 调度入口与任务状态机，覆盖规划、审批、执行、验证、恢复及终止流程。
- 长期记忆支持确认写入、检索、修改、删除和冲突处理。
- 本地知识库接入 Agent 上下文与任务规划，并保留来源信息。
- 工具执行增加能力校验、用户审批和执行结果验证；Skill 匹配不绕过权限审批。
- 修复普通 Agent 聊天时虚拟形象状态同步偶发触发互动消息的问题。
- 版本号：`versionName 0.9.156`、`versionCode 175`。
- 正式 APK、校验信息和完整更新说明见 [v0.9.156 Release 页面](https://github.com/yanglin950915-sketch/HyperCatAI-next/releases/tag/v0.9.156)。

> 旧开发分支的临时更新记录不再堆叠在 README 中。后续正式版本应在 Release 页面维护逐版本更新说明，并在此处仅保留当前版本摘要和项目使用文档。

## 开发原则

1. **Agent 是核心，背屏是第二交互终端。** 主屏和背屏围绕同一套角色与 Agent 状态工作。
2. **先保证交互闭环，再扩展表现。** 触摸事件、Agent 响应和界面反馈应可追踪、可恢复。
3. **以真实设备行为为准。** 不把接口调用成功、文件写入成功或 CI 通过描述为完整设备验证。
4. **尊重授权与隐私。** 系统权限由用户主动授予，第三方素材遵循其许可。
5. **稳定性优先。** 关注生命周期、异常恢复、资源释放、功耗和设备兼容性。

---

如遇到问题，请在 GitHub Issues 中提供应用版本、Android/HyperOS 版本、设备型号、复现步骤和脱敏日志；请勿提交 API Key、账号凭据或其他敏感信息。
