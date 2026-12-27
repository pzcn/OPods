package dev.pedroz.opods

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], application = Application::class, qualifiers = "xhdpi")
class WidgetLayoutTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()
    private val art by lazy {
        System.getenv("OPODS_CAPTURE_DIR")?.let { File(it, "../model-review/frame0.png") }
            ?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.path, BitmapFactory.Options().apply { inSampleSize = 4 }) }
    }

    private fun sample() = WidgetContent(
        session = 42, title = "Enco Clip2", online = true, status = "已连接",
        levels = listOf(WidgetLevel(90), WidgetLevel(80), WidgetLevel(60, true)),
        actions = listOf(QuickAction("game", "低延迟开", 0, 1)), minutes = 105,
        artwork = art, accent = app.getColor(R.color.widget_accent),
    )

    private fun render(data: WidgetContent, width: Int, height: Int, file: String): View {
        val variant = WidgetSize.fit(width, height)
        val views = WidgetLayout(app, data).views(variant)
        val root = views.apply(app, FrameLayout(app))
        fun exact(dp: Int) = View.MeasureSpec.makeMeasureSpec(dp * 2, View.MeasureSpec.EXACTLY)
        root.measure(exact(width), exact(height))
        root.layout(0, 0, width * 2, height * 2)
        assertEquals(data.title, root.findViewById<TextView>(R.id.model).text)
        val target = Bitmap.createBitmap(width * 2, height * 2, Bitmap.Config.ARGB_8888)
        val surface = Canvas(target)
        surface.drawColor(Color.rgb(132, 157, 178))
        root.draw(surface)
        System.getenv("OPODS_CAPTURE_DIR")?.let { path ->
            File(path, "widget-$file.png").outputStream().use { target.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        return root
    }

    @Test fun responsiveSizesKeepReadingsAndLimitShortcuts() {
        val data = sample()
        val small = render(data, 148, 154, "compact")
        assertEquals(View.GONE, small.findViewById<View>(R.id.adjust).visibility)
        assertEquals(View.GONE, small.findViewById<View>(R.id.widgetCase).visibility)
        assertEquals("90%", small.findViewById<TextView>(R.id.levelLeftLabel).text)
        val wide = render(data, 324, 142, "wide")
        assertEquals("低延迟", wide.findViewById<TextView>(R.id.widgetAction0).text)
        assertEquals("60%", wide.findViewById<TextView>(R.id.levelCaseLabel).text)
        assertTrue(wide.findViewById<TextView>(R.id.levelCaseLabel).contentDescription.contains("充电"))
        assertTrue(wide.findViewById<View>(R.id.adjust).hasOnClickListeners())
        val compact = render(data.copy(artwork = null), 106, 98, "minimum")
        assertTrue(compact.findViewById<View>(R.id.levelLeft).height >= 48)
        val strip = render(data, 240, 66, "strip")
        assertEquals(View.VISIBLE, strip.findViewById<View>(R.id.widgetStrip).visibility)
    }

    @Config(qualifiers = "night-xhdpi")
    @Test fun expandedDarkShowsTimeAndLiveControlsOnly() {
        val sample = sample().copy(title = "Enco X3", artwork = null,
            levels = listOf(WidgetLevel(100), WidgetLevel(10), WidgetLevel(80, cached = true)),
            actions = listOf(QuickAction("anc", "通透", 5, 2), QuickAction("gaming", "低延迟开", 0, 1),
                QuickAction("spatial", "头部追踪", 1, 2)))
        val large = render(sample, 334, 212, "large")
        assertTrue(large.findViewById<TextView>(R.id.widgetNote).text.contains("1小时45分"))
        assertEquals("上次 80%", large.findViewById<TextView>(R.id.levelCaseLabel).text)
        assertEquals("空间", large.findViewById<TextView>(R.id.widgetAction3).text)
        val offline = sample.copy(online = false, status = "上次 12:30", actions = emptyList())
        val view = render(offline, 316, 142, "offline")
        assertEquals("上次 12:30", view.findViewById<TextView>(R.id.widgetNote).text)
        assertEquals(View.GONE, view.findViewById<View>(R.id.adjust).visibility)
        assertEquals(View.GONE, view.findViewById<View>(R.id.widgetControls).visibility)
        render(offline, 134, 134, "offline-small")
    }

    @Test fun englishAndEmptyStates() {
        NativeLanguage.resolve("en", "en")
        try {
            val sample = sample().copy(title = "OnePlus Buds Pro 4", actions = listOf(QuickAction("anc", "ANC", 2, 1)))
            render(sample, 212, 106, "narrow")
            render(sample.copy(online = false, title = "OPods", actions = emptyList(),
                levels = List(3) { WidgetLevel() }, status = "Add earbuds", artwork = null), 146, 146, "empty")
        } finally {
            NativeLanguage.resolve("zh", "zh")
        }
    }
}
