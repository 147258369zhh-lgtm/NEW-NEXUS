# Nexo WorkBuddy 授权中转（待部署验收）

对应 WorkBuddy 官方 OpenAPI（`https://open.workbuddy.cn/docs/openapi`）的第三方应用授权码、刷新和云端任务接口。不把 WorkBuddy 做成 OpenAI 兼容模型，不复用其他客户端身份，不提取网页登录信息。

## 部署前提

1. 在 WorkBuddy 开放平台创建 Nexo 的第三方应用并取得批准，配置 `user.task.readable` 和 `user.task.invokable`。注册回调 `https://<你的域名>/oauth/callback`，必须与服务环境完全一致。
2. 用专用服务账号和仅该账号可访问的目录，在加密磁盘上存储 SQLite。配置 `WB_DB`、`WB_CLIENT_ID`、`WB_CLIENT_SECRET`、`WB_REDIRECT_URI`。密钥用服务器密钥管理器或受保护的环境注入，不写进源码、APK、部署日志或聊天。SQLite 存授权令牌，不要当普通备份上传。
3. 在反向代理后启动 `python -B relay.py`。仅监听回环端口（默认 `8764`）；代理承担公网 HTTPS、请求/连接并发限制及 `/v1/begin` 限流。关闭含完整 URI、查询串、Authorization 和请求体的日志，特别是 `/oauth/callback`。先做单实例验收；不要直接把开发 HTTP 服务暴露公网。
4. 用公开的中转 HTTPS 源构建 Nexo，例如 `-Pnexo.workBuddyBrokerOrigin=https://<你的域名>`，不传 `client_secret`。如为空，现有 WorkBuddy 页面仍显示未接入，不会打开一个假可用的连接。

## 端到端验收

- 进入喜鹊 → WorkBuddy，点浏览器登录；在官方授权页完成微信/QQ 登录和应用授权后返回应用。
- 回调由中转检查并在服务端换票；先读取一页云端任务确认接口权限，再发放与本次手机发起请求绑定的短流程会话凭据。APK 只保存中转凭据，不接触 WorkBuddy 应用密钥或 OAuth grant。
- 在 WorkBuddy 页面查看现有任务。经用户明确操作提交一条无外部副作用的验证任务，刷新状态并在 WorkBuddy 对照。失败不自动重发。当前 APK 只覆盖创建和刷新状态，**未实现 ACP 流式回复和会话产物取回**。
- 测试拒绝、错误/重放回调、过期、只读调用失败、断开及重新授权。

本地 `python -B -m unittest -v` 仅用替身验证换票、状态、会话领取、刷新和失败不发凭据。未注册应用，未配置公网中转，未用真实账号或真实云端任务验证。
