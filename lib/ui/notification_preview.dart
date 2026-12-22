import 'dart:io';

import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import '../app_info.dart';
import '../device.dart';
import 'live_glyph.dart';
import 'notification_actions.dart';
import 'shared.dart';

// Simulate the headset's available mode groups without dispatching a command.
// Actual notification actions are resolved by Android's QuickActions.
int? _demoNoiseMode(Devices d) {
  if (!d.isCurrentDeviceOnline) return 7;
  final modes = d.options('anc');
  return const [7, 5, 4, 8, 3, 10, 2, 6, 1].where(modes.contains).firstOrNull ??
      d.value('anc');
}

String? demoNoiseLabel(Devices d) {
  final mode = _demoNoiseMode(d);
  if (mode == null) return null;
  if (!isEnglish) return noiseModeLabel(mode);
  // Keep the collapsed preview in sync with Android's LiveReadings.
  return switch (mode) {
    2 => 'Aware',
    3 => 'ANC low',
    4 => 'ANC max',
    6 => 'Voice',
    7 => 'Smart',
    8 => 'ANC mid',
    10 => 'Auto',
    _ => noiseModeLabel(mode),
  };
}

(String, String, int)? _nextNoise(Devices d, int? mode) {
  if (mode == null) return null;
  final allowed = d.isCurrentDeviceOnline ? d.options('anc') : const [1, 7, 2];
  const groups = [
    [1],
    [5, 7, 4, 8, 3],
    [10],
    [2, 6],
  ];
  final index = groups.indexWhere((group) => group.contains(mode));
  if (index < 0) return null;
  for (var i = 1; i < groups.length; i++) {
    final target = groups[(index + i) % groups.length]
        .where(allowed.contains)
        .firstOrNull;
    if (target == null) continue;
    final name = noiseModeLabel(target);
    if (target != 1) return (name, name, target);
    final previous = switch (mode) {
      2 || 6 => tr('通透', 'Transparency'),
      10 => tr('自适应', 'Adaptive'),
      _ => tr('降噪', 'ANC'),
    };
    return (
      (isEnglish ? 'Turn off $previous' : '关闭$previous'),
      (isEnglish ? '$previous off' : '$previous已关闭'),
      target,
    );
  }
  return null;
}

int? _minBud(int? left, int? right) {
  if (left != null && right != null) return left < right ? left : right;
  return left ?? right;
}

Widget _previewBody({
  required int? left,
  required int? right,
  required int? casePercent,
  required int? leftWear,
  required int? rightWear,
  required bool leftCharge,
  required bool rightCharge,
  required bool caseCharge,
  required int? ancMode,
  required Devices d,
  required int? lastCasePercent,
}) {
  String part(String name, int? percent, int? wear, bool charging) {
    final state = switch (wear) {
      _ when !d.notifWear => '',
      _ when charging => tr(' · 充电中', ' · Charging'),
      null => '',
      int value when value & 2 != 0 => tr(' · 佩戴中', ' · Worn'),
      int value when value & 1 != 0 => tr(' · 未佩戴', ' · Not worn'),
      _ => tr(' · 盒内', ' · In case'),
    };
    final value = percent == null ? '—' : '$percent%';
    return '$name $value$state';
  }

  final battery = [
    if (d.notifBuds) ...[
      part(tr('左耳', 'Left'), left, leftWear, leftCharge),
      part(tr('右耳', 'Right'), right, rightWear, rightCharge),
    ],
    if (d.notifCase)
      casePercent == null && lastCasePercent != null
          ? (isEnglish
                ? 'Case $lastCasePercent% (last seen)'
                : '充电盒 $lastCasePercent%（上次）')
          : part(
              tr('充电盒', 'Case'),
              casePercent,
              null,
              casePercent != null && caseCharge,
            ),
  ];
  final mode = d.notifAnc && ancMode != null ? noiseModeLabel(ancMode) : null;
  if (battery.isEmpty) return Text(mode ?? tr('已连接', 'Connected'));
  return Column(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      if (d.notifWear)
        for (final item in battery) Text(item)
      else
        Wrap(spacing: 10, children: [for (final item in battery) Text(item)]),
      if (mode != null) Text(mode),
    ],
  );
}

enum DemoScene { daily, right, battery, game, charging, low, ring, phone }

extension on LiveGlyph {
  Color tint(BuildContext context) => switch (this) {
    LiveGlyph.alert => context.colors.error,
    LiveGlyph.charging =>
      context.dark ? const Color(0xff89dba7) : const Color(0xff167444),
    LiveGlyph.ring =>
      context.dark ? const Color(0xffffc77a) : const Color(0xffa85b00),
    _ => context.colors.primary,
  };
}

