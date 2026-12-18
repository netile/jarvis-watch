package se.jarvis.wear

import androidx.test.core.app.ActivityScenario
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import android.os.Looper
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w227dp-h227dp-round-watch-xhdpi")
class MainActivityLaunchTest {
    @Test
    fun startsAndStaysUp() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            repeat(30) { shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(100)) }
            scenario.onActivity { check(!it.isFinishing) }
        }
    }
}
