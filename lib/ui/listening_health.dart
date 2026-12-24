import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';
import '../listening_health.dart';
import 'shared.dart';

List<Color> _zoneColors(BuildContext context) => context.dark
    ? const [Color(0xff4ed3b3), Color(0xffffc36c), Color(0xffff897a)]
    : const [Color(0xff12a58a), Color(0xfff5ae43), Color(0xffed7061)];

Color _colorForZone(BuildContext context, ListeningZone zone) {
  final c = _zoneColors(context);
  return switch (zone) {
    ListeningZone.low => c[0],
    ListeningZone.moderate => c[1],
    ListeningZone.loud => c[2],
    ListeningZone.idle => context.faint,
  };
}

Widget listeningOverview(
  Devices d,
  Widget Function(String value, String? detail) builder,
) {
  final live = d.listeningLive;
  return FutureBuilder<ListeningHistory>(
    key: ValueKey((d.listeningAddress, d.session, d.mock)),
    future: d.currentListeningHistory(),
    builder: (context, snapshot) {
      final now = DateTime.now();
      final buckets = snapshot.data?.buckets ?? const <ListeningBucket>[];
      final today = ListeningSummary.fromBuckets(
        listeningBucketsForDay(buckets, now),
      );
      final duration = today.totalSecs > 0
          ? formatListeningDuration(today.totalSecs)
          : null;
      if (live != null && live.active) {
        return builder(
          '${live.volumePct}%',
          duration == null
              ? listeningZoneLabel(live.zone)
              : tr('今日已听 $duration', '$duration today'),
        );
      }
      if (duration != null) {
        return builder(
          duration,
          tr('平均 ${today.avgPct}%', 'Avg ${today.avgPct}%'),
        );
      }
      if (snapshot.hasError) {
        return builder(tr('读取失败', 'Could not load'), null);
      }
      if (!snapshot.hasData) return builder('—', null);
      return builder(tr('今日暂无记录', 'No records today'), null);
    },
  );
}

class ListeningHealthPage extends StatefulWidget {
  const ListeningHealthPage({super.key, required this.d});

  final Devices d;

  @override
  State<ListeningHealthPage> createState() => _ListeningHealthPageState();
}

class _ListeningHealthPageState extends State<ListeningHealthPage> {
  late final String? _address;
  bool _deviceChanged = false;
  int _windowDays = 1; // 1 = today, 7 = last 7 days

  Devices get d => widget.d;
  bool get _sameDevice =>
      !_deviceChanged &&
      _address?.toLowerCase() == d.listeningAddress?.toLowerCase();

  @override
  void initState() {
    super.initState();
    _address = d.listeningAddress;
    d.addListener(_onChanged);
  }

  void _onChanged() {
    if (!mounted || _deviceChanged) return;
    setState(() => _deviceChanged = !_sameDevice);
  }

  @override
  void dispose() {
    d.removeListener(_onChanged);
    super.dispose();
  }

