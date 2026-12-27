package se.jarvis.core

import org.junit.AfterClass
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.BeforeClass
import org.junit.Test
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.KeyStore
import java.util.Base64
import java.util.concurrent.CopyOnWriteArrayList
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManagerFactory
import kotlin.concurrent.thread

/** Talks to a small SMTP server with real TLS on this machine. */
class SmtpClientTest {
    private val heard = CopyOnWriteArrayList<String>()
    private val draft = EmailDraft("1", "Åsa Öberg", "asa@exempel.se", "Möte på måndag om ".repeat(5).trim(), "Hej Åsa!\n.\nVi ses kl. 9.")

    private class Server(
        private val heard: MutableList<String>,
        private val implicitTls: Boolean,
        private val auth: String = "PLAIN LOGIN",
        private val offerTls: Boolean = true,
        private val authReply: String = "235 ok",
        private val dropAfterData: Boolean = false,
    ) : AutoCloseable {
        private val socket = ServerSocket(0)
        val port = socket.localPort

        init {
            thread(isDaemon = true) { runCatching { socket.accept().use { serve(it) } } }
        }

        private fun secure(s: Socket) = (context.socketFactory.createSocket(s, null, s.port, true) as SSLSocket).apply { useClientMode = false; startHandshake() }

        private fun serve(plain: Socket) {
            var s: Socket = if (implicitTls) secure(plain) else plain
            var encrypted = implicitTls
            var reader = s.getInputStream().bufferedReader()
            fun say(line: String) { s.getOutputStream().write("$line\r\n".toByteArray()); s.getOutputStream().flush() }
            say("220 hej")
            while (true) {
                val line = reader.readLine() ?: return
                heard += line
                when {
                    line.startsWith("EHLO") -> {
                        say("250-test")
                        if (!encrypted && offerTls) say("250-STARTTLS")
                        if (encrypted) say("250-AUTH $auth")
                        say("250 8BITMIME")
                    }
                    line == "STARTTLS" -> { say("220 kör"); s = secure(plain); encrypted = true; reader = s.getInputStream().bufferedReader() }
                    line == "AUTH LOGIN" -> { say("334 VXNlcg=="); heard += reader.readLine(); say("334 UGFzcw=="); heard += reader.readLine(); say(authReply) }
                    line.startsWith("AUTH PLAIN") -> say(authReply)
                    line == "DATA" -> {
                        say("354 kör")
                        while (true) { val l = reader.readLine() ?: return; if (l == ".") break; heard += l }
                        if (dropAfterData) return
                        say("250 köat")
                    }
                    line == "QUIT" -> { say("221 hej då"); return }
                    else -> say("250 ok")
                }
            }
        }

        override fun close() = socket.close()
    }

    private fun client(server: Server, implicitTls: Boolean, host: String = "localhost") = SmtpClient(
        EmailAccount("wilma@exempel.se", "hemligt", host, server.port, "Wilma"), context.socketFactory, implicitTls, timeoutMs = 5_000,
    )

    @Test fun sendsOverTls() {
        Server(heard, implicitTls = true).use { client(it, true).send(draft) }
        assertTrue("AUTH PLAIN " + Base64.getEncoder().encodeToString("\u0000wilma@exempel.se\u0000hemligt".toByteArray()) in heard)
        assertTrue("MAIL FROM:<wilma@exempel.se>" in heard)
        assertTrue("RCPT TO:<asa@exempel.se>" in heard)
        val data = heard.subList(heard.indexOf("DATA") + 1, heard.indexOf("QUIT"))
        assertTrue(data.all { it.length <= 78 })
        val headers = data.takeWhile { it.isNotEmpty() }
        val subject = headers.dropWhile { !it.startsWith("Subject: ") }.let { listOf(it.first()) + it.drop(1).takeWhile { l -> l.startsWith(" ") } }
        val decoded = subject.joinToString("") { line -> line.substringAfter("=?UTF-8?B?").removeSuffix("?=").let { String(Base64.getDecoder().decode(it)) } }
        assertEquals(draft.subject, decoded)
        val body = String(Base64.getMimeDecoder().decode(data.drop(headers.size + 1).joinToString("")))
        assertEquals("Hej Åsa!\r\n.\r\nVi ses kl. 9.", body)
    }

    @Test fun sendsWithStartTlsAndAuthLogin() {
        Server(heard, implicitTls = false, auth = "LOGIN").use { client(it, false).send(draft) }
        assertTrue(heard.indexOf("STARTTLS") < heard.indexOf("AUTH LOGIN"))
        assertTrue("QUIT" in heard)
    }

    @Test fun neverSendsThePasswordUnencrypted() {
        Server(heard, implicitTls = false, offerTls = false).use { server ->
            assertThrows(EmailException::class.java) { client(server, false).send(draft) }
        }
        assertFalse(heard.any { it.startsWith("AUTH") })
    }

    @Test fun refusesACertificateForAnotherServer() {
        Server(heard, implicitTls = true).use { server ->
            assertThrows(EmailException::class.java) { client(server, true, host = "127.0.0.1").verify() }
        }
        assertTrue(heard.isEmpty())
    }

    @Test fun wrongPasswordIsExplained() {
        Server(heard, implicitTls = true, authReply = "535 nej").use { server ->
            val e = assertThrows(EmailException::class.java) { client(server, true).send(draft) }
            assertTrue("lösenordet" in e.message!!)
        }
        assertFalse("DATA" in heard)
    }

    @Test fun aBrokenConnectionAfterTheTextIsReportedAsUncertain() {
        Server(heard, implicitTls = true, dropAfterData = true).use { server ->
            assertThrows(MaybeSentException::class.java) { client(server, true).send(draft) }
        }
    }

    companion object {
        private lateinit var context: SSLContext
        private lateinit var dir: File

        @BeforeClass @JvmStatic fun makeCertificate() {
            dir = Files.createTempDirectory("smtp").toFile()
            val file = File(dir, "test.p12")
            val exit = ProcessBuilder(
                File(System.getProperty("java.home"), "bin/keytool").path, "-genkeypair", "-alias", "t", "-keyalg", "RSA",
                "-storetype", "PKCS12", "-keystore", file.path, "-storepass", "changeit", "-dname", "CN=localhost", "-ext", "san=dns:localhost",
            ).redirectErrorStream(true).redirectOutput(File(dir, "log")).start().waitFor()
            check(exit == 0) { File(dir, "log").readText() }
            val store = KeyStore.getInstance("PKCS12").apply { file.inputStream().use { load(it, "changeit".toCharArray()) } }
            val trust = KeyStore.getInstance("PKCS12").apply { load(null); setCertificateEntry("t", store.getCertificate("t")) }
            context = SSLContext.getInstance("TLS").apply {
                init(
                    KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(store, "changeit".toCharArray()) }.keyManagers,
                    TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm()).apply { init(trust) }.trustManagers,
                    null,
                )
            }
        }

        @AfterClass @JvmStatic fun cleanUp() { dir.deleteRecursively() }
    }
}
