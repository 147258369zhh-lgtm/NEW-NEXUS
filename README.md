# Nexo

**Nexo（`io.github.zhh_lgtm.nexo`）是一款面向 Android 13+（ARM64）构建的本地优先智能体工作台。**

它将单智能体长程执行、多智能体会议室协作、五层分级记忆与本地知识库、插件微应用沙盒（Plugin 2.0）、免 Root Ubuntu PRoot 终端、无线 ADB / 隔离无障碍设备控制、Tailscale 内置组网与 Liquid Glass 液态玻璃自适应材质引擎整合在同一应用中。

[简体中文](README.md) · [English](README_EN.md) · [项目说明](docs/PROJECT.md) · [来源与参考](docs/REFERENCES.md) · [第三方声明](docs/THIRD_PARTY_NOTICES.md) · [Releases 下载](https://github.com/147258369zhh-lgtm/NEW-NEXUS/releases)

---

## 版本与安装（v1.0.0）

- **最新正式版本**：`v1.0.0`（`versionCode = 2026120703`）
- **应用包名**：`io.github.zhh_lgtm.nexo`（与历史其他应用包名完全隔离，可独立并存安装）
- **系统要求**：Android 13（API 33）及以上，`arm64-v8a` 架构设备
- **获取正式安装包**：前往 [GitHub Releases](https://github.com/147258369zhh-lgtm/NEW-NEXUS/releases/latest) 下载正式签名的 `Nexo-v1.0.0.apk`
- **应用内更新**：进入 **设置 → 关于、更新与诊断 → 检查更新**，应用会自动向官方 GitHub Releases 查询最新正式版本与校验后的 APK 下载地址。

---

## 核心特性

### 1. 智能体会话与语音协同
- **动态视觉与双模式执行**：主舞台提供引力场/星云等实时粒子视效，底部悬浮输入框支持 **对话模式** 与 **全权模式** 快速切换、思考深度调节与模型秒切。
- **离线/在线语音交互**：内置全双工语音听写悬浮胶囊，提供实时频谱波形、暂停/继续与快速上屏；内置 `sherpa-onnx` 与系统语音适配路径，并支持语音朗读控制。

### 2. 多智能体会议室协作
- **结构化多阶段主持流程**：支持设定多名专业智能体成员（主持人协调、领域分析专家等），分阶段并行思考并汇聚至阶段共识卡片。
- **定向调度与结果沉淀**：支持 `@` 指定成员回复、折叠/展开长篇分析卡片，并可将主持人总结一键 **存入独立记事本** 或 **提取为自动任务**。

### 3. 五层分级记忆与本地知识库
- **分层记忆沉淀**：统一管理 **个人长期记忆**、**项目记忆**、**情景与事件**、**工作与经验** 四类记忆，并内置 **冲突收件箱** 核对变更。
- **关系图谱与本地文档库**：提供交互式 **记忆关系图谱**，以及 **本地知识库**（支持将 PDF / DOCX / 网页本地转换为 Markdown 进行分块检索与结构化微表提取）。
- **人格设定、Skill 进化与向量索引**：支持自定义长期称呼与守则、自动提炼经验生成 Skill 建议，以及本地 Embedding 语义检索与词法检索自动回退。

### 4. 指令注入与扩展生态（Plugin 2.0 / MCP / Skill）
- **指令注入工作台**：按作用范围（会议规划、会议工作、普通对话等）集中管理 System / Developer / 前后置指令模板，支持结构检查与导入导出。
- **扩展中心与微应用沙盒**：统一管理 **Skill**、**MCP 服务器**、**OpenAPI 连接** 与 **Plugin 2.0 插件**。第三方 JS 插件与微应用运行在独立的 `:plugin2` 隔离沙盒进程中（内置目标定位器、象棋对弈 AI、声动粒子、数析工作台、工程巡检通等微应用），绝不进入主 UI 进程。

### 5. 设备能力、免 Root Linux 与 Tailscale 组网
- **统一策略与审批引擎（PolicyEngine）**：所有本地工具、App 控制、插件调用与 A2A 入站共用统一权限门禁。在任何模式下均强制守护四条红线（真实资金支付、大规模不可逆销毁、未明示外部社交发信、敏感隐私外泄），超时或未决请求安全挂起至 **待批收件箱**。
- **免 Root Linux 与设备调试**：内置独立 ARM64 `PRoot + talloc + shmem + pty` Ubuntu 用户空间与终端控制台，内置纯 Go 编译的无依赖无线 ADB 客户端与隔离 `:accessibility` 无障碍进程，配合可控 Root / Shizuku 增强执行设备级自动化任务。
- **Tailscale 内置组网与 A2A 安全配对**：内置嵌入式 `tsnet` 网络引擎与本地浏览器 OAuth 登录回环适配，支持安全跨网配对与加密数据迁移导出。
- **运行统计与费用监控**：精细追踪每次运行的 Token 用量、缓存命中、时延耗时与预估费用，并支持兼容上游的余额刷新与可视化趋势图表。

### 6. 液态玻璃视觉引擎与主题工作室
- **双皮肤视觉架构**：提供 **清透液晶（Liquid Glass）** 与 **经典界面** 两种皮肤；液态玻璃支持 **全透晶玻（Clear）** 与 **磨砂玻璃（Frosted）**，结合实时 `LayerBackdrop` 与 AGSL 物理光学透镜边缘折射。
- **精细化实时外观定制**：支持 **界面与底色色差独立调节**（保持卡片和按钮纯净原色，仅调暗/调灰/调淡底层画布）、纯黑背景、主题强调色与自定义 HEX 拾色、聊天壁纸、桌宠与卡片/输入框独立圆角比例。
- **合法内置正版字体**：打包 OPPO Sans 4.0、HarmonyOS Sans 等免费商用授权字体随包附带许可声明，支持与系统字体自由切换与全局界面缩放实时预览。

---

## 真机界面展示

<table>
  <tr>
    <td align="center" width="25%">
      <img src="docs/Screenshots/01-home-chat.jpg" alt="主会话与粒子舞台" /><br />
      <sub><b>主会话工作台</b><br />动态粒子舞台与液态玻璃输入栏</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/02-meeting-room.jpg" alt="多智能体会议室" /><br />
      <sub><b>多智能体会议室</b><br />阶段进展、专家观点与阶段共识</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/03-settings-models.jpg" alt="设置中心与模型路由" /><br />
      <sub><b>设置 · 模型与扩展</b><br />云端路由、离线模型与语音设置</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/04-memory-learning.jpg" alt="记忆与自学习中心" /><br />
      <sub><b>记忆与自学习</b><br />分层记忆、关系图谱与本地知识库</sub>
    </td>
  </tr>
  <tr>
    <td align="center" width="25%">
      <img src="docs/Screenshots/05-prompt-injection.jpg" alt="指令注入" /><br />
      <sub><b>指令注入工作台</b><br />作用域模板与结构治理</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/06-extension-center.jpg" alt="扩展中心与微应用" /><br />
      <sub><b>扩展中心 · 微应用</b><br />隔离进程运行的原生插件与微应用</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/07-settings-system.jpg" alt="系统、安全与更新设置" /><br />
      <sub><b>安全与系统环境</b><br />权限审批、Linux、Tailscale 与更新</sub>
    </td>
    <td align="center" width="25%">
      <img src="docs/Screenshots/08-appearance-glass.jpg" alt="外观与主题工作室" /><br />
      <sub><b>外观与主题引擎</b><br />清透液晶、色差调节与实时预览</sub>
    </td>
  </tr>
</table>

---

## 工程模块结构

仓库采用多模块 Kotlin / Jetpack Compose 分层设计，核心边界由 Gradle `checkNexoArchitecture` 与身份门禁守护：

| 模块 | 职责划分 |
| --- | --- |
| `:app` | Android 入口、导航路由、设置与主界面、Room 仓库、系统服务宿主 |
| `:kernel-api` | 纯 Kotlin/JVM 核心契约（严禁引入 Android、Compose、Room 与 UI 依赖） |
| `:application-api` | 应用层设置模型、备份与通用状态契约 |
| `:agent-run` / `:agent-approval` / `:tool-permissions` | 任务运行循环、统一策略审批引擎、工具暴露与执行权限对齐 |
| `:agent-model` / `:agent-memory` / `:agent-voice` | 多上游模型与端侧推理适配、五层记忆与知识检索、语音与播报 |
| `:agent-android` / `:agent-browser` / `:plugin-runtime` / `:run-metrics` | 设备自动化、内置浏览器控制、QuickJS 沙盒运行时、统计与账单聚合 |
| `:ui-foundation` / `:ui-chat` / `:ui-metrics` / `:ui-plugins` / `:ui-providers` / `:ui-automation` / `:ui-terminal` / `:ui-capabilities` | 统一主题与控件底座、会话流渲染、运行统计图表、插件画布、模型配置、自动任务、终端控制台与扩展能力界面 |

---

## 从源码构建

### 构建环境要求
- **JDK**：25（推荐使用 Temurin 25）
- **Android SDK**：`compileSdk = 37` / `minSdk = 33` / `targetSdk = 37`
- **Python 3**（用于执行身份与品牌核验脚本，嵌入式 Go 原生组件构建脚本 `scripts/build_embedded_*.py` 会在需要时自动下载并校验固定版本 Go 工具链）

### 常用构建与验证命令

```powershell
# 运行身份校验、架构边界检查、单元测试并构建 Debug APK
python scripts/verify_nexo_identity.py
.\gradlew.bat --no-configuration-cache checkNexoBaseline :app:lintDebug :app:assembleDebug

# 构建高性能优化版（本地调试签名，或配置了 NEXO_RELEASE_* 时使用正式签名）
.\gradlew.bat --no-configuration-cache :app:assemblePerformance

# 构建并验证正式发布签名包（读取用户私有签名配置并产出 Nexo-v<versionName>.apk）
.\scripts\build-release.ps1
```

> 请勿在 Git 中提交任何签名密钥（`.jks` / `.keystore` / `signing.properties`）或明文 API 凭据。

---

## 许可与声明

- 主仓库源码按 **[PolyForm Noncommercial License 1.0.0](LICENSE)** 开源（个人学习、研究、实验及非商业用途免费授权）。
- 各独立随包开源第三方组件（Miuix、QuickJS/Operit 封装、PRoot/talloc/libandroid-shmem、IRIDIS/llama.cpp/MNN、sherpa-onnx、Conscrypt、Tailscale tsnet、OPPO Sans 4.0 / HarmonyOS Sans、JetBrains Mono 等）均各自保留原有开源/免费商用许可；详见 [来源与参考](docs/REFERENCES.md) 与 [第三方声明](docs/THIRD_PARTY_NOTICES.md)。
