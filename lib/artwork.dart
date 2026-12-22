import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/scheduler.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

/// A packet keeps its launch direction while the spectrum moves on.
class MistWave {
  double age = 1;
  double x = 0;
  double y = 0;
  double _pitch = 0;
  double _strength = 0;

  double get radius => .20 + .42 * age;
  double get focus => 5 + 18 * _pitch;
  double get power {
    final rise = (age * 7).clamp(0.0, 1.0);
    return _strength * rise * rise * (3 - 2 * rise) * (1 - age * age);
  }

  void _launch(double angle, double pitch, double strength) {
    age = 0;
    x = math.cos(angle);
    y = math.sin(angle);
    _pitch = pitch;
    _strength = strength * (1 - .28 * pitch);
  }

  void _advance(double dt) {
    age = math.min(1, age + dt / (.96 - .30 * _pitch));
  }
}

class MistMotion extends ChangeNotifier {
  // Matches MusicSpectrum.levels, in ascending frequency order.
  static const bands = 16;
  static const _turn = 2 * math.pi;
  final waves = List.generate(12, (_) => MistWave(), growable: false);
  final _last = List.filled(bands, 0.0);
  final _since = List.filled(bands, 1.0);
  final _peaks = List.filled(bands, 0.0);
  double _rotation = 0;
  double _silence = 1;
  double time = 0;

  void sample(List<dynamic> levels) {
    if (levels.length != bands) return;
    for (final v in levels) {
      if (v is! num || !v.isFinite || v < 0 || v > 1) return;
    }
    _silence = 0;
    for (var i = 0; i < bands; i++) {
      final energy = (levels[i] as num).toDouble();
      final rise = (energy - _last[i]) * 2.8;
      _last[i] = energy;
      // Give sustained notes a softer follow-through between attacks.
      final sustain = ((_since[i] - .30) * 3).clamp(0.0, .48);
      _peaks[i] = _since[i] < .20
          ? 0
          : (energy - .16).clamp(0.0, .68) * rise.clamp(sustain, 1.0) / .68;
    }

    // Merge neighbouring bins of a single note. Allow simultaneous voices
    // without replacing a wave that is still travelling.
    var sent = 0;
    var active = waves.where((w) => w.age < 1).length;
    for (final wave in waves) {
      if (wave.age < 1) continue;
      var peak = -1;
      // As the field fills, leave room for the next strong accent.
      var best = .16 + .09 * math.max(0, active - 6);
      for (var i = 0; i < bands; i++) {
        if (_peaks[i] > best) {
          best = _peaks[i];
          peak = i;
        }
      }
      if (peak < 0) break;
      final left = peak == 0 ? 0.0 : _peaks[peak - 1];
      final right = peak == bands - 1 ? 0.0 : _peaks[peak + 1];
      final bin = peak + (right - left) / (left + best + right);
      wave._launch(
        math.pi + _rotation + _turn * bin / bands,
        bin / (bands - 1),
        best,
      );
      final start = math.max(0, peak - 1);
      final end = math.min(bands, peak + 2);
      _peaks.fillRange(start, end, 0);
      _since.fillRange(start, end, 0);
      active++;
      if (++sent == 3) break;
    }
  }

  void advance(double dt) {
    time += dt * .70;
    _rotation = (_rotation + dt * _turn / 30) % _turn;
    _silence += dt;
    for (var i = 0; i < bands; i++) {
      _since[i] += dt;
      if (_silence > .18) _last[i] = 0;
    }
    for (final wave in waves) {
      if (wave.age < 1) wave._advance(dt);
    }
    notifyListeners();
  }

  void reset() {
    _last.fillRange(0, bands, 0);
    _since.fillRange(0, bands, 1);
    for (final wave in waves) {
      wave.age = 1;
    }
  }
}

