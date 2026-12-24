import 'dart:convert';

import 'package:flutter/services.dart' show PlatformException;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;
import 'package:opods/device.dart';
import 'package:opods/listening_health.dart';
import 'package:opods/ui/listening_health.dart';
import 'package:opods/ui/kit/adapters/prism/prism_strings.dart';

class _ListeningHarness extends Devices {
  void seedPreview() {
    phase = 'preview';
    session = 1;
    env = {'api': 36, 'allowed': true, 'enabled': true};
    device = {'model': 'OPPO Enco X3', 'verified': true, 'ready': true};
  }

  void seedConnected(String address) {
    phase = 'connected';
    session = 2;
    activeAddress = address;
    env = {'api': 36, 'allowed': true, 'enabled': true};
    device = {'model': 'OPPO Enco X3', 'verified': true, 'ready': true};
  }

  void changeDevice(String address) {
    activeAddress = address;
    notifyListeners();
  }
}

Widget _wrap(Widget child) => MaterialApp(
  localizationsDelegates: const [
    ...GlobalMaterialLocalizations.delegates,
    PrismStringsDelegate(),
  ],
  builder: (context, inner) {
    final mq = MediaQuery.of(context);
    final prismScheme = p.ColorScheme.fromSeed(
      seedColor: const Color(0xFF006D61),
      brightness: Brightness.light,
    );
    return p.Theme(
      data: p.ThemeData(
        colorScheme: prismScheme,
        scaffoldBackgroundColor: const Color(0xfff5f8f9),
      ),
      child: p.ViewScope(
        size: mq.size,
        isMobile: true,
        child: Builder(
          builder: (ctx) =>
              p.MeasureScope(measure: p.Measure.of(ctx, 1.0), child: inner!),
        ),
      ),
    );
  },
  home: child,
);

