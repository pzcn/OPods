import 'dart:async';

import 'package:flutter/foundation.dart' show listEquals;
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../i18n.dart';
import '../device.dart';
import 'live_glyph.dart';
import 'live_status.dart';
import 'notification_preview.dart';
import 'shared.dart';

Map<String, String> get _pins => {
  'off': tr('关闭', 'Off'),
  'worn': tr('佩戴期间', 'While worn'),
  'connected': tr('连接期间', 'While connected'),
};
Map<String, String> get _contents => {
  'battery': tr('智能电量', 'Smart battery'),
  'anc': tr('降噪控制', 'Noise control'),
  'icon': tr('仅图标', 'Icon only'),
};
Map<int, String> get _steps => {
  0: tr('关闭', 'Off'),
  1: tr('每次变化', 'Every change'),
  5: tr('每下降 5%', 'Every 5% drop'),
  10: tr('每下降 10%', 'Every 10% drop'),
  20: tr('每下降 20%', 'Every 20% drop'),
};

typedef _Event = (String, String, IconData);

enum _Group {
  battery(
    ('电量与充电', 'Battery and charging'),
    Icons.battery_charging_full_rounded,
    [
      ('low', ('耳机低电量', 'Low earbud battery'), Icons.battery_alert_rounded),
      ('caseLow', ('充电盒低电量', 'Low case battery'), Icons.battery_1_bar_rounded),
      ('chargeStart', ('开始充电', 'Charging started'), Icons.bolt_rounded),
      ('chargeFull', ('充电完成', 'Charging complete'), Icons.battery_full_rounded),
    ],
  ),
  connection(
    ('连接与佩戴', 'Connection and wear'),
    Icons.bluetooth_connected_rounded,
    [
      ('connect', ('连接成功', 'Connected'), Icons.bluetooth_connected_rounded),
      ('caseBattery', ('充电盒电量', 'Case battery'), Icons.battery_std_rounded),
      ('wear', ('佩戴状态变化', 'Wear status changed'), Icons.hearing_rounded),
      ('dock', ('双耳入盒', 'Both earbuds in case'), Icons.earbuds_rounded),
      (
        'disconnect',
        ('意外断连', 'Unexpected disconnect'),
        Icons.bluetooth_disabled_rounded,
      ),
      ('reconnect', ('重新连接', 'Reconnected'), Icons.sync_rounded),
    ],
  ),
  control(
    ('操作反馈', 'Control feedback'),
    Icons.tune_rounded,
    [
      ('anc', ('降噪控制', 'Noise control'), Icons.graphic_eq_rounded),
      ('strength', ('降噪强度', 'ANC level'), Icons.tune_rounded),
      ('game', ('低延迟', 'Low latency'), Icons.sports_esports_outlined),
      ('spatial', ('空间音频', 'Spatial audio'), Icons.spatial_audio_rounded),
      ('wind', ('抗风噪', 'Wind reduction'), Icons.air_rounded),
      ('eq', ('音效切换', 'Sound effect changed'), Icons.equalizer_rounded),
      ('codec', ('音频编码变化', 'Codec changed'), Icons.hd_outlined),
      ('peers', ('多设备连接变化', 'Multipoint changes'), Icons.devices_rounded),
    ],
  ),
  special(
    ('特殊提醒', 'Special alerts'),
    Icons.notifications_active_outlined,
    [
      ('drop', ('耳机掉落', 'Earbud drop'), Icons.notification_important_outlined),
      ('findBuds', ('查找耳机', 'Find earbuds'), Icons.earbuds_outlined),
      ('findPhone', ('查找手机', 'Find phone'), Icons.phone_android_rounded),
    ],
  );

  const _Group(this._title, this.icon, this._events);
  final (String, String) _title;
  String get title => tr(_title.$1, _title.$2);
  final IconData icon;
  final List<(String, (String, String), IconData)> _events;

  Iterable<_Event> available(Devices d) => _events
      .where((item) => _available(d, item.$1))
      .map((item) => (item.$1, tr(item.$2.$1, item.$2.$2), item.$3));

