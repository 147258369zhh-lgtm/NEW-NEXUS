# Nexo 真机交互与 10 分钟温升：采样手册

这里的工具不安装 APK，不改系统设置，不注入输入，不发送消息，不录屏，不读 App 私有目录。操作由测试员在**隔离账号／专用测试机、合成数据**上完成；没有合成夹具、离线生成回放或可安全停止的测试实例就跳过对应场景。原有 `measure-nexo-startup.ps1` 仍单独用于纯冷启动。这里不需要改 App 或构建。系统 trace 可能包含设备活动和进程信息，样本、视频和报告只保存在本机仓库外，不提交、不上传。

## 固定场景：每个 20 秒窗口只做一项

| `--scenario` | 开始前的夹具、READY 后的操作 | 可选外摄证据：从哪一帧到哪一帧 |
|---|---|---|
| `cold-typing` | 在隔离用户上预置空白输入页；确认无任务，手工停止测试实例，留在启动器。READY 后点图标，点输入框，用固定 IME 打一个固定字符，不按发送。冷状态指进程不在，不清缓存、不删数据。 | 指尖抬离该字符键 → **编辑框**首次出现该字符；不算按键气泡。另报系统冷启动首显，不把两段相加。 |
| `long-chat` | 打开固定条数、相同正文长度和列表位置的只读长会话；按固定方向、距离和节奏滚动到约定段落。 | 约定手势的首次触屏 → 约定消息标识首次可见。提前可见则无效。 |
| `paging-generating` | 预置正在**离线回放**同一输出的合成会话，固定回放速率、输出量及开始位置。READY 后在指定回放阶段执行同一次翻页，不启动真实请求。 | 翻页首次触屏 → 目标页约定文本首次可见；背景流式更新不算。 |
| `meeting-return` | 打开固定合成会议详情，房间不在运行，不录音、不连接在线会议。READY 后按一次固定返回控件回到约定列表。 | 指尖抬离返回控件 → 上级页约定房间行首次可见，而不是转场第一帧。 |

每次只选一个场景。在本地实验记录中给固定协议命名（`--protocol`），写明夹具版本、模型/回放、输入法、起止状态、节奏、主题、屏幕方向、分辨率和**实际刷新率**。同一次对照复用这份协议，不能通过改标签把不同负载说成相同。设备解锁、单窗口、勿扰；不要在真实草稿、真实会话或工作资料上测试。场景不成立或被打断时不要回答 YES。

## 采样与离线解析（PowerShell）

需要 Python 3.10+；指定已授权 ADB 序列号、已安装**非 debuggable** Nexo `io.github.zhh_lgtm.nexo` 的真实 versionCode。两版使用相同构建类型、ART 状态。使用带 FrameTimeline 的 Android 12+；解析示例 CLI 已用 `trace_processor_shell` v59.1 校验。启动时缺少系统数据源、OEM 裁剪输入跟踪或解析器缺列，都不能拿主机耗时补数。

```powershell
# 从仓库根目录执行
$tool = '.\scripts\performance\nexo_interaction.py'
$tp = (Resolve-Path '.\build\trace_processor_shell.exe').Path   # 或指定自己的 exe
adb devices -l
$serial = Read-Host '已授权测试设备的序列号'
$build = [int](Read-Host '已安装的 versionCode')
$root = Join-Path $env:USERPROFILE 'nexo-perf-local'
$case = 'long-chat'                  # 或表中另三项之一
$protocol = 'chat-fixture-v1'        # 本机已写下的、与所选场景对应的协议
$trial = Join-Path $root 'long-chat-A01'   # 每一轮必须是不存在的新目录
python -B $tool record --serial $serial --version $build --scenario $case --protocol $protocol --synthetic-fixture --out $trial
python -B $tool analyze $trial --tp $tp   # 此步不需要手机
```

`record` 等待 Perfetto 就绪后提示 READY，录 20 秒，待进程结束再拉取 `interaction.pftrace`。成功操作后输入 `YES` 确认本轮。`--adb` 可指定 adb.exe。`run.json` 记录协议、设备/系统/安装版本、显示设置和确认状态。`analyze` 输出 `interaction-report.json`；可用时还写 `input-events.json`（空列表也可能是正确结果）。不要跨设备、场景或测量口径混合样本。

