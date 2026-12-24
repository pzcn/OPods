import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/services.dart' show HapticFeedback;
import 'package:material_ui/material_ui.dart';

import '../device.dart';
import '../golden.dart';
import '../i18n.dart';
import 'kit/ui.dart';
import 'shared.dart';

Color _goldAccent(BuildContext context) =>
    context.dark ? const Color(0xFFE6B44C) : const Color(0xFFC48212);

Color _pillFill(BuildContext context) =>
    context.colors.surfaceContainerHighest.withValues(alpha: 0.65);

Color _dividerLine(BuildContext context) =>
    context.colors.outlineVariant.withValues(alpha: 0.72);

void _toast(BuildContext context, String text) {
  ScaffoldMessenger.maybeOf(context)
    ?..hideCurrentSnackBar()
    ..showSnackBar(
      SnackBar(
        content: Text(text),
        behavior: SnackBarBehavior.floating,
        duration: const Duration(seconds: 2),
      ),
    );
}

Future<void> openGoldenSound(BuildContext context, Devices d) =>
    Navigator.of(context)
        .push(MaterialPageRoute<void>(builder: (_) => GoldenSoundPage(d: d)));

enum GoldenIllustrationMode { hero, prepare, scan, tone }

/// Animated minimalist vector illustration matching OPods's 320 × 194 canvas.
class GoldenIllustration extends StatefulWidget {
  const GoldenIllustration({
    super.key,
    required this.mode,
    this.active = true,
    this.leftWorn = true,
    this.rightWorn = true,
    this.activeSide = 1,
    this.bandIndex = 2,
    this.loudness = 0.4,
    this.height = 178,
  });

  final GoldenIllustrationMode mode;
  final bool active;
  final bool leftWorn;
  final bool rightWorn;
  final int activeSide; // 1 = left, 2 = right
  final int bandIndex; // 0..5
  final double loudness; // 0..1
  final double height;

  @override
  State<GoldenIllustration> createState() => _GoldenIllustrationState();
}

class _GoldenIllustrationState extends State<GoldenIllustration>
    with SingleTickerProviderStateMixin {
  late final AnimationController _controller = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 3600),
  )..repeat();

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final primary = context.colors.primary;
    final gold = _goldAccent(context);
    final dark = context.dark;
    return SizedBox(
      height: widget.height,
      width: double.infinity,
      child: AnimatedBuilder(
        animation: _controller,
        builder: (_, _) => CustomPaint(
          painter: _GoldenIllustrationPainter(
            mode: widget.mode,
            phase: _controller.value,
            active: widget.active,
            leftWorn: widget.leftWorn,
            rightWorn: widget.rightWorn,
            activeSide: widget.activeSide,
            bandIndex: widget.bandIndex,
            loudness: widget.loudness,
            primary: primary,
            gold: gold,
            dark: dark,
          ),
        ),
      ),
    );
  }
}

class _GoldenIllustrationPainter extends CustomPainter {
  const _GoldenIllustrationPainter({
    required this.mode,
    required this.phase,
    required this.active,
    required this.leftWorn,
    required this.rightWorn,
    required this.activeSide,
    required this.bandIndex,
    required this.loudness,
    required this.primary,
    required this.gold,
    required this.dark,
  });

  final GoldenIllustrationMode mode;
  final double phase;
  final bool active;
  final bool leftWorn;
  final bool rightWorn;
  final int activeSide;
  final int bandIndex;
  final double loudness;
  final Color primary;
  final Color gold;
  final bool dark;

  Color get ink => dark ? const Color(0xffc7dcda) : const Color(0xff36535a);
  double get cycle => phase * math.pi * 2;

  Paint _line(Color color, [double width = 3]) => Paint()
    ..color = color
    ..style = PaintingStyle.stroke
    ..strokeCap = StrokeCap.round
    ..strokeJoin = StrokeJoin.round
    ..strokeWidth = width;

  @override
  void paint(Canvas c, Size size) {
    c.save();
    c.translate(size.width / 2, size.height / 2);
    c.scale(math.min(size.width / 320, size.height / 194));
    switch (mode) {
      case GoldenIllustrationMode.hero:
        _paintHero(c);
      case GoldenIllustrationMode.prepare:
        _paintPrepare(c);
      case GoldenIllustrationMode.scan:
        _paintScan(c);
      case GoldenIllustrationMode.tone:
        _paintTone(c);
    }
    c.restore();
  }

  void _bud(
    Canvas c,
    Offset at,
    double side, {
    required Color color,
    double scale = 1,
    double tilt = 0,
    bool outlineOnly = false,
  }) {
    c.save();
    c.translate(at.dx, at.dy);
    c.scale(side * scale, scale);
    c.rotate(tilt);
    final bud = Path()
      ..moveTo(-4, 7)
      ..cubicTo(-15, 4, -14, -9, -4, -10)
      ..lineTo(1, -10)
      ..quadraticBezierTo(9, -10, 9, -2)
      ..lineTo(9, 15)
      ..arcToPoint(const Offset(1, 15), radius: const Radius.circular(4))
      ..lineTo(1, 7)
      ..close();
    if (outlineOnly) {
      c.drawPath(bud, Paint()..color = color.withValues(alpha: 0.14));
      c.drawPath(bud, _line(color.withValues(alpha: 0.65), 2.1));
    } else {
      c.drawPath(bud, Paint()..color = color);
    }
    c.restore();
  }

  void _head(Canvas c) {
    final face = Path()
      ..moveTo(0, -59)
      ..cubicTo(33, -59, 51, -37, 47, 0)
      ..cubicTo(44, 30, 22, 59, 0, 59)
      ..cubicTo(-22, 59, -44, 30, -47, 0)
      ..cubicTo(-51, -37, -33, -59, 0, -59)
      ..close();
    c.drawPath(face, Paint()..color = ink.withValues(alpha: 0.055));
    c.drawPath(face, _line(ink, 3.4));
  }

  void _paintHero(Canvas c) {
    // Soft ambient acoustic halo behind center waveform.
    final pulse = 0.5 + 0.5 * math.sin(cycle);
    for (var i = 0; i < 3; i++) {
      final t = (phase + i / 3) % 1;
      final r = 34 + t * 52;
      final a = math.sin(t * math.pi) * 0.22;
      c.drawCircle(Offset.zero, r, _line(gold.withValues(alpha: a), 2.2));
    }
    // Dual harmonic sine ribbons linking the two earbuds.
    for (var layer = 0; layer < 2; layer++) {
      final color = layer == 0 ? primary : gold;
      final freq = layer == 0 ? 2.4 : 3.6;
      final amp = (layer == 0 ? 18.0 : 12.0) * (0.86 + 0.14 * pulse);
      final shift = layer == 0 ? cycle * 2 : -cycle * 2 + 1.2;
      final path = Path();
      for (var i = 0; i <= 48; i++) {
        final u = i / 48;
        final x = -66 + u * 132;
        final env = math.sin(u * math.pi);
        final y = math.sin(u * math.pi * freq + shift) * amp * env;
        if (i == 0) {
          path.moveTo(x, y);
        } else {
          path.lineTo(x, y);
        }
      }
      c.drawPath(path, _line(color.withValues(alpha: 0.78), 3.0));
    }
    // Floating left & right earbuds.
    final lift = math.sin(cycle) * 3.5;
    _bud(
      c,
      Offset(-98, -4 + lift),
      -1,
      color: primary,
      scale: 2.05,
      tilt: -0.18,
    );
    _bud(c, Offset(98, -4 - lift), 1, color: gold, scale: 2.05, tilt: -0.18);
  }

  void _paintPrepare(Canvas c) {
    _head(c);
    final travel = 0.5 - 0.5 * math.cos(cycle);
    final seat = Curves.easeInOut.transform((travel * 1.25).clamp(0.0, 1.0));
    for (final side in [-1.0, 1.0]) {
      final worn = side < 0 ? leftWorn : rightWorn;
      final color = side < 0 ? primary : gold;
      final targetX = worn ? 50.0 : (96.0 - 40.0 * seat);
      c.save();
      c.scale(side, 1);
      if (worn) {
        final ring = (phase * 2) % 1;
        c.drawCircle(
          const Offset(50, 0),
          15 + 18 * ring,
          _line(color.withValues(alpha: (1 - ring) * 0.45), 2.3),
        );
      }
      _bud(
        c,
        Offset(targetX, 0),
        1,
        color: color,
        scale: worn ? 1.08 : 1.25 - 0.17 * seat,
        tilt: worn ? 0.14 : -0.18 + 0.32 * seat,
        outlineOnly: !worn,
      );
      c.restore();
    }
  }

