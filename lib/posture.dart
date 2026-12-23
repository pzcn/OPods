import 'i18n.dart';

const int minValidPostureUtc = 1577836800; // 2020-01-01T00:00:00Z

enum PostureGrade { none, good, mild, bad }

class PostureBucket {
  const PostureBucket({
    required this.utc,
    required this.normal,
    required this.mild,
    required this.bad,
    required this.unknown,
  });

  factory PostureBucket.fromJson(Map<String, dynamic> data) => PostureBucket(
    utc: (data['utc'] as num?)?.toInt() ?? 0,
    normal: ((data['normal'] as num?)?.toInt() ?? 0).clamp(0, 65535),
    mild: ((data['mild'] as num?)?.toInt() ?? 0).clamp(0, 65535),
    bad: ((data['bad'] as num?)?.toInt() ?? 0).clamp(0, 65535),
    unknown: ((data['unknown'] as num?)?.toInt() ?? 0).clamp(0, 65535),
  );

  final int utc;
  final int normal;
  final int mild;
  final int bad;
  final int unknown;

  bool get validTimestamp => utc >= minValidPostureUtc;
  int get monitored => normal + mild + bad;
  int get headDown => mild + bad;

  DateTime get localTime =>
      DateTime.fromMillisecondsSinceEpoch(utc * 1000, isUtc: true).toLocal();
}

class PostureRange {
  const PostureRange({
    required this.step,
    required this.code,
    required this.angle,
  });

  factory PostureRange.fromJson(Map<String, dynamic> data) => PostureRange(
    step: (data['step'] as num?)?.toInt() ?? 0,
    code: (data['code'] as num?)?.toInt() ?? 0,
    angle: (data['angle'] as num?)?.toDouble() ?? 0.0,
  );

  final int step;
  final int code;
  final double angle;
}

class PostureState {
  const PostureState({
    this.calibrated,
    this.calibrationCode,
    this.calibrating = false,
    this.activeStep,
    this.liveRange,
    this.buckets = const [],
    this.alertSeq = 0,
    this.alertKind = '',
  });

  factory PostureState.fromJson(Map<String, dynamic> data) {
    final range = data['liveRange'];
    return PostureState(
      calibrated: data['calibrated'] is bool
          ? data['calibrated'] as bool
          : null,
      calibrationCode: (data['calibrationCode'] as num?)?.toInt(),
      calibrating: data['calibrating'] == true,
      activeStep: (data['activeStep'] as num?)?.toInt(),
      liveRange: range is Map
          ? PostureRange.fromJson(Map<String, dynamic>.from(range))
          : null,
      buckets: [
        for (final item in (data['buckets'] as List?) ?? const [])
          if (item is Map)
            PostureBucket.fromJson(Map<String, dynamic>.from(item)),
      ],
      alertSeq: (data['alertSeq'] as num?)?.toInt() ?? 0,
      alertKind: data['alertKind'] as String? ?? '',
    );
  }

  final bool? calibrated;
  final int? calibrationCode;
  final bool calibrating;
  final int? activeStep;
  final PostureRange? liveRange;
  final List<PostureBucket> buckets;
  final int alertSeq;
  final String alertKind;

  /// Motion samples are transient. Ignore delayed frames from another step.
  String? get motionIssue {
    final range = liveRange;
    if (range == null || activeStep == null || range.step != activeStep) {
      return null;
    }
    return switch (range.code) {
      0 =>
        liveAngle == null
            ? tr('未读到有效角度，请重试', 'No valid angle. Try again.')
            : null,
      2 => tr(
        '未检测到动作，请按箭头方向缓慢移动',
        'No movement detected. Move slowly in the direction shown.',
      ),
      3 => tr(
        '头部晃动较大，请放慢动作',
        'Too much movement. Slow down and steady your head.',
      ),
      4 => tr(
        '方向不对，请回正后按箭头方向移动',
        'Wrong direction. Return to center and follow the arrow.',
      ),
      6 => tr('音频播放中，请先暂停播放', 'Pause media playback to continue.'),
      7 => tr('请结束通话后再试', 'Finish the call and try again.'),
      8 => tr('请确认左右耳机均已连接', 'Connect both earbuds to continue.'),
      9 => tr('请戴好左右耳机', 'Put in both earbuds.'),
      10 => tr('检测超时，请重新开始', 'Test timed out. Start again.'),
      _ => tr(
        '未读到有效角度（代码 ${range.code}）',
        'No valid angle (code ${range.code}).',
      ),
    };
  }

