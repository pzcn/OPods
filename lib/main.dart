import 'dart:async';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import 'i18n.dart';
import 'app_info.dart';
import 'device.dart';
import 'ui/control.dart';
import 'ui/dashboard.dart';
import 'ui/device_lobby.dart';
import 'ui/glyphs.dart';
import 'ui/onboarding.dart';
import 'ui/prism_strings.dart';
import 'ui/quick_control.dart';
import 'ui/settings.dart';
import 'ui/shared.dart';
import 'ui/task_window.dart';
import 'ui/theme.dart';

void main() {
  WidgetsFlutterBinding.ensureInitialized();
  SystemChrome.setEnabledSystemUIMode(SystemUiMode.edgeToEdge);
  runApp(const OPods());
}

class OPods extends StatefulWidget {
  const OPods({super.key, this.source});
  final Devices? source;

  @override
  State<OPods> createState() => _OPodsState();
}

class _OPodsState extends State<OPods> with WidgetsBindingObserver {
  late final Devices d = widget.source ?? Devices();
  final _motion = _GlassMotion();
  late final Widget _home;
  bool _ready = false;

  @override
  void initState() {
    super.initState();
    WidgetsBinding.instance.addObserver(this);
    d.addListener(_openShortcut);
    // Choose the initial page once. A reconnect or a return from Settings
    // should never replace the page the user is working on.
    _home = widget.source != null
        ? _entry()
        : FutureBuilder<Widget>(
            future: d.attach().then((_) => _entry()),
            builder: (_, snapshot) =>
                snapshot.data ??
                const Scaffold(body: Center(child: OPodsMark(size: 64))),
          );
  }

  Widget _entry() {
    if (d.env['onboardingComplete'] == false) {
      d.takeShortcut();
      return Onboarding(d: d, nextPage: (_) => _deviceEntry());
    }
    return _deviceEntry();
  }

  Widget _deviceEntry() {
    _ready = true;
    Widget dashboard(BuildContext context) =>
        ListenableBuilder(listenable: d, builder: (_, _) => AppShell(d));
    final target = d.takeShortcut();
    if (target != null) {
      final page = quickControlPage(d, target);
      if (page == null) {
        return DeviceLobby(d: d, dashboardBuilder: dashboard, automatic: false);
      }
      WidgetsBinding.instance.addPostFrameCallback((_) {
        if (mounted) _presentShortcut(page);
      });
    }
    if (!d.isCurrentDeviceOnline) {
      return DeviceLobby(d: d, dashboardBuilder: dashboard);
    }
    if (widget.source == null && mounted) {
      d.setLobbyVisible(false);
    }
    return Builder(builder: dashboard);
  }

  void _openShortcut() {
    if (!_ready) return;
    final target = d.takeShortcut();
    if (target != null) _presentShortcut(quickControlPage(d, target));
  }

  void _presentShortcut(Widget? page) {
    final nav = _motion.navigator;
    if (nav == null) return;
    if (page == null) {
      if (d.lobbyVisible) {
        // Explicitly opening the list must not bounce back to the dashboard.
        d.setLobbyVisible(true);
        nav.popUntil(
          (r) => r.isFirst || r.settings.name == DeviceLobby.routeName,
        );
      } else {
        openDeviceLobby(nav.context, d);
      }
      return;
    }
    const shortcut = RouteSettings(name: '/shortcut');
    nav.pushAndRemoveUntil(
      MaterialPageRoute<void>(settings: shortcut, builder: (_) => page),
      (route) => route.settings.name != shortcut.name,
    );
  }

  @override
  void didChangeLocales(List<Locale>? locales) {
    if (d.language == 'system') setState(() {});
  }

  @override
  void didChangeAppLifecycleState(AppLifecycleState state) {
    if (state == AppLifecycleState.resumed && widget.source == null) {
      d.request('status');
    }
  }

  @override
  void dispose() {
    WidgetsBinding.instance.removeObserver(this);
    d.removeListener(_openShortcut);
    _motion.dispose();
    if (widget.source == null) d.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (_, _) => _themedApp(
      resolveLanguage(
        d.language,
        WidgetsBinding.instance.platformDispatcher.locale,
      ),
      resolvedSeedColor(d),
    ),
  );

