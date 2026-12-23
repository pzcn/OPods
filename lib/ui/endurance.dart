import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import '../device.dart';
import '../endurance.dart';
import 'shared.dart';

const _minute = Duration.millisecondsPerMinute;
const _gap = 15 * _minute;

bool _continuous(PowerSample a, PowerSample b) =>
    a.session == b.session &&
    a.mode != 'end' &&
    b.elapsed >= a.elapsed &&
    b.elapsed - a.elapsed <= _gap;

class EndurancePage extends StatefulWidget {
  const EndurancePage({super.key, required this.d});

  final Devices d;

  @override
  State<EndurancePage> createState() => _EndurancePageState();
}

class _EndurancePageState extends State<EndurancePage> {
  late final _address = widget.d.enduranceAddress;
  late int _revision;
  late Future<List<PowerSample>> _history;
  int _hours = 0;
  bool _box = false;

  void _load() {
    _revision = widget.d.powerRevision;
    _history = _address == null
        ? Future.value(const [])
        : widget.d.powerHistory(_address);
  }

  @override
  void initState() {
    super.initState();
    _load();
    widget.d.addListener(_refresh);
  }

  void _refresh() {
    if (!mounted) return;
    if (_address?.toLowerCase() != widget.d.enduranceAddress?.toLowerCase()) {
      // Selection can change while a device picker is covering this page.
      final route = ModalRoute.of(context);
      if (route != null && route.isActive) route.navigator?.removeRoute(route);
      return;
    }
    setState(() {
      if (_revision != widget.d.powerRevision) _load();
    });
  }

  @override
  void dispose() {
    widget.d.removeListener(_refresh);
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final d = widget.d;
    final online = d.controlsReady && !d.mock;
    return SettingsScaffold(
      title: tr('电量与续航', 'Battery life'),
      children: [
        if (online || d.mock) _summary(context, d),
        SectionHeader(
          online || d.mock
              ? tr('电量变化', 'Battery history')
              : tr(
                  '${d.displayModel} · 本地电量记录',
                  '${d.displayModel} · Saved battery history',
                ),
        ),
        DraggableSegments<int>(
          segments: [
            (0, online ? tr('本次', 'Current') : tr('最近一次', 'Latest')),
            (24, tr('24 小时', '24 hr')),
            (168, tr('7 天', '7 days')),
          ],
          value: _hours,
          onChanged: (hours) => setState(() => _hours = hours),
        ),
        const SizedBox(height: 12),
        FutureBuilder<List<PowerSample>>(
          future: _history,
          builder: (context, snapshot) {
            if (snapshot.hasError) {
              return Center(
                child: p.TextButton.icon(
                  icon: const Icon(Icons.refresh_rounded),
                  label: Text(tr('重新读取电量记录', 'Reload battery history')),
                  onPressed: () => setState(_load),
                ),
              );
            }
            if (!snapshot.hasData) return const SizedBox.shrink();
            final now = DateTime.now().millisecondsSinceEpoch;
            final history = snapshot.requireData;
            // The last connection can have only a disconnect marker.
            final latest = history.reversed
                .where((s) => s.time <= now && s.fresh.contains(true))
                .firstOrNull;
            final session = online ? d.session : latest?.session;
            final start = now - _hours * Duration.millisecondsPerHour;
            final samples = history
                .where(
                  (s) =>
                      s.time <= now &&
                      (_hours == 0 ? s.session == session : s.time >= start),
                )
                .toList();
            final hasBox = samples.any((s) => s.fresh[2]);
            final onlyBox =
                hasBox && !samples.any((s) => s.fresh[0] || s.fresh[1]);
            if (!samples.any((s) => s.fresh.contains(true))) {
              return unavailableContent(
                context,
                online || latest != null
                    ? tr('这段时间暂无电量记录', 'No readings for this period')
                    : tr(
                        '连接耳机后开始记录电量',
                        'Connect your earbuds to start recording',
                      ),
                icon: Icons.show_chart_rounded,
              );
            }
            return Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Panel([
                  _PowerChart(
                    key: ValueKey((_hours, session, _box)),
                    samples: samples,
                    start: _hours == 0 ? samples.first.time : start,
                    end: _hours == 0 && !online ? samples.last.time : now,
                    estimate: _hours == 0 && online ? d.endurance : null,
                    showBox: onlyBox || (_box && hasBox),
                    onBox: hasBox && !onlyBox
                        ? () => setState(() => _box = !_box)
                        : null,
                  ),
                ], inset: 16),
                ..._usage(context, samples),
              ],
            );
          },
        ),
      ],
    );
  }
}

