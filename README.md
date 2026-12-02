# HyperCat AI

**HyperCat AI 是一款面向 Android 的 AI Agent 助手。** 核心能力包括模型对话、语音、长期记忆、知识库、Skills、工具调用及 Mihomo 网络代理。小米手机背屏上的 AI 智能伙伴、AI 卡片生成和语音/任务交互由小米系统原生组件负责，HyperCat AI 不再自建背屏 Agent 交互链路。

> 小米背屏智能伙伴属于系统原生功能，是否可用以小米官方系统版本、设备支持范围及系统组件为准。HyperCat AI 不要求 Root，也不通过自制 MAML 卡片模拟小米原生智能伙伴。

## 项目状态

| 项目 | 当前信息 |
| --- | --- |
| 最新版本 | **0.9.198（Agent 与虚拟形象工作室精简版）** |
| versionCode | **217** |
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

## 应用内虚拟形象

- 应用内可使用 APK 随附的 Live2D 角色作为界面展示与语音状态反馈。
- 当前内置角色包括 **Haru、Hiyori、Mao、Natori、Rice**。
- 角色展示不承担背屏 Agent 通信职责；主屏 Agent 对话、记忆和工具执行独立运行。
- 项目已取消虚拟形象工作室，不再提供捏脸、素材搭配、形象生成项目或背屏形象制作入口。

### 素材与授权

内置模型来自 [Live2D Cubism Web Samples](https://github.com/Live2D/CubismWebSamples)。使用、修改、展示和再分发模型及相关素材前，请阅读并遵守 [Live2D 官方样例与素材使用条款](https://www.live2d.com/zh-CHS/learn/sample/model-terms/)及对应资源仓库的许可文件。第三方素材的版权归其权利人所有。

## 小米背屏能力

- 小米背屏 AI 智能伙伴、AI 卡片生成、语音聊天及边聊边控由小米系统原生背屏组件与超级小爱能力提供。
- HyperCat AI 不再实现背屏触摸唤醒 Agent、语音转发、回复气泡同步、机型伪装或自制 Agent 背屏卡片部署。
- 设备支持范围与功能开放时间以小米官方 OTA 和系统组件为准；HyperCat AI 不承诺在系统未开放的设备上解锁这些能力。
- HyperCat AI 的 Agent、模型、记忆、知识库、Skills、工具和 Mihomo 代理继续作为独立的主应用能力维护。
- 旧版可选 MAML 卡片仅保留音乐频谱、媒体控制和设备状态等非 Agent 用途；其触摸/语音事件不再转发到 HyperCat AI Agent。

## 安装与使用

1. 前往 [Releases](https://github.com/yanglin950915-sketch/HyperCatAI-next/releases) 下载正式版 APK。
2. 在 Android 设备上安装，并按系统提示授予所需权限。
3. 在应用设置中配置模型服务地址、模型名称和 API Key。
4. 如需语音朗读，按需配置 TTS 服务；如需视觉分析，授予摄像头权限。
5. 小米背屏智能伙伴请在小米系统的背屏/智能伙伴入口中配置和使用；该功能不由 HyperCat AI 安装或管理。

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

### 0.9.169（背屏修复）
- 背屏卡片新增齿轮设置面板：天气、步数、电量独立开关及文字大小/位置调节。
- 背屏背景颜色支持系统颜色选择器调整并自动保存。
- 新增右侧安全区域音乐频谱，支持开关、位置和宽度调整；频谱读取背屏媒体状态。
- 背屏文字默认避开左侧摄像头区域，自动换行；应用内虚拟形象不受这些设置影响。
- 背屏 Live2D 模型有独立的 `rear_avatar_id` 选择与默认值，不再因保存应用内虚拟形象而自动替换背屏模型或重新投放卡片。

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

1. **Agent 是核心。** 主应用的模型、记忆、知识库、Skills 和工具执行保持独立、可验证。
2. **尊重系统原生能力边界。** 小米背屏智能伙伴交互交由小米系统组件负责，不重复实现或伪装系统接口。
3. **以真实设备行为为准。** 不把接口调用成功或 CI 通过描述为完整设备验证。
4. **尊重授权与隐私。** 系统权限由用户主动授予，第三方素材遵循其许可。
5. **稳定性优先。** 关注生命周期、异常恢复、资源释放、功耗和设备兼容性。

---

如遇到问题，请在 GitHub Issues 中提供应用版本、Android/HyperOS 版本、设备型号、复现步骤和脱敏日志；请勿提交 API Key、账号凭据或其他敏感信息。
