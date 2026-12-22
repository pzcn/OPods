import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:flutter/widgets.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:opods/device.dart';
import 'package:opods/i18n.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/settings.dart';

import 'widget_test.dart' show Harness;

void main() {
  testWidgets('language choice is immediate and follows system on request', (
    t,
  ) async {
    final d = Harness()..show();
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.text('设置'));
    await t.pumpAndSettle();
    expect(find.text('外观'), findsOneWidget);
    await t.tap(find.text('语言'));
    await t.pumpAndSettle();
    await t.tap(find.text('English').last);
    await t.pumpAndSettle();
    expect(d.calls.last.$1, 'language');
    expect(d.calls.last.$2['value'], 'en');
    expect(find.text('Appearance'), findsOneWidget);
    expect(find.text('主题'), findsNothing);
    expect(
      Localizations.localeOf(t.element(find.byType(SettingsPage))).languageCode,
      'en',
    );
    t.platformDispatcher.localeTestValue = const Locale('zh', 'TW');
    await t.pumpAndSettle();
    expect(find.text('Appearance'), findsOneWidget);
    await t.tap(find.text('Language'));
    await t.pumpAndSettle();
    await t.tap(find.text('Follow system').last);
    await t.pumpAndSettle();
    expect(d.language, 'system');
    expect(find.text('外观'), findsOneWidget);
    t.platformDispatcher.localeTestValue = const Locale('de');
    await t.pumpAndSettle();
    expect(find.text('Appearance'), findsOneWidget);
    expect(t.takeException(), isNull);
  });

  testWidgets('native preferences can restore and clear a language override', (
    t,
  ) async {
    final d = Devices();
    addTearDown(d.dispose);
    String preference = 'en';
    t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      Devices.endpoint,
      (MethodCall call) async {
        return call.method == 'status'
            ? jsonEncode({'language': preference})
            : null;
      },
    );
    await d.request('status');
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    expect(isEnglish, isTrue);
    expect(find.byTooltip('Settings'), findsOneWidget);
    expect(find.text('Add earbuds'), findsOneWidget);
    preference = 'system';
    await d.request('status');
    await t.pumpAndSettle();
    expect(isEnglish, isFalse);
    expect(find.byTooltip('设置'), findsOneWidget);
    expect(find.text('添加耳机'), findsOneWidget);
  });
}
