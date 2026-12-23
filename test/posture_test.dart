import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/main.dart';
import 'package:opods/posture.dart';
import 'package:opods/ui/posture.dart';
import 'package:opods/ui/task_illustration.dart';

import 'widget_test.dart' show Harness, scrollAndTap;

class _PostureHarness extends Harness {
  bool failRead = false;
  PostureHistory history = const PostureHistory();
  final historyRequests = <String>[];
  final savedMobility = <(String, MobilityRecord)>[];

  @override
  Future<PostureHistory> postureHistory(String address) async {
    historyRequests.add(address);
    if (failRead) throw StateError('read failed');
    return history;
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
  d.device['posture'] = <String, dynamic>{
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

  test(
    'timeline uses local calendar days and drops future or unsynced data',
    () {
      final now = DateTime(2026, 1, 3, 9, 30);
      PostureBucket sample(DateTime time) => PostureBucket(
        utc: time.millisecondsSinceEpoch ~/ 1000,
        normal: 120,
        mild: 45,
        bad: 15,
        unknown: 3420,
      );
      final buckets = [
        sample(DateTime(2026, 1, 3, 10)),
        sample(DateTime(2026, 1, 3, 9)),
        sample(DateTime(2026, 1, 3)),
        sample(DateTime(2026, 1, 2, 23)),
        sample(DateTime(2025, 12, 28)),
        sample(DateTime(2025, 12, 27, 23)),
        sample(DateTime.fromMillisecondsSinceEpoch(0)),
      ];
      final day = postureIntervals(buckets, now, weekly: false);
      expect(day.length, 24);
      expect(day[0].monitoredSecs, 180);
      expect(day[9].headDownSecs, 60);
      expect(day.where((s) => s.monitoredSecs > 0), hasLength(2));
      final week = postureIntervals(buckets, now, weekly: true);
      expect(week.map((s) => s.monitoredSecs), [180, 0, 0, 0, 0, 180, 360]);
    },
  );

  testWidgets('weekly selection, reset and sync use the same seven dates', (
    t,
  ) async {
    final d = _connectedPosture('AA:BB:CC:DD:EE:01');
    final now = DateTime.now();
    final start =
        DateTime(now.year, now.month, now.day - 6).millisecondsSinceEpoch ~/
        1000;
    d.history = PostureHistory(
      buckets: [
        PostureBucket(utc: start, normal: 0, mild: 0, bad: 300, unknown: 0),
      ],
    );
    d.device['posture']['buckets'] = [
      {'utc': now.millisecondsSinceEpoch ~/ 1000, 'normal': 300},
    ];
    await _openPosture(t, d);
    expect(find.text('0%'), findsOneWidget);
    await t.tap(find.text('近 7 天'));
    await t.pumpAndSettle();
    expect(find.text('50%'), findsOneWidget);
    final chart = t.getRect(find.byKey(const ValueKey('postureTimeline')));
    await t.tapAt(chart.centerLeft + Offset(chart.width / 14, 0));
    await t.pumpAndSettle();
    expect(find.text('100%'), findsOneWidget);
    await t.tap(find.text('查看全部'));
    await t.pumpAndSettle();
    expect(find.text('50%'), findsOneWidget);
    await t.tap(find.byIcon(Icons.sync_rounded));
    await t.pumpAndSettle();
    expect(d.calls.last.$1, 'syncPosture');
    expect(d.calls.last.$2, {'since': start});
    await t.tap(find.text('今日'));
    await t.pumpAndSettle();
    expect(find.text('0%'), findsOneWidget);
    expect(d.historyRequests, hasLength(1));
  });

  testWidgets(
    'control and detail share local history and prefer live updates',
    (t) async {
      t.view.physicalSize = const Size(408, 900);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      const address = 'AA:BB:CC:DD:EE:01';
      final d = _connectedPosture(address)..addDevice(address, 'Enco X3');
      final now = DateTime.now();
      final midnight =
          DateTime(now.year, now.month, now.day).millisecondsSinceEpoch ~/ 1000;
      d.history = PostureHistory(
        buckets: [
          PostureBucket(
            utc: midnight,
            normal: 0,
            mild: 60,
            bad: 60,
            unknown: 0,
          ),
        ],
      );
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      await t.tap(find.text('控制'));
      await t.pumpAndSettle();
      await t.scrollUntilVisible(
        find.text('颈椎健康'),
        200,
        scrollable: find
            .byWidgetPredicate(
              (w) => w is Scrollable && w.axisDirection == AxisDirection.down,
            )
            .first,
      );
      await t.pumpAndSettle();
      expect(find.text('今日低头 100%'), findsOneWidget);
      d.device['posture']['buckets'] = [
        {'utc': midnight, 'normal': 90, 'bad': 30},
      ];
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('今日低头 25%'), findsOneWidget);
      await scrollAndTap(t, find.text('颈椎健康'));
      await t.pumpAndSettle();
      expect(find.text('25%'), findsOneWidget);
      expect(d.historyRequests, hasLength(1));
    },
  );

  testWidgets(
    'offline posture opens both history levels without dispatching commands',
    (t) async {
      t.view.physicalSize = const Size(390, 1100);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      const address = 'AA:BB:CC:DD:EE:01';
      final d = _connectedPosture(address)
        ..addDevice(address, 'Enco X3')
        ..phase = 'idle'
        ..activeAddress = null;
      d.selectedSavedDevice!['controlKeys'] = [
        'posture',
        'postureDetect',
        'postureCalibrate',
        'postureMonitor',
      ];
      final now = DateTime.now();
      d.history = PostureHistory(
        buckets: [
          PostureBucket(
            utc: now.millisecondsSinceEpoch ~/ 1000,
            normal: 60,
            mild: 30,
            bad: 10,
            unknown: 0,
          ),
        ],
        mobility: [
          MobilityRecord(time: now.millisecondsSinceEpoch, forward: 53),
          MobilityRecord(
            time: now.subtract(const Duration(days: 1)).millisecondsSinceEpoch,
            forward: 37,
          ),
        ],
      );
      await _openPosture(t, d);
      d.calls.clear();
      expect(find.text('40%'), findsOneWidget);
      await t.tap(find.byIcon(Icons.sync_rounded), warnIfMissed: false);
      await t.tap(find.text('完整评估'), warnIfMissed: false);
      await t.tap(find.text('姿态校准'), warnIfMissed: false);
      await t.pumpAndSettle();
      expect(d.calls, isEmpty);
      await t.tap(find.text('近 7 天'));
      await t.pumpAndSettle();
      expect(find.text('40%'), findsOneWidget);
      await scrollAndTap(t, find.text('活动度记录'));
      expect(find.text('53.0°'), findsOneWidget);
      await scrollAndTap(t, find.text('1/6 个方向'));
      expect(find.text('活动度详情'), findsOneWidget);
      expect(find.text('37.0°'), findsOneWidget);
      d.session++;
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('37.0°'), findsOneWidget);
      expect(d.calls, isEmpty);
      expect(d.historyRequests.toSet(), {address});
      await d.selectDevice('AA:BB:CC:DD:EE:02');
      await t.pumpAndSettle();
      expect(find.text('活动度详情', skipOffstage: false), findsNothing);
      expect(find.text('活动度记录', skipOffstage: false), findsNothing);
      expect(find.byType(PosturePage, skipOffstage: false), findsNothing);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets('leaving an empty offline history cannot stop a new session', (
    t,
  ) async {
    const address = 'AA:BB:CC:DD:EE:01';
    final d = _connectedPosture(address)
      ..addDevice(address, 'Enco X3')
      ..phase = 'idle'
      ..activeAddress = null;
    await _openPosture(t, d);
    expect(find.text('连接耳机后可同步记录。'), findsOneWidget);
    d.calls.clear();
    d.phase = 'connected';
    d.activeAddress = address;
    d.session++;
    d.controls['postureDetect']['value'] = 2;
    d.device['posture']['activeStep'] = 2;
    d.device['controlsReady'] = false;
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('停止检测'), findsNothing);
    expect(find.text('完整评估'), findsOneWidget);
    await t.tap(find.byIcon(Icons.sync_rounded), warnIfMissed: false);
    await t.tap(find.text('完整评估'), warnIfMissed: false);
    await t.pumpAndSettle();
    expect(d.calls, isEmpty);
    d.device['controlsReady'] = true;
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('停止检测'), findsOneWidget);
    await t.binding.handlePopRoute();
    await t.pumpAndSettle();
    expect(d.calls.where((call) => call.$1 == 'change'), isEmpty);
  });

