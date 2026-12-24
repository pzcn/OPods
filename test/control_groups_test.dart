import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/shared.dart' show chooseDevice;
import 'package:prism_ui/prism_ui.dart' as p;

import 'widget_test.dart' show Harness, scrollAndTap;

Future<Harness> openControls(
  WidgetTester t,
  Data controls, {
  List<Data> peers = const [],
}) async {
  final d = Harness()..show();
  d.device = {
    ...d.device,
    'controls': controls,
    'peers': peers,
    'bands': <int>[],
  };
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  await t.tap(find.text('控制'));
  await t.pumpAndSettle();
  return d;
}

void main() {
  testWidgets('posture summary excludes unknown time and other days', (
    t,
  ) async {
    final d = await openControls(t, {
      'postureMonitor': {
        'value': 1,
        'options': [0, 1],
      },
    });
    expect(find.text('颈椎健康'), findsNothing);
    final now = DateTime.now();
    final yesterday = DateTime(now.year, now.month, now.day - 1, 12);
    d.device['posture'] = {
      'calibrated': true,
      'buckets': [
        {'utc': yesterday.millisecondsSinceEpoch ~/ 1000, 'bad': 3600},
        {
          'utc': now.millisecondsSinceEpoch ~/ 1000,
          'normal': 240,
          'mild': 45,
          'bad': 15,
          'unknown': 3300,
        },
      ],
    };
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('今日低头 20%'), findsOneWidget);
    expect(find.text('已监测 5 分钟'), findsOneWidget);
    d.controls['postureMonitor']['value'] = 0;
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('监测已关闭'), findsOneWidget);
    expect(find.text('已监测 5 分钟'), findsNothing);
  });

  testWidgets('master tuning follows the reported EQ slot and custom curves', (
    t,
  ) async {
    final d = await openControls(t, {
      'eq': {
        'value': 7,
        'options': [0, 2, 7],
      },
    });
    expect(find.text('大师调音'), findsOneWidget);
    expect(find.text('均衡器与音效'), findsNothing);
    expect(find.text('预设 3'), findsOneWidget);

    // Tapping the current option in the floating menu sends no command.
    d.calls.clear();
    await t.tap(find.text('大师调音'));
    await t.pumpAndSettle();
    expect(find.byType(p.PopupMenu), findsOneWidget);
    expect(find.text('关闭'), findsOneWidget);
    await t.tap(find.text('预设 3').last);
    await t.pumpAndSettle();
    expect(d.calls, isEmpty);

    // Selecting another option sends its wire slot.
    await t.tap(find.text('大师调音'));
    await t.pumpAndSettle();
    await t.tap(find.text('预设 2'));
    await t.pumpAndSettle();
    expect(d.calls.single.$2, {'key': 'eq', 'value': 2});

    d.controls['eq']['value'] = 2;
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('预设 2'), findsOneWidget);

    // Active custom curve marks Master Tuning as Off and labels Sound Settings.
    d.device['curves'] = [
      {'id': 4, 'name': 'Studio'},
    ];
    d.controls['eq']['value'] = 4;
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('关闭'), findsOneWidget);
    expect(find.text('Studio'), findsOneWidget);
    await scrollAndTap(t, find.text('均衡器与音效'));
    expect(find.text('当前预设'), findsOneWidget);
    expect(find.text('大师调音'), findsNothing);
  });

  testWidgets('wind reduction stays directly accessible without ANC modes', (
    t,
  ) async {
    final d = await openControls(t, {
      'wind': {
        'value': 0,
        'options': [0, 1],
      },
    });
    expect(find.text('降噪控制'), findsOneWidget);
    expect(find.text('降噪强度'), findsNothing);
    expect(find.text('大师调音'), findsNothing);
    await t.tap(find.text('抗风噪'));
    await t.pumpAndSettle();
    expect(d.calls.last.$2, {'key': 'wind', 'value': 1});
  });

  testWidgets(
    'device summary opens live details and invalidates on disconnect',
    (t) async {
      final d = await openControls(t, {
        'codec': {'value': 8, 'options': <int>[]},
      });
      for (final label in ['声音', '操控与佩戴', '连接与查找', '产品 ID']) {
        expect(find.text(label), findsNothing);
      }
      await t.tap(find.text('Enco X3'));
      await t.pumpAndSettle();
      for (final label in ['耳机信息', '产品 ID', '101.101', 'LHDC V5']) {
        expect(find.text(label), findsOneWidget);
      }
      d.phase = 'idle';
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('连接已变化，请返回后重新打开'), findsOneWidget);
      expect(find.text('101.101'), findsNothing);
    },
  );

  testWidgets('earbuds with only a long-press cycle show its controls inline', (
    t,
  ) async {
    await openControls(t, {
      'cycleRight': {
        'value': 7,
        'options': [3, 5, 6, 7],
      },
    });
    expect(find.text('降噪控制'), findsNothing);
    expect(find.text('操控与佩戴'), findsOneWidget);
    expect(find.text('耳机手势'), findsNothing);
    expect(find.text('右耳长按切换模式'), findsOneWidget);
  });

  testWidgets('spatial audio uses a switch or menu without an empty EQ page', (
    t,
  ) async {
    final d = await openControls(t, {
      'surround': {
        'value': 0,
        'options': [0, 1],
      },
    });
    expect(find.text('均衡器与音效'), findsNothing);
    await t.tap(find.text('环绕音效'));
    await t.pumpAndSettle();
    expect(d.calls.last.$2, {'key': 'surround', 'value': 1});
    d.setPeers(
      [],
      extraControls: {
        'spatial': {
          'value': 1,
          'options': [0, 1, 2],
        },
      },
    );
    await t.pumpAndSettle();
    expect(find.text('空间音频'), findsOneWidget);
    expect(find.text('固定声场'), findsOneWidget);
    await t.tap(find.text('固定声场'));
    await t.pumpAndSettle();
    expect(find.byType(p.PopupMenu), findsOneWidget);
    expect(
      t
          .getRect(find.byType(p.PopupMenu))
          .overlaps(t.getRect(find.text('空间音频'))),
      isFalse,
    );
    await t.tap(find.text('头部追踪'));
    await t.pumpAndSettle();
    expect(d.calls.last.$2, {'key': 'spatial', 'value': 2});
    expect(find.text('均衡器与音效'), findsNothing);
  });

  testWidgets(
    'one multipoint row opens the switch and paired devices without writing',
    (t) async {
      final d = await openControls(
        t,
        {
          'dual': {
            'value': 1,
            'options': [0, 1],
          },
        },
        peers: [
          {'name': 'Phone', 'local': true, 'connected': true},
          {'name': 'Notebook', 'connected': false},
        ],
      );
      d.calls.clear();
      expect(find.text('多设备连接'), findsOneWidget);
      expect(find.byType(p.Switch), findsNothing);
      expect(find.text('已连接 1 台'), findsOneWidget);
      await scrollAndTap(t, find.text('多设备连接'));
      expect(d.calls, isEmpty);
      expect(find.text('Notebook'), findsOneWidget);
      await scrollAndTap(t, find.text('允许同时连接'));
      expect(d.calls.single.$2, {'key': 'dual', 'value': 0});
    },
  );

  testWidgets('multipoint remains usable when only the switch is reported', (
    t,
  ) async {
    final d = await openControls(t, {
      'dual': {
        'value': 0,
        'options': [0, 1],
      },
    });
    expect(find.text('已关闭'), findsOneWidget);
    await scrollAndTap(t, find.text('多设备连接'));
    expect(find.text('已配对设备'), findsNothing);
    await scrollAndTap(t, find.text('允许同时连接'));
    expect(d.calls.last.$2, {'key': 'dual', 'value': 1});
  });

  testWidgets('peer-only firmware has no multipoint switch', (t) async {
    await openControls(
      t,
      {},
      peers: [
        {'name': 'Phone', 'local': true, 'connected': true},
      ],
    );
    await scrollAndTap(t, find.text('多设备连接'));
    expect(find.text('Phone'), findsOneWidget);
    expect(find.byType(p.Switch), findsNothing);
  });

  testWidgets('opening the pairing sheet twice authorizes just once', (
    t,
  ) async {
    final d = await openControls(t, {});
    final context = t.element(find.byType(AppShell));
    d.sent.clear();
    final first = chooseDevice(context, d);
    final second = chooseDevice(context, d);
    await t.pumpAndSettle();
    expect(d.sent, ['authorize']);
    expect(find.byType(p.SheetDragHandle), findsOneWidget);
    await t.binding.handlePopRoute();
    await t.pumpAndSettle();
    await Future.wait([first, second]);
  });

  testWidgets(
    'ringing still requires confirmation and cannot target another session',
    (t) async {
      final d = await openControls(t, {
        'ring': {
          'value': 0,
          'options': [0, 1],
        },
      });
      await scrollAndTap(t, find.text('查找耳机'));
      expect(find.text('确认已摘下双耳？'), findsOneWidget);
      expect(d.sent, isNot(contains('change')));
      d.show(isClip: true);
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('已摘下，播放'), findsNothing);
      await t.tap(find.byKey(const ValueKey('taskClose')));
      await t.pumpAndSettle();
      expect(d.sent, isNot(contains('change')));
      expect(t.takeException(), isNull);
    },
  );

  testWidgets(
    'control layout places posture and white noise under listening health and lifts golden sound, game audio and prompt out of EQ',
    (t) async {
      final d = await openControls(t, {
        'eq': {
          'value': 2,
          'options': [0, 2, 7],
        },
        'golden': {
          'value': 1,
          'options': [0, 1],
        },
        'game': {
          'value': 0,
          'options': [0, 1],
        },
        'gameAudio': {
          'value': 1,
          'options': [0, 1],
        },
        'prompt': {
          'value': 80,
          'options': [0, 20, 40, 60, 80, 100],
        },
        'boost': {
          'value': 2,
          'options': [-2, -1, 0, 1, 2],
        },
        'postureMonitor': {
          'value': 1,
          'options': [0, 1],
        },
      });
      d.device['posture'] = {'calibrated': true, 'buckets': const <Data>[]};
      d.emit();
      await t.pumpAndSettle();

      // Header order: 听音健康 -> 颈椎健康 -> 白噪音与专注.
      final listeningY = t.getTopLeft(find.text('听音健康')).dy;
      final postureY = t.getTopLeft(find.text('颈椎健康')).dy;
      final whiteNoiseY = t.getTopLeft(find.text('白噪音与专注')).dy;
      expect(listeningY, lessThan(postureY));
      expect(postureY, lessThan(whiteNoiseY));

      // Sound section contains Master Tuning popup (with 关闭), Golden Sound row, and Game Audio.
      final down = find
          .byWidgetPredicate(
            (w) => w is Scrollable && w.axisDirection == AxisDirection.down,
          )
          .first;
      await t.scrollUntilVisible(find.text('大师调音'), 200, scrollable: down);
      expect(find.text('大师调音'), findsOneWidget);

      d.calls.clear();
      await scrollAndTap(t, find.text('大师调音'));
      expect(find.byType(p.PopupMenu), findsOneWidget);
      await t.tap(find.text('关闭'));
      await t.pumpAndSettle();
      expect(d.calls.single.$2, {'key': 'eq', 'value': 0});

      await t.scrollUntilVisible(find.text('黄金听感'), 200, scrollable: down);
      expect(find.text('黄金听感'), findsOneWidget);
      await t.scrollUntilVisible(find.text('游戏音效强化'), 200, scrollable: down);
      expect(find.text('游戏音效强化'), findsOneWidget);

      // Prompt volume slider lives under 操控与佩戴, outside 均衡器与音效.
      await t.scrollUntilVisible(find.text('耳机提示音'), 200, scrollable: down);
      expect(find.text('耳机提示音'), findsOneWidget);

      // 均衡器与音效 contains BassWave™动态低音 only, not Golden Sound / White Noise / Prompt / Game Audio.
      await t.scrollUntilVisible(find.text('均衡器与音效'), -200, scrollable: down);
      await scrollAndTap(t, find.text('均衡器与音效'));
      expect(find.text('BassWave™动态低音'), findsOneWidget);
      expect(find.text('黄金听感'), findsNothing);
      expect(find.text('白噪音与专注'), findsNothing);
      expect(find.text('耳机提示音'), findsNothing);
      expect(find.text('游戏音效强化'), findsNothing);
    },
  );
}
