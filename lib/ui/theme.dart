import 'package:flutter/foundation.dart' show defaultTargetPlatform;
import 'package:material_ui/material_ui.dart';

import '../i18n.dart';
import '../device.dart';
import 'kit/ui.dart';
import 'shared.dart';
import 'theme_preview.dart';

// Both UI libraries otherwise request Roboto by name on Android. Use the
// platform's default family alias for both rendering and the font picker.
String systemFontFamilyFor(UiKitAdapter adapter) =>
    defaultTargetPlatform == TargetPlatform.android
    ? 'sans-serif'
    : adapter.systemFontFamily(defaultTargetPlatform);

String get systemFontFamily =>
    systemFontFamilyFor(UiKitRegistry.adapterFor(UiStyle.prism));

({String? family, List<String>? fallback}) resolveAppFont(
  String choice, {
  UiKitAdapter? adapter,
}) {
  if (defaultTargetPlatform != TargetPlatform.android) {
    return (family: choice.isEmpty ? null : choice, fallback: null);
  }
  final system = adapter == null
      ? systemFontFamily
      : systemFontFamilyFor(adapter);
  if (choice.isEmpty || choice == system) {
    return (family: system, fallback: const <String>[]);
  }
  return (family: choice, fallback: [system]);
}

List<({String id, String name})> get colorStyleMeta => [
  (id: 'vivid', name: tr('鲜明', 'Vivid')),
  (id: 'tinted', name: tr('着色', 'Tinted')),
  (id: 'soft', name: tr('轻柔', 'Soft')),
  (id: 'monochrome', name: tr('单色', 'Mono')),
];

Color resolvedSeedColor(Devices d) => d.dynamicColors
    ? Color(((d.env['accent'] as int) & 0x00FFFFFF) | 0xFF000000)
    : Color(d.seedColor);

DynamicSchemeVariant schemeVariantFor(String style) => switch (style) {
  'tinted' => DynamicSchemeVariant.tonalSpot,
  'soft' => DynamicSchemeVariant.neutral,
  'monochrome' => DynamicSchemeVariant.monochrome,
  _ => DynamicSchemeVariant.vibrant,
};

class ThemePage extends StatelessWidget {
  const ThemePage({super.key, required this.d});

  final Devices d;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final api = d.env['api'] as int? ?? 0;
      final brightness = Theme.of(context).brightness;
      final activeSeed = resolvedSeedColor(d);
      final isCustomSeed =
          !d.dynamicColors &&
          !themePresets.any((preset) => preset.argb == d.seedColor);

