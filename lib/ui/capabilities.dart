import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../discovery.dart';
import '../i18n.dart';
import 'shared.dart';

class CapabilitySpec {
  const CapabilitySpec(
    this.bit,
    this.zh,
    this.en, {
    this.cmds = '',
    this.descZh = '',
    this.descEn = '',
    this.reserved = false,
  });

  final int bit;
  final String zh;
  final String en;
  final String cmds;
  final String descZh;
  final String descEn;
  final bool reserved;

  String get name => tr(zh, en);
  String get description => tr(descZh, descEn);
}

/// Complete 0x0100 capability bitmap reference (Bits 0–70).
const List<CapabilitySpec> capabilitySpecs = [
  CapabilitySpec(
    0,
    '固件版本',
    'Firmware version',
    cmds: '0x0105',
    descZh: '查询左右耳与充电盒的固件版本号。',
    descEn: 'Reads firmware versions for earbuds and case.',
  ),
  CapabilitySpec(
    1,
    '电量查询',
    'Battery status',
    cmds: '0x0106',
    descZh: '查询左右耳与充电盒实时电量及充电状态。',
    descEn: 'Reads battery level and charging flags.',
  ),
  CapabilitySpec(
    2,
    '升级能力查询',
    'Upgrade capability',
    cmds: '0x0107',
    descZh: '查询固件升级通道能力（OPods 不执行固件升级）。',
    descEn: 'Reports OTA capability flags (unused by OPods).',
  ),
  CapabilitySpec(
    3,
    '手势配置',
    'Gestures',
    cmds: '0x0108 · 0x0401 · 0x0416',
    descZh: '读取与自定义单击、双击、三击、长按及滑动手势。',
    descEn: 'Reads and writes tap, hold and swipe gesture bindings.',
  ),
  CapabilitySpec(
    4,
    '佩戴状态',
    'Wear status',
    cmds: '0x0109',
    descZh: '读取入耳、离耳、开合盖及掉落检测状态。',
    descEn: 'Reads in-ear, out-of-case, lid and drop status.',
  ),
  CapabilitySpec(
    5,
    '查找耳机',
    'Find earbuds',
    cmds: '0x0400',
    descZh: '控制左右耳播放查找提示音。',
    descEn: 'Plays a chime on the earbuds to locate them.',
  ),
  CapabilitySpec(
    6,
    '免提音频请求',
    'Free-music request',
    cmds: '0x0402',
    descZh: '耳机侧发起的音频联动请求指令。',
    descEn: 'Earbud-initiated audio control request.',
  ),
  CapabilitySpec(
    7,
    '开关控制',
    'Switch controls',
    cmds: '0x010D · 0x0403',
    descZh: '读写耳机各类功能开关（游戏模式、高清音频、佩戴检测等）。',
    descEn: 'Reads and toggles feature switches (wear, game, Hi-Res, etc.).',
  ),
  CapabilitySpec(
    8,
    '降噪控制',
    'Noise control',
    cmds: '0x010C · 0x0404',
    descZh: '读写主动降噪、通透、关闭及长按循环切换模式。',
    descEn: 'Controls ANC, transparency, off modes and hold-cycle mask.',
  ),
  CapabilitySpec(
    9,
    '贴合度检测',
    'Earbud fit test',
    cmds: '0x0405',
    descZh: '检测耳塞气密性与佩戴贴合度。',
    descEn: 'Runs the acoustic seal and fit test.',
  ),
  CapabilitySpec(
    10,
    'EQ 预设',
    'EQ presets',
    cmds: '0x010F · 0x0406',
    descZh: '读取与切换耳机内置均衡器音效预设。',
    descEn: 'Reads and selects built-in equalizer presets.',
  ),
  CapabilitySpec(
    11,
    '音量增强',
    'Volume enhancer',
    cmds: '0x0407',
    descZh: '开关耳机侧输出音量增强。',
    descEn: 'Toggles earbud-side volume boost.',
  ),
  CapabilitySpec(
    12,
    '保留位',
    'Reserved bit',
    descZh: '协议位图保留占位，未绑定读写指令。',
    descEn: 'Reserved bitmap bit without bound commands.',
    reserved: true,
  ),
  CapabilitySpec(
    13,
    '关联设备同步',
    'Related device sync',
    cmds: '0x0408',
    descZh: '向耳机同步同账号下的关联设备信息。',
    descEn: 'Syncs related account devices to the earbuds.',
  ),
  CapabilitySpec(
    14,
    '厂商扩展写 (0x0409)',
    'Vendor write (0x0409)',
    cmds: '0x0409',
    descZh: '厂商保留协议写指令。',
    descEn: 'Reserved vendor write command.',
  ),
  CapabilitySpec(
    15,
    '保留位',
    'Reserved bit',
    descZh: '协议位图保留占位，未绑定读写指令。',
    descEn: 'Reserved bitmap bit without bound commands.',
    reserved: true,
  ),
  CapabilitySpec(
    16,
    '保留位',
    'Reserved bit',
    descZh: '协议位图保留占位，未绑定读写指令。',
    descEn: 'Reserved bitmap bit without bound commands.',
    reserved: true,
  ),
  CapabilitySpec(
    17,
    '当前蓝牙编码',
    'Current codec',
    cmds: '0x0114',
    descZh: '查询当前使用的蓝牙音频编码（AAC / LDAC / LHDC 等）。',
    descEn: 'Reads the active Bluetooth audio codec.',
  ),
  CapabilitySpec(
    18,
    '保留位',
    'Reserved bit',
    descZh: '协议位图保留占位，未绑定读写指令。',
    descEn: 'Reserved bitmap bit without bound commands.',
    reserved: true,
  ),
  CapabilitySpec(
    19,
    '黄金听感',
    'Golden Sound',
    cmds: '0x0115 · 0x0116 · 0x040D · 0x040E',
    descZh: '读取听力补偿曲线并控制黄金听感校准流程。',
    descEn: 'Reads personalized hearing curves and calibration data.',
  ),
  CapabilitySpec(
    20,
    '相机状态同步',
    'Camera state sync',
    cmds: '0x040F',
    descZh: '配合耳机遥控拍照同步手机相机前后台状态。',
    descEn: 'Reports phone camera state for shutter control.',
  ),
  CapabilitySpec(
    21,
    '专注白噪音',
    'Focus audio',
    cmds: '0x0119 · 0x0410',
    descZh: '专注模式音频文件校验与联动状态。',
    descEn: 'Focus mode audio metadata and linkage.',
  ),
  CapabilitySpec(
    22,
    '批量订阅事件',
    'Batch subscriptions',
    cmds: '0x0205',
    descZh: '在单条指令中批量订阅耳机主动推送事件。',
    descEn: 'Subscribes to multiple earbud push events at once.',
  ),
  CapabilitySpec(
    23,
    '扩展调试通道',
    'Debug channel',
    cmds: '0x0F00',
    descZh: '厂商扩展调试指令通道。',
    descEn: 'Vendor extended diagnostics command.',
  ),
  CapabilitySpec(
    24,
    '保留位',
    'Reserved bit',
    descZh: '协议位图保留占位，未绑定读写指令。',
    descEn: 'Reserved bitmap bit without bound commands.',
    reserved: true,
  ),
  CapabilitySpec(
    25,
    '配置备份与恢复',
    'Settings backup',
    cmds: '0x0118 · 0x0411',
    descZh: '读取与恢复黄金听感等个性化备份数据。',
    descEn: 'Backs up and restores personalized earbud records.',
  ),
  CapabilitySpec(
    26,
    '个性化降噪',
    'Personalized ANC',
    cmds: '0x011A · 0x0412',
    descZh: '查询个性化降噪校准记录并启动耳道声学测试。',
    descEn: 'Checks calibration status and runs personalized ANC testing.',
  ),
  CapabilitySpec(
    27,
    '生态互联切换',
    'Ecosystem link',
    cmds: '0x011C · 0x0413',
    descZh: '查询与同步跨设备音频流转及亮屏状态。',
    descEn: 'Coordinates seamless switching across ecosystem devices.',
  ),
  CapabilitySpec(
    28,
    '保留位',
    'Reserved bit',
    descZh: '协议位图保留占位，未绑定读写指令。',
    descEn: 'Reserved bitmap bit without bound commands.',
    reserved: true,
  ),
  CapabilitySpec(
    29,
    '多设备列表',
    'Connected devices',
    cmds: '0x0112 · 0x040B',
    descZh: '读取已连接/已配对设备列表并切换连接状态。',
    descEn: 'Lists dual-connection peers and switches active devices.',
  ),
  CapabilitySpec(
    30,
    '耳道扫描',
    'Ear canal scan',
    cmds: '0x011E · 0x011F · 0x0415',
    descZh: '读取耳道扫描结果与声学滤波数据。',
    descEn: 'Reads ear-canal acoustic scan results and filters.',
  ),
  CapabilitySpec(
    31,
    '检测任务控制',
    'Test task control',
    cmds: '0x040D',
    descZh: '启动或停止耳道扫描、听感或姿态类校准任务。',
    descEn: 'Starts or stops calibration and ear-scan tasks.',
  ),
  CapabilitySpec(
    32,
    '保留位',
    'Reserved bit',
    descZh: '协议位图保留占位，未绑定读写指令。',
    descEn: 'Reserved bitmap bit without bound commands.',
    reserved: true,
  ),
  CapabilitySpec(
    33,
    '提示音风格',
    'Prompt style',
    cmds: '0x0121 · 0x0417',
    descZh: '查询与校验耳机提示音资源包列表。',
    descEn: 'Queries installed prompt tone packs.',
  ),
  CapabilitySpec(
    34,
    '自定义 EQ',
    'Custom EQ',
    cmds: '0x0122 · 0x0418',
    descZh: '读写 6 段或 10 段自定义均衡器曲线。',
    descEn: 'Reads, saves and deletes 6-band or 10-band custom EQ curves.',
  ),
  CapabilitySpec(
    35,
    '主机能力声明',
    'Host capabilities',
    cmds: '0x0419',
    descZh: '手机端向耳机上报支持的协议特性位。',
    descEn: 'Declares phone-side capabilities to the earbuds.',
  ),
  CapabilitySpec(
    36,
    '自由对话恢复时长',
    'Conversation duration',
    cmds: '0x011D · 0x0414',
    descZh: '读写自由对话结束后自动恢复降噪的延迟时间。',
    descEn: 'Configures auto-recovery delay for free-dialog mode.',
  ),
  CapabilitySpec(
    37,
    '支持编码列表',
    'Supported codecs',
    cmds: '0x0123 · 0x041A',
    descZh: '查询耳机支持的全部高清蓝牙编码及切换配置。',
    descEn: 'Queries supported audio codecs and Hi-Res codec selection.',
  ),
  CapabilitySpec(
    38,
    'BassWave 动态低音',
    'BassWave dynamic bass',
    cmds: '0x0124 · 0x041B',
    descZh: '读取与调节 BassWave 动态低音强度档位（通常为 -5 ~ +5）。',
    descEn: 'Reads and adjusts BassWave dynamic bass intensity.',
  ),
  CapabilitySpec(
    39,
    '账号与设备信息',
    'Account & host info',
    cmds: '0x0125 · 0x0127 · 0x041C · 0x041D · 0x041F',
    descZh: '同步账号密钥、息屏广播延迟及主机型号。',
    descEn: 'Syncs account key, screen-off delay and host model.',
  ),
  CapabilitySpec(
    40,
    '颈椎健康姿态',
    'Cervical posture',
    cmds: '0x0126 · 0x0129 · 0x0421 · 0x050A',
    descZh: '颈椎姿态校准、实时角度检测、小时分桶历史及开关（部分型号仅置位未实现，以实测为准）。',
    descEn: 'Posture calibration, live angle, hourly buckets and alerts (some models set this bit without firmware handlers).',
  ),
  CapabilitySpec(
    41,
    '固件升级通道 (EF01)',
    'OTA channel (EF01)',
    cmds: '0xEF01',
    descZh: '厂商 OTA 固件升级指令（OPods 不使用）。',
    descEn: 'Vendor OTA command (never used by OPods).',
  ),
  CapabilitySpec(
    42,
    '固件升级通道 (EF02)',
    'OTA channel (EF02)',
    cmds: '0xEF02',
    descZh: '厂商 OTA 固件升级指令（OPods 不使用）。',
    descEn: 'Vendor OTA command (never used by OPods).',
  ),
  CapabilitySpec(
    43,
    '3D 音源与升级 (EF03)',
    '3D audio source / EF03',
    cmds: '0x041E · 0xEF03',
    descZh: '切换 3D 音频渲染源（耳机端/手机端）及厂商升级通道。',
    descEn: 'Switches 3D audio source (earbuds vs phone) and OTA channel.',
  ),
  CapabilitySpec(
    44,
    '游戏均衡器控制',
    'Game equalizer control',
    cmds: '0x0420',
    descZh: '切换游戏模式专用均衡器。',
    descEn: 'Toggles the dedicated game equalizer.',
  ),
  CapabilitySpec(
    45,
    '会话控制 (0x001C)',
    'Session control (0x001C)',
    cmds: '0x001C',
    descZh: '底层协议会话控制指令。',
    descEn: 'Low-level session control command.',
  ),
  CapabilitySpec(
    46,
    '保留位',
    'Reserved bit',
    descZh: '协议位图保留占位，未绑定读写指令。',
    descEn: 'Reserved bitmap bit without bound commands.',
    reserved: true,
  ),
  CapabilitySpec(
    47,
    '空间音频',
    'Spatial audio',
    cmds: '0x012A · 0x0422',
    descZh: '读取与切换空间音频模式（关闭 / 固定声场 / 头部追踪）。',
    descEn: 'Reads and switches spatial audio mode (off, fixed, head-tracked).',
  ),
  CapabilitySpec(
    48,
    '固件升级通道 (EF04)',
    'OTA channel (EF04)',
    cmds: '0xEF04',
    descZh: '厂商 OTA 固件升级指令（OPods 不使用）。',
    descEn: 'Vendor OTA command (never used by OPods).',
  ),
  CapabilitySpec(
    49,
    '游戏音效强化',
    'Game sound modes',
    cmds: '0x012B · 0x0423',
    descZh: '查询与切换游戏脚步声/场景增强档位。',
    descEn: 'Reads and selects game sound enhancement profiles.',
  ),
  CapabilitySpec(
    50,
    '保留位',
    'Reserved bit',
    descZh: '协议位图保留占位，未绑定读写指令。',
    descEn: 'Reserved bitmap bit without bound commands.',
    reserved: true,
  ),
  CapabilitySpec(
    51,
    'LE Audio 控制',
    'LE Audio control',
    cmds: '0x0424',
    descZh: 'LE Audio 相关模式与状态控制。',
    descEn: 'Controls LE Audio actions and states.',
  ),
  CapabilitySpec(
    52,
    '固件升级通道 (EF06)',
    'OTA channel (EF06)',
    cmds: '0xEF06',
    descZh: '厂商 OTA 固件升级指令（OPods 不使用）。',
    descEn: 'Vendor OTA command (never used by OPods).',
  ),
  CapabilitySpec(
    53,
    '保留位',
    'Reserved bit',
    descZh: '协议位图保留占位，未绑定读写指令。',
    descEn: 'Reserved bitmap bit without bound commands.',
    reserved: true,
  ),
  CapabilitySpec(
    54,
    '三段独立调音',
    'Three-band tuning',
    cmds: '0x012C · 0x041B',
    descZh: '分别调节低频、中频、高频增益。',
    descEn: 'Independently adjusts low, mid and high frequency bands.',
  ),
  CapabilitySpec(
    55,
    'AI 摘要',
    'AI summary',
    cmds: '0x012E · 0x0425 · 0x0426',
    descZh: 'AI 通话摘要状态同步与提示音控制。',
    descEn: 'AI call summary mode and prompt tone linkage.',
  ),
  CapabilitySpec(
    56,
    '批量聚合查询',
    'Batch query',
    cmds: '0x012F',
    descZh: '将多项状态查询打包在单个协议帧内读取。',
    descEn: 'Bundles multiple read queries into a single protocol frame.',
  ),
  CapabilitySpec(
    57,
    '提示音量',
    'Prompt volume',
    cmds: '0x0130 · 0x0427',
    descZh: '读取与调节耳机提示音音量（1–10 级）。',
    descEn: 'Reads and sets earbud alert tone volume (1–10).',
  ),
  CapabilitySpec(
    58,
    'AI 翻译',
    'AI translation',
    cmds: '0x0131 · 0x0428',
    descZh: 'AI 同声传译状态同步与联动控制。',
    descEn: 'AI live translation status and control.',
  ),
  CapabilitySpec(
    59,
    '多设备优先主机',
    'Multipoint host',
    cmds: '0x0132 · 0x0429',
    descZh: '设置优先连接设备并管理历史配对主机。',
    descEn: 'Sets preferred multipoint host and forgets paired hosts.',
  ),
  CapabilitySpec(
    60,
    '会话控制 (0x0014)',
    'Session control (0x0014)',
    cmds: '0x0014',
    descZh: '底层协议会话控制指令。',
    descEn: 'Low-level session control command.',
  ),
  CapabilitySpec(
    61,
    '敲击灵敏度',
    'Tap sensitivity',
    cmds: '0x0133 · 0x042D',
    descZh: '读取与调节触控敲击灵敏度档位。',
    descEn: 'Reads and sets tap sensitivity level.',
  ),
  CapabilitySpec(
    62,
    '多轮对话切换',
    'Multi-turn dialog',
    cmds: '0x042E',
    descZh: '控制连续语音多轮对话状态。',
    descEn: 'Toggles continuous multi-turn voice dialog.',
  ),
  CapabilitySpec(
    63,
    '固件升级通道 (EF07)',
    'OTA channel (EF07)',
    cmds: '0xEF07',
    descZh: '厂商 OTA 固件升级指令（OPods 不使用）。',
    descEn: 'Vendor OTA command (never used by OPods).',
  ),
  CapabilitySpec(
    64,
    'LE / BR 链路切换',
    'LE / BR link switch',
    cmds: '0x0136 · 0x0433 · 0xEF08',
    descZh: '查询与切换 LE Audio 和经典蓝牙链路状态。',
    descEn: 'Reads and toggles LE Audio vs classic Bluetooth link.',
  ),
  CapabilitySpec(
    65,
    '固件升级通道 (EF09)',
    'OTA channel (EF09)',
    cmds: '0xEF09',
    descZh: '厂商 OTA 固件升级指令（OPods 不使用）。',
    descEn: 'Vendor OTA command (never used by OPods).',
  ),
  CapabilitySpec(
    66,
    '头部体感控制',
    'Head gestures',
    cmds: '0x0134 · 0x0431',
    descZh: '读取与配置点头/摇头接听拒接等头部体感映射。',
    descEn: 'Reads and sets head-nod / head-shake gesture mapping.',
  ),
  CapabilitySpec(
    67,
    '语音助手配置',
    'Voice assistant config',
    cmds: '0x0135 · 0x0432 · 0x0435',
    descZh: '配置语音助手触发类型与入耳播放静音策略。',
    descEn: 'Configures voice assistant mode and playback mute flag.',
  ),
  CapabilitySpec(
    68,
    '耳机身份信息',
    'Earbud identity',
    cmds: '0x0117',
    descZh: '读取耳机序列身份信息（涉及隐私，OPods 不读取）。',
    descEn: 'Reads earbud identity fields (redacted / never read by OPods).',
  ),
  CapabilitySpec(
    69,
    '保留位',
    'Reserved bit',
    descZh: '协议位图保留占位，未绑定读写指令。',
    descEn: 'Reserved bitmap bit without bound commands.',
    reserved: true,
  ),
  CapabilitySpec(
    70,
    '固件升级通道 (EF0A)',
    'OTA channel (EF0A)',
    cmds: '0xEF0A',
    descZh: '厂商 OTA 固件升级指令（OPods 不使用）。',
    descEn: 'Vendor OTA command (never used by OPods).',
  ),
];

