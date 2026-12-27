package dev.pedroz.opods

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.util.SizeF
import android.widget.RemoteViews
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal data class WidgetLevel(val percent: Int? = null, val charging: Boolean = false, val cached: Boolean = false)

internal data class WidgetContent(
    val session: Long,
    val title: String,
    val online: Boolean,
    val status: String,
    val levels: List<WidgetLevel>,
    val actions: List<QuickAction>,
    val minutes: Int?,
    val artwork: Bitmap?,
    val english: Boolean = NativeLanguage.english,
    val accent: Int,
)

internal enum class WidgetSize(val width: Int, val height: Int) {
    Strip(100, 48), Mini(106, 94), Compact(106, 128), Wide(212, 106), Large(244, 172);

    companion object {
        fun fit(w: Int, h: Int): WidgetSize = entries.lastOrNull { w >= it.width && h >= it.height } ?: Strip
    }
}

class BatteryWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        installed = ids.isNotEmpty()
        Cards.surfaces(context, forceWidget = true)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) {
        if (Build.VERSION.SDK_INT < 31) Cards.surfaces(context, forceWidget = true)
    }

    override fun onDisabled(context: Context) {
        installed = false
        last = null
        WidgetHistory.clear()
    }

    companion object {
        private var installed: Boolean? = null
        private var last: WidgetContent? = null

        internal fun publish(app: Context, available: Map<String, QuickAction>, force: Boolean) {
            if (installed == false) return
            val manager = AppWidgetManager.getInstance(app)
            val provider = ComponentName(app, BatteryWidget::class.java)
            if (installed == null) installed = manager.getAppWidgetIds(provider).isNotEmpty()
            if (installed != true) return
            val content = snapshot(app, available, force)
            if (!force && content == last) return
            val widget = WidgetLayout(app, content)
            // A single responsive update covers fold/unfold and different launcher grids.
            if (Build.VERSION.SDK_INT >= 31) {
                manager.updateAppWidget(provider, RemoteViews(WidgetSize.entries.associate {
                    SizeF(it.width.toFloat(), it.height.toFloat()) to widget.views(it)
                }))
            } else {
                for (id in manager.getAppWidgetIds(provider)) {
                    val options = manager.getAppWidgetOptions(id)
                    val portrait = WidgetSize.fit(
                        options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250),
                        options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110))
                    val landscape = WidgetSize.fit(
                        options.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH, 250),
                        options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110))
                    val view = if (portrait == landscape) widget.views(portrait)
                        else RemoteViews(widget.views(landscape), widget.views(portrait))
                    manager.updateAppWidget(id, view)
                }
            }
            last = content
        }

        internal fun snapshot(app: Context, available: Map<String, QuickAction>, force: Boolean): WidgetContent {
            val address = DeviceStore.selectedAddress(app)
            val selected = address != null && address.equals(Live.address, true)
            val online = selected && Live.status == "connected" && Live.session != 0L
            val saved = if (online || address == null) null else DeviceStore.savedDevices(app).objects()
                .firstOrNull { it.str("address").equals(address, true) }
            val history = WidgetHistory.read(app, address.orEmpty(), force) { Cards.surfaces(app) }
            val parts = if (online) Live.snapshot.optJSONArray("parts") else null
            val levels = List(3) { i ->
                if (online) {
                    val part = LivePart.read(parts?.optJSONObject(i))
                    if (i == 2 && part.percent == null) WidgetLevel(
                        address?.let { DeviceStore.lastCaseBattery(app, it) }, cached = true)
                    else WidgetLevel(part.percent, part.charging)
                } else WidgetLevel(when (i) {
                    0 -> history?.left
                    1 -> history?.right
                    else -> history?.case
                })
            }
            val status = when {
                online -> tr("已连接", "Connected")
                address == null -> tr("添加耳机", "Add earbuds")
                selected && Live.status in listOf("connecting", "identifying", "reconnecting") -> tr("连接中…", "Connecting…")
                history?.lastAt != null -> {
                    val date = Instant.ofEpochMilli(history.lastAt).atZone(ZoneId.systemDefault())
                    val pattern = if (date.toLocalDate() == LocalDate.now()) "HH:mm" else "MM/dd HH:mm"
                    tr("上次 ", "Last ") + date.format(DateTimeFormatter.ofPattern(pattern))
                }
                else -> tr("未连接", "Offline")
            }
            val name = if (online) Live.snapshot.str("model") else saved?.str("name").orEmpty()
            val art = when {
                online -> NotificationArtwork.current(app)
                Live.status == "connected" -> null
                else -> saved?.let(NotificationArtwork::key)?.let { NotificationArtwork.current(app, it) }
            }
            return WidgetContent(
                if (online) Live.session else 0, NativeLanguage.model(name).ifBlank { "OPods" }, online,
                status, levels, if (online) QuickActions.widgetActions(Live.snapshot, available) else emptyList(),
                history?.todaySeconds?.div(60), art, accent = app.getColor(R.color.widget_accent),
            )
        }
    }
}
