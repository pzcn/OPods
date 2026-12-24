import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;
import 'package:opods/device.dart';
import 'package:opods/golden.dart';
import 'package:opods/ui/golden_sound.dart';
import 'package:opods/ui/kit/adapters/prism/prism_strings.dart';

class _GoldenHarness extends Devices {
  final calls = <(String, Data)>[];

  void seedX3({bool withActiveProfile = false, bool canScan = true}) {
    phase = 'preview';
    session = 1;
    env = {'api': 36, 'allowed': true, 'enabled': true};
    device = {
      'model': 'OPPO Enco X3',
      'product': '067410',
      'firmware': '143.143.039',
      'verified': true,
      'ready': true,
      'controlsReady': true,
      'parts': [
        {'percent': 86, 'wear': 7},
        {'percent': 84, 'wear': 7},
        {'percent': 90},
      ],
      'controls': <String, dynamic>{
        'golden': {
          'value': withActiveProfile ? 1 : 0,
          'options': [0, 1],
        },
      },
      'golden': <String, dynamic>{
        'canTest': true,
        'canScan': canScan,
        'scanning': false,
        'testing': false,
        'scanSeq': 0,
        'recordId': withActiveProfile ? 1001 : null,
        'recordName': withActiveProfile ? 'Studio' : '',
        'earScan': withActiveProfile ? ('ab' * 168) : '',
      },
      if (withActiveProfile)
        'hearing': [
          [-35, -30, -25, -19, -11, -5],
          [-41, -35, -25, -19, -11, -5],
        ],
    };
  }

  void completeEarScan({int scanId = 42, String? hex}) {
    final g = Map<String, dynamic>.from(device['golden'] as Map);
    g['scanning'] = false;
    g['scanSeq'] = (g['scanSeq'] as int? ?? 0) + 1;
    g['scanId'] = scanId;
    g['earScan'] = hex ?? ('cd' * 168);
    device = {...device, 'golden': g, 'result': 'goldenScanDone'};
    notifyListeners();
  }

