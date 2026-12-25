package io.pixdroid.modes

/** What the phone reports right now. Implementations should read each signal only when asked. */
interface Signals {
    val car: Boolean
    val bluetoothDevices: List<String>
    /** Null when there is no fresh location fix. */
    val speedKmh: Double?
    val samsungActive: List<String>
    val doNotDisturb: Boolean
    val charging: Boolean
    val headphones: Boolean
    /** Minutes since midnight, local time. */
    val minuteOfDay: Int
}

object ModeEvaluator {
    fun matches(condition: Condition, s: Signals): Boolean {
        val value = condition.value.trim()
        return when (condition.type) {
            ConditionType.CAR -> s.car
            ConditionType.BLUETOOTH -> value.isNotEmpty() && s.bluetoothDevices.any { it.contains(value, ignoreCase = true) }
            ConditionType.SPEED_ABOVE -> value.toDoubleOrNull()?.let { limit -> (s.speedKmh ?: 0.0) > limit } == true
            ConditionType.SPEED_BELOW -> value.toDoubleOrNull()?.let { limit -> (s.speedKmh ?: 0.0) < limit } == true
            ConditionType.SAMSUNG -> value.isNotEmpty() && s.samsungActive.any { it.contains(value, ignoreCase = true) }
            ConditionType.DND -> s.doNotDisturb
            ConditionType.CHARGING -> s.charging
            ConditionType.HEADPHONES -> s.headphones
            ConditionType.TIME -> inWindow(value, s.minuteOfDay)
        }
    }

    /** "22:00-06:30" crosses midnight. The end minute is not included. */
    fun inWindow(window: String, minute: Int): Boolean {
        val parts = window.split('-').mapNotNull { parseMinute(it) }
        if (parts.size != 2) return false
        val (from, to) = parts
        return if (from <= to) minute in from until to else minute >= from || minute < to
    }

    private fun parseMinute(text: String): Int? {
        val (h, m) = text.trim().split(':').takeIf { it.size == 2 } ?: return null
        val hour = h.toIntOrNull()?.takeIf { it in 0..23 } ?: return null
        val min = m.toIntOrNull()?.takeIf { it in 0..59 } ?: return null
        return hour * 60 + min
    }

    fun matches(rule: Rule, s: Signals): Boolean {
        if (rule.isEmpty) return false
        val checks = rule.conditions.map { c -> isSpeed(c) to { matches(c, s) } }.toMutableList()
        if (rule.anyGroup.isNotEmpty()) {
            checks += rule.anyGroup.any(::isSpeed) to { rule.anyGroup.sortedBy(::isSpeed).any { matches(it, s) } }
        }
        // Speed needs GPS, so it is asked last and only if the rest has not decided already.
        val ordered = checks.sortedBy { it.first }.map { it.second }
        return if (rule.matchAll) ordered.all { it() } else ordered.any { it() }
    }

    private fun isSpeed(c: Condition) = c.type == ConditionType.SPEED_ABOVE || c.type == ConditionType.SPEED_BELOW

    /** [manual] is [AUTO], [OFF] or a mode id and always wins; otherwise the first matching mode. */
    fun pick(modes: List<Mode>, manual: String, s: Signals): Mode? = when (manual) {
        OFF -> null
        AUTO -> modes.firstOrNull { it.auto && matches(it.rule, s) }
        else -> modes.firstOrNull { it.id == manual }
    }

    fun whyNone(modes: List<Mode>, manual: String): String = when {
        manual == OFF -> "off"
        manual == AUTO && modes.none { it.auto } -> "no_auto"
        else -> "no_match"
    }

    const val AUTO = "auto"
    const val OFF = "off"
}
