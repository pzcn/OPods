import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import '../device.dart';
import '../discovery.dart';
import 'shared.dart';

Map<int, String> get _knownCapabilityNames => {
  0: tr('固件版本', 'Firmware version'),
  3: tr('手势配置', 'Gestures'),
  4: tr('佩戴状态', 'Wear status'),
  5: tr('查找耳机', 'Find earbuds'),
  7: tr('开关写入', 'Switch controls'),
  8: tr('降噪控制', 'Noise control'),
  9: tr('贴合度检测', 'Earbud fit test'),
  10: tr('EQ 预设', 'EQ presets'),
  17: tr('当前编码', 'Current codec'),
  19: tr('黄金听感', 'Golden Sound'),
  22: tr('批量订阅', 'Batch subscriptions'),
  26: tr('个性化降噪', 'Personalized ANC'),
  29: tr('多设备列表', 'Connected devices'),
  33: tr('提示音风格', 'Prompt style'),
  34: tr('自定义 EQ', 'Custom EQ'),
  36: tr('自由对话时长', 'Conversation duration'),
  37: tr('编码列表', 'Audio codecs'),
  38: tr('低音强度', 'Bass level'),
  40: tr('颈椎姿态', 'Posture'),
  47: tr('空间音频', 'Spatial audio'),
  49: tr('游戏音效模式', 'Game sound'),
  51: 'LE Audio',
  54: tr('三段调音', 'Three-band tuning'),
  57: tr('提示音量', 'Prompt volume'),
  59: tr('多设备主机', 'Multipoint host'),
  61: tr('敲击灵敏度', 'Tap sensitivity'),
  64: tr('LE Audio 通道', 'LE Audio channel'),
  66: tr('头部体感', 'Head gestures'),
};

String? discoverySummary(Discovery report) {
  if (report.running) return tr('检测中', 'Checking…');
  final n = report.enabled.length;
  if (n > 0) return tr('已添加 $n 项', '$n added');
  if (!report.complete) return null;
  final available = report.count(ProbeStatus.ok);
  return tr('已读取 $available 项', '$available read successfully');
}

String _name(String key) => switch (key) {
  'eq' => tr('自定义均衡器', 'Custom EQ'),
  'host' => tr('多设备管理', 'Multipoint management'),
  'spatial' => tr('空间音频', 'Spatial audio'),
  'cycleRight' => tr('右耳长按切换模式', 'Hold right to switch modes'),
  'hiddenGestures' => tr('显示隐藏手势', 'Show hidden gestures'),
  'gestures' => tr('扩展可选动作', 'Show more actions'),
  'surround' => tr('环绕音效', 'Surround sound'),
  _ => switches.labelFor(key) ?? key,
};

IconData _icon(String key) => switch (key) {
  'eq' => Icons.equalizer_rounded,
  'host' => Icons.devices_rounded,
  'spatial' => Icons.spatial_audio_rounded,
  'cycleRight' => Icons.sync_rounded,
  'hiddenGestures' => Icons.touch_app_outlined,
  'gestures' => Icons.playlist_add_rounded,
  _ => switchIcon(key),
};

extension on ProbeStatus {
  String get label => switch (this) {
    ProbeStatus.ok => tr('读取成功', 'Read successfully'),
    ProbeStatus.condition => tr('条件不满足', 'Conditions not met'),
    ProbeStatus.unknown => tr('未识别', 'Unrecognized reply'),
    ProbeStatus.timeout => tr('无响应', 'No response'),
    ProbeStatus.unsupported => tr('不支持', 'Unsupported'),
    ProbeStatus.experimental => tr('待验证', 'Unverified'),
    ProbeStatus.pending => tr('等待检测', 'Queued'),
    ProbeStatus.reading => tr('正在检测', 'Checking'),
  };

  IconData get icon => switch (this) {
    ProbeStatus.ok => Icons.check_circle_outline_rounded,
    ProbeStatus.condition => Icons.info_outline_rounded,
    ProbeStatus.unknown => Icons.help_outline_rounded,
    ProbeStatus.timeout => Icons.timer_outlined,
    ProbeStatus.unsupported => Icons.block_rounded,
    _ => Icons.science_outlined,
  };

