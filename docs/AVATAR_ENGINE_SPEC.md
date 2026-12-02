# HyperCat AI 应用内虚拟形象说明

## 产品边界

HyperCat AI 的核心是 Android Agent。应用内 Live2D 角色仅作为主应用界面的视觉呈现，不承担小米背屏 Agent 通信、AI 卡片生成或系统智能伙伴功能。

小米背屏 AI 智能伙伴、AI 卡片生成、语音聊天及边聊边控由小米系统原生背屏组件和超级小爱负责。HyperCat AI 不再实现背屏触摸事件转发、语音转发、回复气泡同步、机型伪装或自制背屏 Agent 桥接。

## 应用内角色

- 主屏使用 Jetpack Compose 承载角色界面。
- Live2D 由 `Live2DView` 在 WebView 中加载 APK 内置的 PixiJS、Cubism 4 渲染脚本和模型资源。
- 当前内置角色包括 Haru、Hiyori、Mao、Natori、Rice。
- 角色情绪、待机和语音表现只服务于应用内 UI；Agent 的对话、记忆、知识库、Skills 和工具执行不依赖角色渲染。
- 不再提供虚拟形象工作室、捏脸搭配、图层拆分、AI 形象素材生成或用户自制形象工程管理入口。

## 模型资源与授权

- 默认角色采用 Live2D 官方原创角色 Haru 样例。
- 构建任务从固定 commit 的 `Live2D/CubismWebSamples` 获取模型入口、MOC3、纹理、物理、表情和动作资源。
- 构建产物将内置模型写入 APK assets；首次安装无需网络下载或导入模型 ZIP。
- 模型素材使用必须遵守 Live2D Free Material License Agreement 与 Cubism Sample Data Terms of Use，并保留版权声明。素材来源和许可说明见 `THIRD_PARTY_NOTICES.md` 与 `LICENSES/live2d-haru-sample-NOTICE.txt`。

## 验收标准

- 首次安装即可加载内置 Live2D 角色，不出现空白黑屏。
- 应用内角色切换不影响 Agent 会话、模型配置、记忆或工具状态。
- Agent 核心功能在角色资源加载失败时仍可正常使用。
- 小米背屏智能伙伴的交互由小米系统原生组件负责，不依赖 HyperCat AI 的角色渲染或后台服务。