Widget _summary(BuildContext context, Devices d) {
  final estimate = d.endurance;
  final charging = [for (var i = 0; i < 2; i++) d.part(i)['charging'] == true];
  final title = d.mock
      ? tr('模拟预览', 'Demo')
      : estimate?.remaining != null
      ? playbackDuration(estimate!.remaining!)
      : charging.every((v) => v)
      ? tr('耳机充电中', 'Charging earbuds')
      : estimate != null && !estimate.active.contains(true)
      ? tr('佩戴耳机后预估续航', 'Wear your earbuds to see an estimate')
      : tr('正在学习耗电规律', 'Learning battery usage');

  Widget ear(int i) {
    final level = d.part(i)['percent'];
    final minutes = estimate?.minutes[i];
    final rate = estimate?.rates[i];
    final detail = charging[i]
        ? tr('充电中', 'Charging')
        : minutes == null
        ? '—'
        : [
            playbackDuration(minutes),
            if (rate != null)
              (isEnglish
                  ? '~${rate.toStringAsFixed(1)}% per hour'
                  : '每小时约 ${rate.toStringAsFixed(1)}%'),
          ].join(' · ');
    return Wrap(
      alignment: WrapAlignment.spaceBetween,
      spacing: 8,
      children: [
        Text(
          '${i == 0 ? tr('左耳', 'Left') : tr('右耳', 'Right')} ${level == null ? '—' : '$level%'}',
          style: context.txt(14),
        ),
        FittedBox(
          fit: BoxFit.scaleDown,
          child: Text(detail, style: context.txt(14, color: context.faint)),
        ),
      ],
    );
  }

  return Panel([
    Text(
      estimate?.remaining == null
          ? (isEnglish
                ? '${d.displayModel} · Battery estimate (experimental)'
                : '${d.displayModel} · 续航预测（实验性）')
          : (isEnglish
                ? '${estimate!.subject} · Playback estimate (experimental)'
                : '${estimate!.subject}预计可播放（实验性）'),
      style: context.txt(14, color: context.faint),
    ),
    const SizedBox(height: 4),
    Align(
      alignment: Alignment.centerLeft,
      child: FittedBox(
        fit: BoxFit.scaleDown,
        child: Text(
          title,
          style: context.txt(
            estimate?.remaining == null ? 21 : 28,
            weight: FontWeight.w700,
          ),
        ),
      ),
    ),
    if (!d.mock &&
        estimate?.remaining == null &&
        estimate?.active.contains(true) == true) ...[
      const SizedBox(height: 8),
      Text(
        tr(
          '连续播放并记录多次电量下降后显示预估。',
          'Estimates appear after several battery drops during continuous playback.',
        ),
        style: context.txt(14, color: context.faint),
      ),
    ],
    if (!d.mock) ...[
      const SizedBox(height: 14),
      ear(0),
      const SizedBox(height: 8),
      ear(1),
    ],
  ], inset: 18);
}

List<Widget> _usage(BuildContext context, List<PowerSample> samples) {
  final totals = <String, int>{};
  for (var i = 1; i < samples.length; i++) {
    final a = samples[i - 1];
    final b = samples[i];
    final elapsed = b.elapsed - a.elapsed;
    if (!_continuous(a, b) || elapsed == 0) continue;
    final kind = switch (a.mode) {
      'anc' || 'normal' => tr('播放', 'Playback'),
      'idle' => tr('佩戴待机', 'Idle while worn'),
      'call' => tr('通话', 'Calls'),
      _ => null,
    };
    if (kind == null || !a.active.contains(true)) continue;
    totals[kind] = (totals[kind] ?? 0) + elapsed;
  }
  if (totals.isEmpty) return const [];
  return [
    SectionHeader(tr('使用时长', 'Usage')),
    Panel([
      for (final kind in [
        tr('播放', 'Playback'),
        tr('佩戴待机', 'Idle while worn'),
        tr('通话', 'Calls'),
      ])
        if (totals[kind] case final ms?)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 5),
            child: Wrap(
              alignment: WrapAlignment.spaceBetween,
              spacing: 10,
              children: [
                Text(kind, style: context.txt(15)),
                Text(
                  ms < _minute
                      ? tr('不足 1 分钟', 'Less than a minute')
                      : playbackDuration(ms ~/ _minute),
                  style: context.txt(15, weight: FontWeight.w600),
                ),
              ],
            ),
          ),
    ], inset: 16),
    hint(
      context,
      tr(
        '统计至最近一次记录，仅计入可确认的佩戴时段。',
        'Includes confirmed wear time up to the last reading.',
      ),
    ),
  ];
}

String _time(int time, {bool day = false, bool dateOnly = false}) {
  final d = DateTime.fromMillisecondsSinceEpoch(time);
  final date = '${d.month}/${d.day}';
  if (dateOnly) return date;
  final clock =
      '${d.hour.toString().padLeft(2, '0')}:${d.minute.toString().padLeft(2, '0')}';
  return day ? '$date $clock' : clock;
}

