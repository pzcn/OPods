package dev.pedroz.opods

// These are the catalog's modeType values. Protocol bit positions are handled in Rust.
internal val ancLevels = listOf(3, 8, 4, 7)
internal val adaptiveLevels = listOf(11, 12, 13)
internal val transparencyModes = listOf(2, 6)

internal fun noiseFamily(mode: Int) = when (mode) {
    in ancLevels -> 5
    in adaptiveLevels -> 10
    in transparencyModes -> 2
    else -> mode
}

// A group command lets the earbuds recall the last variant. Fall back to a specific
// level only when the device exposes levels without that group command.
internal fun noiseTarget(group: Int, options: List<Int>, lastLevel: Int? = null): Int? = when {
    !isKnownNoiseMode(group) -> null
    group in options -> group
    lastLevel != null && lastLevel in options && noiseFamily(lastLevel) == group -> lastLevel
    group == 5 -> listOf(7, 4, 8, 3).firstOrNull(options::contains)
    group == 10 -> listOf(12, 11, 13).firstOrNull(options::contains)
    group == 2 -> 6.takeIf(options::contains)
    else -> null
}
