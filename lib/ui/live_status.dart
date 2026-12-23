import 'package:material_ui/material_ui.dart';

import '../i18n.dart';
import '../app_info.dart';
import '../device.dart';
import 'shared.dart';

enum LiveBrandFamily {
  pixel,
  oppo,
  samsung,
  xiaomi,
  honor,
  vivo,
  huawei,
  other,
}

typedef LiveCompatibilityEntry = ({
  LiveBrandFamily family,
  String brand,
  String systemUi,
  String support,
  String note,
});

/// Permission, current visibility policy and the last system response are
/// separate. Even a promoted notification need not have a visible chip.
class LiveStatus {
  const LiveStatus(this._d);

  final Devices _d;

  bool get supported =>
      (_d.env['api'] as int? ?? 0) >= 36 && _d.env['liveSupported'] != false;

  bool get blocked =>
      supported &&
      (_d.env['notices'] == false ||
          _d.env['channelBlocked'] == true ||
          _d.env['channelImportance'] == 0 ||
          _d.env['channelImportance'] == 1 ||
          _d.env['promotable'] == false);

  LiveBrandFamily get brandFamily {
    final raw = (_d.env['brand'] as String? ?? '').toLowerCase();
    if (raw.isEmpty) return LiveBrandFamily.other;
    if (raw.contains('xiaomi') ||
        raw.contains('redmi') ||
        raw.contains('poco')) {
      return LiveBrandFamily.xiaomi;
    }
    if (raw.contains('honor')) return LiveBrandFamily.honor;
    if (raw.contains('huawei')) return LiveBrandFamily.huawei;
    if (raw.contains('oppo') ||
        raw.contains('oneplus') ||
        raw.contains('realme')) {
      return LiveBrandFamily.oppo;
    }
    if (raw.contains('vivo') || raw.contains('iqoo')) {
      return LiveBrandFamily.vivo;
    }
    if (raw.contains('samsung')) return LiveBrandFamily.samsung;
    if (raw.contains('google')) return LiveBrandFamily.pixel;
    return LiveBrandFamily.other;
  }

  /// Concise compatibility note tailored to the current phone's OEM ROM.
  String? get brandHint => switch (brandFamily) {
    LiveBrandFamily.xiaomi => tr(
      '小米 / Redmi（澎湃OS 3 超级岛）以焦点通知白名单为主，普通第三方应用的原生实时通知常被保留为普通通知；部分社区桥接工具需配合 Shizuku 才能上岛。',
      'Xiaomi HyperOS Super Island relies mainly on a Focus Notification allowlist. Third-party Android Live Updates often fall back to regular notifications; community bridge tools typically require Shizuku.',
    ),
    LiveBrandFamily.honor => tr(
      '荣耀（MagicOS 灵动胶囊）以 YOYO 建议与合作白名单为主，普通第三方应用的原生实时通知可能被系统保留为普通通知。',
      'Honor MagicOS Magic Capsule mainly supports YOYO and allowlisted partners, so third-party Android Live Updates may stay as regular notifications.',
    ),
    LiveBrandFamily.vivo => tr(
      'vivo / iQOO（OriginOS 原子岛）以厂商适配为主，国行版本对第三方原生实时通知的胶囊展示可能受限并回退为普通通知。',
      'vivo OriginOS Atomic Island focuses on vendor integrations, so third-party Android Live Updates may fall back to regular notifications.',
    ),
    LiveBrandFamily.oppo => tr(
      'OPPO / 一加（ColorOS 16 流体云）已接入 Android 16 原生实时通知；如未出现胶囊，请检查系统流体云及通知权限。',
      'ColorOS 16 / OxygenOS 16 integrates Android 16 Live Updates with Fluid Cloud / Live Alerts. Check system Fluid Cloud and notification settings if the chip does not appear.',
    ),
    LiveBrandFamily.samsung => tr(
      '三星（One UI 8 实时窗 / Now Bar）已接入 Android 16 实时通知；如未生效，请在「锁屏和 AOD → 实时窗」开启，部分版本还需在「开发者选项」中打开「为所有应用启用实时通知」。',
      'Samsung One UI 8 connects Now Bar to Android 16 Live Updates. Enable Now Bar in Lock screen & AOD settings; some builds also require “Live notifications for all apps” in Developer options.',
    ),
    LiveBrandFamily.huawei => tr(
      '华为 HarmonyOS 4.x 底层为 Android 12，不含 Android 16 实时通知接口，仅使用普通通知栏卡片。',
      'Huawei HarmonyOS 4.x is based on Android 12 and does not provide Android 16 Live Updates; regular notifications are used instead.',
    ),
    LiveBrandFamily.pixel => tr(
      'Pixel / 类原生 Android 16 原生支持实时通知，保持通知与「实时通知」权限开启即可显示状态栏胶囊与锁屏展开卡片。',
      'Pixel and stock Android 16 natively support Live Updates. Keep notifications and Live Updates permission enabled for status-bar chips and lock-screen cards.',
    ),
    LiveBrandFamily.other => null,
  };

