package se.jarvis.core

import java.io.BufferedReader
import java.io.IOException
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.time.Clock
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.UUID
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/** The email was not sent. The message is in Swedish, for the user. */
open class EmailException(message: String, cause: Throwable? = null) : IOException(message, cause)

/** The connection broke after the whole email was handed over, so it may have been sent. */
class MaybeSentException(cause: Throwable) :
    EmailException("Anslutningen bröts, så jag vet inte om mejlet kom iväg. Kolla innan du skickar igen.", cause)

/**
 * Sends plain-text emails over SMTP. Small enough for the watch, where a mail library would be
 * heavy. Always encrypted: TLS from the start on port 465, otherwise STARTTLS, never without.
 */
class SmtpClient(
    private val account: EmailAccount,
    private val tls: SSLSocketFactory = SSLSocketFactory.getDefault() as SSLSocketFactory,
    private val implicitTls: Boolean = account.port == 465,
    private val timeoutMs: Int = 15_000,
    private val clock: Clock = Clock.systemDefaultZone(),
) {
    /** Blocking network call. Throws [EmailException] when the email could not be sent. */
    fun send(draft: EmailDraft) = session { smtp ->
        smtp.expect(smtp.command("MAIL FROM:<${account.address}>"), "Mejlservern godkände inte avsändaren")
        smtp.expect(smtp.command("RCPT TO:<${draft.to}>"), "Mejlservern godkände inte mottagaren ${draft.to}")
        smtp.expect(smtp.command("DATA"), "Mejlservern tog inte emot mejlet", 3)
        val reply = try {
            smtp.raw(message(draft) + "\r\n.\r\n")
            smtp.reply()
        } catch (e: IOException) {
            throw MaybeSentException(e)
        }
        smtp.expect(reply, "Mejlservern tog inte emot mejlet")
    }

    /** Signs in without sending anything, to check the address, password and server. */
    fun verify() = session { }

    private fun session(block: (Connection) -> Unit) {
        try {
            Socket().use { plain ->
                plain.connect(InetSocketAddress(account.host, account.port), timeoutMs)
                plain.soTimeout = timeoutMs
                var smtp = Connection(if (implicitTls) secure(plain) else plain)
                smtp.expect(smtp.reply(), "Mejlservern svarade inte som väntat")
                var features = smtp.hello()
                if (!implicitTls) {
                    if (features.none { it == "STARTTLS" }) throw EmailException("Mejlservern stöder inte kryptering på port ${account.port}. Prova port 465.")
                    smtp.expect(smtp.command("STARTTLS"), "Mejlservern kunde inte starta kryptering")
                    smtp = Connection(secure(plain))
                    features = smtp.hello()
                }
                signIn(smtp, features)
                block(smtp)
                runCatching { smtp.command("QUIT") } // Already done; a failure here changes nothing.
            }
        } catch (e: EmailException) {
            throw e
        } catch (e: IOException) {
            throw EmailException("Kunde inte nå mejlservern ${account.host}. Mejlet är inte skickat.", e)
        }
    }

    private fun secure(plain: Socket): SSLSocket {
        val socket = tls.createSocket(plain, account.host, account.port, true) as SSLSocket
        // Without this, any valid certificate would be accepted, whoever it belongs to.
        socket.sslParameters = socket.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        socket.startHandshake()
        return socket
    }

    private fun signIn(smtp: Connection, features: List<String>) {
        val methods = features.filter { it.startsWith("AUTH ") }.flatMap { it.split(' ').drop(1) }
        val reply = when {
            "PLAIN" in methods -> smtp.command("AUTH PLAIN " + base64("\u0000${account.address}\u0000${account.password}"))
            "LOGIN" in methods -> {
                smtp.expect(smtp.command("AUTH LOGIN"), LOGIN_FAILED, 3)
                smtp.expect(smtp.command(base64(account.address)), LOGIN_FAILED, 3)
                smtp.command(base64(account.password))
            }
            else -> throw EmailException("Mejlservern tillåter inte inloggning med lösenord.")
        }
        smtp.expect(reply, LOGIN_FAILED)
    }

    internal fun message(draft: EmailDraft): String {
        val from = if (account.senderName.isEmpty()) account.address else "${encodedWords(account.senderName)} <${account.address}>"
        val to = if (draft.name.isEmpty()) draft.to else "${encodedWords(draft.name)} <${draft.to}>"
        val body = Base64.getMimeEncoder(76, CRLF.toByteArray()).encodeToString(draft.body.replace("\r\n", "\n").replace("\n", CRLF).toByteArray())
        return listOf(
            "From: $from",
            "To: $to",
            "Subject: ${encodedWords(draft.subject)}",
            "Date: ${DATE.format(ZonedDateTime.now(clock))}",
            "Message-ID: <${UUID.randomUUID()}@${account.address.substringAfter('@')}>",
            "MIME-Version: 1.0",
            "Content-Type: text/plain; charset=UTF-8",
            "Content-Transfer-Encoding: base64",
            "",
            body,
        ).joinToString(CRLF)
    }

    /** RFC 2047, so å, ä and ö survive and no text can smuggle in extra header lines. */
    private fun encodedWords(text: String): String {
        val chunks = mutableListOf(StringBuilder())
        var bytes = 0
        text.codePoints().forEach { point ->
            val char = String(Character.toChars(point))
            val size = char.toByteArray().size
            if (bytes + size > 42) {
                chunks += StringBuilder()
                bytes = 0
            }
            chunks.last().append(char)
            bytes += size
        }
        return chunks.filter { it.isNotEmpty() }.joinToString("$CRLF ") { "=?UTF-8?B?${base64(it.toString())}?=" }
    }

    private class Reply(val code: Int, val lines: List<String>)

    private class Connection(socket: Socket) {
        private val input: BufferedReader = socket.getInputStream().bufferedReader()
        private val output: OutputStream = socket.getOutputStream()

        fun raw(text: String) {
            output.write(text.toByteArray())
            output.flush()
        }

        fun command(line: String): Reply {
            raw(line + CRLF)
            return reply()
        }

        fun reply(): Reply {
            val lines = mutableListOf<String>()
            while (true) {
                val line = input.readLine() ?: throw IOException("Connection closed")
                val code = line.take(3).toIntOrNull() ?: throw IOException("Unexpected reply")
                lines += line.drop(4)
                if (line.getOrNull(3) != '-') return Reply(code, lines)
            }
        }

        fun hello(): List<String> {
            val reply = command("EHLO [127.0.0.1]")
            expect(reply, "Mejlservern svarade inte som väntat")
            return reply.lines.drop(1).map { it.trim().uppercase() }
        }

        fun expect(reply: Reply, problem: String, firstDigit: Int = 2) {
            if (reply.code / 100 != firstDigit) throw EmailException("$problem (fel ${reply.code}).")
        }
    }

    private companion object {
        const val CRLF = "\r\n"
        const val LOGIN_FAILED = "Mejlservern godkände inte inloggningen. Kontrollera adressen och lösenordet"
        val DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE, d MMM yyyy HH:mm:ss Z", Locale.US)

        fun base64(text: String): String = Base64.getEncoder().encodeToString(text.toByteArray())
    }
}
