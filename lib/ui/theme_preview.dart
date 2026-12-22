import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/icons/icons.dart' show GlyphIcon;
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import 'glyphs.dart';
import 'shared.dart';

/// A miniature of the three tabs. It only reads appearance settings and
/// never subscribes to a device, its artwork or the playback meter.
class ThemePreview extends StatelessWidget {
  const ThemePreview({
    super.key,
    required this.font,
    required this.style,
    required this.floating,
    required this.glass,
  });

  final String font;
  final String style;
  final bool floating;
  final bool glass;

  @override
  Widget build(BuildContext context) {
    final scale = MediaQuery.textScalerOf(context).scale(16) / 16;
    final c = context.colors;
    Widget chip(Widget icon, String text) => p.Surface(
      color: context.card,
      shape: p.AppShape.full,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 11, vertical: 8),
        child: Row(
          mainAxisSize: MainAxisSize.min,
          spacing: 6,
          children: [
            icon,
            Flexible(
              child: Text(
                text,
                style: context.txt(13, weight: FontWeight.w600),
              ),
            ),
          ],
        ),
      ),
    );

    return LayoutBuilder(
      builder: (context, bounds) {
        final stack = bounds.maxWidth < 146 + 138 * scale;
        final summary = Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: stack
              ? CrossAxisAlignment.center
              : CrossAxisAlignment.start,
          spacing: 12,
          children: [
            Row(
              mainAxisSize: MainAxisSize.min,
              crossAxisAlignment: CrossAxisAlignment.baseline,
              textBaseline: TextBaseline.alphabetic,
              spacing: 10,
              children: [
                Text('Aa', style: context.txt(38, weight: FontWeight.w700)),
                Flexible(
                  child: Text(
                    font,
                    maxLines: 1,
                    overflow: TextOverflow.ellipsis,
                    style: context.txt(13, color: context.faint),
                  ),
                ),
              ],
            ),
            Wrap(
              spacing: 8,
              runSpacing: 8,
              alignment: stack ? WrapAlignment.center : WrapAlignment.start,
              children: [
                chip(Icon(Icons.circle, color: c.primary, size: 16), style),
                chip(
                  Icon(
                    floating
                        ? Icons.dock_rounded
                        : Icons.call_to_action_outlined,
                    size: 16,
                    color: context.faint,
                  ),
                  floating ? tr('悬浮', 'Floating') : tr('固定', 'Docked'),
                ),
                chip(
                  Icon(
                    Icons.format_size_rounded,
                    size: 16,
                    color: context.faint,
                  ),
                  '${(scale * 100).round()}%',
                ),
              ],
            ),
          ],
        );
        return Padding(
          padding: const EdgeInsets.symmetric(vertical: 8),
          child: Flex(
            direction: stack ? Axis.vertical : Axis.horizontal,
            mainAxisSize: MainAxisSize.min,
            mainAxisAlignment: MainAxisAlignment.center,
            spacing: stack ? 12 : 24,
            children: [
              _Phone(floating: floating, glass: glass),
              if (stack) summary else Flexible(child: summary),
            ],
          ),
        );
      },
    );
  }
}

class _Phone extends StatefulWidget {
  const _Phone({required this.floating, required this.glass});

  final bool floating;
  final bool glass;

  @override
  State<_Phone> createState() => _PhoneState();
}

class _PhoneState extends State<_Phone> {
  int _page = 0;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final tabs = [
      (OPodsGlyphs.dashboard, tr('预览仪表盘', 'Preview dashboard')),
      (OPodsGlyphs.control, tr('预览控制', 'Preview controls')),
      (OPodsGlyphs.settings, tr('预览设置', 'Preview settings')),
    ];
    final duration = MediaQuery.disableAnimationsOf(context)
        ? Duration.zero
        : const Duration(milliseconds: 260);

