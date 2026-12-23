import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';
import '../posture.dart';
import 'shared.dart';

String postureSummaryLabel(Devices d) {
  final state = d.postureState;
  if (state == null) return tr('未连接', 'Disconnected');
  if (state.calibrating) return tr('正在校准', 'Calibrating');
  if (state.calibrated == false) return tr('未校准', 'Not calibrated');
  if (d.value('postureMonitor') == 0) return tr('监测已关闭', 'Tracking off');
  final today = bucketsForLocalDay(state.buckets, DateTime.now());
  final summary = PostureSummary.fromBuckets(today);
  if (summary.monitoredSecs > 0) {
    final pct = (summary.headDownRatio * 100).round();
    return tr('今日低头 $pct%', 'Head down $pct%');
  }
  return d.value('postureMonitor') == 1
      ? tr('监测已开启', 'Tracking on')
      : tr('已就绪', 'Ready');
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
  late int _revision;
  late Future<PostureHistory> _history;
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

  void _loadHistory() {
    _revision = d.postureRevision;
    _history = _address == null
        ? Future.value(const PostureHistory())
        : d.postureHistory(_address);
  }

  @override
  void initState() {
    super.initState();
    _loadHistory();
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
    final range = d.postureState?.liveRange;
    if (range != null &&
        range.code == 0 &&
        range.step >= 1 &&
        range.step <= 6) {
      final absAngle = range.angle.abs();
      final prev = _sessionPeaks[range.step] ?? 0.0;
      if (absAngle > prev) _sessionPeaks[range.step] = absAngle;
    }
    setState(() {
      if (_revision != d.postureRevision) _loadHistory();
    });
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
      if (ok) _loadHistory();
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
    final online = d.isCurrentDeviceOnline;
    final state = d.postureState;
    final now = DateTime.now();

    return SettingsScaffold(
      title: tr('颈椎健康', 'Cervical health'),
      actions: [
        if (online && state != null)
          p.IconButton(
            tooltip: tr('同步耳机记录', 'Sync earbud records'),
            onPressed: d.editable ? () => d.syncPosture() : null,
            icon: const Icon(Icons.sync_rounded),
          ),
      ],
      children: [
        if (d.issue != null) ...[
          noticeBanner(context, d.issue!),
          const SizedBox(height: 12),
        ],
        if (online && state?.calibrated == false && !state!.calibrating) ...[
          Panel([
            Row(
              children: [
                settingIcon(context, Icons.straighten_rounded),
                const SizedBox(width: 12),
                Expanded(
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        tr('尚未进行姿态校准', 'Posture not calibrated yet'),
                        style: context.txt(15, weight: FontWeight.w700),
                      ),
                      const SizedBox(height: 2),
                      Text(
                        tr(
                          '佩戴双耳并保持头部正直完成校准后，耳机才能准确统计低头时长。',
                          'Wear both earbuds and hold your head upright to calibrate before tracking.',
                        ),
                        style: context.txt(12.5, color: context.faint),
                      ),
                    ],
                  ),
                ),
              ],
            ),
            const SizedBox(height: 12),
            SizedBox(
              width: double.infinity,
              child: p.FilledButton.icon(
                onPressed:
                    d.editable && d.controls.containsKey('postureCalibrate')
                    ? () => d.change('postureCalibrate', 1)
                    : null,
                icon: const Icon(Icons.my_location_rounded, size: 18),
                label: Text(tr('开始姿态校准', 'Calibrate posture')),
              ),
            ),
          ], inset: 16),
          const SizedBox(height: 12),
        ],
        FutureBuilder<PostureHistory>(
          future: _history,
          builder: (context, snapshot) {
            final persisted = snapshot.data ?? const PostureHistory();
            final merged = mergePostureBuckets(
              persisted.buckets,
              state?.buckets ?? const [],
            );
            final todayBuckets = bucketsForLocalDay(merged.valid, now);
            final weekCutoff = DateTime(
              now.year,
              now.month,
              now.day,
            ).subtract(const Duration(days: 6));
            final weekBuckets = [
              for (final b in merged.valid)
                if (!b.localTime.isBefore(weekCutoff)) b,
            ];
            final activeSummary = PostureSummary.fromBuckets(
              _windowDays == 1 ? todayBuckets : weekBuckets,
            );

            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                _overviewCard(
                  context,
                  activeSummary,
                  online: online,
                  unsyncedCount: merged.unsyncedCount,
                ),
                SectionHeader(tr('姿态趋势', 'Posture trend')),
                DraggableSegments<int>(
                  segments: [
                    (1, tr('今日', 'Today')),
                    (7, tr('近 7 天', '7 days')),
                  ],
                  value: _windowDays,
                  onChanged: (days) => setState(() => _windowDays = days),
                ),
                const SizedBox(height: 12),
                Panel([
                  _PostureTrendChart(
                    buckets: _windowDays == 1 ? todayBuckets : weekBuckets,
                    days: _windowDays,
                    now: now,
                  ),
                ], inset: 16),
                if (online && state != null) ...[
                  SectionHeader(tr('颈椎活动度检测', 'Neck mobility check')),
                  _mobilityCard(context, state, persisted.mobility),
                ],
                SectionHeader(tr('校准与提醒开关', 'Calibration & switches')),
                _switchesPanel(context, online, state),
                hint(
                  context,
                  tr(
                    '所有颈椎姿态统计和活动度评估均保存在本机，无需登录或安装第三方健康应用，支持 Enco X3、Enco X4 等具备姿态传感器的机型。',
                    'All posture stats and mobility checks stay local on your phone with no account required, working across Enco X3, Enco X4, and other posture-capable earbuds.',
                  ),
                ),
              ],
            );
          },
        ),
      ],
    );
  }

  Widget _overviewCard(
    BuildContext context,
    PostureSummary summary, {
    required bool online,
    required int unsyncedCount,
  }) {
    final c = context.colors;
    final goodColor = context.dark
        ? const Color(0xFF5AD69A)
        : const Color(0xFF15803D);
    final mildColor = context.dark
        ? const Color(0xFFF6B94D)
        : const Color(0xFFD97706);
    final badColor = context.dark
        ? const Color(0xFFFF7A7A)
        : const Color(0xFFDC2626);

    final (gradeText, gradeColor) = switch (summary.grade) {
      PostureGrade.good => (tr('姿态良好', 'Good posture'), goodColor),
      PostureGrade.mild => (tr('轻度低头偏多', 'Mild head-down'), mildColor),
      PostureGrade.bad => (tr('低头负担较重', 'Heavy strain'), badColor),
      PostureGrade.none => (
        online
            ? tr('等待监测数据', 'Waiting for data')
            : tr('暂无本地记录', 'No local records'),
        context.faint,
      ),
    };

    final pct = (summary.headDownRatio * 100).round();

    Widget metric(String label, String value, {Color? accent}) => Expanded(
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Text(label, style: context.txt(12, color: context.faint)),
          const SizedBox(height: 2),
          FittedBox(
            fit: BoxFit.scaleDown,
            alignment: Alignment.centerLeft,
            child: Text(
              value,
              style: context.txt(
                16,
                weight: FontWeight.w700,
                color: accent ?? c.onSurface,
              ),
            ),
          ),
        ],
      ),
    );

    return Panel([
      Wrap(
        alignment: WrapAlignment.spaceBetween,
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: 8,
        runSpacing: 6,
        children: [
          Text(
            _windowDays == 1
                ? tr('${d.displayModel} · 今日概览', '${d.displayModel} · Today')
                : tr(
                    '${d.displayModel} · 近 7 天汇总',
                    '${d.displayModel} · 7-day summary',
                  ),
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: context.txt(13.5, color: context.faint),
          ),
          p.TonalChip(
            label: gradeText,
            color: gradeColor.withValues(alpha: 0.14),
            foregroundColor: gradeColor,
          ),
        ],
      ),
      const SizedBox(height: 10),
      Wrap(
        crossAxisAlignment: WrapCrossAlignment.end,
        spacing: 8,
        runSpacing: 2,
        children: [
          Text(
            summary.monitoredSecs > 0 ? '$pct%' : '—',
            style: context.txt(30, weight: FontWeight.w800),
          ),
          Padding(
            padding: const EdgeInsets.only(bottom: 4),
            child: Text(
              tr('低头时长占比', 'Head-down ratio'),
              style: context.txt(13.5, color: context.faint),
            ),
          ),
        ],
      ),
      const SizedBox(height: 12),
      _PostureRatioBar(
        normal: summary.normalSecs,
        mild: summary.mildSecs,
        bad: summary.badSecs,
        goodColor: goodColor,
        mildColor: mildColor,
        badColor: badColor,
      ),
      const SizedBox(height: 14),
      Row(
        children: [
          metric(
            tr('良好', 'Good'),
            formatPostureDuration(summary.normalSecs),
            accent: goodColor,
          ),
          metric(
            tr('轻度低头', 'Mild'),
            formatPostureDuration(summary.mildSecs),
            accent: mildColor,
          ),
          metric(
            tr('重度低头', 'Heavy'),
            formatPostureDuration(summary.badSecs),
            accent: badColor,
          ),
        ],
      ),
      if (unsyncedCount > 0 && summary.monitoredSecs == 0) ...[
        const SizedBox(height: 10),
        Text(
          tr(
            '耳机上报了 $unsyncedCount 条未对时前的占位桶（佩戴并开启监测后会自动按当前时间累计）。',
            'Received $unsyncedCount pre-sync placeholder bucket(s). Enable tracking while worn to record new hours.',
          ),
          style: context.txt(12, color: context.faint),
        ),
      ],
    ], inset: 18);
  }

  Widget _mobilityCard(
    BuildContext context,
    PostureState state,
    List<MobilityRecord> saved,
  ) {
    final c = context.colors;
    final activeStep = state.activeStep;
    final detecting = activeStep != null && activeStep > 0;
    final direction =
        mobilityDirectionFor(detecting ? activeStep : _selectedStep) ??
        mobilityDirections.first;
    final liveRange = state.liveRange;
    final liveAngle = (liveRange != null && liveRange.step == direction.step)
        ? liveRange.angle.abs()
        : null;
    final peak = _sessionPeaks[direction.step];
    final shownAngle = liveAngle ?? peak;
    final showLoad = direction.step == 2 && shownAngle != null;

    return Panel([
      Wrap(
        spacing: 8,
        runSpacing: 8,
        children: [
          for (final dir in mobilityDirections)
            p.PressSurface(
              fill:
                  (_selectedStep == dir.step && !detecting) ||
                      activeStep == dir.step
                  ? c.primaryContainer
                  : c.surfaceContainerHighest,
              shape: p.AppShape.all(12),
              onPressed: () {
                setState(() => _selectedStep = dir.step);
                if (detecting) _startDetection(dir.step);
              },
              child: Padding(
                padding: const EdgeInsets.symmetric(
                  horizontal: 12,
                  vertical: 7,
                ),
                child: Row(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Text(
                      dir.label,
                      style: context.txt(
                        13,
                        weight: FontWeight.w600,
                        color:
                            (_selectedStep == dir.step && !detecting) ||
                                activeStep == dir.step
                            ? c.onPrimaryContainer
                            : c.onSurface,
                      ),
                    ),
                    if (_sessionPeaks[dir.step] case final rec?) ...[
                      const SizedBox(width: 4),
                      Text(
                        '${rec.round()}°',
                        style: context.txt(
                          11.5,
                          weight: FontWeight.w700,
                          color: c.primary,
                        ),
                      ),
                    ],
                  ],
                ),
              ),
            ),
        ],
      ),
      const SizedBox(height: 16),
      Row(
        crossAxisAlignment: CrossAxisAlignment.end,
        children: [
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  '${direction.label} · ${direction.hint}',
                  style: context.txt(13.5, color: context.faint),
                ),
                const SizedBox(height: 6),
                Row(
                  crossAxisAlignment: CrossAxisAlignment.baseline,
                  textBaseline: TextBaseline.alphabetic,
                  children: [
                    Text(
                      shownAngle == null
                          ? '—'
                          : '${shownAngle.toStringAsFixed(1)}°',
                      style: context.txt(32, weight: FontWeight.w800),
                    ),
                    const SizedBox(width: 10),
                    Flexible(
                      child: Text(
                        tr(
                          '参考 ${direction.referenceDeg.round()}°',
                          'Ref ${direction.referenceDeg.round()}°',
                        ),
                        style: context.txt(13, color: context.faint),
                      ),
                    ),
                  ],
                ),
                if (showLoad) ...[
                  const SizedBox(height: 4),
                  Text(
                    tr(
                      '估算颈椎承重约 ${cervicalLoadKg(shownAngle).toStringAsFixed(1)} kg（生物力学参考值）',
                      'Estimated neck load ~${cervicalLoadKg(shownAngle).toStringAsFixed(1)} kg (reference)',
                    ),
                    style: context.txt(12.5, color: context.faint),
                  ),
                ],
              ],
            ),
          ),
        ],
      ),
      const SizedBox(height: 14),
      Row(
        children: [
          Expanded(
            child: detecting
                ? p.OutlinedButton.icon(
                    onPressed: d.editable ? d.stopPostureDetection : null,
                    icon: const Icon(Icons.stop_circle_outlined, size: 18),
                    label: Text(tr('停止检测', 'Stop')),
                  )
                : p.FilledButton.icon(
                    onPressed:
                        d.editable && d.controls.containsKey('postureDetect')
                        ? () => _startDetection(_selectedStep)
                        : null,
                    icon: const Icon(Icons.play_arrow_rounded, size: 18),
                    label: Text(
                      tr('开始检测${direction.label}', 'Test ${direction.label}'),
                    ),
                  ),
          ),
          if (_sessionPeaks.isNotEmpty) ...[
            const SizedBox(width: 10),
            p.OutlinedButton(
              onPressed: _savingMobility ? null : _saveMobility,
              child: Text(tr('保存记录', 'Save')),
            ),
          ],
        ],
      ),
      if (saved.isNotEmpty) ...[
        const SizedBox(height: 14),
        Divider(height: 1, thickness: 0.6, color: context.hair),
        const SizedBox(height: 10),
        Text(
          tr('最近一次活动度记录', 'Latest saved mobility check'),
          style: context.txt(
            12.5,
            weight: FontWeight.w600,
            color: context.faint,
          ),
        ),
        const SizedBox(height: 6),
        Wrap(
          spacing: 10,
          runSpacing: 6,
          children: [
            for (final dir in mobilityDirections)
              if (saved.first.angleForStep(dir.step) case final deg?)
                Text(
                  '${dir.label} ${deg.round()}°',
                  style: context.txt(13, weight: FontWeight.w600),
                ),
          ],
        ),
      ],
    ], inset: 16);
  }

  Widget _switchesPanel(
    BuildContext context,
    bool online,
    PostureState? state,
  ) {
    final has = d.controls.containsKey;
    final calLabel = state?.calibrating == true
        ? tr('正在校准，请保持头部静止…', 'Calibrating, hold head still…')
        : state?.calibrated == true
        ? tr('已校准 · 点击可重新校准', 'Calibrated · Tap to recalibrate')
        : state?.calibrated == false
        ? tr('未校准 · 佩戴双耳后点击校准', 'Not calibrated · Wear both earbuds')
        : tr('佩戴双耳并保持头部正直', 'Wear both earbuds and sit upright');

    return Panel([
      if (online && has('postureCalibrate'))
        taskRow(
          context,
          d,
          'postureCalibrate',
          tr('颈椎姿态校准', 'Posture calibration'),
          Icons.straighten_rounded,
          detail: calLabel,
        ),
      if (online && has('postureMonitor'))
        feature(context, d, 'postureMonitor'),
      if (online && has('postureFatigue'))
        feature(context, d, 'postureFatigue'),
      if (online && has('postureExercise'))
        feature(context, d, 'postureExercise'),
      if (online && has('postureTone')) feature(context, d, 'postureTone'),
      row(
        context,
        Icons.notifications_outlined,
        tr('手机通知提醒', 'Phone notification alerts'),
        detail: tr(
          '收到耳机低头疲劳或活动提醒时在手机弹出通知',
          'Show a local phone alert when earbuds report neck fatigue',
        ),
        tap: () => d.updateNotification(postureAlert: !d.postureAlert),
        end: p.Switch(
          semanticLabel: tr('手机通知提醒', 'Phone notification alerts'),
          value: d.postureAlert,
          onChanged: (v) => d.updateNotification(postureAlert: v),
        ),
      ),
    ]);
  }
}

