import 'package:material_ui/material_ui.dart';

import 'navigation.dart';
import 'overlays.dart';
import 'style.dart';
import 'tokens.dart';

/// Contract implemented by every UI backend (Prism, Miuix, future Material/etc.).
abstract class UiKitAdapter {
  const UiKitAdapter();

  UiStyle get style;
  UiCapabilities get capabilities;

  List<LocalizationsDelegate<dynamic>> get localizationsDelegates => const [];

  String systemFontFamily(TargetPlatform platform) => 'sans-serif';

  List<String>? fontFamilyFallback({
    required TargetPlatform platform,
    required List<Locale> locales,
    String? fontFamily,
  }) => null;

  double get pageToolbarHeight => 56;
  double get segmentedControlOverhangY => 0;

  bool isGlassEnabled(BuildContext context) => false;

  ShapeBorder shapeBorderOf(BuildContext context, UiShape shape) => shape.isFull
      ? StadiumBorder(side: shape.side)
      : RoundedRectangleBorder(
          borderRadius: BorderRadius.circular(shape.radius),
          side: shape.side,
        );

  Color floatingSurfaceColorOf(BuildContext context) =>
      Theme.of(context).cardColor;

  TextStyle textStyleOf(BuildContext context, UiTextRole role) {
    final base = DefaultTextStyle.of(context).style;
    return switch (role) {
      UiTextRole.headline => base.copyWith(
        fontSize: 17,
        fontWeight: FontWeight.w600,
      ),
      UiTextRole.subheadline => base.copyWith(
        fontSize: 15,
        fontWeight: FontWeight.w500,
      ),
      UiTextRole.body => base.copyWith(fontSize: 15),
      UiTextRole.footnote => base.copyWith(fontSize: 13),
    };
  }

  List<BoxShadow> dockShadowsOf(BuildContext context) => [
    BoxShadow(
      color: Colors.black.withValues(alpha: 0.10),
      blurRadius: 20,
      offset: const Offset(0, 6),
    ),
  ];

  List<BoxShadow> menuShadowsOf(BuildContext context) => [
    BoxShadow(
      color: Colors.black.withValues(alpha: 0.14),
      blurRadius: 24,
      offset: const Offset(0, 8),
    ),
  ];

  double navDockInsetOf(BuildContext context) =>
      MediaQuery.paddingOf(context).bottom + 76;

  // ---------------------------------------------------------------------------
  // Root & navigation shell
  // ---------------------------------------------------------------------------

  Widget buildAppRoot({
    required BuildContext context,
    required UiAppearance appearance,
    required Widget child,
  });

  void showNotice(
    BuildContext context,
    String message, {
    UiBannerLevel level = UiBannerLevel.info,
  });

  PreferredSizeWidget buildScaffoldBar({
    required BuildContext context,
    required Color backgroundColor,
    required WidgetBuilder builder,
  });

  Widget buildAppBar({
    required BuildContext context,
    Widget? leading,
    Widget? title,
    List<Widget> actions = const [],
  });

  Widget buildFloatingHeader({
    required BuildContext context,
    required Color backgroundColor,
    required double fadeStart,
    double overhang = 0,
    required Widget child,
  });

  Widget buildNavBar({
    required BuildContext context,
    required int selectedIndex,
    required ValueChanged<int> onDestinationSelected,
    required List<UiNavDestination> destinations,
  });

  Widget buildNavDock({
    required BuildContext context,
    required int selectedIndex,
    required ValueChanged<int> onDestinationSelected,
    required List<UiNavDestination> destinations,
    required Object glassGroup,
  });

  Widget buildTabIcon({
    required BuildContext context,
    required UiTabGlyph glyph,
    required bool selected,
    double size = 24,
    Color? color,
  });

  // ---------------------------------------------------------------------------
  // Surfaces, cards, glass & layout rows
  // ---------------------------------------------------------------------------

  Widget buildSurface({
    required BuildContext context,
    Color? color,
    required UiShape shape,
    Clip clipBehavior = Clip.none,
    double elevation = 0,
    UiSurfaceRole? role,
    required Widget child,
  });

