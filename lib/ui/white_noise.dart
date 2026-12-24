import 'dart:async';
import 'dart:math' as math;

import 'package:flutter/services.dart' show HapticFeedback;
import 'package:material_ui/material_ui.dart';

import '../device.dart';
import '../i18n.dart';
import '../white_noise.dart';
import 'device_controls.dart';
import 'kit/ui.dart';
import 'shared.dart';

Future<void> openWhiteNoise(BuildContext context, Devices d) =>
    Navigator.of(context)
        .push(MaterialPageRoute<void>(builder: (_) => WhiteNoisePage(d: d)));

IconData _sceneIcon(String scene) => switch (scene) {
  'iceland' => Icons.ac_unit_rounded,
  'camping' => Icons.local_fire_department_rounded,
  'seashore' => Icons.waves_rounded,
  'meditation' => Icons.self_improvement_rounded,
  'rain' => Icons.water_drop_rounded,
  'custom' => Icons.audio_file_rounded,
  _ => Icons.spa_rounded,
};

List<Color> _scenePalette(BuildContext context, String scene) {
  final dark = context.dark;
  return switch (scene) {
    'iceland' =>
      dark
          ? const [Color(0xFF143542), Color(0xFF287A8C), Color(0xFF7BE4F5)]
          : const [Color(0xFFE1F5FA), Color(0xFF24859A), Color(0xFF0E6478)],
    'camping' =>
      dark
          ? const [Color(0xFF362116), Color(0xFFA85428), Color(0xFFF6B55E)]
          : const [Color(0xFFFDF0E1), Color(0xFFD66A2B), Color(0xFFB34C18)],
    'seashore' =>
      dark
          ? const [Color(0xFF102C42), Color(0xFF1C6B8A), Color(0xFF63D0D6)]
          : const [Color(0xFFE0F4F8), Color(0xFF1A7A9C), Color(0xFF0D5D78)],
    'meditation' =>
      dark
          ? const [Color(0xFF231E3A), Color(0xFF6455A8), Color(0xFFB9A8F6)]
          : const [Color(0xFFEEEBFA), Color(0xFF6151A8), Color(0xFF47378C)],
    _ => [
      context.colors.primary.withValues(alpha: dark ? 0.24 : 0.12),
      context.colors.primary,
      context.colors.primary,
    ],
  };
}

class WhiteNoisePage extends StatefulWidget {
  const WhiteNoisePage({super.key, required this.d});

  final Devices d;

  @override
  State<WhiteNoisePage> createState() => _WhiteNoisePageState();
}

class _WhiteNoisePageState extends State<WhiteNoisePage> {
  Timer? _countdownTick;
  double? _draftVolume;
  late final (int, String) _owner;
  bool _expired = false;
  bool get _current =>
      mounted &&
      !_expired &&
      d.isCurrentDeviceOnline &&
      _owner == (d.session, d.currentDeviceId.toUpperCase());

  Devices get d => widget.d;

  @override
  void initState() {
    super.initState();
    _owner = (d.session, d.currentDeviceId.toUpperCase());
    d.addListener(_onChanged);
    d.loadWhiteNoiseState();
    _countdownTick = Timer.periodic(const Duration(seconds: 1), (_) {
      if (_current && d.whiteNoiseState.timerEndsAt > 0) {
        setState(() {});
      }
    });
  }

  void _onChanged() {
    if (mounted && !_expired) setState(() => _expired = !_current);
  }

  @override
  void dispose() {
    _countdownTick?.cancel();
    d.removeListener(_onChanged);
    super.dispose();
  }

  Future<void> _toggleTrack(
    WhiteNoiseTrack track,
    WhiteNoiseState state,
  ) async {
    if (!_current) return;
    HapticFeedback.selectionClick();
    if (state.pendingPlayId == track.id ||
        (state.playing && state.activeTrackId == track.id)) {
      await d.stopWhiteNoise();
    } else if (track.downloaded) {
      await d.playWhiteNoise(track.id);
    } else {
      await d.downloadWhiteNoise(track.id, autoPlay: true);
    }
  }

