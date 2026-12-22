import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/shared.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import 'widget_test.dart' show Harness, sendBackGesture;

void main() {
  testWidgets('adaptive glass follows tabs, scrolling and predictive back', (
    t,
  ) async {
    t.view.physicalSize = const Size(390, 730);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    final d = Harness()..show();
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    p.LiquidGlassQuality quality() =>
        p.LiquidGlassScope.qualityOf(t.element(find.byType(p.LiquidGlassHost)));
    const ultra = p.LiquidGlassQuality.ultra;
    const standard = p.LiquidGlassQuality.standard;
    expect(quality(), ultra);

    await t.tap(find.text('设置'));
    await t.pump();
    await t.pump(const Duration(milliseconds: 60));
    expect(quality(), standard);
    await t.pumpAndSettle();
    expect(quality(), ultra);
    final drag = await t.startGesture(const Offset(180, 540));
    await drag.moveBy(const Offset(0, -60));
    await t.pump();
    await t.pump();
    expect(quality(), standard);
    await drag.cancel();
    await t.pumpAndSettle();
    expect(quality(), ultra);
    await t.ensureVisible(find.text('主题'));
    await t.pumpAndSettle();
    await t.tap(find.text('主题'));
    await t.pumpAndSettle();
    for (final end in ['cancelBackGesture', 'commitBackGesture']) {
      await sendBackGesture('startBackGesture');
      await sendBackGesture('updateBackGestureProgress', progress: .5);
      await t.pump();
      expect(quality(), standard);
      expect(d.liquidGlass, 'ultra');
      await sendBackGesture(end);
      await t.pumpAndSettle();
      expect(quality(), ultra);
    }
    expect(d.calls.where((c) => c.$1 == 'theme'), isEmpty);
  });

  testWidgets('motion keeps a disabled or standard glass preference', (
    t,
  ) async {
    final d = Harness()..show();
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    for (final (mode, tab) in [('off', '控制'), ('standard', '设置')]) {
      d.setLiquidGlass(mode);
      await t.pumpAndSettle();
      await t.tap(find.text(tab));
      await t.pump();
      await t.pump(const Duration(milliseconds: 60));
      for (var i = 0; i < 2; i++) {
        final context = t.element(find.byType(p.LiquidGlassHost));
        expect(p.LiquidGlassScope.of(context), mode == 'standard');
        expect(
          p.LiquidGlassScope.qualityOf(context),
          p.LiquidGlassQuality.standard,
        );
        await t.pumpAndSettle();
      }
    }
  });

  testWidgets('device reports update the shell without replacing app themes', (
    t,
  ) async {
    final d = Harness()..show();
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    final app = t.widget<MaterialApp>(find.byType(MaterialApp));
    final prism = p.Theme.of(t.element(find.byType(AppShell)));

    expect(find.text('降噪强度'), findsOneWidget);
    d.controls['anc']['value'] = 6;
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('人声增强'), findsOneWidget);
    expect(find.text('降噪强度'), findsNothing);
    expect(t.widget<MaterialApp>(find.byType(MaterialApp)), same(app));
    expect(p.Theme.of(t.element(find.byType(AppShell))), same(prism));
  });

  testWidgets('system accent and font weight still refresh the active theme', (
    t,
  ) async {
    final d = Harness()..show();
    d.env['accent'] = 0xff0040bf;
    d.setDynamicColor(true);
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    BuildContext shell() => t.element(find.byType(AppShell));
    final materialColor = Theme.of(shell()).colorScheme.primary;
    final prismColor = p.Theme.of(shell()).colorScheme.primary;

    d.env['accent'] = 0xffb52125;
    d.emit();
    await t.pumpAndSettle();
    expect(Theme.of(shell()).colorScheme.primary, isNot(materialColor));
    expect(p.Theme.of(shell()).colorScheme.primary, isNot(prismColor));

    d.displaySettings = {'fontWeightScale': 164};
    d.emit();
    await t.pumpAndSettle();
    expect(AppearanceScope.of(shell())?.fontWeightScale, 164);
  });
}
