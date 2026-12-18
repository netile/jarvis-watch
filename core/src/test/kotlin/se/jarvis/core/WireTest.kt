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
