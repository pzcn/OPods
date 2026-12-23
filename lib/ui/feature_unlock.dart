import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../discovery.dart';
import '../i18n.dart';
import 'shared.dart';

enum _UnlockGroup {
  noise,
  sound,
  gaming,
  health,
  controls,
  connect;

  String get title => switch (this) {
    _UnlockGroup.noise => tr('降噪与听感', 'Noise & awareness'),
    _UnlockGroup.sound => tr('音质与音效', 'Sound & EQ'),
    _UnlockGroup.gaming => tr('游戏与低延迟', 'Gaming & latency'),
    _UnlockGroup.health => tr('健康与佩戴', 'Health & wear'),
    _UnlockGroup.controls => tr('操控与手势', 'Controls & gestures'),
    _UnlockGroup.connect => tr('连接与防丢', 'Connect & safety'),
  };
}

class _FeatureEntry {
  const _FeatureEntry({
    required this.id,
    required this.group,
    required this.keys,
    required this.requiredBits,
    required this.icon,
    required this.defaultTitle,
    required this.description,
    this.v2RequiredBit,
  });

  final String id;
  final _UnlockGroup group;

  /// Underlying L4 keys ordered from newest protocol version (v2) to oldest (v1).
  final List<String> keys;

  /// Firmware capability bits that can satisfy this feature. Used only to display
  /// non-blocking advisory hints (never exposed as raw bit numbers).
  final Set<int> requiredBits;

  /// When set on a multi-version family, an earbud with official v1 whose firmware
  /// advertises this bit may still opt into v2 via L4.
  final int? v2RequiredBit;

  final IconData icon;
  final (String, String) defaultTitle;
  final (String, String) description;
}

