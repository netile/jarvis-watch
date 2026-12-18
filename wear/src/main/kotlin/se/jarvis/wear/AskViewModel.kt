package se.jarvis.wear

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface AskState {
    data object Idle : AskState
    data class Thinking(val question: String) : AskState
    data class Answered(val question: String, val answer: String, val error: Boolean) : AskState
}

class AskViewModel(application: Application) : AndroidViewModel(application) {
    private val phone = PhoneLink(application)
    private val speaker = Speaker(application)

    private val _state = MutableStateFlow<AskState>(AskState.Idle)
    val state: StateFlow<AskState> = _state

    var speakAnswers: Boolean = true

    fun ask(question: String) {
        if (question.isBlank()) return
        speaker.stop()
        _state.value = AskState.Thinking(question)
        viewModelScope.launch {
            val response = phone.ask(question)
            _state.value = AskState.Answered(question, response.text, response.error)
            if (speakAnswers) speaker.speak(response.text)
        }
    }

    fun stopSpeaking() = speaker.stop()

    override fun onCleared() {
        speaker.shutdown()
    }
}
