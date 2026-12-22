import 'dart:convert';

import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/dashboard.dart';
import 'package:opods/ui/hidden_features.dart';

import 'widget_test.dart' show Harness, scrollAndTap;

Data result(String key, String status, {int? code, String? response}) => {
  'key': key,
  'status': status,
  'bit': 7,
  'cmd': 0x10d,
  'code': ?code,
  'response': ?response,
  'elapsedMs': status == 'timeout' ? 1400 : 38,
};

Data report() => {
  'scannedAt': 1723000000000,
  'items': [
    {
      ...result('freeTalk', 'ok', code: 0, response: '01 15 00'),
      'request': '01 15',
    },
    result('autoVolume', 'unsupported', code: 1),
    result('windPlus', 'condition', code: 14),
    result('sleep', 'unknown', code: 3, response: 'AA BB CC DD EE FF'),
    result('camera', 'timeout'),
    {...result('hiddenGestures', 'experimental'), 'cmd': 0, 'bit': 3},
    {...result('gestures', 'experimental'), 'cmd': 0, 'bit': 3},
  ],
};

Future<void> open(WidgetTester t, Harness d, {bool narrow = false}) async {
  t.view.physicalSize = narrow ? const Size(320, 690) : const Size(408, 900);
  t.view.devicePixelRatio = 1;
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  Navigator.of(t.element(find.byType(DashboardPage)))
      .push(MaterialPageRoute<void>(builder: (_) => HiddenFeaturesPage(d: d)));
  await t.pumpAndSettle();
}

void main() {
  testWidgets('hidden gestures and extra choices are independent opt-ins', (
    t,
  ) async {
    final d = Harness()..show();
    d.device['discovery'] = report();
    await open(t, d);
    expect(d.discovery.enabled, isEmpty);
    await scrollAndTap(t, find.text('显示隐藏手势'));
    expect(d.calls.last.$1, 'featureSelection');
    expect(d.calls.last.$2, {'key': 'hiddenGestures', 'enabled': true});
    d.device['discovery']['enabled'] = ['hiddenGestures'];
    d.emit();
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('扩展可选动作'));
    expect(d.calls.last.$2, {'key': 'gestures', 'enabled': true});
    await scrollAndTap(t, find.text('显示隐藏手势'));
    expect(d.calls.last.$2, {'key': 'hiddenGestures', 'enabled': false});
    expect(d.sent, isNot(contains('change')));
    expect(t.takeException(), isNull);
  });

  testWidgets(
    'waits for firmware, auto checks once and only reads requested retries',
    (t) async {
      final d = Harness()..show();
      d.device['firmwareChecked'] = false;
      await open(t, d);
      expect(d.sent, isNot(contains('discover')));
      d.device['firmwareChecked'] = true;
      d.emit();
      await t.pumpAndSettle();
      expect(d.calls.last.$2, {'auto': true});
      d.device['discovery'] = {
        'running': true,
        'current': 'windPlus',
        'items': [
          result('freeTalk', 'ok'),
          result('camera', 'timeout'),
          result('windPlus', 'reading'),
          result('sleep', 'pending'),
          result('gestures', 'experimental'),
        ],
      };
      d.emit();
      await t.pumpAndSettle();
      expect(find.textContaining('正在检测 · 抗风噪优化'), findsOneWidget);
      expect(find.textContaining('2 / 4'), findsOneWidget);
      expect(find.textContaining('已响应 1'), findsOneWidget);
      expect(find.text('无响应'), findsOneWidget);
      expect(find.text('读取成功'), findsOneWidget);
      expect(find.text('完整检测'), findsNothing);
      expect(d.sent.where((s) => s == 'discover'), hasLength(1));
      d.device['discovery'] = report();
      d.emit();
      await t.pumpAndSettle();
      expect(find.textContaining('已响应 4'), findsOneWidget);
      expect(find.text('待验证'), findsOneWidget);
      await t.tap(find.text('重试无响应项'));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'discover');
      expect(d.calls.last.$2, {
        'keys': ['camera'],
      });
      await t.tap(find.text('完整检测'));
      await t.pumpAndSettle();
      expect(d.calls.last.$2, isEmpty);
      await scrollAndTap(t, find.text('条件不满足'));
      await t.tap(find.text('抗风噪优化'));
      await t.pumpAndSettle();
      expect(find.textContaining('状态码  14'), findsOneWidget);
      await t.tap(find.text('重试这组项目'));
      await t.pumpAndSettle();
      expect(d.calls.last.$2, {
        'keys': ['windPlus'],
      });
      d.session++;
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('重试这组项目'), findsNothing);
      expect(d.sent, isNot(contains('change')));
    },
  );

  testWidgets('exports only report fields and safe command parameters', (
    t,
  ) async {
    final d = Harness()..show();
    d.activeAddress = 'AA:BB:CC:DD:EE:FF';
    d.device['peers'] = [
      {'name': 'Private Laptop', 'connected': true},
    ];
    d.device['discovery'] = report();
    d.device['discovery']['items'].add({
      ...result('host', 'ok', code: 0, response: 'AA BB CC DD EE FF'),
      'bit': 59,
      'cmd': 0x132,
      'address': d.activeAddress,
    });
    String? content;
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
      expect(call.method, 'exportDiscovery');
      content = jsonDecode(call.arguments as String)['content'] as String;
      return true;
    });
    addTearDown(
      () => messenger.setMockMethodCallHandler(Devices.endpoint, null),
    );
    await open(t, d);
    await scrollAndTap(t, find.text('导出检测报告'));
    expect(content, isNotNull);
    expect(content, isNot(contains('AA:BB')));
    expect(content, isNot(contains('AA BB')));
    expect(content, isNot(contains('Private Laptop')));
    final data = jsonDecode(content!) as Data;
    expect(data['demo'], isTrue);
    expect(data['model'], 'OPPO Enco X3');
    expect(data['firmware'], '101.101');
    expect(data['items'][0]['response'], '01 15 00');
    expect(data['items'][0]['name'], '自由对话');
    expect(find.text('已保存检测报告'), findsOneWidget);
    expect(d.sent, isNot(contains('discover')));
  });

  testWidgets(
    'cached empty, offline and large text layouts do not trigger extra checks',
    (t) async {
      final d = Harness()
        ..show()
        ..setLanguage('en')
        ..setTextScale(enabled: true, scale: 1.35);
      d.device['discovery'] = {'scannedAt': 1710000000000, 'items': []};
      await open(t, d, narrow: true);
      expect(find.text('No new controls found'), findsOneWidget);
      d.device['discovery'] = report();
      d.emit();
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('Unrecognized reply'));
      expect(find.text('Pause on sleep'), findsOneWidget);
      await t.binding.handlePopRoute();
      await t.pumpAndSettle();
      d.phase = 'idle';
      d.emit();
      await t.pumpAndSettle();
      expect(
        find.text('Connect your earbuds to check for hidden features.'),
        findsOneWidget,
      );
      expect(d.sent, isNot(contains('discover')));
      expect(t.takeException(), isNull);
    },
  );
}