class _PostureRatioBar extends StatelessWidget {
  const _PostureRatioBar({
    required this.normal,
    required this.mild,
    required this.bad,
    required this.goodColor,
    required this.mildColor,
    required this.badColor,
  });

  final int normal;
  final int mild;
  final int bad;
  final Color goodColor;
  final Color mildColor;
  final Color badColor;

  @override
  Widget build(BuildContext context) {
    final total = normal + mild + bad;
    if (total <= 0) {
      return ClipRRect(
        borderRadius: BorderRadius.circular(6),
        child: Container(
          height: 10,
          color: context.colors.surfaceContainerHighest,
        ),
      );
    }
    return ClipRRect(
      borderRadius: BorderRadius.circular(6),
      child: SizedBox(
        height: 10,
        child: Row(
          children: [
            if (normal > 0)
              Expanded(
                flex: normal,
                child: ColoredBox(color: goodColor),
              ),
            if (mild > 0)
              Expanded(
                flex: mild,
                child: ColoredBox(color: mildColor),
              ),
            if (bad > 0)
              Expanded(
                flex: bad,
                child: ColoredBox(color: badColor),
              ),
          ],
        ),
      ),
    );
  }
}

class _BarSlot {
  const _BarSlot(this.label, this.normal, this.mild, this.bad);
  final String label;
  final int normal;
  final int mild;
  final int bad;
  int get total => normal + mild + bad;
}

