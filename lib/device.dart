import 'dart:async';
import 'dart:convert';

import 'package:flutter/foundation.dart';
import 'package:flutter/services.dart';

import 'app_icon.dart';
import 'i18n.dart';
import 'discovery.dart';
import 'endurance.dart';
import 'golden.dart';
import 'listening_health.dart';
import 'live_options.dart';
import 'posture.dart';
import 'white_noise.dart';

typedef Data = Map<String, dynamic>;

enum PlaybackEffect { off, ambient, music }

String savedEarbudName(Data item) {
  final name = (item['name'] as String? ?? '').trim().replaceFirst('OPPO ', '');
  return name.isEmpty ? tr('我的耳机', 'My earbuds') : name;
}

List<PowerSample> _decodeHistory(String text) =>
    (jsonDecode(text) as List).cast<Data>().map(PowerSample.fromJson).toList();

const exclusiveTaskKeys = <String>{
  'ring',
  'fit',
  'personal',
  'postureCalibrate',
  'postureDetect',
  'goldenScan',
  'goldenTest',
};

String taskDisplayName(String key) => switch (key) {
  'ring' => tr('查找耳机', 'Find earbuds'),
  'fit' => tr('耳塞贴合度检测', 'Ear tip fit test'),
  'personal' => tr('个性化降噪校准', 'Personalized ANC calibration'),
  'postureCalibrate' => tr('颈椎水平校准', 'Posture calibration'),
  'postureDetect' => tr('颈椎活动度检测', 'Neck mobility test'),
  'goldenScan' => tr('黄金听感耳道扫描', 'Golden Sound ear-canal scan'),
  'goldenTest' => tr('黄金听感测试', 'Golden Sound hearing test'),
  'goldenApply' => tr('黄金听感档案同步', 'Golden Sound profile sync'),
  _ => key,
};

class PendingOp {
  const PendingOp({
    required this.id,
    required this.key,
    required this.value,
    required this.stage,
  });

  final int id;
  final String key;
  final int value;
  final String stage;

  static PendingOp? fromJson(Object? raw) {
    if (raw is! Map) return null;
    final key = raw['key'] as String?;
    final value = raw['value'] as int?;
    if (key == null || key.isEmpty || value == null) return null;
    return PendingOp(
      id: (raw['id'] as num?)?.toInt() ?? 0,
      key: key,
      value: value,
      stage: raw['stage'] as String? ?? 'queued',
    );
  }
}

class OpOutcome {
  const OpOutcome({
    required this.id,
    required this.key,
    required this.value,
    required this.status,
    required this.reason,
    this.conflictTask,
  });

  final int id;
  final String key;
  final int value;
  final String status;
  final String reason;
  final String? conflictTask;

  static OpOutcome? fromJson(Object? raw) {
    if (raw is! Map) return null;
    final key = raw['key'] as String?;
    final status = raw['status'] as String?;
    final reason = raw['reason'] as String?;
    if (key == null || status == null || reason == null) return null;
    final conflict = raw['conflictTask'] as String?;
    return OpOutcome(
      id: (raw['id'] as num?)?.toInt() ?? 0,
      key: key,
      value: (raw['value'] as num?)?.toInt() ?? 0,
      status: status,
      reason: reason,
      conflictTask: conflict == null || conflict.isEmpty ? null : conflict,
    );
  }
}

Map<String, String> get resultMessages => {
  'unsupported': tr(
    '耳机未确认支持此项操作',
    'The earbuds did not confirm support for this action',
  ),
  'busy': tr('耳机正在同步，请稍后重试', 'Syncing earbuds. Try again shortly.'),
  'notReady': tr('耳机正在初始化，请稍后重试', 'Initializing earbuds. Try again shortly.'),
  'taskActive': tr('请先结束当前检测任务', 'Finish the current task first'),
  'condition': tr(
    '当前条件不允许修改，请检查佩戴和播放状态',
    'Check whether the earbuds are in place and audio is playing.',
  ),
  'rejected': tr('耳机拒绝了操作，已重新查询', 'Action declined. Settings refreshed.'),
  'checkWear': tr('正在确认佩戴情况，请再次操作', 'Checking fit. Try again.'),
  'wear': tr('请先佩戴好左右耳机', 'Put in both earbuds first'),
  'remove': tr(
    '请把双耳都取出充电盒，摘下并放在桌面上',
    'Take both earbuds out of the case and place them on a table',
  ),
  'mismatch': tr(
    '耳机返回的状态与设置不一致，以实际读数为准',
    'The earbuds reported a different setting. Showing the actual value.',
  ),
  'timeout': tr(
    '操作超时，未能确认结果',
    'Timed out before the change could be confirmed',
  ),
  'codec': tr(
    '请在蓝牙设置中先启用设备支持的高清编码',
    'Enable HD audio in Bluetooth settings first',
  ),
  'testing': tr('正在检测，请保持佩戴', 'Testing. Keep both earbuds in place.'),
  'calibrated': tr('耳机已报告校准完成', 'Calibration complete'),
  'calibrationFailed': tr(
    '校准未完成，请检查佩戴和周围环境',
    'Calibration failed. Check the fit and try in a quiet place.',
  ),
  'fitDone': tr('贴合度检测完成', 'Fit test complete'),
  'goldenScanDone': tr('耳道声学扫描完成', 'Ear-canal scan complete'),
  'goldenApplied': tr('黄金听感档案已应用到耳机', 'Golden Sound profile applied'),
  'goldenMusicErr': tr(
    '请先暂停媒体播放或通话后再开始测试',
    'Pause media playback or end the call before starting',
  ),
  'goldenDeviceBusy': tr(
    '另一台已连接设备正在使用耳机，请稍后重试',
    'Another connected device is using the earbuds. Try again shortly.',
  ),
  'accepted': tr('指令已接收', 'Command received'),
  'unverified': tr('暂时无法核实设置结果', 'Unable to verify this setting'),
  'dropped': tr('耳机可能已掉落，请及时查看', 'An earbud may have fallen out'),
  'full': tr('自定义预设已满', 'No space for more presets'),
  'range': tr('增益超出耳机支持的范围', 'Gain is outside the supported range'),
  'name': tr('预设名称不能为空，且不超过 32 字节', 'Enter a preset name up to 32 bytes'),
  'duplicateName': tr(
    '已存在同名的自定义预设',
    'A custom preset with this name already exists',
  ),
  'postureCalibrating': tr(
    '正在校准，请佩戴双耳并保持头部正直静止',
    'Calibrating. Keep both earbuds in and hold your head upright and still.',
  ),
  'postureCalibrated': tr('颈椎姿态校准完成', 'Posture calibration complete'),
  'postureCalibrationFailed': tr(
    '姿态校准未完成，请佩戴双耳并保持头部静止重试',
    'Posture calibration failed. Keep both earbuds in and hold still.',
  ),
  'postureNotMoved': tr(
    '未检测到头部动作，请按提示缓慢活动颈部',
    'No movement detected. Move your head slowly as guided.',
  ),
  'postureNotStationary': tr(
    '头部晃动较大，请保持静止后再试',
    'Hold your head still and try again.',
  ),
  'postureWrongDirection': tr(
    '活动方向不匹配，请按选定方向缓慢移动',
    'Direction did not match. Move slowly in the selected direction.',
  ),
  'postureMusicErr': tr('请先暂停音频播放，再试一次', 'Pause media playback and try again.'),
  'postureCallErr': tr('请结束通话后再试', 'Finish the call and try again.'),
  'postureCalibrationTimeout': tr(
    '校准超时，请保持头部静止后重试',
    'Calibration timed out. Hold still and try again.',
  ),
  'postureTwsErr': tr('请确保左右耳机均已连接', 'Make sure both earbuds are connected.'),
  'postureDetecting': tr(
    '正在实时检测颈椎角度，请缓慢移动头部',
    'Measuring neck angle. Move your head slowly.',
  ),
  'postureFatigueAlert': tr(
    '低头时间较长，抬头放松一下颈椎吧',
    'Head down for a while. Lift your head and relax.',
  ),
  'postureExerciseAlert': tr(
    '该活动颈椎了，轻轻转动肩颈缓解疲劳',
    'Time to stretch your neck and shoulders.',
  ),
};

List<({int argb, String name})> get themePresets => [
  (argb: 0xFF006D61, name: tr('翠青', 'Teal')),
  (argb: 0xFF6750A4, name: tr('鸢尾紫', 'Iris')),
  (argb: 0xFF007AFF, name: tr('晴空蓝', 'Sky blue')),
  (argb: 0xFF1A73E8, name: tr('钴蓝', 'Cobalt')),
  (argb: 0xFF2E7D32, name: tr('森绿', 'Forest')),
  (argb: 0xFFD95D1E, name: tr('琥珀橙', 'Amber')),
  (argb: 0xFFC8324B, name: tr('绯红', 'Crimson')),
  (argb: 0xFF546E7A, name: tr('岩灰', 'Slate')),
];

/// The presentation-facing interface has no dependency on a component library.
class Devices extends ChangeNotifier {
  static const endpoint = MethodChannel('opods/control');
  static const events = EventChannel('opods/events');
  static const defaultSeedColor = 0xFF006D61;
  static const defaultNotifActions = <String>['anc', 'game'];
  static const notifActionIds = {...defaultNotifActions, 'spatial', 'wind'};

  static List<String> _cleanNotifActions(Iterable<Object?> ids) =>
      ids.whereType<String>().where(notifActionIds.contains).toSet().toList();

  static const previewX3Id = 'preview:x3';
  static const previewClip2Id = 'preview:clip2';
  static const defaultWidePriority = <String>['anc', 'dual'];
  static const defaultCompactPriority = <String>[
    'spatial',
    'hires',
    'game',
    'codec',
    'wear',
    'posture',
    'gestures',
    'lost',
    'wind',
    'finder',
    'fit',
  ];
  static const defaultDashboard = <String>[
    'anc',
    'dual',
    'spatial',
    'hires',
    'game',
    'codec',
  ];
  static const clipDefaultDashboard = <String>[
    'dual',
    'hires',
    'game',
    'codec',
    'wear',
  ];

  static List<String> buildDefaultDashboard(Set<String> supported) {
    final wide = <String>[
      for (final id in defaultWidePriority)
        if (supported.contains(id)) id,
    ];
    final compacts = <String>[
      for (final id in defaultCompactPriority)
        if (supported.contains(id)) id,
    ];
    final compactCount = compacts.length >= 4
        ? 4
        : compacts.length >= 2
        ? 2
        : compacts.length;
    return [...wide, ...compacts.take(compactCount)];
  }

  static List<String> defaultDashboardFor(
    String? product, {
    Set<String>? supported,
  }) => supported != null
      ? buildDefaultDashboard(supported)
      : product == '06E010'
      ? clipDefaultDashboard
      : defaultDashboard;

  StreamSubscription<dynamic>? _events;
  bool _alive = true;
  Data env = {};
  Data device = {};
  String phase = 'idle';
  int session = 0;
  String? activeAddress;
  String? problem;
  String? _selectedAddress;
  bool? _lobbyAutomatic; // null when the list is closed
  String? _lobbyChoice;
  String? get lobbyChoice => _lobbyChoice;
  bool get lobbyVisible => _lobbyAutomatic != null;
  bool get lobbyAutomatic => _lobbyAutomatic == true;

