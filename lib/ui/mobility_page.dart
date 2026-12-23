import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';
import '../posture.dart';
import 'mobility_results.dart';
import 'shared.dart';
import 'task_illustration.dart';
import 'task_window.dart';

class MobilityPage extends StatefulWidget {
  const MobilityPage({super.key, required this.d, required this.guided});

  final Devices d;
  final bool guided;

  @override
  State<MobilityPage> createState() => _MobilityPageState();
}

class _MobilityPageState extends State<MobilityPage> {
  Devices get d => widget.d;
  late final _address = d.postureAddress;
  late final _session = d.session;
  late final _device = d.currentDeviceId;
  int _selectedStep = mobilityDirections.first.step;
  final _sessionPeaks = <int, double>{};
  final _skipped = <int>{};
  bool _measuring = false;
  bool _saving = false;
  int _time = 0;

  bool get _sameDevice =>
      d.session == _session &&
      d.currentDeviceId == _device &&
      d.postureAddress == _address &&
      d.isCurrentDeviceOnline;
  bool get _canStart =>
      _sameDevice &&
      !_saving &&
      !_measuring &&
      d.editable &&
      d.controls.containsKey('postureDetect') &&
      (d.value('postureDetect') ?? 0) == 0 &&
      d.postureState?.calibrating == false;

  MobilityDirection? get _next => mobilityDirections
      .where(
        (dir) =>
            !_sessionPeaks.containsKey(dir.step) &&
            !_skipped.contains(dir.step),
      )
      .firstOrNull;

  MobilityRecord get _record => MobilityRecord(
    time: _time,
    backward: _sessionPeaks[1],
    forward: _sessionPeaks[2],
    leftTilt: _sessionPeaks[3],
    rightTilt: _sessionPeaks[4],
    rotateLeft: _sessionPeaks[5],
    rotateRight: _sessionPeaks[6],
  );

  Future<void> _measure(MobilityDirection dir) async {
    if (!_canStart || ModalRoute.isCurrentOf(context) != true) return;
    setState(() => _measuring = true);
    final peak = await openTaskWindow(
      context,
      d,
      GuidedTask.postureDetect,
      step: dir.step,
      guidedIndex: widget.guided ? mobilityDirections.indexOf(dir) : null,
    );
    if (!mounted || !_sameDevice) return;
    setState(() {
      _measuring = false;
      // Only use confirmed samples returned by this window. A cancelled
      // retest must preserve the previous result for this direction.
      if (peak == null || !peak.isFinite || peak < 0 || peak > 180) return;
      _skipped.remove(dir.step);
      _sessionPeaks[dir.step] = widget.guided
          ? peak
          : math.max(_sessionPeaks[dir.step] ?? 0.0, peak);
      _time = DateTime.now().millisecondsSinceEpoch;
    });
  }

  Future<void> _save() async {
    if (!_sameDevice ||
        _saving ||
        _measuring ||
        _address == null ||
        _sessionPeaks.isEmpty) {
      return;
    }
    setState(() => _saving = true);
    final ok = await d.saveMobility(_address, _record);
    if (!mounted || !_sameDevice) return;
    setState(() => _saving = false);
    if (ok) d.invalidatePostureHistory();
    if (ModalRoute.isCurrentOf(context) != true) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(
        SnackBar(
          content: Text(
            ok
                ? tr('已保存本次颈椎活动度评估', 'Mobility assessment saved')
                : tr('保存失败，请稍后重试', 'Could not save assessment'),
          ),
        ),
      );
    if (ok) Navigator.of(context).pop();
  }

  void _reset() {
    setState(() {
      _sessionPeaks.clear();
      _skipped.clear();
    });
  }

