import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';
import '../posture.dart';
import 'posture_trend.dart';
import 'shared.dart';

Widget postureOverview(
  Devices d,
  Widget Function(String label, String? duration) builder,
) {
  Widget status(String label) => builder(label, null);
  final state = d.postureState;
  if (state == null) return status(tr('未连接', 'Disconnected'));
  if (state.calibrating) return status(tr('正在校准', 'Calibrating'));
  if (state.activeStep != null) {
    return status(tr('正在检测活动度', 'Measuring mobility'));
  }
  if (state.calibrated == false) return status(tr('待校准', 'Not calibrated'));
  final monitor = d.value('postureMonitor');
  if (monitor == 0) return status(tr('监测已关闭', 'Tracking off'));
  return FutureBuilder<PostureHistory>(
    key: ValueKey((d.postureAddress, d.session)),
    future: d.currentPostureHistory(),
    builder: (context, snapshot) {
      final now = DateTime.now();
      final merged = mergePostureBuckets(
        snapshot.data?.buckets ?? const [],
        state.buckets,
      );
      final today = bucketsForLocalDay(merged.valid, now);
      final summary = PostureSummary.fromBuckets(
        today.where((b) => !b.localTime.isAfter(now)),
      );
      if (summary.monitoredSecs == 0) {
        return status(
          monitor == 1
              ? tr('监测已开启', 'Tracking on')
              : tr('今日暂无记录', 'No records today'),
        );
      }
      final pct = (summary.headDownRatio * 100).round();
      return builder(
        tr('今日低头 $pct%', 'Head down $pct% today'),
        formatPostureDuration(summary.monitoredSecs),
      );
    },
  );
}

class PosturePage extends StatefulWidget {
  const PosturePage({super.key, required this.d});

  final Devices d;

  @override
  State<PosturePage> createState() => _PosturePageState();
}

class _PosturePageState extends State<PosturePage> {
  late final _address = widget.d.postureAddress;
  int? _startingSession;
  bool _wasCalibrating = false;
  int _windowDays = 1; // 1 = today (24h), 7 = last 7 days
  int _selectedStep = 2; // 2 = Forward flexion by default
  final Map<int, double> _sessionPeaks = {};
  bool _savingMobility = false;

  Devices get d => widget.d;
  bool get _sameDevice =>
      _address?.toLowerCase() == d.postureAddress?.toLowerCase();
  bool get _detectingOrBusy =>
      d.device['busy'] == 'postureDetect' ||
      (d.value('postureDetect') ?? 0) > 0;

  void _recordAngle(PostureState? posture) {
    if (posture?.liveAngle case final angle?) {
      final step = posture!.activeStep!;
      _sessionPeaks[step] = math.max(_sessionPeaks[step] ?? 0, angle);
      _selectedStep = step;
    }
  }

  @override
  void initState() {
    super.initState();
    final posture = d.postureState;
    _wasCalibrating = posture?.calibrating == true;
    _recordAngle(posture);
    d.addListener(_onChanged);
  }

  void _onChanged() {
    if (!mounted) return;
    if (!_sameDevice) {
      // The device picker can still be above us when the selection changes.
      final route = ModalRoute.of(context);
      if (route != null && route.isActive) route.navigator?.removeRoute(route);
      return;
    }
    if (_detectingOrBusy) _startingSession = null;
    final posture = d.postureState;
    if (_wasCalibrating &&
        posture?.calibrating == false &&
        posture?.calibrationCode != null) {
      final message = d.issue;
      if (message != null) {
        WidgetsBinding.instance.addPostFrameCallback((_) => _feedback(message));
      }
    }
    _wasCalibrating = posture?.calibrating == true;
    setState(() => _recordAngle(posture));
  }

  void _startDetection(int step) {
    if (!_sameDevice || !d.editable) return;
    // A pop can beat even the first busy snapshot from the service.
    _startingSession = d.session;
    d.change('postureDetect', step);
  }

  @override
  void dispose() {
    d.removeListener(_onChanged);
    if (_sameDevice && (_startingSession == d.session || _detectingOrBusy)) {
      d.stopPostureDetection();
    }
    super.dispose();
  }

