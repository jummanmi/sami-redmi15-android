package com.sami.assistant.ui

import android.app.Application
import android.content.Intent
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sami.assistant.SamiApplication
import com.sami.assistant.ai.AgentEngine
import com.sami.assistant.ai.GeminiProvider
import com.sami.assistant.ai.PendingApprovalRequest
import com.sami.assistant.automation.ActionRegistry
import com.sami.assistant.automation.ActionResult
import com.sami.assistant.automation.SocialIntegrationManager
import com.sami.assistant.core.EmergencyStopController
import com.sami.assistant.core.SecureVault
import com.sami.assistant.core.SecurityPolicy
import com.sami.assistant.data.ConversationEntity
import com.sami.assistant.data.MemoryEntity
import com.sami.assistant.data.TaskEntity
import com.sami.assistant.voice.SamiVoiceService
import com.sami.assistant.voice.VoiceOutputManager
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SamiViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as SamiApplication
    private val db = app.database
    private val vault = app.vault

    val tasks = db.taskDao().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val notes = db.noteDao().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val memories = db.memoryDao().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val messages = db.conversationDao().observeAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val agentRuns = db.agentRunDao().observeRecent().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())
    val backgroundListening = SamiVoiceService.isListeningInBackground
    val backgroundServiceError = SamiVoiceService.serviceError

    private val _status = MutableStateFlow("Sleeping")
    val status = _status.asStateFlow()

    private val _pendingApproval = MutableStateFlow<PendingApprovalRequest?>(null)
    val pendingApproval = _pendingApproval.asStateFlow()

    private val _apiKeyState = MutableStateFlow(vault.getDecrypted(SecureVault.KEY_GEMINI_API))
    val apiKeyState = _apiKeyState.asStateFlow()

    private val _selectedModel = MutableStateFlow(vault.getString(SecureVault.KEY_GEMINI_MODEL, GeminiProvider.DEFAULT_MODEL))
    val selectedModel = _selectedModel.asStateFlow()

    private val _memoryEnabled = MutableStateFlow(vault.getBoolean(SecureVault.KEY_MEMORY_ENABLED, true))
    val memoryEnabled = _memoryEnabled.asStateFlow()

    private val _handsFreeEnabled = MutableStateFlow(vault.getBoolean(SecureVault.KEY_HANDS_FREE_ENABLED, false))
    val handsFreeEnabled = _handsFreeEnabled.asStateFlow()

    private val _screenReadConsent = MutableStateFlow(vault.getBoolean(SecureVault.KEY_SCREEN_READ_CONSENT, false))
    val screenReadConsent = _screenReadConsent.asStateFlow()

    private val initialTtsRate = (vault.getString(SecureVault.KEY_TTS_SPEECH_RATE, "1.0").toFloatOrNull() ?: 1.0f)
        .coerceIn(0.7f, 1.5f)
    private val _ttsRate = MutableStateFlow(initialTtsRate)
    val ttsRate = _ttsRate.asStateFlow()

    private val voiceOutput = VoiceOutputManager(app).apply {
        speechRate = initialTtsRate
    }
    private var activeJob: Job? = null
    private var manualRecognizer: SpeechRecognizer? = null

    private val emergencyListener: () -> Unit = {
        activeJob?.cancel()
        voiceOutput.stop()
        manualRecognizer?.cancel()
        _status.value = "Sleeping"
        _pendingApproval.value = null
    }

    private val socialManager = SocialIntegrationManager(app)
    private val actionRegistry = ActionRegistry(app, db, vault, socialManager)
    private val geminiProvider = GeminiProvider(
        apiKeyProvider = { vault.getDecrypted(SecureVault.KEY_GEMINI_API) },
        modelProvider = { vault.getString(SecureVault.KEY_GEMINI_MODEL, GeminiProvider.DEFAULT_MODEL) }
    )
    private val agentEngine = AgentEngine(
        aiProvider = geminiProvider,
        actionRegistry = actionRegistry,
        memoryDao = db.memoryDao(),
        conversationDao = db.conversationDao(),
        agentRunDao = db.agentRunDao(),
        onStatusChange = { _status.value = it },
        onApprovalNeeded = { _pendingApproval.value = it }
    )

    init {
        EmergencyStopController.registerListener(emergencyListener)
    }

    fun sendUserPrompt(text: String, viaVoice: Boolean = false) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            db.conversationDao().insert(ConversationEntity(role = "USER", text = clean, viaVoice = viaVoice))
            val reply = agentEngine.handleUserInput(clean, _memoryEnabled.value)
            db.conversationDao().insert(ConversationEntity(role = "SAMI", text = reply, viaVoice = viaVoice))
            _status.value = "Speaking"
            voiceOutput.speak(
                text = reply,
                onStart = { _status.value = "Speaking" },
                onDone = {
                    _status.value = if (_handsFreeEnabled.value) "Listening" else "Sleeping"
                    if (_handsFreeEnabled.value && !EmergencyStopController.halted.value) {
                        startManualVoiceCapture()
                    }
                }
            )
        }
    }

    fun startManualVoiceCapture() {
        if (!SpeechRecognizer.isRecognitionAvailable(app)) {
            sendUserPrompt("স্পিচ রিকগনিশন এই ফোনে উপলব্ধ নয়")
            return
        }
        EmergencyStopController.reset()
        _status.value = "Listening"
        manualRecognizer?.destroy()
        manualRecognizer = SpeechRecognizer.createSpeechRecognizer(app).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
                override fun onResults(results: Bundle?) {
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (spoken.isNotBlank()) sendUserPrompt(spoken, viaVoice = true)
                    else _status.value = "Sleeping"
                }
                override fun onError(error: Int) { _status.value = "Sleeping" }
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
        }
        manualRecognizer?.startListening(intent)
    }

    fun stopSpeakingOrAction() = EmergencyStopController.triggerEmergencyStop()

    fun toggleBackgroundWakeService(enable: Boolean) {
        vault.putBoolean(SecureVault.KEY_WAKE_WORD_ENABLED, enable)
        val intent = Intent(app, SamiVoiceService::class.java)
        if (enable) ContextCompat.startForegroundService(app, intent) else app.stopService(intent)
    }

    fun setHandsFree(enabled: Boolean) {
        _handsFreeEnabled.value = enabled
        vault.putBoolean(SecureVault.KEY_HANDS_FREE_ENABLED, enabled)
    }

    fun saveApiSettings(apiKey: String, model: String) {
        vault.putEncrypted(SecureVault.KEY_GEMINI_API, apiKey.trim())
        vault.putString(SecureVault.KEY_GEMINI_MODEL, model)
        _apiKeyState.value = apiKey.trim()
        _selectedModel.value = model
    }

    fun addTask(title: String, recurring: String?) = viewModelScope.launch {
        if (title.isNotBlank()) db.taskDao().insert(TaskEntity(title = title.trim(), recurringRule = recurring))
    }

    fun toggleTask(task: TaskEntity) = viewModelScope.launch { db.taskDao().update(task.copy(isCompleted = !task.isCompleted)) }
    fun deleteTask(task: TaskEntity) = viewModelScope.launch { db.taskDao().delete(task) }

    fun saveMemory(category: String, key: String, value: String): Boolean {
        if (!SecurityPolicy.sanitizeForMemory(key, value)) return false
        viewModelScope.launch {
            db.memoryDao().upsert(MemoryEntity(category = category, memoryKey = key.trim(), memoryValue = value.trim()))
        }
        return true
    }

    fun deleteMemory(memory: MemoryEntity) = viewModelScope.launch { db.memoryDao().delete(memory) }

    fun setMemoryEnabled(enabled: Boolean) {
        _memoryEnabled.value = enabled
        vault.putBoolean(SecureVault.KEY_MEMORY_ENABLED, enabled)
    }

    fun setScreenReadConsent(enabled: Boolean) {
        _screenReadConsent.value = enabled
        vault.putBoolean(SecureVault.KEY_SCREEN_READ_CONSENT, enabled)
    }

    fun exportMemoriesJson(list: List<MemoryEntity>): String =
        list.joinToString(prefix = "[\n", postfix = "\n]", separator = ",\n") {
            "  {\"category\":\"${it.category}\",\"key\":\"${it.memoryKey}\",\"value\":\"${it.memoryValue}\"}"
        }

    fun approvePendingAction() {
        val req = _pendingApproval.value ?: return
        _pendingApproval.value = null
        viewModelScope.launch {
            val res = req.onConfirm()
            val msg = when (res) {
                is ActionResult.Verified -> res.messageBengali
                is ActionResult.Failed -> res.reasonBengali
            }
            db.conversationDao().insert(ConversationEntity(role = "SAMI", text = msg))
        }
    }

    fun dismissPendingAction() {
        _pendingApproval.value?.onReject?.invoke()
        _pendingApproval.value = null
    }

    fun setTtsRate(rate: Float) {
        val clamped = rate.coerceIn(0.7f, 1.5f)
        _ttsRate.value = clamped
        voiceOutput.speechRate = clamped
        vault.putString(SecureVault.KEY_TTS_SPEECH_RATE, clamped.toString())
    }

    override fun onCleared() {
        EmergencyStopController.unregisterListener(emergencyListener)
        manualRecognizer?.destroy()
        voiceOutput.shutdown()
        super.onCleared()
    }
}
