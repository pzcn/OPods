import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/device_controls.dart';
import 'package:opods/ui/shared.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import 'widget_test.dart' show Harness;

Future<BuildContext> _mount(
  WidgetTester tester,
  Harness devices, {
  Size size = const Size(390, 844),
  double textScale = 1,
}) async {
  tester.view.physicalSize = size;
  tester.view.devicePixelRatio = 1;
  tester.platformDispatcher.textScaleFactorTestValue = textScale;
  addTearDown(tester.view.resetPhysicalSize);
  addTearDown(tester.view.resetDevicePixelRatio);
  addTearDown(tester.platformDispatcher.clearTextScaleFactorTestValue);
  await tester.pumpWidget(OPods(source: devices));
  await tester.pumpAndSettle();
  return tester.element(find.byType(AppShell));
}

void main() {
  testWidgets('rapid repeated sheet requests open only one dismissible sheet', (
    tester,
  ) async {
    final devices = Harness()..show();
    final context = await _mount(tester, devices);

    void open() => sheet(context, devices, '选择测试', (_) => [const Text('可选内容')]);
    open();
    open();
    await tester.pumpAndSettle();

    expect(find.text('选择测试', skipOffstage: false), findsOneWidget);
    expect(find.byType(p.SheetDragHandle, skipOffstage: false), findsOneWidget);
    await tester.tap(find.byTooltip('关闭'));
    // The page becomes current as soon as pop starts, before the old modal
    // has left the overlay. Reopening in that interval must be ignored.
    open();
    await tester.pump(const Duration(milliseconds: 20));
    expect(find.byType(p.SheetDragHandle, skipOffstage: false), findsOneWidget);
    await tester.pumpAndSettle();
    expect(find.text('选择测试'), findsNothing);

    // Closing releases the guard, so the same entry remains usable.
    open();
    await tester.pumpAndSettle();
    expect(find.text('选择测试'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets('gesture title and trailing value open the same checked menu', (
    tester,
  ) async {
    final devices = Harness()..show();
    final context = await _mount(tester, devices);
    openGestureSettings(context, devices);
    await tester.pumpAndSettle();

    expect(find.text('耳机手势'), findsOneWidget);
    expect(find.byType(p.SheetDragHandle), findsNothing);
    expect(
      ModalRoute.of(tester.element(find.text('双击'))),
      isA<MaterialPageRoute<void>>(),
    );

    final menu = find.byType(p.PopupMenu);
    final anchor = find.ancestor(
      of: find.text('播放 / 暂停'),
      matching: find.byType(p.PopupAnchor),
    );
    expect(tester.widget<p.PopupAnchor>(anchor).bare, isTrue);
    expect(
      tester.getRect(anchor).left,
      greaterThan(tester.getRect(find.text('双击')).right),
    );

    await tester.tap(find.text('双击'));
    await tester.pumpAndSettle();
    expect(menu, findsOneWidget);
    expect(find.byType(p.SheetDragHandle), findsNothing);
    final options = tester.widget<p.PopupMenu>(menu).items;
    expect(
      options.where((item) => item.checked == true).single.label,
      '播放 / 暂停',
    );
    await tester.tapAt(const Offset(8, 8));
    await tester.pumpAndSettle();
    expect(menu, findsNothing);
    expect(find.text('双击'), findsOneWidget);

    await tester.tap(anchor);
    await tester.pumpAndSettle();
    await tester.tap(find.descendant(of: menu, matching: find.text('播放 / 暂停')));
    await tester.pumpAndSettle();
    expect(menu, findsNothing);
    final writes = devices.calls.where((call) => call.$1 == 'change');
    expect(writes, isEmpty);

    await tester.tap(anchor);
    await tester.pumpAndSettle();
    await tester.tap(find.text('语音助手'));
    await tester.pumpAndSettle();
    expect(writes.single.$2, {'key': 'gesture.1.1.2', 'value': 3});
    expect(menu, findsNothing);
    expect(find.text('双击'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'device choices reject stale actions and stay read-only when fixed',
    (tester) async {
      final devices = Harness()..show();
      final context = await _mount(tester, devices);
      openGestureSettings(context, devices);
      await tester.pumpAndSettle();
      await tester.tap(find.text('双击'));
      await tester.pumpAndSettle();
      await tester.tap(find.text('语音助手'));
      // Prism runs the selection after the popup has returned to its anchor.
      // A new connection can arrive during that animation.
      devices.show();
      devices.emit();
      await tester.pumpAndSettle();
      expect(find.text('连接已变化，请返回后重新打开'), findsOneWidget);
      expect(devices.calls.where((call) => call.$1 == 'change'), isEmpty);

      await tester.binding.handlePopRoute();
      await tester.pumpAndSettle();
      devices.controls['gesture.1.1.2'] = {
        'value': 1,
        'options': [1],
      };
      openGestureSettings(context, devices);
      await tester.pumpAndSettle();
      expect(find.text('播放 / 暂停'), findsOneWidget);
      expect(find.byType(p.PopupAnchor), findsNothing);
      await tester.tap(find.text('双击'));
      await tester.pumpAndSettle();
      expect(find.byType(p.PopupMenu), findsNothing);
      expect(devices.calls.where((call) => call.$1 == 'change'), isEmpty);
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets('narrow large-text choices stay scrollable and can be closed', (
    tester,
  ) async {
    final devices = Harness()..show();
    devices.setPeers(
      [],
      extraControls: {
        'longChoices': {
          'value': 0,
          'options': List.generate(16, (index) => index),
        },
      },
    );
    final context = await _mount(
      tester,
      devices,
      size: const Size(320, 568),
      textScale: 1.6,
    );
    const title = '选择较长名称的耳机操作功能';
    devicePage(
      context,
      devices,
      '测试设置',
      (ctx) => [
        Panel([
          deviceChoiceRow(
            ctx,
            devices,
            'longChoices',
            Icons.touch_app_outlined,
            title,
            {
              for (var index = 0; index < 16; index++)
                index: '选项 $index · 长按后在已配对设备之间切换音频',
            },
          ),
        ]),
      ],
    );
    await tester.pumpAndSettle();
    await tester.tap(find.text(title));
    await tester.pumpAndSettle();
    final menu = find.byType(p.PopupMenu);
    final scrollable = find.descendant(
      of: menu,
      matching: find.byType(Scrollable),
    );
    final bounds = tester.getRect(scrollable);
    expect(bounds.left, greaterThanOrEqualTo(0));
    expect(bounds.top, greaterThanOrEqualTo(0));
    expect(bounds.right, lessThanOrEqualTo(320));
    expect(bounds.bottom, lessThanOrEqualTo(568));
    expect(tester.takeException(), isNull);

    final last = find.descendant(
      of: menu,
      matching: find.textContaining('选项 15'),
    );
    expect(last.hitTestable(), findsNothing);
    await tester.scrollUntilVisible(last, 180, scrollable: scrollable);
    await tester.pumpAndSettle();
    expect(last.hitTestable(), findsOneWidget);
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(menu, findsNothing);
    expect(find.text(title), findsOneWidget);
    expect(devices.calls.where((call) => call.$1 == 'change'), isEmpty);
    expect(tester.takeException(), isNull);
  });

  testWidgets('EQ save remains visible and device updates preserve the draft', (
    tester,
  ) async {
    final devices = Harness()..show();
    devices.device = {
      ...devices.device,
      'bands': [31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000],
    };
    final context = await _mount(
      tester,
      devices,
      size: const Size(320, 568),
      textScale: 1.35,
    );
    editCurve(context, devices, null);
    await tester.pumpAndSettle();
    expect(find.byType(p.SheetDragHandle), findsNothing);
    expect(find.text('保存新预设').hitTestable(), findsOneWidget);

    final firstSlider = find.byType(Slider).first;
    await tester.drag(firstSlider, const Offset(40, 0));
    await tester.pumpAndSettle();
    final draft = tester.widget<Slider>(firstSlider).value;
    expect(draft, isNot(0));
    devices.emit();
    await tester.pumpAndSettle();
    expect(tester.widget<Slider>(firstSlider).value, draft);

    await tester.drag(find.byType(ListView).last, const Offset(0, -250));
    await tester.pumpAndSettle();
    expect(find.text('保存新预设').hitTestable(), findsOneWidget);
    await tester.tap(find.text('保存新预设'));
    await tester.pumpAndSettle();
    final change = devices.calls.last;
    expect(change.$1, 'change');
    expect(change.$2['key'], 'curve');
    expect(change.$2['gains'], hasLength(10));
    expect((change.$2['gains'] as List).first, draft.toInt());
    expect(find.text('自定义均衡器'), findsNothing);
    expect(tester.takeException(), isNull);
  });

  testWidgets('EQ back discards the draft and a new session blocks saving', (
    tester,
  ) async {
    final devices = Harness()..show();
    final context = await _mount(tester, devices);
    editCurve(context, devices, null);
    await tester.pumpAndSettle();
    await tester.drag(find.byType(Slider).first, const Offset(60, 0));
    await tester.pumpAndSettle();
    await tester.tap(find.byTooltip('返回'));
    await tester.pumpAndSettle();
    expect(devices.calls.where((call) => call.$1 == 'change'), isEmpty);

    editCurve(context, devices, null);
    await tester.pumpAndSettle();
    expect(tester.widget<Slider>(find.byType(Slider).first).value, 0);
    devices.show(isClip: true);
    await tester.pumpAndSettle();
    expect(find.text('保存新预设'), findsNothing);
    expect(find.byType(Slider), findsNothing);
    expect(find.text('连接已变化'), findsOneWidget);
    expect(devices.calls.where((call) => call.$1 == 'change'), isEmpty);
    expect(tester.takeException(), isNull);
  });

  testWidgets('device switcher finishes closing before paired picker opens', (
    tester,
  ) async {
    final devices = Harness()..show();
    final context = await _mount(tester, devices);
    openDeviceSwitcherSheet(context, devices);
    await tester.pumpAndSettle();
    expect(find.byType(p.SheetDragHandle, skipOffstage: false), findsOneWidget);

    await tester.tap(find.text('添加已配对耳机'));
    for (var frame = 0; frame < 50; frame++) {
      await tester.pump(const Duration(milliseconds: 20));
      expect(
        find.byType(p.SheetDragHandle, skipOffstage: false).evaluate().length,
        lessThanOrEqualTo(1),
        reason: 'outgoing and incoming sheets must not overlap',
      );
    }
    await tester.pumpAndSettle();
    expect(find.text('请先在系统蓝牙中配对耳机'), findsOneWidget);
    expect(find.text('切换设备'), findsNothing);
    expect(find.byType(p.SheetDragHandle), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