  void _paintScan(Canvas c) {
    _head(c);
    // Animated acoustic sweep curve inside the head outline.
    final sweep = Path();
    for (var i = 0; i <= 36; i++) {
      final u = i / 36;
      final x = -34 + u * 68;
      final env = math.sin(u * math.pi);
      final y =
          math.sin(u * math.pi * 4 - cycle * 3) * 14 * env +
          math.sin(u * math.pi * 7 + cycle * 2) * 5 * env;
      if (i == 0) {
        sweep.moveTo(x, y);
      } else {
        sweep.lineTo(x, y);
      }
    }
    c.drawPath(sweep, _line(gold.withValues(alpha: active ? 0.85 : 0.35), 2.6));

    for (final side in [-1.0, 1.0]) {
      final color = side < 0 ? primary : gold;
      c.save();
      c.scale(side, 1);
      // Outward + inward sonar arcs.
      for (var i = 0; i < 3; i++) {
        final t = (phase * (active ? 2.5 : 1.0) + i / 3) % 1;
        final alpha = math.sin(t * math.pi) * (active ? 0.82 : 0.25);
        c.drawArc(
          Rect.fromCircle(center: const Offset(50, 0), radius: 14 + 42 * t),
          -0.95,
          1.9,
          false,
          _line(color.withValues(alpha: alpha), 2.6),
        );
        c.drawArc(
          Rect.fromCircle(center: const Offset(48, 0), radius: 10 + 24 * t),
          math.pi - 0.85,
          1.7,
          false,
          _line(color.withValues(alpha: alpha * 0.85), 2.2),
        );
      }
      _bud(c, const Offset(50, 0), 1, color: color, scale: 1.08, tilt: 0.14);
      c.restore();
    }
  }

  void _paintTone(Canvas c) {
    _head(c);
    final isLeft = activeSide == 1;
    final activeColor = isLeft ? primary : gold;
    final freqSpeed = 1.6 + bandIndex * 0.55;
    final maxReach = 24.0 + loudness.clamp(0.0, 1.0) * 54.0;
    final arcCount = bandIndex >= 4 ? 4 : 3;

    for (final side in [-1.0, 1.0]) {
      final isSelected = (side < 0 && isLeft) || (side > 0 && !isLeft);
      final color = side < 0 ? primary : gold;
      c.save();
      c.scale(side, 1);
      if (isSelected) {
        // Soft focal halo on the active ear.
        final glow = 0.5 + 0.5 * math.sin(cycle * 2);
        c.drawCircle(
          const Offset(50, 0),
          19 + glow * 6,
          Paint()..color = activeColor.withValues(alpha: active ? 0.16 : 0.08),
        );
        if (active) {
          for (var i = 0; i < arcCount; i++) {
            final t = (phase * freqSpeed + i / arcCount) % 1;
            final r = 16 + maxReach * t;
            final alpha = math.sin(t * math.pi) * (0.35 + 0.6 * loudness);
            c.drawArc(
              Rect.fromCircle(center: const Offset(50, 0), radius: r),
              -1.05,
              2.1,
              false,
              _line(
                activeColor.withValues(alpha: alpha.clamp(0.0, 1.0)),
                2.2 + loudness * 1.4,
              ),
            );
          }
          // Subtle inner-ear wave pulse toward the center of the head.
          final innerPath = Path();
          final cycles = 2.0 + bandIndex * 0.8;
          final innerAmp = 4.0 + loudness * 9.0;
          for (var i = 0; i <= 24; i++) {
            final u = i / 24;
            final x = 44 - u * 40;
            final env = math.sin(u * math.pi);
            final y =
                math.sin(u * math.pi * cycles - cycle * freqSpeed * 1.5) *
                innerAmp *
                env;
            if (i == 0) {
              innerPath.moveTo(x, y);
            } else {
              innerPath.lineTo(x, y);
            }
          }
          c.drawPath(
            innerPath,
            _line(activeColor.withValues(alpha: 0.72), 2.3),
          );
        } else {
          // Calm idle ring when muted.
          c.drawCircle(
            const Offset(50, 0),
            24,
            _line(activeColor.withValues(alpha: 0.25), 2),
          );
        }
      }
      _bud(
        c,
        const Offset(50, 0),
        1,
        color: isSelected ? color : ink.withValues(alpha: 0.34),
        scale: isSelected ? 1.15 : 0.94,
        tilt: 0.14,
        outlineOnly: !isSelected,
      );
      c.restore();
    }
  }

  @override
  bool shouldRepaint(_GoldenIllustrationPainter old) =>
      mode != old.mode ||
      phase != old.phase ||
      active != old.active ||
      leftWorn != old.leftWorn ||
      rightWorn != old.rightWorn ||
      activeSide != old.activeSide ||
      bandIndex != old.bandIndex ||
      loudness != old.loudness ||
      primary != old.primary ||
      gold != old.gold ||
      dark != old.dark;
}

/// Interactive animated 6-axis hexagonal acoustic radar chart for L/R thresholds.
class GoldenRadarChart extends StatefulWidget {
  const GoldenRadarChart({
    super.key,
    required this.gains,
    this.bloomOnMount = false,
    this.showBandTable = true,
  });

  final List<List<int>> gains;
  final bool bloomOnMount;
  final bool showBandTable;

  @override
  State<GoldenRadarChart> createState() => _GoldenRadarChartState();
}

