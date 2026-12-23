import 'dart:async';

import 'package:flutter/foundation.dart' show listEquals;
import 'package:flutter/gestures.dart';
import 'package:flutter/rendering.dart';
import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../app_info.dart';
import '../artwork.dart';
import '../device.dart';
import '../i18n.dart';
import 'device_controls.dart';
import 'device_lobby.dart';
import 'model_preview.dart';
import 'posture.dart';
import 'shared.dart';
import 'task_window.dart';

class DashboardCardSpec {
  const DashboardCardSpec(
    this.id,
    this._titles,
    this.icon, {
    this.wide = false,
  });

  final String id;
  final (String, String) _titles;
  String get title => tr(_titles.$1, _titles.$2);
  final IconData icon;
  final bool wide;
}

const dashboardCatalog = <DashboardCardSpec>[
  DashboardCardSpec(
    'anc',
    ('降噪控制', 'Noise control'),
    Icons.graphic_eq_rounded,
    wide: true,
  ),
  DashboardCardSpec('wear', (
    '佩戴检测',
    'In-ear detection',
  ), Icons.hearing_rounded),
  DashboardCardSpec('game', (
    '低延迟模式',
    'Low latency',
  ), Icons.sports_esports_outlined),
  DashboardCardSpec(
    'dual',
    ('多设备连接', 'Multipoint'),
    Icons.devices_rounded,
    wide: true,
  ),
  DashboardCardSpec('codec', (
    '编码与固件',
    'Codec & firmware',
  ), Icons.audiotrack_outlined),
  DashboardCardSpec('sound', ('音效', 'Sound'), Icons.equalizer_rounded),
  DashboardCardSpec('hires', ('高清音频', 'HD audio'), Icons.hd_outlined),
  DashboardCardSpec('wind', ('抗风噪', 'Wind reduction'), Icons.air_rounded),
  DashboardCardSpec('lost', (
    '掉落检测',
    'Drop detection',
  ), Icons.location_searching_rounded),
  DashboardCardSpec('spatial', (
    '空间音频',
    'Spatial audio',
  ), Icons.spatial_audio_rounded),
  DashboardCardSpec('finder', (
    '查找耳机',
    'Find earbuds',
  ), Icons.notifications_active_outlined),
  DashboardCardSpec('fit', (
    '贴合度检测',
    'Fit test',
  ), Icons.check_circle_outline_rounded),
  DashboardCardSpec('posture', (
    '颈椎健康',
    'Cervical health',
  ), Icons.accessibility_new_rounded),
  DashboardCardSpec('gestures', (
    '耳机手势',
    'Earbud gestures',
  ), Icons.touch_app_outlined),
];

final Map<String, DashboardCardSpec> _catalogById = {
  for (final spec in dashboardCatalog) spec.id: spec,
};

// Keep hidden cards in their saved positions when a device reports only a
// partial snapshot. Legacy `device` and `battery` cards are omitted because
// the borderless showcase lives directly at the top of the dashboard.
List<String> _layoutIds(Devices d) => {
  for (final id in d.dashboard)
    if (id == 'peers') 'dual' else if (_catalogById.containsKey(id)) id,
}.toList();

List<String> configuredDashboardIds(Devices d) {
  final ids = _layoutIds(d);
  if (d.hasCurrentDevice && !d.hasDashboardCapabilities) {
    // Preserve the dimmed layout on a cold start until the first sync.
    return ids.where((id) => !(id == 'anc' && d.displayClip)).toList();
  }
  return ids.where(d.supportedDashboardCards.contains).toList();
}

List<DashboardCardSpec> unaddedDashboardSpecs(Devices d) {
  final available = d.supportedDashboardCards.difference(_layoutIds(d).toSet());
  return dashboardCatalog.where((spec) => available.contains(spec.id)).toList();
}

void openAddDashboardCardSheet(BuildContext context, Devices d) {
  final deviceId = d.currentDeviceId;
  sheet(context, d, tr('添加仪表盘卡片', 'Add dashboard card'), (ctx) {
    if (deviceId != d.currentDeviceId) {
      return [hint(ctx, tr('设备已切换', 'Device changed'))];
    }
    final available = unaddedDashboardSpecs(d);
    if (available.isEmpty) return [hint(ctx, tr('已全部添加', 'All cards added'))];

    Widget item(DashboardCardSpec spec) {
      void add() {
        if (deviceId != d.currentDeviceId ||
            !unaddedDashboardSpecs(d).contains(spec)) {
          return;
        }
        d.saveDashboard([..._layoutIds(d), spec.id]);
      }

      return row(
        ctx,
        spec.icon,
        spec.title,
        tap: add,
        end: p.TextButton(onPressed: add, child: Text(tr('添加', 'Add'))),
      );
    }

    return [for (final spec in available) item(spec)];
  });
}

class DashboardPage extends StatefulWidget {
  const DashboardPage({
    super.key,
    required this.d,
    required this.editing,
    required this.onEditingChanged,
    required this.onDraggingChanged,
    required this.onOpenControl,
  });

  final Devices d;
  final bool editing;
  final ValueChanged<bool> onEditingChanged;
  final ValueChanged<bool> onDraggingChanged;
  final VoidCallback onOpenControl;

  @override
  State<DashboardPage> createState() => _DashboardPageState();
}

class _DashboardPageState extends State<DashboardPage> {
  final HeroModelController _modelController = HeroModelController();
  int _renderSize = 768;

  Devices get d => widget.d;