      return SettingsScaffold(
        title: tr('主题', 'Theme'),
        actions: [
          UiIconButton(
            tooltip: tr('恢复默认主题', 'Reset theme'),
            onPressed: d.resetTheme,
            icon: const Icon(Icons.restart_alt_rounded),
          ),
        ],
        children: [
          ThemePreview(
            font: _fontChoice.isEmpty ? tr('默认', 'Default') : _fontChoice,
            style: colorStyleMeta.firstWhere((s) => s.id == d.colorStyle).name,
            floating: d.floatingBar,
            glass: d.liquidGlass != 'off',
          ),
          SectionHeader(tr('主题模式', 'Appearance')),
          DraggableSegments<String>(
            segments: [
              ('system', tr('跟随系统', 'System')),
              ('light', tr('浅色', 'Light')),
              ('dark', tr('深色', 'Dark')),
            ],
            value: d.theme,
            onChanged: d.setTheme,
          ),
          SectionHeader(tr('界面风格', 'Interface style')),
          Row(
            children: [
              for (final (i, style) in UiStyle.values.indexed) ...[
                if (i > 0) const SizedBox(width: 10),
                Expanded(
                  child: _UiStyleCard(
                    style: style,
                    selected: d.uiStyle == style.id,
                    onTap: () => d.setUiStyle(style.id),
                  ),
                ),
              ],
            ],
          ),
          SectionHeader(tr('主题色', 'Accent color')),
          Panel([
            if (api >= 31) ...[
              row(
                context,
                Icons.wallpaper_rounded,
                tr('跟随系统配色', 'Use system colors'),
                tap: () => d.setDynamicColor(d.env['dynamic'] != true),
                end: UiSwitch(
                  semanticLabel: tr('跟随系统配色', 'Use system colors'),
                  value: d.env['dynamic'] == true,
                  onChanged: d.setDynamicColor,
                ),
              ),
              const Padding(
                padding: EdgeInsets.symmetric(horizontal: 16),
                child: UiDivider(height: 1),
              ),
            ],
            Padding(
              padding: const EdgeInsets.all(14),
              child: LayoutBuilder(
                builder: (ctx, constraints) {
                  final columns = constraints.maxWidth >= 280 ? 4 : 3;
                  const gap = 10.0;
                  final tileWidth =
                      (constraints.maxWidth - gap * (columns - 1)) / columns;
                  return Wrap(
                    spacing: gap,
                    runSpacing: gap,
                    children: [
                      for (final preset in themePresets)
                        SizedBox(
                          width: tileWidth,
                          child: _ColorSwatchTile(
                            seed: Color(preset.argb),
                            name: preset.name,
                            brightness: brightness,
                            variant: schemeVariantFor(d.colorStyle),
                            selected:
                                !d.dynamicColors && d.seedColor == preset.argb,
                            onTap: () => d.setSeedColor(preset.argb),
                          ),
                        ),
                      for (final color in {
                        ...d.customColors,
                        if (isCustomSeed) d.seedColor,
                      })
                        SizedBox(
                          width: tileWidth,
                          child: Semantics(
                            hint: tr('长按编辑或删除', 'Hold to edit or delete'),
                            child: _ColorSwatchTile(
                              seed: Color(color),
                              name:
                                  '#${color.toRadixString(16).substring(2).toUpperCase()}',
                              brightness: brightness,
                              variant: schemeVariantFor(d.colorStyle),
                              selected:
                                  !d.dynamicColors && color == d.seedColor,
                              onTap: () => d.setSeedColor(color),
                              onLongPress: () =>
                                  _openCustomColorDialog(ctx, color),
                            ),
                          ),
                        ),
                      SizedBox(
                        width: tileWidth,
                        child: _AddColorTile(
                          onTap: () => _openCustomColorDialog(ctx),
                        ),
                      ),
                    ],
                  );
                },
              ),
            ),
          ]),
          SectionHeader(tr('色彩风格', 'Color style')),
          for (var i = 0; i < colorStyleMeta.length; i += 2) ...[
            Row(
              children: [
                Expanded(
                  child: _ColorStyleCard(
                    name: colorStyleMeta[i].name,
                    seed: activeSeed,
                    brightness: brightness,
                    variant: schemeVariantFor(colorStyleMeta[i].id),
                    selected: d.colorStyle == colorStyleMeta[i].id,
                    onTap: () => d.setColorStyle(colorStyleMeta[i].id),
                  ),
                ),
                const SizedBox(width: 10),
                Expanded(
                  child: _ColorStyleCard(
                    name: colorStyleMeta[i + 1].name,
                    seed: activeSeed,
                    brightness: brightness,
                    variant: schemeVariantFor(colorStyleMeta[i + 1].id),
                    selected: d.colorStyle == colorStyleMeta[i + 1].id,
                    onTap: () => d.setColorStyle(colorStyleMeta[i + 1].id),
                  ),
                ),
              ],
            ),
            if (i + 2 < colorStyleMeta.length) const SizedBox(height: 10),
          ],
          if (context.uiCapabilities.supportsGlass) ...[
            SectionHeader(
              context.uiCapabilities.supportsGlassQuality
                  ? tr('液态玻璃', 'Liquid glass')
                  : tr('玻璃材质', 'Glass effects'),
            ),
            if (context.uiCapabilities.supportsGlassQuality)
              Panel([
                Padding(
                  padding: const EdgeInsets.all(15),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Text(
                        tr('材质质量', 'Glass quality'),
                        style: context.txt(14.5, weight: FontWeight.w600),
                      ),
                      const SizedBox(height: 12),
                      DraggableSegments<String>(
                        segments: [
                          ('off', tr('关闭', 'Off')),
                          ('standard', tr('标准', 'Standard')),
                          ('ultra', tr('极致', 'Ultra')),
                        ],
                        value: d.liquidGlass,
                        onChanged: d.setLiquidGlass,
                      ),
                    ],
                  ),
                ),
              ])
            else
              Panel([
                row(
                  context,
                  Icons.blur_on_rounded,
                  tr('毛玻璃与半透明材质', 'Frosted glass surfaces'),
                  detail: tr(
                    '用于底栏、悬浮菜单与顶部栏',
                    'Applied to the dock, floating menus and top bars',
                  ),
                  tap: () => d.setLiquidGlass(
                    d.liquidGlass == 'off' ? 'ultra' : 'off',
                  ),
                  end: UiSwitch(
                    semanticLabel: tr('毛玻璃与半透明材质', 'Frosted glass surfaces'),
                    value: d.liquidGlass != 'off',
                    onChanged: (on) => d.setLiquidGlass(on ? 'ultra' : 'off'),
                  ),
                ),
              ]),
          ],
          SectionHeader(tr('界面与字体', 'Interface and fonts')),
          Panel([
            row(
              context,
              Icons.contrast_rounded,
              tr('纯黑模式', 'Pure black'),
              tap: () => d.setPureBlack(!d.pureBlack),
              end: UiSwitch(
                semanticLabel: tr('纯黑模式', 'Pure black'),
                value: d.pureBlack,
                onChanged: d.setPureBlack,
              ),
            ),
            for (final option in [
              if (context.uiCapabilities.supportsFloatingBar)
                (
                  Icons.dock_rounded,
                  tr('悬浮底栏', 'Floating navigation bar'),
                  d.floatingBar,
                  (bool v) => d.setAppearance(floatingBar: v),
                ),
              (
                Icons.format_paint_rounded,
                tr('列表图标底色', 'Tint icon backgrounds'),
                d.filledIcons,
                (bool v) => d.setAppearance(filledIcons: v),
              ),
            ])
              row(
                context,
                option.$1,
                option.$2,
                tap: () => option.$4(!option.$3),
                end: UiSwitch(
                  semanticLabel: option.$2,
                  value: option.$3,
                  onChanged: option.$4,
                ),
              ),
            popupRow(
              context,
              Icons.font_download_outlined,
              tr('系统字体', 'System font'),
              _fontChoice.isEmpty ? tr('系统默认', 'System default') : _fontChoice,
              _fontMenu,
            ),
          ]),
          _TextScaleSection(d: d),
          const SizedBox(height: 12),
          UiButton.textIcon(
            onPressed: d.resetTheme,
            icon: const Icon(Icons.restart_alt_rounded),
            label: Text(tr('恢复默认主题', 'Reset theme')),
          ),
        ],
      );
    },
  );

  String get _fontChoice =>
      d.fontFamily == systemFontFamily ? '' : d.fontFamily;

  // Font choices need a distinct typeface per row. Prism's PopupMenuItem
  // accepts plain strings only, so keep the same anchor and render the samples.
  Widget _fontMenu(BuildContext context) {
    final families = {
      '',
      ...(d.env['fonts'] as List? ?? ['sans-serif', 'serif', 'monospace'])
          .whereType<String>(),
    }..remove(systemFontFamily);
    final current = _fontChoice;
    final sample = context.uiKit.textStyleOf(context, UiTextRole.subheadline);
    TextStyle previewStyle(String name) {
      final font = resolveAppFont(name, adapter: context.uiKit);
      return sample.copyWith(
        fontWeight: context.adjustedWeight(
          sample.fontWeight ?? FontWeight.normal,
        ),
        fontFamily: font.family ?? systemFontFamily,
        fontFamilyFallback:
            font.fallback ??
            context.uiKit.fontFamilyFallback(
              platform: defaultTargetPlatform,
              locales: [Localizations.localeOf(context)],
              fontFamily: font.family,
            ),
      );
    }

    final selected = GlobalKey();
    WidgetsBinding.instance.addPostFrameCallback((_) {
      final item = selected.currentContext;
      if (item != null) Scrollable.ensureVisible(item, alignment: .5);
    });
    void pick(String name) {
      final route = ModalRoute.of(context)!;
      if (!route.isCurrent) return;
      Navigator.pop(context);
      if (name != current) {
        route.completed.then((_) => d.setAppearance(fontFamily: name));
      }
    }

    const radius = 22.0;
    final list = SizedBox(
      width: 264,
      child: ConstrainedBox(
        constraints: const BoxConstraints(maxHeight: 346),
        child: SingleChildScrollView(
          padding: const EdgeInsets.all(8),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              for (final name in families)
                Semantics(
                  key: name == current ? selected : null,
                  checked: name == current,
                  child: UiPressSurface(
                    onPressed: () => pick(name),
                    fill: Colors.transparent,
                    shape: UiShape.md,
                    child: Padding(
                      padding: const EdgeInsets.all(12),
                      child: Row(
                        children: [
                          Expanded(
                            child: Text(
                              name.isEmpty
                                  ? tr('系统默认', 'System default')
                                  : (isEnglish
                                        ? '$name · Earbuds 123'
                                        : '$name · 耳机 123'),
                              style: previewStyle(name),
                            ),
                          ),
                          if (name == current)
                            const Icon(Icons.check_rounded, size: 18),
                        ],
                      ),
                    ),
                  ),
                ),
            ],
          ),
        ),
      ),
    );
    final glass = context.uiKit.isGlassEnabled(context);
    final surface = UiSurface(
      color: glass ? Colors.transparent : null,
      role: glass ? null : UiSurfaceRole.floating,
      clipBehavior: Clip.antiAlias,
      shape: UiShape.all(
        radius,
        side: BorderSide(color: context.hair, width: .7),
      ),
      elevation: glass ? 0 : 5,
      child: list,
    );
    return glass
        ? UiGlassSurface(
            borderRadius: BorderRadius.circular(radius),
            role: UiGlassRole.menu,
            child: surface,
          )
        : surface;
  }

  Future<void> _openCustomColorDialog(
    BuildContext context, [
    int? previous,
  ]) async {
    final picked = await showUiDialog<int>(
      context: context,
      child: _CustomColorDialog(
        initialArgb: previous ?? d.seedColor,
        editing: previous != null,
      ),
    );
    if (picked != null) {
      d.changeSwatch(previous, picked == -1 ? null : picked);
    }
  }
}

