import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/diagnostics.dart';

import 'widget_test.dart' show Harness, scrollAndTap;

class _Paired extends Harness {
  @override
  List<Data> get savedDevices => const [
    {'address': 'first', 'name': 'Enco X3', 'companion': true},
    {'address': 'second', 'name': 'Enco Clip2', 'companion': false},
  ];

  @override
  Data get selectedSavedDevice => savedDevices.first;
}

void main() {
  test('permission summary only flags confirmed restrictions in use', () {
    final d = _Paired()
      ..show()
      ..phase = 'idle';
    d.env.addAll({'notices': true, 'promotable': false});
    expect(permissionAlert(d), isNull);
    d.updateNotification(live: true);
    expect(permissionAlert(d), '检查实时更新');
    d.env['promotable'] = true;
    d.env['channelBlocked'] = true;
    expect(permissionAlert(d), '通知已关闭');
    d.env['channelBlocked'] = false;
    d.env['restricted'] = true;
    expect(permissionAlert(d), '后台受限');
    d.setAutoConnect(false);
    expect(permissionAlert(d), isNull);
    d.env['allowed'] = false;
    expect(permissionAlert(d), '需要授权');
    d.dispose();
  });

  testWidgets(
    'connection switches have one home and permissions offer a repair',
    (t) async {
      t.view.physicalSize = const Size(320, 690);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      final d = _Paired()
        ..show()
        ..phase = 'idle';
      d.env.addAll({'allowed': false, 'enabled': false, 'notices': true});
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      await t.tap(find.byTooltip('设置'));
      await t.pumpAndSettle();
      expect(find.text('后台自动感知'), findsNothing);
      expect(find.text('补充电量读数'), findsNothing);
      expect(find.text('耳机管理'), findsNothing);
      expect(find.text('连接设置'), findsNothing);
      expect(find.text('权限与后台'), findsNothing);
      expect(find.text('2 副'), findsNothing);
      await scrollAndTap(t, find.text('连接与后台'));
      expect(find.byTooltip('刷新诊断'), findsOneWidget);
      expect(find.text('系统蓝牙'), findsNothing);
      expect(find.text('系统监听状态'), findsNothing);
      expect(find.text('厂商自启动管理'), findsNothing);
      expect(
        t.getTopLeft(find.text('补充电量读数')).dy,
        lessThan(t.getTopLeft(find.text('连接诊断')).dy),
      );
      await scrollAndTap(t, find.text('补充电量读数'));
      expect(d.calls.last.$1, 'fastPair');
      expect(d.calls.last.$2, {'value': true});
      await scrollAndTap(t, find.text('后台自动感知'));
      expect(d.autoConnect, isFalse);
      expect(d.calls.last.$1, 'companionSync');
      expect(find.text('打开应用时仍会尝试连接'), findsOneWidget);
      await t.tap(find.byTooltip('返回'));
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('需要授权'));
      expect(find.text('连接与后台'), findsOneWidget);
      expect(find.text('后台自动感知'), findsOneWidget);
      await scrollAndTap(t, find.text('附近设备'));
      expect(d.calls.last.$2['target'], 'app');
      expect(t.takeException(), isNull);
    },
  );

  testWidgets('connection checks work before adding earbuds in English', (
    t,
  ) async {
    t.view.physicalSize = const Size(320, 690);
    t.view.devicePixelRatio = 1;
    t.platformDispatcher.textScaleFactorTestValue = 1.3;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
    final d = Harness()
      ..setLanguage('en')
      ..env = {'api': 36, 'enabled': true, 'allowed': true, 'notices': true};
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.byTooltip('Settings'));
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('Connections & background'));
    expect(find.byTooltip('Refresh diagnostics'), findsOneWidget);
    expect(find.text('Auto-connect'), findsOneWidget);
    await scrollAndTap(t, find.text('Add earbuds'));
    expect(d.sent.last, 'authorize');
    expect(t.takeException(), isNull);
  });

  testWidgets('only the next applicable connection repair is shown', (t) async {
    final d = _Paired()
      ..show()
      ..phase = 'idle';
    d.env.addAll({'enabled': false, 'registered': false, 'notices': true});
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.byTooltip('设置'));
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('连接与后台'));
    expect(find.text('后台监听失败'), findsNothing);
    await scrollAndTap(t, find.text('系统蓝牙'));
    expect(d.calls.last.$2['target'], 'bluetooth');

    d.env['enabled'] = true;
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('系统蓝牙'), findsNothing);
    await scrollAndTap(t, find.text('后台监听失败'));
    expect(d.calls.last.$1, 'companionSync');
    expect(d.calls.last.$2, isEmpty);

    d.env['registered'] = true;
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('后台监听失败'), findsNothing);
    expect(find.text('伴随设备绑定'), findsNothing);
    await scrollAndTap(t, find.text('连接诊断'));
    expect(find.text('已绑定'), findsOneWidget);
    expect(find.text('已注册'), findsOneWidget);
    expect(find.text('暂无后台记录'), findsOneWidget);
    expect(find.text('最近连接失败'), findsNothing);
  });

  testWidgets('notification repairs follow the active system restriction', (
    t,
  ) async {
    final d = _Paired()
      ..show()
      ..phase = 'idle';
    d.env.addAll({
      'notices': false,
      'channelImportance': 1,
      'promotable': false,
    });
    d.updateNotification(live: true);
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.byTooltip('设置'));
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('连接与后台'));
    expect(find.text('实时更新'), findsNothing);
    await scrollAndTap(t, find.text('耳机通知'));
    expect(d.calls.last.$2['target'], 'notices');

    d.env['notices'] = true;
    d.emit();
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('重要性过低'));
    expect(d.calls.last.$2['target'], 'channel');

    d.env['channelImportance'] = 3;
    d.emit();
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('实时更新'));
    expect(d.calls.last.$2['target'], 'live');

    d.updateNotification(live: false);
    await t.pumpAndSettle();
    expect(find.text('实时更新'), findsNothing);
    d.env.addAll({'api': 30, 'companionSupported': false});
    d.updateNotification(live: true);
    await t.pumpAndSettle();
    expect(find.text('实时更新'), findsNothing);
    expect(find.text('附近设备'), findsNothing);
    await scrollAndTap(t, find.text('连接诊断'));
    expect(find.text('伴随设备绑定'), findsNothing);
  });
}
