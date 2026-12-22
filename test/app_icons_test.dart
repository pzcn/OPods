import 'dart:async';
import 'dart:convert';

import 'package:flutter/services.dart' show PlatformException;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import 'widget_test.dart' show Harness, scrollAndTap;

final _png = base64Decode(
  'iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVQIW2NgYGD4DwABBAEBCQn0NgAAAABJRU5ErkJggg==',
);

final _icons = [
  for (final (id, group, zh, en) in const [
    ('default', 'classic', '默认', 'Default'),
    ('onyx', 'classic', '曜黑', 'Onyx'),
    ('orange', 'color', '橙橘', 'Tangerine'),
    ('rainbow', 'gradient', '彩虹', 'Rainbow'),
  ])
    {'id': id, 'group': group, 'zh': zh, 'en': en, 'preview': _png},
];

Finder _selected(String id) => find.descendant(
  of: find.byKey(ValueKey('app-icon-$id')),
  matching: find.byType(p.SelectionBadge),
);

Future<Harness> _open(WidgetTester t, {bool english = false}) async {
  t.view.devicePixelRatio = 1;
  t.view.physicalSize = english ? const Size(320, 690) : const Size(408, 900);
  addTearDown(t.view.resetDevicePixelRatio);
  addTearDown(t.view.resetPhysicalSize);
  final d = Harness()
    ..show()
    ..setLanguage(english ? 'en' : 'zh');
  if (english) {
    d.setTextScale(enabled: true, scale: 1.35);
    d.setTheme('dark');
  }
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  await t.tap(find.text(english ? 'Settings' : '设置').last);
  await t.pumpAndSettle();
  await scrollAndTap(t, find.text(english ? 'App icon' : '应用图标'));
  return d;
}

void main() {
  testWidgets(
    'chooses native launcher icon and restores default without refetching',
    (t) async {
      var loads = 0;
      final changes = <String>[];
      t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        Devices.endpoint,
        (call) async {
          if (call.method == 'appIcons') {
            loads++;
            return _icons;
          }
          if (call.method == 'setAppIcon') {
            changes.add(jsonDecode(call.arguments as String)['icon'] as String);
            return true;
          }
          return null;
        },
      );
      final d = await _open(t);
      expect(_selected('default'), findsOneWidget);
      expect(find.text('经典'), findsOneWidget);
      expect(find.text('纯色'), findsOneWidget);
      expect(find.text('渐变'), findsOneWidget);
      await t.tap(find.text('默认'));
      await t.pumpAndSettle();
      expect(changes, isEmpty);
      await scrollAndTap(t, find.text('彩虹'));
      expect(_selected('rainbow'), findsOneWidget);
      expect(d.appIcon, 'rainbow');
      await t.binding.handlePopRoute();
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('应用图标'));
      expect(_selected('rainbow'), findsOneWidget);
      await t.tap(find.byTooltip('恢复默认图标'));
      await t.pumpAndSettle();
      expect(_selected('default'), findsOneWidget);
      expect(changes, ['rainbow', 'default']);
      expect(loads, 1);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'failed or concurrent icon changes preserve the current selection',
    (t) async {
      final result = Completer<bool>();
      var changes = 0;
      t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        Devices.endpoint,
        (call) async {
          if (call.method == 'appIcons') return _icons;
          if (call.method == 'setAppIcon') {
            changes++;
            return result.future;
          }
          return null;
        },
      );
      final d = await _open(t, english: true);
      await scrollAndTap(t, find.text('Tangerine'));
      await scrollAndTap(t, find.text('Rainbow'));
      expect(changes, 1);
      result.complete(false);
      await t.pumpAndSettle();
      expect(
        find.text('Could not change the icon. Try again.'),
        findsOneWidget,
      );
      expect(d.appIcon, 'default');
      expect(t.takeException(), isNull);
    },
  );

  testWidgets('failed preview loads are retried only on demand', (t) async {
    var loads = 0;
    t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      Devices.endpoint,
      (call) async {
        if (call.method != 'appIcons') return null;
        if (++loads <= 2) throw PlatformException(code: 'unavailable');
        return _icons;
      },
    );
    await _open(t);
    expect(find.text('无法加载应用图标'), findsOneWidget);
    expect(loads, 1);
    await scrollAndTap(t, find.text('重试'));
    expect(find.text('无法加载应用图标'), findsOneWidget);
    await scrollAndTap(t, find.text('重试'));
    expect(_selected('default'), findsOneWidget);
    expect(loads, 3);
    expect(t.takeException(), isNull);
  });

  testWidgets('current icon survives unrelated settings responses', (t) async {
    final d = Devices();
    addTearDown(d.dispose);
    t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      Devices.endpoint,
      (call) async {
        if (call.method == 'status') return '{"appIcon":"onyx"}';
        return '{}';
      },
    );
    await d.request('status');
    await d.request('theme');
    expect(d.appIcon, 'onyx');
  });
}