class _TextScaleSection extends StatefulWidget {
  const _TextScaleSection({required this.d});

  final Devices d;

  @override
  State<_TextScaleSection> createState() => _TextScaleSectionState();
}

class _TextScaleSectionState extends State<_TextScaleSection> {
  static const _min = .85;
  static const _max = 1.35;
  double? _preview;

  String _percent(double scale) => '${(scale * 100).round()}%';

  @override
  Widget build(BuildContext context) {
    final d = widget.d;
    final custom = d.textScaleEnabled;
    final media = MediaQuery.of(context);
    final scaler = custom
        ? TextScaler.linear(_preview ?? d.textScale)
        : media.textScaler;
    final scale = scaler.scale(16) / 16;
    final percent = _percent(scale);

    return Column(
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        SectionHeader(
          tr('文本缩放', 'Text size'),
          trailing: custom && d.textScale != 1
              ? UiIconButton(
                  tooltip: tr('重置为 100%', 'Reset to 100%'),
                  icon: const Icon(Icons.restart_alt_rounded),
                  onPressed: () => d.setTextScale(scale: 1),
                )
              : null,
        ),
        DraggableSegments<bool>(
          segments: [
            (false, tr('跟随系统', 'Follow system')),
            (true, tr('自定义', 'Custom')),
          ],
          value: custom,
          onChanged: (enable) {
            _preview = null;
            d.setTextScale(enabled: enable);
          },
        ),
        SizedBox(height: context.uiKit.segmentedControlOverhangY),
        Panel([
          Row(
            crossAxisAlignment: CrossAxisAlignment.start,
            spacing: 12,
            children: [
              Expanded(
                child: MediaQuery(
                  data: media.copyWith(textScaler: scaler),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.start,
                    spacing: 4,
                    children: [
                      Text(
                        'Aa',
                        style: context.txt(21, weight: FontWeight.w600),
                      ),
                      Text(
                        tr('耳机与充电盒', 'Earbuds and case'),
                        style: context.txt(15, color: context.faint),
                      ),
                    ],
                  ),
                ),
              ),
              UiTonalChip(
                label: percent,
                color: context.colors.surfaceContainerHighest,
                foregroundColor: context.colors.onSurfaceVariant,
              ),
            ],
          ),
          const SizedBox(height: 8),
          MediaQuery.withNoTextScaling(
            child: Row(
              spacing: 12,
              children: [
                ExcludeSemantics(
                  child: Text(
                    'A',
                    style: context.txt(13, color: context.faint),
                  ),
                ),
                Expanded(
                  child: UiSlider(
                    min: _min,
                    max: _max,
                    divisions: 10,
                    value: scale.clamp(_min, _max),
                    enabled: custom,
                    label: percent,
                    semanticFormatterCallback: custom
                        ? _percent
                        : (_) => percent,
                    onPreview: custom
                        ? (v) => setState(() => _preview = v)
                        : null,
                    onCommit: custom
                        ? (v) {
                            setState(() => _preview = null);
                            if (v != d.textScale) d.setTextScale(scale: v);
                          }
                        : null,
                    onCancel: () => setState(() => _preview = null),
                  ),
                ),
                ExcludeSemantics(
                  child: Text(
                    'A',
                    style: context.txt(22, color: context.faint),
                  ),
                ),
              ],
            ),
          ),
        ], inset: 16),
      ],
    );
  }
}

