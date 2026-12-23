import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';
import 'live_status.dart';
import 'shared.dart';

class OnboardingAccess extends StatefulWidget {
  const OnboardingAccess({super.key, required this.d});

  final Devices d;

  @override
  State<OnboardingAccess> createState() => _OnboardingAccessState();
}

class _OnboardingAccessState extends State<OnboardingAccess> {
  final _requested = <String>{};
  bool _requesting = false;

  Future<void> _request(String operation) async {
    if (_requesting) return;
    _requesting = true;
    try {
      await widget.d.request(operation);
      // Android may stop showing its prompt after a denial.
      if (mounted) setState(() => _requested.add(operation));
    } finally {
      _requesting = false;
    }
  }

  Widget _permission(
    BuildContext context,
    IconData icon,
    String title,
    String detail, {
    required bool granted,
    required String target,
    String? operation,
  }) {
    final ask = operation != null && !_requested.contains(operation);
    return row(
      context,
      icon,
      title,
      detail: detail,
      tap: granted
          ? null
          : ask
          ? () => _request(operation)
          : () => widget.d.settings(target),
      end: granted
          ? SizedBox(
              width: 48,
              child: Icon(
                Icons.check_circle_rounded,
                size: 22,
                color: context.colors.primary,
                semanticLabel: tr('已允许', 'Allowed'),
              ),
            )
          : ConstrainedBox(
              constraints: const BoxConstraints(minWidth: 48),
              child: Text(
                ask ? tr('允许', 'Allow') : tr('去设置', 'Settings'),
                textAlign: TextAlign.center,
                style: context.txt(
                  14,
                  weight: FontWeight.w600,
                  color: context.colors.primary,
                ),
              ),
            ),
    );
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: widget.d,
    builder: (context, _) {
      final d = widget.d;
      final env = d.env;
      final api = env['api'] as int? ?? 0;
      final notices = env['notices'] == true;
      final channelOff =
          env['channelBlocked'] == true || env['channelImportance'] == 0;
      final canNotify = notices && !channelOff;
      final live = LiveStatus(d);
      final liveLabel = tr('实时通知', 'Live Updates');
      final autoLabel = tr('后台自动感知', 'Auto-connect');
      return Column(
        crossAxisAlignment: CrossAxisAlignment.stretch,
        children: [
          if (api >= 31) ...[
            SectionHeader(tr('连接耳机', 'Connection')),
            Panel([
              _permission(
                context,
                Icons.near_me_outlined,
                tr('附近设备', 'Nearby devices'),
                tr('连接已配对的蓝牙耳机', 'Connect to paired earbuds'),
                granted: env['allowed'] == true,
                target: 'app',
                operation: 'authorize',
              ),
            ]),
          ],
          SectionHeader(tr('可选功能', 'Optional features')),
          Panel([
            _permission(
              context,
              Icons.notifications_outlined,
              tr('耳机通知', 'Earbud notifications'),
              live.supported && !canNotify
                  ? tr(
                      '电量、快捷操作与实时通知',
                      'Battery levels, quick actions and Live Updates',
                    )
                  : tr('查看电量，使用快捷操作', 'Battery levels and quick actions'),
              granted: canNotify,
              target: notices && channelOff ? 'channel' : 'notices',
              operation: !notices && api >= 33
                  ? 'authorizeNotifications'
                  : null,
            ),
            if (live.supported && canNotify) ...[
              row(
                context,
                Icons.view_day_outlined,
                liveLabel,
                detail: tr('在状态栏显示耳机动态', 'Show updates in the status bar'),
                tap: () => d.updateNotification(live: !d.liveEnabled),
                end: p.Switch(
                  semanticLabel: liveLabel,
                  value: d.liveEnabled,
                  onChanged: (v) => d.updateNotification(live: v),
                ),
              ),
              if (d.liveEnabled && !live.granted)
                row(
                  context,
                  Icons.verified_user_outlined,
                  live.permission,
                  tap: () => d.settings(live.target),
                ),
            ],
            row(
              context,
              Icons.sensors_rounded,
              autoLabel,
              detail: tr('在后台连接已授权的耳机', 'Reconnect in the background'),
              tap: () => d.setAutoConnect(!d.autoConnect),
              end: p.Switch(
                semanticLabel: autoLabel,
                value: d.autoConnect,
                onChanged: d.setAutoConnect,
              ),
            ),
          ]),
          hint(
            context,
            tr('稍后也可在设置中更改。', 'You can change these later in Settings.'),
          ),
        ],
      );
    },
  );
}
