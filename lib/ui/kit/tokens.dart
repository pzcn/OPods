import 'package:material_ui/material_ui.dart';

/// App appearance settings used to build the adapter's native theme.
@immutable
class UiAppearance {
  const UiAppearance({
    required this.seedColor,
    required this.brightness,
    required this.colorStyle,
    required this.pureBlack,
    required this.cardColor,
    required this.scaffoldBackgroundColor,
    required this.glassMode,
    required this.movingGlass,
    required this.locale,
    required this.platform,
    this.fontFamily,
    this.fontFallback,
  });

  final Color seedColor;
  final Brightness brightness;
  final String colorStyle;
  final bool pureBlack;
  final Color cardColor;
  final Color scaffoldBackgroundColor;
  final String glassMode;
  final bool movingGlass;
  final Locale locale;
  final TargetPlatform platform;
  final String? fontFamily;
  final List<String>? fontFallback;
}

/// Semantic surface elevation / role.
enum UiSurfaceRole { page, card, floating, tonal }

/// Semantic glass treatment role.
enum UiGlassRole { regular, menu, dock }

/// Semantic banner severity.
enum UiBannerLevel { info, error }

/// Semantic text style roles used across settings and picker rows.
enum UiTextRole { headline, subheadline, body, footnote }

/// Corner and border settings translated into the adapter's native shape.
@immutable
class UiShape {
  const UiShape.all(this.radius, {this.side = BorderSide.none})
    : isFull = false;

  const UiShape._full({this.side = BorderSide.none})
    : radius = 999,
      isFull = true;

  static const UiShape zero = UiShape.all(0);
  static const UiShape xs = UiShape.all(8);
  static const UiShape sm = UiShape.all(12);
  static const UiShape md = UiShape.all(14);
  static const UiShape lg = UiShape.all(20);
  static const UiShape xl = UiShape.all(24);
  static const UiShape full = UiShape._full();

  final double radius;
  final bool isFull;
  final BorderSide side;

  UiShape copyWith({double? radius, bool? isFull, BorderSide? side}) =>
      (isFull ?? this.isFull)
      ? UiShape._full(side: side ?? this.side)
      : UiShape.all(radius ?? this.radius, side: side ?? this.side);
}

/// Semantic button style overrides shared across all UI adapters.
@immutable
class UiButtonStyle {
  const UiButtonStyle({
    this.backgroundColor,
    this.foregroundColor,
    this.padding,
    this.minimumSize,
    this.fixedSize,
    this.textStyle,
    this.compactTapTarget = false,
  });

  final Color? backgroundColor;
  final Color? foregroundColor;
  final EdgeInsetsGeometry? padding;
  final Size? minimumSize;
  final Size? fixedSize;
  final TextStyle? textStyle;
  final bool compactTapTarget;
}

/// Semantic text field decoration shared across adapters.
@immutable
class UiInputDecoration {
  const UiInputDecoration({
    this.hintText,
    this.labelText,
    this.errorText,
    this.errorMaxLines,
    this.helperText,
    this.prefixText,
    this.suffixText,
    this.prefixIcon,
    this.suffixIcon,
    this.counterText,
  });

  final String? hintText;
  final String? labelText;
  final String? errorText;
  final int? errorMaxLines;
  final String? helperText;
  final String? prefixText;
  final String? suffixText;
  final Widget? prefixIcon;
  final Widget? suffixIcon;
  final String? counterText;
}

/// Semantic popup anchor placement hints.
enum UiPopupPlacement { overAnchorEnd, overAnchorStart, belowPoint }

/// Semantic tab identifiers used by the adapter to select navigation icons.
enum UiTabGlyph { dashboard, control, settings }
