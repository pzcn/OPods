package dev.pedroz.opods

import org.json.JSONObject

/** One monitor session, driven by actual device reports and monotonic deadlines. */
internal class SmartLive {
    private enum class Event(val priority: Int) {
        BATTERY(1), CASE(1), CONNECT(2), RETRY(2), WEAR(3), CONTROL(4),
        DISCONNECT(5), LOW(5), CASE_LOW(5), DROP(6),
    }
    private data class Notice(val chip: LiveChip, val event: Event, val until: Long)

    private var notice: Notice? = null
    private var english = NativeLanguage.english
    private var previous: LiveReadings? = null
    private var settled: LivePower? = null
    private var settleAt: Long? = null
    private var showCaseNext = false
    private var reconnecting = false
    private var settings: LiveOptions? = null
    private var lastThreshold: Int? = null
    private var hidden = false
    private val anchor = arrayOfNulls<Int>(2)
    private var low = false
    private var caseLow = false
    private var uneven = false
    private var splitBattery = false

    val nextUpdateAt: Long? get() = listOfNotNull(settleAt, notice?.until).minOrNull()

    private fun show(now: Long, chip: LiveChip, event: Event) {
        val current = notice
        if (current != null && current.event.priority > event.priority) return
        if (current?.chip == chip && event != Event.DROP) return
        showCaseNext = false
        notice = Notice(chip, event, now + settings!!.duration * 1000L)
    }

    private fun dismiss() {
        notice = null
        settleAt = null
        showCaseNext = false
    }

    private fun clear() {
        dismiss()
        settled = null
        anchor.fill(null)
        low = false
        caseLow = false
        uneven = false
        splitBattery = false
    }

    fun update(
        now: Long, phase: String, snapshot: JSONObject, options: LiveOptions,
        threshold: Int, visible: Boolean, ringSide: String? = null,
    ): LiveChip? {
        val old = previous
        val current = if (phase == "connected") LiveReadings.read(snapshot, ringSide) else null
        previous = current
        if (english != NativeLanguage.english) {
            english = NativeLanguage.english
            // Preserve alert deadlines and the battery interval across a language change.
            notice = notice?.let {
                val chip = when (it.event) {
                    Event.DROP -> LiveChip.DROP
                    Event.LOW -> current?.power?.lowChip(threshold)
                    Event.CASE_LOW -> current?.power?.lowCaseChip(threshold)
                    else -> null
                }
                chip?.let { translated -> it.copy(chip = translated) }
            }
        }
        if (current != null && lastThreshold != null && lastThreshold != threshold) {
            // Rebase only low-power alerts. Keep unrelated timers and the battery interval.
            baselineLow(current.power, threshold)
            if ((notice?.event == Event.LOW && !low) || (notice?.event == Event.CASE_LOW && !caseLow)) {
                notice = null
            }
        }
        lastThreshold = threshold
        val changed = settings != null && settings != options
        settings = options
        val resuming = hidden || changed
        hidden = !visible
        if (!visible || resuming) {
            // No queue of stale events when the screen wakes or the user leaves the app.
            if (changed || current == null || old == null) clear() else dismiss()
            reconnecting = false
            current?.power?.let { baseline(it, threshold, options) }
            if (!visible || current == null) return null
        }

        if (notice?.until?.let { now >= it } == true) {
            notice = null
            if (showCaseNext && current != null) {
                showCaseNext = false
                current.power.caseChip?.let { show(now, it, Event.CASE) }
            }
        }

        if (current == null) {
            if (old != null) {
                clear()
                reconnecting = phase == "reconnecting" && !old.power.docked
                if (reconnecting && options.enabled("disconnect"))
                    show(now, LiveChip(tr("连接中断", "Offline"), LiveIcon.ALERT), Event.DISCONNECT)
                else if (reconnecting && options.enabled("reconnect"))
                    show(now, LiveChip(tr("重连中", "Retry…")), Event.RETRY)
            } else if (reconnecting && phase == "connecting" && options.enabled("reconnect") &&
                notice?.event == Event.DISCONNECT) {
                notice = null
                show(now, LiveChip(tr("重连中", "Retry…")), Event.RETRY)
            }
            return notice?.chip
        }

        val power = current.power
        if (old == null && reconnecting) notice = null
        if (!resuming && old?.power != power) {
            // Left/right battery and wearing reports arrive separately. Settle only
            // those readings, never delay a confirmed button action.
            settleAt = now + 800
        }
        if (settleAt?.let { now >= it } == true) {
            settleAt = null
            onPower(now, power, threshold, options)
            settled = power
            reconnecting = false
        }
        if (old != null && !resuming) {
            current.change(old, snapshot, options)?.let { show(now, LiveChip(it), Event.CONTROL) }
            if (current.dropSeq > old.dropSeq && options.enabled("drop"))
                show(now, LiveChip.DROP, Event.DROP)
        }
        if (notice?.event == Event.DROP) return notice?.chip
        val phone = current.findPhone && options.enabled("findPhone")
        val buds = current.findBuds && options.enabled("findBuds")
        if (phone && buds) return LiveChip(tr("双端响铃", "Both"), LiveIcon.RING)
        if (phone) return LiveChip(tr("手机响铃", "Phone"), LiveIcon.RING)
        if (buds) return LiveChip(tr("耳机响铃", "Earbuds"), LiveIcon.RING)
        notice?.let { return it.chip }

        val stable = settled ?: return null
        if (options.pin == "off" || (options.pin == "worn" && stable.worn == 0)) return null
        return when (options.content) {
            "icon" -> LiveChip("")
            "anc" -> current.noise()?.let { LiveChip(it) } ?: stable.battery(splitBattery)
            else -> stable.battery(splitBattery)
        }
    }