  testWidgets('retry restores local history after the initial read fails', (
    t,
  ) async {
    final d = _connectedPosture('AA:BB:CC:DD:EE:01')..failRead = true;
    await _openPosture(t, d);
    expect(find.text('重新读取本地记录'), findsOneWidget);
    d.failRead = false;
    d.history = PostureHistory(
      buckets: [
        PostureBucket(
          utc: DateTime.now().millisecondsSinceEpoch ~/ 1000,
          normal: 60,
          mild: 30,
          bad: 10,
          unknown: 0,
        ),
      ],
    );
    await t.tap(find.text('重新读取本地记录'));
    await t.pumpAndSettle();
    expect(find.text('重新读取本地记录'), findsNothing);
    expect(find.text('40%'), findsOneWidget);
    expect(d.historyRequests, hasLength(2));
  });

  testWidgets('only valid active readings contribute to the saved peak', (
    t,
  ) async {
    final d = _connectedPosture('AA:BB:CC:DD:EE:01');
    await _openPosture(t, d);
    await scrollAndTap(t, find.text('单项检测'));
    await scrollAndTap(t, find.text('开始检测前屈'));
    await t.tap(find.byKey(const ValueKey('taskAction')));
    void report(
      double angle, {
      int step = 2,
      int code = 0,
      bool active = true,
    }) {
      d.device['controls']['postureDetect']['value'] = active ? 2 : 0;
      d.device['posture']['activeStep'] = active ? 2 : null;
      d.device['posture']['liveRange'] = {
        'step': step,
        'code': code,
        'angle': angle,
      };
      d.emit();
    }

    report(-32.5);
    report(24);
    report(44, step: 1);
    report(55, code: 4);
    await t.pump();
    expect(find.textContaining('方向不对'), findsWidgets);
    report(20);
    await t.pump();
    expect(find.textContaining('方向不对'), findsNothing);
    report(double.nan);
    report(181);
    report(65, active: false);
    await t.pumpAndSettle();
    await t.binding.handlePopRoute();
    await t.pumpAndSettle();
    expect(find.text('32.5°'), findsOneWidget);
    await scrollAndTap(t, find.text('保存记录'));
    await t.pumpAndSettle();
    expect(d.savedMobility.single.$2.forward, 32.5);
    expect(d.savedMobility.single.$2.backward, isNull);
    expect(find.text('保存记录'), findsNothing);
    expect(find.text('32.5°'), findsNothing);
  });

