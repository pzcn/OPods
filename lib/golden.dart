import 'dart:convert';

const List<int> goldenBandHz = [250, 500, 1000, 2000, 4000, 8000];

const List<String> goldenBandLabels = [
  '250 Hz',
  '500 Hz',
  '1 kHz',
  '2 kHz',
  '4 kHz',
  '8 kHz',
];

/// Exact 25-stop pure-tone slider table from OPPO HeyMelody Golden Sound.
const List<int> goldenSliderStops = [
  -120,
  -88,
  -55,
  -52,
  -49,
  -45,
  -41,
  -38,
  -35,
  -30,
  -25,
  -22,
  -19,
  -15,
  -11,
  -8,
  -5,
  -1,
  3,
  5,
  7,
  10,
  13,
  15,
  17,
];

/// Default starting slider index (-30 dB) matching HeyMelody.
const int goldenDefaultStopIndex = 9;

/// Loudness caution threshold (dB).
const int goldenLoudnessCautionDb = 10;

/// Exact 12-stop quantized hearing thresholds persisted to firmware via 0x040E.
const List<int> goldenSavedStops = [
  -55,
  -49,
  -41,
  -35,
  -25,
  -19,
  -11,
  -5,
  3,
  7,
  13,
  17,
];

int snapGoldenGain(int raw) {
  var best = goldenSavedStops.first;
  var bestDiff = (raw - best).abs();
  for (final stop in goldenSavedStops.skip(1)) {
    final diff = (raw - stop).abs();
    if (diff < bestDiff) {
      best = stop;
      bestDiff = diff;
    }
  }
  return best;
}

String sanitizeGoldenProfileName(
  String raw, {
  String fallback = 'Golden Sound',
}) {
  final cleaned = raw.trim().replaceAll(RegExp(r'[\x00-\x1F\x7F]'), '').trim();
  if (cleaned.isEmpty) return fallback;
  final buf = StringBuffer();
  var bytes = 0;
  for (final rune in cleaned.runes) {
    final ch = String.fromCharCode(rune);
    final len = utf8.encode(ch).length;
    if (bytes + len > 32) break;
    buf.write(ch);
    bytes += len;
  }
  final out = buf.toString().trim();
  return out.isEmpty ? fallback : out;
}

String formatGoldenDb(int gain) => gain > 0 ? '+$gain dB' : '$gain dB';

/// Normalizes 6-band L/R hearing thresholds onto `[0.22, 0.96]` radar radii.
List<List<double>> goldenRadarRadii(List<List<int>> gains) {
  if (gains.length != 2 || gains[0].length != 6 || gains[1].length != 6) {
    return [List.filled(6, 0.5), List.filled(6, 0.5)];
  }
  final all = [...gains[0], ...gains[1]];
  final compact = all.every((v) => v >= -12 && v <= 12);
  final minVal = compact ? -6.0 : -55.0;
  final maxVal = compact ? 6.0 : 17.0;
  double mapOne(int v) {
    final t = ((v - minVal) / (maxVal - minVal)).clamp(0.0, 1.0);
    return 0.22 + t * 0.74;
  }

  return [
    [for (final v in gains[0]) mapOne(v)],
    [for (final v in gains[1]) mapOne(v)],
  ];
}

class GoldenState {
  const GoldenState({
    required this.canTest,
    required this.canScan,
    required this.scanning,
    required this.testing,
    required this.statusCode,
    required this.scanSeq,
    required this.scanId,
    required this.recordId,
    required this.recordName,
    required this.earScan,
  });

  final bool canTest;
  final bool canScan;
  final bool scanning;
  final bool testing;
  final int? statusCode;
  final int scanSeq;
  final int? scanId;
  final int? recordId;
  final String recordName;
  final String earScan;

  bool get hasEarScan => earScan.isNotEmpty;

  static GoldenState? fromJson(Object? raw) {
    if (raw is! Map) return null;
    return GoldenState(
      canTest: raw['canTest'] == true,
      canScan: raw['canScan'] == true,
      scanning: raw['scanning'] == true,
      testing: raw['testing'] == true,
      statusCode: (raw['statusCode'] as num?)?.toInt(),
      scanSeq: (raw['scanSeq'] as num?)?.toInt() ?? 0,
      scanId: (raw['scanId'] as num?)?.toInt(),
      recordId: (raw['recordId'] as num?)?.toInt(),
      recordName: (raw['recordName'] as String? ?? '').trim(),
      earScan: (raw['earScan'] as String? ?? '').trim(),
    );
  }
}

class GoldenProfile {
  const GoldenProfile({
    required this.id,
    required this.name,
    required this.createdAt,
    required this.gains,
    this.earScan = '',
    this.fromDeviceOnly = false,
  });

  final int id;
  final String name;
  final int createdAt;
  final List<List<int>> gains;
  final String earScan;
  final bool fromDeviceOnly;

  bool get hasEarScan => earScan.isNotEmpty;

  GoldenProfile copyWith({
    int? id,
    String? name,
    int? createdAt,
    List<List<int>>? gains,
    String? earScan,
    bool? fromDeviceOnly,
  }) => GoldenProfile(
    id: id ?? this.id,
    name: name ?? this.name,
    createdAt: createdAt ?? this.createdAt,
    gains: gains ?? this.gains,
    earScan: earScan ?? this.earScan,
    fromDeviceOnly: fromDeviceOnly ?? this.fromDeviceOnly,
  );

  Map<String, dynamic> toJson() => {
    'id': id,
    'name': name,
    'createdAt': createdAt,
    'gains': gains,
    'earScan': earScan,
  };

  static GoldenProfile? fromJson(Object? raw) {
    if (raw is! Map) return null;
    final id = (raw['id'] as num?)?.toInt();
    final rawGains = raw['gains'];
    if (id == null || rawGains is! List || rawGains.length != 2) return null;
    final parsed = <List<int>>[];
    for (final side in rawGains) {
      if (side is! List || side.length != 6) return null;
      parsed.add([for (final v in side) (v as num).toInt()]);
    }
    return GoldenProfile(
      id: id,
      name: sanitizeGoldenProfileName(raw['name'] as String? ?? ''),
      createdAt: (raw['createdAt'] as num?)?.toInt() ?? 0,
      gains: parsed,
      earScan: (raw['earScan'] as String? ?? '').trim(),
    );
  }

  static List<GoldenProfile> decodeList(String text) {
    final decoded = jsonDecode(text);
    if (decoded is! List) return const [];
    return decoded
        .map(GoldenProfile.fromJson)
        .whereType<GoldenProfile>()
        .toList();
  }
}