  Future<void> _confirmClear() async {
    final addr = _address;
    if (addr == null || !_sameDevice) return;
    final ok = await confirmAction(
      context,
      title: tr('清除听音健康记录？', 'Clear listening history?'),
      message: tr(
        '将清空当前耳机保存在本机的听音时长与音量记录，操作不可恢复。',
        'Clears all saved listening duration and volume history for these earbuds on this phone.',
      ),
      action: tr('清除', 'Clear'),
      destructive: true,
    );
    if (ok != true || !mounted || !_sameDevice) return;
    final cleared = await d.clearListeningHistory(addr);
    if (!cleared && mounted && _sameDevice) {
      ScaffoldMessenger.maybeOf(context)?.showSnackBar(
        SnackBar(
          content: Text(tr('清除记录失败', 'Could not clear listening history')),
        ),
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    if (!_sameDevice) {
      return SettingsScaffold(
        title: tr('听音健康', 'Listening health'),
        children: [
          unavailableContent(
            context,
            tr(
              '耳机已切换，请返回后重新打开',
              'Earbuds changed. Go back and reopen this page.',
            ),
          ),
        ],
      );
    }
    final now = DateTime.now();
    final live = d.listeningLive;
    final online = d.isCurrentDeviceOnline || d.mock;

    return SettingsScaffold(
      title: tr('听音健康', 'Listening health'),
      actions: [
        if (!d.mock && _address != null)
          p.IconButton(
            tooltip: tr('清除记录', 'Clear history'),
            icon: const Icon(Icons.delete_outline_rounded),
            onPressed: _confirmClear,
          ),
      ],
      children: [
        if (online) ...[
          _LiveAcousticCard(
            live:
                live ??
                const ListeningLive(active: false, mode: 'idle', volumePct: 0),
          ),
          const SizedBox(height: 12),
        ],
        DraggableSegments<int>(
          segments: [(1, tr('今日', 'Today')), (7, tr('近 7 天', '7 days'))],
          value: _windowDays,
          onChanged: (days) => setState(() => _windowDays = days),
        ),
        const SizedBox(height: 12),
        FutureBuilder<ListeningHistory>(
          key: ValueKey((_address, d.session, d.mock, _windowDays)),
          future: d.currentListeningHistory(),
          builder: (context, snapshot) {
            if (snapshot.hasError) {
              return Panel([
                Text(tr('无法读取听音健康记录', 'Unable to load listening history')),
                p.TextButton(
                  onPressed: () => setState(d.invalidateListeningHistory),
                  child: Text(tr('重试', 'Retry')),
                ),
              ]);
            }
            if (!snapshot.hasData) {
              return const Padding(
                padding: EdgeInsets.all(24),
                child: Center(child: CircularProgressIndicator()),
              );
            }
            final all = snapshot.requireData.buckets;
            final weekBuckets = listeningBucketsForLast7Days(all, now);
            final weekSummary = ListeningSummary.fromBuckets(weekBuckets);
            final activeBuckets = _windowDays == 7
                ? weekBuckets
                : listeningBucketsForDay(all, now);
            final activeSummary = ListeningSummary.fromBuckets(activeBuckets);

            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                ListeningTrend(
                  buckets: all,
                  now: now,
                  weekly: _windowDays == 7,
                  emptyMessage: online
                      ? tr(
                          '使用耳机播放音频或通话时将自动统计听音时长与音量。',
                          'Listening duration and system volume settings are recorded automatically while playing audio or on a call.',
                        )
                      : tr(
                          '连接当前耳机并播放音频后开始记录。',
                          'Connect these earbuds and play audio to start recording.',
                        ),
                ),
                if (activeSummary.totalSecs > 0 ||
                    weekSummary.totalSecs > 0) ...[
                  const SizedBox(height: 12),
                  _ListeningStatsCard(
                    periodSummary: activeSummary,
                    weeklySummary: weekSummary,
                    weeklySelected: _windowDays == 7,
                  ),
                ],
              ],
            );
          },
        ),
      ],
    );
  }
}

/// Animated semicircular sound-level gauge with live acoustic visualizer bars.
class _LiveAcousticCard extends StatefulWidget {
  const _LiveAcousticCard({required this.live});

  final ListeningLive live;

  @override
  State<_LiveAcousticCard> createState() => _LiveAcousticCardState();
}

