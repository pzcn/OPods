import 'package:flutter/foundation.dart' show defaultTargetPlatform;
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import '../artwork.dart';
import '../device.dart';
import 'shared.dart';

// Both UI libraries otherwise request Roboto by name on Android. Use the
// platform's default family alias for both rendering and the font picker.
String get systemFontFamily => defaultTargetPlatform == TargetPlatform.android
    ? 'sans-serif'
    : p.systemFontOf(defaultTargetPlatform).family;

({String? family, List<String>? fallback}) resolveAppFont(String choice) {
  if (defaultTargetPlatform != TargetPlatform.android) {
    return (family: choice.isEmpty ? null : choice, fallback: null);
  }
  final system = systemFontFamily;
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

p.ColorStyle prismColorStyleFor(String style) => switch (style) {
  'tinted' => p.ColorStyle.tinted,
  'soft' => p.ColorStyle.soft,
  'monochrome' => p.ColorStyle.monochrome,
  _ => p.ColorStyle.vivid,
};

p.LiquidGlassQuality? liquidGlassQualityFor(String mode) => switch (mode) {
  'off' => null,
  'standard' => p.LiquidGlassQuality.standard,
  _ => p.LiquidGlassQuality.ultra,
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
          p.IconButton(
            tooltip: tr('恢复默认主题', 'Reset theme'),
            onPressed: d.resetTheme,
            icon: const Icon(Icons.restart_alt_rounded),
          ),
        ],
        children: [
          _ThemePreviewCard(d: d),
          SectionHeader(tr('主题模式', 'Appearance')),
          DraggableSegments<String>(
            segments: [
              ('system', tr('跟随系统', 'Follow system')),
              ('light', tr('浅色', 'Light')),
              ('dark', tr('深色', 'Dark')),
            ],
            value: d.theme,
            onChanged: d.setTheme,
          ),
          SectionHeader(tr('主题色', 'Accent color')),
          Panel([
            if (api >= 31) ...[
              row(
                context,
                Icons.wallpaper_rounded,
                tr('跟随系统配色', 'Use system colors'),
                tap: () => d.setDynamicColor(d.env['dynamic'] != true),
                end: p.Switch(
                  semanticLabel: tr('跟随系统配色', 'Use system colors'),
                  value: d.env['dynamic'] == true,
                  onChanged: d.setDynamicColor,
                ),
              ),
              const Padding(
                padding: EdgeInsets.symmetric(horizontal: 16),
                child: p.Divider(height: 1),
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
          SectionHeader(tr('液态玻璃', 'Liquid glass')),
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
          ]),
          SectionHeader(tr('首页雾效', 'Dashboard mist')),
          Panel([
            Padding(
              padding: const EdgeInsets.fromLTRB(15, 15, 15, 6),
              child: DraggableSegments<int>(
                segments: [
                  (0, tr('漫雾', 'Drift')),
                  (1, tr('潮汐', 'Tide')),
                  (2, tr('旋流', 'Swirl')),
                ],
                value: d.mistStyle,
                onChanged: d.setMistStyle,
              ),
            ),
            row(
              context,
              Icons.graphic_eq_rounded,
              tr('音乐律动', 'Music sync'),
              detail: tr(
                '雾气随本机音乐起伏。需录音权限，仅分析播放频谱。',
                'Sync with music on this phone. Microphone permission is needed to analyze playback.',
              ),
              tap: () => _musicSync(context, !d.musicReactive),
              end: p.Switch(
                semanticLabel: tr('音乐律动', 'Music sync'),
                value: d.musicReactive,
                onChanged: (value) => _musicSync(context, value),
              ),
            ),
          ]),
          SectionHeader(tr('界面与字体', 'Interface and fonts')),
          Panel([
            row(
              context,
              Icons.contrast_rounded,
              tr('纯黑模式', 'Pure black'),
              tap: () => d.setPureBlack(!d.pureBlack),
              end: p.Switch(
                semanticLabel: tr('纯黑模式', 'Pure black'),
                value: d.pureBlack,
                onChanged: d.setPureBlack,
              ),
            ),
            for (final option in [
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
                end: p.Switch(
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
              wideMenu: true,
            ),
          ]),
          _TextScaleSection(d: d),
          const SizedBox(height: 12),
          p.TextButton.icon(
            onPressed: d.resetTheme,
            icon: const Icon(Icons.restart_alt_rounded),
            label: Text(tr('恢复默认主题', 'Reset theme')),
          ),
        ],
      );
    },
  );

  Future<void> _musicSync(BuildContext context, bool enabled) async {
    if (await d.setMusicReactive(enabled) || !context.mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(
          tr('允许录音权限后可开启音乐律动', 'Allow microphone access to use Music sync'),
        ),
        action: SnackBarAction(
          label: tr('应用设置', 'App settings'),
          onPressed: () => d.settings('app'),
        ),
      ),
    );
  }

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
    final sample = p.AppTextStyle.subheadline.of(context);
    TextStyle previewStyle(String name) {
      final font = resolveAppFont(name);
      return sample.copyWith(
        fontWeight: context.adjustedWeight(
          sample.fontWeight ?? FontWeight.normal,
        ),
        fontFamily: font.family ?? systemFontFamily,
        fontFamilyFallback:
            font.fallback ??
            p.appFontFamilyFallback(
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

    final scheme = p.ColorScheme.of(context);
    const radius = p.AppCorner.md + 8;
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
                  child: p.PressSurface(
                    onPressed: () => pick(name),
                    fill: Colors.transparent,
                    shape: p.AppShape.all(p.AppCorner.md),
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
    final glass = p.LiquidGlassScope.of(context);
    final surface = p.Surface(
      color: glass
          ? Colors.transparent
          : p.SurfaceLevel.floatingOf(scheme).colorOf(scheme),
      clipBehavior: Clip.antiAlias,
      shape: p.AppShape.all(radius)
          .copyWith(side: BorderSide(color: context.hair, width: .7)),
      elevation: glass ? 0 : 5,
      child: list,
    );
    return glass
        ? p.LiquidGlass(
            borderRadius: BorderRadius.circular(radius),
            style: p.LiquidGlassStyle.menu(scheme),
            shadows: p.menuShadows(scheme),
            child: surface,
          )
        : surface;
  }

  Future<void> _openCustomColorDialog(
    BuildContext context, [
    int? previous,
  ]) async {
    final picked = await p.showFloatingDialog<int>(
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
  bool _cancelled = false;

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
              ? p.IconButton(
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
        const SizedBox(height: p.segmentedControlOverhangY),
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
              p.TonalChip(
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
                  child: Listener(
                    onPointerCancel: (_) => _cancelled = true,
                    child: Slider(
                      min: _min,
                      max: _max,
                      divisions: 10,
                      value: scale.clamp(_min, _max),
                      label: percent,
                      semanticFormatterCallback: custom
                          ? _percent
                          : (_) => percent,
                      onChangeStart: (_) => _cancelled = false,
                      onChanged: custom
                          ? (v) => setState(() => _preview = v)
                          : null,
                      onChangeEnd: custom
                          ? (v) {
                              setState(() => _preview = null);
                              if (!_cancelled && v != d.textScale) {
                                d.setTextScale(scale: v);
                              }
                            }
                          : null,
                    ),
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

class _ThemePreviewCard extends StatefulWidget {
  const _ThemePreviewCard({required this.d});

  final Devices d;

  @override
  State<_ThemePreviewCard> createState() => _ThemePreviewCardState();
}

class _ThemePreviewCardState extends State<_ThemePreviewCard> {
  int _mode = 1;
  bool _enabled = true;

  @override
  Widget build(BuildContext context) {
    final d = widget.d;
    final c = context.colors;
    final glass = p.LiquidGlassScope.of(context);
    final prismScheme = p.ColorScheme.of(context);
    final filled = AppearanceScope.filledOf(context);
    final model = d.hasCurrentDevice ? d.displayModel : 'OPPO Enco X3';
    final glassText = glass
        ? (d.liquidGlass == 'standard'
              ? tr('标准玻璃', 'Standard glass')
              : tr('极致玻璃', 'Ultra glass'))
        : tr('实色表面', 'Solid surfaces');

    Widget batteryChip(String label, String percent) => p.TonalChip(
      label: '$label $percent',
      color: c.surfaceContainerHighest,
      foregroundColor: c.onSurfaceVariant,
    );

    final glassChipBody = Padding(
      padding: const EdgeInsets.symmetric(horizontal: 9, vertical: 4),
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          Icon(
            glass ? Icons.blur_on_rounded : Icons.layers_outlined,
            size: 13,
            color: c.onSurface,
          ),
          const SizedBox(width: 4),
          Text(glassText, style: context.txt(11, weight: FontWeight.w700)),
        ],
      ),
    );

    return Panel([
      Row(
        children: [
          Expanded(
            child: Text(
              tr('外观效果预览', 'Preview'),
              maxLines: 1,
              overflow: TextOverflow.ellipsis,
              style: context.txt(14, weight: FontWeight.w700),
            ),
          ),
          const SizedBox(width: 8),
          if (glass)
            p.LiquidGlass(
              style: p.LiquidGlassStyle.regular(prismScheme),
              shadows: p.dockShadows(prismScheme),
              child: glassChipBody,
            )
          else
            p.Surface(
              color: c.surfaceContainerHighest.withValues(
                alpha: context.dark ? 0.5 : 0.75,
              ),
              shape: p.AppShape.full.copyWith(
                side: BorderSide(color: context.hair, width: 0.6),
              ),
              child: glassChipBody,
            ),
        ],
      ),
      const SizedBox(height: 10),
      p.Surface(
        color: Theme.of(context).scaffoldBackgroundColor,
        shape: p.AppShape.all(18)
            .copyWith(side: BorderSide(color: context.hair, width: 0.7)),
        child: Padding(
          padding: const EdgeInsets.all(10),
          child: Column(
            crossAxisAlignment: CrossAxisAlignment.stretch,
            children: [
              p.Surface(
                color: context.card,
                shape: p.AppShape.all(
                  16,
                ).copyWith(side: BorderSide(color: context.hair, width: 0.7)),
                clipBehavior: Clip.antiAlias,
                child: Stack(
                  children: [
                    Positioned.fill(
                      child: AmbientGlow(
                        online: true,
                        hasDevice: true,
                        playing: false,
                        ancMode: switch (_mode) {
                          0 => 2,
                          2 => 7,
                          _ => 4,
                        },
                        primary: c.primary,
                        tertiary: c.tertiary,
                        dark: context.dark,
                      ),
                    ),
                    Padding(
                      padding: const EdgeInsets.fromLTRB(12, 11, 12, 11),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          Row(
                            children: [
                              if (filled)
                                SizedBox.square(
                                  dimension: 32,
                                  child: p.Surface(
                                    color: c.primary.withValues(alpha: 0.13),
                                    shape: p.AppShape.all(10),
                                    child: Icon(
                                      Icons.earbuds_outlined,
                                      size: 18,
                                      color: c.primary,
                                    ),
                                  ),
                                )
                              else
                                SizedBox.square(
                                  dimension: 32,
                                  child: Icon(
                                    Icons.earbuds_outlined,
                                    size: 20,
                                    color: c.primary,
                                  ),
                                ),
                              const SizedBox(width: 9),
                              Expanded(
                                child: Text(
                                  model,
                                  maxLines: 1,
                                  overflow: TextOverflow.ellipsis,
                                  style: context.txt(
                                    14.5,
                                    weight: FontWeight.w700,
                                  ),
                                ),
                              ),
                              const SizedBox(width: 8),
                              p.TonalChip(
                                label: tr('已连接', 'Connected'),
                                color: c.primary.withValues(
                                  alpha: context.dark ? .22 : .12,
                                ),
                                foregroundColor: c.primary,
                              ),
                            ],
                          ),
                          const SizedBox(height: 10),
                          Row(
                            children: [
                              Expanded(
                                child: Wrap(
                                  spacing: 5,
                                  runSpacing: 4,
                                  children: [
                                    batteryChip(tr('左', 'L'), '92%'),
                                    batteryChip(tr('盒', 'Case'), '75%'),
                                    batteryChip(tr('右', 'R'), '92%'),
                                  ],
                                ),
                              ),
                              const SizedBox(width: 6),
                              p.Switch(
                                value: _enabled,
                                onChanged: (v) => setState(() => _enabled = v),
                              ),
                            ],
                          ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
              const SizedBox(height: 10),
              DraggableSegments<int>(
                segments: [
                  (0, tr('通透', 'Transparency')),
                  (1, tr('降噪', 'ANC')),
                  (2, tr('智能', 'Smart')),
                ],
                value: _mode,
                onChanged: (v) => setState(() => _mode = v),
              ),
            ],
          ),
        ),
      ),
    ], inset: 14);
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
      child: p.Card(
        radius: 16,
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
                  if (selected) const p.SelectionBadge(),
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
  Widget build(BuildContext context) => p.Card(
    radius: 16,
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
    return p.Card(
      radius: 20,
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
              if (selected) const p.SelectionBadge(size: 17),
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
    return p.AlertDialog(
      title: tr('自定义主题色', 'Custom accent'),
      hasFields: true,
      actions: [
        if (widget.editing)
          p.TextButton(
            onPressed: () => Navigator.pop(context, -1),
            child: Text(tr('删除', 'Delete')),
          ),
        p.TextButton(
          onPressed: () => Navigator.pop(context),
          child: Text(tr('取消', 'Cancel')),
        ),
        p.TextButton(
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
            p.Theme(
              data: p.Theme.of(context).copyWith(
                colorScheme: p.ColorScheme.of(context).copyWith(
                  primary: HSVColor.fromAHSV(1, hsv.hue, 1, 1).toColor(),
                ),
              ),
              child: p.Slider(
                value: hsv.hue,
                max: 360,
                label: tr('色相', 'Hue'),
                onChanged: (v) => pick(hsv.withHue(v)),
              ),
            ),
            CircleAvatar(radius: 27, backgroundColor: preview),
            const SizedBox(height: 16),
            p.TextField(
              controller: _controller,
              maxLength: 7,
              textCapitalization: TextCapitalization.characters,
              decoration: p.InputDecoration(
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
              p.ListFooter(
                text: tr('十六进制颜色 (HEX)', 'Hex color (HEX)'),
                last: true,
              ),
          ],
        ),
      ),
    );
  }
}
