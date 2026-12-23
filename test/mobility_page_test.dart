import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/main.dart';
import 'package:opods/posture.dart';
import 'package:opods/ui/mobility_page.dart';
import 'package:opods/ui/mobility_results.dart';

import 'widget_test.dart' show Harness, scrollAndTap;

class _Harness extends Harness {
  final saved = <MobilityRecord>[];

  @override
  Future<PostureHistory> postureHistory(String address) async =>
      const PostureHistory(mobility: [MobilityRecord(time: 1000, forward: 30)]);

  @override
  Future<bool> saveMobility(String address, MobilityRecord record) async {
    saved.add(record);
    return true;
  }
}

Future<_Harness> _open(WidgetTester t) async {
  t.view.physicalSize = const Size(390, 860);
  t.view.devicePixelRatio = 1;
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
  final d = _Harness()
    ..show()
    ..setLanguage('zh')
    ..phase = 'connected'
    ..activeAddress = 'AA:BB:CC:DD:EE:02';
  d.controls['postureDetect'] = {
    'value': 0,
    'options': [0, 1, 2, 3, 4, 5, 6],
  };
  d.device['posture'] = <String, dynamic>{
    'calibrated': true,
    'calibrating': false,
  };
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  Navigator.of(t.element(find.byType(Scaffold).first)).push(
    MaterialPageRoute<void>(builder: (_) => MobilityPage(d: d, guided: true)),
  );
  await t.pumpAndSettle();
  return d;
}

Future<void> _measure(
  WidgetTester t,
  _Harness d,
  MobilityDirection dir, {
  double? retest,
}) async {
  d.calls.clear();
  await scrollAndTap(
    t,
    find.text(retest == null ? '开始检测${dir.label}' : dir.label),
  );
  expect(d.calls, isEmpty);
  await t.tap(find.byKey(const ValueKey('taskAction')));
  expect(d.calls.single.$2, {'key': 'postureDetect', 'value': dir.step});
  d.controls['postureDetect']['value'] = dir.step;
  d.device['posture']['activeStep'] = dir.step;
  for (final angle in [retest ?? 32.0 + dir.step, 5.0]) {
    d.device['posture']['liveRange'] = {
      'step': dir.step,
      'angle': angle,
      'code': 0,
    };
    d.emit();
    await t.pump();
  }
  await t.tap(find.text('完成本项'));
  await t.pump();
  expect(d.calls.last.$2, {'key': 'postureDetect', 'value': 0});
  d.controls['postureDetect']['value'] = 0;
  d.device['posture']['activeStep'] = null;
  d.device['result'] = 'accepted';
  d.emit();
  await t.pumpAndSettle();
  expect(find.byKey(const ValueKey('taskWindow')), findsNothing);
  expect(d.calls, hasLength(2));
}

void main() {
  testWidgets('cancelling a retest keeps the peak and confirming replaces it', (
    t,
  ) async {
    final d = await _open(t);
    final dir = mobilityDirections.first;
    await _measure(t, d, dir);
    await scrollAndTap(t, find.text(dir.label));
    await t.binding.handlePopRoute();
    await t.pumpAndSettle();
    expect(find.text('34.0°'), findsOneWidget);
    await _measure(t, d, dir, retest: 25.5);
    expect(find.text('25.5°'), findsOneWidget);
    expect(find.text('34.0°'), findsNothing);
    expect(find.text('开始检测后伸'), findsOneWidget);
    expect(d.saved, isEmpty);
  });

  testWidgets(
    'full assessment advances with confirmation and compares history before saving',
    (t) async {
      final d = await _open(t);
      for (final dir in mobilityDirections) {
        await _measure(t, d, dir);
      }
      final results = t.widget<MobilityResults>(find.byType(MobilityResults));
      expect(results.previous?.forward, 30);
      expect(d.saved, isEmpty);
      await scrollAndTap(t, find.text('保存记录'));
      for (final dir in mobilityDirections) {
        expect(d.saved.single.angleForStep(dir.step), 32 + dir.step);
      }
      expect(find.byType(MobilityPage), findsNothing);
    },
  );

  testWidgets(
    'skipped directions stay unmeasured and a new session cannot save the results',
    (t) async {
      final d = await _open(t);
      await _measure(t, d, mobilityDirections.first);
      for (final _ in mobilityDirections.skip(1)) {
        await scrollAndTap(t, find.text('跳过本项'));
      }
      final results = t.widget<MobilityResults>(find.byType(MobilityResults));
      expect(results.record.forward, 34);
      expect(results.record.backward, isNull);
      d.session++;
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('保存记录'), findsNothing);
      expect(d.saved, isEmpty);
    },
  );
}