  @override
  void initState() {
    super.initState();
    d.addListener(_onDeviceChanged);
  }

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final size = MediaQuery.sizeOf(context);
    final dpr = MediaQuery.devicePixelRatioOf(context);
    // Allocate once at inspection size. Growing the view must not reopen
    // Filament's single surface in the middle of the transition.
    _renderSize = (size.shortestSide * .88 * dpr).round().clamp(480, 1080);
    _syncModel();
  }

  @override
  void didUpdateWidget(DashboardPage oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.d != widget.d) {
      oldWidget.d.removeListener(_onDeviceChanged);
      widget.d.addListener(_onDeviceChanged);
      scheduleMicrotask(_syncModel);
    }
  }

  @override
  void dispose() {
    d.removeListener(_onDeviceChanged);
    _modelController.dispose();
    super.dispose();
  }

  void _onDeviceChanged() {
    _syncModel();
  }

  void _syncModel() {
    if (!mounted) return;
    _modelController.sync(
      product: d.hasCurrentDevice ? d.displayProduct : null,
      color: d.hasCurrentDevice ? d.displayColor : null,
      auto: d.artworkAuto,
      revision: d.modelRevision,
      renderSize: _renderSize,
    );
  }

  void _removeCard(String id) {
    final next = _layoutIds(d)..remove(id);
    d.saveDashboard(next);
  }

  void _moveCard(String fromId, String toId) {
    final next = configuredDashboardIds(d);
    final from = next.indexOf(fromId);
    final to = next.indexOf(toId);
    if (from < 0 || to < 0 || from == to) return;
    final item = next.removeAt(from);
    next.insert(to, item);
    final visible = next.toSet();
    var position = 0;
    d.saveDashboard([
      for (final id in _layoutIds(d))
        if (visible.contains(id)) next[position++] else id,
    ]);
  }

  List<List<String>> _packRows(List<String> ids, {required bool twoCol}) {
    final rows = <List<String>>[];
    var i = 0;
    while (i < ids.length) {
      final spec = _catalogById[ids[i]]!;
      if (!twoCol || spec.wide) {
        rows.add([ids[i]]);
        i++;
      } else if (i + 1 < ids.length && !_catalogById[ids[i + 1]]!.wide) {
        rows.add([ids[i], ids[i + 1]]);
        i += 2;
      } else {
        rows.add([ids[i]]);
        i++;
      }
    }
    return rows;
  }

  @override
  Widget build(BuildContext context) {
    final visible = configuredDashboardIds(d);
    final phaseError = phaseErrors.labelFor(d.phase);
    final hasDevice = d.hasCurrentDevice;
    final online = d.isCurrentDeviceOnline;
    final editing = widget.editing;
    final topInset = MediaQuery.paddingOf(context).top;
    final dockInset = d.floatingBar ? p.NavigationDock.insetOf(context) : 0.0;

    return SafeArea(
      top: false,
      bottom: false,
      child: LayoutBuilder(
        builder: (context, viewport) {
          final contentWidth = viewport.maxWidth.clamp(0.0, 600.0);
          final twoCol = contentWidth >= 300;
          final rows = _packRows(visible, twoCol: twoCol);

          Widget constrained(Widget child) => Center(
            child: ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 600),
              child: Padding(
                padding: const EdgeInsets.symmetric(horizontal: 16),
                child: child,
              ),
            ),
          );

          return RefreshIndicator(
            edgeOffset: topInset,
            notificationPredicate: (n) => !editing && n.depth == 0,
            onRefresh: d.refreshCurrentDevice,
            child: ListView(
              physics: const AlwaysScrollableScrollPhysics(),
              padding: EdgeInsets.only(bottom: dockInset + (editing ? 84 : 24)),
              children: [
                _HeroTopSection(
                  d: d,
                  modelController: _modelController,
                  editing: editing,
                  topInset: topInset,
                  onEditToggle: () => widget.onEditingChanged(!editing),
                  onReset: d.resetDashboard,
                ),
                if (!editing && !hasDevice)
                  constrained(
                    _EmptyDeviceStage(
                      d: d,
                      availableHeight:
                          (viewport.maxHeight - topInset - dockInset - 140)
                              .clamp(220.0, 520.0),
                    ),
                  )
                else ...[
                  if (editing) const SizedBox(height: 10),
                  if (!editing && online && d.device['findPhone'] == true) ...[
                    constrained(
                      p.FilledButton.icon(
                        onPressed: () => d.request('silence'),
                        icon: const Icon(Icons.notifications_off_outlined),
                        label: Text(tr('停止手机响铃', 'Stop phone ringing')),
                      ),
                    ),
                    const SizedBox(height: 12),
                  ],
                  if (!editing && (d.issue != null || phaseError != null)) ...[
                    constrained(
                      noticeBanner(
                        context,
                        d.issue ?? phaseError!,
                        error: phaseError != null,
                      ),
                    ),
                    const SizedBox(height: 12),
                  ],
                  if (!editing && online && d.device['verified'] != true) ...[
                    constrained(
                      noticeBanner(
                        context,
                        tr(
                          '型号未匹配，仅显示已读到的状态。',
                          'Unknown model. Only reported settings are shown.',
                        ),
                      ),
                    ),
                    const SizedBox(height: 12),
                  ],
                  if (rows.isEmpty) ...[
                    if (editing)
                      constrained(
                        Panel([
                          Text(
                            tr('仪表盘暂无卡片', 'No cards on the dashboard'),
                            style: context.txt(16, weight: FontWeight.w700),
                          ),
                        ], inset: 18),
                      )
                    else if (unaddedDashboardSpecs(d).isNotEmpty)
                      constrained(
                        Padding(
                          padding: const EdgeInsets.only(top: 12),
                          child: Center(
                            child: Wrap(
                              spacing: 8,
                              runSpacing: 6,
                              alignment: WrapAlignment.center,
                              children: [
                                p.TextButton.icon(
                                  onPressed: () {
                                    widget.onEditingChanged(true);
                                    openAddDashboardCardSheet(context, d);
                                  },
                                  icon: const Icon(Icons.add_rounded, size: 17),
                                  label: Text(tr('添加卡片', 'Add card')),
                                ),
                                p.TextButton(
                                  onPressed: d.resetDashboard,
                                  child: Text(tr('恢复默认', 'Reset to defaults')),
                                ),
                              ],
                            ),
                          ),
                        ),
                      ),
                  ] else if (editing)
                    constrained(
                      _EditableGrid(
                        key: ValueKey(d.currentDeviceId),
                        ids: visible,
                        rowsFor: (ids) => _packRows(ids, twoCol: twoCol),
                        card: (spec) => _buildGridItem(context, spec),
                        onMove: _moveCard,
                        onRemove: _removeCard,
                        onDraggingChanged: widget.onDraggingChanged,
                      ),
                    )
                  else
                    for (var r = 0; r < rows.length; r++) ...[
                      constrained(_buildRow(context, rows[r])),
                      if (r + 1 < rows.length) const SizedBox(height: 10),
                    ],
                  if (!editing && online) ...[
                    if (!d.mock && d.env['notices'] != true) ...[
                      const SizedBox(height: 12),
                      constrained(
                        p.TextButton(
                          onPressed: () => d.settings('notices'),
                          child: Text(
                            tr(
                              '允许系统通知以显示电量',
                              'Allow notifications to show battery levels',
                            ),
                          ),
                        ),
                      ),
                    ],
                  ],
                ],
              ],
            ),
          );
        },
      ),
    );
  }

  Widget _buildRow(BuildContext context, List<String> rowIds) {
    if (rowIds.length == 1) {
      return _buildGridItem(
        context,
        _catalogById[rowIds[0]]!,
        popupPlacement: p.PopupPlacement.overAnchorStart,
      );
    }
    return IntrinsicHeight(
      child: Row(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          Expanded(
            child: _buildGridItem(
              context,
              _catalogById[rowIds[0]]!,
              popupPlacement: p.PopupPlacement.overAnchorStart,
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: _buildGridItem(
              context,
              _catalogById[rowIds[1]]!,
              popupPlacement: p.PopupPlacement.overAnchorEnd,
            ),
          ),
        ],
      ),
    );
  }

  Widget _buildGridItem(
    BuildContext context,
    DashboardCardSpec spec, {
    p.PopupPlacement popupPlacement = p.PopupPlacement.overAnchorStart,
  }) {
    final offlineCard = d.hasCurrentDevice && !d.isCurrentDeviceOnline;
    final raw = _buildCardContent(
      context,
      spec,
      offline: offlineCard,
      popupPlacement: popupPlacement,
    );
    final content = offlineCard
        ? Opacity(opacity: 0.56, child: AbsorbPointer(child: raw))
        : raw;
    if (!widget.editing) {
      return KeyedSubtree(key: ValueKey('card.${spec.id}'), child: content);
    }
    return AbsorbPointer(child: content);
  }

  Widget _buildCardContent(
    BuildContext context,
    DashboardCardSpec spec, {
    required bool offline,
    required p.PopupPlacement popupPlacement,
  }) {
    return switch (spec.id) {
      'anc' => Panel([
        NoiseControlBody(d, offlinePlaceholder: offline, compactHeading: true),
      ], inset: 16),
      'wear' => _SwitchTileCard(d: d, controlKey: 'wear', offline: offline),
      'game' => _SwitchTileCard(
        d: d,
        controlKey: gameControlKey(d) ?? 'game',
        offline: offline,
      ),
      'dual' => MultipointCard(d: d, offline: offline),
      'codec' => _CodecCard(d: d, offline: offline),
      'sound' => _SoundQuickCard(
        d: d,
        offline: offline,
        popupPlacement: popupPlacement,
      ),
      'hires' => _SwitchTileCard(d: d, controlKey: 'hires', offline: offline),
      'wind' => _SwitchTileCard(d: d, controlKey: 'wind', offline: offline),
      'lost' => _SwitchTileCard(d: d, controlKey: 'lost', offline: offline),
      'spatial' => _SpatialCard(
        d: d,
        offline: offline,
        popupPlacement: popupPlacement,
      ),
      'finder' => _FinderCard(d: d, offline: offline),
      'fit' => _FitCard(d: d, offline: offline),
      'posture' => _PostureCard(d: d, offline: offline),
      'gestures' => _GesturesCard(d: d, offline: offline),
      _ => const SizedBox.shrink(),
    };
  }
}

