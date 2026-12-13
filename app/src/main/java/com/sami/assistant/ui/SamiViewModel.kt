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
import com.sami.assistant.R
import com.sami.assistant.SamiApplication
import com.sami.assistant.ai.AgentEngine
import com.sami.assistant.ai.GeminiProvider
import com.sami.assistant.ai.PendingApprovalRequest
import com.sami.assistant.automation.ActionRegistry
import com.sami.assistant.automation.ActionResult
import com.sami.assistant.automation.CameraPresenceMonitor
import com.sami.assistant.automation.CameraPresenceState
import com.sami.assistant.automation.SocialIntegrationManager
import com.sami.assistant.core.AppUpdateAndSyncManager
import com.sami.assistant.core.AppUpdateInfo
import com.sami.assistant.core.EmergencyStopController
import com.sami.assistant.core.RemoteSyncConfig
import com.sami.assistant.core.SecureVault
import com.sami.assistant.core.SecurityPolicy
import com.sami.assistant.core.SyncAndUpdateOutcome
import com.sami.assistant.data.ConversationEntity
import com.sami.assistant.data.MemoryEntity
import com.sami.assistant.data.TaskEntity
import com.sami.assistant.voice.SamiVoiceService
import com.sami.assistant.voice.VoiceOutputManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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

    private val _fastVoiceMode = MutableStateFlow(vault.getBoolean(SecureVault.KEY_FAST_VOICE_MODE, true))
    val fastVoiceMode = _fastVoiceMode.asStateFlow()

    private val _proactiveCareEnabled = MutableStateFlow(vault.getBoolean(SecureVault.KEY_PROACTIVE_CARE, true))
    val proactiveCareEnabled = _proactiveCareEnabled.asStateFlow()

    private val rawVoiceProfile = vault.getString(SecureVault.KEY_VOICE_PROFILE, "Kore").ifBlank { "Kore" }
    private val initialVoiceProfile = if (rawVoiceProfile in VoiceOutputManager.FEMALE_PROFILES) rawVoiceProfile else "Kore"
    private val _voiceProfile = MutableStateFlow(initialVoiceProfile)
    val voiceProfile = _voiceProfile.asStateFlow()

    private val _persona = MutableStateFlow(
        vault.getString(SecureVault.KEY_PERSONA, "stonic").ifBlank { "stonic" }
    )
    val persona = _persona.asStateFlow()

    private val _screenReadConsent = MutableStateFlow(vault.getBoolean(SecureVault.KEY_SCREEN_READ_CONSENT, true))
    val screenReadConsent = _screenReadConsent.asStateFlow()

    private val initialTtsRate = (vault.getString(SecureVault.KEY_TTS_SPEECH_RATE, "1.0").toFloatOrNull() ?: 1.0f)
        .coerceIn(0.7f, 1.5f)
    private val _ttsRate = MutableStateFlow(initialTtsRate)
    val ttsRate = _ttsRate.asStateFlow()

    private val _voiceNotice = MutableStateFlow<String?>(null)
    val voiceNotice = _voiceNotice.asStateFlow()

    private val _needsMicPermissionPrompt = MutableStateFlow(false)
    val needsMicPermissionPrompt = _needsMicPermissionPrompt.asStateFlow()

    private val _cameraGuardEnabled = MutableStateFlow(false)
    val cameraGuardEnabled = _cameraGuardEnabled.asStateFlow()

    private val _cameraState = MutableStateFlow(CameraPresenceState.OFF)
    val cameraState = _cameraState.asStateFlow()

    private val _cameraError = MutableStateFlow<String?>(null)
    val cameraError = _cameraError.asStateFlow()

    private val _needsCameraPermissionPrompt = MutableStateFlow(false)
    val needsCameraPermissionPrompt = _needsCameraPermissionPrompt.asStateFlow()

    private val _activeVoiceEngine = MutableStateFlow("ফোনের বাংলা কণ্ঠ ইঞ্জিন")
    val activeVoiceEngine = _activeVoiceEngine.asStateFlow()

    private val _availablePhoneVoices = MutableStateFlow<List<String>>(emptyList())
    val availablePhoneVoices = _availablePhoneVoices.asStateFlow()

    private val _selectedPhoneVoice = MutableStateFlow(vault.getString(SecureVault.KEY_PHONE_TTS_VOICE, ""))
    val selectedPhoneVoice = _selectedPhoneVoice.asStateFlow()

    private val _apiTestResult = MutableStateFlow<Pair<Boolean, String>?>(null)
    val apiTestResult = _apiTestResult.asStateFlow()

    private val _isTestingApi = MutableStateFlow(false)
    val isTestingApi = _isTestingApi.asStateFlow()

    private val updateSyncManager = AppUpdateAndSyncManager(app, vault)

    private val defaultSyncUrl = app.getString(R.string.sami_sync_url).trim()
    private val defaultRepoSlug = app.getString(R.string.sami_github_repo).trim()

    private val _syncBaseUrl = MutableStateFlow(
        vault.getString(SecureVault.KEY_SYNC_BASE_URL, defaultSyncUrl).ifBlank { defaultSyncUrl }
    )
    val syncBaseUrl = _syncBaseUrl.asStateFlow()

    private val _githubRepoSlug = MutableStateFlow(
        vault.getString(SecureVault.KEY_GITHUB_REPO, defaultRepoSlug).ifBlank { defaultRepoSlug }
    )
    val githubRepoSlug = _githubRepoSlug.asStateFlow()

    private val _remoteConfig = MutableStateFlow(updateSyncManager.loadCachedConfig())
    val remoteConfig = _remoteConfig.asStateFlow()

    private val _updateInfo = MutableStateFlow<AppUpdateInfo?>(null)
    val updateInfo = _updateInfo.asStateFlow()

    private val _syncStatusLabel = MutableStateFlow("রিমোট সিঙ্ক যাচাই হচ্ছে...")
    val syncStatusLabel = _syncStatusLabel.asStateFlow()

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing = _isSyncing.asStateFlow()

    private val _isDownloadingUpdate = MutableStateFlow(false)
    val isDownloadingUpdate = _isDownloadingUpdate.asStateFlow()

    private val _downloadProgress = MutableStateFlow(0)
    val downloadProgress = _downloadProgress.asStateFlow()

    private val voiceOutput = VoiceOutputManager(
        context = app,
        apiKeyProvider = { vault.getDecrypted(SecureVault.KEY_GEMINI_API) }
    ).apply {
        speechRate = initialTtsRate
        voiceProfile = _voiceProfile.value
        preferredPhoneVoiceName = _selectedPhoneVoice.value
        fastVoiceMode = _fastVoiceMode.value
        onVoicesReady = { list ->
            _availablePhoneVoices.value = list
            _activeVoiceEngine.value = activeEngineSummary
        }
    }

    private val cameraMonitor = CameraPresenceMonitor(
        context = app,
        onStateChange = { st, err ->
            _cameraState.value = st
            _cameraError.value = err
            if (st == CameraPresenceState.ERROR) {
                _cameraGuardEnabled.value = false
            }
        },
        onPresenceTrigger = { event ->
            val msg = if (event == "away_camera") {
                "স্যার, আপনাকে ক্যামেরার সামনে দেখছি না—কোনো কাজে উঠলেন নাকি? আমি এখানেই অপেক্ষা করছি।"
            } else {
                "স্বাগতম স্যার! আপনাকে আবার সামনে দেখে খুব ভালো লাগল। কোন কাজ শুরু করব?"
            }
            viewModelScope.launch {
                db.conversationDao().insert(ConversationEntity(role = "SAMI", text = msg))
                if (_ttsEnabled.value) {
                    voiceOutput.speak(
                        text = msg,
                        onStart = { _status.value = "Speaking" },
                        onDone = { _status.value = "Sleeping" }
                    )
                }
            }
        }
    )

    private var activeJob: Job? = null
    private var autoRestartJob: Job? = null
    private var voiceLaunchJob: Job? = null
    private var manualRecognizer: SpeechRecognizer? = null
    private var recognizerSessionToken: Long = 0L
    private var latestPartialTranscript: String = ""
    private var consecutiveHardErrors: Int = 0

    private val emergencyListener: () -> Unit = {
        activeJob?.cancel()
        autoRestartJob?.cancel()
        voiceLaunchJob?.cancel()
        recognizerSessionToken++
        voiceOutput.stop()
        runCatching { manualRecognizer?.cancel() }
        runCatching { manualRecognizer?.destroy() }
        manualRecognizer = null
        _status.value = "Sleeping"
        _pendingApproval.value = null
        _voiceNotice.value = "জরুরি বিরতি চালু হয়েছে।"
    }

    private val socialManager = SocialIntegrationManager(app)
    private val actionRegistry = ActionRegistry(app, db, vault, socialManager)
    private val geminiProvider = GeminiProvider(
        apiKeyProvider = { vault.getDecrypted(SecureVault.KEY_GEMINI_API) },
        modelProvider = { _selectedModel.value },
        personaProvider = { _persona.value },
        remoteConfigProvider = { _remoteConfig.value }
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
        if (rawVoiceProfile !in VoiceOutputManager.FEMALE_PROFILES) {
            vault.putString(SecureVault.KEY_VOICE_PROFILE, "Kore")
        }
        checkSyncAndUpdatesNow()
    }

    fun clearVoiceNotice() {
        _voiceNotice.value = null
    }

    fun consumeMicPermissionPrompt() {
        _needsMicPermissionPrompt.value = false
    }

    fun consumeCameraPermissionPrompt() {
        _needsCameraPermissionPrompt.value = false
    }

    fun toggleCameraGuard(enable: Boolean) {
        if (!enable) {
            _cameraGuardEnabled.value = false
            cameraMonitor.stop()
            return
        }
        val hasCam = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasCam) {
            _needsCameraPermissionPrompt.value = true
            return
        }
        _cameraGuardEnabled.value = cameraMonitor.start()
    }

    fun sendUserPrompt(text: String, viaVoice: Boolean = false) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        _voiceNotice.value = null
        autoRestartJob?.cancel()
        activeJob?.cancel()
        activeJob = viewModelScope.launch {
            _status.value = "Thinking"
            viewModelScope.launch(Dispatchers.IO) {
                db.conversationDao().insert(ConversationEntity(role = "USER", text = clean, viaVoice = viaVoice))
            }
            val reply = try {
                agentEngine.handleUserInput(clean, _memoryEnabled.value, _persona.value)
            } catch (_: Exception) {
                "দুঃখিত স্যার, কাজটি করতে সমস্যা হয়েছে। অনুগ্রহ করে আবার চেষ্টা করুন।"
            }
            viewModelScope.launch(Dispatchers.IO) {
                db.conversationDao().insert(ConversationEntity(role = "SAMI", text = reply, viaVoice = viaVoice))
            }

            if (_ttsEnabled.value && !EmergencyStopController.halted.value) {
                _status.value = "Speaking"
                voiceOutput.speak(
                    text = reply,
                    onStart = {
                        _status.value = "Speaking"
                        _activeVoiceEngine.value = voiceOutput.activeEngineSummary
                    },
                    onDone = {
                        _activeVoiceEngine.value = voiceOutput.activeEngineSummary
                        _status.value = "Sleeping"
                        if (_handsFreeEnabled.value &&
                            !EmergencyStopController.halted.value &&
                            _pendingApproval.value == null
                        ) {
                            scheduleAutoRestartListening(220L)
                        } else {
                            SamiVoiceService.resumeAfterForegroundCapture()
                        }
                    }
                )
            } else {
                _status.value = "Sleeping"
                if (_handsFreeEnabled.value &&
                    !EmergencyStopController.halted.value &&
                    _pendingApproval.value == null
                ) {
                    scheduleAutoRestartListening(220L)
                } else {
                    SamiVoiceService.resumeAfterForegroundCapture()
                }
            }
        }
    }

    fun replaySpeech(text: String, preferNeural: Boolean = false) {
        if (text.isBlank()) return
        voiceOutput.speak(
            text = text,
            onStart = {
                _status.value = "Speaking"
                _activeVoiceEngine.value = voiceOutput.activeEngineSummary
            },
            onDone = {
                _activeVoiceEngine.value = voiceOutput.activeEngineSummary
                _status.value = "Sleeping"
            },
            preferNeural = preferNeural
        )
    }

    private fun scheduleAutoRestartListening(delayMs: Long = 220L) {
        autoRestartJob?.cancel()
        if (!_handsFreeEnabled.value ||
            EmergencyStopController.halted.value ||
            _pendingApproval.value != null
        ) {
            SamiVoiceService.resumeAfterForegroundCapture()
            return
        }
        autoRestartJob = viewModelScope.launch {
            delay(delayMs)
            if (_handsFreeEnabled.value &&
                !EmergencyStopController.halted.value &&
                _pendingApproval.value == null &&
                _status.value != "Speaking" &&
                _status.value != "Thinking"
            ) {
                startManualVoiceCapture(isAutoRestart = true)
            }
        }
    }

    fun startManualVoiceCapture(isAutoRestart: Boolean = false) {
        val hasMic = ContextCompat.checkSelfPermission(
            app,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasMic) {
            _status.value = "Sleeping"
            _voiceNotice.value = "ভয়েস ব্যবহারের জন্য মাইক্রোফোনের অনুমতি দিন, স্যার।"
            _needsMicPermissionPrompt.value = true
            return
        }

        if (!SpeechRecognizer.isRecognitionAvailable(app)) {
            _status.value = "Sleeping"
            _voiceNotice.value = "এই ডিভাইসে Google স্পিচ রিকগনিশন সেবা চালু নেই (Google App আপডেট বা চালু করুন)।"
            return
        }

        autoRestartJob?.cancel()
        voiceLaunchJob?.cancel()
        if (!isAutoRestart) {
            consecutiveHardErrors = 0
            _voiceNotice.value = null
            EmergencyStopController.reset()
            voiceOutput.stop()
        }

        val sessionToken = ++recognizerSessionToken
        latestPartialTranscript = ""
        _status.value = "Listening"

        // Pause background wake engine cleanly so Google SpeechRecognizer never hits mic busy conflicts
        val pausedBackground = SamiVoiceService.pauseForForegroundCapture()
        val hadPrevRecognizer = manualRecognizer != null
        runCatching { manualRecognizer?.cancel() }
        runCatching { manualRecognizer?.destroy() }
        manualRecognizer = null

        val settleMs = if (pausedBackground || hadPrevRecognizer) 120L else 0L
        voiceLaunchJob = viewModelScope.launch {
            if (settleMs > 0L) delay(settleMs)
            if (sessionToken != recognizerSessionToken) return@launch

            val rec = runCatching { SpeechRecognizer.createSpeechRecognizer(app) }.getOrNull()
            if (rec == null) {
                _status.value = "Sleeping"
                _voiceNotice.value = "মাইক্রোফোন রিকগনিশন চালু করা যায়নি। পুনরায় চেষ্টা করুন।"
                SamiVoiceService.resumeAfterForegroundCapture()
                return@launch
            }

            rec.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    if (sessionToken != recognizerSessionToken) return
                    _status.value = "Listening"
                }

                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}

                override fun onPartialResults(partialResults: Bundle?) {
                    if (sessionToken != recognizerSessionToken) return
                    val partials = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val bestPartial = partials.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                    if (bestPartial.isNotBlank()) {
                        latestPartialTranscript = bestPartial
                    }
                }

                override fun onEvent(eventType: Int, params: Bundle?) {}

                override fun onResults(results: Bundle?) {
                    if (sessionToken != recognizerSessionToken) return
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION).orEmpty()
                    val spoken = matches.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
                        .ifBlank { latestPartialTranscript }
                    latestPartialTranscript = ""
                    if (spoken.isNotBlank()) {
                        consecutiveHardErrors = 0
                        sendUserPrompt(spoken, viaVoice = true)
                    } else if (_handsFreeEnabled.value && !EmergencyStopController.halted.value && _pendingApproval.value == null) {
                        _status.value = "Sleeping"
                        _voiceNotice.value = "আবার শুনছি স্যার, বলুন..."
                        scheduleAutoRestartListening(600L)
                    } else {
                        _status.value = "Sleeping"
                        _voiceNotice.value = "কোনো কথা শনাক্ত হয়নি স্যার। মাইকে ট্যাপ করে আবার বলুন।"
                        SamiVoiceService.resumeAfterForegroundCapture()
                    }
                }

                override fun onError(error: Int) {
                    if (sessionToken != recognizerSessionToken) return

                    // Recover spoken speech if Google SpeechRecognizer delivered clear partial Bengali before timeout
                    if ((error == SpeechRecognizer.ERROR_NO_MATCH || error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT) &&
                        latestPartialTranscript.length >= 2
                    ) {
                        val recovered = latestPartialTranscript
                        latestPartialTranscript = ""
                        consecutiveHardErrors = 0
                        sendUserPrompt(recovered, viaVoice = true)
                        return
                    }
                    latestPartialTranscript = ""

                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        _status.value = "Sleeping"
                        _needsMicPermissionPrompt.value = true
                        _voiceNotice.value = "মাইক্রোফোনের অনুমতি (Microphone Permission) প্রয়োজন।"
                        SamiVoiceService.resumeAfterForegroundCapture()
                        return
                    }

                    val isSilenceOrNoMatch = error == SpeechRecognizer.ERROR_NO_MATCH ||
                        error == SpeechRecognizer.ERROR_SPEECH_TIMEOUT
                    val isTransientBusy = error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY ||
                        error == SpeechRecognizer.ERROR_CLIENT ||
                        error == SpeechRecognizer.ERROR_AUDIO ||
                        error == SpeechRecognizer.ERROR_NETWORK ||
                        error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT

                    if (_handsFreeEnabled.value &&
                        !EmergencyStopController.halted.value &&
                        _pendingApproval.value == null
                    ) {
                        if (isSilenceOrNoMatch) {
                            consecutiveHardErrors = 0
                            _status.value = "Sleeping"
                            _voiceNotice.value = "অপেক্ষা করছি স্যার—আবার শুনছি..."
                            scheduleAutoRestartListening(650L)
                            return
                        }
                        if (isTransientBusy && consecutiveHardErrors < 5) {
                            consecutiveHardErrors++
                            _status.value = "Sleeping"
                            _voiceNotice.value = "মাইক্রোফোন পুনঃসংযোগ হচ্ছে..."
                            scheduleAutoRestartListening(1200L)
                            return
                        }
                    }

                    _status.value = "Sleeping"
                    _voiceNotice.value = when (error) {
                        SpeechRecognizer.ERROR_NO_MATCH,
                        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "স্পষ্টভাবে শোনা যায়নি স্যার—মাইকে ট্যাপ করে আবার বলুন।"
                        SpeechRecognizer.ERROR_NETWORK,
                        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ভয়েস টাইপিংয়ের জন্য ইন্টারনেট বা Google অফলাইন বাংলা প্যাক চালু রাখুন।"
                        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "ভয়েস সার্ভিস ব্যস্ত ছিল। ১ সেকেন্ড পর আবার ট্যাপ করুন।"
                        else -> "ভয়েস শোনায় সমস্যা হয়েছে (কোড $error)। আবার চেষ্টা করুন।"
                    }
                    SamiVoiceService.resumeAfterForegroundCapture()
                }
            })
            manualRecognizer = rec

            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "bn-BD")
                putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, app.packageName)
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 5)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 950L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 650L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_MINIMUM_LENGTH_MILLIS, 450L)
            }
            runCatching {
                rec.startListening(intent)
            }.onFailure {
                if (_handsFreeEnabled.value && !EmergencyStopController.halted.value && consecutiveHardErrors < 5) {
                    consecutiveHardErrors++
                    scheduleAutoRestartListening(1000L)
                } else {
                    _status.value = "Sleeping"
                    _voiceNotice.value = "মাইক্রোফোন চালু করা যায়নি। পুনরায় চেষ্টা করুন।"
                    SamiVoiceService.resumeAfterForegroundCapture()
                }
            }
        }
    }

    fun stopSpeakingOrAction() {
        autoRestartJob?.cancel()
        voiceLaunchJob?.cancel()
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
        if (!enabled) {
            autoRestartJob?.cancel()
            SamiVoiceService.resumeAfterForegroundCapture()
        } else if (_status.value == "Sleeping" && _pendingApproval.value == null && !EmergencyStopController.halted.value) {
            scheduleAutoRestartListening(180L)
        }
    }

    fun setTtsEnabled(enabled: Boolean) {
        _ttsEnabled.value = enabled
        vault.putBoolean(SecureVault.KEY_TTS_ENABLED, enabled)
        if (!enabled) {
            voiceOutput.stop()
            if (_status.value == "Speaking") _status.value = "Sleeping"
        }
    }

    fun setFastVoiceMode(enabled: Boolean) {
        _fastVoiceMode.value = enabled
        voiceOutput.fastVoiceMode = enabled
        vault.putBoolean(SecureVault.KEY_FAST_VOICE_MODE, enabled)
    }

    fun setProactiveCare(enabled: Boolean) {
        _proactiveCareEnabled.value = enabled
        vault.putBoolean(SecureVault.KEY_PROACTIVE_CARE, enabled)
    }

    fun setVoiceProfile(profile: String, preview: Boolean = true) {
        val femaleProfile = if (profile in VoiceOutputManager.FEMALE_PROFILES) profile else "Kore"
        _voiceProfile.value = femaleProfile
        voiceOutput.voiceProfile = femaleProfile
        voiceOutput.applyVoiceSelection()
        _activeVoiceEngine.value = voiceOutput.activeEngineSummary
        vault.putString(SecureVault.KEY_VOICE_PROFILE, femaleProfile)
        if (preview && _ttsEnabled.value) {
            val sample = when (femaleProfile) {
                "Leda" -> "হ্যালো স্যার! আমি সামি—প্রাণবন্ত কিশোরী কণ্ঠে আপনার সাথে কথা বলছি।"
                "Zephyr" -> "আসসালামু আলাইকুম স্যার, আমি সামি। স্পষ্ট ও উজ্জ্বল তরুণী কণ্ঠে প্রস্তুত আছি।"
                "Aoede" -> "আমি সামি, স্যার। কোমল ও স্বাভাবিক তরুণী কণ্ঠে বাস্তব ও স্পষ্ট উত্তরের জন্য প্রস্তুত।"
                else -> "আসসালামু আলাইকুম স্যার, আমি সামি। স্বাভাবিক ও উষ্ণ তরুণী কণ্ঠে কথা বলছি।"
            }
            replaySpeech(sample, preferNeural = true)
        }
    }

    fun setPersona(nextPersona: String, preview: Boolean = true) {
        _persona.value = nextPersona
        vault.putString(SecureVault.KEY_PERSONA, nextPersona)
        if (preview && _ttsEnabled.value) {
            val sample = when (nextPersona) {
                "jarvis" -> "JARVIS সচিব মোড চালু হয়েছে, স্যার। এখন থেকে শুধু তথ্য, যুক্তি ও বাস্তব ঝুঁকি স্পষ্ট জানাব।"
                "friend" -> "স্মার্ট বন্ধু মোড চালু হলো, স্যার—তোষামোদ ছাড়াই খোলামেলা ও বাস্তব কথা বলব।"
                "mentor" -> "মেন্টর মোড চালু হয়েছে, স্যার। প্রশংসা নয়, বরং কাজের আসল ত্রুটি ও বাস্তব করণীয় দেখিয়ে দেব।"
                else -> "স্টনিক মোড সক্রিয় হয়েছে, স্যার—আপনার খেয়াল রাখার পাশাপাশি যা সত্য ও বাস্তব, সেটাই স্পষ্ট বলব।"
            }
            replaySpeech(sample)
        }
    }

    fun setPhoneVoice(voiceName: String, preview: Boolean = true) {
        _selectedPhoneVoice.value = voiceName
        vault.putString(SecureVault.KEY_PHONE_TTS_VOICE, voiceName)
        voiceOutput.preferredPhoneVoiceName = voiceName
        voiceOutput.applyVoiceSelection()
        _activeVoiceEngine.value = voiceOutput.activeEngineSummary
        if (preview && _ttsEnabled.value) {
            replaySpeech("হ্যালো স্যার, ফোনের এই বাংলা কণ্ঠটি সেট করা হয়েছে।")
        }
    }

    fun saveApiSettings(apiKey: String, model: String) {
        val cleanKey = apiKey.replace(Regex("\\s+"), "").trim()
        val cleanModel = if (model in GeminiProvider.AVAILABLE_MODELS) model else GeminiProvider.DEFAULT_MODEL
        vault.putEncrypted(SecureVault.KEY_GEMINI_API, cleanKey)
        vault.putString(SecureVault.KEY_GEMINI_MODEL, cleanModel)
        _apiKeyState.value = vault.getDecrypted(SecureVault.KEY_GEMINI_API).ifBlank { cleanKey }
        _selectedModel.value = cleanModel
        _apiTestResult.value = null
    }

    fun testAndSaveApiKey(apiKey: String, model: String) {
        val cleanKey = apiKey.replace(Regex("\\s+"), "").trim()
        saveApiSettings(cleanKey, model)
        viewModelScope.launch {
            _isTestingApi.value = true
            val res = geminiProvider.verifyApiKey(cleanKey, model)
            if (res.ok && res.workingModel != _selectedModel.value) {
                _selectedModel.value = res.workingModel
                vault.putString(SecureVault.KEY_GEMINI_MODEL, res.workingModel)
            }
            _apiTestResult.value = res.ok to res.message
            _isTestingApi.value = false
        }
    }

    fun saveSyncSettings(syncUrl: String, repoSlug: String): Boolean {
        val validUrl = updateSyncManager.validateHttpsOrigin(syncUrl)
        val validRepo = updateSyncManager.validateRepoSlug(repoSlug)
        if (syncUrl.isNotBlank() && validUrl == null) {
            _syncStatusLabel.value = "সিঙ্ক URL অবশ্যই বৈধ https:// ঠিকানা হতে হবে।"
            return false
        }
        if (repoSlug.isNotBlank() && validRepo == null) {
            _syncStatusLabel.value = "GitHub রিপো ফরম্যাট সঠিক নয় (উদাহরণ: username/sami-redmi15-android)।"
            return false
        }
        val finalUrl = validUrl ?: ""
        val finalRepo = validRepo ?: ""
        _syncBaseUrl.value = finalUrl
        _githubRepoSlug.value = finalRepo
        vault.putString(SecureVault.KEY_SYNC_BASE_URL, finalUrl)
        vault.putString(SecureVault.KEY_GITHUB_REPO, finalRepo)
        checkSyncAndUpdatesNow()
        return true
    }

    fun checkSyncAndUpdatesNow() {
        if (_isSyncing.value) return
        viewModelScope.launch {
            _isSyncing.value = true
            when (val res = updateSyncManager.syncAndCheckUpdates(_syncBaseUrl.value, _githubRepoSlug.value)) {
                is SyncAndUpdateOutcome.Ready -> {
                    _remoteConfig.value = res.config
                    _updateInfo.value = res.update
                    _syncStatusLabel.value = "${res.sourceLabel} · ${res.update.noticeBengali}"
                }
                is SyncAndUpdateOutcome.OfflineOrError -> {
                    _syncStatusLabel.value = res.messageBengali
                }
            }
            _isSyncing.value = false
        }
    }

    fun canInstallUpdates(): Boolean = updateSyncManager.canRequestPackageInstalls()

    fun openInstallPermissionSettings() = updateSyncManager.openInstallPermissionSettings()

    fun installAvailableUpdate() {
        val dlUrl = _updateInfo.value?.apkDownloadUrl ?: return
        if (!updateSyncManager.canRequestPackageInstalls()) {
            _voiceNotice.value = "আপডেট ইনস্টলের জন্য প্রথমে 'Install unknown apps' অনুমতি চালু করুন, স্যার।"
            updateSyncManager.openInstallPermissionSettings()
            return
        }
        if (_isDownloadingUpdate.value) return
        viewModelScope.launch {
            _isDownloadingUpdate.value = true
            _downloadProgress.value = 0
            val result = updateSyncManager.downloadAndLaunchApkInstall(
                downloadUrl = dlUrl,
                syncOrigin = _syncBaseUrl.value,
                onProgress = { pct -> _downloadProgress.value = pct }
            )
            _isDownloadingUpdate.value = false
            result.onFailure { err ->
                _voiceNotice.value = err.message ?: "আপডেট ডাউনলোড করা যায়নি, স্যার।"
            }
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

    fun approvePendingAction(editedDraft: String = "") {
        val req = _pendingApproval.value ?: return
        _pendingApproval.value = null
        viewModelScope.launch {
            val res = req.onConfirm(editedDraft)
            val msg = when (res) {
                is ActionResult.Verified -> res.messageBengali
                is ActionResult.Failed -> res.reasonBengali
            }
            db.conversationDao().insert(ConversationEntity(role = "SAMI", text = msg))
            _status.value = "Sleeping"
            if (_ttsEnabled.value) {
                voiceOutput.speak(
                    msg,
                    onDone = {
                        _status.value = "Sleeping"
                        if (_handsFreeEnabled.value && !EmergencyStopController.halted.value) {
                            scheduleAutoRestartListening(550L)
                        } else {
                            SamiVoiceService.resumeAfterForegroundCapture()
                        }
                    }
                )
            } else if (_handsFreeEnabled.value && !EmergencyStopController.halted.value) {
                scheduleAutoRestartListening(450L)
            } else {
                SamiVoiceService.resumeAfterForegroundCapture()
            }
        }
    }

    fun dismissPendingAction() {
        _pendingApproval.value?.onReject?.invoke()
        _pendingApproval.value = null
        _status.value = "Sleeping"
        if (_handsFreeEnabled.value && !EmergencyStopController.halted.value) {
            scheduleAutoRestartListening(500L)
        } else {
            SamiVoiceService.resumeAfterForegroundCapture()
        }
    }

    fun setTtsRate(rate: Float) {
        val clamped = rate.coerceIn(0.7f, 1.5f)
        _ttsRate.value = clamped
        voiceOutput.speechRate = clamped
        vault.putString(SecureVault.KEY_TTS_SPEECH_RATE, clamped.toString())
    }

    override fun onCleared() {
        autoRestartJob?.cancel()
        voiceLaunchJob?.cancel()
        EmergencyStopController.unregisterListener(emergencyListener)
        cameraMonitor.stop()
        runCatching { manualRecognizer?.destroy() }
        SamiVoiceService.resumeAfterForegroundCapture()
        voiceOutput.shutdown()
        super.onCleared()
    }
}