  @override
  Widget build(BuildContext context) {
    return ListenableBuilder(
      listenable: d,
      builder: (context, _) {
        final state = d.postureState;
        final next = _next;
        final complete = widget.guided
            ? next == null
            : _sessionPeaks.length == mobilityDirections.length;
        return SettingsScaffold(
          title: widget.guided
              ? tr('完整评估', 'Full assessment')
              : tr('单项检测', 'Single test'),
          children: [
            if (!_sameDevice || state == null)
              unavailableContent(
                context,
                tr(
                  '连接已变化，请返回后重新打开',
                  'Connection changed. Go back and reopen this page.',
                ),
              )
            else ...[
              if (widget.guided)
                _guidedCard(context, next)
              else
                _mobilityCard(context, state),
              if (complete && _sessionPeaks.isNotEmpty) ...[
                const SizedBox(height: 14),
                FutureBuilder<PostureHistory>(
                  future: d.currentPostureHistory(),
                  builder: (_, snapshot) => MobilityResults(
                    record: _record,
                    previous: snapshot.data?.mobility.firstOrNull,
                  ),
                ),
              ],
              if (widget.guided) ...[
                SectionHeader(tr('检测项目', 'Directions')),
                Panel([
                  for (final dir in mobilityDirections)
                    _directionRow(context, dir, next),
                ]),
                hint(
                  context,
                  tr(
                    '点选已测方向可重测，确认完成后替换原来的峰值。',
                    'Retest a measured direction to replace its peak once confirmed.',
                  ),
                ),
              ],
              if (_address == null)
                hint(
                  context,
                  tr('演示模式下不会保存记录。', 'Records are not saved in demo mode.'),
                ),
            ],
          ],
        );
      },
    );
  }

  Widget _directionRow(
    BuildContext context,
    MobilityDirection dir,
    MobilityDirection? next,
  ) {
    final peak = _sessionPeaks[dir.step];
    final skipped = _skipped.contains(dir.step);
    final allowed = peak != null || skipped || dir == next;
    return row(
      context,
      peak != null
          ? Icons.check_circle_outline_rounded
          : dir == next
          ? Icons.play_circle_outline_rounded
          : Icons.circle_outlined,
      dir.label,
      value: peak != null
          ? '${peak.toStringAsFixed(1)}°'
          : skipped
          ? tr('已跳过', 'Skipped')
          : dir == next
          ? tr('待检测', 'Up next')
          : null,
      tap: _canStart && allowed ? () => _measure(dir) : null,
    );
  }

  Widget _guidedCard(BuildContext context, MobilityDirection? next) {
    final n = _sessionPeaks.length;
    final total = mobilityDirections.length;
    final done = next == null;
    final count = tr('已测 $n / $total 项', '$n of $total measured');
    return Panel([
      Semantics(
        liveRegion: true,
        child: Text(
          done
              ? count
              : tr(
                  '第 ${mobilityDirections.indexOf(next) + 1} 项 · ${next.label}',
                  'Step ${mobilityDirections.indexOf(next) + 1} · ${next.label}',
                ),
          style: context.txt(18, weight: FontWeight.w700),
        ),
      ),
      const SizedBox(height: 12),
      Row(
        children: [
          for (final dir in mobilityDirections)
            Expanded(
              child: Container(
                height: 5,
                margin: const EdgeInsets.symmetric(horizontal: 2),
                decoration: BoxDecoration(
                  borderRadius: BorderRadius.circular(4),
                  color: _sessionPeaks.containsKey(dir.step)
                      ? context.colors.primary
                      : dir == next
                      ? context.colors.primary.withValues(alpha: .35)
                      : context.hair,
                ),
              ),
            ),
        ],
      ),
      if (!done) ...[
        SizedBox(
          height: 145,
          child: CustomPaint(
            painter: TaskIllustration(
              task: 'postureDetect',
              step: next.step,
              phase: .5,
              active: false,
              accent: context.colors.primary,
              dark: context.dark,
            ),
          ),
        ),
        Text(
          n == 0
              ? tr(
                  '按顺序检测六个方向，每次从平视前方开始。',
                  'Test each direction in order. Start each movement facing forward.',
                )
              : tr(
                  '请先回正，平视前方。准备好后再开始下一项。',
                  'Return to center and look ahead. Start the next test when ready.',
                ),
          style: context.txt(14, color: context.faint),
        ),
        const SizedBox(height: 14),
        p.FilledButton(
          key: ValueKey(_canStart),
          onPressed: _canStart ? () => _measure(next) : null,
          child: Text(tr('开始检测${next.label}', 'Test ${next.label}')),
        ),
        p.TextButton(
          key: ValueKey(('skip', _canStart)),
          onPressed: _canStart
              ? () => setState(() => _skipped.add(next.step))
              : null,
          child: Text(tr('跳过本项', 'Skip direction')),
        ),
      ] else ...[
        if (_skipped.isNotEmpty) ...[
          const SizedBox(height: 10),
          Text(
            tr(
              '已跳过的方向不参与比较，可点下方项目补测。',
              'Skipped directions are excluded. Tap a direction below to measure it.',
            ),
            style: context.txt(14, color: context.faint),
          ),
        ],
        _actions(context),
      ],
    ], inset: 18);
  }