  void _feedback(String message) {
    if (!mounted || ModalRoute.isCurrentOf(context) != true) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> _saveMobility() async {
    if (!_sameDevice || _savingMobility || _sessionPeaks.isEmpty) return;
    if (_address == null) {
      _feedback(tr('演示模式下不写入本地数据库', 'Not saved in demo mode'));
      return;
    }
    setState(() => _savingMobility = true);
    final record = MobilityRecord(
      time: DateTime.now().millisecondsSinceEpoch,
      backward: _sessionPeaks[1],
      forward: _sessionPeaks[2],
      leftTilt: _sessionPeaks[3],
      rightTilt: _sessionPeaks[4],
      rotateLeft: _sessionPeaks[5],
      rotateRight: _sessionPeaks[6],
    );
    final ok = await d.saveMobility(_address, record);
    if (!mounted || !_sameDevice) return;
    setState(() {
      _savingMobility = false;
      if (ok) {
        _sessionPeaks.clear();
        d.invalidatePostureHistory();
      }
    });
    _feedback(
      ok
          ? tr('已保存本次颈椎活动度评估', 'Mobility assessment saved')
          : tr('保存失败，请稍后重试', 'Could not save assessment'),
    );
  }

  @override
  Widget build(BuildContext context) {
    if (!_sameDevice) return const SizedBox.shrink();
    final state = d.postureState;
    final calibrating = state?.calibrating == true;
    final detecting = state?.activeStep != null;
    final needsCalibration = state?.calibrated == false;
    final canCalibrate = d.controls.containsKey('postureCalibrate');
    final busy = d.device['busy'] != null || detecting || calibrating;
    final toggleCalibration = d.editable && !detecting
        ? () => d.change('postureCalibrate', calibrating ? 0 : 1)
        : null;
    final result = d.device['result'];
    final showIssue =
        d.problem != null ||
        !const [
          'accepted',
          'postureCalibrated',
          'postureDetecting',
          'postureCalibrating',
        ].contains(result);
    final now = DateTime.now();
    return SettingsScaffold(
      title: tr('颈椎健康', 'Cervical health'),
      actions: [
        if (state != null)
          p.IconButton(
            tooltip: tr('同步耳机记录', 'Sync earbud records'),
            onPressed: d.editable && !busy
                ? () => d.syncPosture(
                    since: _windowDays == 7
                        ? DateTime(
                                now.year,
                                now.month,
                                now.day - 6,
                              ).millisecondsSinceEpoch ~/
                              1000
                        : 0,
                  )
                : null,
            icon: const Icon(Icons.sync_rounded),
          ),
      ],
      children: [
        if (showIssue && d.issue != null) ...[
          noticeBanner(context, d.issue!),
          const SizedBox(height: 12),
        ],
        if (canCalibrate && needsCalibration) ...[
          _calibration(context, calibrating, toggleCalibration),
          const SizedBox(height: 12),
        ],
        DraggableSegments<int>(
          segments: [(1, tr('今日', 'Today')), (7, tr('近 7 天', '7 days'))],
          value: _windowDays,
          onChanged: (days) => setState(() => _windowDays = days),
        ),
        const SizedBox(height: 12),
        FutureBuilder<PostureHistory>(
          future: d.currentPostureHistory(),
          builder: (context, snapshot) {
            final persisted = snapshot.data ?? const PostureHistory();
            final merged = mergePostureBuckets(
              persisted.buckets,
              state?.buckets ?? const [],
            );
            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (snapshot.hasError) ...[
                  Panel([
                    row(
                      context,
                      Icons.refresh_rounded,
                      tr('重新读取本地记录', 'Reload local history'),
                      detail: tr(
                        '读取失败，当前仅显示耳机数据。',
                        'History unavailable. Showing earbud data only.',
                      ),
                      tap: () => setState(d.invalidatePostureHistory),
                    ),
                  ]),
                  const SizedBox(height: 12),
                ],
                if (!snapshot.hasData &&
                    !snapshot.hasError &&
                    merged.valid.isEmpty)
                  const Padding(
                    padding: EdgeInsets.all(20),
                    child: Center(child: CircularProgressIndicator()),
                  )
                else
                  PostureTrend(
                    buckets: merged.valid,
                    now: now,
                    weekly: _windowDays == 7,
                    emptyMessage: _emptyMessage(merged.unsyncedCount > 0),
                  ),
                if (state != null &&
                    d.controls.containsKey('postureDetect')) ...[
                  SectionHeader(tr('颈椎活动度', 'Neck mobility')),
                  _mobilityCard(context, state),
                ],
                if (persisted.mobility.isNotEmpty) ...[
                  const SizedBox(height: 12),
                  _latestCheck(context, persisted.mobility.first),
                ],
              ],
            );
          },
        ),
        if (state != null &&
            ((canCalibrate && !needsCalibration) ||
                d.controls.containsKey('postureMonitor'))) ...[
          SectionHeader(tr('姿态监测', 'Posture tracking')),
          Panel([
            if (d.controls.containsKey('postureMonitor'))
              _switch(context, 'postureMonitor', busy),
            if (canCalibrate && !needsCalibration)
              row(
                context,
                Icons.straighten_rounded,
                calibrating
                    ? tr('正在校准姿态', 'Calibrating posture')
                    : tr('姿态校准', 'Posture calibration'),
                detail: calibrating
                    ? tr('保持头部正直，请勿晃动', 'Keep your head upright and still.')
                    : state.calibrated == true
                    ? tr('已校准', 'Calibrated')
                    : null,
                tap: toggleCalibration,
                end: p.TextButton(
                  onPressed: toggleCalibration,
                  child: Text(
                    calibrating
                        ? tr('停止校准', 'Stop')
                        : state.calibrated == true
                        ? tr('重新校准', 'Recalibrate')
                        : tr('开始', 'Start'),
                  ),
                ),
              ),
          ]),
        ],
        SectionHeader(tr('提醒设置', 'Reminders')),
        Panel([
          for (final key in [
            'postureFatigue',
            'postureExercise',
            'postureTone',
          ])
            if (d.controls.containsKey(key)) _switch(context, key, busy),
          row(
            context,
            Icons.notifications_outlined,
            tr('手机通知提醒', 'Phone alerts'),
            detail: tr(
              '在手机上显示耳机发出的姿态提醒',
              'Show posture alerts from your earbuds on this phone.',
            ),
            tap: () => d.updateNotification(postureAlert: !d.postureAlert),
            end: p.Switch(
              semanticLabel: tr('手机通知提醒', 'Phone alerts'),
              value: d.postureAlert,
              onChanged: (v) => d.updateNotification(postureAlert: v),
            ),
          ),
        ]),
        hint(
          context,
          tr(
            '姿态和活动度记录仅保存在本机，移除耳机时一并删除。',
            'Records stay on this phone and are deleted when you remove these earbuds.',
          ),
        ),
      ],
    );
  }

  String _emptyMessage(bool unsynced) {
    if (!d.isCurrentDeviceOnline) {
      return tr('连接耳机后可同步记录。', 'Connect your earbuds to sync records.');
    }
    if (d.value('postureMonitor') == 0) {
      return tr(
        '在下方开启实时姿态监测后，佩戴耳机即可开始记录。',
        'Turn on tracking below and wear your earbuds to start recording.',
      );
    }
    if (unsynced) {
      return tr(
        '耳机时间尚未同步。请保持连接，稍后再同步记录。',
        'Waiting for the earbud clock to sync. Stay connected and try again later.',
      );
    }
    return tr(
      '佩戴双耳一段时间后，点右上角同步记录。',
      'Wear both earbuds for a while, then tap the sync button above.',
    );
  }

  Widget _switch(BuildContext context, String key, bool busy) {
    final control = feature(context, d, key);
    return busy
        ? IgnorePointer(child: Opacity(opacity: .5, child: control))
        : control;
  }

  Widget _calibration(BuildContext context, bool active, VoidCallback? toggle) {
    final c = context.colors;
    return Panel(
      [
        Row(
          children: [
            Icon(Icons.center_focus_strong_rounded, color: c.primary),
            const SizedBox(width: 10),
            Expanded(
              child: Text(
                active
                    ? tr('正在校准姿态', 'Calibrating posture')
                    : tr('尚未进行姿态校准', 'Posture not calibrated yet'),
                style: context.txt(16, weight: FontWeight.w600),
              ),
            ),
          ],
        ),
        const SizedBox(height: 6),
        Text(
          tr(
            '佩戴双耳，头部保持正直，校准期间请勿晃动。',
            'Wear both earbuds and keep your head upright and still.',
          ),
          style: context.txt(14, color: context.faint),
        ),
        const SizedBox(height: 12),
        p.FilledButton.icon(
          onPressed: toggle,
          icon: Icon(
            active ? Icons.stop_rounded : Icons.my_location_rounded,
            size: 18,
          ),
          label: Text(
            active
                ? tr('停止校准', 'Stop calibration')
                : tr('开始姿态校准', 'Calibrate posture'),
          ),
        ),
      ],
      inset: 16,
      color: Color.alphaBlend(c.primary.withValues(alpha: .055), context.card),
    );
  }

  Widget _mobilityCard(BuildContext context, PostureState state) {
    final c = context.colors;
    final active = state.activeStep;
    final direction =
        mobilityDirectionFor(active ?? _selectedStep) ??
        mobilityDirections.first;
    final peak = _sessionPeaks[direction.step];
    final angle = active == null ? peak : state.liveAngle;
    final canStart = d.editable && !state.calibrating && !_savingMobility;
    final waiting = d.device['busy'] == 'postureDetect';
    final invalid =
        active != null && state.liveRange?.step == active && angle == null;
    final caption = invalid
        ? tr('未读到有效角度，请重试', 'No valid angle. Try again.')
        : state.calibrating
        ? tr('校准完成后可检测', 'Wait for calibration to finish.')
        : direction.hint;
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
                    waiting ||
                            _savingMobility ||
                            state.calibrating ||
                            (active != null && !canStart)
                        ? null
                        : () {
                            if (dir.step == direction.step) return;
                            setState(() => _selectedStep = dir.step);
                            if (active != null) _startDetection(dir.step);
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
      if (active != null || waiting)
        p.FilledButton.icon(
          onPressed: waiting ? null : d.stopPostureDetection,
          icon: const Icon(Icons.stop_circle_outlined, size: 18),
          label: Text(waiting ? tr('正在切换…', 'Updating…') : tr('停止检测', 'Stop')),
        )
      else
        p.FilledButton.icon(
          onPressed: canStart ? () => _startDetection(direction.step) : null,
          icon: const Icon(Icons.play_arrow_rounded, size: 20),
          label: Text(tr('开始检测${direction.label}', 'Test ${direction.label}')),
        ),
      if (_sessionPeaks.isNotEmpty && active == null && !waiting) ...[
        const SizedBox(height: 8),
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            p.TextButton(
              onPressed: _savingMobility
                  ? null
                  : () => setState(_sessionPeaks.clear),
              child: Text(
                tr('重置本次检测', 'Reset check'),
                style: context.txt(14, color: context.faint),
              ),
            ),
            if (_address != null)
              p.TextButton(
                onPressed: _savingMobility ? null : _saveMobility,
                child: Text(
                  tr('保存记录', 'Save'),
                  style: context.txt(14, color: c.primary),
                ),
              ),
          ],
        ),
      ],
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

  Widget _latestCheck(BuildContext context, MobilityRecord record) {
    final t = DateTime.fromMillisecondsSinceEpoch(record.time);
    final date = MaterialLocalizations.of(context).formatShortDate(t);
    return Panel([
      Wrap(
        alignment: WrapAlignment.spaceBetween,
        runSpacing: 4,
        spacing: 12,
        children: [
          Text(
            tr('上次检测峰值', 'Last recorded peaks'),
            style: context.txt(15, weight: FontWeight.w600),
          ),
          Text(date, style: context.txt(13, color: context.faint)),
        ],
      ),
      const SizedBox(height: 8),
      Wrap(
        spacing: 18,
        runSpacing: 6,
        children: [
          for (final dir in mobilityDirections)
            if (record.angleForStep(dir.step) case final deg?)
              Text('${dir.label} ${deg.round()}°', style: context.txt(14)),
        ],
      ),
    ], inset: 16);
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
