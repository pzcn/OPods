import 'dart:math' as math;

import 'package:material_ui/material_ui.dart';
import 'package:prism_ui/prism_ui.dart' as p;

import '../device.dart';
import '../i18n.dart';
import '../posture.dart';
import 'shared.dart';
import 'task_illustration.dart';

/// The names correspond to the five start/stop controls in the earbud driver.
enum GuidedTask {
  fit,
  ring,
  personal,
  postureCalibrate,
  postureDetect;

  String get title => switch (this) {
    fit => tr('耳塞贴合度检测', 'Ear tip fit test'),
    ring => tr('查找耳机', 'Find earbuds'),
    personal => tr('个性化降噪校准', 'Personalized ANC calibration'),
    postureCalibrate => tr('颈椎水平校准', 'Posture calibration'),
    postureDetect => tr('颈椎活动度检测', 'Neck mobility test'),
  };
}

Widget taskRow(
  BuildContext context,
  Devices d,
  GuidedTask task,
  IconData icon, {
  String? detail,
}) {
  final active = d.value(task.name) == 1;
  final action = d.editable ? () => openTaskWindow(context, d, task) : null;
  return row(
    context,
    icon,
    task.title,
    detail: detail,
    tap: action,
    end: p.TextButton(
      style: p.ButtonStyle.from(
        minimumSize: const Size(48, 48),
        padding: const EdgeInsets.symmetric(horizontal: 4),
        tapTargetSize: p.TapTargetSize.shrinkWrap,
      ),
      onPressed: action,
      child: Text(active ? tr('停止', 'Stop') : tr('开始', 'Start')),
    ),
  );
}

Future<void> openTaskWindow(
  BuildContext context,
  Devices d,
  GuidedTask task, {
  int? step,
}) async {
  if (!d.editable || !d.controls.containsKey(task.name)) return;
  // Active shortcuts must still silence the earbuds in one tap.
  if ((d.value(task.name) ?? 0) > 0) {
    d.stopTask(task.name);
    return;
  }
  assert(task != GuidedTask.postureDetect || step != null);
  await p.showFloatingDialog<void>(
    context: context,
    child: _TaskWindow(
      d: d,
      task: task,
      step: step,
      session: d.session,
      deviceId: d.currentDeviceId,
    ),
  );
}

enum _Stage { ready, starting, running, stopping, ended, failed, disconnected }

class _TaskWindow extends StatefulWidget {
  const _TaskWindow({
    required this.d,
    required this.task,
    required this.step,
    required this.session,
    required this.deviceId,
  });

  final Devices d;
  final GuidedTask task;
  final int? step;
  final int session;
  final String deviceId;

  @override
  State<_TaskWindow> createState() => _TaskWindowState();
}

class _TaskWindowState extends State<_TaskWindow> {
  Devices get d => widget.d;
  GuidedTask get task => widget.task;
  String get key => task.name;
  MobilityDirection? get direction => mobilityDirectionFor(widget.step ?? 0);
  bool get _sameDevice =>
      d.session == widget.session &&
      d.currentDeviceId == widget.deviceId &&
      d.isCurrentDeviceOnline &&
      d.device['verified'] == true &&
      d.controls.containsKey(key);

  _Stage _stage = _Stage.ready;
  String? _result;
  String? _error;
  double? _peak;
  Data? _beforeStart;
  String? _previousResult;

  bool get _active => _stage == _Stage.running || _stage == _Stage.starting;

  @override
  void initState() {
    super.initState();
    d.addListener(_onUpdate);
  }

  @override
  void dispose() {
    d.removeListener(_onUpdate);
    _stopIfNeeded();
    super.dispose();
  }

  void _stopIfNeeded() {
    if (!_active || !_sameDevice) return;
    _stage = _Stage.stopping;
    // This must also cancel an outstanding start before its first snapshot.
    d.stopTask(key);
  }

