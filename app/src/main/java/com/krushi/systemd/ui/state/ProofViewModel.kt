package com.krushi.systemd.ui.state

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.krushi.systemd.LockInApplication
import com.krushi.systemd.config.SystemDConfig
import com.krushi.systemd.data.local.entity.TaskEntity
import com.krushi.systemd.data.local.entity.TaskLogic
import com.krushi.systemd.proof.ProofTextMatcher
import com.krushi.systemd.proof.ProofVerificationResult
import com.krushi.systemd.proof.ProofVerifier
import com.krushi.systemd.service.FocusTimerCoordinator
import com.krushi.systemd.timer.FocusEvaluation
import com.krushi.systemd.timer.FocusSessionMath
import com.krushi.systemd.timer.ProofButtonState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File

data class ProofCaptureUiState(
    val isOpen: Boolean = false,
    val isProcessing: Boolean = false,
    val isStrictSessionActive: Boolean = false,
    val canEndSessionEarly: Boolean = false,
    val activeSessionStartEpochMs: Long? = null,
    val selectableTasks: List<TaskEntity> = emptyList(),
    val selectedTaskId: Long? = null,
    val resolvedTaskTitle: String = "Study proof",
    val expectedKeywords: List<String> = emptyList(),
    val errorMessage: String? = null,
    val needsCameraSettings: Boolean = false,
    val verifiedBannerVisible: Boolean = false
)

