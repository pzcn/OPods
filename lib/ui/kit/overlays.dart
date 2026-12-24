import 'package:material_ui/material_ui.dart';

import 'style.dart';
import 'tokens.dart';

typedef UiPopupOpen = void Function();

/// Section header grouping consecutive [UiMenuItem]s in a [UiPopupMenu].
@immutable
class UiMenuSection {
  const UiMenuSection({this.title});

  final String? title;
}

/// Semantic menu item rendered by the active UI backend's popup menu.
@immutable
class UiMenuItem {
  const UiMenuItem({
    required this.label,
    this.detail,
    this.subtitle,
    this.checked,
    this.danger = false,
    this.section,
    this.onPressed,
  });

  final String label;
  final String? detail;
  final String? subtitle;
  final bool? checked;
  final bool danger;
  final UiMenuSection? section;
  final VoidCallback? onPressed;
}

class UiPopupMenu extends StatelessWidget {
  const UiPopupMenu({super.key, required this.items, this.maxVisibleItems});

  final List<UiMenuItem> items;
  final int? maxVisibleItems;

  @override
  Widget build(BuildContext context) => context.uiKit.buildPopupMenu(
    context: context,
    items: items,
    maxVisibleItems: maxVisibleItems,
  );
}

class UiPopupAnchor extends StatelessWidget {
  const UiPopupAnchor({
    super.key,
    this.bare = false,
    this.placement = UiPopupPlacement.overAnchorEnd,
    this.avoidOf,
    required this.targetBuilder,
    required this.popupBuilder,
  });

  final bool bare;
  final UiPopupPlacement placement;
  final Rect? Function()? avoidOf;
  final Widget Function(UiPopupOpen open) targetBuilder;
  final WidgetBuilder popupBuilder;

  @override
  Widget build(BuildContext context) => context.uiKit.buildPopupAnchor(
    context: context,
    bare: bare,
    placement: placement,
    avoidOf: avoidOf,
    targetBuilder: targetBuilder,
    popupBuilder: popupBuilder,
  );
}

class UiPopupValueText extends StatelessWidget {
  const UiPopupValueText(
    this.value, {
    super.key,
    this.alignment = AlignmentDirectional.centerEnd,
  });

  final String value;
  final AlignmentGeometry alignment;

  @override
  Widget build(BuildContext context) => context.uiKit.buildPopupValueText(
    context: context,
    value: value,
    alignment: alignment,
  );
}

class UiAlertDialog extends StatelessWidget {
  const UiAlertDialog({
    super.key,
    required this.title,
    this.trailing,
    this.child,
    this.actions,
    this.hasFields = false,
    this.destructive = false,
  });

  final String title;
  final Widget? trailing;
  final Widget? child;
  final List<Widget>? actions;
  final bool hasFields;
  final bool destructive;

  @override
  Widget build(BuildContext context) => context.uiKit.buildAlertDialog(
    context: context,
    title: title,
    trailing: trailing,
    child: child,
    actions: actions,
    hasFields: hasFields,
    destructive: destructive,
  );
}

Future<T?> showUiDialog<T>({
  required BuildContext context,
  required Widget child,
  bool dismissible = true,
}) => context.uiKit.showDialogOverlay<T>(
  context: context,
  child: child,
  dismissible: dismissible,
);

Future<void> showUiPopupMenu({
  required BuildContext context,
  required Rect? Function() anchorOf,
  UiPopupPlacement placement = UiPopupPlacement.belowPoint,
  required List<UiMenuItem> items,
  Rect? avoid,
  int? maxVisibleItems,
}) => context.uiKit.showPopupMenu(
  context: context,
  anchorOf: anchorOf,
  placement: placement,
  items: items,
  avoid: avoid,
  maxVisibleItems: maxVisibleItems,
);

void showUiNotice(
  BuildContext context,
  String message, {
  UiBannerLevel level = UiBannerLevel.info,
}) => context.uiKit.showNotice(context, message, level: level);

class UiSheetDragHandle extends StatelessWidget {
  const UiSheetDragHandle({super.key});

  @override
  Widget build(BuildContext context) =>
      context.uiKit.buildSheetDragHandle(context);
}