  Future<void> _confirmDelete(WhiteNoiseTrack track) async {
    final ok = await confirmAction(
      context,
      title: track.custom
          ? tr('删除本地白噪音？', 'Remove custom audio?')
          : tr('删除音频缓存？', 'Remove cached audio?'),
      message: track.custom
          ? tr(
              '将从 OPods 移除「${track.name}」。',
              'Remove “${track.name}” from OPods.',
            )
          : tr(
              '将删除「${track.name}」的本地缓存，需要时可重新从欢律云端下载。',
              'Delete the local cache for “${track.name}”. You can re-download it anytime.',
            ),
      action: tr('删除', 'Delete'),
      destructive: true,
    );
    if (ok == true && _current) {
      await d.deleteWhiteNoise(track.id);
    }
  }

  @override
  Widget build(BuildContext context) {
    if (!_current) {
      return SettingsScaffold(
        title: tr('白噪音与专注', 'White noise & focus'),
        children: [
          unavailableContent(
            context,
            tr(
              '连接已变化，请返回后重新打开',
              'Connection changed. Go back and reopen this page.',
            ),
          ),
        ],
      );
    }
    final state = d.whiteNoiseState;
    final featured = state.activeTrack;
    final scene = featured?.scene ?? 'seashore';
    final palette = _scenePalette(context, scene);
    final nowMs = DateTime.now().millisecondsSinceEpoch;
    final remainingMs = state.timerEndsAt > nowMs
        ? state.timerEndsAt - nowMs
        : 0;
    final volume = (_draftVolume ?? state.volume).clamp(0.05, 1.0);
    final binding = d.focusGestureBindingLabel;
    final supportsFocus = d.supportsFocusGesture;

    return SettingsScaffold(
      title: tr('白噪音与专注', 'White noise & focus'),
      actions: [
        UiIconButton(
          tooltip: tr('同步欢律白噪音列表', 'Sync HeyMelody catalog'),
          icon: state.syncing
              ? pendingIcon(context, size: 18)
              : const Icon(Icons.cloud_sync_rounded),
          onPressed: state.syncing ? null : () => d.syncWhiteNoiseCatalog(),
        ),
      ],
      children: [
        Panel([
          _AmbientSoundStage(
            scene: scene,
            title: featured?.name ?? tr('白噪音', 'White noise'),
            playing: state.playing,
            downloading: state.pendingPlayId != null,
            countdownText: remainingMs > 0
                ? tr(
                    '定时 ${formatCountdown(remainingMs)}',
                    'Timer ${formatCountdown(remainingMs)}',
                  )
                : null,
            palette: palette,
            onToggle: featured == null
                ? null
                : () => _toggleTrack(featured, state),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(16, 14, 16, 14),
            child: Column(
              crossAxisAlignment: CrossAxisAlignment.stretch,
              children: [
                Row(
                  children: [
                    Icon(
                      Icons.volume_down_rounded,
                      size: 18,
                      color: context.faint,
                    ),
                    Expanded(
                      child: Material(
                        type: MaterialType.transparency,
                        child: UiSlider(
                          key: const ValueKey('whitenoise.volume'),
                          min: 0.05,
                          max: 1.0,
                          value: volume,
                          activeColor: palette[1],
                          onPreview: (v) => setState(() => _draftVolume = v),
                          onCommit: (v) {
                            setState(() => _draftVolume = null);
                            if (_current) d.setWhiteNoiseVolume(v);
                          },
                          onCancel: () => setState(() => _draftVolume = null),
                        ),
                      ),
                    ),
                    SizedBox(
                      width: 40,
                      child: Text(
                        '${(volume * 100).round()}%',
                        textAlign: TextAlign.end,
                        style: context.txt(
                          12.5,
                          weight: FontWeight.w700,
                          color: palette[1],
                        ),
                      ),
                    ),
                  ],
                ),
                const SizedBox(height: 8),
                Wrap(
                  spacing: 8,
                  runSpacing: 8,
                  children: [
                    for (final mins in const [0, 15, 30, 45, 60])
                      _timerChip(
                        context,
                        mins,
                        selected: state.timerMinutes == mins,
                        accent: palette[1],
                      ),
                  ],
                ),
                if (state.error != null && state.error!.isNotEmpty) ...[
                  const SizedBox(height: 10),
                  Text(
                    state.error!,
                    style: context.txt(12.5, color: context.colors.error),
                  ),
                ],
              ],
            ),
          ),
        ]),
        SectionHeader(tr('白噪音音源', 'Soundscapes')),
        Panel([
          for (var i = 0; i < state.tracks.length; i++) ...[
            if (i > 0)
              Divider(
                height: 1,
                indent: 56,
                color: context.colors.outlineVariant.withValues(alpha: 0.6),
              ),
            _buildTrackRow(context, state.tracks[i], state),
          ],
          if (state.tracks.isNotEmpty)
            Divider(
              height: 1,
              indent: 56,
              color: context.colors.outlineVariant.withValues(alpha: 0.6),
            ),
          row(
            context,
            Icons.library_music_outlined,
            tr('导入本地音频', 'Import local audio'),
            detail: tr(
              '支持 MP3、M4A、OGG、WAV、FLAC',
              'Supports MP3, M4A, OGG, WAV, FLAC',
            ),
            tap: () async {
              final ok = await d.importWhiteNoiseAudio();
              if (ok && _current) await d.loadWhiteNoiseState();
            },
          ),
        ]),
        if (supportsFocus) ...[
          SectionHeader(tr('耳机手势联动', 'Earbud gesture trigger')),
          Panel([
            UiListRow(
              padding: const EdgeInsets.symmetric(horizontal: 16, vertical: 10),
              leading: settingIcon(context, Icons.touch_app_outlined),
              title: Text(
                tr('手势一键启停白噪音', 'Toggle via earbud gesture'),
                style: context.txt(15.5, weight: FontWeight.w500),
              ),
              subtitle: Text(
                binding != null
                    ? tr(
                        '当前已绑定：$binding（专注模式），锁屏也可触发',
                        'Bound to $binding (Focus mode), works with screen off',
                      )
                    : d.hasFocusTrigger
                    ? tr('已收到耳机专注手势', 'Focus gesture detected')
                    : tr(
                        '将手势绑定为「耳机专注」即可一键启停',
                        'Bind a gesture to Zen Mode Air to toggle playback',
                      ),
                style: context.txt(12.5, color: context.faint),
              ),
              trailing: UiSwitch(
                value: state.gestureEnabled,
                onChanged: (v) {
                  HapticFeedback.selectionClick();
                  d.setWhiteNoiseGestureEnabled(v);
                },
              ),
            ),
            if (d.isCurrentDeviceOnline &&
                d.controls.keys.any((k) => k.startsWith('gesture.'))) ...[
              Divider(
                height: 1,
                indent: 56,
                color: context.colors.outlineVariant.withValues(alpha: 0.6),
              ),
              row(
                context,
                Icons.tune_rounded,
                tr('配置耳机手势', 'Configure earbud gestures'),
                value: binding ?? tr('未绑定专注', 'Not bound'),
                tap: () => openGestureSettings(context, d),
              ),
            ],
          ]),
        ],
      ],
    );
  }

