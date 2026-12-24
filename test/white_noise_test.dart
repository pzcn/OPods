import 'dart:async';
import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;
import 'package:opods/device.dart';
import 'package:opods/ui/kit/adapters/prism/prism_strings.dart';
import 'package:opods/ui/white_noise.dart';
import 'package:opods/white_noise.dart';

class _WhiteNoiseHarness extends Devices {
  void reconnect() {
    session++;
    notifyListeners();
  }

  void seedX3({bool focusBound = true}) {
    phase = 'preview';
    session = 1;
    env = {'api': 36, 'allowed': true, 'enabled': true};
    device = {
      'model': 'OPPO Enco X3',
      'product': '067410',
      'verified': true,
      'ready': true,
      'controlsReady': true,
      'capabilities': [3, 8, 21],
      'controls': <String, dynamic>{
        'gesture.2.1.3': {
          'value': focusBound ? 18 : 6,
          'options': [0, 5, 6, 18],
        },
      },
    };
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
  test('white noise model parses tracks, formatting, and countdowns', () {
    final parsed = WhiteNoiseState.fromJson({
      'playing': true,
      'activeTrackId': '23',
      'selectedTrackId': '23',
      'volume': 0.72,
      'timerMinutes': 30,
      'gestureEnabled': true,
      'tracks': [
        {
          'id': '23',
          'name': '夜间露营',
          'scene': 'camping',
          'downloaded': true,
          'sizeBytes': 1250000,
        },
      ],
    })!;
    expect(parsed.playing, isTrue);
    expect(parsed.activeTrack?.name, '夜间露营');
    expect(formatBytesCompact(1258291), '1.2 MB');
    expect(formatBytesCompact(512 * 1024), '512 KB');
    expect(formatCountdown(90 * 1000), '01:30');
  });

  testWidgets(
    'focus capability without a binding or writable action has no switch',
    (tester) async {
      final d = _WhiteNoiseHarness()..seedX3(focusBound: false);
      addTearDown(d.dispose);
      d.device['controls']['gesture.2.1.3']['options'] = [0, 5, 6];
      await tester.pumpWidget(_wrap(WhiteNoisePage(d: d)));
      await tester.pump();
      expect(d.supportsFocusGesture, isFalse);
      expect(find.text('耳机手势联动'), findsNothing);
      expect(
        find.byKey(const ValueKey('whitenoise.stage.toggle')),
        findsOneWidget,
      );
      d.device['controls']['gesture.2.1.3']['value'] = 18;
      expect(d.supportsFocusGesture, isTrue);
    },
  );

  testWidgets('an old state reply cannot overwrite playback after reconnect', (
    tester,
  ) async {
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    final stale = Completer<String>();
    messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
      final args = jsonDecode(call.arguments as String);
      if (args['session'] == 1) return stale.future;
      return jsonEncode({'playing': false, 'selectedTrackId': '23'});
    });
    addTearDown(
      () => messenger.setMockMethodCallHandler(Devices.endpoint, null),
    );
    final d = _WhiteNoiseHarness()..seedX3();
    addTearDown(d.dispose);
    final first = d.loadWhiteNoiseState();
    d.reconnect();
    await d.loadWhiteNoiseState();
    stale.complete(jsonEncode({'playing': true, 'selectedTrackId': '22'}));
    await first;
    expect(d.whiteNoiseState.playing, isFalse);
    expect(d.whiteNoiseState.selectedTrackId, '23');
  });

  testWidgets(
    'the main button cancels pending playback and expires on reconnect',
    (tester) async {
      final messenger =
          TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
      final calls = <String>[];
      messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
        calls.add(call.method);
        final pending = call.method == 'whiteNoiseState';
        return jsonEncode({
          'selectedTrackId': '22',
          'pendingPlayId': pending ? '24' : null,
          'downloadingId': pending ? '24' : null,
          'tracks': [
            {'id': '22', 'name': '冰岛'},
            {'id': '24', 'name': '夏日海边'},
          ],
        });
      });
      addTearDown(
        () => messenger.setMockMethodCallHandler(Devices.endpoint, null),
      );
      final d = _WhiteNoiseHarness()..seedX3();
      addTearDown(d.dispose);
      await tester.pumpWidget(_wrap(WhiteNoisePage(d: d)));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 200));
      expect(d.whiteNoiseState.activeTrack?.id, '24');
      final toggle = find.byKey(const ValueKey('whitenoise.stage.toggle'));
      await tester.tap(toggle);
      await tester.pump();
      expect(calls.last, 'whiteNoiseStop');
      d.reconnect();
      await tester.pump();
      expect(toggle, findsNothing);
      expect(find.text('连接已变化，请返回后重新打开'), findsOneWidget);
    },
  );

  testWidgets(
    'WhiteNoisePage downloads, plays, sets timer, and displays focus gesture binding',
    (tester) async {
      var playing = false;
      String? activeId;
      var selectedId = '22';
      var timerMinutes = 0;
      var gestureEnabled = true;
      final downloaded = {'22', '23'};
      final calls = <String>[];

      String stateJson() => jsonEncode({
        'playing': playing,
        'activeTrackId': activeId,
        'selectedTrackId': selectedId,
        'volume': 0.85,
        'timerMinutes': timerMinutes,
        'timerEndsAt': playing && timerMinutes > 0
            ? DateTime.now().millisecondsSinceEpoch + timerMinutes * 60000
            : 0,
        'gestureEnabled': gestureEnabled,
        'syncing': false,
        'tracks': [
          for (final t in defaultWhiteNoiseTracks())
            {
              'id': t.id,
              'name': t.name,
              'scene': t.scene,
              'custom': false,
              'downloaded': downloaded.contains(t.id),
              'sizeBytes': downloaded.contains(t.id) ? 1200000 : 0,
            },
        ],
      });

      TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
          .setMockMethodCallHandler(Devices.endpoint, (call) async {
            calls.add(call.method);
            final args = call.arguments is String
                ? jsonDecode(call.arguments as String) as Map<String, dynamic>
                : const <String, dynamic>{};
            switch (call.method) {
              case 'whiteNoiseState':
              case 'whiteNoiseSync':
                return stateJson();
              case 'whiteNoisePlay':
                playing = true;
                activeId = args['trackId'] as String;
                selectedId = activeId!;
                return stateJson();
              case 'whiteNoiseStop':
                playing = false;
                activeId = null;
                return stateJson();
              case 'whiteNoiseDownload':
                final id = args['trackId'] as String;
                downloaded.add(id);
                if (args['autoPlay'] == true) {
                  playing = true;
                  activeId = id;
                  selectedId = id;
                }
                return stateJson();
              case 'whiteNoiseTimer':
                timerMinutes = args['minutes'] as int;
                return stateJson();
              case 'whiteNoiseGesture':
                gestureEnabled = args['enabled'] as bool;
                return stateJson();
              default:
                return null;
            }
          });
      addTearDown(() {
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger
            .setMockMethodCallHandler(Devices.endpoint, null);
      });

      final d = _WhiteNoiseHarness()..seedX3(focusBound: true);
      addTearDown(d.dispose);

      await tester.pumpWidget(_wrap(WhiteNoisePage(d: d)));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 200));

      expect(find.text('白噪音与专注'), findsOneWidget);
      expect(find.text('夜间露营'), findsOneWidget);

      final volume = find.byKey(const ValueKey('whitenoise.volume'));
      final drag = await tester.startGesture(tester.getCenter(volume));
      await drag.moveBy(const Offset(-60, 0));
      await tester.pump();
      expect(find.text('85%'), findsNothing);
      await drag.cancel();
      await tester.pump();
      expect(find.text('85%'), findsOneWidget);
      expect(calls, isNot(contains('whiteNoiseVolume')));

      // Tap central play button -> starts playing default track ('22' 冰岛).
      await tester.tap(find.byKey(const ValueKey('whitenoise.stage.toggle')));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 150));
      expect(calls, contains('whiteNoisePlay'));
      expect(find.text('正在播放 · 轻点暂停'), findsOneWidget);

      // Select 30-minute sleep timer chip.
      await tester.tap(find.text('30 分钟'));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 150));
      expect(calls, contains('whiteNoiseTimer'));
      expect(find.textContaining('定时 '), findsOneWidget);

      // Tap an undownloaded HeyMelody track ('夏日海边') -> downloads & auto-plays.
      await tester.scrollUntilVisible(find.text('夏日海边'), 200);
      await tester.tap(find.text('夏日海边'));
      await tester.pump();
      await tester.pump(const Duration(milliseconds: 150));
      expect(calls, contains('whiteNoiseDownload'));

      // Verify earbud focus gesture binding section is shown with right-ear triple-tap.
      await tester.scrollUntilVisible(find.text('耳机手势联动'), 200);
      expect(find.text('当前已绑定：右耳三击（专注模式），锁屏也可触发'), findsOneWidget);
    },
  );
}
