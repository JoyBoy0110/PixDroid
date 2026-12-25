package io.pixdroid.modes

import io.pixdroid.core.data.remote.dto.WsMode
import kotlinx.serialization.Serializable

@Serializable
enum class ConditionType { CAR, BLUETOOTH, SPEED_ABOVE, SPEED_BELOW, SAMSUNG, DND, CHARGING, HEADPHONES, TIME }

/** [value] holds the device name, Samsung mode name, speed in km/h or "HH:MM-HH:MM". */
@Serializable
data class Condition(val type: ConditionType, val value: String = "")

/**
 * A rule like a Samsung routine's "if". [conditions] are combined with "all of" or "any of";
 * [anyGroup], when not empty, counts as one more condition that is true if any of its own are.
 */
@Serializable
data class Rule(
    val matchAll: Boolean = true,
    val conditions: List<Condition> = emptyList(),
    val anyGroup: List<Condition> = emptyList(),
) {
    val isEmpty: Boolean get() = conditions.isEmpty() && anyGroup.isEmpty()
}

@Serializable
data class Mode(
    val id: String,
    val name: String,
    val auto: Boolean = false,
    val rule: Rule = Rule(),
    val readAloud: Boolean = false,
    val screenFree: Boolean = false,
    val tone: String = "",
    val off: List<String> = emptyList(),
    val model: String = "",
    val length: String = "",
) {
    fun toWire() = WsMode(
        name = name,
        screenFree = screenFree.takeIf { it },
        tone = tone.trim().ifEmpty { null },
        off = off.ifEmpty { null },
        model = model.trim().ifEmpty { null },
        length = length.ifEmpty { null },
    )
}

/** Both switch on automatically. Workout also needs a Samsung routine that opens its shortcut. */
val DEFAULT_MODES = listOf(
    Mode(
        id = "driving",
        name = "Driving",
        auto = true,
        rule = Rule(
            matchAll = false,
            conditions = listOf(Condition(ConditionType.CAR), Condition(ConditionType.BLUETOOTH, "car")),
        ),
        readAloud = true,
        screenFree = true,
        length = "shorter",
    ),
    Mode(
        id = "workout",
        name = "Workout",
        auto = true,
        rule = Rule(conditions = listOf(Condition(ConditionType.SAMSUNG, "Exercise"))),
        tone = "Act as a professional fitness coach. Search for current guidance before advising, " +
            "then give structured, specific advice and point out risks to form and recovery.",
    ),
)

/** Saved modes still exactly as shipped before 4.0.3 get today's defaults; edited ones are kept. */
fun upgradeModes(saved: List<Mode>): List<Mode> = saved.map { mode ->
    val new = DEFAULT_MODES.find { it.id == mode.id } ?: return@map mode
    val old = if (mode.id == "driving") {
        new.copy(
            auto = false,
            rule = Rule(
                conditions = listOf(Condition(ConditionType.SPEED_ABOVE, "10")),
                anyGroup = listOf(Condition(ConditionType.CAR), Condition(ConditionType.BLUETOOTH, "car")),
            ),
        )
    } else {
        new.copy(auto = false)
    }
    if (mode == old) new else mode
}
