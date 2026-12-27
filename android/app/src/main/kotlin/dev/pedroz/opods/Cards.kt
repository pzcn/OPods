package dev.pedroz.opods

import android.app.*
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.widget.RemoteViews
import org.json.JSONArray

object Cards {
    const val SESSION = 81
    private const val LOW = 82
    private const val FALL = 83
    private const val POSTURE = 84
    internal const val CLEANING = 85
    internal const val MAIN = "earphones"
    private const val WARN = "low"
    private const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)!!
    private val connected get() = Live.status == "connected"
    private val model get() = NativeLanguage.model(Live.snapshot.optString("model")).ifBlank { "OPods" }
    private data class WidgetState(
        val session: Long, val title: String, val power: String, val adjustment: String, val action: String?,
    )
    private var lastWidget: WidgetState? = null
    private fun partObj(index: Int) = if (connected) {
        Live.snapshot.optJSONArray("parts")?.optJSONObject(index)
    } else null

    private fun percent(index: Int): Int? =
        partObj(index)?.optInt("percent", -1)?.takeIf { it in 1..100 }

    private fun label(index: Int): String = percent(index)?.let { "$it%" } ?: "—"

    private fun lastCase(c: Context): Int? =
        Live.address?.let { DeviceStore.lastCaseBattery(c, it) }

    private fun caseLabel(c: Context): String =
        percent(2)?.let { "$it%" } ?: lastCase(c)?.let { tr("上次$it%", "last $it%") } ?: "—"

    private fun status(c: Context): String = when (Live.status) {
        "connected" -> tr("左 ", "L ") + label(0) + tr("   盒 ", "   Case ") + caseLabel(c) + tr("   右 ", "   R ") + label(1)
        "connecting", "reconnecting" -> tr("连接中…", "Connecting…")
        "identifying" -> tr("同步中…", "Syncing…")
        else -> tr("点按连接", "Tap to connect")
    }

    fun config(c: Context): NotifConfig {
        val p = c.prefs()
        val rawActions = p.getString("notifActions", null)
        val actions = rawActions?.let { runCatching { QuickActions.clean(JSONArray(it)) }.getOrNull() }
            ?: QuickActions.defaults
        return NotifConfig(
            titleAnc = p.getBoolean("notifTitleAnc", true),
            showBuds = p.getBoolean("notifBuds", true),
            showCase = p.getBoolean("notifCase", true),
            showWear = p.getBoolean("notifWear", false),
            showAnc = p.getBoolean("notifAnc", false),
            showCodec = p.getBoolean("notifCodec", false),
            showProgress = p.getBoolean("notifProgress", false),
            actions = actions,
            lowThreshold = p.getInt("lowThreshold", 15).coerceIn(10, 30),
            lowAlert = p.getBoolean("low", true),
            fallAlert = p.getBoolean("fallAlert", true),
            postureAlert = p.getBoolean("postureAlert", true),
        )
    }

    fun channels(c: Context) {
        manager(c).createNotificationChannel(NotificationChannel(MAIN, tr("耳机实时状态", "Live earbud status"),
            NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null); enableVibration(false) })
        manager(c).createNotificationChannel(NotificationChannel(WARN, tr("耳机提醒", "Earbud alerts"),
            NotificationManager.IMPORTANCE_DEFAULT))
    }

    fun open(c: Context): PendingIntent = PendingIntent.getActivity(c, 0,
        Intent(c, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), FLAGS)

    private fun pending(c: Context, key: String): PendingIntent {
        val intent = Intent(c, MonitorService::class.java).setAction(key)
            .putExtra("id", Live.session)
        return PendingIntent.getService(c, Live.session.hashCode() * 31 + key.hashCode(), intent, FLAGS)
    }

    private fun icon(value: LiveIcon) = when (value) {
        LiveIcon.BUDS -> R.drawable.ic_live_buds
        LiveIcon.LEFT -> R.drawable.ic_live_left
        LiveIcon.RIGHT -> R.drawable.ic_live_right
        LiveIcon.CASE -> R.drawable.ic_live_case
        LiveIcon.CHARGING -> R.drawable.ic_live_charging
        LiveIcon.ALERT -> R.drawable.ic_live_alert
        LiveIcon.RING -> R.drawable.ic_live_ring
    }

    private fun readings() = if (connected) LiveReadings.read(Live.snapshot) else null

    internal fun monitor(
        c: Context, chip: LiveChip? = null, cfg: NotifConfig = config(c), current: LiveReadings? = readings(),
    ): Notification {
        val content = if (current != null) {
            val history = if (cfg.showCase && current.power.box.percent == null) lastCase(c) else null
            CardLogic.content(model, current, cfg, history, chip)
        } else CardContent(model, status(c), null, LiveIcon.BUDS, null)
        val promote = Build.VERSION.SDK_INT >= 36 && chip != null && manager(c).canPostPromotedNotifications()
        val smallIcon = if (promote) chip.icon else content.icon
        val seed = c.prefs().getInt("seedColor", DEFAULT_SEED_COLOR.toInt())
        val n = Notification.Builder(c, MAIN)
            .setSmallIcon(icon(smallIcon))
            .setContentTitle(content.title)
            .setContentText(content.summary)
            .setContentIntent(open(c))
            .setColor(smallIcon.accent(seed))
            .setOnlyAlertOnce(true).setOngoing(true).setShowWhen(false)

        content.subText?.let { n.setSubText(it) }
        content.progress?.let { n.setProgress(100, it, false) }
        if (connected) {
            NotificationArtwork.current(c)?.let { n.setLargeIcon(it) }
            if (content.body != content.summary || content.body.length > 22) {
                n.setStyle(Notification.BigTextStyle().bigText(content.body))
            }
            for (action in QuickActions.resolve(Live.snapshot, cfg.actions)) {
                n.addAction(Notification.Action.Builder(null, action.label, pending(c, action.token)).build())
            }
        }

        if (Build.VERSION.SDK_INT >= 36 && promote) {
            n.setShortCriticalText(chip.text)
            if (Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
                n.setRequestPromotedOngoing(true)
            } else {
                n.addExtras(Bundle().apply { putBoolean(LivePromotion.REQUEST, true) })
            }
        }
        return n.build()
    }

    // Expiring a chip keeps foreground monitoring and its normal notification.
    internal fun updateCapsule(c: Context, chip: LiveChip?) {
        if (manager(c).areNotificationsEnabled()) {
            try { LivePromotion.post(c, monitor(c, chip)) } catch (_: SecurityException) {}
        }
    }

    internal fun notifyDrop(c: Context) {
        val nm = manager(c)
        if (!nm.areNotificationsEnabled() || !config(c).fallAlert) return
        try {
            nm.notify(FALL, Notification.Builder(c, WARN).setSmallIcon(R.drawable.ic_live_alert)
                .setContentTitle(tr("请检查耳机", "Check your earbuds")).setContentText(tr("$model · 可能有耳机掉落", "$model · An earbud may have fallen out"))
                .setAutoCancel(true).setContentIntent(open(c)).build())
        } catch (_: SecurityException) {}
    }

    internal fun notifyCleaning(c: Context, address: String) {
        val nm = manager(c)
        val now = System.currentTimeMillis()
        if (!nm.areNotificationsEnabled() || !CleaningReceipt.due(c, address, now)) return
        val done = Intent(c, CleaningReceipt::class.java).putExtra("address", address)
        val action = PendingIntent.getBroadcast(c, address.hashCode(), done, FLAGS)
        val body = tr("$model · 耳机或充电盒的充电触点可能有污渍，请检查并清洁。",
            "$model · Check the charging contacts on your earbuds and case for debris.")
        try {
            nm.notify(address, CLEANING, Notification.Builder(c, WARN)
                .setSmallIcon(R.drawable.ic_live_alert)
                .setContentTitle(tr("检查充电触点", "Check charging contacts"))
                .setContentText(body).setStyle(Notification.BigTextStyle().bigText(body))
                .setContentIntent(open(c)).setAutoCancel(true).setOnlyAlertOnce(true)
                .addAction(Notification.Action.Builder(null, tr("已处理", "Done"), action).build())
                .build())
            CleaningReceipt.shown(c, address, now)
        } catch (_: SecurityException) {}
    }

    internal fun notifyPosture(c: Context, kind: String) {
        val nm = manager(c)
        if (!nm.areNotificationsEnabled() || !config(c).postureAlert) return
        val (title, body) = when (kind) {
            "exercise" -> tr("该活动颈椎了", "Time to stretch your neck") to
                tr("$model · 轻轻转动一下肩颈，缓解颈椎压力", "$model · Take a short break to stretch your neck")
            else -> tr("低头时间较长", "Head down for a while") to
                tr("$model · 抬头活动一下颈椎，放松肩颈", "$model · Lift your head and relax your neck")
        }
        try {
            nm.notify(
                POSTURE,
                Notification.Builder(c, WARN)
                    .setSmallIcon(R.drawable.ic_live_alert)
                    .setContentTitle(title)
                    .setContentText(body)
                    .setAutoCancel(true)
                    .setContentIntent(open(c))
                    .build(),
            )
        } catch (_: SecurityException) {}
    }

    internal fun notify(c: Context, warned: Boolean, chip: LiveChip?): Boolean {
        if (!manager(c).areNotificationsEnabled()) return warned
        val cfg = config(c)
        val current = readings()
        val alert = cfg.lowAlert && current?.power?.lowChip(cfg.lowThreshold) != null
        try {
            LivePromotion.post(c, monitor(c, chip, cfg, current))
            if (alert && !warned) {
                manager(c).notify(LOW, Notification.Builder(c, WARN).setSmallIcon(R.drawable.ic_live_alert)
                    .setContentTitle(tr("耳机电量偏低", "Low earbud battery")).setContentText(model + " · " + status(c))
                    .setAutoCancel(true).setContentIntent(open(c)).build())
            }
            if (!alert && warned) cancelAlert(c)
        } catch (_: SecurityException) { return warned }
        return alert
    }

    fun cancelAlert(c: Context) = manager(c).cancel(LOW)

    fun surfaces(c: Context, forceWidget: Boolean = false) {
        val actions = if (connected) QuickActions.available(Live.snapshot) else emptyMap()
        EarbudTile.refreshAll(actions)
        val anc = actions["anc"]
        val mode = anc?.source
        val ancPending = anc?.pending == true
        val adjustment = when {
            mode == null -> ""
            ancPending -> CardLogic.noise(mode) + tr(" · 切换中…", " · Switching…")
            else -> CardLogic.noise(mode) + tr(" · 点按切换", " · Tap to switch")
        }
        val next = WidgetState(Live.session, if (connected) model else "OPods", status(c), adjustment,
            if (ancPending) null else anc?.widgetToken)
        // Most protocol events never change the widget. A new session still needs fresh intents.
        if (!forceWidget && lastWidget == next) return
        val widget = RemoteViews(c.packageName, R.layout.battery_widget)
        widget.setTextViewText(R.id.model, next.title)
        widget.setTextViewText(R.id.power, next.power)
        val launch = open(c)
        widget.setOnClickPendingIntent(R.id.open, launch)
        widget.setTextViewText(R.id.adjust, next.adjustment)
        widget.setOnClickPendingIntent(R.id.adjust, next.action?.let { pending(c, it) } ?: launch)
        AppWidgetManager.getInstance(c).updateAppWidget(ComponentName(c, BatteryWidget::class.java), widget)
        lastWidget = next
    }
}

class BatteryWidget : AppWidgetProvider() {
    override fun onUpdate(c: Context, manager: AppWidgetManager, ids: IntArray) = Cards.surfaces(c, forceWidget = true)
}
