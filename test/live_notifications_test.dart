import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/notifications.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import 'widget_test.dart' show Harness, scrollAndTap;

class _AdaptiveDevice extends Harness {
  @override
  Map<String, String> get notifActionLabels => const {'anc': '自适应'};
}

Future<void> _open(WidgetTester t, Harness d, {bool compact = false}) async {
  t.view.physicalSize = compact ? const Size(320, 690) : const Size(412, 915);
  t.view.devicePixelRatio = 1;
  addTearDown(t.view.resetPhysicalSize);
  addTearDown(t.view.resetDevicePixelRatio);
  if (compact) {
    t.platformDispatcher.platformBrightnessTestValue = Brightness.dark;
    t.platformDispatcher.textScaleFactorTestValue = 1.4;
    addTearDown(t.platformDispatcher.clearPlatformBrightnessTestValue);
    addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
  }
  await t.pumpWidget(OPods(source: d));
  await t.pumpAndSettle();
  t
      .state<NavigatorState>(find.byType(Navigator))
      .push(
        MaterialPageRoute<void>(
          builder: (_) => LiveNotificationSettingsPage(d: d),
        ),
      );
  await t.pumpAndSettle();
}

Future<void> _tap(WidgetTester t, Finder target) async {
  await t.tap(target);
  await t.pumpAndSettle();
}

Future<void> _choose(WidgetTester t, String title, String value) async {
  await scrollAndTap(t, find.text(title));
  final menu = find.byType(p.PopupMenu);
  expect(menu, findsOneWidget);
  expect(find.byType(BottomSheet), findsNothing);
  expect(
    t.widget<p.PopupMenu>(menu).items.where((i) => i.checked == true),
    hasLength(1),
  );
  final option = find.descendant(of: menu, matching: find.text(value));
  await Scrollable.ensureVisible(t.element(option), alignment: .5);
  await t.pumpAndSettle();
  await _tap(t, option);
  expect(menu, findsNothing);
}