  // Keep Material and Prism themes stable during earbud reports. The shell
  // listens separately so battery, mode and command changes remain live.
  Widget _themedApp(Locale locale, Color seed) => p.MemoBuilder(
    inputs: [
      locale,
      seed,
      d.theme,
      d.colorStyle,
      d.fontFamily,
      d.fontWeightScale,
      d.filledIcons,
      d.liquidGlass,
      d.pureBlack,
      if (d.textScaleEnabled) d.textScale,
    ],
    builder: (_) {
      final font = resolveAppFont(d.fontFamily);
      final schemeVariant = schemeVariantFor(d.colorStyle);
      final prismStyle = prismColorStyleFor(d.colorStyle);
      final glassQuality = liquidGlassQualityFor(d.liquidGlass);
      final themeMode = switch (d.theme) {
        'light' => ThemeMode.light,
        'dark' => ThemeMode.dark,
        _ => ThemeMode.system,
      };

      ThemeData theme(Brightness b) {
        final isDark = b == Brightness.dark;
        final oled = isDark && d.pureBlack;
        final scheme = ColorScheme.fromSeed(
          seedColor: seed,
          brightness: b,
          dynamicSchemeVariant: schemeVariant,
        );
        final bgTint = switch (d.colorStyle) {
          'tinted' => isDark ? 0.14 : 0.08,
          'soft' => isDark ? 0.04 : 0.02,
          'monochrome' => 0.0,
          _ => isDark ? 0.06 : 0.025,
        };
        final scaffoldBg = oled
            ? Colors.black
            : Color.alphaBlend(
                seed.withValues(alpha: bgTint),
                isDark ? const Color(0xff101516) : const Color(0xfff5f8f9),
              );
        final cardColor = oled
            ? const Color(0xff111314)
            : d.colorStyle == 'tinted'
            ? Color.alphaBlend(
                seed.withValues(alpha: isDark ? 0.09 : 0.045),
                isDark ? const Color(0xff1e2526) : Colors.white,
              )
            : (isDark ? const Color(0xff1e2526) : Colors.white);
        return ThemeData(
          fontFamily: font.family,
          fontFamilyFallback: font.fallback,
          colorScheme: scheme,
          cardColor: cardColor,
          scaffoldBackgroundColor: scaffoldBg,
          snackBarTheme: const SnackBarThemeData(
            behavior: SnackBarBehavior.floating,
          ),
          splashFactory: InkSparkle.splashFactory,
          // A rounded Material track insets discrete ticks by half its height.
          // Prism's fixed 2px inset leaves the end dots flush with the caps.
          sliderTheme: SliderThemeData(
            trackHeight: 16,
            trackShape: const GappedSliderTrackShape(),
            trackGap: 6,
            thumbShape: const HandleThumbShape(),
            thumbSize: const WidgetStatePropertyAll(Size(4, 38)),
            tickMarkShape: const RoundSliderTickMarkShape(tickMarkRadius: 2),
            inactiveTrackColor: scheme.secondaryContainer,
            activeTickMarkColor: scheme.onPrimary,
            inactiveTickMarkColor: scheme.onSecondaryContainer,
            padding: const EdgeInsets.symmetric(vertical: 2),
          ),
          appBarTheme: AppBarTheme(
            backgroundColor: Colors.transparent,
            surfaceTintColor: Colors.transparent,
            elevation: 0,
            scrolledUnderElevation: 0,
            systemOverlayStyle: systemBarStyleFor(b),
          ),
          iconButtonTheme: const IconButtonThemeData(
            style: ButtonStyle(iconSize: WidgetStatePropertyAll(22)),
          ),
        );
      }

      return MaterialApp(
        title: appName,
        navigatorObservers: [_motion],
        debugShowCheckedModeBanner: false,
        themeMode: themeMode,
        theme: theme(Brightness.light),
        darkTheme: theme(Brightness.dark),
        locale: locale,
        supportedLocales: supportedLocales,
        localizationsDelegates: const [
          ...GlobalMaterialLocalizations.delegates,
          PrismStringsDelegate(),
        ],
        builder: (context, child) {
          final mq = MediaQuery.of(context);
          final theme = Theme.of(context);
          final brightness = theme.brightness;
          final prismScheme =
              p.ColorScheme.fromSeed(
                    seedColor: seed,
                    brightness: brightness,
                    style: prismStyle,
                  )
                  .toPureBlack(d.pureBlack)
                  .copyWith(
                    surfaceBright: brightness == Brightness.light
                        ? theme.cardColor
                        : null,
                    surfaceContainer: brightness == Brightness.dark
                        ? theme.cardColor
                        : null,
                  );
          final scoped = AnnotatedRegion<SystemUiOverlayStyle>(
            value: systemBarStyleFor(brightness),
            child: p.Theme(
              data: p.ThemeData(
                colorScheme: prismScheme,
                scaffoldBackgroundColor: theme.scaffoldBackgroundColor,
                fontFamily: font.family,
                fontFamilyFallback:
                    font.fallback ??
                    p.appFontFamilyFallback(
                      platform: theme.platform,
                      locales: [Localizations.localeOf(context)],
                      fontFamily: font.family,
                    ),
              ),
              child: NotificationListener<ScrollNotification>(
                onNotification: _motion.onScroll,
                child: p.ViewScope(
                  size: mq.size,
                  isMobile: true,
                  child: Builder(
                    builder: (ctx) => p.MeasureScope(
                      measure: p.Measure.of(
                        ctx,
                        MediaQuery.textScalerOf(ctx).scale(16) / 16,
                      ),
                      child: AppearanceScope(
                        filled: d.filledIcons,
                        fontWeightScale: d.fontWeightScale,
                        // Keep notices opaque even over a moving glass header.
                        child: p.BannerHost(
                          stacked: false,
                          topInset: 8,
                          child: ValueListenableBuilder<bool>(
                            valueListenable: _motion.moving,
                            builder: (_, moving, child) => p.LiquidGlassScope(
                              enabled: glassQuality != null,
                              quality: moving
                                  ? p.LiquidGlassQuality.standard
                                  : glassQuality ??
                                        p.LiquidGlassQuality.standard,
                              child: p.LiquidGlassHost(
                                enabled: glassQuality != null,
                                child: child!,
                              ),
                            ),
                            child: child!,
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
              ),
            ),
          );
          if (!d.textScaleEnabled) return scoped;
          return MediaQuery(
            data: mq.copyWith(textScaler: TextScaler.linear(d.textScale)),
            child: scoped,
          );
        },
        home: _home,
      );
    },
  );
}

// Ultra glass samples an extra full-resolution backdrop. Keep the same panes
// and hit targets but use Prism's downsampled pass while the background moves.
class _GlassMotion extends NavigatorObserver {
  final moving = ValueNotifier(false);
  final _scrolling = <BuildContext>{};
  bool _backGesture = false;

  bool onScroll(ScrollNotification event) {
    final source = event.context;
    if (source == null) return false;
    if (event is ScrollStartNotification && _scrolling.add(source) ||
        event is ScrollEndNotification && _scrolling.remove(source)) {
      _sync();
    }
    return false;
  }

  @override
  void didChangeTop(Route<dynamic> topRoute, Route<dynamic>? previousTopRoute) {
    // A scrollable can leave the tree without sending an end notification.
    _scrolling.clear();
    _sync();
  }

  @override
  void didStartUserGesture(
    Route<dynamic> route,
    Route<dynamic>? previousRoute,
  ) {
    _backGesture = true;
    _sync();
  }

  @override
  void didStopUserGesture() {
    _backGesture = false;
    _sync();
  }

  void _sync() {
    // PageView can start scrolling during layout.
    scheduleMicrotask(() {
      if (navigator?.mounted == true) {
        moving.value = _backGesture || _scrolling.isNotEmpty;
      }
    });
  }

  void dispose() => moving.dispose();
}

class AppShell extends StatefulWidget {
  const AppShell(this.d, {super.key});
  final Devices d;

  @override
  State<AppShell> createState() => _AppShellState();
}

class _AppShellState extends State<AppShell>
    with SingleTickerProviderStateMixin {
  static const _chromeGroup = Object();
  late final _tabs = p.TabController(length: 3, vsync: this);
  int get _tab => _tabs.index;
  bool _editingDashboard = false;
  bool _draggingCard = false;

  Devices get d => widget.d;

  @override
  void initState() {
    super.initState();
    d.addListener(_deviceFeedback);
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (mounted) _deviceFeedback();
    });
  }

  (int, String, int?, String)? _lastNotice;
  int _seenOpSession = -1;
  String _seenOpDevice = '';
  final Set<int> _seenOpIds = <int>{};

  // The same snapshot feeds several tabs and detail routes. Present a new
  // result once, above the current route, without shifting its controls.
  void _deviceFeedback() {
    final message = d.takeGestureFeedback();
    final phaseError = phaseErrors.labelFor(d.phase);
    final unrecognized =
        d.isCurrentDeviceOnline &&
        d.device['verified'] == false &&
        d.device['controlsReady'] != false;

    if (d.session != _seenOpSession || d.currentDeviceId != _seenOpDevice) {
      _seenOpSession = d.session;
      _seenOpDevice = d.currentDeviceId;
      _seenOpIds.clear();
    }

    final outcomes = d.opOutcomes;
    final newFailures = <String>[];
    int? latestFailedOpId;
    if (outcomes.isNotEmpty) {
      for (final outcome in outcomes) {
        if (!_seenOpIds.add(outcome.id)) continue;
        final isGesture =
            outcome.key.startsWith('gesture.') ||
            outcome.key == 'cycle' ||
            outcome.key == 'cycleRight';
        if (isGesture && (message != null || outcome.status != 'failed')) {
          continue;
        }
        final text = d.messageForOutcome(outcome);
        if (text != null) {
          latestFailedOpId = outcome.id;
          if (!newFailures.contains(text)) {
            newFailures.add(text);
          }
        }
      }
    }

    final code = d.device['result'];
    final outcomeFailure = newFailures.isEmpty ? null : newFailures.join(' · ');
    final String? issue;
    final int? opId;
    if (d.problem != null || phaseError != null) {
      issue = d.problem ?? phaseError;
      opId = null;
    } else if (unrecognized) {
      issue = tr(
        '型号未匹配，仅显示已读到的状态。',
        'Unknown model. Only reported settings are shown.',
      );
      opId = null;
    } else if (outcomeFailure != null) {
      issue = outcomeFailure;
      opId = latestFailedOpId;
    } else if (outcomes.isNotEmpty) {
      // Unsolicited device notices (e.g. drop / posture alerts) still surface
      // through `device['result']` when they don't match an already-handled op.
      final latest = outcomes.last;
      final isTaskAlert =
          code != latest.reason &&
          d.device['busy'] == null &&
          code != 'accepted';
      issue = isTaskAlert ? d.issue : null;
      opId = null;
    } else {
      issue = d.device['busy'] != null || code == 'accepted' ? null : d.issue;
      opId = null;
    }

    final notice = issue == null
        ? null
        : (d.session, d.currentDeviceId, opId, issue);
    if (_lastNotice != notice) {
      _lastNotice = notice;
      final showBanner =
          notice != null &&
          !taskWindowOpen(d) &&
          (message == null || outcomeFailure != null);
      if (showBanner) {
        scheduleMicrotask(() {
          if (!mounted || notice != _lastNotice || taskWindowOpen(d)) return;
          p.BannerHost.maybeOf(context)?.show(
            notice.$4,
            level: phaseError != null || d.problem != null
                ? p.BannerLevel.error
                : p.BannerLevel.info,
          );
        });
      }
    }
    if (message == null) return;
    ScaffoldMessenger.of(context)
      ..clearSnackBars()
      ..showSnackBar(
        SnackBar(
          content: Text(message),
          behavior: SnackBarBehavior.floating,
          duration: const Duration(seconds: 2),
        ),
      );
  }

  Widget _buildEditAction(BuildContext context) {
    final canAdd = unaddedDashboardSpecs(d).isNotEmpty;
    return p.FilledButton.icon(
      style: p.ButtonStyle.from(minimumSize: const Size(0, 50)),
      icon: Icon(canAdd ? Icons.add_rounded : Icons.check_rounded),
      label: Text(canAdd ? tr('添加卡片', 'Add card') : tr('完成编辑', 'Done')),
      onPressed: canAdd
          ? () => openAddDashboardCardSheet(context, d)
          : () => setState(() => _editingDashboard = false),
    );
  }

  void _selectTab(int index) {
    if (index == _tab) return;
    HapticFeedback.selectionClick();
    setState(() {
      _tabs.animateTo(index);
      _editingDashboard = false;
    });
  }

  @override
  void dispose() {
    d.removeListener(_deviceFeedback);
    _tabs.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final dockInset = !d.floatingBar ? 0.0 : p.NavigationDock.insetOf(context);
    final topInset = MediaQuery.paddingOf(context).top;
    final showEditFab = _tab == 0 && _editingDashboard && !_draggingCard;
    final activeOp = d.pendingOps.firstOrNull;
    final Object? command = activeOp == null
        ? null
        : (activeOp.id != 0 ? activeOp.id : activeOp.key);

    return PopScope(
      canPop: !_editingDashboard,
      onPopInvokedWithResult: (didPop, _) {
        if (didPop) return;
        if (_editingDashboard) {
          HapticFeedback.selectionClick();
          setState(() => _editingDashboard = false);
        }
      },
      child: Scaffold(
        bottomNavigationBar: d.floatingBar
            ? null
            : p.NavigationBar(
                selectedIndex: _tab,
                onDestinationSelected: _selectTab,
                destinations: [
                  p.NavigationDestination(
                    icon: Icon(Icons.dashboard_rounded),
                    label: tr('仪表盘', 'Dashboard'),
                  ),
                  p.NavigationDestination(
                    icon: Icon(Icons.tune_rounded),
                    label: tr('控制', 'Controls'),
                  ),
                  p.NavigationDestination(
                    icon: Icon(Icons.settings_rounded),
                    label: tr('设置', 'Settings'),
                  ),
                ],
              ),
        body: Stack(
          fit: StackFit.expand,
          children: [
            p.TabBarView(
              controller: _tabs,
              physics: const NeverScrollableScrollPhysics(),
              children: [
                for (final (i, page) in <Widget>[
                  DashboardPage(
                    d: d,
                    editing: _editingDashboard,
                    onDraggingChanged: (dragging) {
                      if (mounted) setState(() => _draggingCard = dragging);
                    },
                    onEditingChanged: (v) {
                      HapticFeedback.selectionClick();
                      setState(() => _editingDashboard = v);
                    },
                    onOpenControl: () => _selectTab(1),
                  ),
                  ControlPage(
                    d: d,
                    onDeviceChanged: () => setState(() => _tabs.index = 0),
                  ),
                  SettingsPage(d: d),
                ].indexed)
                  p.KeepScope(
                    child: TickerMode(enabled: i == _tab, child: page),
                  ),
              ],
            ),
            if (topInset > 0)
              Positioned(
                top: 0,
                left: 0,
                right: 0,
                child: TopEdgeFade(protectedHeight: topInset),
              ),
            if (d.floatingBar)
              Positioned(
                left: 0,
                right: 0,
                bottom: 0,
                child: BottomEdgeFade(
                  height: dockInset + 16,
                  fadeStart: _tab == 0 ? 0 : .65,
                ),
              ),
            Positioned(
              right: 18,
              bottom: dockInset + 12,
              child: AnimatedSwitcher(
                duration: const Duration(milliseconds: 220),
                switchInCurve: Curves.easeOutCubic,
                switchOutCurve: Curves.easeInCubic,
                transitionBuilder: (child, animation) => FadeTransition(
                  opacity: animation,
                  child: ScaleTransition(
                    scale: Tween<double>(
                      begin: 0.88,
                      end: 1.0,
                    ).animate(animation),
                    child: child,
                  ),
                ),
                child: showEditFab
                    ? _buildEditAction(context)
                    : const SizedBox.shrink(key: ValueKey('no-fab')),
              ),
            ),
            if (d.floatingBar)
              Positioned(
                left: 0,
                right: 0,
                bottom: 0,
                child: p.LiquidGlassGroup(
                  shared: _chromeGroup,
                  child: p.NavigationDock(
                    destinations: [
                      p.NavigationDockDestination(
                        glyph: OPodsGlyphs.dashboard,
                        label: tr('仪表盘', 'Dashboard'),
                      ),
                      p.NavigationDockDestination(
                        glyph: OPodsGlyphs.control,
                        label: tr('控制', 'Controls'),
                      ),
                      p.NavigationDockDestination(
                        glyph: OPodsGlyphs.settings,
                        label: tr('设置', 'Settings'),
                      ),
                    ],
                    selectedIndex: _tab,
                    onSelected: _selectTab,
                  ),
                ),
              ),
            // Share one wait across both tabs without shifting the controls.
            if ((_tab == 1 || (_tab == 0 && !_editingDashboard)) &&
                d.isCurrentDeviceOnline &&
                command != null)
              Positioned(
                top: topInset + 3,
                left: 16,
                right: 16,
                child: _CommandProgress(
                  key: ValueKey((d.currentDeviceId, d.session, command)),
                ),
              ),
          ],
        ),
      ),
    );
  }
}

class _CommandProgress extends StatefulWidget {
  const _CommandProgress({required super.key});

  @override
  State<_CommandProgress> createState() => _CommandProgressState();
}

class _CommandProgressState extends State<_CommandProgress> {
  late final Timer _delay;
  bool _visible = false;

  @override
  void initState() {
    super.initState();
    _delay = Timer(const Duration(milliseconds: 800), () {
      setState(() => _visible = true);
    });
  }

  @override
  void dispose() {
    _delay.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) => IgnorePointer(
    child: Center(
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxWidth: 568),
        child: AnimatedSwitcher(
          duration: const Duration(milliseconds: 180),
          child: _visible
              ? const p.LinearProgressIndicator(minHeight: 2)
              : null,
        ),
      ),
    ),
  );
}
