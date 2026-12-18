package se.jarvis.wear

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.InetSocketAddress

class DirectClaudeTest {
    private val requests = mutableListOf<String>()
    private val headers = mutableListOf<Map<String, String>>()
    private var status = 200
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/v1/messages") { ex ->
            requests += ex.requestBody.readBytes().decodeToString()
            headers += ex.requestHeaders.mapValues { it.value.first() }.mapKeys { it.key.lowercase() }
            val reply = if (status == 200) {
                """{"content":[{"type":"thinking","thinking":"","signature":"sig${requests.size}"},{"type":"text","text":"Svar ${requests.size}"}],"stop_reason":"end_turn"}"""
            } else {
                """{"type":"error","error":{"type":"authentication_error","message":"bad"}}"""
            }
            val bytes = reply.toByteArray()
            ex.sendResponseHeaders(status, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        start()
    }
    private val claude = DirectClaude("sk-test", baseUrl = "http://127.0.0.1:${server.address.port}")

    @After fun stop() = server.stop(0)

    @Test fun asksAndKeepsTheConversation() {
        assertEquals("Svar 1", claude.ask("Hej"))
        assertEquals("Svar 2", claude.ask("Och sen?"))

        val first = Json.parseToJsonElement(requests[0]).jsonObject
        assertEquals("claude-opus-5-5", first["model"]!!.jsonPrimitive.content)
        assertEquals("default", first["fallbacks"]!!.jsonPrimitive.content)
        assertEquals("low", first["output_config"]!!.jsonObject["effort"]!!.jsonPrimitive.content)
        assertEquals("sk-test", headers[0]["x-api-key"])
        assertEquals("server-side-fallback-2026-07-01", headers[0]["anthropic-beta"])

        // The second request carries the first exchange unchanged, thinking block included.
        val messages = Json.parseToJsonElement(requests[1]).jsonObject["messages"]!!.jsonArray
        assertEquals(listOf("user", "assistant", "user"), messages.map { it.jsonObject["role"]!!.jsonPrimitive.content })
        assertEquals("sig1", messages[1].jsonObject["content"]!!.jsonArray[0].jsonObject["signature"]!!.jsonPrimitive.content)
    }

    @Test fun badKeyGivesAClearMessage() {
        status = 401
        assertEquals("API-nyckeln fungerar inte. Lägg in den på nytt.", claude.ask("Hej"))
    }
}
