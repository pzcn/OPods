import 'dart:async' show unawaited;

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
  /// non-blocking status tags (never exposed as raw bit numbers).
  final Set<int> requiredBits;

  /// When set on a multi-version family, an earbud with default v1 whose firmware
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
    description: ('空间音频 / 环绕音效协议入口', 'Spatial audio / surround protocol entry'),
  ),
  _FeatureEntry(
    id: 'wind',
    group: _UnlockGroup.noise,
    keys: ['windPlus', 'wind'],
    requiredBits: {7},
    icon: Icons.air_rounded,
    defaultTitle: ('防风噪功能', 'Anti-wind noise feature'),
    description: ('防风噪协议入口', 'Wind noise reduction protocol entry'),
  ),
  _FeatureEntry(
    id: 'personalized',
    group: _UnlockGroup.noise,
    keys: ['personalized'],
    requiredBits: {7, 26},
    icon: Icons.auto_awesome_outlined,
    defaultTitle: ('个性化降噪', 'Personalized noise cancellation'),
    description: ('个性化降噪协议入口', 'Personalized ANC protocol entry'),
  ),
  _FeatureEntry(
    id: 'conversation',
    group: _UnlockGroup.noise,
    keys: ['conversation', 'freeTalk'],
    requiredBits: {7},
    icon: Icons.record_voice_over_outlined,
    defaultTitle: ('对话感知', 'Conversation awareness'),
    description: (
      '对话感知 / 智能免摘协议入口',
      'Conversation awareness / free-talk protocol entry',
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
    description: ('动态低音及关联滑块协议入口', 'BassWave & linked sliders protocol entry'),
  ),
  _FeatureEntry(
    id: 'eq',
    group: _UnlockGroup.sound,
    keys: ['eq'],
    requiredBits: {34},
    icon: Icons.equalizer_rounded,
    defaultTitle: ('自定义均衡器', 'Custom equalizer'),
    description: ('多段自定义均衡器协议入口', 'Custom multi-band EQ protocol entry'),
  ),
  _FeatureEntry(
    id: 'golden',
    group: _UnlockGroup.sound,
    keys: ['golden'],
    requiredBits: {7, 19},
    icon: Icons.hearing_outlined,
    defaultTitle: ('黄金听感', 'Golden Sound'),
    description: ('黄金听感协议入口', 'Golden Sound protocol entry'),
  ),
  _FeatureEntry(
    id: 'hearingAid',
    group: _UnlockGroup.sound,
    keys: ['hearingAid'],
    requiredBits: {7},
    icon: Icons.hearing_rounded,
    defaultTitle: ('自适应听感', 'Adaptive sound'),
    description: ('自适应听感协议入口', 'Adaptive sound protocol entry'),
  ),
  _FeatureEntry(
    id: 'hires',
    group: _UnlockGroup.sound,
    keys: ['hires'],
    requiredBits: {7},
    icon: Icons.hd_outlined,
    defaultTitle: ('Hi-Res 模式', 'Hi-Res mode'),
    description: ('高解析音频协议入口', 'Hi-Res audio protocol entry'),
  ),
  _FeatureEntry(
    id: 'voice',
    group: _UnlockGroup.sound,
    keys: ['voice'],
    requiredBits: {7},
    icon: Icons.tune_rounded,
    defaultTitle: ('人声增强', 'Vocal enhancement'),
    description: ('人声增强协议入口', 'Vocal enhancement protocol entry'),
  ),
  _FeatureEntry(
    id: 'virtualBass',
    group: _UnlockGroup.sound,
    keys: ['virtualBass'],
    requiredBits: {7},
    icon: Icons.graphic_eq_rounded,
    defaultTitle: ('虚拟低音', 'Virtual bass'),
    description: ('虚拟低音协议入口', 'Virtual bass protocol entry'),
  ),
  _FeatureEntry(
    id: 'autoVolume',
    group: _UnlockGroup.sound,
    keys: ['autoVolume', 'smartVolume'],
    requiredBits: {7},
    icon: Icons.volume_up_outlined,
    defaultTitle: ('自适应音量', 'Adaptive volume'),
    description: ('自适应音量协议入口', 'Adaptive volume protocol entry'),
  ),

  // 游戏与低延迟
  _FeatureEntry(
    id: 'gaming',
    group: _UnlockGroup.gaming,
    keys: ['gaming'],
    requiredBits: {7},
    icon: Icons.sports_esports_outlined,
    defaultTitle: ('游戏模式', 'Game mode'),
    description: ('游戏模式开关协议入口', 'Game mode switch protocol entry'),
  ),
  _FeatureEntry(
    id: 'game',
    group: _UnlockGroup.gaming,
    keys: ['game'],
    requiredBits: {7},
    icon: Icons.sports_esports_outlined,
    defaultTitle: ('游戏低延迟', 'Low game latency'),
    description: ('游戏低延迟协议入口', 'Low-latency gaming protocol entry'),
  ),
  _FeatureEntry(
    id: 'gameAudio',
    group: _UnlockGroup.gaming,
    keys: ['gameAudio'],
    requiredBits: {7},
    icon: Icons.surround_sound_outlined,
    defaultTitle: ('游戏音效强化', 'Enhanced sound effects'),
    description: ('游戏音效强化协议入口', 'Enhanced game audio protocol entry'),
  ),
  _FeatureEntry(
    id: 'gameEq',
    group: _UnlockGroup.gaming,
    keys: ['gameEq'],
    requiredBits: {7},
    icon: Icons.graphic_eq_rounded,
    defaultTitle: ('PEL 赛场高清音效', 'Enhanced PEL audio'),
    description: ('赛场音效协议入口', 'PEL audio EQ protocol entry'),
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
      '颈椎监测与校准协议入口',
      'Posture tracking & calibration protocol entry',
    ),
  ),
  _FeatureEntry(
    id: 'wear',
    group: _UnlockGroup.health,
    keys: ['wear'],
    requiredBits: {7},
    icon: Icons.hearing_rounded,
    defaultTitle: ('佩戴检测', 'In-ear detection'),
    description: ('入耳佩戴检测协议入口', 'In-ear detection protocol entry'),
  ),
  _FeatureEntry(
    id: 'adaptiveEar',
    group: _UnlockGroup.health,
    keys: ['adaptiveEar'],
    requiredBits: {7},
    icon: Icons.swap_horiz_rounded,
    defaultTitle: ('左右耳自适应', 'Left/right ear auto-adaptation'),
    description: ('左右耳自适应协议入口', 'Left/right ear adaptation protocol entry'),
  ),
  _FeatureEntry(
    id: 'sleep',
    group: _UnlockGroup.health,
    keys: ['sleep'],
    requiredBits: {7},
    icon: Icons.bedtime_outlined,
    defaultTitle: ('入睡暂停音乐播放', 'Pause music playback when asleep'),
    description: ('入睡暂停播放协议入口', 'Sleep auto-pause protocol entry'),
  ),
  _FeatureEntry(
    id: 'eco',
    group: _UnlockGroup.health,
    keys: ['eco'],
    requiredBits: {7},
    icon: Icons.battery_saver_rounded,
    defaultTitle: ('省电模式', 'Power saving'),
    description: ('省电模式协议入口', 'Power saving protocol entry'),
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
      '右耳独立长按切换协议入口',
      'Separate right-ear hold cycle protocol entry',
    ),
  ),
  _FeatureEntry(
    id: 'holdVolume',
    group: _UnlockGroup.controls,
    keys: ['holdVolume'],
    requiredBits: {7},
    icon: Icons.volume_up_outlined,
    defaultTitle: ('长按调节音量', 'Adjust the volume with earbud actions'),
    description: ('长按调节音量协议入口', 'Hold-to-adjust volume protocol entry'),
  ),
  _FeatureEntry(
    id: 'nod',
    group: _UnlockGroup.controls,
    keys: ['nod'],
    requiredBits: {7},
    icon: Icons.face_retouching_natural_rounded,
    defaultTitle: ('点头、摇头控制', 'Head nodding/shaking control'),
    description: ('点头 / 摇头控制协议入口', 'Head gesture control protocol entry'),
  ),
  _FeatureEntry(
    id: 'voiceCall',
    group: _UnlockGroup.controls,
    keys: ['voiceCall'],
    requiredBits: {7},
    icon: Icons.record_voice_over_rounded,
    defaultTitle: ('来电语音控制', 'Incoming call voice control'),
    description: ('来电语音接拒协议入口', 'Voice call control protocol entry'),
  ),
  _FeatureEntry(
    id: 'answer',
    group: _UnlockGroup.controls,
    keys: ['answer'],
    requiredBits: {7},
    icon: Icons.call_rounded,
    defaultTitle: ('自动接听', 'Auto-answer'),
    description: ('来电自动接听协议入口', 'Auto-answer protocol entry'),
  ),
  _FeatureEntry(
    id: 'callMic',
    group: _UnlockGroup.controls,
    keys: ['callMic'],
    requiredBits: {7},
    icon: Icons.mic_none_rounded,
    defaultTitle: ('双击麦克风操控', 'Quick earbuds control'),
    description: ('通话双击麦克风协议入口', 'Call mic gesture protocol entry'),
  ),
  _FeatureEntry(
    id: 'camera',
    group: _UnlockGroup.controls,
    keys: ['camera'],
    requiredBits: {7},
    icon: Icons.camera_alt_outlined,
    defaultTitle: ('遥控拍照', 'Camera control'),
    description: ('遥控拍照协议入口', 'Camera control protocol entry'),
  ),
  _FeatureEntry(
    id: 'hiddenGestures',
    group: _UnlockGroup.controls,
    keys: ['hiddenGestures'],
    requiredBits: {3},
    icon: Icons.touch_app_outlined,
    defaultTitle: ('显示隐藏手势', 'Show hidden gestures'),
    description: (
      '展示固件上报的隐藏手势槽位',
      'Show hidden gesture slots reported by firmware',
    ),
  ),
  _FeatureEntry(
    id: 'gestures',
    group: _UnlockGroup.controls,
    keys: ['gestures'],
    requiredBits: {3},
    icon: Icons.playlist_add_rounded,
    defaultTitle: ('扩展手势动作', 'Extra gesture actions'),
    description: ('开放更多协议手势动作编号', 'Expose extra protocol gesture actions'),
  ),
  _FeatureEntry(
    id: 'phoneLinkGestures',
    group: _UnlockGroup.controls,
    keys: ['phoneLinkGestures'],
    requiredBits: {3},
    icon: Icons.auto_awesome_outlined,
    defaultTitle: ('耳机专注与 AI 快捷手势', 'Zen Mode Air & AI gestures'),
    description: (
      '开放专注与 AI 协议手势编号',
      'Expose Zen Mode Air & AI protocol gestures',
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
    description: ('设备双连协议入口', 'Dual connection protocol entry'),
  ),
  _FeatureEntry(
    id: 'host',
    group: _UnlockGroup.connect,
    keys: ['host'],
    requiredBits: {59},
    icon: Icons.hub_outlined,
    defaultTitle: ('优先设备与连接管理', 'Preferred device & peer management'),
    description: (
      '配对列表与优先设备协议入口',
      'Peer list & preferred device protocol entry',
    ),
  ),
  _FeatureEntry(
    id: 'lost',
    group: _UnlockGroup.connect,
    keys: ['lost'],
    requiredBits: {7},
    icon: Icons.location_searching_rounded,
    defaultTitle: ('掉落检测', 'Earbud fall detection'),
    description: ('耳机掉落检测协议入口', 'Fall detection protocol entry'),
  ),
  _FeatureEntry(
    id: 'phone',
    group: _UnlockGroup.connect,
    keys: ['phone'],
    requiredBits: {7},
    icon: Icons.phonelink_ring_rounded,
    defaultTitle: ('查找手机手势', 'Find phone gesture'),
    description: ('手势查找手机协议入口', 'Find phone gesture protocol entry'),
  ),
  _FeatureEntry(
    id: 'swift',
    group: _UnlockGroup.connect,
    keys: ['swift'],
    requiredBits: {7},
    icon: Icons.laptop_windows_rounded,
    defaultTitle: ('Windows Swift Pair', 'Windows Swift Pair'),
    description: ('Windows 快速配对协议入口', 'Windows Swift Pair protocol entry'),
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
    required this.probeOk,
    required this.probeCondition,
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
  final bool probeOk;
  final bool probeCondition;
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
    final probeOk = probe?.status == ProbeStatus.ok;
    final probeCondition = probe?.status == ProbeStatus.condition;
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
      probeOk: probeOk,
      probeCondition: probeCondition,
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
      probeOk: false,
      probeCondition: false,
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
  final probeOk = measured.any((i) => i.status == ProbeStatus.ok);
  final probeCondition =
      !probeOk && measured.any((i) => i.status == ProbeStatus.condition);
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
    probeOk: probeOk,
    probeCondition: probeCondition,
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

Future<void> openFeatureUnlock(BuildContext context, Devices d) async {
  if (!context.mounted || ModalRoute.of(context)?.isCurrent == false) return;
  final id = d.currentDeviceId.toLowerCase();
  final session = d.session;
  if (!d.featureUnlockAccepted) {
    final confirmed = await confirmAction(
      context,
      title: tr('免责声明', 'Disclaimer'),
      message: tr(
        '此页面仅为蓝牙协议解析入口，不保证当前耳机存在对应功能，开启后不保证任何效果，且可能导致异常或耗电增加。继续使用即表示自行承担全部后果。',
        'This page exposes protocol-parsed entries only. Feature support and effects are not guaranteed, and enabling items may cause unexpected behavior or extra battery drain. Continue at your own risk.',
      ),
      action: tr('同意并继续', 'Agree & continue'),
    );
    if (confirmed != true ||
        !context.mounted ||
        d.session != session ||
        d.currentDeviceId.toLowerCase() != id) {
      return;
    }
    unawaited(d.setFeatureUnlockAccepted(true));
  }
  await Navigator.of(context).push(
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

  Future<void> _toggleDisclaimer(BuildContext context, bool next) async {
    final session = d.session;
    bool isCurrent() =>
        context.mounted &&
        d.session == session &&
        d.currentDeviceId.toLowerCase() == deviceId &&
        d.isCurrentDeviceOnline;
    if (!isCurrent() || d.discovery.running) return;
    if (next) {
      await d.setFeatureUnlockAccepted(true);
      return;
    }
    if (d.discovery.enabled.isNotEmpty) {
      if (!d.canDiscover) return;
      final confirmed = await confirmAction(
        context,
        title: tr('撤回免责声明？', 'Withdraw agreement?'),
        message: tr(
          '取消勾选将隐藏列表，并清空当前耳机所有手动开启项，恢复默认配置。',
          'Unchecking hides the list and resets all manually enabled items on these earbuds to defaults.',
        ),
        action: tr('恢复默认并隐藏', 'Reset & hide'),
        destructive: true,
      );
      if (confirmed != true ||
          !isCurrent() ||
          !d.canDiscover ||
          d.discovery.running) {
        return;
      }
      await d.selectFeature('*', false);
      if (!isCurrent() || d.problem != null) return;
    }
    await d.setFeatureUnlockAccepted(false);
  }

  Widget _featureRow(BuildContext context, _ResolvedFeature f) {
    final c = context.colors;
    final scanning = d.discovery.running;
    final canToggle = !f.locked && d.canDiscover && !scanning;

    Widget? tag;
    switch (f.source) {
      case _FeatureSource.official:
        tag = _badge(
          context,
          tr('默认', 'Default'),
          bg: c.surfaceContainerHighest,
          fg: context.faint,
        );
      case _FeatureSource.override:
        tag = _badge(
          context,
          tr('内置适配', 'Preset'),
          bg: c.primaryContainer,
          fg: c.onPrimaryContainer,
        );
      case _FeatureSource.upgradeable:
        if (f.checked) {
          if (f.live) {
            tag = _badge(
              context,
              tr('高阶已响应', 'v2 replied'),
              bg: c.primaryContainer,
              fg: c.onPrimaryContainer,
            );
          } else if (d.controlsReady || f.probeRejected) {
            tag = _badge(
              context,
              tr('高阶未响应', 'v2 no reply'),
              bg: c.errorContainer,
              fg: c.onErrorContainer,
            );
          } else {
            tag = _badge(
              context,
              tr('同步中', 'Syncing'),
              bg: c.surfaceContainerHighest,
              fg: context.faint,
            );
          }
        } else if (f.probeRejected) {
          tag = _badge(
            context,
            tr('高阶未响应', 'v2 no reply'),
            bg: c.errorContainer,
            fg: c.onErrorContainer,
          );
        } else {
          tag = _badge(
            context,
            tr('有高阶协议', 'v2 protocol'),
            bg: c.surfaceContainerHighest,
            fg: context.faint,
          );
        }
      case _FeatureSource.optional:
        if (f.checked) {
          if (f.live) {
            tag = _badge(
              context,
              tr('已响应', 'Replied'),
              bg: c.primaryContainer,
              fg: c.onPrimaryContainer,
            );
          } else if (!f.firmwareDeclared) {
            tag = _badge(
              context,
              tr('未声明', 'Unadvertised'),
              bg: c.errorContainer,
              fg: c.onErrorContainer,
            );
          } else if (d.controlsReady || f.probeRejected) {
            tag = _badge(
              context,
              tr('未响应', 'No reply'),
              bg: c.errorContainer,
              fg: c.onErrorContainer,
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
          tag = _badge(
            context,
            tr('未声明', 'Unadvertised'),
            bg: c.errorContainer,
            fg: c.onErrorContainer,
          );
        } else if (f.probeRejected) {
          tag = _badge(
            context,
            tr('未响应', 'No reply'),
            bg: c.errorContainer,
            fg: c.onErrorContainer,
          );
        } else if (f.probeCondition) {
          tag = _badge(
            context,
            tr('条件受限', 'Restricted'),
            bg: c.surfaceContainerHighest,
            fg: context.faint,
          );
        } else if (f.probeOk) {
          tag = _badge(
            context,
            tr('有响应', 'Replied'),
            bg: c.surfaceContainerHighest,
            fg: context.faint,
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
      final accepted = d.featureUnlockAccepted;
      final discovery = d.discovery;
      final scanning = discovery.running;
      final scanComplete = discovery.complete;
      final canToggleDisclaimer =
          !scanning &&
          (!accepted || discovery.enabled.isEmpty || d.canDiscover);
      final resolved = online && accepted
          ? [for (final e in _catalog) _resolveFeature(d, e)]
          : const <_ResolvedFeature>[];
      return SettingsScaffold(
        title: tr('功能解锁', 'Feature unlock'),
        actions: [
          if (online &&
              accepted &&
              discovery.enabled.isNotEmpty &&
              d.canDiscover &&
              !scanning)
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
                '请先连接耳机后再查看协议功能配置',
                'Connect your earbuds to view protocol feature entries.',
              ),
            )
          else ...[
            Panel([
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 14, 16, 12),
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
                        '仅为协议解析，不保证功能存在，开启后不保证任何效果，后果自负。配置按当前耳机独立保存。',
                        'Protocol-parsed entries only. Feature existence and effects are not guaranteed; use at your own risk. Saved per earbud.',
                      ),
                      style: ctx.txt(12.5, color: ctx.faint),
                    ),
                  ],
                ),
              ),
              Divider(
                indent: 16,
                endIndent: 16,
                height: 1,
                thickness: 0.6,
                color: ctx.hair,
              ),
              p.PressSurface(
                key: const ValueKey('unlock.disclaimer'),
                fill: Colors.transparent,
                shape: p.AppShape.all(0),
                onPressed: canToggleDisclaimer
                    ? () => _toggleDisclaimer(ctx, !accepted)
                    : null,
                child: Padding(
                  padding: const EdgeInsets.fromLTRB(6, 4, 16, 4),
                  child: Row(
                    children: [
                      p.Checkbox(
                        value: accepted,
                        onChanged: canToggleDisclaimer
                            ? (next) => _toggleDisclaimer(ctx, next == true)
                            : null,
                      ),
                      Expanded(
                        child: Text(
                          tr(
                            '已知晓仅为协议解析、不保证任何效果，后果自负',
                            'I understand these are protocol-parsed only with no guaranteed effect, at my own risk',
                          ),
                          style: ctx.txt(13.5, weight: FontWeight.w600),
                        ),
                      ),
                    ],
                  ),
                ),
              ),
              if (accepted) ...[
                Divider(
                  indent: 16,
                  endIndent: 16,
                  height: 1,
                  thickness: 0.6,
                  color: ctx.hair,
                ),
                Padding(
                  padding: const EdgeInsets.fromLTRB(16, 8, 10, 8),
                  child: Row(
                    children: [
                      Icon(Icons.radar_rounded, size: 18, color: ctx.faint),
                      const SizedBox(width: 10),
                      Expanded(
                        child: Text(
                          scanning
                              ? tr(
                                  '正在扫描 (${discovery.done}/${discovery.total})…',
                                  'Scanning (${discovery.done}/${discovery.total})…',
                                )
                              : scanComplete
                              ? tr('只读扫描完成，不改任何开关', 'Read-only scan complete')
                              : tr('只读扫描协议响应，不改开关', 'Read-only protocol scan'),
                          style: ctx.txt(13, color: ctx.faint),
                        ),
                      ),
                      if (scanning)
                        Padding(
                          padding: const EdgeInsets.symmetric(horizontal: 12),
                          child: pendingIcon(ctx, size: 16),
                        )
                      else
                        p.TextButton(
                          key: const ValueKey('unlock.scan'),
                          onPressed: d.canDiscover ? () => d.discover() : null,
                          child: Text(
                            scanComplete
                                ? tr('重新扫描', 'Rescan')
                                : tr('一键扫描', 'Scan'),
                          ),
                        ),
                    ],
                  ),
                ),
              ],
            ]),
            if (!accepted) ...[
              const SizedBox(height: 10),
              hint(
                ctx,
                tr(
                  '请先勾选上方免责声明以显示协议功能列表',
                  'Check the disclaimer above to display protocol entries',
                ),
              ),
            ] else ...[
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
        ],
      );
    },
  );
}