/// With no demo scene this mirrors the ordinary notification's actual readings.
/// The interactive demo has no control channel and only changes local values.
class NotificationPreview extends StatefulWidget {
  const NotificationPreview({
    super.key,
    required this.d,
    this.scene,
    this.glyph,
    this.onFeedback,
  });
  final Devices d;
  final DemoScene? scene;
  final LiveGlyph? glyph;
  final ValueChanged<String>? onFeedback;

  @override
  State<NotificationPreview> createState() => _NotificationPreviewState();
}

class _NotificationPreviewState extends State<NotificationPreview> {
  final _values = <String, int>{};
  bool _stopped = false;

  // A short demonstration of each control, independent of the real earphones.
  Map<String, (String, String, int)> _choices(Devices d, int? mode) {
    final game = _values['game'] ?? (widget.scene == DemoScene.game ? 1 : 0);
    final spatial = _values['spatial'] ?? 0;
    final wind = _values['wind'] ?? 0;
    (String, String, int) toggle(String name, int value) => value == 0
        ? (
            (isEnglish ? 'Enable $name' : '开启$name'),
            (isEnglish ? '$name on' : '$name开启'),
            1,
          )
        : (
            (isEnglish ? 'Turn off $name' : '关闭$name'),
            (isEnglish ? '$name off' : '$name关闭'),
            0,
          );
    final controls = <String, (String, String, int)>{
      'anc': ?_nextNoise(d, mode),
      'game': toggle(tr('低延迟', 'Low latency'), game),
      'wind': toggle(tr('抗风噪', 'Wind reduction'), wind),
      'spatial':
          d.controls.containsKey('surround') &&
              !d.controls.containsKey('spatial')
          ? toggle(tr('空间音频', 'Spatial audio'), spatial)
          : switch (spatial) {
              0 => (tr('固定声场', 'Fixed audio'), tr('固定声场', 'Fixed audio'), 1),
              1 => (
                tr('头部追踪', 'Head tracking'),
                tr('头部追踪', 'Head tracking'),
                2,
              ),
              _ => (
                tr('关闭空间音频', 'Disable spatial audio'),
                tr('空间音频关闭', 'Spatial audio off'),
                0,
              ),
            },
    };
    final ids = d.isCurrentDeviceOnline
        ? d.notifActions.where((id) => d.notifActionLabels.containsKey(id))
        : d.notifActions;
    return {
      for (final id in ids.where(controls.containsKey).take(3))
        id: controls[id]!,
    };
  }