class _HeroTopSection extends StatelessWidget {
  const _HeroTopSection({
    required this.d,
    required this.modelController,
    required this.editing,
    required this.topInset,
    required this.onEditToggle,
    required this.onReset,
  });

  final Devices d;
  final HeroModelController modelController;
  final bool editing;
  final double topInset;
  final VoidCallback onEditToggle;
  final VoidCallback onReset;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final scaffoldBg = Theme.of(context).scaffoldBackgroundColor;
    final hasDevice = d.hasCurrentDevice;
    final online = d.isCurrentDeviceOnline;
    final working = d.isCurrentDeviceWorking;
    final playing = d.localPlaying && d.playbackEffect != PlaybackEffect.off;
    final product = d.displayProduct;
    final colorId = d.displayColor;
    final art = d.artworkFor(product, colorId);
    final image = d.productImage(product, colorId);
    final choices = d.artworkChoicesFor(product, colorId);
    final needsColorPick = art?['status'] == 'choose' && choices.isNotEmpty;
    final canPickColor = hasDevice && (needsColorPick || choices.length > 1);
    final anc = online ? d.value('anc') : null;
    final casePart = online ? d.part(2) : const <String, dynamic>{};
    final casePercent = online ? casePart['percent'] as int? : null;
    final caseCharging = casePercent != null && casePart['charging'] == true;
    final caseAccent = casePercent == null
        ? context.faint
        : caseCharging
        ? const Color(0xFFE59819)
        : casePercent <= 15
        ? c.error
        : c.primary;

    return Stack(
      children: [
        if (!editing)
          Positioned.fill(
            child: IgnorePointer(
              child: Stack(
                fit: StackFit.expand,
                children: [
                  TickerMode(
                    enabled: ModalRoute.isCurrentOf(context) != false,
                    child: AmbientGlow(
                      online: online,
                      hasDevice: hasDevice,
                      playing: playing,
                      style: d.mistStyle,
                      reactiveAddress: d.effectAudioAddress,
                      ancMode: anc,
                      primary: c.primary,
                      tertiary: c.tertiary,
                      dark: context.dark,
                    ),
                  ),
                  DecoratedBox(
                    decoration: BoxDecoration(
                      gradient: LinearGradient(
                        begin: Alignment.topCenter,
                        end: Alignment.bottomCenter,
                        stops: const [0.62, 1.0],
                        colors: [scaffoldBg.withValues(alpha: 0), scaffoldBg],
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        Center(
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 600),
            child: Padding(
              padding: EdgeInsets.fromLTRB(
                16,
                topInset + 8,
                16,
                !editing && hasDevice ? 12 : 4,
              ),
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  _DashboardHeader(
                    d: d,
                    editing: editing,
                    onEditToggle: onEditToggle,
                    onReset: onReset,
                  ),
                  if (!editing && hasDevice)
                    ListenableBuilder(
                      listenable: modelController,
                      builder: (context, _) {
                        final hasVisual =
                            (image != null && image.isNotEmpty) ||
                            modelController.hasModel;
                        final VoidCallback? onModelTap = needsColorPick
                            ? () => openArtworkColorSheet(context, d)
                            : (product != null &&
                                  colorId != null &&
                                  (modelController.hasModel ||
                                      modelController.failed ||
                                      modelController.loading))
                            ? () => unawaited(
                                openModelInspector(
                                  context,
                                  d,
                                  modelController,
                                  product: product,
                                  color: colorId,
                                ),
                              )
                            : canPickColor
                            ? () => openArtworkColorSheet(context, d)
                            : null;

                        final textScale =
                            (MediaQuery.textScalerOf(context).scale(14) / 14)
                                .clamp(1.0, 1.35);
                        final caseBandHeight = 26.0 * textScale;

                        return Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            SizedBox(height: hasVisual ? 2 : 10),
                            LayoutBuilder(
                              builder: (context, constraints) {
                                final podWidth = (constraints.maxWidth * 0.21)
                                    .clamp(54.0, 72.0);
                                final modelSize = hasVisual
                                    ? (constraints.maxWidth * 0.68).clamp(
                                        192.0,
                                        248.0,
                                      )
                                    : 116.0;
                                final showcaseHeight =
                                    modelSize + caseBandHeight;
                                return SizedBox(
                                  height: showcaseHeight,
                                  child: Stack(
                                    alignment: Alignment.topCenter,
                                    children: [
                                      SizedBox.square(
                                        dimension: modelSize,
                                        child: DeviceArtworkHero(
                                          address: d.mock
                                              ? null
                                              : d.selectedAddress ??
                                                    d.activeAddress,
                                          child: HeroModelStage(
                                            controller: modelController,
                                            image: image,
                                            online: online,
                                            autoSpin: online,
                                            hitboxKey: const ValueKey(
                                              'deviceModelHitbox',
                                            ),
                                            semanticLabel:
                                                modelController.hasModel
                                                ? tr(
                                                    '${d.displayModel} 360° 视图，左右拖动旋转，点按自由检视',
                                                    '${d.displayModel} 360° view. Swipe to rotate or tap to explore.',
                                                  )
                                                : d.displayModel,
                                            onTap: onModelTap,
                                            fallback: Center(
                                              child: Icon(
                                                Icons.earbuds_battery_rounded,
                                                size: 46,
                                                color: casePercent == null
                                                    ? context.faint.withValues(
                                                        alpha: .66,
                                                      )
                                                    : caseAccent,
                                              ),
                                            ),
                                          ),
                                        ),
                                      ),
                                      Positioned(
                                        left: 0,
                                        bottom: 0,
                                        child: IgnorePointer(
                                          child: SizedBox(
                                            width: podWidth,
                                            child: _EarPod(
                                              label: 'L',
                                              part: online
                                                  ? d.part(0)
                                                  : const {},
                                              online: online,
                                            ),
                                          ),
                                        ),
                                      ),
                                      Positioned(
                                        right: 0,
                                        bottom: 0,
                                        child: IgnorePointer(
                                          child: SizedBox(
                                            width: podWidth,
                                            child: _EarPod(
                                              label: 'R',
                                              part: online
                                                  ? d.part(1)
                                                  : const {},
                                              online: online,
                                            ),
                                          ),
                                        ),
                                      ),
                                      Positioned(
                                        left: podWidth + 4,
                                        right: podWidth + 4,
                                        bottom: 2,
                                        child: IgnorePointer(
                                          child: Center(
                                            child: _CaseBatteryReadout(
                                              part: casePart,
                                              online: online,
                                              lastPercent: d.lastCasePercent,
                                            ),
                                          ),
                                        ),
                                      ),
                                    ],
                                  ),
                                );
                              },
                            ),
                            if (!working &&
                                !online &&
                                !d.mock &&
                                d.selectedAddress != null) ...[
                              const SizedBox(height: 10),
                              Center(
                                child: p.OutlinedButton.icon(
                                  onPressed: () =>
                                      d.selectDevice(d.selectedAddress!),
                                  icon: const Icon(
                                    Icons.bluetooth_connected_rounded,
                                    size: 18,
                                  ),
                                  label: Text(tr('尝试连接', 'Connect')),
                                ),
                              ),
                            ] else if (!working && needsColorPick) ...[
                              const SizedBox(height: 10),
                              Center(
                                child: p.OutlinedButton.icon(
                                  style: p.ButtonStyle.from(
                                    padding: const EdgeInsets.symmetric(
                                      horizontal: 14,
                                      vertical: 6,
                                    ),
                                  ),
                                  onPressed: () =>
                                      openArtworkColorSheet(context, d),
                                  icon: const Icon(
                                    Icons.palette_outlined,
                                    size: 17,
                                  ),
                                  label: Text(
                                    tr('选择你的配色', 'Choose your color'),
                                  ),
                                ),
                              ),
                            ],
                          ],
                        );
                      },
                    ),
                ],
              ),
            ),
          ),
        ),
      ],
    );
  }
}

