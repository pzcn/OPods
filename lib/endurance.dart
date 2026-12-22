import 'i18n.dart';

/// Phone receive time is for the chart only. Durations use monotonic time.
class PowerSample {
  PowerSample.fromJson(Map<String, dynamic> json)
    : time = json['time'] as int,
      elapsed = json['elapsed'] as int,
      session = json['session'] as int,
      mode = json['mode'] as String,
      levels = List<int?>.from(json['levels'] as List),
      charging = List<bool>.from(json['charging'] as List),
      fresh = List<bool>.from(json['fresh'] as List),
      active = List<bool>.from(json['active'] as List);

  final int time, elapsed, session;
  final String mode;
  final List<int?> levels;
  final List<bool> charging, fresh, active;
}

String playbackDuration(int minutes) {
  if (minutes < 60) return (isEnglish ? '$minutes min' : '$minutes 分钟');
  final hours = (isEnglish ? '${minutes ~/ 60} hr' : '${minutes ~/ 60} 小时');
  return minutes % 60 == 0
      ? hours
      : (isEnglish
            ? '$hours ${minutes % 60} min'
            : '$hours ${minutes % 60} 分钟');
}

class EnduranceEstimate {
  EnduranceEstimate.fromJson(Map<String, dynamic> json)
    : minutes = List<int?>.from(json['minutes'] as List),
      active = List<bool>.from(json['active'] as List),
      rates = _rates(json['rates']),
      errors = _rates(json['errors']),
      diagnostics = json['diagnostics'] as Map<String, dynamic>? ?? const {},
      steps = List<int?>.from(json['steps'] as List),
      samples = List<int>.from(json['samples'] as List);

  static List<double?> _rates(Object? values) =>
      (values as List).map((v) => (v as num?)?.toDouble()).toList();

  final List<int?> minutes, steps;
  final List<int> samples;
  final Map<String, dynamic> diagnostics;
  final List<double?> rates, errors;
  final List<bool> active;

  // The first ear to run out ends stereo playback. Don't show a stereo
  // estimate if one of the worn buds hasn't accumulated enough samples.
  int? get remaining {
    if (active[0] && active[1]) {
      final left = minutes[0], right = minutes[1];
      if (left == null || right == null) return null;
      return left < right ? left : right;
    }
    if (active[0]) return minutes[0];
    return active[1] ? minutes[1] : null;
  }

  String get subject => active[0] && active[1]
      ? tr('双耳', 'Both')
      : active[0]
      ? tr('左耳', 'Left')
      : tr('右耳', 'Right');
  String get label {
    final value = remaining;
    if (value == null) return tr('正在学习耗电规律', 'Learning battery usage');
    return (isEnglish
        ? '$subject · about ${playbackDuration(value)}'
        : '$subject约 ${playbackDuration(value)}');
  }
}
