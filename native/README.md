# OPods Rust 核心

当前适配目标为 OPPO 和一加。realme 暂缓，其既有型号参数、协议规则与合成测试保留，暂不安排新增适配或专项真机验证。

`engine` 将设备状态、传输事件、驱动接口与 OPlus 驱动放在同一个 Rust 包的不同模块中。平台相关的 JNI 代码只在 `bridge`。Android 服务每次建立连接都分配新的编号，并向驱动传入单调时钟。旧编号产生的事件会被丢弃。当前只持有一副耳机的管理会话，耳机自身的多点连接单独处理。

驱动读取消息时校验帧长、切片序号和命令标识。普通写操作依次等待回复及状态回读。主动上报可更新快照，未获确认的值不会提前标记为生效。模拟外设通过内存中的相同协议帧回复，绝不会把预览指令发给蓝牙设备。

## 资料记录

参考 [QuickBuds v6.6.3 协议笔记](https://github.com/spizganed/QuickBuds/blob/v6.6.3/docs/OPPO-PROTOCOL.md) 的公开通信格式和[同版本设备资料](https://github.com/spizganed/QuickBuds/blob/v6.6.3/app/src/main/assets/models.json)。参考版本为 368291b214c3235864d635dfacdeba1b70ec1d4b。上游项目及原始资料归其各自作者所有。

OPods 采用与欢律一致的四层优先级白名单架构（从低到高）：

1. **L1 内置离线快照兜底**：[heymelody_snapshot.json](engine/src/heymelody_snapshot.json)（内置最新一份欢律官方快照，85 款现役机型）+ [legacy_fallback.json](engine/src/legacy_fallback.json)（欢律云端未收录的 52 款早期旧机型与 realme 兜底）。
2. **L2 欢律云端最新白名单**：Android 侧打开应用时通过 `HeyMelodyWhitelist` / `WhitelistStore` 检查欢律官方 `v1/earphone/new/latestWhiteList`，自动检查间隔为 24 小时。请求使用签名，下载时检查受信任 CDN 和 JSON 内容，缓存通过临时文件替换。JNI `loadWhitelist` **整条替换** L1 中对应 `productId` 的功能配置；云端没有列出的型号保留离线兜底。新型号仍需使用当前驱动已实现的协议才能控制。
3. **L3 OPods 独立覆盖表**：[whitelist_overrides.json](engine/src/whitelist_overrides.json) 只存放极少数需要高于欢律云端的 OPods 专属覆盖（当前仅对 `067410` Enco X3 开启 BassWave™动态低音与颈椎健康），在 L1/L2 之后叠加生效。
4. **L4 用户手动解锁**：隐藏功能探测器勾选的项始终拥有最高优先级，白名单只收窄默认查询与菜单范围，最终控件仍需结合耳机 `0x0100` 能力位图与实际回包确认。

### 手势配置

手势规则由 L1/L2 欢律白名单的 `control`、`callControl`、`controlList`、`longPressType` 自动解析，早期 OnePlus 的 `oldTrackBytes`、无顶层降噪分组时的 `holdAncOne` 由通用解析器直接识别；ColorOS 专注/AI 互联手势由 L4 隐藏功能结合耳机固件能力位（Bit 21/55/58）动态开放。功能编号沿用 [QuickBuds 第 15 节](https://github.com/spizganed/QuickBuds/blob/368291b214c3235864d635dfacdeba1b70ec1d4b/docs/OPPO-PROTOCOL.md#15-gestures) 的约定。

`controlList` 按耳机固件版本选择匹配的手势菜单；版本未读到时保留基础菜单。在线配置更新会等待当前操作和任务结束，再清除旧控件并重新读取。空间音频的普通控制还要求 bit 43 声明耳机侧渲染能力；需要手机系统处理而尚未实现系统控制的情况，不开放耳机侧开关。姿态监测的读取和推送使用相同的功能门控。

### 降噪与通透

点「降噪」优先发送开启降噪（模式 `5`），耳机可以回报当前强度。只有设备未声明模式 `5` 时，应用内的主按钮才选择上次确认的可用强度或默认强度。点下方的强度选项会直接写入对应档位。

从其他模式切入「通透」时，只发一次通透主模式指令（模式 `2` 的首个槽位）。参考 [QuickBuds 协议笔记第 14 节](https://github.com/spizganed/QuickBuds/blob/main/docs/OPPO-PROTOCOL.md#14-anc-noise-control)，通透主模式可能恢复上次使用的档位。耳机有独立的通透主槽位、标准子档和人声增强子档时，切入后回报标准或人声增强都视为成功，界面显示耳机实际回报的档位。

已在通透模式下，点「标准」优先使用模式 `2` 的标准子档，只有一个槽位时直接使用它。点「人声增强」写入模式 `6` 对应的槽位。明确选择子档时严格核对回读值，若不匹配则保留耳机实际状态。

长按循环和没有增强子档的耳机沿用通透主模式。独立的人声增强开关（开关编号 `0x09`）单独读写，不参与通透子档判断。

合成报文覆盖两档指令和回读不匹配。不同固件的实际切换效果及语音播报仍需真机核对。

## 验证

在仓库根目录运行 `cargo test --workspace --locked`。回归测试使用合成报文，不包含用户设备的地址或录制的私有数据。
