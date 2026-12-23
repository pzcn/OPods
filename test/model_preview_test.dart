import 'dart:convert';
import 'dart:math' as math;

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/main.dart';
import 'package:opods/ui/model_preview.dart';

import 'widget_test.dart' show Harness, sendBackGesture;

void main() {
  const renderer = MethodChannel('opods/model');
  const homePitch = HeroModelController.homePitch3d;
  late Harness d;
  late List<MethodCall> requests;
  late List<MethodCall> render;
  late bool available;
  late bool failOpen;

  setUp(() {
    d = Harness()..show();
    d.device['color'] = 2;
    requests = [];
    render = [];
    available = true;
    failOpen = false;
    final messenger =
        TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
    messenger.setMockMethodCallHandler(Devices.endpoint, (call) async {
      requests.add(call);
      if (call.method == 'modelFetch') {
        return available ? ['067410_2.model.mesh'] : null;
      }
      return null;
    });
    messenger.setMockMethodCallHandler(renderer, (call) async {
      render.add(call);
      if (call.method == 'open') {
        if (failOpen) throw PlatformException(code: 'unavailable');
        return 17;
      }
      return null;
    });
  });

  final hitbox = find.byKey(const ValueKey('deviceModelHitbox'));
  final stage = find.byKey(const ValueKey('modelInspectStage'));
  final texture = find.byType(Texture, skipOffstage: false);

  Future<void> showDashboard(
    WidgetTester t, {
    Size size = const Size(390, 844),
  }) async {
    t.view.physicalSize = size;
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    await t.pumpWidget(OPods(source: d));
    await t.pump();
    await t.pump(const Duration(milliseconds: 50));
    await t.pump(const Duration(milliseconds: 400));
  }

  void expectLiveModel(WidgetTester t) {
    expect(find.byType(BottomSheet), findsNothing);
    expect(texture, findsOneWidget);
    expect(t.widget<Texture>(texture).textureId, 17);
    expect(requests.where((c) => c.method == 'modelFetch'), hasLength(1));
    expect(render.where((c) => c.method == 'open'), hasLength(1));
    expect(render.where((c) => c.method == 'close'), isEmpty);

    // No artwork is cached for color 2. Its fallback icon must never fade
    // back in at the old position while the live texture moves away.
    expect(find.byIcon(Icons.earbuds_battery_rounded), findsNothing);
  }

  Map<Object?, Object?> lastPose() =>
      render.lastWhere((c) => c.method == 'pose').arguments
          as Map<Object?, Object?>;

  Future<void> finishDismissal(WidgetTester t) async {
    // The dashboard's automatic rotation resumes later; do not wait for it.
    await t.pump(const Duration(milliseconds: 500));
    await t.pump();
    expect(stage, findsNothing);
    expectLiveModel(t);
  }

  void saveHeadset() {
    const address = 'AA:BB:CC:DD:EE:01';
    d
      ..phase = 'connected'
      ..activeAddress = address
      ..addDevice(address, 'OPPO Enco X3');
    d.selectedSavedDevice!.addAll({'product': '067410', 'color': 2});
    d.setArtworkEntries({
      '067410_2': {
        'path': 'catalog.img',
        'modelPath': 'home.png',
        'colorName': '深灰',
      },
      '067410_1': {'path': 'white.img'},
    });
  }

  testWidgets('list and offline dashboard prefer the same model still', (
    t,
  ) async {
    saveHeadset();
    d.phase = 'idle';
    d.activeAddress = null;
    available = false;
    expect(d.productImage('067410', 1), 'white.img');
    expect(d.productImage('067410', 2), 'home.png');
    expect(d.productImage('067410', null), isNull);
    expect(d.currentArtwork?['path'], 'catalog.img');
    expect(d.currentArtwork?['colorName'], '深灰');
    final still = find.byWidgetPredicate(
      (w) =>
          w is Image &&
          w.image is FileImage &&
          (w.image as FileImage).file.path == 'home.png',
    );
    await showDashboard(t);
    expect(still, findsOneWidget);
    expect(requests, isEmpty);
    await t.tap(find.text('Enco X3'));
    await t.pump();
    await t.pump(const Duration(milliseconds: 180));
    expect(still, findsOneWidget);
    await t.pumpAndSettle();
    expect(find.byKey(const ValueKey('home.png')), findsOneWidget);
    expect(find.byKey(const ValueKey('catalog.img')), findsNothing);
    expect(t.takeException(), isNull);
  });

  testWidgets(
    'switcher eases the current texture home before showing the still',
    (t) async {
      saveHeadset();
      await showDashboard(t);
      await t.drag(hitbox, const Offset(75, 0));
      await t.pump();
      final yaw = lastPose()['yaw'] as double;
      expect(yaw, greaterThan(0));
      await t.tap(find.byTooltip('切换耳机'));
      await t.pump();
      await t.pump(const Duration(milliseconds: 90));
      final midway = lastPose()['yaw'] as double;
      expect(midway, greaterThan(0));
      expect(midway, lessThan(yaw));
      expect(find.byType(Texture), findsOneWidget);
      await t.pumpAndSettle();
      expect(lastPose()['yaw'], closeTo(0, .0001));
      expect(lastPose()['pitch'], homePitch);
      await t.tap(find.text('Enco X3'));
      await t.pump();
      await t.pump(const Duration(milliseconds: 180));
      expect(lastPose()['yaw'], closeTo(0, .0001));
      await t.pump(const Duration(milliseconds: 400));
      await t.pump();
      expectLiveModel(t);
      expect(t.takeException(), isNull);
      await t.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'switcher back gesture and back button fly the live model back to the dashboard',
    (t) async {
      saveHeadset();
      await showDashboard(t);
      final dashboardRect = t.getRect(texture);
      final lobby = find.byKey(const ValueKey('deviceLobby'));

      Future<Rect> openSwitcher() async {
        await t.tap(find.byTooltip('切换耳机'));
        await t.pumpAndSettle();
        expect(lobby, findsOneWidget);
        final thumbRect = t.getRect(find.byKey(const ValueKey('home.png')));
        expect(thumbRect.width, lessThan(dashboardRect.width));
        return thumbRect;
      }

      final thumbRect = await openSwitcher();

      // Canceling a predictive back gesture leaves the switcher untouched.
      await sendBackGesture('startBackGesture');
      await t.pump();
      await sendBackGesture('updateBackGestureProgress', progress: .55);
      await t.pump();
      await sendBackGesture('cancelBackGesture');
      await t.pumpAndSettle();
      expect(lobby, findsOneWidget);
      expect(t.getRect(find.byKey(const ValueKey('home.png'))), thumbRect);

      // Committing a predictive back gesture flies the live model smoothly back.
      await sendBackGesture('startBackGesture');
      await t.pump();
      await sendBackGesture('updateBackGestureProgress', progress: .55);
      await t.pump();
      await sendBackGesture('commitBackGesture');
      await t.pump();
      await t.pump(const Duration(milliseconds: 160));
      final gestureFlight = t.getRect(find.byType(Texture));
      expect(
        gestureFlight.width,
        inExclusiveRange(thumbRect.width, dashboardRect.width),
      );
      expect(
        gestureFlight.center.dx,
        inExclusiveRange(thumbRect.center.dx, dashboardRect.center.dx),
      );
      await t.pump(const Duration(milliseconds: 400));
      await t.pump();
      expect(lobby, findsNothing);
      expect(t.getRect(texture), dashboardRect);
      expectLiveModel(t);

      // The system back button runs the same Hero return flight.
      await openSwitcher();
      await t.binding.handlePopRoute();
      await t.pump();
      await t.pump(const Duration(milliseconds: 160));
      final buttonFlight = t.getRect(find.byType(Texture));
      expect(
        buttonFlight.width,
        inExclusiveRange(thumbRect.width, dashboardRect.width),
      );
      expect(
        buttonFlight.center.dx,
        inExclusiveRange(thumbRect.center.dx, dashboardRect.center.dx),
      );
      await t.pump(const Duration(milliseconds: 400));
      await t.pump();
      expect(lobby, findsNothing);
      expect(t.getRect(texture), dashboardRect);
      expectLiveModel(t);
      expect(t.takeException(), isNull);
      await t.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'switcher back gesture flies static artwork when no live model is open',
    (t) async {
      saveHeadset();
      available = false;
      await showDashboard(t);
      final still = find.byKey(const ValueKey('home.png'));
      final dashboardRect = t.getRect(still);
      final lobby = find.byKey(const ValueKey('deviceLobby'));

      await t.tap(find.byTooltip('切换耳机'));
      await t.pumpAndSettle();
      expect(lobby, findsOneWidget);
      final thumbRect = t.getRect(still);
      expect(thumbRect.width, lessThan(dashboardRect.width));

      await sendBackGesture('startBackGesture');
      await t.pump();
      await sendBackGesture('updateBackGestureProgress', progress: .5);
      await t.pump();
      await sendBackGesture('commitBackGesture');
      await t.pump();
      await t.pump(const Duration(milliseconds: 160));
      final midRect = t.getRect(still);
      expect(
        midRect.width,
        inExclusiveRange(thumbRect.width, dashboardRect.width),
      );
      await t.pumpAndSettle();
      expect(lobby, findsNothing);
      expect(t.getRect(still), dashboardRect);
      expect(t.takeException(), isNull);
      await t.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'the inline model spins, scrubs and moves to the center without a preview flash',
    (t) async {
      await showDashboard(t);

      // Inline stage automatically fetches and opens a single Filament texture.
      expect(requests.where((c) => c.method == 'modelFetch'), hasLength(1));
      expect(
        jsonDecode(
          requests.firstWhere((c) => c.method == 'modelFetch').arguments
              as String,
        ),
        {'product': '067410', 'color': 2, 'force': false},
      );
      expect(render.where((c) => c.method == 'open'), hasLength(1));
      final inlineTexture = find.descendant(
        of: find.byType(HeroModelStage),
        matching: find.byType(Texture),
      );
      expect(inlineTexture, findsOneWidget);
      expect(t.widget<Texture>(inlineTexture).textureId, 17);

      // Ultra-slow continuous auto-spin advances yaw smoothly per vsync while holding home pitch.
      final posesBefore = render.where((c) => c.method == 'pose').length;
      await t.pump(const Duration(milliseconds: 250));
      await t.pump(const Duration(milliseconds: 250));
      final posesWarm = render.where((c) => c.method == 'pose').toList();
      expect(posesWarm.length, greaterThan(posesBefore));
      final yawBeforeTick = (posesWarm.last.arguments as Map)['yaw'] as double;
      await t.pump(const Duration(milliseconds: 16));
      final posesAfter = render.where((c) => c.method == 'pose').toList();
      expect(posesAfter.length, greaterThan(posesWarm.length));
      final spinPose = posesAfter.last.arguments as Map;
      expect(spinPose['id'], 17);
      final deltaYaw = (spinPose['yaw'] as double) - yawBeforeTick;
      expect(deltaYaw, greaterThan(0.0));
      expect(deltaYaw, lessThan(math.pi * 2 / 720));
      expect(spinPose['pitch'], closeTo(math.pi / 12, 0.0001));

      // Horizontal drag on the inline model scrubs yaw without changing pitch.
      final yawBeforeDrag = spinPose['yaw'] as double;
      await t.drag(hitbox, const Offset(80, 0));
      await t.pump(const Duration(milliseconds: 50));
      final dragPose = lastPose();
      expect(dragPose['yaw'], isNot(closeTo(yawBeforeDrag, 0.001)));
      expect(dragPose['pitch'], closeTo(math.pi / 12, 0.0001));

      final origin = t.getRect(texture);
      final liveSurface = t.element(texture);
      await t.tap(hitbox);
      await t.pump();
      expectLiveModel(t);
      await t.pump(const Duration(milliseconds: 100));
      expectLiveModel(t);
      final moving = t.getRect(texture);
      await t.pumpAndSettle();
      expectLiveModel(t);
      expect(t.element(texture), same(liveSurface));
      final expanded = t.getRect(stage);
      expect(
        expanded.center,
        within(distance: 1, from: const Offset(195, 422)),
      );
      expect(expanded.width, greaterThan(390 * .8));
      expect(moving.width, inExclusiveRange(origin.width, expanded.width));
      expect(
        moving.center.dy,
        inExclusiveRange(origin.center.dy, expanded.center.dy),
      );
      expect(lastPose()['yaw'], closeTo(dragPose['yaw'] as double, .001));
      expect(find.byTooltip('旋转一周'), findsOneWidget);

      await t.timedDrag(
        stage,
        const Offset(72, 40),
        const Duration(milliseconds: 240),
      );
      await t.pumpAndSettle();
      final inspectPose = lastPose();
      expect(inspectPose['id'], 17);
      expect(inspectPose['pitch'], greaterThan(math.pi / 12));
      expect(
        inspectPose['yaw'],
        isNot(closeTo(dragPose['yaw'] as double, .001)),
      );

      await t.tapAt(const Offset(20, 80));
      await t.pump();
      await t.pump(const Duration(milliseconds: 100));
      expectLiveModel(t);
      final yaw = inspectPose['yaw'] as double;
      expect(lastPose()['yaw'], closeTo(yaw, .001));
      expect(
        lastPose()['pitch'],
        inExclusiveRange(homePitch, inspectPose['pitch'] as double),
      );
      await finishDismissal(t);
      expect(t.getRect(texture), origin);
      expect(t.element(texture), same(liveSurface));
      expect(lastPose()['yaw'], closeTo(yaw, .001));
      expect(lastPose()['pitch'], closeTo(homePitch, .001));

      // Keep the chosen heading through the cooldown, then spin level.
      await t.pump(const Duration(milliseconds: 1500));
      await t.pump(const Duration(milliseconds: 200));
      expect(lastPose()['yaw'], closeTo(yaw, .001));
      await t.pump(const Duration(milliseconds: 600));
      await t.pump(const Duration(milliseconds: 250));
      expect(lastPose()['yaw'], isNot(closeTo(yaw, .001)));
      expect(lastPose()['pitch'], closeTo(homePitch, .001));
      await t.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'pinch zoom, double-tap reset and toolbar act on the live model',
    (t) async {
      await showDashboard(t);
      await t.tap(hitbox);
      await t.pumpAndSettle();
      final center = t.getCenter(stage);
      final width = t.getRect(texture).width;
      await t.timedDrag(
        stage,
        const Offset(50, 60),
        const Duration(milliseconds: 250),
      );
      await t.pumpAndSettle();
      expect(lastPose()['pitch'], greaterThan(math.pi / 12));

      final left = await t.startGesture(center - const Offset(40, 0));
      final right = await t.startGesture(center + const Offset(40, 0));
      for (final distance in [70.0, 100.0]) {
        await left.moveTo(center - Offset(distance, 0));
        await right.moveTo(center + Offset(distance, 0));
        await t.pump(const Duration(milliseconds: 16));
      }
      await left.up();
      await right.up();
      await t.pumpAndSettle();
      expect(t.getRect(texture).width, greaterThan(width * 1.1));
      expectLiveModel(t);

      await t.tapAt(center);
      await t.pump(const Duration(milliseconds: 100));
      await t.tapAt(center);
      await t.pumpAndSettle();
      expect(t.getRect(texture).width, closeTo(width, .1));
      expect(lastPose()['yaw'], closeTo(0, .001));
      expect(lastPose()['pitch'], closeTo(math.pi / 12, .001));

      await t.tap(find.byTooltip('旋转一周'));
      await t.pump();
      await t.pump(const Duration(milliseconds: 300));
      await t.tap(find.byTooltip('暂停旋转'));
      await t.pumpAndSettle();
      final paused = lastPose()['yaw'] as double;
      expect(paused, greaterThan(0));
      await t.pump(const Duration(milliseconds: 200));
      expect(lastPose()['yaw'], paused);
      await t.tap(find.byTooltip('回到正面'));
      await t.pumpAndSettle();
      expect(lastPose()['yaw'], closeTo(0.0, .001));
      await t.binding.handlePopRoute();
      await t.pump();
      await finishDismissal(t);
      await t.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'system back preserves the model pose on cancel and levels it on commit',
    (t) async {
      await showDashboard(t);
      final origin = t.getRect(texture);
      await t.tap(hitbox);
      await t.pumpAndSettle();
      final expanded = t.getRect(texture);
      await t.timedDrag(
        stage,
        const Offset(48, -64),
        const Duration(milliseconds: 240),
      );
      await t.pumpAndSettle();
      final pitch = lastPose()['pitch'] as double;
      expect(pitch, lessThan(homePitch));
      final yaw = lastPose()['yaw'] as double;

      Future<void> startBack() async {
        await sendBackGesture('startBackGesture');
        await t.pump();
        await sendBackGesture('updateBackGestureProgress', progress: .55);
        await t.pump();
        expectLiveModel(t);
      }

      await startBack();
      await sendBackGesture('cancelBackGesture');
      await t.pumpAndSettle();
      expect(stage, findsOneWidget);
      expect(t.getRect(texture), expanded);
      expect(lastPose()['pitch'], closeTo(pitch, .001));
      expect(lastPose()['yaw'], closeTo(yaw, .001));
      expectLiveModel(t);

      await startBack();
      await sendBackGesture('commitBackGesture');
      await t.pump();
      await t.pump(const Duration(milliseconds: 100));
      expect(
        t.getRect(texture).width,
        inExclusiveRange(origin.width, expanded.width),
      );
      expect(lastPose()['pitch'], inExclusiveRange(pitch, homePitch));
      await finishDismissal(t);
      expect(t.getRect(texture), origin);
      expect(lastPose()['pitch'], closeTo(homePitch, .001));
      expect(lastPose()['yaw'], closeTo(yaw, .001));
      await t.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'reduced motion keeps the live texture and never overlays cached artwork',
    (t) async {
      t.platformDispatcher.accessibilityFeaturesTestValue =
          const FakeAccessibilityFeatures(disableAnimations: true);
      addTearDown(t.platformDispatcher.clearAccessibilityFeaturesTestValue);
      const artwork = 'assets/devices/enco_x3.webp';
      d.setArtworkEntries({
        '067410_2': {'status': 'ready', 'path': artwork},
      });
      await showDashboard(t);
      final liveSurface = t.element(texture);
      final origin = t.getRect(texture);
      final preview = find.byKey(const ValueKey(artwork), skipOffstage: false);
      expect(preview, findsNothing);
      await t.tap(hitbox);
      await t.pump();
      expect(
        t.getCenter(stage),
        within(distance: .01, from: const Offset(195, 422)),
      );
      expect(t.element(texture), same(liveSurface));
      expect(preview, findsNothing);
      await t.timedDrag(
        stage,
        const Offset(60, 55),
        const Duration(milliseconds: 180),
      );
      await t.pump();
      final yaw = lastPose()['yaw'] as double;
      expect(lastPose()['pitch'], greaterThan(homePitch));
      await t.tapAt(const Offset(20, 60));
      await t.pump();
      expect(stage, findsNothing);
      expect(lastPose()['yaw'], closeTo(yaw, .001));
      expect(lastPose()['pitch'], closeTo(homePitch, .001));
      expect(t.getRect(texture), origin);
      expect(t.element(texture), same(liveSurface));
      expect(preview, findsNothing);
      expectLiveModel(t);
      await t.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'landscape keeps controls clear and returns to the resized dashboard',
    (t) async {
      await showDashboard(t);
      final liveSurface = t.element(texture);
      await t.tap(hitbox);
      await t.pumpAndSettle();
      t.view.physicalSize = const Size(760, 360);
      await t.pumpAndSettle();
      expect(
        t.getCenter(stage),
        within(distance: .01, from: const Offset(380, 180)),
      );
      final reset = find.byTooltip('回到正面');
      expect(reset.hitTestable(), findsOneWidget);
      expect(t.getRect(reset).left, greaterThan(t.getRect(stage).right));
      final newOrigin = t.getRect(find.byType(HeroModelStage));
      await t.tapAt(const Offset(20, 40));
      await t.pump();
      await finishDismissal(t);
      expect(t.getRect(texture), newOrigin);
      expect(t.element(texture), same(liveSurface));
      await t.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'color selection replaces the inspector even on a narrow display',
    (t) async {
      d.setArtworkEntries({
        '067410_2': {
          'status': 'ready',
          'choices': [
            {'name': '米白', 'image': 'https://example.invalid/white.webp'},
            {'name': '深灰', 'image': 'https://example.invalid/gray.webp'},
          ],
        },
      });
      await showDashboard(t, size: const Size(320, 568));
      await t.tap(hitbox);
      await t.pumpAndSettle();
      expectLiveModel(t);
      final colors = find.byTooltip('切换配色');
      expect(colors.hitTestable(), findsOneWidget);
      expect(t.getRect(stage).overlaps(t.getRect(colors)), isFalse);
      await t.tap(colors);
      await t.pumpAndSettle();
      expect(stage, findsNothing);
      expect(find.text('选择耳机配色'), findsOneWidget);
      expect(find.byType(BottomSheet), findsOneWidget);
      expect(t.takeException(), isNull);
      await t.pumpWidget(const SizedBox.shrink());
    },
  );

  testWidgets(
    'a color change releases the old texture and dismisses the stale viewer',
    (t) async {
      await showDashboard(t);
      await t.tap(hitbox);
      await t.pumpAndSettle();
      expect(stage, findsOneWidget);
      available = false;
      d.device['color'] = 3;
      d.emit();
      await t.pump();
      await t.pumpAndSettle();
      expect(render.where((c) => c.method == 'close'), hasLength(1));
      expect(stage, findsNothing);
      expect(texture, findsNothing);
      expect(t.takeException(), isNull);
      await t.pumpWidget(const SizedBox.shrink());
      await t.pump();
    },
  );

  testWidgets('missing color and empty responses stay on static fallback', (
    t,
  ) async {
    d.device.remove('color');
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    expect(requests, isEmpty);
    expect(render, isEmpty);

    available = false;
    d.device['color'] = 1;
    d.emit();
    await t.pumpAndSettle();
    expect(requests.where((c) => c.method == 'modelFetch'), hasLength(1));
    expect(render, isEmpty);
    expect(find.byType(Texture), findsNothing);
  });

  testWidgets('offline headset and scrolled-away showcase pause spin', (
    t,
  ) async {
    t.view.physicalSize = const Size(390, 560);
    t.view.devicePixelRatio = 1;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);

    await t.pumpWidget(OPods(source: d));
    await t.pump();
    await t.pump(const Duration(milliseconds: 60));

    // Scroll borderless showcase off-screen -> spin pauses.
    await t.drag(find.byType(ListView), const Offset(0, -360));
    await t.pump();
    await t.pump(const Duration(milliseconds: 120));
    final countWhenObscured = render.where((c) => c.method == 'pose').length;
    await t.pump(const Duration(milliseconds: 400));
    expect(render.where((c) => c.method == 'pose').length, countWhenObscured);

    // Scroll back to top -> spin resumes.
    await t.drag(find.byType(ListView), const Offset(0, 420));
    await t.pump();
    await t.pump();
    await t.pump(const Duration(milliseconds: 250));
    await t.pump(const Duration(milliseconds: 250));
    expect(
      render.where((c) => c.method == 'pose').length,
      greaterThan(countWhenObscured),
    );

    // Offline headset keeps the cached 3D model visible and still (no auto-spin).
    d.addDevice('AA:BB:CC:DD:EE:01', 'OPPO Enco X3');
    d.selectedSavedDevice!['product'] = '067410';
    d.selectedSavedDevice!['color'] = 2;
    d.phase = 'idle';
    d.activeAddress = null;
    d.device = {};
    d.emit();
    await t.pump();
    await t.pump(const Duration(milliseconds: 60));
    expect(find.byType(Texture), findsOneWidget);
    final countWhenOffline = render.where((c) => c.method == 'pose').length;
    await t.pump(const Duration(milliseconds: 250));
    await t.pump(const Duration(milliseconds: 250));
    expect(render.where((c) => c.method == 'pose').length, countWhenOffline);
    expect(t.takeException(), isNull);
    await t.pumpWidget(const SizedBox.shrink());
    await t.pump();
  });

  testWidgets('renderer failure keeps fallback and supports forced retry', (
    t,
  ) async {
    failOpen = true;
    await t.pumpWidget(OPods(source: d));
    await t.pumpAndSettle();
    expect(find.byType(Texture), findsNothing);

    await t.tap(hitbox);
    await t.pumpAndSettle();
    expect(find.text('重新加载模型'), findsOneWidget);
    expect(find.byType(BottomSheet), findsNothing);

    failOpen = false;
    await t.tap(find.text('重新加载模型'));
    await t.pump();
    await t.pump(const Duration(milliseconds: 100));
    expect(
      (jsonDecode(requests.last.arguments as String) as Map)['force'],
      isTrue,
    );
    expect(stage, findsOneWidget);
    expect(t.widget<Texture>(texture).textureId, 17);

    await t.pumpWidget(const SizedBox.shrink());
    await t.pump();
    expect(render.last.method, 'close');
  });
}
