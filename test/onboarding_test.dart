import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/artwork.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/app_mark.dart';
import 'package:opods/ui/device_lobby.dart';
import 'package:opods/ui/intro_mist.dart';
import 'package:opods/ui/onboarding.dart';

import 'widget_test.dart'
    show Harness, scrollAndTap, openDebugSettingsFromSettings;

Harness _newInstall() => Harness()
  ..env = {
    'api': 36,
    'onboardingComplete': false,
    'enabled': false,
    'allowed': false,
    'notices': false,
    'companionSupported': true,
  };

Future<void> _tap(WidgetTester t, String label, [int ms = 400]) async {
  await t.tap(find.text(label));
  await t.pump();
  await t.pump(Duration(milliseconds: ms));
  await t.pump();
}

void main() {
  testWidgets(
    'one silent mist preview moves from ambient to a sample and docks without opting in',
    (t) async {
      final d = _newInstall();
      final prompts = <String>[];
      t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        Devices.endpoint,
        (call) async {
          prompts.add(call.method);
          return false;
        },
      );
      await t.pumpWidget(OPods(source: d));
      expect(find.byType(DeviceLobby), findsNothing);
      final glow = find.byType(AmbientGlow);
      final original = t.state(glow);
      await _tap(t, '开始使用', 1200);
      expect(t.widget<AmbientGlow>(glow).example, isFalse);
      final full = t.getSize(glow);
      await t.pump(const Duration(milliseconds: 1800));
      expect(t.widget<AmbientGlow>(glow).example, isTrue);
      expect(t.widget<AmbientGlow>(glow).reactiveAddress, isNull);
      expect(d.playbackEffect, PlaybackEffect.ambient);
      await t.pump(const Duration(milliseconds: 1900));
      final shrinking = t.getSize(glow);
      await t.pump(const Duration(milliseconds: 800));
      expect(t.state(glow), same(original));
      expect(shrinking.height, lessThan(full.height));
      expect(shrinking.height, greaterThan(t.getSize(glow).height));
      expect(
        t.widget<IntroMist>(find.byType(IntroMist)).mode,
        PlaybackEffect.ambient,
      );
      expect(find.text('个性化设置'), findsOneWidget);
      expect(prompts, isEmpty);
      expect(d.sent, isEmpty);
      await _tap(t, '继续');
      expect(find.text('权限与服务'), findsOneWidget);
      expect(prompts, isEmpty);
      expect(d.sent, isEmpty);
      await _tap(t, '继续');
      await _tap(t, '下一步');
      expect(find.text('自定义首页'), findsOneWidget);
      await t.binding.handlePopRoute();
      await t.pumpAndSettle();
      expect(find.text('快速上手'), findsOneWidget);
      expect(find.text('添加耳机'), findsOneWidget);
      await _tap(t, '跳过');
      await t.pumpAndSettle();
      expect(find.byType(Onboarding), findsNothing);
      expect(find.byType(DeviceLobby), findsOneWidget);
      expect(d.sent, ['completeOnboarding', 'lobby']);
      expect(prompts, isEmpty);
    },
  );

  for (final grant in [false, true]) {
    testWidgets('Sound waves requests access only on Continue (grant $grant)', (
      t,
    ) async {
      final d = _newInstall();
      var prompts = 0;
      t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
        Devices.endpoint,
        (call) async {
          expect(call.method, 'requestMusicAccess');
          prompts++;
          return grant;
        },
      );
      await t.pumpWidget(OPods(source: d));
      await _tap(t, '开始使用');
      await _tap(t, '跳过');
      await _tap(t, '随声波动');
      await _tap(t, '旋流');
      expect(d.mistStyle, 2);
      expect(t.widget<AmbientGlow>(find.byType(AmbientGlow)).example, isTrue);
      expect(d.playbackEffect, PlaybackEffect.ambient);
      expect(prompts, 0);
      await _tap(t, '继续');
      expect(prompts, 1);
      expect(
        d.playbackEffect,
        grant ? PlaybackEffect.music : PlaybackEffect.ambient,
      );
      expect(find.text('权限与服务'), findsOneWidget);
      expect(d.sent, isNot(contains('authorize')));
      await _tap(t, '跳过');
      await t.pumpAndSettle();
      expect(find.byType(DeviceLobby), findsOneWidget);
    });
  }

  testWidgets('restoring preferences goes directly to permissions', (t) async {
    final d = _newInstall();
    final calls = <String>[];
    t.binding.defaultBinaryMessenger.setMockMethodCallHandler(
      Devices.endpoint,
      (call) async {
        if (!call.method.startsWith('backup')) return null;
        calls.add(call.method);
        return true;
      },
    );
    await t.pumpWidget(OPods(source: d));
    await _tap(t, '恢复备份');
    await _tap(t, '恢复', 600);
    await t.pump(const Duration(milliseconds: 500));
    expect(calls, ['backupInspect', 'backupRestore']);
    expect(find.text('权限与服务'), findsOneWidget);
    expect(d.sent, ['status']);
    await t.binding.handlePopRoute();
    await t.pump(const Duration(milliseconds: 500));
    await t.pump();
    expect(find.text('开始使用'), findsOneWidget);
    await t.pumpWidget(const SizedBox.shrink());
  });

  testWidgets('small English screens can skip with reduced motion', (t) async {
    t.view.physicalSize = const Size(320, 550);
    t.view.devicePixelRatio = 1;
    t.platformDispatcher.textScaleFactorTestValue = 1.4;
    t.platformDispatcher.accessibilityFeaturesTestValue =
        const FakeAccessibilityFeatures(disableAnimations: true);
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
    addTearDown(t.platformDispatcher.clearAccessibilityFeaturesTestValue);
    final d = _newInstall()..setLanguage('en');
    await t.pumpWidget(OPods(source: d));
    await _tap(t, 'Get started');
    expect(t.widget<IntroMist>(find.byType(IntroMist)).dock, 1);
    await scrollAndTap(t, find.text('Dark'));
    expect(d.theme, 'dark');
    await _tap(t, 'Continue');
    await _tap(t, 'Skip');
    await t.pumpAndSettle();
    expect(find.byType(DeviceLobby), findsOneWidget);
    expect(t.takeException(), isNull);
  });

  testWidgets('existing installs bypass setup and may replay from settings', (
    t,
  ) async {
    final d = Harness()..show();
    d.env['onboardingComplete'] = true;
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    expect(find.byType(Onboarding), findsNothing);
    await t.tap(find.text('设置'));
    await t.pumpAndSettle();
    await scrollAndTap(t, find.text('使用指南'));
    await t.binding.handlePopRoute();
    await t.pumpAndSettle();
    await openDebugSettingsFromSettings(t);
    await t.ensureVisible(find.text('首次使用引导'));
    await _tap(t, '首次使用引导');
    await _tap(t, '开始使用');
    await _tap(t, '跳过');
    await _tap(t, '跳过');
    await t.pumpAndSettle();
    expect(find.text('调试设置'), findsOneWidget);
    expect(d.sent, isNot(contains('completeOnboarding')));
  });

  testWidgets(
    'welcome exit choreographs brand lift, button glide, wave bloom and smooth back',
    (t) async {
      final d = _newInstall();
      await t.pumpWidget(OPods(source: d));
      await t.pump();

      final markAtRest = t.getCenter(find.byType(AppMark));
      final startAtRest = t.getCenter(find.text('开始使用'));

      await t.tap(find.text('开始使用'));
      await t.pump();
      await t.pump(const Duration(milliseconds: 220));

      // Hero mark lifts upward while bottom CTA glides downward (not a flat fade).
      expect(t.getCenter(find.byType(AppMark)).dy, lessThan(markAtRest.dy));
      expect(t.getCenter(find.text('开始使用')).dy, greaterThan(startAtRest.dy));

      // Sound waveform blooms radially and comparison pill rises smoothly into place.
      await t.pump(const Duration(milliseconds: 260));
      final entering = t.widget<IntroMist>(find.byType(IntroMist));
      expect(entering.compare, greaterThan(0));
      expect(entering.compareSlide, greaterThan(0));
      expect(entering.compareScale, lessThan(1));

      await t.pump(const Duration(milliseconds: 450));
      final settled = t.widget<IntroMist>(find.byType(IntroMist));
      expect(settled.compareSlide, closeTo(0, .01));
      expect(settled.compareScale, closeTo(1, .01));

      // Skip smoothly docks into personalization instead of hard-snapping.
      await t.tap(find.text('跳过'));
      await t.pump();
      await t.pump(const Duration(milliseconds: 160));
      expect(
        t.widget<IntroMist>(find.byType(IntroMist)).dock,
        inExclusiveRange(0.0, 1.0),
      );
      await t.pump(const Duration(milliseconds: 240));
      await t.pump();
      expect(t.widget<IntroMist>(find.byType(IntroMist)).dock, 1);

      // Returning from docked personalization animates smoothly back to welcome.
      await t.tap(find.byTooltip('返回'));
      await t.pump();
      await t.pump(const Duration(milliseconds: 180));
      final returning = t.widget<IntroMist>(find.byType(IntroMist));
      expect(returning.dock, inExclusiveRange(0.0, 1.0));
      expect(returning.compare, 0);

      await t.pump(const Duration(milliseconds: 400));
      await t.pump();
      expect(t.widget<IntroMist>(find.byType(IntroMist)).dock, 0);
      expect(t.getCenter(find.byType(AppMark)).dy, closeTo(markAtRest.dy, .1));
      expect(t.takeException(), isNull);
    },
  );
}
