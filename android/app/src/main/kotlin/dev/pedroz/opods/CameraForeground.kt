package dev.pedroz.opods

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.MediaStore

/** Require a camera launcher. An app offering only an attachment or image picker does not qualify. */
@Suppress("DEPRECATION")
internal fun Context.cameraPackages(): Set<String> = try {
    packageManager.queryIntentActivities(
        Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), PackageManager.MATCH_DEFAULT_ONLY,
    ).mapNotNullTo(mutableSetOf()) { match ->
        val activity = match.activityInfo ?: return@mapNotNullTo null
        activity.packageName?.takeIf {
            it.isNotBlank() && it != packageName && activity.enabled && activity.exported &&
                activity.applicationInfo?.enabled == true
        }
    }
} catch (_: RuntimeException) {
    emptySet()
}

// Only the current focus is needed. The command is fixed and never contains a package name or user input.
internal const val FOCUS_QUERY = "/system/bin/dumpsys -t 1 window 2>/dev/null | " +
    "/system/bin/grep -E -m 2 '^[[:space:]]*mCurrentFocus[[:space:]]*='"
internal const val FOCUS_TIMEOUT_MS = 1_500L

private val focusWindow = Regex(
    """mCurrentFocus\s*=\s*Window\{[0-9a-fA-F]+\s+u\d+\s+([a-zA-Z]\w*(?:\.[a-zA-Z]\w*)+)/[\w.$]+\}""",
)

// Multiple displays, a system dialog, a missing focus or an unknown OEM format must fail closed.
internal fun focusedPackage(lines: List<String>): String? {
    val line = lines.singleOrNull()?.trim() ?: return null
    return focusWindow.matchEntire(line)?.groupValues?.get(1)
}
