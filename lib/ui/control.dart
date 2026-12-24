import 'package:material_ui/material_ui.dart';

import '../device.dart';
import '../i18n.dart';
import '../posture.dart';
import 'control_details.dart';
import 'device_controls.dart';
import 'device_lobby.dart';
import 'endurance.dart';
import 'golden_sound.dart';
import 'kit/ui.dart';
import 'listening_health.dart';
import 'posture.dart';
import 'shared.dart';
import 'task_window.dart';
import 'white_noise.dart';

class ControlPage extends StatelessWidget {
  const ControlPage({super.key, required this.d, this.onDeviceChanged});
  final VoidCallback? onDeviceChanged;

  final Devices d;

  Widget _miniBatteryPill(BuildContext context, int index, String title) {
    final part = d.part(index);
    final value = part['percent'] as int?;
    final charging = part['charging'] == true;
    final low = value != null && value <= 15;
    final chip = UiTonalChip(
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

  Widget _listeningHealthRow(BuildContext context) =>
      listeningOverview(d, (value, detail) {
        return row(
          context,
          Icons.hearing_rounded,
          tr('听音健康', 'Listening health'),
          detail: detail,
          value: value,
          tap: () => Navigator.of(context).push(
            MaterialPageRoute<void>(builder: (_) => ListeningHealthPage(d: d)),
          ),
        );
      });

  Widget _postureRow(BuildContext context) =>
      postureOverview(d, (label, duration) {
        return row(
          context,
          Icons.accessibility_new_rounded,
          tr('颈椎健康', 'Cervical health'),
          detail: duration == null
              ? null
              : tr('已监测 $duration', 'Tracked $duration'),
          value: label,
          tap: () => Navigator.of(context)
              .push(MaterialPageRoute<void>(builder: (_) => PosturePage(d: d))),
        );
      });

  Widget _whiteNoiseRow(BuildContext context) {
    final wn = d.whiteNoiseState;
    final status = wn.playing && wn.activeTrack != null
        ? tr(
            '播放中 · ${wn.activeTrack!.name}',
            'Playing · ${wn.activeTrack!.name}',
          )
        : wn.selectedTrack?.name;
    return row(
      context,
      Icons.spa_rounded,
      tr('白噪音与专注', 'White noise & focus'),
      value: status,
      tap: () => openWhiteNoise(context, d),
    );
  }

  Widget _goldenRow(BuildContext context) {
    final ready = d.controlsReady;
    if (!ready) {
      return _disabledRow(
        context,
        Icons.hearing_rounded,
        tr('黄金听感', 'Golden Sound'),
      );
    }
    final canFull = d.hasGolden || d.controls.containsKey('golden');
    final on = d.effectiveValue('golden') == 1;
    final recordName = d.goldenState?.recordName ?? '';
    final String value;
    if (d.controls.containsKey('golden')) {
      if (on) {
        value = recordName.isNotEmpty
            ? tr('已开启 · $recordName', 'On · $recordName')
            : tr('已开启', 'On');
      } else {
        value = d.hearingGains != null ? tr('已关闭', 'Off') : tr('去测试', 'Set up');
      }
    } else if (d.hearingGains != null) {
      value = recordName.isNotEmpty ? recordName : tr('已配置', 'Configured');
    } else {
      value = tr('去测试', 'Set up');
    }
    return row(
      context,
      Icons.hearing_rounded,
      tr('黄金听感', 'Golden Sound'),
      value: value,
      tap: canFull
          ? () => openGoldenSound(context, d)
          : () => hearingSheet(context, d),
    );
  }

  Widget _disabledRow(BuildContext context, IconData icon, String label) =>
      DisabledControls(
        disabled: true,
        child: row(context, icon, label, value: '—'),
      );

  Widget _switch(BuildContext context, String key, {String? detail}) =>
      d.controlsReady
      ? feature(context, d, key, detail: detail)
      : _disabledRow(context, switchIcon(key), switches.labelFor(key) ?? key);

  Widget _deviceHeader(BuildContext context, Set<String> keys) => Panel([
    Semantics(
      container: true,
      label: tr('耳机信息', 'Earbud info'),
      child: UiPressSurface(
        fill: Colors.transparent,
        shape: UiShape.zero,
        onPressed: () => openDeviceInfo(context, d),
        child: UiListRow(
          padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 12),
          horizontalTitleGap: 8,
          minVerticalPadding: 0,
          trailing: const UiDisclosureIndicator(),
          leading: settingIcon(context, Icons.headphones_rounded),
          title: Text(
            d.displayModel,
            maxLines: 1,
            overflow: TextOverflow.ellipsis,
            style: context.txt(16.5, weight: FontWeight.w700),
          ),
          subtitle: !d.isCurrentDeviceOnline
              ? Text(
                  d.isCurrentDeviceWorking
                      ? tr('正在连接…', 'Connecting…')
                      : tr('未连接', 'Disconnected'),
                )
              : d.device['controlsReady'] == false
              ? Text(tr('正在同步…', 'Syncing…'))
              : FittedBox(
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
    if (d.listeningAddress != null || d.mock) _listeningHealthRow(context),
    if (keys.contains('posture')) _postureRow(context),
    if (d.hasCurrentDevice || d.enduranceAddress != null || d.mock)
      _whiteNoiseRow(context),
    if (keys.contains('eco')) _switch(context, 'eco'),
  ]);

  @override
  Widget build(BuildContext context) {
    final keys = d.displayControlKeys;
    // Legacy saved devices have no capability inventory until the next sync.
    // Use the same grey placeholders as the dashboard in the meantime.
    if (!d.hasControlLayout &&
        (!d.isCurrentDeviceOnline || d.device['controlsReady'] == false) &&
        d.hasCurrentDevice) {
      keys.addAll(Devices.defaultDashboardFor(d.displayProduct));
    }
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
                (d.floatingBar && context.uiCapabilities.supportsFloatingBar
                        ? UiNavDock.insetOf(context)
                        : 0) +
                    24,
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
                    UiGlassGroup(
                      child: GlassHeaderButton(
                        icon: Icons.devices_rounded,
                        tooltip: tr('切换耳机', 'Switch earbuds'),
                        onTap: () => openDeviceLobby(
                          context,
                          d,
                          onEnter: onDeviceChanged,
                        ),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 12),
                if (d.isCurrentDeviceOnline &&
                    d.device['findPhone'] == true) ...[
                  UiButton.filledIcon(
                    onPressed: () => d.request('silence'),
                    icon: const Icon(Icons.notifications_off_outlined),
                    label: Text(tr('停止手机响铃', 'Stop phone ringing')),
                  ),
                  const SizedBox(height: 12),
                ],
                if (!d.hasCurrentDevice && d.enduranceAddress == null)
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
                    UiButton.filledIcon(
                      onPressed: () => chooseDevice(context, d),
                      icon: const Icon(Icons.bluetooth_rounded),
                      label: Text(tr('添加耳机', 'Add earbuds')),
                    ),
                  ], inset: 20)
                else ...[
                  if (!d.controlsReady &&
                      !keys.contains('posture') &&
                      d.postureAddress != null)
                    FutureBuilder<PostureHistory>(
                      key: ValueKey(d.postureAddress),
                      future: d.currentPostureHistory(),
                      builder: (ctx, snapshot) {
                        final history = snapshot.data;
                        final saved =
                            history != null &&
                            (history.buckets.isNotEmpty ||
                                history.mobility.isNotEmpty);
                        final effectiveKeys = saved
                            ? {...keys, 'posture'}
                            : keys;
                        return Column(
                          crossAxisAlignment: CrossAxisAlignment.stretch,
                          children: [
                            _deviceHeader(ctx, effectiveKeys),
                            ..._sections(ctx, effectiveKeys),
                          ],
                        );
                      },
                    )
                  else ...[
                    _deviceHeader(context, keys),
                    ..._sections(context, keys),
                  ],
                ],
              ],
            ),
          ),
        ),
      ),
    );
  }

  List<Widget> _sections(BuildContext context, Set<String> keys) {
    final has = keys.contains;
    final ready = d.controlsReady;
    final noise = noiseControlCard(context, d, keys);
    final codec = codecNames[d.value('codec')];

    List<Widget> group(String title, List<Widget> rows) =>
        rows.isEmpty ? const [] : [SectionHeader(title, top: 12), Panel(rows)];

    Widget link(
      IconData icon,
      String label,
      VoidCallback open, {
      String? value,
    }) => ready
        ? row(context, icon, label, value: value, tap: open)
        : _disabledRow(context, icon, label);

    Widget task(GuidedTask task, IconData icon, {String? detail}) =>
        ready || d.canStopTask(task.name)
        ? taskRow(context, d, task, icon, detail: detail)
        : _disabledRow(context, icon, task.title);

    final sound = <Widget>[
      if (ready && d.options('eq').isNotEmpty)
        MasterTuning(d)
      else if (!ready && has('eq'))
        _disabledRow(
          context,
          Icons.equalizer_rounded,
          tr('大师调音', 'Master tuning'),
        ),
      if (hasSoundSettings(keys))
        link(
          Icons.tune_rounded,
          tr('均衡器与音效', 'EQ & sound effects'),
          () => openSoundSettings(context, d),
          value: !ready || d.options('eq').contains(d.value('eq'))
              ? null
              : activeEqLabel(d),
        ),
      if (has('golden') || has('hearing') || d.hasGolden) _goldenRow(context),
      if (has('spatial'))
        ready
            ? spatialControlRow(context, d)
            : _disabledRow(
                context,
                Icons.spatial_audio_rounded,
                tr('空间音频', 'Spatial audio'),
              )
      else if (has('surround'))
        _switch(context, 'surround'),
      if (has('hires'))
        _switch(context, 'hires', detail: d.value('hires') == 1 ? codec : null),
      for (final key in ['game', 'gaming', 'gameAudio', 'gameEq'])
        if (has(key)) _switch(context, key),
    ];
    return [
      if (noise != null || sound.isNotEmpty)
        SectionHeader(tr('声音', 'Sound'), top: 12),
      ?noise,
      if (noise != null && sound.isNotEmpty) const SizedBox(height: 12),
      if (sound.isNotEmpty) Panel(sound),
      ...group(tr('操控与佩戴', 'Controls and fit'), [
        if (keys.any((key) => key.startsWith('gesture.')))
          link(
            Icons.touch_app_outlined,
            tr('耳机手势', 'Earbud gestures'),
            () => openGestureSettings(context, d),
          )
        else if (ready)
          ...cycleModeSettings(d)
        else ...[
          if (has('cycle'))
            _disabledRow(
              context,
              Icons.touch_app_outlined,
              has('cycleRight')
                  ? tr('左耳长按切换模式', 'Hold left to switch modes')
                  : tr('长按切换模式', 'Hold to switch modes'),
            ),
          if (has('cycleRight'))
            _disabledRow(
              context,
              Icons.touch_app_outlined,
              tr('右耳长按切换模式', 'Hold right to switch modes'),
            ),
        ],
        for (final key in [
          'wear',
          'adaptiveEar',
          'holdVolume',
          'nod',
          'answer',
          'voiceCall',
          'callMic',
          'camera',
          'sleep',
        ])
          if (has(key)) _switch(context, key),
        if (has('prompt'))
          ready
              ? DeviceLevelSlider(
                  d,
                  controlKey: 'prompt',
                  icon: Icons.volume_up_rounded,
                )
              : _disabledRow(
                  context,
                  Icons.volume_up_rounded,
                  levelKeys.labelFor('prompt') ?? 'prompt',
                ),
        if (has('fit'))
          task(
            GuidedTask.fit,
            Icons.hearing_rounded,
            detail: ready && has('fitLeft') && d.value('fit') != 1
                ? fitSummary(d, compact: true)
                : tr('检测时请佩戴双耳', 'Wear both earbuds for the test'),
          ),
      ]),
      ...group(tr('连接与查找', 'Connect & find'), [
        if (has('dual') || has('peers'))
          link(
            Icons.devices_rounded,
            multipointTitle,
            () => openMultipointSettings(context, d),
            value: ready ? multipointStatus(d) : null,
          ),
        if (has('ring'))
          task(GuidedTask.ring, Icons.notifications_active_outlined),
        for (final key in ['phone', 'lost', 'swift'])
          if (has(key)) _switch(context, key),
      ]),
    ];
  }
}
