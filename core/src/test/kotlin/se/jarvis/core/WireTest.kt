package se.jarvis.core

import org.junit.Assert.assertEquals
import org.junit.Test

class WireTest {
    @Test
    fun requestRoundTrips() {
        val request = AskRequest(id = "1", text = "Hur långt är det till månen?")
        assertEquals(request, Wire.decodeRequest(Wire.encode(request)))
    }

    @Test
    fun responseRoundTrips() {
        val response = AskResponse(id = "1", text = "Ungefär 384 000 km.", error = false)
        assertEquals(response, Wire.decodeResponse(Wire.encode(response)))
    }
}

class ReminderWireTest {
    @Test
    fun remindersRoundTrip() {
        val reminders = listOf(Reminder(1, "Ring tandläkaren", 1_766_044_800_000), Reminder(2, "Köp mjölk", 1_766_048_400_000, done = true))
        assertEquals(reminders, ReminderWire.decode(ReminderWire.encode(reminders)))
    }
}
