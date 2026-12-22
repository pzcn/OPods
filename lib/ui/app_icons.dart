import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../app_icon.dart';
import '../device.dart';
import '../i18n.dart';
import 'shared.dart';

class AppIconSetting extends StatelessWidget {
  const AppIconSetting(this.d, {super.key});

  final Devices d;

  @override
  Widget build(BuildContext context) => row(
    context,
    Icons.apps_rounded,
    tr('应用图标', 'App icon'),
    end: Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        FutureBuilder(
          future: TickerMode.valuesOf(context).enabled ? d.appIcons() : null,
          builder: (context, snapshot) {
            final current = snapshot.data
                ?.where((icon) => icon.id == d.appIcon)
                .firstOrNull;
            if (current == null) return const OPodsMark(size: 26);
            return Semantics(
              label: current.name,
              child: _IconImage(current, size: 28),
            );
          },
        ),
        const SizedBox(width: 6),
        const p.DisclosureIndicator(),
      ],
    ),
    tap: () =>
        Navigator.of(context)
            .push(MaterialPageRoute<void>(builder: (_) => _AppIconsPage(d))),
  );
}

class _AppIconsPage extends StatefulWidget {
  const _AppIconsPage(this.d);

  final Devices d;

  @override
  State<_AppIconsPage> createState() => _AppIconsPageState();
}

class _AppIconsPageState extends State<_AppIconsPage> {
  late Future<List<AppIconVariant>> _icons = widget.d.appIcons();
  bool _applying = false;

  Future<void> _select(String id) async {
    if (_applying || id == widget.d.appIcon) return;
    _applying = true;
    final applied = await widget.d.setAppIcon(id);
    _applying = false;
    if (!mounted || ModalRoute.isCurrentOf(context) != true) return;
    if (!applied) {
      ScaffoldMessenger.of(context)
        ..hideCurrentSnackBar()
        ..showSnackBar(
          SnackBar(
            content: Text(
              tr('切换图标失败，请重试', 'Could not change the icon. Try again.'),
            ),
          ),
        );
    }
  }

  @override
  Widget build(BuildContext context) => FutureBuilder(
    future: _icons,
    builder: (context, snapshot) {
      final icons = snapshot.data ?? const <AppIconVariant>[];
      final groups = <String, List<AppIconVariant>>{};
      for (final icon in icons) {
        (groups[icon.group] ??= []).add(icon);
      }
      return ListenableBuilder(
        listenable: widget.d,
        builder: (context, _) => SettingsScaffold(
          title: tr('应用图标', 'App icon'),
          extendBodyBehindAppBar: false,
          actions: [
            if (widget.d.appIcon != 'default')
              p.IconButton(
                tooltip: tr('恢复默认图标', 'Restore default icon'),
                onPressed: () => _select('default'),
                icon: const Icon(Icons.restart_alt_rounded),
              ),
          ],
          children: [
            if (snapshot.connectionState == ConnectionState.waiting)
              const p.LinearProgressIndicator()
            else if (groups.isEmpty)
              Panel([
                Text(tr('无法加载应用图标', 'Could not load app icons')),
                p.TextButton(
                  onPressed: () => setState(() {
                    _icons = widget.d.appIcons(reload: true);
                  }),
                  child: Text(tr('重试', 'Retry')),
                ),
              ], inset: 16)
            else ...[
              for (final group in groups.entries) ...[
                SectionHeader(switch (group.key) {
                  'classic' => tr('经典', 'Classic'),
                  'color' => tr('纯色', 'Solid colors'),
                  'gradient' => tr('渐变', 'Gradients'),
                  _ => tr('更多', 'More'),
                }, top: group.key == groups.keys.first ? 0 : 14),
                Panel([
                  _IconGrid(
                    icons: group.value,
                    selected: widget.d.appIcon,
                    onSelect: _select,
                  ),
                ], inset: 10),
              ],
              hint(
                context,
                tr(
                  '桌面可能需要几秒钟才会显示新图标。',
                  'It may take a few seconds for the new icon to appear on your home screen.',
                ),
              ),
            ],
          ],
        ),
      );
    },
  );
}

class _IconGrid extends StatelessWidget {
  const _IconGrid({
    required this.icons,
    required this.selected,
    required this.onSelect,
  });

  final List<AppIconVariant> icons;
  final String selected;
  final ValueChanged<String> onSelect;

  @override
  Widget build(BuildContext context) => LayoutBuilder(
    builder: (context, constraints) {
      final scale = MediaQuery.textScalerOf(context).scale(13) / 13;
      const gap = 4.0;
      final columns = ((constraints.maxWidth + gap) / (72 * scale))
          .floor()
          .clamp(2, 4);
      final width = (constraints.maxWidth - gap * (columns - 1)) / columns;
      final size = math.min(64.0, width - 16);
      return Wrap(
        spacing: gap,
        runSpacing: gap,
        children: [
          for (final icon in icons)
            SizedBox(
              key: ValueKey('app-icon-${icon.id}'),
              width: width,
              child: p.PressSurface(
                fill: Colors.transparent,
                shape: p.AppShape.all(16),
                selected: icon.id == selected,
                onPressed: () => onSelect(icon.id),
                padding: const EdgeInsets.symmetric(vertical: 8),
                child: Column(
                  mainAxisSize: MainAxisSize.min,
                  children: [
                    Stack(
                      clipBehavior: Clip.none,
                      children: [
                        _IconImage(icon, size: size),
                        if (icon.id == selected)
                          Positioned(
                            bottom: -3,
                            right: -3,
                            child: DecoratedBox(
                              decoration: BoxDecoration(
                                shape: BoxShape.circle,
                                color: context.card,
                              ),
                              child: const Padding(
                                padding: EdgeInsets.all(2),
                                child: p.SelectionBadge(size: 18),
                              ),
                            ),
                          ),
                      ],
                    ),
                    const SizedBox(height: 7),
                    Text(
                      icon.name,
                      textAlign: TextAlign.center,
                      style: context.txt(
                        13,
                        color: icon.id == selected
                            ? context.colors.primary
                            : context.colors.onSurface,
                        weight: icon.id == selected
                            ? FontWeight.w700
                            : FontWeight.w500,
                      ),
                    ),
                  ],
                ),
              ),
            ),
        ],
      );
    },
  );
}

class _IconImage extends StatelessWidget {
  const _IconImage(this.variant, {required this.size});
  final AppIconVariant variant;
  final double size;

  @override
  Widget build(BuildContext context) => p.Surface(
    shape: p.AppShape.all(size * .24)
        .copyWith(side: BorderSide(color: context.hair, width: .7)),
    clipBehavior: Clip.antiAlias,
    child: Image.memory(
      variant.preview,
      width: size,
      height: size,
      excludeFromSemantics: true,
      errorBuilder: (_, _, _) => OPodsMark(size: size),
    ),
  );
}
