package se.jarvis.mobile

import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import se.jarvis.core.Reminder
import java.time.ZoneId
import java.time.ZonedDateTime

/** Renders the phone app's main screen at roughly Galaxy S26 Ultra size. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w412dp-h915dp-xxhdpi")
class PhoneScreenshots {
    @get:Rule val compose = createComposeRule()

    @Test
    fun home() {
        val zone = ZoneId.of("Europe/Stockholm")
        compose.setContent {
            PhoneApp(
                hasKeyInitially = true,
                reminders = listOf(
                    Reminder(1, "Ring tandläkaren", ZonedDateTime.of(2026, 12, 19, 9, 0, 0, 0, zone).toInstant().toEpochMilli()),
                    Reminder(2, "Hämta paketet", ZonedDateTime.of(2026, 12, 19, 16, 30, 0, 0, zone).toInstant().toEpochMilli()),
                ),
                onSaveKey = {},
                onClearKey = {},
                onDeleteReminder = {},
                ask = { "" },
                zone = zone,
            )
        }
        compose.onNode(isRoot()).captureRoboImage("screenshots/phone-1-home.png")
    }
}
