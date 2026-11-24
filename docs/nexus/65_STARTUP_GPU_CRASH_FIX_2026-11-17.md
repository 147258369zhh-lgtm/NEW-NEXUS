# Nexo 首页静置退出排查（2026-11-17）

## 真机根因

- 设备：OPPO PHY110，QTI SM8650；安装版本 `0.7.15-debug / 2026111708`，应用 ID `io.github.zhh_lgtm.nexus`。
- 原包于手机时间 23:17:21 启动，未进行页面操作；23:17:42 GPU 驱动终止进程，23:17:43 系统记录退出。
- 关键日志：`Adreno-GSL: <os_exit:1822>: Exiting the process io.github.zhh_lgtm.nexus from function cl_a7p_cmdbuf_mgr_submit_ibs and line 1141`。
- 本地模型启动日志停留在 `LLAMA_CPP / gpu / warmup-generate`，对应自动恢复的 `MiniCPM5-2B-Q4_K_M` GGUF。系统退出原因为 `REASON_SIGNALED / status=9 / exit_self_4302_10613`，不是 Java 异常。同期系统明确记录有足够内存，不能将这次退出归因于低内存回收。
- 旧保护仅识别 `REASON_CRASH_NATIVE`，漏掉驱动直接发送 SIGKILL 的退出，随后删除启动日志，导致每次打开都重新执行同一条不兼容的 GPU 路径。此真机证据指向本地模型后台预热，尚无证据将这次退出归因于界面改版。

## 修复范围

- 对已持久化 GPU 原生调用与同一进程退出记录进行关联，补充识别 `SIGNALED / SIGKILL`，沿已有后端策略回退 CPU。新记录保存进程 ID 与进程名，排除其他子进程和更早的退出；兼容旧日志。
- GPU 失败回退按模型 SHA、引擎与实际原生运行库版本保留，避免仅改变应用版本号或构建类型就重新进入已失败的 GPU 路径。实际原生库更换后可重新评估。
- 用户停止、覆盖更新、低内存及不相关进程退出不据此计为 GPU 原生失败；原有连续 CPU 原生崩溃阻断仍保留。
- 未修改产品界面设计，未修改本地模型的持久化选择、后端偏好、会话或账号数据。

## 验证状态

- 修复前已有首页渲染复现检查通过，说明短时模拟渲染不足以发现真机后台 GPU 驱动退出。
- 定向检查 19 项通过，0 失败、0 跳过：新增崩溃恢复 7 项，已有原生保护 4 项、原生参数策略 6 项、首页渲染 2 项。日志：`build/startup-crash-fix-tests.log`。
- `:app:assemblePerformance` 通过，已通过 ADB `install -r` 覆盖安装到原手机，应用仍显示为 Nexo，版本 `0.7.15-smooth / 2026111708`，非 debuggable。签名与原本地 Debug 包一致；未卸载或清除数据。APK 签名及 ZIP 16 KiB 对齐验证通过。
- 首轮 APK：`app/build/outputs/apk/performance/Nexus-v0.7.15-smooth.apk`，65,040,541 字节；SHA-256：`D980B7093B1E88BCE8B534F815E341A7D4D4E68CBE9C7FC5C038D21588D393E2`。构建日志：`build/startup-crash-fix-package.log`。同一路径现已由下述二轮优化包替换。
- 修复包冷启动 `am start -W` 为 335 ms，原 Debug 包复现时为 1164 ms；该指标为本次启动到 Activity 首次绘制的测量，不代表完整业务数据全部加载。修复包日志明确记录 `GGUF GPU previously terminated the native host; using CPU fallback`，证实旧日志恢复及跨构建版本回退已经在手机生效。
- 首轮修复包进程自 23:31:28 持续存在至至少 23:52:32，超过 21 分钟，包含首页静置、切页和用户实际操作，未再观察到退出。首页一次约 137 秒的独立静置采样仅绘制 3 帧、0 掉帧，没有持续空转重绘；用户反馈流畅度已改善很多。原包为 Debug，优化构建会同时去除调试开销；不能把构建类型变化的收益全归因于这次恢复逻辑修改。

