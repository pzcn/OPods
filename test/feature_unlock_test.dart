import 'dart:async';
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';

import 'widget_test.dart' show Harness, scrollAndTap;

class _FailedResetHarness extends Harness {
  @override
  Future<void> request(String op, [Data args = const {}]) async {
    await super.request(op, args);
    if (op == 'featureSelection') problem = 'Reset failed';
  }
}

Future<void> _openUnlock(WidgetTester t, Harness d) async {
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  await t.tap(find.text('控制').last);
  await t.pumpAndSettle();
  await t.tap(find.bySemanticsLabel('耳机信息'));
  await t.pumpAndSettle();
  await scrollAndTap(t, find.text('功能解锁'));
}

void main() {
  testWidgets('late environment replies cannot undo a newer agreement choice', (
    t,
  ) async {
    final d = Devices();
    addTearDown(d.dispose);
    final oldReply = Completer<String>();
    final messenger = t.binding.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
      if (call.method == 'status') return oldReply.future;
      final args = jsonDecode(call.arguments as String) as Data;
      return jsonEncode({'featureUnlockAccepted': args['accepted']});
    });
    addTearDown(
      () => messenger.setMockMethodCallHandler(Devices.endpoint, null),
    );
    final pendingStatus = d.request('status');
    await d.setFeatureUnlockAccepted(true);
    expect(d.featureUnlockAccepted, isTrue);
    oldReply.complete(jsonEncode({'featureUnlockAccepted': false}));
    await pendingStatus;
    expect(d.featureUnlockAccepted, isTrue);
  });

  for (final transition in ['device', 'reconnect', 'busy', 'scan']) {
    testWidgets(
      'withdrawal stops when $transition changes during confirmation',
      (t) async {
        final d = Harness()..show();
        d.env = {...d.env, 'featureUnlockAccepted': true};
        d.device['discovery'] = {
          'enabled': ['host'],
          'items': <Data>[],
        };
        await _openUnlock(t, d);
        await t.tap(find.byKey(const ValueKey('unlock.disclaimer')));
        await t.pumpAndSettle();
        expect(find.text('撤回免责声明？'), findsOneWidget);
        final callsBefore = d.calls.length;
        switch (transition) {
          case 'device':
            d.show(isClip: true);
            d.env = {...d.env, 'featureUnlockAccepted': true};
            d.device['discovery'] = {
              'enabled': ['wind'],
              'items': <Data>[],
            };
          case 'reconnect':
            d.session++;
          case 'busy':
            d.device['controls'] = {
              ...d.controls,
              'personal': {
                'value': 1,
                'options': [0, 1],
              },
            };
          case 'scan':
            d.device['discovery'] = {
              'enabled': ['host'],
              'running': true,
              'items': <Data>[],
            };
        }
        d.emit();
        await t.pump();
        await t.tap(find.text('恢复默认并隐藏'));
        await t.pump(const Duration(milliseconds: 500));
        expect(d.calls.length, callsBefore);
        expect(d.featureUnlockAccepted, isTrue);
        expect(t.takeException(), isNull);
      },
    );
  }

  testWidgets('an empty completed scan still offers rescan', (t) async {
    final d = Harness()..show();
    d.env = {...d.env, 'featureUnlockAccepted': true};
    d.device['discovery'] = {'scannedAt': 1000, 'items': <Data>[]};
    await _openUnlock(t, d);
    expect(find.text('重新扫描'), findsOneWidget);
    expect(find.text('只读扫描完成，不改任何开关'), findsOneWidget);
    expect(t.takeException(), isNull);
  });

  testWidgets('failed reset keeps the agreement and feature list visible', (
    t,
  ) async {
    final d = _FailedResetHarness()..show();
    d.env = {...d.env, 'featureUnlockAccepted': true};
    d.device['discovery'] = {
      'enabled': ['host'],
      'items': <Data>[],
    };
    await _openUnlock(t, d);
    await t.tap(find.byKey(const ValueKey('unlock.disclaimer')));
    await t.pumpAndSettle();
    await t.tap(find.text('恢复默认并隐藏'));
    await t.pumpAndSettle();
    expect(d.calls.last.$1, 'featureSelection');
    expect(d.featureUnlockAccepted, isTrue);
    expect(find.byKey(const ValueKey('unlock.scan')), findsOneWidget);
    expect(t.takeException(), isNull);
  });

  testWidgets(
    'feature unlock gates entry with global disclaimer, one-tap scan, concise tags, and uncheck reset',
    (t) async {
      final d = Harness()..show();
      d.device = {
        ...d.device,
        'product': '067410',
        'model': 'OPPO Enco X3',
        'firmware': '143.143.039',
        'firmwareChecked': true,
        'capabilities': [3, 7, 8, 10, 34, 38, 40, 43, 47],
        'defaultFeatures': ['wear', 'dual', 'eq', 'spatial', 'freeTalk'],
        'overrideFeatures': ['bass', 'posture'],
        'discovery': {'enabled': <String>[], 'items': <Data>[]},
        'controls': <String, dynamic>{
          ...(d.device['controls'] as Data),
          'bass': {
            'value': 1,
            'options': [0, 1],
          },
          'freeTalk': {
            'value': 0,
            'options': [0, 1],
          },
        },
        'posture': {'calibrated': true},
      };

      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      await t.tap(find.text('控制').last);
      await t.pumpAndSettle();
      await t.tap(find.bySemanticsLabel('耳机信息'));
      await t.pumpAndSettle();

      expect(find.text('功能解锁'), findsOneWidget);
      expect(find.text('默认'), findsOneWidget);

      // First entry shows disclaimer modal; cancelling stays on Earbud Info.
      await scrollAndTap(t, find.text('功能解锁'));
      expect(find.text('免责声明'), findsOneWidget);
      await t.tap(find.text('取消'));
      await t.pumpAndSettle();
      expect(find.text('耳机信息'), findsOneWidget);
      expect(d.featureUnlockAccepted, isFalse);

      // Agreeing persists globally and opens page with top checkbox checked.
      await scrollAndTap(t, find.text('功能解锁'));
      await t.tap(find.text('同意并继续'));
      await t.pumpAndSettle();
      expect(d.featureUnlockAccepted, isTrue);
      expect(
        d.calls.any(
          (c) => c.$1 == 'featureUnlockDisclaimer' && c.$2['accepted'] == true,
        ),
        isTrue,
      );

      // Header shows protocol-only copy, checkbox, and one-tap read-only scan.
      expect(find.text('Enco X3'), findsOneWidget);
      expect(find.textContaining('仅为协议解析'), findsWidgets);
      expect(find.textContaining('0x'), findsNothing);
      expect(find.textContaining('Bit '), findsNothing);
      expect(find.byKey(const ValueKey('unlock.disclaimer')), findsOneWidget);
      expect(find.text('一键扫描'), findsOneWidget);

      // One-tap scan triggers read-only discover without altering switches.
      await t.tap(find.byKey(const ValueKey('unlock.scan')));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'discover');

      // Scan results mark unresponsive items without toggling switches, and flip button to Rescan.
      d.device = {
        ...d.device,
        'discovery': {
          'enabled': <String>[],
          'scannedAt': 1000,
          'items': <Data>[
            {'key': 'wind', 'bit': 7, 'cmd': 269, 'status': 'unsupported'},
            {'key': 'windPlus', 'bit': 7, 'cmd': 269, 'status': 'timeout'},
            {'key': 'voice', 'bit': 7, 'cmd': 269, 'status': 'ok'},
          ],
        },
      };
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('重新扫描'), findsOneWidget);
      expect(find.text('未响应'), findsWidgets);

      // Official v1 freeTalk is rendered with concise Default tag and locked on.
      expect(find.text('智能免摘对话'), findsOneWidget);
      expect(find.text('默认'), findsWidgets);

      // Tapping a locked official item does not emit featureSelection.
      final callsBeforeLocked = d.calls.length;
      await t.tap(find.byKey(const ValueKey('unlock.conversation')));
      await t.pumpAndSettle();
      expect(d.calls.length, callsBeforeLocked);

      // L3 override (BassWave™动态低音) shows concise Preset tag and is locked on.
      await t.scrollUntilVisible(
        find.text('BassWave™动态低音'),
        200,
        scrollable: find.byType(Scrollable).last,
      );
      await t.pumpAndSettle();
      expect(find.text('内置适配'), findsWidgets);
      await t.tap(find.byKey(const ValueKey('unlock.bass')));
      await t.pumpAndSettle();
      expect(d.calls.length, callsBeforeLocked);

      // Merged v1/v2 wind family is still toggleable despite scan showing 未响应.
      await t.scrollUntilVisible(
        find.byKey(const ValueKey('unlock.wind')),
        -200,
        scrollable: find.byType(Scrollable).last,
      );
      await t.pumpAndSettle();
      await t.tap(find.byKey(const ValueKey('unlock.wind')));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'featureSelection');
      expect(d.calls.last.$2, {
        'keys': ['windPlus', 'wind'],
        'enabled': true,
      });

      // Missing capability bit (host needs bit 59) shows concise 未声明 badge and stays toggleable.
      await t.scrollUntilVisible(
        find.byKey(const ValueKey('unlock.host')),
        250,
        scrollable: find.byType(Scrollable).last,
      );
      await t.pumpAndSettle();
      expect(find.text('优先设备与连接管理'), findsOneWidget);
      expect(find.text('未声明'), findsWidgets);
      await t.tap(find.byKey(const ValueKey('unlock.host')));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'featureSelection');
      expect(d.calls.last.$2, {'key': 'host', 'enabled': true});

      // Simulate persisted L4 state: unchecking top disclaimer confirms, resets
      // all manual unlocks, persists unchecked, and hides the feature list.
      d.device = {
        ...d.device,
        'discovery': {
          'enabled': ['host'],
          'items': <Data>[],
        },
      };
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('恢复默认'), findsOneWidget);

      await t.scrollUntilVisible(
        find.byKey(const ValueKey('unlock.disclaimer')),
        -300,
        scrollable: find.byType(Scrollable).last,
      );
      await t.pumpAndSettle();
      await t.tap(find.byKey(const ValueKey('unlock.disclaimer')));
      await t.pumpAndSettle();
      expect(find.text('撤回免责声明？'), findsOneWidget);
      await t.tap(find.text('恢复默认并隐藏'));
      await t.pumpAndSettle();

      expect(d.featureUnlockAccepted, isFalse);
      expect(
        d.calls.any(
          (c) =>
              c.$1 == 'featureSelection' &&
              c.$2['key'] == '*' &&
              c.$2['enabled'] == false,
        ),
        isTrue,
      );
      expect(
        d.calls.last.$1 == 'featureUnlockDisclaimer' &&
            d.calls.last.$2['accepted'] == false,
        isTrue,
      );
      expect(find.text('智能免摘对话'), findsNothing);
      expect(find.byKey(const ValueKey('unlock.scan')), findsNothing);
      expect(find.textContaining('请先勾选上方免责声明'), findsOneWidget);

      // Re-checking on page immediately shows the list again.
      await t.tap(find.byKey(const ValueKey('unlock.disclaimer')));
      await t.pumpAndSettle();
      expect(d.featureUnlockAccepted, isTrue);
      expect(find.text('智能免摘对话'), findsOneWidget);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'official v1 surround with firmware bit 47 offers opt-in v2 spatial upgrade',
    (t) async {
      final d = Harness()..show();
      d.env = {...d.env, 'featureUnlockAccepted': true};
      d.device = {
        ...d.device,
        'firmwareChecked': true,
        'capabilities': [7, 43, 47],
        'defaultFeatures': ['surround'],
        'overrideFeatures': <String>[],
        'discovery': {'enabled': <String>[], 'items': <Data>[]},
        'controls': <String, dynamic>{
          ...(d.device['controls'] as Data),
          'surround': {
            'value': 1,
            'options': [0, 1],
          },
        },
      };

      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      await t.tap(find.text('控制').last);
      await t.pumpAndSettle();
      await t.tap(find.bySemanticsLabel('耳机信息'));
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('功能解锁'));

      // Already accepted globally: opens directly without repeating disclaimer modal.
      expect(find.text('同意并继续'), findsNothing);
      expect(find.text('环绕音效'), findsOneWidget);
      expect(find.text('有高阶协议'), findsOneWidget);

      await t.tap(find.byKey(const ValueKey('unlock.spatial')));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'featureSelection');
      expect(d.calls.last.$2, {'key': 'spatial', 'enabled': true});
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'runtime mutex prompts before turning on Hi-Res while Spatial Audio is active',
    (t) async {
      final d = Harness()..show();
      d.device = {
        ...d.device,
        'controls': <String, dynamic>{
          ...(d.device['controls'] as Data),
          'spatial': {
            'value': 1,
            'options': [0, 1, 2],
          },
          'hires': {
            'value': 0,
            'options': [0, 1],
          },
        },
      };

      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      await t.tap(find.text('控制').last);
      await t.pumpAndSettle();

      final callsBefore = d.calls.length;
      await scrollAndTap(t, find.text('Hi-Res 模式'));
      // Confirmation dialog appears before any write is dispatched.
      expect(d.calls.length, callsBefore);
      expect(find.text('开启 Hi-Res 模式？'), findsOneWidget);
      expect(find.textContaining('空间音频'), findsWidgets);

      // Cancel sends nothing.
      await t.tap(find.text('取消'));
      await t.pumpAndSettle();
      expect(d.calls.length, callsBefore);

      // Confirm turns off spatial first, then enables hires.
      await scrollAndTap(t, find.text('Hi-Res 模式'));
      await t.tap(find.text('开启'));
      await t.pumpAndSettle();
      final changes = d.calls
          .skip(callsBefore)
          .where((c) => c.$1 == 'change')
          .map((c) => c.$2)
          .toList();
      expect(changes, [
        {'key': 'spatial', 'value': 0},
        {'key': 'hires', 'value': 1},
      ]);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'runtime mutex leaves other controls intact if the target disappears during confirmation',
    (t) async {
      final d = Harness()..show();
      d.device = {
        ...d.device,
        'controls': <String, dynamic>{
          ...(d.device['controls'] as Data),
          'spatial': {
            'value': 1,
            'options': [0, 1, 2],
          },
          'hires': {
            'value': 0,
            'options': [0, 1],
          },
        },
      };
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      await t.tap(find.text('控制').last);
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('Hi-Res 模式'));
      expect(find.text('开启 Hi-Res 模式？'), findsOneWidget);
      final callsBefore = d.calls.length;
      final controls = Map<String, dynamic>.from(d.controls)..remove('hires');
      d.device = {...d.device, 'controls': controls};
      d.emit();
      await t.pumpAndSettle();
      await t.tap(find.text('开启'));
      await t.pumpAndSettle();
      expect(d.calls.length, callsBefore);
      expect(t.takeException(), isNull);
    },
  );
}
