import 'dart:async';

import 'package:flutter/widgets.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:opods/i18n.dart';

Future<void> testExecutable(FutureOr<void> Function() testMain) async {
  // Keep existing Chinese UI assertions independent of the test host's locale.
  setUp(() {
    final dispatcher =
        TestWidgetsFlutterBinding.ensureInitialized().platformDispatcher;
    dispatcher.localeTestValue = const Locale('zh', 'CN');
    resolveLanguage('system', dispatcher.locale);
    addTearDown(dispatcher.clearLocaleTestValue);
  });
  await testMain();
}
