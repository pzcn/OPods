import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/main.dart';
import 'package:opods/posture.dart';
import 'package:opods/ui/posture.dart';

import 'widget_test.dart' show Harness, scrollAndTap;

class _PostureHarness extends Harness {
  final historyRequests = <String>[];
  final savedMobility = <(String, MobilityRecord)>[];

  @override
  Future<PostureHistory> postureHistory(String address) async {
    historyRequests.add(address);
    return const PostureHistory();
  }

  @override
  Future<bool> saveMobility(String address, MobilityRecord record) async {
    savedMobility.add((address, record));
    return true;
  }
}

_PostureHarness _connectedPosture(String address) {
  final d = _PostureHarness()
    ..show()
    ..setLanguage('zh')
    ..phase = 'connected'
    ..activeAddress = address;
  d.device['controls']['postureDetect'] = {
    'value': 0,
    'options': [0, 1, 2, 3, 4, 5, 6],
  };
  d.device['posture'] = {
    'calibrated': true,
    'calibrating': false,
    'buckets': const [],
    'alertSeq': 0,
  };
  return d;
}

Future<void> _openPosture(WidgetTester t, Harness d) async {
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  Navigator.of(t.element(find.byType(Scaffold).first))
      .push(MaterialPageRoute<void>(builder: (_) => PosturePage(d: d)));
  await t.pumpAndSettle();
}

