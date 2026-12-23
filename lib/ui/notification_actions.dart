import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import '../device.dart';
import 'shared.dart';

Map<String, (String, IconData)> get _buttons => {
  'anc': (tr('降噪控制', 'Noise control'), Icons.graphic_eq_rounded),
  'game': (tr('低延迟', 'Low latency'), Icons.sports_esports_outlined),
  'spatial': (tr('空间音频', 'Spatial audio'), Icons.spatial_audio_rounded),
  'wind': (tr('抗风噪', 'Wind reduction'), Icons.air_rounded),
};

String? finderTitle(Devices d) => switch (d.visibleNotifActions) {
  ['silence', 'ring'] => tr('手机和耳机正在响铃', 'Phone and earbuds ringing'),
  ['silence'] => tr('手机正在响铃', 'Phone ringing'),
  ['ring'] => tr('耳机正在响铃', 'Earbuds ringing'),
  _ => null,
};

class NotificationButtons extends StatelessWidget {
  const NotificationButtons({
    super.key,
    required this.d,
    this.labels,
    this.onTap,
    this.accent,
  });
  final Devices d;
  final Map<String, String>? labels;
  final ValueChanged<String>? onTap;
  final Color? accent;

  @override
  Widget build(BuildContext context) {
    final color = accent ?? context.colors.primary;
    final buttons =
        labels ??
        {for (final id in d.visibleNotifActions) id: d.notifActionLabels[id]!};
    return Wrap(
      spacing: 8,
      runSpacing: 8,
      children: [
        for (final entry in buttons.entries)
          p.PressSurface(
            key: ValueKey('notifPreview.${entry.key}'),
            shape: p.AppShape.full,
            fill: color.withValues(alpha: context.dark ? .16 : .10),
            onPressed: onTap == null ? null : () => onTap!(entry.key),
            child: Padding(
              padding: EdgeInsets.symmetric(
                horizontal: 12,
                vertical: onTap == null ? 7 : 11,
              ),
              child: Text(
                entry.value,
                style: context.txt(13, weight: FontWeight.w600, color: color),
              ),
            ),
          ),
      ],
    );
  }
}

class NotificationActionsPage extends StatelessWidget {
  const NotificationActionsPage({super.key, required this.d});
  final Devices d;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final selected = d.notifActions;
      final others = _buttons.keys.where((id) => !selected.contains(id));
      final visible = d.visibleNotifActions;
      final finder = finderTitle(d);

      Widget tile(String id, {int? index}) {
        final (name, icon) = _buttons[id]!;
        final enabled = index != null;
        final detail = switch (true) {
          _ when finder != null => null,
          _ when !d.notifActionLabels.containsKey(id) => tr(
            '暂不可用',
            'Unavailable',
          ),
          _ when enabled && !visible.contains(id) => tr('备用', 'Standby'),
          _ => null,
        };
        return KeyedSubtree(
          key: ValueKey(id),
          child: row(
            context,
            icon,
            name,
            detail: detail,
            tap: () => d.toggleNotifAction(id),
            leading: index != null && selected.length > 1
                ? ReorderableDragStartListener(
                    key: ValueKey('notifDrag.$id'),
                    index: index,
                    child: p.SortHandle(index: index),
                  )
                : null,
            end: p.Switch(
              semanticLabel: name,
              value: enabled,
              onChanged: (_) => d.toggleNotifAction(id),
            ),
          ),
        );
      }

      return SettingsScaffold(
        title: tr('快捷操作', 'Quick actions'),
        actions: [
          p.IconButton(
            tooltip: tr('恢复默认设置', 'Reset to defaults'),
            onPressed: () =>
                d.updateNotification(actions: Devices.defaultNotifActions),
            icon: const Icon(Icons.restart_alt_rounded),
          ),
        ],
        children: [
          Panel([
            Row(
              children: [
                Icon(
                  Icons.notifications_none_rounded,
                  size: 20,
                  color: context.colors.primary,
                ),
                const SizedBox(width: 8),
                Expanded(
                  child: Text(
                    finder ?? tr('操作预览', 'Action preview'),
                    style: context.txt(15, weight: FontWeight.w700),
                  ),
                ),
                if (finder == null)
                  Expanded(
                    child: Text(
                      d.isCurrentDeviceOnline
                          ? d.displayModel
                          : tr('示例数据', 'Sample data'),
                      textAlign: TextAlign.end,
                      maxLines: 1,
                      overflow: TextOverflow.ellipsis,
                      style: context.txt(12, color: context.faint),
                    ),
                  ),
              ],
            ),
            const SizedBox(height: 14),
            if (visible.isNotEmpty)
              NotificationButtons(d: d)
            else
              Text(
                selected.isEmpty
                    ? tr('未选择快捷操作', 'No quick actions selected')
                    : tr('暂无可用操作', 'No available actions'),
                style: context.txt(14, color: context.faint),
              ),
            const SizedBox(height: 12),
            Text(
              tr(
                '通知栏与实时通知共用。查找时仅显示「停止响铃」。',
                'Shared by notifications and Live Updates. Only Stop ringing appears during a search.',
              ),
              style: context.txt(12.5, color: context.faint),
            ),
          ], inset: 16),
          if (selected.isNotEmpty) ...[
            SectionHeader(tr('显示顺序', 'Order')),
            Panel([
              ReorderableListView.builder(
                shrinkWrap: true,
                primary: false,
                padding: EdgeInsets.zero,
                physics: const NeverScrollableScrollPhysics(),
                buildDefaultDragHandles: false,
                itemCount: selected.length,
                itemBuilder: (_, index) => tile(selected[index], index: index),
                onReorderItem: (from, to) =>
                    d.moveNotifAction(selected[from], to - from),
              ),
            ]),
            if (selected.length > 1)
              hint(
                context,
                tr(
                  '拖动排序，显示前 3 个可用操作，多选的作为备用。',
                  'Drag to reorder. The first three available actions appear. Others stay on standby.',
                ),
              ),
          ],
          if (others.isNotEmpty) ...[
            SectionHeader(tr('未选择', 'None selected')),
            Panel([for (final id in others) tile(id)]),
          ],
        ],
      );
    },
  );
}