class _ColorSwatchTile extends StatelessWidget {
  const _ColorSwatchTile({
    required this.seed,
    required this.name,
    required this.brightness,
    required this.variant,
    required this.selected,
    required this.onTap,
    this.onLongPress,
  });

  final Color seed;
  final String name;
  final Brightness brightness;
  final DynamicSchemeVariant variant;
  final bool selected;
  final VoidCallback onTap;
  final VoidCallback? onLongPress;

  @override
  Widget build(BuildContext context) {
    final preview = ColorScheme.fromSeed(
      seedColor: seed,
      brightness: brightness,
      dynamicSchemeVariant: variant,
    );
    final c = context.colors;
    return GestureDetector(
      onLongPress: onLongPress,
      child: UiCard(
        shape: const UiShape.all(16),
        isSelected: selected,
        onPressed: onTap,
        padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 10),
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            SizedBox(
              width: 40,
              height: 40,
              child: Stack(
                alignment: Alignment.center,
                children: [
                  Positioned.fill(
                    child: ClipOval(
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          Expanded(child: ColoredBox(color: preview.primary)),
                          Expanded(
                            child: Row(
                              crossAxisAlignment: CrossAxisAlignment.stretch,
                              children: [
                                Expanded(
                                  child: ColoredBox(
                                    color: preview.primaryContainer,
                                  ),
                                ),
                                Expanded(
                                  child: ColoredBox(color: preview.tertiary),
                                ),
                              ],
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
                  if (selected) const UiSelectionBadge(),
                ],
              ),
            ),
            const SizedBox(height: 6),
            FittedBox(
              fit: BoxFit.scaleDown,
              child: Text(
                name,
                maxLines: 1,
                style: context.txt(
                  11.5,
                  weight: selected ? FontWeight.w700 : FontWeight.w500,
                  color: selected ? c.onSurface : context.faint,
                ),
              ),
            ),
          ],
        ),
      ),
    );
  }
}

class _AddColorTile extends StatelessWidget {
  const _AddColorTile({required this.onTap});

  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) => UiCard(
    shape: const UiShape.all(16),
    onPressed: onTap,
    padding: const EdgeInsets.symmetric(horizontal: 6, vertical: 10),
    child: Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        const SizedBox.square(
          dimension: 40,
          child: Icon(Icons.add_circle_outline_rounded),
        ),
        const SizedBox(height: 6),
        FittedBox(
          fit: BoxFit.scaleDown,
          child: Text(
            tr('自定义色', 'Custom color'),
            maxLines: 1,
            style: context.txt(11.5, color: context.faint),
          ),
        ),
      ],
    ),
  );
}

