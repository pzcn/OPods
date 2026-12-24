import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/endurance.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/endurance.dart';

class _Source extends Devices {
  _Source() {
    device = {'verified': true, 'ready': true};
  }

  final samples = <PowerSample>[];
  int reads = 0;

  @override
  bool get hasCurrentDevice => activeAddress != null;
  @override
  String? get enduranceAddress => activeAddress;
  @override
  int get powerRevision => samples.length;
  @override
  EnduranceEstimate? get endurance => isCurrentDeviceOnline
      ? EnduranceEstimate.fromJson({
          'minutes': [100, 125],
          'active': [true, true],
          'rates': [20, 18],
          'errors': [null, null],
          'steps': [5, 5],
          'samples': [2, 3],
        })
      : null;

  @override
  Future<List<PowerSample>> powerHistory(String address) async {
    reads++;
    return List.of(samples);
  }

  void update() => notifyListeners();
}

PowerSample _reading(
  int ago,
  int level, {
  int session = 2,
  String mode = 'normal',
}) {
  const minute = Duration.millisecondsPerMinute;
  return PowerSample.fromJson({
    'time': DateTime.now().millisecondsSinceEpoch - ago * minute,
    'elapsed': (1000 - ago) * minute,
    'session': session,
    'mode': mode,
    'levels': [level, level - 5, 72],
    'charging': [false, false, true],
    'fresh': List.filled(3, mode != 'end'),
    'active': [true, true],
  });
}

Future<void> _open(WidgetTester t, _Source d, {bool disconnect = false}) async {
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  if (disconnect) {
    d
      ..phase = 'idle'
      ..update();
    await t.pumpAndSettle();
  }
  final link = find.textContaining('电量与续航');
  expect(link, findsNothing);
  await t.tap(find.text('控制'));
  await t.pumpAndSettle();
  expect(link, findsOneWidget);
  expect(find.textContaining('（实验性）'), findsOneWidget);
  if (d.endurance != null) {
    expect(find.text(d.endurance!.label), findsOneWidget);
    expect(
      t.getTopLeft(link).dy,
      greaterThan(t.getBottomLeft(find.text(d.displayModel)).dy),
    );
  }
  await t.ensureVisible(link);
  await t.pumpAndSettle();
  await t.tap(link);
  await t.pumpAndSettle();
  expect(find.byType(EndurancePage), findsOneWidget);
}

void main() {
  testWidgets(
    'chart selects real readings and excludes long gaps and other sessions',
    (t) async {
      t.view.physicalSize = const Size(440, 1000);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      final d = _Source()
        ..activeAddress = 'a'
        ..phase = 'connected'
        ..session = 2;
      d.samples.addAll([
        _reading(55, 85, session: 1),
        _reading(50, 80, session: 1, mode: 'end'),
        _reading(45, 75),
        _reading(15, 70),
        _reading(5, 65, mode: 'idle'),
        _reading(0, 64, mode: 'idle'),
      ]);
      await _open(t, d);
      expect(find.text('电量与续航'), findsOneWidget);
      expect(find.text('双耳预计可播放（实验性）'), findsOneWidget);
      expect(find.text('1 小时 40 分钟'), findsOneWidget);
      expect(find.text('虚线为预估'), findsOneWidget);
      expect(find.text('10 分钟'), findsOneWidget);
      expect(find.text('5 分钟'), findsOneWidget);
      expect(find.text('左耳 64%'), findsOneWidget);
      await t.tap(find.text('充电盒'));
      await t.pumpAndSettle();
      expect(find.text('充电盒 72%'), findsOneWidget);
      final chart = find.byKey(const ValueKey('powerPlot'));
      await t.tapAt(t.getTopLeft(chart) + const Offset(1, 40));
      await t.pumpAndSettle();
      expect(find.text('左耳 75%'), findsOneWidget);
      final drag = await t.startGesture(
        t.getTopLeft(chart) + const Offset(1, 40),
      );
      await drag.moveBy(const Offset(35, 0));
      await drag.moveTo(t.getTopRight(chart) + const Offset(-10, 40));
      await t.pump();
      expect(find.text('左耳 64%'), findsOneWidget);
      await drag.up();
      await t.tap(find.text('24 小时'));
      await t.pumpAndSettle();
      expect(find.text('虚线为预估'), findsNothing);
      expect(find.textContaining('阴影表示连接断开'), findsOneWidget);
      expect(find.text('15 分钟'), findsOneWidget);
      await t.tap(find.text('7 天'));
      await t.pumpAndSettle();
      expect(find.text('15 分钟'), findsOneWidget);
      expect(d.reads, 1);
      d
        ..activeAddress = 'b'
        ..update();
      await t.pumpAndSettle();
      expect(find.byType(EndurancePage), findsNothing);
    },
  );

  testWidgets('offline chart shows latest session and handles large text', (
    t,
  ) async {
    t.view.physicalSize = const Size(320, 720);
    t.view.devicePixelRatio = 1;
    t.platformDispatcher.textScaleFactorTestValue = 1.4;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
    final d = _Source()
      ..activeAddress = 'a'
      ..phase = 'connected';
    await _open(t, d, disconnect: true);
    expect(find.text('耳机未连接'), findsNothing);
    expect(find.text('最近一次'), findsOneWidget);
    expect(find.text('连接耳机后开始记录电量'), findsOneWidget);
    d.samples.addAll([
      _reading(20, 50, session: 1),
      _reading(15, 40),
      _reading(5, 40, mode: 'end'),
      _reading(1, 36, session: 3, mode: 'end'),
    ]);
    d.update();
    await t.pumpAndSettle();
    expect(find.text('左耳 40%'), findsOneWidget);
    expect(find.text('虚线为预估'), findsNothing);
    expect(d.reads, 2);
    final nav = Navigator.of(t.element(find.byType(EndurancePage)));
    nav.push(
      MaterialPageRoute<void>(
        builder: (_) => const Scaffold(body: Text('Device picker')),
      ),
    );
    await t.pumpAndSettle();
    d
      ..activeAddress = 'b'
      ..update();
    await t.pumpAndSettle();
    expect(find.text('Device picker'), findsOneWidget);
    expect(find.byType(EndurancePage, skipOffstage: false), findsNothing);
    expect(t.takeException(), isNull);
  });

  testWidgets('tapping either dashboard earbud battery ring opens battery page', (
    t,
  ) async {
    t.view.physicalSize = const Size(390, 844);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    final d = _Source()
      ..activeAddress = 'a'
      ..phase = 'connected'
      ..session = 2;
    d.device['parts'] = [
      {'percent': 82, 'wear': 2, 'charging': false},
      {'percent': 76, 'wear': 2, 'charging': false},
      {'percent': 60, 'charging': true},
    ];
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();

    await t.tap(find.text('L'));
    await t.pumpAndSettle();
    expect(find.byType(EndurancePage), findsOneWidget);

    Navigator.of(t.element(find.byType(EndurancePage))).pop();
    await t.pumpAndSettle();
    expect(find.byType(EndurancePage), findsNothing);

    await t.tap(find.text('R'));
    await t.pumpAndSettle();
    expect(find.byType(EndurancePage), findsOneWidget);
  });
}