  Widget _timerChip(
    BuildContext context,
    int minutes, {
    required bool selected,
    required Color accent,
  }) => InkWell(
    borderRadius: BorderRadius.circular(18),
    onTap: () {
      HapticFeedback.selectionClick();
      d.setWhiteNoiseTimer(minutes);
    },
    child: AnimatedContainer(
      duration: const Duration(milliseconds: 180),
      padding: const EdgeInsets.symmetric(horizontal: 11, vertical: 5),
      decoration: BoxDecoration(
        color: selected
            ? accent.withValues(alpha: context.dark ? 0.24 : 0.14)
            : context.colors.surfaceContainerHighest.withValues(alpha: 0.55),
        borderRadius: BorderRadius.circular(18),
        border: Border.all(
          color: selected
              ? accent.withValues(alpha: 0.55)
              : context.colors.outlineVariant.withValues(alpha: 0.6),
        ),
      ),
      child: Text(
        minutes == 0 ? tr('持续播放', 'Loop') : tr('$minutes 分钟', '${minutes}m'),
        style: context.txt(
          12,
          weight: selected ? FontWeight.w700 : FontWeight.w500,
          color: selected ? accent : context.faint,
        ),
      ),
    ),
  );

  Widget _buildTrackRow(
    BuildContext context,
    WhiteNoiseTrack track,
    WhiteNoiseState state,
  ) {
    final isPlaying = state.playing && state.activeTrackId == track.id;
    final isSelected = state.selectedTrackId == track.id;
    final isDownloading = state.downloadingId == track.id;
    final palette = _scenePalette(context, track.scene);

    final detailParts = <String>[
      if (track.custom)
        tr('本地导入', 'Local audio')
      else if (track.downloaded)
        tr('已下载', 'Downloaded')
      else
        tr('欢律云端 · 点击下载', 'HeyMelody cloud · Tap to download'),
      if (track.sizeBytes > 0) formatBytesCompact(track.sizeBytes),
      if (isSelected) tr('手势默认', 'Gesture default'),
    ];

    return row(
      context,
      isPlaying ? Icons.graphic_eq_rounded : _sceneIcon(track.scene),
      track.name,
      detail: detailParts.join(' · '),
      value: isPlaying ? tr('播放中', 'Playing') : null,
      tap: isDownloading && state.pendingPlayId != track.id
          ? null
          : () => _toggleTrack(track, state),
      end: isDownloading
          ? pendingIcon(context, size: 18)
          : Row(
              mainAxisSize: MainAxisSize.min,
              children: [
                if (!track.downloaded)
                  Icon(
                    Icons.cloud_download_outlined,
                    size: 19,
                    color: palette[1],
                  ),
                UiPopupAnchor(
                  bare: true,
                  placement: UiPopupPlacement.belowPoint,
                  targetBuilder: (open) => UiIconButton(
                    key: ValueKey('whitenoise.menu.${track.id}'),
                    tooltip: tr('更多操作', 'More options'),
                    icon: const Icon(Icons.more_vert_rounded),
                    onPressed: open,
                  ),
                  popupBuilder: (_) => UiPopupMenu(
                    items: [
                      if (!track.downloaded)
                        UiMenuItem(
                          label: tr('下载到本地', 'Download'),
                          onPressed: () {
                            if (_current) d.downloadWhiteNoise(track.id);
                          },
                        ),
                      if (!isSelected)
                        UiMenuItem(
                          label: tr('设为手势默认', 'Set as gesture default'),
                          onPressed: () {
                            if (_current) d.selectWhiteNoise(track.id);
                          },
                        ),
                      if (track.downloaded)
                        UiMenuItem(
                          label: track.custom
                              ? tr('删除本地音频', 'Delete audio')
                              : tr('清除缓存', 'Delete cache'),
                          danger: true,
                          onPressed: () => _confirmDelete(track),
                        ),
                    ],
                  ),
                ),
              ],
            ),
    );
  }
}

