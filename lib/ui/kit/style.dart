import 'package:material_ui/material_ui.dart';

import '../../i18n.dart';
import 'adapter.dart';
import 'adapters/prism/prism_adapter.dart';

/// Supported top-level UI design languages in OPods.
///
/// Business pages and shared widgets depend only on [UiStyle] and
/// [UiCapabilities], never on concrete UI library packages.
enum UiStyle {
  prism('prism'),
  miuix('miuix');

  const UiStyle(this.id);

  final String id;

  static UiStyle fromId(Object? raw) => switch (raw) {
    'miuix' => UiStyle.miuix,
    _ => UiStyle.prism,
  };

  String get label => switch (this) {
    UiStyle.prism => 'Prism',
    UiStyle.miuix => 'Miuix',
  };

  String get subtitle => switch (this) {
    UiStyle.prism => tr('液态玻璃与灵动胶囊风格', 'Liquid glass & floating capsules'),
    UiStyle.miuix => tr(
      'HyperOS 超椭圆与弹簧质感',
      'HyperOS squircles & spring motion',
    ),
  };
}

/// Capabilities declared by a [UiKitAdapter] so Theme settings and shells can
/// adapt cleanly without `if (style == ...)` branches scattered across pages.
@immutable
class UiCapabilities {
  const UiCapabilities({
    this.supportsFloatingBar = true,
    this.supportsGlass = true,
    this.supportsGlassQuality = false,
    this.supportsColorStyles = true,
    this.usesSquircleCorners = false,
  });

  /// Whether the adapter provides a floating bottom navigation dock in
  /// addition to a standard docked bottom navigation bar.
  final bool supportsFloatingBar;

  /// Whether the adapter supports translucent / glass chrome.
  final bool supportsGlass;

  /// Whether the adapter differentiates multi-tier glass quality levels
  /// (`ultra` / `standard` / `off`) rather than a binary on/off switch.
  final bool supportsGlassQuality;

  /// Whether the adapter maps OPods's 4 color styles (`vivid`, `tinted`,
  /// `soft`, `monochrome`).
  final bool supportsColorStyles;

  /// Whether cards and controls render continuous-curvature squircles.
  final bool usesSquircleCorners;
}

/// Exposes the active [UiKitAdapter] down the widget tree.
class UiKitScope extends InheritedWidget {
  const UiKitScope({super.key, required this.adapter, required super.child});

  final UiKitAdapter adapter;

  static final UiKitAdapter _fallback = PrismKitAdapter();

  static UiKitAdapter of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<UiKitScope>()?.adapter ??
      _fallback;

  static UiKitAdapter? maybeOf(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<UiKitScope>()?.adapter;

  @override
  bool updateShouldNotify(UiKitScope oldWidget) =>
      oldWidget.adapter.style != adapter.style || oldWidget.adapter != adapter;
}

extension UiKitContext on BuildContext {
  UiKitAdapter get uiKit => UiKitScope.of(this);
  UiStyle get uiStyle => uiKit.style;
  UiCapabilities get uiCapabilities => uiKit.capabilities;
}
