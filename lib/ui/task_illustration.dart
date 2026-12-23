import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';

/// Motion cues in a 320 × 194 viewport. The animation never drives readings.
class TaskIllustration extends CustomPainter {
  const TaskIllustration({
    required this.task,
    this.step,
    required this.phase,
    required this.active,
    required this.accent,
    required this.dark,
  });

  final String task;
  final int? step;
  final double phase;
  final bool active;
  final Color accent;
  final bool dark;

  Color get ink => dark ? const Color(0xffc7dcda) : const Color(0xff36535a);
  double get cycle => phase * math.pi * 2;
  double get travel => .5 - .5 * math.cos(cycle);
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
    switch (task) {
      case 'ring':
        _finder(c);
      case 'fit':
        _fit(c);
      case 'personal':
        _anc(c);
      case 'postureCalibrate':
        _level(c);
      case 'postureDetect':
        _mobility(c);
    }
    c.restore();
  }

  // One solid glyph for both the standalone and worn earbuds.
  void _bud(
    Canvas c,
    Offset at,
    double side, {
    double scale = 1,
    double tilt = 0,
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
    c.drawPath(bud, Paint()..color = accent);
    c.restore();
  }

  void _head(Canvas c, {double yaw = 0, bool buds = true, bool axis = false}) {
    final shift = math.sin(yaw);
    final chin = 16 * shift;
    final face = Path()
      ..moveTo(0, -59)
      ..cubicTo(33, -59, 51, -37, 47, 0)
      ..cubicTo(44, 30, chin + 22, 59, chin, 59)
      ..cubicTo(chin - 22, 59, -44, 30, -47, 0)
      ..cubicTo(-51, -37, -33, -59, 0, -59)
      ..close();
    c.drawPath(face, Paint()..color = ink.withValues(alpha: .055));
    c.drawPath(face, _line(ink, 3.4));
    if (axis) {
      // A moving meridian distinguishes turning from tilting without a face.
      final meridian = Path()
        ..moveTo(0, -59)
        ..cubicTo(58 * shift, -36, 58 * shift, 27, chin, 59);
      c.drawPath(meridian, _line(ink.withValues(alpha: .48), 2));
    }
    if (!buds) return;
    for (final side in [-1.0, 1.0]) {
      final near = (1.0 - math.max(0.0, side * shift) * 1.85).clamp(0.0, 1.0);
      if (near > 0) {
        _bud(
          c,
          Offset(side * 50 * math.cos(yaw), 0),
          side,
          scale: near,
          tilt: .14,
        );
      }
    }
  }

  void _finder(Canvas c) {
    for (final side in [-1.0, 1.0]) {
      c.save();
      c.scale(side, 1);
      _bud(
        c,
        const Offset(44, -12),
        1,
        scale: 2.55,
        tilt: -.24 + (active ? .04 * math.sin(cycle * 8) : 0),
      );
      final glow = .5 + .5 * math.sin(cycle * 2);
      c.drawOval(
        Rect.fromCenter(
          center: const Offset(50, 55),
          width: 59 + glow * 13,
          height: 9,
        ),
        Paint()..color = accent.withValues(alpha: .10 + glow * .09),
      );
      for (var i = 0; i < 3; i++) {
        final t = (phase * (active ? 4 : 2) + i / 3) % 1;
        final alpha = math.sin(t * math.pi) * (active ? .96 : .36);
        c.drawArc(
          Rect.fromCircle(center: const Offset(45, -11), radius: 42 + 48 * t),
          -.72,
          1.44,
          false,
          _line(accent.withValues(alpha: alpha), 3.4),
        );
      }
      c.restore();
    }
  }

  void _fit(Canvas c) {
    _head(c, buds: false);
    final fit = active
        ? 1.0
        : Curves.easeInOut.transform((travel * 1.4).clamp(0.0, 1.0));
    for (final side in [-1.0, 1.0]) {
      c.save();
      c.scale(side, 1);
      final x = 110 - 60 * fit;
      if (fit < .6) {
        final paint = _line(ink.withValues(alpha: .75 * (1 - fit / .6)), 2.5);
        c.drawLine(const Offset(63, 0), Offset(x - 20, 0), paint);
        c.drawPath(
          Path()
            ..moveTo(70, -7)
            ..lineTo(63, 0)
            ..lineTo(70, 7),
          paint,
        );
      }
      if (fit > .9) {
        final t = (phase * 3) % 1;
        c.drawCircle(
          const Offset(50, 0),
          17 + 19 * t,
          _line(accent.withValues(alpha: (1 - t) * (fit - .9) * 6), 2.5),
        );
      }
      _bud(c, Offset(x, 0), 1, tilt: -.25 + .39 * fit, scale: 1.38 - .38 * fit);
      c.restore();
    }
  }

  void _anc(Canvas c) {
    _head(c);
    for (final side in [-1.0, 1.0]) {
      for (final inverse in [1.0, -1.0]) {
        final wave = Path()..moveTo(side * 68, 0);
        for (var i = 1; i <= 74; i++) {
          final envelope = math.sin(i / 74 * math.pi);
          final amp = 26 * envelope * (active ? 1 : .68);
          wave.lineTo(
            side * (68 + i),
            inverse * amp * math.sin(i * .17 - cycle * 2),
          );
        }
        c.drawPath(
          wave,
          _line(inverse == 1 ? accent : ink.withValues(alpha: .36), 2.8),
        );
      }
    }
  }

  void _level(Canvas c) {
    final lean = active
        ? 0.0
        : 1 - Curves.easeInOut.transform((travel * 1.9).clamp(0.0, 1.0));
    for (final side in [-1.0, 1.0]) {
      for (var i = 0; i < 6; i++) {
        final x = side * (75 + 11 * i);
        c.drawLine(
          Offset(x, 0),
          Offset(x + 5 * side, 0),
          _line(ink.withValues(alpha: .55), 2),
        );
      }
    }
    c.save();
    c.rotate(-.32 * lean);
    _head(c);
    c.drawLine(
      const Offset(-32, 0),
      const Offset(32, 0),
      _line(accent.withValues(alpha: .55), 2.5),
    );
    for (final side in [-1.0, 1.0]) {
      c.drawCircle(
        Offset(side * 50, 0),
        17 + 3 * travel,
        _line(accent.withValues(alpha: .75 - .48 * lean), 2.2),
      );
    }
    c.restore();
  }

  void _mobility(Canvas c) {
    final sign = step == 1 || step == 3 || step == 5 ? -1.0 : 1.0;
    if (step == 1 || step == 2) {
      c.save();
      c.translate(-15, 0);
      c.rotate(sign * travel * .58);
      // A single beveled edge indicates the front of the side view.
      final profile = Path()
        ..moveTo(-18, 29)
        ..cubicTo(-73, -6, -45, -62, 1, -57)
        ..quadraticBezierTo(43, -54, 43, -17)
        ..lineTo(53, 5)
        ..quadraticBezierTo(55, 11, 44, 11)
        ..lineTo(39, 37)
        ..quadraticBezierTo(36, 50, 21, 46)
        ..close();
      c.drawPath(profile, Paint()..color = ink.withValues(alpha: .055));
      c.drawPath(profile, _line(ink, 3.4));
      _bud(c, const Offset(-8, 0), -1, tilt: .25);
      c.restore();
      _arc(
        c,
        Rect.fromCircle(center: Offset.zero, radius: 84),
        -sign * .57,
        sign * (1 + travel * .32),
      );
    } else {
      c.scale(sign, 1);
      if (step == 3 || step == 4) {
        c.save();
        c.rotate(.45 * travel);
        _head(c);
        c.restore();
        _arc(
          c,
          Rect.fromCircle(center: Offset.zero, radius: 84),
          -1.37,
          .89 + travel * .25,
        );
      } else {
        _head(c, yaw: travel * .96, axis: true);
        _arc(
          c,
          Rect.fromCenter(center: const Offset(0, 15), width: 204, height: 126),
          1.98,
          -1.4 - .28 * travel,
        );
      }
    }
  }

  void _arc(Canvas c, Rect rect, double start, double sweep) {
    final t = start + sweep;
    final end =
        rect.center +
        Offset(rect.width / 2 * math.cos(t), rect.height / 2 * math.sin(t));
    final dir =
        Offset(-rect.width * math.sin(t), rect.height * math.cos(t)).direction +
        (sweep < 0 ? math.pi : 0);
    c.drawArc(rect, start, sweep, false, _line(accent, 3.5));
    for (final a in [-.75, .75]) {
      c.drawLine(
        end,
        end + Offset.fromDirection(dir + math.pi + a, 12),
        _line(accent, 3.5),
      );
    }
  }

  @override
  bool shouldRepaint(TaskIllustration old) =>
      old.phase != phase ||
      old.task != task ||
      old.step != step ||
      old.active != active ||
      old.accent != accent ||
      old.dark != dark;
}