  @override
  Widget build(BuildContext context) {
    final d = widget.d;
    final scene = widget.scene;
    final actual = scene == null && d.isCurrentDeviceOnline;
    final model = d.isCurrentDeviceOnline ? d.displayModel : 'Enco X3';
    final lowDemo = scene == DemoScene.low;
    final charging = scene == DemoScene.charging;
    final rightOnly = scene == DemoScene.right;
    final left = actual
        ? d.part(0)['percent'] as int?
        : lowDemo
        ? 32
        : scene == DemoScene.battery
        ? 82 - d.liveOptions.step
        : 82;
    final right = actual
        ? d.part(1)['percent'] as int?
        : lowDemo
        ? 10
        : scene == DemoScene.battery
        ? 76 - d.liveOptions.step
        : 76;
    final box = actual ? d.part(2)['percent'] as int? : 60;
    final leftWear = actual
        ? d.part(0)['wear'] as int?
        : charging || rightOnly
        ? 0
        : 7;
    final rightWear = actual
        ? d.part(1)['wear'] as int?
        : charging
        ? 0
        : 7;
    final leftCharge = actual
        ? d.part(0)['charging'] == true
        : charging || rightOnly;
    final rightCharge = actual ? d.part(1)['charging'] == true : charging;
    final caseCharge = actual && d.part(2)['charging'] == true;
    final anc = actual ? d.value('anc') : _values['anc'] ?? _demoNoiseMode(d);
    final codec = d.notifCodec
        ? codecNames[actual ? d.value('codec') : 8]
        : null;
    final finder = scene == null
        ? finderTitle(d)
        : _stopped
        ? null
        : switch (scene) {
            DemoScene.ring => tr('耳机正在响铃', 'Earbuds ringing'),
            DemoScene.phone => tr('手机正在响铃', 'Phone ringing'),
            _ => null,
          };
    bool worn(int? wear, bool charge) =>
        !charge && wear != null && wear & 2 != 0;
    bool docked(int? wear, bool charge) =>
        charge || (wear != null && wear & 3 == 0);
    final leftDock = docked(leftWear, leftCharge);
    final rightDock = docked(rightWear, rightCharge);
    final leftWorn = worn(leftWear, leftCharge);
    final rightWorn = worn(rightWear, rightCharge);
    final useLeft = leftWorn || (!rightWorn && (!leftDock || rightDock));
    final useRight = rightWorn || (!leftWorn && (!rightDock || leftDock));
    final low = lowDemo || d.lowAlert;
    final lowLeft =
        low && useLeft && !leftCharge && (left ?? 101) <= d.lowThreshold;
    final lowRight =
        low && useRight && !rightCharge && (right ?? 101) <= d.lowThreshold;
    final warning = switch (true) {
      _ when lowLeft && lowRight => tr('双耳电量不足', 'Both batteries low'),
      _ when lowLeft => tr('左耳电量不足', 'Left battery low'),
      _ when lowRight => tr('右耳电量不足', 'Right battery low'),
      _
          when low &&
              d.notifCase &&
              !caseCharge &&
              (box ?? 101) <= d.lowThreshold =>
        tr('充电盒电量不足', 'Case battery low'),
      _ => null,
    };
    final title =
        finder ??
        warning ??
        (d.notifTitleAnc && anc != null
            ? '$model · ${noiseModeLabel(anc)}'
            : model);
    final body = finder != null
        ? Text(model)
        : _previewBody(
            left: left,
            right: right,
            casePercent: box,
            leftWear: leftWear,
            rightWear: rightWear,
            leftCharge: leftCharge,
            rightCharge: rightCharge,
            caseCharge: caseCharge,
            ancMode: anc,
            d: d,
            lastCasePercent: actual ? d.lastCasePercent : null,
          );
    final glyph = _stopped
        ? LiveGlyph.buds
        : widget.glyph ??
              (finder != null
                  ? LiveGlyph.ring
                  : warning != null
                  ? LiveGlyph.alert
                  : leftCharge && rightCharge
                  ? LiveGlyph.charging
                  : LiveGlyph.buds);
    final accent = glyph.tint(context);
    final minBud = _minBud(useLeft ? left : null, useRight ? right : null);
    final progress = finder == null && d.notifProgress ? minBud : null;
    final subtitle = [
      appName,
      if (finder == null && warning != null) model,
      if (finder == null) ?codec,
    ].join(' · ');
    final choices = scene == null ? null : _choices(d, anc);
    final buttons = choices == null
        ? {
            for (final key in d.visibleNotifActions)
              key: d.notifActionLabels[key]!,
          }
        : finder != null
        ? {'stop': tr('停止响铃', 'Stop ringing')}
        : choices.map((id, value) => MapEntry(id, value.$1));
    final color = d.device['color'] as int?;
    final image = d.isCurrentDeviceOnline && color != null
        ? (d.artworkFor(d.displayProduct, color)?['path'] as String?)
        : null;
    final compact =
        MediaQuery.sizeOf(context).width < 375 ||
        MediaQuery.textScalerOf(context).scale(14) > 17;
    final thumbnail = image == null || image.isEmpty
        ? null
        : Image.file(
            File(image),
            width: compact ? 40 : 60,
            height: compact ? 40 : 60,
            fit: BoxFit.contain,
            cacheWidth: 192,
            excludeFromSemantics: true,
            errorBuilder: (_, _, _) => const SizedBox.shrink(),
          );
    return p.Surface(
      color: context.colors.surfaceContainerHighest.withValues(
        alpha: context.dark ? .52 : .62,
      ),
      shape: p.AppShape.all(20),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(14, 12, 14, 14),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              children: [
                LiveMark(glyph, accent, size: 18),
                const SizedBox(width: 7),
                Expanded(
                  child: Text(
                    subtitle,
                    style: context.txt(
                      12,
                      weight: FontWeight.w600,
                      color: accent,
                    ),
                  ),
                ),
                if (compact) ?thumbnail,
              ],
            ),
            const SizedBox(height: 8),
            Row(
              children: [
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        title,
                        style: context.txt(15.5, weight: FontWeight.w700),
                      ),
                      const SizedBox(height: 4),
                      DefaultTextStyle.merge(
                        style: context.txt(13, color: context.faint),
                        child: body,
                      ),
                    ],
                  ),
                ),
                if (!compact) ?thumbnail,
              ],
            ),
            if (progress != null) ...[
              const SizedBox(height: 12),
              ClipRRect(
                borderRadius: BorderRadius.circular(4),
                child: LinearProgressIndicator(
                  value: progress / 100,
                  minHeight: 5,
                  color: accent,
                  backgroundColor: accent.withValues(alpha: .16),
                ),
              ),
            ],
            if (buttons.isNotEmpty) ...[
              const SizedBox(height: 12),
              NotificationButtons(
                d: d,
                labels: buttons,
                accent: finder == null ? null : accent,
                onTap: choices == null
                    ? null
                    : (key) {
                        if (key == 'stop') {
                          setState(() => _stopped = true);
                          widget.onFeedback?.call(
                            tr('已停止响铃', 'Ringing stopped'),
                          );
                          return;
                        }
                        final choice = choices[key]!;
                        setState(() => _values[key] = choice.$3);
                        widget.onFeedback?.call(choice.$2);
                      },
              ),
            ],
          ],
        ),
      ),
    );
  }
}
