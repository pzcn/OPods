import 'package:prism_ui/icons/icons.dart';

/// Custom 24×24 stroke/fill glyphs for Prism UI's floating [NavigationDock].
abstract final class PrismGlyphs {
  static const dashboard = Glyph([
    GlyphBox(3.5, 3.5, 10.75, 12.25, 2.2),
    GlyphBox(13.25, 3.5, 20.5, 9.25, 2.2),
    GlyphBox(3.5, 14.75, 10.75, 20.5, 2.2),
    GlyphBox(13.25, 11.75, 20.5, 20.5, 2.2),
  ]);

  static const control = Glyph([
    GlyphPolyline([
      GlyphVertex(4, 6.5),
      GlyphVertex(12.2, 6.5),
    ], role: GlyphRole.line),
    GlyphPolyline([
      GlyphVertex(18.8, 6.5),
      GlyphVertex(20, 6.5),
    ], role: GlyphRole.line),
    GlyphCircle(15.5, 6.5, 2.1, role: GlyphRole.body),
    GlyphPolyline([
      GlyphVertex(4, 12),
      GlyphVertex(5.2, 12),
    ], role: GlyphRole.line),
    GlyphPolyline([
      GlyphVertex(11.8, 12),
      GlyphVertex(20, 12),
    ], role: GlyphRole.line),
    GlyphCircle(8.5, 12, 2.1, role: GlyphRole.body),
    GlyphPolyline([
      GlyphVertex(4, 17.5),
      GlyphVertex(11.2, 17.5),
    ], role: GlyphRole.line),
    GlyphPolyline([
      GlyphVertex(17.8, 17.5),
      GlyphVertex(20, 17.5),
    ], role: GlyphRole.line),
    GlyphCircle(14.5, 17.5, 2.1, role: GlyphRole.body),
  ]);

  static const settings = Glyph([
    GlyphPath(
      'M10.4 3.4 L13.6 3.4 L14.3 5.7 A6.6 6.6 0 0 1 16.2 6.8 L18.5 6.2 '
      'L20.1 9.0 L18.4 10.7 A6.6 6.6 0 0 1 18.4 13.3 L20.1 15.0 L18.5 17.8 '
      'L16.2 17.2 A6.6 6.6 0 0 1 14.3 18.3 L13.6 20.6 L10.4 20.6 L9.7 18.3 '
      'A6.6 6.6 0 0 1 7.8 17.2 L5.5 17.8 L3.9 15.0 L5.6 13.3 '
      'A6.6 6.6 0 0 1 5.6 10.7 L3.9 9.0 L5.5 6.2 L7.8 6.8 '
      'A6.6 6.6 0 0 1 9.7 5.7 Z',
    ),
    GlyphCircle(12, 12, 2.8, role: GlyphRole.detail, solid: true),
  ]);
}
