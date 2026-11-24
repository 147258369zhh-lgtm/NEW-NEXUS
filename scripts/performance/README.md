# Nexo 真机性能回归

使用相同的 Performance 构建类型、同一台手机、同一套会话数据、主题、屏幕刷新率及 ART 编译状态。不要混用 Debug 的耗时与 Performance 的结果。采集前先记下供电、温度及有无其他负载。原始系统 trace 仅留在本机，不上传；其中可能有进程和设备信息。

## 冷启动

仅测量新包 `io.github.zhh_lgtm.nexo`；旧包的 trace 不纳入对照。在空闲的测试机上打开 Nexo，停掉运行、会议、录音和下载。保持解锁、Nexo 在前台；脚本会原地冷启动 Nexo，不清除数据、不重置 ART、不操作其他应用。

```powershell
./scripts/performance/measure-nexo-startup.ps1 -Serial <adb-serial> -VersionCode <installed-code> `
    -OutputDirectory build/perf-samples -Trials 7 -Adb <adb.exe> -TraceProcessor <trace_processor_shell.exe>
```

记录每一轮的系统首帧、应用完整就绪信号，以及首页布局、会话索引等独立切片。脚本只纳入有且仅有一个 `cold` 启动且两项时间有效的样本，生成 CSV 及有效数量、中位数和 P95（最近秩）；少量样本的 P95 只作描述。完整就绪是应用通知，不是系统合成器的像素呈现时间；两个值不混用。若要比较测量切片，需使用相同的配置和相同的标签。也可离线解析已有 trace：

```powershell
trace_processor_shell query --format csv -f scripts/performance/nexo-startup.sql <sample.pftrace>
```

## 待补齐的真机对照场景

| 场景 | 固定变量 | 采样内容 |
|---|---|---|
| 会话长历史与流式 | 使用离线固定回放、固定消息数和正文，不依赖云端响应时间 | 首屏、回到尾部、加载更早、滚动帧超时、首段真正显示 |
| 附件／审批／设置 | 同一主题、同一页面和固定弹层动作 | 输入抬起至目标内容对应帧呈现；输入后的下一帧不能替代该指标 |
| 图片／音视频 | 相同图片尺寸、视频、播放路径和手势 | 热缓存重入、缩放解码次数与峰值内存、进度拖动、旋转恢复 |
| 会议、本地推理与语音 | 相同房间、模型、并发数、输出量及音频样本；用非充电条件对照温升 | 首 token、吞吐、TTS 首包、停止后驻留内存、同负载温升及帧时间 |
| 产物、统计、记忆、备份 | 相同构造数据、供应商响应和数量、相同设备储存环境 | 数据就绪耗时、写入/恢复的成功率、长操作在后台时的点按延迟 |

这些场景未接入自动跑分门禁；不要把启动脚本或 APK 内的 baseline profile 当成全套 Macrobenchmark。
