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
      _film.value = 1;
    }
  }

  void _start() {
    setState(() {
      _step = _Step.appearance;
      _comparison = null;
      _restored = false;
    });
    if (MediaQuery.disableAnimationsOf(context)) {
      _film.value = 1;
    } else {
      _film.forward(from: 0);
    }
  }

  void _back() {
    if (_busy) return;
    setState(() {
      _step = switch (_step) {
        _Step.welcome || _Step.appearance => _Step.welcome,
        _Step.access => _restored ? _Step.welcome : _Step.appearance,
        _Step.guide => _Step.access,
      };
      if (_step == _Step.welcome) {
        _film.value = 0;
        if (_scroll.hasClients) _scroll.jumpTo(0);
      }
    });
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
      _step = _Step.access;
    });
  }

  @override
  Widget build(BuildContext context) {
    final reduced = MediaQuery.disableAnimationsOf(context);
    final atStart = _step == _Step.welcome;
    final page = switch (_step) {
      _Step.welcome || _Step.appearance => ListenableBuilder(
        listenable: Listenable.merge([d, _film]),
        builder: (context, _) => LayoutBuilder(builder: _showcase),
      ),
      _Step.access => _access(),
      _Step.guide => QuickGuide(onBack: _back, onDone: _finish),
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
                : const Duration(milliseconds: 320),
            switchInCurve: Curves.easeOutCubic,
            switchOutCurve: Curves.easeInCubic,
            transitionBuilder: (child, animation) => FadeTransition(
              opacity: animation,
              child: SlideTransition(
                position: Tween(
                  begin: const Offset(0, .055),
                  end: Offset.zero,
                ).animate(animation),
                child: child,
              ),
            ),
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
                () => setState(() => _step = _Step.guide),
              ),
            ),
          ],
        ),
      ),
    ),
  );

  Widget _showcase(BuildContext context, BoxConstraints bounds) {
    final t = _film.value;
    final welcome = _step == _Step.welcome;
    final insets = MediaQuery.paddingOf(context);
    final reveal = const Interval(0, .11, curve: Curves.easeInOut).transform(t);
    final compare = reveal * (1 - const Interval(.73, .795).transform(t));
    final dock = const Interval(
      .765,
      .965,
      curve: Curves.easeInOutCubic,
    ).transform(t);
    final settings = const Interval(
      .884,
      1,
      curve: Curves.easeOutCubic,
    ).transform(t);
    final width = (bounds.maxWidth - 48).clamp(0.0, 480.0);
    final height = (bounds.maxHeight * .27).clamp(150.0, 245.0);
    final demoMode =
        _comparison ??
        (t < .38 ? PlaybackEffect.ambient : PlaybackEffect.music);
    final mode = compare > 0 ? demoMode : _mode;
    final ready = t == 1;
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
                    dock: dock,
                    compare: compare,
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
                        offset: Offset(0, 96 * (1 - settings)),
                        child: SizedBox(width: width, child: _appearance()),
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
            ignoring: !welcome,
            child: Opacity(opacity: 1 - reveal, child: _welcome(width)),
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
                    child: _bar(
                      tr('个性化设置', 'Personalize'),
                      ready ? _finish : () => _film.value = 1,
                      reveal: settings,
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
                child: ColoredBox(
                  color: Theme.of(context).scaffoldBackgroundColor,
                  child: Padding(
                    padding: EdgeInsets.only(top: 10, bottom: bottom),
                    child: Center(
                      child: SizedBox(
                        width: width,
                        child: _primary(tr('继续', 'Continue'), _applyAppearance),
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

  Widget _welcome(double width) {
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
              Align(
                alignment: Alignment.centerRight,
                child: p.PopupAnchor(
                  bare: true,
                  placement: p.PopupPlacement.belowPoint,
                  targetBuilder: (open) => p.TextButton.icon(
                    style: p.ButtonStyle.from(foregroundColor: context.faint),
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
              Expanded(
                child: Center(
                  child: FittedBox(
                    fit: BoxFit.scaleDown,
                    child: Column(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        const AppMark(size: 100),
                        const SizedBox(height: 24),
                        Text(
                          appName,
                          style: context
                              .txt(45, weight: FontWeight.w800)
                              .copyWith(letterSpacing: -1.6),
                        ),
                        const SizedBox(height: 6),
                        Text(
                          tr('你的耳机，更多可能', 'More from your earbuds'),
                          style: context.txt(17, color: context.faint),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
              _primary(tr('开始使用', 'Get started'), _start),
              const SizedBox(height: 10),
              BackupActions(
                d: d,
                onRestored: () => setState(() {
                  _restored = true;
                  _mode = d.playbackEffect;
                  _step = _Step.access;
                }),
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
