import 'dart:math' as math;

import 'package:flutter/services.dart' show HapticFeedback;
import 'package:material_ui/material_ui.dart';

import '../device.dart';
import '../i18n.dart';
import 'device_controls.dart';
import 'shared.dart';

bool _hasBands(Devices d) => (d.device['bands'] as List?)?.isNotEmpty ?? false;

bool hasSoundSettings(Devices d) {
  final has = d.controls.containsKey;
  return d.isCurrentDeviceOnline &&
      (_hasBands(d) ||
          d.curves.isNotEmpty ||
          d.device['hearing'] is List ||
          soundSwitchKeys.any(has) ||
          levelKeys.keys.any(has));
}

Widget? noiseControlCard(BuildContext ctx, Devices d) {
  final hasAnc = d.value('anc') != null;
  final has = d.controls.containsKey;
  final saved = (d.value('personalSaved') ?? 0) > 0
      ? tr('已校准', 'Calibrated')
      : tr('未校准', 'Not calibrated');
  final instruction = tr('校准时请佩戴双耳', 'Wear both earbuds to calibrate');
  final calibration = tr('个性化降噪校准', 'Personalized ANC calibration');
  final extras = [
    for (final key in noiseSwitchKeys)
      if (key != 'personalized' && has(key)) feature(ctx, d, key),
  ];
  final personal = [
    if (has('personalized'))
      feature(
        ctx,
        d,
        'personalized',
        detail: !has('personal') && has('personalSaved') ? saved : null,
      ),
    if (has('personal'))
      taskRow(
        ctx,
        d,
        'personal',
        calibration,
        Icons.auto_awesome_outlined,
        detail: d.value('personal') == 1
            ? tr('正在校准，请保持佩戴', 'Keep both earbuds in during calibration')
            : has('personalSaved')
            ? '$saved · $instruction'
            : instruction,
      )
    else if (!has('personalized') && has('personalSaved'))
      row(ctx, Icons.auto_awesome_outlined, calibration, value: saved),
  ];

  if (!hasAnc && extras.isEmpty && personal.isEmpty) return null;
  return Panel([
    Padding(
      padding: EdgeInsets.fromLTRB(
        16,
        16,
        16,
        extras.isEmpty && personal.isEmpty ? 16 : 6,
      ),
      child: hasAnc
          ? NoiseControlBody(d)
          : soundControlTitle(
              ctx,
              Icons.graphic_eq_rounded,
              tr('降噪控制', 'Noise control'),
            ),
    ),
    ...extras,
    ...personal,
  ]);
}

/// Presets share one EQ slot. The device's reported value is authoritative.
class MasterTuning extends StatelessWidget {
  const MasterTuning(this.d, {super.key});
  final Devices d;

  @override
  Widget build(BuildContext context) {
    final session = d.session;
    final slots = d.options('eq');
    final current = d.value('eq');
    final labels = [for (final (i, v) in slots.indexed) eqLabel(d, v, i)];
    final style = context.txt(14, weight: FontWeight.w600);
    final scale = MediaQuery.textScalerOf(context);
    final direction = Directionality.of(context);

    Widget option(int i) {
      final slot = slots[i];
      return CheckOptionTile(
        key: ValueKey('preset.$slot'),
        exclusive: true,
        label: labels[i],
        checked: current == slot,
        enabled: d.editable,
        inert: d.device['busy'] != null,
        onPressed: !d.editable
            ? null
            : () {
                if (d.session != session ||
                    d.value('eq') == slot ||
                    !d.options('eq').contains(slot)) {
                  return;
                }
                HapticFeedback.selectionClick();
                d.change('eq', slot, expected: session);
              },
      );
    }

    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          soundControlTitle(
            context,
            Icons.equalizer_rounded,
            tr('大师调音', 'Master tuning'),
          ),
          const SizedBox(height: 12),
          LayoutBuilder(
            builder: (context, box) {
              // The indicator and tile padding take 45 logical pixels.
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
              final fits = ((box.maxWidth + gap) / (widest + 48 + gap))
                  .floor()
                  .clamp(1, 3);
              final columns = slots.length == 4 ? math.min(fits, 2) : fits;
              return Column(
                spacing: gap,
                children: [
                  for (int start = 0; start < slots.length; start += columns)
                    Row(
                      spacing: gap,
                      children: [
                        for (
                          int i = start;
                          i < math.min(start + columns, slots.length);
                          i++
                        )
                          Expanded(child: option(i)),
                      ],
                    ),
                ],
              );
            },
          ),
        ],
      ),
    );
  }
}

