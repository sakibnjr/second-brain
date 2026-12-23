package com.planner.android.ui.viewmodels

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import com.planner.android.data.models.IdeaEntity
import com.planner.android.data.repository.IdeaRepository
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

enum class IdeaTab {
    ACTIVE,
    ARCHIVED
}

class IdeaViewModel(
    private val repository: IdeaRepository,
    private val savedStateHandle: SavedStateHandle
) : ViewModel() {
    private val _currentTab = MutableStateFlow(
        savedStateHandle.get<String>(KEY_CURRENT_TAB)?.toIdeaTab() ?: IdeaTab.ACTIVE
    )
    val currentTab: StateFlow<IdeaTab> = _currentTab.asStateFlow()

    val searchQuery: StateFlow<String> = savedStateHandle.getStateFlow(KEY_SEARCH_QUERY, "")

    val ideas: StateFlow<List<IdeaEntity>> = combine(
        _currentTab,
        searchQuery,
        repository.activeIdeas,
        repository.archivedIdeas
    ) { tab, query, active, archived ->
        val list = if (tab == IdeaTab.ACTIVE) active else archived
        if (query.isBlank()) {
            list
        } else {
            list.filter { idea ->
                idea.title.contains(query, ignoreCase = true) ||
                        idea.content.contains(query, ignoreCase = true)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun setTab(tab: IdeaTab) {
        _currentTab.value = tab
        savedStateHandle[KEY_CURRENT_TAB] = tab.name
    }

    fun setSearchQuery(query: String) {
        savedStateHandle[KEY_SEARCH_QUERY] = query
    }

    fun createIdea(title: String, content: String = "") {
        if (title.isBlank()) return
        viewModelScope.launch {
            repository.createIdea(title = title.trim(), content = content.trim())
        }
    }

    fun toggleArchive(idea: IdeaEntity) {
        viewModelScope.launch {
            repository.toggleArchive(idea)
        }
    }

    fun deleteIdea(ideaId: String) {
        viewModelScope.launch {
            repository.deleteIdea(ideaId)
        }
    }

    private companion object {
        const val KEY_CURRENT_TAB = "idea_current_tab"
        const val KEY_SEARCH_QUERY = "idea_search_query"
    }
}

private fun String.toIdeaTab(): IdeaTab = IdeaTab.values().firstOrNull { it.name == this }
    ?: IdeaTab.ACTIVE

class IdeaViewModelFactory(private val repository: IdeaRepository) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(IdeaViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return IdeaViewModel(repository, SavedStateHandle()) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }

    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        if (modelClass.isAssignableFrom(IdeaViewModel::class.java)) {
            @Suppress("UNCHECKED_CAST")
            return IdeaViewModel(repository, extras.createSavedStateHandle()) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class")
    }
}
