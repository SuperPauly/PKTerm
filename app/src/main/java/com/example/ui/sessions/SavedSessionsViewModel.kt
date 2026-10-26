package com.example.ui.sessions

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.model.SavedSessionEntity
import com.example.data.model.SshKeyEntity
import com.example.data.repository.SavedSessionRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.net.InetSocketAddress
import java.net.Socket

data class SavedSessionsUiState(
    val sessions: List<SavedSessionEntity> = emptyList(),
    val filteredSessions: List<SavedSessionEntity> = emptyList(),
    val availableKeys: List<SshKeyEntity> = emptyList(),
    val groups: List<String> = emptyList(),
    val searchQuery: String = "",
    val selectedGroup: String? = null,
    val favoritesOnly: Boolean = false,
    val showEditDialog: Boolean = false,
    val editingSession: SavedSessionEntity? = null,
    val sessionToDelete: SavedSessionEntity? = null,
    val isTestingConnection: Boolean = false,
    val testConnectionMessage: String? = null
)

class SavedSessionsViewModel(
    private val repository: SavedSessionRepository
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _selectedGroup = MutableStateFlow<String?>(null)
    private val _favoritesOnly = MutableStateFlow(false)
    private val _showEditDialog = MutableStateFlow(false)
    private val _editingSession = MutableStateFlow<SavedSessionEntity?>(null)
    private val _sessionToDelete = MutableStateFlow<SavedSessionEntity?>(null)
    private val _isTestingConnection = MutableStateFlow(false)
    private val _testConnectionMessage = MutableStateFlow<String?>(null)

    private val dbDataFlow = combine(
        repository.allSessions,
        repository.allKeys,
        repository.allGroups
    ) { sessions, keys, groups ->
        Triple(sessions, keys, groups)
    }

    private val filterFlow = combine(
        _searchQuery,
        _selectedGroup,
        _favoritesOnly
    ) { query, groupFilter, favOnly ->
        Triple(query, groupFilter, favOnly)
    }

    private val dialogStateFlow = combine(
        _showEditDialog,
        _editingSession,
        _sessionToDelete
    ) { showEdit, editing, toDelete ->
        Triple(showEdit, editing, toDelete)
    }

    private val testConnectionStateFlow = combine(
        _isTestingConnection,
        _testConnectionMessage
    ) { isTesting, message ->
        Pair(isTesting, message)
    }

    val uiState: StateFlow<SavedSessionsUiState> = combine(
        dbDataFlow,
        filterFlow,
        dialogStateFlow,
        testConnectionStateFlow
    ) { (sessions, keys, groups), (query, groupFilter, favOnly), (showEdit, editing, toDelete), (isTesting, testMsg) ->
        val filtered = sessions.filter { session ->
            val matchesQuery = query.isBlank() ||
                session.name.contains(query, ignoreCase = true) ||
                session.host.contains(query, ignoreCase = true) ||
                session.username.contains(query, ignoreCase = true) ||
                session.groupTag.contains(query, ignoreCase = true)

            val matchesGroup = groupFilter == null || session.groupTag.equals(groupFilter, ignoreCase = true)
            val matchesFav = !favOnly || session.isFavorite

            matchesQuery && matchesGroup && matchesFav
        }

        SavedSessionsUiState(
            sessions = sessions,
            filteredSessions = filtered,
            availableKeys = keys,
            groups = groups,
            searchQuery = query,
            selectedGroup = groupFilter,
            favoritesOnly = favOnly,
            showEditDialog = showEdit,
            editingSession = editing,
            sessionToDelete = toDelete,
            isTestingConnection = isTesting,
            testConnectionMessage = testMsg
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SavedSessionsUiState()
    )

    init {
        viewModelScope.launch {
            repository.purgeLegacyMockConnections()
        }
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setSelectedGroup(group: String?) {
        _selectedGroup.value = group
    }

    fun toggleFavoritesOnly() {
        _favoritesOnly.value = !_favoritesOnly.value
    }

    fun openCreateSession() {
        _editingSession.value = null
        _showEditDialog.value = true
        _testConnectionMessage.value = null
    }

    fun openEditSession(session: SavedSessionEntity) {
        _editingSession.value = session
        _showEditDialog.value = true
        _testConnectionMessage.value = null
    }

    fun dismissEditSession() {
        _showEditDialog.value = false
        _editingSession.value = null
        _testConnectionMessage.value = null
    }

    fun saveSession(session: SavedSessionEntity) {
        viewModelScope.launch {
            repository.saveSession(session)
            dismissEditSession()
        }
    }

    fun confirmDelete(session: SavedSessionEntity) {
        _sessionToDelete.value = session
    }

    fun cancelDelete() {
        _sessionToDelete.value = null
    }

    fun executeDelete() {
        val session = _sessionToDelete.value ?: return
        viewModelScope.launch {
            repository.deleteSession(session)
            _sessionToDelete.value = null
        }
    }

    fun toggleFavorite(session: SavedSessionEntity) {
        viewModelScope.launch {
            repository.toggleFavorite(session.id, session.isFavorite)
        }
    }

    fun cloneSession(session: SavedSessionEntity) {
        viewModelScope.launch {
            repository.cloneSession(session)
        }
    }

    fun updateLastConnected(sessionId: String) {
        viewModelScope.launch {
            repository.updateLastConnected(sessionId)
        }
    }

    fun testConnection(host: String, port: Int) {
        val cleanHost = host.trim()
        if (cleanHost.isEmpty()) {
            _testConnectionMessage.value = "✗ Please enter a valid hostname or IP address first."
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            _isTestingConnection.value = true
            _testConnectionMessage.value = "⏳ Testing TCP & SSH handshake to $cleanHost:$port..."
            try {
                val result = com.example.data.ssh.SshService.testServerReachability(cleanHost, port)
                _testConnectionMessage.value = result.getOrElse { err ->
                    err.message ?: "✗ Could not reach $cleanHost:$port"
                }
            } catch (e: Exception) {
                _testConnectionMessage.value = "✗ Could not reach $cleanHost:$port (${e.message ?: "Timeout/Unreachable"})"
            } finally {
                _isTestingConnection.value = false
            }
        }
    }

    fun clearTestMessage() {
        _testConnectionMessage.value = null
    }

    class Factory(private val repository: SavedSessionRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return SavedSessionsViewModel(repository) as T
        }
    }
}
