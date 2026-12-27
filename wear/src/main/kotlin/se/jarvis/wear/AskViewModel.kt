package se.jarvis.wear

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import se.jarvis.core.EmailDraft
import se.jarvis.core.Reminder

sealed interface AskState {
    data object Idle : AskState
    data object Listening : AskState
    data class Thinking(val question: String) : AskState
    data class Answered(val question: String, val answer: String, val error: Boolean, val draft: EmailDraft? = null) : AskState
}

/**
 * The latest question and answer, shared by the "Fråga" button and the "Okay Jarvis" service so
 * that an answer heard by voice also shows in the app.
 */
object AnswerBoard {
    val state = MutableStateFlow<AskState>(AskState.Idle)

    /** Microphone loudness while listening, 0 (quiet) to 1 (loud), for the voice animation. */
    val level = MutableStateFlow(0f)
}

class AskViewModel(application: Application) : AndroidViewModel(application) {
    private val answerer = Answerer(application)
    private val speaker = Speaker(application)

    private val _state = AnswerBoard.state
    val state: StateFlow<AskState> = _state
    val level: StateFlow<Float> = AnswerBoard.level

    val reminders: StateFlow<List<Reminder>> = WatchReminders(application).updates()
        .catch { emit(emptyList()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    var speakAnswers: Boolean = true

    fun ask(question: String) {
        if (question.isBlank()) return
        speaker.stop()
        _state.value = AskState.Thinking(question)
        viewModelScope.launch {
            val response = answerer.ask(question)
            _state.value = AskState.Answered(question, response.text, response.error, response.draft)
            if (speakAnswers) speaker.speak(response.text)
        }
    }

    /** "Skicka" or "Avbryt" on a draft. The result is only shown, since the user is looking at the screen. */
    fun answerDraft(draft: EmailDraft, send: Boolean) {
        speaker.stop()
        val label = "Mejl till ${draft.name.ifEmpty { draft.to }}"
        _state.value = AskState.Thinking(if (send) "Skickar mejlet" else "Avbryter")
        viewModelScope.launch {
            val response = answerer.answerDraft(draft.id, send)
            _state.value = AskState.Answered(label, response.text, response.error)
        }
    }

    fun stopSpeaking() = speaker.stop()

    override fun onCleared() {
        speaker.shutdown()
    }
}