class _LiveAcousticCardState extends State<_LiveAcousticCard>
    with TickerProviderStateMixin {
  late final AnimationController _levelAnim = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 420),
  );
  late final AnimationController _waveAnim = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 1600),
  );

  double _fromPct = 0;
  double _toPct = 0;

  @override
  void initState() {
    super.initState();
    _toPct = widget.live.active ? widget.live.volumePct.toDouble() : 0;
    _fromPct = 0;
    _levelAnim.forward();
    if (widget.live.active) _waveAnim.repeat();
  }

  @override
  void didUpdateWidget(_LiveAcousticCard oldWidget) {
    super.didUpdateWidget(oldWidget);
    final nextPct = widget.live.active ? widget.live.volumePct.toDouble() : 0.0;
    if ((nextPct - _toPct).abs() > 0.1) {
      final t = Curves.easeOutCubic.transform(_levelAnim.value);
      _fromPct = _fromPct + (_toPct - _fromPct) * t;
      _toPct = nextPct;
      _levelAnim
        ..value = 0
        ..forward();
    }
    if (widget.live.active && !_waveAnim.isAnimating) {
      _waveAnim.repeat();
    } else if (!widget.live.active && _waveAnim.isAnimating) {
      _waveAnim.stop();
    }
  }

  @override
  void dispose() {
    _levelAnim.dispose();
    _waveAnim.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final live = widget.live;
    final zoneColor = _colorForZone(context, live.zone);
    final colors = _zoneColors(context);
    final modeText = switch (live.mode) {
      'playing' when live.active => tr('媒体播放中', 'Playing media'),
      'call' when live.active => tr('通话中', 'In call'),
      _ => tr('当前未播放', 'No active audio'),
    };

    return Panel([
      Row(
        children: [
          Text(
            tr('实时音量', 'Live volume'),
            style: context.txt(15.5, weight: FontWeight.w700),
          ),
          const Spacer(),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
            decoration: BoxDecoration(
              color: zoneColor.withValues(alpha: context.dark ? 0.2 : 0.12),
              borderRadius: BorderRadius.circular(20),
            ),
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                Container(
                  width: 6.5,
                  height: 6.5,
                  decoration: BoxDecoration(
                    color: zoneColor,
                    shape: BoxShape.circle,
                  ),
                ),
                const SizedBox(width: 6),
                Text(
                  listeningZoneLabel(live.zone),
                  style: context.txt(
                    12,
                    weight: FontWeight.w700,
                    color: zoneColor,
                  ),
                ),
              ],
            ),
          ),
        ],
      ),
      const SizedBox(height: 8),
      SizedBox(
        height: 156,
        width: double.infinity,
        child: AnimatedBuilder(
          animation: Listenable.merge([_levelAnim, _waveAnim]),
          builder: (_, _) {
            final t = Curves.easeOutCubic.transform(_levelAnim.value);
            final currentPct = _fromPct + (_toPct - _fromPct) * t;
            return CustomPaint(
              painter: _AcousticGaugePainter(
                volumePct: currentPct,
                active: live.active,
                wavePhase: _waveAnim.value,
                colors: colors,
                activeColor: zoneColor,
                trackColor: context.colors.outlineVariant.withValues(
                  alpha: 0.55,
                ),
                textColor: context.colors.onSurface,
                faintColor: context.faint,
                volumeLabel: modeText,
              ),
            );
          },
        ),
      ),
    ], inset: 18);
  }
}

class _AcousticGaugePainter extends CustomPainter {
  const _AcousticGaugePainter({
    required this.volumePct,
    required this.active,
    required this.wavePhase,
    required this.colors,
    required this.activeColor,
    required this.trackColor,
    required this.textColor,
    required this.faintColor,
    required this.volumeLabel,
  });

  final double volumePct;
  final bool active;
  final double wavePhase;
  final List<Color> colors;
  final Color activeColor;
  final Color trackColor;
  final Color textColor;
  final Color faintColor;
  final String volumeLabel;

