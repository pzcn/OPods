import 'dart:ui' as ui show Image;

import 'package:flutter/rendering.dart' show RenderRepaintBoundary;
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/icons/icons.dart' show Glyph, GlyphIcon, Glyphs;
import 'package:prism_ui/prism_ui.dart' as p;

import '../../adapter.dart';
import '../../navigation.dart';
import '../../overlays.dart';
import '../../style.dart';
import '../../tokens.dart';
import 'prism_glyphs.dart';
import 'prism_strings.dart';

/// [UiKitAdapter] backed by `prism_ui` (liquid glass, floating capsule dock,
/// anchored morphing popups).
class PrismKitAdapter extends UiKitAdapter {
  const PrismKitAdapter();

  @override
  UiStyle get style => UiStyle.prism;

  @override
  UiCapabilities get capabilities => const UiCapabilities(
    supportsFloatingBar: true,
    supportsGlass: true,
    supportsGlassQuality: true,
    supportsColorStyles: true,
    usesSquircleCorners: false,
  );

  @override
  List<LocalizationsDelegate<dynamic>> get localizationsDelegates => const [
    PrismStringsDelegate(),
  ];

  @override
  String systemFontFamily(TargetPlatform platform) =>
      p.systemFontOf(platform).family;

  @override
  List<String>? fontFamilyFallback({
    required TargetPlatform platform,
    required List<Locale> locales,
    String? fontFamily,
  }) => p.appFontFamilyFallback(
    platform: platform,
    locales: locales,
    fontFamily: fontFamily,
  );

  @override
  double get pageToolbarHeight => p.pageToolbarHeight;

  @override
  double get segmentedControlOverhangY => p.segmentedControlOverhangY;

  @override
  bool isGlassEnabled(BuildContext context) => p.LiquidGlassScope.of(context);

  OutlinedBorder _toPrismShape(UiShape shape) {
    final base = shape.isFull ? p.AppShape.full : p.AppShape.all(shape.radius);
    return shape.side == BorderSide.none
        ? base
        : base.copyWith(side: shape.side);
  }

  @override
  ShapeBorder shapeBorderOf(BuildContext context, UiShape shape) =>
      _toPrismShape(shape);

  @override
  Color floatingSurfaceColorOf(BuildContext context) {
    final scheme = p.ColorScheme.of(context);
    return p.SurfaceLevel.floatingOf(scheme).colorOf(scheme);
  }

  @override
  TextStyle textStyleOf(BuildContext context, UiTextRole role) =>
      switch (role) {
        UiTextRole.headline => p.AppTextStyle.headline.of(context),
        UiTextRole.subheadline => p.AppTextStyle.subheadline.of(context),
        UiTextRole.body => p.AppTextStyle.body.of(context),
        UiTextRole.footnote => p.AppTextStyle.footnote.of(context),
      };

  @override
  List<BoxShadow> dockShadowsOf(BuildContext context) =>
      p.dockShadows(p.ColorScheme.of(context));

  @override
  List<BoxShadow> menuShadowsOf(BuildContext context) =>
      p.menuShadows(p.ColorScheme.of(context));

  @override
  double navDockInsetOf(BuildContext context) =>
      p.NavigationDock.insetOf(context);

  p.ColorStyle _prismColorStyle(String style) => switch (style) {
    'tinted' => p.ColorStyle.tinted,
    'soft' => p.ColorStyle.soft,
    'monochrome' => p.ColorStyle.monochrome,
    _ => p.ColorStyle.vivid,
  };

  p.LiquidGlassQuality? _glassQuality(String mode) => switch (mode) {
    'off' => null,
    'standard' => p.LiquidGlassQuality.standard,
    _ => p.LiquidGlassQuality.ultra,
  };

  p.PopupPlacement _toPrismPlacement(UiPopupPlacement placement) =>
      switch (placement) {
        UiPopupPlacement.overAnchorEnd => p.PopupPlacement.overAnchorEnd,
        UiPopupPlacement.overAnchorStart => p.PopupPlacement.overAnchorStart,
        UiPopupPlacement.belowPoint => p.PopupPlacement.belowPoint,
      };