class _GoldenRadarChartState extends State<GoldenRadarChart>
    with SingleTickerProviderStateMixin {
  late final AnimationController _anim = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 560),
  );
  late List<List<double>> _from;
  late List<List<double>> _to;
  int _channelFilter = 0; // 0 = both, 1 = left, 2 = right

  @override
  void initState() {
    super.initState();
    _to = goldenRadarRadii(widget.gains);
    _from = widget.bloomOnMount
        ? [List.filled(6, 0.08), List.filled(6, 0.08)]
        : _to;
    if (widget.bloomOnMount) {
      _anim.forward();
    } else {
      _anim.value = 1;
    }
  }

  @override
  void didUpdateWidget(GoldenRadarChart oldWidget) {
    super.didUpdateWidget(oldWidget);
    final next = goldenRadarRadii(widget.gains);
    if (!_radiiEqual(_to, next)) {
      _from = _lerpedRadii(Curves.easeOutCubic.transform(_anim.value));
      _to = next;
      _anim
        ..value = 0
        ..forward();
    }
  }

  bool _radiiEqual(List<List<double>> a, List<List<double>> b) {
    for (var s = 0; s < 2; s++) {
      for (var i = 0; i < 6; i++) {
        if ((a[s][i] - b[s][i]).abs() > 0.0005) return false;
      }
    }
    return true;
  }

  List<List<double>> _lerpedRadii(double t) => [
    for (var s = 0; s < 2; s++)
      [for (var i = 0; i < 6; i++) _from[s][i] + (_to[s][i] - _from[s][i]) * t],
  ];

  @override
  void dispose() {
    _anim.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final primary = context.colors.primary;
    final gold = _goldAccent(context);
    final showLeft = _channelFilter == 0 || _channelFilter == 1;
    final showRight = _channelFilter == 0 || _channelFilter == 2;

    Widget pill(int value, String label, Color? dotColor) {
      final selected = _channelFilter == value;
      return InkWell(
        borderRadius: BorderRadius.circular(20),
        onTap: () {
          if (_channelFilter == value) return;
          HapticFeedback.selectionClick();
          setState(() => _channelFilter = value);
        },
        child: AnimatedContainer(
          duration: const Duration(milliseconds: 200),
          padding: const EdgeInsets.symmetric(horizontal: 11, vertical: 5),
          decoration: BoxDecoration(
            color: selected
                ? primary.withValues(alpha: context.dark ? 0.22 : 0.13)
                : _pillFill(context),
            borderRadius: BorderRadius.circular(20),
            border: Border.all(
              color: selected
                  ? primary.withValues(alpha: 0.5)
                  : _dividerLine(context),
            ),
          ),
          child: Row(
            mainAxisSize: MainAxisSize.min,
            children: [
              if (dotColor != null) ...[
                Container(
                  width: 7,
                  height: 7,
                  decoration: BoxDecoration(
                    color: dotColor,
                    shape: BoxShape.circle,
                  ),
                ),
                const SizedBox(width: 6),
              ],
              Text(
                label,
                style: context.txt(
                  12,
                  weight: selected ? FontWeight.w700 : FontWeight.w500,
                  color: selected ? primary : context.faint,
                ),
              ),
            ],
          ),
        ),
      );
    }

    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        SizedBox(
          height: 224,
          width: double.infinity,
          child: AnimatedBuilder(
            animation: _anim,
            builder: (_, _) {
              final t = Curves.easeOutCubic.transform(_anim.value);
              final radii = _lerpedRadii(t);
              return CustomPaint(
                painter: _GoldenRadarPainter(
                  left: radii[0],
                  right: radii[1],
                  showLeft: showLeft,
                  showRight: showRight,
                  primary: primary,
                  gold: gold,
                  gridColor: _dividerLine(context),
                  labelColor: context.faint,
                  dark: context.dark,
                ),
              );
            },
          ),
        ),
        const SizedBox(height: 6),
        Wrap(
          spacing: 8,
          runSpacing: 6,
          alignment: WrapAlignment.center,
          children: [
            pill(0, tr('双耳对比', 'Both'), null),
            pill(1, tr('左耳', 'Left'), primary),
            pill(2, tr('右耳', 'Right'), gold),
          ],
        ),
        if (widget.showBandTable &&
            widget.gains.length == 2 &&
            widget.gains[0].length == 6 &&
            widget.gains[1].length == 6) ...[
          const SizedBox(height: 14),
          Container(
            padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 9),
            decoration: BoxDecoration(
              color: _pillFill(context),
              borderRadius: BorderRadius.circular(14),
              border: Border.all(color: _dividerLine(context)),
            ),
            child: Row(
              children: [
                for (var i = 0; i < 6; i++)
                  Expanded(
                    child: Column(
                      children: [
                        Text(
                          goldenBandLabels[i].replaceAll(' ', ''),
                          style: context.txt(10.5, color: context.faint),
                        ),
                        const SizedBox(height: 4),
                        if (showLeft)
                          Text(
                            '${widget.gains[0][i] > 0 ? '+' : ''}${widget.gains[0][i]}',
                            style: context.txt(
                              12,
                              weight: FontWeight.w700,
                              color: primary,
                            ),
                          ),
                        if (showRight)
                          Text(
                            '${widget.gains[1][i] > 0 ? '+' : ''}${widget.gains[1][i]}',
                            style: context.txt(
                              12,
                              weight: FontWeight.w700,
                              color: gold,
                            ),
                          ),
                      ],
                    ),
                  ),
              ],
            ),
          ),
        ],
      ],
    );
  }
}

class _GoldenRadarPainter extends CustomPainter {
  const _GoldenRadarPainter({
    required this.left,
    required this.right,
    required this.showLeft,
    required this.showRight,
    required this.primary,
    required this.gold,
    required this.gridColor,
    required this.labelColor,
    required this.dark,
  });

  final List<double> left;
  final List<double> right;
  final bool showLeft;
  final bool showRight;
  final Color primary;
  final Color gold;
  final Color gridColor;
  final Color labelColor;
  final bool dark;

  Offset _point(Offset center, double radius, int index) {
    final angle = -math.pi / 2 + index * (math.pi * 2 / 6);
    return Offset(
      center.dx + math.cos(angle) * radius,
      center.dy + math.sin(angle) * radius,
    );
  }

  Path _hexPath(Offset center, double radius) {
    final path = Path();
    for (var i = 0; i < 6; i++) {
      final p = _point(center, radius, i);
      if (i == 0) {
        path.moveTo(p.dx, p.dy);
      } else {
        path.lineTo(p.dx, p.dy);
      }
    }
    return path..close();
  }

  void _drawPolygon(
    Canvas canvas,
    Offset center,
    double maxR,
    List<double> values,
    Color color,
  ) {
    final pts = [
      for (var i = 0; i < 6; i++)
        _point(center, maxR * values[i].clamp(0.05, 1.0), i),
    ];
    final path = Path()..addPolygon(pts, true);
    canvas.drawPath(
      path,
      Paint()
        ..color = color.withValues(alpha: dark ? 0.22 : 0.16)
        ..style = PaintingStyle.fill,
    );
    canvas.drawPath(
      path,
      Paint()
        ..color = color
        ..style = PaintingStyle.stroke
        ..strokeWidth = 2.2
        ..strokeJoin = StrokeJoin.round,
    );
    for (final pt in pts) {
      canvas.drawCircle(
        pt,
        5.5,
        Paint()..color = color.withValues(alpha: 0.22),
      );
      canvas.drawCircle(pt, 3.1, Paint()..color = color);
    }
  }

  @override
  void paint(Canvas canvas, Size size) {
    final center = Offset(size.width / 2, size.height / 2 + 2);
    final maxR = math.min(size.width / 2 - 46, size.height / 2 - 28);
    if (maxR <= 20) return;

    final ringPaint = Paint()
      ..color = gridColor.withValues(alpha: dark ? 0.65 : 0.85)
      ..style = PaintingStyle.stroke
      ..strokeWidth = 1.0;

    for (final factor in const [0.34, 0.67, 1.0]) {
      canvas.drawPath(_hexPath(center, maxR * factor), ringPaint);
    }
    for (var i = 0; i < 6; i++) {
      final end = _point(center, maxR, i);
      canvas.drawLine(center, end, ringPaint);
      final labelPos = _point(center, maxR + 18, i);
      final painter = TextPainter(
        text: TextSpan(
          text: goldenBandLabels[i],
          style: TextStyle(
            fontSize: 11,
            fontWeight: FontWeight.w600,
            color: labelColor,
          ),
        ),
        textDirection: TextDirection.ltr,
      )..layout();
      painter.paint(
        canvas,
        Offset(
          labelPos.dx - painter.width / 2,
          labelPos.dy - painter.height / 2,
        ),
      );
    }

    if (showRight) _drawPolygon(canvas, center, maxR, right, gold);
    if (showLeft) _drawPolygon(canvas, center, maxR, left, primary);
  }

  @override
  bool shouldRepaint(_GoldenRadarPainter old) =>
      left != old.left ||
      right != old.right ||
      showLeft != old.showLeft ||
      showRight != old.showRight ||
      primary != old.primary ||
      gold != old.gold ||
      gridColor != old.gridColor ||
      labelColor != old.labelColor ||
      dark != old.dark;
}

class GoldenSoundPage extends StatefulWidget {
  const GoldenSoundPage({super.key, required this.d});

  final Devices d;

  @override
  State<GoldenSoundPage> createState() => _GoldenSoundPageState();
}

class _GoldenSoundPageState extends State<GoldenSoundPage> {
  List<GoldenProfile> _saved = const [];
  bool _loading = true;
  late final String _deviceKey;
  late final int _session;
  bool get _current =>
      mounted &&
      d.session == _session &&
      d.currentDeviceId == _deviceKey &&
      d.isCurrentDeviceOnline;
  bool get _editable => _current && d.editable && d.hasGolden;

  Devices get d => widget.d;

  @override
  void initState() {
    super.initState();
    _deviceKey = d.currentDeviceId;
    _session = d.session;
    d.addListener(_onDeviceChanged);
    _loadProfiles();
  }

  @override
  void dispose() {
    d.removeListener(_onDeviceChanged);
    super.dispose();
  }

  void _onDeviceChanged() {
    if (mounted) setState(() {});
  }

  Future<void> _loadProfiles() async {
    final items = await d.loadGoldenProfiles();
    if (!_current) return;
    setState(() {
      _saved = items;
      _loading = false;
    });
  }

  List<GoldenProfile> _mergedProfiles() {
    final g = d.goldenState;
    final activeGains = d.hearingGains;
    final list = <GoldenProfile>[..._saved];
    if (activeGains != null) {
      final activeId = g?.recordId;
      final alreadySaved =
          activeId != null && list.any((p) => p.id == activeId);
      if (!alreadySaved) {
        final name = (g?.recordName.isNotEmpty ?? false)
            ? g!.recordName
            : tr('耳机当前档案', 'Active earbud profile');
        list.insert(
          0,
          GoldenProfile(
            id: activeId ?? 0,
            name: name,
            createdAt: 0,
            gains: activeGains,
            earScan: g?.scanId == activeId ? g?.earScan ?? '' : '',
            fromDeviceOnly: true,
          ),
        );
      }
    }
    return list;
  }

