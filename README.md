# HyperCat AI

**HyperCat AI 是一款以自主 Agent 为核心的 Android AI 助手。** 它不只是模型聊天界面，而是围绕模型、记忆、知识库、任务规划、Skills 和工具执行构建的个人智能助理。

项目重点是让 Agent 能理解目标、整理上下文、规划步骤、调用合适工具，并在需要时请求用户授权、验证执行结果。

## 项目状态

| 项目 | 当前信息 |
| --- | --- |
| 最新版本 | **0.9.199** |
| versionCode | **218** |
| Android 最低版本 | Android 8.0（API 26） |
| compileSdk / targetSdk | 35 / 35 |
| 主要技术 | Kotlin、Jetpack Compose、Coroutines、Android 系统 API |
| 应用 ID | `com.hypercat.ai` |
| 默认分支 | `main` |

- 源码仓库：[HyperCatAI-next](https://github.com/yanglin950915-sketch/HyperCatAI-next)
- 正式版下载：[GitHub Releases](https://github.com/yanglin950915-sketch/HyperCatAI-next/releases)
- 自动构建：[GitHub Actions](https://github.com/yanglin950915-sketch/HyperCatAI-next/actions)

## Agent 核心能力

### 模型与对话

- 支持兼容 OpenAI API 格式的模型服务，可配置多个服务并切换模型。
- 推理模型、语音识别、语音合成和视觉模型分别配置。
- 支持多轮对话、历史会话管理、消息分享及文件、图片等附件处理。
- 根据任务复杂度组织回答；简单问题优先简洁作答，复杂任务提供必要的分析和执行结果。
- 模型服务地址、模型名称和 API Key 由用户自行配置。

### 自主规划与任务执行

- 使用统一 Agent 调度流程管理任务规划、工具选择、审批、执行、结果验证及异常恢复。
- 根据用户目标拆解任务，并结合可用 Skills 和工具完成多步骤操作。
- 对需要修改数据或执行敏感操作的工具设置权限检查和用户确认，不让 Skill 匹配绕过审批。
- 保留任务状态与执行结果，便于查看进度、识别失败环节并继续处理。

### 长期记忆与知识库

- 从对话中整理可复用的信息，支持记忆确认、检索、修改、删除及冲突处理。
- 将本地知识库接入 Agent 对话和任务规划，为回答提供相关资料与来源上下文。
- 支持知识库资料管理及删除，避免已移除的内容继续参与后续检索。
- 记忆和知识库用于增强跨会话连续性；用户可通过应用内相应入口管理数据。

### Skills 与工具系统

- 通过 Skills 扩展 Agent 对不同任务的处理流程。
- 工具执行经过能力检查、风险判断、必要的用户审批和结果验证。
- 支持将部分 Android 系统能力接入 Agent 工作流；具体可执行范围受系统版本、应用权限和设备实现限制。
- 对无法执行、权限不足或执行结果不确定的操作明确反馈，不将计划描述成已完成操作。

### 搜索与信息获取

- 支持百度千帆搜索、360 智搜、博查 Web Search，并保留 Bing 中国版和 DuckDuckGo 作为备用来源。
- 可在应用设置中配置搜索服务 API Key，或手动指定搜索来源。
- 智能优先模式根据已配置的来源执行搜索；国内来源失败或无结果时按配置回退备用来源。
- 搜索结果整理为标题、网页链接、摘要及服务商提供的发布时间，供 Agent 参考和引用。
- API Key 保存在应用私有配置中，不写入源码。请遵循各服务商的套餐、额度和使用条款。

服务商文档：[百度千帆](https://cloud.baidu.com/doc/qianfan-api/s/bmwbqlbad)、[360 智搜](https://ai.360.com/docs/77655138f0)、[博查](https://open.bochaai.com/)。

### 语音与视觉

- 支持 Android 系统语音识别输入和回复朗读。
- 提供 AI 语音通话界面；实验性的 Realtime 模式面向兼容 WebSocket 协议的服务。
- 支持摄像头画面预览及视觉模型分析。
- 语音识别、TTS、Realtime 和视觉分析的可用性取决于设备、系统服务及第三方模型服务的兼容情况。

### Android 系统操作

- 可按需接入闹钟、日历等 Android 系统能力，并通过系统界面交由用户确认。
- 可选接入 Android 无障碍服务以支持相应的手机操作；必须由用户在系统设置中主动启用。
- 麦克风、摄像头、位置及其他系统权限按功能需要申请；未获授权时不会执行对应操作。

### Mihomo 网络代理

- 内置 Mihomo VPN 内核，支持 Clash/Mihomo YAML 订阅、代理组和节点选择。
- 支持配置 HyperCat AI 的模型/API 网络连接所使用的代理范围；具体分流能力以当前版本和 Android VPN 接口支持情况为准。
- 代理用于改善 Agent 访问模型服务和网络资源时的连接条件，不代表应用提供模型或第三方网络服务。

## 后续方向：小米背屏 AI 卡片

HyperCat AI 现阶段专注于完善独立 Agent 的模型接入、记忆、知识库、规划、Skills 和工具执行能力，不再自行开发一套与小米系统背屏智能伙伴重复的 Agent 交互链路。

后续会考虑在小米官方开放相应能力、接口和设备适配条件成熟时，研究接入小米背屏 AI 卡片，让 **HyperCat AI Agent 成为背屏 AI 卡片可使用的智能能力**，逐步替代或增强卡片原有的 Agent 交互，并扩展卡片的任务处理、知识调用和工具执行能力。

该方向属于后续规划，不代表当前版本已经支持。实际实现将以小米系统组件的开放接口、官方支持范围、系统版本及设备权限为前提；不会通过机型伪装或未经授权的系统修改来承诺兼容。

## 安装与使用

1. 前往 [GitHub Releases](https://github.com/yanglin950915-sketch/HyperCatAI-next/releases) 下载正式版 APK。
2. 在 Android 设备上安装，并按系统提示授予所需权限。
3. 在应用设置中配置模型服务地址、模型名称和 API Key。
4. 根据需要配置语音、视觉、搜索服务及网络代理。
5. 按需启用 Android 无障碍服务或其他系统权限。

请勿将 API Key、签名密钥、密码或个人凭据提交到仓库、Issue 或公开日志。

## 隐私与权限

- 麦克风、摄像头、位置和无障碍等权限由用户按需授权。
- 闹钟、日历等涉及系统数据的操作按应用流程交由用户确认。
- 模型和搜索请求会发送到用户自行配置的服务端或服务商；请阅读相应隐私政策，并谨慎处理敏感内容。
- API Key 和第三方凭据保存在应用配置中，请妥善保管，不要写入源码或公开提交记录。
- 撤销系统权限后，相应功能可能无法继续使用。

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

构建前会准备应用所需资源；首次构建可能需要访问仓库配置的外部资源地址。请勿把签名文件或签名密码提交到 Git。

### CI 与发布

GitHub Actions 用于执行 Android CI、构建及相关校验。CI 通过只表示对应自动化检查通过，不替代目标设备上的安装、权限、语音和系统功能实测。正式 APK 和版本说明统一以 [GitHub Releases](https://github.com/yanglin950915-sketch/HyperCatAI-next/releases) 页面为准。

## 开发原则

1. **Agent 优先。** 模型、记忆、知识库、规划、Skills 和工具执行是项目的核心。
2. **执行可验证。** 区分计划、待审批操作、执行中任务和已验证结果。
3. **尊重系统边界。** 系统能力以官方接口、设备支持和用户授权为前提。
4. **隐私优先。** 不在源码和日志中暴露密钥或个人凭据。
5. **稳定性优先。** 重视生命周期、异常恢复、资源释放、功耗和设备兼容性。

---

如遇到问题，请在 GitHub Issues 中提供应用版本、Android 版本、设备型号、复现步骤和脱敏日志；请勿提交 API Key、账号凭据或其他敏感信息。
