part of 'model_preview.dart';

Rect? _modelBounds(HeroModelController controller, NavigatorState navigator) {
  final source = controller._origin.currentContext?.findRenderObject();
  final overlay = navigator.overlay?.context.findRenderObject();
  if (source is! RenderBox ||
      !source.attached ||
      !source.hasSize ||
      overlay is! RenderBox ||
      !overlay.attached) {
    return null;
  }
  final origin = source.localToGlobal(Offset.zero, ancestor: overlay);
  return origin.isFinite ? origin & source.size : null;
}

Future<void> openModelInspector(
  BuildContext context,
  Devices d,
  HeroModelController controller, {
  required String product,
  required int color,
}) async {
  if (controller.inspecting || ModalRoute.of(context)?.isCurrent == false) {
    return;
  }
  final nav = Navigator.of(context);
  final origin = _modelBounds(controller, nav);
  if (origin == null) return;
  final session = d.session;
  bool matches() =>
      d.session == session &&
      d.hasCurrentDevice &&
      d.displayProduct == product &&
      d.displayColor == color;

  final route = _ModelInspectRoute(
    model: controller,
    origin: origin,
    image: d.artworkFor(product, color)?['path'] as String?,
    hasColors: d.artworkChoicesFor(product, color).length > 1,
    reducedMotion: MediaQuery.disableAnimationsOf(context),
    barrierLabel: MaterialLocalizations.of(context).modalBarrierDismissLabel,
  );
  void checkDevice() {
    if (matches() || !route.isActive) return;
    // A different headset must never inherit the old overlay or its gestures.
    nav.removeRoute(route);
  }

  controller._beginInspect();
  d.addListener(checkDevice);
  bool? chooseColor;
  try {
    chooseColor = await nav.push(route);
    await route.completed;
  } finally {
    d.removeListener(checkDevice);
    controller._endInspect();
  }
  if (chooseColor == true && context.mounted && matches()) {
    openArtworkColorSheet(context, d);
  }
}

/// A transparent route keeps the dashboard in place, including its scroll
/// position. Only the keyed visual travels; the backdrop never contains it.
class _ModelInspectRoute extends PopupRoute<bool> {
  _ModelInspectRoute({
    required this.model,
    required this.origin,
    required this.image,
    required this.hasColors,
    required this.reducedMotion,
    required this.barrierLabel,
  });

  final HeroModelController model;
  final Rect origin;
  final String? image;
  final bool hasColors;
  final bool reducedMotion;
  @override
  final String barrierLabel;
  @override
  bool get barrierDismissible => true;
  @override
  Color? get barrierColor => null;
  @override
  Duration get transitionDuration =>
      reducedMotion ? Duration.zero : const Duration(milliseconds: 400);
  @override
  Duration get reverseTransitionDuration =>
      reducedMotion ? Duration.zero : const Duration(milliseconds: 310);

  @override
  void install() {
    super.install();
    animation!.addStatusListener(_returnVisual);
  }

  void _returnVisual(AnimationStatus status) {
    // Waiting until route.completed would leave one frame without the model.
    if (status == AnimationStatus.dismissed && !isCurrent) model._endInspect();
  }

  @override
  void dispose() {
    animation!.removeStatusListener(_returnVisual);
    super.dispose();
  }

  @override
  Widget buildPage(
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
  ) => _Inspector(route: this);
}

class _Inspector extends StatefulWidget {
  const _Inspector({required this.route});
  final _ModelInspectRoute route;

  @override
  State<_Inspector> createState() => _InspectorState();
}

