import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../app_info.dart';
import '../device.dart';
import '../i18n.dart';
import 'model_preview.dart';
import 'settings.dart';
import 'shared.dart';

/// A deliberate switch must stay open even if the current earbuds are online.
Future<void> openDeviceLobby(
  BuildContext context,
  Devices d, {
  VoidCallback? onEnter,
}) async {
  if (ModalRoute.isCurrentOf(context) == false) return;
  await Navigator.of(context).push(
    _DeviceLobbyRoute(
      settings: const RouteSettings(name: DeviceLobby.routeName),
      reducedMotion: MediaQuery.disableAnimationsOf(context),
      builder: (_) => DeviceLobby(d: d, onEnter: onEnter),
    ),
  );
}

/// Cross-fades the switcher without Material's predictive-back shrink so
/// system back gestures and taps both run the matching earbud Hero flight.
class _DeviceLobbyRoute extends PageRoute<void> {
  _DeviceLobbyRoute({
    required this.builder,
    required this.reducedMotion,
    super.settings,
  });

  final WidgetBuilder builder;
  final bool reducedMotion;
  CurvedAnimation? _opacity;

  @override
  Color? get barrierColor => null;

  @override
  String? get barrierLabel => null;

  @override
  bool get maintainState => true;

  @override
  Duration get transitionDuration =>
      reducedMotion ? Duration.zero : const Duration(milliseconds: 400);

  @override
  Duration get reverseTransitionDuration =>
      reducedMotion ? Duration.zero : const Duration(milliseconds: 400);

  @override
  void install() {
    super.install();
    _opacity = CurvedAnimation(
      parent: animation!,
      curve: Curves.easeOutCubic,
      reverseCurve: Curves.easeOutCubic.flipped,
    );
  }

  @override
  void dispose() {
    _opacity?.dispose();
    super.dispose();
  }

  @override
  Widget buildPage(
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
  ) => Semantics(
    scopesRoute: true,
    explicitChildNodes: true,
    child: builder(context),
  );

  @override
  Widget buildTransitions(
    BuildContext context,
    Animation<double> animation,
    Animation<double> secondaryAnimation,
    Widget child,
  ) => FadeTransition(opacity: _opacity!, child: child);
}

class DeviceLobby extends StatefulWidget {
  static const routeName = '/earbuds';

  const DeviceLobby({
    super.key,
    required this.d,
    this.dashboardBuilder,
    this.onEnter,
    this.automatic = true,
  });

  final Devices d;
  final WidgetBuilder? dashboardBuilder;
  final VoidCallback? onEnter;
  final bool automatic;

  @override
  State<DeviceLobby> createState() => _DeviceLobbyState();
}

class _DeviceLobbyState extends State<DeviceLobby> {
  Devices get d => widget.d;
  bool get _startup => widget.dashboardBuilder != null;
  late final bool _wasPreview;
  bool _leaving = false;
  bool _editing = false;

  @override
  void initState() {
    super.initState();
    _wasPreview = d.mock;
    d.setLobbyVisible(true, automatic: _startup && widget.automatic);
  }

  @override
  void dispose() {
    if (!_leaving) d.setLobbyVisible(false);
    super.dispose();
  }

  // A deliberate selection can open a saved dashboard offline. Only
  // automatic entry waits for a matching control session.
  bool get _shouldEnter {
    if (_editing || _leaving) return false;
    if (d.lobbyChoice != null) return true;
    if (d.mock) return !_wasPreview;
    return _startup && d.lobbyAutomatic && d.isCurrentDeviceOnline;
  }

  void _enter() {
    if (!mounted || _leaving || ModalRoute.isCurrentOf(context) != true) return;
    _leaving = true;
    d.setLobbyVisible(false);
    final navigator = Navigator.of(context);
    final dashboard = widget.dashboardBuilder;
    if (dashboard == null) {
      widget.onEnter?.call();
      navigator.pop();
      return;
    }
    navigator.pushReplacement(
      _DeviceLobbyRoute(
        reducedMotion: MediaQuery.disableAnimationsOf(context),
        builder: dashboard,
      ),
    );
  }

  void _select(String address) {
    if (_leaving || _editing || address.isEmpty) return;
    HapticFeedback.selectionClick();
    final alreadyActive =
        !d.mock &&
        (d.isCurrentDeviceOnline || d.isCurrentDeviceWorking) &&
        d.activeAddress?.toLowerCase() == address.toLowerCase();
    if (!alreadyActive) d.selectDevice(address);
    _enter();
  }