void main() {
  testWidgets(
    'the simulated noise cycle follows device modes without a real change',
    (t) async {
      final d = _AdaptiveDevice()..show();
      d.controls['anc'] = {
        'value': 7,
        'options': [1, 7, 10, 6],
      };
      await _open(t, d);
      await _tap(t, find.byTooltip('展开预览'));
      for (final (button, result) in [
        ('自适应', '自适应'),
        ('人声增强', '人声增强'),
        ('关闭通透', '降噪已关闭'),
        ('智能降噪', '智能降噪'),
      ]) {
        await _tap(t, find.text(button));
        expect(find.text('Enco X3 · $result'), findsOneWidget);
        if (button == '关闭通透') {
          expect(find.text('通透已关闭'), findsOneWidget);
        }
      }
      expect(d.value('anc'), 7);
      expect(d.sent, isNot(contains('change')));
      await _tap(t, find.byTooltip('返回'));
    },
  );

  testWidgets(
    'expanded demo pauses, simulates controls and never writes to a device',
    (t) async {
      final d = Harness()
        ..show()
        ..phase = 'idle';
      d.updateNotification(
        codec: true,
        progress: true,
        actions: ['game', 'anc', 'wind', 'spatial'],
      );
      await _open(t, d, compact: true);
      final before = d.calls.length;
      await _tap(t, find.byKey(const ValueKey('livePreviewToggle')));
      await t.pump(const Duration(seconds: 6));
      expect(find.text('演示 · 连接成功'), findsOneWidget);
      expect(find.text('OPods · LHDC V5'), findsOneWidget);
      expect(find.text('开启抗风噪'), findsOneWidget);
      expect(find.text('固定声场'), findsNothing);
      expect(find.byType(LinearProgressIndicator), findsOneWidget);
      await _tap(t, find.text('通透'));
      expect(find.text('Enco X3 · 通透'), findsOneWidget);
      expect(find.text('关闭通透'), findsOneWidget);
      await _tap(t, find.text('开启低延迟'));
      expect(find.text('低延迟开启'), findsOneWidget);
      expect(find.text('关闭低延迟'), findsOneWidget);
      for (var i = 0; i < 4; i++) {
        await _tap(t, find.byTooltip('下一个场景'));
      }
      expect(find.text('右耳电量不足'), findsOneWidget);
      expect(find.text('右耳10%'), findsOneWidget);
      await _tap(t, find.byTooltip('下一个场景'));
      await _tap(t, find.byTooltip('下一个场景'));
      expect(find.text('耳机正在响铃'), findsOneWidget);
      expect(find.byType(LinearProgressIndicator), findsNothing);
      expect(find.text('开启低延迟'), findsNothing);
      await _tap(t, find.text('停止响铃'));
      expect(find.text('已停止响铃'), findsOneWidget);
      expect(find.text('停止响铃'), findsNothing);
      await _tap(t, find.byTooltip('收起预览'));
      expect(d.calls.length, before);
      expect(t.takeException(), isNull);
      await _tap(t, find.byTooltip('返回'));
    },
  );

  testWidgets(
    'channel repair and last promotion remain distinct while hidden',
    (t) async {
      final d = Harness()
        ..show()
        ..phase = 'connected';
      d.updateNotification(live: true);
      d.env.addAll({
        'promotable': true,
        'channelImportance': 1,
        'liveStatus': 'minimum',
        'liveLastStatus': 'promoted',
        'liveLastAt': DateTime(2026, 2, 13, 8, 14, 20).millisecondsSinceEpoch,
      });
      await _open(t, d, compact: true);
      await scrollAndTap(t, find.text('通知重要性过低'));
      expect(d.calls.last.$2['target'], 'channel');
      d.env.addAll({'channelImportance': 3, 'liveStatus': 'inApp'});
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('在 OPods 内隐藏'), findsOneWidget);
      expect(find.textContaining('08:14:20 · 已提升为实时通知'), findsOneWidget);
      expect(find.text('通知重要性过低'), findsNothing);
      expect(t.takeException(), isNull);
      await _tap(t, find.byTooltip('返回'));
    },
  );

  testWidgets('one quick actions page configures both notification surfaces', (
    t,
  ) async {
    final d = Harness()..show();
    d.phase = 'idle';
    await _open(t, d, compact: true);
    expect(find.text('快捷操作'), findsNothing);
    await _tap(t, find.byTooltip('返回'));
    await _tap(t, find.byTooltip('设置'));
    await scrollAndTap(t, find.text('快捷操作'));
    expect(find.text('通透'), findsOneWidget);
    expect(find.text('开启低延迟'), findsOneWidget);
    expect(find.text('刷新状态'), findsNothing);
    await scrollAndTap(t, find.text('空间音频'));
    await scrollAndTap(t, find.text('抗风噪'));
    expect(d.calls.last.$2, {
      'notifActions': ['anc', 'game', 'spatial', 'wind'],
    });
    expect(find.text('备用'), findsOneWidget);
    expect(d.visibleNotifActions, ['anc', 'game', 'spatial']);
    await scrollAndTap(t, find.text('低延迟'));
    expect(d.visibleNotifActions, ['anc', 'spatial', 'wind']);
    expect(d.liveEnabled, isFalse);
    await _tap(t, find.byTooltip('返回'));
    await scrollAndTap(t, find.text('通知栏'));
    expect(find.text('快捷操作'), findsNothing);
    expect(find.text('开启抗风噪'), findsOneWidget);
    expect(find.text('开启低延迟'), findsNothing);
    await _tap(t, find.byTooltip('恢复默认设置'));
    expect(d.visibleNotifActions, ['anc', 'spatial', 'wind']);
    await _tap(t, find.byTooltip('返回'));
    await scrollAndTap(t, find.text('快捷操作'));
    await _tap(t, find.byTooltip('恢复默认设置'));
    expect(d.notifActions, ['anc', 'game']);
    await scrollAndTap(t, find.text('低延迟'));
    await scrollAndTap(t, find.text('降噪控制'));
    expect(d.visibleNotifActions, isEmpty);
    expect(find.text('未选择快捷操作'), findsOneWidget);
    expect(t.takeException(), isNull);
    await _tap(t, find.byTooltip('返回'));
  });

  testWidgets('the demo can end, hide and replay without posting anything', (
    t,
  ) async {
    final d = Harness()..show();
    await _open(t, d);
    expect(d.liveEnabled, isFalse);
    expect(find.text('演示 · 连接成功'), findsOneWidget);
    expect(find.text('76%'), findsOneWidget);
    await t.pump(const Duration(seconds: 2));
    await t.pumpAndSettle();
    expect(find.text('60%'), findsOneWidget);
    await _tap(t, find.byTooltip('下一个场景'));
    expect(find.text('智能降噪'), findsOneWidget);
    await _tap(t, find.byTooltip('下一个场景'));
    expect(find.text('66%'), findsOneWidget);
    for (final text in ['右耳10%', '双耳充电', '耳机响铃', '手机响铃']) {
      await _tap(t, find.byTooltip('下一个场景'));
      expect(find.text(text), findsOneWidget);
    }
    await _tap(t, find.byTooltip('下一个场景'));
    expect(find.text('演示 · 无提醒时自动隐藏'), findsOneWidget);
    expect(find.text('66%'), findsNothing);
    await t.pump(const Duration(seconds: 10));
    await _tap(t, find.byTooltip('重新演示'));
    expect(find.text('演示 · 连接成功'), findsOneWidget);
    expect(d.sent, isNot(contains('notification')));
    await _tap(t, find.byTooltip('返回'));
  });

  testWidgets('pin controls and the idle preview follow the chosen policy', (
    t,
  ) async {
    final d = Harness()..show();
    d.env['promotable'] = true;
    await _open(t, d);
    await _tap(t, find.text('启用实时通知'));
    expect(find.text('模拟设备仅供预览'), findsOneWidget);
    await _choose(t, '常驻显示', '连接期间');
    expect(d.liveOptions.pin, 'connected');
    expect(find.text('演示 · 连接期间常驻'), findsOneWidget);
    await _choose(t, '常驻内容', '降噪控制');
    expect(d.liveOptions.content, 'anc');
    expect(find.text('智能降噪'), findsOneWidget);
    await _choose(t, '常驻内容', '仅图标');
    expect(d.liveOptions.content, 'icon');
    expect(find.text('智能降噪'), findsNothing);
    await _choose(t, '常驻显示', '关闭');
    expect(find.text('常驻内容'), findsNothing);
    expect(d.liveEnabled, isTrue);
    await _choose(t, '提示时长', '10 秒');
    await scrollAndTap(t, find.text('仅亮屏提示'));
    await scrollAndTap(t, find.text('应用内隐藏'));
    expect(d.liveOptions.duration, 10);
    expect(d.liveOptions.enabled('screenOnly'), isFalse);
    expect(d.liveOptions.enabled('hideInApp'), isFalse);
    expect(d.calls.last.$2, {'liveOptions': d.liveOptions.toJson()});
    await _tap(t, find.byTooltip('返回'));
  });

  testWidgets('large text on a narrow display keeps all event groups usable', (
    t,
  ) async {
    final d = Harness()..show();
    await _open(t, d, compact: true);
    await scrollAndTap(t, find.text('电量与充电'));
    expect(find.byType(BottomSheet), findsNothing);
    expect(find.text('每下降 10%'), findsOneWidget);
    await _choose(t, '电量变化', '每次变化');
    await _choose(t, '双耳电量差异', '相差 30%');
    await scrollAndTap(t, find.text('耳机低电量'));
    expect(d.liveOptions.step, 1);
    expect(d.liveOptions.gap, 30);
    expect(d.liveOptions.enabled('low'), isFalse);
    expect(d.lowAlert, isTrue);
    await _tap(t, find.byTooltip('返回'));
    expect(find.text('每次变化'), findsOneWidget);
    for (final (group, event, key, enabled) in [
      ('连接与佩戴', '佩戴状态变化', 'wear', true),
      ('操作反馈', '音频编码变化', 'codec', true),
      ('特殊提醒', '耳机掉落', 'drop', false),
    ]) {
      await scrollAndTap(t, find.text(group));
      await scrollAndTap(t, find.text(event));
      expect(d.liveOptions.enabled(key), enabled);
      await _tap(t, find.byTooltip('返回'));
    }
    expect(d.fallAlert, isTrue);
    expect(d.notifCodec, isFalse);
    expect(t.takeException(), isNull);
    await _tap(t, find.byTooltip('返回'));
  });

  testWidgets('permission shortcut opens the specific blocked setting', (
    t,
  ) async {
    final d = Harness()..show();
    d.env.addAll({
      'notices': false,
      'channelBlocked': true,
      'promotable': false,
    });
    await _open(t, d);
    await _tap(t, find.text('启用实时通知'));
    expect(find.text('请检查系统权限'), findsOneWidget);
    for (final (label, target, field) in [
      ('应用通知已关闭', 'notices', 'notices'),
      ('耳机通知渠道已关闭', 'channel', 'channelBlocked'),
      ('未允许实时通知', 'live', 'promotable'),
    ]) {
      await _tap(t, find.text(label));
      expect(d.calls.last.$1, 'settings');
      expect(d.calls.last.$2['target'], target);
      d.env[field] = field != 'channelBlocked';
      d.emit();
      await t.pumpAndSettle();
      expect(find.text(label), findsNothing);
    }
    expect(find.text('请检查系统权限'), findsNothing);
    await scrollAndTap(t, find.text('实时通知权限'));
    expect(d.calls.last.$2['target'], 'live');
    await _tap(t, find.byTooltip('返回'));
  });

  testWidgets(
    'an older Android version can preview but cannot enable live updates',
    (t) async {
      final d = Harness()..show();
      d.env['api'] = 35;
      await _open(t, d);
      expect(find.text('需要 Android 16 及以上'), findsOneWidget);
      expect(find.text('实时通知权限'), findsNothing);
      await _tap(t, find.text('启用实时通知'));
      expect(d.liveEnabled, isFalse);
      expect(d.sent, isNot(contains('notification')));
      await _tap(t, find.byTooltip('返回'));
    },
  );

  testWidgets('verified devices only offer feedback for available controls', (
    t,
  ) async {
    final d = Harness()
      ..show(isClip: true)
      ..phase = 'connected';
    await _open(t, d);
    await scrollAndTap(t, find.text('操作反馈'));
    expect(find.text('降噪控制'), findsNothing);
    expect(find.text('降噪强度'), findsNothing);
    expect(find.text('空间音频'), findsNothing);
    expect(find.text('低延迟'), findsOneWidget);
    await _tap(t, find.byTooltip('返回'));
    await _tap(t, find.byTooltip('返回'));
  });

  testWidgets(
    'settings hides Live Updates on unsupported systems and flags missing permission',
    (t) async {
      final d = Harness()..show();
      d.env['api'] = 35;
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      await _tap(t, find.text('设置'));
      expect(find.text('实时通知'), findsNothing);

      // Android 16 without promotion capability or system settings entry stays hidden.
      d.env['api'] = 36;
      d.env['liveSupported'] = false;
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('实时通知'), findsNothing);

      // Supported Android 16 device shows menu and highlights blocked permission.
      d.env['liveSupported'] = true;
      d.env['promotable'] = false;
      d.updateNotification(live: true);
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('实时通知'), findsOneWidget);
      expect(find.text('需要权限'), findsOneWidget);

      d.env['promotable'] = true;
      d.emit();
      await t.pumpAndSettle();
      expect(find.text('已开启'), findsOneWidget);
      expect(find.text('需要权限'), findsNothing);
    },
  );

  testWidgets(
    'device compatibility hint adapts to OEM brand and opens full breakdown sheet',
    (t) async {
      final d = Harness()..show();
      d.env['brand'] = 'xiaomi redmi';
      d.env['promotable'] = true;
      await _open(t, d);

      await scrollAndTap(t, find.text('各品牌系统兼容说明'));
      expect(find.textContaining('小米 / Redmi · 当前设备'), findsOneWidget);
      expect(find.textContaining('Shizuku'), findsAtLeastNWidgets(1));
      expect(find.textContaining('ColorOS 16'), findsOneWidget);
      expect(find.textContaining('One UI 8'), findsOneWidget);
      expect(find.textContaining('MagicOS 10'), findsOneWidget);
      expect(find.textContaining('OriginOS 6'), findsOneWidget);
      expect(find.textContaining('HarmonyOS'), findsOneWidget);
      await t.binding.handlePopRoute();
      await t.pumpAndSettle();
      expect(find.textContaining('Shizuku'), findsOneWidget);
      expect(t.takeException(), isNull);
      await _tap(t, find.byTooltip('返回'));
    },
  );
}