void main() {
  test('posture buckets merge, separate unsynced clock, and compute load', () {
    final now = DateTime(2026, 12, 23, 14, 0);
    final hour1 =
        DateTime(2026, 12, 23, 10, 0).toUtc().millisecondsSinceEpoch ~/ 1000;
    final hour2 =
        DateTime(2026, 12, 23, 11, 0).toUtc().millisecondsSinceEpoch ~/ 1000;

    final merged = mergePostureBuckets(
      [
        PostureBucket(
          utc: hour1,
          normal: 1000,
          mild: 200,
          bad: 0,
          unknown: 2400,
        ),
      ],
      [
        PostureBucket(utc: 5, normal: 0, mild: 0, bad: 0, unknown: 3600),
        PostureBucket(
          utc: hour1,
          normal: 2400,
          mild: 300,
          bad: 100,
          unknown: 800,
        ),
        PostureBucket(
          utc: hour2,
          normal: 1800,
          mild: 600,
          bad: 600,
          unknown: 600,
        ),
      ],
    );
    expect(merged.unsyncedCount, 1);
    expect(merged.valid.map((b) => b.utc), [hour1, hour2]);
    expect(merged.valid.first.normal, 2400);

    final today = bucketsForLocalDay(merged.valid, now);
    final summary = PostureSummary.fromBuckets(today);
    expect(summary.normalSecs, 4200);
    expect(summary.mildSecs, 900);
    expect(summary.badSecs, 700);
    expect(summary.headDownSecs, 1600);
    expect(summary.monitoredSecs, 5800);
    expect(summary.grade, PostureGrade.mild);

    expect(cervicalLoadKg(0), closeTo(5.0, 0.01));
    expect(cervicalLoadKg(15), closeTo(12.0, 0.01));
    expect(cervicalLoadKg(30), closeTo(18.0, 0.01));
    expect(cervicalLoadKg(45), closeTo(22.0, 0.01));
    expect(cervicalLoadKg(60), closeTo(27.0, 0.01));
  });

  testWidgets(
    'X3 and X4 posture flows render, calibrate, detect, and clean up',
    (t) async {
      t.view.physicalSize = const Size(408, 900);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);

      final now = DateTime.now();
      final hourUtc =
          DateTime(
            now.year,
            now.month,
            now.day,
            now.hour,
          ).toUtc().millisecondsSinceEpoch ~/
          1000;

      final d = Harness()..show();
      d.device['controls']['postureMonitor'] = {
        'value': 1,
        'options': [0, 1],
      };
      d.device['controls']['postureFatigue'] = {
        'value': 1,
        'options': [0, 1],
      };
      d.device['controls']['postureExercise'] = {
        'value': 0,
        'options': [0, 1],
      };
      d.device['controls']['postureCalibrate'] = {
        'value': 0,
        'options': [0, 1],
      };
      d.device['controls']['postureDetect'] = {
        'value': 0,
        'options': [0, 1, 2, 3, 4, 5, 6],
      };
      d.device['posture'] = {
        'calibrated': false,
        'calibrating': false,
        'buckets': [
          {
            'utc': hourUtc,
            'normal': 2400,
            'mild': 480,
            'bad': 120,
            'unknown': 600,
          },
        ],
        'alertSeq': 0,
      };

      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      // Switch to Control tab and open the Cervical health page.
      await t.tap(find.text('控制'));
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('颈椎健康'));
      await t.pumpAndSettle();

      expect(find.text('尚未进行姿态校准'), findsOneWidget);
      expect(find.text('20%'), findsOneWidget);
      // X3 without 0x3C hides earbud reminder tone switch.
      expect(find.text('耳机提示音提醒'), findsNothing);

      await t.tap(find.text('开始姿态校准'));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'change');
      expect(d.calls.last.$2, {'key': 'postureCalibrate', 'value': 1});

      // Enable X4's 0x3C tone switch and simulate live forward angle streaming.
      d.device['controls']['postureTone'] = {
        'value': 1,
        'options': [0, 1],
      };
      d.device['controls']['postureDetect'] = {
        'value': 2,
        'options': [0, 1, 2, 3, 4, 5, 6],
      };
      d.device['posture'] = {
        'calibrated': true,
        'calibrating': false,
        'activeStep': 2,
        'liveRange': {'step': 2, 'code': 0, 'angle': 30.0},
        'buckets': d.device['posture']['buckets'],
        'alertSeq': 0,
      };
      d.emit();
      await t.pumpAndSettle();

      expect(find.text('30.0°'), findsOneWidget);
      expect(find.textContaining('18.0 kg'), findsOneWidget);
      await t.scrollUntilVisible(
        find.text('耳机提示音提醒'),
        200,
        scrollable: find.byType(Scrollable).first,
      );
      expect(find.text('耳机提示音提醒'), findsOneWidget);

      // Popping the page while postureDetect is active dispatches a clean stop (0).
      await t.binding.handlePopRoute();
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'change');
      expect(d.calls.last.$2, {'key': 'postureDetect', 'value': 0});
      expect(t.takeException(), isNull);
    },
  );

  testWidgets('narrow English large-text PosturePage has no overflow', (
    t,
  ) async {
    t.view.physicalSize = const Size(320, 690);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);

    final d = Harness()
      ..show()
      ..setLanguage('en')
      ..setTextScale(enabled: true, scale: 1.35);
    d.device['controls']['postureMonitor'] = {
      'value': 1,
      'options': [0, 1],
    };
    d.device['controls']['postureCalibrate'] = {
      'value': 0,
      'options': [0, 1],
    };
    d.device['controls']['postureDetect'] = {
      'value': 0,
      'options': [0, 1, 2, 3, 4, 5, 6],
    };
    d.device['posture'] = {
      'calibrated': false,
      'calibrating': false,
      'buckets': const [],
      'alertSeq': 0,
    };

    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    Navigator.of(t.element(find.byType(Scaffold).first))
        .push(MaterialPageRoute<void>(builder: (_) => PosturePage(d: d)));
    await t.pumpAndSettle();
    expect(find.text('Cervical health'), findsOneWidget);
    expect(t.takeException(), isNull);
  });

  testWidgets(
    'switching earbuds removes a covered posture route without stopping the new device',
    (t) async {
      t.view.physicalSize = const Size(408, 900);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);

      const addressA = 'AA:BB:CC:DD:EE:01';
      const addressB = 'AA:BB:CC:DD:EE:02';
      final d = _connectedPosture(addressA);
      await _openPosture(t, d);

      d.device['controls']['postureDetect']['value'] = 2;
      d.device['posture']['activeStep'] = 2;
      d.device['posture']['liveRange'] = {'step': 2, 'code': 0, 'angle': 30.0};
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('30.0°'), findsOneWidget);

      // The shortcut device picker covers the posture route instead of replacing it.
      final nav = Navigator.of(t.element(find.byType(PosturePage)));
      nav.push(
        MaterialPageRoute<void>(
          builder: (_) => const Scaffold(body: Text('Device picker')),
        ),
      );
      await t.pumpAndSettle();
      expect(find.byType(PosturePage, skipOffstage: false), findsOneWidget);
      d.calls.clear();

      // B is already detecting when the selection change reaches the covered page.
      d.activeAddress = addressB;
      d.session++;
      d.device['posture']['liveRange'] = {'step': 2, 'code': 0, 'angle': 45.0};
      await d.selectDevice(addressB);
      await t.pumpAndSettle();

      expect(find.text('Device picker'), findsOneWidget);
      expect(find.byType(PosturePage, skipOffstage: false), findsNothing);
      expect(d.historyRequests, [addressA]);
      expect(d.savedMobility, isEmpty);
      expect(
        d.calls.where(
          (call) => call.$1 == 'change' && call.$2['key'] == 'postureDetect',
        ),
        isEmpty,
      );
      expect(d.value('postureDetect'), 2);

      nav.pop();
      await t.pumpAndSettle();
      expect(find.byType(PosturePage, skipOffstage: false), findsNothing);
      expect(d.savedMobility, isEmpty);
      expect(t.takeException(), isNull);
    },
  );

  for (final busyReceived in [false, true]) {
    testWidgets(
      'leaving before the detection ACK stops the task (busy received: $busyReceived)',
      (t) async {
        t.view.physicalSize = const Size(408, 900);
        t.view.devicePixelRatio = 1;
        addTearDown(t.view.resetPhysicalSize);
        addTearDown(t.view.resetDevicePixelRatio);

        final d = _connectedPosture('AA:BB:CC:DD:EE:01');
        await _openPosture(t, d);
        d.calls.clear();
        await scrollAndTap(t, find.text('开始检测前屈'));
        expect(d.calls.single.$1, 'change');
        expect(d.calls.single.$2, {'key': 'postureDetect', 'value': 2});

        // Even the initial busy snapshot may not reach Flutter before Back.
        if (busyReceived) {
          d.device['busy'] = 'postureDetect';
          d.emit();
        }
        expect(d.value('postureDetect'), 0);
        expect(d.editable, !busyReceived);
        await t.binding.handlePopRoute();
        await t.pumpAndSettle();
        expect(find.byType(PosturePage, skipOffstage: false), findsNothing);

        // A delayed ACK arrives after dispose. Stop may be queued before it,
        // or sent once it arrives, but must not be lost or sent twice.
        d.device.remove('busy');
        d.device['controls']['postureDetect']['value'] = 2;
        d.device['posture']['activeStep'] = 2;
        d.emit();
        await t.pumpAndSettle();
        expect(
          d.calls
              .where(
                (call) =>
                    call.$1 == 'change' && call.$2['key'] == 'postureDetect',
              )
              .map((call) => call.$2['value']),
          [2, 0],
        );
        expect(t.takeException(), isNull);
      },
    );
  }
}
