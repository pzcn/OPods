import 'dart:convert';
import 'dart:io';

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/app_info.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/settings.dart';

import 'widget_test.dart' show Harness, scrollAndTap;

void main() {
  TestWidgetsFlutterBinding.ensureInitialized();

  test('app and third-party notices ship in the Flutter bundle', () async {
    final bytes = await rootBundle.load('NOTICES.Z');
    final notices = utf8.decode(gzip.decode(Uint8List.sublistView(bytes)));
    for (final file in [
      File('LICENSE'),
      ...Directory('licenses')
          .listSync()
          .whereType<File>()
          .where((file) => file.path.endsWith('.txt')),
    ]) {
      expect(
        notices.contains(file.readAsStringSync().trim()),
        isTrue,
        reason: 'Missing license text from ${file.path}',
      );
    }
  });

  Future<Harness> openAbout(WidgetTester t, String version) async {
    final d = Harness()..show();
    d.env['appVersion'] = version;
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    await t.tap(find.text('设置'));
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('关于'));
    return d;
  }

  testWidgets(
    'about uses the installed version and opens the correct project pages',
    (t) async {
      final messenger = t.binding.defaultBinaryMessenger;
      final urls = <String>[];
      messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
        expect(call.method, 'openGitHub');
        urls.add(jsonDecode(call.arguments as String)['url'] as String);
        return true;
      });
      await openAbout(t, '0.11.0');
      expect(find.text(appName), findsOneWidget);
      expect(find.text('0.11.0'), findsOneWidget);
      expect(find.text('GPL-3.0-only'), findsOneWidget);
      expect(find.text('测试版'), findsNothing);
      expect(find.text('预览版'), findsNothing);
      expect(find.text('开发版'), findsNothing);
      expect(find.text('开源许可'), findsNothing);
      for (final (title, path) in [
        ('GPL-3.0-only', '$appRepository/blob/main/LICENSE'),
        ('项目主页', appRepository),
        ('问题反馈', '$appRepository/issues'),
        ('HeyMelody for Windows', 'swift-lee/heymelody-windows'),
        ('Prism UI', 'chen08209/prism_ui'),
      ]) {
        await scrollAndTap(t, find.text(title));
        expect(urls.single, 'https://github.com/$path');
        urls.clear();
      }
      expect(find.text('QuickBuds'), findsNothing);
      expect(find.text('FlClash'), findsNothing);
      expect(find.byType(LicensePage), findsNothing);
    },
  );

  testWidgets(
    'narrow about page wraps credits and offers a copy action without a browser',
    (t) async {
      t.view.physicalSize = const Size(320, 680);
      t.view.devicePixelRatio = 1;
      t.platformDispatcher.textScaleFactorTestValue = 1.4;
      addTearDown(t.view.resetPhysicalSize);
      addTearDown(t.view.resetDevicePixelRatio);
      addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
      final messenger = t.binding.defaultBinaryMessenger;
      messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
        throw PlatformException(
          code: 'android',
          message: 'ActivityNotFoundException',
        );
      });
      String? copied;
      messenger.setMockMethodCallHandler(SystemChannels.platform, (call) async {
        if (call.method == 'Clipboard.setData') {
          copied = call.arguments['text'] as String;
        }
        return null;
      });
      final d = await openAbout(t, '0.11.1-abcdef0');
      expect(find.text('0.11.1-abcdef0'), findsOneWidget);
      expect(find.text('预览版'), findsNothing);
      expect(find.text('开发版'), findsNothing);
      await scrollAndTap(t, find.text('HeyMelody for Windows'));
      expect(find.byType(AboutPage), findsOneWidget);
      expect(find.text('无法打开链接'), findsOneWidget);
      expect(d.problem, isNull);
      await t.tap(find.text('复制链接'));
      await t.pumpAndSettle();
      expect(copied, 'https://github.com/swift-lee/heymelody-windows');
      expect(t.takeException(), isNull);
    },
  );
}
