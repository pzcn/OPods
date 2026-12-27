package dev.pedroz.opods

import android.app.ActivityManager
import android.app.ActivityManager.TaskDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Icon
import android.os.Build
import androidx.core.graphics.drawable.toBitmap

/** The enabled launcher component is the source of truth, including after a process restart. */
internal object LauncherIcons {
    data class Choice(val id: String, val zh: String, val en: String, val group: String, val resource: Int) {
        // The class namespace stays fixed even when the preview application ID has a suffix.
        val alias = "dev.pedroz.opods.launcher." + id.replaceFirstChar { it.uppercaseChar() }
    }

    val choices = listOf(
        Choice("default", "默认", "Default", "classic", R.mipmap.launcher_default),
        Choice("porcelain", "瓷白", "Porcelain", "classic", R.mipmap.launcher_porcelain),
        Choice("onyx", "曜黑", "Onyx", "classic", R.mipmap.launcher_onyx),
        Choice("silver", "银灰", "Silver", "classic", R.mipmap.launcher_silver),
        Choice("cyberpunk", "赛博朋克", "Cyberpunk", "tech", R.mipmap.launcher_cyberpunk),
        Choice("glass", "液态玻璃", "Liquid glass", "tech", R.mipmap.launcher_glass),
        Choice("mercury", "液态金属", "Liquid metal", "tech", R.mipmap.launcher_mercury),
        Choice("machine", "机械工业", "Industrial", "tech", R.mipmap.launcher_machine),
        Choice("pixel", "像素世界", "Pixel art", "tech", R.mipmap.launcher_pixel),
        Choice("orbit", "深空轨道", "Orbit", "tech", R.mipmap.launcher_orbit),
        Choice("vinyl", "黑胶唱片", "Vinyl", "music", R.mipmap.launcher_vinyl),
        Choice("spectrum", "频谱", "Spectrum", "music", R.mipmap.launcher_spectrum),
        Choice("cassette", "磁带年代", "Cassette", "music", R.mipmap.launcher_cassette),
        Choice("hifi", "Hi-Fi", "Hi-Fi", "music", R.mipmap.launcher_hifi),
        Choice("ink", "水墨", "Ink wash", "art", R.mipmap.launcher_ink),
        Choice("porcelainblue", "青花瓷", "Blue china", "art", R.mipmap.launcher_porcelainblue),
        Choice("gummy", "软糖", "Gummy", "art", R.mipmap.launcher_gummy),
        Choice("plush", "毛绒", "Plush", "art", R.mipmap.launcher_plush),
        Choice("paper", "纸雕", "Paper cut", "art", R.mipmap.launcher_paper),
        Choice("graffiti", "涂鸦", "Graffiti", "art", R.mipmap.launcher_graffiti),
        Choice("enamel", "珐琅徽章", "Enamel pin", "art", R.mipmap.launcher_enamel),
        Choice("christmas", "圣诞节", "Christmas", "holiday", R.mipmap.launcher_christmas),
        Choice("spring", "新春", "Lunar New Year", "holiday", R.mipmap.launcher_spring),
        Choice("moon", "中秋", "Mid-Autumn", "holiday", R.mipmap.launcher_moon),
        Choice("halloween", "万圣节", "Halloween", "holiday", R.mipmap.launcher_halloween),
        Choice("valentine", "情人节", "Valentine", "holiday", R.mipmap.launcher_valentine),
        Choice("frost", "冬日", "Winter", "holiday", R.mipmap.launcher_frost),
        Choice("summer", "盛夏", "Summer", "holiday", R.mipmap.launcher_summer),
        Choice("forest", "森绿", "Forest", "color", R.mipmap.launcher_forest),
        Choice("blue", "湖蓝", "Blue", "color", R.mipmap.launcher_blue),
        Choice("violet", "紫罗兰", "Violet", "color", R.mipmap.launcher_violet),
        Choice("red", "朱红", "Red", "color", R.mipmap.launcher_red),
        Choice("orange", "橙橘", "Tangerine", "color", R.mipmap.launcher_orange),
        Choice("rose", "玫粉", "Rose", "color", R.mipmap.launcher_rose),
        Choice("aqua", "青瓷", "Celadon", "color", R.mipmap.launcher_aqua),
        Choice("lemon", "柠黄", "Lemon", "color", R.mipmap.launcher_lemon),
        Choice("rainbow", "彩虹", "Rainbow", "gradient", R.mipmap.launcher_rainbow),
        Choice("aurora", "极光", "Aurora", "gradient", R.mipmap.launcher_aurora),
        Choice("nebula", "星云", "Nebula", "gradient", R.mipmap.launcher_nebula),
        Choice("sunset", "落日", "Sunset", "gradient", R.mipmap.launcher_sunset),
        Choice("ocean", "海岸", "Ocean", "gradient", R.mipmap.launcher_ocean),
        Choice("lava", "熔岩", "Lava", "gradient", R.mipmap.launcher_lava),
        Choice("blossom", "樱花", "Blossom", "gradient", R.mipmap.launcher_blossom),
        Choice("prism", "棱彩", "Prism", "gradient", R.mipmap.launcher_prism),
    )