final Map<int, CapabilitySpec> _specByBit = {
  for (final spec in capabilitySpecs) spec.bit: spec,
};

CapabilitySpec capabilitySpecFor(int bit) =>
    _specByBit[bit] ??
    CapabilitySpec(
      bit,
      '扩展能力位 $bit',
      'Extended bit $bit',
      descZh: '协议位图第 $bit 位，尚未收录具体命令说明。',
      descEn: 'Capability bit $bit without documented commands.',
    );

String eventLabel(int id) => switch (id) {
  0x01 => tr('电量', 'Battery'),
  0x02 => tr('佩戴', 'Wear'),
  0x03 => tr('降噪', 'Noise control'),
  0x04 => tr('贴合度', 'Fit test'),
  0x05 => tr('游戏模式', 'Game mode'),
  0x06 => tr('多设备', 'Multipoint'),
  0x08 => tr('听感/扫描状态', 'Hearing / scan status'),
  0x09 => tr('频响/历史数据流', 'Data stream'),
  0x0A => tr('专注模式', 'Focus mode'),
  0x0B => tr('个性化降噪', 'Personalized ANC'),
  0x0D => tr('关联设备状态', 'Related device info'),
  0x0E => tr('耳道扫描结果', 'Ear scan result'),
  0x0F => tr('公共状态推送', 'Public event'),
  0x10 => tr('语音唤醒音频流', 'Voice wakeup stream'),
  0x11 => tr('提示音列表变更', 'Tone list update'),
  0xF1 => tr('手势触发', 'Gesture event'),
  0xF2 => tr('已配对设备列表（已脱敏）', 'Connected devices (redacted)'),
  0xF3 => tr('厂商扩展事件', 'Vendor event'),
  0xF4 => tr('固件遥测日志（已忽略）', 'Diagnostic telemetry (ignored)'),
  0xF5 => tr('头部体感类型', 'Head gesture type'),
  0xF6 => tr('头部体感测试结果', 'Head gesture test result'),
  0xF7 => tr('语音助手类型', 'Voice assistant type'),
  0xF8 => tr('LE/BR 链路状态', 'LE/BR link state'),
  0xF9 => tr('翻译音频焦点', 'Translate audio focus'),
  _ => tr('未知事件', 'Unknown event'),
};

