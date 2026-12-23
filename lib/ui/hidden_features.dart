import 'dart:convert';

import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import '../device.dart';
import '../discovery.dart';
import 'shared.dart';

Map<int, String> get _knownCapabilityNames => {
  0: tr('固件版本', 'Firmware version'),
  1: tr('电量查询', 'Battery status'),
  2: tr('设备名称', 'Device name'),
  3: tr('手势配置', 'Gestures'),
  4: tr('佩戴状态', 'Wear status'),
  5: tr('查找耳机', 'Find earbuds'),
  6: tr('固件控制', 'Firmware control'),
  7: tr('开关写入', 'Switch controls'),
  8: tr('降噪控制', 'Noise control'),
  9: tr('贴合度检测', 'Earbud fit test'),
  10: tr('EQ 预设', 'EQ presets'),
  17: tr('当前编码', 'Current codec'),
  19: tr('黄金听感', 'Golden Sound'),
  21: tr('专注音频', 'Focus audio'),
  22: tr('批量订阅', 'Batch subscriptions'),
  25: tr('配置备份', 'Settings backup'),
  26: tr('个性化降噪', 'Personalized ANC'),
  27: tr('生态互联', 'Ecosystem link'),
  29: tr('多设备列表', 'Connected devices'),
  30: tr('耳道扫描', 'Ear canal scan'),
  33: tr('提示音风格', 'Prompt style'),
  34: tr('自定义 EQ', 'Custom EQ'),
  35: tr('主机能力声明', 'Host capabilities'),
  36: tr('自由对话时长', 'Conversation duration'),
  37: tr('编码列表', 'Audio codecs'),
  38: tr('BassWave 动态低音', 'BassWave dynamic bass'),
  39: tr('设备信息组', 'Device info group'),
  40: tr('颈椎姿态', 'Posture'),
  47: tr('空间音频', 'Spatial audio'),
  49: tr('游戏音效模式', 'Game sound'),
  51: 'LE Audio',
  54: tr('三段调音', 'Three-band tuning'),
  55: tr('AI 摘要', 'AI summary'),
  57: tr('提示音量', 'Prompt volume'),
  58: tr('AI 翻译', 'AI translation'),
  59: tr('多设备主机', 'Multipoint host'),
  61: tr('敲击灵敏度', 'Tap sensitivity'),
  64: tr('LE Audio 通道', 'LE Audio channel'),
  66: tr('头部体感', 'Head gestures'),
  67: tr('语音助手配置', 'Voice assistant config'),
  68: tr('耳机身份', 'Earbud identity'),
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
  'boost' => tr('BassWave 动态低音强度', 'BassWave bass level'),
  'bands' => tr('三段独立调音', 'Three-band tuning'),
  'personal' => tr('个性化降噪校准', 'Personalized ANC calibration'),
  'host' => multipointTitle,
  'spatial' => tr('空间音频', 'Spatial audio'),
  'cycleRight' => tr('右耳长按切换模式', 'Hold right to switch modes'),
  'hiddenGestures' => tr('显示隐藏手势', 'Show hidden gestures'),
  'gestures' => tr('扩展可选动作', 'Show more actions'),
  'phoneLinkGestures' => tr('专注与 AI 手势', 'Focus & AI gestures'),
  'vendorId' => tr('厂商 ID 查询', 'Vendor ID query'),
  'focusAudio' => tr('专注音频文件', 'Focus audio files'),
  'focusSwitch' => tr('专注模式开关 (0x0F)', 'Focus switch (0x0F)'),
  'earScan' => tr('耳道扫描结果', 'Ear canal scan result'),
  'postureCalibration' => tr('颈椎校准状态', 'Posture calibration'),
  'postureHistory' => tr('颈椎姿态记录', 'Posture history'),
  'postureSwitch22' => tr('颈椎健康开关 (0x22)', 'Posture switch (0x22)'),
  'postureSwitch23' => tr('颈椎健康开关 (0x23)', 'Posture switch (0x23)'),
  'postureSwitch24' => tr('颈椎健康开关 (0x24)', 'Posture switch (0x24)'),
  'postureSwitch3C' => tr('颈椎提示音开关 (0x3C)', 'Posture tone switch (0x3C)'),
  'gameSound' => tr('游戏音效强化档位', 'Game sound modes'),
  'aiSummary' => tr('AI 摘要模式', 'AI summary mode'),
  'aiTranslate' => tr('AI 翻译状态', 'AI translation status'),
  'tapLevel' => tr('敲击力度设置', 'Tap sensitivity level'),
  'leBroadcast' => tr('LE Audio 广播状态', 'LE Audio broadcast status'),
  'headMotionType' => tr('头部体感映射', 'Head gesture mapping'),
  'voiceAssistant' => tr('语音助手配置', 'Voice assistant config'),
  'surround' => tr('环绕音效', 'Surround sound'),
  _ => switches.labelFor(key) ?? key,
};

