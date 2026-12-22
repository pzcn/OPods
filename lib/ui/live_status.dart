import 'package:material_ui/material_ui.dart';

import '../i18n.dart';
import '../app_info.dart';
import '../device.dart';
import 'shared.dart';

/// Permission, current visibility policy and the last system response are
/// separate. Even a promoted notification need not have a visible chip.
class LiveStatus {
  const LiveStatus(this._d);

  final Devices _d;

  bool get supported => (_d.env['api'] as int? ?? 0) >= 36;

  String get promotionPermission => switch (_d.env['promotable']) {
    true => tr('已允许', 'Allowed'),
    false => tr('未允许实时更新', 'Live Updates not allowed'),
    _ => tr('等待系统确认', 'Waiting for system confirmation'),
  };

  (String, String, bool) get _access => switch (_d.env) {
    {'notices': false} => (
      'notices',
      tr('应用通知已关闭', 'App notifications are off'),
      false,
    ),
    {'channelBlocked': true} || {'channelImportance': 0} => (
      'channel',
      tr('耳机通知渠道已关闭', 'Earbud notification channel is off'),
      false,
    ),
    {'channelImportance': 1} => (
      'channel',
      tr('通知重要性过低', 'Notification importance is too low'),
      false,
    ),
    _ => ('live', promotionPermission, _d.env['promotable'] == true),
  };

  String get target => _access.$1;
  String get permission => _access.$2;
  bool get granted => supported && _access.$3;

  static Map<String, String> get _results => {
    'pending': tr('等待系统确认', 'Waiting for system confirmation'),
    'invalid': tr(
      '通知格式不符合实时更新要求',
      'Notification format is ineligible for Live Updates',
    ),
    'promoted': tr('已提升为实时通知', 'Promoted to a Live Update'),
    'standard': tr('系统保留为普通通知', 'Kept as a regular notification'),
    'unknown': tr('未能确认系统处理结果', 'System result unavailable'),
  };

  String? get status {
    if (!supported) {
      return tr('需要 Android 16 及以上', 'Requires Android 16 or later');
    }
    if (!_d.liveEnabled) return null;
    if (!granted) return tr('请检查系统权限', 'Check system permissions');
    if (_d.mock) return tr('模拟设备仅供预览', 'Demo device for preview only');
    final state = _d.env['liveStatus'];
    return _results[state] ??
        switch (state) {
          'inApp' => (isEnglish ? 'Hidden in $appName' : '在 $appName 内隐藏'),
          'screenOff' => tr('息屏时隐藏', 'Hidden while screen is off'),
          'waiting' => tr('等待触发提醒', 'Waiting for an alert'),
          _ when _d.isCurrentDeviceWorking => tr(
            '正在连接耳机',
            'Connecting earbuds',
          ),
          _ when !_d.isCurrentDeviceOnline => tr(
            '等待连接耳机',
            'Waiting for earbuds',
          ),
          _ when _d.liveOptions.enabled('hideInApp') =>
            (isEnglish ? 'Hidden in $appName' : '在 $appName 内隐藏'),
          _ => tr('等待触发提醒', 'Waiting for an alert'),
        };
  }

  Widget? history(BuildContext context) {
    final at = _d.env['liveLastAt'];
    final result = _results[_d.env['liveLastStatus']];
    if (!supported || result == null || at is! int || at <= 0) return null;
    final t = DateTime.fromMillisecondsSinceEpoch(at);
    String two(int n) => n.toString().padLeft(2, '0');
    final time = '${two(t.hour)}:${two(t.minute)}:${two(t.second)}';
    final date = DateUtils.isSameDay(t, DateTime.now())
        ? ''
        : (isEnglish ? '${t.month}/${t.day} ' : '${t.month}月${t.day}日 ');
    return row(
      context,
      Icons.history_rounded,
      tr('最近一次请求', 'Last request'),
      detail: '$date$time · $result',
    );
  }
}