bool isVendorSdpUuid(String uuid) =>
    !uuid.endsWith('-0000-1000-8000-00805F9B34FB');

String sdpUuidLabel(String uuid) => switch (uuid) {
  '0000079A-D102-11E1-9B23-00025B00A5A5' => tr(
    'Oplus 主控制通道 (079A)',
    'Oplus control channel (079A)',
  ),
  '0000079B-D102-11E1-9B23-00025B00A5A5' => tr(
    'Oplus 录音通道 (079B)',
    'Oplus sound record (079B)',
  ),
  '0000079F-D102-11E1-9B24-00025B00A5A5' => tr(
    '欢律 AI 翻译通道 (079F)',
    'HeyMelody AI translate (079F)',
  ),
  '00001107-D102-11E1-9B23-00025B00A5A5' => tr(
    'Oplus 旧控制通道 (1107)',
    'Legacy Oplus control (1107)',
  ),
  'DF21FE2C-2515-4FDB-8886-F12C4D67927C' => tr(
    'Google Fast Pair 消息流',
    'Google Fast Pair stream',
  ),
  '00001101-0000-1000-8000-00805F9B34FB' => tr(
    '标准串口 SPP (1101)',
    'Serial Port Profile (1101)',
  ),
  '0000110B-0000-1000-8000-00805F9B34FB' => tr('A2DP 音频接收', 'A2DP Sink'),
  '0000110C-0000-1000-8000-00805F9B34FB' => tr('AVRCP 远程控制目标', 'AVRCP Target'),
  '0000110E-0000-1000-8000-00805F9B34FB' => tr(
    'AVRCP 远程控制',
    'AVRCP Controller',
  ),
  '0000111E-0000-1000-8000-00805F9B34FB' => tr('HFP 免提通话', 'Hands-Free (HFP)'),
  '00001108-0000-1000-8000-00805F9B34FB' => tr('HSP 耳机通话', 'Headset (HSP)'),
  '00001200-0000-1000-8000-00805F9B34FB' => tr('PnP 设备信息', 'PnP Information'),
  _ =>
    isVendorSdpUuid(uuid)
        ? tr('厂商自定义通道', 'Vendor service')
        : tr('标准蓝牙服务', 'Bluetooth service'),
};

