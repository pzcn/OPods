import 'i18n.dart';

class WhiteNoiseTrack {
  const WhiteNoiseTrack({
    required this.id,
    required this.name,
    required this.scene,
    this.audioUrl = '',
    this.imgUrl = '',
    this.custom = false,
    this.downloaded = false,
    this.sizeBytes = 0,
  });

  final String id;
  final String name;
  final String scene;
  final String audioUrl;
  final String imgUrl;
  final bool custom;
  final bool downloaded;
  final int sizeBytes;

  WhiteNoiseTrack copyWith({String? name, bool? downloaded, int? sizeBytes}) =>
      WhiteNoiseTrack(
        id: id,
        name: name ?? this.name,
        scene: scene,
        audioUrl: audioUrl,
        imgUrl: imgUrl,
        custom: custom,
        downloaded: downloaded ?? this.downloaded,
        sizeBytes: sizeBytes ?? this.sizeBytes,
      );

  static WhiteNoiseTrack? fromJson(Object? raw) {
    if (raw is! Map) return null;
    final id = (raw['id'] as String? ?? '').trim();
    final name = (raw['name'] as String? ?? '').trim();
    if (id.isEmpty || name.isEmpty) return null;
    return WhiteNoiseTrack(
      id: id,
      name: name,
      scene: (raw['scene'] as String? ?? 'ambient').trim(),
      audioUrl: (raw['audioUrl'] as String? ?? '').trim(),
      imgUrl: (raw['imgUrl'] as String? ?? '').trim(),
      custom: raw['custom'] == true,
      downloaded: raw['downloaded'] == true,
      sizeBytes: (raw['sizeBytes'] as num?)?.toInt() ?? 0,
    );
  }
}

class WhiteNoiseState {
  const WhiteNoiseState({
    this.playing = false,
    this.activeTrackId,
    this.selectedTrackId = '22',
    this.downloadingId,
    this.pendingPlayId,
    this.volume = 0.85,
    this.timerMinutes = 0,
    this.timerEndsAt = 0,
    this.gestureEnabled = true,
    this.syncing = false,
    this.error,
    this.tracks = const [],
  });

  final bool playing;
  final String? activeTrackId;
  final String selectedTrackId;
  final String? downloadingId;
  final String? pendingPlayId;
  final double volume;
  final int timerMinutes;
  final int timerEndsAt;
  final bool gestureEnabled;
  final bool syncing;
  final String? error;
  final List<WhiteNoiseTrack> tracks;

  WhiteNoiseTrack? get activeTrack {
    final target = pendingPlayId ?? activeTrackId ?? selectedTrackId;
    for (final t in tracks) {
      if (t.id == target) return t;
    }
    return tracks.isEmpty ? null : tracks.first;
  }

  WhiteNoiseTrack? get selectedTrack {
    for (final t in tracks) {
      if (t.id == selectedTrackId) return t;
    }
    return tracks.isEmpty ? null : tracks.first;
  }

  WhiteNoiseState copyWith({
    bool? playing,
    String? activeTrackId,
    bool clearActive = false,
    String? selectedTrackId,
    String? downloadingId,
    bool clearDownloading = false,
    double? volume,
    int? timerMinutes,
    int? timerEndsAt,
    bool? gestureEnabled,
    bool? syncing,
    String? error,
    bool clearError = false,
    List<WhiteNoiseTrack>? tracks,
  }) => WhiteNoiseState(
    playing: playing ?? this.playing,
    activeTrackId: clearActive ? null : (activeTrackId ?? this.activeTrackId),
    selectedTrackId: selectedTrackId ?? this.selectedTrackId,
    downloadingId: clearDownloading
        ? null
        : (downloadingId ?? this.downloadingId),
    pendingPlayId: clearDownloading ? null : pendingPlayId,
    volume: volume ?? this.volume,
    timerMinutes: timerMinutes ?? this.timerMinutes,
    timerEndsAt: timerEndsAt ?? this.timerEndsAt,
    gestureEnabled: gestureEnabled ?? this.gestureEnabled,
    syncing: syncing ?? this.syncing,
    error: clearError ? null : (error ?? this.error),
    tracks: tracks ?? this.tracks,
  );

  static WhiteNoiseState? fromJson(Object? raw) {
    if (raw is! Map) return null;
    final list = (raw['tracks'] as List? ?? const [])
        .map(WhiteNoiseTrack.fromJson)
        .whereType<WhiteNoiseTrack>()
        .toList();
    return WhiteNoiseState(
      playing: raw['playing'] == true,
      activeTrackId: raw['activeTrackId'] as String?,
      selectedTrackId: (raw['selectedTrackId'] as String? ?? '22').trim(),
      downloadingId: raw['downloadingId'] as String?,
      pendingPlayId: raw['pendingPlayId'] as String?,
      volume: ((raw['volume'] as num?)?.toDouble() ?? 0.85).clamp(0.05, 1.0),
      timerMinutes: (raw['timerMinutes'] as num?)?.toInt() ?? 0,
      timerEndsAt: (raw['timerEndsAt'] as num?)?.toInt() ?? 0,
      gestureEnabled: raw['gestureEnabled'] != false,
      syncing: raw['syncing'] == true,
      error: raw['error'] as String?,
      tracks: list,
    );
  }
}

List<WhiteNoiseTrack> defaultWhiteNoiseTracks() => [
  WhiteNoiseTrack(
    id: '22',
    name: tr('冰岛', 'Iceland'),
    scene: 'iceland',
    audioUrl: 'https://sdk-smarthome.nearme.com.cn/test-report-20210510103152324306.mp3',
    imgUrl: 'https://pic-smarthome.nearme.com.cn/20210510103159867314.png',
    downloaded: true,
    sizeBytes: 1201849,
  ),
  WhiteNoiseTrack(
    id: '23',
    name: tr('夜间露营', 'Nighttime camping'),
    scene: 'camping',
    audioUrl: 'https://sdk-smarthome.nearme.com.cn/test-report-20210510103127729866.mp3',
    imgUrl: 'https://pic-smarthome.nearme.com.cn/20210510103123799209.png',
    downloaded: true,
    sizeBytes: 1248120,
  ),
  WhiteNoiseTrack(
    id: '24',
    name: tr('夏日海边', 'Summer seashore'),
    scene: 'seashore',
    audioUrl: 'https://sdk-smarthome.nearme.com.cn/test-report-20210510103055283685.mp3',
    imgUrl: 'https://pic-smarthome.nearme.com.cn/20210510103055901272.png',
    downloaded: false,
  ),
  WhiteNoiseTrack(
    id: '25',
    name: tr('冥想', 'Meditation'),
    scene: 'meditation',
    audioUrl: 'https://sdk-smarthome.nearme.com.cn/test-report-20210510103018165511.mp3',
    imgUrl: 'https://pic-smarthome.nearme.com.cn/20210510103009139298.png',
    downloaded: false,
  ),
];

String formatBytesCompact(int bytes) {
  if (bytes <= 0) return '';
  if (bytes < 1024 * 1024) {
    return '${(bytes / 1024).round()} KB';
  }
  return '${(bytes / (1024 * 1024)).toStringAsFixed(1)} MB';
}

String formatCountdown(int remainingMs) {
  final totalSecs = (remainingMs / 1000).ceil().clamp(0, 86400);
  final mins = totalSecs ~/ 60;
  final secs = totalSecs % 60;
  return '${mins.toString().padLeft(2, '0')}:${secs.toString().padLeft(2, '0')}';
}
