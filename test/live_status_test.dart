import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:opods/device.dart';
import 'package:opods/ui/live_status.dart';

void main() {
  test('a minimum channel can still show ordinary notifications', () {
    final d = Devices();
    addTearDown(d.dispose);
    d.env = {
      'api': 36,
      'notices': true,
      'channelBlocked': false,
      'channelImportance': 1,
      'promotable': true,
    };
    final live = LiveStatus(d);
    expect(live.granted, isFalse);
    expect(live.permission, '通知重要性过低');
    expect(live.target, 'channel');
    d.env['channelImportance'] = 2;
    expect(live.granted, isTrue);
    expect(live.target, 'live');
    expect(live.status, isNull);
    d.env['api'] = 35;
    expect(live.granted, isFalse);
    expect(live.supported, isFalse);
    expect(live.status, '需要 Android 16 及以上');
    d.env['api'] = 36;
    d.env['liveSupported'] = false;
    expect(live.supported, isFalse);
    expect(live.status, '当前系统不支持原生实时通知');
  });

  test('brand hints cover major Android OEMs', () {
    final d = Devices();
    addTearDown(d.dispose);
    d.env = {'api': 36, 'promotable': true};
    for (final (brand, family, keyword) in [
      ('xiaomi redmi', LiveBrandFamily.xiaomi, 'Shizuku'),
      ('honor', LiveBrandFamily.honor, '灵动胶囊'),
      ('oppo oneplus', LiveBrandFamily.oppo, '流体云'),
      ('vivo iqoo', LiveBrandFamily.vivo, '原子岛'),
      ('samsung', LiveBrandFamily.samsung, '开发者选项'),
      ('huawei', LiveBrandFamily.huawei, 'HarmonyOS'),
      ('google', LiveBrandFamily.pixel, 'Pixel'),
    ]) {
      d.env['brand'] = brand;
      final live = LiveStatus(d);
      expect(live.brandFamily, family);
      expect(live.brandHint, contains(keyword));
    }
  });

  testWidgets('session events update the result independently of permission', (
    t,
  ) async {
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
        'api': 36,
        'notices': true,
        'promotable': true,
        'channelImportance': 3,
        'live': true,
      }),
    );
    final d = Devices()..attach();
    addTearDown(d.dispose);
    await t.pump();
    final live = LiveStatus(d);
    Future<void> report(int id, String state, [String? last]) async {
      events.success(
        jsonEncode({
          'id': id,
          'phase': 'connected',
          'device': {},
          'liveStatus': state,
          if (last != null) ...{
            'liveLastStatus': last,
            'liveLastAt': 1730513739000,
          },
        }),
      );
      await t.pump();
    }

    await report(10, 'standard', 'standard');
    expect(live.granted, isTrue);
    expect(live.status, '系统保留为普通通知');
    await report(10, 'promoted', 'promoted');
    expect(live.status, '已提升为实时通知');
    await report(10, 'inApp', 'promoted');
    expect(live.status, '在 OPods 内隐藏');
    expect(d.env['liveLastStatus'], 'promoted');
    expect(d.env['liveLastAt'], 1730513739000);

    await report(11, 'waiting');
    expect(live.status, '等待触发提醒');
    expect(d.env.containsKey('liveLastStatus'), isFalse);
    expect(d.env.containsKey('liveLastAt'), isFalse);
    expect(d.env['channelImportance'], 3);
  });
}
