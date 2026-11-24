# Nexo 产品与源码命名统一

日期：2026-11-18。用户要求产品名固定为 `Nexo`，代码中能安全修改的标识也统一。当前工作目录 `仓库根目录`。本轮未进行 Git 写操作、上传、卸载、清数据或手机操作。

## 修改范围

- 应用自有实现包迁至 `io.github.mangi.nexo`；内核与应用 API 迁至 `io.github.zhh_lgtm.nexo`。对应主源码、测试、类、函数、常量、文件名、引用与混淆规则同步更新。
- 产品展示、资源文本、`NexoApp`、`NexoDatabase`、备份类、设计组件、语音助手类与源码目录统一。Android 资源的内部名称也更新，实际界面布局和材质未随命名顺带改动。
- Gradle 根工程名、namespace、`checkNexoArchitecture` / `checkNexoBaseline`、维护脚本与 CI APK 产物模式统一；新输出为 `Nexo-v<version>.apk`。
- `NEXO_RELEASE_*`、`nexo.buildMetadata` 为新配置名，原 `NEXUS_RELEASE_*` 和 `nexus.buildMetadata` 保留读取后备。签名脚本支持新路径和旧签名配置后备，不移动密钥。
- 插件宿主自有 CMake 工程/静态目标改名；QuickJS、WAMR 和 Iris 等第三方 ABI、版权与上游仓库名称保持原义。
- PTY C 源码、内置可执行文件与源码分发包改为 `nexo_pty.c`、`libnexo_pty.so`、`nexo-native-build.tgz`，运行时路径同步。ARM64 PTY 重新编译、检查 ELF LOAD 的 16 KiB 对齐。
- 内置插件 SDK 资产文件改为 `nexo-package-sdk.js`；宿主读取与验证脚本同步。插件公开 JS ABI 保持兼容。
- 新导出文件、自动备份前缀、临时文件和线程名采用 Nexo/nexo。备份清理同时识别 Nexo、NEXA、Nexus 三代本产品前缀，继续排除另一独立产品 Eta 的文件。
- 原有显示为 Nexus 的默认唤醒词现在为 Nexo；用户显式保存的自定义唤醒词未被覆盖。实际来自旧 Eta 的迁移备份仍正确标识为 Eta。

## 必须保留的兼容名称

这些名字有实际用户状态或外部接口含义，不能靠全局替换抹掉：

| 兼容区域 | 本轮处理及原因 |
| --- | --- |
| 已安装 applicationId `io.github.zhh_lgtm.nexus` | 保留。升级仍是原应用，避免产生新安装、丢失原数据入口与系统授权。展示名已为 Nexo。 |
| 24 个原 Android 组件全名 | 保留少量 `io.github.mangi.eta...` 适配壳，继承 Nexo 实现。系统保存的默认助手、无障碍、通知监听、桌面小组件、快捷方式与 PendingIntent 不因源码改名失效。内部启动目标也使用这些注册地址。 |
| 已排队 WorkManager 类名 | 新 `NexoWorkerFactory` 显式接续 11 个旧类名，保留原请求 ID 与参数。当前名字继续通过正常工厂创建。 |
| 序列化导航路由 | 显式固定旧 `SerialName`，旧导航状态可恢复，新源码包名不改变保存格式。 |
| 数据库、偏好键、历史目录、备份容器 | 继续读取既有 `eta.db`、`eta_*.db`、历史 NEXA/nexa 目录和 `eta-backup`。新建空目录冒充迁移会让旧内容“消失”；本轮没有这样做。 |
| 权限、ContentProvider、OAuth、Binder 与工具协议 | 保留原已使用身份，例如 `nexus` OAuth 回调、自定义权限、provider authority、`eta_control`、外部插件 JS 字段等。它们是兼容接口，后续改名需双向别名/迁移设计。 |
| GitHub 地址、历史文档路径、上游 Eta | 仓库 URL、历史记录与第三方名称保留事实；没有重写旧历史或修改远端仓库。 |

`Music/NEXA Voice/` 的 FileProvider 旧音频分享入口仍保留，避免历史 URI 失效。终端已运行后台任务的 owner/environment 标识与已有 profile 路径继续保留；仅新脚本里的局部变量、临时输出和内部实现名字改名。最终核对重构前本机快照，恢复并锁定 `eta_linux_resources` 偏好文件与 `eta_background_commands` 通知渠道：用户已保存的资源限制、通知声音/重要性等选择继续生效。新增旧资源设置读写测试，并扩展通知测试验证既有渠道的重要性没有被重置。

