import 'package:material_ui/material_ui.dart';

import 'adapter.dart';
import 'style.dart';
import 'tokens.dart';

/// Semantic buttons backed by the active [UiKitAdapter].
class UiButton extends StatelessWidget {
  const UiButton.filled({
    super.key,
    required this.onPressed,
    this.style,
    required this.child,
  }) : variant = UiButtonVariant.filled,
       icon = null;

  const UiButton.filledIcon({
    super.key,
    required this.onPressed,
    this.style,
    required Widget this.icon,
    required Widget label,
  }) : variant = UiButtonVariant.filled,
       child = label;

  const UiButton.outlined({
    super.key,
    required this.onPressed,
    this.style,
    required this.child,
  }) : variant = UiButtonVariant.outlined,
       icon = null;

  const UiButton.outlinedIcon({
    super.key,
    required this.onPressed,
    this.style,
    required Widget this.icon,
    required Widget label,
  }) : variant = UiButtonVariant.outlined,
       child = label;

  const UiButton.text({
    super.key,
    required this.onPressed,
    this.style,
    required this.child,
  }) : variant = UiButtonVariant.text,
       icon = null;

  const UiButton.textIcon({
    super.key,
    required this.onPressed,
    this.style,
    required Widget this.icon,
    required Widget label,
  }) : variant = UiButtonVariant.text,
       child = label;

  final UiButtonVariant variant;
  final VoidCallback? onPressed;
  final UiButtonStyle? style;
  final Widget? icon;
  final Widget child;

  @override
  Widget build(BuildContext context) => context.uiKit.buildButton(
    context: context,
    variant: variant,
    onPressed: onPressed,
    style: style,
    icon: icon,
    child: child,
  );
}

class UiIconButton extends StatelessWidget {
  const UiIconButton({
    super.key,
    required this.onPressed,
    required this.icon,
    this.iconSize,
    this.tooltip,
    this.style,
  }) : filled = false;

  const UiIconButton.filled({
    super.key,
    required this.onPressed,
    required this.icon,
    this.iconSize,
    this.tooltip,
    this.style,
  }) : filled = true;

  final VoidCallback? onPressed;
  final Widget icon;
  final double? iconSize;
  final String? tooltip;
  final bool filled;
  final UiButtonStyle? style;

  @override
  Widget build(BuildContext context) => context.uiKit.buildIconButton(
    context: context,
    onPressed: onPressed,
    icon: icon,
    iconSize: iconSize,
    tooltip: tooltip,
    filled: filled,
    style: style,
  );
}

class UiSwitch extends StatelessWidget {
  const UiSwitch({
    super.key,
    required this.value,
    required this.onChanged,
    this.semanticLabel,
  });

  final bool value;
  final ValueChanged<bool>? onChanged;
  final String? semanticLabel;

  @override
  Widget build(BuildContext context) => context.uiKit.buildSwitch(
    context: context,
    value: value,
    onChanged: onChanged,
    semanticLabel: semanticLabel,
  );
}

class UiCheckbox extends StatelessWidget {
  const UiCheckbox({
    super.key,
    required this.value,
    required this.onChanged,
    this.semanticLabel,
  });

  final bool value;
  final ValueChanged<bool?>? onChanged;
  final String? semanticLabel;

  @override
  Widget build(BuildContext context) => context.uiKit.buildCheckbox(
    context: context,
    value: value,
    onChanged: onChanged,
    semanticLabel: semanticLabel,
  );
}

/// Unified slider with explicit preview / commit / cancel semantics.
///
/// Adapters guarantee that both dragging and single-tapping the track trigger
/// [onCommit], so earbud commands are never silently dropped.
class UiSlider extends StatelessWidget {
  const UiSlider({
    super.key,
    required this.value,
    this.min = 0.0,
    this.max = 1.0,
    this.divisions,
    this.enabled = true,
    this.activeColor,
    this.inactiveColor,
    this.label,
    this.semanticLabel,
    this.semanticFormatterCallback,
    this.onPreview,
    this.onCommit,
    this.onCancel,
    this.useNativeTrack = false,
  });

