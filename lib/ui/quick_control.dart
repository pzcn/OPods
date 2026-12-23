import 'package:material_ui/material_ui.dart';

import '../device.dart';
import '../i18n.dart';
import 'control_details.dart';
import 'shared.dart';
import 'task_window.dart';

// Launcher and tile IDs are independent of the firmware's actual control keys.
// Keep a busy control visible, but leave the decision to enable it to the UI.
String? _controlKey(Devices d, String target) {
  if (!d.isCurrentDeviceOnline ||
      d.device['verified'] != true ||
      d.device['ready'] == false) {
    return null;
  }
  final keys = switch (target) {
    'anc' => const ['anc'],
    'find' => const ['ring'],
    'game' => const ['game', 'gaming'],
    'spatial' => const ['spatial', 'surround'],
    'wind' => const ['wind'],
    _ => const <String>[],
  };
  for (final key in keys) {
    final current = d.value(key);
    if (current == null) continue;
    final choices = d.options(key);
    if (key == 'anc' || key == 'spatial') {
      if (choices.any((v) => v != current)) return key;
    } else if ((current == 0 || current == 1) &&
        choices.contains(1 - current)) {
      return key;
    }
  }
  return null;
}

/// Open the same controls as the Control tab without issuing a command.
/// An unavailable destination lets the launcher fall back to My earbuds.
Widget? quickControlPage(Devices d, String target) {
  final key = _controlKey(d, target);
  if (key == null) return null;
  return devicePageBody(d, d.displayModel, (ctx) {
    if (_controlKey(d, target) != key) {
      return [hint(ctx, tr('此功能暂不可用', 'This feature is unavailable'))];
    }
    if (key == 'anc') return [?noiseControlCard(ctx, d, d.displayControlKeys)];
    return [
      Panel([
        if (key == 'ring')
          taskRow(
            ctx,
            d,
            GuidedTask.ring,
            Icons.notifications_active_outlined,
            detail: d.value(key) == 1
                ? tr('正在响铃', 'Ringing')
                : tr('摘下双耳后响铃', 'Remove earbuds before ringing'),
          )
        else if (key == 'spatial')
          spatialControlRow(ctx, d)
        else
          feature(ctx, d, key),
        if (key == 'wind' && d.controls.containsKey('windPlus'))
          feature(ctx, d, 'windPlus'),
      ]),
    ];
  });
}
