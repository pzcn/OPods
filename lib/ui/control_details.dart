import 'package:flutter/services.dart' show HapticFeedback;
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';
import 'device_controls.dart';
import 'feature_unlock.dart';
import 'golden_sound.dart';
import 'shared.dart';
import 'task_window.dart';
import 'white_noise.dart';

bool _hasBands(Devices d) => (d.device['bands'] as List?)?.isNotEmpty ?? false;

bool hasSoundSettings(Set<String> keys) => [
  'bands',
  'curves',
  'hearing',
  ...soundSwitchKeys,
  ...levelKeys.keys,
].any(keys.contains);

Widget spatialControlRow(BuildContext ctx, Devices d) => deviceChoiceRow(
  ctx,
  d,
  'spatial',
  Icons.spatial_audio_rounded,
  tr('空间音频', 'Spatial audio'),
  spatialNames.localized,
  inlineValue: true,
);

Widget? noiseControlCard(BuildContext ctx, Devices d, Set<String> keys) {
  final has = keys.contains;
  if (!d.controlsReady) {
    final rows = [
      if (has('anc') ||
          noiseSwitchKeys.any(has) ||
          has('personal') ||
          has('personalSaved'))
        row(
          ctx,
          Icons.graphic_eq_rounded,
          tr('降噪控制', 'Noise control'),
          value: '—',
        ),
      for (final key in noiseSwitchKeys)
        if (has(key))
          row(ctx, switchIcon(key), switches.labelFor(key) ?? key, value: '—'),
      if (has('personal') || (!has('personalized') && has('personalSaved')))
        row(
          ctx,
          Icons.auto_awesome_outlined,
          GuidedTask.personal.title,
          value: '—',
        ),
    ];
    return rows.isEmpty
        ? null
        : Panel([
            DisabledControls(disabled: true, child: Column(children: rows)),
          ]);
  }
  final hasAnc = d.value('anc') != null;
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
        GuidedTask.personal,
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
        12,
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
    final current = d.effectiveValue('eq');
    final canEdit = d.canEdit('eq');
    final pending = d.isPending('eq');
    final labels = [for (final (i, v) in slots.indexed) eqLabel(d, v, i)];
    CheckOptionTile option(int i, int _) {
      final slot = slots[i];
      return CheckOptionTile(
        key: ValueKey('preset.$slot'),
        exclusive: true,
        label: labels[i],
        checked: current == slot,
        enabled: canEdit,
        inert: false,
        onPressed: !canEdit
            ? null
            : () {
                if (d.session != session ||
                    d.effectiveValue('eq') == slot ||
                    !d.options('eq').contains(slot)) {
                  return;
                }
                HapticFeedback.selectionClick();
                d.change('eq', slot, expected: session);
              },
      );
    }

    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 12, 16, 6),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          soundControlTitle(
            context,
            Icons.equalizer_rounded,
            tr('大师调音', 'Master tuning'),
            pending: pending,
          ),
          const SizedBox(height: 12),
          CheckOptionGrid(labels, itemBuilder: option),
        ],
      ),
    );
  }
}