  final double value;
  final double min;
  final double max;
  final int? divisions;
  final bool enabled;
  final Color? activeColor;
  final Color? inactiveColor;
  final String? label;
  final String? semanticLabel;
  final String Function(double)? semanticFormatterCallback;
  final ValueChanged<double>? onPreview;
  final ValueChanged<double>? onCommit;
  final VoidCallback? onCancel;
  final bool useNativeTrack;

  @override
  Widget build(BuildContext context) => context.uiKit.buildSlider(
    context: context,
    value: value,
    min: min,
    max: max,
    divisions: divisions,
    enabled: enabled,
    activeColor: activeColor,
    inactiveColor: inactiveColor,
    label: label,
    semanticLabel: semanticLabel,
    semanticFormatterCallback: semanticFormatterCallback,
    onPreview: onPreview,
    onCommit: onCommit,
    onCancel: onCancel,
    useNativeTrack: useNativeTrack,
  );
}

class UiTextField extends StatelessWidget {
  const UiTextField({
    super.key,
    this.controller,
    this.focusNode,
    this.decoration,
    this.autofocus = false,
    this.enabled = true,
    this.readOnly = false,
    this.maxLines = 1,
    this.maxLength,
    this.textInputAction,
    this.keyboardType,
    this.textCapitalization = TextCapitalization.none,
    this.onChanged,
    this.onSubmitted,
  });

  final TextEditingController? controller;
  final FocusNode? focusNode;
  final UiInputDecoration? decoration;
  final bool autofocus;
  final bool enabled;
  final bool readOnly;
  final int? maxLines;
  final int? maxLength;
  final TextInputAction? textInputAction;
  final TextInputType? keyboardType;
  final TextCapitalization textCapitalization;
  final ValueChanged<String>? onChanged;
  final ValueChanged<String>? onSubmitted;

  @override
  Widget build(BuildContext context) => context.uiKit.buildTextField(
    context: context,
    controller: controller,
    focusNode: focusNode,
    decoration: decoration,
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
}

class UiTextFormField extends StatelessWidget {
  const UiTextFormField({
    super.key,
    this.controller,
    this.initialValue,
    this.decoration,
    this.autofocus = false,
    this.enabled = true,
    this.autocorrect = true,
    this.maxLines = 1,
    this.textInputAction,
    this.keyboardType,
    this.validator,
    this.onChanged,
    this.onFieldSubmitted,
  });

  final TextEditingController? controller;
  final String? initialValue;
  final UiInputDecoration? decoration;
  final bool autofocus;
  final bool enabled;
  final bool autocorrect;
  final int? maxLines;
  final TextInputAction? textInputAction;
  final TextInputType? keyboardType;
  final FormFieldValidator<String>? validator;
  final ValueChanged<String>? onChanged;
  final ValueChanged<String>? onFieldSubmitted;

  @override
  Widget build(BuildContext context) => context.uiKit.buildTextFormField(
    context: context,
    controller: controller,
    initialValue: initialValue,
    decoration: decoration,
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
}

class UiDivider extends StatelessWidget {
  const UiDivider({super.key, this.height});

  final double? height;

  @override
  Widget build(BuildContext context) =>
      context.uiKit.buildDivider(context: context, height: height);
}

class UiActivityIndicator extends StatelessWidget {
  const UiActivityIndicator({super.key, this.size = 20, this.color});

  final double size;
  final Color? color;

  @override
  Widget build(BuildContext context) =>
      context.uiKit.buildActivityIndicator(context, size: size, color: color);
}

class UiLinearProgressIndicator extends StatelessWidget {
  const UiLinearProgressIndicator({
    super.key,
    this.value,
    this.minHeight,
    this.color,
    this.backgroundColor,
  });

  final double? value;
  final double? minHeight;
  final Color? color;
  final Color? backgroundColor;

  @override
  Widget build(BuildContext context) =>
      context.uiKit.buildLinearProgressIndicator(
        context,
        value: value,
        minHeight: minHeight,
        color: color,
        backgroundColor: backgroundColor,
      );
}

class UiChip extends StatelessWidget {
  const UiChip({
    super.key,
    required this.label,
    required this.selected,
    this.onPressed,
  });