String? capabilitiesSummary(Devices d) {
  if (!d.isCurrentDeviceOnline) return null;
  final bits = d.capabilities.length;
  final active = _activeAbilities(d).length + _activeSwitches(d).length;
  if (bits == 0 && active == 0) return null;
  return tr('$bits 个功能位 · $active 项已生效', '$bits bits · $active active');
}

enum _BitTone { active, ok, warn, muted }

enum _CapabilityView { reported, active, all, transport }

class _BitStatus {
  const _BitStatus(this.label, this.tone, {this.liveDetail});

  final String label;
  final _BitTone tone;
  final String? liveDetail;
}

class _AbilityItem {
  const _AbilityItem(this.icon, this.title, this.value, {this.detail});

  final IconData icon;
  final String title;
  final String value;
  final String? detail;
}

List<_AbilityItem> _activeAbilities(Devices d) {
  final controls = d.controls;
  final items = <_AbilityItem>[];
  final fw = d.device['firmware'] as String? ?? '';
  if (fw.isNotEmpty) {
    items.add(_AbilityItem(Icons.memory_rounded, tr('固件版本', 'Firmware'), fw));
  }
  final anc = d.value('anc');
  if (anc != null) {
    final modes = d.options('anc').map(noiseModeLabel).toSet().join(' / ');
    items.add(
      _AbilityItem(
        Icons.noise_control_off_rounded,
        tr('降噪控制', 'Noise control'),
        noiseModeLabel(anc),
        detail: modes.isEmpty ? null : tr('支持模式  $modes', 'Modes  $modes'),
      ),
    );
  }
  final cycle = d.value('cycle');
  if (cycle != null) {
    items.add(
      _AbilityItem(
        Icons.sync_rounded,
        tr('长按切换模式', 'Hold cycle'),
        cycleModeLabel(cycle) ?? '$cycle',
      ),
    );
  }
  final eq = activeEqLabel(d);
  if (eq != null) {
    items.add(
      _AbilityItem(
        Icons.equalizer_rounded,
        tr('均衡器预设', 'EQ preset'),
        eq,
        detail: d.curves.isEmpty
            ? null
            : tr(
                '含 ${d.curves.length} 组自定义 EQ',
                '${d.curves.length} custom EQ curves',
              ),
      ),
    );
  } else if (d.curves.isNotEmpty) {
    items.add(
      _AbilityItem(
        Icons.equalizer_rounded,
        tr('自定义 EQ', 'Custom EQ'),
        tr('${d.curves.length} 组', '${d.curves.length} saved'),
      ),
    );
  }
  final boost = d.value('boost');
  if (boost != null) {
    final opts = d.options('boost');
    final range = opts.length >= 2 ? '${opts.first} ~ ${opts.last}' : null;
    items.add(
      _AbilityItem(
        Icons.graphic_eq_rounded,
        tr('BassWave 动态低音', 'BassWave dynamic bass'),
        boost > 0 ? '+$boost' : '$boost',
        detail: range == null ? null : tr('支持范围  $range', 'Range  $range'),
      ),
    );
  }
  if (controls.containsKey('low') ||
      controls.containsKey('mid') ||
      controls.containsKey('high')) {
    String fmt(String k) {
      final v = d.value(k);
      if (v == null) return '—';
      return v > 0 ? '+$v' : '$v';
    }

    items.add(
      _AbilityItem(
        Icons.tune_rounded,
        tr('三段独立调音', 'Three-band tuning'),
        '${fmt('low')} / ${fmt('mid')} / ${fmt('high')}',
      ),
    );
  }
  final spatial = d.value('spatial');
  if (spatial != null) {
    items.add(
      _AbilityItem(
        Icons.spatial_audio_rounded,
        tr('空间音频', 'Spatial audio'),
        spatialNames.labelFor(spatial) ?? '$spatial',
      ),
    );
  }
  final codec = d.value('codec');
  if (codec != null) {
    final supportedMask = d.value('codecs');
    final supported = [
      if (supportedMask != null)
        for (final e in codecNames.entries)
          if (supportedMask & (1 << e.key) != 0) e.value,
    ];
    items.add(
      _AbilityItem(
        Icons.high_quality_rounded,
        tr('蓝牙音频编码', 'Audio codec'),
        codecNames[codec] ?? 'ID $codec',
        detail: supported.isEmpty
            ? null
            : tr(
                '支持编码  ${supported.join(" / ")}',
                'Supported  ${supported.join(" / ")}',
              ),
      ),
    );
  }
  final prompt = d.value('prompt');
  if (prompt != null) {
    items.add(
      _AbilityItem(
        Icons.volume_up_outlined,
        tr('提示音量', 'Prompt volume'),
        '$prompt / 10',
      ),
    );
  }
  if (d.hasPosture) {
    final cal = d.postureState?.calibrated;
    items.add(
      _AbilityItem(
        Icons.accessibility_new_rounded,
        tr('颈椎健康', 'Cervical health'),
        cal == true
            ? tr('已校准', 'Calibrated')
            : cal == false
            ? tr('未校准', 'Uncalibrated')
            : tr('已确认支持', 'Confirmed'),
      ),
    );
  }
  if (controls.containsKey('personal') ||
      controls.containsKey('personalSaved')) {
    final saved = d.value('personalSaved') == 1;
    items.add(
      _AbilityItem(
        Icons.auto_awesome_outlined,
        tr('个性化降噪校准', 'Personalized ANC'),
        saved ? tr('已有记录', 'Calibrated') : tr('未校准', 'Not calibrated'),
      ),
    );
  }
  if (d.device['hearing'] != null) {
    items.add(
      _AbilityItem(
        Icons.hearing_rounded,
        tr('黄金听感曲线', 'Golden Sound curve'),
        tr('已同步', 'Synced'),
      ),
    );
  }
  if (controls.keys.any((k) => k.startsWith('gesture.')) ||
      d.rawGestures.isNotEmpty) {
    final count = d.rawGestures.isNotEmpty
        ? d.rawGestures.length
        : controls.keys.where((k) => k.startsWith('gesture.')).length;
    items.add(
      _AbilityItem(
        Icons.touch_app_outlined,
        tr('手势映射', 'Gestures'),
        tr('$count 项', '$count items'),
      ),
    );
  }
  if (controls.containsKey('fit')) {
    items.add(
      _AbilityItem(
        Icons.hearing_outlined,
        tr('贴合度检测', 'Fit test'),
        tr('可用', 'Ready'),
      ),
    );
  }
  if (controls.containsKey('ring')) {
    items.add(
      _AbilityItem(
        Icons.notifications_active_outlined,
        tr('查找耳机', 'Find earbuds'),
        tr('可用', 'Ready'),
      ),
    );
  }
  if (d.peers.isNotEmpty || controls.containsKey('priority')) {
    items.add(
      _AbilityItem(
        Icons.devices_rounded,
        tr('多设备连接', 'Multipoint'),
        tr('${d.peers.length} 台记录', '${d.peers.length} peers'),
        detail: controls.containsKey('priority')
            ? tr('支持优先主机与移除设备', 'Supports priority host and device removal')
            : null,
      ),
    );
  }
  return items;
}

