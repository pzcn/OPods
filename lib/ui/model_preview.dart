import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:math' as math;
import 'dart:ui' as ui;

import 'package:flutter/physics.dart';
import 'package:flutter/scheduler.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';
import '../turntable.dart';
import 'shared.dart';

part 'model_inspector.dart';

typedef _ModelFrame = ({int? texture, ui.Image? image});

/// The dashboard and the inspector share a pose, a single decoder and the
/// current GPU texture or decoded WebP frame for the entire device session.
class HeroModelController extends ChangeNotifier {
  static const _channel = MethodChannel('opods/model');
  static const double homePitch3d = math.pi / 12;

  String? _product;
  int? _color;
  bool _auto = true;
  int _revision = -1;
  int _renderSize = 768;

  int? _textureId;
  Turntable? _turntable;
  String? _turntablePath;
  List<String> _files = [];
  bool _loading = false;
  bool _failed = false;
  bool _inspecting = false;
  bool _disposed = false;
  int _generation = 0;

  final _origin = GlobalKey();
  final _visual = GlobalKey();
  final _frame = ValueNotifier<_ModelFrame?>(null);
  bool _decoding = false;

  ui.Image? _prefetchFrame;
  int _prefetchStep = -1;
  bool _prefetching = false;
  int _visibleStep = -1;
  double _visibleYaw = double.nan;
  double _visiblePitch = double.nan;
  double turns = 0;
  double pitch = homePitch3d;

  static double _normalizeYaw(double turns) {
    var wrapped = turns - turns.floorToDouble();
    if (wrapped < 1e-9 || 1.0 - wrapped < 1e-9) wrapped = 0.0;
    return wrapped * math.pi * 2;
  }

  int _targetStep(Turntable model) =>
      (turns * model.length).round() % model.length;
  double get _targetYaw => _normalizeYaw(turns);
  bool get _dirty {
    if (_textureId != null) {
      return _visibleYaw.isNaN ||
          (_targetYaw - _visibleYaw).abs() > 1e-6 ||
          (pitch - _visiblePitch).abs() > 1e-6;
    }
    final model = _turntable;
    return model != null && _visibleStep != _targetStep(model);
  }

  bool get hasModel => _textureId != null || _turntable != null;
  bool get loading => _loading;
  bool get failed => _failed;
  bool get inspecting => _inspecting;
  bool get _canRetry =>
      !_loading && _product != null && _color != null && _auto;

  void sync({
    required String? product,
    required int? color,
    required bool auto,
    required int revision,
    required int renderSize,
  }) {
    final cleanProduct = product?.trim().toUpperCase();
    final validProduct = cleanProduct != null && cleanProduct.isNotEmpty
        ? cleanProduct
        : null;
    final clampedSize = renderSize.clamp(320, 1280);
    final keyChanged =
        validProduct != _product || color != _color || revision != _revision;
    final enabledNow = auto && !_auto && !hasModel && !_loading;

    _renderSize = clampedSize;
    _auto = auto;

    if (!keyChanged && !enabledNow) return;

    _product = validProduct;
    _color = color;
    _revision = revision;
    if (keyChanged) {
      turns = 0;
      pitch = homePitch3d;
    }

    if (validProduct == null || color == null) {
      _generation++;
      _release();
      _files = [];
      _loading = false;
      _failed = false;
      _notify();
      return;
    }

    unawaited(_load(force: false));
  }

  void _beginInspect() {
    if (_inspecting) return;
    _inspecting = true;
    _notify();
  }

  void _endInspect() {
    if (!_inspecting) return;
    _inspecting = false;
    // A route removed without a final animation tick must also leave the
    // model level, even when automatic rotation is disabled.
    if (pitch != homePitch3d) {
      pitch = homePitch3d;
      unawaited(_requestFrame());
    }
    _notify();
  }