- **帧窗口**：统计目标主进程整段窗口的实际 SurfaceFrame，按 `(upid, surface_frame_token)` 合并层；标出有 dropped layer / App Deadline Missed 的 token 数。`p95_surface_ns` 仅对完整、无丢弃的 token 取各层最大切片时长后算最近秩 P95，至少 30 个。它不是屏幕帧间隔或输入延迟；有掉帧也不表示一定是应用 CPU 慢。冷启打字还要求 trace 中恰有一次目标包 cold startup。
- **输入代理**：仅纳入 `android_input_events` 归属 Nexo 的非推测关联，按同一进程的 frame id → SurfaceFrame → 唯一 DisplayFrame，取 SF 实际切片终点减 InputReader `read_time`。重复、掉帧、未匹配、顺序异常均不补“下一帧”。`recipient_rows` 与 `matched_inputs` 分报；5 个有效事件才报中位数，20 个才报最近秩 P95。它描述窗口内可关联的输入事件，**不保证这一帧显示了目标，也不等价于一个完整手势的反馈**。键盘进程或系统返回手势可能无 Nexo 收件事件。无有效输入就报告不足；不计算 ADB、主机命令或 `input text` 花费的时间。
- **真实内容反馈**：trace 报告的 `content_feedback_ms` 总是空。可选用独立高速相机，在同一连续片段同时看清手指和屏幕，以表中两次跃迁的第一帧人工标注；两处前一帧必须尚未发生，目标由第二人复核。只拍夹具。使用确认过的**采集帧率**，不可拿慢动作播放帧率、VFR、插帧或丢帧录像换算。下面命令不拍摄、不解码视频，只为本轮已核验的录像记录 SHA-256 和两帧索引。`content-observation.json` 与输入代理分文件；估值为帧差/采集帧率，范围只计采样量化误差，不包含滚动快门或标注误差。没有可信视频就不执行。

```powershell
$video = Read-Host '本轮本地连续外摄文件的完整路径'
$fps = [double](Read-Host '经核实的采集 fps（至少 60）')
$i = [int](Read-Host '物理输入跃迁的帧序号（从 0 起）')
$j = [int](Read-Host '目标实际内容首次可见的帧序号')
python -B $tool content $trial --video $video --fps $fps --input-frame $i --target-frame $j --verified-contiguous
```

能算分位数不代表有回归结论：事件/帧不是独立试次。每版每场景重复独立试次，保持起点/动作一致；单轮只描述。没有设备、样本少、trace 有数据丢失、场景未确认时，不给“变快／变慢”结论。

## 同条件前后各 10 分钟（独立于 20 秒录制）

用无线 ADB 拔掉电源，关闭自动亮度，固定实际亮度/刷新率、机壳、网络、后台负载、环境温度与电量。不要同时跑 `record`、录屏或其他性能工具。给每个场景单独写好 **600 秒负载协议**：例如固定条数长会话每分钟执行同一组滚动；生成回放需覆盖整段时间。冷启场景仅 t=0 冷启一次，其后固定输入节奏，不反复强杀。会议场景按指定节奏进入只读详情并返回。记录动作次数、间隔、实际完成情况；无足够回放/操作中断的轮次不确认。先冷却再做下一轮，有条件交替 A/B 顺序，避免顺序偏差。

```powershell
$ambient = [double](Read-Host '开始时实测环境温度 °C')
python -B $tool thermal --serial $serial --version $build --scenario $case --protocol $protocol --ambient-c $ambient --synthetic-fixture --out (Join-Path $root 'thermal-A01')
# 按 READY/STOP 同步负载；结束后输入现场环境温度并确认。更换版本后更新 $build。
# 各录 3 个独立轮次后，目录按相同初始条件一一配对（不是把单轮复制 3 次）。
Set-Location $root
python -B scripts/performance/nexo_interaction.py compare-thermal --before thermal-A01 thermal-A02 thermal-A03 --after thermal-B01 thermal-B02 thermal-B03
```

每分钟读一次 `dumpsys battery`，须有 t=0…600 秒的 11 条有效记录；计时用单调时钟，只用于采样排程。单位从 0.1°C 换算为 °C。这是**电池传感器温升**，不是 SoC／机壳温度。每轮 `ΔT = T600 − T0`，对照是每对 `ΔT后 − ΔT前`，不是两版末温相减。不接受充电、模拟电池、采样偏移 >2s、单次读数耗时 >2s、采样点设置不一致或前台不符。无法识别 OEM 电池字段则拒绝。两版须同设备、系统、协议、场景、记录到的显示设置；每对起始电池温度差 ≤1°C、电量差 ≤5 个百分点，环境温度首尾和配对差 ≤1°C。其余条件须人为核对；每分钟快照不能证明两次采样间一直满足条件。每组少于 3 对只列单轮温升，不给对照结论；即使达标也仅报配对差的中位数，不宣称显著性或因果关系。

## 完全离线检查

```powershell
# 从仓库根目录执行
$env:NEXO_TEST_TP = (Resolve-Path '.\build\trace_processor_shell.exe').Path
python -B -m unittest discover -s scripts/performance -p test_nexo_interaction.py -v
```

没有解析器时仍可运行同一测试命令（不设 `NEXO_TEST_TP`），仅跳过真实 PerfettoSQL 模块加载测试。SQLite 夹具验证 token 关联和负例；合成空场景 trace 验证解析器能拒绝无证据。测试数据不作为手机采样。