const _catalog = <_FeatureEntry>[
  // 降噪与听感
  _FeatureEntry(
    id: 'spatial',
    group: _UnlockGroup.noise,
    keys: ['spatial', 'surround'],
    requiredBits: {47, 7},
    v2RequiredBit: 47,
    icon: Icons.spatial_audio_rounded,
    defaultTitle: ('空间音频', 'Spatial audio'),
    description: (
      '营造更具空间感的听觉体验，自动适配空间音频或环绕音效',
      'Immersive spatial listening; automatically uses Spatial Audio or Surround sound',
    ),
  ),
  _FeatureEntry(
    id: 'wind',
    group: _UnlockGroup.noise,
    keys: ['windPlus', 'wind'],
    requiredBits: {7},
    icon: Icons.air_rounded,
    defaultTitle: ('防风噪功能', 'Anti-wind noise feature'),
    description: (
      '风噪环境下抑制风声干扰，优先适配新版防风噪',
      'Suppresses wind noise outdoors, preferring the newer mode when available',
    ),
  ),
  _FeatureEntry(
    id: 'personalized',
    group: _UnlockGroup.noise,
    keys: ['personalized'],
    requiredBits: {7, 26},
    icon: Icons.auto_awesome_outlined,
    defaultTitle: ('个性化降噪', 'Personalized noise cancellation'),
    description: (
      '结合耳道结构与贴合度定制专属降噪方案',
      'Tailors noise cancellation to your ear canal and fit',
    ),
  ),
  _FeatureEntry(
    id: 'conversation',
    group: _UnlockGroup.noise,
    keys: ['conversation', 'freeTalk'],
    requiredBits: {7},
    icon: Icons.record_voice_over_outlined,
    defaultTitle: ('对话感知', 'Conversation awareness'),
    description: (
      '说话时自动降低媒体音量或切换通透模式，自动适配对话感知或智能免摘对话',
      'Lowers media volume or enables transparency when speaking',
    ),
  ),

  // 音质与音效
  _FeatureEntry(
    id: 'bass',
    group: _UnlockGroup.sound,
    keys: ['bass'],
    requiredBits: {7, 38, 54},
    icon: Icons.music_note_rounded,
    defaultTitle: ('BassWave™动态低音', 'BassWave™'),
    description: (
      '动态增益低音，并自动联动低音强度或三段调音滑块',
      'Dynamically boosts bass and unlocks its linked intensity sliders',
    ),
  ),
  _FeatureEntry(
    id: 'eq',
    group: _UnlockGroup.sound,
    keys: ['eq'],
    requiredBits: {34},
    icon: Icons.equalizer_rounded,
    defaultTitle: ('自定义均衡器', 'Custom equalizer'),
    description: (
      '自由调节多段频响并保存自定义调音曲线',
      'Create and save custom multi-band EQ curves on the earbuds',
    ),
  ),
  _FeatureEntry(
    id: 'golden',
    group: _UnlockGroup.sound,
    keys: ['golden'],
    requiredBits: {7, 19},
    icon: Icons.hearing_outlined,
    defaultTitle: ('黄金听感', 'Golden Sound'),
    description: (
      '结合耳道结构与听力特征定制音质补偿',
      'Applies personalized ear-canal and hearing sound compensation',
    ),
  ),
  _FeatureEntry(
    id: 'hearingAid',
    group: _UnlockGroup.sound,
    keys: ['hearingAid'],
    requiredBits: {7},
    icon: Icons.hearing_rounded,
    defaultTitle: ('自适应听感', 'Adaptive sound'),
    description: (
      '实时分析耳道与佩戴状态自适应优化听感',
      'Continuously adapts playback to your ear canal and wearing state',
    ),
  ),
  _FeatureEntry(
    id: 'hires',
    group: _UnlockGroup.sound,
    keys: ['hires'],
    requiredBits: {7},
    icon: Icons.hd_outlined,
    defaultTitle: ('Hi-Res 模式', 'Hi-Res mode'),
    description: ('开启高分辨率音频传输模式', 'Enables high-resolution audio transmission'),
  ),
  _FeatureEntry(
    id: 'voice',
    group: _UnlockGroup.sound,
    keys: ['voice'],
    requiredBits: {7},
    icon: Icons.tune_rounded,
    defaultTitle: ('人声增强', 'Vocal enhancement'),
    description: (
      '突出人声清晰度，适合播客与人声曲目',
      'Enhances vocal clarity for music and podcasts',
    ),
  ),
  _FeatureEntry(
    id: 'virtualBass',
    group: _UnlockGroup.sound,
    keys: ['virtualBass'],
    requiredBits: {7},
    icon: Icons.graphic_eq_rounded,
    defaultTitle: ('虚拟低音', 'Virtual bass'),
    description: (
      '增强低频量感与氛围表现',
      'Enhances perceived low-frequency bass response',
    ),
  ),
  _FeatureEntry(
    id: 'autoVolume',
    group: _UnlockGroup.sound,
    keys: ['autoVolume', 'smartVolume'],
    requiredBits: {7},
    icon: Icons.volume_up_outlined,
    defaultTitle: ('自适应音量', 'Adaptive volume'),
    description: (
      '根据环境噪音变化自动调节耳机音量',
      'Automatically adjusts earbud volume based on ambient noise',
    ),
  ),

  // 游戏与低延迟
  _FeatureEntry(
    id: 'gaming',
    group: _UnlockGroup.gaming,
    keys: ['gaming'],
    requiredBits: {7},
    icon: Icons.sports_esports_outlined,
    defaultTitle: ('游戏模式', 'Game mode'),
    description: ('开启耳机游戏模式主开关', 'Master switch for earbud gaming mode'),
  ),
  _FeatureEntry(
    id: 'game',
    group: _UnlockGroup.gaming,
    keys: ['game'],
    requiredBits: {7},
    icon: Icons.sports_esports_outlined,
    defaultTitle: ('游戏低延迟', 'Low game latency'),
    description: ('降低游戏音画传输延迟', 'Reduces audio-video latency while gaming'),
  ),
  _FeatureEntry(
    id: 'gameAudio',
    group: _UnlockGroup.gaming,
    keys: ['gameAudio'],
    requiredBits: {7},
    icon: Icons.surround_sound_outlined,
    defaultTitle: ('游戏音效强化', 'Enhanced sound effects'),
    description: (
      '增强脚步声与枪声等游戏声音细节',
      'Enhances footsteps, gunshots, and other game sound cues',
    ),
  ),
  _FeatureEntry(
    id: 'gameEq',
    group: _UnlockGroup.gaming,
    keys: ['gameEq'],
    requiredBits: {7},
    icon: Icons.graphic_eq_rounded,
    defaultTitle: ('PEL 赛场高清音效', 'Enhanced PEL audio'),
    description: ('针对射击类竞技游戏优化的赛场调音', 'Competitive shooting game EQ profile'),
  ),

  // 健康与佩戴
  _FeatureEntry(
    id: 'posture',
    group: _UnlockGroup.health,
    keys: ['posture'],
    requiredBits: {40},
    icon: Icons.accessibility_new_rounded,
    defaultTitle: ('颈椎健康', 'Neck health'),
    description: (
      '监测低头姿态、校准基准角度并评估颈椎活动度',
      'Tracks head-down posture, calibrates angle, and assesses neck mobility',
    ),
  ),
  _FeatureEntry(
    id: 'wear',
    group: _UnlockGroup.health,
    keys: ['wear'],
    requiredBits: {7},
    icon: Icons.hearing_rounded,
    defaultTitle: ('佩戴检测', 'In-ear detection'),
    description: (
      '摘下耳机自动暂停播放，重新佩戴恢复播放',
      'Pauses playback when removed and resumes when worn again',
    ),
  ),
  _FeatureEntry(
    id: 'adaptiveEar',
    group: _UnlockGroup.health,
    keys: ['adaptiveEar'],
    requiredBits: {7},
    icon: Icons.swap_horiz_rounded,
    defaultTitle: ('左右耳自适应', 'Left/right ear auto-adaptation'),
    description: (
      '自动识别佩戴位置并切换左右声道与快捷手势',
      'Detects which ear each bud is in and adapts audio channels and gestures',
    ),
  ),
  _FeatureEntry(
    id: 'sleep',
    group: _UnlockGroup.health,
    keys: ['sleep'],
    requiredBits: {7},
    icon: Icons.bedtime_outlined,
    defaultTitle: ('入睡暂停音乐播放', 'Pause music playback when asleep'),
    description: (
      '佩戴入睡后自动暂停媒体播放',
      'Automatically pauses music when sleep is detected',
    ),
  ),
  _FeatureEntry(
    id: 'eco',
    group: _UnlockGroup.health,
    keys: ['eco'],
    requiredBits: {7},
    icon: Icons.battery_saver_rounded,
    defaultTitle: ('省电模式', 'Power saving'),
    description: (
      '关闭非必要功能以延长耳机续航时间',
      'Disables non-essential features to extend battery life',
    ),
  ),

  // 操控与手势
  _FeatureEntry(
    id: 'cycleRight',
    group: _UnlockGroup.controls,
    keys: ['cycleRight'],
    requiredBits: {8},
    icon: Icons.sync_rounded,
    defaultTitle: ('左右耳分别长按切换', 'Separate left/right hold cycle'),
    description: (
      '为左耳与右耳独立设置长按切换的降噪模式',
      'Configure different long-press noise mode cycles for left and right buds',
    ),
  ),
  _FeatureEntry(
    id: 'holdVolume',
    group: _UnlockGroup.controls,
    keys: ['holdVolume'],
    requiredBits: {7},
    icon: Icons.volume_up_outlined,
    defaultTitle: ('长按调节音量', 'Adjust the volume with earbud actions'),
    description: (
      '通过长按耳机持续增大或减小媒体音量',
      'Hold either earbud to adjust media volume',
    ),
  ),
  _FeatureEntry(
    id: 'nod',
    group: _UnlockGroup.controls,
    keys: ['nod'],
    requiredBits: {7},
    icon: Icons.face_retouching_natural_rounded,
    defaultTitle: ('点头、摇头控制', 'Head nodding/shaking control'),
    description: (
      '来电时通过点头接听或摇头拒接',
      'Nod to answer or shake your head to decline incoming calls',
    ),
  ),
  _FeatureEntry(
    id: 'voiceCall',
    group: _UnlockGroup.controls,
    keys: ['voiceCall'],
    requiredBits: {7},
    icon: Icons.record_voice_over_rounded,
    defaultTitle: ('来电语音控制', 'Incoming call voice control'),
    description: (
      '来电时通过语音指令直接接听或拒接',
      'Use voice commands to answer or decline incoming calls',
    ),
  ),
  _FeatureEntry(
    id: 'answer',
    group: _UnlockGroup.controls,
    keys: ['answer'],
    requiredBits: {7},
    icon: Icons.call_rounded,
    defaultTitle: ('自动接听', 'Auto-answer'),
    description: (
      '来电时佩戴耳机自动接听通话',
      'Automatically answers incoming calls when wearing the earbuds',
    ),
  ),
  _FeatureEntry(
    id: 'callMic',
    group: _UnlockGroup.controls,
    keys: ['callMic'],
    requiredBits: {7},
    icon: Icons.mic_none_rounded,
    defaultTitle: ('双击麦克风操控', 'Quick earbuds control'),
    description: (
      '通话或会议时通过双击快捷开启或关闭麦克风',
      'Double-tap to mute or unmute the microphone during calls and meetings',
    ),
  ),
  _FeatureEntry(
    id: 'camera',
    group: _UnlockGroup.controls,
    keys: ['camera'],
    requiredBits: {7},
    icon: Icons.camera_alt_outlined,
    defaultTitle: ('遥控拍照', 'Camera control'),
    description: (
      '打开相机时轻敲耳机触发远程拍照',
      'Tap an earbud to trigger the camera shutter remotely',
    ),
  ),
  _FeatureEntry(
    id: 'hiddenGestures',
    group: _UnlockGroup.controls,
    keys: ['hiddenGestures'],
    requiredBits: {3},
    icon: Icons.touch_app_outlined,
    defaultTitle: ('显示隐藏手势', 'Show hidden gestures'),
    description: (
      '在手势页展示耳机上报但默认隐藏的手势槽位',
      'Reveals gesture slots reported by the earbuds that are hidden by default',
    ),
  ),
  _FeatureEntry(
    id: 'gestures',
    group: _UnlockGroup.controls,
    keys: ['gestures'],
    requiredBits: {3},
    icon: Icons.playlist_add_rounded,
    defaultTitle: ('扩展手势动作', 'Extra gesture actions'),
    description: (
      '开放切换设备、音量加减等更多可选手势动作',
      'Adds extra actions such as device switching and volume steps to gesture menus',
    ),
  ),
  _FeatureEntry(
    id: 'phoneLinkGestures',
    group: _UnlockGroup.controls,
    keys: ['phoneLinkGestures'],
    requiredBits: {3},
    icon: Icons.auto_awesome_outlined,
    defaultTitle: ('耳机专注与 AI 快捷手势', 'Zen Mode Air & AI gestures'),
    description: (
      '在手势菜单中开放耳机专注、AI 摘要与 AI 翻译动作',
      'Exposes Zen Mode Air, AI summary, and AI translation gesture bindings',
    ),
  ),

  // 连接与防丢
  _FeatureEntry(
    id: 'dual',
    group: _UnlockGroup.connect,
    keys: ['dual'],
    requiredBits: {7},
    icon: Icons.devices_rounded,
    defaultTitle: ('设备双连', 'Dual connection'),
    description: (
      '允许耳机同时连接两台蓝牙设备并自由切换',
      'Allows connecting to two Bluetooth devices simultaneously',
    ),
  ),
  _FeatureEntry(
    id: 'host',
    group: _UnlockGroup.connect,
    keys: ['host'],
    requiredBits: {59},
    icon: Icons.hub_outlined,
    defaultTitle: ('优先设备与连接管理', 'Preferred device & peer management'),
    description: (
      '查看已配对设备列表、主动切换连接并指定优先播放设备',
      'Manage paired devices, switch connections, and set a preferred device',
    ),
  ),
  _FeatureEntry(
    id: 'lost',
    group: _UnlockGroup.connect,
    keys: ['lost'],
    requiredBits: {7},
    icon: Icons.location_searching_rounded,
    defaultTitle: ('掉落检测', 'Earbud fall detection'),
    description: (
      '检测到耳机意外掉落时播放提示音并发送提醒',
      'Plays a tone and alerts you if an earbud falls out',
    ),
  ),
  _FeatureEntry(
    id: 'phone',
    group: _UnlockGroup.connect,
    keys: ['phone'],
    requiredBits: {7},
    icon: Icons.phonelink_ring_rounded,
    defaultTitle: ('查找手机手势', 'Find phone gesture'),
    description: (
      '通过耳机特定手势触发手机响铃查找',
      'Trigger phone ringing from an earbud gesture',
    ),
  ),
  _FeatureEntry(
    id: 'swift',
    group: _UnlockGroup.connect,
    keys: ['swift'],
    requiredBits: {7},
    icon: Icons.laptop_windows_rounded,
    defaultTitle: ('Windows Swift Pair', 'Windows Swift Pair'),
    description: (
      '靠近 Windows 电脑时支持快速弹窗配对',
      'Enables quick pairing pop-ups with nearby Windows PCs',
    ),
  ),
];

