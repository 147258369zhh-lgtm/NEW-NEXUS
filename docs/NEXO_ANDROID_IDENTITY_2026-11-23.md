# Nexo 独立安装身份｜2026-11-23 验收记录

## 本版合同

- 显示名 **Nexo**；安装包名 `io.github.zhh_lgtm.nexo`；宿主实现命名空间 `io.github.mangi.nexo`。不是给旧包换桌面标签。
- 新写的备份（`.nexo-backup`）、逻辑导出、数据库、设置、工作流引用、插件回调、MCP 导出、Skill 目录和 A2A 配对等使用新身份。OAuth 新回调是 `nexo://capability-oauth/callback`；自行配置回调白名单的服务需登记新地址。
- 可与旧安装并存。不读取旧软件的私有目录，不代替用户卸载应用或搬运账号。经系统文件选择器选取的兼容逻辑 JSON 可导入；已知格式的旧完整归档仅能检查，不能覆盖当前应用。Android 权限和默认数字助理需在新安装中重新授权/选择。
- 源码中识别旧输入或隔离旧数据的常量仍有明确用途，例如旧备份头、旧回调字段和共享目录拒绝列表；不能把它们当作新输出，也不能为追求搜索结果为零删掉保护。真实第三方产品名、数学 `\eta`、历史交接记录、实际 GitHub 仓库地址保留。没有修改线上仓库。
- 正式发布的配置名称统一为 `NEXO_*`。本地已有签名文件可通过 `NEXO_SIGNING_PROPERTIES` 显式指定；CI 签名 Secrets 使用 `NEXO_RELEASE_` 前缀。没有移动或重建签名密钥，也没有发布正式版。

## 已验收的内容

| 项目 | 结果 |
| --- | --- |
| 源码身份门禁 | `python scripts/verify_nexo_identity.py` 通过；`python scripts/test_nexo_identity.py` 的 9 项测试通过。覆盖包名、组件/沙箱、标签、可浏览的 OAuth 回调和当前导出协议。 |
| Android 产物 | Gradle `checkNexoArchitecture`、`:app:assemblePerformance` 成功。解码最终 APK，默认、简中、繁中标签和启动 Activity 标签均为 `Nexo`。 |
| 与旧版的静态冲突核对 | 将本版与桌面 `20261123.1` APK 的 Manifest 比较：包名不同，4 个 Provider authority 及 2 个自定义权限名无交集。 |
| 产物残留抽查 | 扫描 APK 内条目名，未发现以独立单词或旧驼峰名称出现的旧品牌；DEX 未发现旧应用命名空间的类描述符。对于旧协议读入、数据隔离、外部地址和第三方符号，不声称二进制全文「零匹配」。两个自编译 JNI 库中未发现旧工作区绝对路径。 |
| 相关回归 | App 20 个测试类：155 通过、6 跳过、0 失败；内核 10、应用 API 32、工具权限 2 项均通过。6 项跳过与当前环境的符号链接有关。不是全量测试，也未做真机界面验收。 |
| 真机 | 本轮 `adb devices -l` 未列出设备；没有安装、卸载或清除任何手机上的数据。 |

## 交付

- APK：`Nexo-v0.7.21-smooth+20261123.2.apk`，ARM64，`versionCode=2026112302`；桌面副本已与构建产物核对。
- APK SHA-256：`8D90D9070FC18CB88B88EA806E98081CA03DC0B3C29B82538B933A5A30FC1D3C`
- `apksigner verify` 通过（v2，开发签名）；证书 SHA-256：`f28db5318e785a928d93cec570519767fb0662309749fc2afab08e37763e8ac4`。
