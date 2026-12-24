import 'dart:convert';

import 'package:flutter/rendering.dart' show RenderParagraph;
import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;
import 'package:opods/artwork.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/control.dart';
import 'package:opods/ui/dashboard.dart';
import 'package:opods/ui/debug_settings.dart';
import 'package:opods/ui/device_controls.dart';
import 'package:opods/ui/kit/ui.dart' show UiStyle, UiTextFormField;
import 'package:opods/ui/settings.dart';
import 'package:opods/ui/shared.dart';
import 'package:opods/ui/theme.dart';
import 'package:opods/ui/theme_preview.dart';

class Harness extends Devices {
  final sent = <String>[];
  final calls = <(String, Data)>[];

  void show({bool isClip = false}) {
    phase = 'preview';
    session++;
    env = {
      'api': 36,
      'allowed': true,
      'enabled': true,
      'companionSupported': true,
      'devices': <Data>[],
    };
    device = {
      'model': isClip ? 'OPPO Enco Clip2' : 'OPPO Enco X3',
      'product': isClip ? '06E010' : '067410',
      'color': isClip ? 0 : 1,
      'firmware': '101.101',
      'controls': <String, dynamic>{
        if (!isClip)
          'anc': {
            'value': 7,
            'options': [1, 2, 3, 4, 5, 7, 8, 6],
          },
        'eq': {
          'value': 0,
          'options': [0, 1, 2],
        },
        'gesture.1.1.2': {
          'value': 1,
          'options': [0, 1, 3],
        },
        'wear': {
          'value': 1,
          'options': [0, 1],
        },
        'game': {
          'value': 0,
          'options': [0, 1],
        },
        'dual': {
          'value': 1,
          'options': [0, 1],
        },
        'codec': {'value': 8, 'options': <int>[]},
      },
      'verified': true,
      'bands': isClip ? <int>[] : [62, 250, 1000, 4000, 8000, 16000],
      'parts': [
        {'percent': 82, 'wear': 7},
        {'percent': 76, 'wear': 7},
        {'percent': null},
      ],
    };
    setArtworkEntries({
      '067410_1': {
        'path': 'assets/devices/enco_x3.webp',
        'colorName': '米白',
        'status': 'ready',
      },
      '06E010_0': {
        'path': 'assets/devices/enco_clip2.webp',
        'colorName': '高光金',
        'status': 'ready',
      },
    });
  }

  void emit() => notifyListeners();

  void setPeers(List<Data> peers, {Map<String, dynamic>? extraControls}) {
    final nextControls = <String, dynamic>{
      ...((device['controls'] as Data?) ?? const {}),
      ...?extraControls,
    };
    device = {...device, 'peers': peers, 'controls': nextControls};
    notifyListeners();
  }

  @override
  Future<void> request(String op, [Data args = const {}]) async {
    sent.add(op);
    calls.add((op, Map<String, dynamic>.of(args)));
    if (op == 'preview') show(isClip: args['clip'] == true);
  }
}

Future<void> scrollAndTap(WidgetTester t, Finder target) async {
  await t.scrollUntilVisible(
    target,
    200,
    scrollable: find
        .byWidgetPredicate(
          (w) => w is Scrollable && w.axisDirection == AxisDirection.down,
        )
        .first,
  );
  await Scrollable.ensureVisible(t.element(target), alignment: 0.5);
  await t.pumpAndSettle();
  await t.tap(target);
  await t.pumpAndSettle();
}

Future<void> openDebugSettingsFromSettings(WidgetTester t) async {
  expect(find.text('调试设置'), findsNothing);
  await scrollAndTap(t, find.text('关于'));
  expect(find.text('版本号'), findsOneWidget);
  for (var i = 0; i < 7; i++) {
    await t.tap(find.text('版本号'));
    await t.pump(const Duration(milliseconds: 80));
  }
  await t.pumpAndSettle();
  expect(find.text('调试设置'), findsOneWidget);
}

Future<void> sendBackGesture(
  String method, {
  double progress = 0,
  int swipeEdge = 0,
}) async {
  final args =
      method == 'startBackGesture' || method == 'updateBackGestureProgress'
      ? <String, Object?>{
          'touchOffset': <double>[swipeEdge == 0 ? 5.0 : 407.0, 360.0],
          'progress': progress,
          'swipeEdge': swipeEdge,
        }
      : null;
  await TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
      .handlePlatformMessage(
        SystemChannels.backGesture.name,
        const StandardMethodCodec().encodeMethodCall(MethodCall(method, args)),
        (_) {},
      );
}

