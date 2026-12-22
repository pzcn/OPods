package dev.pedroz.opods

import org.json.JSONObject

// Existing metadata contains Chinese diagnostics and color names. Translate the
// outgoing copy only, so changing languages never invalidates cached artwork.
internal object ArtworkText {
    private val colors = mapOf(
        "白色" to "White", "黑色" to "Black", "灰色" to "Gray", "银色" to "Silver",
        "蓝色" to "Blue", "绿色" to "Green", "金色" to "Gold", "粉色" to "Pink",
        "紫色" to "Purple", "红色" to "Red", "黄色" to "Yellow", "青绿" to "Teal",
        "玫瑰粉" to "Rose", "薄荷绿" to "Mint", "橙色" to "Orange", "冰川蓝" to "Glacier Blue",
        "禅意绿" to "Zen Green", "翠雾绿" to "Misty Green", "大理石白" to "Marble White",
        "鹅卵石灰" to "Pebble Gray", "绯红" to "Crimson", "风暴灰" to "Storm Gray",
        "高光金" to "Glossy Gold", "和声灰" to "Harmony Gray", "极地白" to "Polar White",
        "极光蓝" to "Aura Blue", "爵士绿" to "Jazz Green", "蓝宝石" to "Sapphire",
        "乐动白" to "Melody White", "雷霆灰" to "Thunder Gray", "亮面白" to "Glossy White",
        "玛瑙蓝" to "Agate Blue", "米白" to "Ivory", "磨砂黑" to "Matte Black",
        "魔力黑" to "Magic Black", "暮光粉" to "Twilight Pink", "乔木绿" to "Forest Green",
        "晴海蓝" to "Ocean Blue", "晴空蓝" to "Sky Blue", "日落橙" to "Sunset Orange",
        "柔玉绿" to "Jade Green", "森海绿" to "Sea Green", "闪电白" to "Lightning White",
        "深空灰" to "Space Gray", "深邃黑" to "Deep Black", "声动红" to "Sonic Red",
        "钛影灰" to "Titanium Gray", "炭灰黑" to "Ash Black", "午夜黑" to "Midnight Black",
        "雾影灰" to "Misty Gray", "香槟金" to "Champagne Gold", "星澜青" to "Astral Teal",
        "星耀黑" to "Stellar Black", "星耀灰" to "Radiant Gray", "星夜黑" to "Starry Black",
        "鸦羽黑" to "Raven Black", "雅黑" to "Classic Black", "岩板黑" to "Slate Black",
        "曜石黑" to "Obsidian Black", "月光白" to "Moonlight White", "月光银" to "Moonlight Silver",
        "云雾白" to "Cloud White", "珍珠白" to "Pearl White",
    )

    private val messages = mapOf(
        "欢律云端" to "HeyMelody cloud", "欢律资源包" to "HeyMelody assets",
        "官方图源" to "Official artwork", "自定义图片" to "Custom image",
        "官网配色图" to "Official color image", "官网配色列表" to "Official color list",
        "自定义清单" to "Custom manifest", "图片内容无效" to "Invalid image",
        "清单没有这个型号" to "Model missing from manifest",
        "清单没有这个配色" to "Color missing from manifest",
        "没有有效的 HTTPS 图片地址" to "No valid HTTPS image URL",
        "清单格式错误" to "Invalid manifest", "未匹配到该型号" to "No matching model",
        "地址无效" to "Invalid URL", "重定向地址无效" to "Invalid redirect",
        "文件过大" to "File too large", "连接或读取超时" to "Connection or read timed out",
        "域名解析失败" to "DNS lookup failed", "TLS 连接失败" to "TLS connection failed",
        "读取图片地址表 失败" to "Failed to read the artwork index",
        "解析或下载图片 失败" to "Failed to load the image",
        "写入图片缓存 失败" to "Failed to cache the image",
        "响应格式错误" to "Invalid response", "响应型号不匹配" to "Model mismatch",
        "下载地址不受信任" to "Untrusted download URL", "缺少有效校验摘要" to "No valid checksum",
        "模型或配色不匹配" to "Model or color mismatch", "未收录" to "Not listed",
        "摘要校验失败" to "Checksum mismatch", "不含有效静图" to "No valid still image",
        "图片解码失败" to "Image decoding failed", "响应过大" to "Response too large",
        "下载地址无效" to "Invalid download URL",
    )

    private fun message(value: String) = value.split(" · ").joinToString(" · ") { part ->
        when {
            part.startsWith("业务码 ") -> "Service code " + part.substringAfter(' ')
            part.startsWith("匹配到 ") -> {
                val n = part.substringAfter(' ').substringBefore(' ')
                if (n == "1") "1 image found" else "$n images found"
            }
            else -> messages[part] ?: part
        }
    }

    private fun JSONObject.color(key: String) {
        val raw = opt(key) as? String ?: return
        val name = colors[raw] ?: if (raw.startsWith("配色 ")) "Color " + raw.substringAfter(' ') else return
        put(key, name)
    }

    fun translate(entry: JSONObject) {
        entry.color("colorName")
        entry.optJSONArray("choices")?.let { choices ->
            for (i in 0 until choices.length()) choices.optJSONObject(i)?.color("name")
        }
        (entry.opt("localError") as? String)?.let { entry.put("localError", message(it)) }
        entry.optJSONArray("attempts")?.let { attempts ->
            for (i in 0 until attempts.length()) {
                val attempt = attempts.optJSONObject(i) ?: continue
                (attempt.opt("kind") as? String)?.let { attempt.put("kind", message(it)) }
                (attempt.opt("result") as? String)?.let { attempt.put("result", message(it)) }
            }
        }
    }
}
