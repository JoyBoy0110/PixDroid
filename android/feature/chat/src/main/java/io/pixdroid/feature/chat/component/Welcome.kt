package io.pixdroid.feature.chat.component

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import io.pixdroid.feature.chat.DayPart
import io.pixdroid.feature.chat.R
import io.pixdroid.feature.chat.dayPartOf
import java.util.Calendar

/** "Good evening, Naor!" – the time-of-day greeting, with the name when the user set one. */
@Composable
fun greetingText(name: String, hour: Int = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)): String {
    val base = stringResource(
        when (dayPartOf(hour)) {
            DayPart.MORNING -> R.string.greet_morning
            DayPart.AFTERNOON -> R.string.greet_afternoon
            DayPart.EVENING -> R.string.greet_evening
            DayPart.NIGHT -> R.string.greet_night
        }
    )
    return if (name.isBlank()) stringResource(R.string.greet_no_name, base) else stringResource(R.string.greet_with_name, base, name.trim())
}

@Composable
fun welcomeBackText(name: String): String = greetingText(name) + "\n" + stringResource(R.string.welcome_back_sub)
