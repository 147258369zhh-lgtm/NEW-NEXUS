# Nexo · 中转站、运行统计与 DSH 工具首版 · 2026-11-21

## 构建

- APK：`app/build/outputs/apk/debug/Nexo-v0.7.21-debug+20261121.10.apk`。
- `2026112110`，Nexo / `io.github.zhh_lgtm.nexus`，ARM64。APK SHA-256 `512365768163C06B1E5FB3C18B43DFE87AA6B01F97612AB0375A89B5965CDFC3`，debug 签名证书 SHA-256 `f28db5318e785a928d93cec570519767fb0662309749fc2afab08e37763e8ac4`。
- `:app:assembleDebug` 成功；定向 8 类 Android/JVM 测试共 66 项通过、0 跳过；桥接 Node 测试 2 项通过。
- 交付时 ADB 无设备；未覆盖安装、未验证真机 UI、帧时间或温度。下次连接后按同包、同签名、版本码递增核对再 `adb install -r`。不卸载、不清数据、不改 Eta。

## 首版可用路径

1. **模型提供商 → 已配置的自定义兼容提供商**：模型拉取支持 `data[].id` 与 `models[].slug/id`，保留站点声明的模型属性。连接页点「中转站余额与用量」，用已存 Key 查 Sub2API `/v1/usage` 和 New API `/api/usage/token/` 兼容响应；仅 HTTPS 同源，不重定向、不装站方脚本、不后台轮询。站方实际扣款只在响应存在相应字段时展示，是 Key 的汇总，不是 Nexo 单条扣款。New API 保留站方额度单位。
2. **运行统计**：自定义兼容提供商缺已配置单价时，从本地缓存/随包 `models.dev` 找明确的参考价格。用运行前单价快照估算；未知/歧义不会猜价，旧运行不凭当前报价改写。总览展示有单价、来源为公开参考的覆盖情况；筛选到某个中转站可单独查看站方数据，不混入本地时间筛选。请求详情显示计费输入输出、上下文、缓存和单价来源。合并稀疏的累计用量回执后再按协议计算，防止同请求缓存回执晚到导致费用过高或 Anthropic 缓存口径被改写。
3. **能力中心 → DSH 主机 → DSH 模型工具**：通过 MCP 发现/启用实际导出的 `dsh_modsearch_read_page`，使用 Nexo 现有工具运行链。独立宿主按 `scripts/dsh-tool-bridge/README.zh.md` 配置。真实验证使用临时目录的 DSH `@deepseek-ai/dsh@0.2.2-rc.5` Web profile、`@liustack/modsearch@5.10.11` 的原插件：MCP 列表、Nexo `McpHttpClient` 和 `McpToolExecutor` 调用拿回公开网页的结构化证据；不是模拟点击或调用工具同名替身。未用个人 Key；未测试手机 UI 上由模型自动选择工具。超时/取消由协议测试覆盖。
4. **会话计划和目标**：进度卡与「运行与审批」弹出菜单使用不采样背景的实色；目标预算原实色编辑层保留。普通模式跳过工作流快照读和计划事件列表搜索。流式请求仅在首次文字到达时更新首字指标，同一请求的后续文本不重复触发统计快照发布。

后续：拿用户真实的中转站与 CC Switch 对照，补站型及实际分组单价/定制计费；基于验证过的宿主协议扩大 DSH 插件兼容范围；对话创建插件暂未实现。性能做真机同场景 A/B，不把单测当帧率。旧调研仍参见 `85_RELAY_DSH_AND_PERFORMANCE_RESEARCH_2026-11-21.md`。
