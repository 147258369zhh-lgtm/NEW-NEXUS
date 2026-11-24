# 原生公式、会话分层与质量基线 · 2026-11-18

以 `仓库根目录` 的 Nexo `0.7.19` 工作树为基线（Git HEAD `0b414ea`，含此前已存在的未提交改动）。本轮实施的是已获同意的公式排版和两条内部链路整理。版本号、安装 ID `io.github.zhh_lgtm.nexus` 和 Room 表结构均未修改。

| 工作 | 实现 | 边界 |
| --- | --- | --- |
| 公式原生排版 | 参考 Eta `aaec95266c93911ef33791938b4904a20b568616`，使用 `ratex-android:0.1.16` 后台排版，Compose Canvas 绘制行内和块级 LaTeX。结果按公式和行内/块级模式缓存，主题切换时复用。处理中文紧邻、基线、超宽横滑和流式输出。失败回退原文，块级复制保留定界符。引擎入口限制公式长度、嵌套和绘制量。 | 保留 Nexo 的 Markdown 界面框架和公式卡片。AAR 的 ARM64 库和 16 KiB ELF 段对齐已检查；尚无 Android 上的 JNI 加载或渲染目视结果。 |
| 聊天持久化 | `application/conversation` 持有会话读写、写入窗口与基线、角色会话状态归并和分支事务数据。界面经应用层读写；保留界面现有调用类型的别名。 | 是 App 内分层，共用状态类型仍含 Compose 不可变注解与运行时类型。未声称整个会话已经迁出 App 模块。 |
| 本地模型生命周期 | 本地目录初始化、刷新、注册和测速保存复用应用服务；启动条件提炼为 `LocalModelLaunchPolicy`。GGUF、MNN、LiteRT-LM 取消启动并回收候选后，将对应模型的残留 `STARTING` 恢复为 `STOPPED`，不覆盖其他模型或已就绪状态。 | 未在用户手机加载面壁模型，无法从本次测试得出模型能运行或原闪退根因已解决的结论。 |
| 质量基线 | `checkNexoArchitecture` 检查应用、数据和相关运行时不反向导入界面，并对聊天、本地模型指定入口检查直接会话 DAO 操作和几类模型写入。App 单测每 50 个测试类回收 JVM，堆限制 2 GiB；对齐历史迁移夹具、备份版本、向量停止并发和原图导出测试。 | 应用门禁检查的是可见源码规则，覆盖范围有限。原图导出继续保留原始字节；测试验证格式错误的数据 URI 会被拒绝并清理目标文件。 |

## 验证证据

- 产品身份校验、Kotlin Debug 编译、`checkNexoArchitecture`、App 定向 277 项、`kernel-api` 10 项及 `application-api` 32 项通过，无失败和跳过。App 定向覆盖公式解析、占位显现和流式保护，会话加载、分支、备份和旧库夹具，以及模型启动、崩溃保护、资源回收和向量停止。
- 隔离最后一个会话测试夹具前，App 全量单测实际跑完共 4594 项：4395 通过、45 失败、154 跳过，无内存耗尽中止。44 项失败在本轮早期基线也出现，其中 38 项还可追溯到命名审计。剩余失败集中在上下文压缩、运行中的提问与审批、语音播放和既有界面测试等。全量质量门槛未通过。唯一新增的失败涉及分支事务用例中的 SQLite 锁竞争：分支用例使用普通 Application 隔离应用启动时的数据库预热，并在每次测试后关闭数据库。完成隔离后重跑全部 277 项定向用例，全部通过；未以此替代一轮新的全量结果。
- `lintDebug` 的基线尝试在 Kotlin FIR/UAST 分析出现工具内部错误；没有关闭相关检查，不能作为 Lint 通过的证据。
- ADB 本轮未发现设备。本机现有模拟器镜像未同时满足项目的最低 API 与 ARM64 配置。没有生成、安装或替换 APK，也没有执行 Git 写入。

在已经配置 Android SDK 和 JDK 25 的 PowerShell 中复现：

```powershell
python scripts/verify_nexo_identity.py
.\gradlew.bat checkNexoArchitecture :app:compileDebugKotlin
.\gradlew.bat checkNexoBaseline
```

精确的定向过滤清单在本工作树的 `build/nexo-quality/focused-test-classes.txt`。`focused-db-isolation.log`、`focused-db-isolation-summary.json`、`full-suite-final.log`、`full-suite-final-summary.json` 和 `baseline.log` 同目录留存。完整源码 ZIP 包含当前可用的源码、构建脚本和交接 Markdown，未包含缓存、签名材料或 APK；已按文件核对压缩包和清单。它不是 Git 提交，也未做新环境的独立重建验证。

下一次真机验收应覆盖：中文混排行内公式、分式/积分/矩阵、窄屏横滑、深浅主题、输出中途结束与原文复制；本地模型同一文件的首次加载、取消再启动和连续多轮推理。如果面壁模型仍失败，需要用其具体文件、格式、后端和启动日志区分文件兼容、运行时错误与系统终止。
