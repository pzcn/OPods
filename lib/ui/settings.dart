import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import '../app_info.dart';
import '../device.dart';
import 'app_icons.dart';
import 'backup.dart';
import 'debug_settings.dart';
import 'diagnostics.dart';
import 'notification_actions.dart';
import 'notifications.dart';
import 'saved_devices.dart';
import 'shared.dart';
import 'theme.dart';

class SettingsPage extends StatelessWidget {
  const SettingsPage({super.key, required this.d, this.standalone = false});

  final bool standalone;

  final Devices d;

  @override
  Widget build(BuildContext context) {
    final api = d.env['api'] as int? ?? 0;
    final topInset = MediaQuery.paddingOf(context).top;
    final count = d.savedDevices.length;
    final alert = permissionAlert(d);

    void open(Widget page) {
      Navigator.of(context).push(MaterialPageRoute<void>(builder: (_) => page));
    }

    return SafeArea(
      top: false,
      bottom: false,
      child: Center(
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 600),
          child: ListView(
            padding: EdgeInsets.fromLTRB(
              16,
              topInset + 10,
              16,
              (standalone
                      ? MediaQuery.paddingOf(context).bottom
                      : d.floatingBar
                      ? p.NavigationDock.insetOf(context)
                      : 0) +
                  24,
            ),
            children: [
              Row(
                children: [
                  if (standalone)
                    const BackButton()
                  else
                    const SizedBox(width: 2),
                  Expanded(
                    child: FittedBox(
                      fit: BoxFit.scaleDown,
                      alignment: Alignment.centerLeft,
                      child: Text(
                        tr('设置', 'Settings'),
                        style: context
                            .txt(24, weight: FontWeight.w800)
                            .copyWith(letterSpacing: -.6),
                      ),
                    ),
                  ),
                ],
              ),
              SectionHeader(tr('外观', 'Appearance')),
              Panel([
                row(
                  context,
                  Icons.palette_outlined,
                  tr('主题', 'Theme'),
                  end: Row(
                    mainAxisSize: MainAxisSize.min,
                    children: [
                      SizedBox.square(
                        dimension: 28,
                        child: Center(
                          child: Badge(
                            smallSize: 20,
                            backgroundColor: context.colors.primary,
                          ),
                        ),
                      ),
                      const SizedBox(width: 6),
                      const p.DisclosureIndicator(),
                    ],
                  ),
                  tap: () => open(ThemePage(d: d)),
                ),
                AppIconSetting(d),
                choiceRow<String>(
                  context,
                  Icons.translate_rounded,
                  tr('语言', 'Language'),
                  d.language,
                  {
                    'system': tr('跟随系统', 'Follow system'),
                    'zh': '简体中文',
                    'en': 'English',
                  },
                  d.setLanguage,
                  inlineValue: true,
                ),
              ]),
              SectionHeader(tr('通知与提醒', 'Notifications & alerts')),
              Panel([
                row(
                  context,
                  Icons.sensors_rounded,
                  tr('灵动岛', 'Live Updates'),
                  value: api >= 36 && d.liveEnabled ? tr('已开启', 'On') : null,
                  tap: () => open(LiveNotificationSettingsPage(d: d)),
                ),
                row(
                  context,
                  Icons.notifications_active_outlined,
                  tr('通知栏', 'Notifications'),
                  tap: () => open(NotificationSettingsPage(d: d)),
                ),
                row(
                  context,
                  Icons.touch_app_outlined,
                  tr('快捷操作', 'Quick actions'),
                  tap: () => open(NotificationActionsPage(d: d)),
                ),
              ]),
              SectionHeader(tr('设备与连接', 'Devices & connections')),
              Panel([
                row(
                  context,
                  Icons.headphones_rounded,
                  tr('耳机管理', 'Manage earbuds'),
                  value: count == 0 ? null : tr('$count 副', '$count'),
                  tap: () => openSavedDevicesPage(context, d),
                ),
                row(
                  context,
                  Icons.bluetooth_connected_rounded,
                  tr('连接设置', 'Connection settings'),
                  tap: () => open(_ConnectionSettingsPage(d)),
                ),
                row(
                  context,
                  Icons.health_and_safety_outlined,
                  tr('权限与后台', 'Permissions & background'),
                  value: alert,
                  color: alert == null ? null : context.colors.error,
                  tap: () => open(DiagnosticsPage(d: d)),
                ),
              ]),
              SectionHeader(tr('其他', 'Other')),
              Panel([
                row(
                  context,
                  Icons.settings_backup_restore_rounded,
                  tr('备份与恢复', 'Backup and restore'),
                  tap: () => open(BackupPage(d)),
                ),
                row(
                  context,
                  Icons.info_outline_rounded,
                  tr('关于', 'About'),
                  value: d.appVersion,
                  tap: () => open(AboutPage(d: d)),
                ),
              ]),
            ],
          ),
        ),
      ),
    );
  }
}