  void _toggleEdit() {
    HapticFeedback.selectionClick();
    setState(() => _editing = !_editing);
  }

  Future<void> _remove(String address, String name) async {
    if (!_editing ||
        address.isEmpty ||
        ModalRoute.isCurrentOf(context) != true) {
      return;
    }
    final confirmed = await confirmAction(
      context,
      title: tr('移除「$name」？', 'Remove “$name”?'),
      message: tr(
        '将删除这副耳机在 $appName 中的仪表盘设置、电量记录、颈椎健康记录和诊断记录，并解除后台连接授权。系统蓝牙配对会保留。',
        'This removes the dashboard, battery and posture history, diagnostics and background access for these earbuds in $appName. Bluetooth pairing is kept.',
      ),
      action: tr('移除', 'Remove'),
      destructive: true,
    );
    if (!mounted || confirmed != true || !_editing) return;
    if (!d.savedDevices.any((item) => item['address'] == address)) return;
    d.removeDevice(address);
    if (d.savedDevices.isEmpty) setState(() => _editing = false);
  }

  void _settings() {
    if (ModalRoute.isCurrentOf(context) != true) return;
    Navigator.of(context).push(
      MaterialPageRoute<void>(
        builder: (_) => Scaffold(
          body: ListenableBuilder(
            listenable: d,
            builder: (_, _) => SettingsPage(d: d, standalone: true),
          ),
        ),
      ),
    );
  }

  Widget _header(BuildContext context) => Padding(
    padding: const EdgeInsets.fromLTRB(16, 8, 16, 4),
    child: Row(
      children: [
        const OPodsMark(size: 28),
        const SizedBox(width: 8),
        Expanded(
          child: Text(
            appName,
            style: context
                .txt(23, weight: FontWeight.w800)
                .copyWith(letterSpacing: -.6),
          ),
        ),
        p.LiquidGlassGroup(
          child: GlassHeaderButton(
            icon: Icons.settings_outlined,
            tooltip: tr('设置', 'Settings'),
            onTap: _settings,
          ),
        ),
      ],
    ),
  );

  Widget _devices(BuildContext context, List<Data> saved) => Column(
    crossAxisAlignment: CrossAxisAlignment.stretch,
    children: [
      Padding(
        padding: const EdgeInsets.fromLTRB(4, 12, 0, 6),
        child: Row(
          children: [
            Expanded(
              child: Text(
                tr('我的耳机', 'My earbuds'),
                style: context.txt(19, weight: FontWeight.w700),
              ),
            ),
            p.TextButton(
              style: p.ButtonStyle.from(
                foregroundColor: context.colors.primary,
              ),
              onPressed: _toggleEdit,
              child: Text(_editing ? tr('完成', 'Done') : tr('编辑', 'Edit')),
            ),
          ],
        ),
      ),
      Panel([
        for (final (i, item) in saved.indexed) ...[
          if (i > 0)
            Divider(
              indent: 104,
              endIndent: 18,
              height: 1,
              thickness: .6,
              color: context.hair,
            ),
          _DeviceRow(
            key: ValueKey('saved-device-${item['address']}'),
            d: d,
            item: item,
            onSelect: _select,
            onRemove: _editing ? _remove : null,
          ),
        ],
      ]),
      const SizedBox(height: 14),
    ],
  );

