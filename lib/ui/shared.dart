import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/icons/icons.dart' show GlyphIcon, Glyphs;
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';

extension ControlLabels<K> on Map<K, (String, String)> {
  String? labelFor(Object? key) {
    final label = this[key];
    return label == null ? null : tr(label.$1, label.$2);
  }

  Map<K, String> get localized =>
      map((key, label) => MapEntry(key, tr(label.$1, label.$2)));
}

const noiseNames = <int, (String, String)>{
  1: ('关闭', 'Off'),
  2: ('通透', 'Transparency'),
  3: ('轻度', 'Light'),
  4: ('深度', 'Deep'),
  5: ('降噪', 'ANC'),
  6: ('人声增强', 'Voice boost'),
  7: ('智能', 'Smart'),
  8: ('中度', 'Medium'),
  10: ('自适应', 'Adaptive'),
};

String noiseModeLabel(int mode) => switch (mode) {
  1 => tr('降噪已关闭', 'ANC off'),
  2 => tr('通透', 'Transparency'),
  6 => tr('人声增强', 'Voice boost'),
  3 => tr('轻度降噪', 'Light ANC'),
  4 => tr('深度降噪', 'Deep ANC'),
  7 => tr('智能降噪', 'Smart ANC'),
  8 => tr('中度降噪', 'Moderate ANC'),
  10 => tr('自适应', 'Adaptive'),
  5 => tr('降噪', 'ANC'),
  _ => tr('模式 $mode', 'Mode $mode'),
};

const functionNames = <int, (String, String)>{
  0: ('无操作', 'None'),
  1: ('播放 / 暂停', 'Play / pause'),
  3: ('语音助手', 'Voice assistant'),
  5: ('上一首', 'Previous track'),
  6: ('下一首', 'Next track'),
  7: ('调节音量', 'Adjust volume'),
  8: ('切换降噪', 'Switch noise modes'),
  9: ('收藏', 'Favorite'),
  10: ('切换曲目', 'Switch tracks'),
  11: ('音量加', 'Volume up'),
  12: ('音量减', 'Volume down'),
  13: ('切换设备', 'Switch device'),
  17: ('游戏模式', 'Game mode'),
  18: ('耳机专注', 'Zen Mode Air'),
  22: ('收藏音乐', 'Save track'),
  25: ('AI 摘要', 'AI summary'),
  26: ('AI 翻译 (0x1A)', 'AI translation (0x1A)'),
  27: ('AI 翻译 (0x1B)', 'AI translation (0x1B)'),
  28: ('拒接电话', 'Decline call'),
  29: ('接听 / 结束通话', 'Answer / end call'),
};

const switches = <String, (String, String)>{
  'game': ('游戏低延迟', 'Low game latency'),
  'gaming': ('游戏模式', 'Game mode'),
  'wear': ('佩戴检测', 'In-ear detection'),
  'lost': ('掉落检测', 'Earbud fall detection'),
  'hires': ('Hi-Res 模式', 'Hi-Res mode'),
  'wind': ('抗风噪', 'Wind noise reduction'),
  'dual': ('允许同时连接', 'Connect to two devices'),
  'smartVolume': ('智能音量调节', 'Smart volume control'),
  'golden': ('黄金听感', 'Golden Sound'),
  'bass': ('BassWave™动态低音', 'BassWave™'),
  'eco': ('省电模式', 'Power saving'),
  'surround': ('环绕音效', 'Surround sound'),
  'answer': ('自动接听', 'Auto-answer'),
  'voice': ('人声增强', 'Vocal enhancement'),
  'personalized': ('个性化降噪', 'Personalized noise cancellation'),
  'phone': ('查找手机手势', 'Find phone gesture'),
  'autoVolume': ('自适应音量', 'Adaptive volume'),
  'adaptiveEar': ('左右耳自适应', 'Left/right ear auto-adaptation'),
  'conversation': ('对话感知', 'Conversation awareness'),
  'sleep': ('入睡暂停音乐播放', 'Pause music playback when asleep'),
  'nod': ('点头、摇头控制', 'Head nodding/shaking control'),
  'virtualBass': ('虚拟低音', 'Virtual bass'),
  'swift': ('Windows Swift Pair', 'Windows Swift Pair'),
  'camera': ('遥控拍照', 'Camera control'),
  'freeTalk': ('智能免摘对话', 'Conversation mode'),
  'gameEq': ('PEL 赛场高清音效', 'Enhanced PEL audio'),
  'gameAudio': ('游戏音效强化', 'Enhanced sound effects'),
  'callMic': ('双击麦克风操控', 'Quick earbuds control'),
  'holdVolume': ('长按调节音量', 'Adjust the volume with earbud actions'),
  'hearingAid': ('自适应听感', 'Adaptive sound'),
  'voiceCall': ('来电语音控制', 'Incoming call voice control'),
  'windPlus': ('防风噪功能', 'Anti-wind noise feature'),
  'postureMonitor': ('颈椎姿态实时监测', 'Neck posture monitoring'),
  'postureFatigue': ('低头疲劳提醒', 'Head-down fatigue alert'),
  'postureExercise': ('颈椎活动提醒', 'Neck stretch reminder'),
  'postureTone': ('耳机提示音提醒', 'Prompt tone'),
};

const noiseSwitchKeys = <String>[
  'wind',
  'windPlus',
  'personalized',
  'conversation',
  'freeTalk',
];

const soundSwitchKeys = <String>[
  'golden',
  'bass',
  'autoVolume',
  'smartVolume',
  'virtualBass',
  'voice',
  'gameEq',
  'gameAudio',
  'hearingAid',
];

const levelKeys = <String, (String, String)>{
  'boost': ('BassWave™动态低音', 'BassWave™'),
  'low': ('低频', 'Low freq'),
  'mid': ('中频', 'Med freq'),
  'high': ('高频', 'High freq'),
  'prompt': ('耳机提示音', 'Alert sound volume'),
};

const spatialNames = <int, (String, String)>{
  0: ('关闭', 'Off'),
  1: ('固定声场', 'Fixed'),
  2: ('头部追踪', 'Head tracking'),
};

List<(int, String)> get cycleModeBits => [
  (2, tr('降噪', 'ANC')),
  (8, tr('强降噪', 'Deep ANC')),
  (16, tr('弱降噪', 'Light ANC')),
  (1, tr('关闭', 'Off')),
  (4, tr('通透', 'Ambient')),
  (2048, tr('自适应', 'Adaptive')),
];

String? cycleModeLabel(int? mask) {
  if (mask == null) return null;
  final names = [
    for (final (bit, name) in cycleModeBits)
      if (mask & bit != 0) name,
  ];
  return names.isEmpty ? null : names.join(tr('、', ', '));
}

const codecNames = <int, String>{
  1: 'SBC',
  2: 'AAC',
  3: 'LDAC',
  7: 'LHDC',
  8: 'LHDC V5',
};

const eqNames = <int, (String, String)>{
  1: ('经典', 'Classic'),
  2: ('动感低音', 'Dynamic bass'),
  3: ('清澈人声', 'Clear vocals'),
  4: ('明亮通透', 'Bright & clear'),
  5: ('默认', 'Default'),
  6: ('Dynaudio 淳朴悠然', 'Dynaudio Simple & pure'),
  7: ('Dynaudio 温暖轻柔', 'Dynaudio Warm & soft'),
  8: ('Dynaudio 澎湃爽朗', 'Dynaudio Punchy'),
  9: ('Dynaudio 纯粹原音', 'Dynaudio Authentic'),
  10: ('久石让大师调音', 'Joe Hisaishi'),
  11: ('均衡（默认）', 'Balanced (default)'),
  12: ('深海低音', 'Deep bass'),
  13: ('明快清亮', 'Bright'),
  14: ('纯净人声', 'Pure vocals'),
  15: ('微醺柔音', 'Soft & mellow'),
  16: ('Enco X 怀旧经典', 'Enco X Classic'),
  17: ('均衡', 'Balanced'),
  18: ('Reno特调（破晓曙光）', 'Reno Dawn'),
  19: ('汉斯季默大师调音', 'Hans Zimmer'),
  20: ('自然竹韵', 'Bamboo'),
  21: ('Reno特调（灿烂朝霞）', 'Reno Sunrise'),
  22: ('纯粹原音', 'Authentic'),
  23: ('澎湃爽朗', 'Punchy'),
  24: ('悠扬开阔', 'Spacious'),
  25: ('Reno特调（幻紫星河）', 'Reno Galaxy'),
  26: ('至臻原音', 'True to life'),
  27: ('高清解析', 'High resolution'),
  28: ('纯享人声', 'Vocal clarity'),
  29: ('澎湃低音', 'Powerful bass'),
  30: ('丹拿特调', 'Dynaudio custom'),
  31: ('脉冲低音', 'Pulsing bass'),
  32: ('悠扬人声', 'Smooth vocals'),
  33: ('星河独白', 'Starlight monologue'),
  34: ('活力动感', 'Energetic'),
  35: ('默认', 'Default'),
  36: ('Dynaudio 淳朴悠然', 'Dynaudio Simple & pure'),
  37: ('Dynaudio 温暖轻柔', 'Dynaudio Warm & soft'),
  38: ('Dynaudio 澎湃爽朗', 'Dynaudio Punchy'),
  39: ('Dynaudio 纯粹原音', 'Dynaudio Authentic'),
  40: ('丹拿人声', 'Dynaudio Vocals'),
  41: ('清晰通透', 'Crystal clear'),
  42: ('丹拿原声', 'Dynaudio Original'),
  43: ('丹拿高解析', 'Dynaudio Hi-Res'),
  44: ('丹拿低音', 'Dynaudio Bass'),
  45: ('丹拿经典', 'Dynaudio Classic'),
  46: ('清亮高音', 'Crisp highs'),
};

String eqLabel(Devices d, int slot, int index) {
  final mode = d.eqMode(slot);
  return (mode != null ? eqNames.labelFor(mode) : null) ??
      tr('预设 ${index + 1}', 'Preset ${index + 1}');
}

String? activeEqLabel(Devices d) {
  final current = d.effectiveValue('eq');
  if (current != null) {
    for (final (i, v) in d.options('eq').indexed) {
      if (v == current) return eqLabel(d, v, i);
    }
    for (final (i, curve) in d.curves.indexed) {
      if (curve['id'] == current) {
        final name = (curve['name'] as String? ?? '').trim();
        return name.isEmpty
            ? tr('自定义预设 ${i + 1}', 'Custom preset ${i + 1}')
            : name;
      }
    }
  }
  return null;
}

const phaseErrors = <String, (String, String)>{
  'permission': ('请检查附近设备权限', 'Check the Nearby devices permission'),
  'failed': (
    '控制连接未建立。请打开盒盖，确认蓝牙已连接，或关闭占用耳机的其他管理应用。',
    'Couldn’t control the earbuds. Open the case, check the Bluetooth connection or close other apps managing your earbuds.',
  ),
  'bluetooth': (
    '蓝牙已关闭或耳机尚未配对',
    'Bluetooth is off or the earbuds aren’t paired',
  ),
};

String fitText(int? score) => switch (score) {
  0 => tr('一般', 'Fair'),
  1 => tr('良好', 'Good'),
  6 => tr('需要调整', 'Adjust fit'),
  _ => tr('暂无结果', 'No result'),
};

