import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/shared.dart';

import 'widget_test.dart' show Harness;

const _x3 = 'AA:BB:CC:DD:EE:01';
const _clip = 'AA:BB:CC:DD:EE:02';
final _lobby = find.byKey(const ValueKey('deviceLobby'));
Finder _card(String address) => find.byKey(ValueKey('saved-device-$address'));

void Function(Data) _eventSender(WidgetTester tester) {
  late MockStreamHandlerEventSink events;
  tester.binding.defaultBinaryMessenger.setMockStreamHandler(
    Devices.events,
    MockStreamHandler.inline(
      onListen: (_, sink) {
        events = sink;
      },
    ),
  );
  return (event) => events.success(jsonEncode(event));
}

Harness _savedDevices() => Harness()
  ..addDevice(_x3, 'OPPO Enco X3')
  ..addDevice(_clip, 'OPPO Enco Clip2')
  ..show();

Future<void> _mount(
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
}

Future<void> _openSwitcher(WidgetTester tester) async {
  await tester.tap(find.byTooltip('切换设备'));
  await tester.pumpAndSettle();
  expect(_lobby, findsOneWidget);
  expect(find.byType(BottomSheet), findsNothing);
}

Future<void> _tap(WidgetTester tester, Finder target) async {
  await Scrollable.ensureVisible(tester.element(target), alignment: .5);
  await tester.pumpAndSettle();
  await tester.tap(target);
  await tester.pumpAndSettle();
}

