import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/control.dart';
import 'package:opods/ui/endurance.dart';
import 'package:opods/ui/posture.dart';
import 'package:opods/ui/shared.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import 'widget_test.dart' show Harness, scrollAndTap;

const _a = 'AA:BB:CC:DD:EE:01';
const _b = 'AA:BB:CC:DD:EE:02';
const _keys = [
  'anc',
  'eq',
  'wear',
  'posture',
  'postureMonitor',
  'fit',
  'gesture.1.1.2',
  'ring',
  'eco',
];

Future<void> _mount(WidgetTester t, Devices d) async {
  t.view.physicalSize = const Size(390, 1200);
  t.view.devicePixelRatio = 1;
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  if (!d.isCurrentDeviceOnline) {
    await scrollAndTap(t, find.byKey(const ValueKey('saved-device-$_a')));
  }
  await t.tap(find.text('控制'));
  await t.pumpAndSettle();
}

void main() {
  testWidgets(
    'a reconnect uses the last complete layout without replaying values',
    (t) async {
      final d = Harness()..addDevice(_a, 'OPPO Enco X3');
      addTearDown(d.dispose);
      late MockStreamHandlerEventSink sink;
      t.binding.defaultBinaryMessenger.setMockStreamHandler(
        Devices.events,
        MockStreamHandler.inline(
          onListen: (_, events) {
            sink = events;
          },
        ),
      );
      await d.attach();
      await t.pump();
      Future<void> emit(String phase, int id, Data device) async {
        sink.success(
          jsonEncode({
            'id': id,
            'phase': phase,
            if (phase != 'idle') 'address': _a,
            'device': device,
          }),
        );
        await t.pump();
      }

      final complete = {
        'verified': true,
        'ready': true,
        'controlsReady': true,
        'product': '067410',
        'model': 'Enco X3',
        'controls': {
          'wear': {
            'value': 1,
            'options': [0, 1],
          },
          'eco': {
            'value': 1,
            'options': [0, 1],
          },
        },
        'posture': <String, dynamic>{},
      };
      await emit('connected', 1, complete);
      expect(d.value('wear'), 1);
      await emit('idle', 2, {});
      expect(d.displayControlKeys, containsAll(['wear', 'eco', 'posture']));
      expect(d.value('wear'), isNull);
      await emit('connected', 3, {
        ...complete,
        'controlsReady': false,
        'controls': {},
      });
      expect(d.editable, isFalse);
      expect(d.displayControlKeys, contains('eco'));
      await emit('idle', 4, {});
      expect(d.displayControlKeys, contains('wear'));
      d.removeDevice(_a);
      d.addDevice(_a, 'Enco X3');
      expect(d.displayControlKeys, isEmpty);
    },
  );

  testWidgets('a sync notice floats once without moving or blocking controls', (
    t,
  ) async {
    final d = Harness()..show();
    await _mount(t, d);
    final target = find.text('佩戴检测');
    final top = t.getTopLeft(target);
    final message = find.text(resultMessages['busy']!);
    d.device['result'] = 'busy';
    d.emit();
    await t.pumpAndSettle();
    expect(message, findsOneWidget);
    expect(
      find.descendant(of: find.byType(ControlPage), matching: message),
      findsNothing,
    );
    expect(
      find.ancestor(of: message, matching: find.byType(p.BannerHost)),
      findsOneWidget,
    );
    expect(t.getTopLeft(target), top);
    await t.pump(const Duration(seconds: 4));
    await t.pumpAndSettle();
    d.emit();
    await t.pumpAndSettle();
    expect(message, findsNothing);
    d.device['result'] = 'accepted';
    d.emit();
    await t.pumpAndSettle();
    expect(find.text(resultMessages['accepted']!), findsNothing);
    d.device['result'] = 'busy';
    d.emit();
    await t.pumpAndSettle();
    expect(message, findsOneWidget);
  });

  testWidgets(
    'cold start shows only selected inventory, with live writes disabled',
    (t) async {
      final d = Devices();
      addTearDown(d.dispose);
      final calls = <String>[];
      t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        Devices.endpoint,
        (call) async {
          calls.add(call.method);
          if (call.method == 'status') {
            return jsonEncode({
              'allowed': true,
              'enabled': true,
              'selectedDevice': _a,
              'savedDevices': [
                {
                  'name': 'OPPO Enco X3',
                  'address': _a,
                  'product': '067410',
                  'controlKeys': _keys,
                },
                {
                  'name': 'Enco Clip2',
                  'address': _b,
                  'product': '06E010',
                  'controlKeys': ['camera'],
                },
              ],
            });
          }
          if (call.method == 'powerHistory') return '[]';
          if (call.method == 'postureHistory') return '{}';
          return null;
        },
      );
      await d.request('status');
      await _mount(t, d);
      expect(d.controls, isEmpty);
      expect(d.displayControlKeys, contains('posture'));
      expect(find.text('尝试连接'), findsNothing);
      // The row and page share one local history request.
      expect(calls.where((c) => c == 'postureHistory'), hasLength(1));
      for (final text in ['省电模式', '降噪控制', '耳机手势', '佩戴检测', '耳塞贴合度检测', '查找耳机']) {
        final action = find.text(text);
        expect(action, findsOneWidget);
        expect(
          find.ancestor(of: action, matching: find.byType(DisabledControls)),
          findsWidgets,
        );
        await t.tap(action, warnIfMissed: false);
        await t.pumpAndSettle();
        expect(find.byType(ControlPage), findsOneWidget);
      }
      expect(find.text('遥控拍照'), findsNothing);
      await scrollAndTap(t, find.text('颈椎健康'));
      expect(find.byType(PosturePage), findsOneWidget);
      expect(calls.where((c) => c == 'postureHistory'), hasLength(1));
      await t.binding.handlePopRoute();
      await t.pumpAndSettle();
      await scrollAndTap(t, find.textContaining('电量与续航'));
      expect(find.byType(EndurancePage), findsOneWidget);
      expect(calls, contains('powerHistory'));
      await t.binding.handlePopRoute();
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('Enco X3'));
      expect(find.text('067410'), findsOneWidget);
      expect(find.text('固件版本'), findsNothing);
      await t.binding.handlePopRoute();
      await t.pumpAndSettle();
      await d.selectDevice(_b);
      await t.pumpAndSettle();
      expect(find.text('遥控拍照'), findsOneWidget);
      expect(find.text('颈椎健康'), findsNothing);
      expect(find.text('佩戴检测'), findsNothing);
      expect(calls, isNot(contains('change')));
      expect(t.takeException(), isNull);
    },
  );

  testWidgets('battery ready does not enable commands before settings sync', (
    t,
  ) async {
    final d = Harness()..show();
    d.device.addAll({'ready': true, 'controlsReady': false});
    await _mount(t, d);
    expect(find.text('正在同步…'), findsOneWidget);
    expect(d.editable, isFalse);
    d.calls.clear();
    await t.tap(find.text('佩戴检测'), warnIfMissed: false);
    d.change('wear', 0);
    await t.pumpAndSettle();
    expect(d.calls, isEmpty);
    d.device['controlsReady'] = true;
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('正在同步…'), findsNothing);
    await scrollAndTap(t, find.text('佩戴检测'));
    expect(d.calls.last.$2, {'key': 'wear', 'value': 0});
  });

  testWidgets(
    'manual refresh keeps dashboard and controls bright and interactive',
    (t) async {
      final d = Harness()..show();
      d.device.addAll({
        'ready': true,
        'controlsReady': true,
        'refreshing': false,
      });
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      // Simulate active manual refresh while already synced.
      d.device = {...d.device, 'refreshing': true};
      d.emit();
      await t.pumpAndSettle();

      expect(d.controlsReady, isTrue);
      expect(d.isRefreshing, isTrue);
      final dimmedDashboardCards = t
          .widgetList<DisabledControls>(find.byType(DisabledControls))
          .where((w) => w.disabled)
          .length;
      expect(dimmedDashboardCards, 0);

      // Control tab must keep live battery pills and interactive switches.
      await t.tap(find.text('控制').last);
      await t.pumpAndSettle();
      expect(find.text('正在同步…'), findsNothing);
      expect(find.textContaining('82%'), findsOneWidget);
      final dimmedControlRows = t
          .widgetList<DisabledControls>(find.byType(DisabledControls))
          .where((w) => w.disabled)
          .length;
      expect(dimmedControlRows, 0);

      await scrollAndTap(t, find.text('佩戴检测'));
      expect(d.calls.last.$2, {'key': 'wear', 'value': 0});
    },
  );
}