  void _onUpdate() {
    if (_stage == _Stage.disconnected) return;
    setState(() {
      if (!_sameDevice) {
        _stage = _Stage.disconnected;
        return;
      }
      if (!_active && _stage != _Stage.stopping) return;
      final posture = d.postureState;
      final running = switch (task) {
        GuidedTask.postureCalibrate => posture?.calibrating == true,
        GuidedTask.postureDetect => posture?.activeStep == widget.step,
        _ => d.value(key) == 1,
      };
      if (running) {
        if (_stage != _Stage.stopping) _stage = _Stage.running;
        if (direction != null && posture?.liveAngle != null) {
          _peak = math.max(_peak ?? 0, posture!.liveAngle!);
        }
        return;
      }
      if (d.device['busy'] == key) return;
      // A settings or local-history notification is not a command response.
      final result = d.device['result'] as String?;
      if (_stage == _Stage.starting &&
          d.problem == null &&
          (result == null ||
              result == 'accepted' ||
              (identical(d.device, _beforeStart) &&
                  result == _previousResult))) {
        return;
      }
      _result = result;
      _error =
          d.problem ??
          (const {
                'accepted',
                'testing',
                'fitDone',
                'calibrated',
                'postureCalibrated',
                'postureCalibrating',
                'postureDetecting',
              }.contains(result)
              ? null
              : d.issue);
      _stage = _error == null ? _Stage.ended : _Stage.failed;
    });
  }

  void _press() {
    if (!_sameDevice || _stage == _Stage.disconnected) return;
    if (_active) {
      setState(_stopIfNeeded);
      return;
    }
    if (!d.editable || _stage == _Stage.stopping || (d.value(key) ?? 0) != 0) {
      return;
    }
    setState(() {
      _beforeStart = d.device;
      _previousResult = d.device['result'] as String?;
      _stage = _Stage.starting;
      _peak = null;
      _result = null;
      _error = null;
    });
    d.change(key, widget.step ?? 1, expected: widget.session);
  }

  String get _instruction => switch (task) {
    GuidedTask.ring => tr(
      '两只耳机会同时响铃。请先摘下，放在远离耳朵的桌面上。',
      'Both earbuds will ring. Take them out and place them on a table away from your ears.',
    ),
    GuidedTask.fit => tr(
      '戴好左右耳机，轻轻旋转耳塞，让耳塞贴合耳道。检测时保持安静。',
      'Put in both earbuds. Gently twist each tip for a snug seal and stay quiet during the test.',
    ),
    GuidedTask.personal => tr(
      '在安静的环境中戴好双耳，校准时不要说话或调整耳机。',
      'Wear both earbuds in a quiet place. Avoid talking or adjusting them during calibration.',
    ),
    GuidedTask.postureCalibrate => tr(
      '戴好两只耳机，坐直并平视前方。校准时请保持头部静止。',
      'Wear both earbuds. Sit upright, look straight ahead and keep your ears level. Hold still during calibration.',
    ),
    GuidedTask.postureDetect => tr(
      '戴好两只耳机，放松肩部。${direction!.hint}，然后缓慢回正。',
      'Wear both earbuds and relax your shoulders. ${direction!.hint}, then slowly return to center.',
    ),
  };

  bool get _hasFit =>
      task == GuidedTask.fit &&
      (d.value('fitLeft') != null || d.value('fitRight') != null);

