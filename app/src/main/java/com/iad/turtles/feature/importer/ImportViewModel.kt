package com.iad.turtles.feature.importer

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.Constraints
import androidx.work.Data
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.workDataOf
import com.iad.turtles.core.network.UrlValidationResult
import com.iad.turtles.core.network.UrlValidator
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ImportUiState(
    val urlInput: String = "",
    val urlError: String? = null,
    val isRunning: Boolean = false,
    val progress: Int = 0,
    val progressMessage: String? = null,
    val statusMessage: String? = null,
    val errorMessage: String? = null,
)

@HiltViewModel
class ImportViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
) : ViewModel() {
    private val workManager: WorkManager = WorkManager.getInstance(context)
    private val _uiState = MutableStateFlow(ImportUiState())
    val uiState: StateFlow<ImportUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            workManager.getWorkInfosForUniqueWorkFlow(ImportContract.UNIQUE_WORK_NAME).collect { infos ->
                val info = infos.firstOrNull()
                _uiState.update { current -> applyWorkInfo(current, info) }
            }
        }
    }

    private fun applyWorkInfo(current: ImportUiState, info: WorkInfo?): ImportUiState {
        if (info == null) {
            return current.copy(isRunning = false, progress = 0, progressMessage = null)
        }
        return when (info.state) {
            WorkInfo.State.ENQUEUED, WorkInfo.State.BLOCKED, WorkInfo.State.RUNNING -> {
                val progress = info.progress.getInt(ImportContract.KEY_PROGRESS, 0)
                val message = info.progress.getString(ImportContract.KEY_MESSAGE)
                current.copy(
                    isRunning = true,
                    progress = progress,
                    progressMessage = message ?: "Preparing import...",
                    statusMessage = null,
                    errorMessage = null,
                )
            }
            WorkInfo.State.SUCCEEDED -> {
                val status = info.outputData.getString(ImportContract.KEY_STATUS)
                val message = if (status == ImportContract.STATUS_NOT_FOUND) "No turtle found" else "Import finished"
                current.copy(
                    isRunning = false,
                    progress = 100,
                    progressMessage = null,
                    statusMessage = message,
                    errorMessage = null,
                )
            }
            WorkInfo.State.FAILED -> current.copy(
                isRunning = false,
                progressMessage = null,
                statusMessage = null,
                errorMessage = info.outputData.getString(ImportContract.KEY_ERROR) ?: "Import failed",
            )
            WorkInfo.State.CANCELLED -> current.copy(
                isRunning = false,
                progressMessage = null,
                statusMessage = "Import cancelled",
                errorMessage = null,
            )
        }
    }

    fun onUrlChanged(value: String) {
        _uiState.update { it.copy(urlInput = value, urlError = null) }
    }

    fun importFromUrl() {
        if (_uiState.value.isRunning) {
            _uiState.update { it.copy(errorMessage = "An import is already running") }
            return
        }
        when (val validation = UrlValidator.validate(_uiState.value.urlInput)) {
            is UrlValidationResult.Invalid -> _uiState.update { it.copy(urlError = validation.reason) }
            is UrlValidationResult.Valid -> {
                _uiState.update { it.copy(urlError = null, statusMessage = null, errorMessage = null) }
                val request = OneTimeWorkRequestBuilder<ImportWorker>()
                    .setInputData(workDataOf(ImportContract.KEY_URL to validation.url))
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    )
                    .addTag(ImportContract.TAG)
                    .build()
                enqueue(request)
            }
        }
    }

    fun importFromGallery(uri: Uri, mimeType: String?) {
        if (_uiState.value.isRunning) {
            _uiState.update { it.copy(errorMessage = "An import is already running") }
            return
        }
        try {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
            // Photo Picker grants are not always persistable; the URI still remains readable.
        }
        val data = workDataOf(ImportContract.KEY_URI to uri.toString())
        val builder = OneTimeWorkRequestBuilder<ImportWorker>().addTag(ImportContract.TAG)
        val mime = mimeType ?: context.contentResolver.getType(uri)
        if (mime != null) {
            builder.setInputData(Data.Builder().putString(ImportContract.KEY_URI, uri.toString()).putString(ImportContract.KEY_MIME, mime).build())
        } else {
            builder.setInputData(data)
        }
        _uiState.update { it.copy(statusMessage = null, errorMessage = null) }
        enqueue(builder.build())
    }

    private fun enqueue(request: androidx.work.OneTimeWorkRequest) {
        workManager.enqueueUniqueWork(
            ImportContract.UNIQUE_WORK_NAME,
            ExistingWorkPolicy.KEEP,
            request,
        )
    }

    fun cancelImport() {
        workManager.cancelUniqueWork(ImportContract.UNIQUE_WORK_NAME)
    }
}