    // Presentation is independent of the optional gap reminder. A fluctuating
    // 9/10 point gap should not alternate between a pair and a percentage.
    private fun updateBatteryLayout(power: LivePower) {
        val gap = power.gap ?: 0
        splitBattery = gap >= 10 || (splitBattery && gap >= 8)
    }

    private fun baseline(power: LivePower, threshold: Int, options: LiveOptions) {
        updateBatteryLayout(power)
        batteryChanged(power, options.step)
        settled = power
        baselineLow(power, threshold)
        uneven = options.gap > 0 && (power.gap ?: 0) >= options.gap
    }

    private fun baselineLow(power: LivePower, threshold: Int) {
        low = power.lowChip(threshold) != null
        caseLow = power.lowCaseChip(threshold) != null
    }

    // Keep the drop interval across screen locks. Crossings that happen while
    // hidden advance the baseline silently, so they never replay on unlock.
    private fun batteryChanged(power: LivePower, step: Int): Boolean {
        var changed = false
        for ((index, bud) in listOf(power.left, power.right).withIndex()) {
            val pct = bud.percent ?: continue
            val ref = anchor[index]
            val relevant = power.sides and (1 shl index) != 0
            if (ref == null || !relevant || settled?.sides != power.sides || (bud.charging && step != 1)) {
                anchor[index] = pct
            } else if ((step == 1 && pct != ref) || (step > 1 && ref - pct >= step)) {
                anchor[index] = pct
                changed = true
            }
        }
        return changed
    }

    private fun onPower(now: Long, power: LivePower, threshold: Int, options: LiveOptions) {
        val before = settled
        updateBatteryLayout(power)
        val battery = power.battery(splitBattery)
        // A change of wearing side or closing the case can invalidate a
        // visible reading. Refresh it without restarting its countdown.
        notice?.let { current ->
            val chip = when (current.event) {
                Event.BATTERY, Event.CONNECT -> battery
                Event.CASE -> power.caseChip
                Event.LOW -> power.lowChip(threshold)
                Event.CASE_LOW -> power.lowCaseChip(threshold)
                else -> current.chip
            }
            notice = chip?.let { current.copy(chip = it) }
        }
        if (before == null) {
            if (reconnecting && options.enabled("reconnect")) {
                show(now, LiveChip(tr("已重连", "Back")), Event.RETRY)
            } else if (!reconnecting && options.enabled("connect")) {
                show(now, battery ?: LiveChip(tr("已连接", "Online")), Event.CONNECT)
            }
        }
        if (power.caseChip == null) showCaseNext = false
        if (!reconnecting && options.enabled("caseBattery") && before?.caseChip == null) {
            power.caseChip?.let {
                if (notice?.event == Event.CONNECT) showCaseNext = true
                else show(now, it, Event.CASE)
            }
        }
        if (before != null) {
            if (power.docked && !before.docked && options.enabled("dock"))
                show(now, LiveChip(tr("已入盒", "In case"), LiveIcon.CASE), Event.WEAR)
            else if (power.worn != before.worn && options.enabled("wear") && !power.docked &&
                (before.left.wear != null || before.right.wear != null)) {
                val chip = when (power.worn) {
                    1 -> battery ?: LiveChip(tr("已佩戴", "Worn"), LiveIcon.LEFT)
                    2 -> battery ?: LiveChip(tr("已佩戴", "Worn"), LiveIcon.RIGHT)
                    3 -> LiveChip(tr("双耳佩戴", "Both in"))
                    else -> LiveChip(tr("已摘下", "Off"))
                }
                show(now, chip, Event.WEAR)
            }
            fun charge(a: LivePart, b: LivePart, name: String) {
                if (a.percent == null || b.percent == null) return
                if (a.charging && a.percent < 100 && b.percent == 100 && options.enabled("chargeFull")) {
                    show(now, LiveChip(tr("${name}充满", "$name ✓"), LiveIcon.CHARGING), Event.WEAR)
                } else if (!a.charging && b.charging && options.enabled("chargeStart")) {
                    show(now, LiveChip(tr("${name}充电", name), LiveIcon.CHARGING), Event.WEAR)
                }
            }
            if (power.worn == 0) {
                val both = power.left.charging && power.right.charging
                val full = power.left.percent == 100 && power.right.percent == 100
                val pair = tr("双耳", "Both")
                charge(before.left, power.left, if (full || both && power.left.percent != 100) pair else tr("左耳", "L"))
                charge(before.right, power.right, if (full || both && power.right.percent != 100) pair else tr("右耳", "R"))
            }
            charge(before.box, power.box, tr("盒", "Case"))
        }

        if (batteryChanged(power, options.step)) battery?.let { show(now, it, Event.BATTERY) }
        power.gap?.let {
            if (options.gap > 0 && it >= options.gap && !uneven) {
                power.battery(showBoth = true)?.let { chip -> show(now, chip, Event.BATTERY) }
                uneven = true
            } else if (it < options.gap - 2) uneven = false
        }

        val casePercent = power.box.percent
        if (casePercent != null) {
            if (!caseLow && options.enabled("caseLow")) {
                power.lowCaseChip(threshold)?.let {
                    show(now, it, Event.CASE_LOW)
                    caseLow = true
                }
            }
            if (casePercent > threshold + 2) caseLow = false
        }
        val warning = power.lowChip(threshold)
        if (warning != null && !low && options.enabled("low")) {
            show(now, warning, Event.LOW)
            low = true
        }
        if (power.lowChip(threshold + 2) == null && battery != null) low = false
    }
}
