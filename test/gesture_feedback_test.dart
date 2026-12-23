import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/i18n.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/device_controls.dart';

import 'widget_test.dart' show Harness;

void main() {
  testWidgets(
    'a confirmed gesture shows one temporary message on the active page',
    (t) async {
      final d = Harness()..show();
      d.device.addAll({'gestureResultId': 2, 'result': 'confirmed'});
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      openGestureSettings(t.element(find.byType(AppShell)), d);
      await t.pumpAndSettle();
      d.change('gesture.1.1.2', 3);
      d.emit();
      await t.pump();
      expect(find.byType(SnackBar), findsNothing);
      d.device['gestureResultId'] = 3;
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('手势设置已保存'), findsOneWidget);
      expect(
        t.widget<SnackBar>(find.byType(SnackBar)).behavior,
        SnackBarBehavior.floating,
      );
      await t.pump(const Duration(seconds: 3));
      await t.pumpAndSettle();
      await t.binding.handlePopRoute();
      d.emit();
      await t.pumpAndSettle();
      expect(find.byType(SnackBar), findsNothing);
      expect(d.issue, isNull);
    },
  );

  test(
    'cycle readbacks distinguish errors and leave unrelated failures intact',
    () {
      final d = Harness()..show();
      addTearDown(d.dispose);
      var id = 0;
      for (final (result, text) in [
        ('mismatch', '手势设置未生效'),
        ('rejected', '耳机拒绝了这项设置'),
        ('timeout', '耳机无响应，无法确认设置'),
        ('wear', '请先佩戴好左右耳机'),
        ('unverified', '暂时无法核实设置结果'),
      ]) {
        d.change('cycleRight', 5);
        d.device.addAll({'busy': 'cycleRight', 'result': ''});
        expect(d.takeGestureFeedback(), isNull);
        d.device.addAll({
          'busy': null,
          'result': result,
          'gestureResultId': ++id,
        });
        expect(d.takeGestureFeedback(), text);
        expect(d.takeGestureFeedback(), isNull);
        expect(d.issue, isNull);
        d.change('anc', 5);
        expect(d.takeGestureFeedback(), isNull);
        expect(d.issue, resultMessages[result]);
      }
      resolveLanguage('en', const Locale('en'));
      d.change('cycle', 7);
      d.device.addAll({'result': 'confirmed', 'gestureResultId': ++id});
      expect(d.takeGestureFeedback(), 'Gesture setting saved');
    },
  );

  test(
    'other devices and unsolicited reports do not trigger gesture messages',
    () {
      final d = Harness()..show();
      addTearDown(d.dispose);
      d.device.addAll({'result': 'confirmed', 'gestureResultId': 1});
      expect(d.takeGestureFeedback(), isNull);
      d.change('cycle', 5);
      d.show(isClip: true);
      d.device.addAll({'result': 'confirmed', 'gestureResultId': 2});
      expect(d.takeGestureFeedback(), isNull);
      d.change('cycle', 5, expected: d.session - 1);
      d.device['gestureResultId'] = 3;
      expect(d.takeGestureFeedback(), isNull);
    },
  );

  testWidgets(
    'back-to-back gesture failure followed by success in one snapshot still reports the failure',
    (t) async {
      final d = Harness()..show();
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      d.change('gesture.1.1.2', 3);
      d.change('gesture.2.1.2', 5);
      d.device = {
        ...d.device,
        'gestureResultId': 2,
        'result': 'confirmed',
        'lastOp': {
          'id': 11,
          'key': 'gesture.2.1.2',
          'value': 5,
          'status': 'confirmed',
          'reason': 'confirmed',
        },
        'opOutcomes': [
          {
            'id': 10,
            'key': 'gesture.1.1.2',
            'value': 3,
            'status': 'failed',
            'reason': 'rejected',
          },
          {
            'id': 11,
            'key': 'gesture.2.1.2',
            'value': 5,
            'status': 'confirmed',
            'reason': 'confirmed',
          },
        ],
      };
      d.emit();
      await t.pumpAndSettle();

      // The first gesture's failure must NEVER be swallowed by the second save.
      expect(find.text('耳机拒绝了这项设置'), findsOneWidget);
      expect(find.text('手势设置已保存'), findsOneWidget);

      // Routine updates do not replay either outcome.
      await t.pump(const Duration(seconds: 4));
      await t.pumpAndSettle();
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('耳机拒绝了这项设置'), findsNothing);
      expect(find.text('手势设置已保存'), findsNothing);

      // A subsequent queued gesture failing in a later snapshot is also reported.
      d.device = {
        ...d.device,
        'gestureResultId': 3,
        'result': 'mismatch',
        'lastOp': {
          'id': 12,
          'key': 'cycle',
          'value': 7,
          'status': 'failed',
          'reason': 'mismatch',
        },
        'opOutcomes': [
          ...List<Data>.from(d.device['opOutcomes'] as List),
          {
            'id': 12,
            'key': 'cycle',
            'value': 7,
            'status': 'failed',
            'reason': 'mismatch',
          },
        ],
      };
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('手势设置未生效'), findsOneWidget);
    },
  );

  test(
    'takeGestureFeedback surfaces gesture failures even when a later gesture confirms',
    () {
      final d = Harness()..show();
      addTearDown(d.dispose);
      d.device = {
        ...d.device,
        'gestureResultId': 2,
        'result': 'confirmed',
        'lastOp': {
          'id': 21,
          'key': 'gesture.2.1.2',
          'value': 5,
          'status': 'confirmed',
          'reason': 'confirmed',
        },
        'opOutcomes': [
          {
            'id': 20,
            'key': 'gesture.1.1.2',
            'value': 3,
            'status': 'failed',
            'reason': 'rejected',
          },
          {
            'id': 21,
            'key': 'gesture.2.1.2',
            'value': 5,
            'status': 'confirmed',
            'reason': 'confirmed',
          },
        ],
      };
      expect(d.takeGestureFeedback(), '耳机拒绝了这项设置');
      expect(d.takeGestureFeedback(), isNull);
    },
  );
}