  @override
  void paint(Canvas canvas, Size size) {
    final center = Offset(size.width / 2, size.height * 0.72);
    final radius = math.min(size.width * 0.36, size.height * 0.62);
    const startAngle = math.pi * 0.85;
    const sweepTotal = math.pi * 1.3;
    final rect = Rect.fromCircle(center: center, radius: radius);

    // Background arc track.
    canvas.drawArc(
      rect,
      startAngle,
      sweepTotal,
      false,
      Paint()
        ..color = trackColor
        ..style = PaintingStyle.stroke
        ..strokeWidth = 12
        ..strokeCap = StrokeCap.round,
    );

    // Gradient active arc.
    final norm = active ? (volumePct / 100).clamp(0.0, 1.0) : 0.0;
    if (norm > 0) {
      final gradient = SweepGradient(
        startAngle: startAngle,
        endAngle: startAngle + sweepTotal,
        colors: [colors[0], colors[0], colors[1], colors[2]],
        stops: const [0.0, 0.60, 0.80, 1.0],
        transform: const GradientRotation(0),
      );
      canvas.drawArc(
        rect,
        startAngle,
        sweepTotal * norm,
        false,
        Paint()
          ..shader = gradient.createShader(rect)
          ..style = PaintingStyle.stroke
          ..strokeWidth = 12
          ..strokeCap = StrokeCap.round,
      );

      // Glowing indicator dot at the tip.
      final tipAngle = startAngle + sweepTotal * norm;
      final tip = Offset(
        center.dx + math.cos(tipAngle) * radius,
        center.dy + math.sin(tipAngle) * radius,
      );
      canvas.drawCircle(
        tip,
        10.5,
        Paint()..color = activeColor.withValues(alpha: 0.22),
      );
      canvas.drawCircle(tip, 5.5, Paint()..color = Colors.white);
      canvas.drawCircle(tip, 3.6, Paint()..color = activeColor);
    }

    // System volume readout.
    final volumeText = active ? '${volumePct.round()}' : '—';
    final valuePainter = TextPainter(
      text: TextSpan(
        children: [
          TextSpan(
            text: volumeText,
            style: TextStyle(
              fontSize: 34,
              fontWeight: FontWeight.w800,
              color: active ? textColor : faintColor,
              letterSpacing: -1.0,
            ),
          ),
          if (active)
            TextSpan(
              text: '%',
              style: TextStyle(
                fontSize: 13.5,
                fontWeight: FontWeight.w600,
                color: faintColor,
              ),
            ),
        ],
      ),
      textDirection: TextDirection.ltr,
    )..layout();
    valuePainter.paint(
      canvas,
      Offset(
        center.dx - valuePainter.width / 2,
        center.dy - valuePainter.height * 0.72,
      ),
    );

    // Subtle animated acoustic bars below readout.
    if (active) {
      const barCount = 7;
      const spacing = 6.0;
      const barW = 3.0;
      final totalW = (barCount - 1) * spacing + barW;
      final baseY = center.dy + 14;
      final amp = 4.0 + norm * 8.0;
      for (var i = 0; i < barCount; i++) {
        final x = center.dx - totalW / 2 + i * spacing;
        final wave =
            0.35 +
            0.65 * (0.5 + 0.5 * math.sin(wavePhase * math.pi * 2 + i * 0.95));
        final env = 1.0 - ((i - 3).abs() / 4.2);
        final h = (4.0 + amp * wave * env).clamp(3.5, 16.0);
        canvas.drawRRect(
          RRect.fromRectAndRadius(
            Rect.fromCenter(center: Offset(x, baseY), width: barW, height: h),
            const Radius.circular(2),
          ),
          Paint()..color = activeColor.withValues(alpha: 0.75),
        );
      }
    }

    // Subtitle label at bottom of gauge.
    final subPainter = TextPainter(
      text: TextSpan(
        text: volumeLabel,
        style: TextStyle(
          fontSize: 12.5,
          fontWeight: FontWeight.w500,
          color: faintColor,
        ),
      ),
      textDirection: TextDirection.ltr,
    )..layout();
    subPainter.paint(
      canvas,
      Offset(center.dx - subPainter.width / 2, size.height - 20),
    );
  }

  @override
  bool shouldRepaint(_AcousticGaugePainter old) =>
      volumePct != old.volumePct ||
      active != old.active ||
      wavePhase != old.wavePhase ||
      trackColor != old.trackColor ||
      textColor != old.textColor ||
      faintColor != old.faintColor ||
      activeColor != old.activeColor ||
      volumeLabel != old.volumeLabel;
}

/// Interactive Today (24h) / 7-Day stacked listening chart matching OPods's PostureTrend.
class ListeningTrend extends StatefulWidget {
  const ListeningTrend({
    super.key,
    required this.buckets,
    required this.now,
    required this.weekly,
    required this.emptyMessage,
  });

  final List<ListeningBucket> buckets;
  final DateTime now;
  final bool weekly;
  final String emptyMessage;

  @override
  State<ListeningTrend> createState() => _ListeningTrendState();
}

class _ListeningTrendState extends State<ListeningTrend> {
  int? _selected;