  /// A stopped measurement may still carry the last packet in the snapshot.
  double? get liveAngle {
    final range = liveRange;
    if (range == null ||
        range.step != activeStep ||
        range.code != 0 ||
        range.step < 1 ||
        range.step > 6 ||
        !range.angle.isFinite ||
        range.angle.abs() > 180) {
      return null;
    }
    return range.angle.abs();
  }
}

class MobilityRecord {
  const MobilityRecord({
    required this.time,
    this.forward,
    this.backward,
    this.leftTilt,
    this.rightTilt,
    this.rotateLeft,
    this.rotateRight,
  });

  factory MobilityRecord.fromJson(Map<String, dynamic> data) {
    double? read(String key) => (data[key] as num?)?.toDouble();
    return MobilityRecord(
      time: (data['time'] as num?)?.toInt() ?? 0,
      forward: read('forward'),
      backward: read('backward'),
      leftTilt: read('leftTilt'),
      rightTilt: read('rightTilt'),
      rotateLeft: read('rotateLeft'),
      rotateRight: read('rotateRight'),
    );
  }

  final int time;
  final double? forward;
  final double? backward;
  final double? leftTilt;
  final double? rightTilt;
  final double? rotateLeft;
  final double? rotateRight;

  double? angleForStep(int step) => switch (step) {
    1 => backward,
    2 => forward,
    3 => leftTilt,
    4 => rightTilt,
    5 => rotateLeft,
    6 => rotateRight,
    _ => null,
  };

  bool get hasAny =>
      forward != null ||
      backward != null ||
      leftTilt != null ||
      rightTilt != null ||
      rotateLeft != null ||
      rotateRight != null;

  Map<String, dynamic> toJson() => {
    'time': time,
    if (forward != null) 'forward': forward,
    if (backward != null) 'backward': backward,
    if (leftTilt != null) 'leftTilt': leftTilt,
    if (rightTilt != null) 'rightTilt': rightTilt,
    if (rotateLeft != null) 'rotateLeft': rotateLeft,
    if (rotateRight != null) 'rotateRight': rotateRight,
  };
}

class PostureHistory {
  const PostureHistory({this.buckets = const [], this.mobility = const []});

  factory PostureHistory.fromJson(Map<String, dynamic> data) => PostureHistory(
    buckets: [
      for (final item in (data['buckets'] as List?) ?? const [])
        if (item is Map)
          PostureBucket.fromJson(Map<String, dynamic>.from(item)),
    ],
    mobility: [
      for (final item in (data['mobility'] as List?) ?? const [])
        if (item is Map)
          MobilityRecord.fromJson(Map<String, dynamic>.from(item)),
    ],
  );

  final List<PostureBucket> buckets;
  final List<MobilityRecord> mobility;
}

class PostureSummary {
  const PostureSummary({
    required this.normalSecs,
    required this.mildSecs,
    required this.badSecs,
    required this.unknownSecs,
  });

  final int normalSecs;
  final int mildSecs;
  final int badSecs;
  final int unknownSecs;

  int get monitoredSecs => normalSecs + mildSecs + badSecs;
  int get headDownSecs => mildSecs + badSecs;
  double get headDownRatio =>
      monitoredSecs == 0 ? 0.0 : headDownSecs / monitoredSecs;

  PostureGrade get grade {
    if (monitoredSecs == 0) return PostureGrade.none;
    if (headDownRatio < 0.20) return PostureGrade.good;
    if (headDownRatio <= 0.45) return PostureGrade.mild;
    return PostureGrade.bad;
  }

  static PostureSummary fromBuckets(Iterable<PostureBucket> buckets) {
    var normal = 0, mild = 0, bad = 0, unknown = 0;
    for (final b in buckets) {
      normal += b.normal;
      mild += b.mild;
      bad += b.bad;
      unknown += b.unknown;
    }
    return PostureSummary(
      normalSecs: normal,
      mildSecs: mild,
      badSecs: bad,
      unknownSecs: unknown,
    );
  }
}

class MobilityDirection {
  const MobilityDirection(
    this.step,
    this._label,
    this._hint,
    this.referenceDeg,
  );

  final int step;
  final (String, String) _label;
  final (String, String) _hint;
  final double referenceDeg;

  String get label => tr(_label.$1, _label.$2);
  String get hint => tr(_hint.$1, _hint.$2);
}

