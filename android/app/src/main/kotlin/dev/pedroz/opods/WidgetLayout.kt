package dev.pedroz.opods

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.view.View
import android.widget.RemoteViews
import kotlin.math.roundToInt

/** All size variants share one thumbnail and three small, transparent gauges. */
internal class WidgetLayout(private val app: Context, private val data: WidgetContent) {
    private val accent = data.accent
    private val ink = app.getColor(R.color.widget_ink)
    private val muted = app.getColor(R.color.widget_muted)
    private val track = app.getColor(R.color.widget_track)
    private val open = Cards.open(app)
    private val gauges by lazy { data.levels.mapIndexed(::gauge) }
    private val values = data.levels.map { it.percent?.let { n -> "$n%" } ?: "—" }

    fun views(size: WidgetSize) = RemoteViews(app.packageName, R.layout.battery_widget).apply {
        val compact = size == WidgetSize.Compact || size == WidgetSize.Mini
        val strip = size == WidgetSize.Strip
        val large = size == WidgetSize.Large
        val empty = !data.online && data.levels.none { it.percent != null }
        val action = data.actions.firstOrNull().takeIf { size == WidgetSize.Wide }
        val note = when {
            !data.online -> data.status
            !compact && action == null && data.minutes != null -> {
                val h = data.minutes / 60
                val m = data.minutes % 60
                val duration = if (h > 0) tr("${h}小时${m}分", "${h}h ${m}m") else tr("${m}分钟", "${m}m")
                tr("今日听音 ", "Today ") + duration
            }
            else -> null
        }
        setOnClickPendingIntent(R.id.open, open)
        setTextViewText(R.id.model, data.title)
        setInt(R.id.widgetDot, "setBackgroundResource", if (data.online) R.drawable.widget_online else R.drawable.widget_offline)
        setContentDescription(R.id.widgetDot, if (data.online) data.status else null)
        show(R.id.widgetNote, note != null && !compact && !strip)
        setTextViewText(R.id.widgetNote, note)
        show(R.id.widgetSub, compact && note != null)
        setTextViewText(R.id.widgetSub, note)
        show(R.id.widgetLevels, !strip && !(empty && compact))
        show(R.id.widgetSmallArt, compact && (empty || (size == WidgetSize.Compact && data.online)))
        show(R.id.widgetArt, !compact)
        show(R.id.widgetStrip, strip)
        if (strip) {
            setTextViewText(R.id.widgetStrip, if (!data.online) data.status else "L ${values[0]}   R ${values[1]}")
        } else {
            val art = if (compact) R.id.widgetSmallArt else R.id.widgetArt
            if (data.artwork != null) {
                setImageViewBitmap(art, data.artwork)
                setInt(art, "setColorFilter", 0)
            } else {
                setImageViewResource(art, R.drawable.ic_live_buds)
                setInt(art, "setColorFilter", accent)
            }
            val margin = ((if (compact) 0 else if (data.artwork == null) 10 else 2) * app.resources.displayMetrics.density).roundToInt()
            setViewPadding(art, margin, margin, margin, margin)
            show(R.id.widgetLeft, !empty)
            show(R.id.widgetRight, !empty)
            show(R.id.widgetCase, !empty && !compact)
            if (!empty) {
                level(0, R.id.levelLeft, R.id.levelLeftLabel, tr("左耳", "Left"))
                level(1, R.id.levelRight, R.id.levelRightLabel, tr("右耳", "Right"))
                if (!compact) level(2, R.id.levelCase, R.id.levelCaseLabel, tr("充电盒", "Case"))
            }
        }
        button(action, R.id.adjust, R.id.widgetIcon0, R.id.widgetAction0)
        show(R.id.widgetControls, large && data.actions.isNotEmpty())
        if (large) {
            button(data.actions.getOrNull(0), R.id.widgetButton1, R.id.widgetIcon1, R.id.widgetAction1)
            button(data.actions.getOrNull(1), R.id.widgetButton2, R.id.widgetIcon2, R.id.widgetAction2)
            button(data.actions.getOrNull(2), R.id.widgetButton3, R.id.widgetIcon3, R.id.widgetAction3)
        }
    }

