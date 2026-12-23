import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/task_window.dart';

import 'widget_test.dart' show Harness;

final _action = find.byKey(const ValueKey('taskAction'));
final _close = find.byKey(const ValueKey('taskClose'));

Future<Harness> _open(
  WidgetTester t, {
  int right = 7,
  bool narrow = false,
}) async {
  t.view.devicePixelRatio = 1;
  t.view.physicalSize = narrow ? const Size(320, 620) : const Size(390, 820);
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
  final d = Harness()
    ..show()
    ..setLanguage(narrow ? 'en' : 'zh');
  if (narrow) d.setTextScale(enabled: true, scale: 1.35);
  d.device['parts'][1]['wear'] = right;
  for (final key in ['postureCalibrate', 'postureMonitor']) {
    d.controls[key] = {
      'value': 0,
      'options': [0, 1],
    };
  }
  d.device['posture'] = <String, dynamic>{
    'calibrating': false,
    'calibrated': false,
    'buckets': [],
  };
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  openTaskWindow(
    t.element(find.byType(Scaffold).first),
    d,
    GuidedTask.postureCalibrate,
  );
  await t.pumpAndSettle();
  d.calls.clear();
  return d;
}

Future<void> _press(WidgetTester t) async {
  await t.tap(_action);
  await t.pump();
}

void main() {
  testWidgets(
    'requires both sides and cancels countdown on removal, cancel or close',
    (t) async {
      final d = await _open(t, right: 1);
      expect(find.text('左耳 · 已佩戴'), findsOneWidget);
      expect(find.text('右耳 · 未佩戴'), findsOneWidget);
      await _press(t);
      await t.pump(const Duration(seconds: 4));
      expect(d.calls, isEmpty);
      await t.tap(find.text('刷新佩戴状态'));
      await t.pump();
      expect(d.calls.single.$1, 'refresh');
      d.calls.clear();
      d.device['parts'][1]['wear'] = 7;
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('刷新佩戴状态'), findsNothing);
      await _press(t);
      await t.pump(const Duration(seconds: 1));
      expect(find.text('2 秒后开始校准'), findsOneWidget);
      d.device['parts'][1]['wear'] = 1;
      d.emit();
      await t.pump(const Duration(seconds: 3));
      expect(d.calls, isEmpty);
      d.device['parts'][1]['wear'] = 7;
      d.emit();
      await t.pumpAndSettle();
      await _press(t);
      await _press(t);
      await t.pump(const Duration(seconds: 4));
      expect(d.calls, isEmpty);
      await _press(t);
      await t.pump(const Duration(milliseconds: 2900));
      await t.tap(_close);
      await t.pumpAndSettle();
      expect(d.calls, isEmpty);
    },
  );

  testWidgets('backgrounding and reconnecting cancel unissued calibration', (
    t,
  ) async {
    final d = await _open(t);
    await _press(t);
    t.binding.handleAppLifecycleStateChanged(AppLifecycleState.inactive);
    t.binding.handleAppLifecycleStateChanged(AppLifecycleState.resumed);
    await t.pump(const Duration(seconds: 4));
    expect(d.calls, isEmpty);
    await _press(t);
    d.session++;
    d.emit();
    await t.pump(const Duration(seconds: 4));
    expect(d.calls, isEmpty);
    expect(find.textContaining('连接已变化'), findsOneWidget);
  });

  testWidgets('result feedback is once per attempt and tracking stays opt-in', (
    t,
  ) async {
    final d = await _open(t);
    final pulses = <String>[];
    final messenger = t.binding.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
      if (call.method == 'HapticFeedback.vibrate') {
        pulses.add(call.arguments as String);
      }
      return null;
    });
    addTearDown(
      () => messenger.setMockMethodCallHandler(SystemChannels.platform, null),
    );
    await _press(t);
    await t.pump(const Duration(seconds: 3));
    expect(d.calls.single.$2, {'key': 'postureCalibrate', 'value': 1});
    expect(pulses.where((p) => p.endsWith('selectionClick')), hasLength(3));
    d.device['posture']['calibrating'] = true;
    d.device['result'] = 'postureCalibrating';
    d.emit();
    await t.pump(const Duration(seconds: 2));
    expect(find.text('正在校准 · 2 秒'), findsOneWidget);
    pulses.clear();
    d.device['posture']['calibrating'] = false;
    d.device['result'] = 'postureCalibrationTimeout';
    d.emit();
    await t.pump(const Duration(milliseconds: 250));
    expect(
      find.descendant(
        of: find.byKey(const ValueKey('taskWindow')),
        matching: find.textContaining('校准超时'),
      ),
      findsOneWidget,
    );
    expect(pulses, [
      'HapticFeedbackType.heavyImpact',
      'HapticFeedbackType.lightImpact',
    ]);
    await _press(t);
    await t.pump(const Duration(seconds: 3));
    pulses.clear();
    d.device['posture']['calibrated'] = true;
    d.device['result'] = 'postureCalibrated';
    d.emit();
    d.emit();
    await t.pumpAndSettle();
    expect(pulses, ['HapticFeedbackType.mediumImpact']);
    expect(find.text('开启姿态监测'), findsOneWidget);
    expect(d.calls, hasLength(2));
    await _press(t);
    expect(d.calls.last.$2, {'key': 'postureMonitor', 'value': 1});
    d.controls['postureMonitor']['value'] = 1;
    d.device['result'] = 'confirmed';
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('姿态监测已开启。'), findsOneWidget);
    await _press(t);
    await t.pumpAndSettle();
    expect(d.calls, hasLength(3));
  });

  testWidgets('narrow calibration supports large text and cancelled start', (
    t,
  ) async {
    final d = await _open(t, narrow: true);
    await _press(t);
    await t.pump(const Duration(seconds: 1));
    await _press(t);
    await t.pumpAndSettle();
    expect(d.calls, isEmpty);
    expect(t.takeException(), isNull);
  });
}
