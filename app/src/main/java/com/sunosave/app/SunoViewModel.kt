package com.sunosave.app

import android.app.Application
import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sunosave.app.data.TrackRepository
import com.sunosave.app.extract.SunoExtractor
import com.sunosave.app.extract.SunoLinks
import com.sunosave.app.media.DownloadCenter
import com.sunosave.app.media.DownloadRequest
import com.sunosave.app.media.DownloadUiState
import com.sunosave.app.media.NotificationChannels
import com.sunosave.app.media.PlayerCenter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SunoViewModel(app: Application) : AndroidViewModel(app) {
    private val application = app
    private val prefs = app.sunoSaveAppPrefs()
    private val repository = TrackRepository(app)
    private val extractor = SunoExtractor(app)
    private var previewJob: Job? = null

    val settings: StateFlow<AppSettings> = prefs.settings
    val downloadState: StateFlow<DownloadUiState> = DownloadCenter.state
    val playerState = PlayerCenter.state

    val allTracks: StateFlow<List<TrackEntity>> =
        repository.tracks.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    private val query = MutableStateFlow("")
    private val sort = MutableStateFlow(SortMode.DATE)
    val visibleTracks: StateFlow<List<TrackEntity>> =
        combine(allTracks, query, sort) { tracks, text, mode ->
            val needle = text.trim()
            val filtered = if (needle.isEmpty()) tracks else tracks.filter {
                it.title.contains(needle, ignoreCase = true) ||
                    it.lyrics.contains(needle, ignoreCase = true)
            }
            when (mode) {
                SortMode.DATE -> filtered.sortedByDescending { it.savedAt }
                SortMode.TITLE -> filtered.sortedBy { it.title.lowercase() }
            }
        }.stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())

    var urlText by mutableStateOf("")
        private set
    var selectedFormat by mutableStateOf(prefs.cached.defaultFormat)
        private set
    var preview by mutableStateOf<SunoPreview?>(null)
        private set
    var previewLoading by mutableStateOf(false)
        private set
    var previewError by mutableStateOf<ErrorCode?>(null)
        private set
    var signedIn by mutableStateOf(extractor.hasSession())
        private set
    var webFallbackUrl by mutableStateOf<String?>(null)
        private set
    var sortMode by mutableStateOf(SortMode.DATE)
        private set
    var libraryQuery by mutableStateOf("")
        private set
    var message by mutableStateOf<Int?>(null)
        private set

    fun setUrl(value: String) {
        urlText = value
        previewError = null
        if (preview != null) preview = null
    }

    fun onShareText(text: String) {
        val link = SunoLinks.findFirst(text)
        if (link == null) {
            message = R.string.toast_no_suno_link
            return
        }
        urlText = link
        loadPreview()
    }

    fun pasteFromClipboard(text: String?) {
        if (text.isNullOrBlank()) {
            message = R.string.home_clipboard_empty
            return
        }
        val link = SunoLinks.findFirst(text)
        if (link == null) {
            message = R.string.home_clipboard_no_url
            return
        }
        urlText = link
        loadPreview()
    }

    fun loadPreview() {
        val link = SunoLinks.normalize(urlText) ?: run {
            preview = null
            previewError = ErrorCode.INVALID_LINK
            return
        }
        urlText = link
        previewJob?.cancel()
        previewLoading = true
        preview = null
        previewError = null
        webFallbackUrl = null
        DownloadCenter.clearFinished()
        previewJob = viewModelScope.launch {
            try {
                val loaded = extractor.extract(link)
                preview = loaded
                selectedFormat = prefs.cached.defaultFormat
                previewError = null
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val code = error.toErrorCode()
                if (code == ErrorCode.WEBVIEW_REQUIRED) {
                    webFallbackUrl = link
                } else if (code == ErrorCode.SUNO_CHANGED) {
                    webFallbackUrl = link
                } else {
                    previewError = code
                }
            } finally {
                previewLoading = false
            }
        }
    }

    fun completeWebFallback(web: WebExtraction) {
        webFallbackUrl = null
        previewJob?.cancel()
        if (SunoLinks.normalize(web.url) == null) {
            previewLoading = false
            previewError = if (web.url.contains("/sign-in", ignoreCase = true) ||
                web.url.contains("/login", ignoreCase = true)
            ) {
                ErrorCode.LOGIN_REQUIRED
            } else {
                ErrorCode.SUNO_CHANGED
            }
            return
        }
        previewLoading = true
        previewError = null
        previewJob = viewModelScope.launch {
            try {
                preview = extractor.extractWithWeb(web)
                selectedFormat = prefs.cached.defaultFormat
            } catch (error: CancellationException) {
                throw error
            } catch (error: Throwable) {
                val code = error.toErrorCode()
                previewError = if (code == ErrorCode.WEBVIEW_REQUIRED) ErrorCode.UNKNOWN else code
            } finally {
                previewLoading = false
            }
        }
    }

    fun cancelWebFallback() {
        webFallbackUrl = null
        previewError = ErrorCode.SUNO_CHANGED
    }

    fun selectFormat(format: AudioFormat) {
        selectedFormat = format
    }

    fun retry() {
        if (urlText.isNotBlank()) loadPreview()
    }

    fun openAccountAfterLoginRequired() {
        // The screen is opened by the UI; keep the error so the user can retry after signing in.
        refreshAuth()
    }

    fun startDownload() {
        val current = preview ?: return
        if (downloadState.value is DownloadUiState.Running) return
        if (current.isPrivate && !signedIn) {
            previewError = ErrorCode.LOGIN_REQUIRED
            return
        }
        if (Build.VERSION.SDK_INT <= 28 &&
            application.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) {
            message = R.string.toast_storage_permission
            return
        }
        val request = DownloadRequest.fromPreview(
            preview = current,
            format = selectedFormat,
            saveTxt = prefs.cached.saveTxt,
            folder = prefs.cached.folder,
        )
        DownloadCenter.start(application, request)
        message = R.string.home_download_started
    }

    fun cancelDownload() {
        DownloadCenter.cancel()
    }

    fun refreshAuth() {
        signedIn = extractor.hasSession()
    }

    fun setTheme(mode: ThemeMode) {
        viewModelScope.launch { prefs.setTheme(mode) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            prefs.setLanguage(language)
            runCatching { NotificationChannels.ensure(application) }
        }
    }

    fun setDefaultFormat(format: AudioFormat) {
        viewModelScope.launch { prefs.setDefaultFormat(format) }
        if (preview == null) selectedFormat = format
    }

    fun setSaveTxt(enabled: Boolean) {
        viewModelScope.launch { prefs.setSaveTxt(enabled) }
    }

    fun setFolder(folder: SaveFolder) {
        viewModelScope.launch { prefs.setFolder(folder) }
    }

    fun updateQuery(value: String) {
        libraryQuery = value
        query.value = value
    }

    fun changeSortMode(mode: SortMode) {
        sortMode = mode
        sort.value = mode
    }

    fun play(tracks: List<TrackEntity>, index: Int) {
        val track = tracks.getOrNull(index) ?: return
        val exists = track.audioUri.isNotBlank()
        if (!exists) {
            message = R.string.library_no_file
            return
        }
        PlayerCenter.startQueue(application, tracks, index)
    }

    fun deleteTrack(track: TrackEntity, deleteFile: Boolean) {
        viewModelScope.launch {
            try {
                if (deleteFile && PlayerCenter.state.value.current?.id == track.id) {
                    PlayerCenter.stop(application)
                }
                val result = repository.delete(track, deleteFile)
                message = when {
                    !deleteFile -> R.string.delete_done_list
                    result.filesDeleted -> R.string.delete_done_file
                    else -> R.string.delete_done_file_partial
                }
            } catch (error: Throwable) {
                message = R.string.delete_error
            }
        }
    }

    fun clearMessage() {
        message = null
    }

    fun consumeDownloadState() {
        DownloadCenter.clearFinished()
    }

    fun shareText(text: String) {
        val clipboard = application.getSystemService(android.content.ClipboardManager::class.java)
        runCatching {
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText(application.getString(R.string.app_name), text))
        }.onSuccess { message = R.string.toast_lyrics_copied }
            .onFailure { message = R.string.lyrics_copy_failed }
    }
}

private fun Application.sunoSaveAppPrefs(): AppPreferences =
    (this as SunoSaveApp).prefs
