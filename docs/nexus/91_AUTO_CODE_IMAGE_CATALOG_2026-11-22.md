# Nexo：Auto-Code 图片模型目录修复 · 2026-11-22

- 远端实测：`https://vip.auto-code.net/v1/models` 持用户授权的凭据返回 HTTP 200、20 项。5 个 `gpt-image-*` 模型都不含输出模态；一次 `gpt-image-2` 的 `POST /v1/images/generations`（`n=1`）返回 HTTP 200、`data[0].b64_json`，解码得到 1,019,287 字节、带 PNG 文件头的图片。未做第二次计费验证，没有保留凭据或完整响应。
- 根因：自定义提供商的目录过滤以官方来源/域名识别图片模型。在无输出模态时，本来就不作为聊天模型的这 5 个 ID 被丢弃，无法进入默认生图候选。地址末尾的不换行空格不是此故障的根因。
- 修复：符合既有 HTTPS OpenAI Images 路由的 API Key 提供商，保留明确声明图片输出的模型，并仅在缺少输出模态时从已知 `gpt-image-*` / DALL·E ID 推断。图片输入不会成为图片输出，未知别名不会仅凭名称猜测。保留现有默认模型选择、凭据、UI 和计费重复提交保护，不绑定 Auto-Code 域名。
- 使用：已有提供商在「模型」页执行一次远端拉取并导入 `gpt-image-2`，再到「模型策略 → 图片模型 → 默认生图」选择它；会话继续使用可调用工具的聊天模型，不需要把生图模型当作聊天模型或另填一遍 Key。
- 回归：6 类、77 项定向单测通过；模拟 HTTP 链从目录拉取/导入到工具可用、通过同一凭据提交、产物回执及去重；架构、身份检查和 Debug 打包通过。未做手机会话内付费生图，也未验证该站改图或其余 4 个模型实际出图。
- 装机：PHY110，`io.github.zhh_lgtm.nexus`，同签名从 `2026112203` 升至 `2026112204`，首次安装时间不变。APK `app/build/outputs/apk/debug/Nexo-v0.7.21-debug+20261122.4.apk`，SHA-256 `1D8FEE39060B7DA3F2EC197F96F492FDD3ED34CC9B99E36CF6A952A7C74FFB1B`。
- 记录：`build/nexo-20261122.4-image-verify.log`、`build/nexo-20261122.4-image-device.log`。
