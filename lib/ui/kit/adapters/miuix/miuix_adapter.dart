import 'dart:async';
import 'dart:math' as math;
import 'dart:ui' show ImageFilter;

import 'package:flutter/foundation.dart' show listEquals;
import 'package:flutter_miuix/miuix.dart' as m;
import 'package:material_ui/material_ui.dart';

import '../../adapter.dart';
import '../../navigation.dart';
import '../../overlays.dart';
import '../../style.dart';
import '../../tokens.dart';

/// [UiKitAdapter] backed by `flutter_miuix` (HyperOS squircle geometry,
/// Folme spring physics, Monet color schemes, and HyperOS 4 glass surfaces).
class MiuixKitAdapter extends UiKitAdapter {
  const MiuixKitAdapter();

  @override
  UiStyle get style => UiStyle.miuix;

  @override
  UiCapabilities get capabilities => const UiCapabilities(
    supportsFloatingBar: true,
    supportsGlass: true,
    supportsGlassQuality: false,
    supportsColorStyles: true,
    usesSquircleCorners: true,
  );

  @override
  double get pageToolbarHeight => 56;

  @override
  double get segmentedControlOverhangY => 6;

  @override
  bool isGlassEnabled(BuildContext context) => _MiuixGlassScope.of(context);

  @override
  ShapeBorder shapeBorderOf(BuildContext context, UiShape shape) => shape.isFull
      ? StadiumBorder(side: shape.side)
      : m.MiuixSquircleBorder(
          cornerRadius: shape.radius,
          enabled: shape.radius > 0,
          side: shape.side,
        );

  @override
  Color floatingSurfaceColorOf(BuildContext context) =>
      m.MiuixTheme.of(context).colors.surfaceContainer;

  @override
  TextStyle textStyleOf(BuildContext context, UiTextRole role) {
    final styles = m.MiuixTheme.of(context).textStyles;
    return switch (role) {
      UiTextRole.headline => styles.headline2,
      UiTextRole.subheadline => styles.subtitle,
      UiTextRole.body => styles.body1,
      UiTextRole.footnote => styles.footnote1,
    };
  }

  @override
  List<BoxShadow> dockShadowsOf(BuildContext context) => [
    BoxShadow(
      color: Colors.black.withValues(
        alpha: Theme.of(context).brightness == Brightness.dark ? 0.32 : 0.12,
      ),
      blurRadius: 18,
      offset: const Offset(0, 6),
    ),
  ];

  @override
  List<BoxShadow> menuShadowsOf(BuildContext context) => [
    BoxShadow(
      color: Colors.black.withValues(
        alpha: Theme.of(context).brightness == Brightness.dark ? 0.42 : 0.16,
      ),
      blurRadius: 24,
      offset: const Offset(0, 8),
    ),
  ];

  @override
  double navDockInsetOf(BuildContext context) =>
      MediaQuery.paddingOf(context).bottom + 84;

  m.MiuixThemePaletteStyle _paletteStyle(String style) => switch (style) {
    'tinted' => m.MiuixThemePaletteStyle.tonalSpot,
    'soft' => m.MiuixThemePaletteStyle.neutral,
    'monochrome' => m.MiuixThemePaletteStyle.monochrome,
    _ => m.MiuixThemePaletteStyle.vibrant,
  };

  IconData _iconFor(UiTabGlyph glyph, {required bool selected}) =>
      switch (glyph) {
        UiTabGlyph.dashboard =>
          selected ? Icons.dashboard_rounded : Icons.dashboard_outlined,
        UiTabGlyph.control => Icons.tune_rounded,
        UiTabGlyph.settings =>
          selected ? Icons.settings_rounded : Icons.settings_outlined,
      };

  // ---------------------------------------------------------------------------
  // Root & navigation shell
  // ---------------------------------------------------------------------------

  @override
  Widget buildAppRoot({
    required BuildContext context,
    required UiAppearance appearance,
    required Widget child,
  }) {
    final dark = appearance.brightness == Brightness.dark;
    var colors = m.miuixColorsFromSeed(
      seed: appearance.seedColor,
      paletteStyle: _paletteStyle(appearance.colorStyle),
      dark: dark,
    );
    colors = colors.copy(
      background: appearance.scaffoldBackgroundColor,
      surface: appearance.scaffoldBackgroundColor,
      surfaceContainer: appearance.cardColor,
      surfaceContainerHigh: dark && appearance.pureBlack
          ? const Color(0xFF1A1D1F)
          : colors.surfaceContainerHigh,
    );
    final baseStyles = m.defaultTextStyles();
    final fontFamily = appearance.fontFamily;
    final textStyles = fontFamily == null || fontFamily.isEmpty
        ? baseStyles
        : m.MiuixTextStyles(
            main: baseStyles.main.copyWith(fontFamily: fontFamily),
            paragraph: baseStyles.paragraph.copyWith(fontFamily: fontFamily),
            body1: baseStyles.body1.copyWith(fontFamily: fontFamily),
            body2: baseStyles.body2.copyWith(fontFamily: fontFamily),
            button: baseStyles.button.copyWith(fontFamily: fontFamily),
            footnote1: baseStyles.footnote1.copyWith(fontFamily: fontFamily),
            footnote2: baseStyles.footnote2.copyWith(fontFamily: fontFamily),
            headline1: baseStyles.headline1.copyWith(fontFamily: fontFamily),
            headline2: baseStyles.headline2.copyWith(fontFamily: fontFamily),
            subtitle: baseStyles.subtitle.copyWith(fontFamily: fontFamily),
            title1: baseStyles.title1.copyWith(fontFamily: fontFamily),
            title2: baseStyles.title2.copyWith(fontFamily: fontFamily),
            title3: baseStyles.title3.copyWith(fontFamily: fontFamily),
            title4: baseStyles.title4.copyWith(fontFamily: fontFamily),
          );

    return m.MiuixTheme(
      data: m.MiuixThemeData(
        colors: colors,
        textStyles: textStyles,
        brightness: appearance.brightness,
      ),
      child: _MiuixGlassScope(
        enabled: appearance.glassEnabled,
        child: _MiuixNoticeHost(child: child),
      ),
    );
  }

  @override
  void showNotice(
    BuildContext context,
    String message, {
    UiBannerLevel level = UiBannerLevel.info,
  }) {
    _MiuixNoticeHost.maybeOf(context)?.show(message, level: level);
  }

  @override
  PreferredSizeWidget buildScaffoldBar({
    required BuildContext context,
    required Color backgroundColor,
    required WidgetBuilder builder,
  }) => _MiuixScaffoldBar(
    backgroundColor: backgroundColor,
    height: pageToolbarHeight,
    glass: isGlassEnabled(context),
    builder: builder,
  );