    return RepaintBoundary(
      child: Container(
        width: 126,
        height: 232,
        clipBehavior: Clip.antiAlias,
        decoration: ShapeDecoration(
          color: Theme.of(context).scaffoldBackgroundColor,
          shape: p.AppShape.all(20)
              .copyWith(side: BorderSide(color: context.hair, width: .7)),
          shadows: p.dockShadows(p.ColorScheme.of(context)),
        ),
        child: Stack(
          fit: StackFit.expand,
          children: [
            TweenAnimationBuilder<double>(
              duration: duration,
              curve: Curves.easeOutCubic,
              tween: Tween(end: _page.toDouble()),
              builder: (_, page, _) => CustomPaint(
                painter: _Sketch(
                  colors: c,
                  card: context.card,
                  filled: AppearanceScope.filledOf(context),
                  page: page,
                  floating: widget.floating,
                  glass: widget.glass,
                ),
              ),
            ),
            Align(
              alignment: Alignment.bottomCenter,
              child: SizedBox(
                height: 44,
                child: Row(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    for (final (index, tab) in tabs.indexed)
                      Expanded(
                        child: Semantics(
                          label: tab.$2,
                          button: true,
                          selected: index == _page,
                          child: GestureDetector(
                            key: ValueKey('themePreview.tab.$index'),
                            behavior: HitTestBehavior.opaque,
                            onTap: () => setState(() => _page = index),
                            child: Align(
                              alignment: Alignment(
                                widget.floating ? (1 - index) * .48 : 0,
                                widget.floating ? 0 : .48,
                              ),
                              child: GlyphIcon(
                                tab.$1,
                                size: 12,
                                fill: index == _page ? 1 : 0,
                                color: index == _page
                                    ? c.primary
                                    : context.faint,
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
    );
  }
}

// All coordinates are in the 126 x 232 phone's logical pixels.
class _Sketch extends CustomPainter {
  const _Sketch({
    required this.colors,
    required this.card,
    required this.filled,
    required this.page,
    required this.floating,
    required this.glass,
  });

  final ColorScheme colors;
  final Color card;
  final bool filled;
  final double page;
  final bool floating;
  final bool glass;

  @override
  void paint(Canvas canvas, Size size) {
    final paint = Paint();
    final accent = colors.primary;
    final ink = colors.onSurface.withValues(alpha: .76);
    final line = colors.onSurfaceVariant.withValues(alpha: .44);
    final faint = colors.onSurfaceVariant.withValues(alpha: .14);
    final tint = accent.withValues(alpha: .16);

    void block(
      double x,
      double y,
      double w,
      double h,
      Color color, [
      double r = 8,
    ]) {
      final rect = RRect.fromRectAndRadius(
        Rect.fromLTWH(x, y, w, h),
        Radius.circular(r),
      );
      canvas.drawRRect(rect, paint..color = color);
    }

    void toggle(double x, double y, bool on) {
      block(x, y, 17, 10, on ? accent : faint);
      block(x + (on ? 8.5 : 1.5), y + 1.5, 7, 7, on ? colors.onPrimary : line);
    }

    void rows(double y, int count, {bool controls = false}) {
      block(8, y, 110, count * 24.0 + 4, card);
      for (var i = 0; i < count; i++) {
        final top = y + 7 + 24 * i;
        if (filled) block(14, top, 14, 14, tint, 4);
        block(18, top + 4, 6, 6, accent);
        block(34, top + 5, i.isEven ? 39 : 31, 4, line);
        if (controls) {
          toggle(95, top + 2, i.isEven);
        } else {
          block(96, top + 5, 15, 4, faint);
        }
      }
    }

    void dashboard() {
      block(9, 22, 4, 4, accent);
      block(16, 22, 20, 4, line);
      block(89, 11, 13, 13, card);
      block(105, 11, 13, 13, card);
      // Two rounded buds, with the accent softly reflected behind them.
      final halo = RadialGradient(
        colors: [accent.withValues(alpha: .23), accent.withValues(alpha: 0)],
      );
      canvas.drawRect(
        const Rect.fromLTWH(0, 26, 126, 56),
        Paint()
          ..shader = halo.createShader(const Rect.fromLTWH(35, 26, 56, 56)),
      );
      for (final side in [-1, 1]) {
        canvas.save();
        canvas.translate(63 + 12.0 * side, 50);
        canvas.rotate(-.24 * side);
        block(-4, 0, 8, 19, accent);
        block(-8, -8, 16, 15, accent);
        block(-3, -3, 6, 4, colors.onPrimary.withValues(alpha: .7));
        canvas.restore();
        block(51 + 23.0 * side, 78, 24, 4, line);
      }
      block(54, 78, 18, 4, accent);
      block(8, 94, 110, 54, card);
      block(15, 102, 39, 5, ink);
      block(15, 115, 96, 12, faint);
      block(16, 116, 31, 10, accent);
      block(51, 119, 23, 4, line);
      block(82, 119, 23, 4, line);
      for (var i = 0; i < 4; i++) {
        block(15 + 25.0 * i, 134, 21, 6, i == 3 ? tint : faint);
      }
      for (final x in [8.0, 65.0]) {
        block(x, 153, 53, 38, card);
        block(x + 6, 160, 10, 10, x == 8 ? accent : line, 3);
        toggle(x + 30, 160, x == 8);
        block(x + 6, 179, 25, 4, line);
      }
    }

    for (var i = page.floor(); i <= page.ceil(); i++) {
      canvas.save();
      canvas.translate((i - page) * size.width, 0);
      block(9, 12, i == 0 ? 49 : 35, 6, ink);
      if (i == 0) {
        dashboard();
      } else if (i == 1) {
        block(8, 29, 110, 37, card);
        block(15, 37, 21, 21, tint);
        block(43, 40, 45, 5, ink);
        block(43, 50, 29, 3, line);
        block(8, 73, 110, 58, card);
        for (var k = 0; k < 7; k++) {
          final x = 19 + k * 14.0;
          block(x, 83, 4, 37, faint);
          block(x, 89 + ((k * 13) % 25).toDouble(), 4, 10, accent);
        }
        rows(138, 2, controls: true);
      } else {
        rows(25, 2);
        rows(82, 2, controls: true);
        rows(139, 2);
      }
      canvas.restore();
    }

    if (floating) {
      block(9, 197, 108, 26, glass ? Color.alphaBlend(tint, card) : card, 13);
      if (glass) block(16, 197, 94, 1, colors.onSurface.withValues(alpha: .10));
    } else {
      block(0, 202, 126, 30, card, 0);
    }
    final center = 63 + (page - 1) * (floating ? 35 : 42);
    block(center - 14, floating ? 200 : 207, 28, 20, tint, 10);
  }

  @override
  bool shouldRepaint(_Sketch oldDelegate) =>
      oldDelegate.page != page ||
      oldDelegate.colors != colors ||
      oldDelegate.card != card ||
      oldDelegate.filled != filled ||
      oldDelegate.glass != glass ||
      oldDelegate.floating != floating;
}