  @override
  Future<void> request(String op, [Data args = const {}]) async {
    calls.add((op, Map<String, dynamic>.from(args)));
    if (op == 'goldenScan' && args['start'] == true) {
      final g = Map<String, dynamic>.from(device['golden'] as Map);
      g['scanning'] = true;
      device = {...device, 'golden': g};
      notifyListeners();
    } else if (op == 'goldenTest') {
      final g = Map<String, dynamic>.from(device['golden'] as Map);
      g['testing'] = args['start'] == true;
      device = {...device, 'golden': g};
      notifyListeners();
    } else if (op == 'goldenApply') {
      final g = Map<String, dynamic>.from(device['golden'] as Map);
      g['recordId'] = args['profileId'];
      g['recordName'] = args['name'];
      g['earScan'] = args['earScan'] ?? '';
      final controls = Map<String, dynamic>.from(device['controls'] as Map);
      controls['golden'] = {
        'value': 1,
        'options': [0, 1],
      };
      device = {
        ...device,
        'golden': g,
        'hearing': args['gains'],
        'controls': controls,
        'result': 'goldenApplied',
      };
      notifyListeners();
    } else if (op == 'goldenClear') {
      final g = Map<String, dynamic>.from(device['golden'] as Map);
      g['recordId'] = null;
      g['recordName'] = '';
      g['earScan'] = '';
      final controls = Map<String, dynamic>.from(device['controls'] as Map);
      controls['golden'] = {
        'value': 0,
        'options': [0, 1],
      };
      device = {
        ...device,
        'golden': g,
        'hearing': null,
        'controls': controls,
        'result': 'accepted',
      };
      notifyListeners();
    }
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

Future<void> _pumpFrames(WidgetTester tester, [int ms = 450]) async {
  await tester.pump();
  await tester.pump(Duration(milliseconds: ms));
}

void _installMockGoldenStore() {
  final store = <String, List<Map<String, dynamic>>>{};
  TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
      .setMockMethodCallHandler(Devices.endpoint, (call) async {
        final args = call.arguments is String
            ? jsonDecode(call.arguments as String) as Map<String, dynamic>
            : const <String, dynamic>{};
        final key = (args['deviceKey'] as String? ?? 'PREVIEW').toUpperCase();
        final list = store.putIfAbsent(key, () => []);
        switch (call.method) {
          case 'goldenProfiles':
            return jsonEncode(list);
          case 'goldenProfileSave':
            final id = args['profileId'] as int;
            list.removeWhere((p) => p['id'] == id);
            list.insert(0, {
              'id': id,
              'name': args['name'],
              'createdAt': args['createdAt'],
              'gains': args['gains'],
              'earScan': args['earScan'] ?? '',
            });
            return jsonEncode(list);
          case 'goldenProfileRename':
            final id = args['profileId'] as int;
            for (final item in list) {
              if (item['id'] == id) item['name'] = args['name'];
            }
            return jsonEncode(list);
          case 'goldenProfileDelete':
            final id = args['profileId'] as int;
            list.removeWhere((p) => p['id'] == id);
            return jsonEncode(list);
          default:
            return null;
        }
      });
  addTearDown(() {
    TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
        .setMockMethodCallHandler(Devices.endpoint, null);
  });
}

void main() {
  test(
    'golden math helpers snap stops, sanitize UTF-8 names, and scale radar',
    () {
      expect(snapGoldenGain(-120), -55);
      expect(snapGoldenGain(-30), -35);
      expect(snapGoldenGain(-19), -19);
      expect(snapGoldenGain(17), 17);
      expect(sanitizeGoldenProfileName('  My\nCurve\t1  '), 'MyCurve1');
      expect(
        sanitizeGoldenProfileName('非常非常长的黄金听感自定义档案名称测试').length,
        lessThanOrEqualTo(10),
      );

      final compact = goldenRadarRadii([
        [-6, 0, 6, 3, -3, 0],
        [6, 3, 0, -3, -6, 0],
      ]);
      expect(compact[0][0], closeTo(0.22, 0.01));
      expect(compact[0][2], closeTo(0.96, 0.01));

      final real = goldenRadarRadii([
        [-55, -35, -19, -5, 7, 17],
        [-49, -25, -11, 3, 13, 17],
      ]);
      expect(real[0][0], closeTo(0.22, 0.01));
      expect(real[0][5], closeTo(0.96, 0.01));
    },
  );

  testWidgets(
    'GoldenSoundPage displays hero empty state and active radar + clear',
    (tester) async {
      final d = _GoldenHarness()..seedX3(withActiveProfile: false);
      addTearDown(d.dispose);
      _installMockGoldenStore();

      await tester.pumpWidget(_wrap(GoldenSoundPage(d: d)));
      await tester.pump(const Duration(milliseconds: 100));

      expect(find.text('为你量身定制专属听感'), findsOneWidget);
      expect(find.text('开始黄金听感测试'), findsOneWidget);

      // Load active profile on device -> radar chart & profile row appear.
      d.seedX3(withActiveProfile: true);
      d.notifyListeners();
      await tester.pump(const Duration(milliseconds: 250));

      expect(find.byType(GoldenRadarChart), findsOneWidget);
      expect(find.text('生效中 · Studio'), findsOneWidget);
      expect(find.text('双耳对比'), findsOneWidget);

      // Switch radar channel pill to Left.
      await tester.tap(find.text('左耳'));
      await tester.pump(const Duration(milliseconds: 100));

      // Clear active earbud profile via confirmation dialog.
      final clearFinder = find.text('清除耳机内听感数据');
      await tester.scrollUntilVisible(clearFinder, 200);
      await tester.tap(clearFinder);
      await tester.pump(const Duration(milliseconds: 200));
      expect(find.text('清除耳机内听感数据？'), findsOneWidget);
      await tester.tap(find.text('清除'));
      await tester.pump(const Duration(milliseconds: 200));

      expect(d.calls.any((c) => c.$1 == 'goldenClear'), isTrue);
      expect(d.hearingGains, isNull);
    },
  );

  testWidgets(
    'GoldenTestPage runs full ear-scan + 12-band tone + save/apply flow',
    (tester) async {
      final d = _GoldenHarness()
        ..seedX3(withActiveProfile: false, canScan: true);
      addTearDown(d.dispose);
      _installMockGoldenStore();

      await tester.pumpWidget(_wrap(GoldenSoundPage(d: d)));
      await tester.pump(const Duration(milliseconds: 100));

      // Launch wizard from GoldenSoundPage.
      await tester.tap(find.text('开始黄金听感测试'));
      await _pumpFrames(tester);

      expect(find.text('左耳已佩戴'), findsOneWidget);
      expect(find.text('右耳已佩戴'), findsOneWidget);

      // Start test -> enters ear-canal scan stage and sends goldenScan(start: true).
      await tester.ensureVisible(find.text('开始测试'));
      await tester.tap(find.text('开始测试'));
      await _pumpFrames(tester, 250);
      expect(find.text('正在扫描耳道声学结构…'), findsOneWidget);
      expect(
        d.calls.any((c) => c.$1 == 'goldenScan' && c.$2['start'] == true),
        isTrue,
      );

      // Simulate 0x0E ear-canal scan push completing -> auto-advances to 12-band test.
      final scanId =
          d.calls.lastWhere((c) => c.$1 == 'goldenScan').$2['scanId'] as int;
      d.completeEarScan(scanId: scanId - 1);
      await _pumpFrames(tester);
      expect(d.calls.any((c) => c.$1 == 'goldenTest'), isFalse);
      d.completeEarScan(scanId: scanId);
      await _pumpFrames(tester);

      expect(find.text('左耳 · 1/6'), findsOneWidget);
      expect(find.text('250 Hz'), findsOneWidget);
      expect(
        d.calls.any((c) => c.$1 == 'goldenTest' && c.$2['start'] == true),
        isTrue,
      );
      expect(
        d.calls.any(
          (c) =>
              c.$1 == 'goldenTone' &&
              c.$2['side'] == 1 &&
              c.$2['band'] == 1 &&
              c.$2['gain'] == -30,
        ),
        isTrue,
      );

      // Drag slider to max (+17 dB) -> loudness caution banner appears.
      final slider = find.byKey(const ValueKey('golden.tone.slider'));
      await tester.ensureVisible(slider);
      await tester.drag(slider, const Offset(300, 0));
      await tester.pump(const Duration(milliseconds: 300));
      expect(find.text('当前提示音音量较高，请注意保护听力'), findsOneWidget);

      // Toggle mute -> sends goldenStopTone.
      await tester.tap(find.text('暂停提示音'));
      await tester.pump(const Duration(milliseconds: 100));
      expect(d.calls.any((c) => c.$1 == 'goldenStopTone'), isTrue);

      // Advance through all 12 bands to reach result radar stage.
      final nextBtn = find.byKey(const ValueKey('golden.tone.next'));
      for (var i = 0; i < 12; i++) {
        await tester.ensureVisible(nextBtn);
        await tester.tap(nextBtn);
        await _pumpFrames(tester, 120);
      }
      await _pumpFrames(tester);

      expect(find.text('测试完成'), findsOneWidget);
      expect(find.text('已融合耳道声学扫描数据'), findsOneWidget);
      expect(find.byType(GoldenRadarChart), findsOneWidget);

      // Rename & apply profile -> sends goldenApply with earScan and pops back.
      final nameField = find.byKey(const ValueKey('golden.result.name'));
      await tester.drag(find.byType(Scrollable).last, const Offset(0, -320));
      await tester.pump();
      await tester.enterText(nameField, 'HiFi Night');
      final applyBtn = find.byKey(const ValueKey('golden.result.apply'));
      await tester.ensureVisible(applyBtn);
      await tester.tap(applyBtn);
      await _pumpFrames(tester, 500);
      await _pumpFrames(tester, 500);

      final applyCall = d.calls.lastWhere((c) => c.$1 == 'goldenApply');
      expect(applyCall.$2['name'], 'HiFi Night');
      expect((applyCall.$2['earScan'] as String).length, 336);
      expect((applyCall.$2['gains'] as List).length, 2);

      // Back on GoldenSoundPage with newly saved profile listed!
      expect(find.byType(GoldenTestPage), findsNothing);
      await tester.drag(find.byType(Scrollable).first, const Offset(0, -300));
      await tester.pump();
      expect(find.text('我的听感档案'), findsOneWidget);
      expect(find.text('HiFi Night'), findsOneWidget);
    },
  );

  testWidgets('a clear confirmation cannot erase a reconnected headset', (
    tester,
  ) async {
    final d = _GoldenHarness()..seedX3(withActiveProfile: true);
    addTearDown(d.dispose);
    _installMockGoldenStore();
    await tester.pumpWidget(_wrap(GoldenSoundPage(d: d)));
    await _pumpFrames(tester);
    final clear = find.text('清除耳机内听感数据');
    await tester.scrollUntilVisible(clear, 200);
    await tester.tap(clear);
    await _pumpFrames(tester);
    d.session++;
    d.notifyListeners();
    await tester.pump();
    await tester.tap(find.text('清除'));
    await _pumpFrames(tester);
    expect(d.calls.any((c) => c.$1 == 'goldenClear'), isFalse);
    expect(find.text('连接已变化，请返回后重新打开'), findsOneWidget);
  });

  testWidgets(
    'a rejected test leaves the tone wizard and cancels pending tones',
    (tester) async {
      final d = _GoldenHarness()..seedX3(canScan: false);
      addTearDown(d.dispose);
      await tester.pumpWidget(_wrap(GoldenTestPage(d: d)));
      await _pumpFrames(tester);
      await tester.ensureVisible(find.text('开始测试'));
      await tester.tap(find.text('开始测试'));
      await _pumpFrames(tester);
      d.device['golden']['testing'] = false;
      d.device['result'] = 'goldenDeviceBusy';
      d.notifyListeners();
      await _pumpFrames(tester);
      expect(find.text('测试前准备'), findsOneWidget);
      expect(find.byKey(const ValueKey('golden.tone.next')), findsNothing);
    },
  );

  testWidgets(
    'GoldenTestPage cleans up active tone test on early back navigation',
    (tester) async {
      final d = _GoldenHarness()
        ..seedX3(withActiveProfile: false, canScan: false);
      addTearDown(d.dispose);
      _installMockGoldenStore();

      await tester.pumpWidget(_wrap(GoldenSoundPage(d: d)));
      await tester.pump(const Duration(milliseconds: 100));

      await tester.tap(find.text('开始黄金听感测试'));
      await _pumpFrames(tester);
      await tester.ensureVisible(find.text('开始测试'));
      await tester.tap(find.text('开始测试'));
      await _pumpFrames(tester);

      expect(find.text('左耳 · 1/6'), findsOneWidget);

      // Pop the test page early.
      Navigator.of(tester.element(find.byType(GoldenTestPage))).pop();
      await _pumpFrames(tester);

      expect(d.calls.any((c) => c.$1 == 'goldenStopTone'), isTrue);
      expect(
        d.calls.any((c) => c.$1 == 'goldenTest' && c.$2['start'] == false),
        isTrue,
      );
    },
  );
}