  Widget buildSurfaceScope({
    required BuildContext context,
    required UiSurfaceRole role,
    required Widget child,
  }) => child;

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
  });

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
  });

  Widget buildElasticPress({
    required BuildContext context,
    required Widget child,
  }) => child;

  Widget buildGlassSurface({
    required BuildContext context,
    required UiGlassRole role,
    BorderRadius? borderRadius,
    List<BoxShadow>? shadows,
    required Widget child,
  });

  Widget buildGlassGroup({
    required BuildContext context,
    Object? groupId,
    required Widget child,
  }) => child;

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
  });

  Widget buildListHeader({
    required BuildContext context,
    required String title,
    EdgeInsetsGeometry? padding,
    Widget? trailing,
    bool compact = true,
  });

  Widget buildListFooter({
    required BuildContext context,
    required String text,
    bool last = true,
  });

  Widget buildDivider({required BuildContext context, double? height});

  Widget buildDisclosureIndicator(BuildContext context);

  Widget buildSelectionBadge(BuildContext context, {double size = 20});

  Widget buildSortHandle(BuildContext context, {required int index});

  Widget buildPickerIndicator(BuildContext context, {double size = 18});

  // ---------------------------------------------------------------------------
  // Interactive controls
  // ---------------------------------------------------------------------------

  Widget buildButton({
    required BuildContext context,
    required UiButtonVariant variant,
    required VoidCallback? onPressed,
    UiButtonStyle? style,
    Widget? icon,
    required Widget child,
  });

  Widget buildIconButton({
    required BuildContext context,
    required VoidCallback? onPressed,
    required Widget icon,
    double? iconSize,
    String? tooltip,
    bool filled = false,
    UiButtonStyle? style,
  });

  Widget buildSwitch({
    required BuildContext context,
    required bool value,
    required ValueChanged<bool>? onChanged,
    String? semanticLabel,
  });

  Widget buildCheckbox({
    required BuildContext context,
    required bool value,
    required ValueChanged<bool?>? onChanged,
    String? semanticLabel,
  });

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
  });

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
  });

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
  });

  Widget buildActivityIndicator(
    BuildContext context, {
    double size = 20,
    Color? color,
  });

  Widget buildLinearProgressIndicator(
    BuildContext context, {
    double? value,
    double? minHeight,
    Color? color,
    Color? backgroundColor,
  });

  Widget buildChip({
    required BuildContext context,
    required String label,
    required bool selected,
    VoidCallback? onPressed,
  });

  Widget buildTonalChip({
    required BuildContext context,
    required String label,
    required Color color,
    required Color foregroundColor,
    VoidCallback? onPressed,
  });

  Widget buildSegmentedControl<T extends Object>({
    required BuildContext context,
    required List<(T, String)> segments,
    required T value,
    required ValueChanged<T> onChanged,
    Color? selectedBackgroundColor,
    Color? selectedForegroundColor,
  });

  // ---------------------------------------------------------------------------
  // Overlays: Popups, Dialogs & Sheets
  // ---------------------------------------------------------------------------

  Widget buildPopupMenu({
    required BuildContext context,
    required List<UiMenuItem> items,
    int? maxVisibleItems,
  });

  Widget buildPopupAnchor({
    required BuildContext context,
    required bool bare,
    required UiPopupPlacement placement,
    Rect? Function()? avoidOf,
    required Widget Function(UiPopupOpen open) targetBuilder,
    required WidgetBuilder popupBuilder,
  });

  Widget buildPopupValueText({
    required BuildContext context,
    required String value,
    required AlignmentGeometry alignment,
  });

  Future<void> showPopupMenu({
    required BuildContext context,
    required Rect? Function() anchorOf,
    required UiPopupPlacement placement,
    required List<UiMenuItem> items,
    Rect? avoid,
    int? maxVisibleItems,
  });

  Widget buildAlertDialog({
    required BuildContext context,
    required String title,
    Widget? trailing,
    Widget? child,
    List<Widget>? actions,
    bool hasFields = false,
    bool destructive = false,
  });

  Future<T?> showDialogOverlay<T>({
    required BuildContext context,
    required Widget child,
    bool dismissible = true,
  });

  Widget buildSheetDragHandle(BuildContext context);
}

enum UiButtonVariant { filled, outlined, text }
