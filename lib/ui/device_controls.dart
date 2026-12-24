import 'dart:convert' show utf8;

import 'package:material_ui/material_ui.dart';

import '../device.dart';
import '../i18n.dart';
import 'kit/ui.dart';
import 'shared.dart';

const int maxCurveNameBytes = 32;

String curveDisplayName(Data curve, int index) {
  final name = (curve['name'] as String?)?.trim() ?? '';
  return name.isEmpty
      ? tr('自定义预设 ${index + 1}', 'Custom preset ${index + 1}')
      : name;
}

String suggestCurveName(Devices d) {
  final used = {
    for (final curve in d.curves)
      if ((curve['name'] as String?)?.trim().isNotEmpty == true)
        (curve['name'] as String).trim(),
  };
  for (var i = 1; i <= 99; i++) {
    final candidate = tr('自定义 $i', 'Custom $i');
    if (!used.contains(candidate) &&
        utf8.encode(candidate).length <= maxCurveNameBytes) {
      return candidate;
    }
  }
  return 'OPods ${d.curves.length + 1}';
}

int curveNameByteLength(String raw) => utf8.encode(raw.trim()).length;

String? validateCurveName(
  String raw,
  List<Data> existingCurves, {
  int? excludeId,
}) {
  final trimmed = raw.trim();
  if (trimmed.isEmpty) {
    return tr('请输入预设名称', 'Enter a preset name');
  }
  if (RegExp(r'[\x00-\x1F\x7F]').hasMatch(trimmed)) {
    return tr(
      '名称不能包含换行或控制字符',
      'Name cannot contain line breaks or control characters',
    );
  }
  final bytes = utf8.encode(trimmed).length;
  if (bytes > maxCurveNameBytes) {
    return tr(
      '名称不能超过 $maxCurveNameBytes 字节（当前 $bytes 字节）',
      'Name must be at most $maxCurveNameBytes bytes ($bytes bytes)',
    );
  }
  for (final curve in existingCurves) {
    if (excludeId != null && curve['id'] == excludeId) continue;
    if ((curve['name'] as String?)?.trim() == trimmed) {
      return tr('已存在同名的自定义预设', 'A custom preset with this name already exists');
    }
  }
  return null;
}

Future<bool> renameCurveDialog(
  BuildContext context,
  Devices d,
  Data curve, {
  int index = 0,
}) async {
  final id = curve['id'];
  if (id is! int || !context.mounted || !d.canEdit('curve')) return false;
  final session = d.session;
  final currentName = (curve['name'] as String?)?.trim() ?? '';
  final initial = currentName.isEmpty
      ? curveDisplayName(curve, index)
      : currentName;
  final picked = await showUiDialog<String>(
    context: context,
    child: _RenameCurveDialog(d: d, curveId: id, initialName: initial),
  );
  if (picked == null ||
      !context.mounted ||
      d.session != session ||
      !d.canEdit('curve')) {
    return false;
  }
  final trimmed = picked.trim();
  if (trimmed == currentName) return false;
  Data? live;
  for (final item in d.curves) {
    if (item['id'] == id) {
      live = item;
      break;
    }
  }
  final gains = ((live?['gains'] ?? curve['gains']) as List?)?.cast<int>();
  d.change(
    'curve',
    id,
    gains: gains == null ? null : List.of(gains),
    name: trimmed,
    expected: session,
  );
  return true;
}

Future<bool> confirmDeleteCurve(
  BuildContext context,
  Devices d,
  Data curve, {
  int index = 0,
}) async {
  final id = curve['id'];
  if (id is! int || !context.mounted || !d.canEdit('deleteCurve')) return false;
  final session = d.session;
  final name = curveDisplayName(curve, index);
  final active = d.effectiveValue('eq') == id;
  final confirmed = await confirmAction(
    context,
    title: tr('删除「$name」？', 'Delete “$name”?'),
    message: active
        ? tr(
            '将从耳机中移除这项自定义均衡器预设，并切回默认音效。',
            'This removes the custom EQ preset from your earbuds and switches back to the default sound preset.',
          )
        : tr(
            '将从耳机中移除这项自定义均衡器预设。',
            'This removes the custom EQ preset from your earbuds.',
          ),
    action: tr('删除', 'Delete'),
    destructive: true,
  );
  if (confirmed != true ||
      !context.mounted ||
      d.session != session ||
      !d.canEdit('deleteCurve')) {
    return false;
  }
  d.change('deleteCurve', id, expected: session);
  return true;
}

class _RenameCurveDialog extends StatefulWidget {
  const _RenameCurveDialog({
    required this.d,
    required this.curveId,
    required this.initialName,
  });

  final Devices d;
  final int curveId;
  final String initialName;

  @override
  State<_RenameCurveDialog> createState() => _RenameCurveDialogState();
}

