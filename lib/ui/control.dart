import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';
import 'control_details.dart';
import 'device_controls.dart';
import 'device_lobby.dart';
import 'endurance.dart';
import 'shared.dart';

class ControlPage extends StatelessWidget {
  const ControlPage({super.key, required this.d, this.onDeviceChanged});
  final VoidCallback? onDeviceChanged;

  final Devices d;

  Widget _miniBatteryPill(BuildContext context, int index, String title) {
    final part = d.part(index);
    final value = part['percent'] as int?;
    final charging = part['charging'] == true;
    final low = value != null && value <= 15;
    final chip = p.TonalChip(
      label: '$title ${value == null ? '—' : '$value%'}',
      color: low
          ? context.colors.errorContainer
          : context.colors.surfaceContainerHighest,
      foregroundColor: low ? context.colors.onErrorContainer : context.faint,
    );
    if (!charging) return chip;
    return Row(
      mainAxisSize: MainAxisSize.min,
      children: [
        Icon(Icons.bolt_rounded, size: 12, color: context.colors.primary),
        chip,
      ],
    );
  }

  Widget _enduranceRow(BuildContext context) {
    final estimate = d.endurance;
    return row(
      context,
      Icons.show_chart_rounded,
      tr('电量与续航', 'Battery life'),
      qualifier: tr('（实验性）', ' (experimental)'),
      detail: estimate?.remaining == null ? null : estimate!.label,
      tap: () => Navigator.of(context)
          .push(MaterialPageRoute<void>(builder: (_) => EndurancePage(d: d))),
    );
  }

  Widget _deviceHeader(BuildContext context) => Panel([
    Semantics(
      label: tr('设备信息', 'Device info'),
      child: p.PressSurface(
        fill: Colors.transparent,
        shape: p.AppShape.all(0),
        onPressed: () => openDeviceInfo(context, d),
        child: p.ListRow(
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
          horizontalTitleGap: 8,
          minVerticalPadding: 0,
          trailing: const p.DisclosureIndicator(),
          leading: settingIcon(context, Icons.headphones_rounded),
          title: Text(
            d.displayModel,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: context.txt(16.5, weight: FontWeight.w700),
          ),
          subtitle: FittedBox(
            fit: BoxFit.scaleDown,
            alignment: AlignmentDirectional.centerStart,
            child: Row(
              mainAxisSize: MainAxisSize.min,
              spacing: 6,
              children: [
                _miniBatteryPill(context, 0, tr('左', 'L')),
                _miniBatteryPill(context, 2, tr('盒', 'Case')),
                _miniBatteryPill(context, 1, tr('右', 'R')),
              ],
            ),
          ),
        ),
      ),
    ),
    if (d.enduranceAddress != null || d.mock) _enduranceRow(context),
    if (d.controls.containsKey('eco')) feature(context, d, 'eco'),
  ]);

