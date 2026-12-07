# Nexo 项目说明

[中文首页](../README.md) · [English](../README_EN.md) · [发布记录](https://github.com/147258369zhh-lgtm/NEW-NEXUS/releases)

Nexo 把模型对话、文件、工具和 Android 设备操作放在同一个工作环境里。对话由用户选择的模型提供推理，任务需要的文件和工具则由对应的 Android 组件或外部服务提供。

## 一次任务的数据流

1. **选择上下文。** 在会话中输入问题，或通过系统文件选择器选取资料。本地知识库用于保存和阅读导入的文档，记事本用于整理自己的记录。不同格式的预览和外部打开能力取决于所选文件及已安装应用。
在记忆关系图谱的“本地知识库”栏目里，可以查看文档与标签之间的联系。这里的连线说明应用已记录的关联。

2. **模型作答。** 模型路由按当前任务配置选择提供方。连接在线模型时，发送给模型的文字和附件受该服务条款约束。本地推理需要用户准备受支持的模型文件，也受手机内存与运行时支持限制。
3. **使用工具。** Agent 可以发起工具调用。应用按用户选择的审批模式判断是否需要确认，具体执行还受 Android 授权和服务可用性约束。文件选择、无障碍和无线调试分别管理。
4. **继续工作。** 用户可以回到会话复查结果、整理笔记，或在会议室中让多个角色继续讨论。MCP 和 Skills 可扩展工具来源和可复用的任务步骤。

## 工程目录

| 模块 | 维护范围 |
| --- | --- |
| [app](../app) | Android 入口、系统服务、数据仓库、设置和路由 |
| [kernel-api](../kernel-api)、[application-api](../application-api) | 运行时和应用层共用的契约与设置模型 |
| [agent-run](../agent-run)、[agent-approval](../agent-approval)、[tool-permissions](../tool-permissions) | 任务运行、审批、工具权限 |
| [agent-model](../agent-model)、[agent-memory](../agent-memory)、[agent-voice](../agent-voice) | 模型、记忆和语音子系统 |
| [plugin-runtime](../plugin-runtime) | JavaScript 插件运行时和 Android 宿主接口 |
| [ui-foundation](../ui-foundation)、[ui-chat](../ui-chat)、[ui-terminal](../ui-terminal) | 主题与公共控件、会话、终端界面 |

工程使用 Kotlin、Jetpack Compose 和 Gradle Wrapper。开发构建可在仓库根目录运行 `./gradlew :app:assembleDebug`，Windows PowerShell 使用 `.\gradlew.bat :app:assembleDebug`。编译所需 Android SDK、NDK 和 CMake 版本见构建配置。正式签名密钥由发布者保管。[应用构建配置](../app/build.gradle.kts) · [版本目录](../gradle/libs.versions.toml) · [原生插件构建配置](../plugin-runtime/build.gradle.kts)

## 分发与设备验证

正式安装包通过 GitHub Releases 分发。当前正式发布版本为 `v1.0.0`，Release 资产名为 `Nexo-v1.0.0.apk`，适用于 Android 13（API 33）起的 ARM64 手机。Android 覆盖升级需要包名、签名匹配且版本码允许升级。安装包与各版本的说明放在对应发行页面。[GitHub Releases](https://github.com/147258369zhh-lgtm/NEW-NEXUS/releases)

首页截图取自本次开发验证使用的 OPPO PHY110。在实际“外观与主题”页将色差从约 +22% 调至 +60%，同一位置的卡片间底色由 `#F0F1F3` 变为 `#E8E9EA`。开关圆心和红色按钮保持原有采样值，半透明卡片在该采样点有一个色阶的变化。此项验证覆盖该机型当时的浅色玻璃配置。

跨厂商的后台保活、第三方账号授权、不同模型文件大小下的内存占用、MCP 重连及跨网络通信，需要在对应的设备、账户和服务上分别验证。
