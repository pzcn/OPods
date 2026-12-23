import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/quick_control.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import 'widget_test.dart' show Harness;

Data _control(int value, [List<int> options = const [0, 1]]) => {
  'value': value,
  'options': options,
};

Future<Harness> _open(WidgetTester t, String target, Data controls) async {
  final d = Harness()..show();
  d.controls.addAll(controls);
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  d.calls.clear();
  final page = quickControlPage(d, target)!;
  Navigator.of(t.element(find.byType(AppShell)))
      .push(MaterialPageRoute<void>(builder: (_) => page));
  await t.pumpAndSettle();
  expect(d.calls, isEmpty);
  return d;
}

void main() {
  test('unknown, unverified, unavailable and read-only controls fall back', () {
    final d = Harness()..show();
    addTearDown(d.dispose);
    expect(quickControlPage(d, 'other'), isNull);
    expect(quickControlPage(d, 'find'), isNull);
    d.controls['wind'] = _control(1, []);
    expect(quickControlPage(d, 'wind'), isNull);
    d.device['verified'] = false;
    expect(quickControlPage(d, 'anc'), isNull);
    d.device['verified'] = true;
    d.device['ready'] = false;
    expect(quickControlPage(d, 'anc'), isNull);
    d.device['ready'] = true;
    d.phase = 'idle';
    expect(quickControlPage(d, 'anc'), isNull);
  });

  testWidgets('noise shortcut uses the same modes and stops on disconnect', (
    t,
  ) async {
    final d = await _open(t, 'anc', {});
    await t.tap(find.text('通透'));
    await t.pumpAndSettle();
    expect(d.calls.single.$2, {'key': 'anc', 'value': 2});
    d.phase = 'idle';
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('通透'), findsNothing);
    expect(find.textContaining('连接已变化'), findsOneWidget);
  });

  testWidgets('find requires confirmation for the same earbuds', (t) async {
    final d = await _open(t, 'find', {'ring': _control(0)});
    await t.tap(find.text('开始'));
    await t.pumpAndSettle();
    expect(find.text('确认已摘下双耳？'), findsOneWidget);
    expect(d.calls, isEmpty);
    d.show(isClip: true);
    d.controls['ring'] = _control(0);
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('已摘下，播放'), findsNothing);
    await t.tap(find.byKey(const ValueKey('taskClose')));
    await t.pumpAndSettle();
    expect(d.calls, isEmpty);
    expect(find.textContaining('连接已变化'), findsOneWidget);
  });

  testWidgets('spatial options use the actual supported modes', (t) async {
    final d = await _open(t, 'spatial', {
      'spatial': _control(1, [0, 1, 2]),
    });
    await t.tap(find.text('空间音频'));
    await t.pumpAndSettle();
    await t.tap(find.text('头部追踪'));
    await t.pumpAndSettle();
    expect(d.calls.single.$2, {'key': 'spatial', 'value': 2});
  });

  for (final (target, key) in [
    ('game', 'gaming'),
    ('spatial', 'surround'),
    ('wind', 'wind'),
  ]) {
    testWidgets('$target toggles $key only in the original session', (t) async {
      final d = await _open(t, target, {
        if (target != key) target: _control(0, []),
        key: _control(0),
      });
      final toggle = t.widget<p.Switch>(find.byType(p.Switch)).onChanged!;
      toggle(true);
      expect(d.calls.single.$2, {'key': key, 'value': 1});
      d.show(isClip: true);
      d.controls[key] = _control(0);
      toggle(true);
      expect(d.calls, hasLength(1));
    });
  }
}