/// Wire step values verified from the headset range-detection command (0x0421).
const mobilityDirections = <MobilityDirection>[
  MobilityDirection(
    2,
    ('前屈', 'Flexion'),
    ('缓慢低头靠近胸口', 'Slowly tuck chin toward chest'),
    45,
  ),
  MobilityDirection(
    1,
    ('后伸', 'Extension'),
    ('缓慢仰头看向天花板', 'Slowly tilt head backward'),
    45,
  ),
  MobilityDirection(
    3,
    ('左侧屈', 'Left tilt'),
    ('左耳缓慢靠向左肩', 'Tilt left ear toward left shoulder'),
    45,
  ),
  MobilityDirection(
    4,
    ('右侧屈', 'Right tilt'),
    ('右耳缓慢靠向右肩', 'Tilt right ear toward right shoulder'),
    45,
  ),
  MobilityDirection(
    5,
    ('左旋', 'Left turn'),
    ('缓慢向左转头', 'Slowly rotate head to the left'),
    60,
  ),
  MobilityDirection(
    6,
    ('右旋', 'Right turn'),
    ('缓慢向右转头', 'Slowly rotate head to the right'),
    60,
  ),
];

MobilityDirection? mobilityDirectionFor(int step) {
  for (final d in mobilityDirections) {
    if (d.step == step) return d;
  }
  return null;
}

/// Merge persisted and live buckets by UTC second (live overwrites persisted).
({List<PostureBucket> valid, int unsyncedCount}) mergePostureBuckets(
  List<PostureBucket> persisted,
  List<PostureBucket> live,
) {
  final byUtc = <int, PostureBucket>{};
  var unsynced = 0;
  for (final b in persisted) {
    if (b.validTimestamp) byUtc[b.utc] = b;
  }
  for (final b in live) {
    if (b.validTimestamp) {
      byUtc[b.utc] = b;
    } else {
      unsynced++;
    }
  }
  final valid = byUtc.values.toList()..sort((a, b) => a.utc.compareTo(b.utc));
  return (valid: valid, unsyncedCount: unsynced);
}

List<PostureBucket> bucketsForLocalDay(
  List<PostureBucket> buckets,
  DateTime day,
) => [
  for (final b in buckets)
    if (b.validTimestamp &&
        b.localTime.year == day.year &&
        b.localTime.month == day.month &&
        b.localTime.day == day.day)
      b,
];

/// Group by local calendar dates, even when daylight saving changes the
/// length of a day. A repeated clock hour contributes to the same column.
List<PostureSummary> postureIntervals(
  List<PostureBucket> buckets,
  DateTime now, {
  required bool weekly,
}) {
  final today = DateTime.utc(now.year, now.month, now.day);
  final groups = List.generate(weekly ? 7 : 24, (_) => <PostureBucket>[]);
  for (final b in buckets) {
    if (!b.validTimestamp || b.localTime.isAfter(now)) continue;
    final time = b.localTime;
    final date = DateTime.utc(time.year, time.month, time.day);
    final age = today.difference(date).inDays;
    if (age < 0 || age > (weekly ? 6 : 0)) continue;
    groups[weekly ? 6 - age : time.hour].add(b);
  }
  return groups.map(PostureSummary.fromBuckets).toList();
}

/// Standard biomechanical reference estimate for cervical spine load vs forward tilt.
double cervicalLoadKg(double degrees) {
  final a = degrees.abs().clamp(0.0, 75.0);
  const points = [
    (0.0, 5.0),
    (15.0, 12.0),
    (30.0, 18.0),
    (45.0, 22.0),
    (60.0, 27.0),
    (75.0, 31.0),
  ];
  for (var i = 1; i < points.length; i++) {
    final (x0, y0) = points[i - 1];
    final (x1, y1) = points[i];
    if (a <= x1) {
      final t = (a - x0) / (x1 - x0);
      return y0 + (y1 - y0) * t;
    }
  }
  return points.last.$2;
}

String formatPostureDuration(int seconds) {
  if (seconds <= 0) return tr('0 分钟', '0 min');
  if (seconds < 60) return tr('不足 1 分钟', '< 1 min');
  final mins = (seconds / 60).round();
  final h = mins ~/ 60;
  final m = mins % 60;
  if (h == 0) return tr('$m 分钟', '$m min');
  if (m == 0) return tr('$h 小时', '$h hr');
  return tr('$h 小时 $m 分', '${h}h ${m}m');
}