void main() {
  test(
    'listening math computes volume zones, intervals, and high-volume share',
    () {
      expect(zoneForVolumePct(45), ListeningZone.low);
      expect(zoneForVolumePct(65), ListeningZone.moderate);
      expect(zoneForVolumePct(85), ListeningZone.loud);
      expect(zoneForVolumePct(65, active: false), ListeningZone.idle);

      final now = DateTime(2026, 12, 24, 15, 30);
      final b1 = ListeningBucket(
        utc: DateTime(2026, 12, 24, 10).millisecondsSinceEpoch ~/ 1000,
        lowSecs: 1800,
        moderateSecs: 0,
        loudSecs: 0,
        peakPct: 55,
        sumPctSecs: 1800 * 50,
      );
      final b2 = ListeningBucket(
        utc: DateTime(2026, 12, 24, 14).millisecondsSinceEpoch ~/ 1000,
        lowSecs: 0,
        moderateSecs: 600,
        loudSecs: 600,
        peakPct: 90,
        sumPctSecs: 1200 * 80,
      );

      final summary = ListeningSummary.fromBuckets([b1, b2]);
      expect(summary.totalSecs, 3000);
      expect(summary.avgPct, 62);
      expect(summary.peakPct, 90);
      expect(summary.loudRatio, 0.2);

      final hourly = listeningIntervals([b1, b2], now, weekly: false);
      expect(hourly.length, 24);
      expect(hourly[10].totalSecs, 1800);
      expect(hourly[14].totalSecs, 1200);

      final weekly = listeningIntervals([b1, b2], now, weekly: true);
      expect(weekly.length, 7);
      expect(weekly[6].totalSecs, 3000);

      final preview = previewListeningHistory(now);
      expect(preview.buckets, isNotEmpty);
    },
  );

  testWidgets(
    'ListeningHealthPage renders live gauge, 24h/7d switch, and high-volume share',
    (tester) async {
      final d = _ListeningHarness()..seedPreview();
      addTearDown(d.dispose);

      await tester.pumpWidget(_wrap(ListeningHealthPage(d: d)));
      await tester.pump(const Duration(milliseconds: 250));

      expect(find.text('听音健康'), findsOneWidget);
      expect(find.text('实时音量'), findsOneWidget);
      expect(find.text('今日'), findsOneWidget);
      expect(find.text('近 7 天'), findsOneWidget);

      await tester.tap(find.text('近 7 天'));
      await tester.pump(const Duration(milliseconds: 250));

      await tester.scrollUntilVisible(find.text('近 7 天高音量时长占比'), 200);
      expect(find.text('近 7 天高音量时长占比'), findsOneWidget);
      expect(find.text('平均音量'), findsOneWidget);
      expect(find.text('峰值音量'), findsOneWidget);
    },
  );

  testWidgets('failed history can retry and yesterday never counts as today', (
    tester,
  ) async {
    final now = DateTime.now();
    final yesterday = DateTime(now.year, now.month, now.day - 1, 12);
    var reads = 0;
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
      if (++reads == 1) throw PlatformException(code: 'history');
      return jsonEncode({
        'buckets': [
          {
            'utc': yesterday.millisecondsSinceEpoch ~/ 1000,
            'loud': 1800,
            'peakPct': 85,
            'sumPctSecs': 1800 * 85,
          },
        ],
      });
    });
    addTearDown(
      () => messenger.setMockMethodCallHandler(Devices.endpoint, null),
    );
    final d = _ListeningHarness()..seedConnected('AA');
    addTearDown(d.dispose);
    await tester.pumpWidget(_wrap(ListeningHealthPage(d: d)));
    await tester.pumpAndSettle();
    expect(find.text('无法读取听音健康记录'), findsOneWidget);
    await tester.tap(find.text('重试'));
    await tester.pumpAndSettle();
    await tester.scrollUntilVisible(find.text('今日累计'), 150);
    expect(find.text('0 分钟'), findsOneWidget);
    expect(find.text('85%'), findsNothing);
    expect(find.text('100%'), findsOneWidget);
    expect(reads, 2);
  });

  testWidgets('a pending clear cannot delete history after switching devices', (
    tester,
  ) async {
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    var cleared = false;
    messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
      if (call.method == 'listeningClear') {
        cleared = true;
        return true;
      }
      return '{"buckets":[]}';
    });
    addTearDown(
      () => messenger.setMockMethodCallHandler(Devices.endpoint, null),
    );
    final d = _ListeningHarness()..seedConnected('AA');
    addTearDown(d.dispose);
    await tester.pumpWidget(_wrap(ListeningHealthPage(d: d)));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('清除记录'));
    await tester.pumpAndSettle();
    d.changeDevice('BB');
    await tester.pump();
    await tester.tap(find.text('清除'));
    await tester.pumpAndSettle();
    expect(cleared, isFalse);
    expect(find.text('耳机已切换，请返回后重新打开'), findsOneWidget);
  });

  testWidgets('ListeningHealthPage loads device history and supports clear', (
    tester,
  ) async {
    final now = DateTime.now();
    final hourUtc =
        DateTime(
          now.year,
          now.month,
          now.day,
          now.hour,
        ).millisecondsSinceEpoch ~/
        1000;
    var cleared = false;

    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(Devices.endpoint, (call) async {
          if (call.method == 'listeningHistory') {
            return jsonEncode({
              'buckets': cleared
                  ? <Map<String, dynamic>>[]
                  : [
                      {
                        'utc': hourUtc,
                        'safe': 1200,
                        'moderate': 600,
                        'loud': 0,
                        'peakPct': 72,
                        'sumPctSecs': 1800 * 58,
                      },
                    ],
            });
          }
          if (call.method == 'listeningClear') {
            cleared = true;
            return true;
          }
          return null;
        });
    addTearDown(() {
      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(Devices.endpoint, null);
    });

    final d = _ListeningHarness()..seedConnected('AA:BB:CC:DD:EE:FF');
    addTearDown(d.dispose);

    await tester.pumpWidget(_wrap(ListeningHealthPage(d: d)));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 300));

    expect(find.text('累计聆听 30 分钟'), findsOneWidget);

    // Clear history via top action button + confirm dialog.
    await tester.tap(find.byTooltip('清除记录'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 250));
    expect(find.text('清除听音健康记录？'), findsOneWidget);

    await tester.tap(find.text('清除'));
    await tester.pump();
    await tester.pump(const Duration(milliseconds: 300));

    expect(cleared, isTrue);
    expect(find.text('这段时间暂无听音记录'), findsOneWidget);
  });
}
