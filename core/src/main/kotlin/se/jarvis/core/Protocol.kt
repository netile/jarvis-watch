package se.jarvis.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/** Message paths and capability names shared by the watch and phone apps (Wearable Data Layer). */
object Paths {
    const val ASK = "/jarvis/ask"
    const val ANSWER = "/jarvis/answer"
    const val RESET = "/jarvis/reset"

    /** Declared in mobile/src/main/res/values/wear.xml. */
    const val PHONE_CAPABILITY = "jarvis_phone"
}

@Serializable
data class AskRequest(
    val id: String,
    val text: String,
    val locale: String = "sv-SE",
)

@Serializable
data class AskResponse(
    val id: String,
    val text: String,
    val error: Boolean = false,
)

object Wire {
    private val json = Json { ignoreUnknownKeys = true }

    fun encode(value: AskRequest): ByteArray = json.encodeToString(AskRequest.serializer(), value).toByteArray()
    fun encode(value: AskResponse): ByteArray = json.encodeToString(AskResponse.serializer(), value).toByteArray()
    fun decodeRequest(bytes: ByteArray): AskRequest = json.decodeFromString(AskRequest.serializer(), bytes.decodeToString())
    fun decodeResponse(bytes: ByteArray): AskResponse = json.decodeFromString(AskResponse.serializer(), bytes.decodeToString())
}
