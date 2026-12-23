package io.pixdroid.modes

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

private class FakeSignals(
    override val car: Boolean = false,
    override val bluetoothDevices: List<String> = emptyList(),
    private val speed: Double? = null,
    override val samsungActive: List<String> = emptyList(),
    override val doNotDisturb: Boolean = false,
    override val charging: Boolean = false,
    override val headphones: Boolean = false,
    override val minuteOfDay: Int = 12 * 60,
) : Signals {
    var speedReads = 0
    override val speedKmh: Double?
        get() {
            speedReads++
            return speed
        }
}

class ModeEvaluatorTest {
    private val driving = DEFAULT_MODES.first().copy(auto = true)

    private fun picks(s: Signals) = ModeEvaluator.pick(listOf(driving), ModeEvaluator.AUTO, s)?.name

    @Test
    fun androidAutoAndMovingIsDriving() {
        assertEquals("Driving", picks(FakeSignals(car = true, speed = 40.0)))
    }

    @Test
    fun carBluetoothAndMovingIsDriving() {
        assertEquals("Driving", picks(FakeSignals(bluetoothDevices = listOf("My Car Audio"), speed = 40.0)))
    }

    @Test
    fun walkingSpeedOrNoFixIsNotDriving() {
        assertNull(picks(FakeSignals(car = true, speed = 5.0)))
        assertNull(picks(FakeSignals(car = true, speed = null)))
    }

    @Test
    fun speedIsNotReadWhenTheRestAlreadyFails() {
        val s = FakeSignals(speed = 80.0)
        assertNull(picks(s))
        assertEquals(0, s.speedReads)
    }

    @Test
    fun samsungModeByName() {
        val c = Condition(ConditionType.SAMSUNG, "exercise")
        assertTrue(ModeEvaluator.matches(c, FakeSignals(samsungActive = listOf("Exercise mode is on"))))
        assertFalse(ModeEvaluator.matches(c, FakeSignals()))
    }

    @Test
    fun timeWindowCrossesMidnight() {
        assertTrue(ModeEvaluator.inWindow("22:00-06:30", 23 * 60))
        assertTrue(ModeEvaluator.inWindow("22:00-06:30", 60))
        assertFalse(ModeEvaluator.inWindow("22:00-06:30", 12 * 60))
        assertFalse(ModeEvaluator.inWindow("nonsense", 0))
    }

    @Test
    fun anyOfAndEmptyRules() {
        val any = Rule(matchAll = false, conditions = listOf(Condition(ConditionType.DND), Condition(ConditionType.CHARGING)))
        assertTrue(ModeEvaluator.matches(any, FakeSignals(charging = true)))
        assertFalse(ModeEvaluator.matches(Rule(), FakeSignals(charging = true)))
    }

    @Test
    fun manualChoiceWinsAndModesSurviveSaving() {
        val s = FakeSignals()
        assertEquals("Workout", ModeEvaluator.pick(DEFAULT_MODES, "workout", s)?.name)
        assertNull(ModeEvaluator.pick(listOf(driving), ModeEvaluator.OFF, FakeSignals(car = true, speed = 50.0)))
        assertEquals(DEFAULT_MODES, ModeStore.decode(ModeStore.encode(DEFAULT_MODES)))
    }
}
