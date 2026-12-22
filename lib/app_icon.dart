import 'dart:typed_data';

import 'i18n.dart';

/// Android supplies the previews and names from its launcher icon catalog.
class AppIconVariant {
  AppIconVariant.fromMap(Map<Object?, Object?> data)
    : id = data['id'] as String,
      group = data['group'] as String,
      _zh = data['zh'] as String,
      _en = data['en'] as String,
      preview = data['preview'] as Uint8List;

  final String id, group, _zh, _en;
  final Uint8List preview;
  String get name => tr(_zh, _en);
}