  @override
  Widget build(BuildContext context) {
    final phaseError = phaseErrors.labelFor(d.phase);
    final topInset = MediaQuery.paddingOf(context).top;

    return SafeArea(
      top: false,
      bottom: false,
      child: Center(
        child: ConstrainedBox(
          constraints: const BoxConstraints(maxWidth: 600),
          child: RefreshIndicator(
            edgeOffset: topInset,
            onRefresh: d.refreshCurrentDevice,
            child: ListView(
              physics: const AlwaysScrollableScrollPhysics(),
              padding: EdgeInsets.fromLTRB(
                16,
                topInset + 10,
                16,
                (d.floatingBar ? p.NavigationDock.insetOf(context) : 0) + 24,
              ),
              children: [
                Row(
                  children: [
                    const SizedBox(width: 2),
                    Expanded(
                      child: FittedBox(
                        fit: BoxFit.scaleDown,
                        alignment: Alignment.centerLeft,
                        child: Text(
                          tr('耳机控制', 'Earbud controls'),
                          style: context
                              .txt(24, weight: FontWeight.w800)
                              .copyWith(letterSpacing: -.6),
                        ),
                      ),
                    ),
                    const SizedBox(width: 12),
                    p.LiquidGlassGroup(
                      child: GlassHeaderButton(
                        icon: Icons.devices_rounded,
                        tooltip: tr('切换设备', 'Switch device'),
                        onTap: () => openDeviceLobby(
                          context,
                          d,
                          onConnected: onDeviceChanged,
                        ),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 12),
                if (d.isCurrentDeviceOnline &&
                    d.device['findPhone'] == true) ...[
                  p.FilledButton.icon(
                    onPressed: () => d.request('silence'),
                    icon: const Icon(Icons.notifications_off_outlined),
                    label: Text(tr('停止手机响铃', 'Stop phone ringing')),
                  ),
                  const SizedBox(height: 12),
                ],
                if (d.issue != null || phaseError != null) ...[
                  noticeBanner(
                    context,
                    d.issue ?? phaseError!,
                    error: phaseError != null,
                  ),
                  const SizedBox(height: 12),
                ],
                if (!d.isCurrentDeviceOnline) ...[
                  if (d.isCurrentDeviceWorking)
                    Panel([
                      Text(
                        tr(
                          '正在连接 ${d.displayModel}…',
                          'Connecting to ${d.displayModel}…',
                        ),
                        style: context.txt(17, weight: FontWeight.w700),
                      ),
                      const SizedBox(height: 12),
                      const p.LinearProgressIndicator(),
                    ], inset: 18)
                  else if (d.hasCurrentDevice)
                    Panel([
                      Icon(
                        Icons.headphones_rounded,
                        size: 32,
                        color: context.faint,
                      ),
                      const SizedBox(height: 10),
                      Text(
                        tr(
                          '${d.displayModel} · 未连接',
                          '${d.displayModel} · Disconnected',
                        ),
                        style: context.txt(19, weight: FontWeight.w700),
                      ),
                      const SizedBox(height: 16),
                      Wrap(
                        spacing: 10,
                        runSpacing: 8,
                        children: [
                          if (d.selectedAddress != null)
                            p.OutlinedButton.icon(
                              onPressed: () =>
                                  d.selectDevice(d.selectedAddress!),
                              icon: const Icon(
                                Icons.bluetooth_connected_rounded,
                              ),
                              label: Text(tr('尝试连接', 'Connect')),
                            ),
                          p.TextButton.icon(
                            onPressed: () => openDeviceLobby(
                              context,
                              d,
                              onConnected: onDeviceChanged,
                            ),
                            icon: const Icon(Icons.devices_rounded),
                            label: Text(tr('切换设备', 'Switch device')),
                          ),
                        ],
                      ),
                    ], inset: 20)
                  else
                    Panel([
                      Icon(
                        Icons.tune_rounded,
                        size: 32,
                        color: context.colors.primary,
                      ),
                      const SizedBox(height: 10),
                      Text(
                        tr('尚未添加耳机', 'No earbuds added yet'),
                        style: context.txt(19, weight: FontWeight.w700),
                      ),
                      const SizedBox(height: 16),
                      p.FilledButton.icon(
                        onPressed: () => chooseDevice(context, d),
                        icon: const Icon(Icons.bluetooth_rounded),
                        label: Text(tr('添加已配对耳机', 'Add paired earbuds')),
                      ),
                    ], inset: 20),
                  if (d.enduranceAddress != null) ...[
                    const SizedBox(height: 12),
                    Panel([_enduranceRow(context)]),
                  ],
                ] else ...[
                  _deviceHeader(context),
                  if (d.device['verified'] != true) ...[
                    const SizedBox(height: 10),
                    noticeBanner(
                      context,
                      tr(
                        '型号未匹配，仅显示已读到的状态。',
                        'Unknown model. Only reported settings are shown.',
                      ),
                    ),
                  ],
                  ..._sections(context),
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }

  List<Widget> _sections(BuildContext context) {
    final has = d.controls.containsKey;
    final noise = noiseControlCard(context, d);
    final codec = codecNames[d.value('codec')];

    List<Widget> group(String title, List<Widget> rows) =>
        rows.isEmpty ? const [] : [SectionHeader(title, top: 12), Panel(rows)];

    final sound = <Widget>[
      if (d.options('eq').isNotEmpty) MasterTuning(d),
      if (hasSoundSettings(d))
        row(
          context,
          Icons.tune_rounded,
          tr('均衡器与音效', 'EQ & sound effects'),
          value: d.options('eq').contains(d.value('eq'))
              ? null
              : activeEqLabel(d),
          tap: () => openSoundSettings(context, d),
        ),
      if (has('spatial'))
        deviceChoiceRow(
          context,
          d,
          'spatial',
          Icons.spatial_audio_rounded,
          tr('空间音频', 'Spatial audio'),
          spatialNames.localized,
          inlineValue: true,
        )
      else if (has('surround'))
        feature(context, d, 'surround'),
      if (has('hires'))
        feature(
          context,
          d,
          'hires',
          detail: d.value('hires') == 1 ? codec : null,
        ),
      for (final key in ['game', 'gaming'])
        if (has(key)) feature(context, d, key),
    ];
    return [
      if (noise != null || sound.isNotEmpty)
        SectionHeader(tr('声音', 'Sound'), top: 12),
      ?noise,
      if (noise != null && sound.isNotEmpty) const SizedBox(height: 12),
      if (sound.isNotEmpty) Panel(sound),
      ...group(tr('操控与佩戴', 'Controls and fit'), [
        if (d.controls.keys.any((key) => key.startsWith('gesture.')))
          row(
            context,
            Icons.touch_app_outlined,
            tr('耳机手势', 'Earbud gestures'),
            tap: () => openGestureSettings(context, d),
          )
        else
          ...cycleModeSettings(d),
        for (final key in [
          'wear',
          'holdVolume',
          'nod',
          'answer',
          'voiceCall',
          'callMic',
          'camera',
          'sleep',
        ])
          if (has(key)) feature(context, d, key),
        if (has('fit'))
          taskRow(
            context,
            d,
            'fit',
            tr('耳塞贴合度检测', 'Ear tip fit test'),
            Icons.hearing_rounded,
            detail: has('fitLeft') && d.value('fit') != 1
                ? fitSummary(d, compact: true)
                : tr('检测时请佩戴双耳', 'Wear both earbuds for the test'),
          ),
      ]),
      ...group(tr('连接与查找', 'Connect & find'), [
        if (has('dual')) feature(context, d, 'dual'),
        if (d.peers.isNotEmpty)
          row(
            context,
            Icons.devices_rounded,
            tr('多设备管理', 'Manage devices'),
            value: _multipointStatus(),
            tap: () => openMultipointSettings(context, d),
          ),
        if (has('ring'))
          taskRow(
            context,
            d,
            'ring',
            tr('查找耳机', 'Find earbuds'),
            Icons.notifications_active_outlined,
          ),
        for (final key in ['phone', 'lost', 'swift'])
          if (has(key)) feature(context, d, key),
      ]),
    ];
  }

  String? _multipointStatus() {
    final enabled = d.value('dual');
    if (enabled == 0) return tr('已关闭', 'Off');
    final peers = d.peers;
    if (peers.isEmpty) return enabled == 1 ? tr('已开启', 'On') : null;
    final count = peers.where((peer) => peer['connected'] == true).length;
    return tr('已连接 $count 台', '$count connected');
  }
}