String fitSummary(Devices d, {bool compact = false}) {
  final left = fitText(d.value('fitLeft'));
  final right = fitText(d.value('fitRight'));
  return compact
      ? tr('左$left · 右$right', 'L $left · R $right')
      : tr('左耳 $left    右耳 $right', 'Left $left    Right $right');
}

String? gameControlKey(Devices d) {
  if (d.controls.containsKey('game')) return 'game';
  if (d.controls.containsKey('gaming')) return 'gaming';
  return null;
}

IconData switchIcon(String key) =>
    const <String, IconData>{
      'wear': Icons.hearing_rounded,
      'adaptiveEar': Icons.swap_horiz_rounded,
      'dual': Icons.devices_rounded,
      'lost': Icons.location_searching_rounded,
      'wind': Icons.air_rounded,
      'game': Icons.sports_esports_outlined,
      'gaming': Icons.sports_esports_outlined,
      'hires': Icons.hd_outlined,
      'golden': Icons.hearing_outlined,
      'surround': Icons.spatial_audio_rounded,
      'bass': Icons.music_note_rounded,
      'personalized': Icons.auto_awesome_outlined,
      'eco': Icons.battery_saver_rounded,
      'phone': Icons.phonelink_ring_rounded,
      'answer': Icons.call_rounded,
      'nod': Icons.face_retouching_natural_rounded,
      'conversation': Icons.record_voice_over_outlined,
      'sleep': Icons.bedtime_outlined,
      'swift': Icons.laptop_windows_rounded,
      'camera': Icons.camera_alt_outlined,
      'freeTalk': Icons.forum_outlined,
      'gameEq': Icons.graphic_eq_rounded,
      'gameAudio': Icons.surround_sound_outlined,
      'callMic': Icons.mic_none_rounded,
      'holdVolume': Icons.volume_up_outlined,
      'hearingAid': Icons.hearing_rounded,
      'voiceCall': Icons.record_voice_over_rounded,
      'windPlus': Icons.air_rounded,
      'postureMonitor': Icons.accessibility_new_rounded,
      'postureFatigue': Icons.notifications_active_outlined,
      'postureExercise': Icons.self_improvement_rounded,
      'postureTone': Icons.volume_up_outlined,
    }[key] ??
    Icons.tune_rounded;

SystemUiOverlayStyle systemBarStyleFor(Brightness brightness) {
  final dark = brightness == Brightness.dark;
  return SystemUiOverlayStyle(
    statusBarColor: Colors.transparent,
    statusBarBrightness: dark ? Brightness.dark : Brightness.light,
    statusBarIconBrightness: dark ? Brightness.light : Brightness.dark,
    systemNavigationBarColor: Colors.transparent,
    systemNavigationBarDividerColor: Colors.transparent,
    systemNavigationBarIconBrightness: dark
        ? Brightness.light
        : Brightness.dark,
    systemStatusBarContrastEnforced: false,
    systemNavigationBarContrastEnforced: false,
  );
}

/// Keep a Material Scaffold so page-local SnackBars stay above the route.
class SettingsScaffold extends StatelessWidget {
  const SettingsScaffold({
    super.key,
    required this.title,
    this.actions = const [],
    this.bottomNavigationBar,
    this.extendBodyBehindAppBar = true,
    required this.children,
  });

  final String title;
  final List<Widget> actions;
  final Widget? bottomNavigationBar;
  final bool extendBodyBehindAppBar;
  final List<Widget> children;

  @override
  Widget build(BuildContext context) {
    final insets = MediaQuery.paddingOf(context);
    const idle = AlwaysStoppedAnimation(false);
    return Scaffold(
      extendBodyBehindAppBar: extendBodyBehindAppBar,
      bottomNavigationBar: bottomNavigationBar,
      appBar: p.ScaffoldBar(
        isCompact: false,
        listenable: idle,
        loading: idle,
        backgroundColor: Theme.of(context).scaffoldBackgroundColor,
        builder: (context) => p.AppBar(
          leading: p.IconButton(
            tooltip: MaterialLocalizations.of(context).backButtonTooltip,
            onPressed: () => Navigator.of(context).maybePop(),
            icon: const Icon(Icons.arrow_back_rounded),
          ),
          title: FittedBox(
            fit: BoxFit.scaleDown,
            alignment: AlignmentDirectional.centerStart,
            child: Text(
              title,
              maxLines: 1,
              style: TextStyle(
                fontWeight: context.adjustedWeight(FontWeight.normal),
              ),
            ),
          ),
          actions: actions,
        ),
      ),
      body: Stack(
        fit: StackFit.expand,
        children: [
          SafeArea(
            top: false,
            bottom: false,
            child: Center(
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 600),
                child: ListView(
                  padding: EdgeInsets.fromLTRB(
                    16,
                    extendBodyBehindAppBar
                        ? insets.top + p.pageToolbarHeight + 8
                        : 8,
                    16,
                    insets.bottom + 36,
                  ),
                  children: children,
                ),
              ),
            ),
          ),
          if (insets.bottom > 0)
            Positioned(
              left: 0,
              right: 0,
              bottom: 0,
              child: BottomEdgeFade(height: insets.bottom + 14),
            ),
        ],
      ),
    );
  }
}

class TopEdgeFade extends StatelessWidget {
  const TopEdgeFade({super.key, required this.protectedHeight});

  final double protectedHeight;

  @override
  Widget build(BuildContext context) => IgnorePointer(
    child: p.FloatingHeader(
      backgroundColor: Theme.of(context).scaffoldBackgroundColor,
      fadeStart: .74,
      overhang: 28,
      child: SizedBox(height: protectedHeight, width: double.infinity),
    ),
  );
}

class BottomEdgeFade extends StatelessWidget {
  const BottomEdgeFade({
    super.key,
    required this.height,
    this.backgroundColor,
    this.fadeStart = 0,
  });

  final double height;
  final Color? backgroundColor;
  final double fadeStart;

  @override
  Widget build(BuildContext context) {
    if (height <= 0) return const SizedBox.shrink();
    return IgnorePointer(
      child: RotatedBox(
        quarterTurns: 2,
        child: p.FloatingHeader(
          backgroundColor:
              backgroundColor ?? Theme.of(context).scaffoldBackgroundColor,
          fadeStart: fadeStart,
          child: SizedBox(height: height, width: double.infinity),
        ),
      ),
    );
  }
}

extension Surface on BuildContext {
  ColorScheme get colors => Theme.of(this).colorScheme;
  bool get dark => Theme.of(this).brightness == Brightness.dark;
  Color get card => Theme.of(this).cardColor;
  Color get faint => colors.onSurfaceVariant;
  Color get hair => colors.outlineVariant.withValues(alpha: dark ? 0.42 : 0.45);
  FontWeight adjustedWeight(FontWeight base) {
    final scale = AppearanceScope.of(this)?.fontWeightScale;
    if (scale == null || scale == 100 || scale < 64 || scale > 164) return base;
    // Move towards thin or black without flattening the title/body hierarchy.
    return FontWeight.lerp(
      base,
      scale < 100 ? FontWeight.w100 : FontWeight.w900,
      (scale - 100).abs() / 100,
    )!;
  }

  TextStyle txt(
    double size, {
    FontWeight weight = FontWeight.w500,
    Color? color,
  }) => TextStyle(
    fontSize: size,
    fontWeight: adjustedWeight(weight),
    color: color ?? colors.onSurface,
    letterSpacing: 0,
  );
}

class Panel extends StatelessWidget {
  const Panel(
    this.children, {
    super.key,
    this.inset = 0,
    this.radius = 22,
    this.color,
    this.borderColor,
  });

  final List<Widget> children;
  final double inset;
  final double radius;
  final Color? color;
  final Color? borderColor;

  @override
  Widget build(BuildContext context) => p.Surface(
    color: color ?? context.card,
    shape: p.AppShape.all(radius).copyWith(
      side: BorderSide(color: borderColor ?? context.hair, width: 0.7),
    ),
    clipBehavior: Clip.antiAlias,
    child: p.SurfaceScope(
      level: p.SurfaceLevel.card,
      child: Padding(
        padding: EdgeInsets.all(inset),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: children,
        ),
      ),
    ),
  );
}

/// Compact dashboard mark that follows the selected theme.
class OPodsMark extends StatelessWidget {
  const OPodsMark({super.key, required this.size});

  final double size;

  @override
  Widget build(BuildContext context) => SizedBox.square(
    dimension: size,
    child: Stack(
      alignment: Alignment.center,
      children: [
        Icon(Icons.circle_outlined, size: size, color: context.colors.primary),
        Align(
          alignment: Alignment.topRight,
          child: CircleAvatar(
            radius: size * .2,
            backgroundColor: Theme.of(context).scaffoldBackgroundColor,
            child: CircleAvatar(
              radius: size * .13,
              backgroundColor: context.colors.tertiary,
            ),
          ),
        ),
      ],
    ),
  );
}

class DashboardCardHeading extends StatelessWidget {
  const DashboardCardHeading({
    super.key,
    required this.icon,
    required this.title,
    this.subtitle,
    required this.action,
    required this.onPressed,
  });

  final IconData icon;
  final String title;
  final String? subtitle;
  final String action;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) => p.ListRow(
    padding: EdgeInsets.zero,
    horizontalTitleGap: 8,
    minHeight: 36,
    minVerticalPadding: 0,
    leading: Icon(
      icon,
      size: 19,
      color: onPressed == null ? context.faint : context.colors.primary,
    ),
    title: Text(title, style: context.txt(15.5, weight: FontWeight.w700)),
    subtitle: subtitle == null
        ? null
        : Text(subtitle!, maxLines: 1, overflow: TextOverflow.ellipsis),
    trailing: onPressed == null
        ? Text(
            tr('未连接', 'Disconnected'),
            style: context.txt(12, color: context.faint),
          )
        : p.TextButton(onPressed: onPressed, child: Text(action)),
  );
}

class GlassHeaderButton extends StatelessWidget {
  const GlassHeaderButton({
    super.key,
    required this.icon,
    required this.tooltip,
    required this.onTap,
  });

  final IconData icon;
  final String tooltip;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final glass = p.LiquidGlassScope.of(context);
    final scheme = p.ColorScheme.of(context);
    final button = p.IconButton(
      icon: Icon(icon),
      iconSize: 20,
      tooltip: tooltip,
      onPressed: onTap,
      style: glass ? null : p.ButtonStyle.from(backgroundColor: context.card),
    );
    if (!glass) return button;
    return p.ElasticPress(
      child: p.LiquidGlass(
        style: p.LiquidGlassStyle.regular(scheme),
        shadows: p.dockShadows(scheme),
        child: button,
      ),
    );
  }
}

/// Prism handles thumb movement, glass and hit testing. Ignore the release
/// callback Flutter can emit when an accepted drag is canceled.
class DraggableSegments<T extends Object> extends StatefulWidget {
  const DraggableSegments({
    super.key,
    required this.segments,
    required this.value,
    required this.onChanged,
    this.tonal = false,
  });

  final List<(T, String)> segments;
  final T value;
  final ValueChanged<T>? onChanged;
  final bool tonal;

  @override
  State<DraggableSegments<T>> createState() => _DraggableSegmentsState<T>();
}

