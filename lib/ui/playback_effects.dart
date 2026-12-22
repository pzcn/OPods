import 'package:flutter/services.dart';
import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../artwork.dart';
import '../device.dart';
import '../i18n.dart';
import 'model_preview.dart';
import 'shared.dart';

extension PlaybackEffectLabel on PlaybackEffect {
  String get label => switch (this) {
    PlaybackEffect.off => tr('关闭', 'Off'),
    PlaybackEffect.ambient => tr('自由流动', 'Ambient'),
    PlaybackEffect.music => tr('随声波动', 'Sound waves'),
  };
}

class PlaybackEffectsPage extends StatelessWidget {
  const PlaybackEffectsPage({super.key, required this.d});

  final Devices d;

  Future<void> _select(BuildContext context, PlaybackEffect mode) async {
    if (await d.setPlaybackEffect(mode) || !context.mounted) return;
    ScaffoldMessenger.of(context).showSnackBar(
      SnackBar(
        content: Text(
          tr('允许录音权限后可使用「随声波动」', 'Allow microphone access to use Sound waves'),
        ),
        action: SnackBarAction(
          label: tr('应用设置', 'App settings'),
          onPressed: () => d.settings('app'),
        ),
      ),
    );
  }

  @override
  Widget build(BuildContext context) => ListenableBuilder(
    listenable: d,
    builder: (context, _) {
      final mode = d.playbackEffect;
      final styles = [
        (Icons.blur_on_rounded, tr('漫雾', 'Drift')),
        (Icons.waves_rounded, tr('潮汐', 'Tide')),
        (Icons.cyclone_rounded, tr('旋流', 'Swirl')),
      ];
      return SettingsScaffold(
        title: tr('播放动效', 'Playback effects'),
        children: [
          _Preview(d: d),
          SectionHeader(tr('模式', 'Mode')),
          DraggableSegments<PlaybackEffect>(
            segments: [for (final m in PlaybackEffect.values) (m, m.label)],
            value: mode,
            onChanged: (m) => _select(context, m),
          ),
          const SizedBox(height: p.segmentedControlOverhangY),
          hint(
            context,
            tr(
              '仅「随声波动」需录音权限。只分析频谱，不保存音频。',
              'Microphone access is only needed for Sound waves. OPods analyzes the playback spectrum without saving audio.',
            ),
          ),
          if (mode != PlaybackEffect.off) ...[
            SectionHeader(tr('样式', 'Style'), top: 4),
            Row(
              spacing: 10,
              children: [
                for (final (index, style) in styles.indexed)
                  Expanded(
                    child: p.Card(
                      radius: 20,
                      isSelected: d.mistStyle == index,
                      fill: d.mistStyle == index
                          ? context.colors.primary.withValues(alpha: .13)
                          : null,
                      padding: const EdgeInsets.symmetric(
                        horizontal: 6,
                        vertical: 16,
                      ),
                      onPressed: () {
                        HapticFeedback.selectionClick();
                        d.setMistStyle(index);
                      },
                      child: Column(
                        spacing: 9,
                        children: [
                          Icon(
                            style.$1,
                            size: 30,
                            color: d.mistStyle == index
                                ? context.colors.primary
                                : context.faint,
                          ),
                          FittedBox(
                            fit: BoxFit.scaleDown,
                            child: Text(
                              style.$2,
                              style: context.txt(
                                15,
                                color: d.mistStyle == index
                                    ? context.colors.primary
                                    : null,
                                weight: FontWeight.w600,
                              ),
                            ),
                          ),
                        ],
                      ),
                    ),
                  ),
              ],
            ),
          ],
        ],
      );
    },
  );
}

class _Preview extends StatelessWidget {
  const _Preview({required this.d});

  final Devices d;

  @override
  Widget build(BuildContext context) {
    final mode = d.playbackEffect;
    final audio = d.effectAudioAddress;
    final example = mode == PlaybackEffect.music && audio == null;
    final reduce = MediaQuery.disableAnimationsOf(context);
    final caption = reduce
        ? tr('系统已关闭动画', 'System animations are off')
        : mode == PlaybackEffect.off
        ? tr('动效已关闭', 'Effects off')
        : example
        ? tr('示例节奏', 'Sample rhythm')
        : tr('预览', 'Preview');
    final image = d.productImage(d.displayProduct, d.displayColor);
    return Panel([
      LayoutBuilder(
        builder: (context, bounds) {
          final height = (bounds.maxWidth * .79).clamp(210.0, 312.0);
          return SizedBox(
            height: height,
            child: Stack(
              fit: StackFit.expand,
              alignment: Alignment.center,
              children: [
                TickerMode(
                  enabled: ModalRoute.isCurrentOf(context) != false,
                  child: AmbientGlow(
                    online: true,
                    hasDevice: true,
                    playing: mode != PlaybackEffect.off,
                    reactiveAddress: audio,
                    example: example,
                    style: d.mistStyle,
                    ancMode: d.value('anc'),
                    primary: context.colors.primary,
                    tertiary: context.colors.tertiary,
                    dark: context.dark,
                  ),
                ),
                Center(
                  child: SizedBox.square(
                    dimension: height * .77,
                    child: ProductVisual(
                      image: image,
                      online: true,
                      fallback: Center(
                        child: Icon(
                          Icons.earbuds_rounded,
                          size: height * .32,
                          color: context.colors.onSurface.withValues(
                            alpha: .78,
                          ),
                        ),
                      ),
                    ),
                  ),
                ),
                Positioned(
                  left: 12,
                  right: 12,
                  bottom: 13,
                  child: Text(
                    caption,
                    textAlign: TextAlign.center,
                    style: context.txt(
                      13,
                      color: context.faint,
                      weight: FontWeight.w600,
                    ),
                  ),
                ),
              ],
            ),
          );
        },
      ),
    ]);
  }
}