  @override
  void didUpdateWidget(ListeningTrend oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.weekly != widget.weekly ||
        !DateUtils.isSameDay(oldWidget.now, widget.now)) {
      _selected = null;
    }
  }

  String _label(int i) {
    final now = widget.now;
    if (widget.weekly) {
      final day = DateTime(now.year, now.month, now.day - 6 + i);
      return '${day.month}/${day.day}';
    }
    String hour(int h) => '${h.toString().padLeft(2, '0')}:00';
    return '${hour(i)}–${hour(i + 1)}';
  }

  @override
  Widget build(BuildContext context) {
    final slots = listeningIntervals(
      widget.buckets,
      widget.now,
      weekly: widget.weekly,
    );
    final peak = slots.fold(0, (m, s) => math.max(m, s.totalSecs));
    if (peak == 0) {
      return Panel([
        Icon(Icons.hearing_rounded, size: 36, color: context.colors.primary),
        const SizedBox(height: 10),
        Text(
          tr('这段时间暂无听音记录', 'No listening records for this period'),
          textAlign: TextAlign.center,
          style: context.txt(16, weight: FontWeight.w600),
        ),
        const SizedBox(height: 5),
        Text(
          widget.emptyMessage,
          textAlign: TextAlign.center,
          style: context.txt(13, color: context.faint),
        ),
      ], inset: 24);
    }

    int sum(int Function(ListeningSummary) get) =>
        slots.fold(0, (total, s) => total + get(s));
    final selected = _selected;
    final summary = selected == null
        ? ListeningSummary(
            lowSecs: sum((s) => s.lowSecs),
            moderateSecs: sum((s) => s.moderateSecs),
            loudSecs: sum((s) => s.loudSecs),
            peakPct: slots.fold(0, (m, s) => math.max(m, s.peakPct)),
            sumPctSecs: sum((s) => s.sumPctSecs),
          )
        : slots[selected];
    final colors = _zoneColors(context);
    final duration = formatListeningDuration(summary.totalSecs);
    final title = selected == null
        ? tr('累计聆听 $duration', 'Listened $duration')
        : _label(selected);

    return Panel([
      Wrap(
        alignment: WrapAlignment.spaceBetween,
        crossAxisAlignment: WrapCrossAlignment.center,
        spacing: 12,
        runSpacing: 4,
        children: [
          Text(title, style: context.txt(16, weight: FontWeight.w700)),
          if (selected == null)
            Text(
              tr('平均 ${summary.avgPct}%', 'Avg ${summary.avgPct}%'),
              style: context.txt(14, color: context.faint),
            )
          else
            InkWell(
              onTap: () => setState(() => _selected = null),
              borderRadius: BorderRadius.circular(10),
              child: Padding(
                padding: const EdgeInsets.symmetric(horizontal: 4, vertical: 4),
                child: Text(
                  tr('查看全部', 'Show all'),
                  style: context.txt(14, color: context.colors.primary),
                ),
              ),
            ),
        ],
      ),
      if (selected != null && summary.totalSecs > 0) ...[
        const SizedBox(height: 4),
        Text(
          tr(
            '聆听 $duration · 平均 ${summary.avgPct}% · 峰值 ${summary.peakPct}%',
            '$duration · Avg ${summary.avgPct}% · Peak ${summary.peakPct}%',
          ),
          style: context.txt(12.5, color: context.faint),
        ),
      ],
      const SizedBox(height: 16),
      _ZoneBreakdown(summary: summary, colors: colors),
      const SizedBox(height: 18),
      Divider(color: context.hair, height: 1),
      const SizedBox(height: 14),
      _chart(context, slots, colors, peak),
    ], inset: 18);
  }

  Widget _chart(
    BuildContext context,
    List<ListeningSummary> slots,
    List<Color> colors,
    int peak,
  ) {
    final weekly = widget.weekly;
    final units = weekly ? 3600 : 60;
    final tick = weekly
        ? math.max(1, (peak / (2 * units)).ceil())
        : math.max(15, (peak / (2 * units)).ceil());
    final maxSeconds = 2 * tick * units;
    final unit = weekly ? tr('时', 'h') : tr('分', 'm');
    final style = context.txt(11, color: context.faint);

    return LayoutBuilder(
      builder: (context, constraints) {
        final scale = MediaQuery.textScalerOf(context).scale(11);
        final axisWidth = scale * 3.1;
        final width = (constraints.maxWidth - axisWidth).clamp(60.0, 2000.0);
        final slotWidth = width / slots.length;
        const height = 110.0;
        int index(Offset offset) =>
            (offset.dx / slotWidth).floor().clamp(0, slots.length - 1);
        void select(int? slot) {
          if (slot != _selected) setState(() => _selected = slot);
        }

        return Column(
          children: [
            SizedBox(
              height: height + scale * 1.6,
              child: Row(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  SizedBox(
                    width: width,
                    child: GestureDetector(
                      behavior: HitTestBehavior.opaque,
                      onTapUp: (d) {
                        final i = index(d.localPosition);
                        select(
                          slots[i].totalSecs > 0
                              ? (i == _selected ? null : i)
                              : null,
                        );
                      },
                      onHorizontalDragUpdate: (d) {
                        final i = index(d.localPosition);
                        if (slots[i].totalSecs > 0) select(i);
                      },
                      child: CustomPaint(
                        painter: _ListeningBarsPainter(
                          slots: slots,
                          maxSeconds: maxSeconds,
                          selected: _selected,
                          colors: colors,
                          gridColor: context.hair,
                          barWidth: weekly
                              ? (slotWidth * 0.42).clamp(10.0, 24.0)
                              : (slotWidth * 0.56).clamp(4.0, 10.0),
                        ),
                      ),
                    ),
                  ),
                  SizedBox(
                    width: axisWidth,
                    child: Column(
                      mainAxisAlignment: MainAxisAlignment.spaceBetween,
                      crossAxisAlignment: CrossAxisAlignment.end,
                      children: [
                        Text('${tick * 2}$unit', style: style),
                        Text('$tick$unit', style: style),
                        Padding(
                          padding: EdgeInsets.only(bottom: scale * 1.2),
                          child: Text('0', style: style),
                        ),
                      ],
                    ),
                  ),
                ],
              ),
            ),
            const SizedBox(height: 6),
            Padding(
              padding: EdgeInsets.only(right: axisWidth),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: weekly
                    ? [
                        for (var i = 0; i < 7; i++)
                          Text(_label(i), style: style),
                      ]
                    : const [
                        Text('00:00'),
                        Text('06:00'),
                        Text('12:00'),
                        Text('18:00'),
                        Text('24:00'),
                      ].map((t) => Text(t.data!, style: style)).toList(),
              ),
            ),
          ],
        );
      },
    );
  }
}