class _InspectorState extends State<_Inspector> with TickerProviderStateMixin {
  _ModelInspectRoute get route => widget.route;
  HeroModelController get model => route.model;
  late final _turns =
      AnimationController.unbounded(vsync: this, value: model.turns)
        ..addListener(_draw)
        ..addStatusListener((_) => setState(() {}));
  late final _reset = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 320),
  )..addListener(_resetFrame);

  double _zoom = 1;
  double _inspectPitch = HeroModelController.homePitch3d;
  double _startZoom = 1;
  double _startPitch = 0;
  double _startTurns = 0;
  bool _pinching = false;

  double get _expansion =>
      Curves.easeInOutCubic.transform(route.animation!.value);

  @override
  void initState() {
    super.initState();
    route.animation!
      ..addListener(_renderPose)
      ..addStatusListener(_onTransition);
  }

  @override
  void dispose() {
    route.animation!
      ..removeListener(_renderPose)
      ..removeStatusListener(_onTransition);
    _turns.dispose();
    _reset.dispose();
    super.dispose();
  }

  void _onTransition(AnimationStatus status) {
    if (status == AnimationStatus.reverse) _stop();
  }

  void _draw() {
    if (!model.hasModel || !model.inspecting || !route.isCurrent) return;
    model.turns = _turns.value;
    _renderPose();
  }

  void _renderPose() {
    // A popped route is no longer current, but still owns the live texture
    // until the shrinking animation reaches the dashboard.
    if (!model.inspecting || !model.hasModel) return;
    model.pitch = ui.lerpDouble(
      HeroModelController.homePitch3d,
      _inspectPitch,
      _expansion,
    )!;
    unawaited(model._requestFrame());
  }

  void _stop() {
    _reset.stop();
    if (_turns.isAnimating) setState(_turns.stop);
  }

  void _togglePlay() {
    if (_turns.isAnimating) {
      _stop();
      return;
    }
    _reset.stop();
    setState(() {
      _turns.animateTo(
        _turns.value + 1,
        duration: model._turntable?.duration ?? const Duration(seconds: 7),
      );
    });
  }

  void _resetPose() {
    _stop();
    _startZoom = _zoom;
    _startPitch = _inspectPitch;
    _startTurns = _turns.value;
    if (route.reducedMotion) {
      _reset.value = 1;
    } else {
      _reset.forward(from: 0);
    }
  }

  void _resetFrame() {
    final t = Curves.easeOutCubic.transform(_reset.value);
    _inspectPitch = ui.lerpDouble(
      _startPitch,
      HeroModelController.homePitch3d,
      t,
    )!;
    _turns.value = ui.lerpDouble(_startTurns, _startTurns.roundToDouble(), t)!;
    setState(() => _zoom = ui.lerpDouble(_startZoom, 1, t)!);
  }

  void _rotate(ScaleUpdateDetails details, double size) {
    if (details.pointerCount > 1) {
      _pinching = true;
      setState(() => _zoom = (_startZoom * details.scale).clamp(1.0, 2.5));
      return;
    }
    if (_pinching) return;
    final delta = details.focalPointDelta / size;
    if (model._textureId != null) {
      _inspectPitch = (_inspectPitch + delta.dy * math.pi).clamp(-1.35, 1.35);
    }
    _turns.value += delta.dx;
  }

  void _release(ScaleEndDetails details, double size) {
    if (_pinching || route.reducedMotion || details.pointerCount > 0) return;
    final velocity = details.velocity.pixelsPerSecond.dx / size;
    if (velocity.abs() >= .15) {
      _turns.animateWith(
        FrictionSimulation(.002, _turns.value, velocity.clamp(-3, 3)),
      );
    }
  }

  Widget _stage(double side, Widget child) {
    return GestureDetector(
      key: const ValueKey('modelInspectStage'),
      behavior: HitTestBehavior.opaque,
      onDoubleTap: model.hasModel ? _resetPose : null,
      onScaleStart: !model.hasModel
          ? null
          : (details) {
              _stop();
              _startZoom = _zoom;
              _pinching = details.pointerCount > 1;
            },
      onScaleUpdate: model.hasModel ? (d) => _rotate(d, side) : null,
      onScaleEnd: model.hasModel ? (d) => _release(d, side) : null,
      child: !model.hasModel
          ? child
          : AnimatedBuilder(
              animation: _turns,
              child: child,
              builder: (context, child) {
                final degrees = (_turns.value * 360).round() % 360;
                void step(double by) {
                  _stop();
                  _turns.value += by;
                }

                return Semantics(
                  label: tr('360° 视图', '360° view'),
                  value: '$degrees°',
                  increasedValue: '${(degrees + 30) % 360}°',
                  decreasedValue: '${(degrees - 30) % 360}°',
                  onIncrease: () => step(1 / 12),
                  onDecrease: () => step(-1 / 12),
                  child: child,
                );
              },
            ),
    );
  }

  Widget _tools(BuildContext context, {required bool vertical}) {
    final playing = _turns.isAnimating;
    final actions = Flex(
      direction: vertical ? Axis.vertical : Axis.horizontal,
      mainAxisSize: MainAxisSize.min,
      spacing: 4,
      children: [
        if (model.hasModel) ...[
          p.IconButton(
            tooltip: playing
                ? tr('暂停旋转', 'Pause rotation')
                : tr('旋转一周', 'Rotate once'),
            iconSize: 25,
            onPressed: _togglePlay,
            icon: Icon(
              playing ? Icons.pause_rounded : Icons.play_arrow_rounded,
            ),
          ),
          p.IconButton(
            tooltip: tr('回到正面', 'Reset view'),
            onPressed: _resetPose,
            icon: const Icon(Icons.restart_alt_rounded),
          ),
        ] else if (model.loading)
          const Padding(
            padding: EdgeInsets.all(14),
            child: p.ActivityIndicator(),
          )
        else if (model._canRetry)
          p.TextButton(
            onPressed: () => model._load(force: true),
            child: Text(tr('重新加载模型', 'Reload model')),
          ),
        if (route.hasColors)
          p.IconButton(
            tooltip: tr('切换配色', 'Change color'),
            onPressed: () => Navigator.of(context).pop(true),
            icon: const Icon(Icons.palette_outlined),
          ),
      ],
    );
    if (actions.children.isEmpty) return const SizedBox.shrink();
    final scheme = p.ColorScheme.of(context);
    final content = Padding(
      padding: EdgeInsets.symmetric(
        horizontal: vertical ? 5 : 8,
        vertical: vertical ? 8 : 5,
      ),
      child: actions,
    );
    return p.LiquidGlassScope.of(context)
        ? p.LiquidGlass(
            style: p.LiquidGlassStyle.menu(scheme),
            shadows: p.dockShadows(scheme),
            child: content,
          )
        : p.Surface(
            shape: p.AppShape.full,
            color: p.SurfaceLevel.floatingOf(scheme).colorOf(scheme),
            elevation: 3,
            child: content,
          );
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: model,
    builder: (context, _) {
      if (!model.inspecting) return const SizedBox.shrink();
      final padding = MediaQuery.paddingOf(context);
      final dark = context.dark;
      return LayoutBuilder(
        builder: (context, constraints) {
          final size = constraints.biggest;
          final center = size.center(Offset.zero);
          final landscape = size.width > size.height;
          final edge = landscape ? padding.right + 16 : padding.bottom + 24;
          final short = size.shortestSide;
          final side = math.max(
            1.0,
            math.min(short * .88, size.longestSide - 2 * (edge + 66)),
          );
          final target = Rect.fromCenter(
            center: center,
            width: side * _zoom,
            height: side * _zoom,
          );
          final source =
              _modelBounds(model, Navigator.of(context)) ?? route.origin;
          final tools = _tools(context, vertical: landscape);
          return AnimatedBuilder(
            animation: route.animation!,
            child: tools,
            builder: (context, actions) {
              final t = _expansion;
              final rect = Rect.lerp(source, target, t)!;
              final reveal = const Interval(
                .5,
                1,
                curve: Curves.easeOut,
              ).transform(t);
              final blur = 18.0 * t;
              return Stack(
                fit: StackFit.expand,
                children: [
                  IgnorePointer(
                    child: BackdropFilter(
                      enabled: blur > .01,
                      filter: ui.ImageFilter.blur(sigmaX: blur, sigmaY: blur),
                      child: ColoredBox(
                        color: Colors.black.withValues(
                          alpha: (dark ? .28 : .15) * t,
                        ),
                      ),
                    ),
                  ),
                  Positioned.fromRect(
                    rect: rect,
                    child: _stage(
                      side,
                      _ModelVisual(
                        key: model._visual,
                        controller: model,
                        image: route.image,
                        online: true,
                        // Leave the soft shadow on the stage. Compensate for
                        // the transparent margins around the actual earbuds.
                        scale: 1 + .32 * t,
                        fallback: const Center(
                          child: Icon(Icons.earbuds_outlined, size: 72),
                        ),
                      ),
                    ),
                  ),
                  Positioned(
                    top: landscape ? padding.top + 8 : null,
                    left: landscape ? null : padding.left + 12,
                    right: landscape ? edge : padding.right + 12,
                    bottom: landscape ? padding.bottom + 8 : edge,
                    child: IgnorePointer(
                      ignoring: reveal < .95,
                      child: Opacity(
                        opacity: reveal,
                        child: Transform.translate(
                          offset:
                              (landscape
                                  ? const Offset(14, 0)
                                  : const Offset(0, 14)) *
                              (1 - reveal),
                          child: Center(child: actions),
                        ),
                      ),
                    ),
                  ),
                ],
              );
            },
          );
        },
      );
    },
  );
}
