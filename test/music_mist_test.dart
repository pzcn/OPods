import 'dart:math' as math;

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/artwork.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/playback_effects.dart';

import 'widget_test.dart' show Harness;

void main() {
  List<double> note(int index, [double power = 1]) =>
      List.filled(MistMotion.bands, 0.0)..[index] = power;

  test(
    'each spectrum bin has a distinct launch direction around the earbuds',
    () {
      final m = MistMotion();
      addTearDown(m.dispose);
      for (var i = 0; i < 16; i++) {
        m.reset();
        m.sample(note(i));
        final wave = m.waves.first;
        final angle = math.pi + 2 * math.pi * i / 16;
        expect(wave.x, closeTo(math.cos(angle), .00001));
        expect(wave.y, closeTo(math.sin(angle), .00001));
      }
    },
  );

  test('one turn takes 30 seconds and never changes a travelling wave', () {
    final m = MistMotion();
    addTearDown(m.dispose);
    m.sample(note(0));
    final first = m.waves.first;
    for (var i = 0; i < 15; i++) {
      final before = first.radius;
      m.advance(1 / 30);
      expect(first.radius, greaterThan(before));
      expect(first.x, closeTo(-1, .00001));
      expect(first.y, closeTo(0, .00001));
    }
    m.sample(note(0));
    expect(m.waves[1].age, 0);
    expect(first.age, greaterThan(.5 - .00001));
    expect(first.power, greaterThan(.6));
    for (var i = 15; i < 900; i++) {
      if (i == 225) {
        m.sample(note(0));
        expect(first.x, closeTo(0, .00001));
        expect(first.y, closeTo(-1, .00001));
      }
      m.advance(1 / 30);
    }
    m.sample(note(0));
    expect(first.x, closeTo(-1, .00001));
    expect(first.y, closeTo(0, .00001));
    expect(m.time, closeTo(30 * .70, .00001));
  });

  testWidgets(
    'playback preview lives above Theme and shares the selected style',
    (t) async {
      t.view.physicalSize = const Size(360, 800);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.reset);
      final d = Harness()..show();
      var requests = 0;
      t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        Devices.endpoint,
        (call) async {
          if (call.method != 'requestMusicAccess') return null;
          requests++;
          return true;
        },
      );
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      await t.tap(find.text('设置'));
      await t.pumpAndSettle();
      expect(
        t.getTopLeft(find.text('播放动效')).dy,
        lessThan(t.getTopLeft(find.text('主题')).dy),
      );
      Future<void> select(String name) async {
        await t.tap(find.text(name));
        await t.pump();
        await t.pump(const Duration(milliseconds: 600));
      }

      AmbientGlow preview() => t.widget(
        find.descendant(
          of: find.byType(PlaybackEffectsPage),
          matching: find.byType(AmbientGlow),
        ),
      );
      await select('播放动效');
      expect(preview().playing, isTrue);
      expect(preview().example, isFalse);
      await select('潮汐');
      expect(preview().style, 1);
      await select('旋流');
      expect(preview().style, 2);
      expect(requests, 0);
      await select('随声波动');
      expect(requests, 1);
      expect(preview().example, isTrue);
      expect(find.text('示例节奏'), findsOneWidget);
      await select('关闭');
      await t.pumpAndSettle();
      expect(preview().playing, isFalse);
      expect(find.text('漫雾'), findsNothing);
      await select('自由流动');
      expect(preview().example, isFalse);
      expect(preview().style, 2);
      expect(requests, 1);
      await t.pumpWidget(const SizedBox.shrink());
    },
  );

  test(
    'separate simultaneous peaks move independently while neighbours blend',
    () {
      final m = MistMotion();
      addTearDown(m.dispose);
      m.sample(
        note(0)
          ..[1] = .72
          ..[8] = .95
          ..[14] = .90,
      );
      m.advance(.1);
      final active = m.waves.where((w) => w.power > 0).toList();
      expect(active, hasLength(3));
      final bass = active.first;
      final mid = active[1];
      final high = active.last;
      expect(bass.x, lessThan(-.9));
      expect(bass.y, lessThan(0));
      expect(mid.x, closeTo(1, .001));
      expect(high.y, greaterThan(.6));
      expect(bass.focus, lessThan(mid.focus));
      expect(mid.focus, lessThan(high.focus));
      expect(bass.power, greaterThan(high.power));
      m.advance(.6);
      expect(bass.power, greaterThan(0));
      expect(high.power, 0);
    },
  );

  test(
    'weak and malformed input stays quiet, a missing stream returns to drift',
    () {
      final m = MistMotion();
      addTearDown(m.dispose);
      m.sample(note(0, .15));
      m.sample([1, .8, .5, .4, .2, .7]);
      m.sample(note(0)..[8] = double.nan);
      m.sample(note(0)..[4] = double.infinity);
      m.sample(List<Object>.filled(16, 'invalid'));
      m.advance(.1);
      expect(m.waves.every((w) => w.power == 0), isTrue);
      m.sample(note(3));
      m.advance(.1);
      expect(m.waves.first.power, greaterThan(0));
      m.advance(1);
      expect(m.waves.every((w) => w.power == 0), isTrue);
      expect(m.time, closeTo(1.2 * .70, .0001));
      m.sample(note(3));
      expect(m.waves.first.age, 0);
      m.reset();
      expect(m.waves.every((w) => w.age == 1), isTrue);
    },
  );

  test(
    'rapid attacks merge and sustained sound sends a softer second wave',
    () {
      final m = MistMotion();
      addTearDown(m.dispose);
      m.sample(note(6, .85));
      for (var i = 0; i < 5; i++) {
        m.advance(1 / 30);
        m.sample(note(6, i.isOdd ? .85 : .1));
      }
      expect(m.waves.where((w) => w.age < 1), hasLength(1));
      for (var i = 0; i < 13; i++) {
        m.sample(note(6, .85));
        m.advance(1 / 30);
      }
      expect(m.waves[1].power, inExclusiveRange(0, .5));
      expect(m.waves.first.age, greaterThan(m.waves[1].age));
    },
  );

  test(
    'busy passages leave room for accents without cutting off old waves',
    () {
      final m = MistMotion();
      addTearDown(m.dispose);
      int active() => m.waves.where((w) => w.age < 1).length;
      // Seven non-adjacent peaks, then one much quieter note.
      for (var bin = 0; bin < 14; bin += 2) {
        m.sample(note(bin));
        m.advance(.032);
      }
      expect(active(), 7);
      m.sample(note(15, .31));
      expect(active(), 7);
      final age = m.waves.first.age;
      m.sample(note(15));
      m.advance(.032);
      expect(active(), 8);
      expect(m.waves.first.age, greaterThan(age));
    },
  );

  testWidgets('permission is opt-in, denial never turns Sound waves on', (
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
    expect(await d.setPlaybackEffect(PlaybackEffect.music), isFalse);
    expect(d.playbackEffect, PlaybackEffect.ambient);
    grant = true;
    expect(await d.setPlaybackEffect(PlaybackEffect.music), isTrue);
    expect(d.playbackEffect, PlaybackEffect.music);
    expect(d.calls.last.$1, 'playbackEffect');
    expect(d.calls.last.$2, {'playbackEffects': true, 'musicReactive': true});
    await d.setPlaybackEffect(PlaybackEffect.off);
    expect(requests, 2);
    expect(d.playbackEffect, PlaybackEffect.off);
    d.resetTheme();
    expect(d.mistStyle, 2);
    expect(d.playbackEffect, PlaybackEffect.off);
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
      stream!.success(note(7));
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
