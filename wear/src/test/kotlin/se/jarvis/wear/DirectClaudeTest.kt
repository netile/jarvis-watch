package se.jarvis.wear

import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import se.jarvis.core.EmailAccount
import se.jarvis.core.EmailDesk
import se.jarvis.core.EmailDraft
import se.jarvis.core.SavedContacts
import java.net.InetSocketAddress

class DirectClaudeTest {
    private val requests = mutableListOf<String>()
    private val headers = mutableListOf<Map<String, String>>()
    private var status = 200
    private val scripted = ArrayDeque<String>()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        createContext("/v1/messages") { ex ->
            requests += ex.requestBody.readBytes().decodeToString()
            headers += ex.requestHeaders.mapValues { it.value.first() }.mapKeys { it.key.lowercase() }
            val reply = if (scripted.isNotEmpty()) {
                scripted.removeFirst()
            } else if (status == 200) {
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
    private var account: EmailAccount? = null
    private val delivered = mutableListOf<EmailDraft>()
    private var savedJson: String? = """[{"name":"Anna Svensson","address":"anna@exempel.se"}]"""
    private val contacts = SavedContacts({ savedJson }, { savedJson = it })
    private val desk = EmailDesk({ account }, contacts, deliver = { _, draft -> delivered += draft })
    private val claude = DirectClaude("sk-test", desk, contacts, baseUrl = "http://127.0.0.1:${server.address.port}")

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

    private fun toolUse(name: String, input: String) =
        """{"content":[{"type":"tool_use","id":"tu_$name","name":"$name","input":$input}],"stop_reason":"tool_use"}"""

    private fun toolResult(request: Int) = Json.parseToJsonElement(requests[request]).jsonObject["messages"]!!.jsonArray.last()
        .jsonObject["content"]!!.jsonArray[0].jsonObject

    private val draftCall = toolUse("draft_email", """{"to":"anna@exempel.se","name":"Anna","subject":"Middag","body":"Hej! Ses kl. 18."}""")

    @Test fun emailIsWrittenShownAndSentOnlyAfterAYes() {
        account = EmailAccount.create("wilma@exempel.se", "x", "smtp.exempel.se")
        scripted += toolUse("find_contact", """{"name":"anna"}""")
        scripted += draftCall
        assertEquals("Svar 3", claude.ask("Mejla Anna att vi ses klockan 18"))
        assertEquals("Anna Svensson: anna@exempel.se", toolResult(1)["content"]!!.jsonPrimitive.content)
        assertEquals("anna@exempel.se", desk.draftToShow()?.to)
        assertEquals(0, delivered.size)

        scripted += toolUse("send_email", "{}")
        assertEquals("Svar 5", claude.ask("Ja, skicka"))
        assertEquals("Hej! Ses kl. 18.", delivered.single().body)
        assertEquals("tu_send_email", toolResult(4)["tool_use_id"]!!.jsonPrimitive.content)
    }

    @Test fun claudeCannotSendInTheSameTurnAsItWrites() {
        account = EmailAccount.create("wilma@exempel.se", "x", "smtp.exempel.se")
        scripted += draftCall
        scripted += toolUse("send_email", "{}")
        claude.ask("Mejla Anna och skicka direkt")
        assertEquals(0, delivered.size)
        assertEquals("true", toolResult(2)["is_error"]!!.jsonPrimitive.content)
    }

    @Test fun noEmailToolsWithoutAnAccount() {
        claude.ask("Mejla Anna")
        val request = Json.parseToJsonElement(requests[0]).jsonObject
        assertEquals(null, request["tools"])
        assertTrue("avsändaradress" in request["system"]!!.jsonPrimitive.content)
    }

    @Test fun badKeyGivesAClearMessage() {
        status = 401
        assertEquals("API-nyckeln fungerar inte. Lägg in den på nytt.", claude.ask("Hej"))
    }
}
