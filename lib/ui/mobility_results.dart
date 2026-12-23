import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

import '../i18n.dart';
import '../posture.dart';
import 'shared.dart';

/// Opposing motions sit on opposite ends of the same diameter.
const _axes = [2, 4, 6, 1, 3, 5];

double? _angle(MobilityRecord? record, int step) {
  final value = record?.angleForStep(step);
  return value != null && value >= 0 && value <= 180 ? value : null;
}

String _degrees(double? angle, {bool signed = false}) {
  if (angle == null) return '—';
  final value = (angle * 10).round() / 10;
  return '${signed && value > 0 ? '+' : ''}${value.toStringAsFixed(1)}°';
}

class MobilityResults extends StatelessWidget {
  const MobilityResults({
    super.key,
    required this.record,
    this.previous,
    this.saved = false,
  });

  final MobilityRecord record;
  final MobilityRecord? previous;
  final bool saved;

  @override
  Widget build(BuildContext context) {
    final primary = context.colors.primary;
    final secondary = context.faint;
    final prior = previous;
    final limit =
        _axes.any(
          (step) =>
              (_angle(record, step) ?? 0) > 90 ||
              (_angle(prior, step) ?? 0) > 90,
        )
        ? 180
        : 90;
    final current = saved ? tr('该次', 'Selected') : tr('本次', 'Current');
    final last = tr('上次', 'Previous');

    Widget legend(String label, MobilityRecord entry, bool filled) {
      final time = DateTime.fromMillisecondsSinceEpoch(entry.time);
      final date = MaterialLocalizations.of(context).formatShortDate(time);
      final clock = TimeOfDay.fromDateTime(time)
          .format(context)
          .replaceAll(' ', '\u00a0');
      final color = filled ? primary : secondary;
      return Text.rich(
        TextSpan(
          children: [
            WidgetSpan(
              alignment: PlaceholderAlignment.middle,
              child: Icon(
                filled ? Icons.circle : Icons.circle_outlined,
                color: color,
                size: 11,
              ),
            ),
            TextSpan(text: '  $label  $date  $clock'),
          ],
        ),
        style: context.txt(12, color: color),
      );
    }

    return Panel([
      Text(
        tr('活动度峰值', 'Peak angles'),
        style: context.txt(17, weight: FontWeight.w700),
      ),
      const SizedBox(height: 8),
      Wrap(
        spacing: 16,
        runSpacing: 4,
        children: [
          legend(current, record, true),
          if (prior != null) legend(last, prior, false),
        ],
      ),
      const SizedBox(height: 16),
      _radar(context, limit, primary, secondary),
      const SizedBox(height: 6),
      Text(
        tr(
          '从中心向外  0° · ${limit ~/ 3}° · ${limit * 2 ~/ 3}° · $limit°',
          'Scale  0° · ${limit ~/ 3}° · ${limit * 2 ~/ 3}° · $limit°',
        ),
        textAlign: TextAlign.center,
        style: context.txt(12, color: secondary),
      ),
      const SizedBox(height: 12),
      _table(context, current, last),
      if (_axes.any(
        (step) =>
            _angle(record, step) == null ||
            (prior != null && _angle(prior, step) == null),
      )) ...[
        const SizedBox(height: 8),
        Text(
          tr('— 表示未测或缺少可对比的角度', '— Missing angle or comparison'),
          style: context.txt(12, color: secondary),
        ),
      ],
    ], inset: 16);
  }

