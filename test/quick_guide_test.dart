import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/i18n.dart';
import 'package:opods/ui/kit/adapters/prism/prism_strings.dart';
import 'package:opods/ui/quick_guide.dart';

Future<void> _open(
  WidgetTester t,
  QuickGuide guide, {
  bool reduced = false,
}) async {
  await t.pumpWidget(
    MaterialApp(
      localizationsDelegates: const [PrismStringsDelegate()],
      home: Builder(
        builder: (context) => MediaQuery(
          data: MediaQuery.of(context).copyWith(disableAnimations: reduced),
          child: guide,
        ),
      ),
    ),
  );
  await t.pumpAndSettle();
}

void main() {
  testWidgets('first run guide supports previous, swipe, skip and done', (
    t,
  ) async {
    var returned = false;
    var completed = 0;
    await _open(
      t,
      QuickGuide(onBack: () => returned = true, onDone: () => completed++),
    );
    final back = find.byIcon(Icons.arrow_back_rounded);
    await t.tap(back);
    expect(returned, isTrue);
    returned = false;
    await t.tap(find.text('跳过'));
    expect(completed, 1);
    await t.tap(find.text('下一步'));
    await t.pumpAndSettle();
    expect(find.text('自定义首页'), findsOneWidget);
    await t.tap(back);
    await t.pumpAndSettle();
    expect(returned, isFalse);
    expect(find.text('添加耳机'), findsOneWidget);
    await t.drag(find.byType(PageView), const Offset(-480, 0));
    await t.pumpAndSettle();
    expect(find.text('自定义首页'), findsOneWidget);
    await t.tap(find.text('下一步'));
    await t.pumpAndSettle();
    expect(find.text('随时掌控'), findsOneWidget);
    expect(find.text('跳过'), findsNothing);
    await t.tap(find.text('完成'));
    expect(completed, 2);
    expect(t.takeException(), isNull);
  });

  testWidgets('replay fits large English text and honors reduced motion', (
    t,
  ) async {
    t.view.physicalSize = const Size(320, 550);
    t.view.devicePixelRatio = 1;
    t.platformDispatcher.textScaleFactorTestValue = 1.6;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
    resolveLanguage('en', const Locale('en'));
    addTearDown(() => resolveLanguage('zh', const Locale('zh')));
    var exited = false;
    await _open(
      t,
      QuickGuide(standalone: true, onDone: () => exited = true),
      reduced: true,
    );
    expect(find.text('Skip'), findsNothing);
    for (final label in ['Make it yours', 'Quick controls']) {
      await t.tap(find.text('Next'));
      await t.pump();
      expect(find.text(label), findsOneWidget);
      await t.pumpAndSettle();
      expect(t.takeException(), isNull);
    }
    await t.tap(find.byIcon(Icons.arrow_back_rounded));
    expect(exited, isTrue);
  });
}