  p.SurfaceLevel _toPrismSurfaceLevel(UiSurfaceRole role) => switch (role) {
    UiSurfaceRole.page => p.SurfaceLevel.page,
    UiSurfaceRole.card => p.SurfaceLevel.card,
    UiSurfaceRole.floating => p.SurfaceLevel.block,
    UiSurfaceRole.tonal => p.SurfaceLevel.inset,
  };

  Glyph _glyphFor(UiTabGlyph glyph) => switch (glyph) {
    UiTabGlyph.dashboard => PrismGlyphs.dashboard,
    UiTabGlyph.control => PrismGlyphs.control,
    UiTabGlyph.settings => PrismGlyphs.settings,
  };

  p.ButtonStyle? _toButtonStyle(UiButtonStyle? style) {
    if (style == null) return null;
    return p.ButtonStyle.from(
      backgroundColor: style.backgroundColor,
      foregroundColor: style.foregroundColor,
      padding: style.padding,
      minimumSize: style.minimumSize,
      fixedSize: style.fixedSize,
      textStyle: style.textStyle,
      tapTargetSize: style.compactTapTarget ? p.TapTargetSize.shrinkWrap : null,
    );
  }

  p.InputDecoration _toInputDecoration(UiInputDecoration? decoration) {
    if (decoration == null) return const p.InputDecoration();
    return p.InputDecoration(
      hintText: decoration.hintText,
      errorText: decoration.errorText,
      errorMaxLines: decoration.errorMaxLines,
      counterText: decoration.counterText,
      prefixText: decoration.prefixText,
      suffixText: decoration.suffixText,
      prefixIcon: decoration.prefixIcon,
      suffixIcon: decoration.suffixIcon,
    );
  }

  List<p.PopupMenuItem> _toPrismMenuItems(List<UiMenuItem> items) => [
    for (final item in items)
      p.PopupMenuItem(
        label: item.label,
        detail: item.detail,
        subtitle: item.subtitle,
        checked: item.checked,
        danger: item.danger,
        section: item.section == null
            ? null
            : p.PopupMenuSection(title: item.section!.title),
        onPressed: item.onPressed,
      ),
  ];

  // ---------------------------------------------------------------------------
  // Root & navigation shell
  // ---------------------------------------------------------------------------

