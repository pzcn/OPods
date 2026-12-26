# OPods 候选型号与能力表

[中文首页](../README.zh-CN.md) · [English](../README.md) · [适配进度](STATUS.md) · [证据等级](ROADMAP.md) · [资料来源](../native/README.md)

当前适配范围覆盖 **92 个候选产品 ID**，其中 OPPO 58 个、一加 34 个。另保留 45 个 realme 产品 ID 供查阅，暂缓新增适配和验收。查找型号时优先核对「耳机信息」中的产品 ID。同一名称可能对应多个 ID，例如 `061414` 与 `061814` 在内置目录中都叫 OnePlus Buds N，早期资料把 `061414` 列为 OnePlus Nord Buds。

表格基于 [内置快照 `2610120001`](../native/engine/src/heymelody_snapshot.json)、[旧型号配置](../native/engine/src/legacy_fallback.json)和 [OPods 覆盖表](../native/engine/src/whitelist_overrides.json)。在线白名单可能更新这些配置。

- **降噪模式**统计不同的模式值，包含关闭、通透等选项。**EQ 预设**统计跨固件去重后的预设编号。例如 Enco Clip2 有 4 个基础预设，另有 1 个要求固件版本标记达到 130。
- **其他候选项**列出配置允许查询的部分功能。“—”表示目录未列出相应参数。应用按固件、设备应答和当前状态显示控件。
- **验证范围**覆盖内置目录的[合成握手和模式映射测试](../native/engine/tests/replay.rs)。Enco X3 和 Enco Clip2 另有交互演示。收录型号不保证所有功能已通过真机验证。

