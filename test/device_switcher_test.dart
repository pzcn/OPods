import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/shared.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import 'widget_test.dart' show Harness;

const _x3 = 'AA:BB:CC:DD:EE:01';
const _clip = 'AA:BB:CC:DD:EE:02';

Harness _savedDevices() => Harness()
  ..addDevice(_x3, 'OPPO Enco X3')
  ..addDevice(_clip, 'OPPO Enco Clip2')
  ..show();

Future<BuildContext> _mount(
  WidgetTester tester,
  Harness devices, {
  Size size = const Size(390, 844),
  double textScale = 1,
}) async {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1;
  tester.platformDispatcher.textScaleFactorTestValue = textScale;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
  await tester.pumpWidget(OPods(source: devices));
  await tester.pumpAndSettle();
  return tester.element(find.byType(AppShell));
}

Future<void> _tap(WidgetTester tester, Finder target) async {
  await Scrollable.ensureVisible(tester.element(target), alignment: .5);
  await tester.pumpAndSettle();
  await tester.tap(target);
  await tester.pumpAndSettle();
}

void main() {
  testWidgets('hint leaves space for all of its text before the next panel', (
    tester,
  ) async {
    final devices = Harness()..show();
    final context = await _mount(tester, devices, textScale: 1.4);
    devicePage(
      context,
      devices,
      '说明布局',
      (ctx) => [
        hint(ctx, '调整各频段增益，保存后应用到耳机'),
        const Panel([Text('频段内容')], key: ValueKey('next-panel')),
      ],
    );
    await tester.pumpAndSettle();

    final text = tester.getRect(find.text('调整各频段增益，保存后应用到耳机'));
    final panel = tester.getRect(find.byKey(const ValueKey('next-panel')));
    expect(text.bottom, lessThanOrEqualTo(panel.top));
    expect(tester.takeException(), isNull);
  });

  testWidgets('device heading is not painted underneath the first device', (
    tester,
  ) async {
    final devices = _savedDevices();
    final context = await _mount(tester, devices);
    openDeviceSwitcherSheet(context, devices);
    await tester.pumpAndSettle();

    final heading = tester.getRect(find.text('我的设备'));
    final firstRow = tester.getRect(
      find.byKey(const ValueKey('saved-device-$_x3')),
    );
    expect(heading.bottom, lessThanOrEqualTo(firstRow.top));
    expect(find.text('开启后台自动连接'), findsNothing);
    expect(find.text('移除耳机'), findsNothing);
    expect(find.byTooltip('移除 Enco X3'), findsNothing);
    expect(find.byIcon(Icons.delete_outline_rounded), findsNothing);
    expect(find.text('管理耳机'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('short device picker hugs the bottom without a half-screen gap', (
    tester,
  ) async {
    final devices = Harness()..show();
    final context = await _mount(tester, devices);
    openDeviceSwitcherSheet(context, devices);
    await tester.pumpAndSettle();

    final bounds = tester.getRect(find.byType(BottomSheet));
    expect(bounds.left, closeTo(0, .5));
    expect(bounds.right, closeTo(390, .5));
    expect(bounds.bottom, closeTo(844, .5));
    expect(bounds.height, lessThan(844 / 2));
    expect(find.text('添加已配对耳机').hitTestable(), findsOneWidget);
    expect(find.byTooltip('关闭').hitTestable(), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'small large-text switcher keeps device and footer actions usable',
    (tester) async {
      final devices = _savedDevices();
      final context = await _mount(
        tester,
        devices,
        size: const Size(320, 690),
        textScale: 1.4,
      );
      openDeviceSwitcherSheet(context, devices);
      await tester.pumpAndSettle();

      final heading = tester.getRect(find.text('我的设备'));
      final firstRow = tester.getRect(
        find.byKey(const ValueKey('saved-device-$_x3')),
      );
      expect(heading.bottom, lessThanOrEqualTo(firstRow.top));
      expect(find.text('添加已配对耳机').hitTestable(), findsOneWidget);
      expect(find.text('管理耳机').hitTestable(), findsOneWidget);
      expect(tester.takeException(), isNull);

      devices.calls.clear();
      await tester.tap(find.byKey(const ValueKey('saved-device-$_clip')));
      await tester.pumpAndSettle();
      final selection = devices.calls.singleWhere(
        (call) => call.$1 == 'selectDevice',
      );
      expect(selection.$2, {'address': _clip});
      expect(find.text('切换设备'), findsNothing);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets(
    'landscape keeps the list and its actions reachable above the system bar',
    (tester) async {
      final devices = _savedDevices();
      for (var i = 3; i <= 8; i++) {
        devices.addDevice('AA:BB:CC:DD:EE:0$i', '测试耳机 $i');
      }
      devices.show();
      tester.view.padding = const FakeViewPadding(bottom: 24);
      addTearDown(tester.view.resetPadding);
      final context = await _mount(
        tester,
        devices,
        size: const Size(690, 320),
        textScale: 1.4,
      );
      openDeviceSwitcherSheet(context, devices);
      await tester.pumpAndSettle();

      expect(
        find.byKey(const ValueKey('saved-device-$_x3')).hitTestable(),
        findsOneWidget,
      );
      await tester.ensureVisible(find.text('管理耳机'));
      await tester.pumpAndSettle();
      expect(find.text('管理耳机').hitTestable(), findsOneWidget);
      expect(
        tester.getRect(find.text('管理耳机')).bottom,
        lessThanOrEqualTo(320 - 24),
      );
      expect(find.byTooltip('关闭').hitTestable(), findsOneWidget);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets(
    'switcher and management agree on unnamed and connecting devices',
    (tester) async {
      final devices = _savedDevices()
        ..phase = 'connecting'
        ..activeAddress = _x3.toLowerCase();
      devices.savedDevices.first['name'] = '   ';
      final context = await _mount(tester, devices);
      openDeviceSwitcherSheet(context, devices);
      await tester.pumpAndSettle();

      Finder inRow(String key, Finder child) =>
          find.descendant(of: find.byKey(ValueKey(key)), matching: child);
      for (final prefix in ['saved', 'managed']) {
        if (prefix == 'managed') {
          await tester.tap(find.text('管理耳机'));
          await tester.pumpAndSettle();
        }
        final first = '$prefix-device-$_x3';
        final second = '$prefix-device-$_clip';
        expect(inRow(first, find.text('我的耳机')), findsOneWidget);
        expect(inRow(first, find.text('正在连接…')), findsOneWidget);
        expect(inRow(second, find.text('Enco Clip2')), findsOneWidget);
        if (prefix == 'saved') {
          expect(
            inRow(second, find.byIcon(Icons.check_rounded)),
            findsOneWidget,
          );
          expect(inRow(second, find.text('未连接')), findsOneWidget);
        } else {
          expect(inRow(second, find.text('当前设备 · 未连接')), findsOneWidget);
        }
      }
    },
  );

  testWidgets('current headset is marked and selecting it does not reconnect', (
    tester,
  ) async {
    final devices = _savedDevices()
      ..phase = 'connected'
      ..activeAddress = _clip;
    final context = await _mount(tester, devices);
    openDeviceSwitcherSheet(context, devices);
    await tester.pumpAndSettle();
    final selected = find.byKey(const ValueKey('saved-device-$_clip'));
    expect(
      find.descendant(of: selected, matching: find.byIcon(Icons.check_rounded)),
      findsOneWidget,
    );
    expect(
      find.descendant(of: selected, matching: find.text('已连接')),
      findsOneWidget,
    );
    devices.calls.clear();
    await tester.tap(selected);
    await tester.pumpAndSettle();
    expect(find.text('切换设备'), findsNothing);
    expect(devices.calls.where((call) => call.$1 == 'selectDevice'), isEmpty);
  });

  testWidgets(
    'management opens after the switcher exits and owns its actions',
    (tester) async {
      final devices = _savedDevices();
      final context = await _mount(tester, devices);
      openDeviceSwitcherSheet(context, devices);
      await tester.pumpAndSettle();
      await tester.tap(find.text('管理耳机'));
      for (var frame = 0; frame < 45; frame++) {
        await tester.pump(const Duration(milliseconds: 20));
        if (find.text('耳机管理', skipOffstage: false).evaluate().isNotEmpty) {
          expect(
            find.byType(p.SheetDragHandle, skipOffstage: false),
            findsNothing,
            reason: 'management must wait for the outgoing sheet to disappear',
          );
        }
      }
      await tester.pumpAndSettle();
      expect(find.text('耳机管理'), findsOneWidget);
      expect(find.text('切换设备'), findsNothing);

      final managed = find.byKey(const ValueKey('managed-device-$_x3'));
      devices.calls.clear();
      await _tap(
        tester,
        find.descendant(of: managed, matching: find.text('开启后台自动连接')),
      );
      expect(devices.calls.single.$1, 'companionAssociate');
      expect(devices.calls.single.$2['address'], _x3);

      final remove = find.descendant(of: managed, matching: find.text('移除耳机'));
      await _tap(tester, remove);
      expect(find.text('移除「Enco X3」？'), findsOneWidget);
      expect(devices.savedDevices, hasLength(2));
      expect(devices.calls.where((call) => call.$1 == 'removeDevice'), isEmpty);
      await tester.tap(find.text('取消'));
      await tester.pumpAndSettle();
      expect(devices.savedDevices, hasLength(2));

      await _tap(tester, remove);
      await tester.tap(find.text('移除'));
      await tester.pumpAndSettle();
      expect(devices.savedDevices, hasLength(1));
      expect(devices.savedDevices.single['address'], _clip);
      expect(
        devices.calls.singleWhere((call) => call.$1 == 'removeDevice').$2,
        {'address': _x3},
      );
      expect(find.text('耳机管理'), findsOneWidget);
      expect(tester.takeException(), isNull);
    },
  );
}