  @override
  Widget buildAppBar({
    required BuildContext context,
    Widget? leading,
    Widget? title,
    List<Widget> actions = const [],
  }) {
    final colors = m.MiuixTheme.of(context).colors;
    return SizedBox(
      height: pageToolbarHeight,
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 12),
        child: Row(
          children: [
            ?leading,
            if (leading != null) const SizedBox(width: 4),
            if (title != null)
              Expanded(
                child: DefaultTextStyle.merge(
                  style: m.MiuixTheme.of(context).textStyles.title3.copyWith(
                    color: colors.onBackground,
                    fontSize: 19,
                    fontWeight: FontWeight.w700,
                  ),
                  child: title,
                ),
              ),
            if (actions.isNotEmpty)
              Row(
                mainAxisSize: MainAxisSize.min,
                spacing: 4,
                children: actions,
              ),
          ],
        ),
      ),
    );
  }

  @override
  Widget buildFloatingHeader({
    required BuildContext context,
    required Color backgroundColor,
    required double fadeStart,
    double overhang = 0,
    required Widget child,
  }) {
    final start = fadeStart.clamp(0.0, 0.99);
    return DecoratedBox(
      decoration: BoxDecoration(
        gradient: LinearGradient(
          begin: Alignment.topCenter,
          end: Alignment.bottomCenter,
          stops: [0, start, 1],
          colors: [
            backgroundColor,
            backgroundColor.withValues(alpha: 0.92),
            backgroundColor.withValues(alpha: 0),
          ],
        ),
      ),
      child: Padding(
        padding: EdgeInsets.only(bottom: overhang),
        child: child,
      ),
    );
  }

  @override
  Widget buildNavBar({
    required BuildContext context,
    required int selectedIndex,
    required ValueChanged<int> onDestinationSelected,
    required List<UiNavDestination> destinations,
  }) {
    final colors = m.MiuixTheme.of(context).colors;
    return m.MiuixNavigationBar(
      color: colors.surfaceContainer,
      children: [
        for (final (i, d) in destinations.indexed)
          m.MiuixNavigationBarItem(
            selected: i == selectedIndex,
            onPressed: () => onDestinationSelected(i),
            icon: Icon(_iconFor(d.glyph, selected: i == selectedIndex)),
            label: d.label,
          ),
      ],
    );
  }

  @override
  Widget buildNavDock({
    required BuildContext context,
    required int selectedIndex,
    required ValueChanged<int> onDestinationSelected,
    required List<UiNavDestination> destinations,
    required Object glassGroup,
  }) {
    final colors = m.MiuixTheme.of(context).colors;
    final glass = isGlassEnabled(context);
    if (glass) {
      final bottom = MediaQuery.paddingOf(context).bottom;
      return Padding(
        padding: EdgeInsets.fromLTRB(24, 0, 24, math.max(16, bottom + 12)),
        child: Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 340),
            child: m.MiuixGlassNavigationBar(
              selectedIndex: selectedIndex,
              onSelect: onDestinationSelected,
              selectedColor: colors.primary,
              unselectedColor: colors.onSurfaceVariantSummary,
              indicatorColor: colors.primary.withValues(alpha: 0.14),
              items: [
                for (final (i, d) in destinations.indexed)
                  m.MiuixGlassNavigationItem(
                    icon: Icon(
                      _iconFor(d.glyph, selected: i == selectedIndex),
                      size: 22,
                    ),
                    label: d.label,
                  ),
              ],
            ),
          ),
        ),
      );
    }

    return m.MiuixFloatingNavigationBar(
      color: colors.surfaceContainer,
      showDivider: true,
      children: [
        for (final (i, d) in destinations.indexed)
          m.MiuixFloatingNavigationBarItem(
            selected: i == selectedIndex,
            onPressed: () => onDestinationSelected(i),
            icon: Icon(
              _iconFor(d.glyph, selected: i == selectedIndex),
              color: i == selectedIndex
                  ? colors.primary
                  : colors.onSurfaceVariantSummary,
            ),
            label: d.label,
          ),
      ],
    );
  }

  @override
  Widget buildTabIcon({
    required BuildContext context,
    required UiTabGlyph glyph,
    required bool selected,
    double size = 24,
    Color? color,
  }) => Icon(
    _iconFor(glyph, selected: selected),
    size: size,
    color: color,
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
    final border = shapeBorderOf(context, shape);
    Widget result = DecoratedBox(
      decoration: ShapeDecoration(
        color: resolvedColor,
        shape: border,
        shadows: elevation > 0
            ? [
                BoxShadow(
                  color: Colors.black.withValues(alpha: 0.14),
                  blurRadius: elevation * 3,
                  offset: Offset(0, elevation),
                ),
              ]
            : null,
      ),
      child: child,
    );
    if (clipBehavior != Clip.none) {
      result = ClipPath(
        clipper: ShapeBorderClipper(shape: border),
        clipBehavior: clipBehavior,
        child: result,
      );
    }
    return result;
  }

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
  }) {
    final c = m.MiuixTheme.of(context).colors;
    final filled = isSelected && fillsSelection;
    final bg = isError
        ? c.errorContainer
        : filled
        ? c.primary
        : fill ?? c.surfaceContainer;
    final fg = isError
        ? c.onErrorContainer
        : filled
        ? c.onPrimary
        : c.onSurfaceContainer;
    final effectiveShape = shape ?? const UiShape.all(18);
    final border = shapeBorderOf(
      context,
      effectiveShape.side == BorderSide.none && isSelected && !filled
          ? effectiveShape.copyWith(
              side: BorderSide(color: c.primary, width: 1.5),
            )
          : effectiveShape,
    );

    Widget content = Padding(
      padding: padding ?? EdgeInsets.zero,
      child: DefaultTextStyle.merge(
        style: TextStyle(color: fg),
        child: IconTheme.merge(
          data: IconThemeData(color: filled ? c.onPrimary : c.primary),
          child: child,
        ),
      ),
    );

    content = DecoratedBox(
      decoration: ShapeDecoration(color: bg, shape: border),
      child: ClipPath(
        clipper: ShapeBorderClipper(shape: border),
        child: content,
      ),
    );

    if (onPressed == null || inert) return content;
    return m.MiuixPressable(
      onPressed: onPressed,
      borderRadius: BorderRadius.circular(
        effectiveShape.isFull ? 999 : effectiveShape.radius,
      ),
      feedbackType: m.MiuixPressFeedbackType.sink,
      child: content,
    );
  }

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
  }) {
    final resolvedShape = side == BorderSide.none
        ? shape
        : shape.copyWith(side: side);
    final border = shapeBorderOf(context, resolvedShape);
    final c = m.MiuixTheme.of(context).colors;
    final bg = selected && (fill == null || fill == Colors.transparent)
        ? c.primary.withValues(alpha: 0.12)
        : (fill ?? Colors.transparent);

    Widget content = Padding(padding: padding, child: child);
    if (tapTarget != Size.zero) {
      content = ConstrainedBox(
        constraints: BoxConstraints(
          minWidth: tapTarget.width,
          minHeight: tapTarget.height,
        ),
        child: Center(widthFactor: 1, heightFactor: 1, child: content),
      );
    }
    if (bg != Colors.transparent || resolvedShape.side != BorderSide.none) {
      content = DecoratedBox(
        decoration: ShapeDecoration(color: bg, shape: border),
        child: content,
      );
    }
    if (clipsChild) {
      content = ClipPath(
        clipper: ShapeBorderClipper(shape: border),
        child: content,
      );
    }
    if (onPressed == null || inert) return content;
    return m.MiuixPressable(
      onPressed: onPressed,
      borderRadius: BorderRadius.circular(
        resolvedShape.isFull ? 999 : resolvedShape.radius,
      ),
      child: content,
    );
  }

  @override
  Widget buildGlassSurface({
    required BuildContext context,
    required UiGlassRole role,
    BorderRadius? borderRadius,
    List<BoxShadow>? shadows,
    required Widget child,
  }) {
    final c = m.MiuixTheme.of(context).colors;
    final dark = m.MiuixTheme.of(context).brightness == Brightness.dark;
    final radius = borderRadius?.topLeft.x ?? 22.0;
    final shape = borderRadius == null
        ? const StadiumBorder()
        : m.MiuixSquircleBorder(cornerRadius: radius);
    final resolvedShadows =
        shadows ??
        (role == UiGlassRole.menu
            ? menuShadowsOf(context)
            : dockShadowsOf(context));

    return DecoratedBox(
      decoration: ShapeDecoration(
        color: c.surfaceContainer.withValues(alpha: dark ? 0.78 : 0.84),
        shape: borderRadius == null
            ? StadiumBorder(
                side: BorderSide(
                  color: c.onSurface.withValues(alpha: dark ? 0.12 : 0.08),
                  width: 0.8,
                ),
              )
            : m.MiuixSquircleBorder(
                cornerRadius: radius,
                side: BorderSide(
                  color: c.onSurface.withValues(alpha: dark ? 0.12 : 0.08),
                  width: 0.8,
                ),
              ),
        shadows: resolvedShadows,
      ),
      child: ClipPath(
        clipper: ShapeBorderClipper(shape: shape),
        child: BackdropFilter(
          filter: ImageFilter.blur(sigmaX: 18, sigmaY: 18),
          child: child,
        ),
      ),
    );
  }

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
  }) {
    final c = m.MiuixTheme.of(context).colors;
    final vPad = minVerticalPadding ?? 10.0;
    final resolvedPad = (padding ?? const EdgeInsets.symmetric(horizontal: 16))
        .resolve(Directionality.of(context));
    final effectivePad = EdgeInsets.fromLTRB(
      resolvedPad.left,
      math.max(resolvedPad.top, vPad),
      resolvedPad.right,
      math.max(resolvedPad.bottom, vPad),
    );
    return ConstrainedBox(
      constraints: BoxConstraints(minHeight: minHeight ?? 52),
      child: Padding(
        padding: effectivePad,
        child: Row(
          crossAxisAlignment: alignTop
              ? CrossAxisAlignment.start
              : CrossAxisAlignment.center,
          children: [
            if (leading != null) ...[
              leadingIgnoresPointer ? IgnorePointer(child: leading) : leading,
              SizedBox(width: horizontalTitleGap ?? 12),
            ],
            Expanded(
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  DefaultTextStyle.merge(
                    style: TextStyle(color: c.onSurface),
                    child: title,
                  ),
                  if (subtitle != null) ...[
                    const SizedBox(height: 2),
                    DefaultTextStyle.merge(
                      style: TextStyle(
                        fontSize: 13.5,
                        color: c.onSurfaceVariantSummary,
                      ),
                      child: subtitle,
                    ),
                  ],
                ],
              ),
            ),
            if (trailing != null) ...[
              SizedBox(width: horizontalTitleGap ?? 10),
              trailing,
            ],
          ],
        ),
      ),
    );
  }

  @override
  Widget buildListHeader({
    required BuildContext context,
    required String title,
    EdgeInsetsGeometry? padding,
    Widget? trailing,
    bool compact = true,
  }) {
    final c = m.MiuixTheme.of(context).colors;
    final header = Padding(
      padding:
          padding ??
          EdgeInsets.fromLTRB(16, compact ? 14 : 18, 16, compact ? 6 : 8),
      child: Row(
        children: [
          Expanded(
            child: m.MiuixText(
              title,
              style: m.MiuixTheme.of(context).textStyles.subtitle.copyWith(
                fontSize: compact ? 13 : 14,
                fontWeight: FontWeight.w600,
              ),
              color: c.onBackgroundVariant,
            ),
          ),
          ?trailing,
        ],
      ),
    );
    return header;
  }

  @override
  Widget buildListFooter({
    required BuildContext context,
    required String text,
    bool last = true,
  }) {
    final c = m.MiuixTheme.of(context).colors;
    return Padding(
      padding: EdgeInsets.fromLTRB(16, 6, 16, last ? 4 : 12),
      child: m.MiuixText(
        text,
        style: m.MiuixTheme.of(context).textStyles.footnote1,
        color: c.onSurfaceVariantSummary,
      ),
    );
  }

  @override
  Widget buildDivider({required BuildContext context, double? height}) {
    final line = const m.MiuixHorizontalDivider();
    if (height == null || height <= 1) return line;
    return SizedBox(
      height: height,
      child: Center(child: line),
    );
  }

  @override
  Widget buildDisclosureIndicator(BuildContext context) => Icon(
    Icons.chevron_right_rounded,
    size: 20,
    color: m.MiuixTheme.of(context).colors.onSurfaceVariantActions,
  );

  @override
  Widget buildSelectionBadge(BuildContext context, {double size = 20}) {
    final c = m.MiuixTheme.of(context).colors;
    return Container(
      width: size,
      height: size,
      decoration: BoxDecoration(color: c.primary, shape: BoxShape.circle),
      alignment: Alignment.center,
      child: Icon(Icons.check_rounded, size: size * 0.68, color: c.onPrimary),
    );
  }

  @override
  Widget buildSortHandle(BuildContext context, {required int index}) =>
      ReorderableDragStartListener(
        index: index,
        child: Padding(
          padding: const EdgeInsets.all(8),
          child: Icon(
            Icons.drag_handle_rounded,
            size: 20,
            color: m.MiuixTheme.of(context).colors.onSurfaceVariantActions,
          ),
        ),
      );

  @override
  Widget buildPickerIndicator(BuildContext context, {double size = 18}) => Icon(
    Icons.unfold_more_rounded,
    size: size,
    color: m.MiuixTheme.of(context).colors.onSurfaceVariantActions,
  );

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
    final c = m.MiuixTheme.of(context).colors;
    final body = icon == null
        ? child
        : Row(
            mainAxisSize: MainAxisSize.min,
            mainAxisAlignment: MainAxisAlignment.center,
            spacing: 8,
            children: [
              icon,
              Flexible(child: child),
            ],
          );

    if (variant == UiButtonVariant.filled) {
      final defaults = m.MiuixButtonDefaults.buttonColorsPrimary(context);
      final colors =
          style?.backgroundColor != null || style?.foregroundColor != null
          ? m.MiuixButtonColors(
              color: style?.backgroundColor ?? defaults.color,
              disabledColor: defaults.disabledColor,
              contentColor: style?.foregroundColor ?? defaults.contentColor,
              disabledContentColor: defaults.disabledContentColor,
            )
          : defaults;
      Widget button = m.MiuixButton(
        onPressed: onPressed,
        enabled: onPressed != null,
        colors: colors,
        minWidth: style?.minimumSize?.width ?? m.MiuixButtonDefaults.minWidth,
        minHeight:
            style?.minimumSize?.height ?? m.MiuixButtonDefaults.minHeight,
        insideMargin:
            style?.padding ??
            const EdgeInsets.symmetric(horizontal: 18, vertical: 11),
        child: body,
      );
      if (style?.fixedSize != null) {
        button = SizedBox(
          width: style!.fixedSize!.width.isFinite
              ? style.fixedSize!.width
              : null,
          height: style.fixedSize!.height.isFinite
              ? style.fixedSize!.height
              : null,
          child: button,
        );
      }
      return button;
    }

    if (variant == UiButtonVariant.outlined) {
      final fg = style?.foregroundColor ?? c.onSurface;
      final effectiveFg = onPressed == null ? c.disabledOnSurface : fg;
      final border = m.MiuixSquircleBorder(
        cornerRadius: 14,
        side: BorderSide(color: c.outline, width: 1),
      );
      Widget button = m.MiuixPressable(
        onPressed: onPressed,
        enabled: onPressed != null,
        borderRadius: BorderRadius.circular(14),
        child: DecoratedBox(
          decoration: ShapeDecoration(
            color: style?.backgroundColor ?? Colors.transparent,
            shape: border,
          ),
          child: ConstrainedBox(
            constraints: BoxConstraints(
              minWidth: style?.minimumSize?.width ?? 56,
              minHeight: style?.minimumSize?.height ?? 40,
            ),
            child: Padding(
              padding:
                  style?.padding ??
                  const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
              child: Center(
                widthFactor: 1,
                heightFactor: 1,
                child: DefaultTextStyle.merge(
                  style:
                      (style?.textStyle ??
                              m.MiuixTheme.of(context).textStyles.button)
                          .copyWith(color: effectiveFg),
                  child: IconTheme.merge(
                    data: IconThemeData(color: effectiveFg, size: 18),
                    child: body,
                  ),
                ),
              ),
            ),
          ),
        ),
      );
      if (style?.fixedSize != null) {
        button = SizedBox(
          width: style!.fixedSize!.width.isFinite
              ? style.fixedSize!.width
              : null,
          height: style.fixedSize!.height.isFinite
              ? style.fixedSize!.height
              : null,
          child: button,
        );
      }
      return button;
    }

    // Text button
    final fg = style?.foregroundColor ?? c.primary;
    final effectiveFg = onPressed == null ? c.disabledOnSurface : fg;
    final bg = style?.backgroundColor ?? Colors.transparent;
    Widget button = m.MiuixPressable(
      onPressed: onPressed,
      enabled: onPressed != null,
      borderRadius: BorderRadius.circular(12),
      child: DecoratedBox(
        decoration: ShapeDecoration(
          color: bg,
          shape: const m.MiuixSquircleBorder(cornerRadius: 12),
        ),
        child: ConstrainedBox(
          constraints: BoxConstraints(
            minWidth:
                style?.minimumSize?.width ??
                (style?.compactTapTarget == true ? 32 : 48),
            minHeight:
                style?.minimumSize?.height ??
                (style?.compactTapTarget == true ? 36 : 40),
          ),
          child: Padding(
            padding:
                style?.padding ??
                const EdgeInsets.symmetric(horizontal: 12, vertical: 8),
            child: Center(
              widthFactor: 1,
              heightFactor: 1,
              child: DefaultTextStyle.merge(
                style:
                    (style?.textStyle ??
                            m.MiuixTheme.of(context).textStyles.button)
                        .copyWith(color: effectiveFg),
                child: IconTheme.merge(
                  data: IconThemeData(color: effectiveFg, size: 18),
                  child: body,
                ),
              ),
            ),
          ),
        ),
      ),
    );
    if (style?.fixedSize != null) {
      button = SizedBox(
        width: style!.fixedSize!.width.isFinite ? style.fixedSize!.width : null,
        height: style.fixedSize!.height.isFinite
            ? style.fixedSize!.height
            : null,
        child: button,
      );
    }
    return button;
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
  }) {
    final c = m.MiuixTheme.of(context).colors;
    final bg = filled
        ? (style?.backgroundColor ?? c.primary)
        : style?.backgroundColor;
    final fg = filled
        ? (style?.foregroundColor ?? c.onPrimary)
        : (style?.foregroundColor ??
              (onPressed == null ? c.disabledOnSurface : c.onSurface));
    Widget btn = m.MiuixIconButton(
      onPressed: onPressed,
      enabled: onPressed != null,
      backgroundColor: bg,
      minWidth: style?.minimumSize?.width ?? 40,
      minHeight: style?.minimumSize?.height ?? 40,
      child: IconTheme.merge(
        data: IconThemeData(color: fg, size: iconSize ?? 22),
        child: icon,
      ),
    );
    if (tooltip != null) {
      btn = Tooltip(message: tooltip, child: btn);
    }
    return btn;
  }

  @override
  Widget buildSwitch({
    required BuildContext context,
    required bool value,
    required ValueChanged<bool>? onChanged,
    String? semanticLabel,
  }) {
    final sw = m.MiuixSwitch(
      value: value,
      enabled: onChanged != null,
      onChanged: onChanged,
    );
    if (semanticLabel == null) return sw;
    return Semantics(
      label: semanticLabel,
      toggled: value,
      enabled: onChanged != null,
      child: sw,
    );
  }

  @override
  Widget buildCheckbox({
    required BuildContext context,
    required bool value,
    required ValueChanged<bool?>? onChanged,
    String? semanticLabel,
  }) {
    final box = m.MiuixCheckbox(
      value: value,
      enabled: onChanged != null,
      onChanged: onChanged,
    );
    if (semanticLabel == null) return box;
    return Semantics(label: semanticLabel, checked: value, child: box);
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
  }) => _MiuixCommitSlider(
    value: value,
    min: min,
    max: max,
    divisions: divisions,
    enabled: enabled,
    activeColor: activeColor,
    inactiveColor: inactiveColor,
    semanticLabel: semanticLabel ?? label,
    semanticFormatterCallback: semanticFormatterCallback,
    onPreview: onPreview,
    onCommit: onCommit,
    onCancel: onCancel,
  );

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
  }) => TextField(
    controller: controller,
    focusNode: focusNode,
    decoration: _inputDecoration(context, decoration),
    style: m.MiuixTheme.of(context).textStyles.main,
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
  }) => TextFormField(
    controller: controller,
    initialValue: initialValue,
    decoration: _inputDecoration(context, decoration),
    style: m.MiuixTheme.of(context).textStyles.main,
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

  // flutter_miuix 1.4's editor requires the SDK Material ancestor. Use
  // material_ui's editors with Miuix styling so dialogs and pages share the
  // app's Material, localizations, selection controls and form behavior.
  InputDecoration _inputDecoration(
    BuildContext context,
    UiInputDecoration? decoration,
  ) {
    final colors = m.MiuixTextFieldDefaults.textFieldColors(context);
    final error = m.MiuixTheme.of(context).colors.error;
    const border = OutlineInputBorder(
      borderRadius: BorderRadius.all(
        Radius.circular(m.MiuixTextFieldDefaults.cornerRadius),
      ),
      borderSide: BorderSide.none,
    );
    OutlineInputBorder outline(Color color) => border.copyWith(
      borderSide: BorderSide(
        color: color,
        width: m.MiuixTextFieldDefaults.borderWidth,
      ),
    );
    return InputDecoration(
      filled: true,
      fillColor: colors.backgroundColor,
      isDense: true,
      contentPadding: m.MiuixTextFieldDefaults.insideMargin,
      border: border,
      enabledBorder: border,
      disabledBorder: border,
      focusedBorder: outline(colors.borderColor),
      errorBorder: outline(error),
      focusedErrorBorder: outline(error),
      hintText: decoration?.hintText,
      hintStyle: TextStyle(color: colors.labelColor),
      labelText: decoration?.labelText,
      errorText: decoration?.errorText,
      errorStyle: TextStyle(color: error),
      errorMaxLines: decoration?.errorMaxLines ?? 2,
      helperText: decoration?.helperText,
      prefixText: decoration?.prefixText,
      suffixText: decoration?.suffixText,
      prefixIcon: decoration?.prefixIcon,
      suffixIcon: decoration?.suffixIcon,
      counterText: decoration?.counterText ?? '',
    );
  }

  @override
  Widget buildActivityIndicator(
    BuildContext context, {
    double size = 20,
    Color? color,
  }) => m.MiuixInfiniteProgressIndicator(
    size: size,
    color: color ?? m.MiuixTheme.of(context).colors.primary,
  );

  @override
  Widget buildLinearProgressIndicator(
    BuildContext context, {
    double? value,
    double? minHeight,
    Color? color,
    Color? backgroundColor,
  }) {
    final defaults = m.MiuixProgressIndicatorDefaults.defaultColors(context);
    return m.MiuixLinearProgressIndicator(
      progress: value,
      height: minHeight ?? m.MiuixProgressIndicatorDefaults.defaultLinearHeight,
      colors: color != null || backgroundColor != null
          ? m.MiuixProgressIndicatorColors(
              foregroundColor: color ?? defaults.foregroundColor,
              disabledForegroundColor: defaults.disabledForegroundColor,
              backgroundColor: backgroundColor ?? defaults.backgroundColor,
            )
          : defaults,
    );
  }

  @override
  Widget buildChip({
    required BuildContext context,
    required String label,
    required bool selected,
    VoidCallback? onPressed,
  }) {
    final c = m.MiuixTheme.of(context).colors;
    final bg = selected ? c.primary : c.surfaceContainer;
    final fg = selected ? c.onPrimary : c.onSurface;
    return m.MiuixPressable(
      onPressed: onPressed,
      enabled: onPressed != null,
      borderRadius: BorderRadius.circular(999),
      child: DecoratedBox(
        decoration: ShapeDecoration(
          color: bg,
          shape: StadiumBorder(
            side: selected
                ? BorderSide.none
                : BorderSide(color: c.dividerLine, width: 0.75),
          ),
        ),
        child: Padding(
          padding: const EdgeInsets.symmetric(horizontal: 14, vertical: 8),
          child: Text(
            label,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: TextStyle(
              fontSize: 13.5,
              fontWeight: selected ? FontWeight.w600 : FontWeight.w500,
              color: fg,
            ),
          ),
        ),
      ),
    );
  }

  @override
  Widget buildTonalChip({
    required BuildContext context,
    required String label,
    required Color color,
    required Color foregroundColor,
    VoidCallback? onPressed,
  }) {
    final content = DecoratedBox(
      decoration: ShapeDecoration(
        color: color,
        shape: const m.MiuixSquircleBorder(cornerRadius: 8),
      ),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 7, vertical: 2),
        child: Text(
          label,
          maxLines: 1,
          overflow: TextOverflow.ellipsis,
          style: TextStyle(
            fontSize: 12,
            fontWeight: FontWeight.w600,
            color: foregroundColor,
          ),
        ),
      ),
    );
    if (onPressed == null) return content;
    return m.MiuixPressable(
      onPressed: onPressed,
      borderRadius: BorderRadius.circular(8),
      child: content,
    );
  }

  @override
  Widget buildSegmentedControl<T extends Object>({
    required BuildContext context,
    required List<(T, String)> segments,
    required T value,
    required ValueChanged<T> onChanged,
    Color? selectedBackgroundColor,
    Color? selectedForegroundColor,
  }) {
    final c = m.MiuixTheme.of(context).colors;
    return DecoratedBox(
      decoration: ShapeDecoration(
        color: c.secondaryContainer,
        shape: const m.MiuixSquircleBorder(cornerRadius: 14),
      ),
      child: Padding(
        padding: const EdgeInsets.all(4),
        child: _MiuixSegments<T>(
          segments: segments,
          value: value,
          onChanged: onChanged,
          selectedBg: selectedBackgroundColor ?? c.primary,
          selectedFg: selectedForegroundColor ?? c.onPrimary,
        ),
      ),
    );
  }

  // ---------------------------------------------------------------------------
  // Overlays: Popups, Dialogs & Sheets
  // ---------------------------------------------------------------------------

  @override
  Widget buildPopupMenu({
    required BuildContext context,
    required List<UiMenuItem> items,
    int? maxVisibleItems,
  }) => _MiuixPopupMenuContent(items: items, maxVisibleItems: maxVisibleItems);

  @override
  Widget buildPopupAnchor({
    required BuildContext context,
    required bool bare,
    required UiPopupPlacement placement,
    Rect? Function()? avoidOf,
    required Widget Function(UiPopupOpen open) targetBuilder,
    required WidgetBuilder popupBuilder,
  }) => _MiuixPopupAnchor(
    placement: placement,
    avoidOf: avoidOf,
    targetBuilder: targetBuilder,
    popupBuilder: popupBuilder,
  );

  @override
  Widget buildPopupValueText({
    required BuildContext context,
    required String value,
    required AlignmentGeometry alignment,
  }) => AnimatedSwitcher(
    duration: const Duration(milliseconds: 180),
    layoutBuilder: (currentChild, previousChildren) => Stack(
      alignment: alignment,
      children: [...previousChildren, ?currentChild],
    ),
    child: Text(
      value,
      key: ValueKey(value),
      maxLines: 1,
      overflow: TextOverflow.ellipsis,
    ),
  );

  @override
  Future<void> showPopupMenu({
    required BuildContext context,
    required Rect? Function() anchorOf,
    required UiPopupPlacement placement,
    required List<UiMenuItem> items,
    Rect? avoid,
    int? maxVisibleItems,
  }) => Navigator.of(context).push(
    _MiuixPopupRoute(
      anchorOf: anchorOf,
      placement: placement,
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
  }) {
    final c = m.MiuixTheme.of(context).colors;
    final actionList = actions ?? const <Widget>[];
    return Center(
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 20, vertical: 24),
        child: ConstrainedBox(
          constraints: const BoxConstraints(
            maxWidth: m.MiuixDialogDefaults.maxWidth,
          ),
          child: Material(
            type: MaterialType.transparency,
            child: DecoratedBox(
              decoration: ShapeDecoration(
                color: c.surfaceContainer,
                shape: const m.MiuixSquircleBorder(cornerRadius: 28),
                shadows: menuShadowsOf(context),
              ),
              child: Padding(
                padding: const EdgeInsets.fromLTRB(22, 22, 22, 18),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Row(
                      children: [
                        Expanded(
                          child: Text(
                            title,
                            textAlign:
                                actionList.length <= 2 && trailing == null
                                ? TextAlign.center
                                : TextAlign.start,
                            style: m.MiuixTheme.of(context).textStyles.title3
                                .copyWith(
                                  fontSize: 18,
                                  fontWeight: FontWeight.w700,
                                  color: c.onBackground,
                                ),
                          ),
                        ),
                        ?trailing,
                      ],
                    ),
                    if (child != null) ...[
                      const SizedBox(height: 14),
                      DefaultTextStyle.merge(
                        style: TextStyle(
                          fontSize: 15,
                          height: 1.45,
                          color: c.onSurfaceSecondary,
                        ),
                        child: child,
                      ),
                    ],
                    if (actionList.isNotEmpty) ...[
                      const SizedBox(height: 20),
                      if (actionList.length == 2)
                        Row(
                          spacing: 12,
                          children: [
                            for (final (i, action) in actionList.indexed)
                              Expanded(
                                child: DecoratedBox(
                                  decoration: ShapeDecoration(
                                    color: i == 1
                                        ? (destructive ? c.error : c.primary)
                                        : c.secondaryVariant,
                                    shape: const m.MiuixSquircleBorder(
                                      cornerRadius: 14,
                                    ),
                                  ),
                                  child: DefaultTextStyle.merge(
                                    style: TextStyle(
                                      color: i == 1
                                          ? (destructive
                                                ? c.onError
                                                : c.onPrimary)
                                          : c.onSecondaryVariant,
                                      fontWeight: FontWeight.w600,
                                    ),
                                    child: action,
                                  ),
                                ),
                              ),
                          ],
                        )
                      else
                        Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          spacing: 8,
                          children: [
                            for (final (i, action) in actionList.indexed)
                              DecoratedBox(
                                decoration: ShapeDecoration(
                                  color: i == actionList.length - 1
                                      ? (destructive ? c.error : c.primary)
                                      : c.secondaryVariant,
                                  shape: const m.MiuixSquircleBorder(
                                    cornerRadius: 14,
                                  ),
                                ),
                                child: DefaultTextStyle.merge(
                                  style: TextStyle(
                                    color: i == actionList.length - 1
                                        ? (destructive
                                              ? c.onError
                                              : c.onPrimary)
                                        : c.onSecondaryVariant,
                                    fontWeight: FontWeight.w600,
                                  ),
                                  child: action,
                                ),
                              ),
                          ],
                        ),
                    ],
                  ],
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }

  @override
  Future<T?> showDialogOverlay<T>({
    required BuildContext context,
    required Widget child,
    bool dismissible = true,
  }) => showGeneralDialog<T>(
    context: context,
    barrierDismissible: dismissible,
    barrierLabel: dismissible
        ? MaterialLocalizations.of(context).modalBarrierDismissLabel
        : null,
    barrierColor: m.MiuixTheme.of(context).colors.windowDimming,
    transitionDuration: const Duration(milliseconds: 240),
    pageBuilder: (ctx, _, _) => child,
    transitionBuilder: (ctx, animation, _, dialog) {
      final curved = CurvedAnimation(
        parent: animation,
        curve: Curves.easeOutBack,
        reverseCurve: Curves.easeInCubic,
      );
      return FadeTransition(
        opacity: animation,
        child: ScaleTransition(
          scale: Tween<double>(begin: 0.92, end: 1.0).animate(curved),
          child: dialog,
        ),
      );
    },
  );

  @override
  Widget buildSheetDragHandle(BuildContext context) => Padding(
    padding: const EdgeInsets.only(top: 10, bottom: 4),
    child: Center(
      child: Container(
        width: 40,
        height: 4,
        decoration: BoxDecoration(
          color: m.MiuixTheme.of(context).colors.onSurface
              .withValues(alpha: 0.22),
          borderRadius: BorderRadius.circular(2),
        ),
      ),
    ),
  );
}

// =============================================================================
// Internal Miuix helpers
// =============================================================================

class _MiuixSegments<T extends Object> extends StatefulWidget {
  const _MiuixSegments({
    required this.segments,
    required this.value,
    required this.onChanged,
    required this.selectedBg,
    required this.selectedFg,
  });

  final List<(T, String)> segments;
  final T value;
  final ValueChanged<T> onChanged;
  final Color selectedBg;
  final Color selectedFg;

  @override
  State<_MiuixSegments<T>> createState() => _MiuixSegmentsState<T>();
}

class _MiuixSegmentsState<T extends Object> extends State<_MiuixSegments<T>> {
  double? _grabX;
  double? _dragIndex;

  @override
  void didUpdateWidget(_MiuixSegments<T> oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (widget.value != oldWidget.value ||
        !listEquals(widget.segments, oldWidget.segments)) {
      _grabX = _dragIndex = null;
    }
  }

  void _cancelDrag() {
    _grabX = null;
    if (_dragIndex != null) setState(() => _dragIndex = null);
  }

  void _endDrag(DragEndDetails details) {
    final index = _dragIndex?.round();
    _cancelDrag();
    if (index == null) return;
    final value = widget.segments[index].$1;
    if (value != widget.value) widget.onChanged(value);
  }

  @override
  Widget build(BuildContext context) {
    final segments = widget.segments;
    final selectedIndex = segments.indexWhere((s) => s.$1 == widget.value);
    final activeIndex = _dragIndex?.round() ?? selectedIndex;
    final rtl = Directionality.of(context) == TextDirection.rtl;
    final c = m.MiuixTheme.of(context).colors;

    // A pointer cancel can end an already accepted horizontal drag.
    return Listener(
      onPointerCancel: (_) => _cancelDrag(),
      child: LayoutBuilder(
        builder: (context, constraints) {
          final itemWidth = constraints.maxWidth / math.max(1, segments.length);

          void updateDrag(double x) {
            final grab = _grabX;
            if (grab == null || itemWidth <= 0) return;
            final delta = (rtl ? grab - x : x - grab) / itemWidth;
            setState(() {
              _dragIndex = (selectedIndex + delta).clamp(
                0.0,
                segments.length - 1.0,
              );
            });
          }

          return Stack(
            children: [
              if (selectedIndex >= 0)
                AnimatedPositionedDirectional(
                  duration: _dragIndex == null
                      ? const Duration(milliseconds: 240)
                      : Duration.zero,
                  curve: Curves.easeOutCubic,
                  start: (_dragIndex ?? selectedIndex.toDouble()) * itemWidth,
                  top: 0,
                  bottom: 0,
                  width: itemWidth,
                  child: DecoratedBox(
                    decoration: ShapeDecoration(
                      color: widget.selectedBg,
                      shape: const m.MiuixSquircleBorder(cornerRadius: 10),
                    ),
                  ),
                ),
              Row(
                children: [
                  for (final (i, seg) in segments.indexed)
                    Expanded(
                      child: Semantics(
                        button: true,
                        selected: i == selectedIndex,
                        label: seg.$2,
                        child: GestureDetector(
                          behavior: HitTestBehavior.opaque,
                          onTap: () {
                            if (i != selectedIndex) widget.onChanged(seg.$1);
                          },
                          onHorizontalDragDown: i == selectedIndex
                              ? (d) => _grabX = d.localPosition.dx
                              : null,
                          onHorizontalDragStart: i == selectedIndex
                              ? (d) => updateDrag(d.localPosition.dx)
                              : null,
                          onHorizontalDragUpdate: i == selectedIndex
                              ? (d) => updateDrag(d.localPosition.dx)
                              : null,
                          onHorizontalDragEnd: i == selectedIndex
                              ? _endDrag
                              : null,
                          onHorizontalDragCancel: i == selectedIndex
                              ? _cancelDrag
                              : null,
                          child: ConstrainedBox(
                            constraints: const BoxConstraints(minHeight: 36),
                            child: Center(
                              child: Padding(
                                padding: const EdgeInsets.symmetric(
                                  horizontal: 6,
                                  vertical: 7,
                                ),
                                child: AnimatedDefaultTextStyle(
                                  duration: const Duration(milliseconds: 180),
                                  style: TextStyle(
                                    fontSize: 13.5,
                                    fontWeight: i == activeIndex
                                        ? FontWeight.w700
                                        : FontWeight.w500,
                                    color: i == activeIndex
                                        ? widget.selectedFg
                                        : c.onSurfaceVariantSummary,
                                  ),
                                  child: Text(
                                    seg.$2,
                                    maxLines: 1,
                                    overflow: TextOverflow.ellipsis,
                                  ),
                                ),
                              ),
                            ),
                          ),
                        ),
                      ),
                    ),
                ],
              ),
            ],
          );
        },
      ),
    );
  }
}

class _MiuixGlassScope extends InheritedWidget {
  const _MiuixGlassScope({required this.enabled, required super.child});

  final bool enabled;

  static bool of(BuildContext context) =>
      context.dependOnInheritedWidgetOfExactType<_MiuixGlassScope>()?.enabled ??
      false;

  @override
  bool updateShouldNotify(_MiuixGlassScope oldWidget) =>
      oldWidget.enabled != enabled;
}

class _MiuixScaffoldBar extends StatelessWidget implements PreferredSizeWidget {
  const _MiuixScaffoldBar({
    required this.backgroundColor,
    required this.height,
    required this.glass,
    required this.builder,
  });

  final Color backgroundColor;
  final double height;
  final bool glass;
  final WidgetBuilder builder;

  @override
  Size get preferredSize => Size.fromHeight(height);

  @override
  Widget build(BuildContext context) {
    final top = MediaQuery.paddingOf(context).top;
    final bar = Container(
      padding: EdgeInsets.only(top: top),
      color: glass ? backgroundColor.withValues(alpha: 0.78) : backgroundColor,
      child: builder(context),
    );
    if (!glass) return bar;
    return ClipRect(
      child: BackdropFilter(
        filter: ImageFilter.blur(sigmaX: 16, sigmaY: 16),
        child: bar,
      ),
    );
  }
}

/// Wraps [m.MiuixSlider] so BOTH dragging AND tapping the track reliably
/// trigger [onCommit], while cancelled pointers invoke [onCancel].
class _MiuixCommitSlider extends StatefulWidget {
  const _MiuixCommitSlider({
    required this.value,
    required this.min,
    required this.max,
    this.divisions,
    required this.enabled,
    this.activeColor,
    this.inactiveColor,
    this.semanticLabel,
    this.semanticFormatterCallback,
    this.onPreview,
    this.onCommit,
    this.onCancel,
  });

  final double value;
  final double min;
  final double max;
  final int? divisions;
  final bool enabled;
  final Color? activeColor;
  final Color? inactiveColor;
  final String? semanticLabel;
  final String Function(double)? semanticFormatterCallback;
  final ValueChanged<double>? onPreview;
  final ValueChanged<double>? onCommit;
  final VoidCallback? onCancel;

  @override
  State<_MiuixCommitSlider> createState() => _MiuixCommitSliderState();
}

class _MiuixCommitSliderState extends State<_MiuixCommitSlider> {
  double? _latestValue;
  bool _dirty = false;
  bool _committedThisGesture = false;

  int get _steps {
    final d = widget.divisions;
    if (d == null || d <= 1) return 0;
    return d - 1;
  }

  void _handleChanged(double next) {
    _latestValue = next;
    _dirty = true;
    _committedThisGesture = false;
    widget.onPreview?.call(next);
  }

  void _commitPending() {
    if (!_dirty || _committedThisGesture) return;
    _committedThisGesture = true;
    _dirty = false;
    final v = _latestValue;
    if (v != null) {
      widget.onCommit?.call(v);
    }
  }

  @override
  Widget build(BuildContext context) {
    final defaults = m.MiuixSliderDefaults.sliderColors(context);
    final colors = widget.activeColor != null || widget.inactiveColor != null
        ? m.MiuixSliderColors(
            foregroundColor: widget.activeColor ?? defaults.foregroundColor,
            disabledForegroundColor: defaults.disabledForegroundColor,
            backgroundColor: widget.inactiveColor ?? defaults.backgroundColor,
            disabledBackgroundColor: defaults.disabledBackgroundColor,
            thumbColor: defaults.thumbColor,
            disabledThumbColor: defaults.disabledThumbColor,
            keyPointColor: defaults.keyPointColor,
            keyPointForegroundColor: defaults.keyPointForegroundColor,
          )
        : defaults;

    final slider = Listener(
      onPointerDown: (_) {
        _dirty = false;
        _committedThisGesture = false;
      },
      onPointerUp: (_) {
        // MiuixSlider's tap-to-jump calls onValueChanged in onTapUp without
        // firing onValueChangeFinished. Schedule a microtask commit so drags
        // (which call onValueChangeFinished synchronously) deduplicate cleanly
        // and single taps always commit their value.
        scheduleMicrotask(_commitPending);
      },
      onPointerCancel: (_) {
        if (_dirty && !_committedThisGesture) {
          _dirty = false;
          _latestValue = null;
          widget.onCancel?.call();
        }
      },
      // Miuix's painter otherwise shrinks to zero width in a centered Column.
      child: Container(
        width: double.infinity,
        padding: const EdgeInsets.symmetric(vertical: 6),
        child: m.MiuixSlider(
          value: widget.value.clamp(widget.min, widget.max),
          min: widget.min,
          max: widget.max,
          steps: _steps,
          enabled: widget.enabled,
          colors: colors,
          showKeyPoints: widget.divisions != null && widget.divisions! <= 12,
          onValueChanged: widget.enabled ? _handleChanged : null,
          onValueChangeFinished: widget.enabled ? _commitPending : null,
        ),
      ),
    );

    final formatted = widget.semanticFormatterCallback?.call(widget.value);
    if (widget.semanticLabel == null && formatted == null) return slider;
    return Semantics(
      slider: true,
      enabled: widget.enabled,
      label: widget.semanticLabel,
      value: formatted,
      child: slider,
    );
  }
}

class _MiuixPopupAnchor extends StatelessWidget {
  const _MiuixPopupAnchor({
    required this.placement,
    this.avoidOf,
    required this.targetBuilder,
    required this.popupBuilder,
  });

  final UiPopupPlacement placement;
  final Rect? Function()? avoidOf;
  final Widget Function(UiPopupOpen open) targetBuilder;
  final WidgetBuilder popupBuilder;

  @override
  Widget build(BuildContext context) {
    return Builder(
      builder: (anchorContext) {
        void open() {
          final box = anchorContext.findRenderObject() as RenderBox?;
          if (box == null || !box.hasSize) return;
          final rect = box.localToGlobal(Offset.zero) & box.size;
          Navigator.of(anchorContext).push(
            _MiuixPopupRoute(
              anchorOf: () => rect,
              placement: placement,
              avoid: avoidOf?.call(),
              barrierLabel: MaterialLocalizations.of(anchorContext)
                  .modalBarrierDismissLabel,
              builder: popupBuilder,
            ),
          );
        }

        return targetBuilder(open);
      },
    );
  }
}

class _MiuixPopupMenuContent extends StatelessWidget {
  const _MiuixPopupMenuContent({required this.items, this.maxVisibleItems});

  final List<UiMenuItem> items;
  final int? maxVisibleItems;

  @override
  Widget build(BuildContext context) {
    final c = m.MiuixTheme.of(context).colors;
    final glass = _MiuixGlassScope.of(context);
    final maxRows = maxVisibleItems ?? 7;
    const rowHeight = 46.0;
    final maxHeight = maxRows * rowHeight + 16;

    final list = ConstrainedBox(
      constraints: BoxConstraints(
        minWidth: 180,
        maxWidth: 272,
        maxHeight: maxHeight,
      ),
      child: SingleChildScrollView(
        padding: const EdgeInsets.all(6),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          crossAxisAlignment: CrossAxisAlignment.stretch,
          children: [
            for (final (index, item) in items.indexed) ...[
              if (item.section != null) ...[
                if (index > 0)
                  const Padding(
                    padding: EdgeInsets.symmetric(horizontal: 10, vertical: 4),
                    child: m.MiuixHorizontalDivider(),
                  ),
                if (item.section!.title case final title?)
                  Padding(
                    padding: const EdgeInsets.fromLTRB(12, 6, 12, 4),
                    child: Text(
                      title,
                      style: TextStyle(
                        fontSize: 12,
                        fontWeight: FontWeight.w600,
                        color: c.onSurfaceVariantSummary,
                      ),
                    ),
                  ),
              ],
              _MiuixMenuItemRow(item: item),
            ],
          ],
        ),
      ),
    );

    const radius = m.MiuixListPopupDefaults.cornerRadius + 2;
    const border = m.MiuixSquircleBorder(cornerRadius: radius);
    final surface = DecoratedBox(
      decoration: ShapeDecoration(
        color: glass
            ? c.surfaceContainer.withValues(
                alpha: m.MiuixTheme.of(context).brightness == Brightness.dark
                    ? 0.84
                    : 0.90,
              )
            : c.surfaceContainer,
        shape: m.MiuixSquircleBorder(
          cornerRadius: radius,
          side: BorderSide(
            color: c.dividerLine.withValues(alpha: 0.8),
            width: 0.75,
          ),
        ),
        shadows: [
          BoxShadow(
            color: Colors.black.withValues(alpha: 0.16),
            blurRadius: 24,
            offset: const Offset(0, 8),
          ),
        ],
      ),
      child: ClipPath(
        clipper: const ShapeBorderClipper(shape: border),
        child: glass
            ? BackdropFilter(
                filter: ImageFilter.blur(sigmaX: 20, sigmaY: 20),
                child: list,
              )
            : list,
      ),
    );
    return Material(type: MaterialType.transparency, child: surface);
  }
}