  String summary(Devices d) {
    final options = d.liveOptions;
    if (this == battery && options.step != 0) return _steps[options.step]!;
    final count = available(d).where((item) => options.enabled(item.$1)).length;
    final gap = this == battery && options.gap > 0;
    return count == 0 && !gap
        ? tr('关闭', 'Off')
        : (isEnglish
              ? '${count + (gap ? 1 : 0)} selected'
              : '${count + (gap ? 1 : 0)} 项');
  }
}

// Allow configuration before pairing. Once a real headset reports its
// controls, offer only the operation feedback it can provide.
bool _available(Devices d, String key) {
  if (!d.isCurrentDeviceOnline || d.mock || d.device['verified'] != true) {
    return true;
  }
  return switch (key) {
    'strength' =>
      d.options('anc').where(const {3, 4, 5, 7, 8}.contains).length >= 2,
    'game' => gameControlKey(d) != null,
    'spatial' =>
      d.controls.containsKey('spatial') || d.controls.containsKey('surround'),
    'anc' || 'wind' || 'eq' || 'codec' => d.controls.containsKey(key),
    'peers' => d.controls.containsKey('dual') || d.peers.isNotEmpty,
    'drop' => d.controls.containsKey('lost'),
    'findBuds' => d.controls.containsKey('ring'),
    'findPhone' => d.device.containsKey('findPhone'),
    _ => true,
  };
}

class LiveNotificationSettingsPage extends StatelessWidget {
  const LiveNotificationSettingsPage({super.key, required this.d});

  final Devices d;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final options = d.liveOptions;
      final live = LiveStatus(d);
      final supported = live.supported;
      final granted = live.granted;
      final status = live.status;
      final permission = live.permission;
      final target = live.target;
      final brandHint = live.brandHint;
      return SettingsScaffold(
        title: tr('实时通知', 'Live Updates'),
        actions: [
          p.IconButton(
            tooltip: tr('恢复实时通知默认设置', 'Reset Live Updates'),
            onPressed: d.resetLiveNotification,
            icon: const Icon(Icons.restart_alt_rounded),
          ),
        ],
        children: [
          Panel([
            _LivePreview(d: d, scenes: _examples(d)),
            row(
              context,
              Icons.sensors_rounded,
              tr('启用实时通知', 'Enable Live Updates'),
              detail: status,
              tap: supported
                  ? () => d.updateNotification(live: !d.liveEnabled)
                  : null,
              end: p.Switch(
                semanticLabel: tr('启用实时通知', 'Enable Live Updates'),
                value: supported && d.liveEnabled,
                onChanged: supported
                    ? (v) => d.updateNotification(live: v)
                    : null,
              ),
            ),
            if (supported && !granted)
              row(
                context,
                Icons.verified_user_outlined,
                permission,
                tap: () => d.settings(target),
              ),
            ?live.history(context),
          ]),
          SectionHeader(tr('显示偏好', 'Display')),
          Panel([
            choiceRow(
              context,
              Icons.push_pin_outlined,
              tr('常驻显示', 'Keep visible'),
              options.pin,
              _pins,
              (value) => d.updateNotification(
                liveOptions: d.liveOptions.copyWith(pin: value),
              ),
            ),
            if (options.pin != 'off')
              choiceRow(
                context,
                Icons.view_day_outlined,
                tr('常驻内容', 'Always show'),
                options.content,
                _contents,
                (value) => d.updateNotification(
                  liveOptions: d.liveOptions.copyWith(content: value),
                ),
              ),
            choiceRow(
              context,
              Icons.timer_outlined,
              tr('提示时长', 'Duration'),
              options.duration,
              {
                3: tr('3 秒', '3 s'),
                5: tr('5 秒', '5 s'),
                10: tr('10 秒', '10 s'),
              },
              (value) => d.updateNotification(
                liveOptions: d.liveOptions.copyWith(duration: value),
              ),
            ),
            _toggle(context, d, (
              'screenOnly',
              tr('仅亮屏提示', 'Screen on only'),
              Icons.light_mode_outlined,
            )),
            _toggle(context, d, (
              'hideInApp',
              tr('应用内隐藏', 'Hide in app'),
              Icons.visibility_off_outlined,
            )),
          ]),
          SectionHeader(tr('智能提醒', 'Smart alerts')),
          Panel([
            for (final group in _Group.values)
              if (group.available(d).isNotEmpty)
                settingsLink(
                  context,
                  group.icon,
                  group.title,
                  group.summary(d),
                  () => Navigator.of(context).push(
                    MaterialPageRoute<void>(
                      builder: (_) => _GroupPage(d, group),
                    ),
                  ),
                ),
          ]),
          SectionHeader(tr('系统权限与兼容', 'Permissions & compatibility')),
          Panel([
            if (supported && granted)
              row(
                context,
                Icons.verified_user_outlined,
                tr('实时通知权限', 'Live Updates permission'),
                detail: permission,
                tap: () => d.settings(target),
              ),
            row(
              context,
              Icons.devices_other_rounded,
              tr('各品牌系统兼容说明', 'Device compatibility'),
              detail: tr(
                '查看小米、华为、荣耀、OPPO、vivo、三星等适配差异',
                'Xiaomi, Huawei, Honor, OPPO, vivo, Samsung & Pixel notes',
              ),
              tap: () => _openCompatibilitySheet(context, d, live),
            ),
          ]),
          if (supported)
            hint(
              context,
              brandHint != null
                  ? '$brandHint\n${tr('实际胶囊展示由系统决定，关闭后仍保留普通耳机通知。', 'Your system controls whether a status-bar chip appears. Turning this off keeps regular notifications.')}'
                  : tr(
                      '实际胶囊展示由系统决定，关闭后仍保留普通耳机通知。',
                      'Your system controls how updates appear. Turning this off keeps regular notifications.',
                    ),
            ),
        ],
      );
    },
  );
}