class _PowerChart extends StatefulWidget {
  const _PowerChart({
    super.key,
    required this.samples,
    required this.start,
    required this.end,
    required this.estimate,
    required this.showBox,
    required this.onBox,
  });

  final List<PowerSample> samples;
  final int start;
  final int end;
  final EnduranceEstimate? estimate;
  final bool showBox;
  final VoidCallback? onBox;

  @override
  State<_PowerChart> createState() => _PowerChartState();
}

class _PowerChartState extends State<_PowerChart> {
  int? _cursor;

  @override
  Widget build(BuildContext context) {
    final sides = [0, 1, if (widget.showBox) 2];
    final readings = widget.samples
        .where((s) => sides.any((i) => s.fresh[i]))
        .toList();
    final latest = readings.last;
    final current = _cursor == null
        ? latest
        : readings[_cursor!.clamp(0, readings.length - 1)];
    final colors = context.dark
        ? const [Color(0xff83b7ff), Color(0xffffb173), Color(0xff6edcb9)]
        : const [Color(0xff2964cc), Color(0xffb75413), Color(0xff128062)];
    final labels = [tr('左耳', 'Left'), tr('右耳', 'Right'), tr('充电盒', 'Case')];
    final start = math.min(widget.start, widget.end - 5 * _minute);
    final remaining = widget.estimate?.remaining;
    // Keep the history legible even when the estimate spans several hours.
    final prediction =
        remaining != null &&
            widget.samples.last.active.contains(true) &&
            widget.end - latest.time < _gap
        ? math.min(
            remaining * _minute,
            math.max(15 * _minute, (widget.end - start) ~/ 2),
          )
        : 0;
    final end = widget.end + prediction;
    final dateOnly = end - start > 24 * 60 * _minute;
    final caption = switch (current.mode) {
      'normal' => tr('播放', 'Playback'),
      'anc' => tr('降噪 / 通透', 'ANC / Transparency'),
      'idle' => tr('佩戴待机', 'Idle while worn'),
      'call' => tr('通话', 'Calls'),
      _ => null,
    };
    final axis = context.txt(12, color: context.faint);
    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          crossAxisAlignment: WrapCrossAlignment.center,
          children: [
            Text(
              [
                _time(
                  current.time,
                  day:
                      end - start >= 24 * 60 * _minute ||
                      !DateUtils.isSameDay(
                        DateTime.fromMillisecondsSinceEpoch(current.time),
                        DateTime.now(),
                      ),
                ),
                ?caption,
              ].join(' · '),
              style: context.txt(14, color: context.faint),
            ),
            if (widget.onBox != null)
              PrismPill(
                label: tr('充电盒', 'Case'),
                selected: widget.showBox,
                onTap: widget.onBox,
              ),
          ],
        ),
        const SizedBox(height: 10),
        Wrap(
          spacing: 16,
          runSpacing: 8,
          children: [
            for (final i in sides)
              Row(
                mainAxisSize: MainAxisSize.min,
                children: [
                  Icon(Icons.circle, color: colors[i], size: 10),
                  const SizedBox(width: 5),
                  Text(
                    '${labels[i]} ${current.fresh[i] ? '${current.levels[i]}%' : '—'}',
                    style: context.txt(14, weight: FontWeight.w600),
                  ),
                  if (current.fresh[i] && current.charging[i])
                    Icon(
                      Icons.bolt_rounded,
                      size: 16,
                      color: colors[i],
                      semanticLabel: tr('充电中', 'Charging'),
                    ),
                ],
              ),
          ],
        ),
        const SizedBox(height: 18),
        Row(
          children: [
            SizedBox(
              height: 170,
              child: Column(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                crossAxisAlignment: CrossAxisAlignment.end,
                children: [
                  for (final label in ['100%', '50%', '0%'])
                    Text(label, style: axis),
                ],
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: LayoutBuilder(
                builder: (context, box) {
                  void select(double dx) {
                    final t = start + dx / box.maxWidth * (end - start);
                    var index = 0, hi = readings.length - 1;
                    while (index < hi) {
                      final mid = (index + hi) ~/ 2;
                      if (t <
                          (readings[mid].time + readings[mid + 1].time) / 2) {
                        hi = mid;
                      } else {
                        index = mid + 1;
                      }
                    }
                    if (index != _cursor) setState(() => _cursor = index);
                  }

                  return GestureDetector(
                    key: const ValueKey('powerPlot'),
                    behavior: HitTestBehavior.opaque,
                    onTapUp: (e) => select(e.localPosition.dx),
                    onHorizontalDragUpdate: (e) => select(e.localPosition.dx),
                    onHorizontalDragEnd: (_) => setState(() => _cursor = null),
                    onHorizontalDragCancel: () =>
                        setState(() => _cursor = null),
                    child: CustomPaint(
                      size: Size(box.maxWidth, 150),
                      painter: _PowerPlot(
                        widget.samples,
                        sides,
                        colors,
                        context.hair,
                        start,
                        end,
                        current,
                        prediction > 0 ? widget.estimate : null,
                      ),
                    ),
                  );
                },
              ),
            ),
          ],
        ),
        Wrap(
          alignment: WrapAlignment.spaceBetween,
          spacing: 6,
          children: [
            Text(_time(start, dateOnly: dateOnly), style: axis),
            if (prediction > 0)
              Text(tr('虚线为预估', 'Forecast in dashes'), style: axis)
            else if (end - start == 24 * 60 * _minute)
              Text(tr('过去 24 小时', 'Last 24 hours'), style: axis),
            Text(_time(end, dateOnly: dateOnly), style: axis),
          ],
        ),
        if (widget.samples.any((s) => s.mode == 'end' && s.time < end))
          Padding(
            padding: const EdgeInsets.only(top: 10),
            child: Text(
              tr(
                '阴影表示连接断开，— 表示缺少读数',
                'Shaded areas show disconnections. A dash means no reading.',
              ),
              style: axis,
            ),
          ),
      ],
    );
  }
}