class _UiStyleCard extends StatelessWidget {
  const _UiStyleCard({
    required this.style,
    required this.selected,
    required this.onTap,
  });

  final UiStyle style;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final icon = switch (style) {
      UiStyle.prism => Icons.auto_awesome_rounded,
      UiStyle.miuix => Icons.rounded_corner_rounded,
    };
    return UiCard(
      key: ValueKey('uiStyle.${style.id}'),
      shape: const UiShape.all(20),
      isSelected: selected,
      onPressed: onTap,
      padding: const EdgeInsets.all(13),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              UiSurface(
                shape: const UiShape.all(10),
                color: c.primary.withValues(alpha: context.dark ? .2 : .12),
                child: Padding(
                  padding: const EdgeInsets.all(6),
                  child: Icon(icon, size: 18, color: c.primary),
                ),
              ),
              const Spacer(),
              if (selected) const UiSelectionBadge(size: 17),
            ],
          ),
          const SizedBox(height: 10),
          Text(
            style.label,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: context.txt(15, weight: FontWeight.w700),
          ),
          const SizedBox(height: 2),
          Text(
            style.subtitle,
            maxLines: 2,
            overflow: TextOverflow.ellipsis,
            style: context.txt(11.5, color: context.faint),
          ),
        ],
      ),
    );
  }
}