class _DashboardHeader extends StatelessWidget {
  const _DashboardHeader({
    required this.d,
    required this.editing,
    required this.onEditToggle,
    required this.onReset,
  });

  final Devices d;
  final bool editing;
  final VoidCallback onEditToggle;
  final VoidCallback onReset;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final hasDevice = d.hasCurrentDevice;
    final online = d.isCurrentDeviceOnline;
    final working = d.isCurrentDeviceWorking;
    final playing = d.isPlaying;
    final anc = online ? d.value('anc') : null;
    final anyCharging =
        online &&
        (d.part(0)['charging'] == true ||
            d.part(1)['charging'] == true ||
            d.part(2)['charging'] == true);

    final baseAccent = (anc == 2 || anc == 6 || d.displayClip)
        ? c.tertiary
        : c.primary;
    final ledColor = anyCharging
        ? const Color(0xFFE59819)
        : d.mock
        ? c.tertiary
        : online
        ? c.primary
        : context.faint;

    final status = d.mock
        ? tr('模拟预览', 'Demo')
        : online
        ? tr('已连接', 'Connected')
        : working
        ? tr('正在连接', 'Connecting')
        : tr('未连接', 'Disconnected');
    final autoOff = !online && !working && !d.autoConnect;

    return Row(
      crossAxisAlignment: CrossAxisAlignment.center,
      children: [
        if (!editing && !hasDevice) ...[
          const SizedBox(width: 2),
          const OPodsMark(size: 26),
          const SizedBox(width: 9),
        ],
        Expanded(
          child: editing || !hasDevice
              ? FittedBox(
                  fit: BoxFit.scaleDown,
                  alignment: Alignment.centerLeft,
                  child: Text(
                    editing ? tr('编辑仪表盘', 'Edit dashboard') : appName,
                    style: context
                        .txt(24, weight: FontWeight.w800)
                        .copyWith(letterSpacing: -.6),
                  ),
                )
              : Column(
                  mainAxisSize: MainAxisSize.min,
                  crossAxisAlignment: CrossAxisAlignment.start,
                  children: [
                    Text(
                      d.displayModel,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: context
                          .txt(23, weight: FontWeight.w800)
                          .copyWith(letterSpacing: -.6),
                    ),
                    const SizedBox(height: 2),
                    Row(
                      mainAxisSize: MainAxisSize.min,
                      children: [
                        if (playing)
                          Icon(
                            Icons.graphic_eq_rounded,
                            key: const ValueKey('playbackIndicator'),
                            size: 14,
                            color: baseAccent,
                          )
                        else
                          Badge(smallSize: 7.5, backgroundColor: ledColor),
                        const SizedBox(width: 5),
                        Text(
                          playing ? tr('正在播放', 'Playing') : status,
                          maxLines: 1,
                          style: context.txt(
                            12,
                            weight: FontWeight.w700,
                            color: playing
                                ? baseAccent
                                : online
                                ? c.onSurface.withValues(alpha: .82)
                                : context.faint,
                          ),
                        ),
                        if (autoOff)
                          Flexible(
                            child: Text(
                              tr(' · 后台自动感知已关闭', ' · Background detection off'),
                              maxLines: 1,
                              overflow: TextOverflow.ellipsis,
                              style: context.txt(11.5, color: context.faint),
                            ),
                          ),
                      ],
                    ),
                  ],
                ),
        ),
        const SizedBox(width: 8),
        if (editing)
          p.LiquidGlassGroup(
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                GlassHeaderButton(
                  icon: Icons.restart_alt_rounded,
                  tooltip: tr('恢复默认', 'Reset to defaults'),
                  onTap: onReset,
                ),
                const SizedBox(width: 8),
                p.FilledButton(
                  onPressed: onEditToggle,
                  child: Text(tr('完成', 'Done')),
                ),
              ],
            ),
          )
        else
          p.LiquidGlassGroup(
            child: Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                GlassHeaderButton(
                  icon: Icons.devices_rounded,
                  tooltip: tr('切换耳机', 'Switch earbuds'),
                  onTap: () => openDeviceLobby(context, d),
                ),
                const SizedBox(width: 8),
                GlassHeaderButton(
                  icon: Icons.edit_outlined,
                  tooltip: tr('编辑仪表盘', 'Edit dashboard'),
                  onTap: onEditToggle,
                ),
              ],
            ),
          ),
      ],
    );
  }
}

class _EmptyDeviceStage extends StatelessWidget {
  const _EmptyDeviceStage({required this.d, required this.availableHeight});

  final Devices d;
  final double availableHeight;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    return ConstrainedBox(
      constraints: BoxConstraints(minHeight: availableHeight),
      child: Center(
        child: Padding(
          padding: const EdgeInsets.symmetric(vertical: 20),
          child: Column(
            mainAxisSize: MainAxisSize.min,
            children: [
              SizedBox.square(
                dimension: 78,
                child: p.Surface(
                  color: context.card.withValues(
                    alpha: context.dark ? .72 : .88,
                  ),
                  shape: p.AppShape.all(
                    26,
                  ).copyWith(side: BorderSide(color: context.hair, width: 0.8)),
                  child: Icon(
                    Icons.headphones_rounded,
                    size: 36,
                    color: c.primary,
                  ),
                ),
              ),
              const SizedBox(height: 18),
              Text(
                tr('添加你的耳机', 'Add your earbuds'),
                style: context.txt(20, weight: FontWeight.w800),
              ),
              const SizedBox(height: 6),
              Text(
                tr(
                  '连接已配对耳机以查看实时电量与控制',
                  'Connect paired earbuds to see battery levels and controls',
                ),
                textAlign: TextAlign.center,
                style: context.txt(13, color: context.faint),
              ),
              const SizedBox(height: 22),
              p.FilledButton.icon(
                style: p.ButtonStyle.from(minimumSize: const Size(0, 48)),
                onPressed: () => chooseDevice(context, d),
                icon: const Icon(Icons.bluetooth_rounded),
                label: Text(tr('添加耳机', 'Add earbuds')),
              ),
            ],
          ),
        ),
      ),
    );
  }
}

class _CaseBatteryReadout extends StatelessWidget {
  const _CaseBatteryReadout({
    required this.part,
    required this.online,
    required this.lastPercent,
  });

  final Data part;
  final bool online;
  final int? lastPercent;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final percent = online ? part['percent'] as int? : null;
    final charging = percent != null && part['charging'] == true;
    final cached = percent == null ? lastPercent : null;
    final showingLast = cached != null;
    final shownPercent = percent ?? cached;