enum _FeatureSource { official, override, upgradeable, optional }

class _ResolvedFeature {
  const _ResolvedFeature({
    required this.entry,
    required this.source,
    required this.title,
    required this.toggleKeys,
    required this.checked,
    required this.locked,
    required this.live,
    required this.firmwareDeclared,
    required this.probeRejected,
  });

  final _FeatureEntry entry;
  final _FeatureSource source;
  final String title;
  final List<String> toggleKeys;
  final bool checked;
  final bool locked;
  final bool live;
  final bool firmwareDeclared;
  final bool probeRejected;
}

bool _isFeatureLive(Devices d, _FeatureEntry entry) {
  switch (entry.id) {
    case 'posture':
      return d.hasPosture;
    case 'eq':
      return d.curves.isNotEmpty ||
          ((d.device['bands'] as List?)?.isNotEmpty ?? false);
    case 'host':
      return d.peers.isNotEmpty || d.controls.containsKey('priority');
    case 'hiddenGestures':
    case 'gestures':
    case 'phoneLinkGestures':
      return d.controls.keys.any((k) => k.startsWith('gesture.'));
    default:
      return entry.keys.any(d.controls.containsKey);
  }
}

String _displayTitle(Devices d, _FeatureEntry entry) {
  if (entry.keys.length > 1) {
    for (final key in entry.keys) {
      if (d.controls.containsKey(key) ||
          d.defaultFeatures.contains(key) ||
          d.overrideFeatures.contains(key)) {
        if (key == 'spatial') return tr('空间音频', 'Spatial audio');
        final label = switches.labelFor(key);
        if (label != null) return label;
      }
    }
  }
  return tr(entry.defaultTitle.$1, entry.defaultTitle.$2);
}