  String get detail => switch (this) {
    ProbeStatus.ok => tr(
      '耳机返回了有效数据。实际修改设置后，OPods 会再读取一次确认结果。',
      'The earbuds returned valid data. OPods checks settings again after you change them.',
    ),
    ProbeStatus.condition => tr(
      '检查佩戴和播放状态后再试。',
      'Check fit and playback, then try again.',
    ),
    ProbeStatus.unknown => tr(
      '耳机有响应，但暂时无法确认功能是否可用。',
      'The earbuds replied, but support could not be confirmed.',
    ),
    ProbeStatus.timeout => tr(
      '等待超时，暂时无法判断是否支持。',
      'The request timed out. Support is still unknown.',
    ),
    ProbeStatus.unsupported => tr(
      '耳机明确回复不支持这些请求。',
      'The earbuds reported that these requests are unsupported.',
    ),
    _ => '',
  };
}

class HiddenFeaturesPage extends StatefulWidget {
  const HiddenFeaturesPage({super.key, required this.d});
  final Devices d;

  @override
  State<HiddenFeaturesPage> createState() => _HiddenFeaturesPageState();
}

class _HiddenFeaturesPageState extends State<HiddenFeaturesPage> {
  Devices get d => widget.d;
  int? _requested;
  bool _exporting = false;

  void _startIfNeeded(Discovery report) {
    if (ModalRoute.isCurrentOf(context) == false ||
        !d.canDiscover ||
        report.running ||
        report.complete ||
        _requested == d.session) {
      return;
    }
    final session = d.session;
    WidgetsBinding.instance.addPostFrameCallback((_) {
      if (!mounted ||
          _requested == session ||
          d.session != session ||
          !d.canDiscover ||
          d.discovery.complete) {
        return;
      }
      _requested = session;
      d.discover(auto: true);
    });
  }

  void _feedback(String message) {
    if (!mounted || ModalRoute.isCurrentOf(context) != true) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(SnackBar(content: Text(message)));
  }

  Future<void> _export(Discovery report) async {
    if (_exporting ||
        !report.complete ||
        !d.isCurrentDeviceOnline ||
        d.device['verified'] != true) {
      return;
    }
    _exporting = true;
    try {
      final saved = await d.exportDiscovery(
        report.export(
          model: d.device['model'] as String,
          product: d.device['product'] as String,
          firmware: d.device['firmware'] as String? ?? '',
          demo: d.mock,
          capabilities: d.capabilities,
          label: _name,
        ),
      );
      if (saved) _feedback(tr('已保存检测报告', 'Report saved'));
    } on PlatformException {
      _feedback(
        tr('保存失败，请检查保存位置', 'Could not save the report. Check the destination.'),
      );
    } on MissingPluginException {
      _feedback(tr('当前环境不支持导出', 'Export is unavailable here'));
    } finally {
      _exporting = false;
    }
  }

