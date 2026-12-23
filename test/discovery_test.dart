import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/control_details.dart';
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

  testWidgets(
    'read-only protocol probes, phone-link gestures and observer page work',
    (t) async {
      final d = Harness()..show();
      d.device['capabilities'] = [0, 3, 21, 35, 40, 55, 58, 67];
      d.device['supportedEvents'] = [1, 2, 0x0a, 0xf1, 0xf9];
      d.device['sdpUuids'] = [
        '0000079a-d102-11e1-9b23-00025b00a5a5',
        '0000079b-d102-11e1-9b23-00025b00a5a5',
        'not-a-uuid',
      ];
      d.device['rawGestures'] = [
        [1, 1, 3, 18],
        [4, 6, 3, 25],
      ];
      d.device['protocolLog'] = [
        {'atMs': 120, 'cmd': 0x0204, 'event': 0x0a, 'data': '01 03'},
        {
          'atMs': 240,
          'cmd': 0x8102,
          'event': 0,
          'request': '9A 07',
          'data': '9A 07',
        },
        {
          'atMs': 360,
          'cmd': 0x050a,
          'data': '03 02 05 00 00 00 00 00 00 00 00 00 10 0E 05 00 00 00 00 00 00 00 00 00 10 0E',
        },
      ];
      d.device['discovery'] = {
        'scannedAt': 1723000000000,
        'items': [
          {
            'key': 'focusAudio',
            'status': 'ok',
            'bit': 21,
            'cmd': 0x119,
            'code': 0,
            'response': '05 01 02',
            'elapsedMs': 24,
            'readOnly': true,
          },
          {
            'key': 'postureHistory',
            'status': 'unknown',
            'bit': 40,
            'cmd': 0x126,
            'code': 0,
            'request': '10 20 30 40 50 60 70 80',
            'elapsedMs': 35,
            'readOnly': true,
          },
          {
            'key': 'postureSwitch22',
            'status': 'ok',
            'bit': 40,
            'cmd': 0x10d,
            'code': 0,
            'request': '01 22',
            'response': '01 22 00',
            'elapsedMs': 20,
            'readOnly': true,
          },
          {
            'key': 'phoneLinkGestures',
            'status': 'experimental',
            'bit': 3,
            'cmd': 0,
            'elapsedMs': 0,
          },
        ],
      };

      String? exported;
      final messenger =
          TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
      messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
        if (call.method == 'exportDiscovery') {
          exported = jsonDecode(call.arguments as String)['content'] as String;
          return true;
        }
        return null;
      });
      addTearDown(
        () => messenger.setMockMethodCallHandler(Devices.endpoint, null),
      );

      await open(t, d);
      expect(find.text('功能入口'), findsNothing);
      expect(find.text('协议取证读数'), findsOneWidget);
      expect(find.text('专注音频文件'), findsOneWidget);
      expect(find.text('05 01 02'), findsOneWidget);

      await scrollAndTap(t, find.text('专注与 AI 手势'));
      expect(d.calls.last.$1, 'featureSelection');
      expect(d.calls.last.$2, {'key': 'phoneLinkGestures', 'enabled': true});

      await scrollAndTap(t, find.text('导出检测报告'));
      final parsed = jsonDecode(exported!) as Data;
      expect(parsed['supportedEvents'], [1, 2, 10, 241, 249]);
      expect(parsed['sdpUuids'], [
        '0000079A-D102-11E1-9B23-00025B00A5A5',
        '0000079B-D102-11E1-9B23-00025B00A5A5',
      ]);
      expect(parsed['gestures'], [
        [1, 1, 3, 18],
        [4, 6, 3, 25],
      ]);
      expect((parsed['protocolLog'] as List).length, 3);
      expect(parsed['items'][0]['response'], '05 01 02');
      expect(parsed['items'][0]['readOnly'], isTrue);
      expect(parsed['items'][1]['request'], '10 20 30 40 50 60 70 80');
      expect(parsed['items'][2]['response'], '01 22 00');

      await scrollAndTap(t, find.text('协议联动观测'));
      expect(find.text('0x0102 · 9A 07 (OPPO)'), findsOneWidget);
      expect(find.text('开关 22/23/24 + 校准'), findsOneWidget);
      expect(find.text('查近 24 小时记录 (0x0126)'), findsOneWidget);

      await t.tap(find.text('0x0102 · 9A 07 (OPPO)'));
      await t.pumpAndSettle();
      expect(d.calls.last.$1, 'vendorProbe');
      expect(d.calls.last.$2, {'oppo': true});

      await scrollAndTap(t, find.text('开关 22/23/24 + 校准'));
      expect(d.calls.last.$1, 'postureProbe');
      expect(d.calls.last.$2, {'history': false});

      await scrollAndTap(t, find.text('查近 24 小时记录 (0x0126)'));
      expect(d.calls.last.$1, 'postureProbe');
      expect(d.calls.last.$2, {'history': true});

      final observerScroll = find.byType(Scrollable).last;
      await t.scrollUntilVisible(
        find.textContaining('姿态/分桶上报 (0x050A)'),
        200,
        scrollable: observerScroll,
      );
      expect(find.textContaining('厂商 ID 回复 (0x8102)'), findsOneWidget);
      expect(find.textContaining('专注模式 (0x0204 · 0x0A)'), findsOneWidget);

      await scrollAndTap(t, find.byTooltip('清空事件流'));
      expect(d.calls.last.$1, 'clearLog');

      await t.scrollUntilVisible(
        find.text('Oplus 录音通道 (079B)'),
        200,
        scrollable: observerScroll,
      );
      expect(find.text('Oplus 主控制通道 (079A)'), findsOneWidget);
      expect(find.text('Oplus 录音通道 (079B)'), findsOneWidget);

      await t.scrollUntilVisible(
        find.text('翻译音频焦点'),
        200,
        scrollable: observerScroll,
      );
      expect(find.text('翻译音频焦点'), findsOneWidget);
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'upgraded probes surface opt-in bass/personal/voiceCommand and decode readings',
    (t) async {
      final d = Harness()..show();
      d.device['capabilities'] = [7, 26, 30, 38, 49, 61, 64, 66];
      d.device['discovery'] = {
        'scannedAt': 1723000000000,
        'items': [
          {
            'key': 'boost',
            'status': 'ok',
            'bit': 38,
            'cmd': 0x124,
            'code': 0,
            'response': 'FB 05 00',
            'elapsedMs': 21,
          },
          {
            'key': 'personal',
            'status': 'ok',
            'bit': 26,
            'cmd': 0x11a,
            'code': 0,
            'response': '01',
            'elapsedMs': 19,
          },
          {
            'key': 'voiceCommand',
            'status': 'ok',
            'bit': 7,
            'cmd': 0x10d,
            'code': 0,
            'request': '01 19',
            'response': '01 19 00',
            'elapsedMs': 24,
          },
          {
            'key': 'gameSound',
            'status': 'ok',
            'bit': 49,
            'cmd': 0x12b,
            'code': 0,
            'response': '00 01 03',
            'elapsedMs': 22,
            'readOnly': true,
          },
          {
            'key': 'tapLevel',
            'status': 'ok',
            'bit': 61,
            'cmd': 0x133,
            'code': 0,
            'response': '02',
            'elapsedMs': 18,
            'readOnly': true,
          },
          {
            'key': 'leBroadcast',
            'status': 'ok',
            'bit': 64,
            'cmd': 0x136,
            'code': 0,
            'response': '05',
            'elapsedMs': 20,
            'readOnly': true,
          },
        ],
      };

      String? exported;
      final messenger =
          TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
      messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
        if (call.method == 'exportDiscovery') {
          exported = jsonDecode(call.arguments as String)['content'] as String;
          return true;
        }
        return null;
      });
      addTearDown(
        () => messenger.setMockMethodCallHandler(Devices.endpoint, null),
      );

      await open(t, d);
      expect(find.text('BassWave 动态低音强度'), findsOneWidget);
      expect(find.text('个性化降噪校准'), findsOneWidget);
      expect(find.text('快捷语音指令'), findsOneWidget);

      await scrollAndTap(t, find.text('BassWave 动态低音强度'));
      expect(d.calls.last.$1, 'featureSelection');
      expect(d.calls.last.$2, {'key': 'boost', 'enabled': true});

      await scrollAndTap(t, find.text('游戏音效强化档位'));
      expect(find.textContaining('解析  当前档位 0，支持类型 3'), findsOneWidget);

      await scrollAndTap(t, find.text('导出检测报告'));
      final parsed = jsonDecode(exported!) as Data;
      final items = (parsed['items'] as List).cast<Data>();
      expect(
        items.firstWhere((i) => i['key'] == 'boost')['response'],
        'FB 05 00',
      );
      expect(
        items.firstWhere((i) => i['key'] == 'gameSound')['response'],
        '00 01 03',
      );
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'BassWave slider expands with bass switch, commits on release and fits narrow layout',
    (t) async {
      final d = Harness()
        ..show()
        ..setTextScale(enabled: true, scale: 1.35);
      (d.device['controls'] as Data)
        ..['bass'] = {
          'value': 0,
          'options': [0, 1],
        }
        ..['boost'] = {
          'value': 0,
          'options': [-5, -4, -3, -2, -1, 0, 1, 2, 3, 4, 5],
        };

      t.view.physicalSize = const Size(320, 690);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      openSoundSettings(t.element(find.byType(DashboardPage)), d);
      await t.pumpAndSettle();

      expect(find.text('低音增强'), findsOneWidget);
      expect(find.text('BassWave 动态低音'), findsOneWidget);
      expect(find.byKey(const ValueKey('boost.slider')), findsNothing);

      ((d.device['controls'] as Data)['bass'] as Data)['value'] = 1;
      d.emit();
      await t.pumpAndSettle();

      final slider = find.byKey(const ValueKey('boost.slider'));
      expect(slider, findsOneWidget);
      expect(find.text('减弱 (-5)'), findsOneWidget);
      expect(find.text('增强 (+5)'), findsOneWidget);

      await t.drag(slider, const Offset(120, 0));
      await t.pumpAndSettle();
      final changes = d.calls
          .where((c) => c.$1 == 'change' && c.$2['key'] == 'boost')
          .toList();
      expect(changes, hasLength(1));
      expect(changes.single.$2['value'], greaterThan(0));
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'capabilities viewer shows reported bits, active abilities, 71-bit matrix and redacted summary',
    (t) async {
      final d = Harness()
        ..show()
        ..setTextScale(enabled: true, scale: 1.35);
      d.activeAddress = '80:14:AF:DA:86:34';
      d.device['model'] = 'OPPO Enco Clip2';
      d.device['product'] = '06E010';
      d.device['firmware'] = '134.134.018';
      d.device['capabilities'] = [0, 1, 7, 10, 40, 47, 56, 57, 68];
      d.device['supportedEvents'] = [1, 2, 0xf1, 0xf2, 0xf4];
      d.device['sdpUuids'] = ['0000079a-d102-11e1-9b23-00025b00a5a5'];
      d.device['peers'] = [
        {'name': 'Secret Phone', 'connected': true},
      ];
      (d.device['controls'] as Data)
        ..['wear'] = {
          'value': 1,
          'options': [0, 1],
        }
        ..['voiceCommand'] = {
          'value': 0,
          'options': [0, 1],
        }
        ..['prompt'] = {
          'value': 6,
          'options': [1, 2, 3, 4, 5, 6, 7, 8, 9, 10],
        };
      d.device['discovery'] = {
        'scannedAt': 1723000000000,
        'enabled': ['voiceCommand'],
        'items': [
          {
            'key': 'spatial',
            'status': 'ok',
            'bit': 47,
            'cmd': 0x12a,
            'code': 0,
            'response': '00',
            'elapsedMs': 41,
          },
          {
            'key': 'postureCalibration',
            'status': 'timeout',
            'bit': 40,
            'cmd': 0x129,
            'elapsedMs': 1402,
            'readOnly': true,
          },
          {
            'key': 'voiceCommand',
            'status': 'ok',
            'bit': 7,
            'cmd': 0x10d,
            'code': 0,
            'request': '01 19',
            'response': '01 19 00',
            'elapsedMs': 37,
          },
        ],
      };

      String? copied;
      final messenger =
          TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
      messenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
        if (call.method == 'Clipboard.setData') {
          copied = (call.arguments as Map)['text'] as String?;
        }
        return null;
      });
      addTearDown(
        () => messenger.setMockMethodCallHandler(SystemChannels.platform, null),
      );

      await open(t, d, narrow: true);
      await scrollAndTap(t, find.text('功能位与固件能力'));

      final scroll = find.byType(Scrollable).last;
      Future<void> bringIntoView(Finder target, {double delta = 220}) async {
        await t.scrollUntilVisible(target, delta, scrollable: scroll);
        await t.ensureVisible(target);
        await t.pumpAndSettle();
      }

      expect(find.text('功能位与固件能力'), findsOneWidget);
      expect(find.text('已上报 (9)'), findsOneWidget);
      expect(find.text('全部 71 位'), findsOneWidget);

      await bringIntoView(find.text('颈椎健康姿态'));
      expect(find.text('Bit 40'), findsOneWidget);
      expect(find.textContaining('实测无响应'), findsOneWidget);
      await t.tap(find.text('颈椎健康姿态'));
      await t.pumpAndSettle();
      expect(find.textContaining('0x0126 · 0x0129'), findsOneWidget);
      expect(find.textContaining('颈椎校准状态：无响应 (1402 ms)'), findsOneWidget);

      await bringIntoView(find.text('空间音频'));
      expect(find.text('Bit 47'), findsOneWidget);
      expect(find.textContaining('实测可用'), findsOneWidget);
      await bringIntoView(find.text('批量聚合查询'));
      expect(find.text('Bit 56'), findsOneWidget);

      await bringIntoView(find.text('复制能力摘要'), delta: -250);
      await t.tap(find.text('复制能力摘要'));
      await t.pumpAndSettle();
      expect(copied, isNotNull);
      expect(copied, contains('OPPO Enco Clip2 (06E010)'));
      expect(copied, contains('Bit 40 · 颈椎健康姿态'));
      expect(copied, isNot(contains('80:14')));
      expect(copied, isNot(contains('Secret Phone')));

      await bringIntoView(find.textContaining('已生效 ('));
      await t.tap(find.textContaining('已生效 ('));
      await t.pumpAndSettle();
      await bringIntoView(find.text('提示音量'));
      expect(find.text('6 / 10'), findsOneWidget);
      await bringIntoView(find.text('快捷语音指令'));
      expect(find.textContaining('隐藏功能手动开启 · voiceCommand'), findsOneWidget);

      await bringIntoView(find.text('全部 71 位'), delta: -250);
      await t.tap(find.text('全部 71 位'));
      await t.pumpAndSettle();
      await bringIntoView(find.text('BassWave 动态低音'));
      expect(find.text('Bit 38'), findsOneWidget);
      expect(find.textContaining('未上报'), findsWidgets);

      await bringIntoView(find.textContaining('事件与通道'), delta: -350);
      await t.tap(find.textContaining('事件与通道'));
      await t.pumpAndSettle();
      await bringIntoView(find.text('已配对设备列表（已脱敏）'));
      expect(find.text('固件遥测日志（已忽略）'), findsOneWidget);
      await bringIntoView(find.text('Oplus 主控制通道 (079A)'));
      expect(t.takeException(), isNull);
    },
  );
}