class _RenameCurveDialogState extends State<_RenameCurveDialog> {
  late final TextEditingController _controller = TextEditingController(
    text: widget.initialName,
  );

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  void _submit(String? error) {
    final trimmed = _controller.text.trim();
    if (error != null || trimmed == widget.initialName.trim()) return;
    Navigator.pop(context, trimmed);
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: widget.d,
    builder: (context, _) {
      final raw = _controller.text;
      final trimmed = raw.trim();
      final error = validateCurveName(
        raw,
        widget.d.curves,
        excludeId: widget.curveId,
      );
      final bytes = curveNameByteLength(raw);
      final unchanged = trimmed == widget.initialName.trim();
      return UiAlertDialog(
        title: tr('重命名自定义预设', 'Rename custom preset'),
        hasFields: true,
        actions: [
          UiButton.text(
            onPressed: () => Navigator.pop(context),
            child: Text(tr('取消', 'Cancel')),
          ),
          UiButton.text(
            onPressed: error != null || unchanged ? null : () => _submit(error),
            child: Text(tr('保存', 'Save')),
          ),
        ],
        child: SizedBox(
          width: 280,
          child: Column(
            mainAxisSize: MainAxisSize.min,
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              UiTextField(
                key: const ValueKey('curve.rename.field'),
                controller: _controller,
                autofocus: true,
                textInputAction: TextInputAction.done,
                decoration: UiInputDecoration(
                  hintText: tr('请输入均衡器名称', 'Enter equalizer name'),
                  errorText: error,
                ),
                onChanged: (_) => setState(() {}),
                onSubmitted: (_) => _submit(error),
              ),
              if (error == null)
                UiListFooter(
                  text: tr(
                    '已用 $bytes / $maxCurveNameBytes 字节',
                    '$bytes / $maxCurveNameBytes bytes',
                  ),
                  last: true,
                ),
            ],
          ),
        ),
      );
    },
  );
}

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
      final names = d.controls[key]['oldTracks'] == true
          ? legacyFunctions
          : functions;
      final fallback = tr('自定义动作 $current', 'Custom action $current');
      (groups[section] ??= []).add(
        Builder(
          key: ValueKey(key),
          builder: (context) => deviceChoiceRow(
            context,
            d,
            key,
            null,
            title,
            names,
            fallback: fallback,
          ),
        ),
      );
    }
    return [
      if (cycles.isNotEmpty) Panel(cycles),
      for (final section in [...ears.values, calls, hidden])
        if (groups[section] case final rows?) ...[
          SectionHeader(section),
          Panel([
            for (final (index, item) in rows.indexed) ...[
              if (index > 0)
                Divider(
                  indent: 16,
                  endIndent: 16,
                  height: 1,
                  thickness: 0.6,
                  color: ctx.hair,
                ),
              item,
            ],
          ]),
        ],
      if (groups.isEmpty && cycles.isEmpty)
        hint(ctx, tr('暂无可用的手势设置', 'No gesture settings available')),
    ];
  },
);