  @override
  Widget buildAppRoot({
    required BuildContext context,
    required UiAppearance appearance,
    required Widget child,
  }) {
    final mq = MediaQuery.of(context);
    final glassQuality = _glassQuality(appearance.glassMode);
    final prismScheme =
        p.ColorScheme.fromSeed(
              seedColor: appearance.seedColor,
              brightness: appearance.brightness,
              style: _prismColorStyle(appearance.colorStyle),
            )
            .toPureBlack(appearance.pureBlack)
            .copyWith(
              surfaceBright: appearance.brightness == Brightness.light
                  ? appearance.cardColor
                  : null,
              surfaceContainer: appearance.brightness == Brightness.dark
                  ? appearance.cardColor
                  : null,
            );

    return p.Theme(
      data: p.ThemeData(
        colorScheme: prismScheme,
        scaffoldBackgroundColor: appearance.scaffoldBackgroundColor,
        fontFamily: appearance.fontFamily,
        fontFamilyFallback:
            appearance.fontFallback ??
            p.appFontFamilyFallback(
              platform: appearance.platform,
              locales: [appearance.locale],
              fontFamily: appearance.fontFamily,
            ),
      ),
      child: p.ViewScope(
        size: mq.size,
        isMobile: true,
        child: Builder(
          builder: (ctx) => p.MeasureScope(
            measure: p.Measure.of(
              ctx,
              MediaQuery.textScalerOf(ctx).scale(16) / 16,
            ),
            child: p.BannerHost(
              stacked: false,
              topInset: 8,
              child: p.LiquidGlassScope(
                enabled: glassQuality != null,
                quality: appearance.movingGlass
                    ? p.LiquidGlassQuality.standard
                    : glassQuality ?? p.LiquidGlassQuality.standard,
                child: p.LiquidGlassHost(
                  enabled: glassQuality != null,
                  child: child,
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  @override
  void showNotice(
    BuildContext context,
    String message, {
    UiBannerLevel level = UiBannerLevel.info,
  }) {
    p.BannerHost.maybeOf(context)?.show(
      message,
      level: level == UiBannerLevel.error
          ? p.BannerLevel.error
          : p.BannerLevel.info,
    );
  }

  @override
  PreferredSizeWidget buildScaffoldBar({
    required BuildContext context,
    required Color backgroundColor,
    required WidgetBuilder builder,
  }) {
    const idle = AlwaysStoppedAnimation(false);
    return p.ScaffoldBar(
      isCompact: false,
      listenable: idle,
      loading: idle,
      backgroundColor: backgroundColor,
      builder: builder,
    );
  }

  @override
  Widget buildAppBar({
    required BuildContext context,
    Widget? leading,
    Widget? title,
    List<Widget> actions = const [],
  }) => p.AppBar(leading: leading, title: title, actions: actions);

  @override
  Widget buildFloatingHeader({
    required BuildContext context,
    required Color backgroundColor,
    required double fadeStart,
    double overhang = 0,
    required Widget child,
  }) => p.FloatingHeader(
    backgroundColor: backgroundColor,
    fadeStart: fadeStart,
    overhang: overhang,
    child: child,
  );

  @override
  Widget buildNavBar({
    required BuildContext context,
    required int selectedIndex,
    required ValueChanged<int> onDestinationSelected,
    required List<UiNavDestination> destinations,
  }) => p.NavigationBar(
    selectedIndex: selectedIndex,
    onDestinationSelected: onDestinationSelected,
    destinations: [
      for (final d in destinations)
        p.NavigationDestination(icon: Icon(d.icon), label: d.label),
    ],
  );

  @override
  Widget buildNavDock({
    required BuildContext context,
    required int selectedIndex,
    required ValueChanged<int> onDestinationSelected,
    required List<UiNavDestination> destinations,
    required Object glassGroup,
  }) => p.LiquidGlassGroup(
    shared: glassGroup,
    child: p.NavigationDock(
      destinations: [
        for (final d in destinations)
          p.NavigationDockDestination(
            glyph: _glyphFor(d.glyph),
            label: d.label,
          ),
      ],
      selectedIndex: selectedIndex,
      onSelected: onDestinationSelected,
    ),
  );

  @override
  Widget buildTabIcon({
    required BuildContext context,
    required UiTabGlyph glyph,
    required bool selected,
    double size = 24,
    Color? color,
  }) => GlyphIcon(
    _glyphFor(glyph),
    size: size,
    color: color,
    fill: selected ? 1 : 0,
  );

  // ---------------------------------------------------------------------------
  // Surfaces, cards, glass & layout rows
  // ---------------------------------------------------------------------------

  @override
  Widget buildSurface({
    required BuildContext context,
    Color? color,
    required UiShape shape,
    Clip clipBehavior = Clip.none,
    double elevation = 0,
    UiSurfaceRole? role,
    required Widget child,
  }) {
    final resolvedColor =
        color ??
        (role == UiSurfaceRole.floating
            ? floatingSurfaceColorOf(context)
            : Colors.transparent);
    return p.Surface(
      color: resolvedColor,
      shape: _toPrismShape(shape),
      clipBehavior: clipBehavior,
      elevation: elevation,
      child: child,
    );
  }

  @override
  Widget buildSurfaceScope({
    required BuildContext context,
    required UiSurfaceRole role,
    required Widget child,
  }) => p.SurfaceScope(level: _toPrismSurfaceLevel(role), child: child);

  @override
  Widget buildCard({
    required BuildContext context,
    Color? fill,
    UiShape? shape,
    EdgeInsets? padding,
    VoidCallback? onPressed,
    bool isSelected = false,
    bool fillsSelection = false,
    bool inert = false,
    bool isError = false,
    required Widget child,
  }) => p.Card(
    fill: fill,
    shape: shape == null ? null : _toPrismShape(shape),
    padding: padding,
    onPressed: onPressed,
    isSelected: isSelected,
    fillsSelection: fillsSelection,
    inert: inert,
    isError: isError,
    child: child,
  );

  @override
  Widget buildPressSurface({
    required BuildContext context,
    required UiShape shape,
    Color? fill,
    BorderSide side = BorderSide.none,
    EdgeInsets padding = EdgeInsets.zero,
    Size tapTarget = Size.zero,
    VoidCallback? onPressed,
    bool inert = false,
    bool selected = false,
    bool clipsChild = false,
    required Widget child,
  }) => p.PressSurface(
    fill: fill ?? Colors.transparent,
    shape: _toPrismShape(shape),
    side: side,
    padding: padding,
    tapTarget: tapTarget,
    onPressed: onPressed,
    inert: inert,
    selected: selected,
    clipsChild: clipsChild,
    child: child,
  );

  @override
  Widget buildElasticPress({
    required BuildContext context,
    required Widget child,
  }) => p.ElasticPress(child: child);

  @override
  Widget buildGlassSurface({
    required BuildContext context,
    required UiGlassRole role,
    BorderRadius? borderRadius,
    List<BoxShadow>? shadows,
    required Widget child,
  }) {
    final scheme = p.ColorScheme.of(context);
    final style = switch (role) {
      UiGlassRole.menu => p.LiquidGlassStyle.menu(scheme),
      UiGlassRole.regular ||
      UiGlassRole.dock => p.LiquidGlassStyle.regular(scheme),
    };
    final resolvedShadows =
        shadows ??
        switch (role) {
          UiGlassRole.menu => p.menuShadows(scheme),
          UiGlassRole.regular || UiGlassRole.dock => p.dockShadows(scheme),
        };
    return p.LiquidGlass(
      borderRadius: borderRadius,
      style: style,
      shadows: resolvedShadows,
      child: child,
    );
  }

  @override
  Widget buildGlassGroup({
    required BuildContext context,
    Object? groupId,
    required Widget child,
  }) => p.LiquidGlassGroup(shared: groupId, child: child);

  @override
  Widget buildListRow({
    required BuildContext context,
    EdgeInsetsGeometry? padding,
    Widget? leading,
    required Widget title,
    Widget? subtitle,
    Widget? trailing,
    double? horizontalTitleGap,
    double? minVerticalPadding,
    double? minHeight,
    bool alignTop = false,
    bool leadingIgnoresPointer = false,
  }) => p.ListRow(
    padding: padding ?? const EdgeInsets.symmetric(horizontal: 16),
    leading: leading,
    title: title,
    subtitle: subtitle,
    trailing: trailing,
    horizontalTitleGap: horizontalTitleGap,
    minVerticalPadding: minVerticalPadding,
    minHeight: minHeight,
    alignment: alignTop ? p.ListRowAlignment.top : p.ListRowAlignment.center,
    leadingIgnoresPointer: leadingIgnoresPointer,
  );

  @override
  Widget buildListHeader({
    required BuildContext context,
    required String title,
    EdgeInsetsGeometry? padding,
    Widget? trailing,
    bool compact = true,
  }) {
    final header = p.ListHeader(
      title: title,
      padding: padding?.resolve(Directionality.of(context)),
      trailing: trailing,
    );
    if (!compact) return header;
    return p.ListTextScope(scale: p.ListTextScale.compact, child: header);
  }

  @override
  Widget buildListFooter({
    required BuildContext context,
    required String text,
    bool last = true,
  }) => p.ListFooter(text: text, last: last);

  @override
  Widget buildDivider({required BuildContext context, double? height}) =>
      height == null ? const p.Divider() : p.Divider(height: height);

  @override
  Widget buildDisclosureIndicator(BuildContext context) =>
      const p.DisclosureIndicator();

  @override
  Widget buildSelectionBadge(BuildContext context, {double size = 20}) =>
      p.SelectionBadge(size: size);

  @override
  Widget buildSortHandle(BuildContext context, {required int index}) =>
      p.SortHandle(index: index);

  @override
  Widget buildPickerIndicator(BuildContext context, {double size = 18}) =>
      GlyphIcon(Glyphs.picker, size: size);

  // ---------------------------------------------------------------------------
  // Interactive controls
  // ---------------------------------------------------------------------------

  @override
  Widget buildButton({
    required BuildContext context,
    required UiButtonVariant variant,
    required VoidCallback? onPressed,
    UiButtonStyle? style,
    Widget? icon,
    required Widget child,
  }) {
    final s = _toButtonStyle(style);
    return switch (variant) {
      UiButtonVariant.filled =>
        icon != null
            ? p.FilledButton.icon(
                onPressed: onPressed,
                style: s,
                icon: icon,
                label: child,
              )
            : p.FilledButton(onPressed: onPressed, style: s, child: child),
      UiButtonVariant.outlined =>
        icon != null
            ? p.OutlinedButton.icon(
                onPressed: onPressed,
                style: s,
                icon: icon,
                label: child,
              )
            : p.OutlinedButton(onPressed: onPressed, style: s, child: child),
      UiButtonVariant.text =>
        icon != null
            ? p.TextButton.icon(
                onPressed: onPressed,
                style: s,
                icon: icon,
                label: child,
              )
            : p.TextButton(onPressed: onPressed, style: s, child: child),
    };
  }

  @override
  Widget buildIconButton({
    required BuildContext context,
    required VoidCallback? onPressed,
    required Widget icon,
    double? iconSize,
    String? tooltip,
    bool filled = false,
    UiButtonStyle? style,
  }) => filled
      ? p.IconButton.filled(
          onPressed: onPressed,
          icon: icon,
          iconSize: iconSize,
          tooltip: tooltip,
          style: _toButtonStyle(style),
        )
      : p.IconButton(
          onPressed: onPressed,
          icon: icon,
          iconSize: iconSize,
          tooltip: tooltip,
          style: _toButtonStyle(style),
        );

  @override
  Widget buildSwitch({
    required BuildContext context,
    required bool value,
    required ValueChanged<bool>? onChanged,
    String? semanticLabel,
  }) => p.Switch(
    value: value,
    onChanged: onChanged,
    semanticLabel: semanticLabel,
  );

  @override
  Widget buildCheckbox({
    required BuildContext context,
    required bool value,
    required ValueChanged<bool?>? onChanged,
    String? semanticLabel,
  }) {
    final box = p.Checkbox(value: value, onChanged: onChanged);
    if (semanticLabel == null) return box;
    return Semantics(label: semanticLabel, child: box);
  }

  @override
  Widget buildSlider({
    required BuildContext context,
    required double value,
    required double min,
    required double max,
    int? divisions,
    bool enabled = true,
    Color? activeColor,
    Color? inactiveColor,
    String? label,
    String? semanticLabel,
    String Function(double)? semanticFormatterCallback,
    ValueChanged<double>? onPreview,
    ValueChanged<double>? onCommit,
    VoidCallback? onCancel,
    bool useNativeTrack = false,
  }) {
    return _PrismSliderGesture(
      onCommit: onCommit,
      onCancel: onCancel,
      builder: (finish) {
        if (useNativeTrack) {
          Widget slider = p.Slider(
            value: value,
            min: min,
            max: max,
            divisions: divisions,
            label: label,
            onChanged: enabled ? (v) => onPreview?.call(v) : null,
            onChangeEnd: enabled ? finish : null,
          );
          if (activeColor != null) {
            slider = p.Theme(
              data: p.Theme.of(context).copyWith(
                colorScheme: p.ColorScheme.of(context)
                    .copyWith(primary: activeColor),
              ),
              child: slider,
            );
          }
          return slider;
        }

        final slider = Slider(
          value: value,
          min: min,
          max: max,
          divisions: divisions,
          activeColor: activeColor,
          inactiveColor: inactiveColor,
          label: label,
          semanticFormatterCallback: semanticFormatterCallback,
          onChanged: enabled ? (v) => onPreview?.call(v) : null,
          onChangeEnd: enabled ? finish : null,
        );
        if (semanticLabel == null) return slider;
        return Semantics(label: semanticLabel, child: slider);
      },
    );
  }

  @override
  Widget buildTextField({
    required BuildContext context,
    TextEditingController? controller,
    FocusNode? focusNode,
    UiInputDecoration? decoration,
    bool autofocus = false,
    bool enabled = true,
    bool readOnly = false,
    int? maxLines = 1,
    int? maxLength,
    TextInputAction? textInputAction,
    TextInputType? keyboardType,
    TextCapitalization textCapitalization = TextCapitalization.none,
    ValueChanged<String>? onChanged,
    ValueChanged<String>? onSubmitted,
  }) => p.TextField(
    controller: controller,
    focusNode: focusNode,
    decoration: _toInputDecoration(decoration),
    autofocus: autofocus,
    enabled: enabled,
    readOnly: readOnly,
    maxLines: maxLines,
    maxLength: maxLength,
    textInputAction: textInputAction,
    keyboardType: keyboardType,
    textCapitalization: textCapitalization,
    onChanged: onChanged,
    onSubmitted: onSubmitted,
  );

  @override
  Widget buildTextFormField({
    required BuildContext context,
    TextEditingController? controller,
    String? initialValue,
    UiInputDecoration? decoration,
    bool autofocus = false,
    bool enabled = true,
    bool autocorrect = true,
    int? maxLines = 1,
    TextInputAction? textInputAction,
    TextInputType? keyboardType,
    FormFieldValidator<String>? validator,
    ValueChanged<String>? onChanged,
    ValueChanged<String>? onFieldSubmitted,
  }) => p.TextFormField(
    controller: controller,
    initialValue: initialValue,
    decoration: _toInputDecoration(decoration),
    autofocus: autofocus,
    enabled: enabled,
    autocorrect: autocorrect,
    maxLines: maxLines,
    textInputAction: textInputAction,
    keyboardType: keyboardType,
    validator: validator,
    onChanged: onChanged,
    onFieldSubmitted: onFieldSubmitted,
  );

  @override
  Widget buildActivityIndicator(
    BuildContext context, {
    double size = 20,
    Color? color,
  }) => p.ActivityIndicator(size: size, color: color);

  @override
  Widget buildLinearProgressIndicator(
    BuildContext context, {
    double? value,
    double? minHeight,
    Color? color,
    Color? backgroundColor,
  }) => p.LinearProgressIndicator(
    value: value,
    minHeight: minHeight ?? 4,
    backgroundColor: backgroundColor,
  );

  @override
  Widget buildChip({
    required BuildContext context,
    required String label,
    required bool selected,
    VoidCallback? onPressed,
  }) => p.Chip(label: label, selected: selected, onPressed: onPressed);

  @override
  Widget buildTonalChip({
    required BuildContext context,
    required String label,
    required Color color,
    required Color foregroundColor,
    VoidCallback? onPressed,
  }) => p.TonalChip(
    label: label,
    color: color,
    foregroundColor: foregroundColor,
    onPressed: onPressed,
  );

  @override
  Widget buildSegmentedControl<T extends Object>({
    required BuildContext context,
    required List<(T, String)> segments,
    required T value,
    required ValueChanged<T> onChanged,
    Color? selectedBackgroundColor,
    Color? selectedForegroundColor,
  }) {
    Widget control = p.SegmentedControl<T>(
      segments: segments,
      value: value,
      onChanged: onChanged,
    );
    if (selectedBackgroundColor != null || selectedForegroundColor != null) {
      final theme = p.Theme.of(context);
      control = p.Theme(
        data: theme.copyWith(
          colorScheme: theme.colorScheme.copyWith(
            primary: selectedBackgroundColor ?? theme.colorScheme.primary,
            onPrimary: selectedForegroundColor ?? theme.colorScheme.onPrimary,
          ),
        ),
        child: control,
      );
    }
    return control;
  }

  // ---------------------------------------------------------------------------
  // Overlays
  // ---------------------------------------------------------------------------

  @override
  Widget buildPopupMenu({
    required BuildContext context,
    required List<UiMenuItem> items,
    int? maxVisibleItems,
  }) => p.PopupMenu(
    items: _toPrismMenuItems(items),
    maxVisibleItems: maxVisibleItems,
  );

  @override
  Widget buildPopupAnchor({
    required BuildContext context,
    required bool bare,
    required UiPopupPlacement placement,
    Rect? Function()? avoidOf,
    required Widget Function(UiPopupOpen open) targetBuilder,
    required WidgetBuilder popupBuilder,
  }) {
    if (avoidOf == null) {
      return p.PopupAnchor(
        bare: bare,
        placement: _toPrismPlacement(placement),
        targetBuilder: targetBuilder,
        popupBuilder: popupBuilder,
      );
    }
    return _PrismAvoidPopupAnchor(
      bare: bare,
      placement: _toPrismPlacement(placement),
      avoidOf: avoidOf,
      targetBuilder: targetBuilder,
      popupBuilder: popupBuilder,
    );
  }

  @override
  Widget buildPopupValueText({
    required BuildContext context,
    required String value,
    required AlignmentGeometry alignment,
  }) => p.PopupValueText(value, alignment: alignment);

  @override
  Future<void> showPopupMenu({
    required BuildContext context,
    required Rect? Function() anchorOf,
    required UiPopupPlacement placement,
    required List<UiMenuItem> items,
    Rect? avoid,
    int? maxVisibleItems,
  }) => Navigator.of(context).push(
    p.AnchoredPopupRoute<void>(
      placement: _toPrismPlacement(placement),
      anchorOf: anchorOf,
      avoid: avoid,
      barrierLabel: MaterialLocalizations.of(context).modalBarrierDismissLabel,
      builder: (_) =>
          UiPopupMenu(items: items, maxVisibleItems: maxVisibleItems),
    ),
  );

  @override
  Widget buildAlertDialog({
    required BuildContext context,
    required String title,
    Widget? trailing,
    Widget? child,
    List<Widget>? actions,
    bool hasFields = false,
    bool destructive = false,
  }) => p.AlertDialog(
    title: title,
    trailing: trailing,
    actions: actions,
    hasFields: hasFields,
    destructive: destructive,
    child: child,
  );

  @override
  Future<T?> showDialogOverlay<T>({
    required BuildContext context,
    required Widget child,
    bool dismissible = true,
  }) => p.showFloatingDialog<T>(
    context: context,
    dismissible: dismissible,
    child: child,
  );

  @override
  Widget buildSheetDragHandle(BuildContext context) =>
      const p.SheetDragHandle();
}

/// Both slider implementations report cancellation via onChangeEnd, including
/// when a parent scroll view wins the gesture. Only a pointer up releases the
/// slider for commit. Keyboard and accessibility actions have no pointer.
class _PrismSliderGesture extends StatefulWidget {
  const _PrismSliderGesture({
    required this.onCommit,
    required this.onCancel,
    required this.builder,
  });

  final ValueChanged<double>? onCommit;
  final VoidCallback? onCancel;
  final Widget Function(ValueChanged<double> finish) builder;

  @override
  State<_PrismSliderGesture> createState() => _PrismSliderGestureState();
}

class _PrismSliderGestureState extends State<_PrismSliderGesture> {
  int? _pointer;
  bool _endedWhileDown = false;

  void _finish(double value) {
    // A long press becoming a drag also ends Prism's tap recognizer.
    // Wait for the final release before treating that end as a cancellation.
    _endedWhileDown = _pointer != null;
    if (!_endedWhileDown) widget.onCommit?.call(value);
  }

  void _release(PointerEvent event) {
    if (event.pointer != _pointer) return;
    if (event is PointerUpEvent) _pointer = null;
    // Recognizers run after the raw pointer listener, in the same dispatch.
    Future.microtask(() {
      if (!mounted) return;
      if (_pointer == event.pointer) _pointer = null;
      if (_endedWhileDown) {
        _endedWhileDown = false;
        widget.onCancel?.call();
      }
    });
  }

  @override
  Widget build(BuildContext context) => Listener(
    onPointerDown: (event) => _pointer ??= event.pointer,
    onPointerUp: _release,
    onPointerCancel: _release,
    child: widget.builder(_finish),
  );
}

/// Anchored popup wrapper that preserves Prism's liquid droplet morph while
/// honoring an explicit [avoidOf] rect (e.g. a wrapped multi-line setting row).
class _PrismAvoidPopupAnchor extends StatefulWidget {
  const _PrismAvoidPopupAnchor({
    required this.bare,
    required this.placement,
    required this.avoidOf,
    required this.targetBuilder,
    required this.popupBuilder,
  });

  final bool bare;
  final p.PopupPlacement placement;
  final Rect? Function() avoidOf;
  final Widget Function(UiPopupOpen open) targetBuilder;
  final WidgetBuilder popupBuilder;

  @override
  State<_PrismAvoidPopupAnchor> createState() => _PrismAvoidPopupAnchorState();
}

class _PrismAvoidPopupAnchorState extends State<_PrismAvoidPopupAnchor> {
  final _sourceKey = GlobalKey();
  final _sourceHidden = ValueNotifier<bool>(false);
  p.AnchoredPopupRoute<void>? _route;

  @override
  void dispose() {
    _sourceHidden.dispose();
    super.dispose();
  }

  Rect? _sourceRect() {
    final box = _sourceKey.currentContext?.findRenderObject() as RenderBox?;
    if (box == null || !box.hasSize || !box.attached) return null;
    return box.localToGlobal(Offset.zero) & box.size;
  }

  void _captureSource(
    p.AnchoredPopupRoute<void> route,
    ValueNotifier<ui.Image?> snapshot,
  ) {
    if (!mounted || !route.isActive) return;
    final boundary = _sourceKey.currentContext?.findRenderObject();
    if (boundary is! RenderRepaintBoundary || !boundary.hasSize) return;
    final pixelRatio = MediaQuery.devicePixelRatioOf(context);
    snapshot.value = p.LiquidGlass.withoutPanes(
      () => boundary.toImageSync(pixelRatio: pixelRatio),
    );
    _sourceHidden.value = true;
  }

  void _open() {
    if (_route != null || !mounted) return;
    final snapshot = ValueNotifier<ui.Image?>(null);
    final route = _route = p.AnchoredPopupRoute<void>(
      barrierLabel: p.UiLocalizations.of(context).close,
      builder: widget.popupBuilder,
      anchorOf: _sourceRect,
      placement: widget.placement,
      elevated: p.ElevatedSurfaceTheme.isIn(context),
      sourceColor: Colors.transparent,
      sourceImage: snapshot,
      bareSource: widget.bare,
      avoid: widget.avoidOf(),
    );
    p.sheetNavigatorOf(context).push(route);
    void reveal() {
      if (mounted) _sourceHidden.value = false;
    }

    route.animation!.addStatusListener((status) {
      if (status == AnimationStatus.dismissed) reveal();
    });
    route.completed.whenComplete(() {
      if (identical(_route, route)) _route = null;
      reveal();
      snapshot.value?.dispose();
      snapshot.dispose();
    });
    WidgetsBinding.instance.addPostFrameCallback(
      (_) => _captureSource(route, snapshot),
    );
  }

  @override
  Widget build(BuildContext context) => ValueListenableBuilder<bool>(
    valueListenable: _sourceHidden,
    builder: (_, hidden, child) => Visibility(
      visible: !hidden,
      maintainSize: true,
      maintainAnimation: true,
      maintainState: true,
      child: child!,
    ),
    child: RepaintBoundary(key: _sourceKey, child: widget.targetBuilder(_open)),
  );
}