List<({String key, String name, bool on, bool optIn})> _activeSwitches(
  Devices d,
) {
  final controls = d.controls;
  final enabled = d.discovery.enabled;
  final list = <({String key, String name, bool on, bool optIn})>[];
  for (final entry in switches.entries) {
    final key = entry.key;
    final val = d.value(key);
    if (val == null || !controls.containsKey(key)) continue;
    list.add((
      key: key,
      name: switches.labelFor(key) ?? key,
      on: val == 1,
      optIn: enabled.contains(key),
    ));
  }
  return list;
}

_BitStatus _bitStatus(Devices d, CapabilitySpec spec, List<ProbeItem> probes) {
  final reported = d.capabilities.contains(spec.bit);
  if (!reported) {
    return _BitStatus(tr('未上报', 'Not reported'), _BitTone.muted);
  }
  final controls = d.controls;
  final activeDetail = switch (spec.bit) {
    0 when (d.device['firmware'] as String? ?? '').isNotEmpty => tr(
      '当前固件  ${d.device['firmware']}',
      'Firmware  ${d.device['firmware']}',
    ),
    1
        when ((d.device['parts'] as List?) ?? const []).any(
          (p) => p is Map && p['percent'] != null,
        ) =>
      tr('已读取实时电量', 'Live battery synced'),
    3
        when controls.keys.any((k) => k.startsWith('gesture.')) ||
            d.rawGestures.isNotEmpty =>
      tr(
        '已读取 ${d.rawGestures.isNotEmpty ? d.rawGestures.length : controls.keys.where((k) => k.startsWith('gesture.')).length} 条手势',
        'Gestures synced',
      ),
    4
        when ((d.device['parts'] as List?) ?? const []).any(
          (p) => p is Map && p['wear'] != null,
        ) =>
      tr('已读取佩戴状态', 'Wear state synced'),
    5 when controls.containsKey('ring') => tr('查找响铃可用', 'Chime ready'),
    7 when _activeSwitches(d).isNotEmpty => tr(
      '当前有 ${_activeSwitches(d).length} 个生效开关',
      '${_activeSwitches(d).length} active switches',
    ),
    8 when d.value('anc') != null => tr(
      '当前模式  ${noiseModeLabel(d.value('anc')!)}',
      'Current  ${noiseModeLabel(d.value('anc')!)}',
    ),
    9 when controls.containsKey('fit') => tr('贴合度检测可用', 'Fit test ready'),
    10 when activeEqLabel(d) != null => tr(
      '当前预设  ${activeEqLabel(d)}',
      'Current  ${activeEqLabel(d)}',
    ),
    17 when d.value('codec') != null => tr(
      '当前编码  ${codecNames[d.value('codec')!] ?? d.value('codec')}',
      'Current  ${codecNames[d.value('codec')!] ?? d.value('codec')}',
    ),
    19 when d.device['hearing'] != null || controls.containsKey('golden') => tr(
      '黄金听感数据已同步',
      'Golden Sound active',
    ),
    22 when d.supportedEvents.isNotEmpty => tr(
      '已获取 ${d.supportedEvents.length} 项推送事件',
      '${d.supportedEvents.length} push events',
    ),
    26
        when controls.containsKey('personal') ||
            controls.containsKey('personalSaved') =>
      d.value('personalSaved') == 1
          ? tr('已有个性化降噪校准记录', 'Calibration record found')
          : tr('已启用个性化降噪入口', 'Calibration entry enabled'),
    29 when d.peers.isNotEmpty => tr(
      '已读取 ${d.peers.length} 条多设备记录',
      '${d.peers.length} peers synced',
    ),
    34
        when d.curves.isNotEmpty ||
            ((d.device['bands'] as List?)?.isNotEmpty ?? false) =>
      tr('已启用自定义 EQ（${d.curves.length} 组）', '${d.curves.length} custom curves'),
    37 when d.value('codecs') != null => tr('已读取支持编码掩码', 'Codec list synced'),
    38 when d.value('boost') != null => tr(
      '当前强度  ${d.value('boost')! > 0 ? '+${d.value('boost')}' : d.value('boost')}',
      'Level  ${d.value('boost')}',
    ),
    40 when d.hasPosture => tr('颈椎姿态固件已确认可用', 'Posture firmware confirmed'),
    47 when d.value('spatial') != null => tr(
      '当前模式  ${spatialNames.labelFor(d.value('spatial')!) ?? d.value('spatial')}',
      'Current  ${spatialNames.labelFor(d.value('spatial')!) ?? d.value('spatial')}',
    ),
    54 when controls.containsKey('low') => tr('三段调音已启用', 'Three-band active'),
    57 when d.value('prompt') != null => tr(
      '当前音量  ${d.value('prompt')} / 10',
      'Level  ${d.value('prompt')} / 10',
    ),
    59 when controls.containsKey('priority') => tr(
      '优先主机管理已启用',
      'Priority host active',
    ),
    _ => null,
  };
  if (activeDetail != null) {
    return _BitStatus(
      tr('已生效', 'Active'),
      _BitTone.active,
      liveDetail: activeDetail,
    );
  }
  final measured = probes.where((p) => p.status.measured).toList();
  if (measured.isNotEmpty) {
    if (measured.any((p) => p.status == ProbeStatus.ok)) {
      return _BitStatus(tr('实测可用', 'Verified'), _BitTone.ok);
    }
    if (measured.any((p) => p.status == ProbeStatus.condition)) {
      return _BitStatus(tr('条件未满足', 'Condition'), _BitTone.warn);
    }
    if (measured.every((p) => p.status == ProbeStatus.unsupported)) {
      return _BitStatus(tr('实测不支持', 'Unsupported'), _BitTone.warn);
    }
    if (measured.any((p) => p.status == ProbeStatus.timeout)) {
      return _BitStatus(tr('实测无响应', 'Timed out'), _BitTone.warn);
    }
    return _BitStatus(tr('实测未识别', 'Unrecognized'), _BitTone.muted);
  }
  if (spec.reserved) {
    return _BitStatus(tr('保留位', 'Reserved'), _BitTone.muted);
  }
  return _BitStatus(tr('已上报', 'Reported'), _BitTone.muted);
}

