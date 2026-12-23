package com.planner.android.ui.viewmodels

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.planner.android.data.database.AppDatabase
import com.planner.android.data.repository.LearningRepository
import com.planner.android.sync.SyncWorker
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class ShareSaveSuccess(
    val resourceId: String,
    val status: String,
    val duplicate: Boolean
)

class ShareSaveViewModel(application: Application) : AndroidViewModel(application) {
    private val repository = LearningRepository(
        AppDatabase.getDatabase(application),
        application
    )

    private val _isSaving = MutableStateFlow(false)
    val isSaving = _isSaving.asStateFlow()

    private val _success = MutableStateFlow<ShareSaveSuccess?>(null)
    val success = _success.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage = _errorMessage.asStateFlow()

    fun save(title: String, url: String, provider: String) {
        if (title.isBlank() || _isSaving.value || _success.value != null) return

        _isSaving.value = true
        _errorMessage.value = null
        viewModelScope.launch {
            try {
                val result = repository.createResourceWithResult(
                    title = title.trim(),
                    url = url,
                    provider = provider,
                    status = "planned"
                )
                if (result.created) {
                    runCatching {
                        SyncWorker.enqueueImmediateSync(getApplication())
                    }
                }
                _success.value = ShareSaveSuccess(
                    resourceId = result.resource.id,
                    status = result.resource.status,
                    duplicate = !result.created
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _errorMessage.value = error.localizedMessage
                    ?.takeIf { it.isNotBlank() }
                    ?: "Could not save this link. Please try again."
            } finally {
                _isSaving.value = false
            }
        }
    }
}