  bool _isProfileActive(GoldenProfile profile) {
    final g = d.goldenState;
    final activeGains = d.hearingGains;
    if (activeGains == null || d.value('golden') == 0) return false;
    if (g?.recordId != null && g!.recordId == profile.id) return true;
    if (profile.fromDeviceOnly) return true;
    return false;
  }

  String _formatDate(int epochMs) {
    if (epochMs <= 0) return tr('来自耳机同步', 'Synced from earbuds');
    final dt = DateTime.fromMillisecondsSinceEpoch(epochMs);
    final mm = dt.month.toString().padLeft(2, '0');
    final dd = dt.day.toString().padLeft(2, '0');
    return '${dt.year}/$mm/$dd';
  }

  Future<void> _applyProfile(GoldenProfile profile) async {
    if (!_editable) return;
    await d.goldenApply(
      profileId: profile.id,
      name: profile.name,
      gains: profile.gains,
      earScan: profile.earScan,
    );
    if (!mounted || !_current) return;
    _toast(
      context,
      tr('已请求应用「${profile.name}」', 'Requested “${profile.name}”'),
    );
  }

  Future<void> _renameProfile(GoldenProfile profile) async {
    final controller = TextEditingController(text: profile.name);
    final nextName = await showUiDialog<String>(
      context: context,
      child: Builder(
        builder: (dialogCtx) => UiAlertDialog(
          title: tr('重命名听感档案', 'Rename profile'),
          hasFields: true,
          actions: [
            UiButton.text(
              onPressed: () => Navigator.of(dialogCtx).pop(),
              child: Text(tr('取消', 'Cancel')),
            ),
            UiButton.text(
              onPressed: () => Navigator.of(dialogCtx).pop(controller.text),
              child: Text(tr('保存', 'Save')),
            ),
          ],
          child: UiTextField(
            controller: controller,
            autofocus: true,
            textInputAction: TextInputAction.done,
            decoration: UiInputDecoration(
              hintText: tr('输入档案名称', 'Profile name'),
            ),
            onSubmitted: (v) => Navigator.of(dialogCtx).pop(v),
          ),
        ),
      ),
    );
    controller.dispose();
    if (nextName == null || !_editable) return;
    final clean = sanitizeGoldenProfileName(nextName, fallback: profile.name);
    if (profile.fromDeviceOnly) {
      final saved = await d.saveGoldenProfile(
        profile.copyWith(
          name: clean,
          createdAt: DateTime.now().millisecondsSinceEpoch,
          fromDeviceOnly: false,
        ),
      );
      if (!_current) return;
      setState(() => _saved = saved);
    } else {
      final updated = await d.renameGoldenProfile(profile.id, clean);
      if (!_current) return;
      setState(() => _saved = updated);
    }
    if (_editable && _isProfileActive(profile)) {
      await d.goldenApply(
        profileId: profile.id,
        name: clean,
        gains: profile.gains,
        earScan: profile.earScan,
      );
    }
  }

  Future<void> _deleteProfile(GoldenProfile profile) async {
    final confirmed = await confirmAction(
      context,
      title: tr('删除听感档案？', 'Delete profile?'),
      message: tr(
        '将从本机移除「${profile.name}」。如果该档案当前正在耳机生效，可另行清除耳机内数据。',
        'Remove “${profile.name}” from this phone. You can clear the active earbud profile separately.',
      ),
      action: tr('删除', 'Delete'),
      destructive: true,
    );
    if (confirmed != true || !_current) return;
    final updated = await d.deleteGoldenProfile(profile.id);
    if (_current) setState(() => _saved = updated);
  }

  Future<void> _confirmClearEarbuds() async {
    final confirmed = await confirmAction(
      context,
      title: tr('清除耳机内听感数据？', 'Clear earbud profile?'),
      message: tr(
        '将关闭黄金听感并清空耳机中保存的听感与耳道扫描数据，本机已保存的档案不受影响。',
        'Turns off Golden Sound and clears the active hearing & ear-scan data on the earbuds. Saved profiles on this phone stay intact.',
      ),
      action: tr('清除', 'Clear'),
      destructive: true,
    );
    if (confirmed != true || !_editable) return;
    await d.goldenClear();
    if (!mounted || !_current) return;
    _toast(context, tr('已请求清除耳机听感数据', 'Requested profile removal'));
  }

  Future<void> _startTest() async {
    final created = await Navigator.of(context).push<GoldenProfile>(
      MaterialPageRoute<GoldenProfile>(builder: (_) => GoldenTestPage(d: d)),
    );
    if (created != null && _current) {
      await _loadProfiles();
      if (!mounted || !_current) return;
      _toast(context, tr('已保存「${created.name}」', 'Saved “${created.name}”'));
    }
  }

