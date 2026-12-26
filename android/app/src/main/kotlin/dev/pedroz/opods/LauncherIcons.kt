package dev.pedroz.opods

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.os.Build
import java.io.ByteArrayOutputStream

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

    /** Draw the visible 72dp square of the 108dp adaptive icon. Compose applies the mask. */
    fun drawPreview(icon: AdaptiveIconDrawable, canvas: Canvas, side: Int) {
        val margin = side / 4
        for (layer in listOf(icon.background, icon.foreground)) {
            layer.setBounds(-margin, -margin, side + margin, side + margin)
            layer.draw(canvas)
        }
    }

    fun previews(context: Context): List<Map<String, Any>> {
        val side = 192
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        try {
            return choices.map { choice ->
                val icon = context.getDrawable(choice.resource) as AdaptiveIconDrawable
                drawPreview(icon, canvas, side)
                val output = ByteArrayOutputStream()
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output))
                mapOf(
                    "id" to choice.id, "zh" to choice.zh, "en" to choice.en,
                    "group" to choice.group, "preview" to output.toByteArray(),
                )
            }
        } finally {
            bitmap.recycle()
        }
    }
}