Future<void> openSoundSettings(
  BuildContext context,
  Devices d,
) => devicePage(context, d, tr('均衡器与音效', 'EQ & sound effects'), (ctx) {
  final has = d.controls.containsKey;
  final curves = d.curves;
  final canCreate = _hasBands(d) && curves.length < 3;

  Widget level(
    String key,
    IconData icon, {
    bool embedded = false,
    String? minLabel,
    String? maxLabel,
  }) => DeviceLevelSlider(
    d,
    controlKey: key,
    icon: icon,
    embedded: embedded,
    minLabel: minLabel,
    maxLabel: maxLabel,
  );

  final session = d.session;
  final creatingCurve = d.pendingOps.any(
    (op) => op.key == 'curve' && op.value == -1,
  );
  final equalizer = [
    for (final (i, curve) in curves.indexed)
      Builder(
        key: ValueKey('curve.row.${curve['id'] ?? i}'),
        builder: (rowCtx) {
          final id = curve['id'];
          final curveId = id is int ? id : null;
          final active = curveId != null && d.effectiveValue('eq') == curveId;
          final busy =
              curveId != null &&
              d.pendingOps.any(
                (op) =>
                    (op.key == 'curve' || op.key == 'deleteCurve') &&
                    op.value == curveId,
              );
          final canManage = curveId != null && d.canEdit('curve');
          return row(
            rowCtx,
            Icons.multitrack_audio_rounded,
            curveDisplayName(curve, i),
            detail: active ? tr('当前预设', 'Current preset') : null,
            tap: canManage ? () => editCurve(rowCtx, d, curve, index: i) : null,
            end: busy
                ? pendingIcon(rowCtx, size: 16)
                : curveId == null
                ? null
                : p.PopupAnchor(
                    bare: true,
                    placement: p.PopupPlacement.belowPoint,
                    targetBuilder: (open) => p.IconButton(
                      key: ValueKey('curve.menu.$curveId'),
                      tooltip: tr('更多操作', 'More actions'),
                      icon: const Icon(Icons.more_vert_rounded),
                      onPressed: canManage ? open : null,
                    ),
                    popupBuilder: (_) => p.PopupMenu(
                      items: [
                        if (!active && d.canEdit('eq'))
                          p.PopupMenuItem(
                            label: tr('启用预设', 'Apply preset'),
                            onPressed: () {
                              if (d.session == session &&
                                  d.effectiveValue('eq') != curveId) {
                                HapticFeedback.selectionClick();
                                d.change('eq', curveId, expected: session);
                              }
                            },
                          ),
                        p.PopupMenuItem(
                          label: tr('重命名', 'Rename'),
                          onPressed: () =>
                              renameCurveDialog(rowCtx, d, curve, index: i),
                        ),
                        p.PopupMenuItem(
                          label: tr('编辑曲线', 'Edit curve'),
                          onPressed: () =>
                              editCurve(rowCtx, d, curve, index: i),
                        ),
                        p.PopupMenuItem(
                          label: tr('删除', 'Delete'),
                          danger: true,
                          onPressed: () =>
                              confirmDeleteCurve(rowCtx, d, curve, index: i),
                        ),
                      ],
                    ),
                  ),
          );
        },
      ),
    if (canCreate)
      row(
        ctx,
        Icons.add_circle_outline_rounded,
        tr('新建自定义曲线', 'Create custom EQ'),
        tap: d.canEdit('curve') ? () => editCurve(ctx, d, null) : null,
        end: creatingCurve ? pendingIcon(ctx, size: 16) : null,
      ),
    for (final key in const ['low', 'mid', 'high'])
      if (has(key)) level(key, Icons.tune_rounded),
  ];
  final bassOn = d.effectiveValue('bass') == 1;
  final goldenState = d.goldenState;
  final goldenActiveName = (goldenState?.recordName.isNotEmpty ?? false)
      ? goldenState!.recordName
      : (d.hearingGains != null
            ? tr('已配置', 'Configured')
            : tr('去测试', 'Set up'));
  final wn = d.whiteNoiseState;
  final wnStatus = wn.playing && wn.activeTrack != null
      ? tr('播放中 · ${wn.activeTrack!.name}', 'Playing · ${wn.activeTrack!.name}')
      : wn.selectedTrack?.name;
  final effects = [
    if (has('golden')) feature(ctx, d, 'golden'),
    if (d.hasGolden)
      row(
        ctx,
        Icons.hearing_rounded,
        tr('黄金听感测试与档案', 'Golden Sound test & profiles'),
        value: goldenActiveName,
        tap: () => openGoldenSound(ctx, d),
      )
    else if (d.device['hearing'] is List)
      row(
        ctx,
        Icons.hearing_rounded,
        tr('黄金听感曲线', 'Golden Sound profile'),
        tap: () => hearingSheet(ctx, d),
      ),
    row(
      ctx,
      Icons.spa_rounded,
      tr('白噪音与专注', 'White noise & focus'),
      value: wnStatus,
      tap: () => openWhiteNoise(ctx, d),
    ),
    if (has('bass'))
      feature(
        ctx,
        d,
        'bass',
        detail: tr(
          '动态增益低音，清晰且高保真地呈现深邃低音效果',
          'Dynamically boost bass to deliver deep bass with clarity and fidelity',
        ),
      ),
    if (has('boost') && (!has('bass') || bassOn))
      level(
        'boost',
        Icons.graphic_eq_rounded,
        embedded: has('bass'),
        minLabel: tr('减弱', 'Weak'),
        maxLabel: tr('增强', 'Strong'),
      ),
    for (final key in soundSwitchKeys)
      if (key != 'bass' && key != 'golden' && has(key)) feature(ctx, d, key),
    if (has('prompt')) level('prompt', Icons.volume_up_rounded),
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
});

/// Inline discrete slider for numeric earbud controls (BassWave™ level,
/// alert sound volume, and three-band tuning). Commits on release to avoid
/// flooding the Bluetooth queue or triggering repeated prompt chimes.
class DeviceLevelSlider extends StatefulWidget {
  const DeviceLevelSlider(
    this.d, {
    super.key,
    required this.controlKey,
    required this.icon,
    this.embedded = false,
    this.minLabel,
    this.maxLabel,
  });

  final Devices d;
  final String controlKey;
  final IconData icon;
  final bool embedded;
  final String? minLabel;
  final String? maxLabel;

  @override
  State<DeviceLevelSlider> createState() => _DeviceLevelSliderState();
}

class _DeviceLevelSliderState extends State<DeviceLevelSlider> {
  int? _draft;
  int? _draftSession;

  String _format(int value, List<int> sorted) {
    if (widget.controlKey == 'prompt' &&
        sorted.isNotEmpty &&
        sorted.first >= 0 &&
        sorted.last <= 10) {
      return '${value * 10}%';
    }
    if (sorted.isNotEmpty && sorted.first < 0 && value > 0) {
      return '+$value';
    }
    return '$value';
  }

  @override
  Widget build(BuildContext context) {
    final d = widget.d;
    final key = widget.controlKey;
    final session = d.session;
    final label = levelKeys.labelFor(key) ?? key;
    final sorted = [...d.options(key)]..sort();
    final live = d.effectiveValue(key);
    final canEdit = d.canEdit(key);
    final pending = d.isPending(key);

    if (sorted.length < 2 || live == null) {
      if (widget.embedded) return const SizedBox.shrink();
      return row(
        context,
        widget.icon,
        label,
        value: live == null ? '—' : _format(live, sorted),
      );
    }

    final activeValue = (canEdit && _draft != null && _draftSession == session)
        ? _draft!
        : live;
    var index = sorted.indexOf(activeValue);
    if (index < 0) {
      index = 0;
      for (var i = 1; i < sorted.length; i++) {
        if ((sorted[i] - activeValue).abs() <
            (sorted[index] - activeValue).abs()) {
          index = i;
        }
      }
    }
    final shown = sorted[index];
    final shownText = _format(shown, sorted);
    final showZero = sorted.first < 0 && sorted.last > 0 && sorted.contains(0);
    final leftLabel = widget.minLabel ?? _format(sorted.first, sorted);
    final rightLabel = widget.maxLabel ?? _format(sorted.last, sorted);

    return Padding(
      padding: EdgeInsets.fromLTRB(16, widget.embedded ? 2 : 12, 16, 12),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Row(
            children: [
              if (!widget.embedded) ...[
                settingIcon(context, widget.icon),
                const SizedBox(width: 12),
                Expanded(
                  child: Text(
                    label,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: context.txt(15.5, weight: FontWeight.w500),
                  ),
                ),
              ] else
                const Spacer(),
              if (pending) ...[
                pendingIcon(context, size: 15),
                const SizedBox(width: 6),
              ],
              Text(
                shownText,
                style: context.txt(
                  widget.embedded ? 13.5 : 14.5,
                  weight: FontWeight.w700,
                  color: canEdit ? context.colors.primary : context.faint,
                ),
              ),
            ],
          ),
          const SizedBox(height: 2),
          Material(
            type: MaterialType.transparency,
            child: Slider(
              key: ValueKey('slider.$key'),
              min: 0,
              max: (sorted.length - 1).toDouble(),
              divisions: sorted.length - 1,
              value: index.toDouble(),
              label: shownText,
              semanticFormatterCallback: (raw) {
                final i = raw.round().clamp(0, sorted.length - 1);
                return '$label，${_format(sorted[i], sorted)}';
              },
              onChanged: canEdit
                  ? (raw) {
                      final next =
                          sorted[raw.round().clamp(0, sorted.length - 1)];
                      if (next != _draft) {
                        HapticFeedback.selectionClick();
                        setState(() {
                          _draft = next;
                          _draftSession = session;
                        });
                      }
                    }
                  : null,
              onChangeEnd: canEdit
                  ? (raw) {
                      final next =
                          sorted[raw.round().clamp(0, sorted.length - 1)];
                      setState(() {
                        _draft = null;
                        _draftSession = null;
                      });
                      if (d.session == session &&
                          d.effectiveValue(key) != next &&
                          d.options(key).contains(next)) {
                        d.change(key, next, expected: session);
                      }
                    }
                  : null,
            ),
          ),
          Padding(
            padding: const EdgeInsets.symmetric(horizontal: 6),
            child: Row(
              children: [
                Text(leftLabel, style: context.txt(11.5, color: context.faint)),
                const Spacer(),
                if (showZero) ...[
                  Text('0', style: context.txt(11.5, color: context.faint)),
                  const Spacer(),
                ],
                Text(
                  rightLabel,
                  style: context.txt(11.5, color: context.faint),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

Future<void> openDeviceInfo(BuildContext context, Devices d) {
  final id = d.currentDeviceId.toLowerCase();
  return Navigator.of(context).push(
    MaterialPageRoute<void>(
      builder: (_) => ListenableBuilder(
        listenable: d,
        builder: (ctx, _) {
          final firmware = d.isCurrentDeviceOnline
              ? d.device['firmware'] as String?
              : null;
          return SettingsScaffold(
            title: tr('耳机信息', 'Earbud info'),
            children: [
              if (id != d.currentDeviceId.toLowerCase())
                unavailableContent(
                  ctx,
                  tr(
                    '连接已变化，请返回后重新打开',
                    'Connection changed. Go back and reopen this page.',
                  ),
                )
              else
                Panel([
                  row(
                    ctx,
                    Icons.earbuds_outlined,
                    tr('型号', 'Model'),
                    value: d.displayModel,
                  ),
                  row(
                    ctx,
                    Icons.tag_rounded,
                    tr('产品 ID', 'Product ID'),
                    value: d.displayProduct ?? '—',
                  ),
                  if (d.displayColor != null)
                    row(
                      ctx,
                      Icons.color_lens_outlined,
                      tr('耳机配色', 'Earbud color'),
                      value:
                          (d.currentArtwork?['colorName'] as String?) ??
                          tr(
                            '配色编号 ${d.displayColor}',
                            'Color ID ${d.displayColor}',
                          ),
                    ),
                  if (d.isCurrentDeviceOnline)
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
                      value:
                          codecNames[d.value('codec')] ?? tr('未知', 'Unknown'),
                    ),
                ]),
              if (id == d.currentDeviceId.toLowerCase()) ...[
                SectionHeader(tr('进阶配置', 'Advanced')),
                Panel([
                  row(
                    ctx,
                    Icons.extension_outlined,
                    tr('功能解锁', 'Feature unlock'),
                    detail: tr(
                      '协议解析入口，不保证功能存在或有效',
                      'Protocol-parsed entries; no guarantee of effect',
                    ),
                    value: !d.isCurrentDeviceOnline
                        ? tr('需连接耳机', 'Connect earbuds')
                        : countUserUnlockedFeatures(d) > 0
                        ? tr(
                            '已启用 ${countUserUnlockedFeatures(d)} 项',
                            '${countUserUnlockedFeatures(d)} enabled',
                          )
                        : tr('默认', 'Default'),
                    tap: () => openFeatureUnlock(ctx, d),
                  ),
                ]),
              ],
            ],
          );
        },
      ),
    ),
  );
}