  @override
  Widget build(BuildContext context) {
    if (!_current) return _connectionChanged(context);
    final g = d.goldenState;
    final profiles = _mergedProfiles();
    final activeGains = d.hearingGains;
    final shownGains =
        activeGains ?? (profiles.isNotEmpty ? profiles.first.gains : null);
    final canTest = _editable;
    final hasSwitch = d.displayControlKeys.contains('golden');
    final gold = _goldAccent(context);
    final activeName = g?.recordName ?? '';

    return SettingsScaffold(
      title: tr('黄金听感', 'Golden Sound'),
      children: [
        Panel([
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 16),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                if (shownGains != null) ...[
                  GoldenRadarChart(gains: shownGains),
                  const SizedBox(height: 12),
                  Wrap(
                    alignment: WrapAlignment.center,
                    spacing: 8,
                    runSpacing: 6,
                    children: [
                      if (activeGains != null && d.value('golden') != 0)
                        _badge(
                          context,
                          Icons.check_circle_rounded,
                          activeName.isNotEmpty
                              ? tr('生效中 · $activeName', 'Active · $activeName')
                              : tr('耳机听感已生效', 'Active on earbuds'),
                          context.colors.primary,
                        ),
                      if (g?.hasEarScan == true &&
                          g?.scanId == g?.recordId) ...[
                        _badge(
                          context,
                          Icons.graphic_eq_rounded,
                          tr('含耳道扫描', 'Ear scan'),
                          gold,
                        ),
                      ],
                    ],
                  ),
                ] else ...[
                  const GoldenIllustration(mode: GoldenIllustrationMode.hero),
                  const SizedBox(height: 8),
                  Text(
                    tr('为你量身定制专属听感', 'Sound tailored to your ears'),
                    textAlign: TextAlign.center,
                    style: context.txt(16.5, weight: FontWeight.w700),
                  ),
                  const SizedBox(height: 6),
                  Text(
                    g?.canScan == true
                        ? tr(
                            '融合耳道声学扫描与 12 频段听感测试，补偿左右耳细微差异，还原更多声音细节。',
                            'Combines ear-canal acoustic scanning and a 12-band hearing test to balance both ears and reveal fine detail.',
                          )
                        : tr(
                            '通过双耳 12 频段听感测试，补偿左右耳细微差异，为你定制专属听感曲线。',
                            'A 12-band hearing test balances both ears and builds a personalized sound curve.',
                          ),
                    textAlign: TextAlign.center,
                    style: context.txt(13, color: context.faint),
                  ),
                ],
                const SizedBox(height: 16),
                UiButton.filledIcon(
                  onPressed: canTest ? _startTest : null,
                  icon: const Icon(Icons.auto_awesome_rounded, size: 18),
                  label: Text(
                    shownGains == null
                        ? tr('开始黄金听感测试', 'Start Golden Sound test')
                        : tr('新建听感测试', 'New hearing test'),
                  ),
                ),
              ],
            ),
          ),
          if (hasSwitch) ...[
            Divider(height: 1, color: _dividerLine(context)),
            feature(
              context,
              d,
              'golden',
              detail: tr(
                '开启后耳机将实时应用当前黄金听感补偿曲线',
                'Applies the active Golden Sound compensation curve on the earbuds',
              ),
            ),
          ],
        ]),
        if (_loading || profiles.isNotEmpty) ...[
          SectionHeader(tr('我的听感档案', 'My hearing profiles')),
          Panel([
            if (_loading && profiles.isEmpty)
              Padding(
                padding: const EdgeInsets.all(20),
                child: Center(child: pendingIcon(context, size: 20)),
              )
            else
              for (var i = 0; i < profiles.length; i++) ...[
                if (i > 0)
                  Divider(height: 1, indent: 56, color: _dividerLine(context)),
                _buildProfileRow(context, profiles[i]),
              ],
          ]),
        ],
        if (activeGains != null && canTest) ...[
          const SizedBox(height: 12),
          Panel([
            row(
              context,
              Icons.delete_sweep_outlined,
              tr('清除耳机内听感数据', 'Clear active earbud profile'),
              detail: tr(
                '清空耳机内当前档案，保留本机列表',
                'Clears earbuds only; keeps profiles saved on this phone',
              ),
              tap: _confirmClearEarbuds,
            ),
          ]),
        ],
        Padding(
          padding: const EdgeInsets.fromLTRB(6, 14, 6, 8),
          child: Text(
            tr(
              '耳机端仅保存当前生效的一组听感档案，其余档案保存在本机，可随时切换应用。',
              'The earbuds store one active profile at a time. Extra profiles stay on this phone and can be applied anytime.',
            ),
            style: context.txt(12.5, color: context.faint),
          ),
        ),
      ],
    );
  }

  Widget _buildProfileRow(BuildContext context, GoldenProfile profile) {
    final active = _isProfileActive(profile);
    final subtitleParts = <String>[
      _formatDate(profile.createdAt),
      if (profile.hasEarScan) tr('含耳道扫描', 'Ear scan'),
      if (active) tr('当前生效', 'Active'),
    ];
    return row(
      context,
      active ? Icons.hearing_rounded : Icons.graphic_eq_rounded,
      profile.name,
      detail: subtitleParts.join(' · '),
      tap: _editable ? () => _applyProfile(profile) : null,
      end: UiPopupAnchor(
        bare: true,
        placement: UiPopupPlacement.belowPoint,
        targetBuilder: (open) => UiIconButton(
          key: ValueKey('golden.profile.menu.${profile.id}'),
          tooltip: tr('更多操作', 'More options'),
          icon: const Icon(Icons.more_vert_rounded),
          onPressed: _editable ? open : null,
        ),
        popupBuilder: (_) => UiPopupMenu(
          items: [
            UiMenuItem(
              label: tr('应用到耳机', 'Apply to earbuds'),
              onPressed: () => _applyProfile(profile),
            ),
            UiMenuItem(
              label: tr('重命名', 'Rename'),
              onPressed: () => _renameProfile(profile),
            ),
            if (!profile.fromDeviceOnly)
              UiMenuItem(
                label: tr('删除', 'Delete'),
                danger: true,
                onPressed: () => _deleteProfile(profile),
              ),
          ],
        ),
      ),
    );
  }

  Widget _badge(
    BuildContext context,
    IconData icon,
    String text,
    Color color,
  ) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 10, vertical: 4),
    decoration: BoxDecoration(
      color: color.withValues(alpha: context.dark ? 0.18 : 0.12),
      borderRadius: BorderRadius.circular(20),
    ),
    child: Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Icon(icon, size: 13.5, color: color),
        const SizedBox(width: 5),
        Flexible(
          child: Text(
            text,
            overflow: TextOverflow.ellipsis,
            style: context.txt(12, weight: FontWeight.w600, color: color),
          ),
        ),
      ],
    ),
  );
}

Widget _connectionChanged(BuildContext context) => SettingsScaffold(
  title: tr('黄金听感', 'Golden Sound'),
  children: [
    unavailableContent(
      context,
      tr('连接已变化，请返回后重新打开', 'Connection changed. Go back and reopen this page.'),
    ),
  ],
);

enum _TestStage { prepare, scan, tone, result }

/// Four-stage guided Golden Sound calibration wizard:
/// Prepare → Ear-Canal Scan (when Bit 30 supported) → 12-Band Pure-Tone Test → Radar Result.
class GoldenTestPage extends StatefulWidget {
  const GoldenTestPage({super.key, required this.d});

  final Devices d;

  @override
  State<GoldenTestPage> createState() => _GoldenTestPageState();
}

