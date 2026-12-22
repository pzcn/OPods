import 'dart:ui' as ui;

import 'package:flutter/physics.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import '../turntable.dart';

/// Local WebP preview for the debug settings. Drag one width for a full turn.
class TurntableView extends StatefulWidget {
  const TurntableView({super.key, required this.model});

  final Turntable model;

  @override
  State<TurntableView> createState() => _TurntableViewState();
}

class _TurntableViewState extends State<TurntableView>
    with SingleTickerProviderStateMixin {
  late final _turns = AnimationController.unbounded(vsync: this)
    ..addListener(_requestFrame)
    ..addStatusListener((_) => setState(() {}));

  ui.Image? _image;
  int _visible = -1;
  bool _decoding = false;
  bool _failed = false;
  bool _started = false;

  int get _index =>
      (_turns.value * widget.model.length).round() % widget.model.length;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (!_started) {
      _started = true;
      _requestFrame();
      if (!MediaQuery.disableAnimationsOf(context)) _play();
    } else if (MediaQuery.disableAnimationsOf(context)) {
      _turns.stop();
    }
  }

  @override
  void didUpdateWidget(TurntableView oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.model == widget.model) return;
    _image?.dispose();
    _image = null;
    _visible = -1;
    _failed = false;
    _turns.value = 0;
  }

  @override
  void dispose() {
    _turns.dispose();
    _image?.dispose();
    super.dispose();
  }

  void _play() {
    setState(() {
      _turns.animateTo(_turns.value + 1, duration: widget.model.duration);
    });
  }

  void _stop() {
    if (_turns.isAnimating) setState(() => _turns.stop());
  }

  void _reset() {
    _stop();
    final current = _turns.value;
    if (MediaQuery.disableAnimationsOf(context)) {
      _turns.value = 0;
    } else {
      _turns.animateTo(
        current.roundToDouble(),
        duration: const Duration(milliseconds: 320),
        curve: Curves.easeOutCubic,
      );
    }
  }

  void _fling(double velocity) {
    if (velocity.abs() < .15 || MediaQuery.disableAnimationsOf(context)) return;
    _turns.animateWith(
      FrictionSimulation(.002, _turns.value, velocity.clamp(-3, 3)),
    );
  }

  // Keep one decode in flight. Fast scrubbing skips intermediate angles instead
  // of growing a queue of bitmaps or decoding the whole movie up front.
  Future<void> _requestFrame() async {
    if (_decoding || _failed || _visible == _index) return;
    _decoding = true;
    try {
      while (mounted && _visible != _index) {
        final model = widget.model;
        try {
          final index = _index;
          final codec = await ui.instantiateImageCodec(model.frame(index));
          final ui.FrameInfo frame;
          try {
            frame = await codec.getNextFrame();
          } finally {
            codec.dispose();
          }
          if (!mounted || widget.model != model) {
            frame.image.dispose();
            continue;
          }
          final old = _image;
          setState(() {
            _image = frame.image;
            _visible = index;
          });
          old?.dispose();
        } on Exception {
          if (!mounted || widget.model != model) continue;
          _turns.stop();
          setState(() => _failed = true);
          return;
        }
      }
    } finally {
      _decoding = false;
    }
  }

  @override
  Widget build(BuildContext context) {
    if (_failed) {
      return Center(child: Text(tr('无法显示模型', 'Can’t display model')));
    }
    final playing = _turns.isAnimating;
    final degrees = _visible < 0 ? 0 : _visible * 360 ~/ widget.model.length;
    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        AspectRatio(
          aspectRatio: 1,
          child: LayoutBuilder(
            builder: (context, bounds) => Semantics(
              label: tr('360° 视图', '360° view'),
              value: '$degrees°',
              increasedValue: '${(degrees + 30) % 360}°',
              decreasedValue: '${(degrees - 30) % 360}°',
              onIncrease: () => _turns.value += 1 / 12,
              onDecrease: () => _turns.value -= 1 / 12,
              child: GestureDetector(
                behavior: HitTestBehavior.opaque,
                onHorizontalDragStart: (_) => _stop(),
                onHorizontalDragUpdate: (d) =>
                    _turns.value += d.delta.dx / bounds.maxWidth,
                onHorizontalDragEnd: (d) =>
                    _fling(d.velocity.pixelsPerSecond.dx / bounds.maxWidth),
                child: RepaintBoundary(
                  child: _image == null
                      ? const Center(child: p.ActivityIndicator())
                      : RawImage(image: _image, fit: BoxFit.contain),
                ),
              ),
            ),
          ),
        ),
        Row(
          mainAxisAlignment: MainAxisAlignment.center,
          spacing: 16,
          children: [
            p.IconButton.filled(
              tooltip: playing
                  ? tr('暂停旋转', 'Pause rotation')
                  : tr('旋转一周', 'Rotate once'),
              iconSize: 24,
              onPressed: playing ? _stop : _play,
              icon: Icon(
                playing ? Icons.pause_rounded : Icons.play_arrow_rounded,
              ),
            ),
            p.IconButton(
              tooltip: tr('回到正面', 'Reset view'),
              iconSize: 24,
              onPressed: _reset,
              icon: const Icon(Icons.restart_alt_rounded),
            ),
          ],
        ),
      ],
    );
  }
}
