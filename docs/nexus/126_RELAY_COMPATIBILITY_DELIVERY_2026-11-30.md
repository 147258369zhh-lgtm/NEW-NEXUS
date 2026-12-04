# Nexo 中转兼容交付记录 · 2026-11-30

本次只调整模型请求层，保持现有会话界面、服务商配置、凭据、工具清单和模型顺序。选中的模型正常返回时，走原有路径。没有调用真实收费接口。

| 情况 | 处理 |
| --- | --- |
| HTTP 200，协议确认正常结束，但没有正文、思考、工具、媒体、其他业务输出或拒绝 | 为用户自建服务商的 `claude-opus-5-5` 在 Messages / Responses 会话中最多再发送一次。只允许在首个实际 HTTP 尝试后触发；已开始输出、已启动托管工具、已发生协议重试或预算不允许时，不重发。 |
| 明确的 `refusal` 或 `content_filter` | 保留为内容拒绝。Responses 的终态嵌套拒绝及仅出现在 SSE 中的拒绝也会识别；不会为此重试或切模型。 |
| Messages 的旧式 thinking 遇到特定 HTTP 400 | 只有该模型的结构化报错明确要求 `thinking.type=adaptive` 与 `output_config.effort` 时才改写并再试一次。保留有效 effort 与其他请求参数。 |
| 临时 HTTP 429 | Chat Completions、Responses 和 Messages 读取 `Retry-After`；有效秒数或 HTTP 日期不早于服务端指定时间重试。超过 60 秒时本次停止自动重试；无有效提示时沿用退避。等待可取消。永久额度和计费错误不重试。 |

每次请求仍通过现有预算层预留、计入用量并结算。测试使用离线构造和本地回环服务。中转项目的 CASA Gemini 专有协议处理没有并入。不会修改 Cloudflare 请求标识，也不会自动减少工具或修改模型顺序。

交付用源目录：`F:\NEXO\NEXO_RELAY_BUILD_20261130`。主工作目录保留原有未完的 LiteRT 聊天进程迁移；其当前中间态无法编译。这次安装包使用隔离副本，恢复 LiteRT 聊天迁移前的运行路径并保留流式增量和首 token 计时修正。MNN 和 Embedding 的独立进程保留；没有把构建副本的 LiteRT 文件和版本配置写回主工作目录。

验收：`checkNexoArchitecture` 通过；六组共 50 项定向单测通过，失败、错误和跳过均为 0；`:app:assemblePerformance` 成功。用例覆盖原样发送一次、空回复再失败时停止、取消、输出与工具保护、每次独立预算预留和结算、Responses 拒绝及格式异常、Adaptive 参数改写和 429 等待规则。构建日志为 `F:\NEXO\NEXO_RELAY_BUILD_20261130\relay-final.log`；APK 验证记录为 `F:\NEXO\NEXO_RELAY_BUILD_20261130\relay-apk-verification.txt`。

- 桌面 APK：`C:\Users\29136\Desktop\Nexo-v0.7.23-smooth+20261130.relay.1.apk`（109123524 字节）。
- 包名 `io.github.zhh_lgtm.nexo`；版本码 `2026113001`；ARM64；非调试构建；16 KiB 对齐通过。
- APK SHA-256：`778936FBB4E148A95F6B7507311B2EDE41724C0B5D9A8F663C5FE7FDEA0E1892`。
- APK v2 签名验证通过，与 `.runtime.28` 本地性能版证书一致；版本码高于该版的 `2026112926`。打包时 ADB 未发现手机，因此未实机安装或测试真实中转。

此前已落地的“检测文本模型（可能计费）”入口随包保留。源码筛选的是启用的远程对话模型，并在服务商模型列表和会话模型选择中读取同一状态；不覆盖本地或非对话模型。真实账号验证和其他待办仍独立验收。
