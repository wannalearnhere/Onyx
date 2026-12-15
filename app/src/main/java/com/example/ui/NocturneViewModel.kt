package com.example.ui

import android.Manifest
import android.app.Application
import android.app.RecoverableSecurityException
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.data.ActivePlayerSessionSnapshot
import com.example.data.BackupExportResult
import com.example.data.BackupRestoreResult
import com.example.data.CustomStreamEntry
import com.example.data.ExternalFallbackPosition
import com.example.data.NetworkStreamResolver
import com.example.data.NocturneBackupManager
import com.example.data.NocturnePrefs
import com.example.data.OnyxVaultHeaderLock
import com.example.data.ParsedOnyxBackup
import com.example.data.SavedVideoProgress
import com.example.data.TmdbClient
import com.example.data.TmdbMetadataCache
import com.example.data.TmdbMetadataRepository
import com.example.data.VideoLibraryScanner
import com.example.diagnostics.LibraryScanMetrics
import com.example.model.AspectRatioMode
import com.example.model.BackgroundPipBehavior
import com.example.model.BottomTab
import com.example.model.DecoderMode
import com.example.model.ExternalLaunchRequest
import com.example.model.FolderLayoutStyles
import com.example.model.FolderViewMode
import com.example.model.GestureCustomizationConfig
import com.example.model.HudSlotPosition
import com.example.model.LayoutMode
import com.example.model.LibrarySubScreen
import com.example.model.NocturneGlobalSettings
import com.example.model.QuickActionItem
import com.example.model.QuickFilter
import com.example.model.RememberStateConfig
import com.example.model.ResolvedStreamMetadata
import com.example.model.ResumeMode
import com.example.model.SearchQuickFilterPill
import com.example.model.SettingsCategory
import com.example.model.SortField
import com.example.model.SortOrder
import com.example.model.StreamQualityOption
import com.example.model.SubtitleCustomization
import com.example.model.TmdbMetadata
import com.example.model.VaultMediaEntry
import com.example.model.VideoBookmark
import com.example.model.VideoDisplaySettings
import com.example.model.VideoFolder
import com.example.model.VideoItem
import com.example.model.VideoPicturePreset
import com.example.model.VideoPlaylist
import com.example.model.ViewMode
import com.example.model.WatchStatus
import com.example.model.formatDuration
import com.example.model.formatFileSize
import com.example.player.OnlineSubtitleManager
import com.example.player.OnyxMediaSessionBridge
import com.example.player.PlayerEngineManager
import com.example.update.ENABLE_IN_APP_UPDATER
import com.example.update.UpdateCheckOutcome
import com.example.update.UpdateDownloadState
import com.example.update.UpdateNoticeManager
import com.example.update.UpdateNoticeManifest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import java.io.File
import java.util.Locale
import java.io.FileInputStream
import java.io.FileOutputStream

internal data class CrossUriResumeMatch(
    val positionMs: Long,
    val durationMs: Long,
    val matchedInternalUriString: String?
)

internal fun normalizeMediaFilenameStem(rawName: String): String {
    val trimmed = rawName.trim().substringAfterLast('/').substringAfterLast('\\').trim()
    if (trimmed.isEmpty()) return ""
    return trimmed.substringBeforeLast('.', trimmed).trim().lowercase(Locale.US)
}

internal fun isResumePositionValid(positionMs: Long, durationMs: Long): Boolean {
    if (positionMs <= 2_000L) return false
    if (durationMs > 0L && positionMs >= durationMs - 5_000L) return false
    return true
}

internal fun normalizeSystemBrightnessFraction(rawBrightness: Int, configuredMax: Int = 255): Float {
    val safeRaw = rawBrightness.coerceAtLeast(0)
    val maxScale = when {
        configuredMax > 255 && safeRaw <= configuredMax -> configuredMax.toFloat()
        safeRaw <= 255 -> 255f
        safeRaw <= 1023 -> 1023f
        safeRaw <= 2047 -> 2047f
        safeRaw <= 4095 -> 4095f
        safeRaw <= 8191 -> 8191f
        safeRaw <= 16383 -> 16383f
        else -> 65535f
    }
    return (safeRaw.toFloat() / maxScale).coerceIn(0.1f, 1.0f)
}

internal fun findBestSavedPositionMatch(
    uriString: String,
    displayName: String,
    sizeBytes: Long,
    allVideos: List<VideoItem>,
    savedProgressEntries: List<SavedVideoProgress>,
    progressByUri: (String) -> SavedVideoProgress?,
    externalFallback: ExternalFallbackPosition?,
    resumeMode: ResumeMode
): CrossUriResumeMatch {
    val cleanDisplayName = displayName.trim()
    val targetStem = normalizeMediaFilenameStem(cleanDisplayName)

    // Priority 1: Exact URI match
    val exactSaved = progressByUri(uriString)
    val exactLibrary = allVideos.firstOrNull { !it.isExternalIntent && it.uri.toString() == uriString }
    val exactMatchedInternalUri = exactLibrary?.uri?.toString()
        ?: exactSaved?.uriString?.takeIf { it.isNotBlank() && it == uriString }
    val exactPos = exactSaved?.positionMs ?: exactLibrary?.lastPositionMs ?: 0L
    val exactDur = maxOf(exactSaved?.durationMs ?: 0L, exactLibrary?.durationMs ?: 0L)
    if (exactMatchedInternalUri != null || exactPos > 0L) {
        val validPos = if (resumeMode != ResumeMode.START_FROM_BEGINNING && isResumePositionValid(exactPos, exactDur)) {
            exactPos
        } else {
            0L
        }
        return CrossUriResumeMatch(
            positionMs = validPos,
            durationMs = exactDur,
            matchedInternalUriString = exactMatchedInternalUri
        )
    }

    fun matchesName(candidateDisplayName: String, candidateTitle: String): Boolean {
        if (cleanDisplayName.isEmpty()) return false
        val candDisplay = candidateDisplayName.trim()
        val candTitle = candidateTitle.trim()
        if (candDisplay.isNotEmpty() && candDisplay.equals(cleanDisplayName, ignoreCase = true)) return true
        if (candTitle.isNotEmpty() && candTitle.equals(cleanDisplayName, ignoreCase = true)) return true
        val candDisplayStem = normalizeMediaFilenameStem(candDisplay)
        val candTitleStem = normalizeMediaFilenameStem(candTitle)
        return targetStem.isNotEmpty() && (candDisplayStem == targetStem || candTitleStem == targetStem)
    }

    // Priority 2: Exact Filename + File Size match (when sizeBytes > 0)
    if (sizeBytes > 0L && cleanDisplayName.isNotEmpty()) {
        val matchedLibraryItem = allVideos
            .asSequence()
            .filter { !it.isExternalIntent && it.sizeBytes == sizeBytes && matchesName(it.displayName, it.title) }
            .maxByOrNull { item ->
                val saved = progressByUri(item.uri.toString())
                maxOf(saved?.lastPlayedTimestamp ?: 0L, item.lastPlayedTimestamp)
            }
        val matchedSavedEntry = savedProgressEntries
            .asSequence()
            .filter { it.sizeBytes == sizeBytes && matchesName(it.displayName, it.title) }
            .maxByOrNull { it.lastPlayedTimestamp }

        val internalUri = matchedLibraryItem?.uri?.toString()
            ?: matchedSavedEntry?.uriString?.takeIf { it.isNotBlank() }

        if (internalUri != null) {
            val savedForInternal = progressByUri(internalUri) ?: matchedSavedEntry
            val internalPos = savedForInternal?.positionMs ?: matchedLibraryItem?.lastPositionMs ?: 0L
            val internalDur = maxOf(savedForInternal?.durationMs ?: 0L, matchedLibraryItem?.durationMs ?: 0L)
            val extPos = externalFallback?.positionMs ?: 0L
            val extDur = externalFallback?.durationMs ?: 0L

            val chosenPos = when {
                isResumePositionValid(internalPos, internalDur) -> internalPos
                isResumePositionValid(extPos, extDur) -> extPos
                else -> 0L
            }
            val finalPos = if (resumeMode == ResumeMode.START_FROM_BEGINNING) 0L else chosenPos
            return CrossUriResumeMatch(
                positionMs = finalPos,
                durationMs = maxOf(internalDur, extDur),
                matchedInternalUriString = internalUri
            )
        }

        if (externalFallback != null) {
            val validPos = if (resumeMode != ResumeMode.START_FROM_BEGINNING &&
                isResumePositionValid(externalFallback.positionMs, externalFallback.durationMs)
            ) {
                externalFallback.positionMs
            } else {
                0L
            }
            return CrossUriResumeMatch(
                positionMs = validPos,
                durationMs = externalFallback.durationMs,
                matchedInternalUriString = null
            )
        }
        return CrossUriResumeMatch(0L, 0L, null)
    }

    // Priority 3: Normalized Filename fallback (extension-stripped, case-insensitive) ONLY if sizeBytes <= 0
    if (sizeBytes <= 0L && targetStem.isNotEmpty()) {
        val matchedLibraryItem = allVideos
            .asSequence()
            .filter { !it.isExternalIntent && matchesName(it.displayName, it.title) }
            .maxByOrNull { item ->
                val saved = progressByUri(item.uri.toString())
                maxOf(saved?.lastPlayedTimestamp ?: 0L, item.lastPlayedTimestamp)
            }
        val matchedSavedEntry = savedProgressEntries
            .asSequence()
            .filter { matchesName(it.displayName, it.title) }
            .maxByOrNull { it.lastPlayedTimestamp }

        val internalUri = matchedLibraryItem?.uri?.toString()
            ?: matchedSavedEntry?.uriString?.takeIf { it.isNotBlank() }

        if (internalUri != null) {
            val savedForInternal = progressByUri(internalUri) ?: matchedSavedEntry
            val internalPos = savedForInternal?.positionMs ?: matchedLibraryItem?.lastPositionMs ?: 0L
            val internalDur = maxOf(savedForInternal?.durationMs ?: 0L, matchedLibraryItem?.durationMs ?: 0L)
            val extPos = externalFallback?.positionMs ?: 0L
            val extDur = externalFallback?.durationMs ?: 0L

            val chosenPos = when {
                isResumePositionValid(internalPos, internalDur) -> internalPos
                isResumePositionValid(extPos, extDur) -> extPos
                else -> 0L
            }
            val finalPos = if (resumeMode == ResumeMode.START_FROM_BEGINNING) 0L else chosenPos
            return CrossUriResumeMatch(
                positionMs = finalPos,
                durationMs = maxOf(internalDur, extDur),
                matchedInternalUriString = internalUri
            )
        }

        if (externalFallback != null) {
            val validPos = if (resumeMode != ResumeMode.START_FROM_BEGINNING &&
                isResumePositionValid(externalFallback.positionMs, externalFallback.durationMs)
            ) {
                externalFallback.positionMs
            } else {
                0L
            }
            return CrossUriResumeMatch(
                positionMs = validPos,
                durationMs = externalFallback.durationMs,
                matchedInternalUriString = null
            )
        }
    }

    return CrossUriResumeMatch(0L, 0L, null)
}

suspend fun isVideoUriAccessible(context: Context, uri: Uri): Boolean = withContext(Dispatchers.IO) {
    try {
        val scheme = uri.scheme?.lowercase(Locale.US).orEmpty()
        if (scheme == "http" || scheme == "https" || scheme == "rtsp") {
            return@withContext true
        }
        if (scheme == "file") {
            val path = uri.path ?: return@withContext false
            val file = File(path)
            file.exists() && file.canRead()
        } else {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
        }
    } catch (_: Exception) {
        false
    }
}

internal data class ResumeChainResult(
    val validVideo: VideoItem?,
    val deadUris: List<String>
)

internal suspend fun resolveFirstAccessibleResumeCandidate(
    candidates: List<VideoItem>,
    isAccessible: suspend (VideoItem) -> Boolean
): ResumeChainResult {
    val deadUris = mutableListOf<String>()
    for (candidate in candidates) {
        if (candidate.isExternalIntent) continue
        if (isAccessible(candidate)) {
            return ResumeChainResult(validVideo = candidate, deadUris = deadUris)
        }
        deadUris.add(candidate.uri.toString())
    }
    return ResumeChainResult(validVideo = null, deadUris = deadUris)
}

internal fun evaluateVideoLibraryPermission(
    sdkInt: Int,
    hasReadMediaVideo: Boolean,
    hasReadMediaVisualUserSelected: Boolean,
    hasReadExternalStorage: Boolean
): Boolean {
    return when {
        sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE ->
            hasReadMediaVideo || hasReadMediaVisualUserSelected
        sdkInt >= Build.VERSION_CODES.TIRAMISU ->
            hasReadMediaVideo
        else ->
            hasReadExternalStorage
    }
}

internal fun evaluatePartialVideoAccess(
    sdkInt: Int,
    hasReadMediaVideo: Boolean,
    hasReadMediaVisualUserSelected: Boolean
): Boolean {
    return sdkInt >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
        !hasReadMediaVideo &&
        hasReadMediaVisualUserSelected
}

fun hasVideoLibraryPermission(context: Context): Boolean {
    return try {
        val hasReadMediaVideo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VIDEO
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            false
        }
        val hasVisualUserSelected = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            false
        }
        val hasReadExternal = if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            false
        }
        evaluateVideoLibraryPermission(
            sdkInt = Build.VERSION.SDK_INT,
            hasReadMediaVideo = hasReadMediaVideo,
            hasReadMediaVisualUserSelected = hasVisualUserSelected,
            hasReadExternalStorage = hasReadExternal
        )
    } catch (_: Exception) {
        false
    }
}

fun isPartialVideoLibraryAccess(context: Context): Boolean {
    return try {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return false
        val hasReadMediaVideo = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_VIDEO
        ) == PackageManager.PERMISSION_GRANTED
        val hasVisualUserSelected = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED
        ) == PackageManager.PERMISSION_GRANTED
        evaluatePartialVideoAccess(
            sdkInt = Build.VERSION.SDK_INT,
            hasReadMediaVideo = hasReadMediaVideo,
            hasReadMediaVisualUserSelected = hasVisualUserSelected
        )
    } catch (_: Exception) {
        false
    }
}