  Future<void> _clear() async {
    final session = d.session;
    final ok = await confirmAction(
      context,
      title: tr('移除全部隐藏功能？', 'Remove all hidden features?'),
      message: tr(
        '只移除这副耳机在 OPods 中的额外入口。耳机上的设置和检测报告都会保留。',
        'This removes extra controls for these earbuds in OPods. Earbud settings and the report are kept.',
      ),
      action: tr('移除', 'Remove'),
    );
    if (ok == true && mounted && d.session == session) {
      await d.selectFeature('*', false);
    }
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final report = d.discovery;
      final session = d.session;
      _startIfNeeded(report);
      final available = report.items
          .where((i) => i.status == ProbeStatus.ok)
          .toList();
      final experimental = report.items
          .where((i) => i.status == ProbeStatus.experimental)
          .toList();
      final unconfirmed = report.enabled
          .where(
            (k) => !report.items.any((i) => i.key == k && i.status.selectable),
          )
          .toList();
      final online = d.isCurrentDeviceOnline;
      final verified = online && d.device['verified'] == true;
      return SettingsScaffold(
        extendBodyBehindAppBar: false,
        title: tr('隐藏功能', 'Hidden features'),
        children: [
          if (!online || !verified)
            noticeBanner(
              context,
              !online
                  ? tr(
                      '连接耳机后可检测隐藏功能',
                      'Connect your earbuds to check for hidden features.',
                    )
                  : tr(
                      '尚未识别这款耳机，无法检测隐藏功能',
                      'This model has not been identified yet.',
                    ),
            )
          else ...[
            _summary(context, report),
            if (report.running && report.done > 0) ...[
              SectionHeader(tr('已完成', 'Completed')),
              Panel([
                for (final item in report.items)
                  if (item.status.measured)
                    row(
                      context,
                      item.status.icon,
                      _name(item.key),
                      value: item.status.label,
                      color: item.status == ProbeStatus.ok
                          ? context.colors.primary
                          : context.faint,
                    ),
              ]),
            ],
            if (report.complete) ...[
              if (available.isNotEmpty) ...[
                SectionHeader(tr('功能入口', 'Extra controls')),
                Panel([
                  for (final i in available) _feature(context, report, i.key),
                ]),
                hint(
                  context,
                  tr(
                    '在「控制」中显示所选功能，不改动耳机设置。',
                    'Show these in Controls without changing earbud settings.',
                  ),
                ),
              ],
              if (experimental.isNotEmpty || unconfirmed.isNotEmpty) ...[
                SectionHeader(ProbeStatus.experimental.label),
                Panel([
                  for (final i in experimental)
                    _feature(
                      context,
                      report,
                      i.key,
                      detail: i.key == 'hiddenGestures'
                          ? tr(
                              '显示耳机已上报、机型配置中未列出的手势',
                              'Show gestures reported by the earbuds but missing from the model profile.',
                            )
                          : tr(
                              '为已有手势增加选项，部分动作可能无效',
                              'Add choices for existing gestures. Some actions may not work.',
                            ),
                    ),
                  for (final key in unconfirmed)
                    _feature(
                      context,
                      report,
                      key,
                      detail: tr(
                        '本次未确认，保留上次选择',
                        'Not confirmed this time. Previous choice kept.',
                      ),
                    ),
                ]),
              ],
              SectionHeader(tr('检测报告', 'Test report')),
              Panel([
                for (final status in ProbeStatus.values)
                  if (status.measured && report.count(status) > 0)
                    row(
                      context,
                      status.icon,
                      status.label,
                      value: '${report.count(status)}',
                      color: status == ProbeStatus.ok
                          ? context.colors.primary
                          : context.faint,
                      tap: () => Navigator.of(context).push(
                        MaterialPageRoute<void>(
                          builder: (_) => _ResultsPage(
                            d: d,
                            status: status,
                            session: session,
                          ),
                        ),
                      ),
                    ),
                row(
                  context,
                  Icons.file_download_outlined,
                  tr('导出检测报告', 'Export report'),
                  tap: () => _export(report),
                ),
              ]),
              hint(
                context,
                tr(
                  '报告不含蓝牙地址、设备别名或配对记录。',
                  'Reports exclude Bluetooth addresses, aliases and paired devices.',
                ),
              ),
            ],
          ],
          if (online && !report.running) ...[
            const SizedBox(height: 12),
            Panel([
              row(
                context,
                Icons.memory_rounded,
                tr('固件能力详情', 'Firmware capabilities'),
                tap: () => _openCapabilities(context, d),
              ),
              if (report.enabled.isNotEmpty)
                row(
                  context,
                  Icons.remove_circle_outline_rounded,
                  tr('移除全部隐藏功能', 'Remove all hidden features'),
                  tap: d.canDiscover ? _clear : null,
                  color: context.colors.error,
                ),
            ]),
          ],
        ],
      );
    },
  );

  Widget _feature(
    BuildContext context,
    Discovery report,
    String key, {
    String? detail,
  }) {
    final title = _name(key);
    final enabled = report.enabled.contains(key);
    void change(bool value) => d.selectFeature(key, value);
    return row(
      context,
      _icon(key),
      title,
      detail:
          detail ??
          (key == 'host'
              ? tr('优先连接与移除设备', 'Connection priority and device removal')
              : null),
      tap: d.canDiscover ? () => change(!enabled) : null,
      end: p.Switch(
        semanticLabel: title,
        value: enabled,
        onChanged: d.canDiscover ? change : null,
      ),
    );
  }

  Widget _summary(BuildContext context, Discovery report) {
    final colors = context.colors;
    final firmware = d.device['firmware'] as String? ?? '';
    final retry = report.timedOut;
    final running = report.running;
    final complete = report.complete;
    final waiting = d.device['firmwareChecked'] == false;
    final stamp = complete
        ? DateTime.fromMillisecondsSinceEpoch(report.scannedAt)
        : null;
    final sub = [
      if (d.mock) tr('模拟预览', 'Demo'),
      if (firmware.isNotEmpty) tr('固件 $firmware', 'Firmware $firmware'),
    ];
    final read = report.count(ProbeStatus.ok);
    final title = switch ((running, complete)) {
      (true, _) =>
        report.current.isEmpty
            ? tr('正在检测', 'Checking')
            : tr(
                '正在检测 · ${_name(report.current)}',
                'Checking · ${_name(report.current)}',
              ),
      (_, true) =>
        read == 0
            ? tr('未发现新的可用功能', 'No new controls found')
            : tr(
                '发现 $read 项隐藏功能',
                '$read hidden ${read == 1 ? "feature" : "features"} found',
              ),
      _ when waiting => tr('正在读取固件信息', 'Reading firmware information'),
      _ when !d.canDiscover => tr('等待耳机同步', 'Waiting for earbuds'),
      _ => tr('检测隐藏功能', 'Check for hidden features'),
    };
    return Panel([
      Row(
        children: [
          p.Surface(
            shape: p.AppShape.all(14),
            color: colors.primary.withValues(alpha: .1),
            child: SizedBox.square(
              dimension: 46,
              child: Icon(Icons.headphones_rounded, color: colors.primary),
            ),
          ),
          const SizedBox(width: 12),
          Expanded(
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.start,
              children: [
                Text(
                  d.displayModel,
                  style: context.txt(18, weight: FontWeight.w700),
                ),
                if (sub.isNotEmpty)
                  Text(
                    sub.join(' · '),
                    style: context.txt(13, color: context.faint),
                  ),
              ],
            ),
          ),
        ],
      ),
      const SizedBox(height: 18),
      Text(title, style: context.txt(16, weight: FontWeight.w600)),
      if (running) ...[
        const SizedBox(height: 12),
        p.LinearProgressIndicator(
          value: report.total == 0 ? 0 : report.done / report.total,
          minHeight: 6,
        ),
      ],
      const SizedBox(height: 6),
      if (running || complete)
        Text(
          [
            if (running) '${report.done} / ${report.total}',
            tr('已响应 ${report.responded}', '${report.responded} replied'),
            tr('无响应 ${retry.length}', '${retry.length} timed out'),
          ].join('   ·   '),
          style: context.txt(14, color: context.faint),
        ),
      if (!complete)
        Text(
          tr(
            '只读检测，离开页面也会继续。',
            'Read-only checks continue if you leave this page.',
          ),
          style: context.txt(13, color: context.faint),
        )
      else if (stamp != null)
        Text(
          '${tr('上次检测', 'Last checked')}  ${stamp.toString().substring(0, 16)}',
          style: context.txt(13, color: context.faint),
        ),
      if (!running && d.canDiscover) ...[
        const SizedBox(height: 12),
        Wrap(
          spacing: 8,
          runSpacing: 6,
          children: [
            if (retry.isNotEmpty)
              p.FilledButton(
                onPressed: () => d.discover(keys: retry),
                child: Text(tr('重试无响应项', 'Retry timeouts')),
              ),
            p.OutlinedButton.icon(
              style: p.ButtonStyle.from(foregroundColor: colors.onSurface),
              onPressed: () => d.discover(),
              icon: const Icon(Icons.refresh_rounded),
              label: Text(
                complete ? tr('完整检测', 'Full check') : tr('开始检测', 'Start check'),
              ),
            ),
          ],
        ),
      ],
      if (d.problem != null)
        Text(d.problem!, style: context.txt(14, color: colors.error)),
    ], inset: 18);
  }
}