class _DraggableSegmentsState<T extends Object>
    extends State<DraggableSegments<T>> {
  bool _cancelled = false;

  @override
  Widget build(BuildContext context) {
    final onChanged = widget.onChanged;
    Widget control = Listener(
      onPointerCancel: (_) {
        _cancelled = true;
        Future.microtask(() => _cancelled = false);
      },
      child: p.SegmentedControl<T>(
        segments: widget.segments,
        value: widget.value,
        onChanged: (value) {
          if (_cancelled || onChanged == null || value == widget.value) return;
          HapticFeedback.selectionClick();
          onChanged(value);
        },
      ),
    );
    if (onChanged == null) {
      control = IgnorePointer(child: control);
    }
    if (widget.tonal) {
      final theme = p.Theme.of(context);
      final scheme = theme.colorScheme;
      control = p.Theme(
        data: theme.copyWith(
          colorScheme: scheme.copyWith(
            primary: scheme.primaryContainer,
            onPrimary: scheme.onPrimaryContainer,
          ),
        ),
        child: control,
      );
    }
    return control;
  }
}

class PrismPill extends StatelessWidget {
  const PrismPill({
    super.key,
    required this.label,
    required this.selected,
    required this.onTap,
    this.icon,
  });

  final String label;
  final bool selected;
  final VoidCallback? onTap;
  final IconData? icon;

  @override
  Widget build(BuildContext context) {
    void select() {
      HapticFeedback.selectionClick();
      onTap?.call();
    }

    final action = onTap == null ? null : select;
    if (icon == null) {
      return Opacity(
        opacity: onTap == null ? .5 : 1,
        child: p.Chip(label: label, selected: selected, onPressed: action),
      );
    }
    return p.Card(
      shape: p.AppShape.full,
      isSelected: selected,
      fillsSelection: true,
      padding: const EdgeInsets.symmetric(horizontal: 12),
      onPressed: action,
      child: Row(
        mainAxisSize: MainAxisSize.min,
        spacing: 5,
        children: [
          Icon(icon, size: 16),
          Flexible(
            child: Text(label, maxLines: 1, overflow: TextOverflow.ellipsis),
          ),
        ],
      ),
    );
  }
}

class SectionHeader extends StatelessWidget {
  const SectionHeader(this.title, {super.key, this.trailing, this.top = 14});

  final String title;
  final Widget? trailing;
  final double top;

  @override
  Widget build(BuildContext context) => p.ListTextScope(
    scale: p.ListTextScale.compact,
    child: p.ListHeader(
      title: title,
      padding: EdgeInsets.fromLTRB(16, top + 3, 16, 8),
      trailing: trailing,
    ),
  );
}

bool _stackSettingValue(BuildContext context) =>
    MediaQuery.sizeOf(context).width < 380 ||
    MediaQuery.textScalerOf(context).scale(14) > 17;

Widget settingsLink(
  BuildContext context,
  IconData icon,
  String title,
  String value,
  VoidCallback onTap,
) => row(context, icon, title, value: value, tap: onTap);

TextStyle _settingValueStyle(BuildContext context) => p.AppTextStyle.subheadline
    .of(context)
    .copyWith(
      fontSize: 14,
      height: 20 / 14,
      fontWeight: context.adjustedWeight(FontWeight.w500),
      color: context.faint,
    );

// With no leading icon a gesture row has room for the value on phones
// where a regular setting already needs a second line.
bool _stackChoiceValue(BuildContext context, IconData? icon) => icon != null
    ? _stackSettingValue(context)
    : MediaQuery.sizeOf(context).width < (isEnglish ? 430 : 350) ||
          MediaQuery.textScalerOf(context).scale(14) > 17;

Widget pendingBadge(BuildContext context, {bool compact = false}) => Semantics(
  label: tr('处理中', 'Updating'),
  child: p.TonalChip(
    label: tr('处理中…', 'Updating…'),
    color: context.colors.primary.withValues(alpha: context.dark ? .2 : .1),
    foregroundColor: context.colors.primary,
  ),
);

Widget pendingIcon(BuildContext context, {double size = 18}) => SizedBox.square(
  dimension: size,
  child: Icon(
    Icons.sync_rounded,
    size: size,
    color: context.colors.primary,
    semanticLabel: tr('处理中', 'Updating'),
  ),
);

Widget _choiceEnd(
  BuildContext context,
  String? value, {
  bool locked = false,
  bool pending = false,
}) => Padding(
  padding: const EdgeInsetsDirectional.only(end: 15),
  child: Row(
    mainAxisSize: MainAxisSize.min,
    spacing: 8,
    children: [
      if (value != null)
        Flexible(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 160),
            child: DefaultTextStyle(
              style: _settingValueStyle(context),
              child: p.PopupValueText(
                value,
                alignment: AlignmentDirectional.centerEnd,
              ),
            ),
          ),
        ),
      if (locked)
        Icon(
          Icons.lock_outline_rounded,
          size: 18,
          color: context.faint,
          semanticLabel: tr('只读', 'Read only'),
        )
      else if (pending)
        pendingIcon(context, size: 18)
      else
        const GlyphIcon(Glyphs.picker, size: 18),
    ],
  ),
);

Widget _staticGestureRow(
  BuildContext context,
  String title,
  String value, {
  required bool locked,
  bool pending = false,
}) {
  final stacked = _stackChoiceValue(context, null);
  return row(
    context,
    null,
    title,
    detail: stacked ? value : null,
    end: _choiceEnd(
      context,
      stacked ? null : value,
      locked: locked,
      pending: pending,
    ),
  );
}

/// The whole row responds to taps. When a value shares the title's layout,
/// anchor the menu below the picker so it never covers the title.
Widget popupRow(
  BuildContext context,
  IconData? icon,
  String title,
  String value,
  WidgetBuilder popupBuilder, {
  bool wideMenu = false,
  bool inlineValue = false,
  bool pending = false,
}) {
  final stacked = !inlineValue && _stackChoiceValue(context, icon);
  p.PopupOpen? openMenu;
  return row(
    context,
    icon,
    title,
    detail: stacked ? value : null,
    value: inlineValue ? value : null,
    tap: () => openMenu?.call(),
    end: p.PopupAnchor(
      bare: true,
      placement: stacked || inlineValue || wideMenu || icon == null
          ? p.PopupPlacement.belowPoint
          : p.PopupPlacement.overAnchorEnd,
      targetBuilder: (open) {
        openMenu = open;
        return p.TextButton(
          onPressed: open,
          style: p.ButtonStyle.from(
            padding: EdgeInsets.zero,
            minimumSize: const Size(33, 48),
            tapTargetSize: p.TapTargetSize.shrinkWrap,
            foregroundColor: context.faint,
            textStyle: _settingValueStyle(context),
          ),
          child: _choiceEnd(
            context,
            stacked || inlineValue ? null : value,
            pending: pending,
          ),
        );
      },
      popupBuilder: popupBuilder,
    ),
  );
}

Widget choiceRow<T extends Object>(
  BuildContext context,
  IconData? icon,
  String title,
  T? value,
  Map<T, String> labels,
  ValueChanged<T>? onChanged, {
  String? fallback,
  bool inlineValue = false,
  bool pending = false,
}) {
  final current = labels[value] ?? fallback ?? '—';
  // The current firmware value may be outside the writable choices.
  final fixed = !labels.keys.any((key) => key != value);
  if (onChanged == null || fixed) {
    if (icon == null) {
      return _staticGestureRow(
        context,
        title,
        current,
        locked: fixed,
        pending: pending,
      );
    }
    return row(
      context,
      icon,
      title,
      detail: inlineValue ? null : current,
      value: inlineValue ? current : null,
      end: pending ? pendingIcon(context, size: 16) : null,
    );
  }
  return popupRow(
    context,
    icon,
    title,
    current,
    (_) => p.PopupMenu(
      items: [
        for (final entry in labels.entries)
          p.PopupMenuItem(
            label: entry.value,
            checked: entry.key == value,
            onPressed: () {
              if (!context.mounted || entry.key == value) return;
              HapticFeedback.selectionClick();
              onChanged(entry.key);
            },
          ),
      ],
    ),
    inlineValue: inlineValue,
    pending: pending,
  );
}

// Prism reserves a 16 dp gap after the visible leading. Use the same
// footprint for plain icons, tinted icons and controls with their own header.
Widget settingIcon(BuildContext context, IconData icon, {Color? color}) {
  final tint = color ?? context.colors.primary;
  return SizedBox.square(
    dimension: 34,
    child: AppearanceScope.filledOf(context)
        ? p.Surface(
            shape: p.AppShape.all(11),
            color: tint.withValues(alpha: context.dark ? .14 : .095),
            child: Icon(icon, color: tint, size: 19),
          )
        : Icon(icon, color: tint, size: 21),
  );
}

Widget row(
  BuildContext context,
  IconData? icon,
  String label, {
  String? qualifier,
  String? detail,
  String? value,
  VoidCallback? tap,
  Widget? leading,
  Widget? end,
  Color? color,
}) {
  final titleStyle = TextStyle(
    fontSize: 16,
    height: 22 / 16,
    fontWeight: context.adjustedWeight(
      icon == null ? FontWeight.w500 : FontWeight.w600,
    ),
  );
  final title = qualifier != null && _stackSettingValue(context)
      ? Wrap(
          spacing: isEnglish ? 4 : 0,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            Text(label, style: titleStyle),
            Text(
              qualifier.trimLeft(),
              style: context.txt(13, color: context.faint),
            ),
          ],
        )
      : Text(label + (qualifier ?? ''), style: titleStyle);
  final item = p.ListRow(
    minHeight: 56,
    minVerticalPadding: 8,
    // Prism's switch is 60 dp wide, its disclosure indicator is 48 dp.
    // Keep their centers on the same line without shrinking the hit areas.
    padding: EdgeInsetsDirectional.only(
      start: 16,
      end: end is p.Switch ? 10 : 16,
    ),
    horizontalTitleGap: 8,
    leading:
        leading ??
        (icon == null ? null : settingIcon(context, icon, color: color)),
    title: value == null
        ? title
        : SizedBox(
            width: double.infinity,
            child: Wrap(
              alignment: WrapAlignment.spaceBetween,
              crossAxisAlignment: WrapCrossAlignment.center,
              spacing: 10,
              children: [
                title,
                Text(
                  value,
                  style: _settingValueStyle(context),
                  maxLines: tap == null ? null : 2,
                  overflow: tap == null ? null : TextOverflow.ellipsis,
                ),
              ],
            ),
          ),
    subtitle: detail == null
        ? null
        : Text(
            detail,
            style: TextStyle(
              fontSize: 14,
              height: 20 / 14,
              fontWeight: context.adjustedWeight(FontWeight.w500),
            ),
          ),
    trailing: end ?? (tap == null ? null : const p.DisclosureIndicator()),
  );
  if (tap == null) return item;
  return p.PressSurface(
    fill: Colors.transparent,
    shape: p.AppShape.all(0),
    onPressed: tap,
    child: item,
  );
}

// These notes also precede cards. A hanging footer reports less height than
// its text paints and lets the next card cover that text.
Widget hint(BuildContext c, String s) => Padding(
  padding: const EdgeInsets.only(bottom: 8),
  child: p.ListFooter(text: s, last: true),
);

class DisabledControls extends StatelessWidget {
  const DisabledControls({
    super.key,
    required this.disabled,
    required this.child,
  });

  final bool disabled;
  final Widget child;

  @override
  Widget build(BuildContext context) {
    if (!disabled) return child;
    return Semantics(
      enabled: false,
      child: ExcludeFocus(
        child: IgnorePointer(child: Opacity(opacity: .48, child: child)),
      ),
    );
  }
}

