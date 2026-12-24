import 'i18n.dart';

enum ListeningZone { idle, low, moderate, loud }

ListeningZone zoneForVolumePct(int pct, {bool active = true}) {
  if (!active || pct <= 0) return ListeningZone.idle;
  if (pct >= 80) return ListeningZone.loud;
  if (pct >= 60) return ListeningZone.moderate;
  return ListeningZone.low;
}

String listeningZoneLabel(ListeningZone zone) => switch (zone) {
  ListeningZone.idle => tr('未播放', 'Idle'),
  ListeningZone.low => tr('较低', 'Low'),
  ListeningZone.moderate => tr('中等', 'Medium'),
  ListeningZone.loud => tr('较高', 'High'),
};

String formatListeningDuration(int secs) {
  if (secs <= 0) return tr('0 分钟', '0m');
  if (secs < 60) return tr('$secs 秒', '${secs}s');
  final mins = (secs / 60).round();
  if (mins < 60) return tr('$mins 分钟', '${mins}m');
  final hours = mins ~/ 60;
  final rem = mins % 60;
  if (rem == 0) return tr('$hours 小时', '${hours}h');
  return tr('$hours 小时 $rem 分', '${hours}h ${rem}m');
}

class ListeningLive {
  const ListeningLive({
    required this.active,
    required this.mode,
    required this.volumePct,
  });

  final bool active;
  final String mode;
  final int volumePct;

  ListeningZone get zone => zoneForVolumePct(volumePct, active: active);

  static ListeningLive? fromJson(Object? raw) {
    if (raw is! Map) return null;
    final active = raw['active'] == true;
    final pct = (raw['volumePct'] as num?)?.toInt().clamp(0, 100) ?? 0;
    return ListeningLive(
      active: active,
      mode: raw['mode'] as String? ?? 'idle',
      volumePct: pct,
    );
  }
}

class ListeningBucket {
  const ListeningBucket({
    required this.utc,
    required this.lowSecs,
    required this.moderateSecs,
    required this.loudSecs,
    required this.peakPct,
    required this.sumPctSecs,
  });

  final int utc;
  final int lowSecs;
  final int moderateSecs;
  final int loudSecs;
  final int peakPct;
  final int sumPctSecs;

  int get totalSecs => lowSecs + moderateSecs + loudSecs;
  DateTime get localTime => DateTime.fromMillisecondsSinceEpoch(utc * 1000);

  static ListeningBucket? fromJson(Object? raw) {
    if (raw is! Map) return null;
    final utc = (raw['utc'] as num?)?.toInt();
    if (utc == null || utc <= 0) return null;
    return ListeningBucket(
      utc: utc,
      lowSecs: (raw['safe'] as num?)?.toInt().clamp(0, 3600) ?? 0,
      moderateSecs: (raw['moderate'] as num?)?.toInt().clamp(0, 3600) ?? 0,
      loudSecs: (raw['loud'] as num?)?.toInt().clamp(0, 3600) ?? 0,
      peakPct: (raw['peakPct'] as num?)?.toInt().clamp(0, 100) ?? 0,
      sumPctSecs: (raw['sumPctSecs'] as num?)?.toInt() ?? 0,
    );
  }
}

class ListeningSummary {
  const ListeningSummary({
    this.lowSecs = 0,
    this.moderateSecs = 0,
    this.loudSecs = 0,
    this.peakPct = 0,
    this.sumPctSecs = 0,
  });

  final int lowSecs;
  final int moderateSecs;
  final int loudSecs;
  final int peakPct;
  final int sumPctSecs;

  int get totalSecs => lowSecs + moderateSecs + loudSecs;
  int get avgPct =>
      totalSecs <= 0 ? 0 : (sumPctSecs / totalSecs).round().clamp(0, 100);
  double get loudRatio => totalSecs <= 0 ? 0 : loudSecs / totalSecs;