/// Serene animated atmospheric backdrop matching the selected white noise scene.
class _AmbientSoundStage extends StatefulWidget {
  const _AmbientSoundStage({
    required this.scene,
    required this.title,
    required this.playing,
    required this.downloading,
    required this.countdownText,
    required this.palette,
    required this.onToggle,
  });

  final String scene;
  final String title;
  final bool playing;
  final bool downloading;
  final String? countdownText;
  final List<Color> palette;
  final VoidCallback? onToggle;

  @override
  State<_AmbientSoundStage> createState() => _AmbientSoundStageState();
}

class _AmbientSoundStageState extends State<_AmbientSoundStage>
    with SingleTickerProviderStateMixin {
  late final AnimationController _anim = AnimationController(
    vsync: this,
    duration: const Duration(milliseconds: 5200),
  )..repeat();

  @override
  void dispose() {
    _anim.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final bg = widget.palette[0];
    final mid = widget.palette[1];
    final bright = widget.palette[2];

    return SizedBox(
      height: 196,
      width: double.infinity,
      child: Stack(
        fit: StackFit.expand,
        children: [
          AnimatedContainer(
            duration: const Duration(milliseconds: 420),
            decoration: BoxDecoration(
              gradient: LinearGradient(
                begin: Alignment.topLeft,
                end: Alignment.bottomRight,
                colors: [
                  bg,
                  mid.withValues(alpha: context.dark ? 0.42 : 0.2),
                ],
              ),
            ),
          ),
          AnimatedBuilder(
            animation: _anim,
            builder: (_, _) => CustomPaint(
              painter: _AmbientScenePainter(
                scene: widget.scene,
                phase: _anim.value,
                playing: widget.playing,
                mid: mid,
                bright: bright,
              ),
            ),
          ),
          Padding(
            padding: const EdgeInsets.fromLTRB(18, 16, 18, 16),
            child: Column(
              mainAxisAlignment: MainAxisAlignment.center,
              children: [
                GestureDetector(
                  key: const ValueKey('whitenoise.stage.toggle'),
                  onTap: widget.onToggle,
                  child: AnimatedContainer(
                    duration: const Duration(milliseconds: 240),
                    width: 64,
                    height: 64,
                    decoration: BoxDecoration(
                      color: mid,
                      shape: BoxShape.circle,
                      boxShadow: [
                        BoxShadow(
                          color: mid.withValues(
                            alpha: widget.playing ? 0.45 : 0.24,
                          ),
                          blurRadius: widget.playing ? 22 : 12,
                          spreadRadius: widget.playing ? 2 : 0,
                        ),
                      ],
                    ),
                    child: Center(
                      child: widget.downloading
                          ? const SizedBox(
                              width: 24,
                              height: 24,
                              child: CircularProgressIndicator(
                                strokeWidth: 2.5,
                                color: Colors.white,
                              ),
                            )
                          : Icon(
                              widget.playing
                                  ? Icons.pause_rounded
                                  : Icons.play_arrow_rounded,
                              size: 34,
                              color: Colors.white,
                            ),
                    ),
                  ),
                ),
                const SizedBox(height: 12),
                Text(
                  widget.title,
                  maxLines: 1,
                  overflow: TextOverflow.ellipsis,
                  style: context.txt(18, weight: FontWeight.w800),
                ),
                const SizedBox(height: 4),
                Text(
                  widget.downloading
                      ? tr(
                          '正在下载 · 轻点取消播放',
                          'Downloading · Tap to cancel playback',
                        )
                      : widget.countdownText ??
                            (widget.playing
                                ? tr('正在播放 · 轻点暂停', 'Playing · Tap to pause')
                                : tr('轻点开始专注聆听', 'Tap to begin listening')),
                  style: context.txt(12.5, color: context.faint),
                ),
              ],
            ),
          ),
        ],
      ),
    );
  }
}

