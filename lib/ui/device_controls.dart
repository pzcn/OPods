import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';
import 'shared.dart';

List<Widget> cycleModeSettings(Devices d) {
  final right = d.value('cycleRight') != null;
  final separate = right || d.controls['cycle']?['perEar'] == true;
  return [
    if (d.value('cycle') != null)
      CycleModeControl(
        d,
        controlKey: 'cycle',
        title: separate
            ? tr('左耳长按切换模式', 'Hold left to switch modes')
            : tr('长按切换模式', 'Hold to switch modes'),
      ),
    if (right)
      CycleModeControl(
        d,
        controlKey: 'cycleRight',
        title: tr('右耳长按切换模式', 'Hold right to switch modes'),
      ),
  ];
}

const _gestures = {
  '1': ('单击', 'Single tap'),
  '2': ('双击', 'Double tap'),
  '3': ('三击', 'Triple tap'),
  '4': ('长按', 'Touch and hold'),
  '5': ('滑动', 'Swipe'),
  '6': ('超长按', 'Long hold'),
};

Future<void> openGestureSettings(BuildContext context, Devices d) => devicePage(
  context,
  d,
  tr('耳机手势', 'Earbud gestures'),
  (ctx) {
    final cycles = cycleModeSettings(d);
    final ears = {
      '1': tr('左耳', 'Left'),
      '2': tr('右耳', 'Right'),
      '4': tr('双耳', 'Both earbuds'),
    };
    final calls = tr('通话', 'Calls');
    final hidden = tr('隐藏手势', 'Hidden gestures');
    final groups = <String, List<Widget>>{};
    final functions = functionNames.localized;
    final legacyFunctions = {...functions, 4: functions[5]!, 5: functions[6]!}
      ..remove(6);
    final keys = d.controls.keys.where((k) => k.startsWith('gesture.')).toList()
      ..sort();
    for (final key in keys) {
      final parts = key.split('.');
      if (parts.length != 4) continue;
      final ear = ears[parts[1]];
      final current = d.value(key);
      if (ear == null || current == null) continue;
      final call = parts[2] == '6';
      final experimental = d.controls[key]['experimental'] == true;
      final section = experimental ? hidden : (call ? calls : ear);
      final title = [
        if (call || experimental) ear,
        if (call && experimental) calls,
        _gestures.labelFor(parts[3]) ?? tr('自定义手势', 'Custom gesture'),
      ].join(' · ');
      final icon = call ? Icons.call_outlined : Icons.touch_app_outlined;
      final names = d.controls[key]['oldTracks'] == true
          ? legacyFunctions
          : functions;
      final fallback = tr('自定义动作 $current', 'Custom action $current');
      final fixed = !d.options(key).any((v) => v != current);
      (groups[section] ??= []).add(
        Builder(
          key: ValueKey(key),
          builder: (context) => fixed
              ? row(
                  context,
                  icon,
                  title,
                  value: names[current] ?? fallback,
                  end: Icon(
                    Icons.lock_outline_rounded,
                    color: context.faint,
                    size: 17,
                    semanticLabel: tr('只读', 'Read only'),
                  ),
                )
              : deviceChoiceRow(
                  context,
                  d,
                  key,
                  icon,
                  title,
                  names,
                  fallback: fallback,
                  inlineValue: call || experimental,
                ),
        ),
      );
    }
    return [
      if (cycles.isNotEmpty) Panel(cycles),
      for (final section in [...ears.values, calls, hidden])
        if (groups[section] case final rows?) ...[
          SectionHeader(section),
          Panel(rows),
        ],
      if (groups.isEmpty && cycles.isEmpty)
        hint(ctx, tr('暂无可用的手势设置', 'No gesture settings available')),
    ];
  },
);

Future<void> editCurve(BuildContext context, Devices d, Data? curve) async {
  if (!context.mounted || ModalRoute.of(context)?.isCurrent == false) return;
  final session = d.session;
  final frequencies =
      ((curve?['frequencies'] ?? d.device['bands']) as List? ?? const [])
          .cast<int>()
          .toList();
  final gains = curve == null
      ? List<int>.filled(frequencies.length, 0)
      : (curve['gains'] as List).cast<int>().toList();
  await Navigator.of(context).push(
    MaterialPageRoute<void>(
      builder: (_) => EqualizerPage(
        d: d,
        session: session,
        frequencies: frequencies,
        initialGains: gains,
        low: (curve?['low'] as int?) ?? -6,
        high: (curve?['high'] as int?) ?? 6,
        presetId: (curve?['id'] as int?) ?? -1,
      ),
    ),
  );
}