  final String label;
  final bool selected;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) => context.uiKit.buildChip(
    context: context,
    label: label,
    selected: selected,
    onPressed: onPressed,
  );
}

class UiTonalChip extends StatelessWidget {
  const UiTonalChip({
    super.key,
    required this.label,
    required this.color,
    required this.foregroundColor,
    this.onPressed,
  });

  final String label;
  final Color color;
  final Color foregroundColor;
  final VoidCallback? onPressed;

  @override
  Widget build(BuildContext context) => context.uiKit.buildTonalChip(
    context: context,
    label: label,
    color: color,
    foregroundColor: foregroundColor,
    onPressed: onPressed,
  );
}

class UiSegmentedControl<T extends Object> extends StatelessWidget {
  const UiSegmentedControl({
    super.key,
    required this.segments,
    required this.value,
    required this.onChanged,
    this.selectedBackgroundColor,
    this.selectedForegroundColor,
  });

  final List<(T, String)> segments;
  final T value;
  final ValueChanged<T> onChanged;
  final Color? selectedBackgroundColor;
  final Color? selectedForegroundColor;

  @override
  Widget build(BuildContext context) => context.uiKit.buildSegmentedControl<T>(
    context: context,
    segments: segments,
    value: value,
    onChanged: onChanged,
    selectedBackgroundColor: selectedBackgroundColor,
    selectedForegroundColor: selectedForegroundColor,
  );
}

class UiCard extends StatelessWidget {
  const UiCard({
    super.key,
    this.fill,
    this.shape,
    this.padding,
    this.onPressed,
    this.isSelected = false,
    this.fillsSelection = false,
    this.inert = false,
    this.isError = false,
    required this.child,
  });

  final Color? fill;
  final UiShape? shape;
  final EdgeInsets? padding;
  final VoidCallback? onPressed;
  final bool isSelected;
  final bool fillsSelection;
  final bool inert;
  final bool isError;
  final Widget child;

  @override
  Widget build(BuildContext context) => context.uiKit.buildCard(
    context: context,
    fill: fill,
    shape: shape,
    padding: padding,
    onPressed: onPressed,
    isSelected: isSelected,
    fillsSelection: fillsSelection,
    inert: inert,
    isError: isError,
    child: child,
  );
}

class UiSurface extends StatelessWidget {
  const UiSurface({
    super.key,
    this.color,
    this.shape = UiShape.md,
    this.clipBehavior = Clip.none,
    this.elevation = 0,
    this.role,
    required this.child,
  });

  final Color? color;
  final UiShape shape;
  final Clip clipBehavior;
  final double elevation;
  final UiSurfaceRole? role;
  final Widget child;

  @override
  Widget build(BuildContext context) => context.uiKit.buildSurface(
    context: context,
    color: color,
    shape: shape,
    clipBehavior: clipBehavior,
    elevation: elevation,
    role: role,
    child: child,
  );
}

class UiSurfaceScope extends StatelessWidget {
  const UiSurfaceScope({super.key, required this.role, required this.child});

  final UiSurfaceRole role;
  final Widget child;

  @override
  Widget build(BuildContext context) => context.uiKit.buildSurfaceScope(
    context: context,
    role: role,
    child: child,
  );
}

class UiPressSurface extends StatelessWidget {
  const UiPressSurface({
    super.key,
    this.shape = UiShape.zero,
    this.fill,
    this.side = BorderSide.none,
    this.padding = EdgeInsets.zero,
    this.tapTarget = Size.zero,
    this.onPressed,
    this.inert = false,
    this.selected = false,
    this.clipsChild = false,
    required this.child,
  });

  final UiShape shape;
  final Color? fill;
  final BorderSide side;
  final EdgeInsets padding;
  final Size tapTarget;
  final VoidCallback? onPressed;
  final bool inert;
  final bool selected;
  final bool clipsChild;
  final Widget child;

  @override
  Widget build(BuildContext context) => context.uiKit.buildPressSurface(
    context: context,
    shape: shape,
    fill: fill,
    side: side,
    padding: padding,
    tapTarget: tapTarget,
    onPressed: onPressed,
    inert: inert,
    selected: selected,
    clipsChild: clipsChild,
    child: child,
  );
}

class UiElasticPress extends StatelessWidget {
  const UiElasticPress({super.key, required this.child});

  final Widget child;

