import 'package:material_ui/material_ui.dart';

enum LiveGlyph { buds, left, right, box, charging, alert, ring }

class LiveMark extends StatelessWidget {
  const LiveMark(this.icon, this.color, {super.key, this.size = 16});
  final LiveGlyph icon;
  final Color color;
  final double size;

  @override
  Widget build(BuildContext context) => CustomPaint(
    size: Size.square(size),
    painter: _ChipIconPainter(icon, color),
  );
}

// Match the silhouettes of the notification's 24dp Android vector drawables.
class _ChipIconPainter extends CustomPainter {
  const _ChipIconPainter(this.icon, this.color);

  final LiveGlyph icon;
  final Color color;

  @override
  void paint(Canvas canvas, Size size) {
    canvas.scale(size.width / 24);
    final paint = Paint()..color = color;
    final line = Paint()
      ..color = color
      ..style = PaintingStyle.stroke
      ..strokeWidth = 2.15
      ..strokeCap = StrokeCap.round
      ..strokeJoin = StrokeJoin.round;
    if (icon == LiveGlyph.ring) {
      canvas.drawPath(
        Path()
          ..moveTo(5, 16.8)
          ..quadraticBezierTo(7, 14, 7, 10)
          ..cubicTo(7, 2, 17, 2, 17, 10)
          ..quadraticBezierTo(17, 14, 19, 16.8)
          ..close()
          ..moveTo(10, 20)
          ..quadraticBezierTo(12, 22.2, 14, 20)
          ..moveTo(2.5, 9)
          ..quadraticBezierTo(2.5, 5.5, 5.5, 3)
          ..moveTo(21.5, 9)
          ..quadraticBezierTo(21.5, 5.5, 18.5, 3),
        line,
      );
      return;
    }
    if (icon == LiveGlyph.alert) {
      canvas.drawPath(
        Path()
          ..moveTo(10.1, 4.44)
          ..quadraticBezierTo(12, 1.04, 13.9, 4.44)
          ..lineTo(21.57, 17.47)
          ..quadraticBezierTo(23.24, 20.46, 19.73, 20.46)
          ..lineTo(4.27, 20.46)
          ..quadraticBezierTo(.76, 20.46, 2.43, 17.47)
          ..close()
          ..moveTo(12, 9)
          ..lineTo(12, 13.23),
        line,
      );
      canvas.drawCircle(const Offset(12, 16.45), 1.22, paint);
      return;
    }
    if (icon == LiveGlyph.charging) {
      canvas.drawRRect(
        RRect.fromLTRBR(2, 4.6, 22, 19.4, const Radius.circular(5)),
        line,
      );
      canvas.drawPath(
        Path()
          ..moveTo(13.8, 6.7)
          ..lineTo(7, 12.8)
          ..lineTo(11, 12.8)
          ..lineTo(10, 17.2)
          ..lineTo(17, 11)
          ..lineTo(13, 11)
          ..close(),
        paint,
      );
      return;
    }
    if (icon == LiveGlyph.box) {
      paint
        ..style = PaintingStyle.stroke
        ..strokeWidth = 2.15
        ..strokeCap = StrokeCap.round;
      canvas.drawRRect(
        RRect.fromLTRBR(2, 4.6, 22, 19.4, const Radius.circular(5)),
        paint,
      );
      canvas.drawLine(const Offset(2, 10), const Offset(22, 10), paint);
      canvas.drawLine(
        const Offset(10.75, 14.55),
        const Offset(13.25, 14.55),
        paint,
      );
      return;
    }
    final bud = Path()
      ..fillType = PathFillType.evenOdd
      ..moveTo(5.85, 3.5)
      ..cubicTo(1, 3.5, -.8, 9.5, 3.1, 12.1)
      ..lineTo(4.5, 19)
      ..cubicTo(5, 21.6, 8.8, 20.8, 8.2, 18.3)
      ..lineTo(7, 12.4)
      ..lineTo(8.6, 11.5)
      ..cubicTo(11.8, 11.8, 11.8, 5.9, 8.2, 6.1)
      ..quadraticBezierTo(7, 3.5, 5.85, 3.5)
      ..close()
      ..addOval(const Rect.fromLTWH(3.0, 5.4, 2.7, 2.7));
    if (icon == LiveGlyph.buds) {
      canvas.drawPath(bud, paint);
      canvas.translate(24, 0);
      canvas.scale(-1, 1);
    } else if (icon == LiveGlyph.right) {
      canvas.drawPath(
        Path()
          ..moveTo(1.9, 21.3)
          ..lineTo(1.9, 11.6)
          ..lineTo(5.2, 11.6)
          ..cubicTo(9.5, 11.6, 9.5, 16.8, 5.2, 16.8)
          ..lineTo(1.9, 16.8)
          ..moveTo(4.9, 16.8)
          ..lineTo(8.3, 21.3),
        line..strokeWidth = 2.35,
      );
      canvas.translate(22.7, -2);
      canvas.scale(-1.2, 1.2);
    } else {
      canvas.drawPath(
        Path()
          ..moveTo(15.7, 11.6)
          ..lineTo(15.7, 21.3)
          ..lineTo(22, 21.3),
        line..strokeWidth = 2.35,
      );
      canvas.translate(1.3, -2);
      canvas.scale(1.2, 1.2);
    }
    canvas.drawPath(bud, paint);
  }

  @override
  bool shouldRepaint(_ChipIconPainter oldDelegate) =>
      icon != oldDelegate.icon || color != oldDelegate.color;
}
