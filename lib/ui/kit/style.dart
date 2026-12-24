import 'package:material_ui/material_ui.dart';

import 'adapter.dart';
import 'adapters/prism/prism_adapter.dart';

/// Features supported by the UI adapter and exposed in the theme settings.
@immutable
class UiCapabilities {
  const UiCapabilities({
    required this.supportsFloatingBar,
    required this.supportsGlass,
  });

  final bool supportsFloatingBar;
  final bool supportsGlass;
}

/// Exposes the active [UiKitAdapter] down the widget tree.
class UiKitScope extends InheritedWidget {
  const UiKitScope({super.key, required this.adapter, required super.child});

  final UiKitAdapter adapter;

  static const UiKitAdapter defaultAdapter = PrismKitAdapter();

  static UiKitAdapter of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<UiKitScope>()?.adapter ??
      defaultAdapter;

  static UiKitAdapter? maybeOf(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<UiKitScope>()?.adapter;

  @override
  bool updateShouldNotify(UiKitScope oldWidget) => oldWidget.adapter != adapter;
}

extension UiKitContext on BuildContext {
  UiKitAdapter get uiKit => UiKitScope.of(this);
  UiCapabilities get uiCapabilities => uiKit.capabilities;
}
