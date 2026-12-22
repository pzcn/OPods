import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/scheduler.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';

/// One outgoing front. Its radius never depends on the next spectrum sample.
class MistWave {
  double age = 1;
  double _strength = 0;
  double get power => _strength * math.min(1, age * 10) * (1 - age * age);
}

/// Integrate velocities and advance independent wave fronts. The shader
/// never receives the instantaneous spectrum as a position or a scale.
class MistMotion extends ChangeNotifier {
  double time = 0;
  double bass = 0;
  double level = 0;
  double mid = 0;
  double high = 0;
  double pulse = 0;
  double tone = .5;
  double _center = .5;
  double get melody => ((tone - _center) * 2.9).clamp(-1.0, 1.0);
  double leftAngle = 0;
  double rightAngle = 0;
  double music = 0;
  final waves = List.generate(4, (_) => MistWave(), growable: false);
  int _nextWave = 0;
  double _sinceWave = 1;
  double _lastOnset = 0;
  double _low = 0;
  double _full = 0;
  double _body = 0;
  double _air = 0;
  double _attack = 0;
  double _tone = .5;
  double _age = 1;

  void sample(
    double low,
    double full,
    double body,
    double air, {
    double onset = 0,
    double position = .5,
  }) {
    if (!low.isFinite ||
        !full.isFinite ||
        !body.isFinite ||
        !air.isFinite ||
        !onset.isFinite ||
        !position.isFinite) {
      return;
    }
    final previousLow = _low;
    _low = low.clamp(0.0, 1.0);
    _full = full.clamp(0.0, 1.0);
    _body = body.clamp(0.0, 1.0);
    _air = air.clamp(0.0, 1.0);
    // Keep the strongest hit between frames. Small spectral changes should
    // move the texture, not trigger a new expansion.
    _attack = math.max(_attack, ((onset - .16) / .84).clamp(0.0, 1.0));
    // One front per leading edge. Four slots at 210 ms spacing let a
    // previous wave finish its 820 ms journey even during a drum roll.
    final rise = _low - previousLow;
    final strike = onset > .34 && _lastOnset <= .34;
    if (_sinceWave >= .21 && (strike || rise > .28)) {
      final strength = math.max(onset, rise * 1.5).clamp(0.0, 1.0);
      waves[_nextWave]
        ..age = 0
        .._strength = strength * (.52 + .48 * _low);
      _nextWave = (_nextWave + 1) % waves.length;
      _sinceWave = 0;
    }
    _lastOnset = onset;
    _tone = position.clamp(0.0, 1.0);
    _age = 0;
  }

  void advance(double dt) {
    _age += dt;
    _sinceWave += dt;
    for (final wave in waves) {
      wave.age = math.min(1, wave.age + dt / .82);
    }
    if (_age > .18) {
      _low = _full = _body = _air = _attack = 0;
      _lastOnset = 0;
      _tone = .5;
    }
    double follow(double from, double to, double attack, double release) =>
        to + (from - to) * math.exp(-dt / (to > from ? attack : release));
    // Spread a transient over several frames, letting nearby hits blend.
    pulse = follow(pulse, _attack, .08, .19);
    _attack *= math.exp(-dt / .095);
    final change = follow(tone, _tone, .14, .14) - tone;
    tone += change.clamp(-1.2 * dt, 1.2 * dt);
    // Follow a phrase relative to the song's register, including bass-heavy tracks.
    _center = follow(_center, tone, 1.5, 1.5);
    bass = follow(bass, _low, .076, .24);
    level = follow(level, _full, .10, .35);
    mid = follow(mid, _body, .13, .42);
    high = follow(high, _air, .095, .29);
    // Let a rising phrase drive the right eddy, a falling one the left.
    // Both keep turning after a beat instead of springing back to zero.
    final drive = .36 * level + .46 * mid + 2.4 * pulse;
    leftAngle += dt * (drive * (1 - .72 * melody) + .65 * bass);
    rightAngle += dt * (drive * (1 + .72 * melody) + .52 * high);
    // Background drift is independent of beats and recedes during music.
    music = follow(music, _age <= .18 ? 1 : 0, .36, .5);
    time += dt * (.70 - .55 * music);
    notifyListeners();
  }

  void reset() {
    _low = _full = _body = _air = _attack = pulse = 0;
    _tone = tone = _center = .5;
    bass = level = mid = high = _lastOnset = 0;
    _age = _sinceWave = 1;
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
        if (status == AnimationStatus.dismissed) _ticker.stop();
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
      // A silent phrase for the settings preview only. Never simulate a
      // device's spectrum when actual playback is in progress.
      const notes = [.24, .39, .67, .55, .78, .65, .43, .34];
      final beat = elapsed.inMicroseconds / 550000;
      final phase = beat % 1.0;
      final kick = math.exp(-7 * phase);
      _motion.sample(
        .78 * kick,
        .34 + .52 * kick,
        .56,
        .29 * kick,
        onset: phase < .075 ? .9 : 0,
        position: notes[beat.floor() % notes.length],
      );
    }
    _motion.advance((delta.inMicroseconds / 1e6).clamp(0.0, .10));
  }

  void _listen(String? address) {
    if (_address == address) return;
    _address = address;
    unawaited(_samples?.cancel());
    _samples = null;
    if (address == null) {
      _motion.sample(0, 0, 0, 0);
      return;
    }
    _motion.reset();
    _samples = _music.receiveBroadcastStream(address).listen((event) {
      if (_address != address) return;
      if (event case [
        num low,
        num full,
        num mid,
        num high,
        num attack,
        num tone,
      ]) {
        _motion.sample(
          low.toDouble(),
          full.toDouble(),
          mid.toDouble(),
          high.toDouble(),
          onset: attack.toDouble(),
          position: tone.toDouble(),
        );
      }
    }, onError: (Object _) => _motion.reset());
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
      ..setFloat(10, style.toDouble())
      ..setFloat(11, motion.leftAngle)
      ..setFloat(12, motion.rightAngle)
      ..setFloat(13, motion.music);
    for (final (i, wave) in motion.waves.indexed) {
      shader
        ..setFloat(14 + i, wave.age)
        ..setFloat(18 + i, wave.power);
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