class _PowerPlot extends CustomPainter {
  const _PowerPlot(
    this.samples,
    this.sides,
    this.colors,
    this.grid,
    this.start,
    this.end,
    this.current,
    this.estimate,
  );

  final List<PowerSample> samples;
  final List<int> sides;
  final List<Color> colors;
  final Color grid;
  final int start;
  final int end;
  final PowerSample current;
  final EnduranceEstimate? estimate;

  @override
  void paint(Canvas canvas, Size size) {
    double x(int time) => (time - start) / (end - start) * size.width;
    double y(int level) => (1 - level / 100) * size.height;
    final guides = Paint()
      ..color = grid
      ..strokeWidth = 1;
    // Only shade confirmed disconnects. A missing level by itself is a gap.
    for (var i = 0; i < samples.length; i++) {
      if (samples[i].mode != 'end') continue;
      final until = i + 1 < samples.length ? samples[i + 1].time : end;
      canvas.drawRect(
        Rect.fromLTRB(x(samples[i].time), 0, x(until), size.height),
        Paint()..color = grid.withValues(alpha: .2),
      );
    }
    for (final level in [0, 25, 50, 75, 100]) {
      canvas.drawLine(
        Offset(0, y(level)),
        Offset(size.width, y(level)),
        guides,
      );
    }
    final marker = x(current.time);
    canvas.drawLine(
      Offset(marker, 0),
      Offset(marker, size.height),
      guides..strokeWidth = 2,
    );
    for (final i in sides) {
      final paint = Paint()
        ..color = colors[i]
        ..strokeCap = StrokeCap.round
        ..strokeWidth = i == 0 ? 3.5 : 2;
      final path = Path();
      PowerSample? previous;
      for (final sample in samples) {
        final level = sample.levels[i];
        if (level == null || sample.mode == 'end') {
          previous = null;
          continue;
        }
        if (!sample.fresh[i]) continue;
        final point = Offset(x(sample.time), y(level));
        if (previous != null &&
            _continuous(previous, sample) &&
            sample.time - previous.time <= _gap &&
            previous.charging[i] == sample.charging[i]) {
          path.lineTo(point.dx, y(previous.levels[i]!));
          path.lineTo(point.dx, point.dy);
        } else {
          canvas.drawCircle(point, 2.5, paint);
          path.moveTo(point.dx, point.dy);
        }
        previous = sample;
      }
      canvas.drawPath(path, paint..style = PaintingStyle.stroke);
      final minutes = i == 2 ? null : estimate?.minutes[i];
      if (previous != null &&
          minutes != null &&
          minutes > 0 &&
          _continuous(previous, samples.last) &&
          !previous.charging[i]) {
        final a = Offset(x(previous.time), y(previous.levels[i]!));
        final fraction = math.min(
          1.0,
          (end - previous.time) / (minutes * _minute),
        );
        final b = Offset(
          math.min(size.width, x(previous.time + minutes * _minute)),
          a.dy + (size.height - a.dy) * fraction,
        );
        final length = (b - a).distance;
        final unit = (b - a) / length;
        for (var t = 0.0; t < length; t += 9) {
          canvas.drawLine(
            a + unit * t,
            a + unit * math.min(length, t + 4),
            paint..strokeWidth = 2,
          );
        }
      }
      if (current.fresh[i]) {
        canvas.drawCircle(
          Offset(marker, y(current.levels[i]!)),
          i == 0 ? 5 : 3.5,
          paint..style = PaintingStyle.fill,
        );
      }
    }
  }

  @override
  bool shouldRepaint(_PowerPlot oldDelegate) => true;
}
