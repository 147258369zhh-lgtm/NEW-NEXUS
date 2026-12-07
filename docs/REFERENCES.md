# 项目来源、依赖与参考

[项目说明](PROJECT.md) · [第三方声明](THIRD_PARTY_NOTICES.md) · [项目许可证](../LICENSE)

## 上游工程

Nexo 从 Mangi-11 的 Eta Android 助手工程发展而来。早期工程记录的上游基线是 `16893be5af781d624a32357ed85ec15697658e64`。Eta 为 Android Agent 运行、会话、工具、记忆和终端等能力提供了基础。Nexo 在此基础上维护自己的包名、发行版本、运行模块与界面。[Mangi-11/Eta](https://github.com/Mangi-11/Eta)

## 运行时使用的组件

| 组件 | 在 Nexo 中的用途与来源 |
| --- | --- |
| AndroidX、Jetpack Compose、Room、WorkManager | 用于界面、持久化和后台任务。工程中的依赖版本由 Gradle 管理。[AndroidX](https://developer.android.com/jetpack/androidx) · [版本目录](../gradle/libs.versions.toml) |
| Miuix | Android 界面组件、偏好设置、导航和模糊效果。[Miuix](https://github.com/compose-miuix-ui/miuix) |
| QuickJS、Operit | JavaScript 插件使用 QuickJS。JNI 封装、Kotlin 运行时和兼容脚本改编自 Operit。QuickJS 使用 MIT 许可，上述封装按 LGPL-3.0 分发。[运行时 NOTICE、版本与许可](../plugin-runtime/NOTICE.md) · [Operit](https://github.com/AAswordman/Operit) |
| IRIDIS、llama.cpp、MNN | Android ARM64 本地推理使用 IRIDIS 提供的 JNI 契约和原生库，支持相应 GGUF 或 MNN 模型。[IRIDIS](https://github.com/WWRJ3321/IRIDIS) · [随包声明](../app/src/main/assets/licenses/IRIDIS-NOTICE.txt) |
| Magpie（喜鹊） | 构建脚本从固定上游版本编译面向 ARM64 的工作进程，并收集依赖声明。[yetone/magpie](https://github.com/yetone/magpie) · [MIT 许可](../native/embedded-magpie/LICENSE-MAGPIE) · [构建脚本](../scripts/build_embedded_magpie.py) |
| PRoot、talloc、libandroid-shmem | 为免 Root 终端环境提供原生组件，保留各自版权、许可和适用的源码分发义务。[第三方声明](THIRD_PARTY_NOTICES.md) |
| sherpa-onnx、OkHttp、Conscrypt | 分别用于语音、HTTP 网络访问和 TLS 等能力。[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx) · [OkHttp](https://github.com/square/okhttp) · [Conscrypt](https://github.com/google/conscrypt) |
| models.dev、KaTeX、Mermaid | 模型目录快照和消息中的公式、图表渲染。相关数据和静态资源随各自许可使用。[models.dev](https://models.dev/) · [KaTeX 许可](../app/src/main/assets/katex/LICENSE) · [Mermaid 许可](../app/src/main/assets/mermaid/LICENSE) |

表中列出架构相关的主要组件。无线调试配对、原生工具、字体和图标等其他来源与版权声明请查阅第三方清单，随包声明保存在各模块的资源目录中。[第三方声明](THIRD_PARTY_NOTICES.md) · [应用许可资源](../app/src/main/assets/licenses) · [插件许可资源](../plugin-runtime/src/main/assets/licenses)

## 工程与界面参考

- Pi Coding Agent 提供了运行循环、工具调用与会话记录方面的设计参考。[Pi](https://github.com/earendil-works/pi)
- 研究 Android 助手的任务界面、工具组织与终端体验时，项目参考了 OmniBot 和 Eta-por。[OmniBot](https://github.com/omnimind-ai/OmniBot) · [Eta-por](https://github.com/Oo0520/Eta-por)
- 经典主题参考了 ColorOS 的设置分组和卡片层次，液态玻璃主题参考了 Glasmio 展示的光学材质。对应项目是视觉参考，Nexo 的 Android 界面由自身 Compose 与 Miuix 代码实现。[suqi8/coui](https://github.com/suqi8/coui) · [NEORUAA/Glasmio](https://github.com/NEORUAA/Glasmio)

项目名称、商标和图标归各自权利人所有。引用上述项目仅用于说明代码来源、互操作或设计参考，不表示其维护者或品牌方赞助、认可 Nexo，或与其存在合作关系。