class _PostureTrendChart extends StatelessWidget {
  const _PostureTrendChart({
    required this.buckets,
    required this.days,
    required this.now,
  });

  final List<PostureBucket> buckets;
  final int days;
  final DateTime now;

  List<_BarSlot> _slots() {
    if (days == 1) {
      final byHour = List<List<int>>.generate(24, (_) => [0, 0, 0]);
      for (final b in buckets) {
        final h = b.localTime.hour.clamp(0, 23);
        byHour[h][0] += b.normal;
        byHour[h][1] += b.mild;
        byHour[h][2] += b.bad;
      }
      return [
        for (var h = 0; h < 24; h++)
          _BarSlot(
            h % 6 == 0 ? '${h.toString().padLeft(2, '0')}:00' : '',
            byHour[h][0],
            byHour[h][1],
            byHour[h][2],
          ),
      ];
    }
    final startDay = DateTime(
      now.year,
      now.month,
      now.day,
    ).subtract(const Duration(days: 6));
    final byDay = List<List<int>>.generate(7, (_) => [0, 0, 0]);
    for (final b in buckets) {
      final t = b.localTime;
      final d = DateTime(t.year, t.month, t.day);
      final idx = d.difference(startDay).inDays;
      if (idx >= 0 && idx < 7) {
        byDay[idx][0] += b.normal;
        byDay[idx][1] += b.mild;
        byDay[idx][2] += b.bad;
      }
    }
    return [
      for (var i = 0; i < 7; i++)
        () {
          final day = startDay.add(Duration(days: i));
          return _BarSlot(
            '${day.month}/${day.day}',
            byDay[i][0],
            byDay[i][1],
            byDay[i][2],
          );
        }(),
    ];
  }

