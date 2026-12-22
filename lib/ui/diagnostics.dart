import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import '../device.dart';
import 'live_status.dart';
import 'shared.dart';

Map<String, String> get _states => {
  'requested': tr(
    '收到系统事件，已请求启动服务',
    'System event received. Service requested.',
  ),
  'connecting': tr('后台服务已启动，正在连接耳机', 'Background service started. Connecting…'),
  'ready': tr('已完成耳机握手', 'Earbud handshake complete'),
  'disabled': tr('自动感知已关闭', 'Auto-connect disabled'),
  'other': tr('当时选中了另一副耳机', 'Other earbuds were selected'),
  'busy': tr('已有耳机会话，未重复连接', 'An earbud session was already active'),
  'preview': tr('模拟预览中，已跳过', 'Skipped during demo'),
  'skipped': tr('连接条件已变化，已跳过', 'Skipped as connection conditions changed'),
  'switched': tr('已切换连接', 'Switched devices'),
  'interrupted': tr('连接完成前已停止', 'Stopped before connection completed'),
  'permission': tr('缺少附近设备权限', 'Nearby devices permission missing'),
  'startFailed': tr(
    '未能启动后台服务，请检查后台限制',
    'Could not start service. Check background restrictions.',
  ),
  'bluetooth': tr('蓝牙已关闭或配对不可用', 'Bluetooth off or pairing unavailable'),
  'socket': tr(
    '控制通道连接失败，请检查是否有其他耳机应用占用',
    'Control channel failed. Close any other earbud apps and try again.',
  ),
  'handshake': tr(
    '控制通道已打开，耳机握手未完成',
    'Control channel opened but handshake incomplete',
  ),
  'failed': tr('服务运行异常', 'Service error'),
};

String _time(Object? value) {
  if (value is! int) return tr('暂无记录', 'No records');
  final t = DateTime.fromMillisecondsSinceEpoch(value);
  String two(int n) => n.toString().padLeft(2, '0');
  return '${t.year}-${two(t.month)}-${two(t.day)}  ${two(t.hour)}:${two(t.minute)}:${two(t.second)}';
}

/// Report only known problems, without warning about unused features.
String? permissionAlert(Devices d) {
  if (d.mock) return null;
  final env = d.env;
  final live = LiveStatus(d);
  if (env['allowed'] == false) return tr('需要授权', 'Access needed');
  if (env['notices'] == false ||
      env['channelBlocked'] == true ||
      env['channelImportance'] == 0) {
    return tr('通知已关闭', 'Notifications off');
  }
  if (live.supported &&
      d.liveEnabled &&
      (env['promotable'] == false || env['channelImportance'] == 1)) {
    return tr('检查实时更新', 'Check Live Updates');
  }
  final saved = d.selectedSavedDevice;
  if (d.autoConnect && saved != null) {
    if (env['restricted'] == true) return tr('后台受限', 'Restricted');
    if (d.companionSupported) {
      if (saved['companion'] == false) {
        return tr('待绑定', 'Not linked');
      }
      if (env['registered'] == false) return tr('监听失败', 'Monitoring failed');
    }
  }
  return null;
}

class ConnectionSettingsPage extends StatefulWidget {
  const ConnectionSettingsPage({super.key, required this.d});
  final Devices d;

  @override
  State<ConnectionSettingsPage> createState() => _ConnectionSettingsPageState();
}

class _ConnectionSettingsPageState extends State<ConnectionSettingsPage> {
  Devices get d => widget.d;

