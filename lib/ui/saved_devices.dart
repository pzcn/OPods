import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import '../app_info.dart';
import '../device.dart';
import 'shared.dart';

({String address, String name, bool selected, bool connected, String status})
savedHeadsetInfo(Devices d, Data item) {
  final address = item['address'] as String? ?? '';
  final name = (item['name'] as String? ?? '').trim().replaceFirst('OPPO ', '');
  final id = address.toLowerCase();
  final active = !d.mock && d.activeAddress?.toLowerCase() == id;
  final connected = active && d.online;
  return (
    address: address,
    name: name.isEmpty ? tr('我的耳机', 'My earbuds') : name,
    selected: !d.mock && d.selectedAddress?.toLowerCase() == id,
    connected: connected,
    status: connected
        ? tr('已连接', 'Connected')
        : active && d.working
        ? tr('正在连接…', 'Connecting…')
        : d.bluetoothConnected(address)
        ? tr('蓝牙已连接', 'Bluetooth connected')
        : tr('未连接', 'Disconnected'),
  );
}

Future<void> openSavedDevicesPage(BuildContext context, Devices d) async {
  if (!context.mounted || ModalRoute.of(context)?.isCurrent == false) return;
  await Navigator.of(context)
      .push(MaterialPageRoute<void>(builder: (_) => _SavedDevicesPage(d: d)));
}

class _SavedDevicesPage extends StatelessWidget {
  const _SavedDevicesPage({required this.d});

  final Devices d;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final saved = d.savedDevices;
      return SettingsScaffold(
        title: tr('耳机管理', 'Manage earbuds'),
        children: [
          if (saved.isEmpty)
            Panel([
              Icon(Icons.headphones_rounded, size: 32, color: context.faint),
              const SizedBox(height: 12),
              Text(
                tr('还没有添加耳机', 'No earbuds yet'),
                textAlign: TextAlign.center,
                style: context.txt(17, weight: FontWeight.w600),
              ),
              const SizedBox(height: 6),
              Text(
                tr(
                  '添加已在系统蓝牙中配对的耳机后，可在这里管理。',
                  'Add paired earbuds to manage them here.',
                ),
                textAlign: TextAlign.center,
                style: context.txt(14, color: context.faint),
              ),
            ], inset: 20)
          else
            for (final device in saved) ...[
              _SavedHeadset(
                key: ValueKey('managed-device-${device['address']}'),
                d: d,
                device: device,
              ),
              const SizedBox(height: 12),
            ],
          if (saved.isEmpty) const SizedBox(height: 16),
          p.OutlinedButton.icon(
            onPressed: () => chooseDevice(context, d),
            style: p.ButtonStyle.from(foregroundColor: context.colors.primary),
            icon: const Icon(Icons.add_rounded),
            label: Text(tr('添加已配对耳机', 'Add paired earbuds')),
          ),
          if (d.issue != null) ...[
            const SizedBox(height: 12),
            noticeBanner(context, d.issue!),
          ],
        ],
      );
    },
  );
}

class _SavedHeadset extends StatefulWidget {
  const _SavedHeadset({super.key, required this.d, required this.device});

  final Devices d;
  final Data device;

  @override
  State<_SavedHeadset> createState() => _SavedHeadsetState();
}

class _SavedHeadsetState extends State<_SavedHeadset> {
  bool _confirmingRemoval = false;

  Future<void> _remove(String address, String name) async {
    if (_confirmingRemoval || address.isEmpty) return;
    _confirmingRemoval = true;
    final d = widget.d;
    try {
      final confirmed = await confirmAction(
        context,
        title: (isEnglish ? 'Remove “$name”?' : '移除「$name」？'),
        message: (isEnglish
            ? 'This removes the dashboard, battery history, diagnostics and background access for these earbuds in $appName. Bluetooth pairing is kept.'
            : '将清除这副耳机在 $appName 中的仪表盘设置和诊断记录，并解除后台连接授权。系统蓝牙配对会保留。'),
        action: tr('移除', 'Remove'),
        destructive: true,
      );
      if (confirmed != true || !mounted || widget.d != d) return;
      final stillSaved = d.savedDevices.any(
        (item) =>
            (item['address'] as String?)?.toLowerCase() ==
            address.toLowerCase(),
      );
      if (stillSaved) d.removeDevice(address);
    } finally {
      _confirmingRemoval = false;
    }
  }

  @override
  Widget build(BuildContext context) {
    final d = widget.d;
    final info = savedHeadsetInfo(d, widget.device);
    final address = info.address;
    final companion = widget.device['companion'] == true;

    return Panel([
      row(
        context,
        Icons.headphones_rounded,
        info.name,
        detail: info.selected
            ? (isEnglish
                  ? 'Current device · ${info.status}'
                  : '当前设备 · ${info.status}')
            : info.status,
      ),
      if (companion)
        Padding(
          padding: const EdgeInsets.fromLTRB(16, 0, 16, 8),
          child: Text(
            d.autoConnect
                ? tr('已开启后台自动连接', 'Background auto-connect on')
                : tr(
                    '已授权后台连接 · 自动连接已关闭',
                    'Background access granted · Auto-connect off',
                  ),
            style: context.txt(13, color: context.faint),
          ),
        ),
      Padding(
        padding: const EdgeInsets.fromLTRB(8, 0, 8, 8),
        child: Wrap(
          spacing: 4,
          runSpacing: 4,
          children: [
            if (d.companionSupported && !companion)
              p.TextButton.icon(
                onPressed: address.isEmpty
                    ? null
                    : () => d.associateCompanion(address),
                style: p.ButtonStyle.from(
                  foregroundColor: context.colors.primary,
                ),
                icon: const Icon(Icons.bolt_rounded),
                label: Text(
                  d.autoConnect
                      ? tr('开启后台自动连接', 'Enable auto-connect')
                      : tr('授权后台连接', 'Allow background access'),
                ),
              ),
            p.TextButton.icon(
              onPressed: address.isEmpty
                  ? null
                  : () => _remove(address, info.name),
              style: p.ButtonStyle.from(foregroundColor: context.colors.error),
              icon: const Icon(Icons.delete_outline_rounded),
              label: Text(tr('移除耳机', 'Remove earbuds')),
            ),
          ],
        ),
      ),
    ], radius: 18);
  }
}
