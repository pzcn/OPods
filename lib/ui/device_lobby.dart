import 'dart:io';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../app_info.dart';
import '../device.dart';
import '../i18n.dart';
import 'saved_devices.dart';
import 'settings.dart';
import 'shared.dart';

/// A deliberate switch must stay open even if the current earbuds are online.
Future<void> openDeviceLobby(
  BuildContext context,
  Devices d, {
  VoidCallback? onConnected,
}) async {
  if (ModalRoute.isCurrentOf(context) == false) return;
  await Navigator.of(context).push(
    MaterialPageRoute<void>(
      builder: (_) => DeviceLobby(d: d, onConnected: onConnected),
    ),
  );
}

class DeviceLobby extends StatefulWidget {
  const DeviceLobby({
    super.key,
    required this.d,
    this.dashboardBuilder,
    this.onConnected,
  });

  final Devices d;
  final WidgetBuilder? dashboardBuilder;
  final VoidCallback? onConnected;

  @override
  State<DeviceLobby> createState() => _DeviceLobbyState();
}

class _DeviceLobbyState extends State<DeviceLobby> {
  Devices get d => widget.d;
  bool get _startup => widget.dashboardBuilder != null;
  late final bool _wasPreview;
  bool _leaving = false;

  @override
  void initState() {
    super.initState();
    _wasPreview = d.mock;
    d.setLobbyVisible(true, automatic: _startup);
  }

  @override
  void dispose() {
    if (!_leaving) d.setLobbyVisible(false);
    super.dispose();
  }

  bool get _ready {
    if (!d.isCurrentDeviceOnline) return false;
    if (d.mock) return !_wasPreview;
    final choice = d.lobbyChoice;
    return choice == null
        ? _startup
        : choice.toLowerCase() == d.activeAddress?.toLowerCase();
  }

  void _enter() {
    if (!mounted || _leaving || ModalRoute.isCurrentOf(context) != true) return;
    _leaving = true;
    d.setLobbyVisible(false);
    final navigator = Navigator.of(context);
    final dashboard = widget.dashboardBuilder;
    if (dashboard == null) {
      widget.onConnected?.call();
      navigator.pop();
      return;
    }
    navigator.pushReplacement(
      PageRouteBuilder<void>(
        transitionDuration: MediaQuery.disableAnimationsOf(context)
            ? Duration.zero
            : const Duration(milliseconds: 400),
        pageBuilder: (context, _, _) => dashboard(context),
        transitionsBuilder: (_, animation, _, child) => FadeTransition(
          opacity: animation.drive(CurveTween(curve: Curves.easeOutCubic)),
          child: child,
        ),
      ),
    );
  }

  void _select(String address) {
    HapticFeedback.selectionClick();
    if (d.isCurrentDeviceOnline &&
        !d.mock &&
        d.activeAddress?.toLowerCase() == address.toLowerCase()) {
      _enter();
    } else {
      d.selectDevice(address);
    }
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
        if (_startup) ...[
          const OPodsMark(size: 28),
          const SizedBox(width: 8),
        ] else
          const BackButton(),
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
                tr('我的设备', 'My devices'),
                style: context.txt(19, weight: FontWeight.w700),
              ),
            ),
            p.TextButton(
              style: p.ButtonStyle.from(
                foregroundColor: context.colors.primary,
              ),
              onPressed: () => openSavedDevicesPage(context, d),
              child: Text(tr('耳机管理', 'Manage')),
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
        else if (d.problem != null || d.phase == 'failed')
          hint(
            context,
            d.problem ??
                tr(
                  '连接失败，点按耳机重试',
                  'Connection failed. Tap the earbuds to retry.',
                ),
          ),
        Center(
          child: p.FilledButton.icon(
            onPressed: () => chooseDevice(context, d),
            icon: const Icon(Icons.add_rounded),
            label: Text(tr('添加设备', 'Add device')),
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
      if (ModalRoute.isCurrentOf(context) == true && _ready && !_leaving) {
        WidgetsBinding.instance.addPostFrameCallback((_) {
          if (mounted && _ready) _enter();
        });
      }
      return Scaffold(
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

class _EmptyState extends StatelessWidget {
  const _EmptyState();
  @override
  Widget build(BuildContext context) => Column(
    children: [
      _ProductImage(path: null, size: 160),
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
  });

  final Devices d;
  final Data item;
  final ValueChanged<String> onSelect;

  @override
  Widget build(BuildContext context) {
    final info = savedHeadsetInfo(d, item);
    final connecting =
        d.working &&
        d.activeAddress?.toLowerCase() == info.address.toLowerCase();
    final highlight =
        info.connected || connecting || d.bluetoothConnected(info.address);
    final color = highlight ? context.colors.primary : context.faint;
    final art = d.artworkFor(item['product'] as String?, item['color'] as int?);
    return p.PressSurface(
      fill: Colors.transparent,
      shape: p.AppShape.all(0),
      onPressed: () => onSelect(info.address),
      child: Padding(
        padding: const EdgeInsets.fromLTRB(14, 12, 12, 12),
        child: Row(
          children: [
            DeviceArtworkHero(
              address: info.address,
              preview: true,
              child: _ProductImage(path: art?['path'] as String?, size: 76),
            ),
            const SizedBox(width: 14),
            Expanded(
              child: Column(
                crossAxisAlignment: CrossAxisAlignment.start,
                children: [
                  Text(
                    info.name,
                    style: context.txt(17, weight: FontWeight.w700),
                    maxLines: 2,
                    overflow: TextOverflow.ellipsis,
                  ),
                  const SizedBox(height: 5),
                  Row(
                    children: [
                      Badge(
                        smallSize: 7,
                        backgroundColor: highlight
                            ? color
                            : context.colors.outline,
                      ),
                      const SizedBox(width: 6),
                      Flexible(
                        child: Text(
                          info.status,
                          style: context.txt(14, color: color),
                        ),
                      ),
                    ],
                  ),
                ],
              ),
            ),
            const SizedBox(width: 4),
            Icon(Icons.chevron_right_rounded, color: context.faint, size: 22),
          ],
        ),
      ),
    );
  }
}

/// The flight carries only the cached image. The model texture and its input
/// controller remain owned by the dashboard throughout both transitions.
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
      flightShuttleBuilder: preview ? (_, _, _, _, _) => child : null,
      child: child,
    );
  }
}

class _ProductImage extends StatelessWidget {
  const _ProductImage({required this.path, required this.size});
  final String? path;
  final double size;

  @override
  Widget build(BuildContext context) {
    final fallback = FractionallySizedBox(
      widthFactor: .56,
      heightFactor: .56,
      child: FittedBox(
        child: Icon(Icons.headphones_rounded, color: context.colors.primary),
      ),
    );
    return SizedBox.square(
      dimension: size,
      child: path == null || path!.isEmpty
          ? fallback
          : Image.file(
              File(path!),
              fit: BoxFit.contain,
              excludeFromSemantics: true,
              filterQuality: FilterQuality.medium,
              errorBuilder: (_, _, _) => fallback,
            ),
    );
  }
}