void _openCompatibilitySheet(
  BuildContext context,
  Devices d,
  LiveStatus live,
) {
  final current = live.brandFamily;
  sheet(context, d, tr('各品牌系统兼容说明', 'Device compatibility'), (ctx) {
    final entries = LiveStatus.compatibilityEntries;
    final ordered = [
      ...entries.where((e) => e.family == current),
      ...entries.where((e) => e.family != current),
    ];
    return [
      hint(
        ctx,
        tr(
          'OPods 使用 Android 16 原生「实时通知」接口（POST_PROMOTED_NOTIFICATIONS），能否显示为状态栏胶囊由手机系统决定，不影响普通通知栏卡片。',
          'OPods uses Android 16’s native Live Updates API (POST_PROMOTED_NOTIFICATIONS). Whether a status-bar chip appears depends on your ROM; regular notifications always work.',
        ),
      ),
      Panel([
        for (final entry in ordered)
          row(
            ctx,
            entry.family == current
                ? Icons.phone_android_rounded
                : Icons.devices_other_rounded,
            entry.family == current
                ? '${entry.brand} · ${tr('当前设备', 'This phone')}'
                : entry.brand,
            value: entry.support,
            detail: '${entry.systemUi}\n${entry.note}',
            color: entry.family == current ? ctx.colors.primary : null,
          ),
      ]),
    ];
  }, bound: false);
}

class _GroupPage extends StatelessWidget {
  const _GroupPage(this.d, this.group);