_ResolvedFeature _resolveFeature(Devices d, _FeatureEntry entry) {
  final defaults = d.defaultFeatures;
  final overrides = d.overrideFeatures;
  final enabled = d.discovery.enabled;
  final caps = d.capabilities;
  final hasExplicitSources = defaults.isNotEmpty || overrides.isNotEmpty;

  bool isDefault(String k) {
    if (defaults.contains(k)) return true;
    if (!hasExplicitSources && !overrides.contains(k) && !enabled.contains(k)) {
      if (k == 'posture') return d.hasPosture;
      if (k == 'eq') {
        return d.curves.isNotEmpty ||
            ((d.device['bands'] as List?)?.isNotEmpty ?? false);
      }
      if (k == 'host') {
        return d.controls.containsKey('priority');
      }
      return d.controls.containsKey(k);
    }
    return false;
  }

  bool isOverride(String k) => overrides.contains(k);
  bool isNative(String k) => isDefault(k) || isOverride(k);

  final anyDefault = entry.keys.any(isDefault);
  final anyOverride = entry.keys.any(isOverride);
  final v2Key = entry.keys.first;
  final v2Bit = entry.v2RequiredBit;
  final canUpgradeToV2 =
      entry.keys.length > 1 &&
      v2Bit != null &&
      !isNative(v2Key) &&
      entry.keys.skip(1).any(isNative) &&
      caps.contains(v2Bit);

  final live = _isFeatureLive(d, entry);
  final firmwareDeclared =
      caps.isEmpty || entry.requiredBits.any(caps.contains);

  final probeByKey = {for (final item in d.discovery.items) item.key: item};

  if (canUpgradeToV2) {
    final unlocked = enabled.contains(v2Key);
    final probe = probeByKey[v2Key];
    final rejected =
        probe != null &&
        (probe.status == ProbeStatus.unsupported ||
            probe.status == ProbeStatus.timeout ||
            probe.status == ProbeStatus.unknown);
    return _ResolvedFeature(
      entry: entry,
      source: _FeatureSource.upgradeable,
      title: _displayTitle(d, entry),
      toggleKeys: [v2Key],
      checked: unlocked,
      locked: false,
      live: d.controls.containsKey(v2Key),
      firmwareDeclared: true,
      probeRejected: rejected,
    );
  }

  if (anyDefault || anyOverride) {
    return _ResolvedFeature(
      entry: entry,
      source: anyDefault ? _FeatureSource.official : _FeatureSource.override,
      title: _displayTitle(d, entry),
      toggleKeys: const [],
      checked: true,
      locked: true,
      live: live,
      firmwareDeclared: firmwareDeclared,
      probeRejected: false,
    );
  }

  // Non-default feature: for Spatial Audio, toggling ['spatial'] drives v2-first
  // negotiation with automatic v1 fallback in Rust; disabling clears both keys.
  final toggleKeys = entry.id == 'spatial'
      ? (enabled.contains('surround') ? ['spatial', 'surround'] : ['spatial'])
      : entry.keys;
  final checked = entry.keys.any(enabled.contains);
  final measured = [
    for (final k in entry.keys)
      if (probeByKey[k] case final item? when item.status.measured) item,
  ];
  final probeRejected =
      measured.isNotEmpty &&
      measured.every(
        (i) =>
            i.status == ProbeStatus.unsupported ||
            i.status == ProbeStatus.timeout ||
            i.status == ProbeStatus.unknown,
      );

  return _ResolvedFeature(
    entry: entry,
    source: _FeatureSource.optional,
    title: _displayTitle(d, entry),
    toggleKeys: toggleKeys,
    checked: checked,
    locked: false,
    live: live,
    firmwareDeclared: firmwareDeclared,
    probeRejected: probeRejected,
  );
}