class _ZoneBreakdown extends StatelessWidget {
  const _ZoneBreakdown({required this.summary, required this.colors});

  final ListeningSummary summary;
  final List<Color> colors;

  @override
  Widget build(BuildContext context) {
    final total = math.max(1, summary.totalSecs);
    final items = [
      ('<60%', summary.lowSecs, colors[0]),
      ('60–79%', summary.moderateSecs, colors[1]),
      ('≥80%', summary.loudSecs, colors[2]),
    ];

    return Column(
      children: [
        ClipRRect(
          borderRadius: BorderRadius.circular(6),
          child: SizedBox(
            height: 10,
            child: Row(
              children: [
                for (final (_, secs, color) in items)
                  if (secs > 0)
                    Expanded(
                      flex: secs,
                      child: Container(color: color),
                    ),
              ],
            ),
          ),
        ),
        const SizedBox(height: 12),
        Row(
          children: [
            for (final (label, secs, color) in items)
              Expanded(
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Row(
                      children: [
                        Container(
                          width: 8,
                          height: 8,
                          decoration: BoxDecoration(
                            color: color,
                            shape: BoxShape.circle,
                          ),
                        ),
                        const SizedBox(width: 6),
                        Flexible(
                          child: Text(
                            label,
                            style: context.txt(12, color: context.faint),
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 3),
                    Text(
                      formatListeningDuration(secs),
                      style: context.txt(13.5, weight: FontWeight.w700),
                    ),
                    Text(
                      '${(secs * 100 / total).round()}%',
                      style: context.txt(11.5, color: context.faint),
                    ),
                  ],
                ),
              ),
          ],
        ),
      ],
    );
  }
}

class _ListeningBarsPainter extends CustomPainter {
  const _ListeningBarsPainter({
    required this.slots,
    required this.maxSeconds,
    required this.selected,
    required this.colors,
    required this.gridColor,
    required this.barWidth,
  });

  final List<ListeningSummary> slots;
  final int maxSeconds;
  final int? selected;
  final List<Color> colors;
  final Color gridColor;
  final double barWidth;

