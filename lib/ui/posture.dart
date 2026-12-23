import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';
import '../posture.dart';
import 'mobility_page.dart';
import 'mobility_results.dart';
import 'posture_trend.dart';
import 'shared.dart';
import 'task_window.dart';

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
  int _windowDays = 1; // 1 = today (24h), 7 = last 7 days
  Devices get d => widget.d;
  bool get _sameDevice =>
      _address?.toLowerCase() == d.postureAddress?.toLowerCase();

  @override
  void initState() {
    super.initState();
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
    setState(() {});
  }

  @override
  void dispose() {
    d.removeListener(_onChanged);
    // The task window owns pending starts and cancels them on exit.
    if (_sameDevice && (d.value('postureDetect') ?? 0) > 0) {
      d.stopTask('postureDetect');
    }
    super.dispose();
  }

  Future<void> _openMobility({required bool guided}) async {
    if (!_sameDevice || !d.editable) return;
    await Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => MobilityPage(d: d, guided: guided),
      ),
    );
    if (mounted && _sameDevice) setState(() {});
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
        ? () => openTaskWindow(context, d, GuidedTask.postureCalibrate)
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
                if ((state != null &&
                        d.controls.containsKey('postureDetect')) ||
                    persisted.mobility.isNotEmpty) ...[
                  SectionHeader(tr('颈椎活动度', 'Neck mobility')),
                  _mobility(context, state, persisted.mobility, busy),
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
                  key: ValueKey(toggleCalibration != null),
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
          key: ValueKey(toggle != null),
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

  Widget _mobility(
    BuildContext context,
    PostureState? state,
    List<MobilityRecord> records,
    bool busy,
  ) {
    final active = state?.activeStep;
    final angle = state?.liveAngle;
    final latest = records.firstOrNull;
    final ready = d.editable && !busy;
    return Panel([
      if (active != null)
        row(
          context,
          Icons.rotate_left_rounded,
          mobilityDirectionFor(active)?.label ?? tr('正在检测', 'Measuring'),
          detail:
              state?.motionIssue ??
              (active == 2 && angle != null
                  ? tr(
                      '估算负荷 ${cervicalLoadKg(angle).toStringAsFixed(1)} kg',
                      'Est. load ${cervicalLoadKg(angle).toStringAsFixed(1)} kg',
                    )
                  : null),
          value: angle == null ? '—' : '${angle.toStringAsFixed(1)}°',
          end: p.TextButton(
            onPressed: () => d.stopTask('postureDetect'),
            child: Text(tr('停止检测', 'Stop')),
          ),
        )
      else if (state != null && d.controls.containsKey('postureDetect')) ...[
        row(
          context,
          Icons.radar_rounded,
          tr('完整评估', 'Full assessment'),
          detail: tr(
            '依次检测六个方向，比较活动范围',
            'Test all six directions and compare your range.',
          ),
          tap: ready ? () => _openMobility(guided: true) : null,
        ),
        row(
          context,
          Icons.rotate_left_rounded,
          tr('单项检测', 'Single direction'),
          detail: tr(
            '选择方向，查看实时角度和峰值',
            'Select a direction to see live and peak angles.',
          ),
          tap: ready ? () => _openMobility(guided: false) : null,
        ),
      ],
      if (latest != null)
        row(
          context,
          Icons.history_rounded,
          tr('活动度记录', 'Mobility history'),
          detail: _date(context, latest),
          value: _count(latest),
          tap: () => _history(context, records),
        ),
    ]);
  }

  String _date(BuildContext context, MobilityRecord r) {
    final time = DateTime.fromMillisecondsSinceEpoch(r.time);
    final loc = MaterialLocalizations.of(context);
    return '${loc.formatShortDate(time)} ${loc.formatTimeOfDay(TimeOfDay.fromDateTime(time))}';
  }

  String _count(MobilityRecord r) {
    final n = mobilityDirections
        .where((dir) => r.angleForStep(dir.step) != null)
        .length;
    return tr('$n/6 个方向', '$n/6 directions');
  }

  void _history(BuildContext context, List<MobilityRecord> records) {
    void details(BuildContext ctx, int index) {
      Navigator.of(ctx).push(
        MaterialPageRoute<void>(
          builder: (_) => devicePageBody(
            d,
            tr('活动度详情', 'Mobility details'),
            (context) => [
              MobilityResults(
                record: records[index],
                previous: index + 1 < records.length
                    ? records[index + 1]
                    : null,
                saved: true,
              ),
            ],
          ),
        ),
      );
    }

    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => devicePageBody(
          d,
          tr('活动度记录', 'Mobility history'),
          (ctx) => [
            MobilityResults(
              record: records.first,
              previous: records.elementAtOrNull(1),
              saved: true,
            ),
            if (records.length > 1) ...[
              SectionHeader(tr('更早记录', 'Earlier assessments')),
              Panel([
                for (final (i, r) in records.indexed.skip(1))
                  row(
                    ctx,
                    Icons.history_rounded,
                    _date(ctx, r),
                    detail: _count(r),
                    tap: () => details(ctx, i),
                  ),
              ]),
            ],
          ],
        ),
      ),
    );
  }
}