/// Theme-aware card background. Only playback drives a continuous animation.
class AmbientGlow extends StatefulWidget {
  const AmbientGlow({
    super.key,
    required this.online,
    required this.hasDevice,
    required this.playing,
    this.reactiveAddress,
    this.example = false,
    this.foreground,
    this.style = 0,
    required this.ancMode,
    required this.primary,
    required this.tertiary,
    required this.dark,
  });

  final bool online;
  final bool hasDevice;
  final bool playing;
  final String? reactiveAddress;
  final bool example;
  final Widget Function(MistMotion motion)? foreground;
  final int style;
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
  static const _music = EventChannel('opods/music');
  StreamSubscription<dynamic>? _samples;
  String? _address;
  final _example = List.filled(MistMotion.bands, 0.0);
  // Start at a different point in the continuous field on each visit.
  final _motion = MistMotion()..time = math.Random().nextDouble() * 60;
  late final Ticker _ticker = createTicker(_tick);
  Duration _previous = Duration.zero;
  ScrollPosition? _scroll;
  bool _inView = true;
  bool _checkPending = false;
  late final _reveal =
      AnimationController(
        vsync: this,
        duration: const Duration(milliseconds: 720),
        reverseDuration: const Duration(milliseconds: 520),
      )..addStatusListener((status) {
        if (status == AnimationStatus.dismissed) {
          _ticker.stop();
          _motion.reset();
        }
      });

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final scroll = Scrollable.maybeOf(context)?.position;
    if (_scroll != scroll) {
      _scroll?.removeListener(_checkVisibility);
      _scroll = scroll;
      _scroll?.addListener(_checkVisibility);
    }
    _checkVisibility();
    _syncPlayback();
  }

  void _checkVisibility() {
    if (_checkPending || _scroll == null || !widget.playing) return;
    _checkPending = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _checkPending = false;
      if (!mounted) return;
      final box = context.findRenderObject();
      if (box is! RenderBox || !box.hasSize || !box.attached) return;
      final bottom = box.localToGlobal(box.size.bottomLeft(Offset.zero)).dy;
      if (_inView == (bottom > 0)) return;
      _inView = bottom > 0;
      _syncPlayback();
    });
  }

  @override
  void didUpdateWidget(AmbientGlow oldWidget) {
    super.didUpdateWidget(oldWidget);
    // Let the last sample fronts dissipate as the demo returns to ambient.
    // Switching to a real audio source resets the spectrum in _listen.
    if (!oldWidget.example && widget.example) _motion.reset();
    if (oldWidget.playing != widget.playing ||
        oldWidget.reactiveAddress != widget.reactiveAddress ||
        oldWidget.online != widget.online ||
        oldWidget.hasDevice != widget.hasDevice) {
      _checkVisibility();
      _syncPlayback();
    }
  }

  Future<void> _loadShader() async {
    _loading = true;
    try {
      final program = await ui.FragmentProgram.fromAsset('shaders/mist.frag');
      if (!mounted) return;
      setState(() => _shader = program.fragmentShader());
      _syncPlayback();
    } catch (error) {
      debugPrint('Playback glow unavailable: $error');
    } finally {
      _loading = false;
    }
  }

  void _tick(Duration elapsed) {
    final delta = elapsed - _previous;
    // Keep the model at its own refresh rate. Drift can update more slowly.
    final interval = _address == null && !widget.example ? 49500 : 33000;
    if (delta.inMicroseconds < interval) return;
    _previous = elapsed;
    if (widget.example && _address == null) {
      // A silent phrase for previews only. Never simulate a
      // device's spectrum when actual playback is in progress.
      const notes = [5, 7, 8, 10, 9, 7, 6, 4];
      final beat = elapsed.inMicroseconds / 550000;
      final index = beat.floor() % notes.length;
      final phase = beat % 1;
      _example.fillRange(0, _example.length, 0);
      if (index.isEven) _example[1] = .96 * math.exp(-7 * phase);
      _example[notes[index]] = .82 * math.exp(-2.6 * phase);
      if (phase >= .5) _example[13] = .76 * math.exp(-10 * (phase - .5));
      _motion.sample(_example);
    }
    _motion.advance((delta.inMicroseconds / 1e6).clamp(0.0, .10));
  }

  void _listen(String? address) {
    if (_address == address) return;
    _address = address;
    unawaited(_samples?.cancel());
    _samples = null;
    if (address != null || widget.playing) _motion.reset();
    if (address == null) return;
    _samples = _music
        .receiveBroadcastStream(address)
        .listen(
          (event) {
            if (_address == address && event is List) _motion.sample(event);
          },
          onError: (Object _) {
            // A missing spectrum naturally decays back to ambient flow.
          },
        );
  }

  void _syncPlayback() {
    final visible =
        _inView &&
        TickerMode.valuesOf(context).enabled &&
        !MediaQuery.disableAnimationsOf(context);
    final playing = widget.playing && widget.online && widget.hasDevice;
    _listen(
      visible && playing && _shader != null ? widget.reactiveAddress : null,
    );
    if (!visible) {
      _ticker.stop();
      _reveal.value = 0;
    } else if (playing) {
      if (_shader == null) {
        if (!_loading) _loadShader();
        return;
      }
      if (!_ticker.isActive) {
        _previous = Duration.zero;
        _ticker.start();
      }
      if (!_reveal.isForwardOrCompleted) _reveal.forward();
    } else if (_reveal.isForwardOrCompleted) {
      _reveal.reverse();
    }
  }

  @override
  void dispose() {
    _scroll?.removeListener(_checkVisibility);
    _listen(null);
    _reveal.dispose();
    _ticker.dispose();
    _motion.dispose();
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
                  : _MistPainter(_shader!, _motion, widget),
            ),
          ),
        ),
        if (widget.foreground case final build?) build(_motion),
      ],
    );
  }
}

