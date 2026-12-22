# OPods Rust 核心

当前适配目标为 OPPO 和一加。realme 暂缓，其既有型号参数、协议规则与合成测试保留，暂不安排新增适配或专项真机验证。

`engine` 将设备状态、传输事件、驱动接口与 OPlus 驱动放在同一个 Rust 包的不同模块中。平台相关的 JNI 代码只在 `bridge`。Android 服务每次建立连接都分配新的编号，并向驱动传入单调时钟。旧编号产生的事件会被丢弃。当前只持有一副耳机的管理会话，耳机自身的多点连接单独处理。

驱动读取消息时校验帧长、切片序号和命令标识。普通写操作依次等待回复及状态回读。主动上报可更新快照，未获确认的值不会提前标记为生效。模拟外设通过内存中的相同协议帧回复，绝不会把预览指令发给蓝牙设备。

## 资料记录

参考 [QuickBuds v6.6.3 协议笔记](https://github.com/spizganed/QuickBuds/blob/v6.6.3/docs/OPPO-PROTOCOL.md) 的公开通信格式和[同版本设备资料](https://github.com/spizganed/QuickBuds/blob/v6.6.3/app/src/main/assets/models.json)。参考版本为 368291b214c3235864d635dfacdeba1b70ec1d4b。上游项目及原始资料归其各自作者所有。

`engine/src/profiles.txt` 按产品 ID 整理名称、可查询的开关编号、降噪槽位、EQ 编号和需要单独判断的机型特征。它是从公开型号资料筛选、归一化得到的候选参数表，不能作为设备实测证据。Rust 实现、测试与模拟应答独立编写。兼容性等级见[版本计划](../docs/ROADMAP.md)。

### 手势配置

[手势参数表](engine/src/gestures.txt) 按 `profiles.txt` 中的产品 ID 匹配 [QuickBuds 机型资料](https://github.com/spizganed/QuickBuds/blob/368291b214c3235864d635dfacdeba1b70ec1d4b/app/src/main/assets/models.json)，并与 [HeyMelody for Windows 的欢律配置](https://github.com/swift-lee/heymelody-windows/blob/47e62740e90a070c19268d3325c5460e1606ec13/src/HeyMelody.Resources/Bundles/heymelody.json) 交叉核对。当前 92 款 OPPO 和一加机型中，84 款有日常手势资料，51 款有通话手势资料。留空表示缺少资料。

每行依次记录产品 ID、日常手势、通话手势、独立长按功能掩码和机型特征。手势项为 `样式=功能掩码[@最少选择数]`，数值使用十进制。未给出掩码时记为 `0`。例如 X3 的 `20=0` 表示长按降噪循环，循环模式另从 `0x010C` 读取。两份资料中的手势项均未声明固件版本限制。

两份资料共有 85 款机型，手势样式和最少选择数一致。日常功能掩码的差异限于 `0xB10002` 中的位，独立长按掩码的差异限于 `0x800000`。参数表保留 QuickBuds 原始掩码，另标记欢律显式声明的按键组 `button5`。功能编号沿用 [QuickBuds 第 15 节](https://github.com/spizganed/QuickBuds/blob/368291b214c3235864d635dfacdeba1b70ec1d4b/docs/OPPO-PROTOCOL.md#15-gestures) 的 `07` 滑动调音量、`08` 长按切换降噪。该记录来自 OnePlus Buds 4，与 [Windows 的功能名称](https://github.com/swift-lee/heymelody-windows/blob/47e62740e90a070c19268d3325c5460e1606ec13/docs/research/daily-feature-codecs.md#L62-L84) 有差异，其他机型仍需真机核对。

在仓库根目录使用 Python 3.10 或更高版本运行 `python scripts/generate_gestures.py` 重建参数表，或加 `--check` 只核对差异。[生成脚本](../scripts/generate_gestures.py) 联网读取固定版本的两份资料并校验 SHA-256。构建和运行只使用仓库内的离线参数表。

### 降噪与通透

点「降噪」优先发送开启降噪（模式 `5`），耳机可以回报当前强度。只有设备未声明模式 `5` 时，应用内的主按钮才选择上次确认的可用强度或默认强度。点下方的强度选项会直接写入对应档位。

从其他模式切入「通透」时，只发一次通透主模式指令（模式 `2` 的首个槽位）。参考 [QuickBuds 协议笔记第 14 节](https://github.com/spizganed/QuickBuds/blob/main/docs/OPPO-PROTOCOL.md#14-anc-noise-control)，通透主模式可能恢复上次使用的档位。耳机有独立的通透主槽位、标准子档和人声增强子档时，切入后回报标准或人声增强都视为成功，界面显示耳机实际回报的档位。

已在通透模式下，点「标准」优先使用模式 `2` 的标准子档，只有一个槽位时直接使用它。点「人声增强」写入模式 `6` 对应的槽位。明确选择子档时严格核对回读值，若不匹配则保留耳机实际状态。

长按循环和没有增强子档的耳机沿用通透主模式。独立的人声增强开关（开关编号 `0x09`）单独读写，不参与通透子档判断。

合成报文覆盖两档指令和回读不匹配。不同固件的实际切换效果及语音播报仍需真机核对。

## 验证

在仓库根目录运行 `cargo test --workspace --locked`。回归测试使用合成报文，不包含用户设备的地址或录制的私有数据。
