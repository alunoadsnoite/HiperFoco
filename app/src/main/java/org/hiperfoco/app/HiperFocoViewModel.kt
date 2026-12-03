package org.hiperfoco.app

import android.app.Application
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException

internal class HiperFocoViewModel(application: Application) : AndroidViewModel(application) {
    private val dao = HiperFocoDatabase.get(application).universeDao()

    private val _readError = MutableStateFlow(false)
    val readError = _readError.asStateFlow()

    val universes = dao.observeUniverses()
        .catch { error ->
            if (error !is SQLiteException) throw error
            _readError.value = true
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    data class Editor(
        @androidx.annotation.StringRes val title: Int,
        val isUniverse: Boolean,
        val name: String,
        val icon: String? = null,
        val color: Long = 0xFF6554A4,
        val note: String? = null,
        val save: suspend (String, String?, Long) -> Boolean,
        val saving: Boolean = false,
        @androidx.annotation.StringRes val error: Int? = null,
    )

    data class Deletion(
        @androidx.annotation.StringRes val message: Int,
        val name: String,
        val delete: suspend () -> Unit,
        val saving: Boolean = false,
        @androidx.annotation.StringRes val error: Int? = null,
    )

    private val _editor = MutableStateFlow<Editor?>(null)
    val editor = _editor.asStateFlow()

    private val _deletion = MutableStateFlow<Deletion?>(null)
    val deletion = _deletion.asStateFlow()

    private val _timerSeconds = MutableStateFlow(0L)
    val timerSeconds = _timerSeconds.asStateFlow()
    private var timerJob: kotlinx.coroutines.Job? = null

    private val _breakReminder = MutableStateFlow(false)
    val breakReminder = _breakReminder.asStateFlow()

    private val _exportJson = MutableStateFlow<String?>(null)
    val exportJson = _exportJson.asStateFlow()

    private val _exportError = MutableStateFlow<Int?>(null)
    val exportError = _exportError.asStateFlow()

    fun editUniverse(universe: Universe? = null) {
        _editor.value = Editor(
            title = if (universe == null) R.string.new_universe else R.string.edit_universe,
            isUniverse = true,
            name = universe?.name.orEmpty(),
            icon = universe?.icon,
            color = universe?.color ?: 0xFF6554A4,
            save = { name, icon, color ->
                if (universe == null) dao.insertUniverse(Universe(name, icon = icon, color = color)) != -1L
                else dao.updateUniverse(Universe(name, icon = icon, color = color, id = universe.id)) > 0
            },
        )
    }

    fun setUniverseIconColor(icon: String?, color: Long) {
        val current = _editor.value ?: return
        if (!current.saving) _editor.value = current.copy(icon = icon, color = color, error = null)
    }

    fun editTopic(universeId: Long, topic: Topic? = null) {
        _editor.value = Editor(
            title = if (topic == null) R.string.new_topic else R.string.edit_topic,
            isUniverse = false,
            name = topic?.name.orEmpty(),
            note = topic?.note,
            save = { name, _, _ ->
                val note = currentNote()
                if (topic == null) dao.insertTopic(Topic(universeId, name, note = note)) != -1L
                else dao.updateTopic(Topic(universeId, name, note = note, done = topic.done, id = topic.id)) > 0
            },
        )
    }

    private fun currentNote(): String? {
        return _editor.value?.note
    }

    fun changeName(name: String) {
        val current = _editor.value ?: return
        if (!current.saving) _editor.value = current.copy(name = name, error = null)
    }

    fun dismissEditor() {
        if (_editor.value?.saving == false) _editor.value = null
    }

    fun saveName() {
        val current = _editor.value ?: return
        val name = current.name.trim()
        if (current.saving || name.isEmpty()) return
        _editor.value = current.copy(saving = true, error = null)
        viewModelScope.launch {
            _editor.value = try {
                if (current.save(name, current.icon, current.color)) null
                else current.copy(error = R.string.duplicate_name)
            } catch (_: SQLiteException) {
                current.copy(error = R.string.save_error)
            }
        }
    }

    fun saveTopicNote(note: String?) {
        val current = _editor.value ?: return
        if (current.saving) return
        _editor.value = current.copy(note = note, error = null)
    }

    fun saveUniverseAppearance() {
        val current = _editor.value ?: return
        if (current.saving) return
        // A aparência é persistida junto com o nome ao salvar; este método
        // serve para aplicar a escolha de ícone/cor sem fechar o editor.
        _editor.value = current.copy(error = null)
    }

    fun confirmDelete(universe: Universe) {
        _deletion.value = Deletion(
            message = R.string.delete_universe_prompt,
            name = universe.name,
            delete = { dao.deleteUniverse(universe.id) },
        )
    }

    fun confirmDelete(topic: Topic) {
        _deletion.value = Deletion(
            message = R.string.delete_topic_prompt,
            name = topic.name,
            delete = { dao.deleteTopic(topic.id) },
        )
    }

    fun dismissDeletion() {
        if (_deletion.value?.saving == false) _deletion.value = null
    }

    fun delete() {
        val current = _deletion.value ?: return
        if (current.saving) return
        _deletion.value = current.copy(saving = true, error = null)
        viewModelScope.launch {
            _deletion.value = try {
                current.delete()
                null
            } catch (_: SQLiteException) {
                current.copy(error = R.string.delete_error)
            }
        }
    }

    fun toggleTopicDone(universeId: Long, topicId: Long, done: Boolean) {
        viewModelScope.launch {
            dao.toggleTopicDone(topicId, done)
        }
    }

    fun startTimer() {
        if (timerJob?.isActive == true) return
        timerJob = viewModelScope.launch {
            while (isActive) {
                delay(1000)
                val seconds = _timerSeconds.value + 1
                _timerSeconds.value = seconds
                if (seconds > 0 && seconds % BREAK_INTERVAL_SECONDS == 0L) {
                    _breakReminder.value = true
                }
            }
        }
    }

    fun startSession() {
        resetTimer()
        startTimer()
    }

    fun stopTimer() {
        timerJob?.cancel()
        timerJob = null
    }

    fun resetTimer() {
        stopTimer()
        _timerSeconds.value = 0
        _breakReminder.value = false
    }

    fun dismissBreakReminder() {
        _breakReminder.value = false
    }

    fun formatTime(seconds: Long): String {
        val h = seconds / 3600
        val m = (seconds % 3600) / 60
        val s = seconds % 60
        return if (h > 0) "%02d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
    }

    data class BackupTransfer(
        val busy: Boolean = false,
        val pending: List<UniverseWithTopics>? = null,
        val message: String? = null,
    )

    private val _backupTransfer = MutableStateFlow(BackupTransfer())
    val backupTransfer = _backupTransfer.asStateFlow()

    suspend fun exportToJson(): String = withContext(Dispatchers.Default) {
        CatalogBackup.encode(dao.observeUniverses().first())
    }

    fun saveBackup(uri: Uri, json: String) {
        transferBackup("Não foi possível salvar o backup.") {
            getApplication<Application>().contentResolver.openOutputStream(uri, "wt")
                ?.bufferedWriter(Charsets.UTF_8)?.use { it.write(json) }
                ?: throw IOException("Unable to open backup destination")
            BackupTransfer(message = "Backup salvo.")
        }
    }

    fun prepareRestore(uri: Uri) {
        transferBackup("Não foi possível ler um backup válido do HiperFoco.") {
            val json = getApplication<Application>().contentResolver.openInputStream(uri)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IOException("Unable to open backup")
            BackupTransfer(pending = CatalogBackup.decode(json))
        }
    }

    fun restoreBackup() {
        val entries = _backupTransfer.value.pending ?: return
        transferBackup("Não foi possível restaurar o backup. Os dados atuais foram preservados.") {
            dao.restoreCatalog(entries)
            BackupTransfer(message = "Backup restaurado.")
        }
    }

    fun clearBackupTransfer() {
        if (!_backupTransfer.value.busy) _backupTransfer.value = BackupTransfer()
    }

    private fun transferBackup(errorMessage: String, action: suspend () -> BackupTransfer) {
        if (_backupTransfer.value.busy) return
        _backupTransfer.value = BackupTransfer(busy = true)
        viewModelScope.launch {
            _backupTransfer.value = try {
                withContext(Dispatchers.IO) { action() }
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                BackupTransfer(message = errorMessage)
            }
        }
    }

    fun requestExport() {
        viewModelScope.launch {
            _exportJson.value = try {
                exportToJson()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                _exportError.value = R.string.export_error
                null
            }
        }
    }

    fun clearExport() {
        _exportJson.value = null
        _exportError.value = null
    }

    private companion object {
        private const val BREAK_INTERVAL_SECONDS = 900L
    }
}