    final accent = percent == null
        ? context.faint
        : charging
        ? const Color(0xFFE59819)
        : percent <= 15
        ? c.error
        : c.primary;

    final label = charging
        ? tr('充电盒 · 充电中', 'Case · Charging')
        : showingLast
        ? tr('充电盒 · 上次', 'Case · Last known')
        : tr('充电盒', 'Case');

    return FittedBox(
      fit: BoxFit.scaleDown,
      child: Row(
        mainAxisSize: MainAxisSize.min,
        children: [
          if (charging) ...[
            Icon(Icons.bolt_rounded, size: 15, color: accent),
            const SizedBox(width: 2),
          ] else if (showingLast) ...[
            Icon(Icons.history_rounded, size: 13.5, color: context.faint),
            const SizedBox(width: 3),
          ],
          Text(
            label,
            style: context.txt(
              12,
              weight: charging ? FontWeight.w700 : FontWeight.w500,
              color: charging ? accent : context.faint,
            ),
          ),
          if (shownPercent != null || online) ...[
            const SizedBox(width: 6),
            Text(
              shownPercent == null ? '—' : '$shownPercent%',
              style: context.txt(
                13.5,
                weight: showingLast ? FontWeight.w600 : FontWeight.w800,
                color: percent == null
                    ? context.faint
                    : (charging || percent <= 15 ? accent : c.onSurface),
              ),
            ),
          ],
        ],
      ),
    );
  }
}

class _EditableGrid extends StatefulWidget {
  const _EditableGrid({
    super.key,
    required this.ids,
    required this.rowsFor,
    required this.card,
    required this.onMove,
    required this.onRemove,
    required this.onDraggingChanged,
  });

  final List<String> ids;
  final List<List<String>> Function(List<String>) rowsFor;
  final Widget Function(DashboardCardSpec) card;
  final void Function(String, String) onMove;
  final ValueChanged<String> onRemove;
  final ValueChanged<bool> onDraggingChanged;

  @override
  State<_EditableGrid> createState() => _EditableGridState();
}