## 第二轮性能检查与优化

- 按用户“再看看有没有提升”的要求，仅修改内部执行阶段，保持现有布局、外观、交互、动画参数及触觉反馈。
- `EtaUiFoundation.kt / etaPressScale`：去掉组合阶段按动画缩放值动态添加、移除图层的分支，缩放值只在 `graphicsLayer` 内读取，避免每个动画帧触发调用方重新组合。禁用按压反馈的分支与弹簧参数不变。
- `NexusGlassOverlays.kt / NexusFluidSegmentedTabs`：使用 lambda 形式的相对偏移，把滑块位置读取延后至放置阶段，避免每个动画帧重新组合和测量分段组件。仍以相同 dp 值取整为像素，保留 RTL 的相对放置与原弹簧参数。
- 侧栏原代码已保留组合、将拖动位移推迟至放置阶段，并在关闭时暂停活动动画；没有改为反复销毁、创建侧栏。
- 已有 `StartupCrashReproTest` 的 2 项首页、玻璃组件渲染检查再次通过，0 失败、0 跳过；`:app:assemblePerformance` 成功。日志：`build/performance-followup-build.log`。此前原生恢复的 17 项检查结果见上文，第二轮未修改原生恢复代码。
- 二轮包于 23:52:54 以 `install -r` 覆盖安装，版本仍为 `0.7.15-smooth / 2026111708`，包名、签名及应用数据延续；启动日志再次确认 CPU 回退生效。冷启动首次绘制 449 ms，不能据单次启动与首轮的 335 ms 推断性能变化。
- 最新 APK：`app/build/outputs/apk/performance/Nexus-v0.7.15-smooth.apk`，65,040,245 字节；SHA-256：`5214F64A9712B778AF4E0499AA1129E80D0317FF1A1DE73C2AAFB5DBD92B5CE5`。ARM64、非 debuggable；签名和 ZIP 16 KiB 对齐验证通过。证书仍为本机 Android Debug 开发证书，SHA-256 `f28db5318e785a928d93cec570519767fb0662309749fc2afab08e37763e8ac4`，并非正式发布证书。

### 真机采样与结论边界

在同一手机、同为 Performance 构建下，预热后执行相同的输入序列。数值为 Android `gfxinfo` 的本次短时采样，未控制系统后台负载、温度或频率，不能据此量化普遍提速。

| 操作 | 首轮包 | 二轮包 |
| --- | --- | --- |
| 侧栏开关 6 轮 | 913 帧，掉帧 13（1.42%），p50/p95/p99 为 9/14/27 ms | 918 帧，掉帧 16（1.74%），10/15/27 ms |
| 本地模型三标签循环 6 轮，共 18 次切换 | 1221 帧，掉帧 27（2.21%），8/13/40 ms | 1180 帧，掉帧 31（2.63%），8/15/44 ms |

- 两类操作均正常完成，无闪退。侧栏测试重启前后的聊天滚动位置有差异，因此更不能把它当作严格的性能对照。标签测试的数值也没有显示明确的整体帧率改善；目前能确认的是消除上述组合阶段的逐帧动画值读取，不能宣称二轮包显著提速或所有场景零卡顿。
- 二轮包进程自 23:52:54 持续至 23:59:14，超过 6 分钟，覆盖页面操作及首页静置，进程未重启，未发现该进程的崩溃日志。最后首页关闭侧栏后独立静置约 87 秒，`gfxinfo` 为 0 帧、0 掉帧，未出现持续重绘；无帧样本时系统输出的分位数无统计意义。采样文件：`nexo-perf-idle-after.txt`。
- 原始采样位于本会话可视化目录，文件为 `nexo-perf-sidebar-before.txt`、`nexo-perf-sidebar-after.txt`、`nexo-perf-tabs-before.txt`、`nexo-perf-tabs-after.txt`。原始采样未随源码发布。
