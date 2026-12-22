import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:opods/device.dart';
import 'package:opods/live_options.dart';

void main() {
  testWidgets(
    'legacy refresh is removed and native targets drive the preview',
    (t) async {
      final messenger =
          TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
      late MockStreamHandlerEventSink events;
      messenger.setMockStreamHandler(
        Devices.events,
        MockStreamHandler.inline(
          onListen: (_, sink) {
            events = sink;
          },
        ),
      );
      messenger.setMockMethodCallHandler(
        Devices.endpoint,
        (call) async => jsonEncode({
          'notifActions': [
            'refresh',
            'game',
            'game',
            'anc',
            'wind',
            'stop',
            'spatial',
          ],
        }),
      );
      final d = Devices()..attach();
      addTearDown(d.dispose);
      await t.pump();
      expect(d.notifActions, ['game', 'anc', 'wind', 'spatial']);
      expect(d.toggleNotifAction('refresh'), isFalse);
      Future<void> report(Map<String, String> labels) async {
        events.success(
          jsonEncode({
            'id': 12,
            'phase': 'connected',
            'device': {},
            'notifActionLabels': labels,
          }),
        );
        await t.pump();
      }

      await report({'anc': '通透', 'spatial': '固定声场', 'wind': '关闭抗风噪'});
      expect(d.visibleNotifActions, ['anc', 'wind', 'spatial']);
      expect(d.notifActionLabels['wind'], '关闭抗风噪');
      await report({'ring': '停止耳机响铃', 'silence': '停止手机响铃'});
      expect(d.visibleNotifActions, ['silence', 'ring']);
      await report({});
      expect(d.visibleNotifActions, isEmpty);
      expect(d.notifActions, ['game', 'anc', 'wind', 'spatial']);
    },
  );

  test('unknown options and invalid values leave other choices intact', () {
    final options = LiveOptions.fromJson({
      'pin': 'connected',
      'content': 'wrong',
      'duration': '3',
      'step': 0,
      'gap': 5,
      'wear': true,
      'low': 0,
      'codec': 'true',
      'unknown': true,
    });
    expect(options.pin, 'connected');
    expect(options.content, 'battery');
    expect(options.duration, 5);
    expect(options.step, 0);
    expect(options.gap, 20);
    expect(options.enabled('wear'), isTrue);
    expect(options.enabled('low'), isTrue);
    expect(options.enabled('codec'), isFalse);
    expect(
      options.toggle('unknown', true).toJson(),
      isNot(contains('unknown')),
    );
    expect(options.copyWith(pin: 'wrong', step: 4).toJson(), options.toJson());
  });

  testWidgets('chip settings persist and reset separately from notifications', (
    t,
  ) async {
    final stored = <String, dynamic>{
      'live': true,
      'notifCodec': true,
      'lowThreshold': 25,
    };
    final messages = <Data>[];
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
      if (call.method == 'notification') {
        final changes = jsonDecode(call.arguments as String) as Data;
        messages.add(changes);
        stored.addAll(changes);
      }
      return jsonEncode(stored);
    });
    final d = Devices();
    addTearDown(d.dispose);
    await d.request('status');
    expect(d.liveEnabled, isTrue);
    expect(d.liveOptions.pin, 'off');
    expect(d.liveOptions.step, 10);
    expect(d.liveOptions.enabled('hideInApp'), isTrue);

    final customized = d.liveOptions
        .copyWith(pin: 'worn', content: 'icon', duration: 3, step: 1, gap: 0)
        .toggle('low', false)
        .toggle('peers', true);
    d.updateNotification(liveOptions: customized);
    await t.pump();
    expect(messages.single, {'id': 0, 'liveOptions': customized.toJson()});
    final reopened = Devices();
    addTearDown(reopened.dispose);
    await reopened.request('status');
    expect(reopened.liveOptions.toJson(), customized.toJson());
    expect(reopened.lowAlert, isTrue);
    expect(reopened.liveOptions.enabled('low'), isFalse);

    reopened.resetLiveNotification();
    await t.pump();
    expect(messages.last, {
      'id': 0,
      'live': false,
      'liveOptions': const LiveOptions().toJson(),
    });
    expect(reopened.liveEnabled, isFalse);
    expect(reopened.liveOptions.toJson(), const LiveOptions().toJson());
    expect(reopened.notifCodec, isTrue);
    expect(reopened.lowThreshold, 25);
  });
}