  final Devices d;
  final _Group group;

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final options = d.liveOptions;
      final events = group.available(d);
      return SettingsScaffold(
        title: group.title,
        children: [
          if (group == _Group.battery) ...[
            Panel([
              choiceRow(
                context,
                Icons.battery_std_rounded,
                tr('电量变化', 'Battery history'),
                options.step,
                _steps,
                (value) => d.updateNotification(
                  liveOptions: d.liveOptions.copyWith(step: value),
                ),
              ),
              choiceRow(
                context,
                Icons.compare_arrows_rounded,
                tr('双耳电量差异', 'Battery difference'),
                options.gap,
                {
                  0: tr('关闭', 'Off'),
                  10: tr('相差 10%', '10% gap'),
                  20: tr('相差 20%', '20% gap'),
                  30: tr('相差 30%', '30% gap'),
                },
                (value) => d.updateNotification(
                  liveOptions: d.liveOptions.copyWith(gap: value),
                ),
              ),
            ]),
            hint(
              context,
              tr(
                '只戴一只耳机时，优先显示佩戴侧的电量。',
                'When wearing one earbud, its battery takes priority.',
              ),
            ),
            SectionHeader(tr('低电量与充电', 'Low battery and charging')),
          ],
          if (events.isNotEmpty)
            Panel([for (final event in events) _toggle(context, d, event)])
          else
            hint(
              context,
              tr('当前耳机没有可用的提醒', 'No alerts available for these earbuds'),
            ),
          if (group == _Group.battery)
            hint(
              context,
              (isEnglish
                  ? 'Alert at ${d.lowThreshold}%. Adjust this in Notifications.'
                  : '电量降至 ${d.lowThreshold}% 时提醒，可在「通知栏」中调整。'),
            ),
          if (group == _Group.connection)
            hint(
              context,
              tr(
                '双耳正常入盒后断开连接，不会触发意外断连提醒。',
                'Returning both earbuds to the case will not trigger an unexpected disconnect alert.',
              ),
            ),
          if (group == _Group.control)
            hint(
              context,
              tr(
                '耳机确认切换后才会提示。首次连接读取设置时不会逐项提醒。',
                'Alerts appear after the earbuds confirm a change. Reading settings on connection stays silent.',
              ),
            ),
          if (group == _Group.special)
            hint(
              context,
              tr(
                '这里仅设置实时通知提示，普通通知请在「通知栏」中调整。',
                'These options only affect Live Updates. Adjust regular alerts in Notifications.',
              ),
            ),
        ],
      );
    },
  );
}

Widget _toggle(BuildContext context, Devices d, _Event event) {
  final (key, title, icon) = event;
  final value = d.liveOptions.enabled(key);
  void change(bool next) =>
      d.updateNotification(liveOptions: d.liveOptions.toggle(key, next));
  return row(
    context,
    icon,
    title,
    tap: () => change(!value),
    end: p.Switch(semanticLabel: title, value: value, onChanged: change),
  );
}

// The preview is a short, skippable demonstration. It never posts a
// notification or presents sample readings as live device data.
typedef _Scene = (String, String?, LiveGlyph, DemoScene);

List<_Scene> _examples(Devices d) {
  final options = d.liveOptions;
  bool show(String key) => options.enabled(key) && _available(d, key);
  final level = options.step == 0 ? 76 : 76 - options.step;
  final noise = demoNoiseLabel(d);
  final idle = switch (options.content) {
    'icon' => '',
    'anc' when noise != null => noise,
    _ => '$level%',
  };
  return [
    if (show('connect'))
      (tr('连接成功', 'Connected'), '76%', LiveGlyph.buds, DemoScene.daily),
    if (show('caseBattery'))
      (tr('充电盒电量', 'Case battery'), '60%', LiveGlyph.box, DemoScene.daily),
    if (show('wear'))
      (
        tr('仅佩戴右耳', 'Right earbud only'),
        '76%',
        LiveGlyph.right,
        DemoScene.right,
      ),
    if (show('anc') && noise != null)
      (tr('降噪控制', 'Noise control'), noise, LiveGlyph.buds, DemoScene.daily)
    else if (show('game'))
      (
        tr('切换低延迟', 'Toggle low latency'),
        tr('低延迟开启', 'Low lag'),
        LiveGlyph.buds,
        DemoScene.game,
      ),
    if (options.step != 0)
      (
        tr('电量变化', 'Battery change'),
        '$level%',
        LiveGlyph.buds,
        DemoScene.battery,
      ),
    if (show('low'))
      (
        tr('耳机低电量', 'Low earbud battery'),
        tr('右耳10%', 'R 10%'),
        LiveGlyph.alert,
        DemoScene.low,
      ),
    if (show('chargeStart'))
      (
        tr('开始充电', 'Charging started'),
        tr('双耳充电', 'Both'),
        LiveGlyph.charging,
        DemoScene.charging,
      ),
    if (show('findBuds'))
      (
        tr('查找耳机', 'Find earbuds'),
        tr('耳机响铃', 'Earbuds'),
        LiveGlyph.ring,
        DemoScene.ring,
      ),
    if (show('findPhone'))
      (
        tr('查找手机', 'Find phone'),
        tr('手机响铃', 'Phone'),
        LiveGlyph.ring,
        DemoScene.phone,
      ),
    if (options.pin == 'off')
      (
        tr('无提醒时自动隐藏', 'Hide between alerts'),
        null,
        LiveGlyph.buds,
        DemoScene.battery,
      )
    else
      (
        (isEnglish
            ? 'Pinned · ${_pins[options.pin]}'
            : '${_pins[options.pin]}常驻'),
        idle,
        LiveGlyph.buds,
        DemoScene.battery,
      ),
  ];
}