  @override
  Widget build(BuildContext context) =>
      context.uiKit.buildElasticPress(context: context, child: child);
}

class UiGlassSurface extends StatelessWidget {
  const UiGlassSurface({
    super.key,
    this.role = UiGlassRole.regular,
    this.borderRadius,
    this.shadows,
    required this.child,
  });

  final UiGlassRole role;
  final BorderRadius? borderRadius;
  final List<BoxShadow>? shadows;
  final Widget child;

  @override
  Widget build(BuildContext context) => context.uiKit.buildGlassSurface(
    context: context,
    role: role,
    borderRadius: borderRadius,
    shadows: shadows,
    child: child,
  );
}

class UiGlassGroup extends StatelessWidget {
  const UiGlassGroup({super.key, this.groupId, required this.child});

  final Object? groupId;
  final Widget child;

  @override
  Widget build(BuildContext context) => context.uiKit.buildGlassGroup(
    context: context,
    groupId: groupId,
    child: child,
  );
}

class UiListRow extends StatelessWidget {
  const UiListRow({
    super.key,
    this.padding,
    this.leading,
    required this.title,
    this.subtitle,
    this.trailing,
    this.horizontalTitleGap,
    this.minVerticalPadding,
    this.minHeight,
    this.alignTop = false,
    this.leadingIgnoresPointer = false,
  });

  final EdgeInsetsGeometry? padding;
  final Widget? leading;
  final Widget title;
  final Widget? subtitle;
  final Widget? trailing;
  final double? horizontalTitleGap;
  final double? minVerticalPadding;
  final double? minHeight;
  final bool alignTop;
  final bool leadingIgnoresPointer;

  @override
  Widget build(BuildContext context) => context.uiKit.buildListRow(
    context: context,
    padding: padding,
    leading: leading,
    title: title,
    subtitle: subtitle,
    trailing: trailing,
    horizontalTitleGap: horizontalTitleGap,
    minVerticalPadding: minVerticalPadding,
    minHeight: minHeight,
    alignTop: alignTop,
    leadingIgnoresPointer: leadingIgnoresPointer,
  );
}

class UiListHeader extends StatelessWidget {
  const UiListHeader({
    super.key,
    required this.title,
    this.padding,
    this.trailing,
    this.compact = true,
  });

  final String title;
  final EdgeInsetsGeometry? padding;
  final Widget? trailing;
  final bool compact;

  @override
  Widget build(BuildContext context) => context.uiKit.buildListHeader(
    context: context,
    title: title,
    padding: padding,
    trailing: trailing,
    compact: compact,
  );
}

class UiListFooter extends StatelessWidget {
  const UiListFooter({super.key, required this.text, this.last = true});

  final String text;
  final bool last;

  @override
  Widget build(BuildContext context) =>
      context.uiKit.buildListFooter(context: context, text: text, last: last);
}

class UiDisclosureIndicator extends StatelessWidget {
  const UiDisclosureIndicator({super.key});

  @override
  Widget build(BuildContext context) =>
      context.uiKit.buildDisclosureIndicator(context);
}

class UiSelectionBadge extends StatelessWidget {
  const UiSelectionBadge({super.key, this.size = 20});

  final double size;

  @override
  Widget build(BuildContext context) =>
      context.uiKit.buildSelectionBadge(context, size: size);
}

class UiSortHandle extends StatelessWidget {
  const UiSortHandle({super.key, required this.index});

  final int index;

  @override
  Widget build(BuildContext context) =>
      context.uiKit.buildSortHandle(context, index: index);
}

class UiPickerIndicator extends StatelessWidget {
  const UiPickerIndicator({super.key, this.size = 18});

  final double size;

  @override
  Widget build(BuildContext context) =>
      context.uiKit.buildPickerIndicator(context, size: size);
}

class UiTabIcon extends StatelessWidget {
  const UiTabIcon(
    this.glyph, {
    super.key,
    this.selected = false,
    this.size = 24,
    this.color,
  });

  final UiTabGlyph glyph;
  final bool selected;
  final double size;
  final Color? color;

  @override
  Widget build(BuildContext context) => context.uiKit.buildTabIcon(
    context: context,
    glyph: glyph,
    selected: selected,
    size: size,
    color: color,
  );
}