/// A page with no usable content must still explain why after a toast expires.
Widget unavailableContent(
  BuildContext context,
  String text, {
  IconData icon = Icons.link_off_rounded,
}) {
  return Padding(
    padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 40),
    child: Column(
      children: [
        Icon(icon, color: context.faint, size: 32),
        const SizedBox(height: 12),
        Text(
          text,
          textAlign: TextAlign.center,
          style: context.txt(15, color: context.faint),
        ),
      ],
    ),
  );
}

final _activeSheets = Expando<bool>('OPods active sheets');

/// Wait for dismissal before starting another flow. Ignore taps from a
/// covered or already-closing route.
Future<T?> showAppSheet<T>(
  BuildContext context,
  String title,
  WidgetBuilder content, {
  Future<void> Function()? beforeOpen,
  double maxHeightFactor = .9,
  WidgetBuilder? footer,
}) async {
  assert(maxHeightFactor > 0 && maxHeightFactor <= 1);
  if (!context.mounted) return null;
  final origin = ModalRoute.of(context);
  if (origin?.isCurrent == false || origin is PopupRoute) return null;
  final navigator = Navigator.of(context);
  if (_activeSheets[navigator] == true) return null;
  _activeSheets[navigator] = true;
  ModalRoute<dynamic>? presentedRoute;
  try {
    if (beforeOpen != null) {
      await beforeOpen();
      if (!context.mounted || origin?.isCurrent == false) return null;
    }
    final result = await showModalBottomSheet<T>(
      context: context,
      isScrollControlled: true,
      useSafeArea: true,
      showDragHandle: false,
      backgroundColor: context.card,
      elevation: 0,
      barrierColor: Colors.black.withValues(alpha: .32),
      constraints: const BoxConstraints(maxWidth: 600),
      shape: const RoundedRectangleBorder(
        borderRadius: BorderRadius.vertical(top: Radius.circular(24)),
      ),
      clipBehavior: Clip.antiAlias,
      sheetAnimationStyle: const AnimationStyle(
        duration: Duration(milliseconds: 280),
        reverseDuration: Duration(milliseconds: 220),
      ),
      builder: (ctx) {
        presentedRoute = ModalRoute.of(ctx);
        return Padding(
          padding: EdgeInsets.only(bottom: MediaQuery.viewInsetsOf(ctx).bottom),
          child: SafeArea(
            top: false,
            child: LayoutBuilder(
              builder: (ctx, bounds) => _sheetLayout(
                ctx,
                title,
                bounds.maxHeight * maxHeightFactor,
                content(ctx),
                footer?.call(ctx),
              ),
            ),
          ),
        );
      },
    );
    // Navigator.push resolves on pop, while the outgoing overlay is still
    // animating. Its completed future resolves after that overlay is removed.
    await presentedRoute?.completed;
    return result;
  } finally {
    _activeSheets[navigator] = null;
  }
}

Widget _sheetLayout(
  BuildContext context,
  String title,
  double maxHeight,
  Widget body,
  Widget? footer,
) {
  // Keep at least one whole device row visible. On short displays the
  // actions scroll with the list, and in a very small window so does the title.
  final scale = MediaQuery.textScalerOf(context).scale(16) / 16;
  final pinHeader = maxHeight >= 156 * scale.clamp(1, 2);
  final pinFooter = maxHeight >= 320 * scale.clamp(1, 2);
  final header = Column(
    mainAxisSize: MainAxisSize.min,
    children: [
      const p.SheetDragHandle(),
      Padding(
        padding: const EdgeInsets.fromLTRB(20, 2, 12, 8),
        child: Row(
          children: [
            Expanded(
              child: Semantics(
                namesRoute: true,
                header: true,
                child: Text(
                  title,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: context.txt(19, weight: FontWeight.w700),
                ),
              ),
            ),
            const SizedBox(width: 8),
            p.IconButton(
              tooltip: tr('关闭', 'Close'),
              onPressed: () => Navigator.of(context).maybePop(),
              icon: const Icon(Icons.close_rounded),
            ),
          ],
        ),
      ),
    ],
  );
  return ConstrainedBox(
    constraints: BoxConstraints(maxHeight: maxHeight),
    child: Column(
      mainAxisSize: MainAxisSize.min,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (pinHeader) header,
        Flexible(
          child: SingleChildScrollView(
            primary: false,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (!pinHeader) header,
                body,
                if (footer == null) const SizedBox(height: 16),
                if (!pinFooter && footer != null) footer,
              ],
            ),
          ),
        ),
        if (pinFooter && footer != null) footer,
      ],
    ),
  );
}

Future<void> devicePage(
  BuildContext context,
  Devices d,
  String title,
  List<Widget> Function(BuildContext) content,
) async {
  if (!context.mounted || ModalRoute.of(context)?.isCurrent == false) return;
  final page = devicePageBody(d, title, content);
  await Navigator.of(context)
      .push(MaterialPageRoute<void>(builder: (_) => page));
}

/// Bind a page to the connection that opened it, including external shortcuts.
Widget devicePageBody(
  Devices d,
  String title,
  List<Widget> Function(BuildContext) content,
) {
  final initial = d.session;
  final deviceId = d.currentDeviceId;
  return ListenableBuilder(
    listenable: d,
    builder: (ctx, _) => SettingsScaffold(
      title: title,
      children: [
        if (initial != d.session ||
            d.currentDeviceId != deviceId ||
            !d.isCurrentDeviceOnline)
          unavailableContent(
            ctx,
            tr(
              '连接已变化，请返回后重新打开',
              'Connection changed. Go back and reopen this page.',
            ),
          )
        else
          ...content(ctx),
      ],
    ),
  );
}

Future<T?> sheet<T>(
  BuildContext context,
  Devices d,
  String title,
  List<Widget> Function(BuildContext) content, {
  Future<void> Function()? beforeOpen,
  bool bound = true,
  double maxHeightFactor = .9,
  List<Widget> Function(BuildContext)? footer,
}) {
  final initial = d.session;
  return showAppSheet<T>(
    context,
    title,
    (ctx) => ListenableBuilder(
      listenable: d,
      builder: (ctx, _) => Column(
        mainAxisSize: MainAxisSize.min,
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (bound && initial != d.session)
            row(
              ctx,
              Icons.link_off,
              tr('连接已变化', 'Connection changed'),
              detail: tr('请返回后重新打开', 'Go back and reopen this page'),
            )
          else
            ...content(ctx),
        ],
      ),
    ),
    beforeOpen: beforeOpen,
    maxHeightFactor: maxHeightFactor,
    footer: footer == null
        ? null
        : (ctx) => ListenableBuilder(
            listenable: d,
            builder: (ctx, _) => Column(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: footer(ctx),
            ),
          ),
  );
}

Future<void> chooseDevice(BuildContext context, Devices d) async {
  await sheet(
    context,
    d,
    tr('添加耳机', 'Add earbuds'),
    (c) => [
      if (d.env['allowed'] != true)
        row(
          c,
          Icons.nearby_error_outlined,
          tr('允许访问附近设备', 'Allow access to nearby devices'),
          tap: () => d.settings('app'),
        )
      else if (d.env['enabled'] != true)
        row(
          c,
          Icons.bluetooth_disabled_rounded,
          tr('请先打开蓝牙', 'Turn on Bluetooth first'),
          tap: () => d.settings('bluetooth'),
        )
      else ...[
        if (d.paired.isEmpty)
          hint(
            c,
            tr('请先在系统蓝牙中配对耳机', 'Pair your earbuds in Bluetooth settings first'),
          ),
        for (final item in d.paired)
          Builder(
            builder: (_) {
              final address = item['address'] as String? ?? '';
              final name =
                  item['name'] as String? ??
                  tr('蓝牙音频设备', 'Bluetooth audio device');
              final added = d.savedDevices.any(
                (s) =>
                    (s['address'] as String?)?.toLowerCase() ==
                    address.toLowerCase(),
              );
              final tail = address.length > 12
                  ? address.substring(12)
                  : address;
              return row(
                c,
                Icons.headphones_rounded,
                name,
                detail:
                    '${added
                        ? tr('已添加', 'Added')
                        : item['suggested'] == true
                        ? tr('已配对', 'Paired')
                        : tr('其他音频设备', 'Other audio device')}  ·  $tail',
                tap: () {
                  Navigator.pop(c);
                  if (added) {
                    d.selectDevice(address);
                  } else {
                    d.addDevice(address, name);
                  }
                },
              );
            },
          ),
      ],
    ],
    beforeOpen: () => d.request('authorize'),
    bound: false,
  );
}

Future<bool?> confirmAction(
  BuildContext context, {
  required String title,
  required String message,
  required String action,
  bool destructive = false,
}) => p.showFloatingDialog<bool>(
  context: context,
  child: Builder(
    builder: (ctx) => p.AlertDialog(
      title: title,
      destructive: destructive,
      actions: [
        p.TextButton(
          onPressed: () => Navigator.pop(ctx),
          child: Text(tr('取消', 'Cancel')),
        ),
        p.TextButton(
          onPressed: () => Navigator.pop(ctx, true),
          child: Text(action),
        ),
      ],
      child: Text(message),
    ),
  ),
);

const _runtimeControlMutex = <String, List<String>>{
  'hires': ['spatial', 'surround'],
  'spatial': ['hires', 'gameAudio'],
  'surround': ['hires', 'gameAudio'],
  'gameAudio': ['spatial', 'surround', 'hearingAid'],
  'hearingAid': ['gameAudio'],
};

String _controlDisplayName(String key) => switch (key) {
  'spatial' => tr('空间音频', 'Spatial audio'),
  _ => switches.labelFor(key) ?? key,
};

/// Applies a control change, showing a HeyMelody-aligned confirmation dialog
/// when turning on a feature that conflicts with another active sound feature.
void requestControlChange(
  BuildContext context,
  Devices d,
  String key,
  int value, {
  int? expected,
}) {
  final session = expected ?? d.session;
  final candidates = value > 0 ? _runtimeControlMutex[key] : null;
  final activeConflicts = candidates == null
      ? const <String>[]
      : [
          for (final other in candidates)
            if ((d.effectiveValue(other) ?? 0) > 0 && d.canEdit(other)) other,
        ];
  if (activeConflicts.isEmpty) {
    d.change(key, value, expected: session);
    return;
  }
  final targetName = _controlDisplayName(key);
  final conflictNames = activeConflicts
      .map(_controlDisplayName)
      .join(tr('、', ', '));
  unawaited(
    confirmAction(
      context,
      title: tr('开启 $targetName？', 'Turn on $targetName?'),
      message: tr(
        '为提供最佳音效体验，开启 $targetName 将关闭 $conflictNames。',
        'Turning on $targetName will turn off $conflictNames for optimal sound experience.',
      ),
      action: tr('开启', 'Turn on'),
    ).then((ok) {
      if (ok != true ||
          !context.mounted ||
          d.session != session ||
          !d.canEdit(key) ||
          !d.options(key).contains(value) ||
          d.effectiveValue(key) == value) {
        return;
      }
      for (final other in activeConflicts) {
        if ((d.effectiveValue(other) ?? 0) > 0 && d.canEdit(other)) {
          d.change(other, 0, expected: session);
        }
      }
      d.change(key, value, expected: session);
    }),
  );
}

