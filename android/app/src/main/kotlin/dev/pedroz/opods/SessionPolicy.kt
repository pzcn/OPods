package dev.pedroz.opods

internal object SessionPolicy {
    fun allowAuto(target: String, selected: String?, enabled: Boolean, busy: Boolean,
                  onLaunch: Boolean = false) =
        (onLaunch || enabled) && !busy && target.isNotBlank() && target.equals(selected, true)

    fun playing(address: String?, status: String, outputs: Set<String>) =
        status == "connected" && address != null && outputs.any { it.equals(address, true) }
}