class _AmbientScenePainter extends CustomPainter {
  const _AmbientScenePainter({
    required this.scene,
    required this.phase,
    required this.playing,
    required this.mid,
    required this.bright,
  });

  final String scene;
  final double phase;
  final bool playing;
  final Color mid;
  final Color bright;

  @override
  void paint(Canvas canvas, Size size) {
    final cycle = phase * math.pi * 2;
    final energy = playing ? 1.0 : 0.38;

    if (scene == 'meditation') {
      final center = Offset(size.width / 2, size.height * 0.44);
      for (var i = 0; i < 4; i++) {
        final t = (phase + i / 4) % 1;
        final r = 36 + t * size.height * 0.7;
        final a = math.sin(t * math.pi) * 0.3 * energy;
        canvas.drawCircle(
          center,
          r,
          Paint()
            ..color = bright.withValues(alpha: a)
            ..style = PaintingStyle.stroke
            ..strokeWidth = 2.0,
        );
      }
      return;
    }

    if (scene == 'camping') {
      // Gently rising warm campfire sparks.
      for (var i = 0; i < 12; i++) {
        final t = (phase + i * 0.083) % 1;
        final x =
            size.width * (0.14 + (i * 0.067)) +
            math.sin(cycle + i * 1.4) * 14 * energy;
        final y = size.height * (0.95 - t * 0.85);
        final a = math.sin(t * math.pi) * 0.55 * energy;
        canvas.drawCircle(
          Offset(x, y),
          2.0 + (i % 3) * 1.2,
          Paint()..color = bright.withValues(alpha: a),
        );
      }
    }

    // Layered harmonic waves for seashore / iceland / ambient / camping base.
    for (var layer = 0; layer < 3; layer++) {
      final path = Path();
      final baseY = size.height * (0.64 + layer * 0.12);
      final amp = (10.0 + layer * 4.5) * energy;
      final freq = 2.0 + layer * 0.65;
      final shift = cycle * (layer.isEven ? 1 : -1) + layer * 1.3;
      path.moveTo(0, size.height);
      for (var i = 0; i <= 40; i++) {
        final u = i / 40;
        final x = u * size.width;
        final y = baseY + math.sin(u * math.pi * freq + shift) * amp;
        path.lineTo(x, y);
      }
      path.lineTo(size.width, size.height);
      path.close();
      canvas.drawPath(
        path,
        Paint()
          ..color = (layer == 0 ? bright : mid).withValues(
            alpha: (0.12 - layer * 0.025) * (playing ? 1.2 : 0.7),
          ),
      );
    }
  }

  @override
  bool shouldRepaint(_AmbientScenePainter old) =>
      scene != old.scene ||
      phase != old.phase ||
      playing != old.playing ||
      mid != old.mid ||
      bright != old.bright;
}
