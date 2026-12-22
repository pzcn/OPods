import 'package:material_ui/material_ui.dart';

class AppMark extends StatelessWidget {
  const AppMark({super.key, this.size = 88});

  final double size;

  @override
  Widget build(BuildContext context) => ExcludeSemantics(
    child: DecoratedBox(
      decoration: ShapeDecoration(
        color: const Color(0xff106b60),
        shape: RoundedSuperellipseBorder(
          borderRadius: BorderRadius.circular(size * .295),
        ),
      ),
      child: CustomPaint(
        size: Size.square(size),
        painter: const _AppMarkPainter(),
      ),
    ),
  );
}

/// Launcher artwork from res/drawable/ic_opods.xml without the adaptive inset.
class _AppMarkPainter extends CustomPainter {
  const _AppMarkPainter();

  @override
  void paint(Canvas canvas, Size size) {
    canvas.translate(size.width / 2, size.height / 2);
    canvas.scale(size.width / 84);
    canvas.translate(-54, -54);
    final ring = Path()
      ..moveTo(74, 57)
      ..arcToPoint(
        const Offset(53, 33),
        radius: const Radius.circular(21),
        largeArc: true,
      );
    canvas.drawPath(
      ring,
      Paint()
        ..style = PaintingStyle.stroke
        ..color = const Color(0xffe1fff4)
        ..strokeWidth = 9
        ..strokeCap = StrokeCap.round,
    );
    canvas.drawCircle(
      const Offset(69, 39),
      7,
      Paint()..color = const Color(0xffa2f1ce),
    );
  }

  @override
  bool shouldRepaint(_AppMarkPainter oldDelegate) => false;
}
