package com.planner.android.ui.viewmodels

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.planner.android.data.models.LearningResourceEntity
import com.planner.android.data.repository.LearningRepository
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class LearningViewModel(
    private val repository: LearningRepository,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {
    private val _isLoading = MutableStateFlow(true)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    val resources: StateFlow<List<LearningResourceEntity>> = repository.allResources
        .onEach { _isLoading.value = false }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeCount: StateFlow<Int> = repository.activeResources
        .map { it.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val searchQuery: StateFlow<String> = savedStateHandle.getStateFlow(KEY_SEARCH_QUERY, "")
    val statusFilter: StateFlow<String> = savedStateHandle.getStateFlow(KEY_STATUS_FILTER, "all")
    val platformFilter: StateFlow<String?> =
        savedStateHandle.getStateFlow<String?>(KEY_PLATFORM_FILTER, null)

    fun setSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
    }

    fun setStatusFilter(filter: String) {
        savedStateHandle[KEY_STATUS_FILTER] = filter
    }

    fun setPlatformFilter(filter: String?) {
        if (filter == null) {
            savedStateHandle.remove(KEY_PLATFORM_FILTER)
        } else {
            savedStateHandle[KEY_PLATFORM_FILTER] = filter
        }
    }

    fun createResource(title: String, url: String? = null, provider: String? = null) {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.createResource(title = title.trim(), url = url?.trim(), provider = provider?.trim())
        }
    }

    fun updateProgress(resourceId: String, progress: Int) {
        viewModelScope.launch {
            repository.updateProgress(resourceId, progress.coerceIn(0, 100))
        }
    }

    fun deleteResource(resourceId: String) {
        viewModelScope.launch {
            repository.deleteResource(resourceId)
        }
    }

    private companion object {
        const val KEY_SEARCH_QUERY = "learning_search_query"
        const val KEY_STATUS_FILTER = "learning_status_filter"
        const val KEY_PLATFORM_FILTER = "learning_platform_filter"
    }
}

class LearningViewModelFactory(private val repository: LearningRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(LearningViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return LearningViewModel(repository, SavedStateHandle()) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }

    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        if (modelClass.isAssignableFrom(LearningViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return LearningViewModel(repository, extras.createSavedStateHandle()) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