class NocturneViewModel @JvmOverloads constructor(
    application: Application,
    val isExternalPlayerOnly: Boolean = false
) : AndroidViewModel(application) {
    val prefs = NocturnePrefs(application)
    val onlineSubtitleManager = OnlineSubtitleManager(application, prefs)
    private val scanner = VideoLibraryScanner(application, prefs)
    private val tmdbMetadataRepository = TmdbMetadataRepository(
        client = TmdbClient(BuildConfig.TMDB_API_KEY),
        cache = TmdbMetadataCache(application),
        isEnabled = { prefs.tmdbMetadataEnabled }
    )

    val playerEngine = PlayerEngineManager(
        context = application,
        prefs = prefs,
        onProgressSaved = {
            if (!isExternalPlayerOnly && !_isPlayerFullScreenOpen.value) {
                refreshSavedMetadataOnItems()
            }
        },
        eagerInitExoPlayer = !isExternalPlayerOnly
    )

    private val _hasStoragePermission = MutableStateFlow(
        if (isExternalPlayerOnly) true else checkVideoPermission(application)
    )
    val hasStoragePermission: StateFlow<Boolean> = _hasStoragePermission.asStateFlow()

    private val _isPartialVideoAccess = MutableStateFlow(
        if (isExternalPlayerOnly) false else isPartialVideoLibraryAccess(application)
    )
    val isPartialVideoAccess: StateFlow<Boolean> = _isPartialVideoAccess.asStateFlow()

    private val _isExternalIntentSession = MutableStateFlow(isExternalPlayerOnly)
    val isExternalIntentSession: StateFlow<Boolean> = _isExternalIntentSession.asStateFlow()

    private val isResolvingResume = AtomicBoolean(false)
    private val isResolvingLibraryTap = AtomicBoolean(false)
    @Volatile
    private var suppressUnwatchedResumeFallback = false

    private val _deviceRefreshRateHz = MutableStateFlow(60f)
    val deviceRefreshRateHz: StateFlow<Float> = _deviceRefreshRateHz.asStateFlow()

    fun updateDeviceRefreshRateHz(refreshRateHz: Float) {
        val clamped = refreshRateHz.coerceIn(60f, 165f)
        if (_deviceRefreshRateHz.value != clamped) {
            _deviceRefreshRateHz.value = clamped
        }
    }

    var hasCheckedPermissions by mutableStateOf(true)
        private set
    var isInitialScanComplete by mutableStateOf(false)
        private set

    private val _hasCheckedPermissions = MutableStateFlow(true)
    val hasCheckedPermissionsFlow: StateFlow<Boolean> = _hasCheckedPermissions.asStateFlow()

    private val _isInitialScanComplete = MutableStateFlow(false)
    val isInitialScanCompleteFlow: StateFlow<Boolean> = _isInitialScanComplete.asStateFlow()

    // Unfiltered raw scanned list (includes vault items & hidden folders for management screens)
    private val _rawScannedVideos = MutableStateFlow<List<VideoItem>>(emptyList())

    // Public visible videos (excludes locked Vault items and hidden folders)
    private val _allVideos = MutableStateFlow<List<VideoItem>>(emptyList())
    val allVideos: StateFlow<List<VideoItem>> = _allVideos.asStateFlow()

    // Public visible folders (excludes hidden folders and empty folders after vault filtering)
    private val _folders = MutableStateFlow<List<VideoFolder>>(emptyList())
    val folders: StateFlow<List<VideoFolder>> = _folders.asStateFlow()

    // All discovered folders (for Settings -> List -> Scan -> Folders whitelist toggle)
    private val _allDiscoveredFolders = MutableStateFlow<List<VideoFolder>>(emptyList())
    val allDiscoveredFolders: StateFlow<List<VideoFolder>> = _allDiscoveredFolders.asStateFlow()

    // Private Vault videos (only visible inside the unlocked Private Vault)
    private val _vaultVideos = MutableStateFlow<List<VideoItem>>(emptyList())
    val vaultVideos: StateFlow<List<VideoItem>> = _vaultVideos.asStateFlow()

    private val _selectedFolder = MutableStateFlow<VideoFolder?>(null)
    val selectedFolder: StateFlow<VideoFolder?> = _selectedFolder.asStateFlow()

    private val _isScanning = MutableStateFlow(_hasStoragePermission.value)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _isRefreshing = MutableStateFlow(false)
    val isRefreshing: StateFlow<Boolean> = _isRefreshing.asStateFlow()

    private var mediaStoreDebounceJob: Job? = null
    private var tmdbEnrichmentJob: Job? = null
    private var emptyFolderExitJob: Job? = null
    private var folderPrewarmJob: Job? = null
    private var hasPrewarmedStartupFolders: Boolean = false
    private var lastSwipeRemovalElapsedMs: Long = 0L
    private val pendingSecondaryRemovalIdentifiers = linkedSetOf<String>()
    private var deferredSecondaryPublicSyncJob: Job? = null
    private val pendingSecondaryHistoryPatches = linkedMapOf<String, SavedVideoProgress>()
    private var deferredSecondaryHistorySyncJob: Job? = null
    private val mediaStoreContentObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            onMediaStoreChanged()
        }

        override fun onChange(selfChange: Boolean, uri: Uri?) {
            onMediaStoreChanged()
        }
    }

    private val _activeTab = MutableStateFlow(
        prefs.globalSettings.bottomNavTabs.firstOrNull() ?: BottomTab.HOME
    )
    val activeTab: StateFlow<BottomTab> = _activeTab.asStateFlow()

    private val _activeSubScreen = MutableStateFlow(LibrarySubScreen.NONE)
    val activeSubScreen: StateFlow<LibrarySubScreen> = _activeSubScreen.asStateFlow()

    private val _activeSettingsCategory = MutableStateFlow(SettingsCategory.ROOT)
    val activeSettingsCategory: StateFlow<SettingsCategory> = _activeSettingsCategory.asStateFlow()

    private val _quickFilter = MutableStateFlow(QuickFilter.ALL_FOLDERS)
    val quickFilter: StateFlow<QuickFilter> = _quickFilter.asStateFlow()

    private val _viewMode = MutableStateFlow(prefs.viewMode)
    val viewMode: StateFlow<ViewMode> = _viewMode.asStateFlow()

    private val _layoutMode = MutableStateFlow(prefs.layoutMode)
    val layoutMode: StateFlow<LayoutMode> = _layoutMode.asStateFlow()

    private val _folderViewMode = MutableStateFlow(prefs.folderViewMode)
    val folderViewMode: StateFlow<FolderViewMode> = _folderViewMode.asStateFlow()

    private val _folderLayoutStyles = MutableStateFlow(prefs.folderLayoutStyles)
    val folderLayoutStyles: StateFlow<FolderLayoutStyles> = _folderLayoutStyles.asStateFlow()

    private val _sortField = MutableStateFlow(prefs.sortField)
    val sortField: StateFlow<SortField> = _sortField.asStateFlow()

    private val _sortOrder = MutableStateFlow(prefs.sortOrder)
    val sortOrder: StateFlow<SortOrder> = _sortOrder.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchResolutionFilter = MutableStateFlow<String?>(null)
    val searchResolutionFilter: StateFlow<String?> = _searchResolutionFilter.asStateFlow()

    private val _searchQuickFilter = MutableStateFlow<SearchQuickFilterPill?>(null)
    val searchQuickFilter: StateFlow<SearchQuickFilterPill?> = _searchQuickFilter.asStateFlow()

    private val _isPlayerFullScreenOpen = MutableStateFlow(false)
    val isPlayerFullScreenOpen: StateFlow<Boolean> = _isPlayerFullScreenOpen.asStateFlow()

    // In-App Update & Important Announcement state (manual GitHub manifest, zero trackers)
    private val _activeUpdateNotice = MutableStateFlow<UpdateNoticeManifest?>(null)
    val activeUpdateNotice: StateFlow<UpdateNoticeManifest?> = _activeUpdateNotice.asStateFlow()

    private val _updateDownloadState = MutableStateFlow<UpdateDownloadState>(UpdateDownloadState.Idle)
    val updateDownloadState: StateFlow<UpdateDownloadState> = _updateDownloadState.asStateFlow()

    private val _isCheckingForUpdates = MutableStateFlow(false)
    val isCheckingForUpdates: StateFlow<Boolean> = _isCheckingForUpdates.asStateFlow()

    private val _manualUpdateStatusMessage = MutableStateFlow<String?>(null)
    val manualUpdateStatusMessage: StateFlow<String?> = _manualUpdateStatusMessage.asStateFlow()

    private val _autoCheckUpdates = MutableStateFlow(prefs.autoCheckUpdates)
    val autoCheckUpdates: StateFlow<Boolean> = _autoCheckUpdates.asStateFlow()

    private val hasRunStartupUpdateCheckThisSession = AtomicBoolean(false)
    private var updateDownloadJob: Job? = null

    private val _playbackSessionId = MutableStateFlow(0)
    val playbackSessionId: StateFlow<Int> = _playbackSessionId.asStateFlow()

    private val _playerSessionId = MutableStateFlow(0)
    val playerSessionId: StateFlow<Int> = _playerSessionId.asStateFlow()

    private val _activeLaunchId = MutableStateFlow(0L)
    val activeLaunchId: StateFlow<Long> = _activeLaunchId.asStateFlow()

    private val _wasWarmExternalLaunch = MutableStateFlow(false)
    val wasWarmExternalLaunch: StateFlow<Boolean> = _wasWarmExternalLaunch.asStateFlow()

    private val _surfaceGeneration = MutableStateFlow(0)
    val surfaceGeneration: StateFlow<Int> = _surfaceGeneration.asStateFlow()

    fun bumpSurfaceGeneration() {
        _surfaceGeneration.value = _surfaceGeneration.value + 1
    }

    @Volatile
    var suppressNextResumeLibraryScan: Boolean = false

    @Volatile
    private var deferInitialScanForExternalLaunch: Boolean = false

    private var deferInitialScanTimeoutJob: Job? = null

    fun deferInitialLibraryScanUntilFirstFrame() {
        suppressNextResumeLibraryScan = true
        deferInitialScanForExternalLaunch = true
        deferInitialScanTimeoutJob?.cancel()
        deferInitialScanTimeoutJob = viewModelScope.launch {
            delay(1_200L)
            deferInitialScanForExternalLaunch = false
            suppressNextResumeLibraryScan = false
        }
    }

    fun markExternalLaunchStarting(isWarmLaunch: Boolean = true): Int {
        suppressNextResumeLibraryScan = true
        deferInitialScanForExternalLaunch = true
        _wasWarmExternalLaunch.value = isWarmLaunch
        _activeLaunchId.value = System.nanoTime()
        _surfaceGeneration.value = _surfaceGeneration.value + 1
        dismissManageStoragePermissionDialog()
        if (_activeSubScreen.value != LibrarySubScreen.NONE) {
            _activeSubScreen.value = LibrarySubScreen.NONE
        }
        // Explicitly bypass & release ANY existing WarmStandby / Recents ExoPlayer + MediaCodec handle
        playerEngine.releaseAndResetForFreshExternalSession()
        val nextSessionId = _playerSessionId.value + 1
        _playerSessionId.value = nextSessionId
        return nextSessionId
    }

    private val _tabScrollToTopTick = MutableStateFlow(BottomTab.HOME to 0)
    val tabScrollToTopTick: StateFlow<Pair<BottomTab, Int>> = _tabScrollToTopTick.asStateFlow()

    // Point 2B: Pre-computed in-memory folder lookup maps for O(1) <1ms folder scoping (zero MediaStore/disk I/O on drawer open)
    @Volatile
    private var folderVideosByBucketId: Map<String, List<VideoItem>> = emptyMap()
    @Volatile
    private var folderVideosByParentPath: Map<String, List<VideoItem>> = emptyMap()
    @Volatile
    private var folderVideosByName: Map<String, List<VideoItem>> = emptyMap()

    private val _isInAppPipActive = MutableStateFlow(false)
    val isInAppPipActive: StateFlow<Boolean> = _isInAppPipActive.asStateFlow()

    private val _isSystemPipMode = MutableStateFlow(false)
    val isSystemPipMode: StateFlow<Boolean> = _isSystemPipMode.asStateFlow()

    private val _isCustomPopupActive = MutableStateFlow(false)
    val isCustomPopupActive: StateFlow<Boolean> = _isCustomPopupActive.asStateFlow()

    private var backgroundPipSettingsParent: SettingsCategory = SettingsCategory.ROOT

    private val _isPipPreferenceEnabled = MutableStateFlow(
        if (prefs.globalSettings.rememberState.pipMode) prefs.savedPipPreferenceEnabled else false
    )
    val isPipPreferenceEnabled: StateFlow<Boolean> = _isPipPreferenceEnabled.asStateFlow()

    private val _isBackgroundPlayEnabled = MutableStateFlow(
        if (prefs.globalSettings.rememberState.backgroundPlay) prefs.backgroundPlayEnabled else false
    )
    val isBackgroundPlayEnabled: StateFlow<Boolean> = _isBackgroundPlayEnabled.asStateFlow()

    private val _isNightModeEnabled = MutableStateFlow(
        if (prefs.globalSettings.rememberState.nightMode) prefs.nightModeEnabled else false
    )
    val isNightModeEnabled: StateFlow<Boolean> = _isNightModeEnabled.asStateFlow()

    private val _doubleTapSkipSec = MutableStateFlow(prefs.doubleTapSkipSeconds)
    val doubleTapSkipSec: StateFlow<Int> = _doubleTapSkipSec.asStateFlow()

    private val _pinnedRibbonItems = MutableStateFlow(loadPinnedQuickActions())
    val pinnedRibbonItems: StateFlow<List<QuickActionItem>> = _pinnedRibbonItems.asStateFlow()

    private val _hudSlotAssignments = MutableStateFlow(prefs.getHudSlotAssignments())
    val hudSlotAssignments: StateFlow<Map<HudSlotPosition, QuickActionItem?>> = _hudSlotAssignments.asStateFlow()

    private val _virtualBrightness = MutableStateFlow(initializeBrightness(application))
    val virtualBrightness: StateFlow<Float> = _virtualBrightness.asStateFlow()

    private val _totalWatchedMinutes = MutableStateFlow((prefs.totalWatchedMs / 60_000L).toInt())
    val totalWatchedMinutes: StateFlow<Int> = _totalWatchedMinutes.asStateFlow()

    private val _totalPlaysCount = MutableStateFlow(prefs.totalPlaysCount)
    val totalPlaysCount: StateFlow<Int> = _totalPlaysCount.asStateFlow()

    private val _lastPlayedVideo = MutableStateFlow<VideoItem?>(null)
    val lastPlayedVideo: StateFlow<VideoItem?> = _lastPlayedVideo.asStateFlow()

    private val _dynamicCinemaColorArgb = MutableStateFlow(prefs.dynamicCinemaLastColor)
    val dynamicCinemaColorArgb: StateFlow<Int> = _dynamicCinemaColorArgb.asStateFlow()
    private var lastExtractedDynamicUri: String? = null

    // Stage 2 StateFlows
    private val _subtitleCustomization = MutableStateFlow(prefs.subtitleCustomization)
    val subtitleCustomization: StateFlow<SubtitleCustomization> = _subtitleCustomization.asStateFlow()

    private val _videoDisplaySettings = MutableStateFlow(prefs.videoDisplaySettings)
    val videoDisplaySettings: StateFlow<VideoDisplaySettings> = _videoDisplaySettings.asStateFlow()

    private val _gestureConfig = MutableStateFlow(prefs.gestureConfig)
    val gestureConfig: StateFlow<GestureCustomizationConfig> = _gestureConfig.asStateFlow()

    private val _currentVideoBookmarks = MutableStateFlow<List<VideoBookmark>>(emptyList())
    val currentVideoBookmarks: StateFlow<List<VideoBookmark>> = _currentVideoBookmarks.asStateFlow()

    // Stage 3 StateFlows: Vault, Multi-Select, Playlists, Streams & Global Settings
    private val _globalSettings = MutableStateFlow(prefs.globalSettings)
    val globalSettings: StateFlow<NocturneGlobalSettings> = _globalSettings.asStateFlow()

    private val _isVaultPinConfigured = MutableStateFlow(prefs.isVaultPinConfigured)
    val isVaultPinConfigured: StateFlow<Boolean> = _isVaultPinConfigured.asStateFlow()

    private val _isVaultUnlocked = MutableStateFlow(false)
    val isVaultUnlocked: StateFlow<Boolean> = _isVaultUnlocked.asStateFlow()

    private val _isPlayingFromVault = MutableStateFlow(false)
    val isPlayingFromVault: StateFlow<Boolean> = _isPlayingFromVault.asStateFlow()

    private val _lockedVaultUris = MutableStateFlow(prefs.lockedVaultUris)
    val lockedVaultUris: StateFlow<Set<String>> = _lockedVaultUris.asStateFlow()

    private val _selectedVideoUris = MutableStateFlow<Set<String>>(emptySet())
    val selectedVideoUris: StateFlow<Set<String>> = _selectedVideoUris.asStateFlow()

    private val _customPlaylists = MutableStateFlow(prefs.getCustomPlaylists())
    val customPlaylists: StateFlow<List<VideoPlaylist>> = _customPlaylists.asStateFlow()

    private val _favoriteVideoUris = MutableStateFlow(prefs.favoriteVideoUris)
    val favoriteVideoUris: StateFlow<Set<String>> = _favoriteVideoUris.asStateFlow()

    private val _watchLaterVideoUris = MutableStateFlow(prefs.watchLaterVideoUris)
    val watchLaterVideoUris: StateFlow<Set<String>> = _watchLaterVideoUris.asStateFlow()

    private val _favoriteStreamUris = MutableStateFlow(prefs.favoriteStreamUris)
    val favoriteStreamUris: StateFlow<Set<String>> = _favoriteStreamUris.asStateFlow()

    private val _customStreamEntries = MutableStateFlow(prefs.getCustomStreams())
    val customStreamEntries: StateFlow<List<CustomStreamEntry>> = _customStreamEntries.asStateFlow()

    private val _showManageStoragePermissionDialog = MutableStateFlow(false)
    val showManageStoragePermissionDialog: StateFlow<Boolean> = _showManageStoragePermissionDialog.asStateFlow()

    private val _showVaultAllFilesAccessDialog = MutableStateFlow(false)
    val showVaultAllFilesAccessDialog: StateFlow<Boolean> = _showVaultAllFilesAccessDialog.asStateFlow()

    private var vaultBackgroundedAtMs: Long = 0L

    // Point 3.1: Defer committing MediaStore scan lists to Compose state while splash animation is active
    // so the Home screen never triggers a heavy layout pass mid-animation on the Main Thread.
    private var isSplashVisible: Boolean = false
    private var pendingSplashScannedVideos: List<VideoItem>? = null

    fun setSplashVisible(visible: Boolean) {
        isSplashVisible = visible
        if (!visible) {
            commitPendingSplashScanIfReady()
        }
    }

    fun onSplashAnimationFinished() {
        isSplashVisible = false
        commitPendingSplashScanIfReady()
    }

    private fun commitPendingSplashScanIfReady() {
        val pending = pendingSplashScannedVideos ?: return
        pendingSplashScannedVideos = null
        _rawScannedVideos.value = pending
        _customStreamEntries.value = prefs.getCustomStreams()
        applySortingAndGrouping(pending)
        _isScanning.value = false
        if (_hasStoragePermission.value) {
            isInitialScanComplete = true
            _isInitialScanComplete.value = true
        }
        startTmdbMetadataEnrichment(pending)
    }

    fun dismissManageStoragePermissionDialog() {
        _showManageStoragePermissionDialog.value = false
    }

    fun dismissVaultAllFilesAccessDialog() {
        _showVaultAllFilesAccessDialog.value = false
    }

    fun checkUpfrontStoragePermissionsOnStartup() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (!Environment.isExternalStorageManager() && !prefs.hasShownInitialStorageOnboarding) {
                prefs.hasShownInitialStorageOnboarding = true
                _showManageStoragePermissionDialog.value = true
            }
        }
    }

    init {
        OnyxMediaSessionBridge.setBackgroundPlayEnabled(_isBackgroundPlayEnabled.value)
        OnyxMediaSessionBridge.setAutoBackgroundAudioEnabled(
            _globalSettings.value.backgroundPipBehavior == com.example.model.BackgroundPipBehavior.BACKGROUND_AUDIO
        )
        if (isExternalPlayerOnly) {
            _isScanning.value = false
            hasCheckedPermissions = true
            _hasCheckedPermissions.value = true
        } else {
            val initialGranted = checkVideoPermission(application)
            _hasStoragePermission.value = initialGranted
            hasCheckedPermissions = true
            _hasCheckedPermissions.value = true
            try {
                application.contentResolver.registerContentObserver(
                    MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                    true,
                    mediaStoreContentObserver
                )
            } catch (_: Exception) {
            }
            viewModelScope.launch(Dispatchers.IO) {
                cleanupLegacyOnyxRestoreFolders(application)
                OnyxVaultHeaderLock.sweepLeftoverTempFiles(application)
                OnyxVaultHeaderLock.syncRegistry(prefs.getVaultMediaEntries())
                UpdateNoticeManager.cleanupCachedUpdates(application)
            }
            // Instant once-per-cold-session update & notice check in app-root viewModelScope (never cancelled by tab switches)
            viewModelScope.launch(Dispatchers.IO) {
                checkForUpdatesOnStartupIfEligible()
            }
            // Dynamic Cinema: strictly low-priority background Dispatchers.IO dominant ambient hue extractor
            // Deferred until AFTER Player.onRenderedFirstFrame whenever playback is actively starting or restoring
            // so MediaMetadataRetriever never competes with Frame 1 hardware MediaCodec acquisition.
            viewModelScope.launch(Dispatchers.IO) {
                yield()
                _lastPlayedVideo.collect { video ->
                    val uriStr = video?.uri?.toString()
                    if (video != null && uriStr != null && uriStr != lastExtractedDynamicUri) {
                        if (deferInitialScanForExternalLaunch || _isPlayerFullScreenOpen.value) {
                            val baselineSignal = playerEngine.firstFrameRenderedSignal.value
                            withTimeoutOrNull(1_200L) {
                                playerEngine.firstFrameRenderedSignal.first { it > baselineSignal }
                                delay(150L)
                            }
                        }
                        lastExtractedDynamicUri = uriStr
                        val extracted = extractDynamicCinemaColor(application, video)
                        if (extracted != null) {
                            prefs.dynamicCinemaLastColor = extracted
                            _dynamicCinemaColorArgb.value = extracted
                        }
                    }
                }
            }
            if (initialGranted) {
                _isScanning.value = true
                viewModelScope.launch {
                    yield()
                    if (deferInitialScanForExternalLaunch || _isExternalIntentSession.value || _isPlayerFullScreenOpen.value) {
                        val baselineSignal = playerEngine.firstFrameRenderedSignal.value
                        withTimeoutOrNull(1_200L) {
                            playerEngine.firstFrameRenderedSignal.first { it > baselineSignal }
                            delay(150L)
                        }
                        deferInitialScanForExternalLaunch = false
                    }
                    refreshLibrary()
                }
            } else {
                _isScanning.value = false
            }
        }
    }

    /**
     * Extracts a cinema-safe dark dominant ambient hue from a tiny 32x32 thumbnail strictly on Dispatchers.IO.
     * Clamps HSV saturation to [0.18f, 0.42f] and value to [0.12f, 0.19f] so white text contrast is always preserved.
     */
    private suspend fun extractDynamicCinemaColor(app: Application, video: VideoItem): Int? {
        return try {
            val sourceBitmap = com.example.data.VideoThumbnailCache.getCached(video)
                ?: com.example.data.VideoThumbnailCache.loadThumbnail(app, video)
            if (sourceBitmap == null || sourceBitmap.isRecycled || sourceBitmap.width <= 0 || sourceBitmap.height <= 0) {
                return null
            }
            val tiny = android.graphics.Bitmap.createScaledBitmap(sourceBitmap, 32, 32, true)
            try {
                val pixelCount = tiny.width * tiny.height
                val pixels = IntArray(pixelCount)
                tiny.getPixels(pixels, 0, tiny.width, 0, 0, tiny.width, tiny.height)

                var weightedR = 0.0
                var weightedG = 0.0
                var weightedB = 0.0
                var totalWeight = 0.0

                var fallbackR = 0L
                var fallbackG = 0L
                var fallbackB = 0L
                var fallbackCount = 0

                val hsv = FloatArray(3)
                for (px in pixels) {
                    val r = android.graphics.Color.red(px)
                    val g = android.graphics.Color.green(px)
                    val b = android.graphics.Color.blue(px)
                    if (r + g + b > 24) {
                        fallbackR += r
                        fallbackG += g
                        fallbackB += b
                        fallbackCount++
                    }
                    android.graphics.Color.RGBToHSV(r, g, b, hsv)
                    val sat = hsv[1]
                    val value = hsv[2]
                    // Prioritize non-greyscale, non-letterbox, non-blown-out pixels for dominant hue
                    if (sat >= 0.14f && value in 0.10f..0.92f) {
                        val weight = (sat * sat * (0.4f + value)).toDouble()
                        weightedR += r * weight
                        weightedG += g * weight
                        weightedB += b * weight
                        totalWeight += weight
                    }
                }

                val dominantRgb = when {
                    totalWeight > 0.001 -> android.graphics.Color.rgb(
                        (weightedR / totalWeight).toInt().coerceIn(0, 255),
                        (weightedG / totalWeight).toInt().coerceIn(0, 255),
                        (weightedB / totalWeight).toInt().coerceIn(0, 255)
                    )
                    fallbackCount > 0 -> android.graphics.Color.rgb(
                        (fallbackR / fallbackCount).toInt().coerceIn(0, 255),
                        (fallbackG / fallbackCount).toInt().coerceIn(0, 255),
                        (fallbackB / fallbackCount).toInt().coerceIn(0, 255)
                    )
                    else -> return 0xFF1E2126.toInt()
                }

                android.graphics.Color.colorToHSV(dominantRgb, hsv)
                // Strictly clamp saturation & value so top wash stays dark, moody, and refined
                hsv[1] = hsv[1].coerceIn(0.18f, 0.42f)
                hsv[2] = hsv[2].coerceIn(0.12f, 0.19f)
                android.graphics.Color.HSVToColor(0xFF, hsv)
            } finally {
                if (tiny !== sourceBitmap && !tiny.isRecycled) {
                    tiny.recycle()
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun checkVideoPermission(app: Application): Boolean {
        return hasVideoLibraryPermission(app)
    }

    fun updateStoragePermission(granted: Boolean) {
        val app = getApplication<Application>()
        val actualGranted = granted || checkVideoPermission(app)
        val prev = _hasStoragePermission.value
        _hasStoragePermission.value = actualGranted
        _isPartialVideoAccess.value = isPartialVideoLibraryAccess(app)
        hasCheckedPermissions = true
        _hasCheckedPermissions.value = true
        if (actualGranted && (!prev || _rawScannedVideos.value.isEmpty() || !isInitialScanComplete)) {
            _isScanning.value = true
            refreshLibrary()
        }
    }

    fun recheckStoragePermission() {
        val app = getApplication<Application>()
        val granted = checkVideoPermission(app)
        val prev = _hasStoragePermission.value
        val prevPartial = _isPartialVideoAccess.value
        val nowPartial = isPartialVideoLibraryAccess(app)
        _hasStoragePermission.value = granted
        _isPartialVideoAccess.value = nowPartial
        hasCheckedPermissions = true
        _hasCheckedPermissions.value = true

        // Never run a heavy MediaStore scan on ON_RESUME while returning straight into VideoPlayerScreen
        // or launching a video externally via ACTION_VIEW.
        if (suppressNextResumeLibraryScan) {
            suppressNextResumeLibraryScan = false
            return
        }
        if (_isPlayerFullScreenOpen.value || _isExternalIntentSession.value) {
            return
        }

        if (granted && (!prev || _rawScannedVideos.value.isEmpty() || !isInitialScanComplete)) {
            _isScanning.value = true
            refreshLibrary()
        } else if (granted && prev && prevPartial != nowPartial) {
            onMediaStoreChanged()
        }
    }

    private fun initializeBrightness(app: Application): Float {
        if (prefs.globalSettings.rememberState.screenBrightness) {
            val saved = prefs.virtualBrightness
            if (saved >= -0.5f) return saved.coerceIn(0f, 1.0f)
        }
        return readSystemBrightnessFraction(app)
    }

    private fun readSystemBrightnessFraction(app: Application = getApplication()): Float {
        return try {
            val sys = Settings.System.getInt(app.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 140)
            val configuredMax = runCatching {
                val resId = app.resources.getIdentifier(
                    "config_screenBrightnessSettingMaximum",
                    "integer",
                    "android"
                )
                if (resId != 0) app.resources.getInteger(resId) else 255
            }.getOrDefault(255)
            normalizeSystemBrightnessFraction(sys, configuredMax)
        } catch (_: Exception) {
            0.55f
        }
    }

    private fun applyViewModelRememberedStatesForSession() {
        val rem = _globalSettings.value.rememberState
        if (rem.backgroundPlay) {
            _isBackgroundPlayEnabled.value = prefs.backgroundPlayEnabled
        } else if (!playerEngine.isMusicOnlyMode.value) {
            _isBackgroundPlayEnabled.value = false
        }
        OnyxMediaSessionBridge.setBackgroundPlayEnabled(_isBackgroundPlayEnabled.value)
        if (rem.nightMode) {
            _isNightModeEnabled.value = prefs.nightModeEnabled
        } else {
            _isNightModeEnabled.value = false
        }
        if (rem.pipMode) {
            _isPipPreferenceEnabled.value = prefs.savedPipPreferenceEnabled
        } else {
            _isPipPreferenceEnabled.value = false
        }
        if (rem.screenBrightness) {
            val saved = prefs.virtualBrightness
            if (saved >= -0.5f) {
                _virtualBrightness.value = saved.coerceIn(0f, 1.0f)
            }
        } else {
            _virtualBrightness.value = readSystemBrightnessFraction()
        }
    }

    private fun loadPinnedQuickActions(): List<QuickActionItem> {
        val activeHudItems = prefs.getHudSlotAssignments().values.filterNotNull().toSet()
        val ids = prefs.pinnedRibbonIds
        val mapped = ids.mapNotNull { id -> QuickActionItem.entries.find { it.id == id } }
        val base = mapped.ifEmpty { QuickActionItem.entries.filter { it.defaultPinned } }
            .filter { it != QuickActionItem.DECODER_BADGE && it !in activeHudItems }
            .distinct()
            .toMutableList()
        QuickActionItem.entries.forEach { tool ->
            if (tool != QuickActionItem.DECODER_BADGE && tool !in activeHudItems && tool !in base) {
                base.add(tool)
            }
        }
        return base
    }

    /**
     * Phase 0 instrumentation: measures the MediaStore pass without logging file names, folder
     * names, URIs or paths. The IO dispatch matches the pre-instrumentation call sites.
     */
    private suspend fun scanLibraryMeasured(trigger: String): List<VideoItem> {
        val startedAtElapsedMs = LibraryScanMetrics.begin()
        val scanned = withContext(Dispatchers.IO) {
            scanner.scanFullLibrary()
        }
        try {
            LibraryScanMetrics.record(trigger, startedAtElapsedMs, scanned.size)
        } catch (_: Exception) {
            // Diagnostics must never turn a completed scan into a failed refresh.
        }
        return scanned
    }

    fun refreshLibrary() {
        if (_rawScannedVideos.value.isEmpty() && !isSplashVisible) {
            _isScanning.value = true
        }
        viewModelScope.launch {
            val granted = checkVideoPermission(getApplication())
            _hasStoragePermission.value = granted
            hasCheckedPermissions = true
            _hasCheckedPermissions.value = true
            val scanned = scanLibraryMeasured("refresh")
            if (isSplashVisible) {
                pendingSplashScannedVideos = scanned
            } else {
                _rawScannedVideos.value = scanned
                _customStreamEntries.value = prefs.getCustomStreams()
                applySortingAndGrouping(scanned)
                _isScanning.value = false
                if (granted) {
                    isInitialScanComplete = true
                    _isInitialScanComplete.value = true
                }
                startTmdbMetadataEnrichment(scanned)
            }
        }
    }

    fun refreshLibraryPullToRefresh() {
        viewModelScope.launch {
            _isRefreshing.value = true
            val granted = checkVideoPermission(getApplication())
            _hasStoragePermission.value = granted
            val scanned = scanLibraryMeasured("pull_refresh")
            _rawScannedVideos.value = scanned
            _customStreamEntries.value = prefs.getCustomStreams()
            applySortingAndGrouping(scanned)
            if (granted) {
                isInitialScanComplete = true
                _isInitialScanComplete.value = true
            }
            startTmdbMetadataEnrichment(scanned)
            delay(180L)
            _isRefreshing.value = false
        }
    }

    private fun mergeScannedVideosPreservingUnchanged(
        previous: List<VideoItem>,
        scanned: List<VideoItem>
    ): List<VideoItem> {
        if (previous.isEmpty()) return scanned
        val previousByUri = HashMap<String, VideoItem>(previous.size)
        previous.forEach { item -> previousByUri[item.uri.toString()] = item }
        return scanned.map { fresh ->
            val existing = previousByUri[fresh.uri.toString()]
            if (existing != null) {
                // Keep already-enriched metadata across rescans so unchanged items stay identical.
                val merged = if (fresh.tmdb == null && existing.tmdb != null) {
                    fresh.copy(tmdb = existing.tmdb)
                } else {
                    fresh
                }
                if (existing == merged) existing else merged
            } else {
                fresh
            }
        }
    }

    /**
     * Starts (or restarts) background TMDB enrichment for a scan snapshot.
     *
     * Public local videos are already published, so the library is never blocked by the
     * network. The opt-in is checked again inside the repository, so turning it off takes
     * effect on the next pass.
     */
    private fun startTmdbMetadataEnrichment(videos: List<VideoItem>) {
        tmdbEnrichmentJob?.cancel()
        if (videos.isEmpty() || !prefs.tmdbMetadataEnabled) {
            tmdbEnrichmentJob = null
            return
        }
        val isEligible = buildTmdbEligibilityPredicate()
        tmdbEnrichmentJob = viewModelScope.launch(Dispatchers.IO) {
            try {
                tmdbMetadataRepository.loadCache()
                val cached = tmdbMetadataRepository.cachedMetadataMap(videos, isEligible)
                if (cached.isNotEmpty()) {
                    withContext(Dispatchers.Main) {
                        mergeTmdbMetadata(cached)
                    }
                }
                tmdbMetadataRepository.enrich(videos, isEligible) { updates ->
                    // Marshalled to the main thread so library regrouping stays serialized.
                    viewModelScope.launch {
                        mergeTmdbMetadata(updates)
                    }
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                // Metadata is decorative: never let enrichment break the library.
            }
        }
    }

    /**
     * Everything that must never be persisted in a library snapshot or sent to TMDB:
     * vault original/vault URIs and paths, locked vault URIs, hidden vault URIs, and
     * user-deleted URIs.
     */
    internal fun collectSnapshotPrivateUris(): Set<String> {
        val vaultEntries = prefs.getVaultMediaEntries()
        val excluded = HashSet<String>(vaultEntries.size * 2 + 8)
        for (entry in vaultEntries) {
            if (entry.originalUriString.isNotBlank()) excluded.add(entry.originalUriString)
            if (entry.originalPath.isNotBlank()) excluded.add(entry.originalPath)
            if (entry.vaultFilePath.isNotBlank()) excluded.add(entry.vaultFilePath)
        }
        excluded.addAll(_lockedVaultUris.value)
        excluded.addAll(prefs.vaultHiddenUris)
        excluded.addAll(prefs.deletedVideoUris)
        return excluded
    }

    /**
     * Snapshot of everything that must never reach TMDB: vault items and vault paths,
     * hidden/deleted local URIs, plus stream and external-intent entries.
     */
    private fun buildTmdbEligibilityPredicate(): (VideoItem) -> Boolean {
        val excluded = collectSnapshotPrivateUris()

        return { video ->
            val uriString = video.uri.toString()
            val scheme = video.uri.scheme?.lowercase(Locale.US)
            !video.isSampleStream &&
                !video.isExternalIntent &&
                (scheme == null || scheme == "content" || scheme == "file") &&
                !uriString.startsWith("http://", ignoreCase = true) &&
                !uriString.startsWith("https://", ignoreCase = true) &&
                uriString !in excluded &&
                video.path !in excluded &&
                !OnyxVaultHeaderLock.isVaultPath(uriString) &&
                !OnyxVaultHeaderLock.isVaultPath(video.path)
        }
    }

    private fun mergeTmdbMetadata(updates: Map<String, TmdbMetadata>) {
        if (updates.isEmpty() || !prefs.tmdbMetadataEnabled) return
        val current = _rawScannedVideos.value
        if (current.isEmpty()) return

        var changed = false
        val updated = current.map { video ->
            val metadata = updates[video.uri.toString()]
            if (metadata != null && video.tmdb != metadata) {
                changed = true
                video.copy(tmdb = metadata)
            } else {
                video
            }
        }
        if (!changed) return

        _rawScannedVideos.value = updated
        applySortingAndGrouping(updated, deferEmptyFolderExit = true)
    }

    private fun syncLibraryDiffInBackground() {
        viewModelScope.launch {
            val granted = checkVideoPermission(getApplication())
            _hasStoragePermission.value = granted
            if (!granted) return@launch
            val scanned = scanLibraryMeasured("media_store_diff")
            val merged = mergeScannedVideosPreservingUnchanged(_rawScannedVideos.value, scanned)
            if (merged != _rawScannedVideos.value) {
                _rawScannedVideos.value = merged
                applySortingAndGrouping(merged, deferEmptyFolderExit = true)
                startTmdbMetadataEnrichment(merged)
            }
        }
    }

    fun onMediaStoreChanged() {
        mediaStoreDebounceJob?.cancel()
        mediaStoreDebounceJob = viewModelScope.launch {
            val sinceSwipeMs = SystemClock.elapsedRealtime() - lastSwipeRemovalElapsedMs
            val waitMs = if (sinceSwipeMs in 0L..420L) (440L - sinceSwipeMs) else 250L
            delay(waitMs)
            val granted = checkVideoPermission(getApplication())
            _hasStoragePermission.value = granted
            if (!granted) return@launch
            val scanned = scanLibraryMeasured("media_store")
            val merged = mergeScannedVideosPreservingUnchanged(_rawScannedVideos.value, scanned)
            if (merged != _rawScannedVideos.value) {
                _rawScannedVideos.value = merged
                applySortingAndGrouping(merged, deferEmptyFolderExit = true)
                startTmdbMetadataEnrichment(merged)
            }
        }
    }

    /**
     * Re-applies persisted playback metadata (progress, watch counts, custom titles and the
     * current new-tag threshold) to a raw library list without touching any Compose state.
     */
    internal fun hydrateSavedMetadata(videos: List<VideoItem>): List<VideoItem> {
        val thresholdSec = _globalSettings.value.newTagPeriod.durationSeconds
        return videos.map { video ->
            val saved = prefs.getVideoProgress(video.uri.toString())
            val customTitle = prefs.getCustomVideoTitle(video.uri.toString()) ?: video.title
            if (saved != null) {
                video.copy(
                    title = customTitle,
                    lastPositionMs = saved.positionMs,
                    durationMs = if (saved.durationMs > 0L) saved.durationMs else video.durationMs,
                    watchCount = saved.watchCount,
                    lastPlayedTimestamp = saved.lastPlayedTimestamp,
                    explicitWatched = saved.explicitWatched,
                    newThresholdSeconds = thresholdSec
                )
            } else {
                video.copy(
                    title = customTitle,
                    lastPositionMs = 0L,
                    watchCount = 0,
                    lastPlayedTimestamp = 0L,
                    explicitWatched = null,
                    newThresholdSeconds = thresholdSec
                )
            }
        }
    }

    private fun refreshSavedMetadataOnItems() {
        val updatedRaw = hydrateSavedMetadata(_rawScannedVideos.value)
        _rawScannedVideos.value = updatedRaw
        applySortingAndGrouping(updatedRaw)
        _totalWatchedMinutes.value = (prefs.totalWatchedMs / 60_000L).toInt()
        _totalPlaysCount.value = prefs.totalPlaysCount
    }

    private suspend fun refreshSavedMetadataOnItemsAsync() {
        val thresholdSec = _globalSettings.value.newTagPeriod.durationSeconds
        val rawSnapshot = _rawScannedVideos.value
        val updatedRaw = withContext(Dispatchers.Default) {
            rawSnapshot.map { video ->
                val uriStr = video.uri.toString()
                val saved = prefs.getVideoProgress(uriStr)
                val customTitle = prefs.getCustomVideoTitle(uriStr) ?: video.title
                if (saved != null) {
                    video.copy(
                        title = customTitle,
                        lastPositionMs = saved.positionMs,
                        durationMs = if (saved.durationMs > 0L) saved.durationMs else video.durationMs,
                        watchCount = saved.watchCount,
                        lastPlayedTimestamp = saved.lastPlayedTimestamp,
                        explicitWatched = saved.explicitWatched,
                        newThresholdSeconds = thresholdSec
                    )
                } else {
                    video.copy(
                        title = customTitle,
                        lastPositionMs = 0L,
                        watchCount = 0,
                        lastPlayedTimestamp = 0L,
                        explicitWatched = null,
                        newThresholdSeconds = thresholdSec
                    )
                }
            }
        }
        _rawScannedVideos.value = updatedRaw
        applySortingAndGrouping(updatedRaw)
        _totalWatchedMinutes.value = (prefs.totalWatchedMs / 60_000L).toInt()
        _totalPlaysCount.value = prefs.totalPlaysCount
    }

    private fun applySortingAndGrouping(
        rawVideos: List<VideoItem>,
        deferEmptyFolderExit: Boolean = false
    ) {
        val vaultSet = _lockedVaultUris.value
        val vaultEntries = prefs.getVaultMediaEntries()
        val vaultOriginalUris = vaultEntries.map { it.originalUriString }.toSet()
        val vaultOriginalPaths = vaultEntries.mapNotNull { it.originalPath.takeIf { p -> p.isNotBlank() } }.toSet()
        val hiddenBuckets = _globalSettings.value.hiddenFolderBucketIds
        val hiddenPathsNormalized = _globalSettings.value.hiddenFolderPaths
            .map { it.trim().trimEnd('/').lowercase(Locale.US) }
            .filter { it.isNotEmpty() }
            .toSet()
        val thresholdSec = _globalSettings.value.newTagPeriod.durationSeconds

        val normalizedRaw = rawVideos.map { it.copy(newThresholdSeconds = thresholdSec) }

        // 1. Build Private Vault videos from relocated `.onyx_vault` entries + any matching raw items
        val relocatedVaultItems = vaultEntries.map { entry ->
            val vaultFile = File(entry.vaultFilePath)
            val playUri = if (vaultFile.exists()) {
                Uri.fromFile(vaultFile)
            } else {
                Uri.parse(entry.originalUriString)
            }
            val uniqueIdentity = entry.vaultFilePath.ifBlank { entry.originalUriString }
            var stableHash = -3750763034362895579L
            for (ch in uniqueIdentity) {
                stableHash = (stableHash xor ch.code.toLong()) * 1099511628211L
            }
            val stableVaultId = (stableHash and Long.MAX_VALUE).coerceAtLeast(1_000_000_000L)
            val effectiveModifiedSec = vaultFile.takeIf { it.exists() }?.lastModified()?.takeIf { it > 0L }?.div(1000L)
                ?: entry.dateModifiedSec.takeIf { it > 0L }
                ?: entry.dateAddedSec
            val saved = prefs.getVideoProgress(entry.originalUriString)
                ?: prefs.getVideoProgress(playUri.toString())
            VideoItem(
                id = stableVaultId,
                uri = playUri,
                title = entry.title,
                displayName = entry.originalFileName,
                durationMs = entry.durationMs,
                sizeBytes = entry.sizeBytes,
                dateAddedSec = entry.dateAddedSec,
                dateModifiedSec = effectiveModifiedSec,
                width = entry.width,
                height = entry.height,
                frameRate = 60f,
                bucketId = entry.originalBucketId,
                bucketName = entry.originalBucketName,
                path = entry.vaultFilePath.ifBlank { entry.originalPath },
                mimeType = entry.mimeType,
                lastPositionMs = saved?.positionMs ?: 0L,
                watchCount = saved?.watchCount ?: 0,
                lastPlayedTimestamp = saved?.lastPlayedTimestamp ?: 0L,
                isSampleStream = false,
                explicitWatched = saved?.explicitWatched,
                newThresholdSeconds = thresholdSec
            )
        }
        val extraLockedFromRaw = normalizedRaw.filter { video ->
            val u = video.uri.toString()
            (u in vaultSet || video.path in vaultSet) && u !in vaultOriginalUris && video.path !in vaultOriginalPaths
        }
        val combinedVaultItems = (relocatedVaultItems + extraLockedFromRaw)
            .distinctBy { it.uri.toString() }
        _vaultVideos.value = scanner.sortVideos(combinedVaultItems, _sortField.value, _sortOrder.value)

        // 2. Build all non-vault folders for the Settings Folder Whitelist screen (strictly excluding vault items)
        val nonVaultVideos = normalizedRaw.filterNot { video ->
            val u = video.uri.toString()
            u in vaultSet ||
                video.path in vaultSet ||
                u in vaultOriginalUris ||
                video.path in vaultOriginalPaths ||
                OnyxVaultHeaderLock.isVaultPath(video.path)
        }
        val lastUri = prefs.lastPlayedUri
        val highlightLast = _globalSettings.value.highlightLastMediaInFolder
        val allGroupedFolders = scanner.groupIntoFolders(
            videos = nonVaultVideos,
            lastPlayedUri = if (highlightLast) lastUri else null
        ).filter { it.videos.isNotEmpty() }
        _allDiscoveredFolders.value = scanner.sortFolders(allGroupedFolders, _sortField.value, _sortOrder.value)

        // 3. Filter public videos by hidden folders and enabled extensions
        val enabledExts = _globalSettings.value.enabledFileExtensions
        val publicVideos = nonVaultVideos.filter { video ->
            val parentPath = video.path
                .takeIf { it.isNotBlank() }
                ?.let { File(it).parent?.trim()?.trimEnd('/')?.lowercase(Locale.US) }
            val folderHiddenByPath = parentPath != null && parentPath in hiddenPathsNormalized
            val folderAllowed = video.bucketId !in hiddenBuckets && !folderHiddenByPath
            val extAllowed = enabledExts.isEmpty() || video.extension in enabledExts
            folderAllowed && extAllowed
        }
        val sortedPublic = scanner.sortVideos(publicVideos, _sortField.value, _sortOrder.value)
        _allVideos.value = sortedPublic

        // Spec 7.1: If a folder has 0 visible videos remaining after moving its videos to the Vault, hide that folder.
        // Preserve exact existing VideoFolder references for all unaffected folders so Home rows & thumbnails never re-bind or blink.
        val previousFoldersByBucket = _folders.value.associateBy { it.bucketId }
        val publicFolders = scanner.groupIntoFolders(
            videos = sortedPublic,
            lastPlayedUri = if (highlightLast) lastUri else null
        ).filter { it.videos.isNotEmpty() }
        val sortedFolders = scanner.sortFolders(publicFolders, _sortField.value, _sortOrder.value)
            .map { folder ->
                previousFoldersByBucket[folder.bucketId]?.takeIf { it == folder } ?: folder
            }
        _folders.value = sortedFolders
        if (sortedFolders.isNotEmpty() && !hasPrewarmedStartupFolders) {
            hasPrewarmedStartupFolders = true
            val previewVideos = sortedFolders
                .take(16)
                .flatMap { it.videos.take(3) }
                .distinctBy { it.uri.toString() }
                .take(40)
            if (previewVideos.isNotEmpty()) {
                viewModelScope.launch(Dispatchers.IO) {
                    com.example.data.OnyxThumbnailLoader.prewarmVisibleFromDisk(
                        context = getApplication(),
                        items = previewVideos
                    )
                }
            }
        }

        // Point 2B: Pre-build O(1) folder lookup maps preserving current folder sort order
        val byBucket = HashMap<String, List<VideoItem>>(sortedFolders.size)
        val byParent = HashMap<String, List<VideoItem>>(sortedFolders.size)
        val byName = HashMap<String, List<VideoItem>>(sortedFolders.size)
        sortedFolders.forEach { folder ->
            val folderVideos = folder.videos
            if (folder.bucketId.isNotBlank()) {
                byBucket[folder.bucketId] = folderVideos
            }
            val normalizedFolderPath = folder.path.trim().trimEnd('/').lowercase(Locale.US)
            if (normalizedFolderPath.isNotBlank()) {
                byParent[normalizedFolderPath] = folderVideos
            }
            val firstParent = folderVideos.firstOrNull()?.path
                ?.takeIf { it.isNotBlank() }
                ?.let { File(it).parent?.trim()?.trimEnd('/')?.lowercase(Locale.US) }
            if (!firstParent.isNullOrBlank()) {
                byParent[firstParent] = folderVideos
            }
            val normalizedName = folder.name.trim().lowercase(Locale.US)
            if (normalizedName.isNotBlank() && !byName.containsKey(normalizedName)) {
                byName[normalizedName] = folderVideos
            }
        }
        folderVideosByBucketId = byBucket
        folderVideosByParentPath = byParent
        folderVideosByName = byName

        if (_isPlayerFullScreenOpen.value && playerEngine.playlistQueue.value.size <= 1) {
            playerEngine.currentVideo.value?.let { activeVid ->
                val scoped = resolveScopedPlaylistForVideo(activeVid, _isPlayingFromVault.value)
                if (scoped.size > 1) {
                    playerEngine.updateScopedQueueIfNeeded(scoped)
                }
            }
        }

        _selectedFolder.value?.let { currentFolder ->
            val updatedFolder = sortedFolders.find { it.bucketId == currentFolder.bucketId }
            emptyFolderExitJob?.cancel()
            emptyFolderExitJob = null
            if (updatedFolder != null && updatedFolder.videos.isNotEmpty()) {
                _selectedFolder.value = updatedFolder
            } else {
                // Close emptied folder immediately so OnyxOverlayTransition begins its exact smooth
                // fade-out back to Home without ever flashing an empty-folder state.
                _selectedFolder.value = null
            }
        }

        // Point 5: Floating Resume Play Button strictly targets public local videos (never Network Streams or Vault items)
        val localPublicCandidates = sortedPublic.filter { video ->
            val u = video.uri.toString()
            !video.isSampleStream &&
                !u.startsWith("http://", ignoreCase = true) &&
                !u.startsWith("https://", ignoreCase = true) &&
                !OnyxVaultHeaderLock.isVaultPath(u) &&
                u !in vaultSet &&
                u !in vaultOriginalUris &&
                (video.path.isBlank() || File(video.path).exists())
        }
        val preferredLocalUri = prefs.lastPublicLocalVideoUri ?: lastUri
        val foundLast = if (
            preferredLocalUri != null &&
            preferredLocalUri !in vaultSet &&
            preferredLocalUri !in vaultOriginalUris &&
            !preferredLocalUri.startsWith("http", ignoreCase = true) &&
            !OnyxVaultHeaderLock.isVaultPath(preferredLocalUri)
        ) {
            localPublicCandidates.find { it.uri.toString() == preferredLocalUri }
                ?: localPublicCandidates.filter { it.lastPlayedTimestamp > 0L }.maxByOrNull { it.lastPlayedTimestamp }
        } else {
            localPublicCandidates.filter { it.lastPlayedTimestamp > 0L }.maxByOrNull { it.lastPlayedTimestamp }
        }
        _lastPlayedVideo.value = foundLast ?: if (suppressUnwatchedResumeFallback) null else localPublicCandidates.firstOrNull()
    }

    fun applyViewSortConfig(
        newViewMode: ViewMode,
        newLayoutMode: LayoutMode,
        newSortField: SortField,
        newSortOrder: SortOrder
    ) {
        _viewMode.value = newViewMode
        _layoutMode.value = newLayoutMode
        _sortField.value = newSortField
        _sortOrder.value = newSortOrder

        prefs.viewMode = newViewMode
        prefs.layoutMode = newLayoutMode
        prefs.sortField = newSortField
        prefs.sortOrder = newSortOrder

        if (newViewMode == ViewMode.FILES) {
            _selectedFolder.value = null
        }
        applySortingAndGrouping(_rawScannedVideos.value)
    }

    fun setFolderViewMode(mode: FolderViewMode) {
        _folderViewMode.value = mode
        prefs.folderViewMode = mode
    }

    fun updateFolderLayoutStyles(transform: (FolderLayoutStyles) -> FolderLayoutStyles) {
        val updated = transform(_folderLayoutStyles.value)
        _folderLayoutStyles.value = updated
        prefs.folderLayoutStyles = updated
    }

    fun isVaultContextOpen(): Boolean {
        return _activeSubScreen.value == LibrarySubScreen.PRIVATE_VAULT ||
            (_activeSubScreen.value == LibrarySubScreen.NONE && _activeTab.value == BottomTab.VAULT)
    }

    private fun defaultNonVaultTab(): BottomTab {
        val tabs = _globalSettings.value.bottomNavTabs
        return tabs.firstOrNull { it != BottomTab.VAULT }
            ?: tabs.firstOrNull()
            ?: BottomTab.HOME
    }

    fun selectTab(tab: BottomTab) {
        // Spec 7.3: Switching bottom tabs away from Private Vault locks the Vault immediately
        if (isVaultContextOpen() && tab != BottomTab.VAULT) {
            clearVaultMediaIfLoaded()
            _isVaultUnlocked.value = false
            _isPlayingFromVault.value = false
        }
        if (tab == BottomTab.VAULT) {
            _isVaultPinConfigured.value = prefs.isVaultPinConfigured
        }
        // Point 6: Preserve remembered Home selectedFolder and Settings activeSettingsCategory across tab switches
        _activeTab.value = tab
        _activeSubScreen.value = LibrarySubScreen.NONE
        clearMultiSelection()
    }

    /**
     * Point 6: Preserve tab navigation state when switching tabs, and return to root / scroll-to-top
     * when re-tapping the already-active bottom tab.
     */
    fun onBottomTabClicked(tab: BottomTab) {
        if (tab != _activeTab.value) {
            selectTab(tab)
            return
        }
        // Already on this tab: first close any full-screen overlay subScreen (e.g., Vault / Network Stream)
        if (_activeSubScreen.value != LibrarySubScreen.NONE) {
            openSubScreen(LibrarySubScreen.NONE)
            return
        }
        when (tab) {
            BottomTab.HOME -> {
                if (_selectedFolder.value != null) {
                    _selectedFolder.value = null
                    clearMultiSelection()
                } else {
                    bumpTabScrollToTop(BottomTab.HOME)
                }
            }
            BottomTab.SETTINGS -> {
                if (_activeSettingsCategory.value != SettingsCategory.ROOT) {
                    _activeSettingsCategory.value = SettingsCategory.ROOT
                } else {
                    bumpTabScrollToTop(BottomTab.SETTINGS)
                }
            }
            BottomTab.HISTORY -> bumpTabScrollToTop(BottomTab.HISTORY)
            BottomTab.SEARCH -> bumpTabScrollToTop(BottomTab.SEARCH)
            BottomTab.VAULT -> bumpTabScrollToTop(BottomTab.VAULT)
            BottomTab.PLAYLISTS -> bumpTabScrollToTop(BottomTab.PLAYLISTS)
            BottomTab.ALL_VIDEOS -> bumpTabScrollToTop(BottomTab.ALL_VIDEOS)
            BottomTab.FAVORITES -> bumpTabScrollToTop(BottomTab.FAVORITES)
        }
    }

    private fun bumpTabScrollToTop(tab: BottomTab) {
        _tabScrollToTopTick.value = tab to (_tabScrollToTopTick.value.second + 1)
    }

    /**
     * Point 1 & 6: Pops one level up in the Settings sub-page hierarchy:
     * GESTURE_SENSITIVITY -> PLAYER -> ROOT, NAVIGATION_BAR -> UI_THEMES -> ROOT. Returns true if consumed.
     */
    fun peekPreviousSettingsCategory(category: SettingsCategory = _activeSettingsCategory.value): SettingsCategory {
        return when (category) {
            SettingsCategory.GESTURE_SENSITIVITY -> SettingsCategory.PLAYER
            SettingsCategory.BACKGROUND_PIP -> backgroundPipSettingsParent
            SettingsCategory.NAVIGATION_BAR,
            SettingsCategory.VISUAL_STYLING -> SettingsCategory.UI_THEMES
            SettingsCategory.ROOT -> SettingsCategory.ROOT
            else -> SettingsCategory.ROOT
        }
    }

    fun navigateBackSettingsCategory(): Boolean {
        return when (_activeSettingsCategory.value) {
            SettingsCategory.GESTURE_SENSITIVITY -> {
                _activeSettingsCategory.value = SettingsCategory.PLAYER
                true
            }
            SettingsCategory.BACKGROUND_PIP -> {
                _activeSettingsCategory.value = backgroundPipSettingsParent
                true
            }
            SettingsCategory.NAVIGATION_BAR,
            SettingsCategory.VISUAL_STYLING -> {
                _activeSettingsCategory.value = SettingsCategory.UI_THEMES
                true
            }
            SettingsCategory.ROOT -> false
            else -> {
                _activeSettingsCategory.value = SettingsCategory.ROOT
                true
            }
        }
    }

    private fun clearVaultMediaIfLoaded() {
        val activeUri = playerEngine.currentVideo.value?.uri?.toString().orEmpty()
        if (OnyxVaultHeaderLock.isVaultPath(activeUri) || activeUri in _lockedVaultUris.value) {
            playerEngine.stopAndClearCurrentVideo()
        }
    }

    fun openSubScreen(subScreen: LibrarySubScreen) {
        // Spec 7.3: Exiting Private Vault to any other subScreen locks the Vault immediately
        if (isVaultContextOpen() && subScreen != LibrarySubScreen.PRIVATE_VAULT) {
            clearVaultMediaIfLoaded()
            _isVaultUnlocked.value = false
            _isPlayingFromVault.value = false
        }
        if (subScreen == LibrarySubScreen.PRIVATE_VAULT) {
            _isVaultPinConfigured.value = prefs.isVaultPinConfigured
        }
        _activeSubScreen.value = subScreen
    }

    fun onExitVaultScreen() {
        clearVaultMediaIfLoaded()
        com.example.data.OnyxThumbnailLoader.clearVaultMemoryCache()
        _isVaultUnlocked.value = false
        _isPlayingFromVault.value = false
        _activeSubScreen.value = LibrarySubScreen.NONE
        if (_activeTab.value == BottomTab.VAULT) {
            _activeTab.value = defaultNonVaultTab()
        }
    }

    /**
     * Point 3: Vault Security Fix — Pressing Back on PIN Screen After 5s Timeout Must Go to Home:
     * Immediately stops and clears any Vault video in ExoPlayer, keeps `isVaultUnlocked = false`,
     * closes the Vault subscreen and player, clears folder selection, and navigates directly to safe root tab.
     */
    fun exitVaultPinLockToHome() {
        if (_isPlayingFromVault.value) {
            playerEngine.stopAndClearCurrentVideo()
            _isPlayingFromVault.value = false
            _isPlayerFullScreenOpen.value = false
        } else {
            val activeUri = playerEngine.currentVideo.value?.uri?.toString().orEmpty()
            if (OnyxVaultHeaderLock.isVaultPath(activeUri) || activeUri in _lockedVaultUris.value) {
                playerEngine.stopAndClearCurrentVideo()
                _isPlayerFullScreenOpen.value = false
            }
        }
        com.example.data.OnyxThumbnailLoader.clearVaultMemoryCache()
        _isVaultUnlocked.value = false
        _activeSubScreen.value = LibrarySubScreen.NONE
        _selectedFolder.value = null
        _activeTab.value = defaultNonVaultTab()
        prefs.clearActivePlayerSession()
    }

    fun onAppBackgroundedOrStopped() {
        val isVaultScreenOpen = isVaultContextOpen()
        if (isVaultScreenOpen || _isPlayingFromVault.value) {
            vaultBackgroundedAtMs = android.os.SystemClock.elapsedRealtime()
            dismissCustomResizablePopup(restoreToFullscreen = false, pauseIfConfigured = false)
            playerEngine.pause()
            OnyxMediaSessionBridge.stopSessionService(
                context = getApplication(),
                owner = playerEngine,
                clearActivePlayer = false
            )
        } else {
            _isVaultUnlocked.value = false
            val allowBgAudio = _globalSettings.value.backgroundPipBehavior ==
                com.example.model.BackgroundPipBehavior.BACKGROUND_AUDIO
            // Release warm-standby decoder only when the user actually backgrounds/leaves Onyx
            // and neither Background Play, Music Mode, System PiP, Custom Popup, nor Auto BG Audio is active.
            if (!_isBackgroundPlayEnabled.value &&
                !allowBgAudio &&
                !playerEngine.isMusicOnlyMode.value &&
                !_isInAppPipActive.value &&
                !_isSystemPipMode.value &&
                !com.example.player.OnyxPipSessionHolder.isPipSessionActive &&
                !_isCustomPopupActive.value &&
                !com.example.player.OnyxFloatingPopupManager.isShowing &&
                !_isPlayerFullScreenOpen.value
            ) {
                playerEngine.stopAndClearAfterExit()
            }
        }
    }

    fun onAppForegrounded() {
        val isVaultScreenOpen = isVaultContextOpen()
        if ((isVaultScreenOpen || _isPlayingFromVault.value) && vaultBackgroundedAtMs > 0L) {
            val elapsedMs = android.os.SystemClock.elapsedRealtime() - vaultBackgroundedAtMs
            vaultBackgroundedAtMs = 0L
            if (elapsedMs > 5000L) {
                _isVaultUnlocked.value = false
                playerEngine.pause()
            } else {
                // Keep _isVaultUnlocked.value = true so quick app switches under 5 seconds don't force re-entering PIN
            }
        }
        if (!_isBackgroundPlayEnabled.value &&
            !playerEngine.isMusicOnlyMode.value &&
            !_isCustomPopupActive.value &&
            !com.example.player.OnyxFloatingPopupManager.isShowing
        ) {
            OnyxMediaSessionBridge.stopSessionService(
                context = getApplication(),
                owner = playerEngine,
                clearActivePlayer = false
            )
        }
    }

    @Volatile
    private var lastTrackedPlayerPositionMs: Long = 0L

    /**
     * Persist watch progress & lastPlayedVideo continuously on ON_PAUSE / ON_STOP
     * so History, Floating Resume FAB, and Recents savedInstanceState always hold the exact timestamp.
     */
    fun persistActivePlayerSessionOnBackground(exactPosMs: Long) {
        if (!_isPlayerFullScreenOpen.value) return
        val activeVid = playerEngine.currentVideo.value ?: return
        val safePos = exactPosMs.coerceAtLeast(0L)
        val exo = playerEngine.exoPlayerFlow.value
        val dur = (exo?.duration?.takeIf { it > 0L } ?: playerEngine.durationMs.value)
            .coerceAtLeast(activeVid.durationMs)

        if (activeVid.isExternalIntent || _isExternalIntentSession.value) {
            // Persist matched internal progress + 50-entry external fallback ONLY; never pollute Home/Resume FAB.
            playerEngine.persistProgressSnapshot(activeVid, safePos, dur)
            return
        }

        lastTrackedPlayerPositionMs = safePos
        playerEngine.persistProgressSnapshot(activeVid, safePos, dur)

        val uriStr = activeVid.uri.toString()
        val isVaultVideo = _isPlayingFromVault.value ||
            OnyxVaultHeaderLock.isVaultPath(uriStr) ||
            uriStr in _lockedVaultUris.value
        if (!isVaultVideo) {
            val isLocalPublic = !activeVid.isSampleStream &&
                !uriStr.startsWith("http://", ignoreCase = true) &&
                !uriStr.startsWith("https://", ignoreCase = true) &&
                activeVid.bucketId != "network_stream_transient"
            if (isLocalPublic) {
                suppressUnwatchedResumeFallback = false
                prefs.lastPublicLocalVideoUri = uriStr
                prefs.lastPlayedUri = uriStr
                _lastPlayedVideo.value = activeVid.copy(
                    lastPositionMs = safePos,
                    durationMs = if (dur > 0L) dur else activeVid.durationMs,
                    lastPlayedTimestamp = System.currentTimeMillis()
                )
            }
        }
    }

    fun getLiveExactPlayerPositionMs(): Long {
        val exoPos = playerEngine.exoPlayerFlow.value?.currentPosition?.takeIf { it > 0L }
        return (exoPos ?: lastTrackedPlayerPositionMs.takeIf { it > 0L } ?: playerEngine.currentPositionMs.value)
            .coerceAtLeast(0L)
    }

    fun getPendingActivePlayerSession(): ActivePlayerSessionSnapshot? {
        return prefs.getActivePlayerSession()
    }

    fun getRestorableActivePositionMs(video: VideoItem?, fallbackClockPosMs: Long): Long {
        val savedProgress = video?.let { prefs.getVideoProgress(it.uri.toString())?.positionMs } ?: 0L
        return maxOf(fallbackClockPosMs, lastTrackedPlayerPositionMs, savedProgress, 0L)
    }

    /**
     * Point 5: Restore the previously open fullscreen player strictly from Android's Recents savedInstanceState
     * in PAUSED exact-frame mode. Verifies URI readability; falls back cleanly to Home if unreadable.
     */
    fun restoreActivePlayerFromInstanceState(
        uriString: String,
        title: String,
        positionMs: Long
    ): Boolean {
        if (uriString.isBlank()) return false
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        if (!isVideoUriReadable(uri)) return false
        if (OnyxVaultHeaderLock.isVaultPath(uriString) || uriString in _lockedVaultUris.value) return false

        val savedProgress = prefs.getVideoProgress(uriString)
        val exactPosMs = when {
            positionMs > 0L -> positionMs
            savedProgress != null && savedProgress.positionMs > 0L -> savedProgress.positionMs
            else -> 0L
        }
        lastTrackedPlayerPositionMs = exactPosMs

        val existing = _allVideos.value.find { it.uri.toString() == uriString }
        val isHttpStream = uriString.startsWith("http://", ignoreCase = true) ||
            uriString.startsWith("https://", ignoreCase = true)
        val reconstructedVideo = existing?.copy(
            lastPositionMs = exactPosMs,
            durationMs = maxOf(existing.durationMs, savedProgress?.durationMs ?: 0L)
        ) ?: VideoItem(
            id = uriString.hashCode().toLong(),
            uri = uri,
            title = title.ifBlank { uri.lastPathSegment?.substringAfterLast('/') ?: "Video" },
            displayName = title.ifBlank { uri.lastPathSegment?.substringAfterLast('/') ?: "Video" },
            durationMs = savedProgress?.durationMs ?: 0L,
            sizeBytes = 0L,
            dateAddedSec = System.currentTimeMillis() / 1000L,
            dateModifiedSec = System.currentTimeMillis() / 1000L,
            width = 1920,
            height = 1080,
            frameRate = 60f,
            bucketId = if (isHttpStream) "network_stream_transient" else "restored_session",
            bucketName = if (isHttpStream) "Network Stream" else "Videos",
            path = if (uri.scheme == "file") uri.path.orEmpty() else "",
            lastPositionMs = exactPosMs,
            isSampleStream = isHttpStream
        )

        _playbackSessionId.value = _playbackSessionId.value + 1
        _activeLaunchId.value = System.nanoTime()
        _isPlayingFromVault.value = false
        _isInAppPipActive.value = false
        applyViewModelRememberedStatesForSession()
        _currentVideoBookmarks.value = prefs.getBookmarks(uriString)
        playerEngine.setMusicOnlyMode(false)
        val scopedQueue = resolveScopedPlaylistForVideo(reconstructedVideo, isFromVault = false)
        playerEngine.preparePausedAtExactFrame(
            video = reconstructedVideo,
            exactPosMs = exactPosMs,
            queue = scopedQueue
        )
        _isPlayerFullScreenOpen.value = true
        return true
    }

    /**
     * Non-blocking process-death restore: mounts the player UI immediately on Frame 1 (so Android 12+
     * dismisses the OS Starting Window without delay), verifies URI readability strictly on Dispatchers.IO,
     * and either prepares paused at exact saved position or cleanly closes back to Home if the URI expired.
     */
    fun restoreActivePlayerFromInstanceStateAsync(
        uriString: String,
        title: String,
        positionMs: Long,
        onUnreadable: () -> Unit = {}
    ): Boolean {
        if (uriString.isBlank()) return false
        val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
        if (OnyxVaultHeaderLock.isVaultPath(uriString) || uriString in _lockedVaultUris.value) return false

        val savedProgress = prefs.getVideoProgress(uriString)
        val exactPosMs = when {
            positionMs > 0L -> positionMs
            savedProgress != null && savedProgress.positionMs > 0L -> savedProgress.positionMs
            else -> 0L
        }
        lastTrackedPlayerPositionMs = exactPosMs
        val restoreSessionToken = _playbackSessionId.value + 1
        _playbackSessionId.value = restoreSessionToken
        _activeLaunchId.value = System.nanoTime()
        _isPlayingFromVault.value = false
        _isInAppPipActive.value = false
        applyViewModelRememberedStatesForSession()
        _currentVideoBookmarks.value = prefs.getBookmarks(uriString)
        playerEngine.setMusicOnlyMode(false)
        _isPlayerFullScreenOpen.value = true

        viewModelScope.launch {
            val readable = withContext(Dispatchers.IO) {
                isVideoUriReadable(uri)
            }
            if (_playbackSessionId.value != restoreSessionToken || !_isPlayerFullScreenOpen.value) {
                return@launch
            }
            if (!readable) {
                prefs.clearActivePlayerSession()
                closeFullScreenPlayer()
                onUnreadable()
                return@launch
            }
            val existing = _allVideos.value.find { it.uri.toString() == uriString }
            val isHttpStream = uriString.startsWith("http://", ignoreCase = true) ||
                uriString.startsWith("https://", ignoreCase = true)
            val reconstructedVideo = existing?.copy(
                lastPositionMs = exactPosMs,
                durationMs = maxOf(existing.durationMs, savedProgress?.durationMs ?: 0L)
            ) ?: VideoItem(
                id = uriString.hashCode().toLong(),
                uri = uri,
                title = title.ifBlank { uri.lastPathSegment?.substringAfterLast('/') ?: "Video" },
                displayName = title.ifBlank { uri.lastPathSegment?.substringAfterLast('/') ?: "Video" },
                durationMs = savedProgress?.durationMs ?: 0L,
                sizeBytes = 0L,
                dateAddedSec = System.currentTimeMillis() / 1000L,
                dateModifiedSec = System.currentTimeMillis() / 1000L,
                width = 1920,
                height = 1080,
                frameRate = 60f,
                bucketId = if (isHttpStream) "network_stream_transient" else "restored_session",
                bucketName = if (isHttpStream) "Network Stream" else "Videos",
                path = if (uri.scheme == "file") uri.path.orEmpty() else "",
                lastPositionMs = exactPosMs,
                isSampleStream = isHttpStream
            )
            val scopedQueue = resolveScopedPlaylistForVideo(reconstructedVideo, isFromVault = false)
            playerEngine.preparePausedAtExactFrame(
                video = reconstructedVideo,
                exactPosMs = exactPosMs,
                queue = scopedQueue
            )
        }
        return true
    }

    /**
     * Resolves a readable matched internal MediaStore URI when an external File Manager content:// URI
     * loses its temporary FLAG_GRANT_READ_URI_PERMISSION grant across process death.
     */
    fun findReadableMatchedInternalUri(
        originalUri: Uri,
        displayName: String,
        sizeBytes: Long,
        savedMatchedInternalUriString: String?
    ): Uri? {
        val candidates = buildList {
            if (!savedMatchedInternalUriString.isNullOrBlank()) {
                add(savedMatchedInternalUriString)
            }
            val crossMatch = resolveCrossUriResumeMatch(
                uri = originalUri,
                displayName = displayName,
                sizeBytes = sizeBytes
            )
            if (!crossMatch.matchedInternalUriString.isNullOrBlank()) {
                add(crossMatch.matchedInternalUriString)
            }
        }.distinct()

        for (candidateStr in candidates) {
            val candidateUri = runCatching { Uri.parse(candidateStr) }.getOrNull() ?: continue
            if (candidateUri == originalUri) continue
            if (isVideoUriReadable(candidateUri)) {
                return candidateUri
            }
        }
        return null
    }

    /**
     * Kept for backward compatibility; delegates to [restoreActivePlayerFromInstanceState].
     */
    fun restoreActivePlayerSessionPaused(): Boolean {
        val session = prefs.getActivePlayerSession() ?: return false
        val restored = restoreActivePlayerFromInstanceState(
            uriString = session.uriString,
            title = session.title,
            positionMs = session.positionMs
        )
        if (!restored) {
            prefs.clearActivePlayerSession()
        }
        return restored
    }

    private fun isVideoUriReadable(uri: Uri): Boolean {
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme == "http" || scheme == "https" || scheme == "rtsp") return true
        if (scheme == "file") {
            val path = uri.path ?: return false
            return File(path).exists() && File(path).canRead()
        }
        return try {
            getApplication<Application>().contentResolver
                .openAssetFileDescriptor(uri, "r")
                ?.use { true } ?: false
        } catch (_: Exception) {
            false
        }
    }

    fun openSettingsCategory(category: SettingsCategory) {
        if (category == SettingsCategory.BACKGROUND_PIP) {
            backgroundPipSettingsParent = if (_activeSettingsCategory.value == SettingsCategory.PLAYER) {
                SettingsCategory.PLAYER
            } else {
                SettingsCategory.ROOT
            }
        }
        _activeSettingsCategory.value = category
        val hasSettingsTab = BottomTab.SETTINGS in _globalSettings.value.bottomNavTabs
        if (hasSettingsTab) {
            if (_activeSubScreen.value == LibrarySubScreen.SETTINGS_SUITE) {
                // Keep staying inside standalone Settings Suite without jarring screen swap mid-edit
                return
            }
            if (_activeTab.value != BottomTab.SETTINGS) {
                if (isVaultContextOpen()) {
                    clearVaultMediaIfLoaded()
                    _isVaultUnlocked.value = false
                    _isPlayingFromVault.value = false
                }
                _activeTab.value = BottomTab.SETTINGS
                _activeSubScreen.value = LibrarySubScreen.NONE
            }
        } else {
            if (_activeSubScreen.value != LibrarySubScreen.SETTINGS_SUITE) {
                openSubScreen(LibrarySubScreen.SETTINGS_SUITE)
            }
        }
    }

    fun selectQuickFilter(filter: QuickFilter) {
        _quickFilter.value = filter
        when (filter) {
            QuickFilter.ALL_FOLDERS -> {
                _viewMode.value = ViewMode.ALL_FOLDERS
                _selectedFolder.value = null
                openSubScreen(LibrarySubScreen.NONE)
            }
            QuickFilter.ALL_VIDEOS -> {
                _viewMode.value = ViewMode.FILES
                _selectedFolder.value = null
                openSubScreen(LibrarySubScreen.NONE)
            }
            QuickFilter.RECENT_NEW -> {
                _selectedFolder.value = null
                openSubScreen(LibrarySubScreen.NONE)
            }
            QuickFilter.VIDEO_PLAYLISTS -> {
                openSubScreen(LibrarySubScreen.NONE)
            }
            QuickFilter.PRIVACY_VAULT -> {
                openSubScreen(LibrarySubScreen.PRIVATE_VAULT)
            }
            QuickFilter.MUSIC_MODE -> {
                openSubScreen(LibrarySubScreen.MUSIC_MODE_QUEUE)
            }
            QuickFilter.WATCH_HISTORY -> {
                selectTab(BottomTab.HISTORY)
            }
            QuickFilter.URL_STREAM -> {
                openSubScreen(LibrarySubScreen.NETWORK_STREAM_HUB)
            }
        }
    }

    fun openFolder(folder: VideoFolder?) {
        emptyFolderExitJob?.cancel()
        emptyFolderExitJob = null
        folderPrewarmJob?.cancel()
        if (folder != null && folder.videos.isNotEmpty() && !isVaultContextOpen()) {
            val snapshot = folder.videos.take(12)
            folderPrewarmJob = viewModelScope.launch(Dispatchers.IO) {
                com.example.data.OnyxThumbnailLoader.prewarmFromDiskToRam(
                    context = getApplication(),
                    videos = snapshot
                )
            }
        } else {
            folderPrewarmJob = null
        }
        _selectedFolder.value = folder
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setSearchResolutionFilter(filter: String?) {
        _searchResolutionFilter.value = if (_searchResolutionFilter.value == filter) null else filter
    }

    fun setSearchQuickFilter(pill: SearchQuickFilterPill?) {
        _searchQuickFilter.value = if (_searchQuickFilter.value == pill) null else pill
    }

    private fun isVaultVideoItem(video: VideoItem): Boolean {
        val rawUriStr = video.uri.toString()
        return isVaultContextOpen() ||
            OnyxVaultHeaderLock.isVaultPath(rawUriStr) ||
            OnyxVaultHeaderLock.isVaultPath(video.path) ||
            rawUriStr in _lockedVaultUris.value
    }

    /**
     * Point 2A & 2B: O(1) strictly folder-scoped / vault-isolated playlist resolver.
     * Uses pre-computed in-memory folder maps — zero MediaStore or disk I/O on click.
     */
    fun resolveScopedPlaylistForVideo(
        video: VideoItem,
        isFromVault: Boolean = isVaultVideoItem(video)
    ): List<VideoItem> {
        if (video.isExternalIntent) {
            return listOf(video)
        }
        if (isFromVault) {
            val vaultList = _vaultVideos.value
            return when {
                vaultList.isEmpty() -> listOf(video)
                vaultList.any { it.uri == video.uri } -> vaultList
                else -> listOf(video) + vaultList
            }
        }

        val uriStr = video.uri.toString()
        val isNetworkStream = video.isSampleStream ||
            uriStr.startsWith("http://", ignoreCase = true) ||
            uriStr.startsWith("https://", ignoreCase = true) ||
            video.bucketId == "network_stream_transient"
        if (isNetworkStream) {
            return listOf(video)
        }

        // Lookup 1: Pre-indexed by bucketId
        val byBucket = video.bucketId
            .takeIf { it.isNotBlank() && it != "restored_session" }
            ?.let { folderVideosByBucketId[it] }
        if (!byBucket.isNullOrEmpty()) {
            return if (byBucket.any { it.uri == video.uri }) byBucket else listOf(video) + byBucket
        }

        // Lookup 2: Pre-indexed by normalized parent directory path
        val normalizedParent = video.path
            .takeIf { it.isNotBlank() }
            ?.let { File(it).parent?.trim()?.trimEnd('/')?.lowercase(Locale.US) }
        val byParent = normalizedParent?.let { folderVideosByParentPath[it] }
        if (!byParent.isNullOrEmpty()) {
            return if (byParent.any { it.uri == video.uri }) byParent else listOf(video) + byParent
        }

        // Lookup 3: Pre-indexed by folder display name
        val normalizedName = video.bucketName.trim().lowercase(Locale.US)
        val byName = normalizedName
            .takeIf { it.isNotBlank() && it != "restored" }
            ?.let { folderVideosByName[it] }
        if (!byName.isNullOrEmpty()) {
            return if (byName.any { it.uri == video.uri }) byName else listOf(video) + byName
        }

        // Fallback: Check in-memory _allVideos for matching video to discover its bucketId
        val matchedLibraryItem = _allVideos.value.firstOrNull { it.uri == video.uri }
        if (matchedLibraryItem != null) {
            val matchedByBucket = folderVideosByBucketId[matchedLibraryItem.bucketId]
            if (!matchedByBucket.isNullOrEmpty()) {
                return matchedByBucket
            }
        }

        return listOf(video)
    }

    fun openVideoInPlayer(
        video: VideoItem,
        queue: List<VideoItem> = _allVideos.value,
        overrideDecoder: DecoderMode? = null,
        startFromBeginning: Boolean = false,
        musicOnly: Boolean = false,
        streamQuality: StreamQualityOption? = null,
        preserveExplicitQueue: Boolean = false
    ) {
        launchVideo(
            video = video,
            queue = queue,
            overrideDecoder = overrideDecoder,
            startFromBeginning = startFromBeginning,
            musicOnly = musicOnly,
            streamQuality = streamQuality,
            preserveExplicitQueue = preserveExplicitQueue
        )
    }

    /**
     * Point 4 & Point 2A: Unified playback launcher used by folder video cards, watch history, search,
     * Vault, and the Floating Resume Play Button so ExoPlayer is always prepared with a valid MediaItem,
     * strictly folder-scoped (or vault-isolated) queue, and Remember State settings.
     */
    fun launchVideo(
        video: VideoItem,
        queue: List<VideoItem> = _allVideos.value,
        overrideDecoder: DecoderMode? = null,
        startFromBeginning: Boolean = false,
        musicOnly: Boolean = false,
        streamQuality: StreamQualityOption? = null,
        preserveExplicitQueue: Boolean = false
    ) {
        val rawUriStr = video.uri.toString()
        // Spec 1A: NEVER pass a YouTube, Instagram, or webpage HTML URL directly to MediaItem.fromUri()
        if (streamQuality == null &&
            (rawUriStr.startsWith("http://", ignoreCase = true) || rawUriStr.startsWith("https://", ignoreCase = true)) &&
            !NetworkStreamResolver.isDirectPlayableMediaUrl(rawUriStr)
        ) {
            addAndPlayStreamUrl(
                url = rawUriStr,
                customTitle = video.title,
                overrideDecoder = overrideDecoder
            )
            return
        }

        // Bump session ID & monotonic launchId immediately so any in-flight teardown is cancelled
        _playbackSessionId.value = _playbackSessionId.value + 1
        _activeLaunchId.value = System.nanoTime()
        _isExternalIntentSession.value = video.isExternalIntent

        // Spec 7.3: Track if user started playing a video from inside the Private Vault
        val isFromVault = !video.isExternalIntent && isVaultVideoItem(video)

        // If a dedicated System PiP window is active, cleanly close it before switching or restoring.
        if (com.example.player.OnyxPipSessionHolder.isPipSessionActive || _isSystemPipMode.value) {
            val isSameLivePipVideo = !isFromVault &&
                !startFromBeginning &&
                overrideDecoder == null &&
                streamQuality == null &&
                !musicOnly &&
                playerEngine.currentVideo.value?.uri == video.uri &&
                playerEngine.exoPlayerFlow.value != null
            closeDedicatedSystemPipIfActive(pausePlayback = false)
            if (isSameLivePipVideo) {
                _isPlayingFromVault.value = false
                _isInAppPipActive.value = false
                playerEngine.triggerSmoothSwitchAudioFade()
                _isPlayerFullScreenOpen.value = true
                return
            }
        }

        _isPlayingFromVault.value = isFromVault

        // Point 2A: Strictly scope active queue to External Intent (single item), Vault (if Vault), or current video's folder
        val scopedQueue = when {
            video.isExternalIntent -> listOf(video)
            preserveExplicitQueue && !isFromVault && queue.isNotEmpty() -> queue
            else -> resolveScopedPlaylistForVideo(video = video, isFromVault = isFromVault)
        }

        // Point 1: Apply ViewModel-owned Remember State toggles on fresh launch
        if (!_isPlayerFullScreenOpen.value) {
            applyViewModelRememberedStatesForSession()
        }
        if (isFromVault) {
            _isBackgroundPlayEnabled.value = false
            OnyxMediaSessionBridge.setBackgroundPlayEnabled(false)
        }

        // Point 5: Update lastPublicLocalVideoUri & _lastPlayedVideo ONLY when playing a public local video (never external intent)
        val isNetworkStream = video.isSampleStream ||
            streamQuality != null ||
            rawUriStr.startsWith("http://", ignoreCase = true) ||
            rawUriStr.startsWith("https://", ignoreCase = true) ||
            video.bucketId == "network_stream_transient"
        if (!video.isExternalIntent && !isFromVault && !isNetworkStream && (video.path.isBlank() || File(video.path).exists())) {
            suppressUnwatchedResumeFallback = false
            prefs.lastPublicLocalVideoUri = rawUriStr
            prefs.lastPlayedUri = rawUriStr
            _lastPlayedVideo.value = video
        }

        if (!isNetworkStream) {
            playerEngine.setFallbackStreamQualities(emptyList())
        }

        playerEngine.setMusicOnlyMode(musicOnly)

        // Point 3A: Instant <100ms Warm-Standby Resume if the exact same video is already loaded & paused in ExoPlayer
        val canWarmResume = !startFromBeginning &&
            overrideDecoder == null &&
            streamQuality == null &&
            !musicOnly &&
            playerEngine.isWarmReadyFor(video.uri)

        val resumedWarm = if (canWarmResume) {
            playerEngine.resumeFromWarmStandby(scopedQueue)
        } else {
            false
        }

        if (!resumedWarm) {
            playerEngine.loadAndPlayVideo(
                video = video,
                queue = scopedQueue,
                overrideDecoder = overrideDecoder,
                startFromBeginning = startFromBeginning,
                streamQuality = streamQuality,
                isNewPlayerSession = !_isPlayerFullScreenOpen.value
            )
        }
        _currentVideoBookmarks.value = prefs.getBookmarks(video.uri.toString())
        _isInAppPipActive.value = false
        if (musicOnly && !isFromVault) {
            _isBackgroundPlayEnabled.value = true
            OnyxMediaSessionBridge.setBackgroundPlayEnabled(true)
            OnyxMediaSessionBridge.ensureServiceConnected(getApplication())
            if (_globalSettings.value.rememberState.backgroundPlay) {
                prefs.backgroundPlayEnabled = true
            }
            playerEngine.showGlassToast("Playing in Background Music Mode: ${video.title}")
        } else {
            if (!isFromVault && !video.isExternalIntent) {
                val initialPos = playerEngine.currentPositionMs.value.coerceAtLeast(video.lastPositionMs)
                prefs.saveActivePlayerSession(
                    uriString = rawUriStr,
                    title = video.title,
                    positionMs = initialPos
                )
            }
            _isPlayerFullScreenOpen.value = true
        }
    }

    fun findBestSavedPositionMs(uri: Uri, displayName: String, sizeBytes: Long): Long {
        return resolveCrossUriResumeMatch(uri, displayName, sizeBytes).positionMs
    }

    private fun resolveCrossUriResumeMatch(
        uri: Uri,
        displayName: String,
        sizeBytes: Long
    ): CrossUriResumeMatch {
        val uriString = uri.toString()
        val resumeMode = _globalSettings.value.resumeMode
        val cleanName = displayName.trim()

        // O(1) Fast Path (a): exact URI progress lookup before deserializing full progress history
        val exactSaved = prefs.getVideoProgress(uriString)
        if (exactSaved != null) {
            val exactMatchedInternalUri = exactSaved.uriString.takeIf { it.isNotBlank() && it == uriString }
            val validPos = if (resumeMode != ResumeMode.START_FROM_BEGINNING &&
                isResumePositionValid(exactSaved.positionMs, exactSaved.durationMs)
            ) {
                exactSaved.positionMs
            } else {
                0L
            }
            return CrossUriResumeMatch(
                positionMs = validPos,
                durationMs = exactSaved.durationMs,
                matchedInternalUriString = exactMatchedInternalUri
            )
        }

        // O(1) Fast Path (b): direct external fallback lookup by displayName + sizeBytes
        val externalFallback = if (cleanName.isNotEmpty()) {
            prefs.getExternalFallbackPosition(cleanName, sizeBytes)
        } else {
            null
        }
        val allVideos = _allVideos.value

        // Fast Path (c): if we have an in-memory library match, resolve without parsing prefs.all;
        // otherwise use cached getAllSavedVideoProgressEntries() only when needed to match an internal URI.
        val fastMatchWithoutAllEntries = findBestSavedPositionMatch(
            uriString = uriString,
            displayName = cleanName,
            sizeBytes = sizeBytes,
            allVideos = allVideos,
            savedProgressEntries = emptyList(),
            progressByUri = { key -> prefs.getVideoProgress(key) },
            externalFallback = externalFallback,
            resumeMode = resumeMode
        )
        if (fastMatchWithoutAllEntries.matchedInternalUriString != null) {
            return fastMatchWithoutAllEntries
        }
        if (cleanName.isEmpty()) {
            return fastMatchWithoutAllEntries
        }
        return findBestSavedPositionMatch(
            uriString = uriString,
            displayName = cleanName,
            sizeBytes = sizeBytes,
            allVideos = allVideos,
            savedProgressEntries = prefs.getAllSavedVideoProgressEntries(),
            progressByUri = { key -> prefs.getVideoProgress(key) },
            externalFallback = externalFallback,
            resumeMode = resumeMode
        )
    }

    /**
     * Point 1 & Point 2: Reactive, strictly isolated "Open With Onyx" external ACTION_VIEW launcher
     * with monotonic launchId token and cross-URI (filename + size) resume position matching.
     * Bypasses MediaStore scanning & storage permission requirements, never creates fake folders,
     * and never overwrites lastPlayedVideo / Floating Resume FAB.
     */
    fun openExternalVideoIntent(
        request: ExternalLaunchRequest,
        deferPrepareUntilStarted: Boolean = false
    ) {
        val app = getApplication<Application>()
        val uri = request.uri
        val resolvedName = request.title.ifBlank { "External Video" }
        val cleanTitle = if (request.hasExplicitTitle) {
            resolvedName
        } else {
            resolvedName.substringBeforeLast('.').ifBlank { resolvedName }
        }
        val sizeBytes = request.sizeBytes
        val resumeMatch = resolveCrossUriResumeMatch(
            uri = uri,
            displayName = resolvedName,
            sizeBytes = sizeBytes
        )
        val matchedLibraryVideo = _allVideos.value.firstOrNull { item ->
            !item.isExternalIntent &&
                resumeMatch.matchedInternalUriString != null &&
                item.uri.toString() == resumeMatch.matchedInternalUriString
        } ?: _allVideos.value.firstOrNull { item ->
            !item.isExternalIntent &&
                ((sizeBytes > 0L && item.sizeBytes == sizeBytes &&
                    (item.displayName.equals(resolvedName, ignoreCase = true) ||
                        item.title.equals(cleanTitle, ignoreCase = true))) ||
                    item.uri == uri)
        }
        val knownWidth = matchedLibraryVideo?.width?.takeIf { it > 0 } ?: 0
        val knownHeight = matchedLibraryVideo?.height?.takeIf { it > 0 } ?: 0
        val nowSec = System.currentTimeMillis() / 1000L
        val uriString = uri.toString()
        val isExternalHttp = com.example.ui.player.isHttpStreamUrl(uriString)
        val externalHeaders = com.example.ui.player.buildCustomStreamHeaders(extraHeaders = request.httpHeaders)
        val externalStreamQuality = if (isExternalHttp || externalHeaders.isNotEmpty()) {
            val pathLower = uriString.substringBefore('?').substringBefore('#').lowercase()
            val isHls = pathLower.endsWith(".m3u8") || uriString.contains(".m3u8", ignoreCase = true)
            val isDash = pathLower.endsWith(".mpd") || uriString.contains(".mpd", ignoreCase = true)
            val effectiveUa = externalHeaders.entries
                .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
                ?.value
                ?: NetworkStreamResolver.DEFAULT_STREAM_USER_AGENT
            StreamQualityOption(
                label = when {
                    isHls -> "External HLS Stream"
                    isDash -> "External DASH Stream"
                    else -> "External Stream"
                },
                resolutionHeight = 1080,
                streamUrl = uriString,
                userAgent = effectiveUa,
                isHlsManifest = isHls,
                mimeType = when {
                    isHls -> "application/x-mpegURL"
                    isDash -> "application/dash+xml"
                    else -> "video/*"
                },
                ext = when {
                    isHls -> "m3u8"
                    isDash -> "mpd"
                    else -> ""
                },
                requestHeaders = externalHeaders,
                httpHeaders = externalHeaders,
                originalWebUrl = uriString,
                protocol = when {
                    isHls -> "m3u8"
                    isDash -> "dash"
                    else -> uri.scheme?.lowercase().orEmpty()
                },
                hasAudio = true
            )
        } else {
            null
        }
        val externalItem = VideoItem(
            id = uriString.hashCode().toLong(),
            uri = uri,
            title = cleanTitle,
            displayName = resolvedName,
            durationMs = resumeMatch.durationMs,
            sizeBytes = sizeBytes.coerceAtLeast(0L),
            dateAddedSec = nowSec,
            dateModifiedSec = nowSec,
            width = knownWidth,
            height = knownHeight,
            frameRate = 60f,
            bucketId = "external_intent_isolated",
            bucketName = "External Video",
            path = if (uri.scheme.equals("file", ignoreCase = true)) uri.path.orEmpty() else "",
            mimeType = runCatching { app.contentResolver.getType(uri) }.getOrNull() ?: "video/*",
            lastPositionMs = resumeMatch.positionMs,
            isExternalIntent = true,
            matchedInternalUriString = resumeMatch.matchedInternalUriString
        )
        dismissManageStoragePermissionDialog()
        if (_activeSubScreen.value != LibrarySubScreen.NONE) {
            _activeSubScreen.value = LibrarySubScreen.NONE
        }
        _playbackSessionId.value = _playbackSessionId.value + 1
        val targetSessionId = if (request.sessionId > 0) request.sessionId else (_playerSessionId.value + 1)
        _playerSessionId.value = targetSessionId
        _activeLaunchId.value = request.launchId
        _surfaceGeneration.value = _surfaceGeneration.value + 1
        _wasWarmExternalLaunch.value = request.isWarmLaunch
        _isExternalIntentSession.value = true
        _isPlayingFromVault.value = false
        _isInAppPipActive.value = false
        applyViewModelRememberedStatesForSession()
        playerEngine.setFallbackStreamQualities(emptyList())
        playerEngine.setMusicOnlyMode(false)
        if (deferPrepareUntilStarted) {
            playerEngine.stageFreshExternalSessionForResumedPrepare(
                video = externalItem,
                queue = listOf(externalItem),
                startFromBeginning = false,
                streamQuality = externalStreamQuality
            )
        } else {
            playerEngine.releaseAndResetForFreshExternalSession()
            playerEngine.loadAndPlayVideo(
                video = externalItem,
                queue = listOf(externalItem),
                startFromBeginning = false,
                streamQuality = externalStreamQuality,
                isNewPlayerSession = true
            )
        }
        _currentVideoBookmarks.value = emptyList()
        _isPlayerFullScreenOpen.value = true
    }

    fun openExternalVideoIntent(uri: Uri) {
        val app = getApplication<Application>()
        val (name, sizeBytes) = resolveExternalIntentMetaSync(app, uri)
        openExternalVideoIntent(
            ExternalLaunchRequest(
                launchId = System.nanoTime(),
                uri = uri,
                title = name,
                sizeBytes = sizeBytes,
                sessionId = _playerSessionId.value + 1,
                isWarmLaunch = false
            )
        )
    }

    fun closeExternalIntentSession() {
        // Persist matched internal progress + 50-entry external fallback, then stop & release external ExoPlayer cleanly
        playerEngine.stopAndReleaseExternalPlayback()
        lastTrackedPlayerPositionMs = 0L
        _isExternalIntentSession.value = false
        _wasWarmExternalLaunch.value = false
        _isPlayingFromVault.value = false
        _isInAppPipActive.value = false
        _isPlayerFullScreenOpen.value = false
    }

    private fun resolveExternalIntentMetaSync(app: Application, uri: Uri): Pair<String, Long> {
        var displayName: String? = null
        var sizeBytes = -1L
        try {
            if (uri.scheme.equals("content", ignoreCase = true)) {
                app.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (nameIdx >= 0) {
                            displayName = cursor.getString(nameIdx)?.trim()?.takeIf { it.isNotEmpty() }
                        }
                        val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                            sizeBytes = cursor.getLong(sizeIdx)
                        }
                    }
                }
            } else if (uri.scheme.equals("file", ignoreCase = true)) {
                val f = uri.path?.let { File(it) }
                if (f != null) {
                    displayName = f.name.takeIf { it.isNotBlank() }
                    if (f.exists()) sizeBytes = f.length()
                }
            }
        } catch (_: Exception) {
        }
        val finalName = displayName ?: runCatching {
            val seg = uri.lastPathSegment?.substringAfterLast('/')
            if (!seg.isNullOrBlank()) Uri.decode(seg).substringAfterLast('/') else null
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "External Video"
        return finalName to sizeBytes
    }

    fun closeFullScreenPlayer() {
        val lastVid = playerEngine.currentVideo.value
        if (lastVid?.isExternalIntent == true || _isExternalIntentSession.value) {
            closeExternalIntentSession()
            return
        }
        // Point 2.2 & Point 4: Instant Back Navigation + synchronous in-memory progress save
        // so tapping Floating Resume immediately after Back always resumes from the exact position.
        val closingSessionId = _playbackSessionId.value
        val exo = playerEngine.exoPlayerFlow.value
        val lastPos = (exo?.currentPosition?.takeIf { it >= 0L } ?: playerEngine.currentPositionMs.value).coerceAtLeast(0L)
        val lastDur = (exo?.duration?.takeIf { it > 0L } ?: playerEngine.durationMs.value).coerceAtLeast(lastVid?.durationMs ?: 0L)
        val canContinueInBackground = !_isPlayingFromVault.value &&
            (_isBackgroundPlayEnabled.value || playerEngine.isMusicOnlyMode.value || _isInAppPipActive.value)
        val shouldStopPlayback = !canContinueInBackground

        // Save progress to SharedPreferences (apply() is instant in-memory) and update _lastPlayedVideo BEFORE exiting
        if (lastVid != null) {
            playerEngine.persistProgressSnapshot(lastVid, lastPos, lastDur)
            val uriStr = lastVid.uri.toString()
            val isLocalPublic = !lastVid.isSampleStream &&
                !lastVid.isExternalIntent &&
                !uriStr.startsWith("http://", ignoreCase = true) &&
                !uriStr.startsWith("https://", ignoreCase = true) &&
                !OnyxVaultHeaderLock.isVaultPath(uriStr) &&
                lastVid.bucketId != "network_stream_transient" &&
                uriStr !in _lockedVaultUris.value
            if (isLocalPublic) {
                suppressUnwatchedResumeFallback = false
                prefs.lastPublicLocalVideoUri = uriStr
                prefs.lastPlayedUri = uriStr
                _lastPlayedVideo.value = lastVid.copy(
                    lastPositionMs = lastPos,
                    durationMs = if (lastDur > 0L) lastDur else lastVid.durationMs,
                    lastPlayedTimestamp = System.currentTimeMillis()
                )
            }
        }

        // Point 3A: Keep ExoPlayer in Warm Paused Standby (do NOT stop() or clearMediaItems() on Back exit)
        // so tapping the Floating Play Button resumes 4K 60fps in <100ms without re-parsing the MP4/MKV index.
        if (shouldStopPlayback) {
            playerEngine.pauseForWarmStandby()
        }

        // Clear active session tracking on explicit exit back to Home/Folders
        lastTrackedPlayerPositionMs = 0L
        prefs.clearActivePlayerSession()

        // Frame 0: Immediately exit player UI and restore Vault state without blocking
        _isPlayerFullScreenOpen.value = false
        if (_isPlayingFromVault.value) {
            _isVaultUnlocked.value = true
            _isPlayingFromVault.value = false
        }

        // Refresh library progress badges asynchronously on Default dispatcher after the return transition settles
        viewModelScope.launch {
            kotlinx.coroutines.delay(180L)
            if (_playbackSessionId.value == closingSessionId) {
                refreshSavedMetadataOnItemsAsync()
            }
        }
    }

    fun setSystemPipMode(active: Boolean) {
        _isSystemPipMode.value = active
        if (!active) {
            com.example.player.OnyxSystemPipController.clearPendingPipEntry()
        }
    }

    fun isBackgroundAudioContinuationAllowed(): Boolean {
        if (_isPlayingFromVault.value) return false
        return _isBackgroundPlayEnabled.value ||
            playerEngine.isMusicOnlyMode.value ||
            _globalSettings.value.backgroundPipBehavior == com.example.model.BackgroundPipBehavior.BACKGROUND_AUDIO
    }

    fun handleSystemPipDismissed() {
        _isSystemPipMode.value = false
        com.example.player.OnyxSystemPipController.clearPendingPipEntry()
        playerEngine.saveCurrentProgressSnapshot()
        if (_isPlayingFromVault.value) {
            playerEngine.pause()
            OnyxMediaSessionBridge.stopSessionService(
                context = getApplication(),
                owner = playerEngine,
                clearActivePlayer = false
            )
            return
        }
        val pauseOnDismiss = _globalSettings.value.pipAutoPauseWhenDismissed
        if (pauseOnDismiss && !_isBackgroundPlayEnabled.value && !playerEngine.isMusicOnlyMode.value) {
            playerEngine.pause()
            OnyxMediaSessionBridge.stopSessionService(
                context = getApplication(),
                owner = playerEngine,
                clearActivePlayer = false
            )
        } else {
            // Smoothly hand off to Background Audio when user turned off "Pause When PiP Dismissed"
            _isBackgroundPlayEnabled.value = true
            OnyxMediaSessionBridge.setBackgroundPlayEnabled(true)
            OnyxMediaSessionBridge.ensureServiceConnected(getApplication())
            playerEngine.triggerSmoothSwitchAudioFade()
        }
    }

    fun enterDedicatedSystemPip(
        activity: android.app.Activity,
        initiatedByUserLeave: Boolean = false
    ): Boolean {
        if (_isPlayingFromVault.value) {
            playerEngine.showGlassToast("PiP is disabled for Private Vault", isCritical = true)
            return false
        }
        if (!com.example.player.OnyxSystemPipController.isSystemPipSupported(activity)) {
            return false
        }
        if (playerEngine.exoPlayerFlow.value == null) {
            return false
        }
        playerEngine.saveCurrentProgressSnapshot()
        playerEngine.triggerSmoothSwitchAudioFade()
        com.example.player.OnyxSystemPipController.markPendingPipEntry()
        _isSystemPipMode.value = true
        _isInAppPipActive.value = false

        com.example.player.OnyxPipSessionHolder.beginSession(
            com.example.player.OnyxPipSessionHolder.Session(
                playerEngine = playerEngine,
                isVaultVideo = { _isPlayingFromVault.value },
                onEnteredPip = {
                    _isSystemPipMode.value = true
                },
                onExpandToFullscreen = {
                    expandFromDedicatedSystemPip()
                },
                onPipFailedRestoreFullscreen = {
                    expandFromDedicatedSystemPip()
                },
                onDismissed = {
                    handleSystemPipDismissed()
                },
                onPlayPause = {
                    playerEngine.togglePlayPause()
                },
                onPrevious = {
                    playerEngine.playPrevious()
                },
                onNext = {
                    playerEngine.playNext()
                }
            )
        )

        // Return MainActivity cleanly to Onyx Homepage so it stays right underneath System PiP
        // (and reopening Onyx from the launcher opens Homepage while PiP stays floating).
        _isPlayerFullScreenOpen.value = false

        return try {
            val pipIntent = android.content.Intent(activity, com.example.OnyxPipActivity::class.java).apply {
                addFlags(
                    android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                        android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
            }
            activity.startActivity(pipIntent)
            @Suppress("DEPRECATION")
            activity.overridePendingTransition(0, 0)
            if (initiatedByUserLeave) {
                try {
                    activity.moveTaskToBack(true)
                } catch (_: Exception) {
                }
            }
            true
        } catch (_: Exception) {
            com.example.player.OnyxPipSessionHolder.closeActivePip(suppressDismissCallback = true)
            com.example.player.OnyxSystemPipController.clearPendingPipEntry()
            _isSystemPipMode.value = false
            _isPlayerFullScreenOpen.value = true
            false
        }
    }

    fun expandFromDedicatedSystemPip() {
        _isSystemPipMode.value = false
        _isInAppPipActive.value = false
        com.example.player.OnyxSystemPipController.clearPendingPipEntry()
        if (playerEngine.currentVideo.value != null && !_isPlayingFromVault.value) {
            playerEngine.triggerSmoothSwitchAudioFade()
            _isPlayerFullScreenOpen.value = true
        }
    }

    fun closeDedicatedSystemPipIfActive(pausePlayback: Boolean = false) {
        val wasActive = _isSystemPipMode.value || com.example.player.OnyxPipSessionHolder.isPipSessionActive
        com.example.player.OnyxPipSessionHolder.closeActivePip(suppressDismissCallback = true)
        com.example.player.OnyxSystemPipController.clearPendingPipEntry()
        _isSystemPipMode.value = false
        if (wasActive && pausePlayback) {
            playerEngine.pause()
        }
    }

    fun enterCustomResizablePopup(
        activity: android.app.Activity,
        moveToBack: Boolean = true
    ): Boolean {
        if (_isPlayingFromVault.value) {
            playerEngine.showGlassToast("PiP is disabled for Private Vault", isCritical = true)
            return false
        }
        closeDedicatedSystemPipIfActive(pausePlayback = false)
        val player = playerEngine.exoPlayerFlow.value ?: return false
        val appContext = getApplication<Application>()
        if (!com.example.player.OnyxFloatingPopupManager.canDrawOverlays(appContext)) {
            return false
        }
        playerEngine.saveCurrentProgressSnapshot()
        OnyxMediaSessionBridge.setCustomPopupActive(true)
        OnyxMediaSessionBridge.ensureServiceConnected(appContext)
        playerEngine.triggerSmoothSwitchAudioFade()

        val targetActivityClass = if (_isExternalIntentSession.value || isExternalPlayerOnly) {
            com.example.ExternalPlayerActivity::class.java
        } else {
            com.example.MainActivity::class.java
        }

        val shown = com.example.player.OnyxFloatingPopupManager.show(
            context = appContext,
            player = player,
            videoWidth = playerEngine.videoWidth.value,
            videoHeight = playerEngine.videoHeight.value,
            prefs = prefs,
            rememberSizeAndPosition = _globalSettings.value.popupRememberSizeAndPosition,
            callbacks = object : com.example.player.OnyxFloatingPopupManager.Callbacks {
                override fun onExpandToFullscreen() {
                    dismissCustomResizablePopup(restoreToFullscreen = true, pauseIfConfigured = false)
                    try {
                        val reopenIntent = android.content.Intent(appContext, targetActivityClass).apply {
                            flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or
                                android.content.Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT
                            putExtra(com.example.OnyxMediaPlaybackService.EXTRA_OPEN_ACTIVE_PLAYER, true)
                        }
                        appContext.startActivity(reopenIntent)
                    } catch (_: Exception) {
                    }
                }

                override fun onSwitchToBackgroundAudio() {
                    switchCustomPopupToBackgroundAudio()
                }

                override fun onClosePopup() {
                    dismissCustomResizablePopup(restoreToFullscreen = false, pauseIfConfigured = true)
                }

                override fun onPlayPause() {
                    playerEngine.togglePlayPause()
                }

                override fun onPrevious() {
                    playerEngine.playPrevious()
                }

                override fun onNext() {
                    playerEngine.playNext()
                }
            }
        )

        if (shown) {
            _isCustomPopupActive.value = true
            _isInAppPipActive.value = false
            if (moveToBack) {
                try {
                    activity.moveTaskToBack(true)
                } catch (_: Exception) {
                }
            }
        } else {
            OnyxMediaSessionBridge.setCustomPopupActive(false)
            _isCustomPopupActive.value = false
            if (!_isBackgroundPlayEnabled.value && !playerEngine.isMusicOnlyMode.value) {
                OnyxMediaSessionBridge.stopSessionService(
                    context = appContext,
                    owner = playerEngine,
                    clearActivePlayer = false
                )
            }
        }
        return shown
    }

    fun switchCustomPopupToBackgroundAudio() {
        com.example.player.OnyxFloatingPopupManager.dismiss()
        OnyxMediaSessionBridge.setCustomPopupActive(false)
        _isCustomPopupActive.value = false
        if (!_isPlayingFromVault.value) {
            _isBackgroundPlayEnabled.value = true
            OnyxMediaSessionBridge.setBackgroundPlayEnabled(true)
            OnyxMediaSessionBridge.ensureServiceConnected(getApplication())
            playerEngine.triggerSmoothSwitchAudioFade()
        }
    }

    fun dismissCustomResizablePopup(
        restoreToFullscreen: Boolean,
        pauseIfConfigured: Boolean = false
    ) {
        val wasShowing = _isCustomPopupActive.value || com.example.player.OnyxFloatingPopupManager.isShowing
        com.example.player.OnyxFloatingPopupManager.dismiss()
        OnyxMediaSessionBridge.setCustomPopupActive(false)
        _isCustomPopupActive.value = false
        if (!wasShowing) return

        playerEngine.saveCurrentProgressSnapshot()
        if (restoreToFullscreen) {
            _isInAppPipActive.value = false
            _isPlayerFullScreenOpen.value = true
            playerEngine.triggerSmoothSwitchAudioFade()
            if (!_isBackgroundPlayEnabled.value && !playerEngine.isMusicOnlyMode.value) {
                OnyxMediaSessionBridge.stopSessionService(
                    context = getApplication(),
                    owner = playerEngine,
                    clearActivePlayer = false
                )
            }
        } else if (pauseIfConfigured) {
            val pauseOnDismiss = _globalSettings.value.pipAutoPauseWhenDismissed
            if (pauseOnDismiss && !_isBackgroundPlayEnabled.value && !playerEngine.isMusicOnlyMode.value) {
                playerEngine.pause()
                OnyxMediaSessionBridge.stopSessionService(
                    context = getApplication(),
                    owner = playerEngine,
                    clearActivePlayer = false
                )
            } else if (!_isPlayingFromVault.value) {
                _isBackgroundPlayEnabled.value = true
                OnyxMediaSessionBridge.setBackgroundPlayEnabled(true)
                OnyxMediaSessionBridge.ensureServiceConnected(getApplication())
                playerEngine.triggerSmoothSwitchAudioFade()
            }
        }
    }

    fun enterInAppPipMode() {
        _isInAppPipActive.value = true
        _isPipPreferenceEnabled.value = true
        if (_globalSettings.value.rememberState.pipMode) {
            prefs.savedPipPreferenceEnabled = true
        }
        _isPlayerFullScreenOpen.value = false
        playerEngine.saveCurrentProgressSnapshot()
        refreshSavedMetadataOnItems()
    }

    fun expandFromInAppPip() {
        _isInAppPipActive.value = false
        _isPlayerFullScreenOpen.value = true
    }

    fun closeInAppPip() {
        _isInAppPipActive.value = false
        _isPipPreferenceEnabled.value = false
        if (_globalSettings.value.rememberState.pipMode) {
            prefs.savedPipPreferenceEnabled = false
        }
        playerEngine.saveCurrentProgressSnapshot()
        playerEngine.pause()
        if (!_isBackgroundPlayEnabled.value && !playerEngine.isMusicOnlyMode.value) {
            OnyxMediaSessionBridge.stopSessionService(
                context = getApplication(),
                owner = playerEngine,
                clearActivePlayer = false
            )
        }
    }

    private fun buildInternalResumeHistoryChain(primaryTarget: VideoItem?): List<VideoItem> {
        val vaultSet = _lockedVaultUris.value
        val historyList = _allVideos.value
            .filter { video ->
                val u = video.uri.toString()
                !video.isExternalIntent &&
                    !video.isSampleStream &&
                    !u.startsWith("http://", ignoreCase = true) &&
                    !u.startsWith("https://", ignoreCase = true) &&
                    !OnyxVaultHeaderLock.isVaultPath(u) &&
                    video.bucketId != "network_stream_transient" &&
                    u !in vaultSet &&
                    (video.lastPlayedTimestamp > 0L || video.lastPositionMs > 0L)
            }
            .sortedByDescending { it.lastPlayedTimestamp }

        val ordered = LinkedHashMap<String, VideoItem>()
        if (primaryTarget != null && !primaryTarget.isExternalIntent) {
            ordered[primaryTarget.uri.toString()] = primaryTarget
        }
        historyList.forEach { item ->
            ordered.putIfAbsent(item.uri.toString(), item)
        }
        return ordered.values.toList()
    }

    private fun pruneDeadVideosFromLibraryAndHistory(
        deadUris: Set<String>,
        promotedLastPlayed: VideoItem?,
        clearResumeFabIfNone: Boolean
    ) {
        if (deadUris.isEmpty()) return
        prefs.removeVideosFromHistoryBatch(deadUris)
        val activeEngineUri = playerEngine.currentVideo.value?.uri?.toString()
        if (activeEngineUri != null && activeEngineUri in deadUris) {
            playerEngine.stopAndClearCurrentVideo()
        }
        if (clearResumeFabIfNone && promotedLastPlayed == null) {
            suppressUnwatchedResumeFallback = true
        }
        val filteredRaw = _rawScannedVideos.value.filterNot { it.uri.toString() in deadUris }
        _rawScannedVideos.value = filteredRaw
        applySortingAndGrouping(filteredRaw)
        if (promotedLastPlayed != null) {
            val u = promotedLastPlayed.uri.toString()
            suppressUnwatchedResumeFallback = false
            prefs.lastPublicLocalVideoUri = u
            prefs.lastPlayedUri = u
            _lastPlayedVideo.value = promotedLastPlayed
        } else if (clearResumeFabIfNone) {
            _lastPlayedVideo.value = null
        }
    }

    private fun showShortSystemToast(message: String) {
        try {
            Toast.makeText(getApplication(), message, Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
        }
    }

    private fun openVerifiedResumeCandidate(candidate: VideoItem) {
        val candidateUriStr = candidate.uri.toString()
        val savedProgress = prefs.getVideoProgress(candidateUriStr)
        val refreshed = (_allVideos.value.find { it.uri == candidate.uri } ?: candidate).let { item ->
            if (savedProgress != null) {
                item.copy(
                    lastPositionMs = savedProgress.positionMs,
                    durationMs = if (savedProgress.durationMs > 0L) savedProgress.durationMs else item.durationMs
                )
            } else {
                item
            }
        }
        val scopedQueue = resolveScopedPlaylistForVideo(refreshed, isFromVault = false)

        // Point 3A: Instant <100ms Warm-Standby Resume (covers Back-to-Home warm standby as well as BG Play / Music / PiP)
        val canSeamlessReattach = playerEngine.isWarmReadyFor(refreshed.uri) ||
            (playerEngine.hasLoadedMediaItem() &&
                playerEngine.currentVideo.value?.uri == refreshed.uri &&
                (_isBackgroundPlayEnabled.value || playerEngine.isMusicOnlyMode.value || _isInAppPipActive.value))

        if (canSeamlessReattach) {
            _playbackSessionId.value = _playbackSessionId.value + 1
            _activeLaunchId.value = System.nanoTime()
            _isExternalIntentSession.value = false
            applyViewModelRememberedStatesForSession()
            playerEngine.setMusicOnlyMode(false)
            _isInAppPipActive.value = false
            _currentVideoBookmarks.value = prefs.getBookmarks(candidateUriStr)
            if (playerEngine.resumeFromWarmStandby(scopedQueue)) {
                prefs.saveActivePlayerSession(
                    uriString = candidateUriStr,
                    title = refreshed.title,
                    positionMs = playerEngine.currentPositionMs.value.coerceAtLeast(refreshed.lastPositionMs)
                )
                _isPlayerFullScreenOpen.value = true
                return
            }
        }

        // Point 3B: Keyframe-First Cold Start (strictly folder-scoped queue)
        launchVideo(
            video = refreshed,
            queue = scopedQueue
        )
    }

    /**
     * Point 2B: Floating Resume FAB with fast (~1-2ms IO) normal path and automatic reverse-chronological
     * WatchHistory chain fallback (2nd last -> 3rd last -> ...) when the last video was deleted or moved.
     */
    fun reopenActivePlayer() {
        val currentEngineItem = playerEngine.currentVideo.value?.takeIf { video ->
            val u = video.uri.toString()
            !video.isExternalIntent &&
                !video.isSampleStream &&
                !u.startsWith("http://", ignoreCase = true) &&
                !u.startsWith("https://", ignoreCase = true) &&
                !OnyxVaultHeaderLock.isVaultPath(u) &&
                video.bucketId != "network_stream_transient" &&
                u !in _lockedVaultUris.value
        }
        val primaryTarget = currentEngineItem ?: _lastPlayedVideo.value ?: return
        val candidateUriStr = primaryTarget.uri.toString()
        if (!_isVaultUnlocked.value && (candidateUriStr in _lockedVaultUris.value || OnyxVaultHeaderLock.isVaultPath(candidateUriStr))) return

        if (!isResolvingResume.compareAndSet(false, true)) return

        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                // NORMAL FAST PATH (~1-2ms on Dispatchers.IO)
                if (isVideoUriAccessible(app, primaryTarget.uri)) {
                    openVerifiedResumeCandidate(primaryTarget)
                    return@launch
                }

                // DELETED-FILE FALLBACK PATH: Show Toast & walk reverse-chronological WatchHistory chain
                showShortSystemToast("File no longer exists")
                val chainCandidates = buildInternalResumeHistoryChain(primaryTarget)
                val result = resolveFirstAccessibleResumeCandidate(chainCandidates) { item ->
                    isVideoUriAccessible(app, item.uri)
                }

                val deadSet = result.deadUris.toMutableSet().apply { add(candidateUriStr) }
                if (result.validVideo != null) {
                    pruneDeadVideosFromLibraryAndHistory(
                        deadUris = deadSet,
                        promotedLastPlayed = result.validVideo,
                        clearResumeFabIfNone = false
                    )
                    openVerifiedResumeCandidate(result.validVideo)
                } else {
                    pruneDeadVideosFromLibraryAndHistory(
                        deadUris = deadSet,
                        promotedLastPlayed = null,
                        clearResumeFabIfNone = true
                    )
                }
            } finally {
                isResolvingResume.set(false)
            }
        }
    }

    /**
     * Point 2C: Direct tap protection for History, Search, Home & Folder video rows.
     * Skips Vault items (which verify via internal File.exists()) and HTTP streams.
     */
    fun openLibraryVideoSafely(
        video: VideoItem,
        queue: List<VideoItem> = _allVideos.value,
        startFromBeginning: Boolean = false
    ) {
        val uriStr = video.uri.toString()
        val isHttpStream = video.isSampleStream ||
            uriStr.startsWith("http://", ignoreCase = true) ||
            uriStr.startsWith("https://", ignoreCase = true) ||
            uriStr.startsWith("rtsp://", ignoreCase = true)
        if (isHttpStream || isVaultVideoItem(video)) {
            openVideoInPlayer(video, queue, startFromBeginning = startFromBeginning)
            return
        }
        if (!isResolvingLibraryTap.compareAndSet(false, true)) return

        viewModelScope.launch {
            try {
                val app = getApplication<Application>()
                if (isVideoUriAccessible(app, video.uri)) {
                    openVideoInPlayer(video, queue, startFromBeginning = startFromBeginning)
                    return@launch
                }

                showShortSystemToast("File no longer exists")
                val deadSet = linkedSetOf(uriStr)
                val wasLastPlayed = _lastPlayedVideo.value?.uri?.toString() == uriStr ||
                    prefs.lastPublicLocalVideoUri == uriStr ||
                    prefs.lastPlayedUri == uriStr

                var promoted: VideoItem? = null
                if (wasLastPlayed) {
                    val remainingHistory = buildInternalResumeHistoryChain(null)
                        .filterNot { it.uri.toString() == uriStr }
                    val fallback = resolveFirstAccessibleResumeCandidate(remainingHistory) { item ->
                        isVideoUriAccessible(app, item.uri)
                    }
                    deadSet.addAll(fallback.deadUris)
                    promoted = fallback.validVideo
                }

                pruneDeadVideosFromLibraryAndHistory(
                    deadUris = deadSet,
                    promotedLastPlayed = promoted,
                    clearResumeFabIfNone = wasLastPlayed && promoted == null
                )
            } finally {
                isResolvingLibraryTap.set(false)
            }
        }
    }

    fun handlePickedVideoUri(uri: Uri) {
        val scheme = uri.scheme?.lowercase().orEmpty()
        if (scheme == "http" || scheme == "https" || scheme == "rtsp") {
            addAndPlayStreamUrl(uri.toString(), "")
            return
        }
        viewModelScope.launch {
            val imported = scanner.importPickedVideo(uri)
            refreshLibrary()
            if (imported != null) {
                openVideoInPlayer(imported, listOf(imported))
            }
        }
    }

    fun addAndPlayStreamUrl(
        url: String,
        customTitle: String,
        overrideDecoder: DecoderMode? = null,
        customHeaders: Map<String, String> = emptyMap()
    ) {
        val trimmedUrl = url.trim()
        if (trimmedUrl.isBlank()) return

        if (NetworkStreamResolver.isUnsupportedWebpageUrl(trimmedUrl)) {
            playerEngine.showGlassToast(
                NetworkStreamResolver.UNSUPPORTED_WEBPAGE_TOAST,
                isCritical = true
            )
            return
        }

        val title = customTitle.trim().ifBlank {
            trimmedUrl.substringAfterLast('/').substringBefore('?').replace("%20", " ").ifBlank { "Network Stream" }
        }
        val nowSec = System.currentTimeMillis() / 1000L
        val entry = CustomStreamEntry(
            uriString = trimmedUrl,
            title = title,
            folderName = "Network Stream",
            durationMs = 180_000L,
            width = 1920,
            height = 1080,
            frameRate = 60f,
            sizeBytes = 0L,
            addedSec = nowSec,
            thumbnailUrl = ""
        )
        prefs.addCustomStream(entry)
        _customStreamEntries.value = prefs.getCustomStreams()
        val pathLower = trimmedUrl.substringBefore('?').substringBefore('#').lowercase()
        val isHls = pathLower.endsWith(".m3u8") ||
            trimmedUrl.contains(".m3u8", ignoreCase = true) ||
            trimmedUrl.contains("/manifest/hls", ignoreCase = true)
        val isDash = pathLower.endsWith(".mpd") ||
            trimmedUrl.contains(".mpd", ignoreCase = true)
        val isWebm = pathLower.endsWith(".webm")
        val ext = when {
            isHls -> "m3u8"
            isDash -> "mpd"
            isWebm -> "webm"
            pathLower.endsWith(".mkv") -> "mkv"
            else -> "mp4"
        }
        val mimeType = when {
            isHls -> "application/x-mpegURL"
            isDash -> "application/dash+xml"
            isWebm -> "video/webm"
            ext == "mkv" -> "video/x-matroska"
            else -> "video/mp4"
        }
        val sanitizedCustomHeaders = com.example.ui.player.buildCustomStreamHeaders(extraHeaders = customHeaders)
        val effectiveUserAgent = sanitizedCustomHeaders.entries
            .firstOrNull { it.key.equals("User-Agent", ignoreCase = true) }
            ?.value
            ?: NetworkStreamResolver.DEFAULT_STREAM_USER_AGENT
        val headers = LinkedHashMap<String, String>(sanitizedCustomHeaders).apply {
            if (keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                this["User-Agent"] = effectiveUserAgent
            }
        }
        val directQuality = StreamQualityOption(
            label = if (isHls) "Auto HLS Stream" else "Direct Stream",
            resolutionHeight = 1080,
            streamUrl = trimmedUrl,
            userAgent = effectiveUserAgent,
            isHlsManifest = isHls,
            mimeType = mimeType,
            ext = ext,
            requestHeaders = headers,
            httpHeaders = headers,
            originalWebUrl = trimmedUrl,
            protocol = when {
                isHls -> "m3u8"
                isDash -> "dash"
                else -> "https"
            },
            hasAudio = true
        )
        val item = VideoItem(
            id = System.currentTimeMillis(),
            uri = Uri.parse(trimmedUrl),
            title = title,
            displayName = title,
            durationMs = 180_000L,
            sizeBytes = 0L,
            dateAddedSec = nowSec,
            dateModifiedSec = nowSec,
            width = 1920,
            height = 1080,
            frameRate = 60f,
            bucketId = "network_stream_transient",
            bucketName = "Network Stream",
            path = trimmedUrl,
            isSampleStream = true
        )
        playerEngine.setFallbackStreamQualities(listOf(directQuality))
        playerEngine.applyMaxVideoResolutionHeight(null)
        openVideoInPlayer(
            video = item,
            queue = listOf(item),
            overrideDecoder = overrideDecoder,
            streamQuality = directQuality
        )
    }

    fun toggleFavoriteStream(uriString: String) {
        _favoriteStreamUris.value = prefs.toggleFavoriteStream(uriString)
    }

    fun removeStreamFromHistory(uriString: String) {
        prefs.removeCustomStream(uriString)
        _customStreamEntries.value = prefs.getCustomStreams()
    }

    fun toggleVideoWatchedStatus(video: VideoItem) {
        val currentlyWatched = video.watchStatus == WatchStatus.WATCHED
        prefs.setExplicitWatched(video.uri, !currentlyWatched)
        refreshSavedMetadataOnItems()
    }

    fun renameVideo(
        video: VideoItem,
        newTitle: String,
        onNeedIntentSender: ((IntentSender) -> Unit)? = null
    ) {
        val trimmed = newTitle.trim()
        if (trimmed.isBlank()) return
        val cleanTitle = trimmed.substringBeforeLast('.', trimmed).ifBlank { trimmed }
        prefs.setCustomVideoTitle(video.uri.toString(), cleanTitle)

        val ext = video.extension.ifBlank { "mp4" }
        val newDisplayName = if (trimmed.endsWith(".$ext", ignoreCase = true)) trimmed else "$cleanTitle.$ext"
        try {
            if (video.uri.scheme == "content") {
                val values = ContentValues().apply {
                    put(MediaStore.Video.Media.DISPLAY_NAME, newDisplayName)
                    put(MediaStore.Video.Media.TITLE, cleanTitle)
                }
                getApplication<Application>().contentResolver.update(video.uri, values, null, null)
            }
        } catch (secEx: SecurityException) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && secEx is RecoverableSecurityException) {
                onNeedIntentSender?.invoke(secEx.userAction.actionIntent.intentSender)
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && onNeedIntentSender != null) {
                try {
                    val pi = MediaStore.createWriteRequest(
                        getApplication<Application>().contentResolver,
                        listOf(video.uri)
                    )
                    onNeedIntentSender.invoke(pi.intentSender)
                } catch (_: Exception) {
                }
            }
        } catch (_: Exception) {
        }

        clearMultiSelection()
        refreshSavedMetadataOnItems()
        playerEngine.showGlassToast("Renamed to \"$cleanTitle\"")
    }

    fun deleteVideo(
        video: VideoItem,
        onNeedIntentSender: ((IntentSender) -> Unit)? = null
    ) {
        deleteVideos(listOf(video), onNeedIntentSender)
    }

    /**
     * Two-phase zero-jank optimistic removal:
     * Phase 1 (immediate, < 0.2ms on Main): mutates ONLY the active screen's video list so `animateItem()`
     * glides upward at locked 60-144fps with zero background-screen recompositions.
     * Phase 2 (deferred 300ms past the slide-up glide): updates Home folder counts/sizes, secondary lists,
     * lookup maps, and resume fallback without emitting a second update on the active screen.
     */
    private fun optimisticallyRemoveFromPublicLists(
        removedIdentifiers: Set<String>,
        closeIfSelectedFolderEmpty: Boolean = true
    ) {
        if (removedIdentifiers.isEmpty()) return
        lastSwipeRemovalElapsedMs = SystemClock.elapsedRealtime()
        fun isRemoved(video: VideoItem): Boolean {
            return video.uri.toString() in removedIdentifiers ||
                (video.path.isNotBlank() && video.path in removedIdentifiers)
        }

        val activeFolder = _selectedFolder.value
        if (activeFolder != null) {
            emptyFolderExitJob?.cancel()
            emptyFolderExitJob = null
            val remainingInFolder = activeFolder.videos.filterNot(::isRemoved)
            val removedFromActiveFolder = remainingInFolder.size != activeFolder.videos.size
            if (remainingInFolder.isNotEmpty()) {
                if (removedFromActiveFolder) {
                    _selectedFolder.value = activeFolder.copy(videos = remainingInFolder)
                }
            } else if (closeIfSelectedFolderEmpty) {
                _selectedFolder.value = null
            }
            if (!removedFromActiveFolder) {
                val remainingPublic = _allVideos.value.filterNot(::isRemoved)
                if (remainingPublic.size != _allVideos.value.size) {
                    _allVideos.value = remainingPublic
                }
            }
        } else {
            val remainingPublic = _allVideos.value.filterNot(::isRemoved)
            if (remainingPublic.size != _allVideos.value.size) {
                _allVideos.value = remainingPublic
            }
        }

        // Defer secondary Home/History/Search/Resume state updates until the ~280ms slide-up glide finishes
        pendingSecondaryRemovalIdentifiers.addAll(removedIdentifiers)
        deferredSecondaryPublicSyncJob?.cancel()
        deferredSecondaryPublicSyncJob = viewModelScope.launch {
            delay(300L)
            flushDeferredSecondaryPublicRemovals()
        }
    }

    private fun flushDeferredSecondaryPublicRemovals() {
        if (pendingSecondaryRemovalIdentifiers.isEmpty()) return
        val batch = pendingSecondaryRemovalIdentifiers.toSet()
        pendingSecondaryRemovalIdentifiers.clear()
        fun isRemoved(video: VideoItem): Boolean {
            return video.uri.toString() in batch ||
                (video.path.isNotBlank() && video.path in batch)
        }

        val updatedRaw = _rawScannedVideos.value.filterNot(::isRemoved)
        if (updatedRaw.size != _rawScannedVideos.value.size) {
            _rawScannedVideos.value = updatedRaw
        }
        val remainingPublic = _allVideos.value.filterNot(::isRemoved)
        if (remainingPublic.size != _allVideos.value.size) {
            _allVideos.value = remainingPublic
        }

        val updatedFolders = _folders.value.mapNotNull { folder ->
            val remaining = folder.videos.filterNot(::isRemoved)
            when {
                remaining.isEmpty() -> null
                remaining.size == folder.videos.size -> folder
                else -> folder.copy(videos = remaining)
            }
        }
        if (updatedFolders != _folders.value) {
            _folders.value = updatedFolders
        }

        val updatedDiscovered = _allDiscoveredFolders.value.mapNotNull { folder ->
            val remaining = folder.videos.filterNot(::isRemoved)
            when {
                remaining.isEmpty() -> null
                remaining.size == folder.videos.size -> folder
                else -> folder.copy(videos = remaining)
            }
        }
        if (updatedDiscovered != _allDiscoveredFolders.value) {
            _allDiscoveredFolders.value = updatedDiscovered
        }

        // Keep O(1) folder lookup maps in sync without hitting disk
        val byBucket = HashMap<String, List<VideoItem>>(updatedFolders.size)
        val byParent = HashMap<String, List<VideoItem>>(updatedFolders.size)
        val byName = HashMap<String, List<VideoItem>>(updatedFolders.size)
        updatedFolders.forEach { folder ->
            val folderVideos = folder.videos
            if (folder.bucketId.isNotBlank()) {
                byBucket[folder.bucketId] = folderVideos
            }
            val normalizedFolderPath = folder.path.trim().trimEnd('/').lowercase(Locale.US)
            if (normalizedFolderPath.isNotBlank()) {
                byParent[normalizedFolderPath] = folderVideos
            }
            val normalizedName = folder.name.trim().lowercase(Locale.US)
            if (normalizedName.isNotBlank() && !byName.containsKey(normalizedName)) {
                byName[normalizedName] = folderVideos
            }
        }
        folderVideosByBucketId = byBucket
        folderVideosByParentPath = byParent
        folderVideosByName = byName

        _lastPlayedVideo.value?.let { currentLast ->
            if (isRemoved(currentLast)) {
                val nextLast = remainingPublic
                    .asSequence()
                    .filter { !it.isSampleStream && !OnyxVaultHeaderLock.isVaultPath(it.uri.toString()) }
                    .filter { it.lastPlayedTimestamp > 0L }
                    .maxByOrNull { it.lastPlayedTimestamp }
                _lastPlayedVideo.value = nextLast ?: if (suppressUnwatchedResumeFallback) null else remainingPublic.firstOrNull()
            }
        }
    }

    /**
     * Two-phase zero-jank watch-history patch:
     * Updates ONLY `_allVideos` immediately (feeding HistoryScreen), then patches `_rawScannedVideos`,
     * `_folders`, and `_selectedFolder` 300ms later once the upward glide finishes.
     */
    private fun optimisticallyUpdateVideoHistoryFields(
        uriString: String,
        lastPositionMs: Long,
        watchCount: Int,
        lastPlayedTimestamp: Long,
        explicitWatched: Boolean?
    ) {
        lastSwipeRemovalElapsedMs = SystemClock.elapsedRealtime()
        fun patch(video: VideoItem): VideoItem {
            return if (video.uri.toString() == uriString) {
                video.copy(
                    lastPositionMs = lastPositionMs,
                    watchCount = watchCount,
                    lastPlayedTimestamp = lastPlayedTimestamp,
                    explicitWatched = explicitWatched
                )
            } else {
                video
            }
        }

        _allVideos.value = _allVideos.value.map(::patch)

        pendingSecondaryHistoryPatches[uriString] = SavedVideoProgress(
            uriString = uriString,
            positionMs = lastPositionMs,
            durationMs = 0L,
            watchCount = watchCount,
            lastPlayedTimestamp = lastPlayedTimestamp,
            explicitWatched = explicitWatched
        )
        deferredSecondaryHistorySyncJob?.cancel()
        deferredSecondaryHistorySyncJob = viewModelScope.launch {
            delay(300L)
            flushDeferredSecondaryHistoryPatches()
        }
    }

    private fun flushDeferredSecondaryHistoryPatches() {
        if (pendingSecondaryHistoryPatches.isEmpty()) return
        val patchMap = pendingSecondaryHistoryPatches.toMap()
        pendingSecondaryHistoryPatches.clear()
        fun patch(video: VideoItem): VideoItem {
            val p = patchMap[video.uri.toString()] ?: return video
            return video.copy(
                lastPositionMs = p.positionMs,
                watchCount = p.watchCount,
                lastPlayedTimestamp = p.lastPlayedTimestamp,
                explicitWatched = p.explicitWatched
            )
        }

        _rawScannedVideos.value = _rawScannedVideos.value.map(::patch)
        _folders.value = _folders.value.map { folder ->
            if (folder.videos.any { it.uri.toString() in patchMap }) {
                folder.copy(videos = folder.videos.map(::patch))
            } else {
                folder
            }
        }
        _selectedFolder.value?.let { selected ->
            if (selected.videos.any { it.uri.toString() in patchMap }) {
                _selectedFolder.value = selected.copy(videos = selected.videos.map(::patch))
            }
        }
    }

    /**
     * Point 5B: Single-Confirmation Instant Delete (Zero OS Secondary Popup):
     * Immediately removes the deleted video(s) from _rawScannedVideos, _allVideos, and _folders and clears selection mode (< 1ms on Main),
     * then offloads SharedPreferences updates, thumbnail eviction, and file deletion completely to Dispatchers.IO.
     */
    fun deleteVideos(
        videos: List<VideoItem>,
        onNeedIntentSender: ((IntentSender) -> Unit)? = null
    ) {
        if (videos.isEmpty()) return
        val app = getApplication<Application>()
        val resolver = app.contentResolver

        // 1. Instant optimistic UI dismissal on Main (zero prefs/disk/Binder I/O)
        val deletedUriSet = videos.map { it.uri }.toSet()
        val deletedIdentifiers = buildSet {
            videos.forEach { video ->
                add(video.uri.toString())
                if (video.path.isNotBlank()) add(video.path)
            }
        }
        val activeEngineUri = playerEngine.currentVideo.value?.uri
        if (activeEngineUri != null && activeEngineUri in deletedUriSet) {
            playerEngine.stopAndClearCurrentVideo()
        }
        clearMultiSelection()
        optimisticallyRemoveFromPublicLists(deletedIdentifiers, closeIfSelectedFolderEmpty = true)
        playerEngine.showGlassToast(
            if (videos.size == 1) "Deleted \"${videos.first().title}\""
            else "Deleted ${videos.size} videos"
        )

        // 2. Offload prefs writes, thumbnail cache eviction, and disk/MediaStore deletion to Dispatchers.IO
        viewModelScope.launch(Dispatchers.IO) {
            videos.forEach { video ->
                val uriStr = video.uri.toString()
                prefs.markVideoDeleted(uriStr)
                if (video.path.isNotBlank()) {
                    prefs.markVideoDeleted(video.path)
                }
                prefs.removeVideoFromHistory(uriStr)
                com.example.data.OnyxThumbnailLoader.evictVideo(video)
                com.example.data.VideoThumbnailCache.evict(uriStr, video.id)
            }
            if (prefs.lastPublicLocalVideoUri in deletedIdentifiers) {
                prefs.lastPublicLocalVideoUri = null
            }

            val hasAllFilesAccess = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && Environment.isExternalStorageManager()
            val failedContentUris = mutableListOf<Uri>()
            var firstRecoverableSender: IntentSender? = null
            val scannedPaths = mutableListOf<String>()

            videos.forEach { video ->
                val resolvedPath = video.path.ifBlank {
                    resolveRealPathFromContentUri(app, video.uri).orEmpty()
                }
                var deletedDirectlyFromDisk = false
                if (resolvedPath.isNotBlank()) {
                    try {
                        val file = File(resolvedPath)
                        if (file.exists()) {
                            deletedDirectlyFromDisk = file.delete()
                        }
                        scannedPaths.add(resolvedPath)
                    } catch (_: Exception) {
                    }
                }

                try {
                    if (video.uri.scheme == "content") {
                        val deletedRows = resolver.delete(video.uri, null, null)
                        if (deletedRows == 0 && !deletedDirectlyFromDisk && !hasAllFilesAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            failedContentUris.add(video.uri)
                        }
                    }
                } catch (secEx: SecurityException) {
                    if (!deletedDirectlyFromDisk && !hasAllFilesAccess) {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                            failedContentUris.add(video.uri)
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && secEx is RecoverableSecurityException) {
                            if (firstRecoverableSender == null) {
                                firstRecoverableSender = secEx.userAction.actionIntent.intentSender
                            }
                        }
                    }
                } catch (_: Exception) {
                }
            }

            if (scannedPaths.isNotEmpty()) {
                try {
                    MediaScannerConnection.scanFile(
                        app,
                        scannedPaths.toTypedArray(),
                        null,
                        null
                    )
                } catch (_: Exception) {
                }
            }

            if (!hasAllFilesAccess && (failedContentUris.isNotEmpty() || firstRecoverableSender != null) && onNeedIntentSender != null) {
                withContext(Dispatchers.Main) {
                    if (failedContentUris.isNotEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        try {
                            val pi = MediaStore.createDeleteRequest(resolver, failedContentUris)
                            onNeedIntentSender.invoke(pi.intentSender)
                        } catch (_: Exception) {
                        }
                    } else if (firstRecoverableSender != null) {
                        onNeedIntentSender.invoke(firstRecoverableSender!!)
                    }
                }
            }
        }
    }

    fun removeVideoFromWatchHistory(video: VideoItem) {
        val uriStr = video.uri.toString()
        optimisticallyUpdateVideoHistoryFields(
            uriString = uriStr,
            lastPositionMs = 0L,
            watchCount = 0,
            lastPlayedTimestamp = 0L,
            explicitWatched = null
        )
        playerEngine.showGlassToast("Removed from History")
        viewModelScope.launch(Dispatchers.IO) {
            prefs.removeVideoFromHistory(uriStr)
        }
    }

    fun removeVideoFromWatchHistoryWithSnapshot(video: VideoItem): SavedVideoProgress? {
        val uriStr = video.uri.toString()
        val snapshot = SavedVideoProgress(
            uriString = uriStr,
            positionMs = video.lastPositionMs,
            durationMs = video.durationMs,
            watchCount = video.watchCount.coerceAtLeast(1),
            lastPlayedTimestamp = video.lastPlayedTimestamp.takeIf { it > 0L } ?: System.currentTimeMillis(),
            explicitWatched = video.explicitWatched,
            displayName = video.displayName,
            title = video.title,
            sizeBytes = video.sizeBytes
        )
        optimisticallyUpdateVideoHistoryFields(
            uriString = uriStr,
            lastPositionMs = 0L,
            watchCount = 0,
            lastPlayedTimestamp = 0L,
            explicitWatched = null
        )
        viewModelScope.launch(Dispatchers.IO) {
            prefs.removeVideoFromHistory(uriStr)
        }
        return snapshot
    }

    fun restoreVideoWatchHistorySnapshot(snapshot: SavedVideoProgress) {
        optimisticallyUpdateVideoHistoryFields(
            uriString = snapshot.uriString,
            lastPositionMs = snapshot.positionMs,
            watchCount = snapshot.watchCount,
            lastPlayedTimestamp = snapshot.lastPlayedTimestamp,
            explicitWatched = snapshot.explicitWatched
        )
        viewModelScope.launch(Dispatchers.IO) {
            prefs.restoreVideoProgressSnapshot(snapshot)
        }
    }

    fun clearWatchHistory() {
        prefs.clearWatchHistory()
        refreshSavedMetadataOnItems()
        playerEngine.showGlassToast("Watch History & Positions Cleared")
    }

    fun toggleBackgroundPlay() {
        if (_isPlayingFromVault.value) {
            _isBackgroundPlayEnabled.value = false
            OnyxMediaSessionBridge.setBackgroundPlayEnabled(false)
            OnyxMediaSessionBridge.stopSessionService(
                context = getApplication(),
                owner = playerEngine,
                clearActivePlayer = false
            )
            playerEngine.showGlassToast("Background play disabled for Private Vault", isCritical = true)
            return
        }
        val next = !_isBackgroundPlayEnabled.value
        _isBackgroundPlayEnabled.value = next
        OnyxMediaSessionBridge.setBackgroundPlayEnabled(next)
        if (_globalSettings.value.rememberState.backgroundPlay) {
            prefs.backgroundPlayEnabled = next
        }
        if (next && playerEngine.currentVideo.value != null) {
            OnyxMediaSessionBridge.ensureServiceConnected(getApplication())
        } else if (!next && !playerEngine.isMusicOnlyMode.value && !_isCustomPopupActive.value) {
            OnyxMediaSessionBridge.stopSessionService(
                context = getApplication(),
                owner = playerEngine,
                clearActivePlayer = false
            )
        }
        playerEngine.showGlassToast(
            if (next) "Background Audio Play: ON" else "Background Audio Play: OFF"
        )
    }

    fun reopenActiveBackgroundPlayerIfPresent() {
        if (_isPlayingFromVault.value || _isExternalIntentSession.value) return
        if (playerEngine.currentVideo.value != null) {
            closeDedicatedSystemPipIfActive(pausePlayback = false)
            dismissCustomResizablePopup(restoreToFullscreen = false, pauseIfConfigured = false)
            _isInAppPipActive.value = false
            _isPlayerFullScreenOpen.value = true
        }
    }

    fun toggleNightMode() {
        val next = !_isNightModeEnabled.value
        _isNightModeEnabled.value = next
        if (_globalSettings.value.rememberState.nightMode) {
            prefs.nightModeEnabled = next
        }
        playerEngine.showGlassToast(
            if (next) "Eye-Care Night Mode: ON" else "Eye-Care Night Mode: OFF"
        )
    }

    fun setDoubleTapSkipSeconds(seconds: Int) {
        _doubleTapSkipSec.value = seconds
        updateGestureConfig { it.copy(doubleTapSkipSec = seconds) }
        playerEngine.showGlassToast("Double-Tap Skip: ${seconds}s")
    }

    fun setVirtualBrightness(value: Float) {
        val clamped = value.coerceIn(0f, 1.0f)
        _virtualBrightness.value = clamped
        if (_globalSettings.value.rememberState.screenBrightness) {
            prefs.virtualBrightness = clamped
        }
    }

    fun togglePinnedRibbonItem(item: QuickActionItem) {
        val current = _pinnedRibbonItems.value.toMutableList()
        if (current.contains(item)) {
            if (current.size > 1) current.remove(item)
        } else {
            current.add(item)
        }
        _pinnedRibbonItems.value = current
        prefs.pinnedRibbonIds = current.map { it.id }
    }

    fun movePinnedRibbonItem(item: QuickActionItem, direction: Int) {
        val current = _pinnedRibbonItems.value.toMutableList()
        val idx = current.indexOf(item)
        if (idx == -1) return
        val newIdx = (idx + direction).coerceIn(0, current.lastIndex)
        if (newIdx == idx) return
        val removed = current.removeAt(idx)
        current.add(newIdx, removed)
        _pinnedRibbonItems.value = current
        prefs.pinnedRibbonIds = current.map { it.id }
    }

    fun reorderPinnedRibbonItems(fromIndex: Int, toIndex: Int) {
        val current = _pinnedRibbonItems.value.toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val moved = current.removeAt(fromIndex)
        current.add(toIndex, moved)
        _pinnedRibbonItems.value = current
        prefs.pinnedRibbonIds = current.map { it.id }
    }

    fun swapOrMoveHudSlotToSlot(fromSlot: HudSlotPosition, toSlot: HudSlotPosition) {
        if (fromSlot == toSlot) return
        val currentMap = _hudSlotAssignments.value.toMutableMap()
        val fromItem = currentMap[fromSlot] ?: return
        val toItem = currentMap[toSlot]
        currentMap[toSlot] = fromItem
        currentMap[fromSlot] = toItem
        _hudSlotAssignments.value = currentMap
        prefs.saveHudSlotAssignments(currentMap)
        playerEngine.showGlassToast("Placed ${fromItem.label} on HUD")
    }

    fun removeHudSlotToRibbon(slot: HudSlotPosition) {
        val currentMap = _hudSlotAssignments.value.toMutableMap()
        val removedItem = currentMap[slot] ?: return
        currentMap[slot] = null
        _hudSlotAssignments.value = currentMap
        prefs.saveHudSlotAssignments(currentMap)

        val currentRibbon = _pinnedRibbonItems.value.toMutableList()
        if (!currentRibbon.contains(removedItem)) {
            currentRibbon.add(0, removedItem)
            _pinnedRibbonItems.value = currentRibbon
            prefs.pinnedRibbonIds = currentRibbon.map { it.id }
        }
        playerEngine.showGlassToast("Moved ${removedItem.label} to Quick Ribbon")
    }

    fun assignRibbonItemToHudSlot(item: QuickActionItem, targetSlot: HudSlotPosition? = null) {
        val currentMap = _hudSlotAssignments.value.toMutableMap()
        val slotToUse = targetSlot ?: HudSlotPosition.entries.firstOrNull { currentMap[it] == null }
        if (slotToUse == null) {
            playerEngine.showGlassToast("All HUD slots are filled — tap (-) on a HUD icon first")
            return
        }
        val previousItemInSlot = currentMap[slotToUse]
        // If item was already in another HUD slot, clear that slot
        HudSlotPosition.entries.forEach { pos ->
            if (currentMap[pos] == item) {
                currentMap[pos] = null
            }
        }
        currentMap[slotToUse] = item
        _hudSlotAssignments.value = currentMap
        prefs.saveHudSlotAssignments(currentMap)

        val currentRibbon = _pinnedRibbonItems.value.toMutableList()
        currentRibbon.remove(item)
        if (previousItemInSlot != null && !currentRibbon.contains(previousItemInSlot)) {
            currentRibbon.add(0, previousItemInSlot)
        }
        _pinnedRibbonItems.value = currentRibbon
        prefs.pinnedRibbonIds = currentRibbon.map { it.id }
        playerEngine.showGlassToast("Placed ${item.label} on HUD")
    }

    fun applyHudSlotAssignments(
        newAssignments: Map<HudSlotPosition, QuickActionItem?>,
        newRibbonOrder: List<QuickActionItem>? = null
    ) {
        val previousAssignments = _hudSlotAssignments.value
        _hudSlotAssignments.value = newAssignments
        prefs.saveHudSlotAssignments(newAssignments)

        val activeHudItems = newAssignments.values.filterNotNull().toSet()
        val baseRibbon = (newRibbonOrder ?: _pinnedRibbonItems.value)
            .filter { it != QuickActionItem.DECODER_BADGE && it !in activeHudItems }
            .distinct()
            .toMutableList()
        // Add any item that was removed from the HUD back to the ribbon if not already present
        previousAssignments.values.filterNotNull().forEach { oldHudItem ->
            if (oldHudItem != QuickActionItem.DECODER_BADGE && oldHudItem !in activeHudItems && !baseRibbon.contains(oldHudItem)) {
                baseRibbon.add(oldHudItem)
            }
        }
        // Ensure every remaining non-HUD tool exists cleanly in ribbonOrder
        QuickActionItem.entries.forEach { tool ->
            if (tool != QuickActionItem.DECODER_BADGE && tool !in activeHudItems && !baseRibbon.contains(tool)) {
                baseRibbon.add(tool)
            }
        }
        _pinnedRibbonItems.value = baseRibbon
        prefs.pinnedRibbonIds = baseRibbon.map { it.id }
    }

    fun resetHudSlotsToDefault() {
        val defaultMap = HudSlotPosition.entries.associateWith { it.defaultItem }
        _hudSlotAssignments.value = defaultMap
        prefs.saveHudSlotAssignments(defaultMap)

        val defaultHudSet = defaultMap.values.filterNotNull().toSet()
        val defaultRibbon = QuickActionItem.entries
            .filter { it != QuickActionItem.DECODER_BADGE && it !in defaultHudSet }
        _pinnedRibbonItems.value = defaultRibbon
        prefs.pinnedRibbonIds = defaultRibbon.map { it.id }
    }

    // ========================================================================
    // SPEC 7: PRIVATE FOLDER VAULT ACTIONS (.onyx_vault STORAGE & SMART LOCK)
    // ========================================================================

    fun setupOrUpdateVaultPin(newPin: String, recoveryPhrase: String = "") {
        if (newPin.length != 4) return
        prefs.setVaultPin(newPin, recoveryPhrase)
        _isVaultPinConfigured.value = true
        _isVaultUnlocked.value = true
    }

    fun attemptUnlockVaultWithPin(pin: String): Boolean {
        val matched = prefs.verifyVaultPin(pin)
        if (matched) {
            _isVaultUnlocked.value = true
        }
        return matched
    }

    fun attemptUnlockVaultWithRecovery(phrase: String): Boolean {
        val matched = prefs.verifyVaultRecoveryPhrase(phrase)
        if (matched) {
            _isVaultUnlocked.value = true
        }
        return matched
    }

    fun lockVaultImmediately() {
        com.example.data.OnyxThumbnailLoader.clearVaultMemoryCache()
        _isVaultUnlocked.value = false
        _isPlayingFromVault.value = false
        val currentPlayingUri = playerEngine.currentVideo.value?.uri?.toString()
        if (currentPlayingUri != null && (currentPlayingUri in _lockedVaultUris.value || OnyxVaultHeaderLock.isVaultPath(currentPlayingUri))) {
            playerEngine.pause()
        }
    }

    fun moveVideosToPrivateVault(
        uris: Collection<String>,
        onNeedIntentSender: ((IntentSender) -> Unit)? = null
    ) {
        if (uris.isEmpty()) return
        val app = getApplication<Application>()

        // Android 11+ (API 30+): Instant 0-byte same-volume Vault move + 4 KB header lock
        // requires All Files Access. Never silently start a giant copy or hide items before locking.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
            _showVaultAllFilesAccessDialog.value = true
            return
        }

        val uriSet = uris.toSet()
        val matchedVideos = _rawScannedVideos.value.filter { it.uri.toString() in uriSet }.ifEmpty {
            _allVideos.value.filter { it.uri.toString() in uriSet }
        }
        if (matchedVideos.isEmpty()) return
        clearMultiSelection()

        val optimisticIds = buildSet(matchedVideos.size * 2) {
            matchedVideos.forEach { video ->
                add(video.uri.toString())
                if (video.path.isNotBlank()) add(video.path)
            }
        }
        val activeUriNow = playerEngine.currentVideo.value?.uri?.toString()
        if (activeUriNow != null && activeUriNow in optimisticIds && !_isVaultUnlocked.value) {
            playerEngine.stopAndClearCurrentVideo()
        }
        val actionStartMs = SystemClock.elapsedRealtime()
        val selectedFolderBucketBeforeLock = _selectedFolder.value?.bucketId
        // Instant optimistic removal on Main so LazyColumn's animateItem() glides smoothly with zero bounce
        optimisticallyRemoveFromPublicLists(optimisticIds, closeIfSelectedFolderEmpty = true)

        val thresholdSecSnapshot = _globalSettings.value.newTagPeriod.durationSeconds
        val sortFieldSnapshot = _sortField.value
        val sortOrderSnapshot = _sortOrder.value

        viewModelScope.launch(Dispatchers.IO) {
            val primaryVaultDir = OnyxVaultHeaderLock.ensurePrimaryVaultDir()
            val succeededIdentifiers = mutableListOf<String>()
            val succeededVideos = mutableListOf<VideoItem>()
            val movedOriginalPaths = mutableListOf<String>()
            val newVaultItems = mutableListOf<VideoItem>()
            var failureMessage: String? = null

            matchedVideos.forEach { video ->
                val uriStr = video.uri.toString()
                val originalFilePath = video.path.ifBlank {
                    resolveRealPathFromContentUri(app, video.uri).orEmpty()
                }
                val srcFile = originalFilePath.takeIf { it.isNotBlank() }?.let { File(it) }
                if (srcFile == null || !srcFile.exists() || !srcFile.isFile) {
                    if (failureMessage == null) {
                        failureMessage = "Could not locate \"${video.title}\" on storage"
                    }
                    return@forEach
                }

                val capturedLastModifiedMs = srcFile.lastModified()
                    .takeIf { it > 0L }
                    ?: (video.dateModifiedSec * 1000L)
                val expectedSizeBytes = srcFile.length().takeIf { it > 0L } ?: video.sizeBytes
                val vaultId = UUID.randomUUID().toString()
                val targetOxvFile = File(
                    primaryVaultDir,
                    "$vaultId${OnyxVaultHeaderLock.VAULT_FILE_EXTENSION}"
                )

                var lockedOk = false
                var usedCrossVolumeCopy = false

                // 1. Atomic same-volume move (<0.1s, 0 extra bytes) + 4 KB in-place header lock
                val movedAtomically = try {
                    srcFile.renameTo(targetOxvFile) && targetOxvFile.exists()
                } catch (_: Exception) {
                    false
                }

                if (movedAtomically) {
                    try {
                        OnyxVaultHeaderLock.toggleHeaderLockInPlace(targetOxvFile, vaultId)
                        lockedOk = true
                    } catch (_: Throwable) {
                        // Roll back atomically so no file is ever corrupted or lost
                        try {
                            targetOxvFile.renameTo(srcFile)
                        } catch (_: Throwable) {
                        }
                        if (failureMessage == null) {
                            failureMessage = "Could not lock \"${video.title}\" safely"
                        }
                    }
                } else {
                    // 2. Cross-volume fallback (only when source is on a removable SD card)
                    val requiredBytes = expectedSizeBytes + (512L * 1024L * 1024L)
                    val availableBytes = try {
                        StatFs(primaryVaultDir.absolutePath).availableBytes
                    } catch (_: Exception) {
                        0L
                    }
                    if (availableBytes < requiredBytes) {
                        if (failureMessage == null) {
                            failureMessage = "Not enough free space to lock \"${video.title}\" from external storage (need ${formatFileSize(requiredBytes)})"
                        }
                    } else {
                        val tmpFile = File(primaryVaultDir, "$vaultId.tmp")
                        try {
                            var copiedBytes = 0L
                            FileInputStream(srcFile).use { input ->
                                FileOutputStream(tmpFile).use { output ->
                                    val buf = ByteArray(128 * 1024)
                                    while (true) {
                                        yield()
                                        val read = input.read(buf)
                                        if (read <= 0) break
                                        output.write(buf, 0, read)
                                        copiedBytes += read
                                    }
                                    output.flush()
                                    output.fd.sync()
                                }
                            }
                            if (copiedBytes > 0L && tmpFile.renameTo(targetOxvFile) && targetOxvFile.exists()) {
                                try {
                                    OnyxVaultHeaderLock.toggleHeaderLockInPlace(targetOxvFile, vaultId)
                                    lockedOk = true
                                    usedCrossVolumeCopy = true
                                } catch (_: Throwable) {
                                    try {
                                        targetOxvFile.delete()
                                    } catch (_: Throwable) {
                                    }
                                    if (failureMessage == null) {
                                        failureMessage = "Could not header-lock \"${video.title}\""
                                    }
                                }
                            } else if (failureMessage == null) {
                                failureMessage = "Could not copy \"${video.title}\" to Vault"
                            }
                        } catch (ce: CancellationException) {
                            throw ce
                        } catch (_: Throwable) {
                            if (failureMessage == null) {
                                failureMessage = "Could not move \"${video.title}\" to Vault"
                            }
                        } finally {
                            if (tmpFile.exists()) {
                                try {
                                    tmpFile.delete()
                                } catch (_: Exception) {
                                }
                            }
                        }
                    }
                }

                if (!lockedOk || !targetOxvFile.exists()) {
                    return@forEach
                }

                if (capturedLastModifiedMs > 0L) {
                    try {
                        targetOxvFile.setLastModified(capturedLastModifiedMs)
                    } catch (_: Exception) {
                    }
                }

                // Register header lock in memory immediately before saving metadata & updating UI
                OnyxVaultHeaderLock.registerLockedFile(targetOxvFile.absolutePath, vaultId)

                val entry = VaultMediaEntry(
                    originalUriString = uriStr,
                    originalFileName = video.displayName,
                    originalPath = originalFilePath,
                    originalBucketId = video.bucketId,
                    originalBucketName = video.bucketName,
                    vaultFilePath = targetOxvFile.absolutePath,
                    title = video.title,
                    durationMs = video.durationMs,
                    sizeBytes = expectedSizeBytes,
                    width = video.width,
                    height = video.height,
                    dateAddedSec = video.dateAddedSec,
                    dateModifiedSec = video.dateModifiedSec,
                    originalLastModifiedMs = capturedLastModifiedMs,
                    mimeType = video.mimeType,
                    isHeaderLocked = true,
                    id = vaultId
                )
                prefs.addVaultMediaEntry(entry)

                // Delete original only after cross-volume copy + header lock succeeded
                if (usedCrossVolumeCopy && srcFile.exists()) {
                    try {
                        srcFile.delete()
                    } catch (_: Exception) {
                    }
                }

                // Evict public thumbnails & remove old entry from MediaStore so it vanishes from Gallery & Home
                com.example.data.OnyxThumbnailLoader.evictVideo(video)
                movedOriginalPaths.add(originalFilePath)
                try {
                    if (video.uri.scheme == "content") {
                        app.contentResolver.delete(video.uri, null, null)
                    }
                } catch (_: Exception) {
                }
                try {
                    app.contentResolver.delete(
                        MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                        "${MediaStore.MediaColumns.DATA}=?",
                        arrayOf(originalFilePath)
                    )
                } catch (_: Exception) {
                }

                succeededIdentifiers.add(uriStr)
                if (originalFilePath.isNotBlank()) {
                    succeededIdentifiers.add(originalFilePath)
                }
                succeededVideos.add(video)

                val playUri = Uri.fromFile(targetOxvFile)
                val uniqueIdentity = entry.vaultFilePath
                var stableHash = -3750763034362895579L
                for (ch in uniqueIdentity) {
                    stableHash = (stableHash xor ch.code.toLong()) * 1099511628211L
                }
                val stableVaultId = (stableHash and Long.MAX_VALUE).coerceAtLeast(1_000_000_000L)
                val effectiveModifiedSec = targetOxvFile.lastModified().takeIf { it > 0L }?.div(1000L)
                    ?: entry.dateModifiedSec.takeIf { it > 0L }
                    ?: entry.dateAddedSec
                val saved = prefs.getVideoProgress(entry.originalUriString)
                    ?: prefs.getVideoProgress(playUri.toString())
                newVaultItems.add(
                    VideoItem(
                        id = stableVaultId,
                        uri = playUri,
                        title = entry.title,
                        displayName = entry.originalFileName,
                        durationMs = entry.durationMs,
                        sizeBytes = entry.sizeBytes,
                        dateAddedSec = entry.dateAddedSec,
                        dateModifiedSec = effectiveModifiedSec,
                        width = entry.width,
                        height = entry.height,
                        frameRate = 60f,
                        bucketId = entry.originalBucketId,
                        bucketName = entry.originalBucketName,
                        path = entry.vaultFilePath,
                        mimeType = entry.mimeType,
                        lastPositionMs = saved?.positionMs ?: 0L,
                        watchCount = saved?.watchCount ?: 0,
                        lastPlayedTimestamp = saved?.lastPlayedTimestamp ?: 0L,
                        isSampleStream = false,
                        explicitWatched = saved?.explicitWatched,
                        newThresholdSeconds = thresholdSecSnapshot
                    )
                )
            }

            if (movedOriginalPaths.isNotEmpty()) {
                try {
                    MediaScannerConnection.scanFile(
                        app,
                        movedOriginalPaths.toTypedArray(),
                        null,
                        null
                    )
                } catch (_: Exception) {
                }
            }

            val succeededSet = succeededIdentifiers.toSet()
            val updatedLocked = if (succeededIdentifiers.isNotEmpty()) {
                if (prefs.lastPublicLocalVideoUri in succeededSet) {
                    prefs.lastPublicLocalVideoUri = null
                }
                prefs.lockVideosInVault(succeededIdentifiers)
            } else {
                _lockedVaultUris.value
            }

            val succeededUriSet = succeededVideos.mapTo(HashSet(succeededVideos.size)) { it.uri.toString() }
            val failedVideos = matchedVideos.filter { it.uri.toString() !in succeededUriSet }

            // Let the active glide-up settle undisturbed when IO succeeds instantaneously (< 340ms);
            // roll back immediately without waiting if any video failed.
            if (failedVideos.isEmpty()) {
                val elapsedMs = SystemClock.elapsedRealtime() - actionStartMs
                val remainingGlideMs = 340L - elapsedMs
                if (remainingGlideMs > 0L) {
                    delay(remainingGlideMs)
                }
            }

            withContext(Dispatchers.Main) {
                if (succeededVideos.isNotEmpty()) {
                    _rawScannedVideos.value = _rawScannedVideos.value.filterNot { video ->
                        video.uri.toString() in succeededSet ||
                            (video.path.isNotBlank() && video.path in succeededSet)
                    }
                    _lockedVaultUris.value = updatedLocked
                    if (newVaultItems.isNotEmpty()) {
                        val combinedVault = (_vaultVideos.value + newVaultItems).distinctBy { it.uri.toString() }
                        _vaultVideos.value = scanner.sortVideos(combinedVault, sortFieldSnapshot, sortOrderSnapshot)
                    }
                }
                if (failedVideos.isNotEmpty()) {
                    failedVideos.forEach { failed ->
                        pendingSecondaryRemovalIdentifiers.remove(failed.uri.toString())
                        if (failed.path.isNotBlank()) {
                            pendingSecondaryRemovalIdentifiers.remove(failed.path)
                        }
                    }
                    val restoredRaw = (_rawScannedVideos.value + failedVideos)
                        .distinctBy { it.uri.toString() }
                    _rawScannedVideos.value = restoredRaw
                    applySortingAndGrouping(restoredRaw)
                    if (selectedFolderBucketBeforeLock != null && _selectedFolder.value == null) {
                        val restoredFolder = _folders.value.firstOrNull { it.bucketId == selectedFolderBucketBeforeLock }
                        if (restoredFolder != null) {
                            _selectedFolder.value = restoredFolder
                        }
                    }
                }
                if (failureMessage != null) {
                    playerEngine.showGlassToast(failureMessage!!, isCritical = true)
                }
            }
        }
    }

    private fun resolveCollisionFreeDestinationFile(targetOriginalPath: String): File {
        val base = File(targetOriginalPath)
        if (!base.exists()) return base
        val parent = base.parentFile
        val name = base.name
        val dotIdx = name.lastIndexOf('.')
        val stem = if (dotIdx > 0) name.substring(0, dotIdx) else name
        val ext = if (dotIdx > 0) name.substring(dotIdx) else ""
        var index = 1
        while (index < 10_000) {
            val candidate = if (parent != null) {
                File(parent, "$stem ($index)$ext")
            } else {
                File("$stem ($index)$ext")
            }
            if (!candidate.exists()) return candidate
            index++
        }
        val fallbackName = "${stem}_${System.currentTimeMillis()}$ext"
        return if (parent != null) File(parent, fallbackName) else File(fallbackName)
    }

    /**
     * Point 3A & Spec 4 — Vault Part B: Restore Videos ONLY to Their Original Folder & Restore Original File Timestamp.
     * Supports both v2 header-locked `.OnyxVault/<uuid>.oxv` files (instant 0-byte unscramble + renameTo)
     * and legacy v1.2.0 `context.filesDir/.onyx_vault/<uuid>.bin` files with 100% backward compatibility.
     */
    fun restoreVideosFromPrivateVault(uris: Collection<String>) {
        if (uris.isEmpty()) return
        val app = getApplication<Application>()
        val actionStartMs = SystemClock.elapsedRealtime()
        lastSwipeRemovalElapsedMs = actionStartMs

        val targetKeySet = uris.toSet()
        val matchedVaultVideos = _vaultVideos.value.filter { video ->
            video.uri.toString() in targetKeySet ||
                (video.path.isNotBlank() && video.path in targetKeySet)
        }
        val sortFieldSnapshot = _sortField.value
        val sortOrderSnapshot = _sortOrder.value

        // Instant optimistic removal on Main so Vault LazyColumn's animateItem() glides smoothly with zero delay
        if (matchedVaultVideos.isNotEmpty()) {
            val matchedUris = matchedVaultVideos.mapTo(HashSet(matchedVaultVideos.size)) { it.uri.toString() }
            _vaultVideos.value = _vaultVideos.value.filterNot { it.uri.toString() in matchedUris }
        }

        viewModelScope.launch(Dispatchers.IO) {
            val allVaultEntries = prefs.getVaultMediaEntries()
            val urisToUnlock = mutableListOf<String>()
            val restoredVaultTargetKeys = mutableSetOf<String>()
            val failedVaultTargetKeys = mutableSetOf<String>()
            val restoredEntriesByPath = mutableMapOf<String, VaultMediaEntry>()
            val restoredPathsToScan = mutableListOf<String>()
            val restoredMimesToScan = mutableListOf<String>()
            var restoredCount = 0
            var failedCount = 0

            uris.forEach { targetUriStr ->
                val matchedEntry = allVaultEntries.find { entry ->
                    entry.originalUriString == targetUriStr ||
                        entry.vaultFilePath == targetUriStr ||
                        (entry.vaultFilePath.isNotBlank() && Uri.fromFile(File(entry.vaultFilePath)).toString() == targetUriStr)
                }
                if (matchedEntry == null) {
                    urisToUnlock.add(targetUriStr)
                    restoredVaultTargetKeys.add(targetUriStr)
                    return@forEach
                }

                val vaultFile = File(matchedEntry.vaultFilePath)
                val targetOriginalPath = matchedEntry.originalPath.takeIf {
                    it.isNotBlank() && !it.contains("/Movies/Onyx", ignoreCase = true) && !it.endsWith("/Onyx/${matchedEntry.originalFileName}", ignoreCase = true)
                } ?: run {
                    val safeFolder = matchedEntry.originalBucketName
                        .takeIf { it.isNotBlank() && !it.equals("Onyx", ignoreCase = true) }
                        ?: "Video"
                    "/storage/emulated/0/$safeFolder/${matchedEntry.originalFileName.ifBlank { "${matchedEntry.title}.mp4" }}"
                }

                val originalLastModMs = matchedEntry.originalLastModifiedMs.takeIf { it > 0L }
                    ?: (matchedEntry.dateModifiedSec.takeIf { it > 0L }?.times(1000L))
                    ?: (matchedEntry.dateAddedSec * 1000L)
                val originalModSec = (originalLastModMs / 1000L).coerceAtLeast(1L)
                val originalAddedSec = matchedEntry.dateAddedSec.takeIf { it > 0L } ?: originalModSec

                var itemRestoredOk = false
                var finalRestoredFile: File? = null

                if (matchedEntry.isHeaderLocked && vaultFile.exists() && OnyxVaultHeaderLock.isVaultPath(vaultFile.absolutePath)) {
                    // v2 header-locked `.oxv`: unscramble in place -> atomic renameTo -> rollback re-scramble on failure
                    val vaultId = matchedEntry.id.ifBlank { vaultFile.nameWithoutExtension }
                    val destOriginalFile = resolveCollisionFreeDestinationFile(targetOriginalPath)
                    var unscrambled = false
                    try {
                        destOriginalFile.parentFile?.mkdirs()
                        OnyxVaultHeaderLock.toggleHeaderLockInPlace(vaultFile, vaultId)
                        unscrambled = true
                        if (vaultFile.renameTo(destOriginalFile) && destOriginalFile.exists()) {
                            itemRestoredOk = true
                            finalRestoredFile = destOriginalFile
                            OnyxVaultHeaderLock.unregisterLockedFile(matchedEntry.vaultFilePath)
                        } else {
                            // Immediately re-scramble so Vault state stays 100% consistent
                            try {
                                OnyxVaultHeaderLock.toggleHeaderLockInPlace(vaultFile, vaultId)
                            } catch (_: Throwable) {
                            }
                            itemRestoredOk = false
                        }
                    } catch (_: Throwable) {
                        if (unscrambled && vaultFile.exists()) {
                            try {
                                OnyxVaultHeaderLock.toggleHeaderLockInPlace(vaultFile, vaultId)
                            } catch (_: Throwable) {
                            }
                        }
                        itemRestoredOk = false
                    }
                } else if (vaultFile.exists() && OnyxVaultHeaderLock.isVaultPath(vaultFile.absolutePath)) {
                    // Legacy v1.2.0 unscrambled `.onyx_vault/*.bin` restore path (100% backward compatible)
                    var restoredDirectly = false
                    val destOriginalFile = resolveCollisionFreeDestinationFile(targetOriginalPath)
                    try {
                        destOriginalFile.parentFile?.mkdirs()
                        if (vaultFile.renameTo(destOriginalFile) && destOriginalFile.exists()) {
                            restoredDirectly = true
                        } else {
                            FileInputStream(vaultFile).use { input ->
                                FileOutputStream(destOriginalFile).use { output ->
                                    input.copyTo(output, bufferSize = 64 * 1024)
                                    output.flush()
                                    restoredDirectly = true
                                }
                            }
                            if (restoredDirectly) {
                                vaultFile.delete()
                            }
                        }
                    } catch (_: Exception) {
                        restoredDirectly = false
                    }

                    if (!restoredDirectly) {
                        try {
                            val relativeFolder = extractRelativeFolderFromPath(
                                originalPath = targetOriginalPath,
                                fallbackBucketName = matchedEntry.originalBucketName
                            )
                            val values = ContentValues().apply {
                                put(MediaStore.Video.Media.DISPLAY_NAME, destOriginalFile.name)
                                put(MediaStore.Video.Media.TITLE, matchedEntry.title)
                                put(MediaStore.Video.Media.MIME_TYPE, matchedEntry.mimeType.ifBlank { "video/mp4" })
                                put(MediaStore.Video.Media.DATE_ADDED, originalAddedSec)
                                put(MediaStore.Video.Media.DATE_MODIFIED, originalModSec)
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && relativeFolder.isNotBlank()) {
                                    put(MediaStore.Video.Media.RELATIVE_PATH, relativeFolder)
                                    put(MediaStore.Video.Media.IS_PENDING, 1)
                                }
                            }
                            val resolver = app.contentResolver
                            val insertedUri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                            if (insertedUri != null) {
                                resolver.openOutputStream(insertedUri)?.use { out ->
                                    FileInputStream(vaultFile).use { input ->
                                        input.copyTo(out, bufferSize = 64 * 1024)
                                        out.flush()
                                    }
                                }
                                val doneValues = ContentValues().apply {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        put(MediaStore.Video.Media.IS_PENDING, 0)
                                    }
                                    put(MediaStore.Video.Media.DATE_ADDED, originalAddedSec)
                                    put(MediaStore.Video.Media.DATE_MODIFIED, originalModSec)
                                }
                                resolver.update(insertedUri, doneValues, null, null)
                                vaultFile.delete()
                                restoredDirectly = true
                            }
                        } catch (_: Exception) {
                        }
                    }
                    itemRestoredOk = restoredDirectly
                    if (restoredDirectly) {
                        finalRestoredFile = destOriginalFile
                    }
                } else {
                    // Vault file already missing on disk — clean up stale metadata entry
                    itemRestoredOk = true
                }

                if (!itemRestoredOk) {
                    failedCount++
                    failedVaultTargetKeys.add(targetUriStr)
                    if (matchedEntry.vaultFilePath.isNotBlank()) {
                        failedVaultTargetKeys.add(matchedEntry.vaultFilePath)
                        failedVaultTargetKeys.add(Uri.fromFile(File(matchedEntry.vaultFilePath)).toString())
                    }
                    return@forEach
                }

                restoredCount++
                urisToUnlock.add(targetUriStr)
                urisToUnlock.add(matchedEntry.originalUriString)
                if (matchedEntry.originalPath.isNotBlank()) {
                    urisToUnlock.add(matchedEntry.originalPath)
                }
                restoredVaultTargetKeys.add(targetUriStr)
                if (matchedEntry.vaultFilePath.isNotBlank()) {
                    restoredVaultTargetKeys.add(matchedEntry.vaultFilePath)
                    restoredVaultTargetKeys.add(Uri.fromFile(File(matchedEntry.vaultFilePath)).toString())
                }

                // Evict stale Vault/original thumbnail cache entries
                com.example.data.VideoThumbnailCache.evict(targetUriStr)
                if (matchedEntry.vaultFilePath.isNotBlank()) {
                    com.example.data.VideoThumbnailCache.evict(matchedEntry.vaultFilePath)
                    com.example.data.VideoThumbnailCache.evict(
                        Uri.fromFile(File(matchedEntry.vaultFilePath)).toString()
                    )
                }
                if (matchedEntry.originalUriString.isNotBlank()) {
                    com.example.data.VideoThumbnailCache.evict(matchedEntry.originalUriString)
                }
                if (matchedEntry.originalPath.isNotBlank()) {
                    com.example.data.VideoThumbnailCache.evict(matchedEntry.originalPath)
                }

                if (finalRestoredFile != null) {
                    if (finalRestoredFile.exists() && originalLastModMs > 0L) {
                        try {
                            finalRestoredFile.setLastModified(originalLastModMs)
                        } catch (_: Exception) {
                        }
                    }
                    cleanupDuplicateInLegacyOnyxFolders(app, finalRestoredFile.name)
                    restoredEntriesByPath[finalRestoredFile.absolutePath] = matchedEntry
                    restoredPathsToScan.add(finalRestoredFile.absolutePath)
                    restoredMimesToScan.add(matchedEntry.mimeType.ifBlank { "video/mp4" })
                }

                prefs.removeVaultMediaEntry(targetUriStr)
                prefs.removeVaultMediaEntry(matchedEntry.originalUriString)
                if (matchedEntry.vaultFilePath.isNotBlank()) {
                    prefs.removeVaultMediaEntry(matchedEntry.vaultFilePath)
                }
            }

            cleanupLegacyOnyxRestoreFolders(app)

            val updated = if (urisToUnlock.isNotEmpty()) {
                prefs.unlockVideosFromVault(urisToUnlock)
            } else {
                _lockedVaultUris.value
            }

            if (restoredPathsToScan.isNotEmpty()) {
                try {
                    val latch = kotlinx.coroutines.CompletableDeferred<Unit>()
                    var remaining = restoredPathsToScan.size
                    MediaScannerConnection.scanFile(
                        app,
                        restoredPathsToScan.toTypedArray(),
                        restoredMimesToScan.toTypedArray()
                    ) { scannedPath, scannedUri ->
                        try {
                            val entry = restoredEntriesByPath[scannedPath]
                            if (entry != null) {
                                val origMs = entry.originalLastModifiedMs.takeIf { it > 0L }
                                    ?: (entry.dateModifiedSec.takeIf { it > 0L }?.times(1000L))
                                    ?: (entry.dateAddedSec * 1000L)
                                if (origMs > 0L) {
                                    File(scannedPath).setLastModified(origMs)
                                }
                                if (scannedUri != null && origMs > 0L) {
                                    val origModSec = (origMs / 1000L).coerceAtLeast(1L)
                                    val origAddedSec = entry.dateAddedSec.takeIf { it > 0L } ?: origModSec
                                    val tsValues = ContentValues().apply {
                                        put(MediaStore.Video.Media.DATE_MODIFIED, origModSec)
                                        put(MediaStore.Video.Media.DATE_ADDED, origAddedSec)
                                    }
                                    app.contentResolver.update(scannedUri, tsValues, null, null)
                                }
                            }
                        } catch (_: Exception) {
                        }
                        remaining--
                        if (remaining <= 0 && !latch.isCompleted) {
                            latch.complete(Unit)
                        }
                    }
                    kotlinx.coroutines.withTimeoutOrNull(1400L) {
                        latch.await()
                    }
                } catch (_: Exception) {
                }
            }

            val failedVaultVideos = if (failedVaultTargetKeys.isNotEmpty()) {
                matchedVaultVideos.filter { video ->
                    video.uri.toString() in failedVaultTargetKeys ||
                        (video.path.isNotBlank() && video.path in failedVaultTargetKeys)
                }
            } else {
                emptyList()
            }

            // Let the active Vault glide-up settle undisturbed when restore IO succeeds quickly;
            // roll back immediately without waiting if any restore failed.
            if (failedVaultVideos.isEmpty()) {
                val elapsedMs = SystemClock.elapsedRealtime() - actionStartMs
                val remainingGlideMs = 340L - elapsedMs
                if (remainingGlideMs > 0L) {
                    delay(remainingGlideMs)
                }
            }

            withContext(Dispatchers.Main) {
                if (restoredVaultTargetKeys.isNotEmpty()) {
                    val remainingVault = _vaultVideos.value.filterNot { video ->
                        video.uri.toString() in restoredVaultTargetKeys ||
                            (video.path.isNotBlank() && video.path in restoredVaultTargetKeys)
                    }
                    if (remainingVault.size != _vaultVideos.value.size) {
                        _vaultVideos.value = remainingVault
                    }
                }
                if (failedVaultVideos.isNotEmpty()) {
                    val rolledBack = (_vaultVideos.value + failedVaultVideos).distinctBy { it.uri.toString() }
                    _vaultVideos.value = scanner.sortVideos(rolledBack, sortFieldSnapshot, sortOrderSnapshot)
                }
                _lockedVaultUris.value = updated
                if (restoredCount > 0) {
                    syncLibraryDiffInBackground()
                }
                when {
                    failedCount > 0 && restoredCount == 0 -> {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && !Environment.isExternalStorageManager()) {
                            _showVaultAllFilesAccessDialog.value = true
                        } else {
                            playerEngine.showGlassToast(
                                "Could not restore video to original folder",
                                isCritical = true
                            )
                        }
                    }
                    failedCount > 0 -> {
                        playerEngine.showGlassToast(
                            "Restored $restoredCount video(s); $failedCount failed",
                            isCritical = true
                        )
                    }
                }
            }
        }
    }

    /**
     * Permanently deletes selected vaulted video files directly from Private Vault storage
     * and cleans up their Vault metadata index, locked URI keys, watch history, and cached thumbnails
     * without requiring restoration first.
     */
    fun deleteVideosFromPrivateVault(videos: List<VideoItem>) {
        if (videos.isEmpty()) return
        val deletedUriSet = videos.map { it.uri }.toSet()
        val activeEngineUri = playerEngine.currentVideo.value?.uri
        if (activeEngineUri != null && activeEngineUri in deletedUriSet) {
            playerEngine.stopAndClearCurrentVideo()
        }
        // Instant optimistic dismissal ONLY on Vault UI list (zero main-thread disk I/O)
        val actionStartMs = SystemClock.elapsedRealtime()
        lastSwipeRemovalElapsedMs = actionStartMs
        _vaultVideos.value = _vaultVideos.value.filterNot { it.uri in deletedUriSet }

        viewModelScope.launch(Dispatchers.IO) {
            videos.forEach { video ->
                com.example.data.OnyxThumbnailLoader.evictVideo(video)
            }
            val allVaultEntries = prefs.getVaultMediaEntries()
            val urisToUnlock = mutableListOf<String>()

            videos.forEach { video ->
                val targetUriStr = video.uri.toString()
                urisToUnlock.add(targetUriStr)
                if (video.path.isNotBlank()) {
                    urisToUnlock.add(video.path)
                }

                val matchedEntry = allVaultEntries.find { entry ->
                    entry.originalUriString == targetUriStr ||
                        entry.vaultFilePath == targetUriStr ||
                        (video.path.isNotBlank() && entry.vaultFilePath == video.path) ||
                        (entry.vaultFilePath.isNotBlank() && Uri.fromFile(File(entry.vaultFilePath)).toString() == targetUriStr)
                }

                val candidateVaultPath = matchedEntry?.vaultFilePath?.takeIf { it.isNotBlank() }
                    ?: video.path.takeIf { it.isNotBlank() && OnyxVaultHeaderLock.isVaultPath(it) }
                    ?: video.uri.takeIf { it.scheme == "file" }?.path?.takeIf { OnyxVaultHeaderLock.isVaultPath(it) }

                if (!candidateVaultPath.isNullOrBlank()) {
                    try {
                        val vaultFile = File(candidateVaultPath)
                        if (vaultFile.exists() && OnyxVaultHeaderLock.isVaultPath(vaultFile.absolutePath)) {
                            vaultFile.delete()
                        }
                        OnyxVaultHeaderLock.unregisterLockedFile(candidateVaultPath)
                    } catch (_: Exception) {
                    }
                }

                prefs.removeVideoFromHistory(targetUriStr)
                prefs.removeVaultMediaEntry(targetUriStr)
                if (matchedEntry != null) {
                    urisToUnlock.add(matchedEntry.originalUriString)
                    if (matchedEntry.originalPath.isNotBlank()) {
                        urisToUnlock.add(matchedEntry.originalPath)
                    }
                    if (matchedEntry.vaultFilePath.isNotBlank()) {
                        urisToUnlock.add(matchedEntry.vaultFilePath)
                        prefs.removeVaultMediaEntry(matchedEntry.vaultFilePath)
                        OnyxVaultHeaderLock.unregisterLockedFile(matchedEntry.vaultFilePath)
                        com.example.data.OnyxThumbnailLoader.evict(
                            Uri.fromFile(File(matchedEntry.vaultFilePath)).toString()
                        )
                    }
                    if (matchedEntry.originalUriString.isNotBlank()) {
                        prefs.removeVideoFromHistory(matchedEntry.originalUriString)
                        prefs.removeVaultMediaEntry(matchedEntry.originalUriString)
                        com.example.data.OnyxThumbnailLoader.evict(matchedEntry.originalUriString)
                    }
                }
            }

            val updated = prefs.unlockVideosFromVault(urisToUnlock)
            // Defer secondary locked-URI state update past the ~280ms glide; no MediaStore rescan needed for Vault deletion
            val remainingGlideMs = 300L - (SystemClock.elapsedRealtime() - actionStartMs)
            if (remainingGlideMs > 0L) {
                delay(remainingGlideMs)
            }
            withContext(Dispatchers.Main) {
                _lockedVaultUris.value = updated
                playerEngine.showGlassToast(
                    if (videos.size == 1) "Deleted \"${videos.first().title}\" from Vault"
                    else "Deleted ${videos.size} videos from Vault"
                )
            }
        }
    }

    private fun resolveRealPathFromContentUri(app: Application, uri: Uri): String? {
        if (uri.scheme == "file") return uri.path
        return try {
            app.contentResolver.query(
                uri,
                arrayOf(MediaStore.Video.Media.DATA),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val col = cursor.getColumnIndex(MediaStore.Video.Media.DATA)
                    if (col >= 0) cursor.getString(col) else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun extractRelativeFolderFromPath(originalPath: String, fallbackBucketName: String): String {
        val normalized = originalPath.replace('\\', '/')
        val storagePrefixes = listOf("/storage/emulated/0/", "/sdcard/")
        for (prefix in storagePrefixes) {
            if (normalized.startsWith(prefix, ignoreCase = true)) {
                val relWithFile = normalized.substring(prefix.length)
                val folderPart = relWithFile.substringBeforeLast('/', "").trim('/')
                if (folderPart.isNotBlank() &&
                    !folderPart.equals("Movies/Onyx", ignoreCase = true) &&
                    !folderPart.equals("Onyx", ignoreCase = true)
                ) {
                    return "$folderPart/"
                }
            }
        }
        val cleanBucket = fallbackBucketName.trim('/').takeIf {
            it.isNotBlank() && !it.equals("Onyx", ignoreCase = true) && !it.equals("Internal Storage", ignoreCase = true)
        } ?: "Movies"
        return "$cleanBucket/"
    }

    private fun cleanupDuplicateInLegacyOnyxFolders(app: Application, fileName: String) {
        if (fileName.isBlank()) return
        val legacyDirs = listOf(
            File("/storage/emulated/0/Movies/Onyx"),
            File("/storage/emulated/0/Onyx")
        )
        for (dir in legacyDirs) {
            try {
                val dupFile = File(dir, fileName)
                if (dupFile.exists()) {
                    val path = dupFile.absolutePath
                    dupFile.delete()
                    MediaScannerConnection.scanFile(app, arrayOf(path), null, null)
                }
            } catch (_: Exception) {
            }
        }
    }

    private fun cleanupLegacyOnyxRestoreFolders(app: Application) {
        val legacyDirs = listOf(
            File("/storage/emulated/0/Movies/Onyx"),
            File("/storage/emulated/0/Onyx")
        )
        for (dir in legacyDirs) {
            try {
                if (dir.exists() && dir.isDirectory && dir.listFiles().isNullOrEmpty()) {
                    val path = dir.absolutePath
                    dir.delete()
                    MediaScannerConnection.scanFile(app, arrayOf(path), null, null)
                }
            } catch (_: Exception) {
            }
        }
    }

    // ========================================================================
    // STAGE 3: MULTI-SELECT BATCH ENGINE
    // ========================================================================

    fun toggleSelectVideo(uriString: String) {
        val current = _selectedVideoUris.value.toMutableSet()
        if (!current.add(uriString)) {
            current.remove(uriString)
        }
        _selectedVideoUris.value = current
    }

    fun selectAllVideosInList(videos: List<VideoItem>) {
        val allUris = videos.map { it.uri.toString() }.toSet()
        if (_selectedVideoUris.value.containsAll(allUris) && allUris.isNotEmpty()) {
            _selectedVideoUris.value = emptySet()
        } else {
            _selectedVideoUris.value = allUris
        }
    }

    fun clearMultiSelection() {
        _selectedVideoUris.value = emptySet()
    }

    fun batchPlaySelected(contextVideos: List<VideoItem> = _allVideos.value) {
        val selectedSet = _selectedVideoUris.value
        val queue = contextVideos.filter { it.uri.toString() in selectedSet }
        clearMultiSelection()
        if (queue.isNotEmpty()) {
            openVideoInPlayer(queue.first(), queue)
        }
    }

    fun batchMoveSelectedToVault() {
        val selected = _selectedVideoUris.value.toList()
        moveVideosToPrivateVault(selected)
    }

    fun batchMarkSelectedWatched(watched: Boolean) {
        val selected = _selectedVideoUris.value
        selected.forEach { uriStr ->
            prefs.setExplicitWatched(Uri.parse(uriStr), watched)
        }
        clearMultiSelection()
        refreshSavedMetadataOnItems()
        playerEngine.showGlassToast(
            if (watched) "Marked ${selected.size} video(s) Watched"
            else "Marked ${selected.size} video(s) Unwatched"
        )
    }

    fun batchToggleFavoriteSelected(markFavorite: Boolean) {
        val selected = _selectedVideoUris.value
        if (selected.isEmpty()) return
        val updated = prefs.favoriteVideoUris.toMutableSet()
        if (markFavorite) {
            updated.addAll(selected)
        } else {
            updated.removeAll(selected)
        }
        prefs.favoriteVideoUris = updated
        _favoriteVideoUris.value = updated
        clearMultiSelection()
        playerEngine.showGlassToast(
            if (markFavorite) "Added ${selected.size} video(s) to Favorites"
            else "Removed ${selected.size} video(s) from Favorites"
        )
    }

    // ========================================================================
    // STAGE 3: VIDEO PLAYLISTS & SMART AUTO-PLAYLISTS
    // ========================================================================

    fun toggleFavoriteVideo(uriString: String) {
        val updated = prefs.toggleFavoriteVideo(uriString)
        _favoriteVideoUris.value = updated
        val isFav = uriString in updated
        playerEngine.showGlassToast(if (isFav) "Added to Favorites ⭐" else "Removed from Favorites")
    }

    fun toggleWatchLaterVideo(uriString: String) {
        val updated = prefs.toggleWatchLaterVideo(uriString)
        _watchLaterVideoUris.value = updated
        val isAdded = uriString in updated
        playerEngine.showGlassToast(if (isAdded) "Added to Watch Later 🕒" else "Removed from Watch Later")
    }

    fun createPlaylist(name: String, description: String, initialUris: List<String> = emptyList()) {
        val updated = prefs.createCustomPlaylist(name, description, initialUris)
        _customPlaylists.value = updated
        clearMultiSelection()
        playerEngine.showGlassToast("Playlist Created: $name")
    }

    fun renamePlaylist(playlistId: String, newName: String, newDescription: String) {
        val updated = prefs.renameCustomPlaylist(playlistId, newName, newDescription)
        _customPlaylists.value = updated
        playerEngine.showGlassToast("Playlist Updated")
    }

    fun deletePlaylist(playlistId: String) {
        val updated = prefs.deleteCustomPlaylist(playlistId)
        _customPlaylists.value = updated
        playerEngine.showGlassToast("Playlist Deleted")
    }

    fun addVideosToPlaylist(playlistId: String, uris: Collection<String>) {
        if (uris.isEmpty()) return
        val updated = prefs.addVideosToPlaylist(playlistId, uris)
        _customPlaylists.value = updated
        clearMultiSelection()
        val plName = updated.find { it.id == playlistId }?.name ?: "Playlist"
        playerEngine.showGlassToast("Added ${uris.size} video(s) to $plName")
    }

    fun removeVideoFromPlaylist(playlistId: String, uriString: String) {
        val updated = prefs.removeVideoFromPlaylist(playlistId, uriString)
        _customPlaylists.value = updated
    }

    fun moveVideoInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) {
        val updated = prefs.moveVideoInPlaylist(playlistId, fromIndex, toIndex)
        _customPlaylists.value = updated
    }

    fun setFavoriteVideo(
        uriString: String,
        isFavorite: Boolean,
        insertIndex: Int? = null,
        showToast: Boolean = false
    ) {
        val updated = prefs.setFavoriteVideo(uriString, isFavorite, insertIndex)
        _favoriteVideoUris.value = updated
        if (showToast) {
            playerEngine.showGlassToast(if (isFavorite) "Added to Favorites" else "Removed from Favorites")
        }
    }

    fun toggleVideosInPlaylist(playlistId: String, uris: Collection<String>): Boolean {
        if (uris.isEmpty()) return false
        val (updated, added) = prefs.toggleVideosInPlaylist(playlistId, uris)
        _customPlaylists.value = updated
        return added
    }

    fun restoreVideoToPlaylist(playlistId: String, uriString: String, index: Int) {
        val updated = prefs.insertVideoInPlaylistAt(playlistId, uriString, index)
        _customPlaylists.value = updated
    }

    fun playPlaylistQueue(videos: List<VideoItem>, shuffle: Boolean = false, musicOnly: Boolean = false) {
        if (videos.isEmpty()) return
        val finalQueue = if (shuffle) videos.shuffled() else videos
        if (shuffle && !playerEngine.isShuffleEnabled.value) {
            playerEngine.toggleShuffle()
        }
        openVideoInPlayer(
            video = finalQueue.first(),
            queue = finalQueue,
            startFromBeginning = false,
            musicOnly = musicOnly,
            preserveExplicitQueue = true
        )
    }

    // ========================================================================
    // STAGE 3: GLOBAL SETTINGS SUITE UPDATERS
    // ========================================================================

    fun updateGlobalSettings(transform: (NocturneGlobalSettings) -> NocturneGlobalSettings) {
        val prev = _globalSettings.value
        var updated = transform(prev)
        // Keep legacy rememberBrightnessAcrossSessions checkbox strictly synced with RememberStateConfig.screenBrightness
        if (updated.rememberBrightnessAcrossSessions != prev.rememberBrightnessAcrossSessions &&
            updated.rememberState.screenBrightness == prev.rememberState.screenBrightness
        ) {
            updated = updated.copy(
                rememberState = updated.rememberState.copy(
                    screenBrightness = updated.rememberBrightnessAcrossSessions
                )
            )
        } else if (updated.rememberState.screenBrightness != updated.rememberBrightnessAcrossSessions) {
            updated = updated.copy(
                rememberBrightnessAcrossSessions = updated.rememberState.screenBrightness
            )
        }
        val sanitizedBottomTabs = BottomTab.sanitizeTabs(updated.bottomNavTabs.map { it.name })
        if (sanitizedBottomTabs != updated.bottomNavTabs) {
            updated = updated.copy(bottomNavTabs = sanitizedBottomTabs)
        }
        _globalSettings.value = updated
        prefs.globalSettings = updated
        if (_activeTab.value !in sanitizedBottomTabs) {
            // If user removed Settings from bottom dock while editing Settings, promote cleanly to standalone Settings Suite
            if (_activeTab.value == BottomTab.SETTINGS && _activeSubScreen.value == LibrarySubScreen.NONE) {
                _activeSubScreen.value = LibrarySubScreen.SETTINGS_SUITE
            }
            _activeTab.value = sanitizedBottomTabs.first()
        }
        playerEngine.applyGlobalSettingsToPlayer(updated)
        val allowAutoBg = updated.backgroundPipBehavior ==
            com.example.model.BackgroundPipBehavior.BACKGROUND_AUDIO
        OnyxMediaSessionBridge.setAutoBackgroundAudioEnabled(allowAutoBg)
        if (!allowAutoBg && !OnyxMediaSessionBridge.shouldKeepSessionAliveInForeground()) {
            OnyxMediaSessionBridge.stopSessionService(
                context = getApplication(),
                owner = playerEngine,
                clearActivePlayer = false
            )
        }

        if (prev.rememberState != updated.rememberState) {
            val rem = updated.rememberState
            if (rem.backgroundPlay) {
                prefs.backgroundPlayEnabled = _isBackgroundPlayEnabled.value
            } else {
                prefs.backgroundPlayEnabled = false
            }
            if (rem.nightMode) {
                prefs.nightModeEnabled = _isNightModeEnabled.value
            } else {
                prefs.nightModeEnabled = false
            }
            if (rem.pipMode) {
                prefs.savedPipPreferenceEnabled = _isPipPreferenceEnabled.value
            } else {
                prefs.savedPipPreferenceEnabled = false
            }
            if (rem.screenBrightness) {
                prefs.virtualBrightness = _virtualBrightness.value.coerceIn(0f, 1.0f)
            }
            playerEngine.applyRememberStateConfig(rem)
        }

        if (
            prev.hiddenFolderBucketIds != updated.hiddenFolderBucketIds ||
            prev.hiddenFolderPaths != updated.hiddenFolderPaths ||
            prev.enabledFileExtensions != updated.enabledFileExtensions ||
            prev.newTagPeriod != updated.newTagPeriod ||
            prev.highlightLastMediaInFolder != updated.highlightLastMediaInFolder
        ) {
            val sinceSwipeMs = SystemClock.elapsedRealtime() - lastSwipeRemovalElapsedMs
            if (
                sinceSwipeMs in 0L..420L &&
                prev.enabledFileExtensions == updated.enabledFileExtensions &&
                prev.newTagPeriod == updated.newTagPeriod &&
                prev.highlightLastMediaInFolder == updated.highlightLastMediaInFolder
            ) {
                viewModelScope.launch {
                    delay((400L - sinceSwipeMs).coerceAtLeast(1L))
                    refreshLibrary()
                }
            } else {
                refreshLibrary()
            }
        }
    }

    fun updateRememberState(transform: (RememberStateConfig) -> RememberStateConfig) {
        updateGlobalSettings { current ->
            val prevRem = current.rememberState
            var nextRem = transform(prevRem)
            // Enforce strict mutual exclusivity between Playback Speed (Per Video) and Playback Speed (All Videos)
            if (nextRem.playbackSpeedPerVideo && !prevRem.playbackSpeedPerVideo) {
                nextRem = nextRem.copy(playbackSpeedAllVideos = false)
            } else if (nextRem.playbackSpeedAllVideos && !prevRem.playbackSpeedAllVideos) {
                nextRem = nextRem.copy(playbackSpeedPerVideo = false)
            }
            current.copy(
                rememberState = nextRem,
                rememberBrightnessAcrossSessions = nextRem.screenBrightness
            )
        }
    }

    fun toggleFolderHidden(bucketId: String) {
        val matchingFolder = _allDiscoveredFolders.value.find { it.bucketId == bucketId }
        val normalizedPath = matchingFolder?.path?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
        updateGlobalSettings { current ->
            val nextBuckets = current.hiddenFolderBucketIds.toMutableSet()
            val nextPaths = current.hiddenFolderPaths.toMutableSet()
            val currentlyHidden = bucketId in nextBuckets ||
                (normalizedPath != null && nextPaths.any { it.equals(normalizedPath, ignoreCase = true) })
            if (currentlyHidden) {
                nextBuckets.remove(bucketId)
                if (normalizedPath != null) {
                    nextPaths.removeAll { it.equals(normalizedPath, ignoreCase = true) }
                }
            } else {
                nextBuckets.add(bucketId)
                if (normalizedPath != null) {
                    nextPaths.add(normalizedPath)
                }
            }
            current.copy(
                hiddenFolderBucketIds = nextBuckets,
                hiddenFolderPaths = nextPaths
            )
        }
    }

    fun hideFolder(folder: VideoFolder) {
        val normalizedPath = folder.path.trim().trimEnd('/').takeIf { it.isNotEmpty() }
        lastSwipeRemovalElapsedMs = SystemClock.elapsedRealtime()
        // Instant optimistic removal on Main so Home Folders LazyColumn starts gliding up on frame 0
        val remainingFolders = _folders.value.filterNot { candidate ->
            (folder.bucketId.isNotBlank() && candidate.bucketId == folder.bucketId) ||
                (normalizedPath != null && candidate.path.trim().trimEnd('/').equals(normalizedPath, ignoreCase = true))
        }
        if (remainingFolders.size != _folders.value.size) {
            _folders.value = remainingFolders
        }
        if (_selectedFolder.value?.bucketId == folder.bucketId) {
            _selectedFolder.value = null
        }
        updateGlobalSettings { current ->
            val nextBuckets = current.hiddenFolderBucketIds.toMutableSet().apply {
                if (folder.bucketId.isNotBlank()) add(folder.bucketId)
            }
            val nextPaths = current.hiddenFolderPaths.toMutableSet().apply {
                if (normalizedPath != null) add(normalizedPath)
            }
            current.copy(
                hiddenFolderBucketIds = nextBuckets,
                hiddenFolderPaths = nextPaths
            )
        }
    }

    fun unhideFolder(folder: VideoFolder) {
        unhideFolderByKey(bucketId = folder.bucketId, path = folder.path)
    }

    fun unhideFolderByKey(bucketId: String?, path: String?) {
        val normalizedPath = path?.trim()?.trimEnd('/')?.takeIf { it.isNotEmpty() }
        updateGlobalSettings { current ->
            val nextBuckets = current.hiddenFolderBucketIds.toMutableSet()
            val nextPaths = current.hiddenFolderPaths.toMutableSet()
            if (!bucketId.isNullOrBlank()) {
                nextBuckets.remove(bucketId)
            }
            if (normalizedPath != null) {
                nextPaths.removeAll { it.equals(normalizedPath, ignoreCase = true) }
                // Also remove any discovered bucket matching that path so it reappears immediately
                _allDiscoveredFolders.value
                    .filter { it.path.trim().trimEnd('/').equals(normalizedPath, ignoreCase = true) }
                    .forEach { nextBuckets.remove(it.bucketId) }
            }
            current.copy(
                hiddenFolderBucketIds = nextBuckets,
                hiddenFolderPaths = nextPaths
            )
        }
    }

    fun unhideAllFolders() {
        updateGlobalSettings { current ->
            current.copy(
                hiddenFolderBucketIds = emptySet(),
                hiddenFolderPaths = emptySet()
            )
        }
    }

    fun toggleFileExtensionEnabled(ext: String) {
        val normalized = ext.lowercase().removePrefix(".")
        updateGlobalSettings { current ->
            val nextSet = current.enabledFileExtensions.toMutableSet()
            if (nextSet.contains(normalized)) {
                if (nextSet.size > 1) nextSet.remove(normalized)
            } else {
                nextSet.add(normalized)
            }
            current.copy(enabledFileExtensions = nextSet)
        }
    }

    fun toggleAspectRatioEnabled(mode: AspectRatioMode) {
        updateGlobalSettings { current ->
            val normalizedSet = current.enabledAspectRatios.mapNotNull { token ->
                AspectRatioMode.entries.find {
                    it.label.equals(token, ignoreCase = true) ||
                        it.name.equals(token, ignoreCase = true)
                }?.label
            }.toMutableSet()
            if (normalizedSet.contains(mode.label)) {
                // Spec 5: Prevent turning off the last remaining active ratio
                if (normalizedSet.size > 1) {
                    normalizedSet.remove(mode.label)
                }
            } else {
                normalizedSet.add(mode.label)
            }
            current.copy(enabledAspectRatios = normalizedSet)
        }
    }

    fun resetAllSettingsToFactoryDefaults() {
        prefs.resetAllSettingsToFactoryDefaults()
        _viewMode.value = prefs.viewMode
        _layoutMode.value = prefs.layoutMode
        _folderViewMode.value = prefs.folderViewMode
        _folderLayoutStyles.value = prefs.folderLayoutStyles
        _sortField.value = prefs.sortField
        _sortOrder.value = prefs.sortOrder
        _doubleTapSkipSec.value = prefs.doubleTapSkipSeconds
        _isBackgroundPlayEnabled.value = false
        OnyxMediaSessionBridge.setBackgroundPlayEnabled(false)
        OnyxMediaSessionBridge.setAutoBackgroundAudioEnabled(false)
        OnyxMediaSessionBridge.stopSessionService(
            context = getApplication(),
            owner = playerEngine,
            clearActivePlayer = false
        )
        _isNightModeEnabled.value = false
        _isPipPreferenceEnabled.value = false
        _subtitleCustomization.value = prefs.subtitleCustomization
        _videoDisplaySettings.value = prefs.videoDisplaySettings
        _gestureConfig.value = prefs.gestureConfig
        _globalSettings.value = prefs.globalSettings
        _pinnedRibbonItems.value = loadPinnedQuickActions()
        _hudSlotAssignments.value = prefs.getHudSlotAssignments()
        playerEngine.switchDecoder(DecoderMode.HW_PLUS)
        playerEngine.resetEqualizer()
        refreshLibrary()
        playerEngine.showGlassToast("All Settings Reset to Factory Defaults")
    }

    // ========================================================================
    // EXPORT / IMPORT BACKUP (SETTINGS + WATCH HISTORY)
    // ========================================================================

    fun createBackupExport(): BackupExportResult {
        return NocturneBackupManager.exportBackup(prefs)
    }

    fun parseBackupJson(rawJson: String): Result<ParsedOnyxBackup> {
        return NocturneBackupManager.parseAndValidateBackup(rawJson)
    }

    suspend fun restoreBackupAndRefresh(
        backup: ParsedOnyxBackup,
        includeHistory: Boolean
    ): BackupRestoreResult {
        val result = withContext(Dispatchers.IO) {
            NocturneBackupManager.applyBackup(
                prefs = prefs,
                backup = backup,
                includeHistory = includeHistory
            )
        }
        withContext(Dispatchers.Main) {
            reloadAllStateAfterBackupImport(includeHistory = includeHistory)
        }
        return result
    }

    private fun reloadAllStateAfterBackupImport(includeHistory: Boolean) {
        val refreshedGlobal = prefs.globalSettings
        _globalSettings.value = refreshedGlobal
        _viewMode.value = prefs.viewMode
        _layoutMode.value = prefs.layoutMode
        _folderViewMode.value = prefs.folderViewMode
        _folderLayoutStyles.value = prefs.folderLayoutStyles
        _sortField.value = prefs.sortField
        _sortOrder.value = prefs.sortOrder
        _doubleTapSkipSec.value = prefs.doubleTapSkipSeconds
        _subtitleCustomization.value = prefs.subtitleCustomization
        _videoDisplaySettings.value = prefs.videoDisplaySettings
        _gestureConfig.value = prefs.gestureConfig
        _pinnedRibbonItems.value = loadPinnedQuickActions()
        _hudSlotAssignments.value = prefs.getHudSlotAssignments()
        _dynamicCinemaColorArgb.value = prefs.dynamicCinemaLastColor

        val nextBgPlay = if (refreshedGlobal.rememberState.backgroundPlay) {
            prefs.backgroundPlayEnabled
        } else {
            false
        }
        _isBackgroundPlayEnabled.value = nextBgPlay
        OnyxMediaSessionBridge.setBackgroundPlayEnabled(nextBgPlay)
        OnyxMediaSessionBridge.setAutoBackgroundAudioEnabled(
            refreshedGlobal.backgroundPipBehavior == BackgroundPipBehavior.BACKGROUND_AUDIO
        )
        _isNightModeEnabled.value = if (refreshedGlobal.rememberState.nightMode) {
            prefs.nightModeEnabled
        } else {
            false
        }
        _isPipPreferenceEnabled.value = if (refreshedGlobal.rememberState.pipMode) {
            prefs.savedPipPreferenceEnabled
        } else {
            false
        }

        playerEngine.applyGlobalSettingsToPlayer(refreshedGlobal)
        playerEngine.toggleVolumeBoostEnabled(prefs.volumeBoostEnabled)
        playerEngine.toggleSwAudioPreferred(prefs.swAudioPreferred)

        if (includeHistory) {
            _totalWatchedMinutes.value = (prefs.totalWatchedMs / 60_000L).toInt()
            _totalPlaysCount.value = prefs.totalPlaysCount
            _customPlaylists.value = prefs.getCustomPlaylists()
            _favoriteVideoUris.value = prefs.favoriteVideoUris
            _watchLaterVideoUris.value = prefs.watchLaterVideoUris
            _favoriteStreamUris.value = prefs.favoriteStreamUris
            _customStreamEntries.value = prefs.getCustomStreams()
            refreshCurrentBookmarks()
            refreshSavedMetadataOnItems()
        }

        refreshLibrary()
    }

    // ========================================================================
    // STAGE 2 UPDATERS: SUBTITLES, DISPLAY, BOOKMARKS & GESTURE CUSTOMIZATION
    // ========================================================================

    fun updateSubtitleCustomization(transform: (SubtitleCustomization) -> SubtitleCustomization) {
        val prev = _subtitleCustomization.value
        val raw = transform(prev)
        val synced = when {
            raw.subtitleVerticalPosition != prev.subtitleVerticalPosition -> {
                val pos = raw.subtitleVerticalPosition.coerceIn(0f, 1.0f)
                raw.copy(
                    subtitleVerticalPosition = pos,
                    bottomMarginDp = (12f + pos * 300f).coerceIn(8f, 120f)
                )
            }
            raw.bottomMarginDp != prev.bottomMarginDp -> {
                val pos = ((raw.bottomMarginDp - 12f) / 300f).coerceIn(0f, 1.0f)
                raw.copy(subtitleVerticalPosition = pos)
            }
            else -> raw
        }
        _subtitleCustomization.value = synced
        prefs.subtitleCustomization = synced
    }

    fun updateVideoDisplaySettings(transform: (VideoDisplaySettings) -> VideoDisplaySettings) {
        val prev = _videoDisplaySettings.value
        val updated = transform(prev)
        _videoDisplaySettings.value = updated
        prefs.videoDisplaySettings = updated
        if (prev.videoDisplayEnabled != updated.videoDisplayEnabled) {
            playerEngine.setVideoTrackEnabled(updated.videoDisplayEnabled)
        }
    }

    fun applyVideoPicturePreset(preset: VideoPicturePreset) {
        updateVideoDisplaySettings { it.withPresetApplied(preset) }
    }

    fun resetVideoColorFilters() {
        updateVideoDisplaySettings { it.withPresetApplied(VideoPicturePreset.ORIGINAL) }
        playerEngine.showGlassToast("Display Colors Reset")
    }

    fun updateGestureConfig(transform: (GestureCustomizationConfig) -> GestureCustomizationConfig) {
        val updated = transform(_gestureConfig.value)
        _gestureConfig.value = updated
        _doubleTapSkipSec.value = updated.doubleTapSkipSec
        prefs.gestureConfig = updated
    }

    fun refreshCurrentBookmarks() {
        val uriStr = playerEngine.currentVideo.value?.uri?.toString() ?: return
        _currentVideoBookmarks.value = prefs.getBookmarks(uriStr)
    }

    fun addBookmarkAtCurrentPosition(customLabel: String) {
        val video = playerEngine.currentVideo.value ?: return
        val pos = playerEngine.currentPositionMs.value
        val label = customLabel.trim().ifBlank { "Scene @ ${formatDuration(pos)}" }
        val updated = prefs.addBookmark(video.uri.toString(), pos, label)
        _currentVideoBookmarks.value = updated
        playerEngine.showGlassToast("Bookmark Saved: $label")
    }

    fun saveCutSnapshotMarker() {
        val video = playerEngine.currentVideo.value ?: return
        val pos = playerEngine.currentPositionMs.value
        val label = "Cut / Snapshot (${playerEngine.videoWidth.value}x${playerEngine.videoHeight.value}) @ ${formatDuration(pos)}"
        val updated = prefs.addBookmark(video.uri.toString(), pos, label)
        _currentVideoBookmarks.value = updated
        playerEngine.showGlassToast("Clip Snapshot Logged at ${formatDuration(pos)}")
    }

    fun deleteBookmark(bookmarkId: String) {
        val video = playerEngine.currentVideo.value ?: return
        val updated = prefs.deleteBookmark(video.uri.toString(), bookmarkId)
        _currentVideoBookmarks.value = updated
        playerEngine.showGlassToast("Bookmark Removed")
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        prefs.autoCheckUpdates = enabled
        _autoCheckUpdates.value = enabled
    }

    private suspend fun checkForUpdatesOnStartupIfEligible() {
        if (!ENABLE_IN_APP_UPDATER) return
        if (!prefs.autoCheckUpdates) return
        if (!hasRunStartupUpdateCheckThisSession.compareAndSet(false, true)) return

        val result = UpdateNoticeManager.fetchManifest()
        val manifest = result.getOrNull() ?: return
        val outcome = UpdateNoticeManager.evaluateNotice(
            manifest = manifest,
            isManualCheck = false,
            ignoredIds = prefs.ignoredNoticeIds
        )
        if (outcome is UpdateCheckOutcome.ShowNotice) {
            _updateDownloadState.value = UpdateDownloadState.Idle
            _activeUpdateNotice.value = outcome.manifest
        }
    }

    fun checkForUpdatesManually() {
        if (!ENABLE_IN_APP_UPDATER) return
        if (_isCheckingForUpdates.value) return
        _isCheckingForUpdates.value = true
        _manualUpdateStatusMessage.value = "Checking for updates…"
        viewModelScope.launch {
            val result = UpdateNoticeManager.fetchManifest()
            _isCheckingForUpdates.value = false
            result.onSuccess { manifest ->
                when (
                    val outcome = UpdateNoticeManager.evaluateNotice(
                        manifest = manifest,
                        isManualCheck = true,
                        ignoredIds = prefs.ignoredNoticeIds
                    )
                ) {
                    is UpdateCheckOutcome.ShowNotice -> {
                        _manualUpdateStatusMessage.value = null
                        _updateDownloadState.value = UpdateDownloadState.Idle
                        _activeUpdateNotice.value = outcome.manifest
                    }
                    UpdateCheckOutcome.UpToDate,
                    UpdateCheckOutcome.Skipped -> {
                        _manualUpdateStatusMessage.value = "You're up to date!"
                        playerEngine.showGlassToast("You're up to date!")
                    }
                    is UpdateCheckOutcome.NetworkError -> {
                        val msg = "Couldn't reach server — check your connection"
                        _manualUpdateStatusMessage.value = msg
                        playerEngine.showGlassToast(msg)
                    }
                }
            }.onFailure {
                val msg = "Couldn't reach server — check your connection"
                _manualUpdateStatusMessage.value = msg
                playerEngine.showGlassToast(msg)
            }
        }
    }

    fun ignoreActiveUpdateNotice() {
        val current = _activeUpdateNotice.value
        if (current != null && current.id.isNotBlank()) {
            prefs.addIgnoredNoticeId(current.id)
        }
        cancelUpdateApkDownload()
        _activeUpdateNotice.value = null
    }

    fun dismissActiveUpdateNotice() {
        if (_updateDownloadState.value is UpdateDownloadState.Downloading) return
        _activeUpdateNotice.value = null
        _updateDownloadState.value = UpdateDownloadState.Idle
    }

    fun openActiveNoticeActionUrl() {
        val current = _activeUpdateNotice.value ?: return
        val opened = UpdateNoticeManager.openUrlInBrowser(getApplication(), current.actionUrl)
        if (current.id.isNotBlank()) {
            prefs.addIgnoredNoticeId(current.id)
        }
        _activeUpdateNotice.value = null
        _updateDownloadState.value = UpdateDownloadState.Idle
        if (!opened) {
            playerEngine.showGlassToast("Couldn't open link")
        }
    }

    fun openUpdateFallbackUrl(url: String) {
        val opened = UpdateNoticeManager.openUrlInBrowser(getApplication(), url)
        if (!opened) {
            playerEngine.showGlassToast("Couldn't open browser link")
        }
    }

    fun startUpdateApkDownload() {
        val manifest = _activeUpdateNotice.value ?: return
        val bestApkUrl = UpdateNoticeManager.selectBestApkUrl(manifest.apkUrls)
        val browserFallbackUrl = manifest.actionUrl.takeIf { it.isNotBlank() } ?: bestApkUrl
        if (bestApkUrl.isNullOrBlank()) {
            _updateDownloadState.value = UpdateDownloadState.Error(
                message = "No compatible APK download link found for this device.",
                fallbackUrl = browserFallbackUrl
            )
            return
        }

        updateDownloadJob?.cancel()
        _updateDownloadState.value = UpdateDownloadState.Downloading(0L, -1L)
        updateDownloadJob = viewModelScope.launch {
            try {
                val downloadResult = UpdateNoticeManager.downloadApkWithFallback(
                    context = getApplication(),
                    apkUrls = manifest.apkUrls,
                    onProgress = { downloaded, total ->
                        _updateDownloadState.value = UpdateDownloadState.Downloading(downloaded, total)
                    }
                )
                downloadResult.onSuccess { apkFile ->
                    val canInstall = UpdateNoticeManager.canRequestPackageInstalls(getApplication())
                    if (canInstall) {
                        _updateDownloadState.value = UpdateDownloadState.ReadyToInstall(
                            apkFile = apkFile,
                            needsInstallPermission = false
                        )
                        val launched = UpdateNoticeManager.launchApkInstaller(getApplication(), apkFile)
                        if (!launched) {
                            _updateDownloadState.value = UpdateDownloadState.Error(
                                message = "Couldn't open Android package installer.",
                                fallbackUrl = browserFallbackUrl
                            )
                        }
                    } else {
                        _updateDownloadState.value = UpdateDownloadState.ReadyToInstall(
                            apkFile = apkFile,
                            needsInstallPermission = true
                        )
                    }
                }.onFailure { err ->
                    _updateDownloadState.value = UpdateDownloadState.Error(
                        message = err.message?.takeIf { it.isNotBlank() }
                            ?: "Download interrupted. Check your connection and retry.",
                        fallbackUrl = browserFallbackUrl
                    )
                }
            } catch (_: CancellationException) {
                UpdateNoticeManager.deletePartialDownload(getApplication())
                _updateDownloadState.value = UpdateDownloadState.Idle
            }
        }
    }

    fun cancelUpdateApkDownload() {
        updateDownloadJob?.cancel()
        updateDownloadJob = null
        UpdateNoticeManager.deletePartialDownload(getApplication())
        _updateDownloadState.value = UpdateDownloadState.Idle
    }

    fun openInstallPermissionSettings() {
        val opened = UpdateNoticeManager.openUnknownSourcesSettings(getApplication())
        if (!opened) {
            playerEngine.showGlassToast("Open Settings → Install unknown apps for Onyx")
        }
    }

    fun refreshInstallPermissionState() {
        val current = _updateDownloadState.value as? UpdateDownloadState.ReadyToInstall ?: return
        val canInstall = UpdateNoticeManager.canRequestPackageInstalls(getApplication())
        if (current.needsInstallPermission && canInstall) {
            _updateDownloadState.value = current.copy(needsInstallPermission = false)
        }
    }

    fun installDownloadedUpdateApk() {
        val current = _updateDownloadState.value as? UpdateDownloadState.ReadyToInstall ?: return
        val app = getApplication<Application>()
        if (!UpdateNoticeManager.canRequestPackageInstalls(app)) {
            _updateDownloadState.value = current.copy(needsInstallPermission = true)
            openInstallPermissionSettings()
            return
        }
        val launched = UpdateNoticeManager.launchApkInstaller(app, current.apkFile)
        if (!launched) {
            val fallback = _activeUpdateNotice.value?.let {
                UpdateNoticeManager.selectBestApkUrl(it.apkUrls)
            }
            _updateDownloadState.value = UpdateDownloadState.Error(
                message = "Couldn't launch package installer. Try opening in browser.",
                fallbackUrl = fallback
            )
        }
    }

    override fun onCleared() {
        super.onCleared()
        updateDownloadJob?.cancel()
        tmdbEnrichmentJob?.cancel()
        closeDedicatedSystemPipIfActive(pausePlayback = true)
        dismissCustomResizablePopup(restoreToFullscreen = false, pauseIfConfigured = false)
        if (!isExternalPlayerOnly) {
            try {
                getApplication<Application>().contentResolver.unregisterContentObserver(mediaStoreContentObserver)
            } catch (_: Exception) {
            }
        }
        playerEngine.release()
    }
}