原工作区（含已有用户/Gemini 改动）在重构前有本机备份 `build/nexo-rename-originals-20261118.zip`。它不是 Git 基线；不要从 Git 整文件还原而丢掉已有改动。`build/nexo-audit/` 含私有诊断数据库，只能留本机。

## 验证结果与边界

1. `verify_nexo_identity.py` 通过：Nexo 展示/输出/namespace、24 个组件地址与适配壳、WorkerFactory 接入、Xposed 源入口；原安装身份与回调不变。
2. `checkNexoArchitecture` 通过。原运行时直接导入 UI 主题会触发该检查，改为应用安装 `RuntimeThemeHost` 渲染回调，保持同一主题参数，不改变外观。
3. 主源码与所有测试源码编译通过；Performance 完整编译、CMake 与 R8 打包通过。
4. 核心定向 269 项：264 通过、5 项因 Windows 文件链接能力限制跳过、0 失败。覆盖旧 worker 接续、旧导航、系统助手地址、Room 迁移、完整备份、笔记迁移/保存/附件、本地模型防崩溃与请求策略、记忆目录统计等。
5. 后续终端/备份定向 64 项：22 通过、42 项因 Windows 没有 POSIX 测试主机而跳过、0 失败；这些跳过不能当真机通过。与上批去重，加入内核 10、应用 API 32 项及最终终端存储/通知兼容 2 项，合计 **322 项通过、47 项跳过、0 失败，53 个测试类**。其中 LinuxRunHostTest 只新增并执行了旧设置读写用例，不宣称该类其余用例在本轮全部通过。
6. 对照旧 0.7.17 生成代码核对 10 个 Room 数据库，identity hash 全部一致。源码命名没有改变数据库结构，未提高数据库版本、删除数据或重建空库。
7. 插件 JavaScript SDK 检查通过；这是 SDK 宿主合同验证，不等于所有插件真机运行通过。
8. 曾额外运行全量测试：4510 项已执行时报告 61 失败、155 跳过，之后测试 JVM 内存不足并陷入重复异常，终止该测试进程。未把这次报告当成通过；其中一个名称相关的旧组件期望与第一版记事本旧可访问标签已修正并在定向测试通过。其余包括上下文压缩、审批/等待、历史测试迁移夹具、界面既有断言等，不在此宣称由命名引入或已经解决。完整报告保存在本机 `build/nexo-audit/full-suite-rename/` 与 `full-suite-failures.json`，未来需要单独分组核查；不能声称全仓库测试全绿。

测试证据：`build/nexo-compile.log`、`nexo-focused-tests.log`、`nexo-terminal-tests.log`、`nexo-compatibility-tests.log`、`nexo-package.log`，以及 `build/nexo-audit/verified-test-summary.json`、`compatibility-reports/`、`terminal-identity-compatibility.json`、`room-schema-rename-check.json`、`apk-identity-0718.json`。未进行重构后手机覆盖安装或长期运行验证；用户正在自行测试 0.7.17，未打断使用。

## 交付包

- APK：`app/build/outputs/apk/performance/Nexo-v0.7.18-smooth.apk`。
- 版本 `0.7.18-smooth / 2026111803`，65,124,162 字节，ARM64，非 debuggable。
- SHA-256：`fbdbde1ee6513a3ec88dc6cc5e6781df9657e352860f58262c274696cdda1691`。
- Android Debug 证书 SHA-256：`f28db5318e785a928d93cec570519767fb0662309749fc2afab08e37763e8ac4`，与已安装开发包一致；不是正式发布证书。APK 验签通过，ZIP 与新 PTY ELF 16 KiB 对齐通过。
- 最终 APK 包身份、三个语言标签、24 个稳定系统组件、R8 处理后 Xposed 入口与重命名资产均核对通过。

此包包含第一版记事本及源码命名统一，**不包含** [70_第二版语音优先 UI](70_NOTEBOOK_VOICE_FIRST_DESIGN_2026-11-18.md)。第二版目前仅提供可审阅设计。