表中的“点头/摇头”仅表示可查询开关。空间音频、颈椎健康和连续头部姿态上报是不同能力，详见[协议说明](../native/README.md#点头摇头与拍照)。

## OPPO（58 个 ID）

| 产品 ID | 型号 | 降噪模式 | EQ 预设 | 自定义 EQ | 其他候选项（节选） |
| --- | --- | ---: | ---: | --- | --- |
| 061810 | OPPO Enco Air | — | — | — | — |
| 068810 | OPPO Enco Air 3i | — | 3 | — | 低延迟 |
| 062810 | OPPO Enco Air Lite | — | — | — | 低延迟 |
| 063410 | OPPO Enco Air2 | — | 3 | — | 低延迟 |
| 063810 | OPPO Enco Air2 Pro | 4 | 3 | — | 佩戴检测、低延迟 |
| 064410 | OPPO Enco Air2i | — | 3 | — | 低延迟 |
| 066C10 | OPPO Enco Air2（新声版） | — | 3 | — | 低延迟 |
| 064C10 | OPPO Enco Air3 | — | 3 | — | 低延迟、多设备 |
| 065C10 | OPPO Enco Air3 Pro | 7 | 3 | — | 佩戴检测、低延迟、黄金听感、多设备、高清音频、个性化降噪 |
| 067010 | OPPO Enco Air3i | — | 3 | — | 低延迟 |
| 067810 | OPPO Enco Air3s | — | 3 | — | 低延迟、多设备 |
| 069010 | OPPO Enco Air4 | 3 | 3 | — | 低延迟、黄金听感、多设备 |
| 067C10 | OPPO Enco Air4 Pro | 7 | 3 | — | 佩戴检测、低延迟、黄金听感、多设备、高清音频、个性化降噪 |
| 069850 | OPPO Enco Air4i | — | 3 | 6 段 | 低延迟、多设备 |
| 06F010 | OPPO Enco Air4s | 3 | 3 | — | 低延迟、黄金听感、多设备 |
| 06B050 | OPPO Enco Air4（新声版） | — | 3 | — | 低延迟、多设备 |
| 06D810 | OPPO Enco Air5 | 7 | 3 | 10 段 | 佩戴检测、低延迟、黄金听感、多设备 |
| 06C410 | OPPO Enco Air5 Pro | 7 | 3 | 10 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、低音增强 |
| 06C810 | OPPO Enco Air5s | 6 | 3 | 10 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、低音增强 |
| 06E810 | OPPO Enco Air5s（星光版） | 6 | 3 | 10 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、低音增强 |
| 062410 | OPPO Enco Buds | — | — | — | 低延迟 |
| 064810 | OPPO Enco Buds2 | — | 3 | — | 低延迟 |
| 068010 | OPPO Enco Buds2 Pro | — | 3 | — | 低延迟 |
| 06A450 | OPPO Enco Buds3 | — | 3 | — | 低延迟、多设备 |
| 06A850 | OPPO Enco Buds3 Pro | — | 3 | 6 段 | 低延迟、多设备 |
| 06A010 | OPPO Enco Buds3 Pro+ | 3 | 3 | — | 低延迟、黄金听感、多设备 |
| 06F450 | OPPO Enco Buds3s | — | 3 | 6 段 | 低延迟、多设备 |
| 06B810 | OPPO Enco Clip | — | 4 | — | 佩戴检测、低延迟、多设备 |
| 06E010 | OPPO Enco Clip2 | — | 5 | — | 佩戴检测、低延迟、多设备、高清音频、掉落提醒 |
| 060410 | OPPO Enco Free | — | — | — | — |
| 062010 | OPPO Enco Free2 | 4 | 4 | — | 佩戴检测、低延迟、黄金听感、多设备、个性化降噪 |
| 064010 | OPPO Enco Free2i | 4 | 4 | — | 佩戴检测、低延迟、多设备、个性化降噪 |
| 066010 | OPPO Enco Free3 | 7 | 3 | — | 佩戴检测、低延迟、黄金听感、多设备、高清音频、个性化降噪 |
| 068C10 | OPPO Enco Free4 | 8 | 4 | 6 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频 |
| 06C010 | OPPO Enco Free4（丹拿版） | 8 | 6 | 6 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频 |
| 050410 | OPPO Enco M31 | — | — | — | — |
| 050810 | OPPO Enco M32 | — | — | — | — |
| 050C10 | OPPO Enco M33 | 3 | 4 | — | 低音增强 |
| 061C10 | OPPO Enco Play | — | — | — | — |
| 050010 | OPPO Enco Quiet | — | — | — | — |
| 063010 | OPPO Enco R | — | 4 | — | 低延迟 |
| 065010 | OPPO Enco R Pro | 4 | 3 | — | 佩戴检测、低延迟 |
| 065810 | OPPO Enco R2 | — | 3 | — | 低延迟、多设备 |
| 068410 | OPPO Enco R3 | — | 3 | — | 低延迟 |
| 069C10 | OPPO Enco R3 Pro | 7 | 3 | — | 佩戴检测、低延迟、黄金听感、多设备、高清音频、个性化降噪 |
| 06AC50 | OPPO Enco R4 | — | 3 | 6 段 | 低延迟、多设备 |
| 06B450 | OPPO Enco R5 | — | 3 | — | 低延迟、多设备 |
| 061010 | OPPO Enco W11 | — | — | — | — |
| 060810 | OPPO Enco W31 | — | — | — | — |
| 062C10 | OPPO Enco W31 Lite | — | — | — | — |
| 060C10 | OPPO Enco W51 | — | — | — | 佩戴检测 |
| 061410 | OPPO Enco X | 4 | 3 | — | 佩戴检测、黄金听感、高清音频 |
| 063C10 | OPPO Enco X2 | 8 | 5 | — | 佩戴检测、低延迟、黄金听感、多设备、高清音频、个性化降噪 |
| 067410 | OPPO Enco X3 | 8 | 5 | 6 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、空间音频、低音增强、颈椎健康 |
| 066810 | OPPO Enco X3i | 7 | 4 | — | 佩戴检测、低延迟、黄金听感、多设备、高清音频、低音增强 |
| 06BC10 | OPPO Enco X3s | 8 | 5 | 6 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频 |
| 06EC10 | OPPO Enco X4 | 11 | 5 | 10 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、空间音频、低音增强、颈椎健康、点头/摇头 |
| 060412 | OPPO O-Free | — | — | — | — |

## OnePlus（34 个 ID）

| 产品 ID | 型号 | 降噪模式 | EQ 预设 | 自定义 EQ | 其他候选项（节选） |
| --- | --- | ---: | ---: | --- | --- |
| 060414 | OnePlus Buds | — | — | — | — |
| 068414 | OnePlus Buds | — | — | — | — |
| 063C14 | OnePlus Buds 3 | 7 | 4 | 6 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、低音增强 |
| 066054 | OnePlus Buds 3V | — | 3 | 6 段 | 低延迟、多设备 |
| 065414 | OnePlus Buds 4 | 8 | 3 | 6 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、低音增强 |
| 062814 | OnePlus Buds Ace | 3 | 3 | 6 段 | 低延迟、低音增强 |
| 064C14 | OnePlus Buds Ace 2 | 3 | 3 | 6 段 | 低延迟、黄金听感、多设备、低音增强 |
| 066414 | OnePlus Buds Ace 3 | 7 | 3 | 10 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、低音增强 |
| 06E410 | OnePlus Buds Clip | — | 5 | — | 佩戴检测、低延迟、多设备、高清音频、掉落提醒 |
| 061414 | OnePlus Buds N | — | 4 | 6 段 | 低延迟 |
| 061814 | OnePlus Buds N | — | 4 | 6 段 | 低延迟 |
| 060C14 | OnePlus Buds Pro | 5 | 4 | 6 段 | 佩戴检测、黄金听感、多设备 |
| 062014 | OnePlus Buds Pro 2 | 7 | 5 | 6 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、个性化降噪、低音增强 |
| 063414 | OnePlus Buds Pro 2R | 7 | 5 | 6 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、个性化降噪、低音增强 |
| 063014 | OnePlus Buds Pro 2（轻享版） | 7 | 5 | 6 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、个性化降噪、低音增强 |
| 064014 | OnePlus Buds Pro 3 | 7 | 5 | 6 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、空间音频、低音增强 |
| 067814 | OnePlus Buds Pro 4 | 11 | 5 | 10 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、空间音频、低音增强、颈椎健康、点头/摇头 |
| 064814 | OnePlus Buds V | — | 3 | 6 段 | 低延迟 |
| 060814 | OnePlus Buds Z | — | — | — | — |
| 068814 | OnePlus Buds Z | — | — | — | — |
| 061014 | OnePlus Buds Z2 | 4 | 4 | 6 段 | 佩戴检测 |
| 050414 | OnePlus Bullets Wireless Z2 | — | — | — | — |
| 051014 | OnePlus Bullets Wireless Z3 | — | 4 | — | 低音增强 |
| 050C14 | OnePlus BulletsWireless Z2 ANC | 3 | 4 | 6 段 | 低音增强 |
| 067414 | OnePlus Flow Buds | 6 | 3 | 10 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、低音增强 |
| 062414 | OnePlus Nord Buds 2 | 3 | 4 | 6 段 | 低延迟、低音增强 |
| 062C14 | OnePlus Nord Buds 2r | — | 3 | 6 段 | 低延迟 |
| 065014 | OnePlus Nord Buds 3 | 3 | 3 | 6 段 | 低延迟、黄金听感、多设备、低音增强 |
| 064414 | OnePlus Nord Buds 3 Pro | 7 | 3 | 6 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、个性化降噪、低音增强 |
| 065854 | OnePlus Nord Buds 3r | — | 3 | 6 段 | 低延迟、多设备 |
| 067014 | OnePlus Nord Buds 4 | 7 | 3 | 10 段 | 佩戴检测、低延迟、黄金听感、多设备、低音增强 |
| 066814 | OnePlus Nord Buds 4 Pro | 7 | 3 | 10 段 | 佩戴检测、低延迟、黄金听感、多设备、高清音频、低音增强 |
| 061C14 | OnePlus Nord Buds CE | — | 4 | — | 低延迟 |
| 065C14 | OnePlus Open Buds | — | 4 | — | 佩戴检测、低延迟、多设备 |

## 延后范围：realme（45 个 ID）

以下为已收录资料，暂不安排新增适配、专项真机验证或功能补全。

| 产品 ID | 型号 | 降噪模式 | EQ 预设 | 自定义 EQ | 其他候选项（节选） |
| --- | --- | ---: | ---: | --- | --- |
| 3D59CF | realme Buds Air | — | — | — | — |
| BA5D56 | realme Buds Air 2 | — | — | — | — |
| 1B5374 | realme Buds Air 2 Neo | — | — | — | — |
| 060812 | realme Buds Air 3 | — | — | — | — |
| 061812 | realme Buds Air 3 Neo | — | — | — | — |
| 061012 | realme Buds Air 3S | — | 4 | 6 段 | 低延迟 |
| 062012 | realme Buds Air 5 | 6 | 4 | — | 佩戴检测、低延迟、抗风噪、查找手机、低音增强 |
| 061C12 | realme Buds Air 5 Pro | 6 | 4 | — | 佩戴检测、低延迟、黄金听感、多设备、高清音频、抗风噪、个性化降噪、低音增强 |
| F85450 | realme Buds Air Neo | — | — | — | — |
| 200006 | realme Buds Air Pro | 3 | — | — | 佩戴检测、低延迟 |
| 063412 | realme Buds Air6 | 6 | 4 | — | 佩戴检测、低延迟、高清音频、抗风噪、查找手机、低音增强 |
| 063012 | realme Buds Air6 Pro | 6 | 4 | — | 佩戴检测、低延迟、黄金听感、多设备、高清音频、抗风噪、个性化降噪、低音增强 |
| 064812 | realme Buds Air7 | 6 | 4 | — | 佩戴检测、低延迟、多设备、高清音频、抗风噪、查找手机 |
| 064C12 | realme Buds Air7 Pro | 6 | 4 | — | 佩戴检测、低延迟、黄金听感、多设备、高清音频、抗风噪、查找手机、个性化降噪、低音增强 |
| 066812 | realme Buds Air8 | 6 | 4 | 6 段 | 佩戴检测、低延迟、多设备、高清音频、抗风噪、查找手机 |
| 066C12 | realme Buds Air8 Pro | 6 | 4 | — | 佩戴检测、低延迟、黄金听感、多设备、高清音频、抗风噪、查找手机 |
| 065C12 | realme Buds Clip | — | 4 | — | 低延迟、多设备 |
| 064012 | realme Buds N1 | 5 | 4 | — | 低延迟、多设备、抗风噪、查找手机 |
| 063812 | realme Buds N1 Pro | 6 | 4 | — | 佩戴检测、低延迟、高清音频、抗风噪、查找手机、低音增强 |
| 693878 | realme Buds Q2 | — | — | — | — |
| 060C12 | realme Buds Q2s | — | — | — | — |
| 064412 | realme Buds T01 | — | 3 | — | 低延迟 |
| 060020 | realme Buds T100 | — | — | — | 低延迟 |
| 061412 | realme Buds T100 | — | — | — | 低延迟 |
| 062812 | realme Buds T110 | — | — | — | 低延迟 |
| 065452 | realme Buds T200 | 3 | 4 | — | 低延迟、多设备、高清音频、查找手机、低音增强 |
| 065052 | realme Buds T200 Lite | — | 4 | — | 低延迟、多设备 |
| 065852 | realme Buds T200x | 3 | 4 | 6 段 | 低延迟、多设备 |
| 062412 | realme Buds T300 | 3 | 4 | — | 低延迟、查找手机 |
| 063C12 | realme Buds T310 | 5 | 4 | 6 段 | 低延迟、多设备、抗风噪、查找手机、低音增强 |
| 067052 | realme Buds T500 | 3 | 4 | — | 低延迟、多设备、查找手机 |
| 066452 | realme Buds T500 Pro | 6 | 4 | 6 段 | 佩戴检测、低延迟、多设备、高清音频、抗风噪、查找手机 |
| 067452 | realme Buds T500 Pro Harry Potter Edition | 6 | 4 | — | 佩戴检测、低延迟、多设备、高清音频、抗风噪、查找手机 |
| C1E2B1 | realme Buds Wireless 2 | — | — | — | — |
| C70A6D | realme Buds Wireless 2 Neo | — | — | — | — |
| 050412 | realme Buds Wireless 2S | — | — | — | — |
| 050812 | realme Buds Wireless 3 | 3 | 4 | — | 低延迟、多设备、抗风噪、查找手机、低音增强 |
| 050C12 | realme Buds Wireless 3 Neo | — | 4 | — | 低延迟、多设备、查找手机、低音增强 |
| 051412 | realme Buds Wireless 5 ANC | 6 | 4 | — | 低延迟、多设备、抗风噪、查找手机 |
| 051C52 | realme Buds Wireless 6 | — | 4 | — | 低延迟、多设备、查找手机 |
| 052052 | realme Buds Wireless 6 ANC | 6 | 4 | — | 低延迟、多设备、抗风噪、查找手机 |
| 051812 | realme Buds Wireless 6 Neo | — | 4 | — | 低延迟、多设备、查找手机 |
| E3009F | realme Buds Wireless Pro | — | — | — | — |
| 066012 | realme TechLife Buds | — | 4 | — | 低延迟、多设备 |
| 067852 | realme TechLife Buds T500 Pro | 6 | 4 | — | 佩戴检测、低延迟、多设备、高清音频、抗风噪、查找手机 |
