import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import 'widget_test.dart' show Harness;

void main() {
  testWidgets(
    'pending ANC shows local feedback without locking EQ or other controls',
    (t) async {
      final d = Harness()..show();
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      await t.tap(find.text('控制'));
      await t.pumpAndSettle();

      // ANC is in flight transitioning from smart ANC (7) -> transparency (2).
      d.device = {
        ...d.device,
        'busy': 'anc',
        'pendingOps': [
          {'id': 1, 'key': 'anc', 'value': 2, 'stage': 'sent'},
        ],
      };
      d.emit();
      await t.pump();
      await t.pump(const Duration(milliseconds: 250));

      expect(d.editable, isTrue);
      expect(d.isPending('anc'), isTrue);
      expect(d.effectiveValue('anc'), 2);
      expect(d.isPending('eq'), isFalse);
      expect(find.text('处理中…'), findsOneWidget);

      // User can still switch ANC rapidly back to Off (1) while op 1 is in flight.
      d.calls.clear();
      await t.tap(
        find.descendant(
          of: find.byKey(const ValueKey('noisePrimarySegments')),
          matching: find.text('关闭'),
        ),
      );
      await t.pump();
      expect(
        d.calls.where((c) => c.$1 == 'change').map((c) => c.$2).toList(),
        [
          {'key': 'anc', 'value': 1},
        ],
      );

      // User can simultaneously select another EQ preset while ANC is pending.
      d.calls.clear();
      await t.drag(find.byType(ListView).first, const Offset(0, -350));
      await t.pump();
      await t.pump(const Duration(milliseconds: 200));
      final preset = find.byKey(const ValueKey('preset.1'));
      await t.tap(preset);
      await t.pump();
      expect(
        d.calls.where((c) => c.$1 == 'change').map((c) => c.$2).toList(),
        [
          {'key': 'eq', 'value': 1},
        ],
      );
    },
  );

  testWidgets(
    'exclusive task conflict names the running task and distinct op failures report once per ID',
    (t) async {
      final d = Harness()..show();
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      // Active exclusive task blocks non-task controls and names the task on conflict.
      d.device = {
        ...d.device,
        'activeTask': 'fit',
        'result': 'taskActive',
        'lastOp': {
          'id': 10,
          'key': 'anc',
          'value': 1,
          'status': 'failed',
          'reason': 'taskActive',
          'conflictTask': 'fit',
        },
      };
      d.emit();
      await t.pumpAndSettle();

      expect(d.editable, isFalse);
      expect(d.canEdit('anc'), isFalse);
      expect(find.text('请先结束「耳塞贴合度检测」'), findsOneWidget);

      // Dismiss banner and verify a cancelled op does not surface an error.
      await t.pump(const Duration(seconds: 4));
      await t.pumpAndSettle();
      d.device = {
        ...d.device,
        'activeTask': null,
        'result': 'cancelled',
        'lastOp': {
          'id': 11,
          'key': 'fit',
          'value': 1,
          'status': 'cancelled',
          'reason': 'cancelled',
        },
      };
      d.emit();
      await t.pumpAndSettle();
      expect(find.byType(p.BannerHost), findsOneWidget);
      expect(d.issue, isNull);

      // Failure on op #12 must surface even while op #13 is queued/in-flight.
      d.device = {
        ...d.device,
        'busy': 'wind',
        'pendingOps': [
          {'id': 13, 'key': 'wind', 'value': 1, 'stage': 'sent'},
        ],
        'result': 'timeout',
        'lastOp': {
          'id': 12,
          'key': 'anc',
          'value': 2,
          'status': 'failed',
          'reason': 'timeout',
        },
      };
      d.emit();
      await t.pump();
      await t.pump(const Duration(milliseconds: 250));
      expect(find.text(resultMessages['timeout']!), findsOneWidget);

      // Wait for banner to dismiss, then a NEW timeout (id: 13) reports again.
      await t.pump(const Duration(seconds: 4));
      await t.pump(const Duration(milliseconds: 300));
      expect(find.text(resultMessages['timeout']!), findsNothing);

      d.device = {
        ...d.device,
        'busy': null,
        'pendingOps': const [],
        'result': 'timeout',
        'lastOp': {
          'id': 13,
          'key': 'wind',
          'value': 1,
          'status': 'failed',
          'reason': 'timeout',
        },
      };
      d.emit();
      await t.pumpAndSettle();
      expect(find.text(resultMessages['timeout']!), findsOneWidget);
    },
  );

  testWidgets(
    'active exclusive task keeps dashboard and control stop actions working',
    (t) async {
      final d = Harness()..show();
      d.controls['ring'] = {
        'value': 1,
        'options': [0, 1],
      };
      d.device = {
        ...d.device,
        'activeTask': 'ring',
      };
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      // General controls are locked while ring is active, but stopping ring stays enabled.
      expect(d.editable, isFalse);
      expect(d.canStopTask('ring'), isTrue);

      // Dashboard Finder card stops ring in one tap even while editable is false.
      d.saveDashboard(['finder']);
      d.emit();
      await t.pumpAndSettle();
      await t.drag(find.byType(Scrollable).first, const Offset(0, -300));
      await t.pumpAndSettle();
      d.calls.clear();
      await t.tap(find.text('正在响铃'));
      await t.pump();
      expect(
        d.calls.where((c) => c.$1 == 'change').map((c) => c.$2).toList(),
        [
          {'key': 'ring', 'value': 0},
        ],
      );

      await t.tap(find.text('控制'));
      await t.pumpAndSettle();
      await t.drag(find.byType(ListView).first, const Offset(0, -600));
      await t.pumpAndSettle();

      d.calls.clear();
      final stopButton = find.text('停止');
      expect(stopButton, findsOneWidget);
      await t.tap(stopButton);
      await t.pump();
      expect(
        d.calls.where((c) => c.$1 == 'change').map((c) => c.$2).toList(),
        [
          {'key': 'ring', 'value': 0},
        ],
      );
    },
  );

  testWidgets(
    'opOutcomes delivers an earlier failure even after a later op confirms in the same snapshot',
    (t) async {
      final d = Harness()..show();
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      // Op #20 failed with condition, then op #21 already confirmed before Flutter painted.
      d.device = {
        ...d.device,
        'result': 'confirmed',
        'lastOp': {
          'id': 21,
          'key': 'eq',
          'value': 1,
          'status': 'confirmed',
          'reason': 'confirmed',
        },
        'opOutcomes': [
          {
            'id': 20,
            'key': 'anc',
            'value': 2,
            'status': 'failed',
            'reason': 'condition',
          },
          {
            'id': 21,
            'key': 'eq',
            'value': 1,
            'status': 'confirmed',
            'reason': 'confirmed',
          },
        ],
      };
      d.emit();
      await t.pumpAndSettle();

      // The earlier failure is STILL delivered to the user once.
      expect(find.text(resultMessages['condition']!), findsOneWidget);

      // Subsequent routine status updates must not re-show the already-consumed failure.
      await t.pump(const Duration(seconds: 4));
      await t.pumpAndSettle();
      d.emit();
      await t.pumpAndSettle();
      expect(find.text(resultMessages['condition']!), findsNothing);
    },
  );

  testWidgets(
    'out-of-order coalesced op IDs and gesture-followed-by-setting never lose failure notices',
    (t) async {
      final d = Harness()..show();
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      // Coalesced ANC (id=4) finishes before earlier queued EQ (id=3) fails.
      d.device = {
        ...d.device,
        'result': 'confirmed',
        'lastOp': {
          'id': 4,
          'key': 'anc',
          'value': 4,
          'status': 'confirmed',
          'reason': 'confirmed',
        },
        'opOutcomes': [
          {
            'id': 1,
            'key': 'anc',
            'value': 2,
            'status': 'confirmed',
            'reason': 'confirmed',
          },
          {
            'id': 4,
            'key': 'anc',
            'value': 4,
            'status': 'confirmed',
            'reason': 'confirmed',
          },
        ],
      };
      d.emit();
      await t.pumpAndSettle();

      // Now id=3 (smaller ID than already-seen 4!) fails with rejected.
      d.device = {
        ...d.device,
        'result': 'rejected',
        'lastOp': {
          'id': 3,
          'key': 'eq',
          'value': 1,
          'status': 'failed',
          'reason': 'rejected',
        },
        'opOutcomes': [
          {
            'id': 1,
            'key': 'anc',
            'value': 2,
            'status': 'confirmed',
            'reason': 'confirmed',
          },
          {
            'id': 4,
            'key': 'anc',
            'value': 4,
            'status': 'confirmed',
            'reason': 'confirmed',
          },
          {
            'id': 3,
            'key': 'eq',
            'value': 1,
            'status': 'failed',
            'reason': 'rejected',
          },
        ],
      };
      d.emit();
      await t.pumpAndSettle();
      expect(find.text(resultMessages['rejected']!), findsOneWidget);

      await t.pump(const Duration(seconds: 4));
      await t.pumpAndSettle();

      // Changing a gesture then immediately changing ANC must NOT lose the gesture's failure,
      // even when the following ANC op already overwrote `device['result']` to `confirmed`.
      d.change('gesture.1.1.2', 3);
      d.change('anc', 2);
      d.device = {
        ...d.device,
        'gestureResultId': 1,
        'result': 'confirmed',
        'lastOp': {
          'id': 6,
          'key': 'anc',
          'value': 2,
          'status': 'confirmed',
          'reason': 'confirmed',
        },
        'opOutcomes': [
          ...List<Data>.from(d.device['opOutcomes'] as List),
          {
            'id': 5,
            'key': 'gesture.1.1.2',
            'value': 3,
            'status': 'failed',
            'reason': 'rejected',
          },
          {
            'id': 6,
            'key': 'anc',
            'value': 2,
            'status': 'confirmed',
            'reason': 'confirmed',
          },
        ],
      };
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('耳机拒绝了这项设置'), findsOneWidget);
    },
  );

  testWidgets(
    'ring stop stays clickable on dashboard and control page even while controlsReady is false',
    (t) async {
      final d = Harness()..show();
      d.controls['ring'] = {
        'value': 1,
        'options': [0, 1],
      };
      d.saveDashboard(['finder']);
      d.device = {
        ...d.device,
        'controlsReady': false,
        'activeTask': 'ring',
      };
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      expect(d.controlsReady, isFalse);
      expect(d.canStopTask('ring'), isTrue);

      await t.drag(find.byType(Scrollable).first, const Offset(0, -300));
      await t.pumpAndSettle();
      d.calls.clear();
      await t.tap(find.text('正在响铃'));
      await t.pump();
      expect(
        d.calls.where((c) => c.$1 == 'change').map((c) => c.$2).toList(),
        [
          {'key': 'ring', 'value': 0},
        ],
      );

      await t.tap(find.text('控制'));
      await t.pumpAndSettle();
      await t.drag(find.byType(ListView).first, const Offset(0, -600));
      await t.pumpAndSettle();
      d.calls.clear();
      await t.tap(find.text('停止'));
      await t.pump();
      expect(
        d.calls.where((c) => c.$1 == 'change').map((c) => c.$2).toList(),
        [
          {'key': 'ring', 'value': 0},
        ],
      );
    },
  );
}