Widget feature(BuildContext c, Devices d, String key, {String? detail}) {
  final session = d.session;
  final value = d.effectiveValue(key) == 1;
  final pending = d.isPending(key);
  final label = switches.labelFor(key) ?? key;
  final readOnly = d.options(key).isEmpty;
  final enabled = d.canEdit(key) && !readOnly;
  final resolvedDetail = switch ((detail, readOnly)) {
    (final text?, true) => tr('$text · 只读', '$text · Read only'),
    (final text?, false) => text,
    (null, true) => tr('只读', 'Read only'),
    (null, false) => null,
  };
  final toggle = p.Switch(
    semanticLabel: label,
    value: value,
    onChanged: enabled
        ? (v) => requestControlChange(c, d, key, v ? 1 : 0, expected: session)
        : null,
  );
  return row(
    c,
    switchIcon(key),
    label,
    detail: resolvedDetail,
    tap: enabled
        ? () =>
              requestControlChange(c, d, key, value ? 0 : 1, expected: session)
        : null,
    end: pending
        ? Row(
            mainAxisSize: MainAxisSize.min,
            spacing: 8,
            children: [pendingIcon(c, size: 16), toggle],
          )
        : toggle,
  );
}

Widget deviceChoiceRow(
  BuildContext context,
  Devices d,
  String key,
  IconData? icon,
  String label,
  Map<int, String> names, {
  String? fallback,
  bool inlineValue = false,
}) {
  final session = d.session;
  final current = d.effectiveValue(key);
  final options = d.options(key);
  final canEdit = d.canEdit(key);
  return choiceRow<int>(
    context,
    icon,
    label,
    current,
    {for (final v in options) v: names[v] ?? tr('选项 $v', 'Option $v')},
    !canEdit
        ? null
        : (next) {
            if (d.effectiveValue(key) != next &&
                d.options(key).contains(next)) {
              requestControlChange(context, d, key, next, expected: session);
            }
          },
    fallback: names[current] ?? fallback ?? current?.toString(),
    inlineValue: inlineValue,
    pending: d.isPending(key),
  );
}

class CycleModeControl extends StatefulWidget {
  const CycleModeControl(
    this.d, {
    super.key,
    required this.controlKey,
    required this.title,
  });

  final Devices d;
  final String controlKey;
  final String title;

  @override
  State<CycleModeControl> createState() => _CycleModeControlState();
}

class _CycleModeControlState extends State<CycleModeControl> {
  Timer? _warnTimer;
  bool _warnMin = false;

  @override
  void dispose() {
    _warnTimer?.cancel();
    super.dispose();
  }

  void _clearWarning() {
    _warnTimer?.cancel();
    _warnTimer = null;
    if (_warnMin && mounted) {
      setState(() => _warnMin = false);
    }
  }

  void _notifyMinimum() {
    HapticFeedback.lightImpact();
    _warnTimer?.cancel();
    if (!_warnMin && mounted) {
      setState(() => _warnMin = true);
    }
    _warnTimer = Timer(const Duration(milliseconds: 1400), () {
      if (mounted) {
        setState(() => _warnMin = false);
      }
    });
  }

  @override
  Widget build(BuildContext context) {
    final d = widget.d;
    final key = widget.controlKey;
    final mask = d.effectiveValue(key) ?? 0;
    final options = d.options(key);
    final readOnly = options.length <= 1;
    final pending = d.isPending(key);
    final interactive = d.canEdit(key) && !readOnly;
    final supportedMask = options.fold<int>(mask, (acc, v) => acc | v);
    final items = <(int, String)>[
      for (final item in cycleModeBits)
        if ((supportedMask & item.$1) != 0) item,
    ];
    final session = d.session;
    int selectedCount(int value) =>
        items.where((item) => value & item.$1 != 0).length;
    final minimum = readOnly
        ? 0
        : options.map(selectedCount).reduce((a, b) => a < b ? a : b);

    CheckOptionTile buildTile(int index, int columns) {
      final (bit, label) = items[index];
      final checked = (mask & bit) != 0;
      final nextMask = checked ? (mask & ~bit) : (mask | bit);
      final allowed = options.contains(nextMask);
      final atMinimum = checked && selectedCount(nextMask) < minimum;
      VoidCallback? onPressed;
      if (interactive) {
        if (allowed) {
          onPressed = () {
            _clearWarning();
            HapticFeedback.selectionClick();
            d.change(key, nextMask, expected: session);
          };
        } else if (atMinimum) {
          onPressed = _notifyMinimum;
        }
      }
      return CheckOptionTile(
        key: ValueKey('cycle.$key.$bit'),
        centered: columns == items.length,
        label: label,
        checked: checked,
        enabled: interactive && (allowed || atMinimum),
        inert: false,
        onPressed: onPressed,
      );
    }

    return Column(
      key: ValueKey('cycleControl.$key'),
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        p.ListRow(
          minHeight: 54,
          minVerticalPadding: 10,
          leading: settingIcon(context, Icons.loop_rounded),
          trailing: pending ? pendingBadge(context, compact: true) : null,
          title: Text(
            widget.title,
            style: context.txt(16, weight: FontWeight.w600),
          ),
          subtitle: AnimatedDefaultTextStyle(
            duration: const Duration(milliseconds: 180),
            style: p.AppTextStyle.footnote
                .of(context)
                .copyWith(
                  fontSize: 12.5,
                  fontWeight: context.adjustedWeight(
                    _warnMin ? FontWeight.w600 : FontWeight.w400,
                  ),
                  color: _warnMin ? context.colors.error : context.faint,
                ),
            child: Text(
              readOnly
                  ? tr('只读', 'Read only')
                  : tr('至少选择 $minimum 项', 'Select at least $minimum'),
            ),
          ),
        ),
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 2, 16, 14),
          child: CheckOptionGrid([
            for (final item in items) item.$2,
          ], itemBuilder: buildTile),
        ),
      ],
    );
  }
}

/// Keep a common column width for all rows, including the last one.
/// Measure with the selected weight so a tap never reflows the grid.
class CheckOptionGrid extends StatelessWidget {
  const CheckOptionGrid(this.labels, {super.key, required this.itemBuilder});

  final List<String> labels;
  final CheckOptionTile Function(int index, int columns) itemBuilder;

  @override
  Widget build(BuildContext context) {
    if (labels.isEmpty) return const SizedBox.shrink();
    final style = _settingValueStyle(context)
        .copyWith(fontWeight: context.adjustedWeight(FontWeight.w600));
    final scale = MediaQuery.textScalerOf(context);
    final direction = Directionality.of(context);
    const gap = 8.0;
    final widest = labels
        .map(
          (label) => TextPainter.computeWidth(
            text: TextSpan(text: label, style: style),
            textDirection: direction,
            textScaler: scale,
            maxLines: 1,
          ),
        )
        .reduce(math.max);
    // Tick, label gap, inner padding and 2 dp for rounding.
    final minimum = widest + 18 + 7 + 24 + 2;
    return LayoutBuilder(
      builder: (context, box) {
        final limit = math.min(labels.length, labels.length == 4 ? 2 : 3);
        final fit = ((box.maxWidth + gap) / (minimum + gap)).floor().clamp(
          1,
          limit,
        );
        final columns = labels.length == 3 && fit == 2 ? 1 : fit;
        return Column(
          spacing: gap,
          children: [
            for (int start = 0; start < labels.length; start += columns)
              Row(
                spacing: gap,
                children: [
                  for (int i = start; i < start + columns; i++)
                    Expanded(
                      child: i < labels.length
                          ? itemBuilder(i, columns)
                          : const SizedBox.shrink(),
                    ),
                ],
              ),
          ],
        );
      },
    );
  }
}

class CheckOptionTile extends StatelessWidget {
  const CheckOptionTile({
    super.key,
    required this.label,
    required this.checked,
    required this.enabled,
    required this.inert,
    this.exclusive = false,
    this.centered = false,
    required this.onPressed,
  });