  // Only the most recent explicit Android launch is relevant during startup.
  String? _shortcut;
  String? takeShortcut() {
    final target = _shortcut;
    _shortcut = null;
    return target;
  }

  void openShortcut(String target) {
    _shortcut = target;
    if (_alive) notifyListeners();
  }

  void setLobbyVisible(bool visible, {bool automatic = false}) {
    _lobbyAutomatic = visible ? automatic : null;
    _lobbyChoice = null;
    _syncLobby();
  }

  void _syncLobby() => unawaited(
    request('lobby', {
      'visible': _lobbyAutomatic != null,
      'automatic': ?_lobbyAutomatic,
    }),
  );

  bool bluetoothConnected(String address) =>
      _lobbyAutomatic != null &&
      (env['connectedAddresses'] as List? ?? const []).whereType<String>().any(
        (item) => item.toLowerCase() == address.toLowerCase(),
      );
  List<Data> _savedDevices = [];
  Map<String, List<String>> _dashboards = {};
  final _knownCards = <String, Set<String>>{};
  final _knownControlKeys = <String, Set<String>>{};
  final _lastCasePercent = <String, int>{};
  bool _autoConnect = true;
  bool _floatingBar = true, _filledIcons = true;
  bool get floatingBar => _floatingBar;
  bool get filledIcons => _filledIcons;
  String _fontFamily = '';
  String get fontFamily => _fontFamily;
  Data displaySettings = const {};
  int? get fontWeightScale => displaySettings['fontWeightScale'] as int?;
  List<int> _customColors = [];
  List<int> get customColors => List.unmodifiable(_customColors);
  String _language = 'system';
  String _appIcon = 'default';
  Future<List<AppIconVariant>>? _appIcons;
  String _theme = 'system';
  String _uiStyle = 'prism';
  String _colorStyle = 'vivid';
  int _seedColor = defaultSeedColor;
  bool _pureBlack = false;
  bool _textScaleEnabled = false;
  double _textScale = 1.0;
  String _liquidGlass = 'ultra';
  bool _live = false;
  LiveOptions _liveOptions = const LiveOptions();
  bool _notifTitleAnc = true;
  bool _notifBuds = true;
  bool _notifCase = true;
  bool _notifWear = false;
  bool _notifAnc = false;
  bool _notifCodec = false;
  bool _notifProgress = false;
  List<String> _notifActions = List<String>.of(defaultNotifActions);
  Map<String, String> _actionLabels = const {};
  bool _lowAlert = true;
  int _lowThreshold = 15;
  bool _fallAlert = true;
  bool _postureAlert = true;
  bool _playing = false;
  EnduranceEstimate? _endurance;
  ListeningLive? _listeningLive;
  WhiteNoiseState? _whiteNoise;
  (int, String)? _whiteNoiseOwner;
  int _whiteNoiseRequest = 0;
  int _powerRevision = 0;
  int _postureRevision = 0;
  int _listeningRevision = 0;
  int get powerRevision => _powerRevision;
  int get postureRevision => _postureRevision;
  int get listeningRevision => _listeningRevision;
  String? get enduranceAddress =>
      mock ? null : selectedAddress ?? activeAddress;
  String? get postureAddress => mock ? null : selectedAddress ?? activeAddress;
  String? get listeningAddress =>
      mock ? null : selectedAddress ?? activeAddress;
  EnduranceEstimate? get endurance =>
      !mock && isCurrentDeviceOnline ? _endurance : null;
  ListeningLive? get listeningLive {
    if (mock) {
      return const ListeningLive(
        active: true,
        mode: 'playing',
        volumePct: 58,
      );
    }
    return isCurrentDeviceOnline ? _listeningLive : null;
  }

  (int, String) get _whiteNoiseScope => (session, _whiteNoiseDeviceKey);
  WhiteNoiseState get whiteNoiseState =>
      _whiteNoiseOwner == _whiteNoiseScope && _whiteNoise != null
      ? _whiteNoise!
      : WhiteNoiseState(tracks: mock ? defaultWhiteNoiseTracks() : const []);

  // Capability 21 alone does not make the focus action writable.
  bool get hasFocusTrigger => isCurrentDeviceOnline && device['focusTrigger'] is Data;
  bool get supportsFocusGesture =>
      hasFocusTrigger || focusGestureBindingLabel != null ||
      controls.keys.any(
        (key) =>
            key.startsWith('gesture.') &&
            key.split('.').elementAtOrNull(2) == '1' &&
            options(key).contains(18),
      );

  String? get focusGestureBindingLabel {
    for (final entry in controls.entries) {
      if (!entry.key.startsWith('gesture.')) continue;
      if (effectiveValue(entry.key) != 18) continue;
      final parts = entry.key.split('.');
      if (parts.length != 4 || parts[2] != '1') continue;
      final side = switch (parts[1]) {
        '1' => tr('左耳', 'Left'),
        '2' => tr('右耳', 'Right'),
        _ => tr('双耳', 'Earbud'),
      };
      final action = switch (parts[3]) {
        '1' => tr('单击', 'Single tap'),
        '2' => tr('双击', 'Double tap'),
        '3' => tr('三击', 'Triple tap'),
        '4' => tr('长按', 'Press & hold'),
        _ => tr('手势', 'Gesture'),
      };
      return tr('$side$action', '$side · $action');
    }
    return null;
  }

  String get _whiteNoiseDeviceKey {
    final id = currentDeviceId.trim().toUpperCase();
    return id.isEmpty ? 'PREVIEW' : id;
  }

  Future<WhiteNoiseState> _invokeWhiteNoise(
    String op, [
    Map<String, dynamic> args = const {},
  ]) async {
    if (!isCurrentDeviceOnline) return whiteNoiseState;
    final scope = _whiteNoiseScope;
    final request = ++_whiteNoiseRequest;
    try {
      final raw = await endpoint.invokeMethod<String>(
        op,
        jsonEncode({'deviceKey': scope.$2, 'session': scope.$1, ...args}),
      );
      if (raw != null &&
          _alive &&
          request == _whiteNoiseRequest &&
          scope == _whiteNoiseScope &&
          isCurrentDeviceOnline) {
        final data = jsonDecode(raw);
        if (data is! Data ||
            (data['deviceKey'] != null && data['deviceKey'] != scope.$2)) {
          return whiteNoiseState;
        }
        final parsed = WhiteNoiseState.fromJson(data);
        if (parsed != null) {
          _whiteNoiseOwner = scope;
          _whiteNoise = parsed;
          if (_alive) notifyListeners();
          return parsed;
        }
      }
    } on PlatformException {
      // Fallback for preview / tests.
    } on MissingPluginException {
      // Fallback for preview / tests.
    }
    return whiteNoiseState;
  }

  Future<WhiteNoiseState> loadWhiteNoiseState() =>
      _invokeWhiteNoise('whiteNoiseState');

  Future<WhiteNoiseState> syncWhiteNoiseCatalog() => _invokeWhiteNoise(
    'whiteNoiseSync',
    {'productId': displayProduct ?? '067410'},
  );

  Future<WhiteNoiseState> downloadWhiteNoise(
    String trackId, {
    bool autoPlay = false,
  }) async {
    final before = (_whiteNoiseScope, _whiteNoise);
    final res = await _invokeWhiteNoise('whiteNoiseDownload', {
      'trackId': trackId,
      'autoPlay': autoPlay,
    });
    if (_alive && mock && (_whiteNoiseScope, _whiteNoise) == before) {
      _whiteNoiseOwner = _whiteNoiseScope;
      final base = whiteNoiseState;
      final updated = [
        for (final t in base.tracks)
          t.id == trackId
              ? t.copyWith(downloaded: true, sizeBytes: 1200000)
              : t,
      ];
      _whiteNoise = base.copyWith(
        tracks: updated,
        selectedTrackId: trackId,
        playing: autoPlay ? true : base.playing,
        activeTrackId: autoPlay ? trackId : base.activeTrackId,
      );
      if (_alive) notifyListeners();
      return _whiteNoise!;
    }
    return res;
  }

  Future<WhiteNoiseState> playWhiteNoise(String trackId) async {
    final before = (_whiteNoiseScope, _whiteNoise);
    final res = await _invokeWhiteNoise('whiteNoisePlay', {'trackId': trackId});
    if (_alive && mock && (_whiteNoiseScope, _whiteNoise) == before) {
      _whiteNoiseOwner = _whiteNoiseScope;
      final base = whiteNoiseState;
      final endsAt = base.timerMinutes > 0
          ? DateTime.now().millisecondsSinceEpoch + base.timerMinutes * 60000
          : 0;
      _whiteNoise = base.copyWith(
        playing: true,
        activeTrackId: trackId,
        selectedTrackId: trackId,
        timerEndsAt: endsAt,
      );
      if (_alive) notifyListeners();
      return _whiteNoise!;
    }
    return res;
  }

  Future<WhiteNoiseState> stopWhiteNoise() async {
    final before = (_whiteNoiseScope, _whiteNoise);
    final res = await _invokeWhiteNoise('whiteNoiseStop');
    if (_alive && mock && (_whiteNoiseScope, _whiteNoise) == before) {
      _whiteNoiseOwner = _whiteNoiseScope;
      _whiteNoise = whiteNoiseState.copyWith(
        playing: false,
        clearActive: true,
        timerEndsAt: 0,
      );
      if (_alive) notifyListeners();
      return _whiteNoise!;
    }
    return res;
  }

  Future<WhiteNoiseState> selectWhiteNoise(String trackId) async {
    final before = (_whiteNoiseScope, _whiteNoise);
    final res = await _invokeWhiteNoise('whiteNoiseSelect', {
      'trackId': trackId,
    });
    if (_alive && mock && (_whiteNoiseScope, _whiteNoise) == before) {
      _whiteNoiseOwner = _whiteNoiseScope;
      _whiteNoise = whiteNoiseState.copyWith(selectedTrackId: trackId);
      if (_alive) notifyListeners();
      return _whiteNoise!;
    }
    return res;
  }

  Future<WhiteNoiseState> deleteWhiteNoise(String trackId) async {
    final before = (_whiteNoiseScope, _whiteNoise);
    final res = await _invokeWhiteNoise('whiteNoiseDelete', {
      'trackId': trackId,
    });
    if (_alive && mock && (_whiteNoiseScope, _whiteNoise) == before) {
      _whiteNoiseOwner = _whiteNoiseScope;
      final base = whiteNoiseState;
      final tracks = [
        for (final t in base.tracks)
          if (t.id == trackId && !t.custom)
            t.copyWith(downloaded: false, sizeBytes: 0)
          else if (t.id != trackId)
            t,
      ];
      _whiteNoise = base.copyWith(
        tracks: tracks,
        playing: base.activeTrackId == trackId ? false : base.playing,
        clearActive: base.activeTrackId == trackId,
      );
      if (_alive) notifyListeners();
      return _whiteNoise!;
    }
    return res;
  }

