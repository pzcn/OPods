import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/device_controls.dart';
import 'package:opods/ui/shared.dart';
import 'package:prism_ui/icons/icons.dart' show GlyphIcon;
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
  testWidgets('control headers, switches and actions use the same columns', (
    tester,
  ) async {
    final d = Harness()..show();
    d.controls['wind'] = {
      'value': 1,
      'options': [0, 1],
    };
    d.controls['spatial'] = {
      'value': 1,
      'options': [0, 1, 2],
    };
    d.controls['eq'] = {
      'value': 0,
      'options': [0, 1, 2, 3, 7],
    };
    await _mount(tester, d, size: const Size(390, 1350));
    await tester.tap(find.text('控制'));
    await tester.pumpAndSettle();
    final titleX = tester.getTopLeft(find.text('降噪控制')).dx;
    for (final label in ['Enco X3', '抗风噪', '大师调音', '空间音频', '耳机手势']) {
      expect(
        tester.getTopLeft(find.text(label)).dx,
        closeTo(titleX, .5),
        reason: label,
      );
    }
    final column = tester
        .getCenter(find.byType(p.DisclosureIndicator).first)
        .dx;
    expect(
      tester.getCenter(find.byType(p.Switch).first).dx,
      closeTo(column, .5),
    );
    final picker = find.descendant(
      of: find.byType(p.PopupAnchor),
      matching: find.byType(GlyphIcon),
    );
    expect(tester.getCenter(picker.first).dx, closeTo(column, .5));
    final cells = [
      for (final id in [0, 1, 2, 3, 7])
        tester.getRect(find.byKey(ValueKey('preset.$id'))),
    ];
    for (final cell in cells) {
      expect(cell.width, closeTo(cells.first.width, .5));
      expect(cell.height, closeTo(cells.first.height, .5));
    }
    expect(cells.last.left, closeTo(cells.first.left, .5));
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'gesture locks and pickers stay aligned across widths and during writes',
    (tester) async {
      final d = Harness()..show();
      d.controls['gesture.4.6.1'] = {'value': 29, 'options': <int>[]};
      final context = await _mount(tester, d);
      openGestureSettings(context, d);
      await tester.pumpAndSettle();
      for (final width in [390.0, 320.0]) {
        tester.view.physicalSize = Size(width, 800);
        await tester.pumpAndSettle();
        final lock = find.byIcon(Icons.lock_outline_rounded);
        final picker = find.descendant(
          of: find.byType(p.PopupAnchor),
          matching: find.byType(GlyphIcon),
        );
        expect(
          tester.getCenter(lock).dx,
          closeTo(tester.getCenter(picker).dx, .5),
        );
        final current = find.text('播放 / 暂停');
        final fixed = find.text('接听 / 结束通话');
        final before = tester.getRect(current);
        final other = tester.getRect(fixed);
        if (width >= 380) {
          expect(before.right, closeTo(other.right, .5));
        } else {
          expect(before.left, closeTo(other.left, .5));
        }
        d.device['busy'] = 'gesture.1.1.2';
        d.emit();
        await tester.pumpAndSettle();
        expect(tester.getRect(current), before);
        d.device['busy'] = null;
        d.emit();
        await tester.pumpAndSettle();
      }
      expect(tester.takeException(), isNull);
    },
  );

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

  testWidgets('earbud, call and hidden gesture rows keep separate scopes', (
    tester,
  ) async {
    final d = Harness()..show();
    d.controls.addAll({
      'gesture.2.1.6': {'value': 8, 'options': <int>[]},
      'gesture.4.6.2': {
        'value': 29,
        'options': [0, 29],
      },
      'gesture.1.1.6': {'value': 42, 'options': <int>[], 'experimental': true},
    });
    final context = await _mount(tester, d);
    openGestureSettings(context, d);
    await tester.pumpAndSettle();
    for (final label in [
      '左耳',
      '右耳',
      '超长按',
      '切换降噪',
      '通话',
      '双耳 · 双击',
      '接听 / 结束通话',
      '隐藏手势',
      '左耳 · 超长按',
      '自定义动作 42',
    ]) {
      expect(find.text(label), findsOneWidget);
    }
    expect(find.byIcon(Icons.lock_outline_rounded), findsNWidgets(2));
    await tester.tap(find.text('左耳 · 超长按'));
    await tester.pumpAndSettle();
    expect(find.byType(p.PopupMenu), findsNothing);
    await tester.tap(find.text('双耳 · 双击'));
    await tester.pumpAndSettle();
    await tester.tap(find.text('无操作'));
    await tester.pumpAndSettle();
    expect(d.calls.last.$2, {'key': 'gesture.4.6.2', 'value': 0});
    d.controls.remove('gesture.1.1.6');
    d.emit();
    await tester.pumpAndSettle();
    expect(find.text('隐藏手势'), findsNothing);
    expect(find.text('超长按'), findsOneWidget);
    expect(tester.takeException(), isNull);
  });

  testWidgets(
    'unknown assignments stay visible without becoming writable choices',
    (tester) async {
      final d = Harness()..show();
      d.controls['gesture.1.1.2'] = {
        'value': 42,
        'options': [1],
      };
      d.controls['gesture.2.1.2'] = {
        'value': 5,
        'options': <int>[],
        'oldTracks': true,
      };
      final context = await _mount(tester, d);
      openGestureSettings(context, d);
      await tester.pumpAndSettle();
      expect(find.text('下一首'), findsOneWidget);
      await tester.tap(find.text('自定义动作 42'));
      await tester.pumpAndSettle();
      final menu = tester.widget<p.PopupMenu>(find.byType(p.PopupMenu));
      expect(menu.items.single.label, '播放 / 暂停');
      expect(menu.items.single.checked, isFalse);
      await tester.tap(find.text('播放 / 暂停'));
      await tester.pumpAndSettle();
      expect(d.calls.last.$2, {'key': 'gesture.1.1.2', 'value': 1});
      expect(tester.takeException(), isNull);
    },
  );

  testWidgets(
    'per-ear hold cycles follow the returned modes and selection limits',
    (tester) async {
      final d = Harness()..show();
      d.controls['cycle'] = {
        'value': 2,
        'options': [1, 2, 3, 4, 5, 6, 7, 2048, 2050],
        'perEar': true,
      };
      final context = await _mount(
        tester,
        d,
        size: const Size(320, 640),
        textScale: 1.3,
      );
      openGestureSettings(context, d);
      await tester.pumpAndSettle();
      expect(find.text('左耳长按切换模式'), findsOneWidget);
      expect(find.text('右耳长按切换模式'), findsNothing);
      expect(find.text('至少选择 1 项'), findsOneWidget);
      expect(find.text('自适应'), findsOneWidget);
      await tester.tap(find.byKey(const ValueKey('cycle.cycle.2048')));
      await tester.pumpAndSettle();
      expect(d.calls.last.$2, {'key': 'cycle', 'value': 2050});
      d.controls['cycle'] = {
        'value': 24,
        'options': [12, 20, 24, 28],
      };
      d.emit();
      await tester.pumpAndSettle();
      expect(find.text('长按切换模式'), findsOneWidget);
      expect(find.text('至少选择 2 项'), findsOneWidget);
      expect(find.text('强降噪'), findsOneWidget);
      expect(find.text('弱降噪'), findsOneWidget);
      expect(find.text('自适应'), findsNothing);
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

  testWidgets('device lobby opens exactly one paired picker above the list', (
    tester,
  ) async {
    final devices = Harness()..show();
    await _mount(tester, devices);
    await tester.tap(find.byTooltip('切换耳机'));
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('deviceLobby')), findsOneWidget);
    expect(find.byType(p.SheetDragHandle, skipOffstage: false), findsNothing);

    await tester.tap(find.text('添加耳机'));
    for (var frame = 0; frame < 50; frame++) {
      await tester.pump(const Duration(milliseconds: 20));
      expect(
        find.byType(p.SheetDragHandle, skipOffstage: false).evaluate().length,
        lessThanOrEqualTo(1),
        reason: 'adding an earbud must not stack device pickers',
      );
    }
    await tester.pumpAndSettle();
    expect(find.text('请先在系统蓝牙中配对耳机'), findsOneWidget);
    expect(find.byType(p.SheetDragHandle), findsOneWidget);
    await tester.binding.handlePopRoute();
    await tester.pumpAndSettle();
    expect(find.byKey(const ValueKey('deviceLobby')), findsOneWidget);
    expect(tester.takeException(), isNull);
  });
}