  final String label;
  final bool checked;
  final bool enabled;
  final bool inert;
  final bool exclusive;
  final bool centered;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) {
    final colors = context.colors;
    final muted = !enabled && !inert;
    final accent = muted
        ? colors.onSurface.withValues(alpha: 0.38)
        : colors.primary;
    final border = checked
        ? accent.withValues(alpha: muted ? 0.3 : 0.42)
        : context.hair;
    final fill = checked
        ? accent.withValues(alpha: context.dark ? 0.2 : 0.11)
        : null;
    final labelColor = muted
        ? colors.onSurface.withValues(alpha: 0.38)
        : checked
        ? colors.onSurface
        : context.faint;

    return Semantics(
      checked: checked,
      inMutuallyExclusiveGroup: exclusive,
      enabled: enabled,
      button: true,
      label: label,
      child: p.Card(
        fill: fill,
        inert: inert,
        isSelected: checked,
        shape: p.AppShape.all(14).copyWith(
          side: BorderSide(color: border, width: checked ? 1 : 0.7),
        ),
        onPressed: onPressed,
        padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 32),
          child: Row(
            mainAxisAlignment: centered
                ? MainAxisAlignment.center
                : MainAxisAlignment.start,
            spacing: 7,
            children: [
              AnimatedContainer(
                duration: const Duration(milliseconds: 160),
                curve: Curves.easeOut,
                width: 18,
                height: 18,
                decoration: BoxDecoration(
                  color: checked ? accent : Colors.transparent,
                  borderRadius: BorderRadius.circular(5.5),
                  border: Border.all(
                    color: checked
                        ? accent
                        : (muted
                              ? colors.onSurface.withValues(alpha: 0.38)
                              : context.faint.withValues(alpha: 0.65)),
                    width: 1.6,
                  ),
                ),
                child: checked
                    ? Icon(
                        Icons.check_rounded,
                        size: 13,
                        color: muted ? colors.surface : colors.onPrimary,
                      )
                    : null,
              ),
              Flexible(
                child: Text(
                  label,
                  textAlign: centered ? TextAlign.center : TextAlign.start,
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                  style: _settingValueStyle(context).copyWith(
                    fontWeight: context.adjustedWeight(
                      checked ? FontWeight.w600 : FontWeight.w500,
                    ),
                    color: labelColor,
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

Widget soundControlTitle(
  BuildContext context,
  IconData icon,
  String title, {
  bool compact = false,
  bool pending = false,
}) => Stack(
  alignment: AlignmentDirectional.centerEnd,
  children: [
    Row(
      spacing: compact ? 8 : 16,
      children: [
        if (compact)
          Icon(icon, size: 19, color: context.colors.primary)
        else
          settingIcon(context, icon),
        Expanded(
          child: Text(title, style: context.txt(16, weight: FontWeight.w600)),
        ),
      ],
    ),
    if (pending)
      IgnorePointer(
        child: compact
            ? pendingIcon(context, size: 16)
            : pendingBadge(context, compact: false),
      ),
  ],
);

enum _NoiseGroup { anc, adaptive, off, transparency, other }

class NoiseControlBody extends StatefulWidget {
  const NoiseControlBody(
    this.d, {
    super.key,
    this.offlinePlaceholder = false,
    this.compactHeading = false,
  });
  final bool compactHeading;

  final Devices d;
  final bool offlinePlaceholder;

  @override
  State<NoiseControlBody> createState() => _NoiseControlBodyState();
}

class _NoiseControlBodyState extends State<NoiseControlBody> {
  String? _deviceKey;
  int? _lastAncMode;

  static const _ancSubOrder = <int>[3, 8, 4, 7];

  void _syncMemory(String deviceKey, int? current) {
    if (_deviceKey != deviceKey) {
      _deviceKey = deviceKey;
      _lastAncMode = null;
    }
    if (current == null) return;
    if (_ancSubOrder.contains(current)) {
      _lastAncMode = current;
    }
  }

  _NoiseGroup _groupOf(int mode) => switch (mode) {
    1 => _NoiseGroup.off,
    2 || 6 => _NoiseGroup.transparency,
    3 || 4 || 5 || 7 || 8 => _NoiseGroup.anc,
    10 => _NoiseGroup.adaptive,
    _ => _NoiseGroup.other,
  };

  int? _targetForGroup(_NoiseGroup group, List<int> modes) {
    switch (group) {
      case _NoiseGroup.off:
        return modes.contains(1) ? 1 : null;
      case _NoiseGroup.adaptive:
        return modes.contains(10) ? 10 : null;
      case _NoiseGroup.transparency:
        // Let the headset recall its variant when entering transparency.
        if (modes.contains(2)) return 2;
        if (modes.contains(6)) return 6;
        return null;
      case _NoiseGroup.anc:
        // Enter ANC without issuing a strength change. Only fall back to a
        // remembered level on headsets without a generic ANC command.
        if (modes.contains(5)) return 5;
        if (_lastAncMode != null && modes.contains(_lastAncMode)) {
          return _lastAncMode;
        }
        for (final preferred in const [7, 4, 8, 3]) {
          if (modes.contains(preferred)) return preferred;
        }
        return null;
      case _NoiseGroup.other:
        return null;
    }
  }

  @override
  Widget build(BuildContext context) {
    final d = widget.d;
    final modes = d.options('anc');
    final current = d.effectiveValue('anc');
    final canEdit = d.canEdit('anc');
    final pending = d.isPending('anc');
    // The four-way control has less room for a full mode name.
    final transparency = tr(
      '通透',
      modes.contains(10) || _stackSettingValue(context)
          ? 'Ambient'
          : 'Transparency',
    );
    _syncMemory(d.currentDeviceId, current);

    if (current == null) {
      if (!widget.offlinePlaceholder) return const SizedBox.shrink();
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              Icon(Icons.graphic_eq_rounded, size: 19, color: context.faint),
              const SizedBox(width: 8),
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      tr('降噪控制', 'Noise control'),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: context.txt(15.5, weight: FontWeight.w700),
                    ),
                    Text(
                      tr('未连接', 'Disconnected'),
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: context.txt(11.5, color: context.faint),
                    ),
                  ],
                ),
              ),
            ],
          ),
          const SizedBox(height: 12),
          DraggableSegments<_NoiseGroup>(
            segments: [
              (_NoiseGroup.anc, tr('降噪', 'ANC')),
              (_NoiseGroup.off, tr('关闭', 'Off')),
              (_NoiseGroup.transparency, transparency),
            ],
            value: _NoiseGroup.off,
            onChanged: null,
          ),
        ],
      );
    }

    final session = d.session;
    final ancSubModes = [
      for (final m in _ancSubOrder)
        if (modes.contains(m)) m,
    ];
    final transparencySubModes = [
      if (modes.contains(2)) 2,
      if (modes.contains(6)) 6,
    ];
    final primarySegments = <(_NoiseGroup, String)>[
      if (ancSubModes.isNotEmpty || modes.contains(5))
        (_NoiseGroup.anc, tr('降噪', 'ANC')),
      if (modes.contains(10)) (_NoiseGroup.adaptive, tr('自适应', 'Adaptive')),
      if (modes.contains(1)) (_NoiseGroup.off, tr('关闭', 'Off')),
      if (transparencySubModes.isNotEmpty)
        (_NoiseGroup.transparency, transparency),
    ];
    final extraModes = [
      for (final m in modes)
        if (_groupOf(m) == _NoiseGroup.other) m,
    ];
    final activeGroup = _groupOf(current);

    final (
      String? subTitle,
      List<(int, String)> subSegments,
    ) = switch (activeGroup) {
      _NoiseGroup.anc when ancSubModes.length >= 2 => (
        tr('降噪强度', 'ANC level'),
        [
          for (final m in ancSubModes)
            (
              m,
              m == 8 && ancSubModes.length >= 4 && _stackSettingValue(context)
                  ? tr('中度', 'Med')
                  : (noiseNames.labelFor(m) ?? '$m'),
            ),
        ],
      ),
      _NoiseGroup.transparency when transparencySubModes.length >= 2 => (
        tr('通透模式', 'Transparency mode'),
        [
          for (final m in transparencySubModes)
            (
              m,
              m == 2 ? tr('标准', 'Standard') : (noiseNames.labelFor(m) ?? '$m'),
            ),
        ],
      ),
      _ => (null, const <(int, String)>[]),
    };

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        soundControlTitle(
          context,
          Icons.graphic_eq_rounded,
          tr('降噪控制', 'Noise control'),
          compact: widget.compactHeading,
          pending: pending,
        ),
        const SizedBox(height: 12),
        if (primarySegments.length >= 2)
          DraggableSegments<_NoiseGroup>(
            key: const ValueKey('noisePrimarySegments'),
            segments: primarySegments,
            value: activeGroup,
            onChanged: canEdit
                ? (group) {
                    final target = _targetForGroup(group, modes);
                    if (target != null && target != current) {
                      d.change('anc', target, expected: session);
                    }
                  }
                : null,
          )
        else if (modes.isNotEmpty)
          Wrap(
            spacing: 8,
            runSpacing: 6,
            children: [
              for (final m in modes)
                PrismPill(
                  label: noiseNames.labelFor(m) ?? tr('模式 $m', 'Mode $m'),
                  selected: current == m,
                  onTap: canEdit
                      ? () => d.change('anc', m, expected: session)
                      : null,
                ),
            ],
          ),
        AnimatedSize(
          duration: const Duration(milliseconds: 200),
          curve: Curves.easeOutCubic,
          alignment: Alignment.topCenter,
          clipBehavior: Clip.none,
          child: AnimatedSwitcher(
            duration: const Duration(milliseconds: 180),
            switchInCurve: Curves.easeOutCubic,
            switchOutCurve: Curves.easeInCubic,
            child: subSegments.isNotEmpty
                ? Column(
                    key: ValueKey(activeGroup),
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      const SizedBox(height: 12),
                      if (subTitle != null) ...[
                        Padding(
                          padding: const EdgeInsets.only(left: 4),
                          child: Text(
                            subTitle,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: context.txt(
                              12,
                              weight: FontWeight.w600,
                              color: context.faint,
                            ),
                          ),
                        ),
                        const SizedBox(height: p.segmentedControlOverhangY),
                      ],
                      DraggableSegments<int>(
                        key: ValueKey('noiseSubSegments.$activeGroup'),
                        tonal: true,
                        segments: subSegments,
                        value: current,
                        onChanged: canEdit
                            ? (mode) => d.change('anc', mode, expected: session)
                            : null,
                      ),
                    ],
                  )
                : const SizedBox.shrink(key: ValueKey('noiseSubEmpty')),
          ),
        ),
        if (extraModes.isNotEmpty)
          Padding(
            padding: const EdgeInsets.only(top: 12),
            child: Wrap(
              spacing: 8,
              runSpacing: 6,
              children: [
                for (final m in extraModes)
                  PrismPill(
                    label: noiseNames.labelFor(m) ?? tr('模式 $m', 'Mode $m'),
                    selected: current == m,
                    onTap: canEdit
                        ? () => d.change('anc', m, expected: session)
                        : null,
                  ),
              ],
            ),
          ),
      ],
    );
  }
}

void hearingSheet(BuildContext c, Devices d) {
  sheet(c, d, tr('黄金听感曲线', 'Golden Sound profile'), (ctx) {
    final ears = d.device['hearing'] as List?;
    if (ears == null || ears.length != 2) {
      return [
        hint(
          ctx,
          tr('耳机没有返回完整资料', 'The earbuds returned an incomplete profile'),
        ),
      ];
    }
    return [
      for (final (side, name) in [
        (0, tr('左耳', 'Left')),
        (1, tr('右耳', 'Right')),
      ]) ...[
        hint(ctx, name),
        Padding(
          padding: const EdgeInsets.symmetric(horizontal: 16),
          child: Row(
            children: [
              for (final (i, gain) in (ears[side] as List).cast<int>().indexed)
                Expanded(
                  child: Semantics(
                    label: tr(
                      '$name · 频段 ${i + 1} · $gain',
                      '$name · Band ${i + 1} · $gain',
                    ),
                    child: Column(
                      children: [
                        Text(
                          gain > 0 ? '+$gain' : '$gain',
                          style: ctx.txt(13, weight: FontWeight.w600),
                        ),
                        Container(
                          height: 84,
                          margin: const EdgeInsets.all(5),
                          child: Stack(
                            alignment: Alignment.center,
                            children: [
                              const p.Divider(),
                              Positioned(
                                top: gain >= 0
                                    ? 42 - (gain * 3.0).clamp(0.0, 40.0)
                                    : 42,
                                child: SizedBox(
                                  width: 14,
                                  height: (gain.abs() * 3.0).clamp(2.0, 40.0),
                                  child: p.Surface(
                                    shape: p.AppShape.full,
                                    color: side == 0
                                        ? ctx.colors.primary
                                        : ctx.colors.tertiary,
                                    child: const SizedBox.expand(),
                                  ),
                                ),
                              ),
                            ],
                          ),
                        ),
                        Text(
                          tr('档 ${i + 1}', 'Band ${i + 1}'),
                          style: ctx.txt(12, color: ctx.faint),
                        ),
                      ],
                    ),
                  ),
                ),
            ],
          ),
        ),
      ],
    ];
  });
}

class AppearanceScope extends InheritedWidget {
  const AppearanceScope({
    super.key,
    required this.filled,
    required this.fontWeightScale,
    required super.child,
  });
  final bool filled;
  final int? fontWeightScale;
  static AppearanceScope? of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<AppearanceScope>();
  static bool filledOf(BuildContext context) => of(context)?.filled ?? true;

  @override
  bool updateShouldNotify(AppearanceScope oldWidget) =>
      filled != oldWidget.filled ||
      fontWeightScale != oldWidget.fontWeightScale;
}

Color peerConnectedColor(BuildContext context) => context.colors.primary;

String peerDisplayName(Data peer, int index) {
  final raw = (peer['name'] as String? ?? '').trim();
  return raw.isEmpty ? tr('设备 ${index + 1}', 'Device ${index + 1}') : raw;
}

IconData peerDeviceIcon(Data peer) {
  final type = peer['deviceType'] as int? ?? 0;
  if (type == 1) return Icons.smartphone_rounded;
  if (type == 2) return Icons.laptop_mac_rounded;
  if (type == 3) return Icons.tablet_mac_rounded;
  if (type == 4) return Icons.watch_rounded;
  if (peer['local'] == true) return Icons.smartphone_rounded;
  final lower = (peer['name'] as String? ?? '').toLowerCase();
  if (RegExp(
    r'mac|book|pc|win|laptop|desktop|thinkpad|surface|matebook|xps|rog|legion|imac|电脑|笔记本',
  ).hasMatch(lower)) {
    return Icons.laptop_mac_rounded;
  }
  if (RegExp(r'ipad|pad|tab|tablet|平板').hasMatch(lower)) {
    return Icons.tablet_mac_rounded;
  }
  if (RegExp(r'watch|band|手表|手环').hasMatch(lower)) {
    return Icons.watch_rounded;
  }
  if (RegExp(r'tv|电视|投影').hasMatch(lower)) {
    return Icons.tv_rounded;
  }
  if (RegExp(
    r'phone|iphone|oneplus|oppo|realme|find|reno|ace|pixel|galaxy|xiaomi|redmi|huawei|vivo|iqoo|honor|手机',
  ).hasMatch(lower)) {
    return Icons.smartphone_rounded;
  }
  return Icons.devices_other_rounded;
}