class _MiuixMenuItemRow extends StatelessWidget {
  const _MiuixMenuItemRow({required this.item});

  final UiMenuItem item;

  @override
  Widget build(BuildContext context) {
    final c = m.MiuixTheme.of(context).colors;
    final checked = item.checked == true;
    final enabled = item.onPressed != null;
    final fg = !enabled
        ? c.disabledOnSurface
        : item.danger
        ? c.error
        : checked
        ? c.primary
        : c.onSurface;

    return Semantics(
      button: true,
      checked: item.checked,
      enabled: enabled,
      child: m.MiuixPressable(
        enabled: enabled,
        borderRadius: BorderRadius.circular(12),
        onPressed: enabled
            ? () {
                Navigator.of(context).pop();
                item.onPressed?.call();
              }
            : null,
        child: DecoratedBox(
          decoration: ShapeDecoration(
            color: checked
                ? c.primary.withValues(alpha: 0.12)
                : Colors.transparent,
            shape: const m.MiuixSquircleBorder(cornerRadius: 12),
          ),
          child: Padding(
            padding: const EdgeInsets.symmetric(horizontal: 12, vertical: 11),
            child: Row(
              children: [
                Expanded(
                  child: Column(
                    mainAxisSize: MainAxisSize.min,
                    crossAxisAlignment: CrossAxisAlignment.start,
                    children: [
                      Text(
                        item.label,
                        maxLines: 2,
                        overflow: TextOverflow.ellipsis,
                        style: TextStyle(
                          fontSize: 15,
                          fontWeight: checked
                              ? FontWeight.w600
                              : FontWeight.w500,
                          color: fg,
                        ),
                      ),
                      if (item.subtitle != null) ...[
                        const SizedBox(height: 2),
                        Text(
                          item.subtitle!,
                          maxLines: 2,
                          overflow: TextOverflow.ellipsis,
                          style: TextStyle(
                            fontSize: 12.5,
                            color: c.onSurfaceVariantSummary,
                          ),
                        ),
                      ],
                    ],
                  ),
                ),
                if (item.detail != null) ...[
                  const SizedBox(width: 8),
                  Text(
                    item.detail!,
                    style: TextStyle(
                      fontSize: 13,
                      color: c.onSurfaceVariantSummary,
                    ),
                  ),
                ],
                if (checked) ...[
                  const SizedBox(width: 8),
                  Icon(Icons.check_rounded, size: 18, color: c.primary),
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }
}

class _MiuixPopupRoute extends PopupRoute<void> {
  _MiuixPopupRoute({
    required this.anchorOf,
    required this.placement,
    this.avoid,
    required this.barrierLabel,
    required this.builder,
  });

  final Rect? Function() anchorOf;
  final UiPopupPlacement placement;
  final Rect? avoid;
  final WidgetBuilder builder;

  @override
  final String? barrierLabel;

  @override
  Color? get barrierColor => Colors.black.withValues(alpha: 0.08);

  @override
  bool get barrierDismissible => true;

  @override
  Duration get transitionDuration => const Duration(milliseconds: 220);

  @override
  Duration get reverseTransitionDuration => const Duration(milliseconds: 160);

  @override
  Widget buildPage(
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
  ) {
    final anchor = anchorOf() ?? Rect.zero;
    return CustomSingleChildLayout(
      delegate: _MiuixPopupLayoutDelegate(
        anchor: anchor,
        placement: placement,
        avoid: avoid,
        padding: MediaQuery.paddingOf(context),
      ),
      child: builder(context),
    );
  }

  @override
  Widget buildTransitions(
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) {
    final alignment = switch (placement) {
      UiPopupPlacement.overAnchorStart => Alignment.topLeft,
      UiPopupPlacement.overAnchorEnd ||
      UiPopupPlacement.belowPoint => Alignment.topRight,
    };
    final curved = CurvedAnimation(
      parent: animation,
      curve: Curves.easeOutCubic,
      reverseCurve: Curves.easeInCubic,
    );
    return FadeTransition(
      opacity: curved,
      child: ScaleTransition(
        alignment: alignment,
        scale: Tween<double>(begin: 0.90, end: 1.0).animate(curved),
        child: child,
      ),
    );
  }
}

class _MiuixPopupLayoutDelegate extends SingleChildLayoutDelegate {
  const _MiuixPopupLayoutDelegate({
    required this.anchor,
    required this.placement,
    this.avoid,
    required this.padding,
  });

  final Rect anchor;
  final UiPopupPlacement placement;
  final Rect? avoid;
  final EdgeInsets padding;

  @override
  BoxConstraints getConstraintsForChild(BoxConstraints constraints) =>
      BoxConstraints.loose(
        Size(
          math.max(0, constraints.maxWidth - 24),
          math.max(0, constraints.maxHeight - padding.vertical - 24),
        ),
      );

  @override
  Offset getPositionForChild(Size size, Size childSize) {
    const margin = 12.0;
    final minX = margin;
    final maxX = math.max(minX, size.width - childSize.width - margin);
    final minY = padding.top + margin;
    final maxY = math.max(
      minY,
      size.height - padding.bottom - childSize.height - margin,
    );

    final rawX = switch (placement) {
      UiPopupPlacement.overAnchorStart => anchor.left,
      UiPopupPlacement.overAnchorEnd ||
      UiPopupPlacement.belowPoint => anchor.right - childSize.width,
    };
    final x = rawX.clamp(minX, maxX);

    final belowY = (avoid?.bottom ?? anchor.bottom) + 6;
    final aboveY = (avoid?.top ?? anchor.top) - childSize.height - 6;
    final y = belowY <= maxY
        ? belowY.clamp(minY, maxY)
        : aboveY.clamp(minY, maxY);
    return Offset(x, y);
  }

  @override
  bool shouldRelayout(_MiuixPopupLayoutDelegate oldDelegate) =>
      oldDelegate.anchor != anchor ||
      oldDelegate.placement != placement ||
      oldDelegate.avoid != avoid ||
      oldDelegate.padding != padding;
}

class _MiuixNoticeHost extends StatefulWidget {
  const _MiuixNoticeHost({required this.child});

  final Widget child;

  static _MiuixNoticeHostState? maybeOf(BuildContext context) =>
      context.findAncestorStateOfType<_MiuixNoticeHostState>();

  @override
  State<_MiuixNoticeHost> createState() => _MiuixNoticeHostState();
}

class _MiuixNoticeHostState extends State<_MiuixNoticeHost> {
  String? _message;
  UiBannerLevel _level = UiBannerLevel.info;
  Timer? _timer;

  void show(String message, {UiBannerLevel level = UiBannerLevel.info}) {
    _timer?.cancel();
    if (!mounted) return;
    setState(() {
      _message = message;
      _level = level;
    });
    _timer = Timer(const Duration(seconds: 3), () {
      if (mounted) setState(() => _message = null);
    });
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final c = m.MiuixTheme.of(context).colors;
    final top = MediaQuery.paddingOf(context).top + 10;
    final isError = _level == UiBannerLevel.error;
    return Stack(
      fit: StackFit.expand,
      children: [
        widget.child,
        Positioned(
          top: top,
          left: 16,
          right: 16,
          child: IgnorePointer(
            ignoring: _message == null,
            child: AnimatedSwitcher(
              duration: const Duration(milliseconds: 220),
              switchInCurve: Curves.easeOutCubic,
              switchOutCurve: Curves.easeInCubic,
              transitionBuilder: (child, anim) => FadeTransition(
                opacity: anim,
                child: SlideTransition(
                  position: Tween<Offset>(
                    begin: const Offset(0, -0.3),
                    end: Offset.zero,
                  ).animate(anim),
                  child: child,
                ),
              ),
              child: _message == null
                  ? const SizedBox.shrink(key: ValueKey('empty'))
                  : Center(
                      key: ValueKey((_message, _level)),
                      child: ConstrainedBox(
                        constraints: const BoxConstraints(maxWidth: 520),
                        child: DecoratedBox(
                          decoration: ShapeDecoration(
                            color: isError
                                ? c.errorContainer
                                : c.surfaceContainer,
                            shape: m.MiuixSquircleBorder(
                              cornerRadius: 18,
                              side: BorderSide(
                                color: isError
                                    ? c.error.withValues(alpha: 0.35)
                                    : c.dividerLine,
                                width: 0.8,
                              ),
                            ),
                            shadows: [
                              BoxShadow(
                                color: Colors.black.withValues(alpha: 0.14),
                                blurRadius: 18,
                                offset: const Offset(0, 6),
                              ),
                            ],
                          ),
                          child: Padding(
                            padding: const EdgeInsets.symmetric(
                              horizontal: 16,
                              vertical: 12,
                            ),
                            child: Row(
                              mainAxisSize: MainAxisSize.min,
                              spacing: 10,
                              children: [
                                Icon(
                                  isError
                                      ? Icons.error_outline_rounded
                                      : Icons.info_outline_rounded,
                                  size: 18,
                                  color: isError ? c.error : c.primary,
                                ),
                                Flexible(
                                  child: Text(
                                    _message!,
                                    style: TextStyle(
                                      fontSize: 14,
                                      fontWeight: FontWeight.w500,
                                      color: isError
                                          ? c.onErrorContainer
                                          : c.onSurface,
                                    ),
                                  ),
                                ),
                              ],
                            ),
                          ),
                        ),
                      ),
                    ),
            ),
          ),
        ),
      ],
    );
  }
}