  Future<void> _load({required bool force}) async {
    final generation = ++_generation;
    final product = _product;
    final color = _color;
    if (product == null || color == null) return;

    _release();
    _loading = true;
    _failed = false;
    _notify();

    List<String>? paths;
    try {
      paths = await Devices.endpoint.invokeListMethod<String>(
        'modelFetch',
        jsonEncode({'product': product, 'color': color, 'force': force}),
      );
    } on Exception {
      // Static artwork remains usable when the model endpoint is unavailable.
    }
    if (_disposed || generation != _generation) return;
    _files = [...?paths];
    await _next(generation: generation);
  }

  Future<void> _next({int? generation}) async {
    final token = generation ?? _generation;
    _release();
    var attempted = false;
    while (_files.isNotEmpty && !_disposed && token == _generation) {
      final file = _files.removeAt(0);
      attempted = true;
      try {
        if (file.endsWith('.mesh')) {
          final id = await _channel.invokeMethod<int>('open', {
            'path': file,
            'size': _renderSize,
          });
          if (id == null) continue;
          if (_disposed || token != _generation) {
            await _close(id);
            return;
          }
          _textureId = id;
        } else if (file.endsWith('.webp')) {
          final data = await File(file).readAsBytes();
          if (_disposed || token != _generation) return;
          _turntable = Turntable.parse(data);
          _turntablePath = file;
        } else {
          continue;
        }
        break;
      } on Exception {
        // Try the next declared representation in the verified package.
      }
    }
    if (_disposed || token != _generation) return;
    _loading = false;
    _failed = (attempted || generation == null) && !hasModel;
    _notify();
    unawaited(_requestFrame());
  }

  Future<void> _saveWebpStill(String path, ui.Image image) async {
    final first = image.clone();
    try {
      final version = await _channel.invokeMethod<String>('webpStillVersion', {
        'path': path,
      });
      if (version == null || _disposed) return;
      final png = await first.toByteData(format: ui.ImageByteFormat.png);
      if (png == null || _disposed) return;
      await _channel.invokeMethod<void>('saveWebpStill', {
        'path': path,
        'version': version,
        'png': png.buffer.asUint8List(png.offsetInBytes, png.lengthInBytes),
      });
    } on Exception {
      // A missing thumbnail must never disable rotation.
    } finally {
      first.dispose();
    }
  }

  Future<void> _prefetchWebp(Turntable model, int nextStep) async {
    if (_prefetching ||
        _prefetchStep == nextStep ||
        _disposed ||
        model != _turntable) {
      return;
    }
    _prefetching = true;
    try {
      final codec = await ui.instantiateImageCodec(model.frame(nextStep));
      final ui.FrameInfo frame;
      try {
        frame = await codec.getNextFrame();
      } finally {
        codec.dispose();
      }
      if (_disposed || model != _turntable || _visibleStep == nextStep) {
        frame.image.dispose();
        return;
      }
      _prefetchFrame?.dispose();
      _prefetchFrame = frame.image;
      _prefetchStep = nextStep;
    } on Exception {
      // Fall back to on-demand decode on the next step.
    } finally {
      _prefetching = false;
    }
  }

  Future<void> _requestFrame() async {
    if (_disposed || _decoding || !_dirty) return;
    _decoding = true;
    try {
      while (!_disposed && _dirty) {
        final model = _turntable;
        final texture = _textureId;
        try {
          if (model == null && texture != null) {
            final yaw = _targetYaw;
            final targetPitch = pitch;
            await _channel.invokeMethod<void>('pose', {
              'id': texture,
              'yaw': yaw,
              'pitch': targetPitch,
            });
            if (_disposed || texture != _textureId) continue;
            _visibleYaw = yaw;
            _visiblePitch = targetPitch;
            if (_frame.value == null) {
              _frame.value = (texture: texture, image: null);
            }
            continue;
          }
          if (model != null) {
            final step = _targetStep(model);
            ui.Image decoded;
            if (_prefetchStep == step && _prefetchFrame != null) {
              decoded = _prefetchFrame!;
              _prefetchFrame = null;
              _prefetchStep = -1;
            } else {
              final codec = await ui.instantiateImageCodec(model.frame(step));
              final ui.FrameInfo frame;
              try {
                frame = await codec.getNextFrame();
              } finally {
                codec.dispose();
              }
              if (_disposed || model != _turntable) {
                frame.image.dispose();
                continue;
              }
              decoded = frame.image;
            }
            final old = _frame.value?.image;
            _visibleStep = step;
            _frame.value = (texture: null, image: decoded);
            if (step == 0 && _turntablePath != null) {
              unawaited(_saveWebpStill(_turntablePath!, decoded));
              _turntablePath = null;
            }
            old?.dispose();
            unawaited(_prefetchWebp(model, (step + 1) % model.length));
          }
        } on Exception {
          if (_disposed || model != _turntable || texture != _textureId) {
            continue;
          }
          unawaited(_next());
          return;
        }
      }
    } finally {
      _decoding = false;
    }
  }

