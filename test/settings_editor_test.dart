import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/debug_settings.dart';

import 'widget_test.dart' show Harness, scrollAndTap;

void main() {
  testWidgets('display diagnostics refresh after changing system weight', (
    t,
  ) async {
    t.view.physicalSize = const Size(354, 792);
    t.view.devicePixelRatio = 1;
    t.platformDispatcher.textScaleFactorTestValue = 1.3;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
    addTearDown(t.platformDispatcher.clearAccessibilityFeaturesTestValue);
    var readings = <String, Object?>{
      'fontWeightScale': 100,
      'fontWeightAdjustment': 0,
      'backLayoutRefreshed': true,
    };
    var calls = 0;
    t.binding.defaultBinaryMessenger.setMockStreamHandler(
      Devices.events,
      MockStreamHandler.inline(
        onListen: (_, sink) => sink.success(
          jsonEncode({'id': 1, 'phase': 'connected', 'device': {}}),
        ),
      ),
    );
    t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      Devices.endpoint,
      (call) async {
        if (call.method == 'theme') return '{}';
        if (call.method == 'lobby') return null;
        expect(call.method, 'status');
        calls++;
        return jsonEncode({'display': readings});
      },
    );
    await t.pumpWidget(const OPods());
    await t.pumpAndSettle();
    final d = t.widget<AppShell>(find.byType(AppShell)).d;
    expect(d.fontWeightScale, 100);
    expect(calls, 1);
    Navigator.of(t.element(find.byType(AppShell)))
        .push(MaterialPageRoute<void>(builder: (_) => DebugSettingsPage(d: d)));
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('系统字重'));
    expect(find.text('已重新提交窗口属性'), findsOneWidget);
    expect(find.text('fontWeightScale'), findsOneWidget);
    expect(find.text('fontWeightAdjustment'), findsOneWidget);
    expect(find.text('boldText'), findsOneWidget);
    expect(find.text('100'), findsOneWidget);
    expect(find.text('0'), findsOneWidget);
    expect(find.text('关闭'), findsOneWidget);
    expect(calls, 1);

    t.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    readings = {
      'fontWeightScale': 125,
      'fontWeightAdjustment': 300,
      'backLayoutRefreshed': true,
    };
    t.platformDispatcher.accessibilityFeaturesTestValue =
        const FakeAccessibilityFeatures(boldText: true);
    t.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await t.pumpAndSettle();
    expect(calls, 2);
    expect(d.fontWeightScale, 125);
    await d.request('theme');
    await t.pumpAndSettle();
    expect(d.fontWeightScale, 125);
    expect(find.text('125'), findsOneWidget);
    expect(find.text('300'), findsOneWidget);
    expect(find.text('开启'), findsOneWidget);

    readings = {'fontWeightScale': null, 'backLayoutRefreshed': false};
    await t.tap(find.byTooltip('刷新字重读数'));
    await t.pumpAndSettle();
    expect(calls, 3);
    expect(d.fontWeightScale, isNull);
    expect(find.text('未提供'), findsNWidgets(2));
    expect(find.text('已重新提交窗口属性'), findsNothing);
    expect(t.takeException(), isNull);
  });

  for (final sample in [
    (const Size(360, 640), 300.0),
    (const Size(690, 320), 180.0),
  ]) {
    testWidgets('source input with keyboard ${sample.$1}', (t) async {
      t.view.physicalSize = sample.$1;
      t.view.devicePixelRatio = 1;
      t.platformDispatcher.textScaleFactorTestValue = 1.4;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      addTearDown(t.view.resetViewInsets);
      addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
      final d = Harness()..show();
      d.env['artworkSource'] = 'https://example.com/artwork.json';
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      Navigator.of(
        t.element(find.byType(AppShell)),
      ).push(MaterialPageRoute<void>(builder: (_) => DebugSettingsPage(d: d)));
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('图片来源'));
      expect(find.byType(p.AlertDialog), findsNothing);
      expect(find.text('恢复默认'), findsOneWidget);
      await t.tap(find.byType(EditableText));
      t.view.viewInsets = FakeViewPadding(bottom: sample.$2);
      await t.pumpAndSettle();
      expect(t.takeException(), isNull);
      await t.enterText(
        find.byType(p.TextFormField),
        'http://example.com/invalid',
      );
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('保存'));
      expect(find.text('请输入有效的 HTTPS 清单地址'), findsOneWidget);
      expect(d.calls.where((c) => c.$1 == 'artworkConfig'), isEmpty);
      await t.enterText(
        find.byType(p.TextFormField),
        ' https://example.com/updated.json ',
      );
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('保存'));
      expect(d.calls.where((c) => c.$1 == 'artworkConfig').last.$2, {
        'source': 'https://example.com/updated.json',
      });
      expect(find.byType(p.TextFormField), findsNothing);
      expect(t.takeException(), isNull);

      t.view.resetViewInsets();
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('图片来源'));
      final count = d.calls.length;
      await t.enterText(
        find.byType(p.TextFormField),
        'https://example.com/abandoned.json',
      );
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('取消'));
      expect(d.calls.length, count);
      await scrollAndTap(t, find.text('图片来源'));
      t.view.viewInsets = FakeViewPadding(bottom: sample.$2);
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('恢复默认'));
      expect(d.calls.where((c) => c.$1 == 'artworkConfig').last.$2, {
        'source': '',
      });
      expect(t.takeException(), isNull);
    });
  }
}