    private fun RemoteViews.show(id: Int, visible: Boolean) =
        setViewVisibility(id, if (visible) View.VISIBLE else View.GONE)

    private fun RemoteViews.level(i: Int, image: Int, caption: Int, name: String) {
        val part = data.levels[i]
        val value = if (data.online && part.cached && part.percent != null) tr("上次 ", "Last ") + values[i] else values[i]
        setImageViewBitmap(image, gauges[i])
        setTextViewText(caption, value)
        setTextColor(caption, if (part.cached || !data.online || part.percent == null) muted else ink)
        setContentDescription(caption, "$name $value" + if (part.charging) tr("，充电中", ", charging") else "")
    }

    private fun RemoteViews.button(action: QuickAction?, container: Int, icon: Int, label: Int) {
        val source = action?.source ?: return show(container, false)
        val on = if (action.key == "anc") source != 1 else source > 0
        val (glyph, name) = when (action.key) {
            "anc" -> R.drawable.ic_tile_noise to when (source) {
                2 -> tr("通透", "Ambient")
                5 -> tr("降噪", "ANC")
                else -> CardLogic.noise(source) ?: return show(container, false)
            }
            "game", "gaming" -> R.drawable.ic_card_game to tr("低延迟", "Gaming")
            "wind" -> R.drawable.ic_tile_wind to tr("抗风噪", "Wind")
            "spatial", "surround" -> R.drawable.ic_tile_spatial to if (source == 2) tr("头追", "Tracking") else tr("空间", "Spatial")
            else -> return show(container, false)
        }
        show(container, true)
        val color = if (on) app.getColor(R.color.widget_on_accent) else ink
        setInt(container, "setBackgroundResource", if (on) R.drawable.widget_chip_active else R.drawable.widget_chip)
        setImageViewResource(icon, glyph)
        setInt(icon, "setColorFilter", color)
        setTextViewText(label, if (action.pending) tr("切换中…", "Switching…") else name)
        setTextColor(label, color)
        val state = if (action.key == "anc") "" else if (on) tr("已开", " on") else tr("已关", " off")
        setContentDescription(container, "$name$state · ${action.label}")
        setOnClickPendingIntent(container, if (action.pending) null else Cards.pending(app, action.widgetToken))
    }

    private fun gauge(side: Int, part: WidgetLevel): Bitmap {
        val out = Bitmap.createBitmap(144, 144, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val level = part.percent
        val charge = if (android.graphics.Color.luminance(ink) > .5f) 0xFF65DBAD.toInt() else 0xFF07825B.toInt()
        val color = when {
            !data.online || part.cached || level == null -> muted
            part.charging -> charge
            level <= 15 -> 0xFFEA6347.toInt()
            else -> accent
        }
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 11f
            strokeCap = Paint.Cap.ROUND
            this.color = track
        }
        canvas.drawCircle(72f, 72f, 59f, paint)
        if (level != null) {
            paint.color = color
            canvas.drawArc(13f, 13f, 131f, 131f, -90f, level * 3.6f, false, paint)
        }
        paint.style = Paint.Style.FILL
        paint.color = if (data.online && !part.cached && level != null) ink else muted
        if (side == 2) {
            app.getDrawable(R.drawable.ic_live_case)?.mutate()?.apply {
                setTint(paint.color)
                setBounds(38, 38, 106, 106)
                draw(canvas)
            }
        } else {
            paint.textAlign = Paint.Align.CENTER
            paint.textSize = 51f
            paint.typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            canvas.drawText(if (side == 0) "L" else "R", 72f, 72f - (paint.ascent() + paint.descent()) / 2, paint)
        }
        if (part.charging) {
            paint.color = app.getColor(R.color.widget_surface)
            canvas.drawCircle(115f, 112f, 26f, paint)
            paint.color = charge
            canvas.drawCircle(115f, 112f, 21f, paint)
            app.getDrawable(R.drawable.ic_dash_bolt)?.mutate()?.apply {
                setTint(app.getColor(R.color.widget_on_accent))
                setBounds(99, 96, 131, 128)
                draw(canvas)
            }
        }
        return out
    }
}