class CapabilitiesPage extends StatefulWidget {
  const CapabilitiesPage({
    super.key,
    required this.d,
    required this.probeName,
    required this.probeStatusLabel,
    this.probeDecoded,
  });

  final Devices d;
  final String Function(String key) probeName;
  final String Function(ProbeStatus status) probeStatusLabel;
  final String? Function(ProbeItem item)? probeDecoded;

  @override
  State<CapabilitiesPage> createState() => _CapabilitiesPageState();
}

class _CapabilitiesPageState extends State<CapabilitiesPage> {
  _CapabilityView _view = _CapabilityView.reported;

  Devices get d => widget.d;

  String _buildSummaryText() {
    final model = d.device['model'] as String? ?? d.displayModel;
    final product = d.device['product'] as String? ?? '';
    final fw = d.device['firmware'] as String? ?? '';
    final bits = d.capabilities.toList()..sort();
    final report = d.discovery;
    final lines = <String>[
      '$model${product.isEmpty ? '' : ' ($product)'}${fw.isEmpty ? '' : ' · FW $fw'}',
      tr(
        '0x0100 功能位 (${bits.length}/${capabilitySpecs.length}): ${bits.join(", ")}',
        '0x0100 capability bits (${bits.length}/${capabilitySpecs.length}): ${bits.join(", ")}',
      ),
      '',
      tr('--- 已上报功能位 ---', '--- Reported capability bits ---'),
      for (final bit in bits)
        () {
          final spec = capabilitySpecFor(bit);
          final probes = report.items.where((i) => i.bit == bit).toList();
          final status = _bitStatus(d, spec, probes);
          final cmd = spec.cmds.isEmpty ? '' : ' [${spec.cmds}]';
          return 'Bit $bit · ${spec.name}$cmd · ${status.label}';
        }(),
      '',
      tr('--- 已生效能力与开关 ---', '--- Active abilities & switches ---'),
      for (final a in _activeAbilities(d)) '${a.title}: ${a.value}',
      for (final sw in _activeSwitches(d))
        '${sw.name} (${sw.key}): ${sw.on ? tr("开", "ON") : tr("关", "OFF")}${sw.optIn ? tr(" [隐藏功能]", " [opt-in]") : ""}',
    ];
    if (d.supportedEvents.isNotEmpty) {
      lines
        ..add('')
        ..add(
          '0x200 Events: ${d.supportedEvents.map((e) => '0x${e.toRadixString(16).toUpperCase().padLeft(2, '0')}').join(', ')}',
        );
    }
    if (d.sdpUuids.isNotEmpty) {
      lines
        ..add('')
        ..add('SDP UUIDs: ${d.sdpUuids.join(', ')}');
    }
    return lines.join('\n');
  }

