import 'dart:ui' show lerpDouble;

import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../app_info.dart';
import '../device.dart';
import '../i18n.dart';
import 'app_mark.dart';
import 'backup.dart';
import 'intro_mist.dart';
import 'onboarding_access.dart';
import 'playback_effects.dart';
import 'quick_guide.dart';
import 'shared.dart';

enum _Step { welcome, appearance, access, guide }

/// With no next page this is a deliberate replay from debug settings.
class Onboarding extends StatefulWidget {
  const Onboarding({super.key, required this.d, this.nextPage});
  final Devices d;
  final WidgetBuilder? nextPage;

  @override
  State<Onboarding> createState() => _OnboardingState();
}

class _OnboardingState extends State<Onboarding>
    with SingleTickerProviderStateMixin {
  Devices get d => widget.d;
  final _scroll = ScrollController();
  late final _film = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 5600),
  );
  var _step = _Step.welcome;
  late PlaybackEffect _mode = d.playbackEffect;
  PlaybackEffect? _comparison;
  bool _busy = false;
  bool _restored = false;
  bool _forward = true;
  bool _returning = false;
  bool _skipping = false;
  double _transitionFrom = 0;
  double _transitionCompare = 0;

  @override
  void dispose() {
    _film.dispose();
    _scroll.dispose();
    super.dispose();
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    if (MediaQuery.disableAnimationsOf(context) && _film.isAnimating) {
      _film.value = _returning ? 0 : 1;
      _returning = false;
      _skipping = false;
    }
  }

  double _introCompare(double t) {
    final compareIn = const Interval(
      .055,
      .155,
      curve: Curves.easeOutCubic,
    ).transform(t);
    final compareOut =
        1 - const Interval(.72, .79, curve: Curves.easeInCubic).transform(t);
    return compareIn * compareOut;
  }

  void _start() {
    setState(() {
      _step = _Step.appearance;
      _comparison = null;
      _restored = false;
      _forward = true;
      _returning = false;
      _skipping = false;
    });
    if (MediaQuery.disableAnimationsOf(context)) {
      _film.value = 1;
    } else {
      _film.forward(from: _film.value.clamp(0.0, 0.14));
    }
  }

  void _skipPreview() {
    if (_skipping || _film.value >= 1) return;
    if (MediaQuery.disableAnimationsOf(context)) {
      setState(() => _skipping = false);
      _film.value = 1;
      return;
    }
    final from = _film.value;
    setState(() {
      _skipping = true;
      _returning = false;
      _transitionFrom = from;
      _transitionCompare = _introCompare(from);
    });
    _film
        .animateTo(
          1,
          duration: const Duration(milliseconds: 340),
          curve: Curves.easeInOutCubic,
        )
        .whenComplete(() {
          if (mounted && _skipping) setState(() => _skipping = false);
        });
  }

  void _back() {
    if (_busy) return;
    final reduced = MediaQuery.disableAnimationsOf(context);
    final prev = _step;
    final from = _film.value;
    final next = switch (_step) {
      _Step.welcome || _Step.appearance => _Step.welcome,
      _Step.access => _restored ? _Step.welcome : _Step.appearance,
      _Step.guide => _Step.access,
    };
    setState(() {
      _forward = false;
      _skipping = false;
      _step = next;
      if (next == _Step.welcome && prev == _Step.appearance && !reduced) {
        _returning = true;
        _transitionFrom = from;
        _transitionCompare = _introCompare(from);
      } else if (next == _Step.welcome) {
        _returning = false;
        _film.value = 0;
        if (_scroll.hasClients) _scroll.jumpTo(0);
      }
    });
    if (next == _Step.welcome && prev == _Step.appearance && !reduced) {
      if (_scroll.hasClients && _scroll.offset > 0) {
        _scroll.animateTo(
          0,
          duration: const Duration(milliseconds: 240),
          curve: Curves.easeOutCubic,
        );
      }
      _film
          .animateTo(
            0,
            duration: Duration(milliseconds: from >= .765 ? 420 : 340),
            curve: Curves.easeInOutCubic,
          )
          .whenComplete(() {
            if (mounted && _step == _Step.welcome) {
              setState(() => _returning = false);
            }
          });
    }
  }

  Future<void> _finish() async {
    if (_busy) return;
    final page = widget.nextPage;
    final nav = Navigator.of(context);
    if (page == null) {
      nav.pop();
      return;
    }
    setState(() => _busy = true);
    await d.request('completeOnboarding');
    if (!mounted) return;
    nav.pushReplacement(
      PageRouteBuilder<void>(
        transitionDuration: MediaQuery.disableAnimationsOf(context)
            ? Duration.zero
            : const Duration(milliseconds: 320),
        pageBuilder: (context, _, _) => page(context),
        transitionsBuilder: (_, a, _, child) =>
            FadeTransition(opacity: a, child: child),
      ),
    );
  }

  Future<void> _applyAppearance() async {
    if (_busy) return;
    setState(() => _busy = true);
    final applied = await d.setPlaybackEffect(_mode);
    if (!mounted) return;
    if (!applied) {
      _mode = PlaybackEffect.ambient;
      await d.setPlaybackEffect(_mode);
      if (!mounted) return;
      ScaffoldMessenger.of(context).showSnackBar(
        SnackBar(
          content: Text(
            tr(
              '未获得录音权限，已使用自由流动',
              'Microphone access denied. Using Ambient instead.',
            ),
          ),
        ),
      );
    }
    setState(() {
      _busy = false;
      _forward = true;
      _step = _Step.access;
    });
  }

  Key get _pageKey => switch (_step) {
    _Step.welcome || _Step.appearance => const ValueKey('onboarding-showcase'),
    _Step.access => const ValueKey('onboarding-access'),
    _Step.guide => const ValueKey('onboarding-guide'),
  };

  @override
  Widget build(BuildContext context) {
    final reduced = MediaQuery.disableAnimationsOf(context);
    final atStart = _step == _Step.welcome;
    final activeKey = _pageKey;
    final page = switch (_step) {
      _Step.welcome || _Step.appearance => ListenableBuilder(
        key: const ValueKey('onboarding-showcase'),
        listenable: Listenable.merge([d, _film]),
        builder: (context, _) => LayoutBuilder(builder: _showcase),
      ),
      _Step.access => _access(),
      _Step.guide => QuickGuide(
        key: const ValueKey('onboarding-guide'),
        onBack: _back,
        onDone: _finish,
      ),
    };
    return PopScope(
      canPop: atStart && !_busy,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop && !atStart && page is! QuickGuide) _back();
      },
      child: Scaffold(
        body: SafeArea(
          top: false,
          bottom: false,
          child: AnimatedSwitcher(
            duration: reduced
                ? Duration.zero
                : const Duration(milliseconds: 360),
            switchInCurve: Curves.easeOutCubic,
            switchOutCurve: Curves.easeInCubic,
            transitionBuilder: (child, animation) {
              if (reduced) return child;
              final incoming = child.key == activeKey;
              final dx = incoming
                  ? (_forward ? .08 : -.08)
                  : (_forward ? -.05 : .05);
              return FadeTransition(
                opacity: animation,
                child: SlideTransition(
                  position: Tween(
                    begin: Offset(dx, 0),
                    end: Offset.zero,
                  ).animate(animation),
                  child: incoming
                      ? ScaleTransition(
                          scale: Tween(begin: .985, end: 1.0).animate(animation),
                          child: child,
                        )
                      : child,
                ),
              );
            },
            child: page,
          ),
        ),
      ),
    );
  }

  Widget _bar(String title, VoidCallback onSkip, {double reveal = 1}) => Row(
    children: [
      IgnorePointer(
        ignoring: reveal < 1,
        child: Opacity(
          opacity: reveal,
          child: p.IconButton(
            tooltip: MaterialLocalizations.of(context).backButtonTooltip,
            onPressed: _back,
            icon: const Icon(Icons.arrow_back_rounded),
          ),
        ),
      ),
      Expanded(
        child: Opacity(
          opacity: reveal,
          child: Text(
            title,
            style: context.txt(21, weight: FontWeight.w700),
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
          ),
        ),
      ),
      p.TextButton(
        style: p.ButtonStyle.from(foregroundColor: context.faint),
        onPressed: onSkip,
        child: Text(tr('跳过', 'Skip')),
      ),
    ],
  );

  Widget _primary(String label, VoidCallback action) => SizedBox(
    height: 54,
    width: double.infinity,
    child: p.FilledButton(
      onPressed: _busy ? null : action,
      child: Text(
        label,
        style: const TextStyle(fontSize: 17, fontWeight: FontWeight.w600),
      ),
    ),
  );

  Widget _access() => SafeArea(
    key: const ValueKey('onboarding-access'),
    child: Center(
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 528),
        child: Column(
          children: [
            Padding(
              padding: const EdgeInsets.symmetric(horizontal: 10),
              child: SizedBox(
                height: 56,
                child: _bar(tr('权限与服务', 'Permissions & services'), _finish),
              ),
            ),
            Expanded(
              child: ListView(
                padding: const EdgeInsets.fromLTRB(20, 12, 20, 20),
                children: [OnboardingAccess(d: d)],
              ),
            ),
            Padding(
              padding: const EdgeInsets.fromLTRB(24, 10, 24, 20),
              child: _primary(
                tr('继续', 'Continue'),
                () => setState(() {
                  _forward = true;
                  _step = _Step.guide;
                }),
              ),
            ),
          ],
        ),
      ),
    ),
  );

  Widget _showcase(BuildContext context, BoxConstraints bounds) {
    final t = _film.value;
    final reduced = MediaQuery.disableAnimationsOf(context);
    final welcome = _step == _Step.welcome;
    final insets = MediaQuery.paddingOf(context);
    final returnP = _returning && _transitionFrom > 0
        ? (t / _transitionFrom).clamp(0.0, 1.0)
        : 0.0;
    final returnDocked = _returning && _transitionFrom >= .765;
    final skipP = _skipping && _transitionFrom < 1
        ? ((t - _transitionFrom) / (1 - _transitionFrom)).clamp(0.0, 1.0)
        : 1.0;
    final reveal = _returning
        ? (returnDocked
              ? const Interval(0, .55, curve: Curves.easeOutCubic)
              : const Interval(0, .85, curve: Curves.easeOutCubic))
            .transform(returnP)
        : _skipping
        ? 1.0
        : const Interval(0, .13, curve: Curves.easeOutCubic).transform(t);
    final markReveal = _returning
        ? (returnDocked
              ? reveal
              : const Interval(
                  .15,
                  .95,
                  curve: Curves.easeOutCubic,
                ).transform(returnP))
        : _skipping
        ? 1.0
        : const Interval(.032, .145, curve: Curves.easeOutCubic).transform(t);
    final compareIn = const Interval(
      .055,
      .155,
      curve: Curves.easeOutCubic,
    ).transform(t);
    final compareOut =
        1 - const Interval(.72, .79, curve: Curves.easeInCubic).transform(t);
    final double compare;
    final double compareSlide;
    final double compareScale;
    if (_returning) {
      if (returnDocked) {
        compare = 0.0;
        compareSlide = 0.0;
        compareScale = 1.0;
      } else {
        final fade = const Interval(
          .35,
          1,
          curve: Curves.easeInCubic,
        ).transform(returnP);
        compare = _transitionCompare * fade;
        compareSlide = 24 * (1 - fade);
        compareScale = lerpDouble(.95, 1.0, fade)!;
      }
    } else if (_skipping) {
      final fade =
          1 - const Interval(0, .38, curve: Curves.easeInCubic).transform(skipP);
      compare = _transitionCompare * fade;
      compareSlide = 16 * (1 - fade);
      compareScale = lerpDouble(.96, 1.0, fade)!;
    } else {
      compare = compareIn * compareOut;
      compareSlide = 32 * (1 - compareIn) + 16 * (1 - compareOut);
      compareScale = lerpDouble(.93, 1.0, compareIn)!;
    }
    final skipIn = _skipping
        ? 1.0
        : const Interval(.02, .075, curve: Curves.easeOutCubic).transform(t);
    final dock = _returning
        ? (returnDocked
              ? const Interval(
                  .15,
                  .95,
                  curve: Curves.easeInOutCubic,
                ).transform(returnP)
              : 0.0)
        : _skipping
        ? const Interval(
            .05,
            .88,
            curve: Curves.easeInOutCubicEmphasized,
          ).transform(skipP)
        : const Interval(
            .765,
            .965,
            curve: Curves.easeInOutCubicEmphasized,
          ).transform(t);
    final settings = _returning
        ? (returnDocked
              ? const Interval(
                  .55,
                  1,
                  curve: Curves.easeInCubic,
                ).transform(returnP)
              : 0.0)
        : _skipping
        ? const Interval(.32, 1, curve: Curves.easeOutCubic).transform(skipP)
        : const Interval(.884, 1, curve: Curves.easeOutCubic).transform(t);
    final welcomeT = _returning
        ? (returnP / (returnDocked ? .55 : .85)).clamp(0.0, 1.0) * .105
        : _skipping
        ? .105
        : t;
    final width = (bounds.maxWidth - 48).clamp(0.0, 480.0);
    final height = (bounds.maxHeight * .27).clamp(150.0, 245.0);
    final demoMode =
        _comparison ??
        (t < .38 ? PlaybackEffect.ambient : PlaybackEffect.music);
    final mode = (!_skipping && compare > 0) ? demoMode : _mode;
    final ready = !welcome && !_skipping && t == 1;
    final bottom = insets.bottom + 20;
    return Stack(
      fit: StackFit.expand,
      children: [
        Padding(
          padding: EdgeInsets.only(bottom: settings > 0 ? bottom + 64 : 0),
          child: SingleChildScrollView(
            controller: _scroll,
            physics: ready ? null : const NeverScrollableScrollPhysics(),
            child: Column(
              children: [
                SizedBox(height: (insets.top + 64) * dock),
                SizedBox(
                  width: lerpDouble(bounds.maxWidth, width, dock),
                  height: lerpDouble(bounds.maxHeight, height, dock),
                  child: IntroMist(
                    mode: welcome ? PlaybackEffect.ambient : mode,
                    style: d.mistStyle,
                    reveal: reveal,
                    markReveal: markReveal,
                    dock: dock,
                    compare: compare,
                    compareSlide: compareSlide,
                    compareScale: compareScale,
                    onCompare: (mode) => setState(() {
                      _comparison = mode;
                      _mode = mode;
                    }),
                  ),
                ),
                if (settings > 0)
                  IgnorePointer(
                    ignoring: !ready || _busy,
                    child: Opacity(
                      opacity: settings,
                      child: Transform.translate(
                        offset: Offset(0, reduced ? 0 : 64 * (1 - settings)),
                        child: Transform.scale(
                          scale: reduced ? 1.0 : lerpDouble(.97, 1.0, settings)!,
                          alignment: Alignment.topCenter,
                          child: SizedBox(width: width, child: _appearance()),
                        ),
                      ),
                    ),
                  ),
                if (settings > 0) const SizedBox(height: 24),
              ],
            ),
          ),
        ),
        if (reveal < 1)
          IgnorePointer(
            ignoring: !welcome || _returning,
            child: _welcome(width, welcomeT, reduced),
          ),
        if (!welcome)
          Positioned(
            top: 0,
            left: 0,
            right: 0,
            child: ColoredBox(
              color: ready
                  ? Theme.of(context).scaffoldBackgroundColor
                  : Colors.transparent,
              child: Padding(
                padding: EdgeInsets.only(top: insets.top),
                child: Center(
                  child: SizedBox(
                    width: width + 28,
                    height: 56,
                    child: Opacity(
                      opacity: reduced ? 1.0 : skipIn,
                      child: Transform.translate(
                        offset: Offset(0, reduced ? 0 : -10 * (1 - skipIn)),
                        child: _bar(
                          tr('个性化设置', 'Personalize'),
                          ready ? _finish : _skipPreview,
                          reveal: settings,
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ),
        if (settings > 0)
          Positioned(
            bottom: 0,
            left: 0,
            right: 0,
            child: IgnorePointer(
              ignoring: !ready,
              child: Opacity(
                opacity: settings,
                child: Transform.translate(
                  offset: Offset(0, reduced ? 0 : 24 * (1 - settings)),
                  child: ColoredBox(
                    color: Theme.of(context).scaffoldBackgroundColor,
                    child: Padding(
                      padding: EdgeInsets.only(top: 10, bottom: bottom),
                      child: Center(
                        child: SizedBox(
                          width: width,
                          child: _primary(
                            tr('继续', 'Continue'),
                            _applyAppearance,
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
          ),
      ],
    );
  }

  Widget _welcome(double width, double t, bool reduced) {
    final topExit = reduced
        ? (t > 0 ? 1.0 : 0.0)
        : const Interval(0, .065, curve: Curves.easeInOutCubic).transform(t);
    final markExit = reduced
        ? (t > 0 ? 1.0 : 0.0)
        : const Interval(0, .095, curve: Curves.easeInOutCubic).transform(t);
    final copyExit = reduced
        ? (t > 0 ? 1.0 : 0.0)
        : const Interval(
            .012,
            .092,
            curve: Curves.easeInOutCubic,
          ).transform(t);
    final footerExit = reduced
        ? (t > 0 ? 1.0 : 0.0)
        : const Interval(0, .088, curve: Curves.easeInOutCubic).transform(t);
    final labels = {
      'system': tr('跟随系统', 'System'),
      'zh': '简体中文',
      'en': 'English',
    };
    return SafeArea(
      child: Center(
        child: SizedBox(
          width: width,
          child: Column(
            children: [
              Opacity(
                opacity: (1 - topExit).clamp(0.0, 1.0),
                child: Transform.translate(
                  offset: Offset(0, reduced ? 0 : -16 * topExit),
                  child: Align(
                    alignment: Alignment.centerRight,
                    child: p.PopupAnchor(
                      bare: true,
                      placement: p.PopupPlacement.belowPoint,
                      targetBuilder: (open) => p.TextButton.icon(
                        style: p.ButtonStyle.from(
                          foregroundColor: context.faint,
                        ),
                        icon: const Icon(Icons.translate_rounded, size: 18),
                        label: Text(isEnglish ? 'English' : '简体中文'),
                        onPressed: open,
                      ),
                      popupBuilder: (_) => p.PopupMenu(
                        items: [
                          for (final e in labels.entries)
                            p.PopupMenuItem(
                              label: e.value,
                              checked: e.key == d.language,
                              onPressed: () => d.setLanguage(e.key),
                            ),
                        ],
                      ),
                    ),
                  ),
                ),
              ),
              Expanded(
                child: Center(
                  child: FittedBox(
                    fit: BoxFit.scaleDown,
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        Opacity(
                          opacity: (1 - markExit * 1.12).clamp(0.0, 1.0),
                          child: Transform.translate(
                            offset: Offset(0, reduced ? 0 : -26 * markExit),
                            child: Transform.scale(
                              scale: reduced
                                  ? 1.0
                                  : lerpDouble(1.0, .82, markExit)!,
                              child: const AppMark(size: 100),
                            ),
                          ),
                        ),
                        const SizedBox(height: 24),
                        Opacity(
                          opacity: (1 - copyExit * 1.12).clamp(0.0, 1.0),
                          child: Transform.translate(
                            offset: Offset(0, reduced ? 0 : -20 * copyExit),
                            child: Transform.scale(
                              scale: reduced
                                  ? 1.0
                                  : lerpDouble(1.0, .94, copyExit)!,
                              child: Column(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  Text(
                                    appName,
                                    style: context
                                        .txt(45, weight: FontWeight.w800)
                                        .copyWith(letterSpacing: -1.6),
                                  ),
                                  const SizedBox(height: 6),
                                  Text(
                                    tr('你的耳机，更多可能', 'More from your earbuds'),
                                    style: context.txt(
                                      17,
                                      color: context.faint,
                                    ),
                                  ),
                                ],
                              ),
                            ),
                          ),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              Opacity(
                opacity: (1 - footerExit * 1.12).clamp(0.0, 1.0),
                child: Transform.translate(
                  offset: Offset(0, reduced ? 0 : 40 * footerExit),
                  child: Transform.scale(
                    scale: reduced ? 1.0 : lerpDouble(1.0, .95, footerExit)!,
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        _primary(tr('开始使用', 'Get started'), _start),
                        const SizedBox(height: 10),
                        BackupActions(
                          d: d,
                          onRestored: () => setState(() {
                            _restored = true;
                            _forward = true;
                            _mode = d.playbackEffect;
                            _step = _Step.access;
                          }),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              const SizedBox(height: 12),
            ],
          ),
        ),
      ),
    );
  }

  Widget _appearance() => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      SectionHeader(tr('播放动效', 'Playback effects')),
      DraggableSegments<PlaybackEffect>(
        segments: [for (final m in PlaybackEffect.values) (m, m.label)],
        value: _mode,
        onChanged: (m) => setState(() => _mode = m),
      ),
      if (_mode == PlaybackEffect.music)
        Padding(
          padding: const EdgeInsets.fromLTRB(12, 12, 12, 0),
          child: Text(
            tr(
              '继续时申请录音权限，仅分析频谱，不保存音频。',
              'Continue to allow microphone access. OPods analyzes the playback spectrum without saving audio.',
            ),
            style: context.txt(13, color: context.faint),
          ),
        ),
      if (_mode != PlaybackEffect.off) ...[
        SectionHeader(tr('样式', 'Style')),
        DraggableSegments<int>(
          segments: [
            (0, tr('漫雾', 'Drift')),
            (1, tr('潮汐', 'Tide')),
            (2, tr('旋流', 'Swirl')),
          ],
          tonal: true,
          value: d.mistStyle,
          onChanged: d.setMistStyle,
        ),
      ],
      SectionHeader(tr('主题模式', 'Appearance')),
      Row(
        spacing: 12,
        children: [
          for (final (id, label) in [
            ('system', tr('跟随系统', 'System')),
            ('light', tr('浅色', 'Light')),
            ('dark', tr('深色', 'Dark')),
          ])
            Expanded(
              child: _ThemeChoice(
                mode: id,
                label: label,
                selected: d.theme == id,
                onTap: () => d.setTheme(id),
              ),
            ),
        ],
      ),
    ],
  );
}

class _ThemeChoice extends StatelessWidget {
  const _ThemeChoice({
    required this.mode,
    required this.label,
    required this.selected,
    required this.onTap,
  });
  final String mode;
  final String label;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return Semantics(
      selected: selected,
      child: p.PressSurface(
        onPressed: onTap,
        fill: Colors.transparent,
        shape: p.AppShape.all(18),
        child: Column(
          spacing: 7,
          children: [
            Container(
              decoration: BoxDecoration(
                borderRadius: BorderRadius.circular(18),
                border: Border.all(
                  color: selected ? c.primary : context.hair,
                  width: 2,
                ),
              ),
              padding: const EdgeInsets.all(3),
              child: ClipRRect(
                borderRadius: BorderRadius.circular(13),
                child: SizedBox(
                  height: 65,
                  width: double.infinity,
                  child: CustomPaint(painter: _ThemeSketch(mode, c.primary)),
                ),
              ),
            ),
            FittedBox(
              fit: BoxFit.scaleDown,
              child: Text(
                label,
                style: context.txt(
                  14,
                  weight: selected ? FontWeight.w700 : FontWeight.w500,
                  color: selected ? c.primary : context.faint,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _ThemeSketch extends CustomPainter {
  const _ThemeSketch(this.mode, this.accent);
  final String mode;
  final Color accent;

  @override
  void paint(Canvas canvas, Size size) {
    final w = size.width;
    void draw(bool dark) {
      final paint = Paint();
      final ink = dark ? Colors.white : Colors.black;
      canvas.drawColor(
        dark ? const Color(0xff202729) : const Color(0xfffafcfd),
        BlendMode.srcOver,
      );
      void block(double x, double y, double width, double height, Color color) {
        canvas.drawRRect(
          RRect.fromRectAndRadius(
            Rect.fromLTWH(x, y, width, height),
            const Radius.circular(5),
          ),
          paint..color = color,
        );
      }

      block(.13 * w, 11, .36 * w, 5, ink.withValues(alpha: .65));
      block(.13 * w, 23, .74 * w, 17, ink.withValues(alpha: .09));
      block(.13 * w, 45, .74 * w, 17, ink.withValues(alpha: .09));
      block(.2 * w, 30, .24 * w, 3, ink.withValues(alpha: .36));
      block(.2 * w, 52, .2 * w, 3, ink.withValues(alpha: .36));
      block(
        .62 * w,
        28,
        .18 * w,
        7,
        Color.lerp(accent, Colors.white, dark ? .48 : 0)!,
      );
    }

    draw(mode == 'dark');
    if (mode == 'system') {
      canvas.save();
      canvas.clipRect(Rect.fromLTWH(w / 2, 0, w / 2, size.height));
      draw(true);
      canvas.restore();
    }
  }

  @override
  bool shouldRepaint(_ThemeSketch old) =>
      mode != old.mode || accent != old.accent;
}
