import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/kit/ui.dart' show UiStyle;

import 'widget_test.dart' show Harness, scrollAndTap;

void main() {
  Harness eqHarness({List<Data>? curves, int activeEq = 0}) {
    final d = Harness()..show();
    d.device = {
      ...d.device,
      'bands': [62, 250, 1000, 4000, 8000, 16000],
      'curves':
          curves ??
          <Data>[
            {
              'id': 4,
              'low': -6,
              'high': 6,
              'name': 'OPods 1',
              'frequencies': [62, 250, 1000, 4000, 8000, 16000],
              'gains': [2, 1, 0, -1, 1, 2],
            },
            {
              'id': 5,
              'low': -6,
              'high': 6,
              'name': 'Vocal',
              'frequencies': [62, 250, 1000, 4000, 8000, 16000],
              'gains': [0, 1, 3, 2, 0, 0],
            },
          ],
      'controls': <String, dynamic>{
        ...(d.device['controls'] as Data),
        'eq': {
          'value': activeEq,
          'options': [0, 1, 2],
        },
      },
    };
    return d;
  }

  Future<void> openSoundPage(WidgetTester t, Harness d) async {
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.text('控制').last);
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('均衡器与音效'));
    await t.pumpAndSettle();
  }

  for (final style in UiStyle.values) {
    testWidgets(
      '[${style.id}] renames custom EQ from Sound Settings menu with validation and duplicate check',
      (t) async {
        final d = eqHarness(activeEq: 4)..setUiStyle(style.id);
        await openSoundPage(t, d);

        expect(find.text('OPods 1'), findsOneWidget);
        expect(find.text('当前预设'), findsOneWidget);
        expect(find.text('Vocal'), findsOneWidget);

        await t.tap(find.byKey(const ValueKey('curve.menu.4')));
        await t.pumpAndSettle();
        await t.tap(find.text('重命名'));
        await t.pumpAndSettle();

        final field = find.byKey(const ValueKey('curve.rename.field'));
        expect(field, findsOneWidget);
        final editor = find.descendant(
          of: field,
          matching: find.byType(EditableText),
        );
        final focus = t.widget<EditableText>(editor).focusNode;

        // Empty name shows error and blocks save.
        await t.enterText(field, '   ');
        await t.pumpAndSettle();
        expect(find.text('请输入预设名称'), findsOneWidget);
        expect(focus.hasFocus, isTrue);

        // Duplicate name with preset 5 shows error.
        await t.enterText(field, 'Vocal');
        await t.pumpAndSettle();
        expect(find.text('已存在同名的自定义预设'), findsOneWidget);

        // >32 UTF-8 bytes (11 Chinese chars = 33 bytes) shows byte limit error.
        await t.enterText(field, '一二三四五六七八九十一');
        await t.pumpAndSettle();
        expect(find.textContaining('名称不能超过 32 字节'), findsOneWidget);

        // Valid rename submits curve update with existing gains and new trimmed name.
        await t.enterText(field, '  摇滚低音  ');
        await t.pumpAndSettle();
        expect(focus.hasFocus, isTrue);
        await t.tap(find.text('保存'));
        await t.pumpAndSettle();

        expect(d.calls.last.$1, 'change');
        expect(d.calls.last.$2, {
          'key': 'curve',
          'value': 4,
          'gains': [2, 1, 0, -1, 1, 2],
          'name': '摇滚低音',
        });
      },
    );
  }

  testWidgets(
    'deletes custom EQ from Sound Settings menu with confirmation and cancel safety',
    (t) async {
      final d = eqHarness(activeEq: 4);
      await openSoundPage(t, d);

      await t.tap(find.byKey(const ValueKey('curve.menu.4')));
      await t.pumpAndSettle();
      await t.tap(find.text('删除'));
      await t.pumpAndSettle();

      expect(find.text('删除「OPods 1」？'), findsOneWidget);
      expect(find.textContaining('切回默认音效'), findsOneWidget);

      // Cancelling must not emit deleteCurve.
      final beforeCancel = d.calls.length;
      await t.tap(find.text('取消'));
      await t.pumpAndSettle();
      expect(d.calls.length, beforeCancel);

      // Confirming dispatches deleteCurve for ID 4.
      await t.tap(find.byKey(const ValueKey('curve.menu.4')));
      await t.pumpAndSettle();
      await t.tap(find.text('删除'));
      await t.pumpAndSettle();
      await t.tap(find.text('删除').last);
      await t.pumpAndSettle();

      expect(d.calls.last.$1, 'change');
      expect(d.calls.last.$2, {'key': 'deleteCurve', 'value': 4});
    },
  );

  testWidgets(
    'EqualizerPage supports custom name on create and rename/delete on edit',
    (t) async {
      final d = eqHarness(activeEq: 0);
      await openSoundPage(t, d);

      // Create new custom EQ with a custom name.
      await scrollAndTap(t, find.text('新建自定义曲线'));
      await t.pumpAndSettle();

      expect(find.byKey(const ValueKey('curve.delete')), findsNothing);
      final nameField = find.byKey(const ValueKey('curve.name'));
      expect(nameField, findsOneWidget);

      await t.enterText(nameField, '深夜听书');
      await t.pumpAndSettle();
      await t.tap(find.text('保存新预设'));
      await t.pumpAndSettle();

      expect(d.calls.last.$1, 'change');
      expect(d.calls.last.$2, {
        'key': 'curve',
        'value': -1,
        'gains': [0, 0, 0, 0, 0, 0],
        'name': '深夜听书',
      });

      // Open existing preset in EqualizerPage, rename + save.
      await scrollAndTap(t, find.text('Vocal'));
      await t.pumpAndSettle();

      expect(find.byKey(const ValueKey('curve.delete')), findsOneWidget);
      await t.enterText(find.byKey(const ValueKey('curve.name')), '清澈人声');
      await t.pumpAndSettle();
      await t.tap(find.text('保存并启用'));
      await t.pumpAndSettle();

      expect(d.calls.last.$1, 'change');
      expect(d.calls.last.$2, {
        'key': 'curve',
        'value': 5,
        'gains': [0, 1, 3, 2, 0, 0],
        'name': '清澈人声',
      });

      // Reopen preset 5 and delete it from the app bar delete icon.
      await scrollAndTap(t, find.text('Vocal'));
      await t.pumpAndSettle();
      await t.tap(find.byKey(const ValueKey('curve.delete')));
      await t.pumpAndSettle();
      expect(find.text('删除「Vocal」？'), findsOneWidget);
      await t.tap(find.text('删除').last);
      await t.pumpAndSettle();

      expect(d.calls.last.$1, 'change');
      expect(d.calls.last.$2, {'key': 'deleteCurve', 'value': 5});
      // Pops back to Sound Settings after confirming delete.
      expect(find.text('均衡器与音效'), findsOneWidget);
    },
  );
}