Future<void> _confirmForgetPeer(
  BuildContext context,
  Devices d,
  int index,
  String name,
) async {
  if (!d.canEdit('forget.$index')) return;
  final token = d.session;
  final ok = await confirmAction(
    context,
    title: tr('删除设备「$name」？', 'Forget “$name”?'),
    message: tr(
      '耳机将清除该设备的连接记录，之后如需使用需重新连接。',
      'Your earbuds will forget this device. You’ll need to reconnect it to use it again.',
    ),
    action: tr('删除', 'Forget'),
    destructive: true,
  );
  if (ok != true || !context.mounted) return;
  // The earbuds can refresh or reorder paired devices during confirmation.
  final peers = d.peers;
  if (index >= peers.length ||
      peerDisplayName(peers[index], index) != name ||
      !_canForgetPeer(d, index, peers[index])) {
    return;
  }
  d.change('forget.$index', 1, expected: token);
}

String get multipointTitle => tr('多设备连接', 'Multipoint');

String? multipointStatus(Devices d) {
  final peers = d.peers;
  final count = peers.where((peer) => peer['connected'] == true).length;
  if (d.value('dual') == 0) {
    return count == 0
        ? tr('已关闭', 'Off')
        : tr('已关闭 · 已连 $count 台', 'Off · $count connected');
  }
  if (peers.isEmpty) return d.value('dual') == 1 ? tr('已开启', 'On') : null;
  return count == 0
      ? tr('未连接', 'No devices connected')
      : tr('已连接 $count 台', '$count connected');
}

Widget _preferredDeviceRow(BuildContext context, Devices d) {
  final peers = d.peers;
  final current = d.effectiveValue('priority') ?? -1;
  final pending = d.isPending('priority');
  final session = d.session;
  final labels = {
    -1: tr('自动', 'Auto'),
    for (final (i, peer) in peers.indexed) i: peerDisplayName(peer, i),
  };
  final options = d.options('priority').where(labels.containsKey).toList();
  final enabled = d.canEdit('priority') && options.any((i) => i != current);

  void select(int i) {
    if (!context.mounted ||
        d.effectiveValue('priority') == i ||
        !d.options('priority').contains(i)) {
      return;
    }
    final latest = d.peers;
    if (i >= 0 &&
        (i >= latest.length || peerDisplayName(latest[i], i) != labels[i])) {
      return;
    }
    HapticFeedback.selectionClick();
    d.change('priority', i, expected: session);
  }

  // Keep the selected name visible while the menu is open, even if it wraps.
  void open(BuildContext target) {
    final box = target.findRenderObject() as RenderBox;
    final bounds = box.localToGlobal(Offset.zero) & box.size;
    Navigator.of(target).push(
      p.AnchoredPopupRoute<void>(
        placement: p.PopupPlacement.belowPoint,
        barrierLabel: MaterialLocalizations.of(target).modalBarrierDismissLabel,
        anchorOf: () => bounds.bottomRight & Size.zero,
        avoid: bounds,
        builder: (_) => p.PopupMenu(
          maxVisibleItems: 6,
          items: [
            for (final i in options)
              p.PopupMenuItem(
                label: labels[i]!,
                checked: i == current,
                onPressed: () => select(i),
              ),
          ],
        ),
      ),
    );
  }

  return Builder(
    builder: (target) => row(
      context,
      Icons.star_outline_rounded,
      tr('优先连接', 'Preferred device'),
      value: labels[current] ?? '—',
      tap: enabled ? () => open(target) : null,
      end: enabled ? _choiceEnd(context, null, pending: pending) : null,
    ),
  );
}

void openMultipointSettings(BuildContext context, Devices d) {
  devicePage(context, d, multipointTitle, (ctx) {
    final peers = d.peers;
    final hasDual = d.controls.containsKey('dual');
    final hasPriority = d.controls.containsKey('priority') && peers.isNotEmpty;
    return [
      if (hasDual || hasPriority)
        Panel([
          if (hasDual) feature(ctx, d, 'dual'),
          if (hasPriority) _preferredDeviceRow(ctx, d),
        ]),
      if (peers.isNotEmpty)
        _PairedDevices(d: d)
      else if (!hasDual)
        hint(ctx, tr('暂无配对设备', 'No paired devices')),
    ];
  });
}

class MultipointCard extends StatelessWidget {
  const MultipointCard({super.key, required this.d, this.offline = false});

  final Devices d;
  final bool offline;

  @override
  Widget build(BuildContext context) {
    final peers = offline ? const <Data>[] : d.peers;
    final hasDual = !offline && d.controls.containsKey('dual');
    final dualOn = !hasDual || d.value('dual') == 1;
    final priorityValue = !offline && d.controls.containsKey('priority')
        ? d.value('priority')
        : null;

    final ordered =
        <(int, Data)>[for (final (i, peer) in peers.indexed) (i, peer)]
          ..sort((a, b) {
            int rank((int, Data) item) {
              final p = item.$2;
              if (p['connected'] == true) {
                if (p['local'] == true) return 0;
                if (p['playing'] == true) return 1;
                return 2;
              }
              if (p['priority'] == true || priorityValue == item.$1) return 3;
              return 4;
            }

            final diff = rank(a) - rank(b);
            return diff != 0 ? diff : a.$1 - b.$1;
          });
    final visible = ordered.take(3).toList();

    return Panel([
      DashboardCardHeading(
        icon: Icons.devices_rounded,
        title: multipointTitle,
        subtitle: offline ? null : multipointStatus(d),
        action: tr('详情', 'Details'),
        onPressed: offline ? null : () => openMultipointSettings(context, d),
      ),
      const SizedBox(height: 14),
      if (offline)
        Row(
          children: [
            Expanded(
              child: _PeerCirclePlaceholder(
                icon: Icons.smartphone_rounded,
                label: tr('手机', 'Phone'),
              ),
            ),
            Expanded(
              child: _PeerCirclePlaceholder(
                icon: Icons.laptop_mac_rounded,
                label: tr('电脑', 'Computer'),
              ),
            ),
          ],
        )
      else if (visible.isEmpty)
        p.ListRow(
          padding: EdgeInsets.zero,
          horizontalTitleGap: 12,
          leading: _peerAvatar(context, Icons.devices_rounded, radius: 22),
          title: Text(
            dualOn
                ? tr('暂无配对设备', 'No paired devices')
                : tr('多设备连接已关闭', 'Multipoint is off'),
          ),
          trailing: !dualOn && d.options('dual').contains(1)
              ? p.TextButton(
                  onPressed: d.editable ? () => d.change('dual', 1) : null,
                  child: Text(tr('开启', 'Turn on')),
                )
              : null,
        )
      else ...[
        Row(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            for (final (index, peer) in visible)
              Expanded(
                child: _PeerCircleNode(
                  d: d,
                  index: index,
                  peer: peer,
                  isPriority:
                      peer['priority'] == true || priorityValue == index,
                ),
              ),
          ],
        ),
        if (peers.length > 3) ...[
          const SizedBox(height: 10),
          Text(
            tr(
              '共 ${peers.length} 台设备',
              '${peers.length} ${peers.length == 1 ? 'device' : 'devices'}',
            ),
            textAlign: TextAlign.center,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: context.txt(11, color: context.faint),
          ),
        ],
      ],
    ], inset: 16);
  }
}

Widget _peerAvatar(
  BuildContext context,
  IconData icon, {
  bool connected = false,
  double radius = 26,
}) => CircleAvatar(
  radius: radius,
  backgroundColor: connected
      ? peerConnectedColor(context)
      : context.colors.surfaceContainerHighest,
  foregroundColor: connected ? context.colors.onPrimary : context.faint,
  child: Icon(icon, size: radius * .94),
);

class _PeerCirclePlaceholder extends StatelessWidget {
  const _PeerCirclePlaceholder({required this.icon, required this.label});

  final IconData icon;
  final String label;

  @override
  Widget build(BuildContext context) {
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        _peerAvatar(context, icon),
        const SizedBox(height: 7),
        Text(
          label,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: context.txt(12.5, color: context.faint),
        ),
        const SizedBox(height: 2),
        Text(
          tr('未连接', 'Disconnected'),
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: context.txt(11, color: context.faint),
        ),
      ],
    );
  }
}

class _PeerCircleNode extends StatelessWidget {
  const _PeerCircleNode({
    required this.d,
    required this.index,
    required this.peer,
    required this.isPriority,
  });

  final Devices d;
  final int index;
  final Data peer;
  final bool isPriority;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final blue = peerConnectedColor(context);
    final name = peerDisplayName(peer, index);
    final connected = peer['connected'] == true;
    final local = peer['local'] == true;
    final playing = peer['playing'] == true;
    final canDisconnect =
        connected && !local && d.options('peer.$index').contains(0);
    final canConnect =
        !connected && !local && d.options('peer.$index').contains(1);

    final peerKey = 'peer.$index';
    final peerPending = d.isPending(peerKey);
    final canPeerEdit = d.canEdit(peerKey);
    VoidCallback? onTap;
    String tooltip;
    if (canDisconnect) {
      tooltip = tr('断开 $name', 'Disconnect $name');
      onTap = canPeerEdit
          ? () {
              HapticFeedback.selectionClick();
              d.change(peerKey, 0);
            }
          : null;
    } else if (canConnect) {
      tooltip = tr('连接 $name', 'Connect $name');
      onTap = canPeerEdit
          ? () {
              HapticFeedback.selectionClick();
              d.change(peerKey, 1);
            }
          : null;
    } else if (local) {
      tooltip = tr('本机 · 多设备连接', 'This device · Multipoint');
      onTap = () => openMultipointSettings(context, d);
    } else {
      tooltip = name;
    }

    final statusLabel = peerPending
        ? tr('处理中…', 'Updating…')
        : local
        ? (playing
              ? tr('本机 · 播放中', 'This device · Playing')
              : tr('本机', 'This device'))
        : playing
        ? tr('播放中', 'Playing')
        : connected
        ? tr('已连接', 'Connected')
        : isPriority
        ? tr('优先 · 未连', 'Preferred · Offline')
        : tr('未连接', 'Disconnected');