@OptIn(ExperimentalCoroutinesApi::class)
class ProofViewModel(
    private val app: LockInApplication
) : ViewModel() {

    private val repository = app.repository
    private val deviceClock = app.deviceClock
    private val verifier = ProofVerifier(app)

    private val todayDateFlow = MutableStateFlow(repository.todayDate())
    private val isOpenFlow = MutableStateFlow(false)
    private val selectedTaskIdFlow = MutableStateFlow<Long?>(null)
    private val isProcessingFlow = MutableStateFlow(false)
    private val errorMessageFlow = MutableStateFlow<String?>(null)
    private val needsCameraSettingsFlow = MutableStateFlow(false)
    private val verifiedBannerVisibleFlow = MutableStateFlow(false)

    private var pendingPhotoTarget: Pair<File, Uri>? = null

    private val todayTasksFlow = todayDateFlow.flatMapLatest { date ->
        repository.observeTodayTasks(date)
    }

    val uiState: StateFlow<ProofCaptureUiState> = combine(
        isOpenFlow,
        isProcessingFlow,
        repository.observeTimerState(),
        todayTasksFlow,
        selectedTaskIdFlow,
        errorMessageFlow,
        needsCameraSettingsFlow,
        verifiedBannerVisibleFlow
    ) { values ->
        val isOpen = values[0] as Boolean
        val isProcessing = values[1] as Boolean
        val timerState = values[2] as com.krushi.systemd.data.local.entity.TimerStateEntity
        @Suppress("UNCHECKED_CAST")
        val todayTasks = values[3] as List<TaskEntity>
        val selectedId = values[4] as Long?
        val error = values[5] as String?
        val needsSettings = values[6] as Boolean
        val verifiedBanner = values[7] as Boolean

        val eval = FocusSessionMath.evaluate(
            state = timerState,
            nowEpochMs = deviceClock.nowEpochMs(),
            nowElapsedMs = deviceClock.nowElapsedMs(),
            currentBootCount = deviceClock.bootCount()
        )
        val runningSnap = (eval as? FocusEvaluation.Running)?.snapshot
        val isStrictActive = runningSnap?.isStrictMode == true
        val canUnlockEarly = isStrictActive && runningSnap.proofButtonState is ProofButtonState.UploadReady
        val sessionTasks = TaskLogic.filterSessionTasks(todayTasks)
        val selectable = if (isStrictActive && sessionTasks.isNotEmpty()) sessionTasks else todayTasks
        val chosenTask = selectable.firstOrNull { it.id == selectedId } ?: selectable.firstOrNull()

        val keywordSourceTitles = when {
            isStrictActive && sessionTasks.isNotEmpty() -> sessionTasks.map { it.title }
            chosenTask != null -> listOf(chosenTask.title)
            else -> emptyList()
        }
        val keywords = ProofTextMatcher.extractTaskKeywords(keywordSourceTitles)

        ProofCaptureUiState(
            isOpen = isOpen,
            isProcessing = isProcessing,
            isStrictSessionActive = isStrictActive,
            canEndSessionEarly = canUnlockEarly,
            activeSessionStartEpochMs = if (eval is FocusEvaluation.Running) timerState.sessionStartEpochMs else null,
            selectableTasks = selectable,
            selectedTaskId = chosenTask?.id,
            resolvedTaskTitle = chosenTask?.title ?: if (isStrictActive) "Strict focus session" else "Study proof",
            expectedKeywords = keywords,
            errorMessage = error,
            needsCameraSettings = needsSettings,
            verifiedBannerVisible = verifiedBanner
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = ProofCaptureUiState()
    )

    fun refreshDate() {
        val current = repository.todayDate()
        if (todayDateFlow.value != current) {
            todayDateFlow.value = current
        }
    }

    fun openProofCapture() {
        refreshDate()
        errorMessageFlow.value = null
        needsCameraSettingsFlow.value = false
        isOpenFlow.value = true
    }

    fun closeProofCapture() {
        if (isProcessingFlow.value) return
        isOpenFlow.value = false
        errorMessageFlow.value = null
        needsCameraSettingsFlow.value = false
    }

    fun selectTask(taskId: Long) {
        selectedTaskIdFlow.value = taskId
        errorMessageFlow.value = null
    }

    fun reportCameraPermissionDenied(permanentlyDenied: Boolean) {
        needsCameraSettingsFlow.value = permanentlyDenied
        errorMessageFlow.value = if (permanentlyDenied) {
            "Camera permission is blocked. Open App Settings to allow live photo capture."
        } else {
            "Camera permission is required to capture a live proof photo."
        }
    }

    fun createLivePhotoTarget(): Uri {
        val target = verifier.createLivePhotoTarget()
        pendingPhotoTarget = target
        errorMessageFlow.value = null
        needsCameraSettingsFlow.value = false
        return target.second
    }

    fun submitCapturedPhoto(captured: Boolean) {
        val target = pendingPhotoTarget
        pendingPhotoTarget = null
        if (!captured || target == null) {
            target?.first?.delete()
            return
        }
        val state = uiState.value
        val keywordTargets = buildKeywordTargets(state)
        viewModelScope.launch {
            isProcessingFlow.value = true
            errorMessageFlow.value = null
            try {
                val fingerprints = repository.getExistingProofFingerprints()
                val result = verifier.verifyLivePhoto(
                    photoFile = target.first,
                    photoUri = target.second,
                    taskId = state.selectedTaskId,
                    taskTitle = state.resolvedTaskTitle,
                    keywordTargets = keywordTargets,
                    existingFingerprints = fingerprints
                )
                handleVerificationResult(result)
            } finally {
                isProcessingFlow.value = false
            }
        }
    }

    fun submitPickedPdf(uri: Uri?) {
        if (uri == null) return
        val state = uiState.value
        val keywordTargets = buildKeywordTargets(state)
        viewModelScope.launch {
            isProcessingFlow.value = true
            errorMessageFlow.value = null
            try {
                val fingerprints = repository.getExistingProofFingerprints()
                val result = verifier.verifyPdf(
                    pdfUri = uri,
                    taskId = state.selectedTaskId,
                    taskTitle = state.resolvedTaskTitle,
                    keywordTargets = keywordTargets,
                    existingFingerprints = fingerprints,
                    activeSessionStartEpochMs = state.activeSessionStartEpochMs,
                    nowEpochMs = deviceClock.nowEpochMs()
                )
                handleVerificationResult(result)
            } finally {
                isProcessingFlow.value = false
            }
        }
    }

    private fun buildKeywordTargets(state: ProofCaptureUiState): List<String> =
        if (state.isStrictSessionActive && state.selectableTasks.isNotEmpty()) {
            state.selectableTasks.map { it.title }
        } else if (state.selectedTaskId != null) {
            listOf(state.resolvedTaskTitle)
        } else {
            emptyList()
        }

    private suspend fun handleVerificationResult(result: ProofVerificationResult) {
        when (result) {
            is ProofVerificationResult.Rejected -> {
                errorMessageFlow.value = result.reason
            }

            is ProofVerificationResult.Accepted -> {
                val outcome = repository.submitAcceptedProof(result)
                isOpenFlow.value = false
                errorMessageFlow.value = null
                needsCameraSettingsFlow.value = false
                if (outcome.endedSessionEarly) {
                    FocusTimerCoordinator.syncAndRecover(
                        context = app,
                        sourceTag = "PROOF_EARLY_UNLOCK",
                        allowServiceStart = true
                    )
                }
                app.triggerProofVerifiedBanner()
                verifiedBannerVisibleFlow.value = true
                delay(SystemDConfig.PROOF_VERIFIED_BANNER_MS)
                verifiedBannerVisibleFlow.value = false
            }
        }
    }

    class Factory(private val app: LockInApplication) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T =
            ProofViewModel(app) as T
    }
}
