/// Preferences for the status bar chip. The master notification switch and
/// the ordinary notification's settings are independent of these choices.
class LiveOptions {
  const LiveOptions() : this._();

  const LiveOptions._({
    this.pin = 'off',
    this.content = 'battery',
    this.duration = 5,
    this.step = 10,
    this.gap = 20,
    this._flags = const {},
  });

  final String pin;
  final String content;
  final int duration;
  final int step;
  final int gap;
  final Map<String, bool> _flags;

  static const _defaults = <String, bool>{
    'screenOnly': true,
    'hideInApp': true,
    'low': true,
    'caseLow': true,
    'chargeStart': true,
    'chargeFull': true,
    'connect': true,
    'caseBattery': true,
    'wear': false,
    'dock': true,
    'disconnect': true,
    'reconnect': true,
    'anc': true,
    'strength': true,
    'game': true,
    'spatial': true,
    'wind': true,
    'eq': true,
    'codec': false,
    'peers': false,
    'drop': true,
    'findBuds': true,
    'findPhone': true,
  };

  bool enabled(String key) => _flags[key] ?? _defaults[key] ?? false;

  LiveOptions toggle(String key, bool value) =>
      _defaults.containsKey(key) ? _merge({key: value}) : this;

  LiveOptions copyWith({
    String? pin,
    String? content,
    int? duration,
    int? step,
    int? gap,
  }) => _merge({
    'pin': pin,
    'content': content,
    'duration': duration,
    'step': step,
    'gap': gap,
  });

  factory LiveOptions.fromJson(Object? raw) =>
      raw is Map ? const LiveOptions()._merge(raw) : const LiveOptions();

  LiveOptions _merge(Map<dynamic, dynamic> changes) {
    T choice<T>(String key, List<T> allowed, T fallback) {
      final value = changes[key];
      return value is T && allowed.contains(value) ? value : fallback;
    }

    return LiveOptions._(
      pin: choice('pin', const ['off', 'worn', 'connected'], pin),
      content: choice('content', const ['battery', 'anc', 'icon'], content),
      duration: choice('duration', const [3, 5, 10], duration),
      step: choice('step', const [0, 1, 5, 10, 20], step),
      gap: choice('gap', const [0, 10, 20, 30], gap),
      flags: {
        ..._flags,
        for (final key in _defaults.keys)
          if (changes[key] case final bool value) key: value,
      },
    );
  }

  Map<String, Object> toJson() => {
    'pin': pin,
    'content': content,
    'duration': duration,
    'step': step,
    'gap': gap,
    ..._defaults,
    ..._flags,
  };
}