class _EditableGridState extends State<_EditableGrid>
    with SingleTickerProviderStateMixin {
  late final _settle = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 240),
    value: 1,
  )..addListener(() => _grid.markNeedsLayout());

  _RenderCardGrid get _grid => context.findRenderObject()! as _RenderCardGrid;
  EdgeDraggingAutoScroller? _scroller;
  ScrollPosition? _scroll;
  Timer? _hover;
  _CardDrag? _drag;
  String? get _held => _drag?.id;
  String? _raised, _pending, _preview;
  Rect? _hoveredSlot;
  Map<String, Rect> _from = {};

  @override
  void didUpdateWidget(_EditableGrid oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (!listEquals(oldWidget.ids, widget.ids)) _stopDrag();
  }

  @override
  void dispose() {
    _stopDrag();
    _settle.dispose();
    super.dispose();
  }

  void _stopDrag() {
    if (_drag != null) {
      // A device change may also end the drag while the tree is rebuilding.
      final notify = widget.onDraggingChanged;
      scheduleMicrotask(() => notify(false));
    }
    _hover?.cancel();
    _scroll?.removeListener(_onScroll);
    _scroll = null;
    _scroller?.stopAutoScroll();
    _scroller = null;
    _drag = null;
    _pending = _preview = null;
    _hoveredSlot = null;
  }

  Drag? _lift(String id, Offset pointer) {
    if (_drag != null) return null;
    final origin = _grid.shown[id]!;
    final scrollable = Scrollable.of(context);
    _scroll = scrollable.position..addListener(_onScroll);
    _scroller = EdgeDraggingAutoScroller(
      scrollable,
      velocityScalar: 28,
      // Re-evaluate the drop target after the scroller updates its state.
      onScrollViewScrolled: () => scheduleMicrotask(_follow),
    );
    _drag = _CardDrag(
      id: id,
      pointer: pointer,
      size: origin.size,
      anchor: _grid.globalToLocal(pointer) - origin.topLeft,
      move: _follow,
      finish: _finish,
    );
    setState(() => _raised = _preview = id);
    widget.onDraggingChanged(true);
    HapticFeedback.mediumImpact();
    return _drag;
  }

  void _finish(bool drop) {
    final id = _held;
    if (id == null) return;
    final destination = _pending ?? _preview;
    _animate();
    setState(_stopDrag);
    if (drop && destination != null && destination != id) {
      widget.onMove(id, destination);
    }
  }

  void _onScroll() => _grid.markNeedsPaint();

  void _follow() {
    final drag = _drag;
    if (drag == null) return;
    _grid.markNeedsPaint();
    _scroller!.startAutoScrollIfNecessary(
      Rect.fromCenter(center: drag.pointer, width: 1, height: 120),
    );
    String? target;
    Rect? hover;
    if (!_scroller!.scrolling) {
      final point = _grid.globalToLocal(drag.pointer);
      // Repacking can change a wide card's index without moving it.
      // Keep the accepted slot until the pointer actually leaves it.
      if (_hoveredSlot?.contains(point) == true) return;
      // Hit the final slots, ignoring cards animating across the pointer.
      for (final (index, slot) in _grid.targets.values.indexed) {
        if (slot.contains(point)) {
          target = widget.ids[index];
          hover = slot;
          break;
        }
      }
    }
    _hoveredSlot = null;
    if (_pending == target) return;
    _hover?.cancel();
    _pending = target;
    if (target == null || target == _preview) return;
    _hover = Timer(const Duration(milliseconds: 150), () {
      _hoveredSlot = hover;
      _animate();
      setState(() => _preview = target);
      HapticFeedback.selectionClick();
    });
  }

  void _animate() {
    _from = Map.of(_grid.shown);
    if (MediaQuery.disableAnimationsOf(context)) {
      _settle.value = 1;
    } else {
      _settle.forward(from: 0);
    }
  }

  @override
  Widget build(BuildContext context) {
    final ids = widget.ids.toList();
    if (_held != null && _preview != _held) {
      final to = ids.indexOf(_preview!);
      ids.remove(_held);
      ids.insert(to, _held!);
    }
    // Keep the lifted card on top until it has landed.
    final paintOrder = [
      for (final id in ids)
        if (id != _raised) id,
      if (ids.contains(_raised)) _raised!,
    ];
    return _CardGrid(
      drag: _drag,
      from: _from,
      settle: _settle,
      rows: widget.rowsFor(ids),
      paintOrder: paintOrder,
      children: [for (final id in paintOrder) _tile(_catalogById[id]!)],
    );
  }

  Widget _tile(DashboardCardSpec spec) {
    final id = spec.id;
    final colors = context.colors;
    const badgeSpace = EdgeInsets.only(top: 6, right: 6);
    return TweenAnimationBuilder<double>(
      key: ValueKey('edit.$id'),
      duration: MediaQuery.disableAnimationsOf(context)
          ? Duration.zero
          : const Duration(milliseconds: 180),
      curve: Curves.easeOutCubic,
      tween: Tween(end: id == _held ? 1 : 0),
      builder: (_, lift, child) => Transform.scale(
        scale: 1 + lift * (spec.wide ? .045 : .07),
        child: Stack(
          fit: StackFit.passthrough,
          children: [
            if (lift > 0)
              Positioned.fill(
                child: Padding(
                  padding: badgeSpace,
                  child: DecoratedBox(
                    decoration: ShapeDecoration(
                      shape: p.AppShape.all(22),
                      shadows: [
                        BoxShadow(
                          blurRadius: 18,
                          offset: const Offset(0, 6),
                          color: Colors.black.withValues(alpha: lift * .2),
                        ),
                      ],
                    ),
                  ),
                ),
              ),
            child!,
          ],
        ),
      ),
      child: Stack(
        fit: StackFit.passthrough,
        children: [
          RawGestureDetector(
            key: ValueKey('drag.$id'),
            behavior: HitTestBehavior.opaque,
            gestures: {
              DelayedMultiDragGestureRecognizer:
                  GestureRecognizerFactoryWithHandlers<
                    DelayedMultiDragGestureRecognizer
                  >(
                    () => DelayedMultiDragGestureRecognizer(
                      delay: const Duration(milliseconds: 160),
                    ),
                    (r) => r.onStart = (pointer) => _lift(id, pointer),
                  ),
            },
            child: Semantics(
              label: tr(
                '长按拖动排序 ${spec.title}',
                'Hold and drag to reorder ${spec.title}',
              ),
              child: Padding(
                padding: badgeSpace,
                child: RepaintBoundary(child: widget.card(spec)),
              ),
            ),
          ),
          Positioned(top: 0, right: 0, child: _removeBadge(spec, colors)),
        ],
      ),
    );
  }

  Widget _removeBadge(DashboardCardSpec spec, ColorScheme colors) {
    return Tooltip(
      message: tr('移除 ${spec.title}', 'Remove ${spec.title}'),
      child: Semantics(
        button: true,
        child: GestureDetector(
          behavior: HitTestBehavior.opaque,
          onTap: () {
            if (_held != null) return;
            HapticFeedback.selectionClick();
            widget.onRemove(spec.id);
          },
          child: SizedBox.square(
            dimension: 44,
            child: Align(
              alignment: Alignment.topRight,
              child: Material(
                color: colors.surfaceContainerHighest,
                elevation: 2,
                shape: const CircleBorder(),
                child: SizedBox.square(
                  dimension: 24,
                  child: Icon(
                    Icons.remove_rounded,
                    size: 17,
                    color: colors.onSurface,
                  ),
                ),
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _CardDrag extends Drag {
  _CardDrag({
    required this.id,
    required this.pointer,
    required this.size,
    required this.anchor,
    required this.move,
    required this.finish,
  });

  final String id;
  Offset pointer;
  final Size size;
  final Offset anchor;
  final VoidCallback move;
  final ValueChanged<bool> finish;

  @override
  void update(DragUpdateDetails details) {
    pointer = details.globalPosition;
    move();
  }

  @override
  void end(DragEndDetails details) => finish(true);

  @override
  void cancel() => finish(false);
}

class _CardGrid extends MultiChildRenderObjectWidget {
  const _CardGrid({
    required this.drag,
    required this.from,
    required this.settle,
    required this.rows,
    required this.paintOrder,
    required super.children,
  });

  final _CardDrag? drag;
  final Map<String, Rect> from;
  final Animation<double> settle;
  final List<List<String>> rows;
  final List<String> paintOrder;

  @override
  _RenderCardGrid createRenderObject(BuildContext context) =>
      _RenderCardGrid(this);

  @override
  void updateRenderObject(BuildContext context, _RenderCardGrid renderObject) {
    renderObject
      ..config = this
      ..markNeedsLayout();
  }
}

class _GridData extends ContainerBoxParentData<RenderBox> {}

// A flat edit-only layout keeps each card mounted when it crosses rows. Its
// natural height can change when two compact cards share a row.
class _RenderCardGrid extends RenderBox
    with
        ContainerRenderObjectMixin<RenderBox, _GridData>,
        RenderBoxContainerDefaultsMixin<RenderBox, _GridData> {
  _RenderCardGrid(this.config);

  _CardGrid config;
  final targets = <String, Rect>{};
  final shown = <String, Rect>{};

  @override
  void setupParentData(RenderObject child) => child.parentData = _GridData();

  @override
  void performLayout() {
    final cards = Map.fromIterables(config.paintOrder, getChildrenAsList());
    final t = Curves.easeOutCubic.transform(config.settle.value);
    final width = constraints.maxWidth;
    var y = 0.0;
    targets.clear();
    shown.clear();
    for (final row in config.rows) {
      if (y > 0) y += 6;
      final w = row.length == 1 ? width : (width - 6) / 2;
      var h = 0.0;
      for (final id in row) {
        final card = cards[id]!;
        card.layout(BoxConstraints.tightFor(width: w), parentUsesSize: true);
        if (card.size.height > h) h = card.size.height;
      }
      var x = 0.0;
      for (final id in row) {
        final card = cards[id]!;
        final target = targets[id] = Rect.fromLTWH(x, y, w, h);
        final start = config.from[id] ?? target;
        final rect = shown[id] = id == config.drag?.id
            ? target.topLeft & config.drag!.size
            : Rect.lerp(start, target, t)!;
        if (card.size != rect.size) {
          card.layout(BoxConstraints.tight(rect.size), parentUsesSize: true);
        }
        (card.parentData! as _GridData).offset = rect.topLeft;
        x += w + 6;
      }
      y += h;
    }
    size = constraints.constrain(Size(width, y));
  }

  @override
  bool hitTestChildren(BoxHitTestResult result, {required Offset position}) =>
      defaultHitTestChildren(result, position: position);

  @override
  void paint(PaintingContext context, Offset offset) {
    final drag = config.drag;
    if (drag != null) {
      // Pointer and auto-scroll updates only move the lifted layer. No card
      // needs measuring again until the row arrangement actually changes.
      final position = globalToLocal(drag.pointer) - drag.anchor;
      (lastChild!.parentData! as _GridData).offset = position;
      shown[drag.id] = position & drag.size;
      final slot = const EdgeInsets.only(
        top: 6,
        right: 6,
      ).deflateRect(targets[drag.id]!);
      context.canvas.drawRRect(
        RRect.fromRectAndRadius(slot.shift(offset), const Radius.circular(22)),
        Paint()..color = const Color(0x10909090),
      );
    }
    defaultPaint(context, offset);
  }
}

class _EarPod extends StatelessWidget {
  const _EarPod({
    required this.label,
    required this.part,
    required this.online,
  });

  final String label;
  final Data part;
  final bool online;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final percent = online ? part['percent'] as int? : null;
    final wear = online ? part['wear'] as int? : null;
    final charging = online && part['charging'] == true;
    final worn = online && wear != null && (wear & 2 != 0);
    final inCase = online && !charging && wear != null && (wear & 3 == 0);

    final ringColor = !online || percent == null
        ? context.faint.withValues(alpha: 0.25)
        : charging
        ? const Color(0xFFE59819)
        : percent <= 15
        ? c.error
        : percent <= 30
        ? const Color(0xFFD9820B)
        : c.primary;

    final stateText = !online
        ? '—'
        : charging
        ? tr('充电中', 'Charging')
        : wear == null
        ? tr('在线', 'Online')
        : worn
        ? tr('佩戴', 'In ear')
        : wear & 1 != 0
        ? tr('取出', 'Out of case')
        : tr('入盒', 'In case');

    final liftFraction = worn ? -0.1 : (inCase ? 0.08 : 0.0);

    return Column(
      mainAxisSize: MainAxisSize.min,
      children: [
        AnimatedSlide(
          duration: const Duration(milliseconds: 360),
          curve: Curves.easeOutCubic,
          offset: Offset(0, liftFraction),
          child: AnimatedOpacity(
            duration: const Duration(milliseconds: 260),
            opacity: !online ? 0.58 : (inCase ? 0.72 : 1.0),
            child: SizedBox(
              width: 46,
              height: 46,
              child: Stack(
                alignment: Alignment.center,
                children: [
                  Positioned.fill(
                    child: ExcludeSemantics(
                      child: CircularProgressIndicator(
                        value: (percent ?? 0).clamp(0, 100) / 100,
                        color: ringColor,
                        backgroundColor: context.faint.withValues(alpha: 0.16),
                        strokeWidth: 3.5,
                        strokeCap: StrokeCap.round,
                        padding: EdgeInsets.zero,
                      ),
                    ),
                  ),
                  CircleAvatar(
                    radius: 17,
                    backgroundColor: worn
                        ? c.primary.withValues(alpha: .14)
                        : context.card.withValues(
                            alpha: context.dark ? .78 : .90,
                          ),
                    child: Text(
                      label,
                      style: context
                          .txt(
                            13.5,
                            weight: FontWeight.w800,
                            color: !online
                                ? context.faint
                                : worn
                                ? c.primary
                                : c.onSurface,
                          )
                          .copyWith(fontFamily: 'monospace'),
                    ),
                  ),
                  if (charging)
                    const Positioned(
                      right: 0,
                      top: 0,
                      child: CircleAvatar(
                        radius: 8,
                        backgroundColor: Color(0xFFE59819),
                        child: Icon(
                          Icons.bolt_rounded,
                          size: 10,
                          color: Colors.white,
                        ),
                      ),
                    ),
                ],
              ),
            ),
          ),
        ),
        const SizedBox(height: 6),
        if (online)
          FittedBox(
            fit: BoxFit.scaleDown,
            child: Text(
              percent == null ? '—' : '$percent%',
              maxLines: 1,
              style: context.txt(
                13,
                weight: FontWeight.w700,
                color: percent == null
                    ? context.faint
                    : (charging || percent <= 15 ? ringColor : c.onSurface),
              ),
            ),
          ),
        FittedBox(
          fit: BoxFit.scaleDown,
          child: Text(
            stateText,
            maxLines: 1,
            style: context.txt(
              11,
              weight: worn || charging ? FontWeight.w700 : FontWeight.w500,
              color: charging
                  ? const Color(0xFFE59819)
                  : worn
                  ? c.primary
                  : context.faint,
            ),
          ),
        ),
      ],
    );
  }
}

class _CompactTileCard extends StatelessWidget {
  const _CompactTileCard({
    required this.icon,
    required this.title,
    this.subtitle,
    this.animateSubtitle = false,
    this.trailing,
    this.active = false,
    this.onTap,
  });

  final IconData icon;
  final String title;
  final String? subtitle;
  final bool animateSubtitle;
  final Widget? trailing;
  final bool active;
  final VoidCallback? onTap;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final tint = active ? c.primary : context.faint;
    final subtitleStyle = context.txt(
      12,
      color: active ? c.primary : context.faint,
    );
    return p.Card(
      shape: p.AppShape.all(22),
      inert: onTap == null,
      onPressed: onTap,
      padding: const EdgeInsets.all(12),
      child: ConstrainedBox(
        constraints: const BoxConstraints(minHeight: 84),
        child: Column(
          crossAxisAlignment: CrossAxisAlignment.start,
          mainAxisAlignment: MainAxisAlignment.spaceBetween,
          children: [
            Row(
              children: [
                SizedBox.square(
                  dimension: 32,
                  child: p.Surface(
                    shape: p.AppShape.all(10),
                    color: tint.withValues(alpha: .12),
                    child: Icon(icon, size: 18, color: tint),
                  ),
                ),
                const Spacer(),
                ?trailing,
              ],
            ),
            const SizedBox(height: 12),
            Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  title,
                  maxLines: isEnglish ? 2 : 1,
                  overflow: TextOverflow.ellipsis,
                  style: context.txt(14.5, weight: FontWeight.w700),
                ),
                if (subtitle != null) ...[
                  const SizedBox(height: 2),
                  if (animateSubtitle)
                    DefaultTextStyle(
                      style: subtitleStyle,
                      child: p.PopupValueText(
                        subtitle!,
                        alignment: AlignmentDirectional.centerStart,
                      ),
                    )
                  else
                    Text(
                      subtitle!,
                      maxLines: isEnglish ? 2 : 1,
                      overflow: TextOverflow.ellipsis,
                      style: subtitleStyle,
                    ),
                ],
              ],
            ),
          ],
        ),
      ),
    );
  }
}

class _SwitchTileCard extends StatelessWidget {
  const _SwitchTileCard({
    required this.d,
    required this.controlKey,
    this.offline = false,
  });

  final Devices d;
  final String controlKey;
  final bool offline;

  @override
  Widget build(BuildContext context) {
    final on = !offline && d.value(controlKey) == 1;
    final label = switches.labelFor(controlKey) ?? controlKey;
    final writable = !offline && d.options(controlKey).isNotEmpty;
    final enabled = !offline && d.editable && writable;
    final subtitle = offline
        ? tr('未连接', 'Disconnected')
        : writable
        ? null
        : tr('只读', 'Read only');
    return _CompactTileCard(
      icon: switchIcon(controlKey),
      title: label,
      subtitle: subtitle,
      active: on,
      onTap: enabled ? () => d.change(controlKey, on ? 0 : 1) : null,
      trailing: p.Switch(
        semanticLabel: label,
        value: on,
        onChanged: enabled ? (v) => d.change(controlKey, v ? 1 : 0) : null,
      ),
    );
  }
}

class _CodecCard extends StatelessWidget {
  const _CodecCard({required this.d, this.offline = false});

  final Devices d;
  final bool offline;

  @override
  Widget build(BuildContext context) {
    final codec = offline ? null : codecNames[d.value('codec')];
    final fw = offline ? '' : (d.device['firmware'] as String? ?? '');
    return _CompactTileCard(
      icon: Icons.audiotrack_outlined,
      title: codec ?? tr('音频编码', 'Audio codec'),
      subtitle: offline
          ? tr('未连接', 'Disconnected')
          : fw.isEmpty
          ? tr('固件未上报', 'Firmware unavailable')
          : tr('固件 $fw', 'Firmware $fw'),
      active: codec != null,
      trailing: Icon(Icons.memory_rounded, size: 18, color: context.faint),
    );
  }
}

class _SoundQuickCard extends StatelessWidget {
  const _SoundQuickCard({
    required this.d,
    this.offline = false,
    this.popupPlacement = p.PopupPlacement.overAnchorStart,
  });

  final Devices d;
  final bool offline;
  final p.PopupPlacement popupPlacement;

  List<p.PopupMenuItem> _menuItems(List<int> eqOptions, List<Data> curves) {
    final current = d.value('eq');
    final session = d.session;
    final canChange = d.editable;
    final hasBoth = eqOptions.isNotEmpty && curves.isNotEmpty;
    return [
      for (final (i, v) in eqOptions.indexed)
        p.PopupMenuItem(
          label: eqLabel(d, v, i),
          checked: current == v,
          section: hasBoth && i == 0
              ? p.PopupMenuSection(title: tr('内置预设', 'Built-in presets'))
              : null,
          onPressed: canChange
              ? () {
                  if (d.value('eq') != v) {
                    HapticFeedback.selectionClick();
                    d.change('eq', v, expected: session);
                  }
                }
              : null,
        ),
      for (final (i, curve) in curves.indexed)
        if (curve['id'] is int)
          p.PopupMenuItem(
            label: ((curve['name'] as String?)?.trim().isNotEmpty == true)
                ? (curve['name'] as String).trim()
                : tr('自定义预设 ${i + 1}', 'Custom preset ${i + 1}'),
            checked: current == curve['id'],
            section: hasBoth && i == 0
                ? p.PopupMenuSection(title: tr('自定义预设', 'Custom presets'))
                : null,
            onPressed: canChange
                ? () {
                    final id = curve['id'] as int;
                    if (d.value('eq') != id) {
                      HapticFeedback.selectionClick();
                      d.change('eq', id, expected: session);
                    }
                  }
                : null,
          ),
    ];
  }

  @override
  Widget build(BuildContext context) {
    final eqOptions = offline ? const <int>[] : d.options('eq');
    final curves = offline ? const <Data>[] : d.curves;
    final hasChoices = !offline && (eqOptions.isNotEmpty || curves.isNotEmpty);
    final current = offline ? null : d.value('eq');
    final subtitle = offline
        ? tr('未连接', 'Disconnected')
        : activeEqLabel(d) ??
              (hasChoices
                  ? tr('选择音效', 'Choose preset')
                  : tr('暂无预设', 'No presets'));

    Widget card(VoidCallback? onTap) => _CompactTileCard(
      icon: Icons.equalizer_rounded,
      title: tr('音效', 'Sound'),
      subtitle: subtitle,
      animateSubtitle: true,
      active: !offline && current != null,
      trailing: Icon(Icons.unfold_more_rounded, size: 18, color: context.faint),
      onTap: onTap,
    );

    if (!hasChoices) return card(null);
    return p.PopupAnchor(
      placement: popupPlacement,
      targetBuilder: (open) => card(d.editable ? open : null),
      popupBuilder: (_) => p.PopupMenu(items: _menuItems(eqOptions, curves)),
    );
  }
}

class _SpatialCard extends StatelessWidget {
  const _SpatialCard({
    required this.d,
    this.offline = false,
    this.popupPlacement = p.PopupPlacement.overAnchorStart,
  });

  final Devices d;
  final bool offline;
  final p.PopupPlacement popupPlacement;

  List<p.PopupMenuItem> _menuItems(List<int> options) {
    final current = d.value('spatial');
    final session = d.session;
    final canChange = d.editable;
    return [
      for (final v in options)
        p.PopupMenuItem(
          label: spatialNames.labelFor(v) ?? tr('选项 $v', 'Option $v'),
          checked: current == v,
          onPressed: canChange
              ? () {
                  if (d.value('spatial') != v) {
                    HapticFeedback.selectionClick();
                    d.change('spatial', v, expected: session);
                  }
                }
              : null,
        ),
    ];
  }

  @override
  Widget build(BuildContext context) {
    final value = offline ? 0 : (d.value('spatial') ?? 0);
    final options = offline ? const <int>[] : d.options('spatial');
    final canOpen = !offline && options.isNotEmpty;

    Widget card(VoidCallback? onTap) => _CompactTileCard(
      icon: Icons.spatial_audio_rounded,
      title: tr('空间音频', 'Spatial audio'),
      subtitle: offline
          ? tr('未连接', 'Disconnected')
          : (spatialNames.labelFor(value) ?? tr('已连接', 'Connected')),
      animateSubtitle: true,
      active: !offline && value > 0,
      trailing: Icon(Icons.unfold_more_rounded, size: 18, color: context.faint),
      onTap: onTap,
    );

    if (!canOpen) return card(null);
    return p.PopupAnchor(
      placement: popupPlacement,
      targetBuilder: (open) => card(d.editable ? open : null),
      popupBuilder: (_) => p.PopupMenu(items: _menuItems(options)),
    );
  }
}

class _FinderCard extends StatelessWidget {
  const _FinderCard({required this.d, this.offline = false});

  final Devices d;
  final bool offline;

  @override
  Widget build(BuildContext context) {
    final active = !offline && d.value('ring') == 1;
    return _CompactTileCard(
      icon: Icons.notifications_active_outlined,
      title: tr('查找耳机', 'Find earbuds'),
      subtitle: offline
          ? tr('未连接', 'Disconnected')
          : active
          ? tr('正在响铃', 'Ringing')
          : tr('摘下双耳后响铃', 'Remove earbuds before ringing'),
      active: active,
      trailing: Icon(
        active ? Icons.stop_circle_outlined : Icons.play_arrow_rounded,
        size: 20,
        color: active ? context.colors.primary : context.faint,
      ),
      onTap: !offline && d.editable
          ? () => openTaskWindow(context, d, GuidedTask.ring)
          : null,
    );
  }
}

class _FitCard extends StatelessWidget {
  const _FitCard({required this.d, this.offline = false});

  final Devices d;
  final bool offline;

  @override
  Widget build(BuildContext context) {
    final active = !offline && d.value('fit') == 1;
    final hasScore = !offline && d.controls.containsKey('fitLeft');
    final detail = offline
        ? tr('未连接', 'Disconnected')
        : active
        ? tr('正在检测…', 'Testing…')
        : hasScore
        ? fitSummary(d, compact: true)
        : tr('未检测', 'Not tested');
    return _CompactTileCard(
      icon: Icons.check_circle_outline_rounded,
      title: tr('贴合度检测', 'Fit test'),
      subtitle: detail,
      active: active,
      trailing: Icon(
        active ? Icons.stop_circle_outlined : Icons.play_arrow_rounded,
        size: 20,
        color: active ? context.colors.primary : context.faint,
      ),
      onTap: !offline && d.editable
          ? () => openTaskWindow(context, d, GuidedTask.fit)
          : null,
    );
  }
}

class _GesturesCard extends StatelessWidget {
  const _GesturesCard({required this.d, this.offline = false});

  final Devices d;
  final bool offline;

  @override
  Widget build(BuildContext context) {
    final left = d.value('cycle');
    final right = d.value('cycleRight');
    final cycle = left != null && right != null && left != right
        ? tr('左右耳独立设置', 'Separate settings per ear')
        : cycleModeLabel(left ?? right);
    final count = d.controls.keys.where((k) => k.startsWith('gesture.')).length;
    return _CompactTileCard(
      icon: Icons.touch_app_outlined,
      title: tr('耳机手势', 'Earbud gestures'),
      subtitle: offline
          ? tr('未连接', 'Disconnected')
          : cycle ??
                tr(
                  '$count 项手势',
                  '$count ${count == 1 ? "gesture" : "gestures"}',
                ),
      trailing: const p.DisclosureIndicator(),
      onTap: offline ? null : () => openGestureSettings(context, d),
    );
  }
}

class _PostureCard extends StatelessWidget {
  const _PostureCard({required this.d, this.offline = false});

  final Devices d;
  final bool offline;

  @override
  Widget build(BuildContext context) => postureOverview(d, (label, duration) {
    final monitoring = !offline && d.value('postureMonitor') == 1;
    return _CompactTileCard(
      icon: Icons.accessibility_new_rounded,
      title: tr('颈椎健康', 'Cervical health'),
      subtitle: label,
      active: monitoring,
      trailing: duration == null
          ? const p.DisclosureIndicator()
          : ConstrainedBox(
              constraints: const BoxConstraints(maxWidth: 68),
              child: FittedBox(
                fit: BoxFit.scaleDown,
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.end,
                  children: [
                    Text(
                      tr('监测时长', 'Tracked'),
                      style: context.txt(11, color: context.faint),
                    ),
                    Text(
                      duration,
                      style: context.txt(13, weight: FontWeight.w700),
                    ),
                  ],
                ),
              ),
            ),
      onTap: offline
          ? null
          : () => Navigator.of(
              context,
            ).push(MaterialPageRoute<void>(builder: (_) => PosturePage(d: d))),
    );
  });
}
