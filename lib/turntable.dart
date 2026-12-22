import 'dart:typed_data';

import 'i18n.dart';

/// Index a HeyMelody model without expanding every frame into an RGBA bitmap.
/// These turntables contain independent WebP rectangles with canvas offsets.
class Turntable {
  Turntable._(this._header, this._frames, this.duration);

  final Uint8List _header;
  final List<Uint8List> _frames;
  final Duration duration;
  int get length => _frames.length;

  factory Turntable.parse(Uint8List bytes) {
    final invalid = FormatException(tr('无效的 360° 资源', 'Invalid 360° model'));
    final data = ByteData.sublistView(bytes);
    int u32(int i) => data.getUint32(i, Endian.little);
    int u24(int i) => data.getUint16(i, Endian.little) | bytes[i + 2] << 16;
    String tag(int i) => String.fromCharCodes(bytes, i, i + 4);

    if (bytes.length < 44 ||
        bytes.length > 24 * 1024 * 1024 ||
        tag(0) != 'RIFF' ||
        u32(4) + 8 != bytes.length ||
        tag(8) != 'WEBP' ||
        tag(12) != 'VP8X' ||
        u32(16) != 10 ||
        bytes[20] & 2 == 0) {
      throw invalid;
    }
    final width = u24(24) + 1;
    final height = u24(27) + 1;
    if (width > 2048 || height > 2048) throw invalid;

    final frames = <Uint8List>[];
    var ms = 0;
    var animated = false;
    var start = 30;
    while (start < bytes.length) {
      if (start + 8 > bytes.length) throw invalid;
      final size = u32(start + 4);
      final body = start + 8;
      final end = body + size + (size & 1);
      if (end > bytes.length) throw invalid;
      switch (tag(start)) {
        case 'ANIM':
          if (size != 6 || animated) throw invalid;
          animated = true;
        case 'ANMF':
          if (!animated || frames.length >= 720 || size < 24) throw invalid;
          final right = 2 * u24(body) + u24(body + 6) + 1;
          final bottom = 2 * u24(body + 3) + u24(body + 9) + 1;
          // A blended delta needs its predecessor and cannot be sought directly.
          if (right > width || bottom > height || bytes[body + 15] & 2 == 0) {
            throw invalid;
          }
          frames.add(Uint8List.sublistView(bytes, start, end));
          ms += u24(body + 12).clamp(16, 100);
      }
      start = end;
    }
    if (frames.length < 2) throw invalid;
    // Preserve the canvas and ANMF offsets. A single-frame animation lets the
    // platform codec place the rectangle at its original position.
    final header = Uint8List(44)..setRange(0, 30, bytes);
    header[20] &= 0x12;
    header.setRange(30, 34, 'ANIM'.codeUnits);
    header[34] = 6;
    return Turntable._(header, frames, Duration(milliseconds: ms));
  }

  Uint8List frame(int index) {
    final chunk = _frames[index % length];
    final bytes = Uint8List(_header.length + chunk.length)
      ..setRange(0, _header.length, _header)
      ..setRange(_header.length, _header.length + chunk.length, chunk);
    ByteData.sublistView(bytes).setUint32(4, bytes.length - 8, Endian.little);
    return bytes;
  }
}