  testWidgets(
    'all six motion windows match the direction and keep real peaks',
    (t) async {
      t.view.physicalSize = const Size(390, 850);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      final d = _connectedPosture('AA:BB:CC:DD:EE:01');
      await _openPosture(t, d);
      await scrollAndTap(t, find.text('单项检测'));
      for (final direction in mobilityDirections) {
        await scrollAndTap(t, find.text(direction.label));
        d.calls.clear();
        await scrollAndTap(t, find.text('开始检测${direction.label}'));
        final window = find.byKey(const ValueKey('taskWindow'));
        final painter = find.descendant(
          of: window,
          matching: find.byWidgetPredicate(
            (w) => w is CustomPaint && w.painter is TaskIllustration,
          ),
        );
        expect(
          (t.widget<CustomPaint>(painter).painter as TaskIllustration).step,
          direction.step,
        );
        expect(d.calls, isEmpty);
        final action = find.byKey(const ValueKey('taskAction'));
        await t.tap(action);
        expect(d.calls.single.$2, {
          'key': 'postureDetect',
          'value': direction.step,
        });
        d.controls['postureDetect']['value'] = direction.step;
        d.device['posture']['activeStep'] = direction.step;
        for (final angle in [31.5, 20.0]) {
          d.device['posture']['liveRange'] = {
            'step': direction.step,
            'code': 0,
            'angle': angle,
          };
          d.emit();
          await t.pump();
        }
        expect(
          find.descendant(of: window, matching: find.text('31.5°')),
          findsOneWidget,
        );
        expect(
          find.descendant(of: window, matching: find.text('20.0°')),
          findsOneWidget,
        );
        await t.tap(action);
        expect(d.calls.last.$2, {'key': 'postureDetect', 'value': 0});
        d.controls['postureDetect']['value'] = 0;
        d.device['posture']['activeStep'] = null;
        d.device['result'] = 'accepted';
        d.emit();
        await t.pumpAndSettle();
        await t.tap(find.byKey(const ValueKey('taskClose')));
        await t.pumpAndSettle();
        expect(d.calls, hasLength(2));
      }
      await scrollAndTap(t, find.text('保存记录'));
      for (final direction in mobilityDirections) {
        expect(d.savedMobility.single.$2.angleForStep(direction.step), 31.5);
      }
    },
  );

