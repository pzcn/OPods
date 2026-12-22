import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import 'live_glyph.dart';
import 'shared.dart';

class QuickGuide extends StatefulWidget {
  const QuickGuide({
    super.key,
    required this.onDone,
    this.onBack,
    this.standalone = false,
  });

  final VoidCallback onDone;
  final VoidCallback? onBack;
  final bool standalone;

  @override
  State<QuickGuide> createState() => _QuickGuideState();
}

class _QuickGuideState extends State<QuickGuide> {
  final _pages = PageController();
  int _index = 0;

  @override
  void dispose() {
    _pages.dispose();
    super.dispose();
  }

  void _go(int page) {
    if (MediaQuery.disableAnimationsOf(context)) {
      _pages.jumpToPage(page);
    } else {
      _pages.animateToPage(
        page,
        duration: const Duration(milliseconds: 360),
        curve: Curves.easeInOutCubic,
      );
    }
  }

  @override
  Widget build(BuildContext context) {
    final slides = [
      (
        tr('添加耳机', 'Add your earbuds'),
        tr(
          '先在系统蓝牙中连接耳机，再回到 OPods 点「添加耳机」。',
          'Connect your earbuds in Bluetooth settings, then tap “Add earbuds” in OPods.',
        ),
      ),
      (
        tr('自定义首页', 'Make it yours'),
        tr(
          '点首页右上角的铅笔添加或移除卡片，长按卡片拖动排序。',
          'Tap the pencil to add or remove dashboard cards. Touch and hold to rearrange them.',
        ),
      ),
      (
        tr('随时掌控', 'Quick controls'),
        tr(
          '展开通知查看电量和快捷操作，也可以把耳机小组件添加到桌面。',
          'Expand the notification for battery levels and shortcuts, or add a home screen widget.',
        ),
      ),
    ];
    final last = _index == slides.length - 1;
    final back = widget.standalone
        ? widget.onDone
        : _index == 0
        ? widget.onBack
        : () => _go(_index - 1);
    final reduce = MediaQuery.disableAnimationsOf(context);
    final page = Scaffold(
      body: SafeArea(
        child: Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 528),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                _header(context, back, last),
                Expanded(
                  child: PageView.builder(
                    controller: _pages,
                    itemCount: slides.length,
                    onPageChanged: (i) => setState(() => _index = i),
                    itemBuilder: (context, i) => _slide(i, slides[i], reduce),
                  ),
                ),
                _indicator(context, slides.length, reduce),
                Padding(
                  padding: const EdgeInsets.fromLTRB(24, 24, 24, 20),
                  child: SizedBox(
                    height: 54,
                    child: p.FilledButton(
                      onPressed: last ? widget.onDone : () => _go(_index + 1),
                      child: Text(
                        last ? tr('完成', 'Done') : tr('下一步', 'Next'),
                        style: const TextStyle(
                          fontSize: 17,
                          fontWeight: FontWeight.w600,
                        ),
                      ),
                    ),
                  ),
                ),
              ],
            ),
          ),
        ),
      ),
    );
    if (widget.standalone) return page;
    return PopScope(
      canPop: false,
      onPopInvokedWithResult: (didPop, _) {
        if (!didPop) back?.call();
      },
      child: page,
    );
  }

  Widget _header(BuildContext context, VoidCallback? back, bool last) =>
      SizedBox(
        height: 56,
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 10),
          child: Row(
            children: [
              if (back != null)
                p.IconButton(
                  tooltip: MaterialLocalizations.of(context).backButtonTooltip,
                  onPressed: back,
                  icon: const Icon(Icons.arrow_back_rounded),
                ),
              Expanded(
                child: Text(
                  widget.standalone
                      ? tr('使用指南', 'User guide')
                      : tr('快速上手', 'Quick start'),
                  style: context.txt(21, weight: FontWeight.w700),
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                ),
              ),
              if (!widget.standalone && !last)
                p.TextButton(
                  style: p.ButtonStyle.from(foregroundColor: context.faint),
                  onPressed: widget.onDone,
                  child: Text(tr('跳过', 'Skip')),
                ),
            ],
          ),
        ),
      );

  Widget _slide(int i, (String, String) copy, bool reduce) => LayoutBuilder(
    builder: (context, bounds) {
      final art = RepaintBoundary(
        child: TweenAnimationBuilder<double>(
          tween: Tween(begin: 0, end: 1),
          duration: reduce ? Duration.zero : const Duration(milliseconds: 2100),
          builder: (_, t, _) => _Illustration(i, t),
        ),
      );
      return SingleChildScrollView(
        primary: false,
        child: ConstrainedBox(
          constraints: BoxConstraints(minHeight: bounds.maxHeight),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 28, vertical: 12),
            child: Column(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                SizedBox(
                  height: (bounds.maxHeight * .48).clamp(128.0, 306.0),
                  child: ExcludeSemantics(child: FittedBox(child: art)),
                ),
                const SizedBox(height: 28),
                Semantics(
                  header: true,
                  child: Text(
                    copy.$1,
                    textAlign: TextAlign.center,
                    style: context.txt(29, weight: FontWeight.w700),
                  ),
                ),
                const SizedBox(height: 12),
                Text(
                  copy.$2,
                  textAlign: TextAlign.center,
                  style: context
                      .txt(16, color: context.faint, weight: FontWeight.w400)
                      .copyWith(height: 1.52),
                ),
              ],
            ),
          ),
        ),
      );
    },
  );

  Widget _indicator(BuildContext context, int count, bool reduce) => Semantics(
    label: tr('第 ${_index + 1} 页，共 $count 页', 'Page ${_index + 1} of $count'),
    child: Row(
      mainAxisAlignment: MainAxisAlignment.center,
      spacing: 6,
      children: [
        for (var i = 0; i < count; i++)
          AnimatedContainer(
            duration: reduce
                ? Duration.zero
                : const Duration(milliseconds: 220),
            curve: Curves.easeOutCubic,
            height: 7,
            width: i == _index ? 22 : 7,
            decoration: BoxDecoration(
              color: i == _index
                  ? context.colors.primary
                  : context.faint.withValues(alpha: .23),
              borderRadius: BorderRadius.circular(4),
            ),
          ),
      ],
    ),
  );
}

