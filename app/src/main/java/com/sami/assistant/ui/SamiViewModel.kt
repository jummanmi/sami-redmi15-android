package com.sami.assistant.ui

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.PackageManager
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

    private val savedModelRaw = vault.getString(SecureVault.KEY_GEMINI_MODEL, GeminiProvider.DEFAULT_MODEL)
    private val initialModel = if (savedModelRaw in GeminiProvider.AVAILABLE_MODELS) savedModelRaw else GeminiProvider.DEFAULT_MODEL
    private val _selectedModel = MutableStateFlow(initialModel)
    val selectedModel = _selectedModel.asStateFlow()

    private val _memoryEnabled = MutableStateFlow(vault.getBoolean(SecureVault.KEY_MEMORY_ENABLED, true))
    val memoryEnabled = _memoryEnabled.asStateFlow()

    private val _handsFreeEnabled = MutableStateFlow(vault.getBoolean(SecureVault.KEY_HANDS_FREE_ENABLED, false))
    val handsFreeEnabled = _handsFreeEnabled.asStateFlow()

    private val _ttsEnabled = MutableStateFlow(vault.getBoolean(SecureVault.KEY_TTS_ENABLED, true))
    val ttsEnabled = _ttsEnabled.asStateFlow()

    private val _proactiveCareEnabled = MutableStateFlow(vault.getBoolean(SecureVault.KEY_PROACTIVE_CARE, true))
    val proactiveCareEnabled = _proactiveCareEnabled.asStateFlow()

    private val _voiceProfile = MutableStateFlow(
        vault.getString(SecureVault.KEY_VOICE_PROFILE, "Kore").ifBlank { "Kore" }
    )
    val voiceProfile = _voiceProfile.asStateFlow()

    private val _persona = MutableStateFlow(
        vault.getString(SecureVault.KEY_PERSONA, "stonic").ifBlank { "stonic" }
    )
    val persona = _persona.asStateFlow()

    private val _screenReadConsent = MutableStateFlow(vault.getBoolean(SecureVault.KEY_SCREEN_READ_CONSENT, false))
    val screenReadConsent = _screenReadConsent.asStateFlow()

    private val initialTtsRate = (vault.getString(SecureVault.KEY_TTS_SPEECH_RATE, "1.0").toFloatOrNull() ?: 1.0f)
        .coerceIn(0.7f, 1.5f)
    private val _ttsRate = MutableStateFlow(initialTtsRate)
    val ttsRate = _ttsRate.asStateFlow()

    private val _voiceNotice = MutableStateFlow<String?>(null)
    val voiceNotice = _voiceNotice.asStateFlow()

    private val _needsMicPermissionPrompt = MutableStateFlow(false)
    val needsMicPermissionPrompt = _needsMicPermissionPrompt.asStateFlow()

    private val _apiTestResult = MutableStateFlow<Pair<Boolean, String>?>(null)
    val apiTestResult = _apiTestResult.asStateFlow()

    private val _isTestingApi = MutableStateFlow(false)
    val isTestingApi = _isTestingApi.asStateFlow()

    private val voiceOutput = VoiceOutputManager(app).apply {
        speechRate = initialTtsRate
        voiceProfile = _voiceProfile.value
    }
    private var activeJob: Job? = null
    private var manualRecognizer: SpeechRecognizer? = null

    private val emergencyListener: () -> Unit = {
        activeJob?.cancel()
        voiceOutput.stop()
        runCatching { manualRecognizer?.cancel() }
        _status.value = "Sleeping"
        _pendingApproval.value = null
        _voiceNotice.value = "জরুরি বিরতি চালু হয়েছে।"
    }

    private val socialManager = SocialIntegrationManager(app)
    private val actionRegistry = ActionRegistry(app, db, vault, socialManager)
    private val geminiProvider = GeminiProvider(
        apiKeyProvider = { vault.getDecrypted(SecureVault.KEY_GEMINI_API) },
        modelProvider = { _selectedModel.value },
        personaProvider = { _persona.value }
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
        if (savedModelRaw !in GeminiProvider.AVAILABLE_MODELS) {
            vault.putString(SecureVault.KEY_GEMINI_MODEL, GeminiProvider.DEFAULT_MODEL)
        }
    }

    fun clearVoiceNotice() {
        _voiceNotice.value = null
    }

    fun consumeMicPermissionPrompt() {
        _needsMicPermissionPrompt.value = false
    }

    fun sendUserPrompt(text: String, viaVoice: Boolean = false) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        _voiceNotice.value = null
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _status.value = "Thinking"
            db.conversationDao().insert(ConversationEntity(role = "USER", text = clean, viaVoice = viaVoice))
            val reply = try {
                agentEngine.handleUserInput(clean, _memoryEnabled.value)
            } catch (_: Exception) {
                "দুঃখিত বস, কাজটি করতে সমস্যা হয়েছে। আবার চেষ্টা করুন।"
            }
            db.conversationDao().insert(ConversationEntity(role = "SAMI", text = reply, viaVoice = viaVoice))

            if (_ttsEnabled.value) {
                _status.value = "Speaking"
                voiceOutput.speak(
                    text = reply,
                    onStart = { _status.value = "Speaking" },
                    onDone = {
                        if (_handsFreeEnabled.value && !EmergencyStopController.halted.value) {
                            startManualVoiceCapture()
                        } else {
                            _status.value = "Sleeping"
                        }
                    }
                )
            } else {
                _status.value = "Sleeping"
            }
        }
    }

    fun replaySpeech(text: String) {
        if (text.isBlank()) return
        voiceOutput.speak(
            text = text,
            onStart = { _status.value = "Speaking" },
            onDone = { _status.value = "Sleeping" }
        )
    }

    fun startManualVoiceCapture() {
        val hasMic = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            _status.value = "Sleeping"
            _voiceNotice.value = "ভয়েস ব্যবহারের জন্য মাইক্রোফোনের অনুমতি দিন।"
            _needsMicPermissionPrompt.value = true
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(app)) {
            _status.value = "Sleeping"
            _voiceNotice.value = "এই ডিভাইসে Google স্পিচ রিকগনিশন সেবা চালু নেই (Google App আপডেট বা চালু করুন)।"
            return
        }

        _voiceNotice.value = null
        EmergencyStopController.reset()
        _status.value = "Listening"
        runCatching { manualRecognizer?.destroy() }
        manualRecognizer = SpeechRecognizer.createSpeechRecognizer(app).apply {
            setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    _status.value = "Listening"
                }
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onResults(results: Bundle?) {
                    val spoken = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    if (spoken.isNotBlank()) {
                        sendUserPrompt(spoken, viaVoice = true)
                    } else {
                        _status.value = "Sleeping"
                        _voiceNotice.value = "কোনো কথা শনাক্ত হয়নি। মাইকে ট্যাপ করে আবার বলুন।"
                    }
                }

                override fun onError(error: Int) {
                    _status.value = "Sleeping"
                    _voiceNotice.value = when (error) {
                        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                            _needsMicPermissionPrompt.value = true
                            "মাইক্রোফোনের অনুমতি (Microphone Permission) প্রয়োজন।"
                        }
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "স্পষ্টভাবে শোনা যায়নি—মাইকে ট্যাপ করে আবার বলুন।"
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ভয়েস টাইপিংয়ের জন্য ইন্টারনেট বা Google অফলাইন বাংলা প্যাক চালু রাখুন।"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "ভয়েস সার্ভিস ব্যস্ত ছিল। ১ সেকেন্ড পর আবার ট্যাপ করুন।"
                        else -> "ভয়েস শোনায় সমস্যা হয়েছে (কোড $error)। আবার চেষ্টা করুন।"
                    }
                }
            })
        }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
        }
        runCatching {
            manualRecognizer?.startListening(intent)
        }.onFailure {
            _status.value = "Sleeping"
            _voiceNotice.value = "মাইক্রোফোন চালু করা যায়নি। পুনরায় চেষ্টা করুন।"
        }
    }

    fun stopSpeakingOrAction() {
        EmergencyStopController.triggerEmergencyStop()
    }

    fun toggleBackgroundWakeService(enable: Boolean): Boolean {
        if (enable) {
            val hasMic = ContextCompat.checkSelfPermission(
                app,
                Manifest.permission.RECORD_AUDIO
            ) == PackageManager.PERMISSION_GRANTED
            if (!hasMic) {
                _voiceNotice.value = "ব্যাকগ্রাউন্ড ওয়েক-ওয়ার্ডের জন্য প্রথমে মাইক্রোফোনের অনুমতি দিন।"
                _needsMicPermissionPrompt.value = true
                return false
            }
        }
        vault.putBoolean(SecureVault.KEY_WAKE_WORD_ENABLED, enable)
        val intent = Intent(app, SamiVoiceService::class.java)
        return try {
            if (enable) ContextCompat.startForegroundService(app, intent) else app.stopService(intent)
            true
        } catch (_: Exception) {
            _voiceNotice.value = "ব্যাকগ্রাউন্ড সার্ভিস চালু করতে অ্যাপ ব্যাটারি সেটিংসে 'No restrictions' দিন।"
            false
        }
    }

    fun setHandsFree(enabled: Boolean) {
        _handsFreeEnabled.value = enabled
        vault.putBoolean(SecureVault.KEY_HANDS_FREE_ENABLED, enabled)
    }

    fun setTtsEnabled(enabled: Boolean) {
        _ttsEnabled.value = enabled
        vault.putBoolean(SecureVault.KEY_TTS_ENABLED, enabled)
        if (!enabled) {
            voiceOutput.stop()
            if (_status.value == "Speaking") _status.value = "Sleeping"
        }
    }

    fun setProactiveCare(enabled: Boolean) {
        _proactiveCareEnabled.value = enabled
        vault.putBoolean(SecureVault.KEY_PROACTIVE_CARE, enabled)
    }

    fun setVoiceProfile(profile: String) {
        _voiceProfile.value = profile
        voiceOutput.voiceProfile = profile
        voiceOutput.applyVoiceSelection()
        vault.putString(SecureVault.KEY_VOICE_PROFILE, profile)
    }

    fun setPersona(nextPersona: String) {
        _persona.value = nextPersona
        vault.putString(SecureVault.KEY_PERSONA, nextPersona)
    }

    fun saveApiSettings(apiKey: String, model: String) {
        val cleanModel = if (model in GeminiProvider.AVAILABLE_MODELS) model else GeminiProvider.DEFAULT_MODEL
        vault.putEncrypted(SecureVault.KEY_GEMINI_API, apiKey.trim())
        vault.putString(SecureVault.KEY_GEMINI_MODEL, cleanModel)
        _apiKeyState.value = apiKey.trim()
        _selectedModel.value = cleanModel
        _apiTestResult.value = null
    }

    fun testAndSaveApiKey(apiKey: String, model: String) {
        saveApiSettings(apiKey, model)
        viewModelScope.launch {
            _isTestingApi.value = true
            _apiTestResult.value = geminiProvider.verifyApiKey(apiKey, model)
            _isTestingApi.value = false
        }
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
            _status.value = "Sleeping"
            if (_ttsEnabled.value) {
                voiceOutput.speak(msg, onDone = { _status.value = "Sleeping" })
            }
        }
    }

    fun dismissPendingAction() {
        _pendingApproval.value?.onReject?.invoke()
        _pendingApproval.value = null
        _status.value = "Sleeping"
    }

    fun setTtsRate(rate: Float) {
        val clamped = rate.coerceIn(0.7f, 1.5f)
        _ttsRate.value = clamped
        voiceOutput.speechRate = clamped
        vault.putString(SecureVault.KEY_TTS_SPEECH_RATE, clamped.toString())
    }

    override fun onCleared() {
        EmergencyStopController.unregisterListener(emergencyListener)
        runCatching { manualRecognizer?.destroy() }
        voiceOutput.shutdown()
        super.onCleared()
    }
}
