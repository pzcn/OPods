# 点头、摇头和头部追踪

[功能待办](TODO.md) · [型号清单](DEVICES.md) · [协议实现](../native/README.md)

**当前证据支持探索来电手势。要让屏幕上的模型跟随头部转动，还缺一条连续姿态数据流。** Enco X3 已取得过活动度评估结果，但目前没有带时间戳的连续头追样本，无法报告实测 Hz、动作延迟或固件内部 IMU 采样率。

## 三种数据的区别

| 路径 | 能观察到什么 | 应当测量什么 |
| --- | --- | --- |
| 点头与摇头 | 一次识别的结果或配置变化 | 动作到结果的延迟、识别率、误触、最短重复间隔 |
| 颈椎活动度检测 | 当前检测方向、结果状态、一个角度 | 有效结果覆盖率和完成时间 |
| 连续头部追踪 | 随时间变化的旋转向量、角速度等 | 每秒有效样本数、帧间隔、抖动和动作到显示的延迟 |

## 客户端协议证据

静态核对样本为 Android 客户端 `com.heytap.headset` 17.8.1（117008001）。这里记录该版本的字段用途，未对耳机发送试用或配置指令。

| 标识 | 样本中的用途 | 核对位置 |
| --- | --- | --- |
| 通用开关 59（`0x3B`） | 启用或关闭点头、摇头控制 | OPods [配置解析](../native/engine/src/catalog.rs)和[开关表](../native/engine/src/oplus/parse.rs) |
| 能力位 66，`0x0134` / `0x0431` | 读取与写入映射类型。写入值为一个字节。类型 0 为点头接听、摇头拒接，类型 1 对调 | `HeadsetCoreService.X/U0`、`HeadMotionFragment.s/v` |
| `0x0204 / F5` | 映射类型变化。客户端从子码后的一个字节读取类型 | `HEAD_MOTION_TYPE_EVENT` |
| `0x0204 / F6` | 试用结果。客户端读取一个结果码，界面区分两种动作、超时和通话中失败 | `HEAD_MOTION_TRY_RESULT_EVENT`、`HeadMotionTryResult`、`HeadMotionTryFragment` |
| `0x050A / 04` | 活动度检测结果，含方向、状态和单个浮点角度。相同方向可能多次更新 | [活动度处理](../native/engine/src/oplus/parse.rs) |

从试用界面的分支推断，结果 0、1 分别对应点头、摇头，2、3 分别表示超时、通话中失败。试用有独立的进入和退出流程。界面成功标记的三秒计时属于显示逻辑，无法据此推算耳机的上报间隔。该版本的映射页只见接听与拒接，媒体动作尚无证据。

[内置快照](../native/engine/src/heymelody_snapshot.json) `2610120001` 中，Enco X4（`06EC10`）和 OnePlus Buds Pro 4（`067814`）声明了 `headMotion`。Enco X3（`067410`）列出空间音频模式 0、1、2，未声明该开关。目录只能筛选测试对象，固件应答和实际行为仍需验证。

## X3 只读观察

在一台 Android API 37 手机上，系统列出了 Enco X3 的蓝牙音频连接。OPods 版本为 0.16.0。检查期间保持手机与耳机的原有设置。

| 系统观测项 | 结果 |
| --- | --- |
| 系统支持头追 `mIsHeadTrackingSupported` | `true` |
| 当前空间音频效果 `isSpatializerEnabled` | `false` |
| 当前追踪模式 `mActualHeadTrackingMode` | `HEAD_TRACKING_MODE_DISABLED` |
| 当前追踪器 `headtracker available` | `false` |
| `dumpsys sensorservice` | 列表未检出标准头追传感器 |

以上为状态快照。未切换耳机空间音频模式，未执行点头试用，未建立连续采集窗口。不能把缺样记录为 0 Hz，也不能据此排除耳机内部独立完成头部追踪的可能性。

在已授权 ADB 的手机上，可用以下 PowerShell 命令复核系统状态。输出只保留相关行。

```powershell
adb shell dumpsys audio | Select-String 'mIsHeadTrackingSupported:|isSpatializerEnabled:|mActualHeadTrackingMode:|headtracker available:'
adb shell dumpsys sensorservice | Select-String 'android\.sensor\.head_tracker|head[ _-]?track(er|ing)'
```

[Android Spatializer](https://developer.android.com/reference/android/media/Spatializer#isHeadTrackerAvailable()) 描述的是当前音频设备的追踪器可用性。[Android 头追 HID 规范](https://source.android.com/docs/core/interaction/sensors/head-tracker-hid-protocol)要求兼容设备至少支持 50 Hz，建议最高为 100 Hz，对应 20 ms 和 10 ms 的报告间隔。这些是标准 HID 的设计参照，不代表 X3 已暴露该接口，也不包含渲染延迟。

## 下一轮如何测

1. **先确认数据源。** 记录产品 ID、固件、系统和模式。区分耳机侧渲染、Android 动态传感器与应用控制通道。让手机静止，检查样本是否只随耳机转动变化，排除手机自身的陀螺仪。
2. **离散手势单独计数。** 在确认支持并能退出试用的设备上，分别测试点头、摇头和静止。用同一时间基准记录动作开始与收到结果的时间，分别统计成功、失败、漏报、误触及延迟的中位数和第 95 百分位。配置通知和注册回执不计入识别结果。
3. **连续姿态按样本时间统计。** 如能读到稳定的姿态流，每个条件至少记录 30 秒，分开测静止与运动。保留传感器时间戳和手机接收时间戳。对同一连续区间的 n 个有效样本，按 `(n − 1) × 1000 / (末时间戳 ms − 首时间戳 ms)` 计算平均频率。另报相邻间隔的中位数、第 95 百分位、最长空档和批量送达情况。断连后另起区间。没有序号时只报告可见空档。
4. **评估交互。** 若能取得连续姿态，先用转头控制模型朝向，独立测量动作到屏幕响应的时间。只有动作结果时，可优先验证确认、取消等离散操作。

**现有记录的限制**　OPods 的 [`subscribe`](../native/engine/src/oplus/mod.rs) 会筛选耳机声明的事件，当前未主动订阅 F5/F6。[通用通知解析](../native/engine/src/oplus/parse.rs)可记录意外收到的这两类通知。导出报告中的 `cmd=516` 与 `event=245/246` 对应上述 F5/F6。日志只保留最近 40 条混合事件，`atMs` 也没有动作起点，无法独立测出真实延迟或连续采样率。

本次没有证据表明修改固件即可开放数据。优先验证现有传感器接口和厂商已提供的功能，固件刷写不属于此项测试。