  String get _heading {
    if (_stage == _Stage.failed) return tr('未能完成', 'Unable to complete');
    if (_stage == _Stage.stopping) return tr('正在停止…', 'Stopping…');
    if (_stage == _Stage.starting) return tr('正在启动…', 'Starting…');
    if (_stage == _Stage.running) {
      return switch (task) {
        GuidedTask.ring => tr('正在响铃', 'Ringing'),
        GuidedTask.fit => tr('正在检测贴合度', 'Testing the seal'),
        GuidedTask.postureDetect => direction!.label,
        _ => tr('正在校准', 'Calibrating'),
      };
    }
    if (_stage == _Stage.ended) {
      if (_result == 'postureCalibrated' || _result == 'calibrated') {
        return tr('校准完成', 'Calibration complete');
      }
      if (_result == 'fitDone' && _hasFit) return tr('检测完成', 'Test complete');
      if (task == GuidedTask.ring) return tr('响铃已停止', 'Ringing stopped');
      if (direction == null) return tr('已停止', 'Stopped');
    }
    return switch (task) {
      GuidedTask.ring => tr('确认已摘下双耳？', 'Have you taken out both earbuds?'),
      GuidedTask.fit => tr('调整耳塞位置', 'Adjust the ear tips'),
      GuidedTask.personal => tr('双耳佩戴，保持安静', 'Find a quiet spot'),
      GuidedTask.postureCalibrate => tr('平视前方，保持水平', 'Look straight ahead'),
      GuidedTask.postureDetect => direction!.label,
    };
  }

  String get _action {
    if (_stage == _Stage.stopping) return tr('正在停止…', 'Stopping…');
    if (_active) {
      return switch (task) {
        GuidedTask.ring => tr('停止响铃', 'Stop ringing'),
        GuidedTask.fit || GuidedTask.postureDetect => tr('停止检测', 'Stop test'),
        _ => tr('停止校准', 'Stop calibration'),
      };
    }
    if (task == GuidedTask.ring) return tr('已摘下，播放', 'Yes, play sound');
    if (_stage == _Stage.failed) return tr('重试', 'Try again');
    final retry = _stage == _Stage.ended;
    return switch (task) {
      GuidedTask.fit || GuidedTask.postureDetect =>
        retry ? tr('再次检测', 'Test again') : tr('开始检测', 'Start test'),
      _ => retry ? tr('重新校准', 'Recalibrate') : tr('开始校准', 'Start calibration'),
    };
  }

  Widget _metrics(BuildContext context) {
    Widget pair(String label, String value, {bool warning = false}) => Expanded(
      child: Column(
        children: [
          Text(
            label,
            style: context.txt(12, color: context.faint),
            textAlign: TextAlign.center,
          ),
          const SizedBox(height: 4),
          Text(
            value,
            style: context.txt(
              17,
              weight: FontWeight.w700,
              color: warning ? context.colors.error : context.colors.onSurface,
            ),
            textAlign: TextAlign.center,
          ),
        ],
      ),
    );
    Widget bar(Widget a, Widget b) => Container(
      margin: const EdgeInsets.only(top: 16),
      padding: const EdgeInsets.symmetric(vertical: 12, horizontal: 8),
      decoration: BoxDecoration(
        color: context.colors.onSurface.withValues(alpha: .045),
        borderRadius: BorderRadius.circular(18),
      ),
      child: Row(
        children: [
          a,
          Container(width: 1, height: 30, color: context.hair),
          b,
        ],
      ),
    );
    if (_hasFit && _result == 'fitDone') {
      final left = d.value('fitLeft'), right = d.value('fitRight');
      return bar(
        pair(tr('左耳', 'Left'), fitText(left), warning: left == 6),
        pair(tr('右耳', 'Right'), fitText(right), warning: right == 6),
      );
    }
    if (direction != null && (_active || _peak != null)) {
      final posture = d.postureState;
      final live = posture?.activeStep == widget.step
          ? posture?.liveAngle
          : null;
      String degrees(double? v) => v == null ? '—' : '${v.toStringAsFixed(1)}°';
      return bar(
        pair(tr('实时角度', 'Live angle'), degrees(live)),
        pair(tr('本次峰值', 'Peak'), degrees(_peak)),
      );
    }
    return const SizedBox.shrink();
  }

