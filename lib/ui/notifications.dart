import 'package:material_ui/material_ui.dart';
import 'kit/ui.dart';

import '../i18n.dart';
import '../device.dart';
import 'notification_preview.dart';
import 'shared.dart';

export 'live_notifications.dart' show LiveNotificationSettingsPage;

class NotificationSettingsPage extends StatelessWidget {
  const NotificationSettingsPage({super.key, required this.d});

  final Devices d;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      return SettingsScaffold(
        title: tr('通知栏', 'Notifications'),
        actions: [
          UiIconButton(
            tooltip: tr('恢复默认设置', 'Reset to defaults'),
            onPressed: d.resetNotifications,
            icon: const Icon(Icons.restart_alt_rounded),
          ),
        ],
        children: [
          Panel([
            _previewHeader(
              context,
              Icons.notifications_active_outlined,
              tr('通知预览', 'Notification preview'),
              d.isCurrentDeviceOnline ? d.displayModel : null,
            ),
            const SizedBox(height: 12),
            NotificationPreview(d: d),
          ], inset: 14),
          SectionHeader(tr('通知内容', 'Content')),
          Panel([
            _contentSwitch(
              context,
              icon: Icons.title_rounded,
              title: tr('降噪控制（标题）', 'Noise control in title'),
              value: d.notifTitleAnc,
              onChanged: (v) => d.updateNotification(titleAnc: v),
            ),
            _contentSwitch(
              context,
              icon: Icons.graphic_eq_rounded,
              title: tr('降噪控制（正文）', 'Noise control in body'),
              value: d.notifAnc,
              onChanged: (v) => d.updateNotification(anc: v),
            ),
            _contentSwitch(
              context,
              icon: Icons.earbuds_outlined,
              title: tr('左右耳电量', 'Earbud batteries'),
              value: d.notifBuds,
              onChanged: (v) => d.updateNotification(buds: v),
            ),
            _contentSwitch(
              context,
              icon: Icons.headphones_rounded,
              title: tr('充电盒电量', 'Case battery'),
              value: d.notifCase,
              onChanged: (v) => d.updateNotification(caseBattery: v),
            ),
            _contentSwitch(
              context,
              icon: Icons.hearing_rounded,
              title: tr('佩戴与充电状态', 'Wear and charging status'),
              value: d.notifWear,
              onChanged: (v) => d.updateNotification(wear: v),
            ),
            _contentSwitch(
              context,
              icon: Icons.hd_outlined,
              title: tr('蓝牙音频编码', 'Bluetooth codec'),
              value: d.notifCodec,
              onChanged: (v) => d.updateNotification(codec: v),
            ),
            _contentSwitch(
              context,
              icon: Icons.linear_scale_rounded,
              title: tr('电量进度条', 'Battery bar'),
              value: d.notifProgress,
              onChanged: (v) => d.updateNotification(progress: v),
            ),
          ]),
          SectionHeader(tr('提醒与系统设置', 'Alerts and system')),
          Panel([
            row(
              context,
              Icons.battery_alert_rounded,
              tr('低电量提醒', 'Low battery alert'),
              tap: () => d.updateNotification(low: !d.lowAlert),
              end: UiSwitch(
                semanticLabel: tr('低电量提醒', 'Low battery alert'),
                value: d.lowAlert,
                onChanged: (v) => d.updateNotification(low: v),
              ),
            ),
            if (d.lowAlert)
              Padding(
                padding: const EdgeInsets.fromLTRB(16, 2, 16, 14),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Row(
                      children: [
                        Expanded(
                          child: Text(
                            tr('提醒电量', 'Alert level'),
                            maxLines: 1,
                            overflow: TextOverflow.ellipsis,
                            style: context.txt(
                              13,
                              weight: FontWeight.w600,
                              color: context.faint,
                            ),
                          ),
                        ),
                        Text(
                          '${d.lowThreshold}%',
                          style: context.txt(
                            13.5,
                            weight: FontWeight.w700,
                            color: context.colors.primary,
                          ),
                        ),
                      ],
                    ),
                    const SizedBox(height: 6),
                    UiSlider(
                      min: 10,
                      max: 30,
                      divisions: 4,
                      value: d.lowThreshold.toDouble(),
                      label: '${d.lowThreshold}%',
                      onPreview: (v) =>
                          d.updateNotification(lowThreshold: v.round()),
                      onCommit: (v) =>
                          d.updateNotification(lowThreshold: v.round()),
                    ),
                    Padding(
                      padding: const EdgeInsets.symmetric(horizontal: 4),
                      child: Row(
                        children: [
                          for (final (i, mark) in const [
                            10,
                            15,
                            20,
                            25,
                            30,
                          ].indexed)
                            Expanded(
                              flex: i == 0 || i == 4 ? 1 : 2,
                              child: UiPressSurface(
                                fill: Colors.transparent,
                                shape: UiShape.all(8),
                                onPressed: () =>
                                    d.updateNotification(lowThreshold: mark),
                                child: Padding(
                                  padding: const EdgeInsets.symmetric(
                                    vertical: 4,
                                  ),
                                  child: Align(
                                    alignment: i == 0
                                        ? Alignment.centerLeft
                                        : i == 4
                                        ? Alignment.centerRight
                                        : Alignment.center,
                                    child: FittedBox(
                                      fit: BoxFit.scaleDown,
                                      child: Text(
                                        '$mark%',
                                        maxLines: 1,
                                        style: context.txt(
                                          11.5,
                                          weight: d.lowThreshold == mark
                                              ? FontWeight.w700
                                              : FontWeight.w500,
                                          color: d.lowThreshold == mark
                                              ? context.colors.primary
                                              : context.faint,
                                        ),
                                      ),
                                    ),
                                  ),
                                ),
                              ),
                            ),
                        ],
                      ),
                    ),
                  ],
                ),
              ),
            const Padding(
              padding: EdgeInsets.symmetric(horizontal: 16),
              child: UiDivider(height: 1),
            ),
            row(
              context,
              Icons.notification_important_outlined,
              tr('耳机掉落提醒', 'Earbud drop alert'),
              tap: () => d.updateNotification(fallAlert: !d.fallAlert),
              end: UiSwitch(
                semanticLabel: tr('耳机掉落提醒', 'Earbud drop alert'),
                value: d.fallAlert,
                onChanged: (v) => d.updateNotification(fallAlert: v),
              ),
            ),
            const Padding(
              padding: EdgeInsets.symmetric(horizontal: 16),
              child: UiDivider(height: 1),
            ),
            row(
              context,
              Icons.accessibility_new_rounded,
              tr('颈椎健康提醒', 'Cervical posture alerts'),
              tap: () => d.updateNotification(postureAlert: !d.postureAlert),
              end: UiSwitch(
                semanticLabel: tr('颈椎健康提醒', 'Cervical posture alerts'),
                value: d.postureAlert,
                onChanged: (v) => d.updateNotification(postureAlert: v),
              ),
            ),
            const Padding(
              padding: EdgeInsets.symmetric(horizontal: 16),
              child: UiDivider(height: 1),
            ),
            row(
              context,
              Icons.notifications_outlined,
              tr('系统通知设置', 'System notifications'),
              tap: () => d.settings('notices'),
            ),
          ]),
        ],
      );
    },
  );

  Widget _contentSwitch(
    BuildContext context, {
    required IconData icon,
    required String title,
    required bool value,
    required ValueChanged<bool> onChanged,
  }) => row(
    context,
    icon,
    title,
    tap: () => onChanged(!value),
    end: UiSwitch(semanticLabel: title, value: value, onChanged: onChanged),
  );
}

Widget _previewHeader(
  BuildContext context,
  IconData icon,
  String title,
  String? model,
) {
  final colors = context.colors;
  return UiListRow(
    padding: EdgeInsets.zero,
    minVerticalPadding: 0,
    horizontalTitleGap: 12,
    leading: SizedBox.square(
      dimension: 36,
      child: UiSurface(
        color: colors.primaryContainer,
        shape: UiShape.all(12),
        child: Icon(icon, size: 20, color: colors.onPrimaryContainer),
      ),
    ),
    title: Text(title, style: context.txt(15, weight: FontWeight.w700)),
    subtitle: Text(
      model ?? tr('使用示例数据', 'Using sample data'),
      maxLines: 1,
      overflow: TextOverflow.ellipsis,
    ),
  );
}