  void _release() {
    final image = _frame.value?.image;
    _frame.value = null;
    image?.dispose();
    _prefetchFrame?.dispose();
    _prefetchFrame = null;
    _prefetchStep = -1;
    _visibleStep = -1;
    _visibleYaw = double.nan;
    _visiblePitch = double.nan;
    final id = _textureId;
    _textureId = null;
    _turntable = null;
    _turntablePath = null;
    if (id != null) unawaited(_close(id));
  }

  Future<void> _close(int id) async {
    try {
      await _channel.invokeMethod<void>('close', {'id': id});
    } on PlatformException {
      // Activity may have already released the native surface.
    } on MissingPluginException {
      // Headless widget tests without a platform renderer.
    }
  }

  void _notify() {
    if (!_disposed) notifyListeners();
  }

  @override
  void dispose() {
    _disposed = true;
    _generation++;
    _release();
    _frame.dispose();
    super.dispose();
  }
}

/// The dashboard hosts the live model until the inspector takes over.
/// Suspend auto-spin when hidden, offline, backgrounded or being inspected.
class HeroModelStage extends StatefulWidget {
  const HeroModelStage({
    super.key,
    required this.controller,
    required this.image,
    required this.online,
    required this.autoSpin,
    required this.fallback,
    this.interactive = true,
    this.onTap,
    this.semanticLabel,
    this.hitboxKey,
  });

  final HeroModelController controller;
  final String? image;
  final bool online;
  final bool autoSpin;
  final Widget fallback;
  final bool interactive;
  final VoidCallback? onTap;
  final String? semanticLabel;
  final Key? hitboxKey;

  Widget returnFlight(Animation<double> animation) =>
      _ModelReturnFlight(stage: this, animation: animation);

  @override
  State<HeroModelStage> createState() => _HeroModelStageState();
}

