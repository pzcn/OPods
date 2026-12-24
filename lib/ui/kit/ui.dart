export 'adapter.dart';
export 'components.dart';
export 'navigation.dart';
export 'overlays.dart';
export 'style.dart';
export 'tokens.dart';

import 'package:flutter/widgets.dart';

import 'adapter.dart';
import 'adapters/miuix/miuix_adapter.dart';
import 'adapters/prism/prism_adapter.dart';
import 'style.dart';

/// Central registry resolving a [UiStyle] to its singleton [UiKitAdapter].
abstract final class UiKitRegistry {
  static const PrismKitAdapter _prism = PrismKitAdapter();
  static const MiuixKitAdapter _miuix = MiuixKitAdapter();

  static UiKitAdapter adapterFor(UiStyle style) => switch (style) {
    UiStyle.prism => _prism,
    UiStyle.miuix => _miuix,
  };

  /// All localization delegates needed by registered adapters.
  static List<LocalizationsDelegate<dynamic>> get localizationsDelegates => [
    ..._prism.localizationsDelegates,
    ..._miuix.localizationsDelegates,
  ];
}
