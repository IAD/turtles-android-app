package com.iad.turtles.feature.importer

import android.content.Context
import android.net.Uri
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.Data
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.iad.turtles.core.network.UrlValidationResult
import com.iad.turtles.core.network.UrlValidator
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException

@HiltWorker
class ImportWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val processor: ImportMediaProcessor,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val uri = inputData.getString(ImportContract.KEY_URI)
        val mime = inputData.getString(ImportContract.KEY_MIME)
        val url = inputData.getString(ImportContract.KEY_URL)
        if (uri == null && url == null) {
            return Result.failure(workDataOf(ImportContract.KEY_STATUS to ImportContract.STATUS_FAILED, ImportContract.KEY_ERROR to "No import source"))
        }
        var lastReported = -100
        val reporter = ProgressReporter { percent, message ->
            setProgress(workDataOf(ImportContract.KEY_PROGRESS to percent, ImportContract.KEY_MESSAGE to message))
            if (percent - lastReported >= 10 || percent >= 100) {
                lastReported = percent
                setForeground(ImportNotifications.foregroundInfo(applicationContext, percent, message))
            }
        }
        return try {
            setForeground(ImportNotifications.foregroundInfo(applicationContext, 0, "Preparing import..."))
            val outcome = when {
                uri != null -> processor.importFromUri(Uri.parse(uri), mime, reporter)
                url != null -> {
                    when (val validation = UrlValidator.validate(url)) {
                        is UrlValidationResult.Valid -> processor.importFromUrl(validation.url, reporter)
                        is UrlValidationResult.Invalid -> throw IllegalArgumentException(validation.reason)
                    }
                }
                else -> throw IllegalArgumentException("No import source")
            }
            when (outcome) {
                is ImportOutcome.Success -> Result.success(workDataOf(ImportContract.KEY_STATUS to ImportContract.STATUS_DONE))
                ImportOutcome.NotFound -> Result.success(workDataOf(ImportContract.KEY_STATUS to ImportContract.STATUS_NOT_FOUND))
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Throwable) {
            Result.failure(
                workDataOf(
                    ImportContract.KEY_STATUS to ImportContract.STATUS_FAILED,
                    ImportContract.KEY_ERROR to (error.message ?: "Import failed"),
                ),
            )
        }
    }
}
