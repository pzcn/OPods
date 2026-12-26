# OPods Rust 核心

[中文首页](../README.zh-CN.md) · [English](../README.md) · [架构](../docs/ARCHITECTURE.md) · [候选型号](../docs/DEVICES.md) · [开发计划](../docs/TODO.md)

当前适配目标为 OPPO 和一加。realme 暂缓，其既有型号参数、协议规则与合成测试保留，暂不安排新增适配或专项真机验证。

`engine` 将设备状态、传输事件、驱动接口与 OPlus 驱动放在同一个 Rust 包的不同模块中。平台相关的 JNI 代码只在 `bridge`。Android 服务每次建立连接都分配新的编号，并向驱动传入单调时钟。旧编号产生的事件会被丢弃。当前只持有一副耳机的管理会话，耳机自身的多点连接单独处理。

驱动读取消息时校验帧长、切片序号和命令标识。普通写操作依次等待回复及状态回读。主动上报可更新快照，未获确认的值不会提前标记为生效。模拟外设通过内存中的相同协议帧回复，绝不会把预览指令发给蓝牙设备。

## 资料记录

参考 [QuickBuds v6.6.3 协议笔记](https://github.com/spizganed/QuickBuds/blob/v6.6.3/docs/OPPO-PROTOCOL.md) 的公开通信格式和[同版本设备资料](https://github.com/spizganed/QuickBuds/blob/v6.6.3/app/src/main/assets/models.json)。参考版本为 368291b214c3235864d635dfacdeba1b70ec1d4b。上游项目及原始资料归其各自作者所有。

[型号目录](engine/src/catalog.rs)按以下优先级应用配置，后面的层级优先。

1. **L1 内置配置**。先载入 [52 个旧型号和 realme 条目](engine/src/legacy_fallback.json)，再应用 [HeyMelody 快照](engine/src/heymelody_snapshot.json)中的 85 个产品 ID。当前快照版本为 `2610120001`。
2. **L2 在线白名单**。Android 侧通过 `HeyMelodyWhitelist` 和 `WhitelistStore` 检查 `v1/earphone/new/latestWhiteList`。已有有效缓存时，自动检查间隔为 24 小时。下载时校验 CDN 和 JSON 内容，通过临时文件替换缓存。JNI `loadWhitelist` 按产品 ID 整条替换对应配置，保留在线列表未列出的内置条目。
3. **L3 项目覆盖项**。[whitelist_overrides.json](engine/src/whitelist_overrides.json)为 Enco X3（`067410`）额外声明动态低音和颈椎健康的候选能力。
4. **L4 用户手动解锁**。驱动在运行时读取用户选择的隐藏功能。最终能否控制仍取决于协议实现、`0x0100` 能力位图及耳机实际应答。

### 点头、摇头与拍照

[开关表](engine/src/oplus/parse.rs)中的 `nod`（`0x3B`）和 `camera`（`0x0D`）使用通用开关协议，按 `0x010D` 读取、`0x0403` 写入并回读。开关编号和能力位独立编号，例如开关 59 表示点头、摇头控制，能力位 59 则用于多设备管理。

当前内置快照中，只有 Enco X4（`06EC10`）和 OnePlus Buds Pro 4（`067814`）声明了 `function.headMotion`。该字段仅决定是否查询开关。来电动作映射、试用结果与连续姿态的区别见[头部动作调查](../docs/HEAD_MOTION.md)。下文的活动度检测也有独立的指令和结果格式。

拍照开关由 `clickTakePic` 或 `clickTakePicNew` 声明。当前内置目录没有默认声明该开关的型号，在线白名单和隐藏功能检测可能提供额外证据。手机端通过 Shizuku 触发相机快门属于单独的开发计划。

### 手势配置

手势规则由 L1/L2 型号配置的 `control`、`callControl`、`controlList`、`longPressType` 自动解析，早期 OnePlus 的 `oldTrackBytes`、无顶层降噪分组时的 `holdAncOne` 由通用解析器直接识别。ColorOS 专注/AI 互联手势由 L4 隐藏功能结合耳机固件能力位（Bit 21/55/58）动态开放。功能编号沿用 [QuickBuds 第 15 节](https://github.com/spizganed/QuickBuds/blob/368291b214c3235864d635dfacdeba1b70ec1d4b/docs/OPPO-PROTOCOL.md#15-gestures) 的约定。

`controlList` 按耳机固件版本选择匹配的手势菜单；版本未读到时保留基础菜单。在线配置更新会等待当前操作和任务结束，再清除旧控件并重新读取。空间音频的普通控制还要求 bit 43 声明耳机侧渲染能力；需要手机系统处理而尚未实现系统控制的情况，不开放耳机侧开关。姿态监测的读取和推送使用相同的功能门控。

### 降噪与通透

点「降噪」优先发送开启降噪（模式 `5`），耳机可以回报当前强度。只有设备未声明模式 `5` 时，应用内的主按钮才选择上次确认的可用强度或默认强度。点下方的强度选项会直接写入对应档位。

从其他模式切入「通透」时，只发一次通透主模式指令（模式 `2` 的首个槽位）。参考 [QuickBuds 协议笔记第 14 节](https://github.com/spizganed/QuickBuds/blob/368291b214c3235864d635dfacdeba1b70ec1d4b/docs/OPPO-PROTOCOL.md#14-anc-noise-control)，通透主模式可能恢复上次使用的档位。耳机有独立的通透主槽位、标准子档和人声增强子档时，切入后回报标准或人声增强都视为成功，界面显示耳机实际回报的档位。

已在通透模式下，点「标准」优先使用模式 `2` 的标准子档，只有一个槽位时直接使用它。点「人声增强」写入模式 `6` 对应的槽位。明确选择子档时严格核对回读值，若不匹配则保留耳机实际状态。

长按循环和没有增强子档的耳机沿用通透主模式。独立的人声增强开关（开关编号 `0x09`）单独读写，不参与通透子档判断。

合成报文覆盖两档指令和回读不匹配。不同固件的实际切换效果及语音播报仍需真机核对。

### 水平校准和活动度检测

对照参考客户端 17.8.1（`com.heytap.headset`，117008001）的 `Procedure`、`MobilityEvaluateFragment` 和 `HeadsetCoreService`，完整评估先校准，再按左转 5、右转 6、前屈 2、后伸 1、左侧屈 3、右侧屈 4 的顺序测量。准备阶段用 `0x040D [06,01]` 开始水平校准，第一条校准结果到达后用 `[06,00]` 退出校准。准备阶段不发送方向 0。

参考客户端根据示范媒体的 `startTimeMillis` 和 `endTimeMillis` 发送 `0x0421 [01,方向]` 和 `[00,方向]`，无需先收到实时角度。成功后才播放回正视频，除最后一项外，回正结束 2 秒后进入下一方向。完整评估中同一方向连续失败三次跳过该项，一轮最多跳过一次。

`0x050A` 的活动度载荷依次为 `04`、方向、原始状态、4 字节小端浮点角度。参考客户端的 `SpineHealthUtil.convertSpineActivityDetectErrorCode` 将 0 和 1 互换后，界面才判断 `SpineHealthErrorCode.SUCCEED = 1`。因此耳机回包中只有 **原始 0** 表示成功。1 为失败，2 未移动，3 未保持静止，4 方向不符，5 未开始，6–9 对应播放、通话、双耳连接及佩戴问题，10 超时，11、12 分别表示耳机或固件不支持。

在此版本的 `Aa.K.invoke`（DEX 偏移 `0392–03e4`）中，界面检查接收状态、当前方向和成功码，将角度用 `float-to-int` 向零截断，直接替换当前 `DetectType`。`Jc.f.run` 处理回正示范，`ui.mobility.h.E` 和 `b0.c.run` 将当前结果加入列表。没有对角度取绝对值、求最大值或平均值的步骤。例如同方向先后返回 68°、31.9°，后者更新记录为 31°。单凭应用代码无法确定耳机内部如何计算此值。

OPods 按同一规则记录当前方向最后一条有效回包的状态和角度，末帧错误不保存。开始应答前收到的同向帧仅在开始成功后生效。角度须为 ±180° 内的有限数。示范用时 4 秒，回正用时 1.6 秒，结束应答时还没有回包则额外等待最多 2 秒接收同向结果。新一轮开始即关闭上一轮的等待窗口。这三个时长是 OPods 本地动画和收包的配置。

Enco X3（`067410`）在 OPods 0.15.0 上的四次实测均未成功。前屈的 `04 02 01 00 00 B4 42 00 00` 含有 90°，但状态为失败。右侧屈、左转、再次前屈均收到状态 `0A` 和全零角度。每次仅观察到一帧，未验证成功角度或连续上报。参考客户端还会检查设备能力位 40 和在线白名单的 `function.spineHealth`，项目快照无法确认原客户端在该设备上实际开放的功能。

后续 X3 预览版已完成六方向评估。前屈再次出现 90°，未取得对应原始帧，无法判定来源。OPods 在原始状态为 0 且前屈截断后为 90° 时暂停，提供原始角度供复核，可重新校准或手动保留。该值不参与参考分档，其他方向照常处理。原始非零状态仍按失败处理。

支持校准的耳机在首次单项检测前先做水平校准，同一页面、同一佩戴期间切换方向可复用。完整评估回正和等待期间不提前提示下一项的动作名称。

### 活动度参考

参考客户端 17.8.1 的 `se.a.a(Procedure, int)` 与 `ui.mobility.q.u` 采用相同的分界。左右旋转为 60–80°，前屈 40–55°，后伸 70–85°，左右侧屈 30–45°，两个端点均在中间一档。OPods 显示读数相对区间的位置。这些区间属于该版本的产品规则，不随年龄变化。

对称性判断来自 `se.a.k`、`se.a.o` 和 `se.a.m`。两个正角度相减取绝对值，除以较小角度。旋转相差不超过 15%、侧屈不超过 10% 时显示对称性良好。参考客户端对零值直接返回零差异。OPods 保留原始记录，对缺失、非正和越界的读数不做分档或对称性评价。

单独展示的年龄组均值来自 [Swinkels 与 Swinkels-Meewisse（2014）](https://pubmed.ncbi.nlm.nih.gov/24573069/)，数值核对自 [USAARL 2025-30 表 B1 上半部](https://usaarl.health.mil/assets/docs/techReports/2025-30.pdf#page=29)。研究使用 CROM 量角仪，20–59 岁分为四组，每组 100 人。不同测量方法之间的参考值存在差异，详见[系统综述](https://pubmed.ncbi.nlm.nih.gov/32861355/)。年龄组仅在打开解读时切换，不保存到个人记录，也不参与分档。

## 验证

在仓库根目录执行与 [CI](../.github/workflows/tests.yml) 一致的 Rust 检查。

```sh
cargo test --workspace --locked
cargo clippy --workspace --all-targets --locked -- -D warnings
```

[协议测试](engine/tests/protocol.rs)验证指令、解析和状态转换。[回放测试](engine/tests/replay.rs)遍历内置目录，检查握手、降噪与 EQ 槽位映射、能力位缺失等行为。合成报文可用于复现逻辑问题，真机支持情况需要按型号和固件另行核实。

运行 `cargo run --locked -p opods-core --example ui_snapshot` 可在标准输出查看 Enco X3 和 Enco Clip2 的模拟快照。Android 界面测试通过同一个[示例](engine/examples/ui_snapshot.rs)生成输入。