// One short, silent animation per page. No device, permissions or live data.
class _Illustration extends StatelessWidget {
  const _Illustration(this.page, this.t);

  final int page;
  final double t;

  double _phase(double start, double end) =>
      Interval(start, end, curve: Curves.easeInOutCubic).transform(t);

  @override
  Widget build(BuildContext context) {
    final accent = context.colors.primary;
    final tint = accent.withValues(alpha: .13);
    final ink = context.faint.withValues(alpha: .32);
    Widget bar(double width, double height, Color color) => Container(
      width: width,
      height: height,
      decoration: BoxDecoration(
        color: color,
        borderRadius: BorderRadius.circular(height),
      ),
    );
    Widget card(double width, Widget child) => Container(
      width: width,
      padding: const EdgeInsets.all(16),
      decoration: BoxDecoration(
        color: context.card,
        border: Border.all(color: context.hair, width: .7),
        borderRadius: BorderRadius.circular(22),
        boxShadow: [
          BoxShadow(
            color: Colors.black.withValues(alpha: context.dark ? .16 : .055),
            blurRadius: 20,
            offset: const Offset(0, 8),
          ),
        ],
      ),
      child: child,
    );
    Widget symbol(IconData icon, {bool on = false}) => CircleAvatar(
      radius: 18,
      backgroundColor: on ? accent : tint,
      child: Icon(
        icon,
        size: 21,
        color: on ? context.colors.onPrimary : accent,
      ),
    );

    List<Widget> pairing() {
      final linked = _phase(.50, .82);
      return [
        for (final offset in [0.0, .14])
          Positioned(
            top: 2,
            child: Transform.scale(
              scale: .64 + .36 * _phase(.08 + offset, .74 + offset),
              child: Container(
                width: 148,
                height: 148,
                decoration: BoxDecoration(
                  shape: BoxShape.circle,
                  border: Border.all(
                    color: accent.withValues(alpha: .19 * (1 - linked)),
                  ),
                ),
              ),
            ),
          ),
        Positioned(
          top: 26 + 10 * (1 - linked),
          child: LiveMark(LiveGlyph.buds, accent, size: 100),
        ),
        Positioned(
          top: 140,
          child: card(
            226,
            Row(
              spacing: 12,
              children: [
                symbol(Icons.bluetooth_rounded),
                Column(
                  spacing: 8,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [bar(88, 8, ink), bar(54, 6, tint)],
                ),
                const Spacer(),
                Icon(
                  linked < .5 ? Icons.add_rounded : Icons.check_rounded,
                  color: accent,
                  size: 22 + 6 * linked,
                ),
              ],
            ),
          ),
        ),
      ];
    }

    List<Widget> rearrange() {
      final drag = _phase(.28, .78);
      final lift = _phase(.12, .33) - _phase(.76, .96);
      Widget tile(IconData icon, bool on) => card(
        119,
        Column(
          spacing: 14,
          crossAxisAlignment: CrossAxisAlignment.start,
          children: [
            Row(
              mainAxisAlignment: MainAxisAlignment.spaceBetween,
              children: [
                symbol(icon, on: on),
                Icon(Icons.drag_indicator_rounded, size: 21, color: ink),
              ],
            ),
            bar(on ? 52 : 72, 7, on ? accent : ink),
          ],
        ),
      );
      return [
        Positioned(
          top: 18,
          child: card(
            250,
            Row(
              spacing: 12,
              children: [
                symbol(Icons.tune_rounded),
                bar(84, 8, ink),
                const Spacer(),
                Icon(Icons.edit_outlined, size: 20, color: accent),
              ],
            ),
          ),
        ),
        Positioned(
          top: 100,
          left: 158 - 131 * drag,
          child: tile(Icons.graphic_eq_rounded, false),
        ),
        Positioned(
          top: 100 - 29 * lift,
          left: 27 + 131 * drag,
          child: Transform.rotate(
            angle: -.065 * lift,
            child: Transform.scale(
              scale: 1 + .07 * lift,
              child: tile(Icons.spatial_audio_off_rounded, true),
            ),
          ),
        ),
      ];
    }

    List<Widget> controls() {
      final expand = _phase(.18, .56);
      final fill = _phase(.42, .84);
      return [
        Positioned(
          top: 17,
          child: Container(
            padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
            decoration: BoxDecoration(
              color: Colors.black,
              borderRadius: BorderRadius.circular(26),
            ),
            child: const Row(
              spacing: 8,
              children: [
                LiveMark(LiveGlyph.buds, Colors.white, size: 19),
                Text(
                  '82%',
                  textScaler: TextScaler.noScaling,
                  style: TextStyle(
                    color: Colors.white,
                    fontSize: 14,
                    fontWeight: FontWeight.w600,
                  ),
                ),
              ],
            ),
          ),
        ),
        Positioned(
          top: 67,
          child: Transform.scale(
            alignment: Alignment.topCenter,
            scale: .45 + .55 * expand,
            child: Opacity(
              opacity: expand,
              child: card(
                248,
                Column(
                  spacing: 16,
                  children: [
                    Row(
                      spacing: 10,
                      children: [
                        LiveMark(LiveGlyph.buds, accent, size: 23),
                        bar(84, 8, ink),
                        const Spacer(),
                        Icon(
                          Icons.battery_5_bar_rounded,
                          color: accent,
                          size: 22,
                        ),
                      ],
                    ),
                    Stack(
                      children: [bar(214, 7, tint), bar(175 * fill, 7, accent)],
                    ),
                    Row(
                      mainAxisAlignment: MainAxisAlignment.spaceEvenly,
                      children: [
                        symbol(Icons.noise_control_off_rounded, on: fill > .5),
                        symbol(Icons.hearing_rounded),
                        symbol(Icons.notifications_none_rounded),
                      ],
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      ];
    }

    return Container(
      width: 304,
      height: 232,
      decoration: BoxDecoration(
        gradient: RadialGradient(
          radius: .62,
          colors: [tint, accent.withValues(alpha: 0)],
        ),
      ),
      child: Stack(
        alignment: Alignment.topCenter,
        children: switch (page) {
          0 => pairing(),
          1 => rearrange(),
          _ => controls(),
        },
      ),
    );
  }
}
