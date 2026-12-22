import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/main.dart';

import 'widget_test.dart' show Harness;

Finder _card(String id) => find.byKey(ValueKey('edit.$id'));

Future<Harness> _edit(WidgetTester t, List<String> ids) async {
  t.view.physicalSize = const Size(390, 840);
  t.view.devicePixelRatio = 1;
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
  final d = Harness()
    ..show()
    ..saveDashboard(ids);
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  await t.tap(find.byTooltip('编辑仪表盘'));
  await t.pumpAndSettle();
  d.sent.clear();
  return d;
}

void main() {
  testWidgets(
    'drag follows the grab point, previews and rolls back on cancel',
    (t) async {
      final d = await _edit(t, ['wear', 'game']);
      final left = t.getCenter(_card('wear'));
      final right = t.getCenter(_card('game'));
      final drag = await t.startGesture(left + const Offset(-24, 8));
      await t.pump(const Duration(milliseconds: 250));
      await drag.moveBy(right - left);
      await t.pump(const Duration(milliseconds: 80));
      expect(t.getCenter(_card('wear')), right);
      expect(t.getCenter(_card('game')), right);
      expect(find.text('佩戴检测'), findsOneWidget);
      await t.pump(const Duration(milliseconds: 100));
      await t.pumpAndSettle();
      expect(t.getCenter(_card('game')), left);
      expect(find.text('添加卡片'), findsNothing);
      expect(d.dashboard, ['wear', 'game']);
      expect(d.sent, isNot(contains('dashboard')));

      await drag.cancel();
      await t.pumpAndSettle();
      expect(find.text('添加卡片'), findsOneWidget);
      expect(t.getCenter(_card('wear')), left);
      expect(t.getCenter(_card('game')), right);
      expect(d.sent, isNot(contains('dashboard')));
    },
  );

  testWidgets('mixed widths repack during hover, then persist once on drop', (
    t,
  ) async {
    final d = await _edit(t, ['wear', 'game', 'anc', 'sound', 'gestures']);
    final fullWidth = t.getSize(_card('anc')).width;
    final held = _card('wear');
    final size = t.getSize(held);
    final drag = await t.startGesture(t.getCenter(held));
    await t.pump(const Duration(milliseconds: 250));
    await drag.moveTo(t.getCenter(_card('anc')));
    await t.pump(const Duration(milliseconds: 160));
    await t.pumpAndSettle(const Duration(milliseconds: 16));
    expect(t.getSize(_card('game')).width, fullWidth);
    expect(t.getSize(held), size);
    expect(d.sent, isNot(contains('dashboard')));
    // The wide card has stayed in the same place but its index changed.
    // Small pointer movements inside it must not undo the preview.
    await drag.moveBy(const Offset(1, 2));
    await t.pump(const Duration(milliseconds: 160));
    await t.pumpAndSettle();
    expect(t.getSize(_card('game')).width, fullWidth);

    await drag.up();
    await t.pumpAndSettle(const Duration(milliseconds: 16));
    expect(d.dashboard, ['game', 'anc', 'wear', 'sound', 'gestures']);
    expect(d.sent.where((name) => name == 'dashboard'), hasLength(1));
    expect(t.getTopLeft(held).dy, t.getTopLeft(_card('sound')).dy);
    expect(t.takeException(), isNull);
  });
}