  testWidgets('recalibration keeps stop and completion feedback in view', (
    t,
  ) async {
    final d = _connectedPosture('AA:BB:CC:DD:EE:01');
    d.device['controls']['postureCalibrate'] = {
      'value': 0,
      'options': [0, 1],
    };
    await _openPosture(t, d);
    await scrollAndTap(t, find.text('重新校准'));
    expect(find.text('颈椎水平校准'), findsOneWidget);
    expect(d.calls.where((c) => c.$1 == 'change'), isEmpty);
    await t.tap(find.byKey(const ValueKey('taskAction')));
    await t.pump();
    expect(find.text('3 秒后开始校准'), findsOneWidget);
    await t.pump(const Duration(milliseconds: 2999));
    expect(d.calls.where((c) => c.$1 == 'change'), isEmpty);
    await t.pump(const Duration(milliseconds: 1));
    expect(d.calls.last.$2, {'key': 'postureCalibrate', 'value': 1});
    d.device['posture']['calibrating'] = true;
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('停止校准').hitTestable(), findsOneWidget);
    d.device['posture']['calibrating'] = false;
    d.device['posture']['calibrationCode'] = 0;
    d.device['result'] = 'postureCalibrated';
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('校准完成'), findsOneWidget);
    await t.tap(find.byKey(const ValueKey('taskClose')));
    await t.pumpAndSettle();
    expect(d.calls.where((c) => c.$1 == 'change'), hasLength(1));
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
      expect(find.text('平视前方，保持水平'), findsOneWidget);
      await t.tap(find.byKey(const ValueKey('taskAction')));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'change');
      expect(d.calls.last.$2, {'key': 'postureCalibrate', 'value': 1});
      d.device['posture']['calibrated'] = true;
      d.device['posture']['calibrationCode'] = 0;
      d.device['result'] = 'postureCalibrated';
      d.emit();
      await t.pumpAndSettle();
      await t.tap(find.byKey(const ValueKey('taskClose')));
      await t.pumpAndSettle();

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
        await scrollAndTap(t, find.text('单项检测'));
        d.calls.clear();
        await scrollAndTap(t, find.text('开始检测前屈'));
        expect(d.calls, isEmpty);
        await t.tap(find.byKey(const ValueKey('taskAction')));
        await t.pump();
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
        // The underlying device page keeps its busy indicator animating.
        await t.pump();
        await t.pump(const Duration(milliseconds: 550));
        expect(find.byKey(const ValueKey('taskWindow')), findsNothing);
        await t.binding.handlePopRoute();
        await t.pump();
        await t.pump(const Duration(milliseconds: 550));
        await t.pump();
        await t.binding.handlePopRoute();
        await t.pump();
        await t.pump(const Duration(milliseconds: 550));
        await t.pump();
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