  Future<void> _copySummary() async {
    await Clipboard.setData(ClipboardData(text: _buildSummaryText()));
    if (!mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(
        SnackBar(content: Text(tr('已复制功能位与能力摘要', 'Capability summary copied'))),
      );
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final online = d.isCurrentDeviceOnline;
      final bits = d.capabilities.toList()..sort();
      final report = d.discovery;
      final abilities = _activeAbilities(d);
      final activeSwitches = _activeSwitches(d);
      final events = d.supportedEvents;
      final sdpUuids = d.sdpUuids;
      final activeCount = abilities.length + activeSwitches.length;
      final allBits = <int>[
        for (final spec in capabilitySpecs) spec.bit,
        for (final b in bits)
          if (!_specByBit.containsKey(b)) b,
      ];
      final okHidden = report.items
          .where(
            (i) =>
                !i.readOnly &&
                i.status == ProbeStatus.ok &&
                !report.enabled.contains(i.key),
          )
          .toList();

      return SettingsScaffold(
        extendBodyBehindAppBar: false,
        title: tr('功能位与固件能力', 'Capability bits & abilities'),
        children: [
          if (!online)
            noticeBanner(
              context,
              tr(
                '连接耳机后可查看实时功能位与已生效能力',
                'Connect your earbuds to inspect capability bits and active abilities.',
              ),
            )
          else ...[
            _overviewCard(
              context,
              reportedCount: bits.length,
              activeCount: activeCount,
              eventCount: events.length,
              sdpCount: sdpUuids.length,
            ),
            const SizedBox(height: 12),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              children: [
                PrismPill(
                  label: tr(
                    '已上报 (${bits.length})',
                    'Reported (${bits.length})',
                  ),
                  selected: _view == _CapabilityView.reported,
                  onTap: () => setState(() => _view = _CapabilityView.reported),
                ),
                PrismPill(
                  label: tr('已生效 ($activeCount)', 'Active ($activeCount)'),
                  selected: _view == _CapabilityView.active,
                  onTap: () => setState(() => _view = _CapabilityView.active),
                ),
                PrismPill(
                  label: tr('全部 71 位', 'All 71 bits'),
                  selected: _view == _CapabilityView.all,
                  onTap: () => setState(() => _view = _CapabilityView.all),
                ),
                PrismPill(
                  label: tr(
                    '事件与通道 (${events.length + sdpUuids.length})',
                    'Events & SDP (${events.length + sdpUuids.length})',
                  ),
                  selected: _view == _CapabilityView.transport,
                  onTap: () =>
                      setState(() => _view = _CapabilityView.transport),
                ),
              ],
            ),
            if (_view == _CapabilityView.reported) ...[
              SectionHeader(
                tr('0x0100 已上报功能位', '0x0100 reported capability bits'),
              ),
              if (bits.isEmpty)
                hint(context, tr('耳机尚未上报能力位', 'No capability data reported.'))
              else ...[
                Panel([
                  for (final bit in bits)
                    _BitRow(
                      key: ValueKey('reported.$bit'),
                      d: d,
                      spec: capabilitySpecFor(bit),
                      probes: report.items.where((i) => i.bit == bit).toList(),
                      probeName: widget.probeName,
                      probeStatusLabel: widget.probeStatusLabel,
                      probeDecoded: widget.probeDecoded,
                    ),
                ]),
                hint(
                  context,
                  tr(
                    '点击任意功能位可展开协议指令、当前状态及实测读数。部分机型会置位但未实现具体固件逻辑，以实测结果为准。',
                    'Tap any bit to inspect protocol commands, live state and probe results. Some models set bits without implementing handlers.',
                  ),
                ),
              ],
            ] else if (_view == _CapabilityView.active) ...[
              SectionHeader(tr('核心能力与状态', 'Core abilities')),
              if (abilities.isEmpty)
                hint(context, tr('暂未读取到核心控制能力', 'No core controls synced yet.'))
              else
                Panel([
                  for (final item in abilities)
                    row(
                      context,
                      item.icon,
                      item.title,
                      value: item.value,
                      detail: item.detail,
                    ),
                ]),
              SectionHeader(
                tr(
                  '当前生效开关 (${activeSwitches.length})',
                  'Active switches (${activeSwitches.length})',
                ),
              ),
              if (activeSwitches.isEmpty)
                hint(context, tr('暂无已读取的开关项', 'No feature switches synced.'))
              else
                Panel([
                  for (final sw in activeSwitches)
                    row(
                      context,
                      switchIcon(sw.key),
                      sw.name,
                      value: sw.on ? tr('开', 'ON') : tr('关', 'OFF'),
                      detail: sw.optIn
                          ? tr('隐藏功能手动开启 · ${sw.key}', 'Opt-in · ${sw.key}')
                          : tr('机型默认 · ${sw.key}', 'Default · ${sw.key}'),
                      color: sw.on ? context.colors.primary : context.faint,
                    ),
                ]),
              if (okHidden.isNotEmpty) ...[
                SectionHeader(
                  tr(
                    '实测可用但未添加 (${okHidden.length})',
                    'Verified, not yet added (${okHidden.length})',
                  ),
                ),
                Panel([
                  for (final item in okHidden)
                    row(
                      context,
                      Icons.add_circle_outline_rounded,
                      widget.probeName(item.key),
                      value: 'Bit ${item.bit}',
                      detail:
                          widget.probeDecoded?.call(item) ??
                          (item.response.isEmpty
                              ? null
                              : tr(
                                  '响应  ${item.response}',
                                  'Reply  ${item.response}',
                                )),
                      color: context.colors.primary,
                    ),
                ]),
                hint(
                  context,
                  tr(
                    '可在「隐藏功能」页面手动勾选添加到控制页。',
                    'Enable any of these manually in Hidden features.',
                  ),
                ),
              ],
            ] else if (_view == _CapabilityView.all) ...[
              SectionHeader(
                tr(
                  '完整协议位图对照 (${bits.length} / ${allBits.length})',
                  'Full bitmap matrix (${bits.length} / ${allBits.length})',
                ),
              ),
              Panel([
                for (final bit in allBits)
                  _BitRow(
                    key: ValueKey('all.$bit'),
                    d: d,
                    spec: capabilitySpecFor(bit),
                    probes: report.items.where((i) => i.bit == bit).toList(),
                    probeName: widget.probeName,
                    probeStatusLabel: widget.probeStatusLabel,
                    probeDecoded: widget.probeDecoded,
                  ),
              ]),
              hint(
                context,
                tr(
                  '高亮项为当前耳机在 0x0100 中声明的能力位，灰色项为未上报，方便直接对照不同机型差异。',
                  'Highlighted rows are declared by 0x0100; dimmed rows are absent on these earbuds.',
                ),
              ),
            ] else ...[
              SectionHeader(
                tr(
                  '0x200 支持推送事件 (${events.length})',
                  '0x200 supported events (${events.length})',
                ),
              ),
              if (events.isEmpty)
                hint(context, tr('耳机尚未上报事件列表', 'No event list reported yet.'))
              else
                Panel([
                  for (final id in events)
                    row(
                      context,
                      id == 0x0A || id == 0xF1 || id == 0xF9
                          ? Icons.bolt_rounded
                          : Icons.radio_button_checked_rounded,
                      eventLabel(id),
                      value:
                          '0x${id.toRadixString(16).toUpperCase().padLeft(2, '0')}',
                      color: id == 0x0A || id == 0xF1 || id == 0xF9
                          ? context.colors.primary
                          : context.faint,
                    ),
                ]),
              SectionHeader(
                tr('经典蓝牙通道（SDP UUID）', 'Bluetooth SDP UUIDs'),
                trailing: d.mock
                    ? null
                    : p.IconButton(
                        tooltip: tr('刷新蓝牙通道', 'Refresh SDP UUIDs'),
                        icon: const Icon(Icons.refresh_rounded),
                        onPressed: d.refreshSdp,
                      ),
              ),
              if (sdpUuids.isEmpty)
                hint(
                  context,
                  tr(
                    '尚未读取到 SDP 服务列表，可点击右上角刷新向耳机发起查询。',
                    'No SDP UUIDs cached yet. Tap refresh above to query.',
                  ),
                )
              else
                Panel([
                  for (final uuid in sdpUuids)
                    row(
                      context,
                      isVendorSdpUuid(uuid)
                          ? Icons.bluetooth_connected_rounded
                          : Icons.bluetooth_rounded,
                      sdpUuidLabel(uuid),
                      detail: uuid,
                      color: isVendorSdpUuid(uuid)
                          ? context.colors.primary
                          : context.faint,
                    ),
                ]),
            ],
          ],
        ],
      );
    },
  );

  Widget _overviewCard(
    BuildContext context, {
    required int reportedCount,
    required int activeCount,
    required int eventCount,
    required int sdpCount,
  }) {
    final colors = context.colors;
    final product = d.device['product'] as String? ?? '';
    final firmware = d.device['firmware'] as String? ?? '';
    final meta = [
      if (d.mock) tr('模拟预览', 'Demo'),
      if (product.isNotEmpty) 'ID $product',
      if (firmware.isNotEmpty) tr('固件 $firmware', 'FW $firmware'),
    ];
    return Panel([
      Row(
        children: [
          p.Surface(
            shape: p.AppShape.all(14),
            color: colors.primary.withValues(alpha: .1),
            child: SizedBox.square(
              dimension: 46,
              child: Icon(Icons.memory_rounded, color: colors.primary),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  d.displayModel,
                  style: context.txt(18, weight: FontWeight.w700),
                ),
                if (meta.isNotEmpty)
                  Text(
                    meta.join(' · '),
                    style: context.txt(13, color: context.faint),
                  ),
              ],
            ),
          ),
        ],
      ),
      const SizedBox(height: 14),
      Text(
        [
          tr(
            '功能位 $reportedCount / ${capabilitySpecs.length}',
            'Bits $reportedCount / ${capabilitySpecs.length}',
          ),
          tr('已生效 $activeCount', 'Active $activeCount'),
          tr('事件 $eventCount', 'Events $eventCount'),
          tr('SDP $sdpCount', 'SDP $sdpCount'),
        ].join('  ·  '),
        style: context.txt(13, color: context.faint),
      ),
      const SizedBox(height: 12),
      Wrap(
        spacing: 8,
        runSpacing: 6,
        children: [
          p.OutlinedButton.icon(
            style: p.ButtonStyle.from(foregroundColor: colors.onSurface),
            onPressed: _copySummary,
            icon: const Icon(Icons.copy_rounded),
            label: Text(tr('复制能力摘要', 'Copy summary')),
          ),
        ],
      ),
    ], inset: 18);
  }
}