class _LivePreview extends StatefulWidget {
  const _LivePreview({required this.scenes, required this.d});
  final Devices d;

  final List<_Scene> scenes;

  @override
  State<_LivePreview> createState() => _LivePreviewState();
}

class _LivePreviewState extends State<_LivePreview> {
  Timer? _timer;
  int _index = 0;
  bool _expanded = false;
  String? _feedback;

  void _toggleCard() {
    setState(() {
      _expanded = !_expanded;
      _feedback = null;
    });
    _schedule();
  }

  bool get _last => _index == widget.scenes.length - 1;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    _schedule();
  }

  @override
  void didUpdateWidget(_LivePreview oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (listEquals(oldWidget.scenes, widget.scenes)) return;
    _feedback = null;
    // A pin/content edit should immediately show the idle appearance.
    _index = oldWidget.scenes.last != widget.scenes.last
        ? widget.scenes.length - 1
        : 0;
    _schedule();
  }

  void _schedule() {
    _timer?.cancel();
    if (_expanded ||
        _last ||
        MediaQuery.disableAnimationsOf(context) ||
        ModalRoute.isCurrentOf(context) != true) {
      return;
    }
    _timer = Timer(const Duration(milliseconds: 1800), () {
      if (ModalRoute.isCurrentOf(context) == true) _next();
    });
  }

  void _next() {
    setState(() {
      _feedback = null;
      _index = _last ? 0 : _index + 1;
    });
    _schedule();
  }

  @override
  void dispose() {
    _timer?.cancel();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final (label, text, icon, scene) = widget.scenes[_index];
    final glyph = _feedback == null ? icon : LiveGlyph.buds;
    final toggle = _expanded
        ? tr('收起预览', 'Collapse preview')
        : tr('展开预览', 'Expand preview');
    return Padding(
      padding: const EdgeInsets.fromLTRB(16, 16, 16, 0),
      child: Column(
        children: [
          Semantics(
            button: true,
            label: toggle,
            child: GestureDetector(
              key: const ValueKey('livePreviewToggle'),
              behavior: HitTestBehavior.opaque,
              onTap: _toggleCard,
              child: MediaQuery.withClampedTextScaling(
                maxScaleFactor: 1.2,
                child: _StatusBar(text: _feedback ?? text, icon: glyph),
              ),
            ),
          ),
          Row(
            children: [
              Expanded(
                child: Text(
                  _feedback == null
                      ? (isEnglish ? 'Demo · $label' : '演示 · $label')
                      : tr('演示 · 操作反馈', 'Demo · Controls'),
                  style: context.txt(13, color: context.faint),
                ),
              ),
              p.IconButton(
                tooltip: toggle,
                icon: Icon(
                  _expanded
                      ? Icons.expand_less_rounded
                      : Icons.expand_more_rounded,
                ),
                onPressed: _toggleCard,
              ),
              if (widget.scenes.length > 1)
                p.IconButton(
                  iconSize: 19,
                  tooltip: _last
                      ? tr('重新演示', 'Replay')
                      : tr('下一个场景', 'Next scene'),
                  icon: Icon(
                    _last ? Icons.replay_rounded : Icons.skip_next_rounded,
                  ),
                  onPressed: _next,
                ),
            ],
          ),
          AnimatedSize(
            alignment: Alignment.topCenter,
            duration: MediaQuery.disableAnimationsOf(context)
                ? Duration.zero
                : const Duration(milliseconds: 220),
            curve: Curves.easeOutCubic,
            child: !_expanded
                ? const SizedBox(width: double.infinity)
                : Column(
                    crossAxisAlignment: CrossAxisAlignment.stretch,
                    children: [
                      NotificationPreview(
                        key: ValueKey((_index, widget.d.session, scene)),
                        d: widget.d,
                        scene: scene,
                        glyph: glyph,
                        onFeedback: (text) => setState(() => _feedback = text),
                      ),
                      Padding(
                        padding: const EdgeInsets.symmetric(vertical: 10),
                        child: Text(
                          tr(
                            '点按仅演示，不会控制耳机。',
                            'Preview only. Taps do not control your earbuds.',
                          ),
                          style: context.txt(12, color: context.faint),
                        ),
                      ),
                    ],
                  ),
          ),
          const p.Divider(height: 1),
        ],
      ),
    );
  }
}

