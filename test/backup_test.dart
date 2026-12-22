import 'dart:async';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/backup.dart';

import 'widget_test.dart' show Harness;

Future<Harness> _open(
  WidgetTester t,
  List<String> calls, {
  Future<bool> Function(String)? response,
  Locale locale = const Locale('zh', 'CN'),
}) async {
  t.platformDispatcher.localeTestValue = locale;
  addTearDown(t.platformDispatcher.clearLocaleTestValue);
  t.binding.defaultBinaryMessenger.setMockMethodCallHandler(Devices.endpoint, (
    call,
  ) async {
    if (!call.method.startsWith('backup')) return null;
    calls.add(call.method);
    return response == null ? true : await response(call.method);
  });
  final d = Harness()..show();
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  Navigator.of(t.element(find.byType(AppShell)))
      .push(MaterialPageRoute<void>(builder: (_) => BackupPage(d)));
  await t.pumpAndSettle();
  return d;
}

Future<void> _tap(WidgetTester t, String label) async {
  await t.tap(find.text(label));
  await t.pumpAndSettle();
}

void main() {
  testWidgets('a restore updates the current route and feedback language', (
    t,
  ) async {
    final d = Devices();
    addTearDown(d.dispose);
    t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      Devices.endpoint,
      (call) async {
        return switch (call.method) {
          'status' => '{"language":"en"}',
          'backupInspect' || 'backupRestore' => true,
          _ => null,
        };
      },
    );
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    t
        .state<NavigatorState>(find.byType(Navigator))
        .push(MaterialPageRoute<void>(builder: (_) => BackupPage(d)));
    await t.pumpAndSettle();
    await _tap(t, '恢复设置');
    await _tap(t, '恢复');
    expect(find.text('Backup and restore'), findsOneWidget);
    expect(find.text('Settings restored'), findsOneWidget);
    expect(find.text('恢复设置'), findsNothing);
  });

  testWidgets('picker cancellation is silent and repeated taps are ignored', (
    t,
  ) async {
    final calls = <String>[];
    final picker = Completer<bool>();
    await _open(
      t,
      calls,
      response: (method) async {
        if (method == 'backupInspect') return picker.future;
        return true;
      },
    );
    await _tap(t, '恢复设置');
    await _tap(t, '备份设置');
    expect(calls, ['backupInspect']);
    picker.complete(false);
    await t.pumpAndSettle();
    expect(find.text('恢复设置？'), findsNothing);
    expect(find.byType(SnackBar), findsNothing);
    await _tap(t, '备份设置');
    expect(calls, ['backupInspect', 'backupExport']);
    expect(find.text('已保存备份'), findsOneWidget);
  });

  testWidgets(
    'only a confirmed restore applies settings and refreshes status',
    (t) async {
      final calls = <String>[];
      final d = await _open(t, calls);
      await _tap(t, '恢复设置');
      expect(calls, ['backupInspect']);
      await _tap(t, '取消');
      expect(calls, ['backupInspect', 'backupCancel']);
      expect(d.sent, isNot(contains('status')));
      await _tap(t, '恢复设置');
      await _tap(t, '恢复');
      expect(calls, [
        'backupInspect',
        'backupCancel',
        'backupInspect',
        'backupRestore',
      ]);
      expect(d.sent, contains('status'));
      expect(find.text('已恢复设置'), findsOneWidget);
    },
  );

  testWidgets(
    'leaving before inspection finishes discards the pending snapshot',
    (t) async {
      final calls = <String>[];
      final picker = Completer<bool>();
      await _open(
        t,
        calls,
        response: (method) async {
          if (method == 'backupInspect') return picker.future;
          return true;
        },
      );
      await _tap(t, '恢复设置');
      Navigator.pop(t.element(find.byType(BackupPage)));
      await t.pumpAndSettle();
      picker.complete(true);
      await t.pumpAndSettle();
      expect(calls, ['backupInspect', 'backupCancel']);
      expect(find.text('恢复设置？'), findsNothing);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets('invalid files report a localized error before confirmation', (
    t,
  ) async {
    final calls = <String>[];
    await _open(
      t,
      calls,
      locale: const Locale('en'),
      response: (_) async => throw PlatformException(code: 'backupInvalid'),
    );
    await _tap(t, 'Restore settings');
    expect(calls, ['backupInspect']);
    expect(find.text('Restore settings?'), findsNothing);
    expect(find.text('Choose a valid OPods backup file'), findsOneWidget);
  });
}