  String get _detail {
    if (_error != null) return _error!;
    if (_stage == _Stage.running) {
      return switch (task) {
        GuidedTask.ring => tr(
          '循声寻找两只耳机。停止响铃后再佩戴。',
          'Follow the sound. Stop ringing before putting the earbuds back in.',
        ),
        GuidedTask.fit || GuidedTask.personal => tr(
          '请保持安静，等待耳机返回结果。',
          'Stay quiet and wait for the earbud results.',
        ),
        GuidedTask.postureCalibrate => tr(
          '请保持头部静止，等待耳机确认。',
          'Keep your head still until the earbuds confirm calibration.',
        ),
        GuidedTask.postureDetect => direction!.hint,
      };
    }
    if (_stage == _Stage.ended) {
      if (_result == 'fitDone' && _hasFit) {
        return d.value('fitLeft') == 1 && d.value('fitRight') == 1
            ? tr('两侧耳塞都很贴合。', 'Both ear tips have a good seal.')
            : tr(
                '可调整佩戴位置或更换耳塞尺寸后再测。',
                'Adjust the fit or try another tip size and test again.',
              );
      }
      if (_result == 'calibrated') {
        return tr(
          '耳机已完成个性化降噪校准。',
          'Your earbuds have finished calibrating noise cancellation.',
        );
      }
      if (_result == 'postureCalibrated') {
        return tr(
          '耳机已记录头部的水平位置。',
          'Your earbuds recorded the level position of your head.',
        );
      }
      if (_peak != null) {
        return tr(
          '关闭后可选择其他方向，或保存本次记录。',
          'Close to test another direction or save your results.',
        );
      }
    }
    return _instruction;
  }

  @override
  Widget build(BuildContext context) {
    final disconnected = !_sameDevice || _stage == _Stage.disconnected;
    final canPress = _active || (d.editable && _stage != _Stage.stopping);
    void close() => Navigator.of(context).pop();
    return PopScope<void>(
      onPopInvokedWithResult: (popped, _) {
        if (popped) _stopIfNeeded();
      },
      child: Center(
        child: Padding(
          padding: const EdgeInsets.all(16),
          child: ConstrainedBox(
            constraints: const BoxConstraints(maxWidth: 400),
            child: Material(
              key: const ValueKey('taskWindow'),
              color: context.card,
              borderRadius: BorderRadius.circular(30),
              clipBehavior: Clip.antiAlias,
              child: Column(
                mainAxisSize: MainAxisSize.min,
                crossAxisAlignment: CrossAxisAlignment.stretch,
                children: [
                  Padding(
                    padding: const EdgeInsets.fromLTRB(22, 10, 8, 6),
                    child: Row(
                      children: [
                        Expanded(
                          child: Semantics(
                            namesRoute: true,
                            header: true,
                            child: Text(
                              task.title,
                              style: context.txt(17, weight: FontWeight.w700),
                            ),
                          ),
                        ),
                        p.IconButton(
                          key: const ValueKey('taskClose'),
                          tooltip: tr('关闭', 'Close'),
                          onPressed: close,
                          icon: const Icon(Icons.close_rounded),
                        ),
                      ],
                    ),
                  ),
                  Flexible(
                    child: SingleChildScrollView(
                      padding: const EdgeInsets.symmetric(horizontal: 20),
                      child: Column(
                        crossAxisAlignment: CrossAxisAlignment.stretch,
                        children: [
                          if (disconnected)
                            Padding(
                              padding: const EdgeInsets.symmetric(vertical: 16),
                              child: Text(
                                tr(
                                  '连接已变化，请关闭后重新打开',
                                  'Connection changed. Close and reopen to continue.',
                                ),
                                style: context.txt(16),
                              ),
                            )
                          else ...[
                            _Illustration(
                              key: const ValueKey('taskIllustration'),
                              task: task,
                              step: widget.step,
                              active: _stage == _Stage.running,
                              ended: _stage == _Stage.ended,
                            ),
                            const SizedBox(height: 18),
                            Semantics(
                              liveRegion: true,
                              child: Text(
                                _heading,
                                textAlign: TextAlign.center,
                                style: context.txt(20, weight: FontWeight.w700),
                              ),
                            ),
                            const SizedBox(height: 8),
                            Text(
                              _detail,
                              textAlign: TextAlign.center,
                              style: context
                                  .txt(
                                    14,
                                    color: _error == null
                                        ? context.faint
                                        : context.colors.error,
                                  )
                                  .copyWith(height: 1.5),
                            ),
                            _metrics(context),
                          ],
                        ],
                      ),
                    ),
                  ),
                  Padding(
                    key: const ValueKey('taskAction'),
                    padding: const EdgeInsets.all(20),
                    child: p.FilledButton(
                      key: ValueKey(disconnected || canPress),
                      onPressed: disconnected
                          ? close
                          : canPress
                          ? _press
                          : null,
                      child: Text(
                        disconnected ? tr('关闭', 'Close') : _action,
                        textAlign: TextAlign.center,
                      ),
                    ),
                  ),
                ],
              ),
            ),
          ),
        ),
      ),
    );
  }
}