  static List<LiveCompatibilityEntry> get compatibilityEntries => [
    (
      family: LiveBrandFamily.pixel,
      brand: tr('Pixel / 类原生', 'Pixel / AOSP'),
      systemUi: tr('实时通知', 'Live Updates'),
      support: tr('原生支持', 'Native'),
      note: tr(
        'Android 16 原生实现，开启通知与实时通知权限后可显示状态栏胶囊和锁屏卡片。',
        'Native Android 16 implementation. Enable notifications and Live Updates permission for status-bar chips and lock-screen cards.',
      ),
    ),
    (
      family: LiveBrandFamily.oppo,
      brand: tr('OPPO / 一加 / realme', 'OPPO / OnePlus / realme'),
      systemUi: tr('流体云（ColorOS 16）', 'Fluid Cloud / Live Alerts'),
      support: tr('已接入原生 API', 'Native API integrated'),
      note: tr(
        'ColorOS 16 流体云已对接 Android 16 实时通知；如未显示，请在系统流体云与通知设置中确认已放行。',
        'ColorOS 16 / OxygenOS 16 bridges Android 16 Live Updates into Fluid Cloud / Live Alerts. Verify system Fluid Cloud permissions if hidden.',
      ),
    ),
    (
      family: LiveBrandFamily.samsung,
      brand: tr('三星', 'Samsung'),
      systemUi: tr('实时窗 / Now Bar（One UI 8）', 'Now Bar (One UI 8)'),
      support: tr('支持（部分版本需手动开）', 'Supported (toggle may be needed)'),
      note: tr(
        'One UI 8 将 Now Bar 与 Android 16 实时通知打通；部分版本需在「开发者选项」中开启「为所有应用启用实时通知」。',
        'One UI 8 links Now Bar with Android 16 Live Updates. Some builds require enabling “Live notifications for all apps” in Developer options.',
      ),
    ),
    (
      family: LiveBrandFamily.xiaomi,
      brand: tr('小米 / Redmi', 'Xiaomi / Redmi'),
      systemUi: tr('超级岛（澎湃OS 3）', 'Super Island (HyperOS 3)'),
      support: tr('受白名单限制', 'Allowlist restricted'),
      note: tr(
        '超级岛主要走焦点通知白名单，普通第三方原生实时通知常被降级为普通通知；部分社区桥接工具需配合 Shizuku 才能上岛。',
        'Super Island relies on a Focus Notification allowlist, so third-party Live Updates often stay as regular notifications. Community bridge tools typically need Shizuku.',
      ),
    ),
    (
      family: LiveBrandFamily.honor,
      brand: tr('荣耀', 'Honor'),
      systemUi: tr('灵动胶囊（MagicOS 10）', 'Magic Capsule (MagicOS 10)'),
      support: tr('受白名单限制', 'Allowlist restricted'),
      note: tr(
        '灵动胶囊深度绑定 YOYO 建议与合作白名单，普通第三方应用的原生实时通知通常会保留为普通通知。',
        'Magic Capsule is tied to YOYO Suggestions and partner allowlists; third-party Live Updates usually remain standard notifications.',
      ),
    ),
    (
      family: LiveBrandFamily.vivo,
      brand: tr('vivo / iQOO', 'vivo / iQOO'),
      systemUi: tr('原子岛（OriginOS 6）', 'Atomic Island (OriginOS 6)'),
      support: tr('兼容性受限', 'Limited'),
      note: tr(
        '原子岛以厂商开放接口为主，国行 OriginOS 对第三方原生实时通知的胶囊展示较为受限，通常回退为普通通知。',
        'Atomic Island relies primarily on vendor SDKs; Chinese OriginOS builds rarely promote third-party Android Live Updates into island chips.',
      ),
    ),
    (
      family: LiveBrandFamily.huawei,
      brand: tr('华为', 'Huawei'),
      systemUi: tr('实况窗（HarmonyOS）', 'Live Window (HarmonyOS)'),
      support: tr('不支持原生 API', 'Not supported'),
      note: tr(
        'HarmonyOS 4.x 底层为 Android 12，不含 Android 16 实时通知接口，设置中会自动隐藏此入口并保留普通通知栏。',
        'HarmonyOS 4.x is based on Android 12 without Android 16 Live Updates. This menu stays hidden and standard notifications are used.',
      ),
    ),
  ];

  String get promotionPermission => switch (_d.env['promotable']) {
    true => tr('已允许', 'Allowed'),
    false => tr('未允许实时通知', 'Live Updates not allowed'),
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
      '通知格式不符合实时通知要求',
      'Notification format is ineligible for Live Updates',
    ),
    'promoted': tr('已提升为实时通知', 'Promoted to a Live Update'),
    'standard': tr('系统保留为普通通知', 'Kept as a regular notification'),
    'unknown': tr('未能确认系统处理结果', 'System result unavailable'),
  };

  String? get status {
    if (!supported) {
      return (_d.env['api'] as int? ?? 0) < 36
          ? tr('需要 Android 16 及以上', 'Requires Android 16 or later')
          : tr(
              '当前系统不支持原生实时通知',
              'Android Live Updates are not supported on this device',
            );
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
