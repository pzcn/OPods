import 'dart:io';

import 'package:flutter_miuix/miuix.dart' as m;
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/kit/ui.dart';
import 'package:opods/ui/theme.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import 'widget_test.dart' show Harness, scrollAndTap;

void main() {
  test(
    'UI library imports stay strictly isolated inside lib/ui/kit/adapters/',
    () {
      final libDir = Directory('lib');
      final violations = <String>[];
      for (final entity in libDir.listSync(recursive: true)) {
        if (entity is! File || !entity.path.endsWith('.dart')) continue;
        final normalized = entity.path.replaceAll('\\', '/');
        final source = entity.readAsStringSync();
        final importsPrism = source.contains('package:prism_ui');
        final importsMiuix = source.contains('package:flutter_miuix');
        final inPrismAdapter = normalized.startsWith(
          'lib/ui/kit/adapters/prism/',
        );
        final inMiuixAdapter = normalized.startsWith(
          'lib/ui/kit/adapters/miuix/',
        );

        if (importsPrism && !inPrismAdapter) {
          violations.add('$normalized imports package:prism_ui');
        }
        if (importsMiuix && !inMiuixAdapter) {
          violations.add('$normalized imports package:flutter_miuix');
        }
      }
      expect(violations, isEmpty, reason: violations.join('\n'));
    },
  );

  testWidgets(
    'ThemePage switches live between Prism and Miuix without resetting navigation or connection',
    (t) async {
      final d = Harness()..show();
      final initialSession = d.session;
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      await t.tap(find.text('设置'));
      await t.pumpAndSettle();
      await scrollAndTap(t, find.text('主题'));
      expect(find.byType(ThemePage), findsOneWidget);
      expect(find.byType(p.Theme), findsWidgets);
      expect(find.byType(m.MiuixTheme), findsNothing);

      final down = find
          .byWidgetPredicate(
            (w) => w is Scrollable && w.axisDirection == AxisDirection.down,
          )
          .first;
      await t.scrollUntilVisible(find.text('材质质量'), 200, scrollable: down);
      expect(find.text('材质质量'), findsOneWidget);

      // Switch to Miuix live.
      d.calls.clear();
      await t.scrollUntilVisible(
        find.byKey(const ValueKey('uiStyle.miuix')),
        -200,
        scrollable: down,
      );
      await scrollAndTap(t, find.byKey(const ValueKey('uiStyle.miuix')));
      expect(d.uiStyle, 'miuix');
      expect(d.session, initialSession);
      expect(
        d.calls.any((c) => c.$1 == 'theme' && c.$2['uiStyle'] == 'miuix'),
        isTrue,
      );
      expect(find.byType(ThemePage), findsOneWidget);
      expect(find.byType(m.MiuixTheme), findsOneWidget);
      expect(find.byType(p.Theme), findsNothing);

      // Miuix adapts glass controls via UiCapabilities.
      await t.scrollUntilVisible(find.text('毛玻璃与半透明材质'), 200, scrollable: down);
      expect(find.text('毛玻璃与半透明材质'), findsOneWidget);
      expect(find.text('材质质量'), findsNothing);

      // Switch back to Prism live without losing ThemePage.
      await t.scrollUntilVisible(
        find.byKey(const ValueKey('uiStyle.prism')),
        -200,
        scrollable: down,
      );
      await scrollAndTap(t, find.byKey(const ValueKey('uiStyle.prism')));
      expect(d.uiStyle, 'prism');
      expect(d.session, initialSession);
      expect(find.byType(ThemePage), findsOneWidget);
      expect(find.byType(p.Theme), findsWidgets);
      expect(find.byType(m.MiuixTheme), findsNothing);
      expect(t.takeException(), isNull);
    },
  );

  for (final style in UiStyle.values) {
    testWidgets(
      '[${style.id}] core controls, floating menus, sliders (tap & drag), and notices work identically',
      (t) async {
        final d = Harness()..show();
        d.setUiStyle(style.id);
        d.setTheme('dark');
        d.device['controls'] = {
          ...(d.device['controls'] as Map<String, dynamic>),
          'prompt': {
            'value': 60,
            'options': [0, 20, 40, 60, 80, 100],
          },
          'boost': {
            'value': 0,
            'options': [-2, -1, 0, 1, 2],
          },
          'bass': {
            'value': 1,
            'options': [0, 1],
          },
        };
        await t.pumpWidget(OPods(source: d));
        await t.pumpAndSettle();

        // Navigate across tabs.
        await t.tap(find.text('控制'));
        await t.pumpAndSettle();
        expect(find.text('耳机控制'), findsOneWidget);

        // Master Tuning floating menu opens and changes EQ slot.
        d.calls.clear();
        await scrollAndTap(t, find.text('大师调音'));
        expect(find.byType(UiPopupMenu), findsOneWidget);
        await t.tap(find.text('预设 2'));
        await t.pumpAndSettle();
        expect(
          d.calls.where((c) => c.$1 == 'change').map((c) => c.$2).toList(),
          [
            {'key': 'eq', 'value': 1},
          ],
        );

        // Toggle in-ear detection switch.
        d.calls.clear();
        await scrollAndTap(t, find.text('佩戴检测'));
        expect(
          d.calls.where((c) => c.$1 == 'change').map((c) => c.$2).toList(),
          [
            {'key': 'wear', 'value': 0},
          ],
        );

        // Single-tap on prompt volume slider MUST commit a write command.
        final sliderFinder = find.byKey(const ValueKey('slider.prompt'));
        final down = find
            .byWidgetPredicate(
              (w) => w is Scrollable && w.axisDirection == AxisDirection.down,
            )
            .first;
        await t.scrollUntilVisible(sliderFinder, 200, scrollable: down);
        await Scrollable.ensureVisible(t.element(sliderFinder), alignment: 0.5);
        await t.pumpAndSettle();
        d.calls.clear();
        final rect = t.getRect(sliderFinder);
        await t.tapAt(Offset(rect.right - 12, rect.center.dy));
        await t.pumpAndSettle();
        expect(
          d.calls
              .where((c) => c.$1 == 'change' && c.$2['key'] == 'prompt')
              .isNotEmpty,
          isTrue,
          reason: '${style.id} slider tap must commit value to earbuds',
        );

        // Open EQ & sound effects subpage and verify BassWave slider renders.
        await t.scrollUntilVisible(find.text('均衡器与音效'), -200, scrollable: down);
        await scrollAndTap(t, find.text('均衡器与音效'));
        expect(find.text('BassWave™动态低音'), findsOneWidget);
        expect(find.byKey(const ValueKey('slider.boost')), findsOneWidget);

        // Drag BassWave slider and confirm it commits.
        d.calls.clear();
        final boostSlider = find.byKey(const ValueKey('slider.boost'));
        final boostRect = t.getRect(boostSlider);
        await t.dragFrom(boostRect.center, Offset(boostRect.width * 0.4, 0));
        await t.pumpAndSettle();
        expect(
          d.calls
              .where((c) => c.$1 == 'change' && c.$2['key'] == 'boost')
              .isNotEmpty,
          isTrue,
          reason: '${style.id} slider drag must commit value to earbuds',
        );

        // Pop back to ControlPage and verify Settings tab opens cleanly.
        await t.binding.handlePopRoute();
        await t.pumpAndSettle();
        await t.tap(find.text('设置'));
        await t.pumpAndSettle();
        expect(find.text('外观'), findsOneWidget);
        expect(t.takeException(), isNull);
      },
    );
  }

  testWidgets(
    'Prism dropdown rows wrap both value text and picker arrow inside PopupAnchor',
    (t) async {
      t.view.physicalSize = const Size(400, 900);
      t.view.devicePixelRatio = 1;
      addTearDown(t.view.reset);

      final d = Harness()..show();
      d.setPeers(
        [
          {'name': 'Phone', 'local': true, 'connected': true},
          {'name': 'MacBook', 'connected': false},
        ],
        extraControls: {
          'spatial': {
            'value': 1,
            'options': [0, 1, 2],
          },
          'priority': {
            'value': 0,
            'options': [-1, 0, 1],
          },
        },
      );
      await t.pumpWidget(OPods(source: d));
      await t.pumpAndSettle();

      // Control page: Master Tuning ('关闭') & Spatial Audio ('固定声场')
      await t.tap(find.text('控制'));
      await t.pumpAndSettle();
      for (final valueLabel in ['关闭', '固定声场']) {
        final anchor = find.ancestor(
          of: find.text(valueLabel),
          matching: find.byType(p.PopupAnchor),
        );
        expect(
          anchor,
          findsAtLeastNWidgets(1),
          reason: '$valueLabel must morph together with picker arrow',
        );
      }

      // Multipoint page: Preferred device ('Phone')
      await scrollAndTap(t, find.text('多设备连接'));
      final priorityAnchor = find.ancestor(
        of: find.text('Phone').first,
        matching: find.byType(p.PopupAnchor),
      );
      expect(priorityAnchor, findsOneWidget);
      await t.binding.handlePopRoute();
      await t.pumpAndSettle();

      // Settings page: Language ('跟随系统')
      await t.tap(find.text('设置'));
      await t.pumpAndSettle();
      final languageAnchor = find.ancestor(
        of: find.text('跟随系统'),
        matching: find.byType(p.PopupAnchor),
      );
      expect(languageAnchor, findsOneWidget);
      expect(t.takeException(), isNull);
    },
  );
}