class _BitRow extends StatefulWidget {
  const _BitRow({
    super.key,
    required this.d,
    required this.spec,
    required this.probes,
    required this.probeName,
    required this.probeStatusLabel,
    this.probeDecoded,
  });

  final Devices d;
  final CapabilitySpec spec;
  final List<ProbeItem> probes;
  final String Function(String key) probeName;
  final String Function(ProbeStatus status) probeStatusLabel;
  final String? Function(ProbeItem item)? probeDecoded;

  @override
  State<_BitRow> createState() => _BitRowState();
}

class _BitRowState extends State<_BitRow> {
  bool _open = false;

  @override
  Widget build(BuildContext context) {
    final spec = widget.spec;
    final reported = widget.d.capabilities.contains(spec.bit);
    final status = _bitStatus(widget.d, spec, widget.probes);
    final color = switch (status.tone) {
      _BitTone.active || _BitTone.ok => context.colors.primary,
      _BitTone.warn => context.colors.error,
      _BitTone.muted => context.faint,
    };
    final details = <String>[
      if (spec.cmds.isNotEmpty)
        tr('协议指令  ${spec.cmds}', 'Commands  ${spec.cmds}')
      else
        tr('协议指令  无绑定命令', 'Commands  None'),
      if (spec.description.isNotEmpty) spec.description,
      ?status.liveDetail,
      for (final probe in widget.probes.where((i) => i.status.measured))
        () {
          final decoded = widget.probeDecoded?.call(probe);
          final extra = decoded != null
              ? ' · $decoded'
              : probe.response.isNotEmpty
              ? ' · ${probe.response}'
              : probe.status == ProbeStatus.timeout
              ? ' (${probe.elapsedMs} ms)'
              : '';
          return '${widget.probeName(probe.key)}：${widget.probeStatusLabel(probe.status)}$extra';
        }(),
    ];

    final collapsedDetail = [
      status.label,
      if (status.liveDetail != null)
        status.liveDetail!
      else if (spec.cmds.isNotEmpty)
        spec.cmds,
    ].join('  ·  ');

    return row(
      context,
      reported
          ? (spec.reserved ? Icons.circle_outlined : Icons.memory_rounded)
          : Icons.radio_button_unchecked_rounded,
      spec.name,
      value: 'Bit ${spec.bit}',
      detail: _open ? details.join('\n') : collapsedDetail,
      color: color,
      tap: () => setState(() => _open = !_open),
      end: Icon(
        _open ? Icons.expand_less_rounded : Icons.expand_more_rounded,
        color: context.faint,
      ),
    );
  }
}
