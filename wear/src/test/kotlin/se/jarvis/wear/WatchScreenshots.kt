package se.jarvis.wear

import androidx.compose.ui.test.junit4.createComposeRule
import com.github.takahirom.roborazzi.captureRoboImage
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import se.jarvis.core.EmailDraft
import se.jarvis.core.Reminder
import java.time.ZoneId
import java.time.ZonedDateTime

/** Renders the watch screens at Galaxy Watch Ultra size (480 x 480 px, round). */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w227dp-h227dp-round-watch-xhdpi")
class WatchScreenshots {
    @get:Rule val compose = createComposeRule()

    private val zone = ZoneId.of("Europe/Stockholm")

    private fun shoot(name: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        compose.setContent { WatchTheme(content) }
        compose.onRoot().captureRoboImage("screenshots/watch-$name.png")
    }

    @Test fun home() = shoot("1-home") { AskScreen(AskState.Idle, onAsk = {}, onShowReminders = {}, wakeWordOn = true) }

    @Test fun listening() = shoot("2-listening") { AskScreen(AskState.Listening, onAsk = {}, onShowReminders = {}, level = 0.8f) }

    @Test fun options() {
        compose.setContent {
            WatchTheme {
                AskScreen(AskState.Idle, onAsk = {}, onShowReminders = {}, wakeWordOn = true)
            }
        }
        compose.onRoot().performTouchInput { swipeUp(startY = bottom - 10f, endY = top + 10f) }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("screenshots/watch-1b-options.png")
    }

    /** Frames of the listening animation, for a preview GIF. Run with -Pframes=true. */
    @Test fun listeningFrames() {
        if (System.getProperty("frames") != "true") return
        compose.mainClock.autoAdvance = false
        val level = androidx.compose.runtime.mutableFloatStateOf(0f)
        compose.setContent { WatchTheme { AskScreen(AskState.Listening, onAsk = {}, onShowReminders = {}, level = level.floatValue) } }
        repeat(36) { i ->
            // Pretend someone speaks: two bursts of loudness.
            level.floatValue = (kotlin.math.sin(i / 36.0 * 2 * Math.PI * 2).let { it * it }).toFloat()
            compose.mainClock.advanceTimeBy(66)
            compose.onRoot().captureRoboImage("build/frames/listening-%02d.png".format(i))
        }
    }

    @Test fun thinking() = shoot("2b-thinking") { AskScreen(AskState.Thinking("Hur långt är det till månen?"), onAsk = {}, onShowReminders = {}) }

    @Test fun answer() = shoot("3-answer") {
        AskScreen(
            AskState.Answered(
                question = "Hur långt är det till månen?",
                answer = "I genomsnitt ungefär 384 000 kilometer.",
                error = false,
            ),
            onAsk = {},
            onShowReminders = {},
        )
    }

    private val draft = AskState.Answered(
        question = "Mejla Anna att vi ses klockan 18",
        answer = "",
        error = false,
        draft = EmailDraft("1", "Anna", "anna@exempel.se", "Middag ikväll", "Hej Anna! Vi ses klockan 18."),
    )

    @Test fun emailDraft() = shoot("5-email") { AskScreen(draft, onAsk = {}, onShowReminders = {}) }

    @Test fun emailDraftSend() {
        val pressed = mutableListOf<Boolean>()
        compose.setContent { WatchTheme { AskScreen(draft, onAsk = {}, onShowReminders = {}, onAnswerDraft = { _, send -> pressed += send }) } }
        compose.onRoot().performTouchInput { swipeUp(startY = bottom - 10f, endY = top + 10f) }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("screenshots/watch-5b-email-send.png")
        compose.onNodeWithText("SKICKA").performClick()
        assertEquals(listOf(true), pressed)
    }

    @Test fun reminders() = shoot("4-reminders") {
        RemindersScreen(
            reminders = listOf(
                Reminder(1, "Ring tandläkaren", ZonedDateTime.of(2026, 12, 19, 9, 0, 0, 0, zone).toInstant().toEpochMilli()),
                Reminder(2, "Hämta paketet", ZonedDateTime.of(2026, 12, 19, 16, 30, 0, 0, zone).toInstant().toEpochMilli()),
            ),
            zone = zone,
        )
    }
}

private fun androidx.compose.ui.test.junit4.ComposeContentTestRule.onRoot() =
    onNode(androidx.compose.ui.test.isRoot())
