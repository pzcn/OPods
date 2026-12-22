import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:material_ui/material_ui.dart';

/// Theme-aware card background. Only playback drives a continuous animation.
class AmbientGlow extends StatefulWidget {
  const AmbientGlow({
    super.key,
    required this.online,
    required this.hasDevice,
    required this.playing,
    required this.ancMode,
    required this.primary,
    required this.tertiary,
    required this.dark,
  });

  final bool online;
  final bool hasDevice;
  final bool playing;
  final int? ancMode;
  final Color primary;
  final Color tertiary;
  final bool dark;

  @override
  State<AmbientGlow> createState() => _AmbientGlowState();
}

class _AmbientGlowState extends State<AmbientGlow>
    with TickerProviderStateMixin {
  ui.FragmentShader? _shader;
  bool _loading = false;
  late final _phase = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 10400),
  );
  late final _reveal =
      AnimationController(
        vsync: this,
        duration: const Duration(milliseconds: 720),
        reverseDuration: const Duration(milliseconds: 520),
      )..addStatusListener((status) {
        if (status == AnimationStatus.dismissed) _phase.stop();
      });

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _syncPlayback();
  }

  @override
  void didUpdateWidget(AmbientGlow oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.playing != widget.playing ||
        oldWidget.online != widget.online ||
        oldWidget.hasDevice != widget.hasDevice) {
      _syncPlayback();
    }
  }

  Future<void> _loadShader() async {
    _loading = true;
    try {
      final program = await ui.FragmentProgram.fromAsset('shaders/aurora.frag');
      if (!mounted) return;
      setState(() => _shader = program.fragmentShader());
      _syncPlayback();
    } catch (error) {
      debugPrint('Playback glow unavailable: $error');
    } finally {
      _loading = false;
    }
  }

  void _syncPlayback() {
    if (MediaQuery.disableAnimationsOf(context)) {
      _reveal.value = 0;
    } else if (widget.playing && widget.online && widget.hasDevice) {
      if (_shader == null) {
        if (!_loading) _loadShader();
        return;
      }
      if (!_phase.isAnimating) _phase.repeat();
      if (!_reveal.isForwardOrCompleted) _reveal.forward();
    } else if (_reveal.isForwardOrCompleted) {
      _reveal.reverse();
    }
  }

  @override
  void dispose() {
    _reveal.dispose();
    _phase.dispose();
    _shader?.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final (intensity, tint) = switch (widget.ancMode) {
      _ when !widget.hasDevice => (0.68, 0.42),
      _ when !widget.online => (0.36, 0.28),
      2 || 6 => (0.96, 0.68),
      7 || 10 => (1.0, 0.52),
      4 => (1.0, 0.28),
      3 || 5 || 8 => (0.92, 0.34),
      _ => (0.88, 0.44),
    };
    final alpha = (widget.dark ? 0.28 : 0.20) * intensity;
    final main = Color.lerp(widget.primary, widget.tertiary, tint * 0.32)!;
    final accent = Color.lerp(
      widget.tertiary,
      widget.primary,
      (1 - tint) * 0.30,
    )!;

    Widget glow(Alignment center, Color color) => AnimatedContainer(
      duration: const Duration(milliseconds: 520),
      curve: Curves.easeOutCubic,
      decoration: BoxDecoration(
        gradient: RadialGradient(
          center: center,
          radius: 0.78,
          colors: [
            color.withValues(alpha: alpha),
            color.withValues(alpha: 0),
          ],
        ),
      ),
    );

    return Stack(
      fit: StackFit.expand,
      children: [
        glow(const Alignment(-0.58, -0.12), main),
        glow(const Alignment(0.64, 0.12), accent),
        FadeTransition(
          opacity: _reveal.drive(CurveTween(curve: Curves.easeInOut)),
          child: RepaintBoundary(
            child: CustomPaint(
              willChange: _shader != null,
              painter: _shader == null
                  ? null
                  : _AuroraPainter(_shader!, _phase, widget),
            ),
          ),
        ),
      ],
    );
  }
}

class _AuroraPainter extends CustomPainter {
  _AuroraPainter(this.shader, this.phase, AmbientGlow glow)
    : dark = glow.dark,
      keyColor = _light(glow.primary, -8, glow.dark),
      fillColor = _light(glow.tertiary, 22, glow.dark),
      super(repaint: phase);

  final ui.FragmentShader shader;
  final Animation<double> phase;
  final bool dark;
  final Color keyColor;
  final Color fillColor;

  // Preserve neutral palettes while lifting dark Material accent colors.
  static Color _light(Color color, double shift, bool dark) {
    final hsl = HSLColor.fromColor(color);
    return hsl
        .withHue((hsl.hue + shift) % 360)
        .withSaturation((hsl.saturation * 1.8).clamp(0.0, 0.78))
        .withLightness(dark ? 0.45 : 0.56)
        .toColor();
  }

  @override
  void paint(Canvas canvas, Size size) {
    if (size.isEmpty) return;
    shader
      ..setFloat(0, size.width)
      ..setFloat(1, size.height)
      ..setFloat(2, phase.value * math.pi * 2)
      ..setFloat(3, dark ? 1 : 0)
      ..setFloat(4, keyColor.r)
      ..setFloat(5, keyColor.g)
      ..setFloat(6, keyColor.b)
      ..setFloat(7, fillColor.r)
      ..setFloat(8, fillColor.g)
      ..setFloat(9, fillColor.b);
    canvas.drawRect(Offset.zero & size, Paint()..shader = shader);
  }

  @override
  bool shouldRepaint(_AuroraPainter oldDelegate) =>
      shader != oldDelegate.shader ||
      dark != oldDelegate.dark ||
      keyColor != oldDelegate.keyColor ||
      fillColor != oldDelegate.fillColor;
}