  @override
  Widget build(BuildContext context) {
    final slots = _slots();
    final peak = slots.fold<int>(0, (m, s) => math.max(m, s.total));
    if (peak == 0) {
      return Padding(
        padding: const EdgeInsets.symmetric(vertical: 20),
        child: Column(
          children: [
            Icon(Icons.bar_chart_rounded, size: 32, color: context.faint),
            const SizedBox(height: 8),
            Text(
              tr('这段时间暂无姿态记录', 'No posture records for this period'),
              textAlign: TextAlign.center,
              style: context.txt(14, color: context.faint),
            ),
          ],
        ),
      );
    }

    final goodColor = context.dark
        ? const Color(0xFF5AD69A)
        : const Color(0xFF15803D);
    final mildColor = context.dark
        ? const Color(0xFFF6B94D)
        : const Color(0xFFD97706);
    final badColor = context.dark
        ? const Color(0xFFFF7A7A)
        : const Color(0xFFDC2626);

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SizedBox(
          height: 130,
          child: CustomPaint(
            painter: _StackedBarsPainter(
              slots: slots,
              maxValue: peak.toDouble(),
              goodColor: goodColor,
              mildColor: mildColor,
              badColor: badColor,
              gridColor: context.hair,
            ),
          ),
        ),
        const SizedBox(height: 8),
        Row(
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            for (final slot in slots)
              if (slot.label.isNotEmpty)
                Text(slot.label, style: context.txt(11, color: context.faint)),
          ],
        ),
        const SizedBox(height: 10),
        Wrap(
          spacing: 14,
          runSpacing: 4,
          children: [
            _legendDot(context, goodColor, tr('良好', 'Good')),
            _legendDot(context, mildColor, tr('轻度低头', 'Mild')),
            _legendDot(context, badColor, tr('重度低头', 'Heavy')),
          ],
        ),
      ],
    );
  }

  Widget _legendDot(BuildContext context, Color color, String label) => Row(
    mainAxisSize: MainAxisSize.min,
    children: [
      Container(
        width: 8,
        height: 8,
        decoration: BoxDecoration(color: color, shape: BoxShape.circle),
      ),
      const SizedBox(width: 5),
      Text(label, style: context.txt(12, color: context.faint)),
    ],
  );
}