void _openCapabilities(BuildContext context, Devices d) {
  final bits = d.capabilities.toList()..sort();
  final names = _knownCapabilityNames;
  final model = d.displayModel;
  Navigator.of(context).push(
    MaterialPageRoute<void>(
      builder: (context) => SettingsScaffold(
        extendBodyBehindAppBar: false,
        title: tr('固件能力详情', 'Firmware capabilities'),
        children: [
          SectionHeader(model, top: 0),
          if (bits.isEmpty)
            hint(context, tr('耳机尚未上报能力位', 'No capability data reported'))
          else ...[
            Panel([
              for (final bit in bits)
                row(
                  context,
                  Icons.memory_rounded,
                  names[bit] ?? tr('未知能力', 'Unknown capability'),
                  value: 'Bit $bit',
                ),
            ]),
            hint(
              context,
              tr(
                '来自 0x100 的能力声明。具体功能以检测结果为准。',
                'Reported by 0x100. Check the test report for individual results.',
              ),
            ),
          ],
        ],
      ),
    ),
  );
}

class _ResultsPage extends StatelessWidget {
  const _ResultsPage({
    required this.d,
    required this.status,
    required this.session,
  });

  final Devices d;
  final ProbeStatus status;
  final int session;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final report = d.discovery;
      final items = report.items.where((i) => i.status == status).toList();
      final current = d.isCurrentDeviceOnline && session == d.session;
      final retryable =
          status == ProbeStatus.timeout ||
          status == ProbeStatus.condition ||
          status == ProbeStatus.unknown;
      return SettingsScaffold(
        extendBodyBehindAppBar: false,
        title: status.label,
        children: [
          if (!current)
            hint(
              context,
              tr(
                '连接已改变，请返回查看当前耳机。',
                'Connection changed. Go back to see the current earbuds.',
              ),
            )
          else ...[
            hint(context, status.detail),
            if (report.running)
              hint(context, tr('正在重新检测…', 'Checking again…'))
            else if (items.isEmpty)
              hint(context, tr('此分类已无项目', 'No results left in this group.'))
            else ...[
              if (retryable) ...[
                p.OutlinedButton.icon(
                  onPressed: d.canDiscover
                      ? () => d.discover(keys: [for (final i in items) i.key])
                      : null,
                  icon: const Icon(Icons.refresh_rounded),
                  label: Text(tr('重试这组项目', 'Retry this group')),
                ),
                const SizedBox(height: 12),
              ],
              Panel([
                for (final i in items) _Reading(key: ValueKey(i.key), item: i),
              ]),
            ],
          ],
        ],
      );
    },
  );
}