    @Suppress("DEPRECATION")
    private fun enabled(context: Context): List<Choice> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            .setPackage(context.packageName)
        val aliases = context.packageManager.queryIntentActivities(intent, 0).map { it.activityInfo.name }
        return choices.filter { it.alias in aliases }
    }

    fun current(context: Context): String {
        val active = enabled(context)
        val selected = active.firstOrNull() ?: choices.first()
        // Recover if the process was interrupted between two legacy PackageManager calls.
        if (active.size != 1) runCatching { select(context, selected.id) }
        return selected.id
    }

    // Prefer a temporary duplicate to a missing launcher on pre-33 devices.
    fun changes(active: List<Choice>, target: Choice): List<Pair<Choice, Boolean>> = buildList {
        if (target !in active) add(target to true)
        for (old in active) if (old != target) add(old to false)
    }

    fun applyLegacy(updates: List<Pair<Choice, Boolean>>, set: (Choice, Boolean) -> Unit) {
        var added: Choice? = null
        try {
            for ((choice, enable) in updates) {
                set(choice, enable)
                if (enable) added = choice
            }
        } catch (e: RuntimeException) {
            // Only roll back a newly enabled entry when a previous one could not be disabled.
            added?.let { runCatching { set(it, false) } }
            throw e
        }
    }

    fun select(context: Context, id: String): Boolean {
        val target = choices.firstOrNull { it.id == id } ?: return false
        val updates = changes(enabled(context), target)
        if (updates.isEmpty()) return true
        val pm = context.packageManager
        val flags = PackageManager.DONT_KILL_APP
        fun state(enabled: Boolean) = if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
        if (Build.VERSION.SDK_INT >= 33) {
            pm.setComponentEnabledSettings(updates.map { (choice, enable) ->
                PackageManager.ComponentEnabledSetting(ComponentName(context, choice.alias), state(enable), flags)
            })
        } else {
            applyLegacy(updates) { choice, enable ->
                pm.setComponentEnabledSetting(ComponentName(context, choice.alias), state(enable), flags)
            }
        }
        return true
    }

    @Suppress("DEPRECATION")
    fun taskDescription(context: Context, id: String): TaskDescription {
        val resource = (choices.firstOrNull { it.id == id } ?: choices.first()).resource
        // HyperOS Recents can lose the mark. Send both layers with the system mask already applied.
        val flatten = Build.VERSION.SDK_INT < 28 || listOf(Build.MANUFACTURER, Build.BRAND).any {
            it.equals("Xiaomi", true) || it.equals("Redmi", true) || it.equals("POCO", true)
        }
        if (flatten) {
            val size = context.getSystemService(ActivityManager::class.java).launcherLargeIconSize.coerceIn(48, 256)
            val bitmap = requireNotNull(context.getDrawable(resource)).toBitmap(size, size)
            return if (Build.VERSION.SDK_INT >= 37) {
                TaskDescription.Builder().setIcon(Icon.createWithBitmap(bitmap)).build()
            } else TaskDescription(null, bitmap)
        }
        return if (Build.VERSION.SDK_INT >= 33) TaskDescription.Builder().setIcon(resource).build()
            else TaskDescription(null, resource)
    }

    /** Draw the visible 72dp square of the 108dp adaptive icon. Compose applies the mask. */
    fun drawPreview(icon: AdaptiveIconDrawable, canvas: Canvas, side: Int) {
        val margin = side / 4
        for (layer in listOf(icon.background, icon.foreground)) {
            layer.setBounds(-margin, -margin, side + margin, side + margin)
            layer.draw(canvas)
        }
    }
}