class _ColorStyleCard extends StatelessWidget {
  const _ColorStyleCard({
    required this.name,
    required this.seed,
    required this.brightness,
    required this.variant,
    required this.selected,
    required this.onTap,
  });

  final String name;
  final Color seed;
  final Brightness brightness;
  final DynamicSchemeVariant variant;
  final bool selected;
  final VoidCallback onTap;

  @override
  Widget build(BuildContext context) {
    final sample = ColorScheme.fromSeed(
      seedColor: seed,
      brightness: brightness,
      dynamicSchemeVariant: variant,
    );
    return UiCard(
      shape: const UiShape.all(20),
      isSelected: selected,
      onPressed: onTap,
      padding: const EdgeInsets.all(13),
      child: Column(
        crossAxisAlignment: CrossAxisAlignment.start,
        children: [
          Row(
            children: [
              for (final dot in [
                sample.primary,
                sample.primaryContainer,
                sample.tertiary,
              ]) ...[
                Badge(smallSize: 14, backgroundColor: dot),
                const SizedBox(width: 5),
              ],
              const Spacer(),
              if (selected) const UiSelectionBadge(size: 17),
            ],
          ),
          const SizedBox(height: 10),
          Text(
            name,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: context.txt(14.5, weight: FontWeight.w700),
          ),
        ],
      ),
    );
  }
}

class _CustomColorDialog extends StatefulWidget {
  const _CustomColorDialog({required this.initialArgb, required this.editing});
  final bool editing;

  final int initialArgb;

  @override
  State<_CustomColorDialog> createState() => _CustomColorDialogState();
}

class _CustomColorDialogState extends State<_CustomColorDialog> {
  late final TextEditingController _controller;
  int? _parsed;
  late HSVColor hsv = HSVColor.fromColor(Color(widget.initialArgb));
  ({HSVColor hsv, int? argb, TextEditingValue text})? _beforeHue;

  void pick(HSVColor value) => setState(() {
    hsv = value;
    _parsed = hsv.toColor().toARGB32();
    _controller.text = _parsed!.toRadixString(16).substring(2).toUpperCase();
  });

  @override
  void initState() {
    super.initState();
    final hex = (widget.initialArgb & 0x00FFFFFF)
        .toRadixString(16)
        .toUpperCase()
        .padLeft(6, '0');
    _controller = TextEditingController(text: hex);
    _parsed = widget.initialArgb;
  }

  @override
  void dispose() {
    _controller.dispose();
    super.dispose();
  }

  void _onChanged(String raw) {
    final cleaned = raw.trim().replaceFirst('#', '');
    final value = RegExp(r'^[0-9a-fA-F]{6}$').hasMatch(cleaned)
        ? int.tryParse(cleaned, radix: 16)
        : null;
    setState(() {
      _parsed = value == null ? null : (value | 0xFF000000);
      if (_parsed != null) hsv = HSVColor.fromColor(Color(_parsed!));
    });
  }

