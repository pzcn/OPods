import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';

import 'widget_test.dart' show Harness, scrollAndTap;

final _window = find.byKey(const ValueKey('taskWindow'));
final _action = find.byKey(const ValueKey('taskAction'));
final _close = find.byKey(const ValueKey('taskClose'));

Finder _message(String text) =>
    find.descendant(of: _window, matching: find.textContaining(text));

Iterable<Data> _writes(Harness d) =>
    d.calls.where((call) => call.$1 == 'change').map((call) => call.$2);

Future<Harness> _open(WidgetTester t, String key, {bool narrow = false}) async {
  t.view.physicalSize = narrow ? const Size(320, 640) : const Size(408, 860);
  t.view.devicePixelRatio = 1;
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
  final d = Harness()
    ..show()
    ..setLanguage(narrow ? 'en' : 'zh');
  if (narrow) d.setTextScale(enabled: true, scale: 1.35);
  d.device['bands'] = <int>[];
  d.controls
    ..clear()
    ..[key] = {
      'value': 0,
      'options': [0, 1],
    };
  if (key == 'ring') {
    for (final part in (d.device['parts'] as List).take(2)) {
      part['wear'] = 1;
    }
  }
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  await t.tap(find.text(narrow ? 'Controls' : '控制'));
  await t.pumpAndSettle();
  final title = switch (key) {
    'fit' => '耳塞贴合度检测',
    'personal' => '个性化降噪校准',
    'ring' => narrow ? 'Find earbuds' : '查找耳机',
    _ => throw ArgumentError(key),
  };
  await scrollAndTap(t, find.text(title));
  expect(_window, findsOneWidget);
  expect(find.byKey(const ValueKey('taskIllustration')), findsOneWidget);
  expect(_writes(d), isEmpty);
  return d;
}

Future<void> _tap(WidgetTester t, Finder target) async {
  await t.ensureVisible(target);
  await t.pumpAndSettle();
  await t.tap(target);
  await t.pumpAndSettle();
}

Future<void> _report(
  WidgetTester t,
  Harness d,
  String key,
  int value,
  String result,
) async {
  d.controls[key]['value'] = value;
  d.device['result'] = result;
  d.emit();
  await t.pumpAndSettle();
}

void main() {
  testWidgets('replay is local and wear errors never show a successful test', (
    t,
  ) async {
    final d = await _open(t, 'fit');
    await _tap(t, find.byTooltip('重播示意动画'));
    expect(_writes(d), isEmpty);
    await _tap(t, _action);
    await _report(t, d, 'fit', 0, 'wear');
    expect(_message(resultMessages['wear']!), findsOneWidget);
    expect(_message('检测完成'), findsNothing);
    await _tap(t, _close);
    expect(_writes(d), hasLength(1));
  });

  testWidgets('fit test shows both earbud reports and closes without a stop', (
    t,
  ) async {
    final d = await _open(t, 'fit');
    await _tap(t, _action);
    expect(_writes(d).single, {'key': 'fit', 'value': 1});
    await _report(t, d, 'fit', 1, 'testing');
    expect(_window, findsOneWidget);
    d.controls['fitLeft'] = {'value': 1, 'options': <int>[]};
    d.controls['fitRight'] = {'value': 6, 'options': <int>[]};
    await _report(t, d, 'fit', 0, 'fitDone');
    expect(_message('良好'), findsOneWidget);
    expect(_message('需要调整'), findsOneWidget);
    await _tap(t, _close);
    expect(_window, findsNothing);
    expect(_writes(d), hasLength(1));
  });

  testWidgets('ring requires confirmation and allows an immediate stop', (
    t,
  ) async {
    final d = await _open(t, 'ring');
    expect(_message('确认已摘下双耳？'), findsOneWidget);
    expect(_message('已摘下，播放'), findsOneWidget);
    await _tap(t, _action);
    expect(_writes(d).single, {'key': 'ring', 'value': 1});
    await _report(t, d, 'ring', 1, 'accepted');
    expect(
      find.descendant(of: _action, matching: find.text('停止响铃')),
      findsOneWidget,
    );
    await _tap(t, _action);
    expect(_writes(d), [
      {'key': 'ring', 'value': 1},
      {'key': 'ring', 'value': 0},
    ]);
  });

  testWidgets('closing before the start ACK sends only one stop', (t) async {
    final d = await _open(t, 'fit');
    await _tap(t, _action);
    await _tap(t, _close);
    expect(_window, findsNothing);
    await _report(t, d, 'fit', 1, 'testing');
    expect(_writes(d), [
      {'key': 'fit', 'value': 1},
      {'key': 'fit', 'value': 0},
    ]);
  });

  for (final success in [true, false]) {
    testWidgets('personal ANC reports calibration success: $success', (
      t,
    ) async {
      final d = await _open(t, 'personal');
      await _tap(t, _action);
      expect(_writes(d).single, {'key': 'personal', 'value': 1});
      await _report(t, d, 'personal', 1, 'testing');
      final result = success ? 'calibrated' : 'calibrationFailed';
      await _report(t, d, 'personal', 0, result);
      expect(
        _message(success ? '校准完成' : resultMessages[result]!),
        findsOneWidget,
      );
    });
  }

  testWidgets('switching devices cannot stop the new earbud task', (t) async {
    final d = await _open(t, 'fit');
    await _tap(t, _action);
    await _report(t, d, 'fit', 1, 'testing');
    d.show(isClip: true);
    d.controls['fit'] = {
      'value': 1,
      'options': [0, 1],
    };
    d.emit();
    await t.pumpAndSettle();
    if (_close.evaluate().isNotEmpty) await _tap(t, _close);
    expect(_writes(d).single, {'key': 'fit', 'value': 1});
    expect(d.value('fit'), 1);
  });

  testWidgets('large English text on a narrow screen keeps ringing stoppable', (
    t,
  ) async {
    final d = await _open(t, 'ring', narrow: true);
    await _tap(t, _action);
    await _report(t, d, 'ring', 1, 'accepted');
    await _tap(t, _close);
    expect(_window, findsNothing);
    expect(_writes(d), [
      {'key': 'ring', 'value': 1},
      {'key': 'ring', 'value': 0},
    ]);
    expect(t.takeException(), isNull);
  });
}
