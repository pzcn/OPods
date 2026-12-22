import 'dart:async';
import 'dart:convert';
import 'dart:io';
import 'dart:typed_data';
import 'dart:ui' as ui;

import 'package:flutter/services.dart';
import 'package:flutter_test/flutter_test.dart';
import 'package:material_ui/material_ui.dart';
import 'package:opods/device.dart';
import 'package:opods/turntable.dart';
import 'package:opods/ui/model_preview.dart';
import 'package:opods/ui/turntable_view.dart';

// A tiny 3x1 canvas. Place an opaque white pixel at opposite ends in each frame.
Uint8List _sample() {
  final pixel = base64Decode(
    'UklGRh4AAABXRUJQVlA4TBEAAAAvAAAAAAfQ//73v/+BiOh/AAA=',
  );
  final bytes = Uint8List.fromList([
    ...'RIFF'.codeUnits,
    ...List.filled(4, 0),
    ...'WEBPVP8X'.codeUnits,
    10,
    ...List.filled(3, 0),
    18,
    ...List.filled(3, 0),
    2,
    ...List.filled(5, 0),
    ...'ANIM'.codeUnits,
    6,
    ...List.filled(9, 0),
    for (final x in [0, 1]) ...[
      ...'ANMF'.codeUnits,
      pixel.length + 4,
      ...List.filled(3, 0),
      x,
      ...List.filled(11, 0),
      33,
      0,
      0,
      2,
      ...pixel.skip(12),
    ],
  ]);
  ByteData.sublistView(bytes).setUint32(4, bytes.length - 8, Endian.little);
  return bytes;
}

void main() {
  test(
    'the stored turntable still is frame zero with its canvas intact',
    () async {
      const renderer = MethodChannel('opods/model');
      final messenger =
          TestDefaultBinaryMessengerBinding.instance.defaultBinaryMessenger;
      final folder = await Directory.systemTemp.createTemp('opods-model-');
      final source = await File('${folder.path}/067410_2.model.webp')
          .writeAsBytes(_sample());
      final result = Completer<Uint8List>();
      final model = HeroModelController();
      addTearDown(() async {
        model.dispose();
        messenger.setMockMethodCallHandler(Devices.endpoint, null);
        messenger.setMockMethodCallHandler(renderer, null);
        await folder.delete(recursive: true);
      });
      messenger.setMockMethodCallHandler(
        Devices.endpoint,
        (_) async => [source.path],
      );
      messenger.setMockMethodCallHandler(renderer, (call) async {
        if (call.method == 'webpStillVersion') return 'revision';
        if (call.method == 'saveWebpStill') {
          expect(call.arguments['version'], 'revision');
          expect(call.arguments['path'], source.path);
          result.complete(call.arguments['png'] as Uint8List);
        }
        return null;
      });
      model.sync(
        product: '067410',
        color: 2,
        auto: true,
        revision: 0,
        renderSize: 480,
      );
      final png = await result.future.timeout(const Duration(seconds: 5));
      final codec = await ui.instantiateImageCodec(png);
      final image = (await codec.getNextFrame()).image;
      expect(image.width, 3);
      expect(image.height, 1);
      final rgba = await image.toByteData();
      expect(rgba!.getUint8(3), 255);
      expect(rgba.getUint8(11), 0);
      image.dispose();
      codec.dispose();
    },
  );

  test('rotation wraps both ways and preserves the WebP canvas', () async {
    final model = Turntable.parse(_sample());
    expect(model.length, 2);
    expect(model.duration, const Duration(milliseconds: 66));
    expect(model.frame(-1), model.frame(1));
    expect(model.frame(2), model.frame(0));
    expect(model.frame(0)[52], 0);
    expect(model.frame(1)[52], 1);
    final codec = await ui.instantiateImageCodec(model.frame(1));
    final frame = await codec.getNextFrame();
    expect(frame.image.width, 3);
    expect(frame.image.height, 1);
    frame.image.dispose();
    codec.dispose();
  });

  test('rejects truncated, oversized, out-of-bounds and dependent frames', () {
    for (final data in [
      Uint8List(0),
      _sample()..[4] = 0,
      _sample()..[26] = 1,
      _sample()..[48] = 255,
      _sample()..[52] = 2,
      _sample()..[67] = 0,
    ]) {
      expect(() => Turntable.parse(data), throwsFormatException);
    }
  });

  testWidgets('reduced motion starts still and supports drag and reset', (
    t,
  ) async {
    final model = Turntable.parse(_sample());
    await t.pumpWidget(
      MaterialApp(
        home: MediaQuery(
          data: const MediaQueryData(disableAnimations: true),
          child: Center(
            child: SizedBox(width: 200, child: TurntableView(model: model)),
          ),
        ),
      ),
    );
    Future<void> waitForAngle(String angle) async {
      for (var i = 0; i < 50; i++) {
        await t.pump();
        final node = t.getSemantics(find.bySemanticsLabel('360° 视图'));
        if (find.byType(RawImage).evaluate().isNotEmpty &&
            node.value == angle) {
          return;
        }
        await t.runAsync(
          () => Future<void>.delayed(const Duration(milliseconds: 5)),
        );
      }
      fail('Missing angle $angle');
    }

    await waitForAngle('0°');
    expect(find.byIcon(Icons.play_arrow_rounded), findsOneWidget);
    await t.drag(find.byType(RawImage), const Offset(120, 0));
    await waitForAngle('180°');
    await t.tap(find.byIcon(Icons.restart_alt_rounded));
    await waitForAngle('0°');
    await t.pumpWidget(const SizedBox.shrink());
    expect(t.takeException(), isNull);
  });
}