  Future<WhiteNoiseState> setWhiteNoiseVolume(double volume) async {
    final before = (_whiteNoiseScope, _whiteNoise);
    final clamped = volume.clamp(0.05, 1.0);
    final res = await _invokeWhiteNoise('whiteNoiseVolume', {
      'volume': clamped,
    });
    if (_alive && mock && (_whiteNoiseScope, _whiteNoise) == before) {
      _whiteNoiseOwner = _whiteNoiseScope;
      _whiteNoise = whiteNoiseState.copyWith(volume: clamped);
      if (_alive) notifyListeners();
      return _whiteNoise!;
    }
    return res;
  }

  Future<WhiteNoiseState> setWhiteNoiseTimer(int minutes) async {
    final before = (_whiteNoiseScope, _whiteNoise);
    final res = await _invokeWhiteNoise('whiteNoiseTimer', {
      'minutes': minutes,
    });
    if (_alive && mock && (_whiteNoiseScope, _whiteNoise) == before) {
      _whiteNoiseOwner = _whiteNoiseScope;
      final base = whiteNoiseState;
      final endsAt = minutes > 0 && base.playing
          ? DateTime.now().millisecondsSinceEpoch + minutes * 60000
          : 0;
      _whiteNoise = base.copyWith(timerMinutes: minutes, timerEndsAt: endsAt);
      if (_alive) notifyListeners();
      return _whiteNoise!;
    }
    return res;
  }

  Future<WhiteNoiseState> setWhiteNoiseGestureEnabled(bool enabled) async {
    final before = (_whiteNoiseScope, _whiteNoise);
    final res = await _invokeWhiteNoise('whiteNoiseGesture', {
      'enabled': enabled,
    });
    if (_alive && mock && (_whiteNoiseScope, _whiteNoise) == before) {
      _whiteNoiseOwner = _whiteNoiseScope;
      _whiteNoise = whiteNoiseState.copyWith(gestureEnabled: enabled);
      if (_alive) notifyListeners();
      return _whiteNoise!;
    }
    return res;
  }