class _Reading extends StatefulWidget {
  const _Reading({super.key, required this.item});
  final ProbeItem item;

  @override
  State<_Reading> createState() => _ReadingState();
}

class _ReadingState extends State<_Reading> {
  bool _open = false;

  @override
  Widget build(BuildContext context) {
    final item = widget.item;
    final command = '0x${item.cmd.toRadixString(16).toUpperCase()}';
    final code = item.code;
    final details = [
      'Bit ${item.bit}  ·  $command',
      if (code != null) tr('状态码  $code', 'Status code  $code'),
      if (item.request.isNotEmpty)
        tr('请求参数  ${item.request}', 'Request  ${item.request}'),
      if (item.response.isNotEmpty)
        tr('响应数据  ${item.response}', 'Response  ${item.response}'),
      if (item.status == ProbeStatus.ok && item.response.isEmpty)
        tr('响应内容已隐去', 'Response data redacted'),
      if (code == 14) tr('请先佩戴耳机', 'Put on the earbuds first.'),
      if (item.key == 'host' && item.status == ProbeStatus.ok)
        tr(
          '仅验证了优先连接的读取。检测不会移除设备。',
          'Priority was read. Device removal was not tested.',
        ),
    ];
    return row(
      context,
      _icon(item.key),
      _name(item.key),
      value: '${item.elapsedMs} ms',
      detail: _open ? details.join('\n') : null,
      tap: () => setState(() => _open = !_open),
      end: Icon(
        _open ? Icons.expand_less_rounded : Icons.expand_more_rounded,
        color: context.faint,
      ),
    );
  }
}
