import 'dart:math' as math;
import 'dart:ui' show lerpDouble;

import 'package:material_ui/material_ui.dart';

import '../artwork.dart';
import '../device.dart';
import '../i18n.dart';
import 'playback_effects.dart';
import 'shared.dart';

/// One live mist surface moves from the full screen into the settings preview.
/// The spectrum comes from the same silent sample as the playback settings.
class IntroMist extends StatelessWidget {
  const IntroMist({
    super.key,
    required this.mode,
    required this.style,
    required this.reveal,
    required this.dock,
    required this.compare,
    required this.onCompare,
  });

  final PlaybackEffect mode;
  final int style;
  final double reveal;
  final double dock;
  final double compare;
  final ValueChanged<PlaybackEffect> onCompare;

  @override
  Widget build(BuildContext context) {
    final music = mode == PlaybackEffect.music;
    final off = mode == PlaybackEffect.off;
    final reduced = MediaQuery.disableAnimationsOf(context);
    final c = context.colors;
    return ClipRSuperellipse(
      borderRadius: BorderRadius.circular(dock * 32),
      child: ColoredBox(
        color: context.card.withValues(alpha: dock),
        child: Stack(
          fit: StackFit.expand,
          children: [
            Opacity(
              opacity: lerpDouble(.32, 1, reveal)!,
              child: AmbientGlow(
                online: true,
                hasDevice: true,
                playing: !off,
                example: music,
                style: style,
                ancMode: null,
                primary: c.primary,
                tertiary: c.tertiary,
                dark: context.dark,
                foreground: (motion) => Center(
                  child: Opacity(
                    opacity: reveal,
                    child: SizedBox.square(
                      dimension: lerpDouble(208, 128, dock)!,
                      child: RepaintBoundary(
                        child: CustomPaint(
                          painter: _SoundMark(
                            motion,
                            c.primary,
                            !reduced && !off,
                            off,
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
            if (compare > 0)
              SafeArea(
                minimum: const EdgeInsets.symmetric(horizontal: 26),
                child: Align(
                  alignment: const Alignment(0, .62),
                  child: Opacity(
                    opacity: compare,
                    child: ConstrainedBox(
                      constraints: const BoxConstraints(maxWidth: 320),
                      child: Column(
                        mainAxisSize: MainAxisSize.min,
                        children: [
                          DraggableSegments<PlaybackEffect>(
                            segments: [
                              for (final m in [
                                PlaybackEffect.ambient,
                                PlaybackEffect.music,
                              ])
                                (m, m.label),
                            ],
                            value: mode,
                            onChanged: onCompare,
                          ),
                          const SizedBox(height: 12),
                          Text(
                            music
                                ? tr('示例节奏', 'Sample rhythm')
                                : tr('自然舒展，缓慢流动', 'A gentle, continuous flow'),
                            style: context.txt(14, color: context.faint),
                            textAlign: TextAlign.center,
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                          ),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
            if (dock == 1 && (off || reduced || music))
              Positioned(
                bottom: 14,
                left: 12,
                right: 12,
                child: Text(
                  reduced
                      ? tr('系统已关闭动画', 'System animations are off')
                      : off
                      ? tr('动效已关闭', 'Effects off')
                      : tr('示例节奏', 'Sample rhythm'),
                  style: context.txt(13, color: context.faint),
                  textAlign: TextAlign.center,
                ),
              ),
          ],
        ),
      ),
    );
  }
}

/// A slow ribbon turns into a meter. Each wave travels from the center
/// outwards at the same rate as its corresponding front in the mist shader.
class _SoundMark extends CustomPainter {
  _SoundMark(this.motion, this.color, this.showWaves, this.off)
    : super(repaint: motion);

  final MistMotion motion;
  final Color color;
  final bool showWaves;
  final bool off;

  @override
  void paint(Canvas canvas, Size size) {
    canvas.translate(size.width / 2, size.height / 2);
    canvas.scale(size.width / 200);
    final pen = Paint()
      ..strokeCap = StrokeCap.round
      ..strokeWidth = 4.5;
    final t = motion.time;
    for (var i = -12; i <= 12; i++) {
      final x = i / 12;
      final window = 1 - x * x;
      var height = off ? 0.0 : window * (11 + 8 * math.sin(t * 2.7 + x * 4));
      if (showWaves) {
        for (final wave in motion.waves) {
          if (wave.age >= 1) continue;
          final delta = (x.abs() - wave.age) * 4.8;
          final side = 1 + .45 * wave.x * x.sign;
          height += wave.power * side * math.exp(-delta * delta) * 32 * window;
        }
      }
      height = height.clamp(0.0, 58.0);
      pen.color = color.withValues(
        alpha: (off ? .34 : .98) * (.4 + window * .6),
      );
      canvas.drawLine(Offset(i * 7.5, -height), Offset(i * 7.5, height), pen);
    }
  }

  @override
  bool shouldRepaint(_SoundMark old) =>
      color != old.color ||
      showWaves != old.showWaves ||
      off != old.off ||
      motion != old.motion;
}
