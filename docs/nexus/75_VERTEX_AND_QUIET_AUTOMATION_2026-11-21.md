# Vertex AI 与每任务静默运行 · 2026-11-21

工作区 `仓库根目录`。续接 [Eta 更新、生图与旧名清理](74_ETA_IMAGE_AND_COMPATIBILITY_2026-11-21.md)，完成该轮明确列出的 Vertex 接入与自动任务静默两项；同一 Eta 对照基线 `aec537db6e61429499597d1da79c6cb96da62240`，不是重新全量同步上游。未改 Eta、未执行 Git 写操作，Nexo Android 安装身份和旧数据兼容项保持原样。

## Vertex AI

- 在原有「模型服务商 → Gemini → 连接」选择 Google AI Studio、Vertex AI 标准项目或 Vertex AI Express。标准项目填项目 ID、地区（空值默认为 `global`）与适用的 Google Cloud API Key；Express 只填对应 Key。切换路线清空当前编辑的 Key，保存后不会把前一条路线的凭据带到另一条。旧配置仍走 AI Studio。保留产品原有布局和风格。
- 标准/Express 只允许 Google 对应的官方 HTTPS 端点，不跟随重定向，不把 Key 放在 URL，也不带用户自定义请求头或请求体。用现有预设或手动填写实际可用的模型 ID；Vertex 暂不自动拉取目录。连接测试使用已启用的文本模型，不发出本地工具调用。
- 对话通过 `streamGenerateContent` 提供文本与完整函数调用。同一轮保留原生 `thoughtSignature` 和服务端调用 ID，下一次请求关联工具结果；函数仍经 Nexo 工具目录和授权执行。断流、未完成、无所需签名或参数分片不会执行工具。尚未实现 `partialArgs` 增量拼接或工具结果原生图片部件。不把厂商签名持久化到会话正文；历史作为文本保留。
- 生图/改图通过 Vertex `generateContent`，沿用现有工具、已授权引用图、付费防重台账与聊天图片成果。Vertex 的图片调用不使用 AI Studio Interactions；现有其他供应商路线不变。支持范围取决于账号、地区、模型、配额和实际尺寸。没有实现 ADC/OAuth/服务账号登录，也未验证当前账号的远程可用性。
- 使用既有 `endpoint_mode` 和 `base_url` 保存模式/项目/地区，未新增 Room schema；跨进程字段和备份记录已做往返测试。旧版 Nexo 没有 Vertex 客户端，不能用 Vertex 配置调用模型。

## 每任务静默

- 「自动任务 → 编辑任务 → 运行提示 → 静默运行」。逐任务设置，旧任务及新任务默认关闭；开关不改变计划、任务内容、运行结果、手动提醒或审批。普通任务与静默任务并发时，普通进度仍可见。
- 静默隐藏日常运行进度、悬浮胶囊和 Android Live Update 提升；保留通用前台通知和停止按钮。需接管实际 GUI 时，通用通知可暂停/继续；虚拟屏、用户已暂停、无障碍等待或通知不可见时保留必要的悬浮控制。终态卡、任务历史里的结果与失败、明确工作流通知及审批通道不受静默影响。
- 本地计划任务、工作流 Agent 步骤和计划会议参与者传递该标记。自动任务本机恢复按其任务配置运行；用户从会议界面主动续接使用原有前台行为。远端 A2A 对端的通知不由本机控制。模型工具不能自行开启静默或改变已保存的用户选项，进程外调用者也不能通过运行字段隐藏进度。

## 验证范围

使用本地 HTTP fixture、单元测试和 Robolectric 验证；不调用付费服务、不打 APK、不运行全量测试、未做 Android/ColorOS 真机覆盖安装及样式验收。真机下一步：分别验证标准/Express 已授权模型的连接、一次工具回传、一张图，以及交错运行两个定时任务时的胶囊、停止/接管与审批。

最终定向回归：21 个测试类、262 项，0 失败、0 跳过。通过 `checkNexoArchitecture` 与 `python scripts/verify_nexo_identity.py`。覆盖官方端点与凭据隔离、工具签名回传、断流拒绝执行、用量和输出上限、Vertex 生图成果、服务商及备份记录往返、任务静默保存与跨进程、并发可见性、前台通知控制和既有审批。旧审批用例改用可审批的操作验证调用归属，新增用例确认 Agent 不能发起自行提权，静默任务的真实审批仍送达。


## 手机安装准备

2026-11-21：按安装请求将 `versionCode` 提至 `2026112101`，通过 `:app:assembleDebug`。已检查 APK 的 Nexo 显示名、`io.github.zhh_lgtm.nexus` 包名、ARM64 ABI、最低 API 33 和 Debug 签名。

- APK：`app/build/outputs/apk/debug/Nexo-v0.7.21-debug+20261121.1.apk`
- APK SHA-256：`7c4f73f20925f9423361f1a6ae5885a42c4529f8bd40e88a1481ef42ab136c11`
- 签名证书 SHA-256：`f28db5318e785a928d93cec570519767fb0662309749fc2afab08e37763e8ac4`
- ADB 未发现可用设备，未安装、未启动。连接后先核对手机的 ABI、API、已有版本和签名；匹配后原地更新，不卸载、不清数据、不覆盖 Eta。