class EqualizerPage extends StatefulWidget {
  const EqualizerPage({
    super.key,
    required this.d,
    required this.session,
    required this.frequencies,
    required this.initialGains,
    required this.low,
    required this.high,
    required this.presetId,
  });

  final Devices d;
  final int session;
  final List<int> frequencies;
  final List<int> initialGains;
  final int low;
  final int high;
  final int presetId;

  @override
  State<EqualizerPage> createState() => _EqualizerPageState();
}

class _EqualizerPageState extends State<EqualizerPage> {
  late final List<int> _gains = List.of(widget.initialGains);
  bool _saved = false;

  bool get _sameSession => widget.session == widget.d.session;
  bool get _validBands =>
      widget.frequencies.isNotEmpty &&
      widget.frequencies.length == _gains.length &&
      widget.high > widget.low;
  bool get _editable =>
      _sameSession && widget.d.editable && _validBands && !_saved;

  void _save() {
    if (!_editable) return;
    _saved = true;
    widget.d.change(
      'curve',
      widget.presetId,
      gains: List.of(_gains),
      expected: widget.session,
    );
    Navigator.of(context).pop();
  }

  String _frequencyLabel(int hz) =>
      hz >= 1000 ? '${hz % 1000 == 0 ? hz ~/ 1000 : hz / 1000} kHz' : '$hz Hz';

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: widget.d,
    builder: (context, _) => SettingsScaffold(
      title: tr('自定义均衡器', 'Custom EQ'),
      bottomNavigationBar: !_sameSession || !_validBands
          ? null
          : ColoredBox(
              color: Theme.of(context).scaffoldBackgroundColor,
              child: SafeArea(
                top: false,
                minimum: const EdgeInsets.fromLTRB(16, 12, 16, 12),
                child: Center(
                  heightFactor: 1,
                  child: ConstrainedBox(
                    constraints: const BoxConstraints(maxWidth: 568),
                    child: SizedBox(
                      width: double.infinity,
                      child: p.FilledButton(
                        onPressed: _editable ? _save : null,
                        child: Text(
                          widget.presetId < 0
                              ? tr('保存新预设', 'Save new preset')
                              : tr('保存并启用', 'Save and apply'),
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
      children: [
        if (!_sameSession)
          noticeBanner(
            context,
            tr('连接已变化', 'Connection changed'),
            icon: Icons.link_off_rounded,
          )
        else if (!_validBands)
          hint(context, tr('暂无可编辑的均衡器频段', 'No editable EQ bands'))
        else ...[
          hint(
            context,
            tr(
              '调整各频段增益，保存后应用到耳机',
              'Adjust the bands, then save to apply the EQ to your earbuds',
            ),
          ),
          Panel([
            for (final (i, hz) in widget.frequencies.indexed)
              Padding(
                padding: const EdgeInsets.fromLTRB(18, 16, 18, 6),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Row(
                      children: [
                        Expanded(
                          child: Text(
                            _frequencyLabel(hz),
                            style: context.txt(15, weight: FontWeight.w600),
                          ),
                        ),
                        Text(
                          '${_gains[i] > 0 ? '+' : ''}${_gains[i]} dB',
                          style: context.txt(14, color: context.faint),
                        ),
                      ],
                    ),
                    const SizedBox(height: 8),
                    Material(
                      type: MaterialType.transparency,
                      child: Slider(
                        min: widget.low.toDouble(),
                        max: widget.high.toDouble(),
                        divisions: widget.high - widget.low,
                        value: _gains[i]
                            .clamp(widget.low, widget.high)
                            .toDouble(),
                        label: '${_gains[i]} dB',
                        semanticFormatterCallback: (value) =>
                            '${_frequencyLabel(hz)}，${value.round()} dB',
                        onChanged: _editable
                            ? (value) =>
                                  setState(() => _gains[i] = value.round())
                            : null,
                      ),
                    ),
                  ],
                ),
              ),
          ]),
        ],
        if (widget.d.issue != null) hint(context, widget.d.issue!),
      ],
    ),
  );
}