class _MistPainter extends CustomPainter {
  _MistPainter(this.shader, this.motion, AmbientGlow glow)
    : dark = glow.dark,
      style = glow.style,
      keyColor = _light(glow.primary, -8, glow.dark),
      fillColor = _light(glow.tertiary, 22, glow.dark),
      super(repaint: motion);

  final ui.FragmentShader shader;
  final MistMotion motion;
  final int style;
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
      ..setFloat(2, motion.time)
      ..setFloat(3, dark ? 1 : 0)
      ..setFloat(4, keyColor.r)
      ..setFloat(5, keyColor.g)
      ..setFloat(6, keyColor.b)
      ..setFloat(7, fillColor.r)
      ..setFloat(8, fillColor.g)
      ..setFloat(9, fillColor.b)
      ..setFloat(10, style.toDouble());
    // Each group of four rays uses five vec4 uniforms. Clear only the
    // last group's unused powers. Ambient frames skip all three groups.
    var count = 0;
    for (final wave in motion.waves) {
      if (wave.age >= 1) continue;
      final base = 12 + (count ~/ 4) * 20 + count % 4;
      shader
        ..setFloat(base, wave.x)
        ..setFloat(base + 4, wave.y)
        ..setFloat(base + 8, wave.radius)
        ..setFloat(base + 12, wave.focus)
        ..setFloat(base + 16, wave.power);
      count++;
    }
    shader.setFloat(11, count.toDouble());
    while (count % 4 != 0) {
      shader.setFloat(28 + (count ~/ 4) * 20 + count % 4, 0);
      count++;
    }
    canvas.drawRect(Offset.zero & size, Paint()..shader = shader);
  }

  @override
  bool shouldRepaint(_MistPainter oldDelegate) =>
      shader != oldDelegate.shader ||
      style != oldDelegate.style ||
      dark != oldDelegate.dark ||
      keyColor != oldDelegate.keyColor ||
      fillColor != oldDelegate.fillColor;
}
