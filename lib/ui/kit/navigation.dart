import 'package:material_ui/material_ui.dart';

import 'adapter.dart';
import 'style.dart';
import 'tokens.dart';

/// Top-level destination item for bottom navigation bars and floating docks.
@immutable
class UiNavDestination {
  const UiNavDestination({
    required this.glyph,
    required this.icon,
    required this.label,
  });

  final UiTabGlyph glyph;
  final IconData icon;
  final String label;
}

/// Root wrapper installed inside [MaterialApp.builder] that mounts the active
/// [UiKitAdapter]'s theme, overlay hosts, and glass scopes without rebuilding
/// the [Navigator] route stack when switching [UiStyle].
class UiAppRoot extends StatelessWidget {
  const UiAppRoot({
    super.key,
    required this.adapter,
    required this.appearance,
    required this.child,
  });

  final UiKitAdapter adapter;
  final UiAppearance appearance;
  final Widget child;

  @override
  Widget build(BuildContext context) => UiKitScope(
    adapter: adapter,
    child: adapter.buildAppRoot(
      context: context,
      appearance: appearance,
      child: child,
    ),
  );
}

class UiNavBar extends StatelessWidget {
  const UiNavBar({
    super.key,
    required this.selectedIndex,
    required this.onDestinationSelected,
    required this.destinations,
  });

  final int selectedIndex;
  final ValueChanged<int> onDestinationSelected;
  final List<UiNavDestination> destinations;

  @override
  Widget build(BuildContext context) => context.uiKit.buildNavBar(
    context: context,
    selectedIndex: selectedIndex,
    onDestinationSelected: onDestinationSelected,
    destinations: destinations,
  );
}

class UiNavDock extends StatelessWidget {
  const UiNavDock({
    super.key,
    required this.selectedIndex,
    required this.onDestinationSelected,
    required this.destinations,
    required this.glassGroup,
  });

  final int selectedIndex;
  final ValueChanged<int> onDestinationSelected;
  final List<UiNavDestination> destinations;
  final Object glassGroup;

  static double insetOf(BuildContext context) =>
      context.uiKit.navDockInsetOf(context);

  @override
  Widget build(BuildContext context) => context.uiKit.buildNavDock(
    context: context,
    selectedIndex: selectedIndex,
    onDestinationSelected: onDestinationSelected,
    destinations: destinations,
    glassGroup: glassGroup,
  );
}

PreferredSizeWidget uiScaffoldBar({
  required BuildContext context,
  required Color backgroundColor,
  required WidgetBuilder builder,
}) => context.uiKit.buildScaffoldBar(
  context: context,
  backgroundColor: backgroundColor,
  builder: builder,
);

class UiAppBar extends StatelessWidget {
  const UiAppBar({
    super.key,
    this.leading,
    this.title,
    this.actions = const [],
  });

  final Widget? leading;
  final Widget? title;
  final List<Widget> actions;

  @override
  Widget build(BuildContext context) => context.uiKit.buildAppBar(
    context: context,
    leading: leading,
    title: title,
    actions: actions,
  );
}

class UiFloatingHeader extends StatelessWidget {
  const UiFloatingHeader({
    super.key,
    required this.backgroundColor,
    required this.fadeStart,
    this.overhang = 0,
    required this.child,
  });

  final Color backgroundColor;
  final double fadeStart;
  final double overhang;
  final Widget child;

  @override
  Widget build(BuildContext context) => context.uiKit.buildFloatingHeader(
    context: context,
    backgroundColor: backgroundColor,
    fadeStart: fadeStart,
    overhang: overhang,
    child: child,
  );
}

/// Keeps a tab subtree alive across tab switches without tying business code
/// to any specific UI library's KeepAlive helper.
class UiKeepScope extends StatefulWidget {
  const UiKeepScope({super.key, required this.child});

  final Widget child;

  @override
  State<UiKeepScope> createState() => _UiKeepScopeState();
}

class _UiKeepScopeState extends State<UiKeepScope>
    with AutomaticKeepAliveClientMixin {
  @override
  bool get wantKeepAlive => true;

  @override
  Widget build(BuildContext context) {
    super.build(context);
    return widget.child;
  }
}

/// Memoizes a subtree while [inputs] remain element-wise equal.
class UiMemoBuilder extends StatefulWidget {
  const UiMemoBuilder({super.key, required this.inputs, required this.builder});

  final List<Object?> inputs;
  final WidgetBuilder builder;

  @override
  State<UiMemoBuilder> createState() => _UiMemoBuilderState();
}

class _UiMemoBuilderState extends State<UiMemoBuilder> {
  List<Object?>? _lastInputs;
  Widget? _cached;

  bool _sameInputs(List<Object?> a, List<Object?> b) {
    if (a.length != b.length) return false;
    for (var i = 0; i < a.length; i++) {
      if (a[i] != b[i]) return false;
    }
    return true;
  }

  @override
  Widget build(BuildContext context) {
    if (_cached == null ||
        _lastInputs == null ||
        !_sameInputs(_lastInputs!, widget.inputs)) {
      _lastInputs = List<Object?>.of(widget.inputs);
      _cached = widget.builder(context);
    }
    return _cached!;
  }
}