class _HeroModelStageState extends State<HeroModelStage>
    with TickerProviderStateMixin, WidgetsBindingObserver {
  // ~20 deg/s (18s/rev) for continuous 60-120fps Filament 3D rendering.
  static const double _spinTurnsPerSecond = 1.0 / 18.0;
  static const Duration _spinRamp = Duration(milliseconds: 650);
  static const Duration _resumeDelay = Duration(milliseconds: 2200);

  late final AnimationController _fling =
      AnimationController.unbounded(vsync: this)
        ..addListener(_onFlingTick)
        ..addStatusListener(_onFlingStatus);

  late final Ticker _spinTicker = createTicker(_onSpinTick);

  Timer? _resumeTimer;
  Duration? _lastSpinElapsed;
  Duration _spinElapsed = Duration.zero;

  bool _wasInspecting = false;

  ScrollPosition? _scrollPosition;
  bool _visibilityCheckScheduled = false;
  bool _inViewport = true;
  bool _dragging = false;
  bool _appResumed = true;

  double get _activeSpinTurnsPerSecond {
    final model = widget.controller._turntable;
    if (model == null) return _spinTurnsPerSecond;
    // Keep discrete WebP turntables smooth (~14-16 fps) instead of stepping
    // like a slideshow at the slower continuous 3D speed.
    final minSmoothSpeed = 16.0 / model.length;
    final authoredSlowSpeed = model.duration.inMilliseconds > 0
        ? 1000.0 / (model.duration.inMilliseconds * 1.4)
        : minSmoothSpeed;
    return math.max(
      _spinTurnsPerSecond,
      math.min(minSmoothSpeed, authoredSlowSpeed).clamp(1.0 / 12.0, 1.0 / 3.5),
    );
  }

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    widget.controller.addListener(_onControllerChanged);
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (ModalRoute.isCurrentOf(context) == false) _stopMotion();
    final nextPos = Scrollable.maybeOf(context)?.position;
    if (nextPos != _scrollPosition) {
      _scrollPosition?.removeListener(_scheduleVisibilityCheck);
      _scrollPosition = nextPos;
      _scrollPosition?.addListener(_scheduleVisibilityCheck);
    }
    _scheduleVisibilityCheck();
    _syncSpin();
  }

  @override
  void didUpdateWidget(HeroModelStage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.controller != widget.controller) {
      oldWidget.controller.removeListener(_onControllerChanged);
      widget.controller.addListener(_onControllerChanged);
    }
    _syncSpin();
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    final resumed = state == AppLifecycleState.resumed;
    if (resumed == _appResumed) return;
    _appResumed = resumed;
    _syncSpin();
  }

  @override
  void dispose() {
    _scrollPosition?.removeListener(_scheduleVisibilityCheck);
    _scrollPosition = null;
    _resumeTimer?.cancel();
    _spinTicker.dispose();
    _fling.dispose();
    widget.controller.removeListener(_onControllerChanged);
    WidgetsBinding.instance.removeObserver(this);
    super.dispose();
  }

  void _scheduleVisibilityCheck() {
    if (_visibilityCheckScheduled || !mounted) return;
    _visibilityCheckScheduled = true;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      _visibilityCheckScheduled = false;
      _updateViewportVisibility();
    });
  }

  void _updateViewportVisibility() {
    if (!mounted) return;
    final renderObject = context.findRenderObject();
    if (renderObject is! RenderBox ||
        !renderObject.hasSize ||
        !renderObject.attached) {
      return;
    }
    final height = renderObject.size.height;
    if (height <= 0) return;
    final top = renderObject.localToGlobal(Offset.zero).dy;
    final bottom = top + height;
    final viewHeight = MediaQuery.sizeOf(context).height;
    final visibleHeight = (math.min(bottom, viewHeight) - math.max(top, 0.0))
        .clamp(0.0, height);
    final visible = (visibleHeight / height) > 0.15;
    if (visible != _inViewport) {
      _inViewport = visible;
      _syncSpin();
    }
  }

  void _onControllerChanged() {
    if (!mounted) return;
    final returnedFromInspect = _wasInspecting && !widget.controller.inspecting;
    _wasInspecting = widget.controller.inspecting;
    if (widget.controller.inspecting || !widget.controller.hasModel) {
      _dragging = false;
      _stopMotion();
    } else if (returnedFromInspect) {
      _scheduleResumeSpin();
    } else {
      _syncSpin();
    }
    setState(() {});
  }

  void _stopMotion() {
    _resumeTimer?.cancel();
    _resumeTimer = null;
    if (_spinTicker.isActive) _spinTicker.stop();
    _lastSpinElapsed = null;
    _spinElapsed = Duration.zero;
    if (_fling.isAnimating) _fling.stop();
  }

  void _scheduleResumeSpin() {
    _resumeTimer?.cancel();
    if (!_canSpinBase) return;
    _resumeTimer = Timer(_resumeDelay, () {
      _resumeTimer = null;
      if (mounted) _syncSpin();
    });
  }

  bool get _canSpinBase {
    if (!mounted) return false;
    final c = widget.controller;
    if (!widget.autoSpin ||
        !_inViewport ||
        !c.hasModel ||
        c.inspecting ||
        !_appResumed) {
      return false;
    }
    if (MediaQuery.disableAnimationsOf(context)) return false;
    if (ModalRoute.of(context)?.isCurrent == false) return false;
    return true;
  }

  void _syncSpin() {
    final shouldSpin =
        _canSpinBase &&
        !_dragging &&
        !_fling.isAnimating &&
        _resumeTimer == null;
    if (shouldSpin) {
      if (!_spinTicker.isActive) {
        _lastSpinElapsed = null;
        _spinElapsed = Duration.zero;
        _spinTicker.start();
      }
    } else {
      if (_spinTicker.isActive) _spinTicker.stop();
      _lastSpinElapsed = null;
      _spinElapsed = Duration.zero;
    }
  }

  void _onSpinTick(Duration elapsed) {
    final prev = _lastSpinElapsed;
    _lastSpinElapsed = elapsed;
    if (prev == null) return;
    final delta = elapsed - prev;
    if (delta <= Duration.zero) return;
    _spinElapsed += delta;
    final rampT = (_spinElapsed.inMicroseconds / _spinRamp.inMicroseconds)
        .clamp(0.0, 1.0);
    final ease = Curves.easeInOut.transform(rampT);
    final dtSec = (delta.inMicroseconds / 1e6).clamp(0.0, 0.1);
    widget.controller.turns += dtSec * _activeSpinTurnsPerSecond * ease;
    widget.controller._requestFrame();
  }

  void _onFlingTick() {
    widget.controller.turns = _fling.value;
    widget.controller._requestFrame();
  }

  void _onFlingStatus(AnimationStatus status) {
    if (status == AnimationStatus.completed ||
        status == AnimationStatus.dismissed) {
      if (!_dragging) _scheduleResumeSpin();
    }
  }

  void _onDragStart() {
    if (!widget.controller.hasModel || widget.controller.inspecting) return;
    _dragging = true;
    _stopMotion();
  }

  void _onDragUpdate(double dx, double width) {
    if (!_dragging || width <= 0 || !widget.controller.hasModel) return;
    widget.controller.turns += dx / width;
    widget.controller._requestFrame();
  }

  void _onDragEnd(double velocityPxPerSec, double width) {
    if (!_dragging) return;
    _dragging = false;
    if (!widget.controller.hasModel || width <= 0) {
      _scheduleResumeSpin();
      return;
    }
    final velocity = velocityPxPerSec / width;
    if (velocity.abs() < 0.15 || MediaQuery.disableAnimationsOf(context)) {
      _scheduleResumeSpin();
      return;
    }
    _fling.value = widget.controller.turns;
    _fling.animateWith(
      FrictionSimulation(0.002, widget.controller.turns, velocity.clamp(-3, 3)),
    );
  }

  @override
  Widget build(BuildContext context) {
    final c = widget.controller;
    // Leave the source laid out so even a resized viewport has a return target.
    return SizedBox.expand(
      key: c._origin,
      child: c.inspecting ? null : _inlineModel(c),
    );
  }

  Widget _inlineModel(HeroModelController c) {
    final visual = ProductVisual(
      key: c._visual,
      controller: c,
      image: widget.image,
      fallback: widget.fallback,
      online: widget.online,
    );
    if (!widget.interactive || (!c.hasModel && widget.onTap == null)) {
      return visual;
    }
    return Semantics(
      label: widget.semanticLabel,
      child: LayoutBuilder(
        builder: (context, bounds) => GestureDetector(
          key: widget.hitboxKey,
          behavior: HitTestBehavior.opaque,
          onTap: widget.onTap,
          onHorizontalDragStart: c.hasModel ? (_) => _onDragStart() : null,
          onHorizontalDragUpdate: c.hasModel
              ? (d) => _onDragUpdate(d.delta.dx, bounds.maxWidth)
              : null,
          onHorizontalDragEnd: c.hasModel
              ? (d) =>
                    _onDragEnd(d.velocity.pixelsPerSecond.dx, bounds.maxWidth)
              : null,
          onHorizontalDragCancel: c.hasModel
              ? () => _onDragEnd(0, bounds.maxWidth)
              : null,
          child: visual,
        ),
      ),
    );
  }
}

