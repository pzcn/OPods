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
      d.env.addAll({'allowed': false, 'notices': true});
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();
      await t.tap(find.byTooltip('设置'));
      await t.pumpAndSettle();
      expect(find.text('后台自动感知'), findsNothing);
      expect(find.text('补充电量读数'), findsNothing);
      expect(find.text('2 副'), findsOneWidget);
      await scrollAndTap(t, find.text('连接设置'));
      await scrollAndTap(t, find.text('补充电量读数'));
      expect(d.calls.last.$1, 'fastPair');
      expect(d.calls.last.$2, {'value': true});
      await scrollAndTap(t, find.text('后台自动感知'));
      expect(d.autoConnect, isFalse);
      expect(d.calls.last.$1, 'companionSync');
      await t.tap(find.byTooltip('返回'));
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('需要授权'));
      expect(find.text('权限与后台'), findsOneWidget);
      expect(find.text('后台自动感知'), findsNothing);
      await scrollAndTap(t, find.text('附近设备'));
      expect(d.calls.last.$2['target'], 'app');
      expect(t.takeException(), isNull);
    },
  );
}