class _StatusBar extends StatelessWidget {
  const _StatusBar({required this.text, required this.icon});

  // null hides the chip, an empty string keeps just its icon.
  final String? text;
  final LiveGlyph icon;

  @override
  Widget build(BuildContext context) {
    final c = context.colors;
    final ink =
        const {
          LiveGlyph.alert,
          LiveGlyph.ring,
          LiveGlyph.charging,
        }.contains(icon)
        ? Colors.white
        : c.onPrimary;
    return p.Surface(
      color: const Color(0xff12151a),
      shape: p.AppShape.all(14),
      child: Padding(
        padding: const EdgeInsets.symmetric(horizontal: 13, vertical: 12),
        child: Row(
          children: [
            Text(
              '09:41',
              style: context.txt(
                13,
                weight: FontWeight.w700,
                color: Colors.white,
              ),
            ),
            const SizedBox(width: 8),
            Expanded(
              child: Align(
                alignment: Alignment.centerLeft,
                child: AnimatedSwitcher(
                  duration: const Duration(milliseconds: 180),
                  child: text == null
                      ? const SizedBox(height: 26)
                      : ConstrainedBox(
                          key: ValueKey((text, icon)),
                          constraints: const BoxConstraints(maxWidth: 96),
                          child: p.Surface(
                            color: switch (icon) {
                              LiveGlyph.alert => const Color(0xffba342d),
                              LiveGlyph.ring => const Color(0xffa85b00),
                              LiveGlyph.charging => const Color(0xff167444),
                              _ => c.primary,
                            },
                            shape: p.AppShape.full,
                            child: Padding(
                              padding: const EdgeInsets.symmetric(
                                horizontal: 9,
                                vertical: 5,
                              ),
                              child: Row(
                                mainAxisSize: MainAxisSize.min,
                                children: [
                                  LiveMark(icon, ink),
                                  if (text!.isNotEmpty) ...[
                                    const SizedBox(width: 4),
                                    Flexible(
                                      child: FittedBox(
                                        fit: BoxFit.scaleDown,
                                        child: Text(
                                          text!,
                                          maxLines: 1,
                                          style: context.txt(
                                            12,
                                            color: ink,
                                            weight: FontWeight.w700,
                                          ),
                                        ),
                                      ),
                                    ),
                                  ],
                                ],
                              ),
                            ),
                          ),
                        ),
                ),
              ),
            ),
            const SizedBox(width: 6),
            const Icon(
              Icons.signal_cellular_alt_rounded,
              size: 15,
              color: Colors.white,
            ),
            const SizedBox(width: 4),
            const Icon(Icons.wifi_rounded, size: 15, color: Colors.white),
            const SizedBox(width: 4),
            const Icon(
              Icons.battery_full_rounded,
              size: 15,
              color: Colors.white,
            ),
          ],
        ),
      ),
    );
  }
}
