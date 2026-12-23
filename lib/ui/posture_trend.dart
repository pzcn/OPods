import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

import '../i18n.dart';
import '../posture.dart';
import 'shared.dart';

class PostureTrend extends StatefulWidget {
  const PostureTrend({
    super.key,
    required this.buckets,
    required this.now,
    required this.weekly,
    required this.emptyMessage,
  });

  final List<PostureBucket> buckets;
  final DateTime now;
  final bool weekly;
  final String emptyMessage;

  @override
  State<PostureTrend> createState() => _PostureTrendState();
}

class _PostureTrendState extends State<PostureTrend> {
  int? _selected;

  @override
  void didUpdateWidget(PostureTrend oldWidget) {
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
    final slots = postureIntervals(
      widget.buckets,
      widget.now,
      weekly: widget.weekly,
    );
    final peak = slots.fold(0, (m, s) => math.max(m, s.monitoredSecs));
    if (peak == 0) {
      return Panel([
        Icon(Icons.insights_rounded, size: 36, color: context.colors.primary),
        const SizedBox(height: 10),
        Text(
          tr('这段时间暂无姿态记录', 'No posture records for this period'),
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

    int sum(int Function(PostureSummary) get) =>
        slots.fold(0, (total, s) => total + get(s));
    final selected = _selected;
    final summary = selected == null
        ? PostureSummary(
            normalSecs: sum((s) => s.normalSecs),
            mildSecs: sum((s) => s.mildSecs),
            badSecs: sum((s) => s.badSecs),
            unknownSecs: sum((s) => s.unknownSecs),
          )
        : slots[selected];
    final colors = context.dark
        ? const [Color(0xff4ed3b3), Color(0xffffc36c), Color(0xffff897a)]
        : const [Color(0xff12a58a), Color(0xfff5ae43), Color(0xffed7061)];
    final duration = formatPostureDuration(summary.monitoredSecs);
    final down = formatPostureDuration(summary.headDownSecs);
    final title = selected == null
        ? tr('监测 $duration', 'Tracked $duration')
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
              tr('低头 $down', 'Head down $down'),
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
      const SizedBox(height: 16),
      _Breakdown(summary, colors),
      const SizedBox(height: 20),
      Divider(color: context.hair, height: 1),
      const SizedBox(height: 14),
      _chart(context, slots, colors, peak),
    ], inset: 18);
  }

  Widget _chart(
    BuildContext context,
    List<PostureSummary> slots,
    List<Color> colors,
    int peak,
  ) {
    final weekly = widget.weekly;
    final units = weekly ? 3600 : 60;
    final tick = weekly
        ? (peak / (2 * units)).ceil()
        : math.max(30, (peak / (2 * units)).ceil());
    final maxSeconds = 2 * tick * units;
    final unit = weekly ? tr('时', 'h') : tr('分', 'm');
    final style = context.txt(11, color: context.faint);
    return LayoutBuilder(
      builder: (context, constraints) {
        final scale = MediaQuery.textScalerOf(context).scale(11);
        final axisWidth = scale * 3.1;
        final width = constraints.maxWidth - axisWidth;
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
              child: Stack(
                children: [
                  for (var n = 0; n <= 2; n++)
                    Positioned(
                      left: 0,
                      right: 0,
                      top: (2 - n) * height / 2,
                      child: Row(
                        children: [
                          Expanded(
                            child: Divider(height: 1, color: context.hair),
                          ),
                          SizedBox(
                            width: axisWidth,
                            height: scale * 1.6,
                            child: FittedBox(
                              fit: BoxFit.scaleDown,
                              alignment: Alignment.centerRight,
                              child: Text(
                                n == 0 ? '0' : '${n * tick}$unit',
                                style: style,
                              ),
                            ),
                          ),
                        ],
                      ),
                    ),
                  Positioned(
                    left: 0,
                    width: width,
                    top: scale * .8,
                    height: height,
                    child: GestureDetector(
                      key: const ValueKey('postureTimeline'),
                      behavior: HitTestBehavior.opaque,
                      excludeFromSemantics: true,
                      onTapUp: (d) {
                        final i = index(d.localPosition);
                        select(i == _selected ? null : i);
                      },
                      onHorizontalDragStart: (d) =>
                          select(index(d.localPosition)),
                      onHorizontalDragUpdate: (d) =>
                          select(index(d.localPosition)),
                      child: Row(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          for (final (i, s) in slots.indexed)
                            Expanded(
                              child: Semantics(
                                button: true,
                                selected: i == _selected,
                                label: _label(i),
                                value: formatPostureDuration(s.monitoredSecs),
                                onTap: () => select(i == _selected ? null : i),
                                child: ColoredBox(
                                  color: _selected == i
                                      ? context.colors.primary.withValues(
                                          alpha: .1,
                                        )
                                      : Colors.transparent,
                                  child: Align(
                                    alignment: Alignment.bottomCenter,
                                    child: ClipRRect(
                                      borderRadius: const BorderRadius.vertical(
                                        top: Radius.circular(4),
                                      ),
                                      child: SizedBox(
                                        width: math.min(22.0, slotWidth * .66),
                                        child: Column(
                                          mainAxisSize: MainAxisSize.min,
                                          children: [
                                            for (final (j, secs) in _values(
                                              s,
                                            ).indexed.toList().reversed)
                                              if (secs > 0)
                                                Container(
                                                  height:
                                                      height *
                                                      secs /
                                                      maxSeconds,
                                                  color:
                                                      _selected == null ||
                                                          i == _selected
                                                      ? colors[j]
                                                      : colors[j].withValues(
                                                          alpha: .33,
                                                        ),
                                                ),
                                          ],
                                        ),
                                      ),
                                    ),
                                  ),
                                ),
                              ),
                            ),
                        ],
                      ),
                    ),
                  ),
                ],
              ),
            ),
            Padding(
              padding: EdgeInsets.only(right: axisWidth),
              child: Row(
                mainAxisAlignment: MainAxisAlignment.spaceBetween,
                children: [
                  if (weekly)
                    for (var i = 0; i < 7; i++)
                      Expanded(
                        child: slotWidth < scale * 3.4 && i.isOdd
                            ? const SizedBox.shrink()
                            : FittedBox(
                                fit: BoxFit.scaleDown,
                                child: Text(_label(i), style: style),
                              ),
                      )
                  else
                    for (final label in const ['00', '06', '12', '18', '24'])
                      Text(label, style: style),
                ],
              ),
            ),
          ],
        );
      },
    );
  }
}