class _ConnectionSettingsPage extends StatelessWidget {
  const _ConnectionSettingsPage(this.d);
  final Devices d;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final fast = d.env['fast'] == true;
      final autoTitle = tr('后台自动感知', 'Auto-connect');
      final fastTitle = tr('补充电量读数', 'Extra battery readings');
      return SettingsScaffold(
        title: tr('连接设置', 'Connection settings'),
        children: [
          Panel([
            row(
              context,
              Icons.sensors_rounded,
              autoTitle,
              tap: () => d.setAutoConnect(!d.autoConnect),
              end: p.Switch(
                semanticLabel: autoTitle,
                value: d.autoConnect,
                onChanged: d.setAutoConnect,
              ),
            ),
          ]),
          hint(
            context,
            tr(
              '在后台自动连接已授权的耳机。关闭后，打开应用仍会尝试连接。',
              'Connect to authorized earbuds in the background. OPods still tries to connect on launch when this is off.',
            ),
          ),
          const SizedBox(height: 8),
          Panel([
            row(
              context,
              Icons.battery_charging_full_rounded,
              fastTitle,
              tap: () => d.setFastPair(!fast),
              end: p.Switch(
                semanticLabel: fastTitle,
                value: fast,
                onChanged: d.setFastPair,
              ),
            ),
          ]),
          hint(
            context,
            tr(
              '通过快速配对服务补充耳机和充电盒电量，仅部分机型支持。',
              'Use Fast Pair for extra battery readings on supported earbuds and cases.',
            ),
          ),
        ],
      );
    },
  );
}

class AboutPage extends StatefulWidget {
  const AboutPage({super.key, required this.d});

  final Devices d;

  @override
  State<AboutPage> createState() => _AboutPageState();
}

class _AboutPageState extends State<AboutPage> {
  static const _unlockTaps = 7;
  int _taps = 0;
  DateTime? _lastTap;

  void _onVersionTap() {
    final now = DateTime.now();
    if (_lastTap == null ||
        now.difference(_lastTap!) > const Duration(seconds: 2)) {
      _taps = 1;
    } else {
      _taps++;
    }
    _lastTap = now;

    if (_taps >= _unlockTaps) {
      _taps = 0;
      ScaffoldMessenger.maybeOf(context)?.clearSnackBars();
      Navigator.of(context).push(
        MaterialPageRoute<void>(builder: (_) => DebugSettingsPage(d: widget.d)),
      );
      return;
    }

    if (_taps >= 4) {
      final remaining = _unlockTaps - _taps;
      ScaffoldMessenger.maybeOf(context)
        ?..clearSnackBars()
        ..showSnackBar(
          SnackBar(
            content: Text(
              tr(
                '再点击 $remaining 次打开调试设置',
                remaining == 1
                    ? 'Tap once more for debug settings'
                    : 'Tap $remaining more times for debug settings',
              ),
            ),
            duration: const Duration(milliseconds: 900),
          ),
        );
    }
  }

  static const _credits = [
    (
      Icons.desktop_windows_outlined,
      'HeyMelody for Windows',
      'swift-lee/heymelody-windows',
    ),
    (Icons.palette_outlined, 'Prism UI', 'chen08209/prism_ui'),
  ];

  Future<void> _open(String path) async {
    final url = 'https://github.com/$path';
    if (await widget.d.openGitHub(url) || !mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(
        SnackBar(
          content: Text(tr('无法打开链接', 'Unable to open link')),
          action: SnackBarAction(
            label: tr('复制链接', 'Copy link'),
            onPressed: () => Clipboard.setData(ClipboardData(text: url)),
          ),
        ),
      );
  }

  Widget _link(IconData icon, String title, String path, {String? detail}) {
    return row(
      context,
      icon,
      title,
      detail: detail,
      end: Icon(Icons.north_east_rounded, size: 17, color: context.faint),
      tap: () => _open(path),
    );
  }

  @override
  Widget build(BuildContext context) {
    final version = widget.d.appVersion;
    return SettingsScaffold(
      title: tr('关于', 'About'),
      extendBodyBehindAppBar: false,
      children: [
        _AboutHeader(
          version: version,
          onVersionTap: _onVersionTap,
          onLicenseTap: () => _open('$appRepository/blob/main/LICENSE'),
        ),
        Panel([
          _link(
            Icons.code_rounded,
            tr('项目主页', 'Project homepage'),
            appRepository,
            detail: appRepository,
          ),
          _link(
            Icons.chat_bubble_outline_rounded,
            tr('问题反馈', 'Report an issue'),
            '$appRepository/issues',
          ),
        ]),
        SectionHeader(tr('致谢', 'Credits'), top: 16),
        Panel([
          for (final (icon, title, path) in _credits) _link(icon, title, path),
        ]),
      ],
    );
  }
}

class _AboutHeader extends StatelessWidget {
  const _AboutHeader({
    required this.version,
    required this.onVersionTap,
    required this.onLicenseTap,
  });