  Widget _content(BuildContext context) {
    final saved = d.savedDevices;
    final empty = saved.isEmpty;
    final options = Column(
      mainAxisAlignment: MainAxisAlignment.center,
      crossAxisAlignment: CrossAxisAlignment.stretch,
      children: [
        if (empty) const _EmptyState() else _devices(context, saved),
        if (d.env['allowed'] == false && !empty)
          _HelpButton(
            label: tr('允许访问附近设备', 'Allow access to nearby devices'),
            onPressed: () => d.request('authorize'),
          )
        else if (d.env['enabled'] == false && d.env['allowed'] == true)
          _HelpButton(
            label: tr('请先打开蓝牙', 'Turn on Bluetooth first'),
            onPressed: () => d.settings('bluetooth'),
          )
        else if (d.problem != null || (!_editing && d.phase == 'failed'))
          hint(
            context,
            d.problem ??
                tr(
                  '连接失败，请检查耳机是否已开机',
                  'Connection failed. Check that your earbuds are on.',
                ),
          ),
        if (!_editing)
          Center(
            child: p.FilledButton.icon(
              onPressed: () => chooseDevice(context, d),
              icon: const Icon(Icons.add_rounded),
              label: Text(tr('添加耳机', 'Add earbuds')),
            ),
          ),
        if (empty) const SizedBox(height: 44),
      ],
    );
    return CustomScrollView(
      slivers: [
        SliverPadding(
          padding: const EdgeInsets.fromLTRB(16, 0, 16, 24),
          sliver: empty
              ? SliverFillRemaining(hasScrollBody: false, child: options)
              : SliverToBoxAdapter(child: options),
        ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      // Don't interrupt settings, pairing or a back gesture.
      if (ModalRoute.isCurrentOf(context) == true && _shouldEnter) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (mounted && _shouldEnter) _enter();
        });
      }
      return PopScope(
        canPop: !_editing,
        onPopInvokedWithResult: (didPop, _) {
          if (didPop) {
            if (!_leaving) {
              _leaving = true;
              d.setLobbyVisible(false);
            }
            return;
          }
          if (_editing) _toggleEdit();
        },
        child: Scaffold(
          key: const ValueKey('deviceLobby'),
          body: SafeArea(
            child: Align(
              alignment: Alignment.topCenter,
              child: ConstrainedBox(
                constraints: const BoxConstraints(maxWidth: 600),
                child: Column(
                  children: [
                    _header(context),
                    Expanded(
                      child: TweenAnimationBuilder<double>(
                        tween: Tween(begin: 0, end: 1),
                        duration:
                            _startup && !MediaQuery.disableAnimationsOf(context)
                            ? const Duration(milliseconds: 260)
                            : Duration.zero,
                        curve: Curves.easeOutCubic,
                        builder: (_, t, child) => Opacity(
                          opacity: t,
                          child: Transform.translate(
                            offset: Offset(0, 10 * (1 - t)),
                            child: child,
                          ),
                        ),
                        child: _content(context),
                      ),
                    ),
                  ],
                ),
              ),
            ),
          ),
        ),
      );
    },
  );
}

class _HelpButton extends StatelessWidget {
  const _HelpButton({required this.label, required this.onPressed});
  final String label;
  final VoidCallback onPressed;
  @override
  Widget build(BuildContext context) => p.TextButton.icon(
    icon: const Icon(Icons.bluetooth_rounded),
    label: Text(label),
    onPressed: onPressed,
  );
}

class _HeadphonePlaceholder extends StatelessWidget {
  const _HeadphonePlaceholder();

  @override
  Widget build(BuildContext context) => FractionallySizedBox(
    widthFactor: .56,
    heightFactor: .56,
    child: FittedBox(
      child: Icon(Icons.headphones_rounded, color: context.colors.primary),
    ),
  );
}

class _EmptyState extends StatelessWidget {
  const _EmptyState();
  @override
  Widget build(BuildContext context) => Column(
    children: [
      const SizedBox.square(dimension: 160, child: _HeadphonePlaceholder()),
      Text(
        tr('添加你的第一副耳机', 'Add your first earbuds'),
        textAlign: TextAlign.center,
        style: context.txt(22, weight: FontWeight.w700),
      ),
      const SizedBox(height: 8),
      Text(
        tr(
          '从系统蓝牙已配对的设备中选择',
          'Choose earbuds already paired in Bluetooth settings',
        ),
        textAlign: TextAlign.center,
        style: context.txt(14, color: context.faint),
      ),
      const SizedBox(height: 22),
    ],
  );
}

class _DeviceRow extends StatelessWidget {
  const _DeviceRow({
    super.key,
    required this.d,
    required this.item,
    required this.onSelect,
    required this.onRemove,
  });

  final Devices d;
  final Data item;
  final ValueChanged<String> onSelect;
  final void Function(String address, String name)? onRemove;

  Widget _access(BuildContext context, String address) {
    if (item['companion'] == true) {
      return Text(
        d.autoConnect
            ? tr('已授权后台连接', 'Background access allowed')
            : tr('已授权 · 自动连接已关闭', 'Access allowed · Auto-connect off'),
        style: context.txt(14, color: context.faint),
      );
    }
    return p.TextButton(
      onPressed: () => d.associateCompanion(address),
      style: p.ButtonStyle.from(
        minimumSize: const Size(0, 40),
        textStyle: p.AppTextStyle.subheadline
            .of(context)
            .copyWith(
              fontSize: 14,
              fontWeight: context.adjustedWeight(FontWeight.w600),
            ),
        padding: EdgeInsets.zero,
        tapTargetSize: p.TapTargetSize.shrinkWrap,
        foregroundColor: context.colors.primary,
      ),
      child: Text(tr('授权后台连接', 'Allow background access')),
    );
  }