int countUserUnlockedFeatures(Devices d) {
  if (!d.isCurrentDeviceOnline) return 0;
  var count = 0;
  for (final entry in _catalog) {
    final resolved = _resolveFeature(d, entry);
    if (!resolved.locked && resolved.checked) count++;
  }
  return count;
}

Future<void> openFeatureUnlock(BuildContext context, Devices d) {
  final id = d.currentDeviceId.toLowerCase();
  return Navigator.of(context).push(
    MaterialPageRoute<void>(
      builder: (_) => _FeatureUnlockPage(d: d, deviceId: id),
    ),
  );
}

class _FeatureUnlockPage extends StatelessWidget {
  const _FeatureUnlockPage({required this.d, required this.deviceId});

  final Devices d;
  final String deviceId;

  Widget _badge(
    BuildContext context,
    String text, {
    required Color bg,
    required Color fg,
  }) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 2),
    decoration: BoxDecoration(
      color: bg,
      borderRadius: BorderRadius.circular(999),
    ),
    child: Text(
      text,
      maxLines: 1,
      overflow: TextOverflow.ellipsis,
      style: context.txt(11, weight: FontWeight.w600, color: fg),
    ),
  );

  Widget _featureRow(BuildContext context, _ResolvedFeature f) {
    final c = context.colors;
    final scanning = d.discovery.running;
    final canToggle = !f.locked && d.canDiscover && !scanning;

    Widget? tag;
    String? advisory;
    switch (f.source) {
      case _FeatureSource.official:
        tag = _badge(
          context,
          tr('官方默认', 'Official'),
          bg: c.surfaceContainerHighest,
          fg: context.faint,
        );
      case _FeatureSource.override:
        tag = _badge(
          context,
          tr('OPods 适配', 'OPods'),
          bg: c.primaryContainer,
          fg: c.onPrimaryContainer,
        );
      case _FeatureSource.upgradeable:
        tag = _badge(
          context,
          f.checked
              ? (f.live
                    ? tr('高阶版已生效', 'Enhanced active')
                    : tr('尝试高阶版', 'Enhanced enabled'))
              : tr('可升级高阶版', 'Enhanced available'),
          bg: f.checked ? c.primaryContainer : c.surfaceContainerHighest,
          fg: f.checked ? c.onPrimaryContainer : context.faint,
        );
        advisory = f.checked && !f.live && (d.controlsReady || f.probeRejected)
            ? tr(
                '已开启高阶版尝试，耳机暂未响应（仍保留基础版）',
                'Enhanced mode requested; earbuds have not responded yet (base version remains active)',
              )
            : tr(
                '当前已默认支持基础版，开启可尝试解锁更高版本能力',
                'Base version is supported natively; turn on to try the enhanced version',
              );
      case _FeatureSource.optional:
        if (f.checked) {
          if (f.live) {
            tag = _badge(
              context,
              tr('已生效', 'Active'),
              bg: c.primaryContainer,
              fg: c.onPrimaryContainer,
            );
          } else if (!f.firmwareDeclared) {
            tag = _badge(
              context,
              tr('固件未声明', 'Not advertised'),
              bg: c.errorContainer,
              fg: c.onErrorContainer,
            );
            advisory = tr(
              '已保持开启，但当前固件未声明支持此功能，可能不会生效',
              'Kept on, though this firmware does not advertise support for this feature',
            );
          } else if (d.controlsReady || f.probeRejected) {
            tag = _badge(
              context,
              tr('未响应', 'No response'),
              bg: c.errorContainer,
              fg: c.onErrorContainer,
            );
            advisory = tr(
              '已保持开启，但耳机暂未返回该功能（可能不支持）',
              'Kept on, though the earbuds have not responded for this feature',
            );
          } else {
            tag = _badge(
              context,
              tr('同步中', 'Syncing'),
              bg: c.surfaceContainerHighest,
              fg: context.faint,
            );
          }
        } else if (!f.firmwareDeclared) {
          advisory = tr(
            '当前固件未声明支持，开启后可能无效',
            'Not advertised by this firmware; enabling may have no effect',
          );
        }
    }

    final description = tr(f.entry.description.$1, f.entry.description.$2);
    void toggle(bool next) {
      if (!canToggle) return;
      final keys =
          !next &&
              f.source == _FeatureSource.optional &&
              f.entry.id == 'spatial'
          ? ['spatial', 'surround']
          : f.toggleKeys;
      d.selectFeatures(keys, next);
    }

    final switchWidget = p.Switch(
      key: ValueKey('unlock.${f.entry.id}'),
      semanticLabel: f.title,
      value: f.checked,
      onChanged: canToggle ? toggle : null,
    );

    return p.PressSurface(
      fill: Colors.transparent,
      shape: p.AppShape.all(0),
      onPressed: canToggle ? () => toggle(!f.checked) : null,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
        child: Row(
          crossAxisAlignment: CrossAxisAlignment.center,
          children: [
            settingIcon(context, f.entry.icon),
            const SizedBox(width: 12),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Wrap(
                    spacing: 8,
                    runSpacing: 4,
                    crossAxisAlignment: WrapCrossAlignment.center,
                    children: [
                      Text(
                        f.title,
                        style: context.txt(15.5, weight: FontWeight.w500),
                      ),
                      ?tag,
                    ],
                  ),
                  const SizedBox(height: 3),
                  Text(
                    description,
                    style: context.txt(12.5, color: context.faint),
                  ),
                  if (advisory != null) ...[
                    const SizedBox(height: 4),
                    Text(
                      advisory,
                      style: context.txt(
                        12,
                        weight: FontWeight.w500,
                        color: f.source == _FeatureSource.upgradeable
                            ? c.primary
                            : c.error,
                      ),
                    ),
                  ],
                ],
              ),
            ),
            const SizedBox(width: 12),
            f.locked
                ? Opacity(opacity: 0.55, child: switchWidget)
                : switchWidget,
          ],
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (ctx, _) {
      final changed = deviceId != d.currentDeviceId.toLowerCase();
      final online = !changed && d.isCurrentDeviceOnline;
      final resolved = online
          ? [for (final e in _catalog) _resolveFeature(d, e)]
          : const <_ResolvedFeature>[];
      return SettingsScaffold(
        title: tr('功能解锁', 'Feature unlock'),
        actions: [
          if (online &&
              d.discovery.enabled.isNotEmpty &&
              d.canDiscover &&
              !d.discovery.running)
            Padding(
              padding: const EdgeInsets.only(right: 8),
              child: p.TextButton(
                onPressed: () => d.selectFeature('*', false),
                child: Text(tr('恢复默认', 'Reset')),
              ),
            ),
        ],
        children: [
          if (changed)
            unavailableContent(
              ctx,
              tr(
                '连接已变化，请返回后重新打开',
                'Connection changed. Go back and reopen this page.',
              ),
            )
          else if (!online)
            unavailableContent(
              ctx,
              tr(
                '请先连接耳机后再管理该耳机专属的功能解锁配置',
                'Connect your earbuds to manage feature unlocks for this device.',
              ),
            )
          else ...[
            Panel([
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 14, 16, 14),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      d.displayModel,
                      style: ctx.txt(16, weight: FontWeight.w700),
                    ),
                    const SizedBox(height: 4),
                    Text(
                      tr(
                        '配置独立保存在当前耳机下。默认支持的功能保持开启；手动解锁的功能仅做增补，实际是否生效取决于耳机固件支持。',
                        'Saved per earbud. Default features stay on; manual unlocks are additive and take effect when supported by the earbud firmware.',
                      ),
                      style: ctx.txt(12.5, color: ctx.faint),
                    ),
                  ],
                ),
              ),
            ]),
            if (d.discovery.running) ...[
              const SizedBox(height: 10),
              hint(
                ctx,
                tr(
                  '调试探测正在进行中，完成后即可切换功能解锁',
                  'Wait for the debug probe scan to finish before changing unlocks.',
                ),
              ),
            ],
            for (final group in _UnlockGroup.values) ...[
              SectionHeader(group.title),
              Panel([
                for (final (i, item)
                    in resolved
                        .where((f) => f.entry.group == group)
                        .indexed) ...[
                  if (i > 0)
                    Divider(
                      indent: 16,
                      endIndent: 16,
                      height: 1,
                      thickness: 0.6,
                      color: ctx.hair,
                    ),
                  _featureRow(ctx, item),
                ],
              ]),
            ],
          ],
        ],
      );
    },
  );
}
