import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/ui/kit/ui.dart';
import 'package:opods/ui/shared.dart';

Future<void> _pumpSegments(
  WidgetTester t,
  UiStyle style,
  ValueChanged<int>? onChanged, {
  TextDirection direction = TextDirection.ltr,
}) async {
  await t.pumpWidget(
    MaterialApp(
      localizationsDelegates: UiKitRegistry.localizationsDelegates,
      home: UiAppRoot(
        adapter: UiKitRegistry.adapterFor(style),
        appearance: UiAppearance(
          style: style,
          seedColor: Colors.teal,
          brightness: Brightness.light,
          colorStyle: 'vivid',
          pureBlack: false,
          cardColor: Colors.white,
          scaffoldBackgroundColor: Colors.white,
          glassMode: 'off',
          movingGlass: false,
          locale: const Locale('en'),
          platform: TargetPlatform.android,
        ),
        child: Center(
          child: SizedBox(
            width: 330,
            child: Directionality(
              textDirection: direction,
              child: DraggableSegments<int>(
                segments: const [(10, 'one'), (20, 'two'), (30, 'three')],
                value: 10,
                onChanged: onChanged,
              ),
            ),
          ),
        ),
      ),
    ),
  );
  await t.pumpAndSettle();
}

Future<TestGesture> _dragAcross(WidgetTester t) async {
  final start = t.getCenter(find.text('one'));
  final gesture = await t.startGesture(start);
  await gesture.moveTo(t.getCenter(find.text('two')));
  await t.pump();
  await gesture.moveTo(t.getCenter(find.text('three')));
  await t.pump(const Duration(milliseconds: 200));
  return gesture;
}

void main() {
  testWidgets('Miuix thumb follows a partial RTL drag and resets on cancel', (
    t,
  ) async {
    final changes = <int>[];
    await _pumpSegments(
      t,
      UiStyle.miuix,
      changes.add,
      direction: TextDirection.rtl,
    );
    final thumb = find.byType(AnimatedPositionedDirectional);
    final start = t.getCenter(find.text('one'));
    expect(t.getCenter(thumb).dx, closeTo(start.dx, 1));
    final gesture = await t.startGesture(start);
    await gesture.moveBy(const Offset(-70, 0));
    await t.pump();
    expect(t.getCenter(thumb).dx, closeTo(start.dx - 70, 1));
    await gesture.cancel();
    await t.pumpAndSettle();
    expect(t.getCenter(thumb).dx, closeTo(start.dx, 1));
    expect(changes, isEmpty);
  });

  for (final style in UiStyle.values) {
    group('${style.id} segments', () {
      testWidgets('tapping only reports a changed selection', (t) async {
        final changes = <int>[];
        await _pumpSegments(t, style, changes.add);
        await t.tap(find.text('one'));
        await t.tap(find.text('two'));
        await t.pumpAndSettle();
        expect(changes, [20]);
      });

      for (final direction in TextDirection.values) {
        testWidgets('drag in ${direction.name} commits once on release', (
          t,
        ) async {
          final changes = <int>[];
          await _pumpSegments(t, style, changes.add, direction: direction);
          final gesture = await _dragAcross(t);
          expect(changes, isEmpty);
          await gesture.up();
          await t.pumpAndSettle();
          expect(changes, [30]);
        });
      }

      testWidgets('cancelled drag leaves the selection unchanged', (t) async {
        final changes = <int>[];
        await _pumpSegments(t, style, changes.add);
        final gesture = await _dragAcross(t);
        await gesture.cancel();
        await t.pumpAndSettle();
        expect(changes, isEmpty);
        await t.tap(find.text('two'));
        await t.pumpAndSettle();
        expect(changes, [20]);
      });

      testWidgets('disabled segments ignore taps and drags', (t) async {
        await _pumpSegments(t, style, null);
        expect(find.text('two').hitTestable(), findsNothing);
        await t.tapAt(t.getCenter(find.text('two')));
        final gesture = await _dragAcross(t);
        await gesture.up();
        await t.pumpAndSettle();
        expect(t.takeException(), isNull);
      });
    });
  }
}