class _GoldenTestPageState extends State<GoldenTestPage>
    with SingleTickerProviderStateMixin, WidgetsBindingObserver {
  late final int _session;
  late final String _deviceKey;
  bool _closed = false;
  bool get _sameDevice =>
      d.session == _session &&
      d.currentDeviceId == _deviceKey &&
      d.isCurrentDeviceOnline;
  bool get _current => mounted && !_closed && _sameDevice;
  _TestStage _stage = _TestStage.prepare;
  int _step = 0; // 0..11 (0..5 left, 6..11 right)
  late final List<int> _stopIndices = List.filled(12, goldenDefaultStopIndex);
  bool _playingTone = false;
  bool _scanActive = false;
  bool _testActive = false;
  bool _scanTimedOut = false;
  bool _saving = false;
  int _scanId = 0;
  int _scanSeqBefore = 0;
  String _capturedEarScan = '';

  Timer? _toneThrottle;
  Timer? _scanFallbackTimer;
  DateTime? _lastToneSent;
  (int, int, int)? _pendingTone;

  late final TextEditingController _nameController = TextEditingController(
    text: _defaultProfileName(),
  );
  late final AnimationController _scanBar = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 8200),
  );

  Devices get d => widget.d;
  int get _activeSide => _step < 6 ? 1 : 2;
  int get _activeBand => (_step % 6) + 1;
  int get _currentStopIndex => _stopIndices[_step];
  int get _currentGain => goldenSliderStops[_currentStopIndex];

  static String _defaultProfileName() {
    final now = DateTime.now();
    final mm = now.month.toString().padLeft(2, '0');
    final dd = now.day.toString().padLeft(2, '0');
    return tr('黄金听感 $mm/$dd', 'Golden Sound $mm/$dd');
  }

  @override
  void initState() {
    super.initState();
    _deviceKey = d.currentDeviceId;
    _session = d.session;
    WidgetsBinding.instance.addObserver(this);
    d.addListener(_onDeviceChanged);
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state != AppLifecycleState.resumed &&
        _current &&
        (_testActive || _scanActive)) {
      _cleanupEarbuds();
      setState(() => _stage = _TestStage.prepare);
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    d.removeListener(_onDeviceChanged);
    _toneThrottle?.cancel();
    _scanFallbackTimer?.cancel();
    _scanBar.dispose();
    _nameController.dispose();
    _cleanupEarbuds();
    super.dispose();
  }

  void _cleanupEarbuds() {
    _toneThrottle?.cancel();
    _pendingTone = null;
    _scanFallbackTimer?.cancel();
    if (!_sameDevice) {
      _testActive = _scanActive = false;
      return;
    }
    if (_testActive) {
      _testActive = false;
      d.goldenStopTone();
      d.goldenTest(start: false);
    }
    if (_scanActive) {
      _scanActive = false;
      d.goldenScan(start: false, scanId: _scanId);
    }
  }

  void _onDeviceChanged() {
    if (!mounted || _closed) return;
    if (!_sameDevice) {
      _cleanupEarbuds();
      setState(() => _closed = true);
      return;
    }
    final g = d.goldenState;
    if (_testActive && g?.testing != true && (d.issue != null || g == null)) {
      _testActive = false;
      _toneThrottle?.cancel();
      _pendingTone = null;
      _stage = _TestStage.prepare;
      if (d.issue case final message?) _toast(context, message);
    }
    if (_stage == _TestStage.scan && _scanActive && g != null) {
      if (g.scanSeq > _scanSeqBefore &&
          g.scanId == _scanId &&
          g.earScan.isNotEmpty) {
        _scanActive = false;
        _scanTimedOut = false;
        _scanFallbackTimer?.cancel();
        _scanBar.value = 1.0;
        _capturedEarScan = g.earScan;
        _enterToneStage();
        return;
      }
      if (!g.scanning && _scanActive && d.device['result'] == 'timeout') {
        _scanActive = false;
        _scanTimedOut = true;
        _scanBar.stop();
      } else if (!g.scanning &&
          _scanActive &&
          const {
            'goldenMusicErr',
            'goldenDeviceBusy',
            'wear',
            'checkWear',
            'taskActive',
            'rejected',
            'unsupported',
          }.contains(d.device['result'])) {
        _scanActive = false;
        _scanTimedOut = true;
        _scanBar.stop();
      }
    }
    setState(() {});
  }

  Future<void> _startEarScan() async {
    if (!_current || !d.editable || !d.hasGolden || _scanActive) return;
    final g = d.goldenState;
    if (g == null || !g.canScan) {
      await _enterToneStage();
      return;
    }
    _scanId = math.max(
      _scanId + 1,
      (DateTime.now().millisecondsSinceEpoch ~/ 1000) & 0x7fffffff,
    );
    _scanSeqBefore = g.scanSeq;
    _capturedEarScan = '';
    _scanActive = true;
    _scanTimedOut = false;
    setState(() => _stage = _TestStage.scan);
    _scanBar
      ..value = 0
      ..forward();
    _scanFallbackTimer?.cancel();
    _scanFallbackTimer = Timer(const Duration(seconds: 22), () {
      if (!_current || _stage != _TestStage.scan || !_scanActive) return;
      _scanActive = false;
      d.goldenScan(start: false, scanId: _scanId);
      _scanTimedOut = true;
      _scanBar.stop();
      setState(() {});
    });
    await d.goldenScan(start: true, scanId: _scanId);
  }

  Future<void> _enterToneStage() async {
    if (!_current || _testActive || !d.hasGolden) return;
    _scanFallbackTimer?.cancel();
    if (_scanActive) {
      _scanActive = false;
      await d.goldenScan(start: false, scanId: _scanId);
      if (!_current || _testActive) return;
    }
    _step = 0;
    _testActive = true;
    _playingTone = true;
    setState(() => _stage = _TestStage.tone);
    await d.goldenTest(start: true);
    if (!_current || !_testActive || !_playingTone) return;
    _scheduleTone(_activeSide, _activeBand, _currentGain, immediate: true);
  }

  void _scheduleTone(int side, int band, int gain, {bool immediate = false}) {
    _pendingTone = (side, band, gain);
    final now = DateTime.now();
    final elapsed = _lastToneSent == null
        ? const Duration(seconds: 1)
        : now.difference(_lastToneSent!);
    if (immediate || elapsed >= const Duration(milliseconds: 260)) {
      _toneThrottle?.cancel();
      _flushTone();
      return;
    }
    _toneThrottle?.cancel();
    _toneThrottle = Timer(
      const Duration(milliseconds: 260) - elapsed,
      _flushTone,
    );
  }

  void _flushTone() {
    final pending = _pendingTone;
    if (pending == null || !_testActive || !_current) return;
    _pendingTone = null;
    _lastToneSent = DateTime.now();
    d.goldenTone(side: pending.$1, band: pending.$2, gain: pending.$3);
  }

  void _setStopIndex(int nextIndex) {
    final clamped = nextIndex.clamp(0, goldenSliderStops.length - 1);
    if (clamped == _stopIndices[_step] && _playingTone) return;
    HapticFeedback.selectionClick();
    setState(() {
      _stopIndices[_step] = clamped;
      _playingTone = true;
    });
    _scheduleTone(_activeSide, _activeBand, goldenSliderStops[clamped]);
  }

  void _toggleMuteTone() {
    HapticFeedback.selectionClick();
    if (_playingTone) {
      _toneThrottle?.cancel();
      _pendingTone = null;
      setState(() => _playingTone = false);
      d.goldenStopTone();
    } else {
      setState(() => _playingTone = true);
      _scheduleTone(_activeSide, _activeBand, _currentGain, immediate: true);
    }
  }

  void _goToStep(int nextStep) {
    HapticFeedback.lightImpact();
    _toneThrottle?.cancel();
    _pendingTone = null;
    setState(() {
      _step = nextStep;
      _playingTone = true;
    });
    _scheduleTone(_activeSide, _activeBand, _currentGain, immediate: true);
  }

  Future<void> _finishToneStage() async {
    if (!_current || !_testActive || d.goldenState?.testing != true) return;
    _toneThrottle?.cancel();
    _pendingTone = null;
    if (_testActive) {
      _testActive = false;
      _playingTone = false;
      unawaited(d.goldenStopTone());
      await d.goldenTest(start: false);
    }
    if (!_current) return;
    setState(() => _stage = _TestStage.result);
  }

  List<List<int>> _snappedGains() => [
    [
      for (var i = 0; i < 6; i++)
        snapGoldenGain(goldenSliderStops[_stopIndices[i]]),
    ],
    [
      for (var i = 6; i < 12; i++)
        snapGoldenGain(goldenSliderStops[_stopIndices[i]]),
    ],
  ];

  Future<void> _saveAndApply() async {
    if (_saving || !_current || !d.editable || !d.hasGolden) return;
    setState(() => _saving = true);
    final profileId = _scanId != 0
        ? _scanId
        : (DateTime.now().millisecondsSinceEpoch ~/ 1000) & 0x7fffffff;
    final cleanName = sanitizeGoldenProfileName(
      _nameController.text,
      fallback: _defaultProfileName(),
    );
    final gains = _snappedGains();
    final profile = GoldenProfile(
      id: profileId,
      name: cleanName,
      createdAt: DateTime.now().millisecondsSinceEpoch,
      gains: gains,
      earScan: _capturedEarScan,
    );
    await d.goldenApply(
      profileId: profile.id,
      name: profile.name,
      gains: profile.gains,
      earScan: profile.earScan,
    );
    if (!_current) return;
    await d.saveGoldenProfile(profile);
    if (!mounted || !_current) return;
    Navigator.of(context).pop(profile);
  }

  String? _statusWarning(GoldenState? g) {
    final code = g?.statusCode;
    return switch (code) {
      1 || 3 => tr(
        '检测到媒体播放或通话音频，请暂停后继续',
        'Audio or call detected. Pause playback to continue.',
      ),
      5 => tr(
        '检测到耳机摘下，请重新佩戴好左右耳机',
        'Earbud removed. Put both earbuds back in.',
      ),
      7 => tr('耳机响应超时，请重试', 'Timed out. Please try again.'),
      _ => null,
    };
  }

  @override
  Widget build(BuildContext context) {
    if (!_current) return _connectionChanged(context);
    final title = switch (_stage) {
      _TestStage.prepare => tr('黄金听感测试', 'Golden Sound test'),
      _TestStage.scan => tr('耳道声学扫描', 'Ear-canal scan'),
      _TestStage.tone => tr(
        '听感测试 (${_step + 1}/12)',
        'Hearing test (${_step + 1}/12)',
      ),
      _TestStage.result => tr('测试完成', 'Test complete'),
    };
    return PopScope(
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) {
          _closed = true;
          _cleanupEarbuds();
        }
      },
      child: SettingsScaffold(
        title: title,
        children: [
          AnimatedSwitcher(
            duration: const Duration(milliseconds: 320),
            switchInCurve: Curves.easeOutCubic,
            switchOutCurve: Curves.easeInCubic,
            transitionBuilder: (child, anim) => FadeTransition(
              opacity: anim,
              child: SlideTransition(
                position: Tween<Offset>(
                  begin: const Offset(0, 0.04),
                  end: Offset.zero,
                ).animate(anim),
                child: child,
              ),
            ),
            child: switch (_stage) {
              _TestStage.prepare => _buildPrepare(context),
              _TestStage.scan => _buildScan(context),
              _TestStage.tone => _buildTone(context),
              _TestStage.result => _buildResult(context),
            },
          ),
        ],
      ),
    );
  }

  Widget _buildPrepare(BuildContext context) {
    final g = d.goldenState;
    final canScan = g?.canScan == true;
    final leftWorn = d.leftBudWorn;
    final rightWorn = d.rightBudWorn;
    final bothWorn = leftWorn && rightWorn;
    final primary = context.colors.primary;
    final gold = _goldAccent(context);

    Widget wearChip(String label, bool worn, Color color) => Container(
      padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 6),
      decoration: BoxDecoration(
        color: worn
            ? color.withValues(alpha: context.dark ? 0.2 : 0.12)
            : _pillFill(context),
        borderRadius: BorderRadius.circular(20),
        border: Border.all(
          color: worn ? color.withValues(alpha: 0.48) : _dividerLine(context),
        ),
      ),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(
            worn ? Icons.check_circle_rounded : Icons.radio_button_unchecked,
            size: 15,
            color: worn ? color : context.faint,
          ),
          const SizedBox(width: 6),
          Text(
            label,
            style: context.txt(
              12.5,
              weight: FontWeight.w600,
              color: worn ? color : context.faint,
            ),
          ),
        ],
      ),
    );

    return Column(
      key: const ValueKey('golden.prepare'),
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Panel([
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 18),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                GoldenIllustration(
                  mode: GoldenIllustrationMode.prepare,
                  leftWorn: leftWorn,
                  rightWorn: rightWorn,
                ),
                const SizedBox(height: 10),
                Wrap(
                  alignment: WrapAlignment.center,
                  spacing: 10,
                  runSpacing: 8,
                  children: [
                    wearChip(
                      leftWorn
                          ? tr('左耳已佩戴', 'Left worn')
                          : tr('左耳未佩戴', 'Left not worn'),
                      leftWorn,
                      primary,
                    ),
                    wearChip(
                      rightWorn
                          ? tr('右耳已佩戴', 'Right worn')
                          : tr('右耳未佩戴', 'Right not worn'),
                      rightWorn,
                      gold,
                    ),
                  ],
                ),
                const SizedBox(height: 16),
                Text(
                  tr('测试前准备', 'Before you start'),
                  style: context.txt(16, weight: FontWeight.w700),
                ),
                const SizedBox(height: 8),
                _tipLine(
                  context,
                  Icons.volume_off_rounded,
                  tr(
                    '请处于安静环境中，并暂停手机音乐或通话',
                    'Find a quiet spot and pause music or calls',
                  ),
                ),
                const SizedBox(height: 6),
                _tipLine(
                  context,
                  Icons.headphones_rounded,
                  tr(
                    '佩戴好左右耳机，测试全程约需 2 分钟',
                    'Wear both earbuds snugly; the test takes about 2 minutes',
                  ),
                ),
                if (canScan) ...[
                  const SizedBox(height: 6),
                  _tipLine(
                    context,
                    Icons.graphic_eq_rounded,
                    tr(
                      '第 1 步：耳道声学扫描（约 8 秒）→ 第 2 步：双耳 12 频段听感测试',
                      'Step 1: Ear-canal scan (~8s) → Step 2: 12-band hearing test',
                    ),
                  ),
                ],
                const SizedBox(height: 18),
                UiButton.filled(
                  onPressed: d.editable && d.hasGolden
                      ? (canScan ? _startEarScan : _enterToneStage)
                      : null,
                  child: Text(
                    bothWorn
                        ? tr('开始测试', 'Start test')
                        : tr('佩戴好后开始测试', 'Start test'),
                  ),
                ),
                if (canScan) ...[
                  const SizedBox(height: 8),
                  UiButton.text(
                    onPressed: d.editable && d.hasGolden
                        ? _enterToneStage
                        : null,
                    child: Text(
                      tr('跳过耳道扫描，直接听感测试', 'Skip ear scan, go to hearing test'),
                    ),
                  ),
                ],
              ],
            ),
          ),
        ]),
      ],
    );
  }

  Widget _buildScan(BuildContext context) {
    final g = d.goldenState;
    final warning = _statusWarning(g);
    final issue = _scanTimedOut ? d.issue : null;
    final gold = _goldAccent(context);

    return Column(
      key: const ValueKey('golden.scan'),
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Panel([
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 18, 16, 18),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                GoldenIllustration(
                  mode: GoldenIllustrationMode.scan,
                  active: !_scanTimedOut,
                ),
                const SizedBox(height: 12),
                Text(
                  _scanTimedOut
                      ? tr('耳道扫描未完成', 'Ear-canal scan incomplete')
                      : tr('正在扫描耳道声学结构…', 'Scanning ear-canal acoustics…'),
                  textAlign: TextAlign.center,
                  style: context.txt(16.5, weight: FontWeight.w700),
                ),
                const SizedBox(height: 6),
                Text(
                  _scanTimedOut
                      ? (issue ??
                            tr(
                              '请确认双耳佩戴贴合且周围安静，或跳过扫描直接进行听感测试。',
                              'Check the fit in a quiet place, retry, or skip directly to the hearing test.',
                            ))
                      : tr(
                          '请保持双耳佩戴不动，耳机正在播放短暂扫描音频（约 8 秒）',
                          'Keep both earbuds still while a brief acoustic sweep plays (~8 seconds).',
                        ),
                  textAlign: TextAlign.center,
                  style: context.txt(13, color: context.faint),
                ),
                const SizedBox(height: 16),
                AnimatedBuilder(
                  animation: _scanBar,
                  builder: (_, _) => ClipRRect(
                    borderRadius: BorderRadius.circular(8),
                    child: LinearProgressIndicator(
                      value: _scanTimedOut ? 0 : _scanBar.value,
                      minHeight: 7,
                      backgroundColor: _dividerLine(context),
                      valueColor: AlwaysStoppedAnimation<Color>(gold),
                    ),
                  ),
                ),
                if (warning != null) ...[
                  const SizedBox(height: 12),
                  _banner(context, Icons.info_outline_rounded, warning, gold),
                ],
                const SizedBox(height: 18),
                if (_scanTimedOut) ...[
                  UiButton.filled(
                    onPressed: _startEarScan,
                    child: Text(tr('重新扫描', 'Retry scan')),
                  ),
                  const SizedBox(height: 8),
                ],
                UiButton.outlined(
                  onPressed: _enterToneStage,
                  child: Text(tr('跳过扫描，进入听感测试', 'Skip to hearing test')),
                ),
              ],
            ),
          ),
        ]),
      ],
    );
  }

  Widget _buildTone(BuildContext context) {
    final g = d.goldenState;
    final warning = _statusWarning(g);
    final isLeft = _activeSide == 1;
    final primary = context.colors.primary;
    final gold = _goldAccent(context);
    final sideColor = isLeft ? primary : gold;
    final loudness =
        _currentStopIndex / (goldenSliderStops.length - 1).toDouble();
    final loudCaution = _currentGain >= goldenLoudnessCautionDb;

    return Column(
      key: const ValueKey('golden.tone'),
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Panel([
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 16, 16, 18),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                // 12-segment animated progress rail.
                Row(
                  children: [
                    for (var i = 0; i < 12; i++) ...[
                      if (i == 6) const SizedBox(width: 8),
                      Expanded(
                        child: AnimatedContainer(
                          duration: const Duration(milliseconds: 220),
                          height: i == _step ? 6 : 4,
                          margin: const EdgeInsets.symmetric(horizontal: 1.5),
                          decoration: BoxDecoration(
                            color: i <= _step
                                ? (i < 6 ? primary : gold)
                                : _dividerLine(context),
                            borderRadius: BorderRadius.circular(4),
                          ),
                        ),
                      ),
                    ],
                  ],
                ),
                const SizedBox(height: 14),
                Row(
                  children: [
                    AnimatedContainer(
                      duration: const Duration(milliseconds: 220),
                      padding: const EdgeInsets.symmetric(
                        horizontal: 11,
                        vertical: 5,
                      ),
                      decoration: BoxDecoration(
                        color: sideColor.withValues(
                          alpha: context.dark ? 0.22 : 0.14,
                        ),
                        borderRadius: BorderRadius.circular(20),
                      ),
                      child: Text(
                        isLeft
                            ? tr('左耳 · ${_step + 1}/6', 'Left · ${_step + 1}/6')
                            : tr(
                                '右耳 · ${_step - 5}/6',
                                'Right · ${_step - 5}/6',
                              ),
                        style: context.txt(
                          12.5,
                          weight: FontWeight.w700,
                          color: sideColor,
                        ),
                      ),
                    ),
                    const Spacer(),
                    Text(
                      goldenBandLabels[_activeBand - 1],
                      style: context.txt(
                        20,
                        weight: FontWeight.w800,
                        color: sideColor,
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 6),
                GoldenIllustration(
                  mode: GoldenIllustrationMode.tone,
                  active: _playingTone,
                  activeSide: _activeSide,
                  bandIndex: _activeBand - 1,
                  loudness: loudness,
                  height: 162,
                ),
                Text(
                  tr(
                    '缓慢调节音量，直到刚好能听到滴答提示音',
                    'Adjust slowly until you can just barely hear the pure tone',
                  ),
                  textAlign: TextAlign.center,
                  style: context.txt(13.5, color: context.faint),
                ),
                const SizedBox(height: 14),
                // Loudness slider + fine +/- buttons.
                Container(
                  padding: const EdgeInsets.fromLTRB(12, 12, 12, 10),
                  decoration: BoxDecoration(
                    color: _pillFill(context),
                    borderRadius: BorderRadius.circular(16),
                    border: Border.all(color: _dividerLine(context)),
                  ),
                  child: Column(
                    children: [
                      Row(
                        children: [
                          Text(
                            formatGoldenDb(_currentGain),
                            style: context.txt(
                              15,
                              weight: FontWeight.w700,
                              color: sideColor,
                            ),
                          ),
                          const Spacer(),
                          InkWell(
                            borderRadius: BorderRadius.circular(18),
                            onTap: _toggleMuteTone,
                            child: Padding(
                              padding: const EdgeInsets.symmetric(
                                horizontal: 10,
                                vertical: 5,
                              ),
                              child: Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  Icon(
                                    _playingTone
                                        ? Icons.volume_up_rounded
                                        : Icons.volume_off_rounded,
                                    size: 16,
                                    color: sideColor,
                                  ),
                                  const SizedBox(width: 5),
                                  Text(
                                    _playingTone
                                        ? tr('暂停提示音', 'Mute tone')
                                        : tr('播放提示音', 'Play tone'),
                                    style: context.txt(
                                      12.5,
                                      weight: FontWeight.w600,
                                      color: sideColor,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ),
                        ],
                      ),
                      const SizedBox(height: 4),
                      Row(
                        children: [
                          IconButton(
                            key: const ValueKey('golden.tone.minus'),
                            icon: const Icon(Icons.remove_circle_outline),
                            tooltip: tr('降低音量', 'Decrease level'),
                            onPressed: _currentStopIndex > 0
                                ? () => _setStopIndex(_currentStopIndex - 1)
                                : null,
                          ),
                          Expanded(
                            child: Material(
                              type: MaterialType.transparency,
                              child: UiSlider(
                                key: const ValueKey('golden.tone.slider'),
                                min: 0,
                                max: (goldenSliderStops.length - 1).toDouble(),
                                divisions: goldenSliderStops.length - 1,
                                value: _currentStopIndex.toDouble(),
                                activeColor: sideColor,
                                onPreview: (raw) => _setStopIndex(raw.round()),
                                onCommit: (raw) => _setStopIndex(raw.round()),
                              ),
                            ),
                          ),
                          IconButton(
                            key: const ValueKey('golden.tone.plus'),
                            icon: const Icon(Icons.add_circle_outline),
                            tooltip: tr('提高音量', 'Increase level'),
                            onPressed:
                                _currentStopIndex < goldenSliderStops.length - 1
                                ? () => _setStopIndex(_currentStopIndex + 1)
                                : null,
                          ),
                        ],
                      ),
                      Padding(
                        padding: const EdgeInsets.symmetric(horizontal: 14),
                        child: Row(
                          children: [
                            Text(
                              tr('听不见', 'Silent'),
                              style: context.txt(11.5, color: context.faint),
                            ),
                            const Spacer(),
                            Text(
                              tr('清晰', 'Loud'),
                              style: context.txt(11.5, color: context.faint),
                            ),
                          ],
                        ),
                      ),
                    ],
                  ),
                ),
                if (loudCaution) ...[
                  const SizedBox(height: 10),
                  _banner(
                    context,
                    Icons.warning_amber_rounded,
                    tr(
                      '当前提示音音量较高，请注意保护听力',
                      'Tone volume is high. Please protect your hearing.',
                    ),
                    gold,
                  ),
                ],
                if (warning != null) ...[
                  const SizedBox(height: 10),
                  _banner(context, Icons.info_outline_rounded, warning, gold),
                ],
                const SizedBox(height: 16),
                Row(
                  children: [
                    Expanded(
                      child: UiButton.outlined(
                        onPressed: _step > 0
                            ? () => _goToStep(_step - 1)
                            : () {
                                _cleanupEarbuds();
                                setState(() => _stage = _TestStage.prepare);
                              },
                        child: Text(
                          _step > 0 ? tr('上一频段', 'Previous') : tr('返回', 'Back'),
                        ),
                      ),
                    ),
                    const SizedBox(width: 10),
                    Expanded(
                      flex: 2,
                      child: UiButton.filled(
                        key: const ValueKey('golden.tone.next'),
                        onPressed: () {
                          if (_step < 11) {
                            _goToStep(_step + 1);
                          } else {
                            _finishToneStage();
                          }
                        },
                        child: Text(
                          _step < 11
                              ? tr('刚好听见，下一步', 'Barely hear it · Next')
                              : tr('完成并生成听感曲线', 'Finish & build profile'),
                        ),
                      ),
                    ),
                  ],
                ),
              ],
            ),
          ),
        ]),
      ],
    );
  }

  Widget _buildResult(BuildContext context) {
    final gains = _snappedGains();
    final gold = _goldAccent(context);

    return Column(
      key: const ValueKey('golden.result'),
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        Panel([
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 18, 16, 18),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                GoldenRadarChart(gains: gains, bloomOnMount: true),
                const SizedBox(height: 14),
                if (_capturedEarScan.isNotEmpty)
                  Center(
                    child: Container(
                      padding: const EdgeInsets.symmetric(
                        horizontal: 11,
                        vertical: 5,
                      ),
                      decoration: BoxDecoration(
                        color: gold.withValues(
                          alpha: context.dark ? 0.2 : 0.13,
                        ),
                        borderRadius: BorderRadius.circular(20),
                      ),
                      child: Row(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          Icon(Icons.graphic_eq_rounded, size: 14, color: gold),
                          const SizedBox(width: 6),
                          Text(
                            tr(
                              '已融合耳道声学扫描数据',
                              'Ear-canal acoustic scan included',
                            ),
                            style: context.txt(
                              12,
                              weight: FontWeight.w600,
                              color: gold,
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                const SizedBox(height: 16),
                Text(
                  tr('档案名称', 'Profile name'),
                  style: context.txt(13, weight: FontWeight.w600),
                ),
                const SizedBox(height: 6),
                UiTextField(
                  key: const ValueKey('golden.result.name'),
                  controller: _nameController,
                  textInputAction: TextInputAction.done,
                  decoration: UiInputDecoration(
                    hintText: tr('输入听感档案名称', 'Enter profile name'),
                  ),
                ),
                const SizedBox(height: 18),
                UiButton.filled(
                  key: const ValueKey('golden.result.apply'),
                  onPressed: _saving ? null : _saveAndApply,
                  child: Text(
                    _saving
                        ? tr('正在写入耳机…', 'Applying to earbuds…')
                        : tr('保存并应用到耳机', 'Save & apply to earbuds'),
                  ),
                ),
                const SizedBox(height: 8),
                UiButton.outlined(
                  onPressed: _saving
                      ? null
                      : () => setState(() {
                          _stage = _TestStage.prepare;
                          _capturedEarScan = '';
                          _scanId = 0;
                          _stopIndices.fillRange(0, 12, goldenDefaultStopIndex);
                        }),
                  child: Text(tr('重新测试', 'Retest')),
                ),
              ],
            ),
          ),
        ]),
      ],
    );
  }

  Widget _tipLine(BuildContext context, IconData icon, String text) => Row(
    crossAxisAlignment: CrossAxisAlignment.start,
    children: [
      Padding(
        padding: const EdgeInsets.only(top: 1),
        child: Icon(icon, size: 16, color: context.colors.primary),
      ),
      const SizedBox(width: 8),
      Expanded(
        child: Text(text, style: context.txt(13, color: context.faint)),
      ),
    ],
  );

  Widget _banner(
    BuildContext context,
    IconData icon,
    String text,
    Color color,
  ) => Container(
    padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 9),
    decoration: BoxDecoration(
      color: color.withValues(alpha: context.dark ? 0.16 : 0.10),
      borderRadius: BorderRadius.circular(12),
      border: Border.all(color: color.withValues(alpha: 0.35)),
    ),
    child: Row(
      children: [
        Icon(icon, size: 17, color: color),
        const SizedBox(width: 8),
        Expanded(
          child: Text(
            text,
            style: context.txt(12.5, weight: FontWeight.w500, color: color),
          ),
        ),
      ],
    ),
  );
}
