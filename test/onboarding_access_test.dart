import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/i18n.dart';
import 'package:opods/ui/onboarding_access.dart';
import 'package:prism_ui/prism_ui.dart' as p;

class _AccessDevice extends Devices {
  final calls = <(String, Data)>[];
  Iterable<String> get sent => calls.map((call) => call.$1);

  @override
  Future<void> request(String op, [Data args = const {}]) async {
    calls.add((op, args));
  }

  void emit() => notifyListeners();
}

Future<void> _open(WidgetTester t, _AccessDevice d) async {
  addTearDown(d.dispose);
  resolveLanguage(d.language, const Locale('zh'));
  await t.pumpWidget(
    MaterialApp(
      home: Builder(
        builder: (context) => p.MeasureScope(
          measure: p.Measure.of(
            context,
            MediaQuery.textScalerOf(context).scale(1),
          ),
          child: ListView(
            padding: const EdgeInsets.all(20),
            children: [OnboardingAccess(d: d)],
          ),
        ),
      ),
    ),
  );
  await t.pumpAndSettle();
}

Future<void> _tap(WidgetTester t, Finder target) async {
  await t.ensureVisible(target);
  await t.tap(target);
  await t.pumpAndSettle();
}

void main() {
  testWidgets('access is opt-in and denials offer separate settings links', (
    t,
  ) async {
    final d = _AccessDevice()
      ..env = {'api': 36, 'allowed': false, 'notices': false};
    await _open(t, d);
    expect(d.sent, isNot(contains('authorize')));
    expect(d.sent, isNot(contains('authorizeNotifications')));
    expect(find.text('实时通知'), findsNothing);

    await _tap(t, find.text('附近设备'));
    expect(d.sent.last, 'authorize');
    await _tap(t, find.text('附近设备'));
    expect(d.calls.last.$2['target'], 'app');
    await _tap(t, find.text('耳机通知'));
    expect(d.sent.last, 'authorizeNotifications');
    await _tap(t, find.text('耳机通知'));
    expect(d.calls.last.$2['target'], 'notices');

    await _tap(t, find.text('后台自动感知'));
    expect(d.autoConnect, isFalse);
    expect(d.calls.last.$1, 'companionSync');
    expect(d.calls.last.$2['autoConnect'], isFalse);
    expect(d.sent, isNot(contains('companionAssociate')));
  });

  testWidgets('live access follows notification and channel grants', (t) async {
    final d = _AccessDevice()
      ..env = {
        'api': 36,
        'allowed': true,
        'notices': false,
        'promotable': false,
      };
    await _open(t, d);
    d.env.addAll({'notices': true, 'channelBlocked': true});
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('实时通知'), findsNothing);
    await _tap(t, find.text('耳机通知'));
    expect(d.calls.last.$2['target'], 'channel');

    d.env['channelBlocked'] = false;
    d.emit();
    await t.pumpAndSettle();
    expect(find.byIcon(Icons.check_circle_rounded), findsNWidgets(2));
    await _tap(t, find.text('实时通知'));
    expect(d.liveEnabled, isTrue);
    expect(d.calls.last.$1, 'notification');
    await _tap(t, find.text('未允许实时通知'));
    expect(d.calls.last.$2['target'], 'live');
    d.env['promotable'] = true;
    d.emit();
    await t.pumpAndSettle();
    expect(find.text('未允许实时通知'), findsNothing);
  });

  testWidgets('older systems omit unavailable permissions on small screens', (
    t,
  ) async {
    t.view.physicalSize = const Size(320, 640);
    t.view.devicePixelRatio = 1;
    t.platformDispatcher.textScaleFactorTestValue = 1.3;
    addTearDown(t.view.resetPhysicalSize);
    addTearDown(t.view.resetDevicePixelRatio);
    addTearDown(t.platformDispatcher.clearTextScaleFactorTestValue);
    final d = _AccessDevice()
      ..setLanguage('en')
      ..env = {'api': 30, 'allowed': true, 'notices': false};
    await _open(t, d);
    expect(find.text('Nearby devices'), findsNothing);
    expect(find.text('Live Updates'), findsNothing);
    await _tap(t, find.text('Earbud notifications'));
    expect(d.calls.last.$2['target'], 'notices');
    expect(t.takeException(), isNull);
  });
}