/// Use the dashboard's live frame while shrinking, then hand off at the nearest
/// full turn. The dashboard retains ownership of the texture and gestures.
class _ModelReturnFlight extends StatefulWidget {
  const _ModelReturnFlight({required this.stage, required this.animation});
  final HeroModelStage stage;
  final Animation<double> animation;

  @override
  State<_ModelReturnFlight> createState() => _ModelReturnFlightState();
}

class _ModelReturnFlightState extends State<_ModelReturnFlight> {
  late final _model = widget.stage.controller;
  late final _generation = _model._generation;
  late final _start = _model.turns;

  @override
  void initState() {
    super.initState();
    widget.animation.addListener(_align);
    _align();
  }

  void _align() {
    if (_model._disposed || _generation != _model._generation) return;
    final t = Curves.easeInOut.transform(
      (widget.animation.value / .85).clamp(0.0, 1.0),
    );
    _model.turns = ui.lerpDouble(_start, _start.roundToDouble(), t)!;
    unawaited(_model._requestFrame());
  }

  @override
  void dispose() {
    widget.animation.removeListener(_align);
    _align();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => ProductVisual(
    controller: _model,
    image: widget.stage.image,
    fallback: widget.stage.fallback,
    online: widget.stage.online,
  );
}

/// The list, the flight and the live view share framing, shadow and opacity.
class ProductVisual extends StatelessWidget {
  const ProductVisual({
    super.key,
    this.controller,
    required this.image,
    required this.fallback,
    required this.online,
    this.scale = 1,
  });
  final double scale;
  final HeroModelController? controller;
  final String? image;
  final Widget fallback;
  final bool online;