List<int> _values(PostureSummary s) => [s.normalSecs, s.mildSecs, s.badSecs];

class _Breakdown extends StatelessWidget {
  const _Breakdown(this.summary, this.colors);

  final PostureSummary summary;
  final List<Color> colors;

  @override
  Widget build(BuildContext context) {
    final values = _values(summary);
    final labels = [
      tr('正常姿态', 'Upright'),
      tr('轻度低头', 'Mild tilt'),
      tr('重度低头', 'Deep tilt'),
    ];
    final empty = summary.monitoredSecs == 0;
    final ratio = empty ? '—' : '${(summary.headDownRatio * 100).round()}%';
    final ring = SizedBox.square(
      dimension: 116,
      child: CustomPaint(
        painter: _RatioRing(values, colors, context.hair),
        child: Padding(
          padding: const EdgeInsets.all(22),
          child: FittedBox(
            fit: BoxFit.scaleDown,
            child: Column(
              mainAxisSize: MainAxisSize.min,
              children: [
                Text(ratio, style: context.txt(28, weight: FontWeight.w700)),
                Text(
                  tr('低头占比', 'Head down'),
                  style: context.txt(12, color: context.faint),
                ),
              ],
            ),
          ),
        ),
      ),
    );
    final legend = Column(
      children: [
        for (final (i, label) in labels.indexed)
          Padding(
            padding: const EdgeInsets.symmetric(vertical: 6),
            child: Row(
              children: [
                DecoratedBox(
                  decoration: BoxDecoration(
                    color: colors[i],
                    shape: BoxShape.circle,
                  ),
                  child: const SizedBox.square(dimension: 9),
                ),
                const SizedBox(width: 7),
                Text(label, style: context.txt(13, color: context.faint)),
                const SizedBox(width: 6),
                Expanded(
                  child: FittedBox(
                    fit: BoxFit.scaleDown,
                    alignment: Alignment.centerRight,
                    child: Text(
                      empty ? '—' : formatPostureDuration(values[i]),
                      style: context.txt(14, weight: FontWeight.w600),
                    ),
                  ),
                ),
              ],
            ),
          ),
      ],
    );
    return LayoutBuilder(
      builder: (context, constraints) {
        if (constraints.maxWidth <
            132 + MediaQuery.textScalerOf(context).scale(165)) {
          return Column(children: [ring, const SizedBox(height: 10), legend]);
        }
        return Row(
          children: [
            ring,
            const SizedBox(width: 20),
            Expanded(child: legend),
          ],
        );
      },
    );
  }
}

class _RatioRing extends CustomPainter {
  const _RatioRing(this.values, this.colors, this.track);
  final List<int> values;
  final List<Color> colors;
  final Color track;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint()
      ..style = PaintingStyle.stroke
      ..strokeWidth = 11;
    final rect = (Offset.zero & size).deflate(6);
    final total = values.reduce((a, b) => a + b);
    if (total == 0) {
      canvas.drawOval(rect, paint..color = track);
      return;
    }
    var start = -math.pi / 2;
    for (final (i, value) in values.indexed) {
      if (value == 0) continue;
      final arc = value * 2 * math.pi / total;
      final gap = value == total ? 0.0 : math.min(.045, arc / 4);
      canvas.drawArc(
        rect,
        start + gap / 2,
        arc - gap,
        false,
        paint..color = colors[i],
      );
      start += arc;
    }
  }

  @override
  bool shouldRepaint(_RatioRing old) =>
      old.track != track ||
      old.colors != colors ||
      values.indexed.any((v) => v.$2 != old.values[v.$1]);
}