  @override
  void paint(Canvas canvas, Size size) {
    final chartH = size.height - 14;
    final gridPaint = Paint()
      ..color = gridColor
      ..strokeWidth = 1;
    for (final y in [0.0, chartH / 2, chartH]) {
      canvas.drawLine(Offset(0, y), Offset(size.width, y), gridPaint);
    }

    final slotW = size.width / slots.length;
    for (var i = 0; i < slots.length; i++) {
      final s = slots[i];
      if (s.totalSecs <= 0) continue;
      final cx = i * slotW + slotW / 2;
      final dimmed = selected != null && selected != i;
      final alpha = dimmed ? 0.32 : 1.0;

      var yBottom = chartH;
      final segments = [
        (s.lowSecs, colors[0]),
        (s.moderateSecs, colors[1]),
        (s.loudSecs, colors[2]),
      ];
      final totalH = ((s.totalSecs / maxSeconds) * chartH).clamp(4.0, chartH);
      final scale = totalH / s.totalSecs;

      canvas.save();
      canvas.clipRRect(
        RRect.fromRectAndCorners(
          Rect.fromLTWH(cx - barWidth / 2, chartH - totalH, barWidth, totalH),
          topLeft: Radius.circular(barWidth / 2),
          topRight: Radius.circular(barWidth / 2),
        ),
      );
      for (final (secs, color) in segments) {
        if (secs <= 0) continue;
        final h = secs * scale;
        canvas.drawRect(
          Rect.fromLTWH(cx - barWidth / 2, yBottom - h, barWidth, h + 0.5),
          Paint()..color = color.withValues(alpha: alpha),
        );
        yBottom -= h;
      }
      canvas.restore();
    }
  }

  @override
  bool shouldRepaint(_ListeningBarsPainter old) =>
      slots != old.slots ||
      maxSeconds != old.maxSeconds ||
      selected != old.selected ||
      colors != old.colors ||
      barWidth != old.barWidth;
}

class _ListeningStatsCard extends StatelessWidget {
  const _ListeningStatsCard({
    required this.periodSummary,
    required this.weeklySummary,
    required this.weeklySelected,
  });

  final ListeningSummary periodSummary;
  final ListeningSummary weeklySummary;
  final bool weeklySelected;

  @override
  Widget build(BuildContext context) {
    final highVolume = weeklySummary.loudRatio;
    final highlight = _zoneColors(context)[2];

    Widget metric(String label, String value) => Expanded(
      child: Container(
        padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 10),
        decoration: BoxDecoration(
          color: context.colors.surfaceContainerHighest.withValues(alpha: 0.55),
          borderRadius: BorderRadius.circular(14),
        ),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Text(label, style: context.txt(11.5, color: context.faint)),
            const SizedBox(height: 4),
            Text(value, style: context.txt(15, weight: FontWeight.w700)),
          ],
        ),
      ),
    );

    final shown = periodSummary;
    return Panel([
      Row(
        children: [
          Expanded(
            child: Text(
              tr('近 7 天高音量时长占比', 'High volume · 7 days'),
              style: context.txt(15.5, weight: FontWeight.w700),
            ),
          ),
          Text(
            '${(highVolume * 100).round()}%',
            style: context.txt(16, weight: FontWeight.w800, color: highlight),
          ),
        ],
      ),
      const SizedBox(height: 10),
      TweenAnimationBuilder<double>(
        tween: Tween(begin: 0, end: highVolume),
        duration: const Duration(milliseconds: 520),
        curve: Curves.easeOutCubic,
        builder: (_, value, _) => ClipRRect(
          borderRadius: BorderRadius.circular(6),
          child: LinearProgressIndicator(
            value: value,
            minHeight: 8,
            backgroundColor: context.hair,
            valueColor: AlwaysStoppedAnimation<Color>(highlight),
          ),
        ),
      ),
      const SizedBox(height: 10),
      Text(
        tr(
          '近 7 天系统音量达到 80% 及以上的时长为 ${formatListeningDuration(weeklySummary.loudSecs)}。音量百分比无法反映耳内实际声压。',
          'System volume was at 80% or above for ${formatListeningDuration(weeklySummary.loudSecs)} over the last 7 days. The volume setting does not measure sound pressure at your ear.',
        ),
        style: context.txt(13, color: context.faint),
      ),
      const SizedBox(height: 14),
      Row(
        spacing: 8,
        children: [
          metric(
            weeklySelected ? tr('近 7 天累计', '7-day total') : tr('今日累计', 'Today'),
            formatListeningDuration(shown.totalSecs),
          ),
          metric(
            tr('平均音量', 'Average'),
            shown.totalSecs > 0 ? '${shown.avgPct}%' : '—',
          ),
          metric(
            tr('峰值音量', 'Peak'),
            shown.peakPct > 0 ? '${shown.peakPct}%' : '—',
          ),
        ],
      ),
    ], inset: 18);
  }
}