void main() {
  test('pull to refresh follows the current connection state', () async {
    final d = Harness();
    await d.refreshCurrentDevice();
    expect(d.sent, ['status']);

    const address = 'AA:BB:CC:DD:EE:01';
    d.addDevice(address, 'X3');
    await d.refreshCurrentDevice();
    expect(d.calls.last.$1, 'selectDevice');
    expect(d.calls.last.$2, {'address': address});

    d
      ..phase = 'connected'
      ..activeAddress = address;
    await d.refreshCurrentDevice();
    expect(d.sent.last, 'refresh');
  });

  test('custom palettes, reset, default cards and disabled auto-connect', () {
    final d = Harness()..addDevice('AA:BB:CC:DD:EE:01', 'X3');
    d.setAutoConnect(false);
    expect(d.autoConnect, isFalse);
    expect(d.calls.last.$1, 'companionSync');
    expect(d.calls.last.$2['autoConnect'], isFalse);
    expect(Devices.defaultDashboard, isNot(contains('battery')));
    expect(Devices.clipDefaultDashboard, isNot(contains('battery')));
    d.changeSwatch(null, 0xFF113355);
    d.changeSwatch(null, 0xFF775533);
    d.changeSwatch(0xFF775533, 0xFF113355);
    expect(d.customColors, [0xFF113355]);
    d.resetTheme();
    expect(d.customColors, [0xFF113355]);
    d.setSeedColor(0xFF113355);
    d.changeSwatch(0xFF113355, null);
    expect(d.seedColor, Devices.defaultSeedColor);
    expect(d.customColors, isEmpty);
  });

  testWidgets('missing readings leave an empty battery track and no false 0%', (
    t,
  ) async {
    final d = Harness()
      ..show()
      ..phase = 'connected'
      ..setArtworkEntries({});
    d.device = {
      ...d.device,
      'parts': [
        {'percent': 82, 'wear': 7},
        {'percent': null, 'wear': 7},
        {'percent': 60},
      ],
    };
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    final rings = t.widgetList<CircularProgressIndicator>(
      find.byType(CircularProgressIndicator),
    );
    expect(rings.map((ring) => ring.value), orderedEquals([.82, 0.0]));
    expect(find.text('82%'), findsOneWidget);
    expect(find.text('—'), findsWidgets);
    expect(find.text('0%'), findsNothing);
    expect(find.byIcon(Icons.earbuds_battery_rounded), findsOneWidget);
  });

  testWidgets('cancel a segment drag without applying the preview', (t) async {
    final d = Harness()..show();
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.text('设置'));
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('主题'));
    await scrollAndTap(t, find.text('标准'));

    final selector = find.widgetWithText(p.SegmentedControl<String>, '标准');
    final drag = await t.startGesture(t.getCenter(find.text('标准')));
    await drag.moveBy(const Offset(-30, 0));
    await drag.moveTo(t.getRect(selector).centerLeft + const Offset(8, 0));
    await t.pump();
    await t.pump(const Duration(milliseconds: 180));
    expect(
      find.descendant(of: selector, matching: find.byType(p.LiquidGlass)),
      findsWidgets,
    );
    expect(t.widget<p.SegmentedControl<String>>(selector).value, 'standard');
    expect(d.liquidGlass, 'standard');
    await drag.cancel();
    await t.pumpAndSettle();
    expect(t.widget<p.SegmentedControl<String>>(selector).value, 'standard');
    expect(d.liquidGlass, 'standard');

    await t.tap(find.text('关闭'));
    await t.pumpAndSettle();
    expect(d.liquidGlass, 'off');
    final plain = await t.startGesture(t.getCenter(find.text('关闭')));
    await plain.moveBy(const Offset(36, 0));
    await t.pump();
    await t.pump(const Duration(milliseconds: 180));
    expect(
      find.descendant(of: selector, matching: find.byType(p.LiquidGlass)),
      findsNothing,
    );
    await plain.cancel();
    await t.pumpAndSettle();
    expect(d.liquidGlass, 'off');
  });

  testWidgets('theme sketch tracks appearance changes on a narrow screen', (
    t,
  ) async {
    t.view.physicalSize = const Size(320, 690);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.reset);
    final d = Harness()..show();
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.text('设置'));
    await t.pumpAndSettle();
    await t.tap(find.text('主题'));
    await t.pumpAndSettle();
    final preview = find.byType(ThemePreview);
    expect(find.widgetWithText(ThemePreview, '悬浮'), findsOneWidget);
    d.setAppearance(
      floatingBar: false,
      filledIcons: false,
      fontFamily: 'serif',
    );
    d.setTextScale(enabled: true, scale: 1.35);
    d.setColorStyle('soft');
    d.setLiquidGlass('off');
    await t.pumpAndSettle();
    for (final text in ['serif', '135%', '轻柔', '固定']) {
      expect(find.widgetWithText(ThemePreview, text), findsOneWidget);
    }
    expect(t.widget<ThemePreview>(preview).glass, isFalse);
    expect(t.takeException(), isNull);
  });

  testWidgets(
    'text scaling previews locally and retains the custom size across modes',
    (t) async {
      t.view.physicalSize = const Size(320, 690);
      t.view.devicePixelRatio = 1;
      t.platformDispatcher.textScaleFactorTestValue = 1.4;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
      final d = Harness()..show();
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      await t.tap(find.text('设置'));
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('主题'));
      await scrollAndTap(t, find.text('文本缩放'));

      final modes = find.byType(p.SegmentedControl<bool>);
      final scale = find.byType(Slider);
      final system = find.descendant(of: modes, matching: find.text('跟随系统'));
      double textSize(String label) =>
          MediaQuery.textScalerOf(t.element(find.text(label))).scale(16);
      expect(t.widget<Slider>(scale).onChanged, isNull);
      expect(find.text('140%'), findsOneWidget);
      expect(textSize('Aa'), closeTo(22.4, .01));
      expect(find.text('自定义字体大小'), findsNothing);

      await t.tap(find.text('自定义'));
      await t.pumpAndSettle();
      await Scrollable.ensureVisible(t.element(scale), alignment: .65);
      await t.pumpAndSettle();
      expect(d.textScaleEnabled, isTrue);
      expect(find.text('100%'), findsOneWidget);
      expect(t.widget<Slider>(scale).onChanged, isNotNull);
      final rect = t.getRect(scale);
      final target = Offset(rect.left + rect.width * .7, rect.center.dy);
      d.calls.clear();
      final canceled = await t.startGesture(target);
      await t.pump(const Duration(milliseconds: 180));
      await t.pump();
      expect(textSize('Aa'), closeTo(19.2, .01));
      expect(textSize('文本缩放'), 16);
      expect(d.textScale, 1);
      expect(d.calls, isEmpty);
      await canceled.cancel();
      await t.pumpAndSettle();
      expect(find.text('100%'), findsOneWidget);
      expect(d.calls, isEmpty);

      await t.tapAt(target);
      await t.pumpAndSettle();
      expect(d.calls.single.$2['textScale'], closeTo(1.2, .001));
      expect(textSize('文本缩放'), closeTo(19.2, .01));
      expect(find.text('120%'), findsOneWidget);
      await t.tap(system);
      await t.pumpAndSettle();
      expect(d.textScaleEnabled, isFalse);
      expect(find.text('140%'), findsOneWidget);
      expect(d.textScale, closeTo(1.2, .001));
      await t.tap(find.text('自定义'));
      await t.pumpAndSettle();
      expect(find.text('120%'), findsOneWidget);
      await t.tap(find.byTooltip('重置为 100%'));
      await t.pumpAndSettle();
      expect(d.textScale, 1);
      expect(d.textScaleEnabled, isTrue);
    },
  );

  testWidgets(
    'Android shares the system family across text, lists and font previews',
    (t) async {
      final d = Harness()..show();
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      void checkFont(String family, List<String> fallback) {
        final context = t.element(find.byType(AppShell, skipOffstage: false));
        final material = Theme.of(context);
        final prism = p.Theme.of(context);
        for (final style in [
          material.textTheme.bodyMedium!,
          material.textTheme.titleLarge!,
          prism.bodyTextStyle,
          prism.displayTextStyle,
        ]) {
          expect(style.fontFamily, family);
          expect(style.fontFamilyFallback, fallback);
        }
      }

      checkFont('sans-serif', const []);
      d.updateNotification(live: true);
      await t.tap(find.text('设置'));
      await t.pumpAndSettle();
      final label = t.renderObject<RenderParagraph>(find.text('实时通知'));
      final status = t.renderObject<RenderParagraph>(find.text('已开启'));
      expect(label.text.style?.fontFamily, 'sans-serif');
      expect(label.text.style?.fontSize, 16);
      expect(label.text.style?.fontWeight, FontWeight.w600);
      expect(status.text.style?.fontSize, 14);
      d.setAppearance(fontFamily: 'serif');
      await t.pumpAndSettle();
      checkFont('serif', const ['sans-serif']);
      await scrollAndTap(t, find.text('主题'));
      await scrollAndTap(t, find.text('系统字体'));
      expect(find.text('sans-serif · 耳机 123'), findsNothing);
      final reset = find.text('系统默认');
      final style = t.widget<Text>(reset).style!;
      expect(style.fontFamily, 'sans-serif');
      expect(style.fontFamilyFallback, isEmpty);
      final mono = t.widget<Text>(find.text('monospace · 耳机 123'));
      expect(mono.style!.fontFamilyFallback, ['sans-serif']);
      await t.tap(reset);
      await t.pumpAndSettle();
      expect(d.fontFamily, isEmpty);
      checkFont('sans-serif', const []);
    },
  );

  testWidgets('system weight changes preserve the settings text hierarchy', (
    t,
  ) async {
    t.view.physicalSize = const Size(354, 792);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    final d = Harness()
      ..show()
      ..updateNotification(live: true);
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.text('设置'));
    await t.pumpAndSettle();

    Future<List<int>> weights(int? scale) async {
      d.displaySettings = {'fontWeightScale': scale};
      d.emit();
      await t.pumpAndSettle();
      return [
        for (final label in ['设置', '实时通知', '已开启'])
          t
              .renderObject<RenderParagraph>(
                find.descendant(
                  of: find.byType(SettingsPage),
                  matching: find.text(label),
                ),
              )
              .text
              .style!
              .fontWeight!
              .value,
      ];
    }

    final normal = await weights(100);
    expect(normal, [800, 600, 500]);
    final thin = await weights(64);
    final heavy = await weights(164);
    for (final values in [thin, heavy]) {
      expect(values[0], greaterThan(values[1]));
      expect(values[1], greaterThan(values[2]));
    }
    for (var i = 0; i < normal.length; i++) {
      expect(thin[i], lessThan(normal[i]));
      expect(heavy[i], greaterThan(normal[i]));
    }
    expect(await weights(0), normal);
    expect(await weights(null), normal);
  });

  testWidgets('fixed navigation and empty dashboard preserve control access', (
    t,
  ) async {
    final d = Harness()
      ..show()
      ..saveDashboard([])
      ..setAppearance(
        floatingBar: false,
        filledIcons: false,
        fontFamily: 'serif',
      );
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    expect(d.dashboard, isEmpty);
    expect(find.byType(p.NavigationBar), findsOneWidget);
    expect(p.Theme.of(t.element(find.byType(AppShell))).fontFamily, 'serif');
    await t.tap(find.text('控制').last);
    await t.pumpAndSettle();
    expect(find.text('降噪控制'), findsWidgets);
    d.resetTheme();
    await t.pumpAndSettle();
    expect(find.byType(p.NavigationBar), findsNothing);
    expect(d.filledIcons, isTrue);
    expect(d.fontFamily, isEmpty);
  });
  testWidgets(
    'first launch offers pairing and opens the dashboard for a preview',
    (t) async {
      final d = Harness();
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      expect(find.byKey(const ValueKey('deviceLobby')), findsOneWidget);
      expect(find.text('仪表盘'), findsNothing);
      expect(find.text('控制'), findsNothing);
      expect(find.byTooltip('设置'), findsOneWidget);
      expect(find.text('添加耳机').hitTestable(), findsOneWidget);
      expect(find.text('体验设备预览'), findsNothing);
      expect(find.text('系统蓝牙设置'), findsNothing);
      expect(find.text('82%'), findsNothing);
      expect(find.byTooltip('刷新耳机状态'), findsNothing);
      expect(find.text('结束监控'), findsNothing);

      d.show();
      await t.pumpAndSettle();
      expect(find.byKey(const ValueKey('deviceLobby')), findsNothing);
      expect(find.text('仪表盘'), findsOneWidget);
      expect(find.text('控制'), findsOneWidget);
      expect(find.text('设置'), findsOneWidget);
      expect(find.text('模拟预览'), findsOneWidget);
      expect(find.byType(AmbientGlow), findsOneWidget);
      expect(find.text('智能降噪'), findsNothing);
      expect(find.text('米白'), findsNothing);
      expect(find.text('82%'), findsOneWidget);
      expect(
        find.byKey(const ValueKey('assets/devices/enco_x3.webp')),
        findsOneWidget,
      );
      expect(
        find.byKey(const ValueKey('assets/devices/enco_clip2.webp')),
        findsNothing,
      );
      expect(find.text('—'), findsOneWidget);
      expect(find.text('降噪控制'), findsOneWidget);
      expect(find.byTooltip('刷新耳机状态'), findsNothing);
      expect(find.text('结束监控'), findsNothing);

      d.show(isClip: true);
      await t.pumpAndSettle();
      expect(
        find.byKey(const ValueKey('assets/devices/enco_clip2.webp')),
        findsOneWidget,
      );
      expect(
        find.byKey(const ValueKey('assets/devices/enco_x3.webp')),
        findsNothing,
      );
      expect(find.text('降噪控制'), findsNothing);
      expect(find.text('智能降噪'), findsNothing);
      expect(find.text('高光金'), findsNothing);

      d
        ..phase = 'idle'
        ..session = 0
        ..device = {}
        ..emit();
      await t.pumpAndSettle();
      expect(find.text('82%'), findsNothing);
    },
  );

  testWidgets(
    'automatic artwork resolves product and color with clean fallback',
    (t) async {
      final d = Harness()..show();
      t.view.physicalSize = const Size(440, 950);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);

      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      expect(d.displayColor, 1);
      expect(d.currentArtwork?['colorName'], '米白');
      expect(
        find.byKey(const ValueKey('assets/devices/enco_x3.webp')),
        findsOneWidget,
      );

      // Missing cache falls back cleanly to procedural case artwork.
      d.setArtworkEntries({});
      await t.pumpAndSettle();
      expect(
        find.byKey(const ValueKey('assets/devices/enco_x3.webp')),
        findsNothing,
      );

      expect(t.takeException(), isNull);
    },
  );

  testWidgets('connected X3 exposes artwork failures and a manual retry', (
    t,
  ) async {
    final d = Harness()..show();
    d.phase = 'connected';
    d.session = 9;
    d.env['artworkAuto'] = false;
    d.setArtworkEntries({
      '067410_1': {
        'status': 'error',
        'attempts': [
          <String, dynamic>{
            'kind': 'OPPO 官网',
            'url': 'https://www.oppo.com/white.png',
            'result': 'HTTP 404',
          },
        ],
      },
    });
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.text('设置'));
    await t.pumpAndSettle();
    await openDebugSettingsFromSettings(t);
    expect(find.textContaining('产品 ID 067410'), findsOneWidget);
    expect(find.textContaining('配色 ID 1'), findsOneWidget);
    await t.tap(find.text('重新下载'));
    await t.pumpAndSettle();
    expect(d.calls.last.$1, 'artworkFetch');
    expect(d.calls.last.$2, {'product': '067410', 'color': 1, 'force': true});
    await scrollAndTap(t, find.text('图片来源'));
    await t.enterText(
      find.byType(p.TextFormField),
      'http://example.com/catalog.json',
    );
    await t.tap(find.text('保存'));
    await t.pumpAndSettle();
    expect(find.text('请输入有效的 HTTPS 清单地址'), findsOneWidget);
    await t.enterText(
      find.byType(p.TextFormField),
      'https://example.com/catalog.json',
    );
    await t.tap(find.text('保存'));
    await t.pumpAndSettle();
    expect(d.calls.last.$1, 'artworkConfig');
    expect(d.calls.last.$2, {'source': 'https://example.com/catalog.json'});
    await t.scrollUntilVisible(
      find.textContaining('HTTP 404'),
      150,
      scrollable: find.byType(Scrollable).last,
    );
    expect(find.textContaining('HTTP 404'), findsOneWidget);
    await t.tap(find.text('清除图片缓存'));
    await t.pumpAndSettle();
    await t.tap(find.text('清除'));
    await t.pumpAndSettle();
    expect(d.calls.last.$1, 'artworkClear');
    expect(t.takeException(), isNull);
  });

  test('Clip2 color 1 never displays or requests the gold fallback', () async {
    final d = Harness()..show(isClip: true);
    d.phase = 'connected';
    d.device['color'] = 1;
    d.setArtworkEntries({
      '06E010': {'status': 'ready', 'path': 'gold.png'},
      '06E010_0': {'status': 'ready', 'path': 'gold.png', 'colorName': '高光金'},
      '06E010_1': {'status': 'loading'},
    });
    expect(d.currentArtwork?['status'], 'loading');
    expect(d.currentArtwork?['path'], isNull);
    d.setArtworkEntries({
      '06E010': {'status': 'ready', 'path': 'gold.png'},
      '06E010_1': {'status': 'error'},
    });
    expect(d.currentArtwork?['path'], isNull);
    await d.retryArtwork();
    expect(d.calls.last.$1, 'artworkFetch');
    expect(d.calls.last.$2, {'product': '06E010', 'color': 1, 'force': true});
    d.setArtworkEntries({
      '06E010_1': {'status': 'ready', 'path': 'black.png', 'colorName': '深空灰'},
    });
    expect(d.currentArtwork?['path'], 'black.png');
    expect(d.currentArtwork?['colorName'], '深空灰');
  });

  testWidgets('quick commands stay quiet and slow ones never move controls', (
    t,
  ) async {
    final d = Harness()..show();
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    final bar = find.byType(p.LinearProgressIndicator);

    Future<void> busy(String? command) async {
      d.device = {...d.device, 'busy': command};
      d.emit();
      await t.pump();
    }

    for (final tab in ['仪表盘', '控制']) {
      if (tab == '控制') {
        await t.tap(find.text(tab));
        await t.pumpAndSettle();
      }
      final modes = find.descendant(
        of: find.byType(tab == '仪表盘' ? DashboardPage : ControlPage),
        matching: tab == '仪表盘'
            ? find.byKey(const ValueKey('noisePrimarySegments'))
            : find.text('降噪控制'),
      );
      final before = t.getRect(modes);
      await busy('anc');
      expect(d.editable, isTrue);
      expect(d.isPending('anc'), isTrue);
      expect(d.isPending('game'), isFalse);
      expect(d.canEdit('game'), isTrue);
      expect(bar, findsNothing);
      await t.pump(const Duration(milliseconds: 400));
      expect(bar, findsNothing);
      expect(t.getRect(modes), before);
      await busy(null);
      expect(d.editable, isTrue);
      expect(d.isPending('anc'), isFalse);
      await t.pump(const Duration(seconds: 1));
      expect(bar, findsNothing);

      await busy('anc');
      await t.pump(const Duration(milliseconds: 500));
      await busy('game');
      await t.pump(const Duration(milliseconds: 500));
      expect(bar, findsNothing);
      // A routine status update must not restart the same command's timer.
      d.emit();
      await t.pump();
      await t.pump(const Duration(milliseconds: 300));
      await t.pump(const Duration(milliseconds: 200));
      expect(bar, findsOneWidget);
      expect(t.getRect(modes), before);
      if (tab == '控制') {
        d.session++;
        await busy('game');
        expect(bar, findsNothing);
      }
      await busy(null);
      expect(bar, findsNothing);
      expect(t.getRect(modes), before);
    }
  });

  testWidgets(
    'primary noise controls enter modes separately from strength changes',
    (t) async {
      final d = Harness()..show();
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      void setAnc(int value, {List<int>? options}) {
        final controls = Map<String, dynamic>.of(d.device['controls'] as Data);
        final prev = Map<String, dynamic>.of(controls['anc'] as Data);
        controls['anc'] = {...prev, 'value': value, 'options': ?options};
        d.device = {...d.device, 'controls': controls};
        d.emit();
      }

      final primary = find.byKey(const ValueKey('noisePrimarySegments'));
      final primaryLabels = ['降噪', '关闭', '通透'];
      for (var i = 1; i < primaryLabels.length; i++) {
        expect(
          t
              .getCenter(
                find.descendant(
                  of: primary,
                  matching: find.text(primaryLabels[i]),
                ),
              )
              .dx,
          greaterThan(
            t
                .getCenter(
                  find.descendant(
                    of: primary,
                    matching: find.text(primaryLabels[i - 1]),
                  ),
                )
                .dx,
          ),
        );
      }
      expect(find.byType(Slider), findsNothing);
      expect(find.text('降噪强度'), findsOneWidget);
      expect(find.text('轻度'), findsOneWidget);
      expect(find.text('中度'), findsOneWidget);
      expect(find.text('深度'), findsOneWidget);
      expect(find.text('智能'), findsOneWidget);

      await t.tap(find.text('深度'));
      await t.pumpAndSettle();
      expect(d.calls.last.$2['value'], 4);
      setAnc(4);
      await t.pumpAndSettle();

      await t.tap(find.descendant(of: primary, matching: find.text('通透')));
      await t.pumpAndSettle();
      expect(d.calls.last.$2['value'], 2);
      setAnc(2);
      await t.pumpAndSettle();
      expect(find.text('降噪强度'), findsNothing);
      expect(find.text('通透模式'), findsOneWidget);
      expect(find.text('标准'), findsOneWidget);
      expect(find.text('人声增强'), findsOneWidget);

      await t.tap(find.text('人声增强'));
      await t.pumpAndSettle();
      expect(d.calls.last.$2['value'], 6);
      setAnc(6);
      await t.pumpAndSettle();

      // Explicitly return from enhanced voices to standard transparency.
      final beforeStandard = d.calls.length;
      await t.tap(find.text('标准'));
      await t.pumpAndSettle();
      expect(d.calls.length, beforeStandard + 1);
      expect(d.calls.last.$1, 'change');
      expect(d.calls.last.$2, {'key': 'anc', 'value': 2});
      setAnc(2);
      await t.pumpAndSettle();
      await t.tap(find.text('标准'));
      await t.pumpAndSettle();
      expect(d.calls.length, beforeStandard + 1);

      // Enter ANC once. The headset selects and reports the actual strength.
      final beforeAnc = d.calls.length;
      await t.tap(find.descendant(of: primary, matching: find.text('降噪')));
      await t.pumpAndSettle();
      expect(d.calls.length, beforeAnc + 1);
      expect(d.calls.last.$2, {'key': 'anc', 'value': 5});
      setAnc(8);
      await t.pumpAndSettle();
      expect(find.text('降噪强度'), findsOneWidget);
      await t.tap(find.text('中度'));
      await t.tap(find.descendant(of: primary, matching: find.text('降噪')));
      await t.pumpAndSettle();
      expect(d.calls.length, beforeAnc + 1);

      // Enter the group even when the last confirmed variant was enhanced.
      setAnc(6);
      await t.pumpAndSettle();
      setAnc(8);
      await t.pumpAndSettle();
      final beforeTransparency = d.calls.length;
      await t.tap(find.descendant(of: primary, matching: find.text('通透')));
      await t.pumpAndSettle();
      expect(d.calls.last.$2, {'key': 'anc', 'value': 2});
      setAnc(6);
      await t.pumpAndSettle();
      await t.tap(find.descendant(of: primary, matching: find.text('通透')));
      await t.pumpAndSettle();
      expect(d.calls.length, beforeTransparency + 1);
      expect(find.text('人声增强'), findsOneWidget);

      // Turning off collapses the secondary tier.
      await t.tap(find.descendant(of: primary, matching: find.text('关闭')));
      await t.pumpAndSettle();
      expect(d.calls.last.$2['value'], 1);
      setAnc(1);
      await t.pumpAndSettle();
      expect(find.text('降噪强度'), findsNothing);
      expect(find.text('通透模式'), findsNothing);

      // With no generic command, use the only supported variant.
      setAnc(1, options: const [1, 5, 6]);
      await t.pumpAndSettle();
      await t.tap(find.descendant(of: primary, matching: find.text('通透')));
      await t.pumpAndSettle();
      expect(d.calls.last.$2, {'key': 'anc', 'value': 6});

      // Some headsets can only enable ANC by selecting a strength.
      setAnc(8, options: const [1, 2, 3, 4, 7, 8]);
      await t.pumpAndSettle();
      setAnc(1);
      await t.pumpAndSettle();
      await t.tap(find.descendant(of: primary, matching: find.text('降噪')));
      await t.pumpAndSettle();
      expect(d.calls.last.$2, {'key': 'anc', 'value': 8});

      // Adaptive + unnamed extension modes (e.g. Enco X4 / Buds Pro 4).
      setAnc(7, options: const [1, 2, 3, 4, 5, 7, 8, 10, 11, 12, 13]);
      await t.pumpAndSettle();
      expect(
        find.descendant(of: primary, matching: find.text('自适应')),
        findsOneWidget,
      );
      expect(find.text('模式 11'), findsOneWidget);
      await t.tap(find.descendant(of: primary, matching: find.text('自适应')));
      await t.pumpAndSettle();
      expect(d.calls.last.$2['value'], 10);
      setAnc(10);
      await t.pumpAndSettle();
      expect(find.text('降噪强度'), findsNothing);
      await t.tap(find.text('模式 11'));
      await t.pumpAndSettle();
      expect(d.calls.last.$2['value'], 11);

      // 3-mode device shows only the single primary segment bar.
      setAnc(5, options: const [1, 2, 5]);
      await t.pumpAndSettle();
      expect(find.text('自适应'), findsNothing);
      expect(find.text('降噪强度'), findsNothing);
      expect(find.text('通透模式'), findsNothing);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets('enabling ANC from off does not default to smart strength', (
    t,
  ) async {
    final d = Harness()..show();
    final anc = d.controls['anc'] as Data;
    anc['value'] = 1;
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    final primary = find.byKey(const ValueKey('noisePrimarySegments'));
    await t.tap(find.descendant(of: primary, matching: find.text('降噪')));
    await t.pumpAndSettle();
    expect(d.calls.single.$2, {'key': 'anc', 'value': 5});

    anc['value'] = 5;
    d.emit();
    await t.pumpAndSettle();
    expect(d.calls, hasLength(1));
    await t.tap(find.text('智能'));
    await t.pumpAndSettle();
    expect(d.calls.last.$2, {'key': 'anc', 'value': 7});
  });

  testWidgets('canceling a noise segment drag never sends a command', (
    t,
  ) async {
    final d = Harness()..show();
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    final primary = find.byKey(const ValueKey('noisePrimarySegments'));
    final rect = t.getRect(primary);
    final drag = await t.startGesture(
      t.getCenter(find.descendant(of: primary, matching: find.text('降噪'))),
    );
    await t.pump(const Duration(milliseconds: 180));
    await drag.moveTo(rect.centerRight - const Offset(16, 0));
    await t.pump();
    expect(d.sent, isEmpty);
    await drag.cancel();
    await t.pumpAndSettle();
    expect(d.sent, isEmpty);

    await t.tap(find.descendant(of: primary, matching: find.text('关闭')));
    await t.pumpAndSettle();
    expect(d.sent, ['change']);
    expect(d.calls.single.$2['value'], 1);
  });

  testWidgets('commands wait for device confirmation', (t) async {
    final d = Harness()..show();
    t.view.physicalSize = const Size(440, 950);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    expect(find.byKey(const ValueKey('noisePrimarySegments')), findsOneWidget);
    await t.tap(find.text('通透'));
    await t.pumpAndSettle();
    expect(d.sent.last, 'change');
    expect(d.value('anc'), 7);
    d.change('anc', 2, expected: -1);
    expect(d.sent.length, 1);
  });

  testWidgets(
    'control noise section includes conversation and calibration state',
    (t) async {
      final d = Harness()..show();
      d.device = {
        ...d.device,
        'controls': <String, dynamic>{
          ...(d.device['controls'] as Data),
          'conversation': {
            'value': 1,
            'options': [0, 1],
          },
          'personalized': {
            'value': 1,
            'options': [0, 1],
          },
          'personal': {
            'value': 0,
            'options': [0, 1],
          },
          'personalSaved': {'value': 1, 'options': <int>[]},
        },
      };
      t.view.physicalSize = const Size(440, 950);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);

      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      await t.tap(find.text('控制').last);
      await t.pumpAndSettle();

      expect(find.text('降噪控制'), findsOneWidget);
      expect(
        find.byKey(const ValueKey('noisePrimarySegments')),
        findsOneWidget,
      );
      expect(find.text('对话感知'), findsOneWidget);
      expect(find.text('新建自定义曲线'), findsNothing);
      expect(find.text('已校准 · 校准时请佩戴双耳'), findsOneWidget);

      // When calibration task is absent, show saved state on the switch row.
      final controls = Map<String, dynamic>.of(d.device['controls'] as Data)
        ..remove('personal')
        ..['personalSaved'] = {'value': 0, 'options': <int>[]};
      d.device = {...d.device, 'controls': controls};
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('未校准'), findsOneWidget);
      expect(t.takeException(), isNull);
    },
  );

  test('dashboard cards follow the current device capabilities', () {
    final d = Harness()
      ..show()
      ..saveDashboard([]);
    expect(
      unaddedDashboardSpecs(d).map((s) => s.id),
      unorderedEquals([
        'anc',
        'wear',
        'game',
        'dual',
        'codec',
        'sound',
        'gestures',
      ]),
    );
    d.show(isClip: true);
    expect(d.supportedDashboardCards, isNot(contains('anc')));
    d.phase = 'connected';
    d.device = {
      'controls': <String, dynamic>{
        'gaming': {'value': 0},
        'ring': {'value': 0},
      },
      'peers': <Data>[
        {'name': 'Phone'},
      ],
    };
    expect(
      d.supportedDashboardCards,
      unorderedEquals(['game', 'finder', 'dual']),
    );
    d.phase = 'idle';
    expect(unaddedDashboardSpecs(d), isEmpty);
  });

  test(
    'default dashboard fills full rows in wide and compact priority order',
    () {
      // Full flagship: anc -> dual + top 4 compacts (spatial, hires, game, codec).
      expect(
        Devices.buildDefaultDashboard({
          'anc',
          'dual',
          'wear',
          'game',
          'codec',
          'hires',
          'spatial',
          'gestures',
          'finder',
        }),
        ['anc', 'dual', 'spatial', 'hires', 'game', 'codec'],
      );
      // Clip2 (no anc, no spatial): dual + 4 compacts filled cleanly.
      expect(
        Devices.buildDefaultDashboard({
          'dual',
          'hires',
          'game',
          'codec',
          'wear',
          'lost',
          'gestures',
        }),
        ['dual', 'hires', 'game', 'codec', 'wear'],
      );
      // Older model with 3 supported compacts trims to 2 so no half-empty row appears.
      expect(Devices.buildDefaultDashboard({'codec', 'finder', 'gestures'}), [
        'codec',
        'gestures',
      ]);
      // Minimal model with 2 supported compacts keeps both 2.
      expect(Devices.buildDefaultDashboard({'codec', 'finder'}), [
        'codec',
        'finder',
      ]);
      // Ultra-minimal model with 1 or 0 supported cards returns 1 or empty.
      expect(Devices.buildDefaultDashboard({'wear'}), ['wear']);
      expect(Devices.buildDefaultDashboard(const <String>{}), isEmpty);
    },
  );

  testWidgets('only supported cards are shown when editing and adding', (
    t,
  ) async {
    final d = Harness()
      ..show(isClip: true)
      ..saveDashboard(['wear', 'anc', 'spatial', 'game']);
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    expect(find.byKey(const ValueKey('card.anc')), findsNothing);
    await t.tap(find.byTooltip('编辑仪表盘'));
    await t.pumpAndSettle();
    expect(find.byKey(const ValueKey('edit.anc')), findsNothing);
    expect(find.byKey(const ValueKey('edit.spatial')), findsNothing);
    expect(find.byIcon(Icons.drag_handle_rounded), findsNothing);
    final source = find.byKey(const ValueKey('drag.wear'));
    final other = find.byKey(const ValueKey('drag.game'));
    final drag = await t.startGesture(t.getCenter(source));
    await t.pump(const Duration(milliseconds: 300));
    await drag.moveTo(t.getCenter(other));
    await t.pump(const Duration(milliseconds: 120));
    await drag.up();
    await t.pumpAndSettle();
    expect(configuredDashboardIds(d), ['game', 'wear']);
    expect(d.dashboard, ['game', 'anc', 'spatial', 'wear']);

    await t.tap(find.text('添加卡片'));
    await t.pumpAndSettle();
    expect(find.text('音效'), findsOneWidget);
    expect(find.text('贴合度检测'), findsNothing);
    expect(find.text('查找耳机'), findsNothing);
    expect(find.textContaining('不支持'), findsNothing);
    await t.tap(find.text('音效'));
    await t.pumpAndSettle();
    expect(d.dashboard.last, 'sound');
    expect(d.calls.last.$2['deviceId'], Devices.previewClip2Id);
  });

  testWidgets('long press a tile and drag past the viewport', (t) async {
    t.view.physicalSize = const Size(390, 520);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    final d = Harness()
      ..show()
      ..saveDashboard([
        'anc',
        'wear',
        'game',
        'dual',
        'sound',
        'gestures',
        'codec',
      ]);
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.byTooltip('编辑仪表盘'));
    await t.pumpAndSettle();
    final source = find.byKey(const ValueKey('edit.anc'));
    final drag = await t.startGesture(t.getCenter(source));
    await t.pump(const Duration(milliseconds: 350));
    final listPosition = Scrollable.of(t.element(source)).position;
    await drag.moveBy(const Offset(0, 24));
    await t.pump(const Duration(milliseconds: 16));
    expect(find.text('降噪控制'), findsWidgets);
    await drag.moveTo(const Offset(26, 513));
    await t.pumpAndSettle(const Duration(milliseconds: 16));
    final target = find.byKey(const ValueKey('edit.gestures'));
    expect(listPosition.pixels, listPosition.maxScrollExtent);
    expect(t.getCenter(target).dy, inInclusiveRange(0, 480));
    await drag.moveTo(t.getCenter(target));
    await t.pump(const Duration(milliseconds: 160));
    await drag.up();
    await t.pumpAndSettle();
    expect(d.dashboard, [
      'wear',
      'game',
      'dual',
      'sound',
      'gestures',
      'anc',
      'codec',
    ]);
    expect(d.sent, isNot(contains('refresh')));
    expect(t.takeException(), isNull);
  });

  testWidgets('dashboard supports remove, reorder, add and reset', (t) async {
    final d = Harness()
      ..show()
      ..saveDashboard(['device', 'battery', 'anc', 'wear', 'peers']);
    t.view.physicalSize = const Size(440, 950);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);

    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    expect(find.text('电量与佩戴'), findsNothing);
    expect(find.text('多设备列表'), findsNothing);
    expect(find.text('多设备连接'), findsOneWidget);

    await t.tap(find.byTooltip('编辑仪表盘'));
    await t.pumpAndSettle();
    expect(find.text('编辑仪表盘'), findsOneWidget);
    expect(find.byTooltip('移除 设备概览'), findsNothing);
    expect(find.byTooltip('移除 电量与佩戴'), findsNothing);

    expect(find.byTooltip('前移 降噪控制'), findsNothing);
    expect(find.byIcon(Icons.drag_handle_rounded), findsNothing);
    final source = find.byKey(const ValueKey('drag.wear'));
    final target = find.byKey(const ValueKey('edit.anc'));
    final drag = await t.startGesture(t.getCenter(source));
    await t.pump(const Duration(milliseconds: 300));
    await drag.moveTo(t.getCenter(target));
    await t.pump(const Duration(milliseconds: 120));
    await drag.up();
    await t.pumpAndSettle();
    expect(d.dashboard.first, 'wear');
    expect(d.dashboard.contains('device'), isFalse);
    expect(d.dashboard.contains('battery'), isFalse);
    expect(d.dashboard.contains('dual'), isTrue);
    expect(d.sent.contains('dashboard'), isTrue);

    await scrollAndTap(t, find.byTooltip('移除 佩戴检测'));
    expect(d.dashboard.contains('wear'), isFalse);

    await t.tap(find.text('添加卡片'));
    await t.pumpAndSettle();
    expect(find.text('添加仪表盘卡片'), findsOneWidget);
    expect(find.text('设备概览'), findsNothing);
    expect(find.text('电量与佩戴'), findsNothing);
    expect(find.text('多设备列表'), findsNothing);
    await t.tap(
      find.descendant(
        of: find.ancestor(
          of: find.text('音效'),
          matching: find.byType(p.ListRow),
        ),
        matching: find.text('添加'),
      ),
    );
    await t.pumpAndSettle();
    expect(d.dashboard.contains('sound'), isTrue);

    Navigator.of(t.element(find.text('添加仪表盘卡片'))).pop();
    await t.pumpAndSettle();

    await t.drag(find.byType(ListView), const Offset(0, 800));
    await t.pumpAndSettle();
    await t.tap(find.byTooltip('恢复默认'));
    await t.pumpAndSettle();
    expect(d.dashboard, ['anc', 'dual', 'game', 'codec', 'wear', 'gestures']);

    await t.tap(find.text('完成'));
    await t.pumpAndSettle();
    expect(find.text('编辑仪表盘'), findsNothing);
  });

  testWidgets('per-device fixed dashboard layouts and offline dimmed view', (
    t,
  ) async {
    final d = Harness()
      ..env = {'api': 36, 'companionSupported': true}
      ..addDevice('AA:BB:CC:DD:EE:01', 'Enco X3')
      ..addDevice('AA:BB:CC:DD:EE:02', 'OnePlus Buds Pro 3')
      ..phase = 'connected'
      ..activeAddress = 'AA:BB:CC:DD:EE:02'
      ..saveDashboard(['device', 'battery', 'anc', 'dual']);
    t.view.physicalSize = const Size(440, 950);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);

    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();

    // A disconnect during use keeps the current dashboard available offline.
    d
      ..phase = 'idle'
      ..activeAddress = null
      ..emit();
    await t.pumpAndSettle();
    expect(find.text('OnePlus Buds Pro 3'), findsOneWidget);
    expect(find.text('尝试连接'), findsNothing);
    expect(find.text('电量与佩戴'), findsNothing);
    expect(find.text('降噪控制'), findsOneWidget);
    expect(find.text('多设备连接'), findsOneWidget);
    expect(t.takeException(), isNull);

    await t.tap(find.byTooltip('编辑仪表盘'));
    await t.pumpAndSettle();
    await scrollAndTap(t, find.byTooltip('移除 多设备连接'));
    expect(d.dashboard.contains('dual'), isFalse);
    await t.drag(find.byType(ListView), const Offset(0, 800));
    await t.pumpAndSettle();
    await t.tap(find.text('完成'));
    await t.pumpAndSettle();

    await t.tap(find.byTooltip('切换耳机'));
    await t.pumpAndSettle();
    expect(find.text('授权后台连接'), findsNothing);
    await t.tap(find.text('编辑'));
    await t.pumpAndSettle();
    expect(find.text('授权后台连接'), findsWidgets);
    await t.tap(find.text('授权后台连接').first);
    await t.pumpAndSettle();
    expect(d.sent.contains('companionAssociate'), isTrue);

    await t.tap(find.text('完成'));
    await t.pumpAndSettle();
    expect(find.byKey(const ValueKey('deviceLobby')), findsOneWidget);
    await t.tap(find.text('Enco X3'));
    await t.pumpAndSettle();
    expect(d.selectedAddress, 'AA:BB:CC:DD:EE:01');
    d.show();
    d
      ..phase = 'connected'
      ..activeAddress = d.selectedAddress
      ..emit();
    await t.pumpAndSettle();
    expect(d.dashboard.contains('dual'), isTrue);
    expect(find.text('多设备连接'), findsOneWidget);
    expect(find.text('电量与佩戴'), findsNothing);
  });

  testWidgets('multipoint card supports disconnect, forget and priority', (
    t,
  ) async {
    final d = Harness()..show();
    d.setPeers(
      [
        {
          'name': 'Find X8',
          'connected': true,
          'local': true,
          'playing': false,
          'deviceType': 1,
          'priority': false,
        },
        {
          'name': 'MacBook Pro',
          'connected': true,
          'local': false,
          'playing': false,
          'deviceType': 2,
          'priority': false,
        },
        {
          'name': 'iPad Air',
          'connected': false,
          'local': false,
          'playing': false,
          'deviceType': 3,
          'priority': true,
        },
      ],
      extraControls: {
        'peer.1': {
          'value': 1,
          'options': [0, 1],
        },
        'peer.2': {
          'value': 0,
          'options': [0, 1],
        },
        'forget.2': {
          'value': 0,
          'options': [1],
        },
        'priority': {
          'value': 2,
          'options': [-1, 0, 1, 2],
        },
      },
    );
    t.view.physicalSize = const Size(440, 950);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);

    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();

    expect(find.byType(MultipointCard), findsOneWidget);
    final mpCtx = t.element(find.byType(MultipointCard));
    expect(peerConnectedColor(mpCtx), Theme.of(mpCtx).colorScheme.primary);
    expect(find.textContaining('轻点'), findsNothing);
    expect(find.text('本机'), findsOneWidget);
    await scrollAndTap(t, find.text('MacBook Pro'));
    expect(d.calls.last.$1, 'change');
    expect(d.calls.last.$2['key'], 'peer.1');
    expect(d.calls.last.$2['value'], 0);

    await scrollAndTap(t, find.text('iPad Air'));
    expect(d.calls.last.$1, 'change');
    expect(d.calls.last.$2['key'], 'peer.2');
    expect(d.calls.last.$2['value'], 1);

    await scrollAndTap(t, find.text('详情'));
    expect(find.text('多设备连接'), findsOneWidget);
    expect(find.byTooltip('删除 iPad Air'), findsNothing);
    expect(find.text('MacBook Pro'), findsOneWidget);
    expect(find.text('Find X8'), findsOneWidget);
    final connect = find.text('连接');
    final disconnect = find.text('断开');
    expect(t.getCenter(connect).dx, closeTo(t.getCenter(disconnect).dx, 1));
    await t.tap(disconnect);
    await t.pumpAndSettle();
    expect(d.calls.last.$2, {'key': 'peer.1', 'value': 0});
    await t.tap(connect);
    await t.pumpAndSettle();
    expect(d.calls.last.$2, {'key': 'peer.2', 'value': 1});

    Future<void> choosePriority(String name, int index) async {
      d.calls.clear();
      await t.tap(find.text('优先连接'));
      await t.pumpAndSettle();
      expect(d.calls, isEmpty);
      final menu = find.byType(p.PopupMenu);
      expect(menu, findsOneWidget);
      expect(t.getRect(menu).overlaps(t.getRect(find.text('优先连接'))), isFalse);
      await t.tap(find.descendant(of: menu, matching: find.text(name)));
      await t.pumpAndSettle();
      expect(d.calls.single.$2, {'key': 'priority', 'value': index});
    }

    await choosePriority('自动', -1);
    await choosePriority('Find X8', 0);
    await t.tap(find.text('编辑'));
    await t.pumpAndSettle();
    expect(connect, findsNothing);
    expect(disconnect, findsNothing);
    expect(find.byTooltip('删除 MacBook Pro'), findsNothing);
    expect(find.byTooltip('删除 Find X8'), findsNothing);
    expect(find.byTooltip('删除 iPad Air'), findsOneWidget);

    await t.tap(find.byTooltip('删除 iPad Air'));
    await t.pumpAndSettle();
    expect(find.text('删除设备「iPad Air」？'), findsOneWidget);
    await t.tap(find.text('删除'));
    await t.pumpAndSettle();
    expect(d.calls.last.$2['key'], 'forget.2');
    expect(d.calls.last.$2['value'], 1);
    expect(t.takeException(), isNull);
  });

  testWidgets(
    'multipoint keeps the selected name visible and guards stale device actions',
    (t) async {
      t.view.physicalSize = const Size(320, 690);
      t.view.devicePixelRatio = 1;
      t.platformDispatcher.textScaleFactorTestValue = 1.4;
      addTearDown(t.view.reset);
      addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
      final d = Harness()..show();
      const laptop = 'DESKTOP-JV9872 Workstation';
      final paired = <Data>[
        {'name': 'Phone', 'connected': true, 'local': true},
        {'name': laptop, 'connected': false},
        {'name': 'iPad', 'connected': false},
      ];
      d.setPeers(
        paired,
        extraControls: {
          'priority': {
            'value': 1,
            'options': [-1, 0, 1, 2],
          },
          'forget.1': {
            'value': 0,
            'options': [1],
          },
        },
      );
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      openMultipointSettings(t.element(find.byType(AppShell)), d);
      await t.pumpAndSettle();
      d.calls.clear();
      final selected = t.getRect(find.text(laptop).first);
      await t.tap(find.text(laptop).first);
      await t.pumpAndSettle();
      final popup = find.byType(p.PopupMenu);
      expect(t.getRect(popup).top, greaterThanOrEqualTo(selected.bottom));
      final updated = [paired.first, paired.last, paired[1]];
      d.setPeers(updated);
      await t.pumpAndSettle();
      await t.tap(find.descendant(of: popup, matching: find.text('iPad')));
      await t.pumpAndSettle();
      expect(d.calls, isEmpty);

      await t.tap(find.text('编辑'));
      await t.pumpAndSettle();
      await t.tap(find.byTooltip('删除 iPad'));
      await t.pumpAndSettle();
      d.setPeers(paired);
      await t.pumpAndSettle();
      await t.tap(find.text('删除'));
      await t.pumpAndSettle();
      expect(d.calls, isEmpty);
      await t.tap(find.text('完成'));
      await t.pumpAndSettle();
      expect(find.byTooltip('删除 $laptop'), findsNothing);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets('control tab EQ editor and settings navigation', (t) async {
    final d = Harness()..show();
    t.view.physicalSize = const Size(440, 950);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);

    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.text('控制'));
    await t.pumpAndSettle();
    expect(find.text('耳机控制'), findsOneWidget);

    expect(find.text('新建自定义曲线'), findsNothing);
    await scrollAndTap(t, find.text('均衡器与音效'));
    await scrollAndTap(t, find.text('新建自定义曲线'));
    expect(
      find.descendant(
        of: find.byType(EqualizerPage),
        matching: find.byType(Slider),
      ),
      findsNWidgets(6),
    );
    d.show(isClip: true);
    await t.pumpAndSettle();
    expect(find.text('保存新预设'), findsNothing);
    expect(find.text('连接已变化'), findsWidgets);
    Navigator.of(t.element(find.text('连接已变化').first)).pop();
    await t.pumpAndSettle();
    expect(find.text('连接已变化，请返回后重新打开'), findsOneWidget);
    await t.tap(find.byTooltip('返回'));
    await t.pumpAndSettle();

    await t.tap(find.text('设置'));
    await t.pumpAndSettle();
    expect(find.widgetWithText(SettingsPage, '主题'), findsOneWidget);
    await t.tap(find.text('主题'));
    await t.pumpAndSettle();
    expect(find.byType(p.SegmentedControl<int>), findsNothing);
    final beforePreview = d.calls.length;
    for (final page in [1, 2, 0]) {
      final tab = find.byKey(ValueKey('themePreview.tab.$page'));
      await t.tap(tab);
      await t.pumpAndSettle();
      final semantics = t.widget<Semantics>(
        find.ancestor(of: tab, matching: find.byType(Semantics)).first,
      );
      expect(semantics.properties.selected, isTrue);
      expect(find.byType(ThemePage), findsOneWidget);
    }
    expect(d.calls, hasLength(beforePreview));

    final swatches = find.descendant(
      of: find.byType(ThemePage),
      matching: find.byType(ClipOval),
    );
    expect(swatches, findsWidgets);
    expect(t.getSize(swatches.first), const Size(40, 40));
    final firstSwatchSlices = find.descendant(
      of: swatches.first,
      matching: find.byType(ColoredBox),
    );
    expect(firstSwatchSlices, findsNWidgets(3));
    for (var i = 0; i < 3; i++) {
      final slice = t.getSize(firstSwatchSlices.at(i));
      expect(slice.width, greaterThan(0));
      expect(slice.height, greaterThan(0));
    }

    await t.tap(find.text('深色'));
    await t.pumpAndSettle();
    expect(d.theme, 'dark');

    await t.tap(find.text('鸢尾紫'));
    await t.pumpAndSettle();
    expect(d.seedColor, 0xFF6750A4);
    expect(d.dynamicColors, isFalse);

    await scrollAndTap(t, find.text('自定义色'));
    await t.enterText(find.byType(p.TextField).last, '#138899');
    await t.pumpAndSettle();
    await t.tap(find.text('应用'));
    await t.pumpAndSettle();
    expect(d.customColors, [0xFF138899]);
    await t.longPress(find.text('#138899'));
    await t.pumpAndSettle();
    await t.tap(find.text('删除'));
    await t.pumpAndSettle();
    expect(d.customColors, isEmpty);
    await scrollAndTap(t, find.text('着色'));
    expect(d.colorStyle, 'tinted');

    expect(find.text('标签页切换动画'), findsNothing);
    await scrollAndTap(t, find.text('标准'));
    expect(d.liquidGlass, 'standard');
    await t.drag(
      find.widgetWithText(p.SegmentedControl<String>, '标准'),
      const Offset(-140, 0),
    );
    await t.pumpAndSettle();
    expect(d.liquidGlass, 'off');

    await scrollAndTap(t, find.text('纯黑模式'));
    expect(d.pureBlack, isTrue);

    await scrollAndTap(t, find.text('悬浮底栏'));
    await scrollAndTap(t, find.text('列表图标底色'));
    expect(d.floatingBar || d.filledIcons, isFalse);
    await scrollAndTap(t, find.text('系统字体'));
    final serif = find.text('serif · 耳机 123');
    expect(find.byType(BottomSheet), findsNothing);
    expect(ModalRoute.of(t.element(serif)), isA<p.AnchoredPopupRoute>());
    expect(t.widget<Text>(serif).style?.fontFamily, 'serif');
    await t.tap(serif);
    await t.pumpAndSettle();
    expect(d.fontFamily, 'serif');
    await scrollAndTap(t, find.text('自定义'));
    expect(d.textScaleEnabled, isTrue);

    await t.tap(find.byTooltip('恢复默认主题'));
    await t.pumpAndSettle();
    expect(d.theme, 'system');
    expect(d.colorStyle, 'vivid');
    expect(d.seedColor, Devices.defaultSeedColor);
    expect(d.liquidGlass, 'ultra');
    expect(d.pureBlack, isFalse);
    expect(d.textScaleEnabled, isFalse);

    Navigator.of(t.element(find.text('主题'))).pop();
    await t.pumpAndSettle();

    expect(find.text('自定义仪表盘卡片'), findsNothing);
    expect(find.text('恢复默认仪表盘'), findsNothing);
    expect(find.text('系统蓝牙设置'), findsNothing);
    expect(find.text('模拟设备预览'), findsNothing);
    expect(find.text('调试设置'), findsNothing);
    expect(find.text('隐藏功能'), findsNothing);
    const expectedSettings = [
      '主题',
      '语言',
      '实时通知',
      '通知栏',
      '快捷操作',
      '连接与后台',
      '备份与恢复',
      '关于',
    ];
    for (final label in expectedSettings) {
      expect(find.text(label), findsOneWidget);
    }
    for (var i = 1; i < expectedSettings.length; i++) {
      expect(
        t.getTopLeft(find.text(expectedSettings[i])).dy,
        greaterThan(t.getTopLeft(find.text(expectedSettings[i - 1])).dy),
      );
    }
  });

  testWidgets('notification and smart live settings reset independently', (
    t,
  ) async {
    final d = Harness()..show();
    t.view.physicalSize = const Size(440, 950);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);

    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();

    await t.tap(find.text('设置'));
    await t.pumpAndSettle();

    await t.tap(find.text('实时通知'));
    await t.pumpAndSettle();
    expect(find.text('常驻显示'), findsOneWidget);
    expect(find.text('常驻内容'), findsNothing);
    expect(find.text('胶囊显示样式'), findsNothing);
    expect(find.text('结束监控'), findsNothing);

    await t.tap(find.text('启用实时通知'));
    await t.pumpAndSettle();
    expect(d.liveEnabled, isTrue);
    expect(d.sent.last, 'notification');
    expect(d.liveOptions.pin, 'off');

    await t.tap(find.text('常驻显示'));
    await t.pumpAndSettle();
    await t.tap(find.text('佩戴期间'));
    await t.pumpAndSettle();
    expect(d.liveOptions.pin, 'worn');
    expect(find.text('常驻内容'), findsOneWidget);

    await t.tap(find.byTooltip('恢复实时通知默认设置'));
    await t.pumpAndSettle();
    expect(d.liveEnabled, isFalse);
    expect(d.liveOptions.pin, 'off');
    expect(find.text('常驻内容'), findsNothing);

    expect(find.byType(p.AppBar), findsOneWidget);
    await t.tap(find.byTooltip('返回'));
    await t.pumpAndSettle();
    expect(find.widgetWithText(SettingsPage, '主题'), findsOneWidget);

    await t.tap(find.text('通知栏'));
    await t.pumpAndSettle();
    expect(find.text('通知预览'), findsOneWidget);
    expect(find.text('左耳 82%'), findsOneWidget);
    expect(find.text('右耳 76%'), findsOneWidget);

    await scrollAndTap(t, find.text('佩戴与充电状态'));
    expect(d.notifWear, isTrue);
    expect(find.text('左耳 82% · 佩戴中'), findsOneWidget);
    expect(find.text('右耳 76% · 佩戴中'), findsOneWidget);

    await scrollAndTap(t, find.text('蓝牙音频编码'));
    expect(d.notifCodec, isTrue);

    await scrollAndTap(t, find.text('电量进度条'));
    expect(d.notifProgress, isTrue);

    expect(find.text('快捷操作'), findsNothing);
    await t.tap(find.byTooltip('返回'));
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('快捷操作'));
    expect(find.text('刷新状态'), findsNothing);
    expect(d.notifActions, const ['anc', 'game']);

    final grip = find.byKey(const ValueKey('notifDrag.game'));
    await Scrollable.ensureVisible(t.element(grip), alignment: 0.5);
    await t.pumpAndSettle();
    final target = find.byKey(const ValueKey('notifDrag.anc'));
    await t.timedDrag(
      grip,
      t.getCenter(target) - t.getCenter(grip) - const Offset(0, 10),
      const Duration(milliseconds: 450),
    );
    await t.pumpAndSettle();
    expect(d.notifActions, const ['game', 'anc']);

    await t.tap(find.byTooltip('返回'));
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('通知栏'));
    await scrollAndTap(t, find.text('耳机掉落提醒'));
    expect(d.fallAlert, isFalse);

    await t.tap(find.byTooltip('恢复默认设置'));
    await t.pumpAndSettle();
    expect(d.notifWear, isFalse);
    expect(d.notifCodec, isFalse);
    expect(d.notifProgress, isFalse);
    expect(d.notifActions, const ['game', 'anc']);
    expect(d.fallAlert, isTrue);

    Navigator.of(t.element(find.text('通知栏'))).pop();
    await t.pumpAndSettle();
    expect(find.widgetWithText(SettingsPage, '主题'), findsOneWidget);

    await scrollAndTap(t, find.text('快捷操作'));
    await t.tap(find.byTooltip('恢复默认设置'));
    await t.pumpAndSettle();
    expect(d.notifActions, Devices.defaultNotifActions);
    await t.tap(find.byTooltip('返回'));
    await t.pumpAndSettle();
    expect(find.text('后台自动感知'), findsNothing);
    await scrollAndTap(t, find.text('连接与后台'));
    await scrollAndTap(t, find.text('后台自动感知'));
    expect(d.autoConnect, isFalse);
    expect(d.sent.last, 'companionSync');
  });

  testWidgets('small dark layout at large text scale across tabs', (t) async {
    t.view.physicalSize = const Size(320, 690);
    t.view.devicePixelRatio = 1;
    t.platformDispatcher.platformBrightnessTestValue = Brightness.dark;
    t.platformDispatcher.textScaleFactorTestValue = 1.4;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    addTearDown(t.platformDispatcher.clearPlatformBrightnessTestValue);
    addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);

    final d = Harness()
      ..show()
      ..addDevice('AA:BB:CC:DD:EE:01', 'Enco X3')
      ..show();
    d.setPeers(
      [
        {
          'name': 'Find X8',
          'connected': true,
          'local': true,
          'playing': false,
          'deviceType': 1,
          'priority': false,
        },
        {
          'name': 'MacBook Pro',
          'connected': true,
          'local': false,
          'playing': false,
          'deviceType': 2,
          'priority': false,
        },
        {
          'name': 'iPad Air',
          'connected': false,
          'local': false,
          'playing': false,
          'deviceType': 3,
          'priority': true,
        },
      ],
      extraControls: {
        'peer.1': {
          'value': 1,
          'options': [0, 1],
        },
        'peer.2': {
          'value': 0,
          'options': [0, 1],
        },
        'forget.2': {
          'value': 0,
          'options': [1],
        },
        'priority': {
          'value': 2,
          'options': [-1, 0, 1, 2],
        },
      },
    );
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    expect(t.takeException(), isNull);
    d.setSystemPlaying(true);
    await t.pump(const Duration(milliseconds: 300));
    expect(find.text('正在播放'), findsOneWidget);
    expect(t.takeException(), isNull);
    d.setSystemPlaying(false);
    await t.pumpAndSettle();
    expect(t.takeException(), isNull);
    await t.tap(find.byTooltip('切换耳机'));
    await t.pumpAndSettle();
    expect(t.takeException(), isNull);
    await t.binding.handlePopRoute();
    await t.pumpAndSettle();

    await scrollAndTap(t, find.text('详情'));
    expect(t.takeException(), isNull);
    Navigator.of(t.element(find.text('多设备连接'))).pop();
    await t.pumpAndSettle();
    await t.drag(find.byType(ListView), const Offset(0, -650));
    await t.pumpAndSettle();
    expect(t.takeException(), isNull);

    await t.drag(find.byType(ListView), const Offset(0, 750));
    await t.pumpAndSettle();
    await t.tap(find.byTooltip('编辑仪表盘'));
    await t.pumpAndSettle();
    expect(t.takeException(), isNull);

    await t.tap(find.text('控制'));
    await t.pumpAndSettle();
    expect(t.takeException(), isNull);
    await t.drag(find.byType(ListView), const Offset(0, -650));
    await t.pumpAndSettle();
    expect(t.takeException(), isNull);

    await t.tap(find.text('设置'));
    await t.pumpAndSettle();
    expect(t.takeException(), isNull);
    await t.tap(find.text('主题'));
    await t.pumpAndSettle();
    expect(t.takeException(), isNull);
    await scrollAndTap(t, find.text('自定义色'));
    expect(find.byType(p.AlertDialog), findsOneWidget);
    await t.enterText(find.byType(p.TextField).last, 'zz');
    await t.pumpAndSettle();
    expect(find.text('请输入 6 位十六进制颜色，如 006D61'), findsOneWidget);
    await t.tap(find.text('取消'));
    await t.pumpAndSettle();
    expect(d.customColors, isEmpty);
    await t.drag(find.byType(ListView), const Offset(0, -600));
    await t.pumpAndSettle();
    expect(t.takeException(), isNull);
    Navigator.of(t.element(find.text('主题'))).pop();
    await t.pumpAndSettle();

    await scrollAndTap(t, find.text('实时通知'));
    expect(t.takeException(), isNull);
    await scrollAndTap(t, find.text('启用实时通知'));
    expect(t.takeException(), isNull);
    Navigator.of(t.element(find.text('实时通知'))).pop();
    await t.pumpAndSettle();

    await scrollAndTap(t, find.text('通知栏'));
    expect(t.takeException(), isNull);
    await t.drag(find.byType(ListView), const Offset(0, -700));
    await t.pumpAndSettle();
    expect(t.takeException(), isNull);
    Navigator.of(t.element(find.text('通知栏'))).pop();
    await t.pumpAndSettle();

    await scrollAndTap(t, find.text('关于'));
    expect(t.takeException(), isNull);
    Navigator.of(t.element(find.text('关于'))).pop();
    await t.pumpAndSettle();

    await t.drag(find.byType(ListView), const Offset(0, -400));
    await t.pumpAndSettle();
    expect(t.takeException(), isNull);
  });

  testWidgets(
    'switching to settings and back keeps the dashboard scroll offset',
    (t) async {
      final d = Harness()..show();
      t.view.physicalSize = const Size(390, 680);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      final dashboard = find.descendant(
        of: find.byType(DashboardPage),
        matching: find.byType(ListView),
      );
      double offset() => t
          .state<ScrollableState>(
            find
                .descendant(of: dashboard, matching: find.byType(Scrollable))
                .first,
          )
          .position
          .pixels;
      await t.drag(dashboard, const Offset(0, -220));
      await t.pumpAndSettle();
      final before = offset();
      expect(before, greaterThan(0));

      await t.tap(find.text('设置'));
      await t.pumpAndSettle();
      await t.tap(find.text('仪表盘'));
      await t.pumpAndSettle();
      expect(offset(), closeTo(before, .01));
    },
  );

  testWidgets('push translates exactly one screen in both directions', (
    t,
  ) async {
    final d = Harness()..show();
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    for (final label in ['设置', '仪表盘']) {
      await t.tap(find.text(label));
      await t.pump();
      await t.pump(const Duration(milliseconds: 90));
      final left = t.getRect(find.byType(DashboardPage));
      final right = t.getRect(find.byType(SettingsPage));
      expect(left.left, lessThan(0));
      expect(right.left, greaterThan(0));
      expect(left.right, closeTo(right.left, .01));
      expect(left.width, closeTo(t.getSize(find.byType(AppShell)).width, .01));
      await t.pumpAndSettle();
    }
  });

  testWidgets('diagnostics reports restrictions and per-headset history', (
    t,
  ) async {
    final d = Harness()..addDevice('AA:BB:CC:DD:EE:01', 'Enco X3');
    d.env = {
      'api': 36,
      'companionSupported': true,
      'allowed': true,
      'enabled': true,
      'restricted': true,
      'batteryExempt': false,
      'notices': true,
      'channelBlocked': true,
      'presence': <String, dynamic>{
        'wake': 1000000,
        'failedAt': 1001000,
        'failure': 'socket',
        'state': 'ready',
      },
    };
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.byTooltip('设置'));
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('连接与后台'));
    expect(find.byTooltip('刷新诊断'), findsOneWidget);
    await t.tap(find.byTooltip('刷新诊断'));
    await t.pumpAndSettle();
    expect(d.sent.last, 'status');
    expect(find.text('最近连接失败'), findsNothing);
    await scrollAndTap(t, find.text('伴随设备绑定'));
    expect(d.sent.last, 'companionAssociate');
    expect(d.calls.last.$2['address'], 'AA:BB:CC:DD:EE:01');
    await scrollAndTap(t, find.text('已限制'));
    expect(d.calls.last.$2['target'], 'app');
    await scrollAndTap(t, find.text('未豁免'));
    expect(d.calls.last.$2['target'], 'battery');
    await scrollAndTap(t, find.text('渠道已关闭'));
    expect(d.calls.last.$2['target'], 'channel');
    await scrollAndTap(t, find.text('连接诊断'));
    expect(find.text('最近系统唤醒'), findsOneWidget);
    expect(find.text('最近连接失败'), findsOneWidget);
    expect(find.text('已完成耳机握手'), findsOneWidget);
    expect(find.textContaining('控制通道连接失败'), findsOneWidget);
    expect(t.takeException(), isNull);
  });

  testWidgets('ordinary back pops just the top settings route', (t) async {
    final d = Harness()..show();
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.text('设置'));
    await t.pumpAndSettle();
    await openDebugSettingsFromSettings(t);
    await t.binding.handlePopRoute();
    await t.pumpAndSettle();
    expect(find.byType(DebugSettingsPage), findsNothing);
    expect(find.byType(AboutPage), findsOneWidget);
  });

  testWidgets('predictive back cancels or closes only the open choice menu', (
    t,
  ) async {
    t.view.physicalSize = const Size(412, 915);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    final d = Harness()..show();
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.text('设置'));
    await t.pumpAndSettle();
    await t.tap(find.text('实时通知'));
    await t.pumpAndSettle();
    final title = find.text('常驻显示');
    final bounds = t.getRect(title);
    await t.tap(title);
    await t.pumpAndSettle();
    final menu = find.byType(p.PopupMenu);
    final route = ModalRoute.of(t.element(menu))!;
    expect(route, isA<p.AnchoredPopupRoute>());
    // ListRow gives the title all the empty space before its trailing value.
    // Check the visible characters, excluding that unused space.
    final text = t.renderObject<RenderParagraph>(title);
    for (final box in text.getBoxesForSelection(
      const TextSelection(baseOffset: 0, extentOffset: 4),
    )) {
      expect(
        t.getRect(menu).overlaps(box.toRect().shift(bounds.topLeft)),
        isFalse,
      );
    }
    for (final gesture in ['cancelBackGesture', 'commitBackGesture']) {
      await sendBackGesture('startBackGesture');
      await t.pump();
      await sendBackGesture('updateBackGestureProgress', progress: .7);
      await t.pump();
      expect(route.isCurrent, isTrue);
      expect(t.getRect(title), bounds);
      await sendBackGesture(gesture);
      await t.pumpAndSettle();
      expect(t.getRect(title), bounds);
      expect(d.liveOptions.pin, 'off');
    }
    expect(menu, findsNothing);
    expect(t.takeException(), isNull);
  });

  testWidgets('predictive back dismisses a sheet then one nested page', (
    t,
  ) async {
    t.view.physicalSize = const Size(412, 915);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    final d = Harness()..show();
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.text('设置'));
    await t.pumpAndSettle();
    await openDebugSettingsFromSettings(t);
    final page = find.byType(DebugSettingsPage);
    final pageBounds = t.getRect(page);
    chooseDevice(t.element(page), d);
    await t.pumpAndSettle();
    final sheet = find.byType(BottomSheet);
    Future<void> peek() async {
      await sendBackGesture('startBackGesture');
      await t.pump();
      await sendBackGesture('updateBackGestureProgress', progress: .55);
      await t.pump();
    }

    await peek();
    await sendBackGesture('cancelBackGesture');
    await t.pumpAndSettle();
    expect(sheet, findsOneWidget);
    expect(t.getRect(page), pageBounds);

    await peek();
    await sendBackGesture('commitBackGesture');
    await t.pumpAndSettle();
    expect(sheet, findsNothing);
    expect(t.getRect(page), pageBounds);

    await peek();
    expect(t.getRect(page).width, lessThan(pageBounds.width));
    await sendBackGesture('commitBackGesture');
    await t.pumpAndSettle();
    expect(page, findsNothing);
    expect(t.getRect(find.byType(AboutPage)), pageBounds);
    expect(t.takeException(), isNull);
  });

  testWidgets('edge-to-edge status fade, tab transitions and back handling', (
    t,
  ) async {
    final d = Harness()..show();
    t.view.physicalSize = const Size(412, 915);
    t.view.devicePixelRatio = 1;
    t.view.padding = const FakeViewPadding(top: 36, bottom: 24);
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    addTearDown(t.view.resetPadding);

    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    expect(find.byType(TopEdgeFade), findsOneWidget);
    expect(
      find.descendant(
        of: find.byType(TopEdgeFade),
        matching: find.byType(BackdropFilter),
      ),
      findsNothing,
    );
    expect(find.byType(BottomEdgeFade), findsOneWidget);
    expect(t.takeException(), isNull);

    // All 3 main tabs allow system predictive back-to-home when not editing.
    RoutePopDisposition rootDisposition() =>
        ModalRoute.of(t.element(find.byType(AppShell)))!.popDisposition;
    expect(rootDisposition(), RoutePopDisposition.bubble);

    // Back while editing intercepts to exit edit mode.
    await t.tap(find.byTooltip('编辑仪表盘'));
    await t.pumpAndSettle();
    expect(find.text('编辑仪表盘'), findsOneWidget);
    expect(rootDisposition(), RoutePopDisposition.doNotPop);
    await t.binding.handlePopRoute();
    await t.pumpAndSettle();
    expect(find.text('编辑仪表盘'), findsNothing);
    expect(rootDisposition(), RoutePopDisposition.bubble);

    // Control and Settings tabs also bubble back for predictive back-to-home.
    await t.tap(find.text('控制'));
    await t.pumpAndSettle();
    expect(rootDisposition(), RoutePopDisposition.bubble);

    await t.tap(find.text('设置'));
    await t.pumpAndSettle();
    expect(find.widgetWithText(SettingsPage, '主题'), findsOneWidget);
    expect(rootDisposition(), RoutePopDisposition.bubble);

    await t.tap(find.text('主题'));
    await t.pumpAndSettle();
    final page = find.byType(ThemePage);
    final bounds = t.getRect(page);
    final route = ModalRoute.of(t.element(page))!;
    expect(route, isA<MaterialPageRoute<void>>());

    // Both system edges use Material's default predictive transition.
    for (final edge in [0, 1]) {
      await sendBackGesture('startBackGesture', swipeEdge: edge);
      await t.pump();
      await sendBackGesture(
        'updateBackGestureProgress',
        progress: .5,
        swipeEdge: edge,
      );
      await t.pump();
      final peek = t.getRect(page);
      expect(route.popGestureInProgress, isTrue);
      expect(peek.width, lessThan(bounds.width));
      expect(peek.height, lessThan(bounds.height));
      expect(
        peek.center.dx,
        edge == 0 ? greaterThan(bounds.center.dx) : lessThan(bounds.center.dx),
      );
      if (edge == 0) {
        await sendBackGesture('cancelBackGesture');
        await t.pumpAndSettle();
        expect(t.getRect(page), bounds);
      } else {
        await sendBackGesture('commitBackGesture');
        await t.pumpAndSettle();
        expect(page, findsNothing);
        expect(find.widgetWithText(SettingsPage, '主题'), findsOneWidget);
      }
    }

    await t.tap(find.text('主题'));
    await t.pumpAndSettle();
    // Horizontal drags remain available to selectors and never pop the page.
    final from = t.getCenter(
      find.descendant(
        of: find.byType(p.SegmentedControl<String>),
        matching: find.text('跟随系统'),
      ),
    );
    final to = t.getCenter(find.text('深色'));
    await t.timedDragFrom(from, to - from, const Duration(milliseconds: 300));
    await t.pumpAndSettle();
    expect(d.theme, 'dark');
    expect(find.byType(ThemePage), findsOneWidget);
    await t.timedDragFrom(
      t.getCenter(find.text('主题模式')),
      const Offset(280, 0),
      const Duration(milliseconds: 300),
    );
    await t.pumpAndSettle();
    expect(page, findsOneWidget);
    expect(t.getRect(page), bounds);
    expect(t.takeException(), isNull);
  });

  testWidgets('ambient glow stops on disconnect and respects reduced motion', (
    t,
  ) async {
    Future<void> show({bool online = true, bool reduceMotion = false}) =>
        t.pumpWidget(
          Directionality(
            textDirection: TextDirection.ltr,
            child: MediaQuery(
              data: MediaQueryData(disableAnimations: reduceMotion),
              child: AmbientGlow(
                online: online,
                hasDevice: true,
                playing: true,
                ancMode: 2,
                primary: Colors.teal,
                tertiary: Colors.blue,
                dark: false,
              ),
            ),
          ),
        );

    double opacity() =>
        t.widget<FadeTransition>(find.byType(FadeTransition)).opacity.value;

    await show(reduceMotion: true);
    await t.pumpAndSettle();
    expect(opacity(), 0);

    await show();
    await t.pump();
    await t.pump(const Duration(seconds: 1));
    expect(opacity(), 1);
    expect(t.binding.hasScheduledFrame, isTrue);

    await show(reduceMotion: true);
    await t.pumpAndSettle();
    expect(opacity(), 0);
    expect(t.binding.transientCallbackCount, 0);

    await show();
    await t.pump(const Duration(seconds: 1));
    expect(opacity(), 1);
    await show(online: false);
    await t.pump(const Duration(milliseconds: 200));
    expect(opacity(), inExclusiveRange(0, 1));
    await t.pumpAndSettle();
    expect(opacity(), 0);
    expect(t.binding.transientCallbackCount, 0);
  });

  testWidgets('only local playback animates the dashboard mist', (t) async {
    final d = Harness()..show();
    t.view.physicalSize = const Size(412, 915);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);

    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    expect(find.byType(AmbientGlow), findsOneWidget);
    expect(d.isPlaying, isFalse);
    expect(find.text('正在播放'), findsNothing);
    expect(find.byKey(const ValueKey('playbackIndicator')), findsNothing);

    double opacity() => t
        .widget<FadeTransition>(
          find.descendant(
            of: find.byType(AmbientGlow),
            matching: find.byType(FadeTransition),
          ),
        )
        .opacity
        .value;
    expect(opacity(), 0);

    d.setSystemPlaying(true);
    await t.pump(); // Load the shader.
    await t.pump(); // Start the first frame of the reveal.
    await t.pump(const Duration(milliseconds: 350));
    expect(opacity(), inExclusiveRange(0, 1));
    expect(d.isPlaying, isTrue);
    expect(find.text('正在播放'), findsOneWidget);
    expect(find.byKey(const ValueKey('playbackIndicator')), findsOneWidget);
    await t.pump(const Duration(milliseconds: 900));
    expect(opacity(), 1);
    expect(t.takeException(), isNull);

    // Stopping playback returns the glow to its idle brightness.
    d.setSystemPlaying(false);
    await t.pumpAndSettle();
    expect(opacity(), 0);
    expect(d.isPlaying, isFalse);
    expect(find.text('正在播放'), findsNothing);
    expect(find.byKey(const ValueKey('playbackIndicator')), findsNothing);

    d.setPeers([
      {'local': true, 'connected': true, 'playing': true},
    ]);
    await t.pumpAndSettle();
    expect(d.isPlaying, isFalse);
    // A multipoint peer can play music without lighting up this phone.
    d.setPeers([
      {'name': 'Laptop', 'connected': true, 'playing': true},
    ]);
    await t.pump();
    await t.pump(const Duration(milliseconds: 350));
    expect(opacity(), 0);
    expect(d.localPlaying, isFalse);
    expect(d.isPlaying, isTrue);
    expect(find.text('正在播放'), findsOneWidget);

    d.setPeers([
      {'name': 'Laptop', 'connected': true, 'playing': false},
    ]);
    await t.pumpAndSettle();
    expect(d.isPlaying, isFalse);
    expect(find.text('正在播放'), findsNothing);
    expect(t.takeException(), isNull);
  });

  testWidgets(
    'unverified colorway prompts one-time selection and exports clean mapping',
    (t) async {
      final d = Harness()..show();
      d.phase = 'connected';
      d.device = {
        ...d.device,
        'product': '065414',
        'model': 'OnePlus Buds 4',
        'color': 2,
      };
      const grayUrl =
          'https://www.oppo.com/content/dam/oppo_com/cn/oneplus/listpage/buds4/buds4-gray.png';
      const greenUrl =
          'https://www.oppo.com/content/dam/oppo_com/cn/oneplus/listpage/buds4/buds4-green.png';
      final choices = <Data>[
        {'name': '风暴灰', 'hex': '#646569', 'image': grayUrl},
        {'name': '禅意绿', 'hex': '#BACDC7', 'image': greenUrl},
      ];
      d.setArtworkEntries({
        '065414_2': {'status': 'choose', 'choices': choices},
      });
      t.view.physicalSize = const Size(440, 950);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);

      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      expect(find.text('选择你的配色'), findsOneWidget);
      await t.tap(find.text('选择你的配色'));
      await t.pumpAndSettle();
      expect(find.text('选择耳机配色'), findsOneWidget);
      expect(find.text('风暴灰'), findsOneWidget);
      expect(find.text('禅意绿'), findsOneWidget);

      await t.tap(find.text('禅意绿'));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'artworkSelect');
      expect(d.calls.last.$2, {
        'product': '065414',
        'color': 2,
        'image': greenUrl,
      });

      d.setArtworkEntries({
        '065414_2': {
          'status': 'ready',
          'path': 'buds4_green.img',
          'colorName': '禅意绿',
          'colorHex': '#BACDC7',
          'selectedImage': greenUrl,
          'userSelected': true,
          'choices': choices,
        },
      });
      await t.pumpAndSettle();
      expect(find.text('选择你的配色'), findsNothing);
      final snippet = d.artworkMappingSnippet();
      expect(snippet, isNotNull);
      expect(snippet, contains('"product": "065414"'));
      expect(snippet, contains('"colorId": 2'));
      expect(snippet, contains('"name": "禅意绿"'));
      expect(snippet, contains(greenUrl));

      await t.tap(find.text('设置'));
      await t.pumpAndSettle();
      await openDebugSettingsFromSettings(t);
      expect(find.text('选择或切换配色'), findsOneWidget);
      expect(find.text('复制配色映射'), findsOneWidget);
      expect(t.takeException(), isNull);
    },
  );

  Future<MockStreamHandlerEventSink> attachDeviceEvents(
    WidgetTester t,
    Devices d,
  ) async {
    late MockStreamHandlerEventSink events;
    t.binding.defaultBinaryMessenger.setMockStreamHandler(
      Devices.events,
      MockStreamHandler.inline(
        onListen: (_, sink) {
          events = sink;
        },
      ),
    );
    d.attach();
    addTearDown(d.dispose);
    await t.pump();
    return events;
  }

  void reportBattery(
    MockStreamHandlerEventSink events,
    String address,
    int? percent, {
    Data model = const {},
  }) {
    events.success(
      jsonEncode({
        'phase': 'connected',
        'address': address,
        'id': 1,
        'device': {
          'product': '067410',
          'color': 1,
          ...model,
          'parts': [
            {'percent': 82, 'wear': 7},
            {'percent': 76, 'wear': 7},
            {'percent': percent, 'wear': 4, 'charging': false},
          ],
        },
      }),
    );
  }

  testWidgets('power events never mix sessions or guess a missing ear', (
    t,
  ) async {
    final d = Harness()..show();
    final events = await attachDeviceEvents(t, d);
    reportBattery(events, 'A', 60, model: d.device);
    await t.pump();
    Future<void> estimate(
      int session,
      List<int?> minutes,
      List<bool> active,
    ) async {
      events.success(
        jsonEncode({
          'id': session,
          'powerRevision': 5,
          'endurance': {
            'active': active,
            'minutes': minutes,
            'samples': [2, 3],
            'rates': [12, 20.5],
            'errors': [null, 1],
            'steps': [1, 5],
          },
        }),
      );
      await t.pump();
    }

    await estimate(1, [130, null], [true, true]);
    expect(d.endurance!.remaining, isNull);
    await estimate(1, [130, 185], [true, true]);
    expect(d.endurance!.remaining, 130);
    expect(d.endurance!.subject, '双耳');
    await estimate(1, [null, 185], [false, true]);
    expect(d.endurance!.subject, '右耳');
    expect(d.endurance!.remaining, 185);
    await estimate(2, [60, 30], [true, true]);
    expect(d.endurance!.remaining, 185);
    expect(d.lastCasePercent, 60);
    events.success(jsonEncode({'id': 2, 'phase': 'idle', 'device': {}}));
    await t.pump();
    expect(d.endurance, isNull);
    expect(d.powerRevision, 0);
  });

  testWidgets('command receipts leave settings and cached artwork intact', (
    t,
  ) async {
    final messenger = t.binding.defaultBinaryMessenger;
    final d = Devices();
    const address = 'AA:BB:CC:DD:EE:01';
    messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
      if (call.method == 'status') {
        return jsonEncode({
          'display': {'fontWeightScale': 123},
          'theme': 'dark',
          'selectedDevice': address,
          'savedDevices': [
            {'address': address, 'lastCasePercent': 45},
          ],
          'artwork': {
            '067410_1': {'status': 'ready', 'path': 'cached.webp'},
          },
        });
      }
      expect(call.method, isIn(['change', 'silence', 'refresh']));
      return null;
    });
    final events = await attachDeviceEvents(t, d);
    expect(d.lastCasePercent, 45);
    reportBattery(events, address, 60);
    await t.pump();
    var updates = 0;
    d.addListener(() => updates++);
    for (final op in ['change', 'silence', 'refresh']) {
      await d.request(op);
    }
    expect(updates, 0);
    expect(d.theme, 'dark');
    expect(d.fontWeightScale, 123);
    expect(d.currentArtwork?['path'], 'cached.webp');
    reportBattery(events, 'AA:BB:CC:DD:EE:02', 10);
    reportBattery(events, address, null);
    await t.pump();
    expect(d.lastCasePercent, 60);
    expect(updates, 2);
  });

  testWidgets(
    'hero case battery avoids lid guesses and remembers last known reading',
    (t) async {
      final d = Harness();
      d.addDevice('AA:BB:CC:DD:EE:01', 'OPPO Enco X3');
      d.show();
      final events = await attachDeviceEvents(t, d);
      reportBattery(events, d.selectedAddress!, 60, model: d.device);
      await t.pump();

      t.view.physicalSize = const Size(320, 690);
      t.view.devicePixelRatio = 1;
      t.platformDispatcher.platformBrightnessTestValue = Brightness.dark;
      t.platformDispatcher.textScaleFactorTestValue = 1.4;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      addTearDown(t.platformDispatcher.clearPlatformBrightnessTestValue);
      addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);

      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      // Live case battery renders cleanly without guessing open/closed lid.
      expect(d.lastCasePercent, 60);
      expect(find.text('充电盒'), findsOneWidget);
      expect(find.text('60%'), findsOneWidget);
      expect(find.text('开盖'), findsNothing);
      expect(find.text('合盖'), findsNothing);

      // Case disconnects while earbuds remain worn: show last known case battery.
      reportBattery(events, d.selectedAddress!, null, model: d.device);
      await t.pumpAndSettle();

      expect(find.text('充电盒 · 上次'), findsOneWidget);
      expect(find.text('60%'), findsOneWidget);
      expect(find.text('开盖'), findsNothing);
      expect(find.text('合盖'), findsNothing);

      // Fallback icon layout also displays last known case battery cleanly.
      d.setArtworkEntries({});
      await t.pumpAndSettle();
      expect(find.text('充电盒 · 上次'), findsOneWidget);
      expect(find.text('60%'), findsOneWidget);

      // Entire headset goes offline: still shows last recorded case battery.
      events.success(jsonEncode({'phase': 'idle', 'id': 0, 'device': {}}));
      await t.pumpAndSettle();

      expect(find.text('充电盒 · 上次'), findsOneWidget);
      expect(find.text('60%'), findsOneWidget);
      expect(find.text('开盖'), findsNothing);
      expect(t.takeException(), isNull);
    },
  );

  for (final style in UiStyle.values) {
    testWidgets(
      '[${style.id}] debug settings display HeyMelody status and custom key dialog',
      (t) async {
        final d = Harness()..show();
        d.setUiStyle(style.id);
        d.phase = 'connected';
        d.setArtworkEntries({
          '067410_1': {
            'status': 'ready',
            'path': 'assets/devices/enco_x3.webp',
            'source': 'heymelody',
            'verifiedColor': true,
            'defaultImage': false,
          },
        });
        await t.pumpWidget(OPods(source: d));
        await t.pumpAndSettle();

        await t.tap(find.text('设置'));
        await t.pumpAndSettle();
        await openDebugSettingsFromSettings(t);

        expect(find.text('欢律官方图已缓存'), findsOneWidget);
        expect(find.text('欢律云端（官网兜底）'), findsOneWidget);
        expect(find.text('默认内置'), findsOneWidget);

        await scrollAndTap(t, find.text('欢律接口密钥'));
        final field = find.byType(UiTextFormField);
        final editor = find.descendant(
          of: field,
          matching: find.byType(EditableText),
        );
        expect(t.widget<EditableText>(editor).autocorrect, isFalse);
        await t.enterText(field, 'x' * 257);
        await t.tap(find.text('保存'));
        await t.pumpAndSettle();
        expect(find.text('密钥过长'), findsOneWidget);
        expect(d.calls.where((call) => call.$1 == 'artworkConfig'), isEmpty);

        await t.enterText(field, '  custom-hm-key  ');
        await t.testTextInput.receiveAction(TextInputAction.done);
        await t.pumpAndSettle();
        expect(
          d.calls.any(
            (c) => c.$1 == 'artworkConfig' && c.$2['key'] == 'custom-hm-key',
          ),
          isTrue,
        );
        expect(t.takeException(), isNull);
      },
    );
  }

  testWidgets(
    'debug settings show HeyMelody whitelist status, sync and reset',
    (t) async {
      final d = Harness()..show();
      d.phase = 'connected';
      d.env['whitelist'] = {
        'auto': true,
        'source': 'heymelody',
        'version': 2610120001,
        'modelCount': 138,
        'cloudCount': 86,
        'cloudOnlyCount': 1,
        'loading': false,
      };
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      await t.tap(find.text('设置'));
      await t.pumpAndSettle();
      await openDebugSettingsFromSettings(t);

      await scrollAndTap(t, find.text('立即同步'));
      expect(find.text('欢律云端 · v2610120001'), findsOneWidget);
      expect(find.textContaining('共 138 款机型'), findsOneWidget);
      expect(find.textContaining('新增 1'), findsOneWidget);
      expect(d.calls.any((c) => c.$1 == 'whitelistSync'), isTrue);

      await scrollAndTap(t, find.text('重置为内置白名单'));
      expect(d.calls.any((c) => c.$1 == 'whitelistReset'), isTrue);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'minimal 0-card and 1-card devices render borderless showcase cleanly',
    (t) async {
      t.view.physicalSize = const Size(390, 680);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);

      // 0-card minimal device (only battery, no controls): clean borderless top showcase.
      final d = Harness()..show();
      d.phase = 'connected';
      d.device = {
        'model': 'OPPO Enco W11',
        'product': '061010',
        'verified': true,
        'controls': <String, dynamic>{},
        'parts': [
          {'percent': 90, 'wear': 7},
          {'percent': 88, 'wear': 7},
          {'percent': 65},
        ],
      };
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      expect(find.text('Enco W11'), findsOneWidget);
      expect(find.text('90%'), findsOneWidget);
      expect(find.text('65%'), findsOneWidget);
      expect(find.text('当前没有可显示的卡片'), findsNothing);
      expect(find.text('添加卡片'), findsNothing);

      // 1-card minimal device: solitary compact card expands cleanly to full width.
      d.device = {
        ...d.device,
        'controls': <String, dynamic>{
          'wear': {
            'value': 1,
            'options': [0, 1],
          },
        },
      };
      d.emit();
      await t.pumpAndSettle();
      final cardRect = t.getRect(find.byKey(const ValueKey('card.wear')));
      expect(cardRect.width, closeTo(390 - 32, 1.0));
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'compact sound and spatial cards switch via anchored popups cleanly',
    (t) async {
      t.view.physicalSize = const Size(440, 950);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      final d = Harness()
        ..show()
        ..saveDashboard(['sound', 'spatial']);
      d.device = {
        ...d.device,
        'controls': {
          ...(d.device['controls'] as Data),
          'eq': {
            'value': 0,
            'options': [0, 1, 2, 3, 7],
          },
          'spatial': {
            'value': 1,
            'options': [0, 1, 2],
          },
        },
        'eqModes': {'0': 26, '1': 27, '2': 28, '3': 29, '7': 30},
        'curves': [
          {
            'id': 4,
            'name': 'OPods 1',
            'low': -6,
            'high': 6,
            'frequencies': [62, 250, 1000, 4000, 8000, 16000],
            'gains': [2, 1, 0, 0, 1, 2],
          },
        ],
        'hearing': [
          [1, 0, -2, 3, 4, 2],
          [0, 1, 1, -1, 3, 2],
        ],
      };
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      // Both compact cards sit side-by-side in one row without creation actions.
      final soundCard = find.byKey(const ValueKey('card.sound'));
      final spatialCard = find.byKey(const ValueKey('card.spatial'));
      expect(
        t.getTopLeft(soundCard).dy,
        closeTo(t.getTopLeft(spatialCard).dy, 1),
      );
      expect(find.text('新建自定义曲线'), findsNothing);
      expect(find.text('黄金听感曲线'), findsNothing);
      expect(find.text('至臻原音'), findsOneWidget);
      expect(find.text('固定声场'), findsOneWidget);

      // Tapping sound opens an anchored PopupMenu (not a bottom sheet) with built-in + custom presets.
      await t.tap(soundCard);
      await t.pumpAndSettle();
      expect(find.byType(p.PopupMenu), findsOneWidget);
      expect(find.byType(p.SheetDragHandle), findsNothing);
      expect(find.text('内置预设'), findsOneWidget);
      expect(find.text('自定义预设'), findsOneWidget);
      expect(find.text('高清解析'), findsOneWidget);
      expect(find.text('丹拿特调'), findsOneWidget);
      expect(find.text('OPods 1'), findsOneWidget);
      expect(find.text('预设 1'), findsNothing);

      await t.tap(find.text('丹拿特调'));
      await t.pumpAndSettle();
      expect(find.byType(p.PopupMenu), findsNothing);
      expect(d.calls.last.$1, 'change');
      expect(d.calls.last.$2, {'key': 'eq', 'value': 7});

      // Switch directly to a saved custom curve from the popup.
      await t.tap(soundCard);
      await t.pumpAndSettle();
      await t.tap(find.text('OPods 1'));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'change');
      expect(d.calls.last.$2, {'key': 'eq', 'value': 4});

      // Spatial card also opens an anchored PopupMenu and switches modes.
      await t.tap(spatialCard);
      await t.pumpAndSettle();
      expect(find.byType(p.PopupMenu), findsOneWidget);
      expect(find.byType(p.SheetDragHandle), findsNothing);
      await t.tap(find.text('头部追踪'));
      await t.pumpAndSettle();
      expect(find.byType(p.PopupMenu), findsNothing);
      expect(d.calls.last.$1, 'change');
      expect(d.calls.last.$2, {'key': 'spatial', 'value': 2});

      // Control tab opens Master Tuning in a floating popup with Off + official presets.
      await t.tap(find.text('控制').last);
      await t.pumpAndSettle();
      expect(find.text('大师调音'), findsOneWidget);
      await scrollAndTap(t, find.text('大师调音'));
      expect(find.byType(p.PopupMenu), findsOneWidget);
      expect(find.text('关闭'), findsWidgets);
      await t.tap(find.text('丹拿特调'));
      await t.pumpAndSettle();
      expect(d.calls.last.$2, {'key': 'eq', 'value': 7});

      d.device = Map<String, dynamic>.of(d.device)..remove('eqModes');
      d.controls['eq']['value'] = 7;
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('丹拿特调'), findsNothing);
      expect(find.text('预设 5'), findsOneWidget);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'hidden features are checked from debug settings and added individually',
    (t) async {
      t.view.physicalSize = const Size(440, 950);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);

      final d = Harness()..show();
      d.device = {
        ...d.device,
        'capabilities': [3, 7, 8, 34, 47, 59],
        'controls': <String, dynamic>{
          ...(d.device['controls'] as Data),
          'cycle': {
            'value': 7,
            'options': [3, 5, 6, 7],
          },
          'cycleRight': {
            'value': 6,
            'options': [3, 5, 6, 7],
          },
          'freeTalk': {
            'value': 1,
            'options': [0, 1],
          },
          'windPlus': {
            'value': 0,
            'options': [0, 1],
          },
        },
      };

      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      // Long press modes live under gestures, ANC switches under noise control.
      await t.tap(find.text('控制').last);
      await t.pumpAndSettle();
      expect(find.text('左耳长按切换模式'), findsNothing);
      await scrollAndTap(t, find.text('耳机手势'));
      expect(find.text('左耳长按切换模式'), findsOneWidget);
      expect(find.text('右耳长按切换模式'), findsOneWidget);
      await t.tap(find.byTooltip('返回'));
      await t.pumpAndSettle();
      await t.scrollUntilVisible(
        find.text('降噪控制'),
        -200,
        scrollable: find.byType(Scrollable).first,
      );
      await t.pumpAndSettle();
      expect(find.text('智能免摘对话'), findsOneWidget);
      expect(find.text('防风噪功能'), findsOneWidget);

      await t.tap(find.text('设置').last);
      await t.pumpAndSettle();
      expect(find.text('隐藏功能'), findsNothing);
      await openDebugSettingsFromSettings(t);
      await scrollAndTap(t, find.text('隐藏功能'));
      expect(d.calls.last.$1, 'discover');
      expect(d.calls.last.$2, {'auto': true});
      expect(find.text('全部能力位探测'), findsNothing);
      d.device['discovery'] = {
        'scannedAt': 1720000000000,
        'enabled': <String>[],
        'items': [
          {'key': 'host', 'bit': 59, 'cmd': 306, 'status': 'ok'},
          {'key': 'gestures', 'bit': 3, 'cmd': 0, 'status': 'experimental'},
        ],
      };
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('多设备连接'), findsOneWidget);
      expect(find.text('扩展可选动作'), findsOneWidget);
      expect(find.text('自定义均衡器解禁'), findsNothing);
      await t.tap(find.text('多设备连接'));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'featureSelection');
      expect(d.calls.last.$2, {'key': 'host', 'enabled': true});
      d.device['discovery']['enabled'] = ['host'];
      d.emit();
      await t.pumpAndSettle();
      await t.binding.handlePopRoute();
      await t.pumpAndSettle();
      expect(find.text('调试设置'), findsOneWidget);
      expect(find.text('已添加 1 项'), findsOneWidget);
      await scrollAndTap(t, find.text('隐藏功能'));
      expect(d.sent.where((op) => op == 'discover'), hasLength(1));
      await scrollAndTap(t, find.text('固件能力详情'));
      expect(find.text('Bit 34'), findsOneWidget);
      expect(find.text('Bit 59'), findsOneWidget);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'long-press cycle mode uses inline checkboxes and enforces at least two modes',
    (t) async {
      t.view.physicalSize = const Size(440, 950);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);

      final d = Harness()..show();
      d.device = {
        ...d.device,
        'controls': <String, dynamic>{
          ...(d.device['controls'] as Data),
          'cycle': {
            'value': 7,
            'options': [3, 5, 6, 7],
          },
        },
      };

      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      await t.tap(find.text('控制').last);
      await t.pumpAndSettle();

      final cycleControl = find.byKey(const ValueKey('cycleControl.cycle'));
      expect(cycleControl, findsNothing);
      await scrollAndTap(t, find.text('耳机手势'));
      expect(cycleControl, findsOneWidget);
      expect(find.text('长按切换模式'), findsOneWidget);
      expect(find.text('至少选择 2 项'), findsOneWidget);

      // Uncheck '关闭' (bit 1): 7 -> 6 (降噪 + 通透) directly without a sheet.
      await t.tap(find.byKey(const ValueKey('cycle.cycle.1')));
      await t.pumpAndSettle();
      expect(find.byType(p.SheetDragHandle), findsNothing);
      expect(d.calls.last.$1, 'change');
      expect(d.calls.last.$2, {'key': 'cycle', 'value': 6});

      // Confirm device update to mask 6 (only 降噪 + 通透 checked).
      d.device = {
        ...d.device,
        'controls': <String, dynamic>{
          ...(d.device['controls'] as Data),
          'cycle': {
            'value': 6,
            'options': [3, 5, 6, 7],
          },
        },
      };
      d.emit();
      await t.pumpAndSettle();

      // Attempting to uncheck '降噪' (bit 2) while only 2 items remain is blocked.
      final callsBefore = d.calls.length;
      await t.tap(find.byKey(const ValueKey('cycle.cycle.2')));
      await t.pump(const Duration(milliseconds: 200));
      expect(d.calls.length, callsBefore);

      // Re-checking '关闭' (bit 1) restores mask 7.
      await t.tap(find.byKey(const ValueKey('cycle.cycle.1')));
      await t.pumpAndSettle();
      expect(d.calls.length, callsBefore + 1);
      expect(d.calls.last.$2, {'key': 'cycle', 'value': 7});

      // Confirm mask 7 before checking gesture settings page.
      d.device = {
        ...d.device,
        'controls': <String, dynamic>{
          ...(d.device['controls'] as Data),
          'cycle': {
            'value': 7,
            'options': [3, 5, 6, 7],
          },
        },
      };
      d.emit();
      await t.pumpAndSettle();

      // Reopening gestures preserves the latest reported selection.
      await t.tap(find.byTooltip('返回'));
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('耳机手势'));
      expect(find.byKey(const ValueKey('cycleControl.cycle')), findsOneWidget);
      await t.tap(find.byKey(const ValueKey('cycle.cycle.4')));
      await t.pumpAndSettle();
      expect(d.calls.last.$2, {'key': 'cycle', 'value': 3});
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'sound settings render BassWave, alert sound volume, and 3-band EQ as inline sliders with official HeyMelody names',
    (t) async {
      final d = Harness()..show();
      d.device = {
        ...d.device,
        'controls': <String, dynamic>{
          ...(d.device['controls'] as Data),
          'bass': {
            'value': 0,
            'options': [0, 1],
          },
          'boost': {
            'value': 0,
            'options': [-5, -4, -3, -2, -1, 0, 1, 2, 3, 4, 5],
          },
          'prompt': {
            'value': 4,
            'options': [1, 2, 3, 4, 5, 6, 7, 8, 9, 10],
          },
          'low': {
            'value': 0,
            'options': [-6, -5, -4, -3, -2, -1, 0, 1, 2, 3, 4, 5, 6],
          },
          'mid': {
            'value': 2,
            'options': [-6, -5, -4, -3, -2, -1, 0, 1, 2, 3, 4, 5, 6],
          },
          'high': {
            'value': -1,
            'options': [-6, -5, -4, -3, -2, -1, 0, 1, 2, 3, 4, 5, 6],
          },
        },
      };

      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      await t.tap(find.text('控制').last);
      await t.pumpAndSettle();

      // Alert sound volume slider lives directly under Controls & Fit on ControlPage.
      final controlScrollable = find
          .byWidgetPredicate(
            (w) => w is Scrollable && w.axisDirection == AxisDirection.down,
          )
          .first;
      await t.scrollUntilVisible(
        find.text('耳机提示音'),
        200,
        scrollable: controlScrollable,
      );
      await t.pumpAndSettle();
      expect(find.text('耳机提示音'), findsOneWidget);
      expect(find.text('40%'), findsOneWidget);
      final promptSlider = find.byKey(const ValueKey('slider.prompt'));
      expect(promptSlider, findsOneWidget);
      await t.drag(promptSlider, const Offset(120, 0));
      await t.pumpAndSettle();
      final promptCall = d.calls.lastWhere(
        (c) => c.$1 == 'change' && c.$2['key'] == 'prompt',
      );
      expect(promptCall.$2['value'] as int, greaterThan(4));

      // Scroll back up to Sound Settings for 3-band EQ & BassWave™.
      await t.scrollUntilVisible(
        find.text('均衡器与音效'),
        -200,
        scrollable: controlScrollable,
      );
      await t.pumpAndSettle();
      await t.tap(find.text('均衡器与音效'));
      await t.pumpAndSettle();

      // Three-band EQ sliders are visible immediately.
      expect(find.text('低频'), findsOneWidget);
      expect(find.text('中频'), findsOneWidget);
      expect(find.text('+2'), findsOneWidget);
      expect(find.text('高频'), findsOneWidget);
      expect(find.text('-1'), findsOneWidget);
      expect(find.byKey(const ValueKey('slider.low')), findsOneWidget);
      expect(find.byKey(const ValueKey('slider.mid')), findsOneWidget);
      expect(find.byKey(const ValueKey('slider.high')), findsOneWidget);

      // Scroll to BassWave™动态低音.
      final scrollable = find.byType(Scrollable).last;
      await t.scrollUntilVisible(
        find.text('BassWave™动态低音'),
        200,
        scrollable: scrollable,
      );
      await t.pumpAndSettle();

      expect(find.text('BassWave™动态低音'), findsOneWidget);
      expect(find.byKey(const ValueKey('slider.prompt')), findsNothing);
      // BassWave slider stays hidden while BassWave switch is off (matches HeyMelody).
      expect(find.byKey(const ValueKey('slider.boost')), findsNothing);

      // Enable BassWave™动态低音; embedded slider appears with official 减弱 / 增强 endpoints.
      d.device = {
        ...d.device,
        'controls': <String, dynamic>{
          ...(d.device['controls'] as Data),
          'bass': {
            'value': 1,
            'options': [0, 1],
          },
        },
      };
      d.emit();
      await t.pumpAndSettle();

      final boostSlider = find.byKey(const ValueKey('slider.boost'));
      expect(boostSlider, findsOneWidget);
      expect(find.text('减弱'), findsOneWidget);
      expect(find.text('增强'), findsOneWidget);

      // Drag BassWave slider right -> commits boost > 0 on release without opening a popup.
      await t.scrollUntilVisible(boostSlider, 150, scrollable: scrollable);
      await t.pumpAndSettle();
      await t.drag(boostSlider, const Offset(120, 0));
      await t.pumpAndSettle();
      expect(find.byType(p.SheetDragHandle), findsNothing);
      final boostCall = d.calls.lastWhere(
        (c) => c.$1 == 'change' && c.$2['key'] == 'boost',
      );
      expect(boostCall.$2['value'] as int, greaterThan(0));
      expect(t.takeException(), isNull);
    },
  );
}
