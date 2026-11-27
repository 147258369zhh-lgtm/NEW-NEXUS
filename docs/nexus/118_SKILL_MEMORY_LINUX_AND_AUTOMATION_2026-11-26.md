# Nexo 开发版 0.7.23-debug+20261126.09｜2026-11-26

## 基线与交付

- 完整工作树：`F:\NEXO\NEXO_WORK_20261125`；未修改备份树或 Eta、未推 GitHub。
- APK：`F:\NEXO\NEXO_WORK_20261125\app\build\outputs\apk\debug\Nexo-v0.7.23-debug+20261126.09.apk`。SHA-256 `D25C32234756B9E2654FD6CCB2CC5B03C461368EBAA5F802D6EE159A4A54CD12`。
- OPPO PHY110（ARM64）：`io.github.zhh_lgtm.nexo`，签名匹配，16 KiB 对齐通过，版本码 `2026112609`，原位安装并冷启动成功；首次安装时间保留为 `2026-11-23 16:42:23`。没有清数据。
- `checkNexoArchitecture`、`:app:assembleDebug` 和定向 `:app:testDebugUnitTest` 通过。240 项中 213 通过、27 个需要 POSIX 宿主的集成项跳过，0 失败。日志 `pass-09-final.log`，已验证测试选择器记录在 `build/pass-07-selectors.txt`（最终另外加 AlpineEnvironmentInstallerTest 和 TerminalExecutionContextTest）。

## 已改

- Skill 工坊：正文旁翻译和同页编辑；导出收进三点菜单。检测英文后自动尝试端侧中文投影，首次下载优先 Wi-Fi；点击翻译或重试可用配置模型。原文、代码块、编辑及导出数据不被译文覆盖。在线查找打开即按启用的来源加载。
- 分层记忆：每层先展示全量 Markdown，横滑或点标签到逐条正文的精炼笔记卡；阅读无需弹窗。完整查询不受记忆活动流条数限制。不改自动写入和分层、审批逻辑，不恢复旧 MEMORY.md。
- Linux：下载进度限频，批量刷新状态，包维护统一为「更新／修复」。Rust 先编译运行 C 验证本地链接器；仅缺依赖才走包管理器；独立安装和 Rust 编译运行验证通过才提交快捷命令。APK 分析复用健康 Java 或装 headless JRE，JADX 1.5.7 / Apktool 3.0.3 / smali 3.0.10，验证启动器后才提交。Frida Debian 客户端由 Android 下载并校验 PyPI wheel，来宾离线安装，不要求 guest DNS 或 ensurepip，本版不包含 Android 侧服务或进程注入功能。
- 定时任务：回收过期或无租约的 RUNNING，复核迟到回调、持久化回执和远端 A2A 截止；保持运行 ID 幂等，不重复执行已完成任务。长锁屏／休眠未重新做真机定时验证。

## 实机证据与剩余边界

- Rust 与 Frida **已走应用安装并写入真实工具目录**：Rust 1.100.0 / Cargo 1.100.0；使用已安装的 `rustc` 再编译运行探针成功。Frida 17.27.5 使用普通来宾账号可执行 `--version`；Android 下载、来宾离线加载和正式目录探针成功。测试 scratch 已清；原有安装目录和用户文件保留。
- 已在同一台手机的 Debian 来宾用启动前的 Java 选择路径和校验过的 APK 工具实际反编译、解码试验 APK；但没有在应用正式快捷命令目录找到 APK 工具或就绪标记。仍须在解锁后走应用入口完成 APK 分析下载安装一轮；未验 AAPT2 回编译、PRoot、Alpine 或 x86-64。实机日志在 `build/nexo-qa/`。
- 翻译的真实配置模型、端侧首次下载、在线 Skill 源和下载动效观感未完整真机走查。
- 连接器保留 185 项目录/图标，不代表 185 项可用。OAuth 元数据发现、PKCE、回调、工具发现分离已接入。腾讯会议登记端对 Nexo 客户端和回调返回 `invalid_client_metadata`；须服务方批准，不能复用 Eta 身份。Outlook 设备码需有效 Client ID，115/123、微信和手机号授权、Playwright 浏览器，以及逐项实际 MCP 调用仍有验收缺口。