  final String? version;
  final VoidCallback onVersionTap;
  final VoidCallback onLicenseTap;

  @override
  Widget build(BuildContext context) {
    final colors = context.colors;
    final badgeStyle = context.txt(13, weight: FontWeight.w600);
    const padding = EdgeInsets.symmetric(horizontal: 12, vertical: 5);
    return Padding(
      padding: const EdgeInsets.only(top: 8, bottom: 20),
      child: Column(
        children: [
          const ExcludeSemantics(
            child: DecoratedBox(
              decoration: ShapeDecoration(
                color: Color(0xff106b60),
                shape: RoundedSuperellipseBorder(
                  borderRadius: BorderRadius.all(Radius.circular(26)),
                ),
              ),
              child: CustomPaint(
                size: Size.square(88),
                painter: _AppMarkPainter(),
              ),
            ),
          ),
          const SizedBox(height: 14),
          Text(
            appName,
            style: context
                .txt(26, weight: FontWeight.w800)
                .copyWith(letterSpacing: -.6),
          ),
          const SizedBox(height: 4),
          Wrap(
            alignment: WrapAlignment.center,
            crossAxisAlignment: WrapCrossAlignment.center,
            spacing: 8,
            children: [
              p.PressSurface(
                onPressed: onVersionTap,
                fill: colors.primary,
                shape: p.AppShape.full,
                padding: padding,
                tapTarget: const Size(44, 44),
                child: DefaultTextStyle.merge(
                  style: badgeStyle.copyWith(color: colors.onPrimary),
                  child: Wrap(
                    alignment: WrapAlignment.center,
                    spacing: 6,
                    children: [
                      Text(tr('版本号', 'Version')),
                      if (version != null) Text(version!),
                    ],
                  ),
                ),
              ),
              Tooltip(
                message: tr(
                  '© PedroZ。可按 GPLv3 再分发，不提供担保。点击查看许可。',
                  '© PedroZ. Redistributable under GPLv3, without warranty. Tap to view the license.',
                ),
                child: p.PressSurface(
                  onPressed: onLicenseTap,
                  fill: context.card,
                  shape: p.AppShape.full,
                  padding: padding,
                  tapTarget: const Size(44, 44),
                  child: Row(
                    mainAxisSize: MainAxisSize.min,
                    spacing: 4,
                    children: [
                      Text(
                        appLicense,
                        style: badgeStyle.copyWith(color: context.faint),
                      ),
                      Icon(
                        Icons.north_east_rounded,
                        size: 14,
                        color: context.faint,
                      ),
                    ],
                  ),
                ),
              ),
            ],
          ),
          const SizedBox(height: 4),
          Text(
            tr('OPPO 与一加耳机伴侣', 'Companion for OPPO and OnePlus earbuds'),
            textAlign: TextAlign.center,
            style: context.txt(15, color: context.faint),
          ),
        ],
      ),
    );
  }
}

/// Launcher artwork from res/drawable/ic_opods.xml without the adaptive inset.
class _AppMarkPainter extends CustomPainter {
  const _AppMarkPainter();

  @override
  void paint(Canvas canvas, Size size) {
    canvas.translate(size.width / 2, size.height / 2);
    canvas.scale(size.width / 84);
    canvas.translate(-54, -54);
    final ring = Path()
      ..moveTo(74, 57)
      ..arcToPoint(
        const Offset(53, 33),
        radius: const Radius.circular(21),
        largeArc: true,
      );
    canvas.drawPath(
      ring,
      Paint()
        ..style = PaintingStyle.stroke
        ..color = const Color(0xffe1fff4)
        ..strokeWidth = 9
        ..strokeCap = StrokeCap.round,
    );
    canvas.drawCircle(
      const Offset(69, 39),
      7,
      Paint()..color = const Color(0xffa2f1ce),
    );
  }

  @override
  bool shouldRepaint(_AppMarkPainter oldDelegate) => false;
}
