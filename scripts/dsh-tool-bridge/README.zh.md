# DSH 模型工具桥（首版）

桥运行在用户授权的 DSH 宿主，不在 Nexo 手机上的 UI 进程中运行 Node。首版只出口 `@liustack/modsearch@5.10.11` 的 `read_page`，通过原宿主的 `ctx.tools.execute` 执行。它不伪造 UI 手势，不接收任意工具名或远端会话 ID。`read_page` 可能由 ModSearch 把公开网址提交给其云抓取服务；请勿提交私有链接或带访问令牌的网址。

## 部署

1. 在可信 DSH 主机安装 ModSearch，并先确认它正常加载。首版宿主验证使用 `@deepseek-ai/dsh@0.2.2-rc.5` 的 Web profile，不是 DSH Go 自带老版本。
2. 让 DSH 用额外的 Cordis patch 加载本目录的 `index.mjs`。安装后的 ModSearch 可保留原有配置，不要重复加载。附加条目示例：

   ```yaml
   - insert:
       - id: nexo-tool-bridge
         name: '/absolute/path/to/index.mjs'
         config:
           port: 17342
   ```

3. 为服务进程设置随机、独立的 `NEXO_DSH_MCP_TOKEN`（至少 32 个 base64url 字符），不要用 DeepSeek Key 或 DSH UI 启动令牌。启动：`dsh --profile web --patch /absolute/path/to/nexo-tools.yml --no-open`。桥只监听 `127.0.0.1`，只为 `/mcp` 提供服务。手机通过用户配置的可信 HTTPS 反代或隧道接达 `/mcp`；不能把宿主的 `127.0.0.1` 当成手机上的地址。不应把 DSH 的其它路径一起公开。代理需转发授权头并传播断开。
4. 在 Nexo 的 DSH 主机页选「DSH 模型工具」，添加 MCP Streamable HTTP 连接，填写 HTTPS 地址和独立 Bearer 令牌，发现并启用「DSH · ModSearch 网页阅读」。不用在 DSH 面板内发起调用；在 Nexo 会话中，当所选模型支持工具时，可请求读取一个公开网页并继续分析。

主机端测试：`node --test scripts/dsh-tool-bridge/bridge.test.mjs`。可选客户端真实连通测试是 `DshBridgeClientSmokeTest`，仅在设置 `NEXO_TEST_DSH_ENDPOINT` 和 `NEXO_TEST_DSH_TOKEN` 时运行。默认不连接外部服务。

不是 DSH 市场的通用导入器。依赖会话、文件、副作用、密钥或后台作业的其它插件需要独立的权限和执行适配，不能通过把名字加入列表就开放。
