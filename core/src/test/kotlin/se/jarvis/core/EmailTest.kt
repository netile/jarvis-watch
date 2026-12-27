package se.jarvis.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

class EmailTest {
    private var now = Instant.parse("2026-12-27T16:00:00Z")
    private val clock = object : Clock() {
        override fun instant() = now
        override fun getZone() = ZoneOffset.UTC
        override fun withZone(zone: java.time.ZoneId) = this
    }
    private var json: String? = null
    private val contacts = SavedContacts({ json }, { json = it })
    private val sent = mutableListOf<EmailDraft>()
    private var failure: Exception? = null
    private val desk = EmailDesk(
        account = { EmailAccount("wilma@exempel.se", "x", "smtp.exempel.se", 465) },
        contacts = contacts,
        clock = clock,
        deliver = { _, draft -> failure?.let { throw it }; sent += draft },
    )

    private fun write() = desk.apply { beginTurn(); write("Anna", "anna@exempel.se", "Hej", "Text") }.draftToShow()!!

    @Test fun notSentInTheTurnItWasWritten() {
        write()
        assertThrows(IllegalStateException::class.java) { desk.sendAfterSpokenYes() }
        assertEquals(0, sent.size)
    }

    @Test fun sentOnceAfterAYesAndTheAddressIsRemembered() {
        write()
        desk.beginTurn()
        assertEquals("Mejlet till Anna är skickat.", desk.sendAfterSpokenYes())
        assertThrows(IllegalStateException::class.java) { desk.sendAfterSpokenYes() }
        assertEquals(1, sent.size)
        assertEquals("anna@exempel.se", contacts.find("anna").single().address)
    }

    @Test fun anOldDraftNeedsANewYes() {
        write()
        desk.beginTurn()
        now = now.plusSeconds(301)
        assertThrows(IllegalStateException::class.java) { desk.sendAfterSpokenYes() }
        assertEquals(0, sent.size)
    }

    @Test fun theButtonOnlySendsTheDraftItBelongsTo() {
        val old = write()
        val new = write()
        assertTrue(desk.answerPress(old.id, send = true).error)
        assertFalse(desk.answerPress(new.id, send = true).error)
        assertEquals(listOf(new), sent)
    }

    @Test fun aFailedSendCanBeRetriedButAnUncertainOneCannot() {
        val draft = write()
        failure = EmailException("nej")
        assertEquals("nej", desk.answerPress(draft.id, send = true).text)
        assertTrue(desk.isPending(draft.id))
        failure = MaybeSentException(java.io.IOException())
        assertTrue(desk.answerPress(draft.id, send = true).error)
        assertFalse(desk.isPending(draft.id))
    }

    @Test fun afterFailureTellsTheTruth() {
        val draft = write()
        assertEquals("fel", desk.afterFailure("fel"))
        assertFalse(desk.isPending(draft.id))
        write()
        desk.beginTurn()
        desk.sendAfterSpokenYes()
        assertEquals("Mejlet är skickat.", desk.afterFailure("fel"))
    }

    @Test fun badAddressesAreRefused() {
        for (bad in listOf("anna", "anna@exempel", "åsa@exempel.se", "a@b.se\r\nBcc: c@d.se", "a b@c.se", "a@b.se>")) {
            assertThrows(bad, IllegalArgumentException::class.java) { desk.write("", bad, "", "Text") }
        }
    }

    @Test fun accountsGetTheRightServer() {
        val gmail = EmailAccount.create("a@gmail.com", "abcd efgh")
        assertEquals(listOf("smtp.gmail.com", 465, "abcdefgh"), listOf(gmail.host, gmail.port, gmail.password))
        assertEquals(587, EmailAccount.create("a@icloud.com", "x").port)
        assertThrows(IllegalArgumentException::class.java) { EmailAccount.create("a@hotmail.com", "x") }
        assertThrows(IllegalArgumentException::class.java) { EmailAccount.create("a@egen.se", "x") }
        val own = EmailAccount.create("a@egen.se", "x", "mail.egen.se", 587)
        assertEquals(own, EmailAccount.decode(EmailAccount.encode(own)))
    }

    @Test fun theDraftTravelsToTheWatch() {
        val response = AskResponse("1", "Ska jag skicka?", draft = write())
        assertEquals(response, Wire.decodeResponse(Wire.encode(response)))
    }
}