  @override
  void initState() {
    super.initState();
    d.request('status');
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final env = d.env;
      final fast = env['fast'] == true;
      final autoTitle = tr('后台自动感知', 'Auto-connect');
      final fastTitle = tr('补充电量读数', 'Extra battery readings');
      final api = env['api'] as int? ?? 0;
      final allowed = env['allowed'] == true;
      final enabled = env['enabled'] == true;
      final saved = d.selectedSavedDevice;
      final bound = saved?['companion'] == true;
      final supported = d.companionSupported;
      final notices = env['notices'] == true;
      final blocked =
          env['channelBlocked'] == true || env['channelImportance'] == 0;
      final live = LiveStatus(d);
      final minimum = live.supported && env['channelImportance'] == 1;
      final restricted = env['restricted'] == true;
      final record = env['presence'] as Data? ?? const {};
      final warning = context.colors.error;
      final name = saved == null
          ? tr('未选择耳机', 'No earbuds selected')
          : savedEarbudName(saved);
      final summary = switch (true) {
        _ when d.mock => tr(
          '模拟预览不会触发真实耳机连接',
          'Demo mode does not connect to real earbuds',
        ),
        _ when !allowed => tr('请允许访问附近设备', 'Allow Nearby devices access'),
        _ when !enabled => tr('请先打开蓝牙', 'Turn on Bluetooth'),
        _ when saved == null => tr('请添加已配对的耳机', 'Add paired earbuds'),
        _ when !supported => tr(
          '系统不支持伴随感知，可打开应用连接',
          'Companion detection unavailable. Open the app to connect.',
        ),
        _ when !d.autoConnect => tr('后台自动感知已关闭', 'Auto-connect is off'),
        _ when !bound => tr(
          '请为当前耳机授权伴随设备绑定',
          'Allow companion device association for these earbuds',
        ),
        _ when env['registered'] == false => tr(
          '系统未接受监听请求',
          'The system rejected the monitoring request',
        ),
        _ when restricted => tr(
          '系统限制了后台运行',
          'Background activity is restricted',
        ),
        _ when !notices || blocked => tr(
          '通知已关闭，无法从通知栏判断连接状态',
          'Notifications are off. Connection status is hidden in the notification shade.',
        ),
        _ => tr('可测试锁屏重连', 'Ready to test reconnecting with the screen locked'),
      };
      return SettingsScaffold(
        title: tr('连接与后台', 'Connections & background'),
        actions: [
          p.IconButton(
            tooltip: tr('刷新诊断', 'Refresh diagnostics'),
            onPressed: () => d.request('status'),
            icon: const Icon(Icons.refresh_rounded),
          ),
        ],
        children: [
          Panel([
            row(
              context,
              Icons.sensors_rounded,
              autoTitle,
              detail: d.autoConnect
                  ? tr(
                      '在后台连接已授权的耳机',
                      'Connect to linked earbuds in the background',
                    )
                  : tr('打开应用时仍会尝试连接', 'OPods still tries to connect on launch'),
              tap: () => d.setAutoConnect(!d.autoConnect),
              end: p.Switch(
                semanticLabel: autoTitle,
                value: d.autoConnect,
                onChanged: d.setAutoConnect,
              ),
            ),
            row(
              context,
              Icons.battery_charging_full_rounded,
              fastTitle,
              detail: tr(
                '通过快速配对获取，限部分机型',
                'Use Fast Pair on supported earbuds and cases',
              ),
              tap: () => d.setFastPair(!fast),
              end: p.Switch(
                semanticLabel: fastTitle,
                value: fast,
                onChanged: d.setFastPair,
              ),
            ),
          ]),
          if (d.problem != null) hint(context, d.problem!),
          SectionHeader(tr('连接诊断', 'Connection diagnostics')),
          Panel([
            row(
              context,
              Icons.earbuds_outlined,
              name,
              detail: summary,
              tap: saved == null ? () => chooseDevice(context, d) : null,
            ),
            if (api >= 31)
              row(
                context,
                Icons.near_me_outlined,
                tr('附近设备', 'Nearby devices'),
                detail: allowed
                    ? tr('已允许', 'Allowed')
                    : tr('未允许', 'Not allowed'),
                color: allowed ? null : warning,
                tap: () => d.settings('app'),
              ),
            row(
              context,
              Icons.bluetooth_rounded,
              tr('系统蓝牙', 'Bluetooth'),
              detail: !allowed
                  ? tr('待授权后检测', 'Waiting for permission')
                  : enabled
                  ? tr('已打开', 'On')
                  : tr('已关闭', 'Off'),
              tap: () => d.settings('bluetooth'),
            ),
            row(
              context,
              Icons.link_rounded,
              tr('伴随设备绑定', 'Companion device'),
              detail: !supported
                  ? tr('需要 Android 12 及以上', 'Requires Android 12 or later')
                  : saved == null
                  ? tr('未添加耳机', 'No earbuds added')
                  : bound
                  ? tr('已绑定', 'Associated')
                  : tr('未绑定', 'Not associated'),
              tap: !supported || bound
                  ? null
                  : () {
                      if (!allowed) {
                        d.settings('app');
                        return;
                      }
                      if (!enabled) {
                        d.settings('bluetooth');
                        return;
                      }
                      if (saved == null) {
                        chooseDevice(context, d);
                        return;
                      }
                      d.associateCompanion(saved['address'] as String);
                    },
            ),
            if (supported && bound && d.autoConnect)
              row(
                context,
                Icons.sensors_rounded,
                tr('系统监听状态', 'System monitoring'),
                detail: switch (env['registered']) {
                  true => tr('已注册', 'Registered'),
                  false => tr('注册失败', 'Registration failed'),
                  _ => tr('状态未知', 'Unknown status'),
                },
                color: env['registered'] == false ? warning : null,
                tap: env['registered'] == true
                    ? null
                    : () => d.request('companionSync'),
              ),
          ]),
          SectionHeader(tr('电池与后台', 'Battery and background')),
          Panel([
            row(
              context,
              Icons.settings_applications_outlined,
              tr('后台运行限制', 'Background restrictions'),
              detail: env['restricted'] == null
                  ? tr('当前系统无法检测', 'Unavailable on this system')
                  : restricted
                  ? tr('已限制', 'Restricted')
                  : tr('未受限', 'Unrestricted'),
              color: restricted ? warning : null,
              tap: () => d.settings('app'),
            ),
            row(
              context,
              Icons.battery_saver_outlined,
              tr('电池优化', 'Battery optimization'),
              detail: switch (env['batteryExempt']) {
                true => tr('已豁免', 'Exempt'),
                false => tr('未豁免', 'Not exempt'),
                _ => tr('当前系统无法检测', 'Unavailable on this system'),
              },
              tap: () => d.settings('battery'),
            ),
            row(
              context,
              Icons.power_settings_new_rounded,
              tr('厂商自启动管理', 'Auto-start settings'),
              tap: () => d.settings('app'),
            ),
          ]),
          SectionHeader(tr('通知与灵动岛', 'Notifications and Live Updates')),
          Panel([
            row(
              context,
              Icons.notifications_outlined,
              tr('耳机通知', 'Earbud notifications'),
              detail: !notices
                  ? tr('应用通知已关闭', 'App notifications are off')
                  : blocked
                  ? tr('耳机监控通知渠道已关闭', 'Earbud monitoring channel is off')
                  : minimum
                  ? tr(
                      '通知重要性过低，无法显示实时更新',
                      'Notification importance is too low for Live Updates',
                    )
                  : tr('已允许', 'Allowed'),
              color: !notices || blocked || minimum ? warning : null,
              tap: () => d.settings(
                notices && (blocked || minimum) ? 'channel' : 'notices',
              ),
            ),
            row(
              context,
              Icons.view_day_outlined,
              tr('灵动岛权限', 'Live Updates permission'),
              detail: live.supported ? live.promotionPermission : live.status,
              color:
                  live.supported && d.liveEnabled && env['promotable'] == false
                  ? warning
                  : null,
              tap: live.supported ? () => d.settings('live') : null,
            ),
            ?live.history(context),
          ]),
          if (supported && saved != null) ...[
            SectionHeader(
              tr('当前耳机的后台记录', 'Background activity for these earbuds'),
            ),
            Panel([
              row(
                context,
                Icons.schedule_rounded,
                tr('最近系统唤醒', 'Last system wake-up'),
                detail: _time(record['wake']),
              ),
              row(
                context,
                Icons.sync_rounded,
                tr('最近处理结果', 'Last result'),
                detail: _states[record['state']] ?? tr('暂无记录', 'No records'),
              ),
              row(
                context,
                Icons.history_rounded,
                tr('最近连接失败', 'Last connection failure'),
                detail: record['failedAt'] == null
                    ? tr('暂无记录', 'No records')
                    : "${_time(record['failedAt'])}\n${_states[record['failure']] ?? tr('原因未知', 'Unknown reason')}",
              ),
            ]),
          ],
        ],
      );
    },
  );
}