  @override
  Widget build(BuildContext context) {
    final model = controller;
    if (model == null) return _render(context, null);
    return ValueListenableBuilder(
      valueListenable: model._frame,
      builder: (context, frame, _) => _render(context, frame),
    );
  }

  Widget _render(BuildContext context, _ModelFrame? frame) {
    final asset = image;
    final hasArtwork = asset != null && asset.isNotEmpty;
    final dark = context.dark;
    return Stack(
      fit: StackFit.expand,
      alignment: Alignment.center,
      children: [
        if (frame != null || hasArtwork)
          Positioned.fill(
            bottom: 2,
            child: FractionallySizedBox(
              widthFactor: .72,
              heightFactor: .72,
              alignment: Alignment.bottomCenter,
              child: Transform.scale(
                scaleY: .14,
                alignment: Alignment.bottomCenter,
                child: DecoratedBox(
                  decoration: BoxDecoration(
                    gradient: RadialGradient(
                      colors: [
                        Colors.black.withValues(alpha: dark ? .44 : .18),
                        Colors.transparent,
                      ],
                    ),
                  ),
                ),
              ),
            ),
          ),
        // Never composite the product artwork over a decoded frame. They
        // can have different orientations, silhouettes and canvas margins.
        Transform.scale(
          scale: frame == null ? 1 : scale,
          child: Opacity(
            opacity: online || controller?.inspecting == true ? 1 : .76,
            child: frame == null
                ? hasArtwork
                      ? Image.file(
                          File(asset),
                          key: ValueKey(asset),
                          fit: BoxFit.contain,
                          excludeFromSemantics: true,
                          filterQuality: FilterQuality.medium,
                          errorBuilder: (_, _, _) => fallback,
                        )
                      : fallback
                : RepaintBoundary(
                    child: frame.texture != null
                        ? Texture(textureId: frame.texture!)
                        : RawImage(
                            image: frame.image,
                            fit: BoxFit.contain,
                            filterQuality: FilterQuality.medium,
                          ),
                  ),
          ),
        ),
      ],
    );
  }
}