  @override
  Widget build(BuildContext context) {
    final preview = _parsed == null ? context.faint : Color(_parsed!);
    return UiAlertDialog(
      title: tr('自定义主题色', 'Custom accent'),
      hasFields: true,
      actions: [
        if (widget.editing)
          UiButton.text(
            onPressed: () => Navigator.pop(context, -1),
            child: Text(tr('删除', 'Delete')),
          ),
        UiButton.text(
          onPressed: () => Navigator.pop(context),
          child: Text(tr('取消', 'Cancel')),
        ),
        UiButton.text(
          onPressed: _parsed == null
              ? null
              : () => Navigator.pop(context, _parsed),
          child: Text(tr('应用', 'Apply')),
        ),
      ],
      child: SizedBox(
        width: 280,
        child: Column(
          mainAxisSize: MainAxisSize.min,
          children: [
            ClipRRect(
              borderRadius: BorderRadius.circular(14),
              child: SizedBox(
                height: 148,
                child: LayoutBuilder(
                  builder: (context, box) {
                    void move(Offset p) => pick(
                      hsv
                          .withSaturation((p.dx / box.maxWidth).clamp(0, 1))
                          .withValue((1 - p.dy / box.maxHeight).clamp(0, 1)),
                    );
                    return GestureDetector(
                      onPanDown: (e) => move(e.localPosition),
                      onPanUpdate: (e) => move(e.localPosition),
                      child: DecoratedBox(
                        decoration: BoxDecoration(
                          gradient: LinearGradient(
                            colors: [
                              Colors.white,
                              HSVColor.fromAHSV(1, hsv.hue, 1, 1).toColor(),
                            ],
                          ),
                        ),
                        child: DecoratedBox(
                          decoration: const BoxDecoration(
                            gradient: LinearGradient(
                              begin: Alignment.topCenter,
                              end: Alignment.bottomCenter,
                              colors: [Colors.transparent, Colors.black],
                            ),
                          ),
                          child: Align(
                            alignment: Alignment(
                              hsv.saturation * 2 - 1,
                              1 - hsv.value * 2,
                            ),
                            child: const Icon(
                              Icons.circle_outlined,
                              size: 18,
                              color: Colors.white,
                              shadows: [Shadow(blurRadius: 3)],
                            ),
                          ),
                        ),
                      ),
                    );
                  },
                ),
              ),
            ),
            UiSlider(
              value: hsv.hue,
              max: 360,
              label: tr('色相', 'Hue'),
              activeColor: HSVColor.fromAHSV(1, hsv.hue, 1, 1).toColor(),
              useNativeTrack: true,
              onPreview: (v) {
                _beforeHue ??= (
                  hsv: hsv,
                  argb: _parsed,
                  text: _controller.value,
                );
                pick(hsv.withHue(v));
              },
              onCommit: (v) {
                _beforeHue = null;
                pick(hsv.withHue(v));
              },
              onCancel: () {
                final before = _beforeHue;
                if (before == null) return;
                setState(() {
                  hsv = before.hsv;
                  _parsed = before.argb;
                  _controller.value = before.text;
                  _beforeHue = null;
                });
              },
            ),
            CircleAvatar(radius: 27, backgroundColor: preview),
            const SizedBox(height: 16),
            UiTextField(
              controller: _controller,
              maxLength: 7,
              textCapitalization: TextCapitalization.characters,
              decoration: UiInputDecoration(
                prefixText: '#',
                hintText: '006D61',
                errorText: _parsed == null
                    ? tr(
                        '请输入 6 位十六进制颜色，如 006D61',
                        'Enter six hex digits, e.g. 006D61',
                      )
                    : null,
              ),
              onChanged: _onChanged,
            ),
            if (_parsed != null)
              UiListFooter(
                text: tr('十六进制颜色 (HEX)', 'Hex color (HEX)'),
                last: true,
              ),
          ],
        ),
      ),
    );
  }
}