Future<void> openSoundSettings(BuildContext context, Devices d) => devicePage(
  context,
  d,
  tr('均衡器与音效', 'EQ & sound effects'),
  (ctx) {
    final has = d.controls.containsKey;
    final curves = d.curves;
    final canCreate = _hasBands(d) && curves.length < 3;

    Widget level(String key) => deviceChoiceRow(
      ctx,
      d,
      key,
      Icons.tune_rounded,
      levelKeys.labelFor(key)!,
      {for (final n in d.options(key)) n: n.toString()},
      inlineValue: true,
    );

    final equalizer = [
      for (final (i, curve) in curves.indexed)
        row(
          ctx,
          Icons.multitrack_audio_rounded,
          (curve['name'] as String?)?.trim().isNotEmpty == true
              ? (curve['name'] as String).trim()
              : tr('自定义预设 ${i + 1}', 'Custom preset ${i + 1}'),
          value: d.value('eq') == curve['id']
              ? tr('当前预设', 'Current preset')
              : null,
          tap: () => editCurve(ctx, d, curve),
        ),
      if (canCreate)
        row(
          ctx,
          Icons.add_circle_outline_rounded,
          tr('新建自定义曲线', 'Create custom EQ'),
          tap: () => editCurve(ctx, d, null),
        ),
      for (final key in const ['low', 'mid', 'high'])
        if (has(key)) level(key),
    ];
    final effects = [
      if (has('golden')) feature(ctx, d, 'golden'),
      if (d.device['hearing'] is List)
        row(
          ctx,
          Icons.hearing_rounded,
          tr('黄金听感曲线', 'Golden Sound profile'),
          tap: () => hearingSheet(ctx, d),
        ),
      if (has('bass')) feature(ctx, d, 'bass'),
      if (has('boost')) level('boost'),
      for (final key in soundSwitchKeys)
        if (key != 'bass' && key != 'golden' && has(key)) feature(ctx, d, key),
      if (has('prompt')) level('prompt'),
    ];
    return [
      if (equalizer.isNotEmpty) ...[
        SectionHeader(tr('均衡器', 'Equalizer'), top: 0),
        Panel(equalizer),
      ],
      if (effects.isNotEmpty) ...[
        if (equalizer.isNotEmpty)
          SectionHeader(tr('更多音效', 'More sound settings')),
        Panel(effects),
      ],
      if (equalizer.isEmpty && effects.isEmpty)
        hint(ctx, tr('暂无可用的音效设置', 'No sound settings available')),
    ];
  },
);

Future<void> openDeviceInfo(BuildContext context, Devices d) =>
    devicePage(context, d, tr('设备信息', 'Device info'), (ctx) {
      final firmware = d.device['firmware'] as String?;
      return [
        Panel([
          row(ctx, Icons.earbuds_outlined, tr('型号', 'Model'), value: d.model),
          row(
            ctx,
            Icons.tag_rounded,
            tr('产品 ID', 'Product ID'),
            value: d.device['product'] as String? ?? '—',
          ),
          if (d.displayColor != null)
            row(
              ctx,
              Icons.color_lens_outlined,
              tr('设备配色', 'Earbud color'),
              value:
                  (d.currentArtwork?['colorName'] as String?) ??
                  tr('配色编号 ${d.displayColor}', 'Color ID ${d.displayColor}'),
            ),
          row(
            ctx,
            Icons.memory_rounded,
            tr('固件版本', 'Firmware version'),
            value: firmware == null || firmware.isEmpty
                ? tr('未上报', 'Not reported')
                : firmware,
          ),
          if (d.controls.containsKey('codec'))
            row(
              ctx,
              Icons.audiotrack_outlined,
              tr('音频编码', 'Audio codec'),
              value: codecNames[d.value('codec')] ?? tr('未知', 'Unknown'),
            ),
        ]),
      ];
    });