  Widget _actions(BuildContext context) => Wrap(
    alignment: WrapAlignment.spaceBetween,
    runSpacing: 4,
    crossAxisAlignment: WrapCrossAlignment.center,
    children: [
      p.TextButton(
        key: ValueKey(('reset', _saving)),
        onPressed: _saving ? null : _reset,
        child: Text(
          tr('重置本次检测', 'Reset check'),
          style: context.txt(14, color: context.faint),
        ),
      ),
      if (_address != null && _sessionPeaks.isNotEmpty)
        p.TextButton(
          key: ValueKey(('save', _saving)),
          onPressed: _saving ? null : _save,
          child: Text(
            tr('保存记录', 'Save'),
            style: context.txt(14, color: context.colors.primary),
          ),
        ),
    ],
  );

  Widget _mobilityCard(BuildContext context, PostureState state) {
    final active = _measuring ? state.activeStep : null;
    final direction =
        mobilityDirectionFor(active ?? _selectedStep) ??
        mobilityDirections.first;
    final peak = _sessionPeaks[direction.step];
    final angle = active == null ? peak : state.liveAngle;
    final caption =
        state.motionIssue ??
        (state.calibrating
            ? tr('校准完成后可检测', 'Wait for calibration to finish.')
            : direction.hint);
    return Panel([
      LayoutBuilder(
        builder: (context, constraints) {
          final compact =
              constraints.maxWidth <
              MediaQuery.textScalerOf(context).scale(isEnglish ? 340 : 265);
          final cols = compact ? 2 : 3;
          final directions = compact
              ? mobilityDirections
              : [
                  for (final index in [0, 2, 4, 1, 3, 5])
                    mobilityDirections[index],
                ];
          return Wrap(
            spacing: 8,
            runSpacing: 8,
            children: [
              for (final dir in directions)
                SizedBox(
                  width: (constraints.maxWidth - (cols - 1) * 8) / cols,
                  child: _directionButton(
                    context,
                    dir,
                    dir.step == direction.step,
                    _saving || _measuring
                        ? null
                        : () {
                            if (dir.step == direction.step) return;
                            setState(() => _selectedStep = dir.step);
                          },
                  ),
                ),
            ],
          );
        },
      ),
      const SizedBox(height: 18),
      Row(
        children: [
          _AngleDial(
            direction: direction,
            angle: angle,
            active: active != null,
          ),
          const SizedBox(width: 16),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(caption, style: context.txt(15, weight: FontWeight.w600)),
                const SizedBox(height: 4),
                Text(
                  tr(
                    '参考角度 ${direction.referenceDeg.round()}°',
                    'Reference ${direction.referenceDeg.round()}°',
                  ),
                  style: context.txt(13, color: context.faint),
                ),
                if (direction.step == 2 && angle != null)
                  Text(
                    tr(
                      '估算负荷 ${cervicalLoadKg(angle).toStringAsFixed(1)} kg',
                      'Est. load ${cervicalLoadKg(angle).toStringAsFixed(1)} kg',
                    ),
                    style: context.txt(13, color: context.faint),
                  ),
              ],
            ),
          ),
        ],
      ),
      const SizedBox(height: 16),
      p.FilledButton.icon(
        key: ValueKey(_canStart),
        onPressed: _canStart ? () => _measure(direction) : null,
        icon: const Icon(Icons.play_arrow_rounded, size: 20),
        label: Text(tr('开始检测${direction.label}', 'Test ${direction.label}')),
      ),
      if (_sessionPeaks.isNotEmpty) _actions(context),
    ], inset: 16);
  }

  Widget _directionButton(
    BuildContext context,
    MobilityDirection dir,
    bool selected,
    VoidCallback? onTap,
  ) {
    final c = context.colors;
    final color = selected ? c.primary : c.onSurface;
    final peak = _sessionPeaks[dir.step];
    return Semantics(
      selected: selected,
      button: true,
      child: p.PressSurface(
        fill: Color.alphaBlend(
          selected
              ? c.primary.withValues(alpha: .15)
              : c.onSurface.withValues(alpha: .055),
          context.card,
        ),
        shape: p.AppShape.all(14),
        onPressed: onTap,
        child: ConstrainedBox(
          constraints: const BoxConstraints(minHeight: 46),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 7),
            child: Center(
              child: Wrap(
                alignment: WrapAlignment.center,
                crossAxisAlignment: WrapCrossAlignment.center,
                spacing: 4,
                children: [
                  if (peak == null)
                    Icon(
                      switch (dir.step) {
                        1 => Icons.arrow_upward_rounded,
                        2 => Icons.arrow_downward_rounded,
                        3 => Icons.north_west_rounded,
                        4 => Icons.north_east_rounded,
                        5 => Icons.rotate_left_rounded,
                        _ => Icons.rotate_right_rounded,
                      },
                      size: 16,
                      color: selected ? color : context.faint,
                    ),
                  Text(
                    dir.label,
                    style: context.txt(
                      13,
                      weight: FontWeight.w600,
                      color: color,
                    ),
                  ),
                  if (peak != null)
                    Text(
                      '${peak.round()}°',
                      style: context.txt(13, color: color),
                    ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _AngleDial extends StatelessWidget {
  const _AngleDial({
    required this.direction,
    required this.angle,
    required this.active,
  });
  final MobilityDirection direction;
  final double? angle;
  final bool active;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return SizedBox(
      width: 110,
      height: 94,
      child: CustomPaint(
        painter: _DialPainter(
          angle,
          direction.referenceDeg,
          c.primary,
          c.onSurface.withValues(alpha: .13),
        ),
        child: Padding(
          padding: const EdgeInsets.fromLTRB(13, 22, 13, 4),
          child: FittedBox(
            fit: BoxFit.scaleDown,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Text(
                  angle == null ? '—' : '${angle!.toStringAsFixed(1)}°',
                  style: context.txt(
                    23,
                    weight: FontWeight.w700,
                    color: c.primary,
                  ),
                ),
                Text(
                  active ? tr('实时角度', 'Live angle') : tr('本次峰值', 'Peak'),
                  style: context.txt(12, color: context.faint),
                ),
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _DialPainter extends CustomPainter {
  const _DialPainter(this.angle, this.reference, this.color, this.track);
  final double? angle;
  final double reference;
  final Color color, track;
  @override
  void paint(Canvas canvas, Size size) {
    const start = math.pi * .8;
    const sweep = math.pi * 1.4;
    final center = Offset(size.width / 2, size.width / 2);
    final rect = Rect.fromCircle(center: center, radius: size.width / 2 - 5);
    final paint = Paint()
      ..color = track
      ..style = PaintingStyle.stroke
      ..strokeWidth = 7
      ..strokeCap = StrokeCap.round;
    canvas.drawArc(rect, start, sweep, false, paint);
    if (angle != null && angle! > 0) {
      canvas.drawArc(
        rect,
        start,
        sweep * (angle! / 90).clamp(0, 1),
        false,
        paint..color = color,
      );
    }
    final mark = Offset.fromDirection(start + sweep * reference / 90);
    canvas.drawLine(
      center + mark * 43,
      center + mark * 54,
      paint
        ..strokeWidth = 2
        ..color = color,
    );
  }

  @override
  bool shouldRepaint(_DialPainter old) =>
      old.angle != angle ||
      old.reference != reference ||
      old.color != color ||
      old.track != track;
}