  Future<bool> importWhiteNoiseAudio() async {
    try {
      return await endpoint.invokeMethod<bool>(
            'whiteNoiseImport',
            jsonEncode({'deviceKey': _whiteNoiseDeviceKey, 'session': session}),
          ) ??
          false;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  // Share one read between the dashboard, controls, and the detail page.
  (String?, int, int)? _postureHistoryKey;
  Future<PostureHistory>? _postureHistory;
  (String?, int, int)? _listeningHistoryKey;
  Future<ListeningHistory>? _listeningHistory;

  void invalidatePostureHistory() {
    _postureHistory = null;
  }

  void invalidateListeningHistory() {
    _listeningHistory = null;
  }

  Future<ListeningHistory> currentListeningHistory() {
    if (mock) {
      return Future.value(previewListeningHistory(DateTime.now()));
    }
    final address = listeningAddress;
    final key = (address, session, listeningRevision);
    if (_listeningHistoryKey != key) {
      _listeningHistoryKey = key;
      invalidateListeningHistory();
    }
    return _listeningHistory ??= address == null
        ? Future.value(const ListeningHistory())
        : listeningHistory(address);
  }

  Future<ListeningHistory> listeningHistory(String address) async {
    final raw = await endpoint.invokeMethod<String>(
      'listeningHistory',
      jsonEncode({'address': address}),
    );
    final decoded = raw == null ? null : jsonDecode(raw);
    if (decoded is! Data || decoded['buckets'] is! List) {
      throw const FormatException('Invalid listening history');
    }
    return ListeningHistory.fromJson(decoded);
  }

  Future<bool> clearListeningHistory(String address) async {
    try {
      final ok =
          await endpoint.invokeMethod<bool>(
            'listeningClear',
            jsonEncode({'address': address}),
          ) ??
          false;
      if (ok) {
        invalidateListeningHistory();
        if (_alive) notifyListeners();
      }
      return ok;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  Future<PostureHistory> currentPostureHistory() {
    final address = postureAddress;
    final key = (address, session, postureRevision);
    if (_postureHistoryKey != key) {
      _postureHistoryKey = key;
      invalidatePostureHistory();
    }
    return _postureHistory ??= address == null
        ? Future.value(const PostureHistory())
        : postureHistory(address);
  }

  Future<PostureHistory> postureHistory(String address) async {
    final raw = await endpoint.invokeMethod<String>(
      'postureHistory',
      jsonEncode({'address': address}),
    );
    if (raw == null) return const PostureHistory();
    final decoded = jsonDecode(raw);
    return decoded is Map<String, dynamic>
        ? PostureHistory.fromJson(decoded)
        : const PostureHistory();
  }

  Future<bool> saveMobility(String address, MobilityRecord record) async {
    try {
      return await endpoint.invokeMethod<bool>(
            'saveMobility',
            jsonEncode({'address': address, ...record.toJson()}),
          ) ??
          false;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  Future<List<PowerSample>> powerHistory(String address) async {
    final raw = await endpoint.invokeMethod<String>(
      'powerHistory',
      jsonEncode({'address': address}),
    );
    if (raw == null) return const [];
    return raw.length < 32000
        ? _decodeHistory(raw)
        : compute(_decodeHistory, raw);
  }

  Map<String, Data> _artwork = {};
  String? _lastArtworkRequest;

  List<Data> get savedDevices => List<Data>.unmodifiable(_savedDevices);
  String? get selectedAddress => _selectedAddress;
  bool get autoConnect => _autoConnect;
  bool get companionSupported => env['companionSupported'] == true;

  Data? get selectedSavedDevice {
    final addr = _selectedAddress;
    if (addr == null || addr.isEmpty) return null;
    for (final item in _savedDevices) {
      final a = item['address'] as String?;
      if (a != null && a.toLowerCase() == addr.toLowerCase()) return item;
    }
    return null;
  }

  String get currentDeviceId {
    if (mock) return clip ? previewClip2Id : previewX3Id;
    if (_selectedAddress != null && _selectedAddress!.isNotEmpty) {
      return _selectedAddress!;
    }
    if (activeAddress != null && activeAddress!.isNotEmpty) {
      return activeAddress!;
    }
    return 'default';
  }

  bool get hasCurrentDevice => mock || selectedSavedDevice != null || active;

  bool get isCurrentDeviceOnline {
    if (mock) return true;
    if (!online) return false;
    if (_selectedAddress == null) return true;
    if (activeAddress == null) return false;
    return activeAddress!.toLowerCase() == _selectedAddress!.toLowerCase();
  }

  bool get isCurrentDeviceWorking {
    if (mock || !working) return false;
    if (_selectedAddress == null) return true;
    if (activeAddress == null) return false;
    return activeAddress!.toLowerCase() == _selectedAddress!.toLowerCase();
  }

  String get displayModel {
    if (mock || isCurrentDeviceOnline) return model;
    final saved = selectedSavedDevice;
    return saved == null ? model : savedEarbudName(saved);
  }

  String? get displayProduct {
    if (mock || isCurrentDeviceOnline) return device['product'] as String?;
    return selectedSavedDevice?['product'] as String?;
  }

  int? get displayColor {
    final saved = selectedSavedDevice;
    if (!isCurrentDeviceOnline) return saved?['color'] as int?;
    final color = device['color'] as int?;
    if (color != null || mock || saved?['product'] != displayProduct) {
      return color;
    }
    // On reconnect the color response may follow the product and battery.
    return saved?['color'] as int?;
  }

  bool get displayClip => displayProduct == '06E010';

  Data? artworkFor(String? product, int? color) {
    final p = product?.trim().toUpperCase();
    if (p == null || p.isEmpty) return null;
    return _artwork[color == null ? p : '${p}_$color'];
  }

  Data? get currentArtwork => artworkFor(displayProduct, displayColor);

  // Keep catalog details intact for color selection and diagnostics.
  String? productImage(String? product, int? color) {
    final art = artworkFor(product, color);
    return (art?['modelPath'] ?? art?['path']) as String?;
  }

  List<Data> artworkChoicesFor(String? product, int? color) {
    final raw = artworkFor(product, color)?['choices'];
    if (raw is! List) return const [];
    return [
      for (final item in raw)
        if (item is Map && item['image'] is String)
          Map<String, dynamic>.from(item),
    ];
  }

  bool get artworkAuto => env['artworkAuto'] != false;
  int modelRevision = 0;
  String get artworkSource => env['artworkSource'] as String? ?? '';
  String get artworkKey => env['artworkKey'] as String? ?? '';
  int get cachedImageCount =>
      _artwork.values.map((e) => e['path']).whereType<String>().toSet().length;

  // Some models expose only the long-press mode cycle.
  static bool _hasGestures(Data controls) =>
      controls['cycle']?['value'] != null ||
      controls['cycleRight']?['value'] != null ||
      controls.keys.any((key) => key.startsWith('gesture.'));

  bool get hasGestureControls => _hasGestures(controls);

  // An earbud can already be reporting power while the initial queue of
  // settings is still being read. Older snapshots omit the completion flag.
  bool get controlsReady =>
      isCurrentDeviceOnline &&
      device['verified'] == true &&
      device['ready'] != false &&
      device['controlsReady'] != false;

  static Set<String> _controlKeys(Data snapshot) => {
    for (final name in (snapshot['controls'] as Data? ?? const {}).keys)
      if (!name.startsWith('peer.') && !name.startsWith('forget.')) name,
    if (snapshot['posture'] is Map) 'posture',
    if (snapshot['hearing'] is List || snapshot['golden']?['canTest'] == true)
      'hearing',
    for (final name in ['curves', 'bands', 'peers'])
      if ((snapshot[name] as List?)?.isNotEmpty == true) name,
  };

  // A cached name is only a layout hint. Keep values, write options and
  // addresses on the live connection, even when switching between two buds.
  Set<String>? get _savedControlKeys =>
      _knownControlKeys[currentDeviceId.toLowerCase()] ??
      (selectedSavedDevice?['controlKeys'] as List?)
          ?.whereType<String>()
          .toSet();

  Set<String> get displayControlKeys {
    if (controlsReady) return _controlKeys(device);
    return {
      ...?_savedControlKeys,
      if (isCurrentDeviceOnline) ..._controlKeys(device),
    };
  }

  bool get hasControlLayout => controlsReady || _savedControlKeys != null;

  // Derive the card list from the same profile and live controls as the
  // control page. A saved layout describes order, never device support.
  static Set<String> _cardsFor(Data snapshot) {
    final controls = snapshot['controls'] as Data? ?? const {};
    bool hasValue(String key) => controls[key]?['value'] != null;
    bool hasItems(String key) => (snapshot[key] as List?)?.isNotEmpty == true;
    return {
      if (snapshot['product'] != '06E010' && hasValue('anc')) 'anc',
      for (final key in ['wear', 'hires', 'wind', 'lost', 'fit'])
        if (controls.containsKey(key)) key,
      if (controls.containsKey('game') || controls.containsKey('gaming'))
        'game',
      if (controls.containsKey('dual') || hasItems('peers')) 'dual',
      if (hasValue('codec') ||
          (snapshot['firmware'] as String?)?.isNotEmpty == true)
        'codec',
      if ((controls['eq']?['options'] as List?)?.isNotEmpty == true ||
          hasItems('curves'))
        'sound',
      if (hasValue('spatial')) 'spatial',
      if (controls.containsKey('ring')) 'finder',
      if (snapshot['posture'] is Map) 'posture',
      if (_hasGestures(controls)) 'gestures',
    };
  }

  Set<String> get supportedDashboardCards {
    if (isCurrentDeviceOnline && device['controlsReady'] != false) {
      return _cardsFor(device);
    }
    return _knownCards[currentDeviceId.toLowerCase()] ?? const <String>{};
  }

  bool get hasDashboardCapabilities =>
      (isCurrentDeviceOnline && device['controlsReady'] != false) ||
      _knownCards.containsKey(currentDeviceId.toLowerCase());

  List<String> get dashboard {
    final custom =
        _dashboards[currentDeviceId] ??
        (!hasCurrentDevice ? _dashboards['default'] : null);
    if (custom != null) return List<String>.unmodifiable(custom);
    if (hasDashboardCapabilities) {
      return List<String>.unmodifiable(
        buildDefaultDashboard(supportedDashboardCards),
      );
    }
    return List<String>.unmodifiable(defaultDashboardFor(displayProduct));
  }

  String get language => _language;
  String get appIcon => _appIcon;
  String get theme => _theme;
  String get uiStyle => _uiStyle;
  String get colorStyle => _colorStyle;
  int get seedColor => _seedColor;
  bool get pureBlack => _pureBlack;
  PlaybackEffect get playbackEffect {
    if (env['playbackEffects'] == false) return PlaybackEffect.off;
    return env['musicReactive'] == true
        ? PlaybackEffect.music
        : PlaybackEffect.ambient;
  }

  String? get effectAudioAddress =>
      playbackEffect == PlaybackEffect.music && localPlaying && !mock
      ? activeAddress
      : null;
  int get mistStyle => env['mistStyle'] as int? ?? 0;
  bool get textScaleEnabled => _textScaleEnabled;
  double get textScale => _textScale;
  String get liquidGlass => _liquidGlass;
  bool get liveEnabled => _live;
  LiveOptions get liveOptions => _liveOptions;
  bool get notifTitleAnc => _notifTitleAnc;
  bool get notifBuds => _notifBuds;
  bool get notifCase => _notifCase;
  bool get notifWear => _notifWear;
  bool get notifAnc => _notifAnc;
  bool get notifCodec => _notifCodec;
  bool get notifProgress => _notifProgress;
  List<String> get notifActions => List<String>.unmodifiable(_notifActions);
  // Android resolves the next writable target, including model-specific modes.
  // Only use sample labels when previewing settings without a connected device.
  Map<String, String> get notifActionLabels => isCurrentDeviceOnline
      ? _actionLabels
      : {
          'anc': tr('通透', 'Transparency'),
          'game': tr('开启低延迟', 'Enable low latency'),
          'spatial': tr('固定声场', 'Fixed audio'),
          'wind': tr('开启抗风噪', 'Reduce wind noise'),
        };

  List<String> get visibleNotifActions {
    final labels = notifActionLabels;
    if (labels.containsKey('silence') || labels.containsKey('ring')) {
      return ['silence', 'ring'].where(labels.containsKey).toList();
    }
    return _notifActions.where(labels.containsKey).take(3).toList();
  }

  bool get lowAlert => _lowAlert;
  int get lowThreshold => _lowThreshold;
  bool get fallAlert => _fallAlert;
  bool get postureAlert => _postureAlert;
  PostureState? get postureState {
    if (!isCurrentDeviceOnline) return null;
    final raw = device['posture'];
    return raw is Map
        ? PostureState.fromJson(Map<String, dynamic>.from(raw))
        : null;
  }

  bool? _featureUnlockAccepted;
  int _featureUnlockRevision = 0;
  bool get featureUnlockAccepted =>
      _featureUnlockAccepted ?? (env['featureUnlockAccepted'] == true);

  Future<void> setFeatureUnlockAccepted(bool accepted) {
    _featureUnlockRevision++;
    _featureUnlockAccepted = accepted;
    env = {...env, 'featureUnlockAccepted': accepted};
    if (_alive) notifyListeners();
    return request('featureUnlockDisclaimer', {'accepted': accepted});
  }

  bool get hasPosture => postureState != null;
  Discovery get discovery => Discovery.fromJson(
    isCurrentDeviceOnline ? device['discovery'] as Data? : null,
  );
  bool get canDiscover =>
      editable &&
      device['ready'] != false &&
      device['firmwareChecked'] != false;
  Set<int> get capabilities => isCurrentDeviceOnline
      ? ((device['capabilities'] as List?) ?? const []).whereType<int>().toSet()
      : const <int>{};
  Set<String> get defaultFeatures => isCurrentDeviceOnline
      ? ((device['defaultFeatures'] as List?) ?? const [])
            .whereType<String>()
            .toSet()
      : const <String>{};
  Set<String> get overrideFeatures => isCurrentDeviceOnline
      ? ((device['overrideFeatures'] as List?) ?? const [])
            .whereType<String>()
            .toSet()
      : const <String>{};
  List<int> get supportedEvents => isCurrentDeviceOnline
      ? ((device['supportedEvents'] as List?) ?? const [])
            .whereType<int>()
            .toList()
      : const [];
  List<List<int>> get rawGestures => isCurrentDeviceOnline
      ? [
          for (final row in (device['rawGestures'] as List?) ?? const [])
            if (row is List && row.length == 4)
              if (row.every((v) => v is int)) row.cast<int>(),
        ]
      : const [];
  List<ProtocolLogEntry> get protocolLog => isCurrentDeviceOnline
      ? ((device['protocolLog'] as List?) ?? const [])
            .whereType<Data>()
            .map(ProtocolLogEntry.fromJson)
            .toList()
      : const [];
  List<String> get sdpUuids => isCurrentDeviceOnline
      ? Discovery.cleanUuids(device['sdpUuids'])
      : const [];
  // The headset can also be playing media from a computer over multipoint.
  // Only the local audio route can drive the dashboard's music visualization.
  bool get localPlaying => isCurrentDeviceOnline && _playing;
  bool get isPlaying =>
      isCurrentDeviceOnline &&
      (_playing ||
          peers.any(
            (p) =>
                p['local'] != true &&
                p['connected'] == true &&
                p['playing'] == true,
          ));
  bool get mock => phase == 'preview';
  bool get online => mock || phase == 'connected';
  bool get working =>
      const ['connecting', 'identifying', 'reconnecting'].contains(phase);
  bool get active => online || working;
  bool get clip => device['product'] == '06E010';
  List<PendingOp> get pendingOps {
    if (!isCurrentDeviceOnline) return const [];
    final raw = device['pendingOps'];
    if (raw is List) {
      final list = <PendingOp>[];
      for (final item in raw) {
        final parsed = PendingOp.fromJson(item);
        if (parsed != null) list.add(parsed);
      }
      if (list.isNotEmpty) return list;
    }
    final legacyBusy = device['busy'];
    if (legacyBusy is String && legacyBusy.isNotEmpty) {
      return [
        PendingOp(
          id: 0,
          key: legacyBusy,
          value: value(legacyBusy) ?? 0,
          stage: 'sent',
        ),
      ];
    }
    return const [];
  }

  List<OpOutcome> get opOutcomes {
    if (!isCurrentDeviceOnline) return const [];
    final raw = device['opOutcomes'];
    if (raw is List) {
      final list = <OpOutcome>[];
      for (final item in raw) {
        final parsed = OpOutcome.fromJson(item);
        if (parsed != null) list.add(parsed);
      }
      if (list.isNotEmpty) return list;
    }
    final latest = lastOp;
    return latest == null ? const [] : [latest];
  }

  OpOutcome? get lastOp =>
      isCurrentDeviceOnline ? OpOutcome.fromJson(device['lastOp']) : null;

  static bool isGestureKey(String key) =>
      key.startsWith('gesture.') || key == 'cycle' || key == 'cycleRight';

  String? messageForOutcome(OpOutcome outcome) {
    if (isGestureKey(outcome.key)) {
      if (outcome.status == 'cancelled') return null;
      if (outcome.status == 'confirmed') {
        return tr('手势设置已保存', 'Gesture setting saved');
      }
      if (outcome.status != 'failed') return null;
      if (outcome.reason == 'taskActive' && outcome.conflictTask != null) {
        final name = taskDisplayName(outcome.conflictTask!);
        return tr('请先结束「$name」', 'Finish “$name” first');
      }
      return switch (outcome.reason) {
        'mismatch' => tr('手势设置未生效', 'Gesture setting did not take effect'),
        'rejected' => tr('耳机拒绝了这项设置', 'Earbuds declined the setting'),
        'timeout' => tr('耳机无响应，无法确认设置', 'No response from the earbuds'),
        _ =>
          resultMessages[outcome.reason] ??
              tr('无法确认手势设置', 'Could not verify the gesture setting'),
      };
    }
    if (outcome.status != 'failed') return null;
    if (outcome.reason == 'taskActive' && outcome.conflictTask != null) {
      final name = taskDisplayName(outcome.conflictTask!);
      return tr('请先结束「$name」', 'Finish “$name” first');
    }
    return resultMessages[outcome.reason];
  }

  bool canStopTask(String key) =>
      isCurrentDeviceOnline &&
      device['verified'] == true &&
      (value(key) ?? 0) > 0;

  String? get activeTask {
    if (!isCurrentDeviceOnline) return null;
    final explicit = device['activeTask'];
    if (explicit is String && explicit.isNotEmpty) return explicit;
    for (final key in exclusiveTaskKeys) {
      if ((value(key) ?? 0) > 0) return key;
    }
    for (final op in pendingOps) {
      if (exclusiveTaskKeys.contains(op.key) && (op.value > 0 || op.id == 0)) {
        return op.key;
      }
    }
    return null;
  }

  bool isPending(String key) => pendingOps.any((op) => op.key == key);

  int? pendingValue(String key) {
    int? target;
    for (final op in pendingOps) {
      if (op.key == key && op.id != 0) {
        target = op.value;
      }
    }
    return target;
  }

  int? effectiveValue(String key) => exclusiveTaskKeys.contains(key)
      ? value(key)
      : (pendingValue(key) ?? value(key));

  bool get editable => controlsReady && activeTask == null;

  bool canEdit(String key) {
    if (!controlsReady) return false;
    final task = activeTask;
    if (exclusiveTaskKeys.contains(key)) {
      return (task == null || task == key) && !isPending(key);
    }
    if (key.startsWith('forget.')) {
      return task == null && !isPending(key);
    }
    if (key == 'curve' || key == 'deleteCurve') {
      return task == null && !isPending('curve') && !isPending('deleteCurve');
    }
    return task == null;
  }

  String get model =>
      (device['model'] as String?)?.replaceFirst('OPPO ', '') ??
      tr('我的耳机', 'My earbuds');
  Data get controls =>
      isCurrentDeviceOnline ? ((device['controls'] as Data?) ?? {}) : {};
  List<Data> get peers => isCurrentDeviceOnline
      ? (device['peers'] as List? ?? []).cast<Data>()
      : const [];
  List<Data> get curves => isCurrentDeviceOnline
      ? (device['curves'] as List? ?? []).cast<Data>()
      : const [];
  List<Data> get paired => (env['devices'] as List? ?? []).cast<Data>().toList()
    ..sort(
      (a, b) =>
          (b['suggested'] == true ? 1 : 0) - (a['suggested'] == true ? 1 : 0),
    );
  int? value(String key) => controls[key]?['value'] as int?;
  List<int> options(String key) =>
      ((controls[key]?['options'] as List?) ?? []).cast<int>();
  int? eqMode(int slot) {
    if (!isCurrentDeviceOnline) return null;
    final modes = device['eqModes'];
    if (modes is! Map) return null;
    final v = modes['$slot'] ?? modes[slot];
    return v is int ? v : null;
  }

  Data part(int i) =>
      isCurrentDeviceOnline && ((device['parts'] as List?)?.length ?? 0) > i
      ? device['parts'][i] as Data
      : {};

  static int? _casePercent(Object? value) =>
      value is int && value >= 1 && value <= 100 ? value : null;

  int? get lastCasePercent =>
      _lastCasePercent[currentDeviceId.toLowerCase()] ??
      _casePercent(selectedSavedDevice?['lastCasePercent']);

  bool get dynamicColors =>
      env['dynamic'] == true && env['accent'] is int && env['accent'] != 0;
  int get _gestureResultId => device['gestureResultId'] as int? ?? 0;
  int _seenOpSession = -1;
  String _seenOpDevice = '';
  final Set<int> _seenOpIds = <int>{};
  bool _receivedInitialEvent = false;
  (int, int)? _pendingLegacyGesture;
  (int, int, String?)? _reportedLegacyGesture;
  String? get issue {
    if (problem != null) return problem;
    if (!isCurrentDeviceOnline ||
        _reportedLegacyGesture ==
            (session, _gestureResultId, device['result'])) {
      return null;
    }
    final outcome = lastOp;
    final result = device['result'] as String?;
    if (outcome != null && outcome.reason == result) {
      if (outcome.status == 'confirmed' ||
          outcome.status == 'accepted' ||
          outcome.status == 'cancelled') {
        return null;
      }
      if (isGestureKey(outcome.key) && _seenOpIds.contains(outcome.id)) {
        return null;
      }
      if (outcome.reason == 'taskActive' && outcome.conflictTask != null) {
        final name = taskDisplayName(outcome.conflictTask!);
        return tr('请先结束「$name」', 'Finish “$name” first');
      }
    }
    return resultMessages[result];
  }

  void _syncSeenOpScope() {
    if (session != _seenOpSession || currentDeviceId != _seenOpDevice) {
      _seenOpSession = session;
      _seenOpDevice = currentDeviceId;
      _seenOpIds.clear();
    }
  }

  String? _takeLegacyGestureFeedback() {
    final code = device['result'] as String?;
    final outcome = (session, _gestureResultId, code);
    if (device['busy'] != null || _reportedLegacyGesture != outcome) {
      _reportedLegacyGesture = null;
    }
    final pending = _pendingLegacyGesture;
    if (pending == null) return null;
    if (pending.$1 != session || !isCurrentDeviceOnline || problem != null) {
      _pendingLegacyGesture = null;
      return null;
    }
    if (_gestureResultId <= pending.$2) return null;
    _pendingLegacyGesture = null;
    _reportedLegacyGesture = outcome;
    return switch (code) {
      'confirmed' => tr('手势设置已保存', 'Gesture setting saved'),
      'mismatch' => tr('手势设置未生效', 'Gesture setting did not take effect'),
      'rejected' => tr('耳机拒绝了这项设置', 'Earbuds declined the setting'),
      'timeout' => tr('耳机无响应，无法确认设置', 'No response from the earbuds'),
      _ =>
        resultMessages[code] ??
            tr('无法确认手势设置', 'Could not verify the gesture setting'),
    };
  }

  /// Consume all newly completed operation outcomes for the current session,
  /// separating failure notices (including gesture failures) from gesture save
  /// confirmations so back-to-back gesture updates never mask earlier errors.
  ({List<String> failures, int? latestFailedOpId, String? gestureMessage})
  takeOpFeedback() {
    _syncSeenOpScope();
    if (!isCurrentDeviceOnline || problem != null) {
      _pendingLegacyGesture = null;
      return (failures: const [], latestFailedOpId: null, gestureMessage: null);
    }
    final outcomes = opOutcomes;
    if (outcomes.isNotEmpty) {
      _pendingLegacyGesture = null;
      _reportedLegacyGesture = null;
      final failures = <String>[];
      int? latestFailedOpId;
      String? gestureSaved;
      for (final outcome in outcomes) {
        if (!_seenOpIds.add(outcome.id)) continue;
        final text = messageForOutcome(outcome);
        if (text == null) continue;
        if (outcome.status == 'failed') {
          latestFailedOpId = outcome.id;
          if (!failures.contains(text)) {
            failures.add(text);
          }
        } else if (isGestureKey(outcome.key) && outcome.status == 'confirmed') {
          gestureSaved = text;
        }
      }
      return (
        failures: failures,
        latestFailedOpId: latestFailedOpId,
        gestureMessage: gestureSaved,
      );
    }
    return (
      failures: const [],
      latestFailedOpId: null,
      gestureMessage: _takeLegacyGestureFeedback(),
    );
  }

  // Only a new readback for a locally requested change deserves a message.
  // Preview can complete a write without first publishing a busy snapshot.
  String? takeGestureFeedback() {
    _syncSeenOpScope();
    if (!isCurrentDeviceOnline || problem != null) {
      _pendingLegacyGesture = null;
      return null;
    }
    final outcomes = opOutcomes;
    if (outcomes.isNotEmpty) {
      _pendingLegacyGesture = null;
      _reportedLegacyGesture = null;
      final failures = <String>[];
      String? saved;
      for (final outcome in outcomes) {
        if (!isGestureKey(outcome.key)) continue;
        if (!_seenOpIds.add(outcome.id)) continue;
        final text = messageForOutcome(outcome);
        if (text == null) continue;
        if (outcome.status == 'failed') {
          if (!failures.contains(text)) failures.add(text);
        } else if (outcome.status == 'confirmed') {
          saved = text;
        }
      }
      if (failures.isNotEmpty) return failures.join(' · ');
      return saved;
    }
    return _takeLegacyGestureFeedback();
  }

  Future<void> attach() {
    // The Android launcher watches routes until the initial page is decided.
    _lobbyAutomatic = true;
    _events = events.receiveBroadcastStream().listen(
      (dynamic e) {
        final event = jsonDecode(e as String) as Data;
        if (event['shortcut'] case final String target) {
          openShortcut(target);
          return;
        }
        // A Bluetooth route change is independent of the control session.
        if (!event.containsKey('phase') &&
            event.containsKey('connectedAddresses')) {
          if (_lobbyAutomatic == null) return;
          env = {...env, ...event};
          if (_lobbyChoice == null && event.containsKey('selectedDevice')) {
            _selectedAddress = event['selectedDevice'] as String?;
          }
          if (_alive) notifyListeners();
          return;
        }
        final postureOnly =
            !event.containsKey('phase') && event.containsKey('postureRevision');
        // Ignore stale partial updates before touching any session's history.
        if (!event.containsKey('phase') && event['id'] != session) return;
        if (event['postureRevision'] != null || session != event['id']) {
          _postureRevision = event['postureRevision'] as int? ?? 0;
        }
        if (postureOnly) {
          if (_alive) notifyListeners();
          return;
        }
        final listeningOnly =
            !event.containsKey('phase') &&
            (event.containsKey('listeningRevision') ||
                event.containsKey('listeningLive'));
        if (event['listeningRevision'] != null || session != event['id']) {
          _listeningRevision = event['listeningRevision'] as int? ?? 0;
        }
        if (event.containsKey('listeningLive') || session != event['id']) {
          _listeningLive = ListeningLive.fromJson(event['listeningLive']);
        }
        if (listeningOnly) {
          if (_alive) notifyListeners();
          return;
        }
        final whiteNoiseOnly =
            !event.containsKey('phase') && event.containsKey('whiteNoise');
        if (session != event['id']) {
          _whiteNoise = null;
          _whiteNoiseOwner = null;
          _whiteNoiseRequest++;
        }
        final noise = event['whiteNoise'];
        if (noise is Data && noise['deviceKey'] is String) {
          _whiteNoiseOwner = (event['id'] as int, noise['deviceKey'] as String);
          _whiteNoise = WhiteNoiseState.fromJson(noise);
        }
        if (whiteNoiseOnly) {
          if (_alive) notifyListeners();
          return;
        }
        final powerOnly =
            !event.containsKey('phase') && event.containsKey('powerRevision');
        if (event['powerRevision'] != null || session != event['id']) {
          _powerRevision = event['powerRevision'] as int? ?? 0;
          final data = event['endurance'];
          _endurance = data is Data ? EnduranceEstimate.fromJson(data) : null;
        }
        if (powerOnly) {
          if (_alive) notifyListeners();
          return;
        }
        // A notification can expire or receive its system result without a
        // settings request. The history belongs to this earphone session only.
        if (event.containsKey('liveStatus') || session != event['id']) {
          for (final key in const [
            'liveStatus',
            'liveLastStatus',
            'liveLastAt',
          ]) {
            if (event[key] == null) {
              env.remove(key);
            } else {
              env[key] = event[key];
            }
          }
        }
        final wasConnecting = working;
        session = event['id'] as int;
        phase = event['phase'] as String;
        activeAddress = event['address'] as String?;
        if (event['playing'] is bool) _playing = event['playing'] as bool;
        if (event['artwork'] is Map) _mergeArtwork(event['artwork']);
        if (event['whitelist'] is Map) {
          env['whitelist'] = Map<String, dynamic>.from(
            event['whitelist'] as Map,
          );
        }
        device = event['device'] as Data;
        if (!_receivedInitialEvent) {
          _receivedInitialEvent = true;
          _syncSeenOpScope();
          for (final outcome in opOutcomes) {
            _seenOpIds.add(outcome.id);
          }
        }
        _actionLabels = Map<String, String>.from(
          event['notifActionLabels'] as Map? ?? const {},
        );
        // An event may still belong to the previous device during a switch.
        final source = mock ? currentDeviceId : activeAddress;
        if (online && source != null) {
          final parts = device['parts'];
          final box = parts is List && parts.length > 2 ? parts[2] : null;
          final percent = box is Map ? _casePercent(box['percent']) : null;
          if (percent != null) _lastCasePercent[source.toLowerCase()] = percent;
        }
        if (phase == 'connected' && activeAddress != null) {
          if (device['verified'] == true &&
              device['ready'] != false &&
              device['controlsReady'] != false) {
            _knownCards[activeAddress!.toLowerCase()] = _cardsFor(device);
            _knownControlKeys[activeAddress!.toLowerCase()] = _controlKeys(
              device,
            );
          }
          final liveModel = device['model'] as String?;
          final liveProduct = device['product'] as String?;
          final liveColor = device['color'] as int?;
          _savedDevices = [
            for (final item in _savedDevices)
              if ((item['address'] as String?)?.toLowerCase() ==
                  activeAddress!.toLowerCase())
                {
                  ...item,
                  if (liveModel != null && liveModel.isNotEmpty)
                    'name': liveModel,
                  if (liveProduct != null && liveProduct.isNotEmpty)
                    'product': liveProduct,
                  'color': ?liveColor,
                }
              else
                item,
          ];
        }
        problem = null;
        if (_alive) {
          // Another pair may have come online during a failed handshake.
          if (_lobbyAutomatic != null && wasConnecting && !active) _syncLobby();
          notifyListeners();
          _maybeEnsureArtwork();
        }
      },
      onError: (Object e) {
        problem = tr('服务暂时不可用', 'Service unavailable');
        if (_alive) notifyListeners();
      },
    );
    // Android owns the single connection attempt on the first foreground entry.
    return request('status');
  }

  String? get appVersion => env['appVersion'] as String?;

  Future<bool> openGitHub(String url) async {
    try {
      return await endpoint.invokeMethod<bool>(
            'openGitHub',
            jsonEncode({'url': url}),
          ) ??
          false;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  Future<void> request(String op, [Data args = const {}]) async {
    final selectedAtDispatch = _selectedAddress;
    final featureUnlockRevisionAtDispatch = _featureUnlockRevision;
    try {
      final reply = await endpoint.invokeMethod<String>(
        op,
        jsonEncode({'id': session, ...args}),
      );
      // A device command only acknowledges dispatch. Its state arrives via events.
      if (reply == null) {
        if (_alive && op == 'refresh') _maybeEnsureArtwork(recheck: true);
        return;
      }
      if (_alive) {
        env = jsonDecode(reply) as Data;
        // Only status includes a display snapshot. Earbud commands must not
        // reset the system weight between launch and the next foreground entry.
        if (op == 'status') {
          if (env.remove('shortcut') case final String target) {
            _shortcut = target;
          }
          displaySettings = env['display'] as Data? ?? const {};
          if (env['appIcon'] case final String icon) _appIcon = icon;
        }
        if (op == 'artworkClear' ||
            op == 'artworkConfig' ||
            (op == 'artworkFetch' && args['force'] == true)) {
          modelRevision++;
        }
        final savedBoards = env['dashboards'];
        if (savedBoards is Map) {
          final parsed = <String, List<String>>{};
          for (final entry in savedBoards.entries) {
            if (entry.key is String && entry.value is List) {
              parsed[entry.key as String] = (entry.value as List)
                  .whereType<String>()
                  .toList();
            }
          }
          _dashboards = parsed;
        }
        final savedList = env['savedDevices'];
        if (savedList is List) {
          _savedDevices = savedList.whereType<Data>().toList();
        }
        // A status reply sent before a tap must not undo that selection.
        if (selectedAtDispatch == _selectedAddress &&
            _lobbyChoice == null &&
            env.containsKey('selectedDevice')) {
          _selectedAddress = env['selectedDevice'] as String?;
        }
        // The active address and connected phase must belong to the same event.
        if (!active && env.containsKey('activeAddress')) {
          activeAddress = env['activeAddress'] as String?;
        }
        if (env['autoConnect'] is bool) {
          _autoConnect = env['autoConnect'] as bool;
        }
        if (featureUnlockRevisionAtDispatch == _featureUnlockRevision &&
            env['featureUnlockAccepted'] is bool) {
          _featureUnlockAccepted = env['featureUnlockAccepted'] as bool;
        }
        _floatingBar = env['floatingBar'] != false;
        _filledIcons = env['filledIcons'] != false;
        _fontFamily = env['fontFamily'] as String? ?? '';
        _customColors = (env['customColors'] as List? ?? [])
            .whereType<int>()
            .toSet()
            .toList();
        final language = env['language'];
        if (language is String && languageChoices.contains(language)) {
          _language = language;
        }
        final mode = env['theme'];
        if (mode is String &&
            const ['system', 'light', 'dark'].contains(mode)) {
          _theme = mode;
        }
        final ui = env['uiStyle'];
        if (ui is String && const ['prism', 'miuix'].contains(ui)) {
          _uiStyle = ui;
        }
        final style = env['colorStyle'];
        if (style is String &&
            const ['vivid', 'tinted', 'soft', 'monochrome'].contains(style)) {
          _colorStyle = style;
        }
        final seed = env['seedColor'];
        if (seed is int) {
          _seedColor = (seed & 0x00FFFFFF) | 0xFF000000;
          if (!themePresets.any((p) => p.argb == _seedColor) &&
              !_customColors.contains(_seedColor)) {
            _customColors.add(_seedColor);
          }
        }
        final black = env['pureBlack'];
        if (black is bool) {
          _pureBlack = black;
        }
        final scaleEnabled = env['textScaleEnabled'];
        if (scaleEnabled is bool) {
          _textScaleEnabled = scaleEnabled;
        }
        final scale = env['textScale'];
        if (scale is num) {
          _textScale = scale.toDouble().clamp(0.85, 1.35);
        }
        final glass = env['liquidGlass'];
        if (glass is String &&
            const ['off', 'standard', 'ultra'].contains(glass)) {
          _liquidGlass = glass;
        }
        if (env['live'] is bool) _live = env['live'] as bool;
        if (env.containsKey('liveOptions')) {
          _liveOptions = LiveOptions.fromJson(env['liveOptions']);
        }
        if (env['notifTitleAnc'] is bool) {
          _notifTitleAnc = env['notifTitleAnc'] as bool;
        }
        if (env['notifBuds'] is bool) _notifBuds = env['notifBuds'] as bool;
        if (env['notifCase'] is bool) _notifCase = env['notifCase'] as bool;
        if (env['notifWear'] is bool) _notifWear = env['notifWear'] as bool;
        if (env['notifAnc'] is bool) _notifAnc = env['notifAnc'] as bool;
        if (env['notifCodec'] is bool) _notifCodec = env['notifCodec'] as bool;
        if (env['notifProgress'] is bool) {
          _notifProgress = env['notifProgress'] as bool;
        }
        final savedActions = env['notifActions'];
        if (savedActions is List) {
          _notifActions = _cleanNotifActions(savedActions);
        }
        if (env['low'] is bool) _lowAlert = env['low'] as bool;
        final threshold = env['lowThreshold'];
        if (threshold is int) _lowThreshold = threshold.clamp(10, 30);
        if (env['fallAlert'] is bool) _fallAlert = env['fallAlert'] as bool;
        if (env['postureAlert'] is bool) {
          _postureAlert = env['postureAlert'] as bool;
        }
        if (env['playing'] is bool) _playing = env['playing'] as bool;
        if (env['artwork'] is Map) _mergeArtwork(env['artwork']);
        problem = null;
      }
    } on PlatformException {
      problem = op.startsWith('artwork')
          ? tr(
              '图片操作失败，请检查图源地址或存储空间',
              'Check the image source or available storage',
            )
          : tr(
              '操作未完成，请检查附近设备权限和蓝牙状态',
              'Check Bluetooth and Nearby devices permission',
            );
    } on MissingPluginException {
      problem = tr('此环境尚未连接 Android 服务', 'Android service unavailable');
    }
    if (_alive) {
      notifyListeners();
      if (!op.startsWith('artwork')) {
        _maybeEnsureArtwork(recheck: op == 'status');
      }
    }
  }

  void _mergeArtwork(Object? raw) {
    if (raw is! Map) return;
    final next = <String, Data>{};
    for (final entry in raw.entries) {
      if (entry.key is String && entry.value is Map) {
        next[entry.key as String] = Map<String, dynamic>.from(
          entry.value as Map,
        );
      }
    }
    _artwork = next;
  }

  void _maybeEnsureArtwork({bool recheck = false}) {
    if (!artworkAuto) return;
    final p = displayProduct?.trim().toUpperCase();
    if (p == null || p.isEmpty) return;
    final c = displayColor;
    // Wait for 0x10b color response while the initial online read queue is still running.
    if (c == null && isCurrentDeviceOnline && device['verified'] != true) {
      return;
    }
    final key = c == null ? p : '${p}_$c';
    final requestId = '$session:$key';
    final existing = _artwork[key];
    if (!recheck && _lastArtworkRequest == requestId) return;
    _lastArtworkRequest = requestId;
    final st = existing?['status'];
    if ((st == 'ready' && existing?['needsUpgrade'] != true) ||
        st == 'loading' ||
        st == 'choose') {
      return;
    }
    request('artworkFetch', {'product': p, 'color': ?c, 'force': false});
  }

  Future<void> selectArtwork(
    String product,
    int? color,
    String imageUrl,
  ) async {
    final p = product.trim().toUpperCase();
    final url = imageUrl.trim();
    if (p.isEmpty || url.isEmpty) return;
    await request('artworkSelect', {
      'product': p,
      'color': ?color,
      'image': url,
    });
  }

  String? artworkMappingSnippet() {
    final p = displayProduct?.trim().toUpperCase();
    final c = displayColor;
    final art = currentArtwork;
    final selected = art?['selectedImage'] as String?;
    if (p == null ||
        p.isEmpty ||
        c == null ||
        selected == null ||
        selected.isEmpty) {
      return null;
    }
    final colorName = art?['colorName'] as String?;
    final colorHex = art?['colorHex'] as String?;
    final entry = <String, dynamic>{
      if (colorName != null && colorName.isNotEmpty) 'name': colorName,
      if (colorHex != null && colorHex.isNotEmpty) 'hex': colorHex,
      'image': selected,
    };
    return const JsonEncoder.withIndent('  ').convert({
      'product': p,
      'model': displayModel,
      'colorId': c,
      'color': entry,
    });
  }

  Future<void> retryArtwork() async {
    final product = displayProduct?.trim().toUpperCase();
    if (product == null ||
        product.isEmpty ||
        currentArtwork?['status'] == 'loading') {
      return;
    }
    await request('artworkFetch', {
      'product': product,
      'color': ?displayColor,
      'force': true,
    });
  }

  Future<void> configureArtwork({
    bool? auto,
    String? source,
    String? key,
  }) async {
    await request('artworkConfig', {
      'auto': ?auto,
      'source': ?source,
      'key': ?key,
    });
    if (!_alive || problem != null || !artworkAuto) return;
    if (source != null || key != null) {
      await retryArtwork();
    } else {
      _maybeEnsureArtwork(recheck: true);
    }
  }

  Data get whitelist => env['whitelist'] is Map
      ? Map<String, dynamic>.from(env['whitelist'] as Map)
      : const {};

  bool get whitelistAuto => whitelist['auto'] != false;

  Future<void> syncWhitelist() => request('whitelistSync');

  Future<void> resetWhitelist() => request('whitelistReset');

  Future<void> configureWhitelist({required bool auto}) =>
      request('whitelistConfig', {'auto': auto});

  void change(
    String key,
    int v, {
    List<int>? gains,
    String? name,
    int? expected,
  }) {
    if (!canEdit(key) || (expected != null && expected != session)) return;
    if (isGestureKey(key) && opOutcomes.isEmpty) {
      _pendingLegacyGesture = (session, _gestureResultId);
    }
    _reportedLegacyGesture = null;
    request('change', {'key': key, 'value': v, 'gains': ?gains, 'name': ?name});
  }

  void setFastPair(bool enabled) => request('fastPair', {'value': enabled});
  void settings(String target) => request('settings', {'target': target});

  Future<void> discover({List<String>? keys, bool auto = false}) async {
    if (!canDiscover || discovery.running || (keys != null && keys.isEmpty)) {
      return;
    }
    await request('discover', {if (auto) 'auto': true, 'keys': ?keys});
  }

  Future<void> selectFeature(String key, bool enabled) async {
    if (!canDiscover || discovery.running) return;
    await request('featureSelection', {'key': key, 'enabled': enabled});
  }

  Future<void> selectFeatures(List<String> keys, bool enabled) async {
    if (!canDiscover || discovery.running || keys.isEmpty) return;
    if (keys.length == 1) {
      await request('featureSelection', {
        'key': keys.first,
        'enabled': enabled,
      });
      return;
    }
    await request('featureSelection', {'keys': keys, 'enabled': enabled});
  }

  Future<void> queryVendor({required bool oppo}) async {
    if (!editable) return;
    await request('vendorProbe', {'oppo': oppo});
  }

  Future<void> queryPosture({required bool history}) async {
    if (!editable) return;
    await request('postureProbe', {'history': history});
  }

  Future<void> syncPosture({int since = 0}) async {
    if (!editable) return;
    await request('syncPosture', {'since': since});
  }

  GoldenState? get goldenState =>
      isCurrentDeviceOnline ? GoldenState.fromJson(device['golden']) : null;

  bool get hasGolden => goldenState?.canTest == true;

  List<List<int>>? get hearingGains {
    if (!isCurrentDeviceOnline) return null;
    final raw = device['hearing'];
    if (raw is! List || raw.length != 2) return null;
    final out = <List<int>>[];
    for (final side in raw) {
      if (side is! List || side.length != 6) return null;
      out.add([for (final v in side) (v as num).toInt()]);
    }
    return out;
  }

  bool get leftBudWorn {
    final parts = device['parts'];
    if (parts is! List || parts.isEmpty || parts[0] is! Map) return false;
    final wear = (parts[0]['wear'] as num?)?.toInt();
    return wear != null && (wear & 2) != 0;
  }

  bool get rightBudWorn {
    final parts = device['parts'];
    if (parts is! List || parts.length < 2 || parts[1] is! Map) return false;
    final wear = (parts[1]['wear'] as num?)?.toInt();
    return wear != null && (wear & 2) != 0;
  }

  bool get bothBudsWorn => leftBudWorn && rightBudWorn;

  String get _goldenDeviceKey {
    final id = currentDeviceId.trim().toUpperCase();
    return id.isEmpty ? 'PREVIEW' : id;
  }

  final Map<String, List<GoldenProfile>> _goldenFallbackStore = {};

  Future<void> goldenScan({required bool start, int scanId = 0}) async {
    if (!isCurrentDeviceOnline) return;
    await request('goldenScan', {'start': start, 'scanId': scanId});
  }

  Future<void> goldenTest({required bool start}) async {
    if (!isCurrentDeviceOnline) return;
    await request('goldenTest', {'start': start});
  }

  Future<void> goldenTone({
    required int side,
    required int band,
    required int gain,
  }) async {
    if (!isCurrentDeviceOnline) return;
    await request('goldenTone', {'side': side, 'band': band, 'gain': gain});
  }

  Future<void> goldenStopTone() async {
    if (!isCurrentDeviceOnline) return;
    await request('goldenStopTone');
  }

  Future<void> goldenApply({
    required int profileId,
    required String name,
    required List<List<int>> gains,
    String earScan = '',
  }) async {
    if (!isCurrentDeviceOnline) return;
    await request('goldenApply', {
      'profileId': profileId,
      'name': name,
      'gains': gains,
      'earScan': earScan,
    });
  }

  Future<void> goldenClear() async {
    if (!isCurrentDeviceOnline) return;
    await request('goldenClear');
  }

  Future<List<GoldenProfile>> loadGoldenProfiles() async {
    final key = _goldenDeviceKey;
    try {
      final reply = await endpoint.invokeMethod<String>(
        'goldenProfiles',
        jsonEncode({'deviceKey': key}),
      );
      if (reply != null) {
        final list = GoldenProfile.decodeList(reply);
        _goldenFallbackStore[key] = list;
        return list;
      }
    } on PlatformException {
      // Fallback to in-memory store for preview/tests.
    } on MissingPluginException {
      // Fallback to in-memory store for preview/tests.
    }
    return List.of(_goldenFallbackStore[key] ?? const []);
  }

  Future<List<GoldenProfile>> saveGoldenProfile(GoldenProfile profile) async {
    final key = _goldenDeviceKey;
    try {
      final reply = await endpoint.invokeMethod<String>(
        'goldenProfileSave',
        jsonEncode({
          'deviceKey': key,
          'profileId': profile.id,
          'name': profile.name,
          'createdAt': profile.createdAt,
          'gains': profile.gains,
          'earScan': profile.earScan,
        }),
      );
      if (reply != null) {
        final list = GoldenProfile.decodeList(reply);
        _goldenFallbackStore[key] = list;
        return list;
      }
    } on PlatformException {
      // Fallback below.
    } on MissingPluginException {
      // Fallback below.
    }
    final next = [
      profile,
      for (final p in _goldenFallbackStore[key] ?? const <GoldenProfile>[])
        if (p.id != profile.id) p,
    ];
    _goldenFallbackStore[key] = next;
    return List.of(next);
  }

  Future<List<GoldenProfile>> renameGoldenProfile(
    int profileId,
    String name,
  ) async {
    final key = _goldenDeviceKey;
    final clean = sanitizeGoldenProfileName(name);
    try {
      final reply = await endpoint.invokeMethod<String>(
        'goldenProfileRename',
        jsonEncode({'deviceKey': key, 'profileId': profileId, 'name': clean}),
      );
      if (reply != null) {
        final list = GoldenProfile.decodeList(reply);
        _goldenFallbackStore[key] = list;
        return list;
      }
    } on PlatformException {
      // Fallback below.
    } on MissingPluginException {
      // Fallback below.
    }
    final next = [
      for (final p in _goldenFallbackStore[key] ?? const <GoldenProfile>[])
        p.id == profileId ? p.copyWith(name: clean) : p,
    ];
    _goldenFallbackStore[key] = next;
    return List.of(next);
  }

  Future<List<GoldenProfile>> deleteGoldenProfile(int profileId) async {
    final key = _goldenDeviceKey;
    try {
      final reply = await endpoint.invokeMethod<String>(
        'goldenProfileDelete',
        jsonEncode({'deviceKey': key, 'profileId': profileId}),
      );
      if (reply != null) {
        final list = GoldenProfile.decodeList(reply);
        _goldenFallbackStore[key] = list;
        return list;
      }
    } on PlatformException {
      // Fallback below.
    } on MissingPluginException {
      // Fallback below.
    }
    final next = [
      for (final p in _goldenFallbackStore[key] ?? const <GoldenProfile>[])
        if (p.id != profileId) p,
    ];
    _goldenFallbackStore[key] = next;
    return List.of(next);
  }

  void stopTask(String key) {
    // The driver serializes cancellation behind an in-flight start.
    if (!isCurrentDeviceOnline || device['verified'] != true) return;
    request('change', {'key': key, 'value': 0});
  }

  Future<void> refreshSdp() async {
    if (!isCurrentDeviceOnline || mock) return;
    await request('refreshSdp');
  }

  Future<void> clearProtocolLog() async {
    if (!isCurrentDeviceOnline) return;
    await request('clearLog');
  }

  Future<bool> exportDiscovery(String content) async =>
      await endpoint.invokeMethod<bool>(
        'exportDiscovery',
        jsonEncode({'content': content}),
      ) ??
      false;

  void addDevice(String address, String name) {
    final normalized = address.trim();
    if (normalized.isEmpty) return;
    final cleanName = name.trim().isEmpty
        ? tr('我的耳机', 'My earbuds')
        : name.trim();
    final exists = _savedDevices.any(
      (item) =>
          (item['address'] as String?)?.toLowerCase() ==
          normalized.toLowerCase(),
    );
    if (!exists) {
      _savedDevices = [
        ..._savedDevices,
        {'address': normalized, 'name': cleanName, 'companion': false},
      ];
    }
    _select(normalized);
    request('addDevice', {'address': normalized, 'name': cleanName});
  }

  void _select(String address) {
    if (_lobbyAutomatic != null) _lobbyChoice = address;
    _selectedAddress = address;
    problem = null;
    if (!active) phase = 'idle';
    if (mock) {
      phase = 'idle';
      session = 0;
      device = {};
    }
    if (_alive) notifyListeners();
  }

  Future<void> selectDevice(String address) {
    _select(address);
    return request('selectDevice', {'address': address});
  }

  bool get isRefreshing =>
      isCurrentDeviceOnline && device['refreshing'] == true;
  VoidCallback? _cancelRefreshWait;

  Future<void> _waitForRefresh(int startSession) {
    _cancelRefreshWait?.call();
    final done = Completer<void>();
    var sawRefreshing = isRefreshing;
    Timer? startGrace;
    Timer? maxWait;

    late void Function() check;
    void finish() {
      if (done.isCompleted) return;
      removeListener(check);
      startGrace?.cancel();
      maxWait?.cancel();
      if (identical(_cancelRefreshWait, finish)) _cancelRefreshWait = null;
      done.complete();
    }

    check = () {
      if (!_alive || !isCurrentDeviceOnline || session != startSession) {
        finish();
        return;
      }
      if (isRefreshing) {
        sawRefreshing = true;
        startGrace?.cancel();
      } else if (sawRefreshing) {
        finish();
      }
    };

    _cancelRefreshWait = finish;
    addListener(check);
    if (!sawRefreshing) {
      startGrace = Timer(const Duration(milliseconds: 250), () {
        if (!sawRefreshing) finish();
      });
    }
    maxWait = Timer(const Duration(seconds: 4), finish);
    return done.future;
  }

  Future<void> refreshCurrentDevice() async {
    if (!isCurrentDeviceOnline) {
      final address = selectedAddress;
      await (address == null ? request('status') : selectDevice(address));
      return;
    }
    final startSession = session;
    await request('refresh');
    if (!_alive || mock || _events == null || session != startSession) return;
    await _waitForRefresh(startSession);
  }

  void removeDevice(String address) {
    _savedDevices = [
      for (final item in _savedDevices)
        if ((item['address'] as String?)?.toLowerCase() !=
            address.toLowerCase())
          item,
    ];
    if (_lobbyChoice?.toLowerCase() == address.toLowerCase()) {
      _lobbyChoice = null;
    }
    _dashboards.remove(address);
    _knownCards.remove(address.toLowerCase());
    _knownControlKeys.remove(address.toLowerCase());
    _lastCasePercent.remove(address.toLowerCase());
    if (_postureHistoryKey?.$1?.toLowerCase() == address.toLowerCase()) {
      invalidatePostureHistory();
    }
    if (_listeningHistoryKey?.$1?.toLowerCase() == address.toLowerCase()) {
      invalidateListeningHistory();
    }
    if (_selectedAddress?.toLowerCase() == address.toLowerCase()) {
      _selectedAddress = _savedDevices.isNotEmpty
          ? _savedDevices.first['address'] as String?
          : null;
    }
    if (activeAddress?.toLowerCase() == address.toLowerCase()) {
      activeAddress = null;
      phase = 'idle';
      session = 0;
      device = {};
    }
    if (_alive) notifyListeners();
    request('removeDevice', {'address': address});
  }

  void associateCompanion(String address) {
    request('companionAssociate', {'address': address});
  }

  void setAutoConnect(bool enabled) {
    _autoConnect = enabled;
    if (_alive) notifyListeners();
    request('companionSync', {'autoConnect': enabled});
  }

  void saveDashboard(List<String> cards) {
    final next = <String>[];
    for (final id in cards) {
      if (!next.contains(id)) next.add(id);
    }
    final targetId = currentDeviceId;
    _dashboards = {..._dashboards, targetId: next};
    if (_alive) notifyListeners();
    request('dashboard', {'deviceId': targetId, 'cards': next});
  }

  void resetDashboard() => saveDashboard(
    hasDashboardCapabilities
        ? buildDefaultDashboard(supportedDashboardCards)
        : defaultDashboardFor(displayProduct),
  );

  void setLanguage(String value) {
    if (!languageChoices.contains(value) || value == _language) return;
    _language = value;
    if (_alive) notifyListeners();
    request('language', {'value': value});
  }

  // Load native launcher artwork only when the appearance settings are shown.
  Future<List<AppIconVariant>> appIcons({bool reload = false}) {
    if (reload) _appIcons = null;
    return _appIcons ??= _loadAppIcons();
  }

  Future<List<AppIconVariant>> _loadAppIcons() async {
    try {
      final items = await endpoint.invokeListMethod<Map<Object?, Object?>>(
        'appIcons',
      );
      return items?.map(AppIconVariant.fromMap).toList() ?? const [];
    } on PlatformException {
      return const [];
    } on MissingPluginException {
      return const [];
    }
  }

  Future<bool> setAppIcon(String id) async {
    if (id == _appIcon) return true;
    try {
      final applied = await endpoint.invokeMethod<bool>(
        'setAppIcon',
        jsonEncode({'icon': id}),
      );
      if (applied != true) return false;
      _appIcon = id;
      if (_alive) notifyListeners();
      return true;
    } on PlatformException {
      return false;
    } on MissingPluginException {
      return false;
    }
  }

  void setTheme(String mode) {
    if (!const ['system', 'light', 'dark'].contains(mode)) return;
    _theme = mode;
    if (_alive) notifyListeners();
    request('theme', {'value': mode});
  }

  void setColorStyle(String style) {
    if (!const ['vivid', 'tinted', 'soft', 'monochrome'].contains(style)) {
      return;
    }
    _colorStyle = style;
    if (_alive) notifyListeners();
    request('theme', {'style': style});
  }

  void setAppearance({
    bool? floatingBar,
    bool? filledIcons,
    String? fontFamily,
  }) {
    _floatingBar = floatingBar ?? _floatingBar;
    _filledIcons = filledIcons ?? _filledIcons;
    _fontFamily = fontFamily ?? _fontFamily;
    if (_alive) notifyListeners();
    request('theme', {
      'floatingBar': _floatingBar,
      'filledIcons': _filledIcons,
      'fontFamily': _fontFamily,
    });
  }

  void changeSwatch(int? previous, int? color) {
    final colors = {..._customColors}..remove(previous);
    if (color != null) colors.add(color);
    _customColors = colors.toList();
    if (color != null || previous == _seedColor) {
      _seedColor = color ?? defaultSeedColor;
      if (color != null) env = {...env, 'dynamic': false};
    }
    if (_alive) notifyListeners();
    request('theme', {
      'customColors': _customColors,
      'seed': _seedColor,
      if (color != null) 'dynamic': false,
    });
  }

  void setSeedColor(int argb) {
    final normalized = (argb & 0x00FFFFFF) | 0xFF000000;
    _seedColor = normalized;
    env = {...env, 'dynamic': false};
    if (_alive) notifyListeners();
    request('theme', {
      'seed': normalized,
      'dynamic': false,
      'customColors': _customColors,
    });
  }

  void setDynamicColor(bool enabled) {
    env = {...env, 'dynamic': enabled};
    if (_alive) notifyListeners();
    request('theme', {'dynamic': enabled});
  }

  void setPureBlack(bool enabled) {
    _pureBlack = enabled;
    if (_alive) notifyListeners();
    request('theme', {'pureBlack': enabled});
  }

  void setMistStyle(int style) {
    if (style < 0 || style > 2 || style == mistStyle) return;
    env = {...env, 'mistStyle': style};
    if (_alive) notifyListeners();
    request('playbackEffect', {'mistStyle': style});
  }

  Future<bool> setPlaybackEffect(PlaybackEffect mode) async {
    if (mode == playbackEffect) return true;
    if (mode == PlaybackEffect.music) {
      try {
        final granted = await endpoint.invokeMethod<bool>('requestMusicAccess');
        if (!_alive || granted != true) return false;
      } on PlatformException {
        return false;
      } on MissingPluginException {
        return false;
      }
    }
    final options = {
      'playbackEffects': mode != PlaybackEffect.off,
      'musicReactive': mode == PlaybackEffect.music,
    };
    env = {...env, ...options};
    if (_alive) notifyListeners();
    await request('playbackEffect', options);
    return true;
  }

  void setTextScale({bool? enabled, double? scale}) {
    final payload = <String, dynamic>{};
    if (enabled != null) {
      _textScaleEnabled = enabled;
      payload['textScaleEnabled'] = enabled;
    }
    if (scale != null) {
      final clamped = scale.clamp(0.85, 1.35);
      _textScale = clamped;
      payload['textScale'] = clamped;
    }
    if (payload.isEmpty) return;
    if (_alive) notifyListeners();
    request('theme', payload);
  }

  void setLiquidGlass(String mode) {
    if (!const ['off', 'standard', 'ultra'].contains(mode)) return;
    _liquidGlass = mode;
    if (_alive) notifyListeners();
    request('theme', {'liquidGlass': mode});
  }

  void setUiStyle(String style) {
    if (!const ['prism', 'miuix'].contains(style) || _uiStyle == style) return;
    _uiStyle = style;
    if (_alive) notifyListeners();
    request('theme', {'uiStyle': style});
  }

  void updateNotification({
    bool? live,
    LiveOptions? liveOptions,
    bool? titleAnc,
    bool? buds,
    bool? caseBattery,
    bool? wear,
    bool? anc,
    bool? codec,
    bool? progress,
    List<String>? actions,
    bool? low,
    int? lowThreshold,
    bool? fallAlert,
    bool? postureAlert,
  }) {
    final payload = <String, dynamic>{};
    if (live != null) {
      _live = live;
      env = {...env, 'live': live};
      payload['live'] = live;
    }
    if (liveOptions != null) {
      _liveOptions = liveOptions;
      payload['liveOptions'] = liveOptions.toJson();
    }
    if (titleAnc != null) {
      _notifTitleAnc = titleAnc;
      payload['notifTitleAnc'] = titleAnc;
    }
    if (buds != null) {
      _notifBuds = buds;
      payload['notifBuds'] = buds;
    }
    if (caseBattery != null) {
      _notifCase = caseBattery;
      payload['notifCase'] = caseBattery;
    }
    if (wear != null) {
      _notifWear = wear;
      payload['notifWear'] = wear;
    }
    if (anc != null) {
      _notifAnc = anc;
      payload['notifAnc'] = anc;
    }
    if (codec != null) {
      _notifCodec = codec;
      payload['notifCodec'] = codec;
    }
    if (progress != null) {
      _notifProgress = progress;
      payload['notifProgress'] = progress;
    }
    if (actions != null) {
      final clean = _cleanNotifActions(actions);
      _notifActions = clean;
      payload['notifActions'] = clean;
    }
    if (low != null) {
      _lowAlert = low;
      env = {...env, 'low': low};
      payload['low'] = low;
    }
    if (lowThreshold != null) {
      final clamped = lowThreshold.clamp(10, 30);
      _lowThreshold = clamped;
      payload['lowThreshold'] = clamped;
    }
    if (fallAlert != null) {
      _fallAlert = fallAlert;
      payload['fallAlert'] = fallAlert;
    }
    if (postureAlert != null) {
      _postureAlert = postureAlert;
      payload['postureAlert'] = postureAlert;
    }
    if (payload.isEmpty) return;
    if (_alive) notifyListeners();
    request('notification', payload);
  }

  bool toggleNotifAction(String id) {
    final next = List<String>.of(_notifActions);
    if (next.contains(id)) {
      next.remove(id);
      updateNotification(actions: next);
      return true;
    }
    if (!notifActionIds.contains(id)) return false;
    next.add(id);
    updateNotification(actions: next);
    return true;
  }

  void moveNotifAction(String id, int delta) {
    final next = List<String>.of(_notifActions);
    final idx = next.indexOf(id);
    final target = idx + delta;
    if (idx < 0 || target < 0 || target >= next.length) return;
    final item = next.removeAt(idx);
    next.insert(target, item);
    updateNotification(actions: next);
  }

  void resetLiveNotification() {
    updateNotification(live: false, liveOptions: const LiveOptions());
  }

  void resetNotifications() {
    updateNotification(
      titleAnc: true,
      buds: true,
      caseBattery: true,
      wear: false,
      anc: false,
      codec: false,
      progress: false,
      low: true,
      lowThreshold: 15,
      fallAlert: true,
      postureAlert: true,
    );
  }

  void resetTheme() {
    _floatingBar = _filledIcons = true;
    _fontFamily = '';
    _theme = 'system';
    _uiStyle = 'prism';
    _colorStyle = 'vivid';
    _seedColor = defaultSeedColor;
    _pureBlack = false;
    _textScaleEnabled = false;
    _textScale = 1.0;
    _liquidGlass = 'ultra';
    env = {...env, 'dynamic': false};
    if (_alive) notifyListeners();
    request('theme', {
      'floatingBar': true,
      'filledIcons': true,
      'fontFamily': '',
      'customColors': _customColors,
      'value': 'system',
      'uiStyle': 'prism',
      'style': 'vivid',
      'seed': defaultSeedColor,
      'pureBlack': false,
      'dynamic': false,
      'textScaleEnabled': false,
      'textScale': 1.0,
      'liquidGlass': 'ultra',
    });
  }

  @visibleForTesting
  void setSystemPlaying(bool playing) {
    if (_playing == playing) return;
    _playing = playing;
    if (_alive) notifyListeners();
  }

  @visibleForTesting
  void setArtworkEntries(Map<String, Data> entries) {
    _artwork = {
      for (final e in entries.entries)
        e.key: Map<String, dynamic>.from(e.value),
    };
    if (_alive) notifyListeners();
  }

  @override
  void dispose() {
    _alive = false;
    _cancelRefreshWait?.call();
    _events?.cancel();
    super.dispose();
  }
}