  factory ListeningSummary.fromBuckets(Iterable<ListeningBucket> buckets) {
    var safe = 0;
    var moderate = 0;
    var loud = 0;
    var peak = 0;
    var sumPct = 0;
    for (final b in buckets) {
      safe += b.lowSecs;
      moderate += b.moderateSecs;
      loud += b.loudSecs;
      if (b.peakPct > peak) peak = b.peakPct;
      sumPct += b.sumPctSecs;
    }
    return ListeningSummary(
      lowSecs: safe,
      moderateSecs: moderate,
      loudSecs: loud,
      peakPct: peak,
      sumPctSecs: sumPct,
    );
  }
}

class ListeningHistory {
  const ListeningHistory({this.buckets = const []});

  final List<ListeningBucket> buckets;

  factory ListeningHistory.fromJson(Map<String, dynamic> json) {
    final raw = json['buckets'];
    if (raw is! List) return const ListeningHistory();
    return ListeningHistory(
      buckets: raw
          .map(ListeningBucket.fromJson)
          .whereType<ListeningBucket>()
          .toList(),
    );
  }
}

List<ListeningBucket> listeningBucketsForDay(
  Iterable<ListeningBucket> buckets,
  DateTime day,
) => [
  for (final b in buckets)
    if (b.localTime.year == day.year &&
        b.localTime.month == day.month &&
        b.localTime.day == day.day)
      b,
];

List<ListeningBucket> listeningBucketsForLast7Days(
  Iterable<ListeningBucket> buckets,
  DateTime now,
) {
  final start = DateTime(now.year, now.month, now.day - 6);
  final end = DateTime(now.year, now.month, now.day + 1);
  return [
    for (final b in buckets)
      if (!b.localTime.isBefore(start) && b.localTime.isBefore(end)) b,
  ];
}

List<ListeningSummary> listeningIntervals(
  List<ListeningBucket> buckets,
  DateTime now, {
  required bool weekly,
}) {
  if (!weekly) {
    final slots = List.generate(24, (_) => <ListeningBucket>[]);
    for (final b in listeningBucketsForDay(buckets, now)) {
      slots[b.localTime.hour].add(b);
    }
    return [for (final list in slots) ListeningSummary.fromBuckets(list)];
  }
  final start = DateTime.utc(now.year, now.month, now.day - 6);
  final slots = List.generate(7, (_) => <ListeningBucket>[]);
  for (final b in buckets) {
    final local = b.localTime;
    // Compare calendar dates, even when a local day was only 23 hours long.
    final dayStart = DateTime.utc(local.year, local.month, local.day);
    final diff = dayStart.difference(start).inDays;
    if (diff >= 0 && diff < 7) slots[diff].add(b);
  }
  return [for (final list in slots) ListeningSummary.fromBuckets(list)];
}

/// Deterministic 7-day sample dataset for Preview mode so charts & gauge work offline.
ListeningHistory previewListeningHistory(DateTime now) {
  final out = <ListeningBucket>[];
  final today = DateTime(now.year, now.month, now.day);
  final pattern = const [
    (9, 1320, 420, 0, 68, 54),
    (12, 960, 780, 180, 82, 63),
    (15, 1680, 300, 0, 64, 51),
    (19, 1140, 840, 240, 84, 65),
    (21, 1500, 240, 0, 62, 49),
  ];
  for (var dayOffset = 6; dayOffset >= 0; dayOffset--) {
    final day = DateTime(today.year, today.month, today.day - dayOffset);
    final scale = dayOffset == 0 ? 1.0 : (0.65 + (dayOffset % 3) * 0.22);
    for (final (hour, safe, mod, loud, peak, avg) in pattern) {
      if (dayOffset == 0 && hour > now.hour) continue;
      final dt = DateTime(day.year, day.month, day.day, hour);
      final s = (safe * scale).round();
      final m = (mod * scale).round();
      final l = (loud * scale).round();
      final total = s + m + l;
      if (total <= 0) continue;
      out.add(
        ListeningBucket(
          utc: dt.millisecondsSinceEpoch ~/ 1000,
          lowSecs: s,
          moderateSecs: m,
          loudSecs: l,
          peakPct: peak,
          sumPctSecs: total * avg,
        ),
      );
    }
  }
  return ListeningHistory(buckets: out);
}
