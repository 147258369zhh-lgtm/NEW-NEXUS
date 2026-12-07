# Nexo 内置 Magpie

Nexo 发行构建会从固定上游编译真正的 Magpie 网关。Android ARM64 worker 和依赖许可随 APK 分发；不要求 Termux、不连接外置 Magpie、不安装其它应用。API Key 提供商可选择「内置喜鹊 · 对话 API」。配置的 `/models` 目录请求仍由 Nexo 发给原 HTTPS 服务；聊天请求经内置 `gateway.New().Handler()` 转发，上层仍用 Nexo 的提供商／模型身份。

## 构建

- 上游：`yetone/magpie` `v0.1.5803`，归档 SHA-256 `5874C58A4C9AA2D525059A821A95926218FA7C6BC5F68F2C3BED37ABED11A385`。Go 工具链固定为 `1.26.8`，依赖由上游 `go.sum` 校验。
- `:app:buildEmbeddedMagpie` 调用 `scripts/build_embedded_magpie.py`，把入口及最小桥接代码应用到已校验的上游快照。Gradle 把 worker 放入 `lib/arm64-v8a/libnexo_magpie_exec.so`，许可和 notices 放入 `assets/licenses/embedded-magpie/`。`.so` 是为了沿用 Android 原生库打包，实为独立 ARM64 PIE，不通过 JNI 执行。
- 首次构建需取得固定源码、编译器和 Go 模块；可设置 `NEXO_MAGPIE_GO` 指向已验证的工具链，`NEXO_MAGPIE_BUILD_CACHE` 指向缓存。Gradle 的 `--offline` 不约束 Go 下载行为。
- 独立开发验证可在仓库根目录运行：

```powershell
.\scripts\build-embedded-magpie.ps1 -Go <go.exe绝对路径> `
  -WorkDirectory <独立源码与缓存目录> `
  -OutputDirectory <独立jniLibs生成目录> -HostTest
```

## 执行范围

- 每个活动模型请求启动短生命周期 worker，有并发上限；取消、退出和握手失败回收进程。stdin 匿名管道传启动参数和凭据，不把 Key 写到命令行、环境变量或配置文件。随机回环端口需独立凭据，只开放握手、目录和聊天；回环不等同于 OS 沙箱。
- 私有工作目录，未启用桌面发现、插件管理、OAuth、内核用量落盘或桌面遥测。Android 系统 DNS 解析上游地址，worker 固定 HTTPS 目标并拒绝重定向，不把回环凭据传给上游。仅支持已授权的 OpenAI 兼容聊天 API Key 接入，不支持自定义请求头／额外请求体。
- 此模式不是 WorkBuddy 订阅登录。上游固定版本列出 WorkBuddy 社区插件；Nexo 不加载该插件，不取其他应用私有凭据，未证明可用第三方帐号积分。本模式的适用范围不得被描述为支持订阅额度。

## 验证

主机回归覆盖真实网关的目录、普通和流式对话、上游用量、取消、入口凭据与模型限制、子进程握手和父管道关闭后退出，以及守护进程控制接口、中国区预设与 7 个 CN 账号桥接测试。Android ARM64 交叉编译检查已确认 worker `71,041,320` 字节（压缩约 `27,080,022` 字节），四个 `PT_LOAD` 段均 `0x10000` 对齐（满足 16KiB 页面对齐要求），依赖 notices 与上游许可随构建生成（守护进程模式已接入上游 `internal/androiddns` 以兼容 Android `netd` 解析）。没有真机启动或真实供应商账号验收；完整交接与剩余测试见 `docs/MODEL_SERVICES_INTEGRATION_2026-11-24.md`。
