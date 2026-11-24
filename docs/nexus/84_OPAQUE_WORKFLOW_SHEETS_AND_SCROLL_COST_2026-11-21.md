# Nexo · 工作流弹窗遮字与会话绘制减负 · 2026-11-21

- 「需要你决定」「修改目标与预算」两处改为实色主题底层、不采样或重录后面的会话。保留同窗宿主、圆角、静态光泽、拖动、遮罩、左右留白、尺寸和滑出动效；经过会话文字时也不再做整面透明渐变。其他弹窗维持原材质。
- 会话绘制：Miuix 的 `DrawBackdropModifier` 在 modifier 更新时会调用 `invalidateDrawCache()`。现在按真正的光学输入复用 modifier 和渐变，避免重组时重复创建笔刷并重建效果缓存。没有减少模糊、折射、分辨率或动画；背后的内容仍实时更新。历史滚动不再逐帧读取底部标记和发布无效的跟底决定；只有确实需要分页/收页时才读取相应的布局状态。
- 旧版 .8（PHY110）真实累计统计：191 帧，116 帧超出系统时限（60.73%），P50 40ms、P95 200ms、GPU P95 18ms；UI 线程慢 116 次、提交绘制慢 115 次。最近 120 条有效记录从 Vsync 至 DrawStart 的 P95 约 46.5ms。证明有严重卡顿，不是受控滚动测量，也不足以把所有慢帧归因给同一个组件。原始记录 `build/nexo-perf-baseline-20261121.8.framestats.txt`。
- `:app:testDebugUnitTest` 定向 5 类、32 项通过（含亮/暗模式下两种高对比背景的弹窗像素一致性与整屏采样未开启断言，以及跟底、分页、玻璃材质用例）；`:app:assembleDebug` 成功。日志 `build/nexo-opaque-sheet-perf-20261121.9-verify.log`。
- APK `app/build/outputs/apk/debug/Nexo-v0.7.21-debug+20261121.9.apk`；SHA-256 `5FE1581E790D8E89AB46EB115924287B852BF5A3BEC2A2BEC476730FA9673B42`；versionCode `2026112109`，包名 `io.github.zhh_lgtm.nexus`，ARM64，与手机当时安装的 .8 debug 证书一致。手机在测试结束后、安装前已从 ADB 列表消失；尚未覆盖安装、未做真机前后对比。下次连接授权后再次核对版本和运行状态，`adb install -r`；用同一设备和同一会话分别复测滚动、弹窗与流式回复，不发真实付费请求做压力测试。

## 安装补记

- PHY110 重新连接后，已于 2026-11-21 19:18:27 原地覆盖安装 .9（2026112109）。核对了 APK 哈希、同包同签，安装后原 firstInstallTime 和应用数据目录不变。未卸载、清数据或覆盖 Eta。安装日志：`build/nexo-deploy-20261121.9-device.log`。本次只安装，未做同场景性能复测。