class _Illustration extends StatefulWidget {
  const _Illustration({
    super.key,
    required this.task,
    required this.step,
    required this.active,
    required this.ended,
  });
  final GuidedTask task;
  final int? step;
  final bool active;
  final bool ended;
  @override
  State<_Illustration> createState() => _IllustrationState();
}

class _IllustrationState extends State<_Illustration>
    with SingleTickerProviderStateMixin {
  late final AnimationController _loop = AnimationController(vsync: this);
  double get _cycles => widget.active ? 4.5 : 1.5;
  bool? _reduced;

  @override
  void didChangeDependencies() {
    super.didChangeDependencies();
    final reduced = MediaQuery.disableAnimationsOf(context);
    if (reduced == _reduced) return;
    _reduced = reduced;
    _play();
  }

  @override
  void didUpdateWidget(_Illustration oldWidget) {
    super.didUpdateWidget(oldWidget);
    if (oldWidget.active != widget.active ||
        oldWidget.step != widget.step ||
        oldWidget.ended != widget.ended) {
      _play();
    }
  }

  void _play() {
    if (_reduced == true || widget.ended) {
      _loop.value = 1;
      return;
    }
    // End on the demonstrated pose without jumping on the final frame.
    _loop.duration = Duration(milliseconds: (3400 * _cycles).round());
    _loop.forward(from: 0);
  }

  @override
  void dispose() {
    _loop.dispose();
    super.dispose();
  }

  @override
  Widget build(BuildContext context) {
    final dark = context.dark;
    final accent = context.colors.primary;
    return ClipRRect(
      borderRadius: BorderRadius.circular(22),
      child: ColoredBox(
        color: accent.withValues(alpha: dark ? .09 : .065),
        child: AspectRatio(
          aspectRatio: 320 / 194,
          child: RepaintBoundary(
            child: AnimatedBuilder(
              animation: _loop,
              builder: (context, _) {
                final phase = _loop.value * _cycles % 1;
                return Stack(
                  fit: StackFit.expand,
                  children: [
                    CustomPaint(
                      painter: TaskIllustration(
                        task: widget.task.name,
                        step: widget.step,
                        phase: phase,
                        active: widget.active,
                        accent: accent,
                        dark: dark,
                      ),
                    ),
                    if (_reduced != true && !widget.ended && _loop.isCompleted)
                      Positioned(
                        right: 0,
                        bottom: 0,
                        child: p.IconButton(
                          tooltip: tr('重播示意动画', 'Replay demonstration'),
                          onPressed: _play,
                          icon: const Icon(Icons.replay_rounded, size: 20),
                        ),
                      ),
                  ],
                );
              },
            ),
          ),
        ),
      ),
    );
  }
}
