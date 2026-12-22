package dev.pedroz.opods

internal object MagicOsCompat {
    fun needsBackLayoutRefresh(manufacturer: String, sdk: Int): Boolean =
        sdk in 36..37 && manufacturer.equals("HONOR", ignoreCase = true)

    // HONOR exposes this field in Configuration.toString() without a public getter.
    private val weightScale = Regex("""(?:^|[\s{,])fontWeightScale\s*[:=]\s*([+-]?\d+)(?=$|[\s},])""")

    fun fontWeightScale(configuration: String): Int? =
        weightScale.find(configuration)?.groupValues?.get(1)?.toIntOrNull()
}
