import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';

import 'widget_test.dart' show Harness, scrollAndTap;

void main() {
  testWidgets(
    'feature unlock in Earbud Info separates official, L3 overrides, and non-blocking optional unlocks',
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
      expect(find.text('默认配置'), findsOneWidget);
      await scrollAndTap(t, find.text('功能解锁'));

      // Header shows current earbud without protocol numbers or bit jargon.
      expect(find.text('Enco X3'), findsOneWidget);
      expect(find.textContaining('0x'), findsNothing);
      expect(find.textContaining('Bit '), findsNothing);

      // Official v1 freeTalk is rendered with official HeyMelody title and locked on.
      expect(find.text('智能免摘对话'), findsOneWidget);
      expect(find.text('官方默认'), findsWidgets);

      // Tapping a locked official item does not emit featureSelection.
      final callsBeforeLocked = d.calls.length;
      await t.tap(find.byKey(const ValueKey('unlock.conversation')));
      await t.pumpAndSettle();
      expect(d.calls.length, callsBeforeLocked);

      // L3 override (BassWave™动态低音) shows OPods 适配 and is also locked on.
      await t.scrollUntilVisible(
        find.text('BassWave™动态低音'),
        200,
        scrollable: find.byType(Scrollable).last,
      );
      await t.pumpAndSettle();
      expect(find.text('OPods 适配'), findsWidgets);
      await t.tap(find.byKey(const ValueKey('unlock.bass')));
      await t.pumpAndSettle();
      expect(d.calls.length, callsBeforeLocked);

      // Merged v1/v2 wind family is toggleable and sends both keys atomically.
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

      // Missing capability bit (host needs bit 59, absent from capabilities) shows
      // advisory warning, stays freely toggleable, and is never auto-closed.
      await t.scrollUntilVisible(
        find.byKey(const ValueKey('unlock.host')),
        250,
        scrollable: find.byType(Scrollable).last,
      );
      await t.pumpAndSettle();
      expect(find.text('优先设备与连接管理'), findsOneWidget);
      expect(find.text('当前固件未声明支持，开启后可能无效'), findsOneWidget);
      await t.tap(find.byKey(const ValueKey('unlock.host')));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'featureSelection');
      expect(d.calls.last.$2, {'key': 'host', 'enabled': true});

      // Simulate persisted L4 state: remains on with non-blocking advisory badge,
      // and Reset clears all user unlocks.
      d.device = {
        ...d.device,
        'discovery': {
          'enabled': ['host'],
          'items': <Data>[],
        },
      };
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('固件未声明'), findsOneWidget);
      expect(find.text('恢复默认'), findsOneWidget);

      // A whitelist refresh can promote a saved unlock into a default feature.
      // Reset must still clear the saved choice even though its row is now locked.
      d.device = {
        ...d.device,
        'defaultFeatures': [...d.defaultFeatures, 'host'],
      };
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('恢复默认'), findsOneWidget);

      await t.tap(find.text('恢复默认'));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'featureSelection');
      expect(d.calls.last.$2, {'key': '*', 'enabled': false});
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'official v1 surround with firmware bit 47 offers opt-in v2 spatial upgrade',
    (t) async {
      final d = Harness()..show();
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

      expect(find.text('环绕音效'), findsOneWidget);
      expect(find.text('可升级高阶版'), findsOneWidget);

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
