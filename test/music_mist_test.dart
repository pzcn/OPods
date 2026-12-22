import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/artwork.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/playback_effects.dart';

import 'widget_test.dart' show Harness;

void main() {
  test('small transients stay quiet and rapid hits blend together', () {
    final m = MistMotion();
    const dt = 1 / 30;
    m.advance(dt);
    expect(m.time, closeTo(.7 * dt, .00001));
    for (var i = 0; i < 30; i++) {
      m.sample(.2, .3, .2, .1, onset: .12);
      m.advance(dt);
    }
    expect(m.pulse, 0);
    for (var i = 0; i < 90; i++) {
      final lastPulse = m.pulse;
      final lastMelody = m.melody;
      m.sample(
        .5,
        .6,
        .5,
        .3,
        onset: i.isEven ? 1 : 0,
        position: i.isEven ? .9 : .1,
      );
      m.advance(dt);
      expect((m.melody - lastMelody).abs(), lessThan(.13));
      if (i > 30) {
        expect(m.pulse, greaterThan(.4));
        expect((m.pulse - lastPulse).abs(), lessThan(.1));
      }
    }
    m.dispose();
  });

  test('attacks survive between frames and motion follows spectral shifts', () {
    final m = MistMotion();
    void note(double frequency, {double attack = 0}) {
      m.sample(.2, .7, .7, .15, onset: attack, position: frequency);
    }

    for (var i = 0; i < 180; i++) {
      note(.24);
      m.advance(1 / 30);
    }
    expect(m.melody, closeTo(0, .025));
    note(.46, attack: 1);
    note(.46);
    m.advance(1 / 30);
    expect(m.pulse, inExclusiveRange(.25, .4));
    expect(m.melody, inExclusiveRange(.08, .13));
    final first = m.pulse;
    for (var i = 0; i < 3; i++) {
      note(.46);
      m.advance(1 / 30);
    }
    expect(m.pulse, greaterThan(first));
    expect(m.melody, greaterThan(.3));
    for (var i = 0; i < 15; i++) {
      note(.12);
      m.advance(1 / 30);
    }
    expect(m.pulse, lessThan(.07));
    expect(m.melody, lessThan(-.25));
    m.dispose();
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
      await select('随音乐');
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

  test('a new beat never pulls the previous front back to its origin', () {
    final m = MistMotion();
    const dt = 1 / 30;
    m.sample(.9, .9, .5, .2, onset: 1);
    for (var i = 0; i < 9; i++) {
      m.advance(dt);
      m.sample(.1, .4, .3, 0);
    }
    final first = m.waves.first;
    final before = first.age;
    expect(first.power, greaterThan(.6));
    m.sample(.85, .85, .4, .1, onset: 1);
    m.advance(dt);
    final second = m.waves[1];
    expect(second.power, greaterThan(0));
    expect(second.age, lessThan(first.age));
    expect(first.age, greaterThan(before));
    for (var i = 0; i < 16; i++) {
      final age = first.age;
      m.advance(dt);
      expect(first.age, greaterThanOrEqualTo(age));
    }
    expect(first.power, 0);
    expect(second.power, greaterThan(0));
    m.dispose();
  });

  test(
    'pitch steers independent eddies without speeding up the whole scene',
    () {
      final low = MistMotion();
      final high = MistMotion();
      const dt = 1 / 30;
      for (var i = 0; i < 24; i++) {
        low.sample(.2, .6, .65, .2, position: .26);
        high.sample(.2, .6, .65, .2, position: .74);
        low.advance(dt);
        high.advance(dt);
      }
      expect(low.leftAngle, greaterThan(high.leftAngle));
      expect(high.rightAngle, greaterThan(low.rightAngle));
      final angle = low.leftAngle;
      low.sample(.95, .9, .8, .1, onset: 1);
      high.sample(.2, .6, .65, .2);
      for (var i = 0; i < 30; i++) {
        final left = low.leftAngle;
        final right = low.rightAngle;
        low.advance(dt);
        high.advance(dt);
        expect(low.leftAngle, greaterThanOrEqualTo(left));
        expect(low.rightAngle, greaterThanOrEqualTo(right));
        expect(low.time, high.time);
        expect(low.music, high.music);
      }
      expect(low.leftAngle, greaterThan(angle + .35));
      low.dispose();
      high.dispose();
    },
  );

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
    expect((a.leftAngle - b.leftAngle).abs(), greaterThan(.01));
    a.dispose();
    b.dispose();
  });

  test('a bass attack starts a wave and a missing stream fades to drift', () {
    final m = MistMotion()
      ..sample(1, .5, .3, .2)
      ..advance(1 / 30);
    expect(m.bass, inExclusiveRange(.3, .4));
    expect(m.waves.first.power, greaterThan(0));
    m.sample(double.nan, double.infinity, 1, 1);
    for (var i = 0; i < 120; i++) {
      m.advance(1 / 30);
    }
    expect(m.level, closeTo(0, .001));
    expect(m.bass, closeTo(0, .001));
    expect(m.music, closeTo(0, .001));
    expect(m.waves.every((wave) => wave.power == 0), isTrue);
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
      stream!.success([.8, .5, .4, .2, .7, .4]);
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
