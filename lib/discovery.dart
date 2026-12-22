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
  ProbeItem.fromJson(Map<String, dynamic> data)
    : key = data['key'] as String,
      bit = data['bit'] as int,
      cmd = data['cmd'] as int,
      code = data['code'] as int?,
      elapsedMs = data['elapsedMs'] as int? ?? 0,
      status =
          ProbeStatus.values
              .where((s) => s.name == data['status'])
              .firstOrNull ??
          ProbeStatus.unknown,
      request = _bytes(data['request'], 2),
      response =
          data['status'] == 'ok' &&
              const {0x10d, 0x10c, 0x12a}.contains(data['cmd'])
          ? _bytes(data['response'], 3)
          : '';

  final String key;
  final int bit, cmd, elapsedMs;
  final int? code;
  final ProbeStatus status;
  final String request, response;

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
    if (status.measured) 'elapsedMs': elapsedMs,
    'code': ?code,
    if (request.isNotEmpty) 'request': request,
    if (response.isNotEmpty) 'response': response,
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

  // Never serialize the session, settings, user alias or peer list.
  String export({
    required String model,
    required String product,
    required String firmware,
    required bool demo,
    required Set<int> capabilities,
    required String Function(String) label,
  }) => const JsonEncoder.withIndent('  ').convert({
    'version': 1,
    'demo': demo,
    'model': model,
    'product': product,
    'firmware': firmware,
    'scannedAt': scannedAt,
    'capabilities': capabilities.toList()..sort(),
    'items': [
      for (final item in items) {...item.toJson(), 'name': label(item.key)},
    ],
  });
}