class _StackedBarsPainter extends CustomPainter {
  const _StackedBarsPainter({
    required this.slots,
    required this.maxValue,
    required this.goodColor,
    required this.mildColor,
    required this.badColor,
    required this.gridColor,
  });

  final List<_BarSlot> slots;
  final double maxValue;
  final Color goodColor;
  final Color mildColor;
  final Color badColor;
  final Color gridColor;

  @override
  void paint(Canvas canvas, Size size) {
    final gridPaint = Paint()
      ..color = gridColor
      ..strokeWidth = 0.7;
    for (final frac in const [0.0, 0.5, 1.0]) {
      final y = size.height * (1.0 - frac);
      canvas.drawLine(Offset(0, y), Offset(size.width, y), gridPaint);
    }
    if (slots.isEmpty || maxValue <= 0) return;

    final slotWidth = size.width / slots.length;
    final barWidth = (slotWidth * 0.58).clamp(4.0, 22.0);
    final goodPaint = Paint()..color = goodColor;
    final mildPaint = Paint()..color = mildColor;
    final badPaint = Paint()..color = badColor;

    for (var i = 0; i < slots.length; i++) {
      final s = slots[i];
      if (s.total <= 0) continue;
      final cx = slotWidth * (i + 0.5);
      final left = cx - barWidth / 2;
      final totalH = (s.total / maxValue) * (size.height - 4);
      final r = Radius.circular(math.min(4.0, barWidth / 2));

      canvas.save();
      canvas.clipRRect(
        RRect.fromRectAndCorners(
          Rect.fromLTWH(left, size.height - totalH, barWidth, totalH),
          topLeft: r,
          topRight: r,
        ),
      );

      var y = size.height;
      for (final (secs, paint) in [
        (s.normal, goodPaint),
        (s.mild, mildPaint),
        (s.bad, badPaint),
      ]) {
        if (secs <= 0) continue;
        final h = (secs / maxValue) * (size.height - 4);
        canvas.drawRect(Rect.fromLTWH(left, y - h, barWidth, h), paint);
        y -= h;
      }
      canvas.restore();
    }
  }

  @override
  bool shouldRepaint(covariant _StackedBarsPainter old) =>
      old.slots != slots ||
      old.maxValue != maxValue ||
      old.goodColor != goodColor ||
      old.mildColor != mildColor ||
      old.badColor != badColor;
}
