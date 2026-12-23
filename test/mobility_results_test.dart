import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/main.dart';
import 'package:opods/posture.dart';
import 'package:opods/ui/mobility_results.dart';

import 'widget_test.dart' show Harness;

const _record = MobilityRecord(
  time: 1797991200000,
  forward: 42.5,
  backward: 32,
  leftTilt: 19.5,
  rightTilt: 22,
  rotateLeft: 74,
  rotateRight: 55,
);
const _previous = MobilityRecord(
  time: 1797904800000,
  forward: 40,
  backward: 40,
  leftTilt: 21,
  rightTilt: 17,
  rotateLeft: 106,
  rotateRight: 72,
);

Future<void> _show(
  WidgetTester t,
  MobilityResults panel, {
  bool narrow = false,
}) async {
  t.view.physicalSize = narrow ? const Size(320, 640) : const Size(408, 860);
  t.view.devicePixelRatio = 1;
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
  final d = Harness()
    ..show()
    ..setLanguage(narrow ? 'en' : 'zh');
  if (narrow) {
    d.setTextScale(enabled: true, scale: 1.35);
    t.binding.platformDispatcher.platformBrightnessTestValue = Brightness.dark;
    addTearDown(t.binding.platformDispatcher.clearPlatformBrightnessTestValue);
  }
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  Navigator.of(t.element(find.byType(Scaffold).first)).push(
    MaterialPageRoute<void>(
      builder: (_) => Scaffold(
        body: SingleChildScrollView(
          padding: const EdgeInsets.all(16),
          child: panel,
        ),
      ),
    ),
  );
  await t.pumpAndSettle();
}

void main() {
  testWidgets('a measured zero is distinct from an incomplete pair', (t) async {
    await _show(
      t,
      const MobilityResults(
        record: MobilityRecord(time: 1797991200000, forward: 0, leftTilt: 27),
      ),
    );
    expect(find.text('0.0°'), findsOneWidget);
    expect(find.text('27.0°'), findsOneWidget);
    expect(find.text('—'), findsNWidgets(7));
    expect(find.textContaining('90°'), findsOneWidget);
    expect(find.text('变化'), findsNothing);
  });

  testWidgets('each opposite pair has an absolute gap and a signed change', (
    t,
  ) async {
    await _show(t, const MobilityResults(record: _record, previous: _previous));
    expect(find.text('10.5°'), findsOneWidget);
    expect(find.text('2.5°'), findsOneWidget);
    expect(find.text('19.0°'), findsOneWidget);
    expect(find.text('+2.5°'), findsOneWidget);
    expect(find.text('-1.5°'), findsNWidgets(2));
    expect(find.text('-15.0°'), findsOneWidget);
    expect(find.text('106.0°'), findsOneWidget);
    expect(find.textContaining('180°'), findsOneWidget);
  });

  testWidgets('saved comparison fits narrow screens in English and dark mode', (
    t,
  ) async {
    await _show(
      t,
      const MobilityResults(record: _previous, previous: _record, saved: true),
      narrow: true,
    );
    expect(find.text('Selected'), findsOneWidget);
    expect(find.text('Previous'), findsOneWidget);
    expect(find.text('+32.0°'), findsOneWidget);
    expect(t.takeException(), isNull);
  });
}
