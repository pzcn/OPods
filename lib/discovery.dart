import 'dart:convert';

enum ProbeStatus {
  ok,
  condition,
  unknown,
  timeout,
  unsupported,
  experimental,
  pending,
  reading;

  bool get measured =>
      this != experimental && this != pending && this != reading;
  bool get selectable => this == ok || this == experimental;
}

class ProbeItem {
  static const _shortResponseCmds = {0x10d, 0x10c, 0x11a, 0x124, 0x12a};
  static const _researchResponseCmds = {
    0x102,
    0x119,
    0x11e,
    0x126,
    0x129,
    0x12b,
    0x12c,
    0x12e,
    0x131,
    0x133,
    0x134,
    0x135,
    0x136,
  };

  ProbeItem.fromJson(Map<String, dynamic> data)
    : key = data['key'] as String,
      bit = data['bit'] as int,
      cmd = data['cmd'] as int,
      code = data['code'] as int?,
      elapsedMs = data['elapsedMs'] as int? ?? 0,
      readOnly = data['readOnly'] == true,
      status =
          ProbeStatus.values
              .where((s) => s.name == data['status'])
              .firstOrNull ??
          ProbeStatus.unknown,
      request = _bytes(data['request'], 8),
      response = data['status'] == 'ok'
          ? _shortResponseCmds.contains(data['cmd'])
                ? _bytes(data['response'], 3)
                : _researchResponseCmds.contains(data['cmd'])
                ? _bytes(data['response'], 64)
                : ''
          : '';

  final String key;
  final int bit, cmd, elapsedMs;
  final int? code;
  final bool readOnly;
  final ProbeStatus status;
  final String request, response;
  bool get selectable => !readOnly && status.selectable;

  // Only short, validated command parameters are eligible for export.
  static String _bytes(Object? raw, int max) =>
      raw is String &&
          raw.length <= max * 3 - 1 &&
          RegExp(r'^[0-9A-F]{2}( [0-9A-F]{2})*$').hasMatch(raw)
      ? raw
      : '';

  Map<String, dynamic> toJson() => {
    'key': key,
    'bit': bit,
    'status': status.name,
    if (cmd != 0) 'cmd': cmd,
    if (readOnly) 'readOnly': true,
    if (status.measured) 'elapsedMs': elapsedMs,
    'code': ?code,
    if (request.isNotEmpty) 'request': request,
    if (response.isNotEmpty) 'response': response,
  };
}

class ProtocolLogEntry {
  ProtocolLogEntry.fromJson(Map<String, dynamic> data)
    : atMs = data['atMs'] as int? ?? 0,
      cmd = data['cmd'] as int? ?? 0,
      event = data['event'] as int?,
      request = ProbeItem._bytes(data['request'], 8),
      data = ProbeItem._bytes(data['data'], 64);

  final int atMs;
  final int cmd;
  final int? event;
  final String request;
  final String data;

  String get cmdHex =>
      '0x${cmd.toRadixString(16).toUpperCase().padLeft(4, '0')}';

  String? get eventHex => event == null
      ? null
      : '0x${event!.toRadixString(16).toUpperCase().padLeft(2, '0')}';

  Map<String, dynamic> toJson() => {
    'atMs': atMs,
    'cmd': cmdHex,
    if (eventHex != null) 'event': eventHex,
    if (request.isNotEmpty) 'request': request,
    if (data.isNotEmpty) 'data': data,
  };
}

class Discovery {
  Discovery.fromJson(Map<String, dynamic>? data)
    : running = data?['running'] == true,
      scannedAt = data?['scannedAt'] as int? ?? 0,
      current = data?['current'] as String? ?? '',
      enabled = (data?['enabled'] as List? ?? const [])
          .whereType<String>()
          .toSet(),
      items = (data?['items'] as List? ?? const [])
          .whereType<Map<String, dynamic>>()
          .map(ProbeItem.fromJson)
          .toList();

  final bool running;
  final int scannedAt;
  final String current;
  final Set<String> enabled;
  final List<ProbeItem> items;
  bool get complete => !running && scannedAt > 0;
  int get total =>
      items.where((i) => i.status != ProbeStatus.experimental).length;
  int get done => items.where((i) => i.status.measured).length;
  int get responded => done - count(ProbeStatus.timeout);
  int count(ProbeStatus status) =>
      items.where((i) => i.status == status).length;
  List<String> get timedOut => [
    for (final i in items)
      if (i.status == ProbeStatus.timeout) i.key,
  ];

  static final _uuidPattern = RegExp(
    r'^[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}$',
  );

  static List<String> cleanUuids(Object? raw) {
    if (raw is! List) return const [];
    final out = <String>[];
    for (final item in raw) {
      if (item is! String) continue;
      final normalized = item.trim().toUpperCase();
      if (_uuidPattern.hasMatch(normalized) && !out.contains(normalized)) {
        out.add(normalized);
      }
    }
    return out;
  }

  // Never serialize the session, settings, user alias or peer list.
  String export({
    required String model,
    required String product,
    required String firmware,
    required bool demo,
    required Set<int> capabilities,
    required String Function(String) label,
    List<int> supportedEvents = const [],
    List<List<int>> rawGestures = const [],
    List<ProtocolLogEntry> protocolLog = const [],
    List<String> sdpUuids = const [],
  }) {
    final cleanSdp = cleanUuids(sdpUuids);
    return const JsonEncoder.withIndent('  ').convert({
      'version': 1,
      'demo': demo,
      'model': model,
      'product': product,
      'firmware': firmware,
      'scannedAt': scannedAt,
      'capabilities': capabilities.toList()..sort(),
      if (supportedEvents.isNotEmpty) 'supportedEvents': supportedEvents,
      if (cleanSdp.isNotEmpty) 'sdpUuids': cleanSdp,
      if (rawGestures.isNotEmpty) 'gestures': rawGestures,
      if (protocolLog.isNotEmpty)
        'protocolLog': [for (final entry in protocolLog) entry.toJson()],
      'items': [
        for (final item in items) {...item.toJson(), 'name': label(item.key)},
      ],
    });
  }
}
