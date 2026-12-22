import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/artwork.dart';
import 'package:opods/device.dart';

import 'widget_test.dart' show Harness;

void main() {
  test('matching beats follow different paths after different passages', () {
    final a = MistMotion();
    final b = MistMotion();
    for (var i = 0; i < 120; i++) {
      final first = i < 60;
      a.sample(.4, .6, first ? .9 : .2, first ? .2 : .9);
      b.sample(.4, .6, first ? .2 : .9, first ? .9 : .2);
      a.advance(1 / 30);
      b.advance(1 / 30);
    }
    for (var i = 0; i < 120; i++) {
      a.advance(1 / 30);
      b.advance(1 / 30);
    }
    expect(a.bass, closeTo(0, .001));
    expect(a.level, closeTo(0, .001));
    expect(a.time, b.time);
    expect((a.windX - b.windX).abs(), greaterThan(.01));
    a.dispose();
    b.dispose();
  });

  test('a bass attack leads the wake and a missing stream fades to drift', () {
    final m = MistMotion()
      ..sample(1, .5, .3, .2)
      ..advance(1 / 30);
    expect(m.bass, inExclusiveRange(.4, .7));
    expect(m.trail, inExclusiveRange(0, m.bass));
    m.sample(double.nan, double.infinity, 1, 1);
    for (var i = 0; i < 120; i++) {
      m.advance(1 / 30);
    }
    expect(m.level, closeTo(0, .001));
    expect(m.bass, closeTo(0, .001));
    expect(m.time.isFinite, isTrue);
    m.dispose();
  });

  testWidgets('permission is opt-in, denial never turns music sync on', (
    t,
  ) async {
    final d = Harness()..show();
    var grant = false;
    var requests = 0;
    t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      Devices.endpoint,
      (call) async {
        expect(call.method, 'requestMusicAccess');
        requests++;
        return grant;
      },
    );
    d.setMistStyle(2);
    expect(d.mistStyle, 2);
    expect(requests, 0);
    expect(await d.setMusicReactive(true), isFalse);
    expect(d.musicReactive, isFalse);
    grant = true;
    expect(await d.setMusicReactive(true), isTrue);
    expect(d.musicReactive, isTrue);
    expect(d.calls.last.$1, 'theme');
    expect(d.calls.last.$2, {'musicReactive': true});
    await d.setMusicReactive(false);
    expect(requests, 2);
    expect(d.musicReactive, isFalse);
    d.resetTheme();
    expect(d.mistStyle, 0);
  });

  testWidgets(
    'the meter follows the visible route, headset and motion preference',
    (t) async {
      final events = <String>[];
      MockStreamHandlerEventSink? stream;
      t.binding.defaultBinaryMessenger.setMockStreamHandler(
        const EventChannel('opods/music'),
        MockStreamHandler.inline(
          onListen: (address, sink) {
            events.add(address as String);
            stream = sink;
          },
          onCancel: (_) => events.add('stop'),
        ),
      );
      Future<void> show({
        bool visible = true,
        bool playing = true,
        bool reduce = false,
        String? address = 'A',
      }) async {
        await t.pumpWidget(
          Directionality(
            textDirection: TextDirection.ltr,
            child: MediaQuery(
              data: MediaQueryData(disableAnimations: reduce),
              child: TickerMode(
                enabled: visible,
                child: AmbientGlow(
                  online: true,
                  hasDevice: true,
                  playing: playing,
                  reactiveAddress: address,
                  dark: true,
                  primary: Colors.teal,
                  tertiary: Colors.blue,
                  ancMode: 2,
                ),
              ),
            ),
          ),
        );
        await t.pump();
      }

      await show(playing: false);
      await show(address: null);
      await show(reduce: true);
      expect(events, isEmpty);
      await show();
      expect(events, ['A']);
      stream!.success([.8, .5, .4, .2]);
      await t.pump(const Duration(milliseconds: 50));
      final paint = t.widget<CustomPaint>(
        find.descendant(
          of: find.byType(AmbientGlow),
          matching: find.byType(CustomPaint),
        ),
      );
      var frames = 0;
      void count() => frames++;
      paint.painter!.addListener(count);
      for (var i = 0; i < 120; i++) {
        await t.pump(const Duration(microseconds: 8334));
      }
      paint.painter!.removeListener(count);
      expect(frames, 30);
      await show(address: 'C');
      expect(events, ['A', 'stop', 'C']);
      await show(visible: false);
      await show(address: 'B');
      await show(playing: false, address: 'B');
      expect(events, ['A', 'stop', 'C', 'stop', 'B', 'stop']);
      await t.pumpAndSettle();
      expect(t.takeException(), isNull);
      expect(t.binding.transientCallbackCount, 0);
    },
  );
}
