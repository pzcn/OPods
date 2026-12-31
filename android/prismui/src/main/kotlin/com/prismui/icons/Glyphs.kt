package com.prismui.icons

import com.prismui.TargetPlatform
import kotlin.math.PI

/** The glyphs the components of this package draw themselves. */
object Glyphs {
    val arrowBack = Glyph(
        listOf(
            line(v(5, 12), v(19, 12)),
            line(v(11.5, 5.5), v(5, 12, 0.4), v(11.5, 18.5)),
        ),
        matchTextDirection = true,
    )

    val chevronBack = Glyph(listOf(line(v(15.25, 5.5), v(8.75, 12, 0.4), v(15.25, 18.5))), matchTextDirection = true)

    val chevronForward = Glyph(listOf(line(v(8.75, 5.5), v(15.25, 12, 0.4), v(8.75, 18.5))), matchTextDirection = true)

    val chevronDown = Glyph(listOf(line(v(5.5, 8.75), v(12, 15.25, 0.4), v(18.5, 8.75))))

    val picker = Glyph(
        listOf(
            line(v(7.5, 9.5), v(12, 5, 0.4), v(16.5, 9.5)),
            line(v(7.5, 14.5), v(12, 19, 0.4), v(16.5, 14.5)),
        ),
    )

    val caretDown = Glyph(listOf(GlyphPolyline(listOf(v(5.2, 8, 1), v(18.8, 8, 1), v(12, 16, 1)), closed = true)))

    val close = Glyph(listOf(line(v(6, 6), v(18, 18)), line(v(18, 6), v(6, 18))))

    val clearField = Glyph(
        listOf(
            GlyphCircle(12f, 12f, 8.8f),
            detail(v(9.3, 9.3), v(14.7, 14.7)),
            detail(v(14.7, 9.3), v(9.3, 14.7)),
        ),
    )

    val check = Glyph(listOf(line(v(4.8, 12.5), v(9.6, 17.3), v(19.4, 6.7))))

    val more = Glyph(
        listOf(
            GlyphCircle(12f, 4.2f, 1.65f, GlyphRole.Line, solid = true),
            GlyphCircle(12f, 12f, 1.65f, GlyphRole.Line, solid = true),
            GlyphCircle(12f, 19.8f, 1.65f, GlyphRole.Line, solid = true),
        ),
    )

    val dragHandle = Glyph(listOf(line(v(4, 7), v(20, 7)), line(v(4, 12), v(20, 12)), line(v(4, 17), v(20, 17))))

    val sort = Glyph(
        listOf(line(v(4, 7), v(20, 7)), line(v(4, 12), v(15, 12)), line(v(4, 17), v(10, 17))),
        matchTextDirection = true,
    )

    val search = Glyph(
        listOf(
            GlyphCircle(10.3f, 10.3f, 6.9f, GlyphRole.Line),
            line(v(15.18, 15.18), v(20.6, 20.6)),
        ),
    )

    val pin = Glyph(
        listOf(
            GlyphPolyline(
                listOf(
                    v(15.42, 3.5, 1.5), v(20.5, 8.58, 1.5), v(15.73, 13.35, 1.4),
                    v(14.94, 19.55, 1), v(4.45, 9.06, 1), v(10.65, 8.27, 1.4),
                ),
                closed = true,
            ),
            line(v(9.7, 14.3), v(3.5, 20.5)),
        ),
    )

    val eye = Glyph(
        listOf(
            GlyphPath(
                "M3.01 11.32A10.08 10.08 0 0 1 20.99 11.32A1.5 1.5 0 0 1 20.99 12.68" +
                    "A10.08 10.08 0 0 1 3.01 12.68A1.5 1.5 0 0 1 3.01 11.32Z",
            ),
            GlyphCircle(12f, 12f, 2.8f, GlyphRole.Detail),
        ),
    )

    val eyeOff = Glyph(
        listOf(
            GlyphPath(
                "M10.95 5.86A10.08 10.08 0 0 1 20.99 11.32A1.5 1.5 0 0 1 20.99 12.68" +
                    "A10.08 10.08 0 0 1 19.71 14.62",
                role = GlyphRole.Line,
            ),
            GlyphPath(
                "M16.92 16.92A10.08 10.08 0 0 1 3.01 12.68A1.5 1.5 0 0 1 3.01 11.32" +
                    "A10.08 10.08 0 0 1 7.08 7.08",
                role = GlyphRole.Line,
            ),
            GlyphArc(12f, 12f, 2.8f, (PI * 0.25).toFloat(), PI.toFloat(), GlyphRole.Line),
            line(v(4, 4), v(20, 20)),
        ),
    )

    val copy = Glyph(
        listOf(
            GlyphBox(8.5f, 7.5f, 20.5f, 21f, 2.5f),
            line(v(4, 16.5), v(4, 3, 2.5), v(16, 3)),
        ),
    )

    val cut = Glyph(
        listOf(
            GlyphCircle(7f, 17.5f, 3f),
            GlyphCircle(17f, 17.5f, 3f),
            line(v(9.64, 13.73), v(16.8, 3.5)),
            line(v(14.36, 13.73), v(7.2, 3.5)),
        ),
    )

    val paste = Glyph(
        listOf(
            GlyphPolyline(
                listOf(
                    v(4.5, 5.2, 2.5), v(8.5, 5.2), v(8.5, 2.9, 1), v(15.5, 2.9, 1),
                    v(15.5, 5.2), v(19.5, 5.2, 2.5), v(19.5, 21, 2.5), v(4.5, 21, 2.5),
                ),
                closed = true,
            ),
            detail(v(8.5, 5.2), v(8.5, 7.3, 1), v(15.5, 7.3, 1), v(15.5, 5.2)),
        ),
    )

    val selectAll = Glyph(
        listOf(
            line(v(3.5, 7), v(3.5, 3.5, 2.5), v(7, 3.5)),
            line(v(20.5, 7), v(20.5, 3.5, 2.5), v(17, 3.5)),
            line(v(20.5, 17), v(20.5, 20.5, 2.5), v(17, 20.5)),
            line(v(3.5, 17), v(3.5, 20.5, 2.5), v(7, 20.5)),
            line(v(10.6, 3.5), v(13.4, 3.5)),
            line(v(20.5, 10.6), v(20.5, 13.4)),
            line(v(13.4, 20.5), v(10.6, 20.5)),
            line(v(3.5, 13.4), v(3.5, 10.6)),
            line(v(8, 12.3), v(10.8, 15.1, 0.4), v(16, 9.2)),
        ),
    )

    fun sidebar(progress: Float): Glyph {
        val divider = 8.5f + (11.5f - 8.5f) * progress
        return Glyph(
            listOf(GlyphBox(3f, 4.5f, 21f, 19.5f, 3.5f), detail(v(divider, 4.5), v(divider, 19.5))) +
                listOf(8.5f, 11.0f, 13.5f).map { y -> detail(v(5.5, y), v(divider - 2.5f, y)) },
            matchTextDirection = true,
        )
    }

    fun backFor(platform: TargetPlatform): Glyph = when (platform) {
        TargetPlatform.IOS, TargetPlatform.MacOS -> chevronBack
        else -> arrowBack
    }
}