IconData _icon(String key) => switch (key) {
  'eq' => Icons.equalizer_rounded,
  'boost' => Icons.graphic_eq_rounded,
  'bands' => Icons.tune_rounded,
  'personal' => Icons.auto_awesome_outlined,
  'host' => Icons.devices_rounded,
  'spatial' => Icons.spatial_audio_rounded,
  'cycleRight' => Icons.sync_rounded,
  'hiddenGestures' => Icons.touch_app_outlined,
  'gestures' => Icons.playlist_add_rounded,
  'phoneLinkGestures' => Icons.auto_awesome_outlined,
  'vendorId' => Icons.badge_outlined,
  'focusAudio' => Icons.self_improvement_rounded,
  'focusSwitch' => Icons.self_improvement_rounded,
  'earScan' => Icons.hearing_rounded,
  'postureCalibration' => Icons.accessibility_new_rounded,
  'postureHistory' => Icons.timeline_rounded,
  'postureSwitch22' => Icons.accessibility_new_rounded,
  'postureSwitch23' => Icons.accessibility_new_rounded,
  'postureSwitch24' => Icons.accessibility_new_rounded,
  'postureSwitch3C' => Icons.volume_up_outlined,
  'gameSound' => Icons.sports_esports_outlined,
  'aiSummary' => Icons.summarize_outlined,
  'aiTranslate' => Icons.translate_rounded,
  'tapLevel' => Icons.touch_app_rounded,
  'leBroadcast' => Icons.podcasts_rounded,
  'headMotionType' => Icons.face_retouching_natural_rounded,
  'voiceAssistant' => Icons.record_voice_over_outlined,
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

  String _buildExport(Discovery report) => report.export(
    model: d.device['model'] as String,
    product: d.device['product'] as String,
    firmware: d.device['firmware'] as String? ?? '',
    demo: d.mock,
    capabilities: d.capabilities,
    label: _name,
    supportedEvents: d.supportedEvents,
    rawGestures: d.rawGestures,
    protocolLog: d.protocolLog,
    sdpUuids: d.sdpUuids,
  );

  Future<void> _export(Discovery report) async {
    if (_exporting ||
        !report.complete ||
        !d.isCurrentDeviceOnline ||
        d.device['verified'] != true) {
      return;
    }
    _exporting = true;
    try {
      final saved = await d.exportDiscovery(_buildExport(report));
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

  Future<void> _copyReport(Discovery report) async {
    if (!report.complete ||
        !d.isCurrentDeviceOnline ||
        d.device['verified'] != true) {
      return;
    }
    await Clipboard.setData(ClipboardData(text: _buildExport(report)));
    _feedback(tr('已复制检测报告', 'Report copied'));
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
          .where((i) => i.status == ProbeStatus.ok && !i.readOnly)
          .toList();
      final research = report.items
          .where((i) => i.readOnly && i.status.measured)
          .toList();
      final experimental = report.items
          .where((i) => i.status == ProbeStatus.experimental)
          .toList();
      final unconfirmed = report.enabled
          .where((k) => !report.items.any((i) => i.key == k && i.selectable))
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
                      detail: switch (i.key) {
                        'hiddenGestures' => tr(
                          '显示耳机已上报、机型配置中未列出的手势',
                          'Show gestures reported by the earbuds but missing from the model profile.',
                        ),
                        'phoneLinkGestures' => tr(
                          '开放机型声明的专注模式、通话 AI 摘要与 AI 翻译手势写入',
                          'Allow writing model-declared Focus, call AI summary and AI translation gestures.',
                        ),
                        _ => tr(
                          '为已有手势增加选项，部分动作可能无效',
                          'Add choices for existing gestures. Some actions may not work.',
                        ),
                      },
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
              if (research.isNotEmpty) ...[
                SectionHeader(tr('协议取证读数', 'Protocol readings')),
                Panel([
                  for (final i in research)
                    _Reading(key: ValueKey('research.${i.key}'), item: i),
                ]),
                hint(
                  context,
                  tr(
                    '只读协议回包，不会添加到「控制」或修改耳机设置。',
                    'Read-only protocol replies. Never added to Controls or written to earbuds.',
                  ),
                ),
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
                row(
                  context,
                  Icons.copy_rounded,
                  tr('复制检测报告', 'Copy report'),
                  tap: () => _copyReport(report),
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
              row(
                context,
                Icons.sensors_rounded,
                tr('协议联动观测', 'Protocol observer'),
                detail: d.protocolLog.isEmpty
                    ? tr(
                        '0x200 支持事件、0x0102 对照与按键上报',
                        '0x200 events, 0x0102 probe and live pushes',
                      )
                    : tr(
                        '已记录 ${d.protocolLog.length} 条协议事件',
                        '${d.protocolLog.length} protocol events captured',
                      ),
                tap: () => Navigator.of(context).push(
                  MaterialPageRoute<void>(
                    builder: (_) => _ProtocolObserverPage(d: d),
                  ),
                ),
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
          switch (key) {
            'host' => tr('优先连接与移除设备', 'Connection priority and device removal'),
            'boost' => tr(
              '在「均衡器与音效」中启用低音强度滑块（需配合低音增强）',
              'Enable the bass intensity slider in EQ & sound effects (pair with Bass boost).',
            ),
            'personal' => tr(
              '在「降噪控制」中启用个性化降噪校准入口',
              'Enable personalized ANC calibration under Noise control.',
            ),
            'bands' => tr(
              '在「均衡器与音效」中启用低 / 中 / 高频独立调节',
              'Enable independent bass, mids and treble tuning in EQ & sound effects.',
            ),
            'voiceCommand' => tr(
              '免唤醒词快捷语音口令（由耳机本地识别）',
              'Wake-word-free local earbud voice commands.',
            ),
            _ => null,
          },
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
    final decoded = _decodedReading(item);
    final details = [
      'Bit ${item.bit}  ·  $command',
      if (code != null) tr('状态码  $code', 'Status code  $code'),
      if (item.request.isNotEmpty)
        tr('请求参数  ${item.request}', 'Request  ${item.request}'),
      if (item.response.isNotEmpty)
        tr('响应数据  ${item.response}', 'Response  ${item.response}'),
      ?decoded,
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
      value: item.readOnly
          ? (item.status == ProbeStatus.ok && item.response.isNotEmpty
                ? item.response
                : item.status.label)
          : '${item.elapsedMs} ms',
      detail: _open ? details.join('\n') : null,
      tap: () => setState(() => _open = !_open),
      end: Icon(
        _open ? Icons.expand_less_rounded : Icons.expand_more_rounded,
        color: context.faint,
      ),
    );
  }
}

String? _decodedReading(ProbeItem item) {
  if (item.status != ProbeStatus.ok || item.response.isEmpty) return null;
  final bytes = [
    for (final part in item.response.split(' '))
      if (part.isNotEmpty) int.tryParse(part, radix: 16),
  ];
  if (bytes.any((b) => b == null)) return null;
  final raw = bytes.cast<int>();
  int i8(int b) => b >= 128 ? b - 256 : b;
  switch (item.cmd) {
    case 0x124 when raw.length == 3:
      final lo = i8(raw[0]);
      final hi = i8(raw[1]);
      final cur = i8(raw[2]);
      final hiText = hi > 0 ? '+$hi' : '$hi';
      return tr(
        '解析  范围 $lo ~ $hiText，当前 $cur',
        'Decoded  range $lo..$hiText, current $cur',
      );
    case 0x11a when raw.length == 1:
      return raw[0] == 1
          ? tr('解析  已有校准记录', 'Decoded  calibrated')
          : tr('解析  尚未校准', 'Decoded  not calibrated');
    case 0x12b when raw.length >= 2:
      final selected = raw[0];
      final count = raw[1];
      final types = raw.length >= 2 + count
          ? raw.sublist(2, 2 + count)
          : const <int>[];
      return tr(
        '解析  当前档位 $selected，支持类型 ${types.join(", ")}',
        'Decoded  selected $selected, supported ${types.join(", ")}',
      );
    case 0x136 when raw.isNotEmpty:
      final v = raw[0];
      return tr(
        '解析  状态位 ${v & 1}/${(v >> 1) & 1}/${(v >> 2) & 1}',
        'Decoded  flags ${v & 1}/${(v >> 1) & 1}/${(v >> 2) & 1}',
      );
    default:
      return null;
  }
}

String _eventLabel(int id) => switch (id) {
  0x01 => tr('电量', 'Battery'),
  0x02 => tr('佩戴', 'Wear'),
  0x03 => tr('降噪', 'Noise control'),
  0x04 => tr('贴合度', 'Fit test'),
  0x05 => tr('游戏模式', 'Game mode'),
  0x06 => tr('多设备', 'Multipoint'),
  0x08 => tr('通话/状态', 'Status'),
  0x09 => tr('频响/历史数据流', 'Data stream'),
  0x0A => tr('专注模式', 'Focus mode'),
  0x0B => tr('个性化降噪', 'Personalized ANC'),
  0xF1 => tr('手势触发', 'Gesture event'),
  0xF2 => tr('心跳/保活', 'Keep-alive'),
  0xF9 => tr('翻译音频焦点', 'Translate audio focus'),
  _ => tr('未知事件', 'Unknown event'),
};

String _logTitle(ProtocolLogEntry entry) => switch (entry.cmd) {
  0x8102 => tr('厂商 ID 回复 (0x8102)', 'Vendor ID reply (0x8102)'),
  0x0102 => tr('厂商 ID 超时 (0x0102)', 'Vendor ID timeout (0x0102)'),
  0x810D => tr('颈椎开关回复 (0x810D)', 'Posture switches reply (0x810D)'),
  0x010D => tr('颈椎开关超时 (0x010D)', 'Posture switches timeout (0x010D)'),
  0x8126 => tr('颈椎历史回复 (0x8126)', 'Posture history reply (0x8126)'),
  0x0126 => tr('颈椎历史超时 (0x0126)', 'Posture history timeout (0x0126)'),
  0x8129 => tr('颈椎校准回复 (0x8129)', 'Posture calibration reply (0x8129)'),
  0x0129 => tr('颈椎校准超时 (0x0129)', 'Posture calibration timeout (0x0129)'),
  0x0500 => tr('时间同步请求 (0x0500)', 'Time sync request (0x0500)'),
  0x0502 => tr('按键联动 (0x0502)', 'Action trigger (0x0502)'),
  0x050A => tr('姿态/分桶上报 (0x050A)', 'Posture/bucket push (0x050A)'),
  0x050C => tr('设备查询 (0x050C)', 'Device inquiry (0x050C)'),
  0x050F => tr('离线语音词 (0x050F)', 'Offline voice word (0x050F)'),
  0x051C => tr('应用能力询问 (0x051C)', 'App capability query (0x051C)'),
  0x051D => tr('状态询问 (0x051D)', 'Status inquiry (0x051D)'),
  0x0204 when entry.event != null =>
    '${_eventLabel(entry.event!)} (0x0204 · ${entry.eventHex})',
  _ => tr('协议事件 (${entry.cmdHex})', 'Protocol event (${entry.cmdHex})'),
};

const _observerReplyCmds = {0x8102, 0x810D, 0x8126, 0x8129};
const _observerTimeoutCmds = {0x0102, 0x010D, 0x0126, 0x0129};

bool _isVendorUuid(String uuid) =>
    !uuid.endsWith('-0000-1000-8000-00805F9B34FB');

String _sdpUuidLabel(String uuid) => switch (uuid) {
  '0000079A-D102-11E1-9B23-00025B00A5A5' => tr(
    'Oplus 主控制通道 (079A)',
    'Oplus control channel (079A)',
  ),
  '0000079B-D102-11E1-9B23-00025B00A5A5' => tr(
    'Oplus 录音通道 (079B)',
    'Oplus sound record (079B)',
  ),
  '0000079F-D102-11E1-9B24-00025B00A5A5' => tr(
    '欢律 AI 翻译通道 (079F)',
    'HeyMelody AI translate (079F)',
  ),
  '00001107-D102-11E1-9B23-00025B00A5A5' => tr(
    'Oplus 旧控制通道 (1107)',
    'Legacy Oplus control (1107)',
  ),
  'DF21FE2C-2515-4FDB-8886-F12C4D67927C' => tr(
    'Google Fast Pair 消息流',
    'Google Fast Pair stream',
  ),
  '00001101-0000-1000-8000-00805F9B34FB' => tr(
    '标准串口 SPP (1101)',
    'Serial Port Profile (1101)',
  ),
  '0000110B-0000-1000-8000-00805F9B34FB' => tr('A2DP 音频接收', 'A2DP Sink'),
  '0000110C-0000-1000-8000-00805F9B34FB' => tr('AVRCP 远程控制目标', 'AVRCP Target'),
  '0000110E-0000-1000-8000-00805F9B34FB' => tr(
    'AVRCP 远程控制',
    'AVRCP Controller',
  ),
  '0000111E-0000-1000-8000-00805F9B34FB' => tr('HFP 免提通话', 'Hands-Free (HFP)'),
  '00001108-0000-1000-8000-00805F9B34FB' => tr('HSP 耳机通话', 'Headset (HSP)'),
  '00001200-0000-1000-8000-00805F9B34FB' => tr('PnP 设备信息', 'PnP Information'),
  _ =>
    _isVendorUuid(uuid)
        ? tr('厂商自定义通道', 'Vendor service')
        : tr('标准蓝牙服务', 'Bluetooth service'),
};

String _gestureTupleTitle(List<int> row) {
  final side = switch (row[0]) {
    1 => tr('左耳', 'Left'),
    2 => tr('右耳', 'Right'),
    4 => tr('双耳', 'Both'),
    _ => '${row[0]}',
  };
  final group = switch (row[1]) {
    1 => tr('日常', 'Main'),
    6 => tr('通话', 'Call'),
    _ => 'G${row[1]}',
  };
  final action = switch (row[2]) {
    1 => tr('单击', 'Single'),
    2 => tr('双击', 'Double'),
    3 => tr('三击', 'Triple'),
    4 => tr('长按', 'Hold'),
    5 => tr('滑动', 'Swipe'),
    6 => tr('超长按', 'Long hold'),
    _ => 'A${row[2]}',
  };
  return '$side · $group · $action';
}

String _hexByte(int value) =>
    value.toRadixString(16).toUpperCase().padLeft(2, '0');

class _ProtocolObserverPage extends StatelessWidget {
  const _ProtocolObserverPage({required this.d});

  final Devices d;

  Future<void> _copy(BuildContext context) async {
    final text = const JsonEncoder.withIndent('  ').convert({
      'version': 1,
      'demo': d.mock,
      'model': d.device['model'] as String? ?? '',
      'product': d.device['product'] as String? ?? '',
      'firmware': d.device['firmware'] as String? ?? '',
      'capabilities': d.capabilities.toList()..sort(),
      'supportedEvents': [
        for (final id in d.supportedEvents) '0x${_hexByte(id)}',
      ],
      if (d.sdpUuids.isNotEmpty) 'sdpUuids': d.sdpUuids,
      'gestures': d.rawGestures,
      'protocolLog': [for (final entry in d.protocolLog) entry.toJson()],
    });
    await Clipboard.setData(ClipboardData(text: text));
    if (!context.mounted) return;
    ScaffoldMessenger.of(context)
      ..hideCurrentSnackBar()
      ..showSnackBar(
        SnackBar(content: Text(tr('已复制协议观测记录', 'Protocol observation copied'))),
      );
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final online = d.isCurrentDeviceOnline;
      final events = d.supportedEvents;
      final sdpUuids = d.sdpUuids;
      final hasPosture = d.capabilities.contains(40);
      final log = d.protocolLog.reversed.toList();
      final gestures = d.rawGestures;
      final names = functionNames.localized;
      return SettingsScaffold(
        extendBodyBehindAppBar: false,
        title: tr('协议联动观测', 'Protocol observer'),
        children: [
          if (!online)
            noticeBanner(
              context,
              tr(
                '连接耳机后可观测实时协议事件',
                'Connect your earbuds to observe protocol events.',
              ),
            )
          else ...[
            SectionHeader(
              tr('厂商 ID 对照实验（0x0102）', 'Vendor ID probe (0x0102)'),
              top: 0,
            ),
            Panel([
              Padding(
                padding: const EdgeInsets.all(16),
                child: Column(
                  crossAxisAlignment: CrossAxisAlignment.stretch,
                  children: [
                    Text(
                      tr(
                        '先测默认 FF FF，再对照发送 OPPO 厂商号 9A 07，观察下方 0x8102 回复与后续三击上报是否变化。',
                        'Compare neutral FF FF against OPPO ID 9A 07 and watch the 0x8102 reply and subsequent gesture pushes below.',
                      ),
                      style: context.txt(13, color: context.faint),
                    ),
                    const SizedBox(height: 12),
                    Wrap(
                      spacing: 8,
                      runSpacing: 8,
                      children: [
                        p.OutlinedButton(
                          onPressed: d.editable
                              ? () => d.queryVendor(oppo: false)
                              : null,
                          child: const Text('0x0102 · FF FF'),
                        ),
                        p.FilledButton(
                          onPressed: d.editable
                              ? () => d.queryVendor(oppo: true)
                              : null,
                          child: const Text('0x0102 · 9A 07 (OPPO)'),
                        ),
                      ],
                    ),
                  ],
                ),
              ),
            ]),
            if (hasPosture) ...[
              SectionHeader(
                tr('颈椎健康只读探测（Bit 40）', 'Posture read-only probe (Bit 40)'),
              ),
              Panel([
                Padding(
                  padding: const EdgeInsets.all(16),
                  child: Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      Text(
                        tr(
                          '只读查询颈椎开关 0x22–0x24、校准状态 0x0129，以及带近 24 小时时间戳的 0x0126 姿态历史，并在下方捕获后续 0x050A / 0x0204 上报。',
                          'Read posture switches 0x22–0x24, calibration 0x0129, and 24-hour 0x0126 history, capturing follow-up 0x050A / 0x0204 pushes below.',
                        ),
                        style: context.txt(13, color: context.faint),
                      ),
                      const SizedBox(height: 12),
                      Wrap(
                        spacing: 8,
                        runSpacing: 8,
                        children: [
                          p.OutlinedButton(
                            onPressed: d.editable
                                ? () => d.queryPosture(history: false)
                                : null,
                            child: Text(
                              tr('开关 22/23/24 + 校准', 'Switches 22/23/24 + cal'),
                            ),
                          ),
                          p.FilledButton(
                            onPressed: d.editable
                                ? () => d.queryPosture(history: true)
                                : null,
                            child: Text(
                              tr('查近 24 小时记录 (0x0126)', '24h history (0x0126)'),
                            ),
                          ),
                        ],
                      ),
                    ],
                  ),
                ),
              ]),
            ],
            SectionHeader(
              tr('实时事件流', 'Live event log'),
              trailing: Wrap(
                spacing: 4,
                children: [
                  p.IconButton(
                    tooltip: tr('复制观测记录', 'Copy observation JSON'),
                    icon: const Icon(Icons.copy_rounded),
                    onPressed: () => _copy(context),
                  ),
                  if (log.isNotEmpty)
                    p.IconButton(
                      tooltip: tr('清空事件流', 'Clear log'),
                      icon: const Icon(Icons.delete_outline_rounded),
                      onPressed: d.clearProtocolLog,
                    ),
                ],
              ),
            ),
            if (log.isEmpty)
              hint(
                context,
                tr(
                  '暂无联动事件。请操作耳机三击/通话手势或点击上方 0x0102 对照按钮。',
                  'No linkage events yet. Trigger an earbud gesture or tap a 0x0102 probe above.',
                ),
              )
            else
              Panel([
                for (final entry in log)
                  row(
                    context,
                    Icons.bolt_rounded,
                    _logTitle(entry),
                    value: '${entry.atMs} ms',
                    detail: [
                      if (entry.request.isNotEmpty)
                        tr('请求  ${entry.request}', 'Req  ${entry.request}'),
                      if (_observerReplyCmds.contains(entry.cmd) &&
                          entry.event != null)
                        tr('状态码  ${entry.event}', 'Status  ${entry.event}'),
                      if (entry.data.isNotEmpty)
                        tr('数据  ${entry.data}', 'Data  ${entry.data}')
                      else if (!_observerTimeoutCmds.contains(entry.cmd))
                        tr('空载荷', 'Empty payload'),
                    ].join('  ·  '),
                  ),
              ]),
            SectionHeader(
              tr('经典蓝牙通道（SDP UUID）', 'Bluetooth SDP UUIDs'),
              trailing: d.mock
                  ? null
                  : p.IconButton(
                      tooltip: tr('刷新蓝牙通道', 'Refresh SDP UUIDs'),
                      icon: const Icon(Icons.refresh_rounded),
                      onPressed: d.refreshSdp,
                    ),
            ),
            if (sdpUuids.isEmpty)
              hint(
                context,
                tr(
                  '尚未读取到 SDP 服务列表，可点击右上角刷新向耳机发起查询。',
                  'No SDP UUIDs cached yet. Tap refresh above to query the earbuds.',
                ),
              )
            else
              Panel([
                for (final uuid in sdpUuids)
                  row(
                    context,
                    _isVendorUuid(uuid)
                        ? Icons.bluetooth_connected_rounded
                        : Icons.bluetooth_rounded,
                    _sdpUuidLabel(uuid),
                    detail: uuid,
                    color: _isVendorUuid(uuid)
                        ? context.colors.primary
                        : context.faint,
                  ),
              ]),
            SectionHeader(tr('0x200 支持事件', '0x200 supported events')),
            if (events.isEmpty)
              hint(context, tr('耳机尚未上报事件列表', 'No event list reported yet.'))
            else
              Panel([
                for (final id in events)
                  row(
                    context,
                    id == 0x0A || id == 0xF1 || id == 0xF9
                        ? Icons.check_circle_outline_rounded
                        : Icons.radio_button_checked_rounded,
                    _eventLabel(id),
                    value: '0x${_hexByte(id)}',
                    color: id == 0x0A || id == 0xF1 || id == 0xF9
                        ? context.colors.primary
                        : context.faint,
                  ),
              ]),
            if (gestures.isNotEmpty) ...[
              SectionHeader(tr('0x0108 原始手势表', '0x0108 raw gesture table')),
              Panel([
                for (final tuple in gestures)
                  row(
                    context,
                    Icons.touch_app_outlined,
                    _gestureTupleTitle(tuple),
                    value:
                        '${tuple[3]} · ${names[tuple[3]] ?? tr("未知", "Unknown")}',
                    detail: tuple.map(_hexByte).join(' '),
                  ),
              ]),
            ],
          ],
        ],
      );
    },
  );
}