void main() {
  testWidgets(
    'a launch route change selects the active headset but waits for its handshake',
    (tester) async {
      final push = _eventSender(tester);
      final calls = <Data>[];
      tester.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        Devices.endpoint,
        (call) async {
          if (call.method == 'lobby') {
            calls.add(jsonDecode(call.arguments as String) as Data);
          }
          if (call.method != 'status') return null;
          return jsonEncode({
            'allowed': true,
            'enabled': true,
            'selectedDevice': _clip,
            'savedDevices': [
              {'address': _x3, 'name': 'Enco X3'},
              {'address': _clip, 'name': 'Enco Clip2'},
            ],
          });
        },
      );
      await tester.pumpWidget(const OPods());
      await tester.pumpAndSettle();
      expect(_lobby, findsOneWidget);
      expect(calls.last['visible'], isTrue);
      expect(calls.last['automatic'], isTrue);
      push({'id': 3, 'phase': 'connecting', 'address': _clip, 'device': {}});
      await tester.pumpAndSettle();
      final beforeFailure = calls.length;
      push({'id': 3, 'phase': 'idle', 'address': null, 'device': {}});
      await tester.pumpAndSettle();
      expect(calls, hasLength(beforeFailure + 1));
      expect(calls.last['automatic'], isTrue);
      push({
        'connectedAddresses': [_x3.toLowerCase()],
        'selectedDevice': _x3,
      });
      await tester.pumpAndSettle();
      expect(
        find.descendant(of: _card(_x3), matching: find.text('蓝牙已连接')),
        findsOneWidget,
      );
      expect(
        find.descendant(of: _card(_clip), matching: find.text('未连接')),
        findsOneWidget,
      );
      for (final phase in ['connecting', 'identifying', 'connected']) {
        push({
          'id': 4,
          'phase': phase,
          'address': _x3.toLowerCase(),
          'device': {'model': 'OPPO Enco X3'},
        });
        await tester.pumpAndSettle();
        if (phase != 'connected') {
          expect(_lobby, findsOneWidget);
          expect(find.byType(AppShell), findsNothing);
        }
      }
      expect(_lobby, findsNothing);
      expect(find.text('Enco X3'), findsOneWidget);
      expect(calls.last['visible'], isFalse);
      expect(
        tester.widget<AppShell>(find.byType(AppShell)).d.selectedAddress,
        _x3,
      );
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets(
    'a connection while settings are open waits for the user to return',
    (tester) async {
      final devices = _savedDevices()..phase = 'idle';
      await _mount(tester, devices);
      await tester.tap(find.byTooltip('设置'));
      await tester.pumpAndSettle();
      expect(find.text('外观'), findsOneWidget);
      devices
        ..activeAddress = _clip
        ..phase = 'connected'
        ..emit();
      await tester.pumpAndSettle();
      expect(find.text('外观'), findsOneWidget);
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      expect(_lobby, findsNothing);
      expect(find.text('仪表盘'), findsOneWidget);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets(
    'manual switching preserves the previous tab and ignores old session reports',
    (tester) async {
      final push = _eventSender(tester);
      final devices = _savedDevices()
        ..activeAddress = _clip
        ..phase = 'connected';
      await devices.attach();
      addTearDown(devices.dispose);
      await _mount(tester, devices);
      await tester.tap(find.text('控制'));
      await tester.pumpAndSettle();
      expect(find.text('耳机控制'), findsOneWidget);
      await _openSwitcher(tester);
      final watch = devices.calls.lastWhere((call) => call.$1 == 'lobby');
      expect(watch.$2['visible'], isTrue);
      expect(watch.$2['automatic'], isFalse);
      devices.emit();
      await tester.pumpAndSettle();
      expect(_lobby, findsOneWidget);
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      expect(find.text('耳机控制'), findsOneWidget);

      await _openSwitcher(tester);
      await _tap(tester, _card(_x3));
      expect(devices.selectedAddress, _x3);
      push({
        'connectedAddresses': [_clip, _x3],
        'selectedDevice': _clip,
      });
      await tester.pumpAndSettle();
      expect(devices.selectedAddress, _x3);
      expect(_lobby, findsOneWidget);
      push({
        'id': 2,
        'phase': 'connected',
        'address': _x3,
        'device': {'model': 'OPPO Enco X3'},
      });
      await tester.pumpAndSettle();
      expect(_lobby, findsNothing);
      expect(find.byTooltip('编辑仪表盘'), findsOneWidget);
      expect(
        devices.calls.where((call) => call.$1 == 'selectDevice'),
        hasLength(1),
      );
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('hint leaves space for all of its text before the next panel', (
    tester,
  ) async {
    final devices = Harness()..show();
    await _mount(tester, devices, textScale: 1.4);
    devicePage(
      tester.element(find.byType(AppShell)),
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

  testWidgets(
    'saved earbuds keep the same list layout and order as status changes',
    (tester) async {
      final d = _savedDevices()..phase = 'idle';
      await _mount(tester, d);
      final first = tester.getRect(_card(_x3));
      final last = tester.getRect(_card(_clip));
      expect(first.size, last.size);
      expect(first.bottom, lessThanOrEqualTo(last.top));
      expect(
        tester.getTopLeft(find.text('Enco X3')).dx,
        tester.getTopLeft(find.text('Enco Clip2')).dx,
      );
      d.env['connectedAddresses'] = [_clip];
      d
        ..activeAddress = _clip
        ..phase = 'connecting'
        ..emit();
      await tester.pumpAndSettle();
      expect(tester.getRect(_card(_x3)), first);
      expect(tester.getRect(_card(_clip)), last);
      d.removeDevice(_clip);
      await tester.pumpAndSettle();
      expect(tester.getRect(_card(_x3)), first);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('device heading is not painted underneath the first device', (
    tester,
  ) async {
    final devices = _savedDevices();
    await _mount(tester, devices);
    await _openSwitcher(tester);

    final heading = tester.getRect(find.text('我的设备'));
    final firstRow = tester.getRect(_card(_x3));
    expect(heading.bottom, lessThanOrEqualTo(firstRow.top));
    expect(find.text('开启后台自动连接'), findsNothing);
    expect(find.text('移除耳机'), findsNothing);
    expect(find.byTooltip('移除 Enco X3'), findsNothing);
    expect(find.byIcon(Icons.delete_outline_rounded), findsNothing);
    expect(find.text('耳机管理'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('paired devices only appear in the picker until added', (
    tester,
  ) async {
    final devices = Harness()
      ..env = {
        'allowed': true,
        'enabled': true,
        'devices': [
          {'address': _x3, 'name': 'Enco X3', 'suggested': true},
          {'address': _clip, 'name': 'Speaker'},
        ],
      };
    await _mount(tester, devices);
    expect(_lobby, findsOneWidget);
    expect(find.text('Speaker'), findsNothing);
    expect(find.text('Enco X3'), findsNothing);
    await _tap(tester, find.text('添加设备'));
    expect(find.text('Speaker'), findsOneWidget);
    await _tap(tester, find.text('Enco X3'));
    expect(devices.savedDevices.single['address'], _x3);
    expect(_card(_x3), findsOneWidget);
    expect(_card(_clip), findsNothing);
    expect(find.byType(AppShell), findsNothing);
    devices
      ..activeAddress = _x3
      ..phase = 'connected'
      ..device = {'model': 'OPPO Enco X3'}
      ..emit();
    await tester.pumpAndSettle();
    expect(_lobby, findsNothing);
    expect(find.text('Enco X3'), findsOneWidget);
    expect(find.text('仪表盘'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'small large-text switcher keeps device and footer actions usable',
    (tester) async {
      final devices = _savedDevices();
      await _mount(tester, devices, size: const Size(320, 690), textScale: 1.4);
      await _openSwitcher(tester);

      final heading = tester.getRect(find.text('我的设备'));
      final firstRow = tester.getRect(_card(_x3));
      expect(heading.bottom, lessThanOrEqualTo(firstRow.top));
      for (final action in ['添加设备', '耳机管理']) {
        await tester.ensureVisible(find.text(action));
        await tester.pumpAndSettle();
        expect(find.text(action).hitTestable(), findsOneWidget);
      }
      expect(tester.takeException(), isNull);

      devices.calls.clear();
      await _tap(tester, _card(_clip));
      final selection = devices.calls.singleWhere(
        (call) => call.$1 == 'selectDevice',
      );
      expect(selection.$2, {'address': _clip});
      expect(_lobby, findsOneWidget);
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
      await _mount(tester, devices, size: const Size(690, 320), textScale: 1.4);
      await _openSwitcher(tester);

      await tester.ensureVisible(_card(_x3));
      await tester.pumpAndSettle();
      expect(_card(_x3).hitTestable(), findsOneWidget);
      await tester.ensureVisible(find.text('耳机管理'));
      await tester.pumpAndSettle();
      expect(find.text('耳机管理').hitTestable(), findsOneWidget);
      expect(
        tester.getRect(find.text('耳机管理')).bottom,
        lessThanOrEqualTo(320 - 24),
      );
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      expect(_lobby, findsNothing);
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
      await _mount(tester, devices);
      expect(_lobby, findsOneWidget);

      Finder inRow(String key, Finder child) =>
          find.descendant(of: find.byKey(ValueKey(key)), matching: child);
      for (final prefix in ['saved', 'managed']) {
        if (prefix == 'managed') {
          await _tap(tester, find.text('耳机管理'));
        }
        final first = '$prefix-device-$_x3';
        final second = '$prefix-device-$_clip';
        expect(inRow(first, find.text('我的耳机')), findsOneWidget);
        expect(inRow(first, find.text('正在连接…')), findsOneWidget);
        expect(inRow(second, find.text('Enco Clip2')), findsOneWidget);
        if (prefix == 'saved') {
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
    await _mount(tester, devices);
    expect(_lobby, findsNothing);
    await _openSwitcher(tester);
    final selected = _card(_clip);
    expect(
      find.descendant(of: selected, matching: find.text('已连接')),
      findsOneWidget,
    );
    devices.calls.clear();
    await tester.tap(selected);
    await tester.pumpAndSettle();
    expect(_lobby, findsNothing);
    expect(devices.calls.where((call) => call.$1 == 'selectDevice'), isEmpty);
  });

  testWidgets(
    'management owns destructive actions and returns to the updated lobby',
    (tester) async {
      final devices = _savedDevices();
      await _mount(tester, devices);
      await _openSwitcher(tester);
      await _tap(tester, find.text('耳机管理'));
      expect(find.text('耳机管理'), findsOneWidget);
      expect(find.byType(BottomSheet), findsNothing);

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
      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      expect(_lobby, findsOneWidget);
      expect(_card(_x3), findsNothing);
      expect(_card(_clip), findsOneWidget);
      expect(tester.takeException(), isNull);
    },
  );
}