  Widget _radar(
    BuildContext context,
    int limit,
    Color primary,
    Color secondary,
  ) {
    Widget label(int axis) => FittedBox(
      fit: BoxFit.scaleDown,
      child: Text(
        mobilityDirectionFor(_axes[axis])!.label,
        style: context.txt(13),
      ),
    );
    Widget side(int upper, int lower) => Expanded(
      flex: 2,
      child: Column(
        children: [
          Expanded(child: Center(child: label(upper))),
          Expanded(child: Center(child: label(lower))),
        ],
      ),
    );
    return ExcludeSemantics(
      child: Center(
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 390),
          child: Column(
            children: [
              label(0),
              AspectRatio(
                aspectRatio: 10 / 6,
                child: Row(
                  children: [
                    side(5, 4),
                    Expanded(
                      flex: 6,
                      child: CustomPaint(
                        painter: _RadarPainter(
                          record,
                          previous,
                          limit,
                          primary,
                          secondary,
                          context.hair,
                          context.card,
                        ),
                        child: const SizedBox.expand(),
                      ),
                    ),
                    side(1, 2),
                  ],
                ),
              ),
              label(3),
            ],
          ),
        ),
      ),
    );
  }

  Widget _table(BuildContext context, String current, String last) {
    final prior = previous;
    Widget cell(String text, {bool label = false, bool highlight = false}) =>
        Padding(
          padding: EdgeInsets.fromLTRB(label ? 0 : 7, 6, 0, 6),
          child: FittedBox(
            fit: BoxFit.scaleDown,
            alignment: label ? Alignment.centerLeft : Alignment.centerRight,
            child: Text(
              text,
              style: context.txt(
                14,
                color: highlight
                    ? context.colors.primary
                    : label
                    ? null
                    : context.faint,
                weight: highlight ? FontWeight.w700 : FontWeight.w500,
              ),
            ),
          ),
        );
    TableRow row(String name, double? value, double? old) => TableRow(
      children: [
        cell(name, label: true),
        cell(_degrees(value), highlight: true),
        if (prior != null) ...[
          cell(_degrees(old)),
          cell(
            _degrees(
              value == null || old == null ? null : value - old,
              signed: true,
            ),
          ),
        ],
      ],
    );
    double? gap(MobilityRecord? entry, int a, int b) {
      final x = _angle(entry, a), y = _angle(entry, b);
      return x == null || y == null ? null : (x - y).abs();
    }

    return Table(
      columnWidths: const {0: FlexColumnWidth(1.35)},
      defaultVerticalAlignment: TableCellVerticalAlignment.middle,
      children: [
        TableRow(
          children: [
            cell(tr('方向', 'Motion'), label: true),
            cell(current, highlight: true),
            if (prior != null) ...[cell(last), cell(tr('变化', 'Change'))],
          ],
        ),
        for (final d in mobilityDirections)
          row(d.label, _angle(record, d.step), _angle(prior, d.step)),
        TableRow(
          children: [
            for (var i = 0; i < (prior == null ? 2 : 4); i++)
              Divider(color: context.hair, height: 16),
          ],
        ),
        for (final (name, a, b) in [
          (tr('屈伸差', 'Flex/ext gap'), 2, 1),
          (tr('侧屈差', 'Tilt gap'), 3, 4),
          (tr('旋转差', 'Turn gap'), 5, 6),
        ])
          row(name, gap(record, a, b), gap(prior, a, b)),
      ],
    );
  }
}

class _RadarPainter extends CustomPainter {
  const _RadarPainter(
    this.record,
    this.previous,
    this.limit,
    this.primary,
    this.secondary,
    this.grid,
    this.background,
  );

  final MobilityRecord record;
  final MobilityRecord? previous;
  final int limit;
  final Color primary, secondary, grid, background;

  @override
  void paint(Canvas canvas, Size size) {
    final center = size.center(Offset.zero);
    final radius = size.shortestSide / 2 - 6;
    if (radius <= 0) return;
    final rays = [
      for (var i = 0; i < 6; i++)
        Offset.fromDirection(-math.pi / 2 + i * math.pi / 3, radius),
    ];
    final line = Paint()
      ..color = grid
      ..strokeWidth = 1
      ..style = PaintingStyle.stroke;
    for (final ray in rays) {
      canvas.drawLine(center, center + ray, line);
    }
    for (var ring = 1; ring <= 3; ring++) {
      canvas.drawPath(
        Path()..addPolygon([
          for (final ray in rays) center + ray * (ring / 3),
        ], true),
        line,
      );
    }
    void draw(MobilityRecord entry, Color color, bool current) {
      final points = [
        for (final (i, step) in _axes.indexed)
          if (_angle(entry, step) case final angle?)
            center + rays[i] * (angle / limit)
          else
            null,
      ];
      // Only a complete set encloses an area. Missing axes also break the line.
      if (current && !points.contains(null)) {
        canvas.drawPath(
          Path()..addPolygon(points.cast<Offset>(), true),
          Paint()..color = color.withValues(alpha: .15),
        );
      }
      line
        ..color = color
        ..strokeWidth = current ? 2.4 : 1.5;
      for (final (i, point) in points.indexed) {
        final next = points[(i + 1) % points.length];
        if (point != null && next != null) canvas.drawLine(point, next, line);
      }
      final dot = Paint()..color = color;
      for (final point in points.whereType<Offset>()) {
        canvas.drawCircle(point, current ? 3.5 : 5.2, dot);
        if (!current) {
          canvas.drawCircle(point, 3.6, Paint()..color = background);
        }
      }
    }

    if (previous case final prior?) draw(prior, secondary, false);
    draw(record, primary, true);
  }

  @override
  bool shouldRepaint(_RadarPainter old) =>
      record != old.record ||
      previous != old.previous ||
      limit != old.limit ||
      primary != old.primary ||
      secondary != old.secondary ||
      grid != old.grid ||
      background != old.background;
}