Future<void> editCurve(
  BuildContext context,
  Devices d,
  Data? curve, {
  int index = 0,
}) async {
  if (!context.mounted || ModalRoute.of(context)?.isCurrent == false) return;
  final session = d.session;
  final frequencies =
      ((curve?['frequencies'] ?? d.device['bands']) as List? ?? const [])
          .cast<int>()
          .toList();
  final gains = curve == null
      ? List<int>.filled(frequencies.length, 0)
      : (curve['gains'] as List).cast<int>().toList();
  final initialName = curve == null
      ? suggestCurveName(d)
      : curveDisplayName(curve, index);
  await Navigator.of(context).push(
    MaterialPageRoute<void>(
      builder: (_) => EqualizerPage(
        d: d,
        session: session,
        frequencies: frequencies,
        initialGains: gains,
        initialName: initialName,
        low: (curve?['low'] as int?) ?? -6,
        high: (curve?['high'] as int?) ?? 6,
        presetId: (curve?['id'] as int?) ?? -1,
        curveIndex: index,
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
    this.initialName,
    required this.low,
    required this.high,
    required this.presetId,
    this.curveIndex = 0,
  });

  final Devices d;
  final int session;
  final List<int> frequencies;
  final List<int> initialGains;
  final String? initialName;
  final int low;
  final int high;
  final int presetId;
  final int curveIndex;

  @override
  State<EqualizerPage> createState() => _EqualizerPageState();
}

class _EqualizerPageState extends State<EqualizerPage> {
  late final List<int> _gains = List.of(widget.initialGains);
  late final TextEditingController _nameController = TextEditingController(
    text:
        widget.initialName ??
        (widget.presetId < 0
            ? suggestCurveName(widget.d)
            : tr(
                '自定义预设 ${widget.curveIndex + 1}',
                'Custom preset ${widget.curveIndex + 1}',
              )),
  );
  bool _saved = false;

  @override
  void dispose() {
    _nameController.dispose();
    super.dispose();
  }

  bool get _sameSession => widget.session == widget.d.session;
  bool get _isEditing => widget.presetId >= 0;
  Data? get _liveCurve {
    if (!_isEditing) return null;
    for (final curve in widget.d.curves) {
      if (curve['id'] == widget.presetId) return curve;
    }
    return null;
  }

  bool get _presetExists => !_isEditing || _liveCurve != null;
  bool get _validBands =>
      widget.frequencies.isNotEmpty &&
      widget.frequencies.length == _gains.length &&
      widget.high > widget.low;
  String? get _nameError => validateCurveName(
    _nameController.text,
    widget.d.curves,
    excludeId: _isEditing ? widget.presetId : null,
  );
  bool get _editable =>
      _sameSession &&
      _presetExists &&
      widget.d.canEdit('curve') &&
      _validBands &&
      !_saved;
  bool get _canSave => _editable && _nameError == null;
  bool get _canDelete =>
      _sameSession &&
      _isEditing &&
      _liveCurve != null &&
      widget.d.canEdit('deleteCurve') &&
      !_saved;

  void _save() {
    if (!_canSave) return;
    _saved = true;
    widget.d.change(
      'curve',
      widget.presetId,
      gains: List.of(_gains),
      name: _nameController.text.trim(),
      expected: widget.session,
    );
    Navigator.of(context).pop();
  }

  Future<void> _delete() async {
    final curve = _liveCurve;
    if (!_canDelete || curve == null) return;
    final deleted = await confirmDeleteCurve(
      context,
      widget.d,
      curve,
      index: widget.curveIndex,
    );
    if (!deleted || !mounted) return;
    _saved = true;
    Navigator.of(context).pop();
  }

  String _frequencyLabel(int hz) =>
      hz >= 1000 ? '${hz % 1000 == 0 ? hz ~/ 1000 : hz / 1000} kHz' : '$hz Hz';

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: widget.d,
    builder: (context, _) {
      final nameError = _nameError;
      final bytes = curveNameByteLength(_nameController.text);
      return SettingsScaffold(
        title: tr('自定义均衡器', 'Custom EQ'),
        actions: [
          if (_isEditing && _sameSession && _presetExists)
            UiIconButton(
              key: const ValueKey('curve.delete'),
              tooltip: tr('删除预设', 'Delete preset'),
              icon: const Icon(Icons.delete_outline_rounded),
              onPressed: _canDelete ? _delete : null,
            ),
        ],
        bottomNavigationBar: !_sameSession || !_presetExists || !_validBands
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
                        child: UiButton.filled(
                          onPressed: _canSave ? _save : null,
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
            unavailableContent(
              context,
              tr('连接已变化', 'Connection changed'),
              icon: Icons.link_off_rounded,
            )
          else if (!_presetExists)
            unavailableContent(
              context,
              tr('该预设已被删除', 'This preset has been deleted'),
              icon: Icons.equalizer_rounded,
            )
          else if (!_validBands)
            hint(context, tr('暂无可编辑的均衡器频段', 'No editable EQ bands'))
          else ...[
            SectionHeader(tr('预设名称', 'Preset name'), top: 0),
            Panel([
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 14, 16, 12),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    UiTextField(
                      key: const ValueKey('curve.name'),
                      controller: _nameController,
                      readOnly: !_editable,
                      textInputAction: TextInputAction.done,
                      decoration: UiInputDecoration(
                        hintText: tr('请输入均衡器名称', 'Enter equalizer name'),
                        errorText: nameError,
                      ),
                      onChanged: (_) => setState(() {}),
                    ),
                    if (nameError == null)
                      UiListFooter(
                        text: tr(
                          '已用 $bytes / $maxCurveNameBytes 字节',
                          '$bytes / $maxCurveNameBytes bytes',
                        ),
                        last: true,
                      ),
                  ],
                ),
              ),
            ]),
            SectionHeader(tr('频段增益', 'Band gains')),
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
                        child: UiSlider(
                          min: widget.low.toDouble(),
                          max: widget.high.toDouble(),
                          divisions: widget.high - widget.low,
                          value: _gains[i]
                              .clamp(widget.low, widget.high)
                              .toDouble(),
                          enabled: _editable,
                          label: '${_gains[i]} dB',
                          semanticFormatterCallback: (value) =>
                              '${_frequencyLabel(hz)}，${value.round()} dB',
                          onPreview: _editable
                              ? (value) =>
                                    setState(() => _gains[i] = value.round())
                              : null,
                          onCommit: _editable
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
        ],
      );
    },
  );
}
