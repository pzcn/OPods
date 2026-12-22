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
    '控制通道连接失败，请关闭其他耳机应用后重试',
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

bool _channelBlocked(Data env) =>
    env['channelBlocked'] == true || env['channelImportance'] == 0;

bool _liveBlocked(Devices d) =>
    LiveStatus(d).supported &&
    d.liveEnabled &&
    (d.env['promotable'] == false || d.env['channelImportance'] == 1);

/// Report only known problems, without warning about unused features.
String? permissionAlert(Devices d) {
  if (d.mock) return null;
  final env = d.env;
  if (env['allowed'] == false) return tr('需要授权', 'Access needed');
  if (env['notices'] == false || _channelBlocked(env)) {
    return tr('通知已关闭', 'Notifications off');
  }
  if (_liveBlocked(d)) return tr('检查实时更新', 'Check Live Updates');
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
      final saved = d.selectedSavedDevice;
      final bound = saved?['companion'] == true;
      final monitor =
          d.companionSupported &&
          d.autoConnect &&
          saved != null &&
          allowed &&
          env['enabled'] == true;
      final noticesOff = env['notices'] == false;
      final blocked = _channelBlocked(env);
      final live = LiveStatus(d);
      final warning = context.colors.error;
      final unknown = tr('未知', 'Unknown');
      final granted = tr('已允许', 'Allowed');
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
                  ? tr('在后台连接已授权的耳机', 'Reconnect in the background')
                  : tr('打开应用时仍会尝试连接', 'Still tries on launch'),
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
              detail: tr('通过快速配对获取，限部分机型', 'Via Fast Pair where supported'),
              tap: () => d.setFastPair(!fast),
              end: p.Switch(
                semanticLabel: fastTitle,
                value: fast,
                onChanged: d.setFastPair,
              ),
            ),
          ]),
          if (d.problem != null) hint(context, d.problem!),
          SectionHeader(tr('系统权限', 'System permissions')),
          Panel([
            if (api >= 31)
              row(
                context,
                Icons.near_me_outlined,
                tr('附近设备', 'Nearby devices'),
                value: switch (env['allowed']) {
                  true => granted,
                  false => tr('未允许', 'Not allowed'),
                  _ => unknown,
                },
                color: env['allowed'] == false ? warning : null,
                tap: () => d.settings('app'),
              ),
            if (allowed && env['enabled'] == false)
              row(
                context,
                Icons.bluetooth_disabled_rounded,
                tr('系统蓝牙', 'Bluetooth'),
                value: tr('已关闭', 'Off'),
                color: warning,
                tap: () => d.settings('bluetooth'),
              )
            else if (monitor && !bound)
              _companionRow(context, saved)
            else if (monitor && env['registered'] == false)
              row(
                context,
                Icons.sensors_off_rounded,
                tr('后台监听失败', 'Monitoring failed'),
                value: tr('重试', 'Retry'),
                color: warning,
                tap: () => d.request('companionSync'),
              ),
            row(
              context,
              Icons.notifications_outlined,
              tr('耳机通知', 'Earbud notifications'),
              value: switch (env['notices']) {
                false => tr('已关闭', 'Off'),
                _ when blocked => tr('渠道已关闭', 'Channel off'),
                true => granted,
                _ => unknown,
              },
              color: noticesOff || blocked ? warning : null,
              tap: () =>
                  d.settings(!noticesOff && blocked ? 'channel' : 'notices'),
            ),
            if (!noticesOff && !blocked && _liveBlocked(d))
              row(
                context,
                Icons.view_day_outlined,
                tr('实时更新', 'Live Updates'),
                value: live.target == 'channel'
                    ? tr('重要性过低', 'Importance too low')
                    : tr('未允许', 'Not allowed'),
                color: warning,
                tap: () => d.settings(live.target),
              ),
            row(
              context,
              Icons.settings_applications_outlined,
              tr('后台运行', 'Background activity'),
              value: switch (env['restricted']) {
                true => tr('已限制', 'Restricted'),
                false => tr('未受限', 'Unrestricted'),
                _ => null,
              },
              color: env['restricted'] == true && d.autoConnect && saved != null
                  ? warning
                  : null,
              tap: () => d.settings('app'),
            ),
            row(
              context,
              Icons.battery_saver_outlined,
              tr('电池优化', 'Battery optimization'),
              value: switch (env['batteryExempt']) {
                true => tr('已豁免', 'Exempt'),
                false => tr('未豁免', 'Not exempt'),
                _ => null,
              },
              tap: () => d.settings('battery'),
            ),
          ]),
          const SizedBox(height: 16),
          Panel([
            if (saved == null && !d.mock)
              row(
                context,
                Icons.add_rounded,
                tr('添加耳机', 'Add earbuds'),
                tap: () => chooseDevice(context, d),
              )
            else
              row(
                context,
                Icons.troubleshoot_rounded,
                tr('连接诊断', 'Connection diagnostics'),
                value: saved == null
                    ? tr('模拟预览', 'Demo')
                    : savedEarbudName(saved),
                tap: () => _showDiagnostics(context),
              ),
          ]),
        ],
      );
    },
  );

  Widget _companionRow(BuildContext context, Data saved) {
    final bound = saved['companion'] == true;
    void link() {
      if (d.env['allowed'] != true) {
        d.settings('app');
      } else if (d.env['enabled'] != true) {
        d.settings('bluetooth');
      } else {
        d.associateCompanion(saved['address'] as String);
      }
    }

    return row(
      context,
      Icons.link_rounded,
      tr('伴随设备绑定', 'Companion device'),
      detail: savedEarbudName(saved),
      value: bound ? tr('已绑定', 'Linked') : tr('去绑定', 'Link'),
      color: !bound && d.autoConnect ? context.colors.error : null,
      tap: bound ? null : link,
    );
  }

  void _showDiagnostics(BuildContext context) {
    sheet(context, d, tr('连接诊断', 'Connection diagnostics'), (ctx) {
      final env = d.env;
      final saved = d.selectedSavedDevice;
      final bound = saved?['companion'] == true;
      final record = env['presence'] as Data? ?? const {};
      return [
        if (d.mock)
          hint(
            ctx,
            tr('模拟预览不会连接真实耳机', 'Demo mode does not connect to real earbuds'),
          ),
        row(
          ctx,
          Icons.bluetooth_rounded,
          tr('系统蓝牙', 'Bluetooth'),
          value: env['allowed'] != true
              ? tr('待授权', 'Access needed')
              : env['enabled'] == true
              ? tr('已打开', 'On')
              : tr('已关闭', 'Off'),
          tap: () => d.settings(env['allowed'] == true ? 'bluetooth' : 'app'),
        ),
        if (!d.companionSupported && !d.mock)
          hint(
            ctx,
            tr(
              '伴随设备感知需要 Android 12 及以上',
              'Companion detection requires Android 12 or later',
            ),
          ),
        if (d.companionSupported && saved != null) ...[
          _companionRow(ctx, saved),
          if (bound && d.autoConnect)
            row(
              ctx,
              Icons.sensors_rounded,
              tr('系统监听状态', 'System monitoring'),
              value: switch (env['registered']) {
                true => tr('已注册', 'Registered'),
                false => tr('注册失败', 'Registration failed'),
                _ => tr('未知', 'Unknown'),
              },
              tap: env['registered'] == true
                  ? null
                  : () => d.request('companionSync'),
            ),
          if (record.isEmpty)
            hint(ctx, tr('暂无后台记录', 'No background activity yet'))
          else ...[
            const p.Divider(height: 1),
            if (record['wake'] != null)
              row(
                ctx,
                Icons.schedule_rounded,
                tr('最近系统唤醒', 'Last system wake-up'),
                detail: _time(record['wake']),
              ),
            if (record['state'] != null)
              row(
                ctx,
                Icons.sync_rounded,
                tr('最近处理结果', 'Last result'),
                detail: _states[record['state']] ?? tr('未知', 'Unknown'),
              ),
            if (record['failedAt'] != null)
              row(
                ctx,
                Icons.history_rounded,
                tr('最近连接失败', 'Last connection failure'),
                detail:
                    "${_time(record['failedAt'])}\n${_states[record['failure']] ?? tr('原因未知', 'Unknown reason')}",
              ),
          ],
        ],
      ];
    }, bound: false);
  }
}