    return Tooltip(
      message: tooltip,
      child: p.PressSurface(
        fill: Colors.transparent,
        shape: p.AppShape.all(18),
        onPressed: onTap,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 4),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              SizedBox(
                width: 54,
                height: 54,
                child: Stack(
                  clipBehavior: Clip.none,
                  alignment: Alignment.center,
                  children: [
                    _peerAvatar(
                      context,
                      peerDeviceIcon(peer),
                      connected: connected,
                    ),
                    if (connected && playing)
                      Positioned(
                        right: -2,
                        bottom: -2,
                        child: CircleAvatar(
                          radius: 10,
                          backgroundColor: c.tertiary,
                          child: Icon(
                            Icons.graphic_eq_rounded,
                            size: 12,
                            color: c.onTertiary,
                          ),
                        ),
                      ),
                    if (isPriority)
                      Positioned(
                        right: -2,
                        top: -2,
                        child: CircleAvatar(
                          radius: 10,
                          backgroundColor: c.secondary,
                          child: Icon(
                            Icons.star_rounded,
                            size: 12,
                            color: c.onSecondary,
                            semanticLabel: tr('优先连接', 'Preferred device'),
                          ),
                        ),
                      ),
                  ],
                ),
              ),
              const SizedBox(height: 7),
              Text(
                name,
                maxLines: 1,
                overflow: TextOverflow.ellipsis,
                textAlign: TextAlign.center,
                style: context.txt(
                  12.5,
                  weight: connected ? FontWeight.w700 : FontWeight.w500,
                  color: connected ? c.onSurface : context.faint,
                ),
              ),
              const SizedBox(height: 2),
              FittedBox(
                fit: BoxFit.scaleDown,
                child: Text(
                  statusLabel,
                  maxLines: 1,
                  style: context.txt(
                    11,
                    weight: connected ? FontWeight.w600 : FontWeight.w500,
                    color: connected
                        ? blue
                        : isPriority
                        ? c.secondary
                        : context.faint,
                  ),
                ),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

bool _canForgetPeer(Devices d, int index, Data peer) =>
    peer['local'] != true &&
    peer['connected'] != true &&
    d.options('forget.$index').contains(1);

class _PairedDevices extends StatefulWidget {
  const _PairedDevices({required this.d});

  final Devices d;

  @override
  State<_PairedDevices> createState() => _PairedDevicesState();
}

class _PairedDevicesState extends State<_PairedDevices> {
  bool _editing = false;

  @override
  Widget build(BuildContext context) {
    final d = widget.d;
    final peers = d.peers;
    final canEdit = peers.indexed.any((e) => _canForgetPeer(d, e.$1, e.$2));
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SectionHeader(
          tr('已配对设备', 'Paired devices'),
          trailing: canEdit || _editing
              ? p.TextButton(
                  style: p.ButtonStyle.from(
                    foregroundColor: context.colors.primary,
                    minimumSize: const Size(48, 36),
                    padding: EdgeInsets.zero,
                  ),
                  onPressed: _editing || d.editable
                      ? () => setState(() => _editing = !_editing)
                      : null,
                  child: Text(_editing ? tr('完成', 'Done') : tr('编辑', 'Edit')),
                )
              : null,
        ),
        Panel([
          for (final (i, peer) in peers.indexed) ...[
            if (i > 0)
              Divider(
                indent: 66,
                endIndent: 16,
                height: 1,
                thickness: .6,
                color: context.hair,
              ),
            _PeerManageRow(d: d, index: i, peer: peer, editing: _editing),
          ],
        ]),
      ],
    );
  }
}

class _PeerManageRow extends StatelessWidget {
  const _PeerManageRow({
    required this.d,
    required this.index,
    required this.peer,
    required this.editing,
  });

  final Devices d;
  final int index;
  final Data peer;
  final bool editing;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final name = peerDisplayName(peer, index);
    final connected = peer['connected'] == true;
    final local = peer['local'] == true;
    final playing = connected && peer['playing'] == true;
    final priority = peer['priority'] == true || d.value('priority') == index;
    final next = connected ? 0 : 1;
    final canChange = !local && d.options('peer.$index').contains(next);
    final status = [
      if (local) tr('本机', 'This device'),
      if (playing)
        tr('播放中', 'Playing')
      else if (connected)
        tr('已连接', 'Connected')
      else
        tr('未连接', 'Offline'),
    ].join(' · ');
    final peerKey = 'peer.$index';
    final forgetKey = 'forget.$index';
    final peerPending = d.isPending(peerKey) || d.isPending(forgetKey);
    Widget? action;
    if (editing) {
      if (_canForgetPeer(d, index, peer)) {
        action = p.IconButton(
          tooltip: tr('删除 $name', 'Forget $name'),
          onPressed: d.canEdit(forgetKey)
              ? () => _confirmForgetPeer(context, d, index, name)
              : null,
          icon: d.isPending(forgetKey)
              ? pendingIcon(context, size: 18)
              : Icon(Icons.delete_outline_rounded, size: 20, color: c.error),
        );
      }
    } else if (canChange) {
      action = p.TextButton(
        onPressed: d.canEdit(peerKey) ? () => d.change(peerKey, next) : null,
        style: p.ButtonStyle.from(
          foregroundColor: connected ? c.onSurfaceVariant : c.primary,
          backgroundColor: connected
              ? c.surfaceContainerHighest
              : c.primary.withValues(alpha: .12),
          minimumSize: const Size(64, 34),
          fixedSize: Size.fromWidth(isEnglish ? 108 : 64),
          padding: const EdgeInsets.symmetric(horizontal: 10),
          textStyle: p.AppTextStyle.subheadline
              .of(context)
              .copyWith(
                fontSize: 13.5,
                fontWeight: context.adjustedWeight(FontWeight.w600),
              ),
        ),
        child: FittedBox(
          fit: BoxFit.scaleDown,
          child: Text(
            peerPending
                ? tr('处理中…', 'Updating…')
                : connected
                ? tr('断开', 'Disconnect')
                : tr('连接', 'Connect'),
          ),
        ),
      );
    }
    return p.ListRow(
      minHeight: 68,
      minVerticalPadding: 10,
      horizontalTitleGap: 8,
      leading: settingIcon(
        context,
        peerDeviceIcon(peer),
        color: connected ? c.primary : context.faint,
      ),
      title: Text(
        name,
        maxLines: 2,
        overflow: TextOverflow.ellipsis,
        style: context.txt(15.5, weight: FontWeight.w600),
      ),
      subtitle: Row(
        mainAxisSize: MainAxisSize.min,
        spacing: 4,
        children: [
          if (priority)
            Icon(
              Icons.star_rounded,
              size: 14,
              color: context.faint,
              semanticLabel: tr('优先连接', 'Preferred device'),
            ),
          if (playing)
            Icon(Icons.graphic_eq_rounded, size: 14, color: c.primary),
          Flexible(
            child: Text(
              status,
              style: context.txt(
                13,
                color: connected ? c.primary : context.faint,
              ),
            ),
          ),
        ],
      ),
      trailing: action,
    );
  }
}

Color? _parseSwatchHex(String? raw) {
  final text = raw?.trim();
  if (text == null || text.isEmpty) return null;
  final clean = text.startsWith('#') ? text.substring(1) : text;
  if (clean.length != 6) return null;
  final value = int.tryParse(clean, radix: 16);
  return value == null ? null : Color(0xFF000000 | value);
}

void openArtworkColorSheet(BuildContext context, Devices d) {
  sheet(context, d, tr('选择耳机配色', 'Choose earbud color'), (ctx) {
    final c = ctx.colors;
    final product = d.displayProduct?.trim().toUpperCase();
    final colorId = d.displayColor;
    final art = d.artworkFor(product, colorId);
    final choices = d.artworkChoicesFor(product, colorId);
    final selectedUrl = art?['selectedImage'] as String?;
    final currentColorName = art?['colorName'] as String?;
    final verified = art?['verifiedColor'] == true;
    final snippet = d.artworkMappingSnippet();

    return [
      if (product != null && product.isNotEmpty)
        hint(
          ctx,
          [
            d.displayModel,
            'ID $product',
            if (colorId != null) tr('配色 ID $colorId', 'Color ID $colorId'),
            tr('选定后将自动记住该配色', 'Your color will be saved automatically'),
          ].join(' · '),
        ),
      if (choices.isEmpty)
        Padding(
          padding: const EdgeInsets.fromLTRB(20, 8, 20, 20),
          child: Text(
            tr(
              '暂未获取到该型号的官方配色列表',
              'No official colors available for this model yet',
            ),
            style: ctx.txt(14, color: ctx.faint),
          ),
        )
      else
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 4, 16, 12),
          child: LayoutBuilder(
            builder: (context, constraints) {
              const gap = 10.0;
              final cols = constraints.maxWidth >= 420 ? 3 : 2;
              final itemWidth =
                  (constraints.maxWidth - gap * (cols - 1)) / cols;
              return Wrap(
                spacing: gap,
                runSpacing: gap,
                children: [
                  for (final choice in choices)
                    Builder(
                      builder: (_) {
                        final url = choice['image'] as String? ?? '';
                        final name =
                            (choice['name'] as String?)?.trim().isNotEmpty ==
                                true
                            ? choice['name'] as String
                            : tr('官方配色', 'Official color');
                        final swatch = _parseSwatchHex(
                          choice['hex'] as String?,
                        );
                        final isSelected =
                            (selectedUrl != null && selectedUrl == url) ||
                            (selectedUrl == null &&
                                art?['path'] != null &&
                                currentColorName == name);
                        return SizedBox(
                          width: itemWidth,
                          child: p.Card(
                            radius: 18,
                            isSelected: isSelected,
                            padding: const EdgeInsets.fromLTRB(10, 12, 10, 10),
                            onPressed: product == null || url.isEmpty
                                ? null
                                : () {
                                    HapticFeedback.selectionClick();
                                    d.selectArtwork(product, colorId, url);
                                    Navigator.of(ctx).pop();
                                  },

                            child: Column(
                              mainAxisSize: MainAxisSize.min,
                              children: [
                                SizedBox(
                                  height: 84,
                                  child: Stack(
                                    alignment: Alignment.center,
                                    children: [
                                      Image.network(
                                        url,
                                        height: 80,
                                        fit: BoxFit.contain,
                                        excludeFromSemantics: true,
                                        errorBuilder: (_, _, _) => CircleAvatar(
                                          radius: 24,
                                          backgroundColor:
                                              swatch ?? c.surfaceContainerHigh,
                                          child: Icon(
                                            Icons.earbuds_rounded,
                                            size: 22,
                                            color:
                                                swatch != null &&
                                                    swatch.computeLuminance() >
                                                        0.55
                                                ? Colors.black54
                                                : Colors.white70,
                                          ),
                                        ),
                                      ),
                                      if (isSelected)
                                        const Positioned(
                                          top: 0,
                                          right: 0,
                                          child: p.SelectionBadge(size: 18),
                                        ),
                                    ],
                                  ),
                                ),
                                const SizedBox(height: 8),
                                Row(
                                  mainAxisAlignment: MainAxisAlignment.center,
                                  mainAxisSize: MainAxisSize.min,
                                  children: [
                                    if (swatch != null) ...[
                                      Badge(
                                        smallSize: 10,
                                        backgroundColor: swatch,
                                      ),
                                      const SizedBox(width: 6),
                                    ],
                                    Flexible(
                                      child: Text(
                                        name,
                                        maxLines: 1,
                                        overflow: TextOverflow.ellipsis,
                                        style: ctx.txt(
                                          13,
                                          weight: isSelected
                                              ? FontWeight.w700
                                              : FontWeight.w600,
                                        ),
                                      ),
                                    ),
                                  ],
                                ),
                              ],
                            ),
                          ),
                        );
                      },
                    ),
                ],
              );
            },
          ),
        ),
      if (snippet != null && !verified)
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 0, 16, 12),
          child: p.OutlinedButton.icon(
            onPressed: () {
              Clipboard.setData(ClipboardData(text: snippet));
              Navigator.of(ctx).pop();
              ScaffoldMessenger.maybeOf(context)?.showSnackBar(
                SnackBar(
                  content: Text(
                    tr(
                      '已复制配色映射，可直接反馈收录以便后续自动匹配',
                      'Color mapping copied. Send it as feedback to help match colors automatically.',
                    ),
                  ),
                ),
              );
            },
            icon: const Icon(Icons.copy_rounded, size: 17),
            label: Text(tr('复制配色映射（提交收录）', 'Copy color mapping for feedback')),
          ),
        ),
    ];
  });
}