  Widget _status(BuildContext context, String address) {
    final active =
        !d.mock && d.activeAddress?.toLowerCase() == address.toLowerCase();
    final status = active && d.online
        ? tr('已连接', 'Connected')
        : active && d.working
        ? tr('正在连接…', 'Connecting…')
        : d.bluetoothConnected(address)
        ? tr('蓝牙已连接', 'Bluetooth connected')
        : null;
    final highlight = status != null;
    return Row(
      children: [
        Badge(
          smallSize: 7,
          backgroundColor: highlight
              ? context.colors.primary
              : context.colors.outline,
        ),
        const SizedBox(width: 6),
        Flexible(
          child: Text(
            status ?? tr('未连接', 'Disconnected'),
            style: context.txt(
              14,
              color: highlight ? context.colors.primary : context.faint,
            ),
          ),
        ),
      ],
    );
  }

  @override
  Widget build(BuildContext context) {
    final address = item['address'] as String? ?? '';
    final name = savedEarbudName(item);
    final image = d.productImage(
      item['product'] as String?,
      item['color'] as int?,
    );
    final editing = onRemove != null;
    final access =
        editing && (d.companionSupported || item['companion'] == true);
    final content = Padding(
      padding: const EdgeInsets.fromLTRB(14, 12, 12, 12),
      child: Row(
        children: [
          DeviceArtworkHero(
            address: address,
            preview: true,
            child: SizedBox.square(
              dimension: 76,
              child: ProductVisual(
                image: image,
                online:
                    d.online &&
                    d.activeAddress?.toLowerCase() == address.toLowerCase(),
                fallback: const _HeadphonePlaceholder(),
              ),
            ),
          ),
          const SizedBox(width: 14),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  name,
                  style: context.txt(17, weight: FontWeight.w700),
                  maxLines: 2,
                  overflow: TextOverflow.ellipsis,
                ),
                if (access)
                  ConstrainedBox(
                    constraints: const BoxConstraints(minHeight: 40),
                    child: Align(
                      alignment: AlignmentDirectional.centerStart,
                      child: _access(context, address),
                    ),
                  )
                else ...[
                  const SizedBox(height: 5),
                  _status(context, address),
                ],
              ],
            ),
          ),
          const SizedBox(width: 4),
          if (editing)
            p.IconButton(
              tooltip: tr('移除 $name', 'Remove $name'),
              onPressed: () => onRemove!(address, name),
              icon: Icon(
                Icons.remove_circle_outline_rounded,
                color: context.colors.error,
              ),
            )
          else
            Icon(Icons.chevron_right_rounded, color: context.faint, size: 22),
        ],
      ),
    );
    if (editing) return content;
    return p.PressSurface(
      fill: Colors.transparent,
      shape: p.AppShape.all(0),
      onPressed: () => onSelect(address),
      child: content,
    );
  }
}

/// Leave the model on its home pose when handing off to the list thumbnail,
/// and keep the live model in flight when returning to the same dashboard.
class DeviceArtworkHero extends StatelessWidget {
  const DeviceArtworkHero({
    super.key,
    required this.address,
    required this.child,
    this.preview = false,
  });
  final String? address;
  final Widget child;
  final bool preview;

  @override
  Widget build(BuildContext context) {
    if (address == null || MediaQuery.disableAnimationsOf(context)) {
      return child;
    }
    return Hero(
      tag: 'earbuds-${address!.toLowerCase()}',
      flightShuttleBuilder: preview
          ? (_, animation, direction, from, to) {
              if (direction == HeroFlightDirection.push) {
                final source = (from.widget as Hero).child;
                if (source is HeroModelStage && source.controller.hasModel) {
                  return source.returnFlight(animation);
                }
              } else {
                final dest = (to.widget as Hero).child;
                if (dest is HeroModelStage && dest.controller.hasModel) {
                  return ProductVisual(
                    controller: dest.controller,
                    image: dest.image,
                    fallback: dest.fallback,
                    online: dest.online,
                  );
                }
              }
              return child;
            }
          : null,
      child: child,
    );
  }
}
