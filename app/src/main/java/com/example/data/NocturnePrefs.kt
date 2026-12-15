package com.example.data

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import com.example.model.AccentThemeOption
import com.example.model.AspectRatioMode
import com.example.model.AudioOutputChannelMode
import com.example.model.BottomTab
import com.example.model.CenterDoubleTapAction
import com.example.model.CinemaCardsFolderStyle
import com.example.model.CleanListFolderStyle
import com.example.model.CompactListFolderStyle
import com.example.model.CutoutMode
import com.example.model.DecoderMode
import com.example.model.DefaultOrientationOption
import com.example.model.EqPreset
import com.example.model.FolderLayoutStyles
import com.example.model.FolderSwipeAction
import com.example.model.FolderViewMode
import com.example.model.GestureCustomizationConfig
import com.example.model.GlassPocketsFolderStyle
import com.example.model.HorizontalScrubSensitivity
import com.example.model.HudAutoHideDelay
import com.example.model.HudGlassStyle
import com.example.model.HudSlotPosition
import com.example.model.IndicatorSideLayout
import com.example.model.LayoutMode
import com.example.model.ListSwipeAction
import com.example.model.LongPressAction
import com.example.model.LoopMode
import com.example.model.NewTagPeriod
import com.example.model.NocturneGlobalSettings
import com.example.model.OnyxSubtitleStyle
import com.example.model.QuickActionItem
import com.example.model.RememberStateConfig
import com.example.model.ResumeMode
import com.example.model.SavedSubtitleMode
import com.example.model.SavedVideoAudioPreference
import com.example.model.SavedVideoSubtitlePreference
import com.example.model.SingleTapAction
import com.example.model.SortField
import com.example.model.SortOrder
import com.example.model.StereoMode
import com.example.model.SubtitleBorderStyle
import com.example.model.SubtitleColorOption
import com.example.model.SubtitleCustomization
import com.example.model.VaultMediaEntry
import com.example.model.VideoBookmark
import com.example.model.VideoDisplaySettings
import com.example.model.VideoPlaylist
import com.example.model.ViewMode
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

import java.util.Locale

data class SavedVideoProgress(
    val uriString: String,
    val positionMs: Long,
    val durationMs: Long,
    val watchCount: Int,
    val lastPlayedTimestamp: Long,
    val explicitWatched: Boolean?,
    val displayName: String = "",
    val title: String = "",
    val sizeBytes: Long = -1L
)

data class ExternalFallbackPosition(
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtMs: Long
)

data class CustomStreamEntry(
    val uriString: String,
    val title: String,
    val folderName: String,
    val durationMs: Long,
    val width: Int,
    val height: Int,
    val frameRate: Float,
    val sizeBytes: Long,
    val addedSec: Long,
    val thumbnailUrl: String = ""
)

data class ActivePlayerSessionSnapshot(
    val wasOpen: Boolean,
    val uriString: String,
    val title: String,
    val positionMs: Long
)

class NocturnePrefs(context: Context) {
    private val appContext: Context = context.applicationContext
    private val prefs: SharedPreferences =
        appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    internal fun getSharedPreferencesForBackup(): SharedPreferences = prefs

    internal fun onBackupRestored() {
        invalidateSavedProgressCache()
    }

    var defaultDecoderMode: DecoderMode
        get() {
            val raw = prefs.getString(KEY_DECODER_MODE, DecoderMode.HW_PLUS.name)
            return DecoderMode.entries.find { it.name == raw } ?: DecoderMode.HW_PLUS
        }
        set(value) {
            prefs.edit().putString(KEY_DECODER_MODE, value.name).apply()
        }

    var viewMode: ViewMode
        get() {
            val raw = prefs.getString(KEY_VIEW_MODE, ViewMode.ALL_FOLDERS.name)
            return ViewMode.entries.find { it.name == raw } ?: ViewMode.ALL_FOLDERS
        }
        set(value) {
            prefs.edit().putString(KEY_VIEW_MODE, value.name).apply()
        }

    /**
     * User-facing opt-in for online TMDB metadata lookups. Defaults to off so no local file
     * name leaves the device until the user explicitly enables it.
     */
    var tmdbMetadataEnabled: Boolean
        get() = prefs.getBoolean(KEY_TMDB_METADATA_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_TMDB_METADATA_ENABLED, value).apply()
        }

    var layoutMode: LayoutMode
        get() {
            val raw = prefs.getString(KEY_LAYOUT_MODE, LayoutMode.LIST.name)
            return LayoutMode.entries.find { it.name == raw } ?: LayoutMode.LIST
        }
        set(value) {
            prefs.edit().putString(KEY_LAYOUT_MODE, value.name).apply()
        }

    var folderViewMode: FolderViewMode
        get() {
            val raw = prefs.getString(KEY_FOLDER_VIEW_MODE, FolderViewMode.CLEAN_LIST.name)
            return FolderViewMode.entries.find { it.name == raw } ?: FolderViewMode.CLEAN_LIST
        }
        set(value) {
            prefs.edit().putString(KEY_FOLDER_VIEW_MODE, value.name).apply()
        }

    var cleanListFolderStyle: CleanListFolderStyle
        get() {
            val raw = prefs.getString(KEY_CLEAN_LIST_FOLDER_STYLE, CleanListFolderStyle.BALANCED.name)
            return CleanListFolderStyle.entries.find { it.name == raw } ?: CleanListFolderStyle.BALANCED
        }
        set(value) {
            prefs.edit().putString(KEY_CLEAN_LIST_FOLDER_STYLE, value.name).apply()
        }

    var compactListFolderStyle: CompactListFolderStyle
        get() {
            val raw = prefs.getString(KEY_COMPACT_LIST_FOLDER_STYLE, CompactListFolderStyle.THUMBNAIL.name)
            return CompactListFolderStyle.entries.find { it.name == raw } ?: CompactListFolderStyle.THUMBNAIL
        }
        set(value) {
            prefs.edit().putString(KEY_COMPACT_LIST_FOLDER_STYLE, value.name).apply()
        }

    var glassPocketsFolderStyle: GlassPocketsFolderStyle
        get() {
            val raw = prefs.getString(KEY_GLASS_POCKETS_FOLDER_STYLE, GlassPocketsFolderStyle.FANNED.name)
            return GlassPocketsFolderStyle.entries.find { it.name == raw } ?: GlassPocketsFolderStyle.FANNED
        }
        set(value) {
            prefs.edit().putString(KEY_GLASS_POCKETS_FOLDER_STYLE, value.name).apply()
        }

    var cinemaCardsFolderStyle: CinemaCardsFolderStyle
        get() {
            val raw = prefs.getString(KEY_CINEMA_CARDS_FOLDER_STYLE, CinemaCardsFolderStyle.CINEMA.name)
            return CinemaCardsFolderStyle.entries.find { it.name == raw } ?: CinemaCardsFolderStyle.CINEMA
        }
        set(value) {
            prefs.edit().putString(KEY_CINEMA_CARDS_FOLDER_STYLE, value.name).apply()
        }

    var folderLayoutStyles: FolderLayoutStyles
        get() = FolderLayoutStyles(
            cleanList = cleanListFolderStyle,
            compactList = compactListFolderStyle,
            glassPockets = glassPocketsFolderStyle,
            cinemaCards = cinemaCardsFolderStyle
        )
        set(value) {
            prefs.edit()
                .putString(KEY_CLEAN_LIST_FOLDER_STYLE, value.cleanList.name)
                .putString(KEY_COMPACT_LIST_FOLDER_STYLE, value.compactList.name)
                .putString(KEY_GLASS_POCKETS_FOLDER_STYLE, value.glassPockets.name)
                .putString(KEY_CINEMA_CARDS_FOLDER_STYLE, value.cinemaCards.name)
                .apply()
        }

    var sortField: SortField
        get() {
            val raw = prefs.getString(KEY_SORT_FIELD, SortField.DATE.name)
            return SortField.entries.find { it.name == raw } ?: SortField.DATE
        }
        set(value) {
            prefs.edit().putString(KEY_SORT_FIELD, value.name).apply()
        }

    var sortOrder: SortOrder
        get() {
            val raw = prefs.getString(KEY_SORT_ORDER, SortOrder.NEWEST_FIRST.name)
            return SortOrder.entries.find { it.name == raw } ?: SortOrder.NEWEST_FIRST
        }
        set(value) {
            prefs.edit().putString(KEY_SORT_ORDER, value.name).apply()
        }

    var doubleTapSkipSeconds: Int
        get() = prefs.getInt(KEY_DOUBLE_TAP_SKIP, 10)
        set(value) {
            prefs.edit().putInt(KEY_DOUBLE_TAP_SKIP, value).apply()
        }

    var volumeBoostEnabled: Boolean
        get() = prefs.getBoolean(KEY_VOLUME_BOOST_ENABLED, true)
        set(value) {
            prefs.edit().putBoolean(KEY_VOLUME_BOOST_ENABLED, value).apply()
        }

    var backgroundPlayEnabled: Boolean
        get() = prefs.getBoolean(KEY_BACKGROUND_PLAY, false)
        set(value) {
            prefs.edit().putBoolean(KEY_BACKGROUND_PLAY, value).apply()
        }

    var nightModeEnabled: Boolean
        get() = prefs.getBoolean(KEY_NIGHT_MODE, false)
        set(value) {
            prefs.edit().putBoolean(KEY_NIGHT_MODE, value).apply()
        }

    var virtualBrightness: Float
        get() {
            val raw = prefs.getFloat(KEY_VIRTUAL_BRIGHTNESS, -99f)
            return if (raw >= 0f) raw.coerceIn(0f, 1.0f) else raw
        }
        set(value) {
            val persisted = if (value >= 0f) value.coerceIn(0f, 1.0f) else value
            prefs.edit().putFloat(KEY_VIRTUAL_BRIGHTNESS, persisted).apply()
        }

    var virtualVolume: Float
        get() = prefs.getFloat(KEY_VIRTUAL_VOLUME, -99f)
        set(value) {
            prefs.edit().putFloat(KEY_VIRTUAL_VOLUME, value).apply()
        }

    var totalWatchedMs: Long
        get() = prefs.getLong(KEY_TOTAL_WATCHED_MS, 0L)
        set(value) {
            prefs.edit().putLong(KEY_TOTAL_WATCHED_MS, value).apply()
        }

    var totalPlaysCount: Int
        get() = prefs.getInt(KEY_TOTAL_PLAYS_COUNT, 0)
        set(value) {
            prefs.edit().putInt(KEY_TOTAL_PLAYS_COUNT, value).apply()
        }

    var lastPlayedUri: String?
        get() = prefs.getString(KEY_LAST_PLAYED_URI, null)
        set(value) {
            prefs.edit().putString(KEY_LAST_PLAYED_URI, value).apply()
        }

    var lastPublicLocalVideoUri: String?
        get() = prefs.getString(KEY_LAST_PUBLIC_LOCAL_VIDEO_URI, null)
        set(value) {
            prefs.edit().putString(KEY_LAST_PUBLIC_LOCAL_VIDEO_URI, value).apply()
        }

    var lastPlayedTitle: String?
        get() = prefs.getString(KEY_LAST_PLAYED_TITLE, null)
        set(value) {
            prefs.edit().putString(KEY_LAST_PLAYED_TITLE, value).apply()
        }

    var lastPlayedFolder: String?
        get() = prefs.getString(KEY_LAST_PLAYED_FOLDER, null)
        set(value) {
            prefs.edit().putString(KEY_LAST_PLAYED_FOLDER, value).apply()
        }

    fun saveActivePlayerSession(uriString: String, title: String, positionMs: Long) {
        prefs.edit()
            .putBoolean(KEY_ACTIVE_PLAYER_WAS_OPEN, true)
            .putString(KEY_ACTIVE_PLAYER_URI, uriString)
            .putString(KEY_ACTIVE_PLAYER_TITLE, title)
            .putLong(KEY_ACTIVE_PLAYER_POSITION_MS, positionMs.coerceAtLeast(0L))
            .apply()
    }

    fun clearActivePlayerSession() {
        prefs.edit()
            .putBoolean(KEY_ACTIVE_PLAYER_WAS_OPEN, false)
            .apply()
    }

    fun getActivePlayerSession(): ActivePlayerSessionSnapshot? {
        val wasOpen = prefs.getBoolean(KEY_ACTIVE_PLAYER_WAS_OPEN, false)
        val uriString = prefs.getString(KEY_ACTIVE_PLAYER_URI, null)
        if (!wasOpen || uriString.isNullOrBlank()) return null
        val title = prefs.getString(KEY_ACTIVE_PLAYER_TITLE, null).orEmpty()
        val positionMs = prefs.getLong(KEY_ACTIVE_PLAYER_POSITION_MS, 0L).coerceAtLeast(0L)
        return ActivePlayerSessionSnapshot(
            wasOpen = true,
            uriString = uriString,
            title = title,
            positionMs = positionMs
        )
    }

    var pinnedRibbonIds: List<String>
        get() {
            val saved = prefs.getString(KEY_PINNED_RIBBON, null)
            if (saved.isNullOrBlank()) {
                return QuickActionItem.entries.filter { it.defaultPinned }.map { it.id }
            }
            return saved.split(",").filter { it.isNotBlank() }
        }
        set(value) {
            prefs.edit().putString(KEY_PINNED_RIBBON, value.joinToString(",")).apply()
        }

    // Section 9: Separate Landscape & Portrait Aspect Ratio Persistence
    var playerAspectLandscape: AspectRatioMode
        get() {
            val raw = prefs.getString("player_aspect_landscape", "Fit") ?: "Fit"
            return parseAspectRatioPreference(raw)
        }
        set(value) {
            prefs.edit().putString("player_aspect_landscape", value.name).apply()
        }

    var playerAspectPortrait: AspectRatioMode
        get() {
            val raw = prefs.getString("player_aspect_portrait", "Fit") ?: "Fit"
            return parseAspectRatioPreference(raw)
        }
        set(value) {
            prefs.edit().putString("player_aspect_portrait", value.name).apply()
        }

    fun getOrientationAspectRatio(isLandscape: Boolean): AspectRatioMode {
        return if (isLandscape) playerAspectLandscape else playerAspectPortrait
    }

    fun setOrientationAspectRatio(isLandscape: Boolean, mode: AspectRatioMode) {
        if (isLandscape) {
            playerAspectLandscape = mode
        } else {
            playerAspectPortrait = mode
        }
    }

    private fun parseAspectRatioPreference(raw: String): AspectRatioMode {
        if (raw.equals("Fit", ignoreCase = true)) return AspectRatioMode.FIT
        return AspectRatioMode.entries.find {
            it.name.equals(raw, ignoreCase = true) ||
                it.label.equals(raw, ignoreCase = true) ||
                it.badge.equals(raw, ignoreCase = true)
        } ?: AspectRatioMode.FIT
    }

    // ========================================================================
    // REMEMBER STATE PERSISTENCE VALUES
    // ========================================================================

    var savedLoopMode: LoopMode
        get() {
            val raw = prefs.getString("onyx_saved_loop_mode", LoopMode.OFF.name)
            return LoopMode.entries.find { it.name == raw } ?: LoopMode.OFF
        }
        set(value) {
            prefs.edit().putString("onyx_saved_loop_mode", value.name).apply()
        }

    var globalPlaybackSpeed: Float
        get() = prefs.getFloat("speed_global", 1.0f).coerceIn(0.1f, 5.0f)
        set(value) {
            prefs.edit().putFloat("speed_global", value.coerceIn(0.1f, 5.0f)).apply()
        }

    fun getVideoPlaybackSpeed(uriString: String): Float? {
        val normalized = uriString.trim()
        if (normalized.isEmpty()) return null
        val key = "speed_video_$normalized"
        if (!prefs.contains(key)) return null
        return prefs.getFloat(key, 1.0f).coerceIn(0.1f, 5.0f)
    }

    fun setVideoPlaybackSpeed(uriString: String, speed: Float) {
        val normalized = uriString.trim()
        if (normalized.isEmpty()) return
        prefs.edit().putFloat("speed_video_$normalized", speed.coerceIn(0.1f, 5.0f)).apply()
    }

    var savedShuffleEnabled: Boolean
        get() = prefs.getBoolean("onyx_saved_shuffle_enabled", false)
        set(value) {
            prefs.edit().putBoolean("onyx_saved_shuffle_enabled", value).apply()
        }

    var savedMuteEnabled: Boolean
        get() = prefs.getBoolean("onyx_saved_mute_enabled", false)
        set(value) {
            prefs.edit().putBoolean("onyx_saved_mute_enabled", value).apply()
        }

    var savedPipPreferenceEnabled: Boolean
        get() = prefs.getBoolean("onyx_saved_pip_mode_enabled", false)
        set(value) {
            prefs.edit().putBoolean("onyx_saved_pip_mode_enabled", value).apply()
        }

    fun getVideoAbPointA(uriString: String): Long? {
        val normalized = uriString.trim()
        if (normalized.isEmpty()) return null
        val key = "ab_a_$normalized"
        if (!prefs.contains(key)) return null
        val v = prefs.getLong(key, -1L)
        return if (v >= 0L) v else null
    }

    fun getVideoAbPointB(uriString: String): Long? {
        val normalized = uriString.trim()
        if (normalized.isEmpty()) return null
        val key = "ab_b_$normalized"
        if (!prefs.contains(key)) return null
        val v = prefs.getLong(key, -1L)
        return if (v >= 0L) v else null
    }

    fun saveVideoAbPoints(uriString: String, pointAMs: Long?, pointBMs: Long?) {
        val normalized = uriString.trim()
        if (normalized.isEmpty()) return
        val editor = prefs.edit()
        if (pointAMs != null && pointAMs >= 0L) {
            editor.putLong("ab_a_$normalized", pointAMs)
        } else {
            editor.remove("ab_a_$normalized")
        }
        if (pointBMs != null && pointBMs >= 0L) {
            editor.putLong("ab_b_$normalized", pointBMs)
        } else {
            editor.remove("ab_b_$normalized")
        }
        editor.apply()
    }

    fun getVideoAudioPreference(uriString: String): SavedVideoAudioPreference? {
        val normalized = uriString.trim()
        if (normalized.isEmpty()) return null
        val jsonRaw = prefs.getString("audio_track_fp_json_$normalized", null)
        if (!jsonRaw.isNullOrBlank()) {
            try {
                val obj = JSONObject(jsonRaw)
                fun JSONObject.optNullable(key: String): String? {
                    if (!has(key) || isNull(key)) return null
                    return optString(key, "").takeIf { it.isNotBlank() }
                }
                return SavedVideoAudioPreference(
                    trackId = obj.optNullable("trackId"),
                    language = obj.optNullable("language"),
                    label = obj.optNullable("label"),
                    channelCount = obj.optInt("channelCount", -1),
                    mimeType = obj.optNullable("mimeType"),
                    audioIndex = obj.optInt("audioIndex", -1)
                )
            } catch (_: Exception) {
            }
        }
        val markerKey = "audio_track_saved_$normalized"
        if (!prefs.contains(markerKey)) return null
        return SavedVideoAudioPreference(
            trackId = prefs.getString("audio_track_id_$normalized", null),
            language = prefs.getString("audio_track_lang_$normalized", null),
            label = prefs.getString("audio_track_label_$normalized", null),
            channelCount = -1,
            mimeType = null,
            audioIndex = prefs.getInt("audio_track_index_$normalized", -1)
        )
    }

    fun saveVideoAudioPreference(uriString: String, pref: SavedVideoAudioPreference) {
        val normalized = uriString.trim()
        if (normalized.isEmpty()) return
        val json = JSONObject().apply {
            if (!pref.trackId.isNullOrBlank()) put("trackId", pref.trackId)
            if (!pref.language.isNullOrBlank()) put("language", pref.language)
            if (!pref.label.isNullOrBlank()) put("label", pref.label)
            put("channelCount", pref.channelCount)
            if (!pref.mimeType.isNullOrBlank()) put("mimeType", pref.mimeType)
            put("audioIndex", pref.audioIndex)
        }.toString()
        prefs.edit()
            .putString("audio_track_fp_json_$normalized", json)
            .putBoolean("audio_track_saved_$normalized", true)
            .putString("audio_track_id_$normalized", pref.trackId)
            .putString("audio_track_lang_$normalized", pref.language)
            .putString("audio_track_label_$normalized", pref.label)
            .putInt("audio_track_index_$normalized", pref.audioIndex)
            .apply()
    }

    fun getHudSlotAssignments(): Map<HudSlotPosition, QuickActionItem?> {
        val raw = prefs.getString("onyx_hud_slot_assignments_v3", null)
        if (raw.isNullOrBlank()) {
            return HudSlotPosition.entries.associateWith { it.defaultItem }
        }
        return try {
            val obj = JSONObject(raw)
            HudSlotPosition.entries.associateWith { slot ->
                if (!obj.has(slot.name) || obj.isNull(slot.name)) {
                    slot.defaultItem
                } else {
                    val itemName = obj.optString(slot.name, "")
                    if (itemName.isBlank() || itemName == "NONE" || itemName == QuickActionItem.DECODER_BADGE.name) null
                    else QuickActionItem.entries.find { it.name == itemName }
                }
            }
        } catch (_: Exception) {
            HudSlotPosition.entries.associateWith { it.defaultItem }
        }
    }

    fun saveHudSlotAssignments(assignments: Map<HudSlotPosition, QuickActionItem?>) {
        val obj = JSONObject()
        HudSlotPosition.entries.forEach { slot ->
            val item = assignments[slot]
            obj.put(slot.name, if (item == QuickActionItem.DECODER_BADGE) "NONE" else (item?.name ?: "NONE"))
        }
        prefs.edit().putString("onyx_hud_slot_assignments_v3", obj.toString()).apply()
    }

    // ========================================================================
    // STAGE 2 PERSISTENCE: AUDIO DSP, SUBTITLES, DISPLAY, BOOKMARKS & GESTURES
    // ========================================================================

    var swAudioPreferred: Boolean
        get() = prefs.getBoolean("stage2_sw_audio_preferred", false)
        set(value) = prefs.edit().putBoolean("stage2_sw_audio_preferred", value).apply()

    var stereoMode: StereoMode
        get() {
            val raw = prefs.getString("stage2_stereo_mode", StereoMode.STEREO.name)
            return StereoMode.entries.find { it.name == raw } ?: StereoMode.STEREO
        }
        set(value) = prefs.edit().putString("stage2_stereo_mode", value.name).apply()

    var audioSyncOffsetMs: Long
        get() = prefs.getLong("stage2_audio_sync_offset_ms", 0L)
        set(value) = prefs.edit().putLong("stage2_audio_sync_offset_ms", value).apply()

    var avSyncEnabled: Boolean
        get() = prefs.getBoolean("stage2_av_sync_enabled", true)
        set(value) = prefs.edit().putBoolean("stage2_av_sync_enabled", value).apply()

    var dialogueDrcEnabled: Boolean
        get() = prefs.getBoolean("stage2_dialogue_drc_enabled", false)
        set(value) = prefs.edit().putBoolean("stage2_dialogue_drc_enabled", value).apply()

    var eqEnabled: Boolean
        get() = prefs.getBoolean("stage2_eq_enabled", false)
        set(value) = prefs.edit().putBoolean("stage2_eq_enabled", value).apply()

    var eqPreset: EqPreset
        get() {
            val raw = prefs.getString("stage2_eq_preset", EqPreset.FLAT.name)
            return EqPreset.entries.find { it.name == raw } ?: EqPreset.FLAT
        }
        set(value) = prefs.edit().putString("stage2_eq_preset", value.name).apply()

    var bassBoostStrength: Int
        get() = prefs.getInt("stage2_bass_boost", 0)
        set(value) = prefs.edit().putInt("stage2_bass_boost", value).apply()

    fun getSavedEqBandLevel(bandIndex: Int, defaultMb: Int = 0): Int {
        return prefs.getInt("stage2_eq_band_$bandIndex", defaultMb)
    }

    fun setSavedEqBandLevel(bandIndex: Int, levelMb: Int) {
        prefs.edit().putInt("stage2_eq_band_$bandIndex", levelMb).apply()
    }

    var subtitleSyncOffsetMs: Long
        get() = prefs.getLong("stage2_sub_sync_offset_ms", 0L)
        set(value) = prefs.edit().putLong("stage2_sub_sync_offset_ms", value).apply()

    var subtitleSpeedMultiplier: Float
        get() = prefs.getFloat("stage2_sub_speed_mult", 1.0f)
        set(value) = prefs.edit().putFloat("stage2_sub_speed_mult", value).apply()

    var subtitleCustomization: SubtitleCustomization
        get() {
            val migratedV2 = prefs.getBoolean("subtitle_style_v2_migrated", false)
            var styleRaw = prefs.getString("stage2_sub_border_style", SubtitleBorderStyle.CRISP_OUTLINE.name)
            if (!migratedV2) {
                val editor = prefs.edit().putBoolean("subtitle_style_v2_migrated", true)
                if (styleRaw == SubtitleBorderStyle.NONE.name) {
                    styleRaw = SubtitleBorderStyle.CRISP_OUTLINE.name
                    editor.putString("stage2_sub_border_style", styleRaw)
                }
                editor.apply()
            }
            val border = SubtitleBorderStyle.entries.find { it.name == styleRaw }
                ?: SubtitleBorderStyle.CRISP_OUTLINE
            val onyxStyleRaw = prefs.getString("stage2_sub_onyx_style", OnyxSubtitleStyle.ONYX_PILL.name)
            val onyxStyle = OnyxSubtitleStyle.entries.find { it.name == onyxStyleRaw } ?: OnyxSubtitleStyle.ONYX_PILL
            val savedBottomMargin = prefs.getFloat("stage2_sub_bottom_margin", 42f)
            val verticalPosition = if (prefs.contains("stage2_sub_vertical_position")) {
                prefs.getFloat("stage2_sub_vertical_position", 0.10f).coerceIn(0f, 1.0f)
            } else if (prefs.contains("stage2_sub_bottom_margin")) {
                ((savedBottomMargin - 12f) / 300f).coerceIn(0f, 1.0f)
            } else {
                0.10f
            }
            return SubtitleCustomization(
                fontSizeSp = prefs.getFloat("stage2_sub_font_size", 22f),
                textColorHex = prefs.getLong("stage2_sub_color_hex", SubtitleColorOption.PURE_WHITE.hexColor),
                borderStyle = border,
                style = onyxStyle,
                backgroundOpacity = prefs.getFloat("stage2_sub_bg_opacity", 0f),
                bottomMarginDp = savedBottomMargin,
                subtitleVerticalPosition = verticalPosition,
                isBold = prefs.getBoolean("stage2_sub_bold", true)
            )
        }
        set(value) {
            prefs.edit()
                .putBoolean("subtitle_style_v2_migrated", true)
                .putFloat("stage2_sub_font_size", value.fontSizeSp)
                .putLong("stage2_sub_color_hex", value.textColorHex)
                .putString("stage2_sub_border_style", value.borderStyle.name)
                .putString("stage2_sub_onyx_style", value.style.name)
                .putFloat("stage2_sub_bg_opacity", value.backgroundOpacity)
                .putFloat("stage2_sub_bottom_margin", value.bottomMarginDp)
                .putFloat("stage2_sub_vertical_position", value.subtitleVerticalPosition.coerceIn(0f, 1.0f))
                .putBoolean("stage2_sub_bold", value.isBold)
                .apply()
        }

    fun getVideoSubtitlePreference(videoKey: String): SavedVideoSubtitlePreference? {
        val normalized = videoKey.trim()
        if (normalized.isEmpty()) return null
        val enabledKey = "sub_enabled_$normalized"
        val modeKey = "sub_mode_$normalized"
        if (!prefs.contains(enabledKey) && !prefs.contains(modeKey)) return null
        val enabled = prefs.getBoolean(enabledKey, false)
        val modeRaw = prefs.getString(modeKey, if (enabled) SavedSubtitleMode.EMBEDDED.name else SavedSubtitleMode.OFF.name)
        val mode = SavedSubtitleMode.entries.find { it.name == modeRaw }
            ?: if (enabled) SavedSubtitleMode.EMBEDDED else SavedSubtitleMode.OFF
        return SavedVideoSubtitlePreference(
            enabled = enabled && mode != SavedSubtitleMode.OFF,
            mode = if (!enabled) SavedSubtitleMode.OFF else mode,
            trackId = prefs.getString("sub_track_id_$normalized", null),
            trackLang = prefs.getString("sub_track_lang_$normalized", null),
            trackLabel = prefs.getString("sub_track_label_$normalized", null),
            trackIndex = prefs.getInt("sub_track_index_$normalized", -1),
            externalUri = prefs.getString("sub_external_uri_$normalized", null)
        )
    }

    fun saveVideoSubtitlePreference(videoKey: String, pref: SavedVideoSubtitlePreference) {
        val normalized = videoKey.trim()
        if (normalized.isEmpty()) return
        val effectiveEnabled = pref.enabled && pref.mode != SavedSubtitleMode.OFF
        val effectiveMode = if (effectiveEnabled) pref.mode else SavedSubtitleMode.OFF
        prefs.edit()
            .putBoolean("sub_enabled_$normalized", effectiveEnabled)
            .putString("sub_mode_$normalized", effectiveMode.name)
            .putString("sub_track_id_$normalized", pref.trackId)
            .putString("sub_track_lang_$normalized", pref.trackLang)
            .putString("sub_track_label_$normalized", pref.trackLabel)
            .putInt("sub_track_index_$normalized", pref.trackIndex)
            .putString("sub_external_uri_$normalized", pref.externalUri)
            .apply()
    }

    var openSubtitlesApiKey: String
        get() = prefs.getString("os_api_key", "")?.trim() ?: ""
        set(value) = prefs.edit().putString("os_api_key", value.trim()).apply()

    var openSubtitlesDefaultLanguage: String
        get() = prefs.getString("os_default_lang", "en") ?: "en"
        set(value) = prefs.edit().putString("os_default_lang", value.trim()).apply()

    var openSubtitlesUsername: String
        get() = prefs.getString("os_username", "")?.trim() ?: ""
        set(value) = prefs.edit().putString("os_username", value.trim()).apply()

    var openSubtitlesPassword: String
        get() = prefs.getString("os_password", "") ?: ""
        set(value) = prefs.edit().putString("os_password", value).apply()

    var openSubtitlesJwtToken: String
        get() = prefs.getString("os_jwt_token", "")?.trim() ?: ""
        set(value) = prefs.edit().putString("os_jwt_token", value.trim()).apply()

    var openSubtitlesBaseUrl: String
        get() = prefs.getString("os_base_url", "api.opensubtitles.com")
            ?.trim()
            ?.takeIf { it.isNotEmpty() } ?: "api.opensubtitles.com"
        set(value) = prefs.edit().putString("os_base_url", value.trim()).apply()

    var openSubtitlesAllowedDownloads: Int
        get() = prefs.getInt("os_allowed_downloads", -1)
        set(value) = prefs.edit().putInt("os_allowed_downloads", value).apply()

    var openSubtitlesRemainingDownloads: Int
        get() = prefs.getInt("os_remaining_downloads", -1)
        set(value) = prefs.edit().putInt("os_remaining_downloads", value).apply()

    var openSubtitlesResetTimeUtc: String
        get() = prefs.getString("os_reset_time_utc", "") ?: ""
        set(value) = prefs.edit().putString("os_reset_time_utc", value).apply()

    var openSubtitlesUserLevel: String
        get() = prefs.getString("os_user_level", "") ?: ""
        set(value) = prefs.edit().putString("os_user_level", value).apply()

    fun clearOpenSubtitlesSession() {
        prefs.edit()
            .remove("os_password")
            .remove("os_jwt_token")
            .remove("os_base_url")
            .remove("os_allowed_downloads")
            .remove("os_remaining_downloads")
            .remove("os_reset_time_utc")
            .remove("os_user_level")
            .apply()
    }

    var videoDisplaySettings: VideoDisplaySettings
        get() {
            val brightness = prefs.getFloat("stage2_disp_brightness", 0f).coerceIn(-50f, 50f)
            val contrast = prefs.getFloat("stage2_disp_contrast", 100f).coerceIn(50f, 150f)
            val saturation = prefs.getFloat("stage2_disp_saturation", 100f).coerceIn(0f, 200f)
            val warmth = prefs.getFloat("stage2_disp_warmth", 0f).coerceIn(0f, 100f)
            val shadowLift = prefs.getFloat("stage2_disp_shadow_lift", 0f).coerceIn(0f, 50f)
            val base = VideoDisplaySettings(
                brightnessOffset = brightness,
                contrastPercent = contrast,
                saturationPercent = saturation,
                warmthTint = warmth,
                shadowLiftPercent = shadowLift,
                picturePreset = com.example.model.VideoPicturePreset.ORIGINAL,
                mirrorHorizontally = prefs.getBoolean("stage2_disp_mirror", false),
                canvasRotationDeg = prefs.getInt("stage2_disp_rotation", 0),
                showBatteryAndClock = prefs.getBoolean("stage2_disp_battery_clock", true),
                showRemainingTimeOnTimeline = prefs.getBoolean("stage2_disp_rem_time", false),
                videoDisplayEnabled = prefs.getBoolean("stage2_disp_video_enabled", true),
                showQuickShortcutsRibbon = prefs.getBoolean("stage2_disp_shortcuts_ribbon", true)
            )
            val resolvedPreset = if (prefs.contains("stage2_disp_picture_preset")) {
                com.example.model.VideoPicturePreset.fromStoredName(
                    prefs.getString("stage2_disp_picture_preset", null)
                )
            } else {
                // Backward compatibility for installs & older JSON backups without a preset field
                com.example.model.VideoPicturePreset.matchFor(base)
                    ?: if (!base.hasActiveColorGrading()) com.example.model.VideoPicturePreset.ORIGINAL else null
            }
            return base.copy(picturePreset = resolvedPreset)
        }
        set(value) {
            prefs.edit()
                .putFloat("stage2_disp_brightness", value.brightnessOffset)
                .putFloat("stage2_disp_contrast", value.contrastPercent)
                .putFloat("stage2_disp_saturation", value.saturationPercent)
                .putFloat("stage2_disp_warmth", value.warmthTint)
                .putFloat("stage2_disp_shadow_lift", value.shadowLiftPercent)
                .putString("stage2_disp_picture_preset", value.picturePreset?.name ?: "CUSTOM")
                .putBoolean("stage2_disp_mirror", value.mirrorHorizontally)
                .putInt("stage2_disp_rotation", value.canvasRotationDeg)
                .putBoolean("stage2_disp_battery_clock", value.showBatteryAndClock)
                .putBoolean("stage2_disp_rem_time", value.showRemainingTimeOnTimeline)
                .putBoolean("stage2_disp_video_enabled", value.videoDisplayEnabled)
                .putBoolean("stage2_disp_shortcuts_ribbon", value.showQuickShortcutsRibbon)
                .apply()
        }

    var gestureConfig: GestureCustomizationConfig
        get() {
            val centerRaw = prefs.getString("stage2_gest_center_dt", CenterDoubleTapAction.PLAY_PAUSE.name)
            val singleRaw = prefs.getString("stage2_gest_single_tap", SingleTapAction.SHOW_HIDE_HUD.name)
            val lpRaw = prefs.getString("stage2_gest_long_press", LongPressAction.SPEED_FF.name)
            val sideRaw = prefs.getString("stage2_gest_indicator_side", IndicatorSideLayout.CROSS_HANDED.name)
            val scrubRaw = prefs.getString("stage2_gest_h_scrub", HorizontalScrubSensitivity.BALANCED.name)
            val hideRaw = prefs.getString("stage2_gest_hud_delay", HudAutoHideDelay.THREE_HALF_SEC.name)

            val legacyPinchZoom = prefs.getBoolean("stage2_gest_pinch_zoom", true)
            val pinchZoomEnabled = if (prefs.contains("stage2_gest_pinch_zoom_enabled")) {
                prefs.getBoolean("stage2_gest_pinch_zoom_enabled", legacyPinchZoom)
            } else {
                legacyPinchZoom
            }
            val rawPinchZoomAndPan = if (prefs.contains("stage2_gest_pinch_zoom_and_pan_enabled")) {
                prefs.getBoolean("stage2_gest_pinch_zoom_and_pan_enabled", legacyPinchZoom)
            } else {
                legacyPinchZoom
            }
            val pinchZoomAndPanEnabled = if (pinchZoomEnabled) rawPinchZoomAndPan else false

            return GestureCustomizationConfig(
                doubleTapSkipSec = doubleTapSkipSeconds,
                centerDoubleTapAction = CenterDoubleTapAction.entries.find { it.name == centerRaw }
                    ?: CenterDoubleTapAction.PLAY_PAUSE,
                doubleTapLeftRightSeekEnabled = prefs.getBoolean("stage2_gest_dt_lr_seek", true),
                singleTapAction = SingleTapAction.entries.find { it.name == singleRaw }
                    ?: SingleTapAction.SHOW_HIDE_HUD,
                longPressAction = LongPressAction.entries.find { it.name == lpRaw }
                    ?: LongPressAction.SPEED_FF,
                longPressSpeedMultiplier = prefs.getFloat("stage2_gest_lp_speed", 2.0f),
                indicatorSideLayout = IndicatorSideLayout.entries.find { it.name == sideRaw }
                    ?: IndicatorSideLayout.CROSS_HANDED,
                swipeSensitivityPercent = prefs.getInt("stage2_gest_swipe_sens", 100),
                horizontalScrubSensitivity = HorizontalScrubSensitivity.entries.find { it.name == scrubRaw }
                    ?: HorizontalScrubSensitivity.BALANCED,
                horizontalSeekSensitivity = prefs.getFloat("stage2_gest_h_seek_sens", 1.0f).coerceIn(0.5f, 2.5f),
                volumeSwipeSensitivity = prefs.getFloat("stage2_gest_vol_sens", 1.0f).coerceIn(0.5f, 2.5f),
                brightnessSwipeSensitivity = prefs.getFloat("stage2_gest_bright_sens", 1.0f).coerceIn(0.5f, 2.5f),
                pinchZoomSensitivity = prefs.getFloat("stage2_gest_pinch_sens", 1.0f).coerceIn(0.5f, 2.0f),
                menuDismissSensitivity = prefs.getFloat("stage2_gest_menu_dismiss_sens", 1.0f).coerceIn(0.5f, 2.0f),
                edgeSwipeDeadZoneDp = prefs.getInt("stage2_gest_edge_dead_zone_dp", 28).coerceIn(16, 44),
                volumeSwipeEnabled = prefs.getBoolean("stage2_gest_vol_swipe", true),
                brightnessSwipeEnabled = prefs.getBoolean("stage2_gest_bright_swipe", true),
                horizontalSeekEnabled = prefs.getBoolean("stage2_gest_h_seek", true),
                pinchZoomEnabled = pinchZoomEnabled,
                pinchZoomAndPanEnabled = pinchZoomAndPanEnabled,
                hudAutoHideDelay = HudAutoHideDelay.entries.find { it.name == hideRaw }
                    ?: HudAutoHideDelay.THREE_HALF_SEC,
                doubleTapBackToExit = prefs.getBoolean("stage2_gest_dt_back_exit", true)
            )
        }
        set(value) {
            doubleTapSkipSeconds = value.doubleTapSkipSec
            val effectivePinchZoom = value.pinchZoomEnabled
            val effectiveZoomAndPan = if (effectivePinchZoom) value.pinchZoomAndPanEnabled else false
            prefs.edit()
                .putString("stage2_gest_center_dt", value.centerDoubleTapAction.name)
                .putBoolean("stage2_gest_dt_lr_seek", value.doubleTapLeftRightSeekEnabled)
                .putString("stage2_gest_single_tap", value.singleTapAction.name)
                .putString("stage2_gest_long_press", value.longPressAction.name)
                .putFloat("stage2_gest_lp_speed", value.longPressSpeedMultiplier)
                .putString("stage2_gest_indicator_side", value.indicatorSideLayout.name)
                .putInt("stage2_gest_swipe_sens", value.swipeSensitivityPercent)
                .putString("stage2_gest_h_scrub", value.horizontalScrubSensitivity.name)
                .putFloat("stage2_gest_h_seek_sens", value.horizontalSeekSensitivity.coerceIn(0.5f, 2.5f))
                .putFloat("stage2_gest_vol_sens", value.volumeSwipeSensitivity.coerceIn(0.5f, 2.5f))
                .putFloat("stage2_gest_bright_sens", value.brightnessSwipeSensitivity.coerceIn(0.5f, 2.5f))
                .putFloat("stage2_gest_pinch_sens", value.pinchZoomSensitivity.coerceIn(0.5f, 2.0f))
                .putFloat("stage2_gest_menu_dismiss_sens", value.menuDismissSensitivity.coerceIn(0.5f, 2.0f))
                .putInt("stage2_gest_edge_dead_zone_dp", value.edgeSwipeDeadZoneDp.coerceIn(16, 44))
                .putBoolean("stage2_gest_vol_swipe", value.volumeSwipeEnabled)
                .putBoolean("stage2_gest_bright_swipe", value.brightnessSwipeEnabled)
                .putBoolean("stage2_gest_h_seek", value.horizontalSeekEnabled)
                .putBoolean("stage2_gest_pinch_zoom_enabled", effectivePinchZoom)
                .putBoolean("stage2_gest_pinch_zoom_and_pan_enabled", effectiveZoomAndPan)
                .putBoolean("stage2_gest_pinch_zoom", effectivePinchZoom)
                .putString("stage2_gest_hud_delay", value.hudAutoHideDelay.name)
                .putBoolean("stage2_gest_dt_back_exit", value.doubleTapBackToExit)
                .apply()
        }

    // ========================================================================
    // STAGE 3: PIN-PROTECTED PRIVATE VAULT
    // ========================================================================

    val isVaultPinConfigured: Boolean
        get() = !prefs.getString("stage3_vault_pin_sha256", null).isNullOrBlank()

    fun setVaultPin(pin: String, recoveryPhrase: String = "") {
        val hashed = sha256Hash(pin.trim())
        val editor = prefs.edit().putString("stage3_vault_pin_sha256", hashed)
        if (recoveryPhrase.isNotBlank()) {
            editor.putString("stage3_vault_recovery_sha256", sha256Hash(recoveryPhrase.trim().lowercase()))
        }
        editor.apply()
    }

    fun verifyVaultPin(pin: String): Boolean {
        val savedHash = prefs.getString("stage3_vault_pin_sha256", null) ?: return false
        return savedHash == sha256Hash(pin.trim())
    }

    fun verifyVaultRecoveryPhrase(phrase: String): Boolean {
        val savedHash = prefs.getString("stage3_vault_recovery_sha256", null) ?: return false
        return savedHash == sha256Hash(phrase.trim().lowercase())
    }

    val hasVaultRecoveryPhrase: Boolean
        get() = !prefs.getString("stage3_vault_recovery_sha256", null).isNullOrBlank()

    var lockedVaultUris: Set<String>
        get() = prefs.getStringSet("stage3_vault_locked_uris", emptySet())?.toSet() ?: emptySet()
        set(value) {
            prefs.edit().putStringSet("stage3_vault_locked_uris", value.toSet()).apply()
        }

    var vaultHiddenUris: Set<String>
        get() = lockedVaultUris
        set(value) {
            lockedVaultUris = value
        }

    fun lockVideosInVault(uris: Collection<String>): Set<String> {
        val updated = lockedVaultUris.toMutableSet().apply { addAll(uris) }
        lockedVaultUris = updated
        if (lastPlayedUri in uris) {
            lastPlayedUri = null
        }
        if (lastPublicLocalVideoUri in uris) {
            lastPublicLocalVideoUri = null
        }
        return updated
    }

    fun unlockVideosFromVault(uris: Collection<String>): Set<String> {
        val updated = lockedVaultUris.toMutableSet().apply { removeAll(uris.toSet()) }
        lockedVaultUris = updated
        return updated
    }

    var hasShownInitialStorageOnboarding: Boolean
        get() = prefs.getBoolean("onyx_has_shown_initial_storage_onboarding", false)
        set(value) {
            prefs.edit().putBoolean("onyx_has_shown_initial_storage_onboarding", value).apply()
        }

    var hasRequestedVideoPermissionOnce: Boolean
        get() = prefs.getBoolean("onyx_has_requested_video_permission_once", false)
        set(value) {
            prefs.edit().putBoolean("onyx_has_requested_video_permission_once", value).apply()
        }

    fun getVaultMediaEntries(): List<VaultMediaEntry> {
        val raw = prefs.getString("vault_items_json", null) ?: run {
            val metadataFile = java.io.File(appContext.filesDir, ".onyx_vault/vault_metadata.json")
            if (metadataFile.exists()) {
                try { metadataFile.readText() } catch (_: Exception) { null }
            } else null
        } ?: return emptyList()
        val entries = try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val addedSec = obj.optLong("dateAddedSec", System.currentTimeMillis() / 1000L)
                    val modifiedSec = obj.optLong("dateModifiedSec", addedSec)
                    val origLastModMs = obj.optLong(
                        "originalLastModified",
                        obj.optLong("originalLastModifiedMs", modifiedSec * 1000L)
                    )
                    add(
                        VaultMediaEntry(
                            originalUriString = obj.optString("originalUriString", ""),
                            originalFileName = obj.optString("originalFileName", "Vault_Video.mp4"),
                            originalPath = obj.optString("originalPath", ""),
                            originalBucketId = obj.optString("originalBucketId", "movies"),
                            originalBucketName = obj.optString("originalBucketName", "Movies"),
                            vaultFilePath = obj.optString("vaultFilePath", ""),
                            title = obj.optString("title", "Vault Video"),
                            durationMs = obj.optLong("durationMs", 0L),
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            width = obj.optInt("width", 1920),
                            height = obj.optInt("height", 1080),
                            dateAddedSec = addedSec,
                            dateModifiedSec = modifiedSec,
                            originalLastModifiedMs = origLastModMs,
                            mimeType = obj.optString("mimeType", "video/mp4"),
                            isHeaderLocked = obj.optBoolean("isHeaderLocked", false),
                            id = obj.optString("id", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
        OnyxVaultHeaderLock.syncRegistry(entries)
        return entries
    }

    fun saveVaultMediaEntries(entries: List<VaultMediaEntry>) {
        val arr = JSONArray()
        entries.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("isHeaderLocked", item.isHeaderLocked)
                    put("originalUriString", item.originalUriString)
                    put("originalFileName", item.originalFileName)
                    put("originalPath", item.originalPath)
                    put("originalBucketId", item.originalBucketId)
                    put("originalBucketName", item.originalBucketName)
                    put("vaultFilePath", item.vaultFilePath)
                    put("title", item.title)
                    put("durationMs", item.durationMs)
                    put("sizeBytes", item.sizeBytes)
                    put("width", item.width)
                    put("height", item.height)
                    put("dateAddedSec", item.dateAddedSec)
                    put("dateModifiedSec", item.dateModifiedSec)
                    put("originalLastModified", item.originalLastModifiedMs)
                    put("originalLastModifiedMs", item.originalLastModifiedMs)
                    put("mimeType", item.mimeType)
                }
            )
        }
        val jsonStr = arr.toString()
        prefs.edit().putString("vault_items_json", jsonStr).apply()
        OnyxVaultHeaderLock.syncRegistry(entries)
        try {
            val vaultDir = java.io.File(appContext.filesDir, ".onyx_vault").apply { mkdirs() }
            java.io.File(vaultDir, "vault_metadata.json").writeText(jsonStr)
        } catch (_: Exception) {
        }
    }

    fun addVaultMediaEntry(entry: VaultMediaEntry): List<VaultMediaEntry> {
        val current = getVaultMediaEntries().toMutableList()
        current.removeAll {
            it.originalUriString == entry.originalUriString ||
                (entry.vaultFilePath.isNotBlank() && it.vaultFilePath == entry.vaultFilePath)
        }
        current.add(0, entry)
        saveVaultMediaEntries(current)
        return current
    }

    fun removeVaultMediaEntry(uriOrVaultPath: String): List<VaultMediaEntry> {
        val updated = getVaultMediaEntries().filterNot {
            it.originalUriString == uriOrVaultPath ||
                it.vaultFilePath == uriOrVaultPath ||
                Uri.fromFile(java.io.File(it.vaultFilePath)).toString() == uriOrVaultPath
        }
        saveVaultMediaEntries(updated)
        return updated
    }

    private fun sha256Hash(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    // ========================================================================
    // STAGE 3: VIDEO PLAYLISTS & SMART AUTO-PLAYLISTS
    // ========================================================================

    private val orderedFavoritesPrefKey = "onyx_favorite_video_uris_ordered_v1"

    fun getOrderedFavoriteVideoUris(): List<String> {
        val raw = prefs.getString(orderedFavoritesPrefKey, null)
        val legacySet = prefs.getStringSet("stage3_favorite_video_uris", emptySet()) ?: emptySet()
        val ordered = LinkedHashSet<String>()
        if (!raw.isNullOrBlank()) {
            try {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val uri = arr.optString(i, "")
                    if (uri.isNotBlank()) ordered.add(uri)
                }
            } catch (_: Exception) {
                // Fall back to legacy string set safely
            }
        }
        // Merge any entries from legacy backups that only stored stage3_favorite_video_uris
        for (uri in legacySet) {
            if (uri.isNotBlank()) ordered.add(uri)
        }
        return ordered.toList()
    }

    private fun saveOrderedFavoriteVideoUris(uris: Collection<String>): Set<String> {
        val deduped = LinkedHashSet<String>()
        for (uri in uris) {
            if (uri.isNotBlank()) deduped.add(uri)
        }
        val arr = JSONArray()
        deduped.forEach { arr.put(it) }
        prefs.edit()
            .putString(orderedFavoritesPrefKey, arr.toString())
            .putStringSet("stage3_favorite_video_uris", HashSet(deduped))
            .apply()
        return deduped
    }

    var favoriteVideoUris: Set<String>
        get() = LinkedHashSet(getOrderedFavoriteVideoUris())
        set(value) {
            saveOrderedFavoriteVideoUris(value)
        }

    var watchLaterVideoUris: Set<String>
        get() = prefs.getStringSet("stage3_watch_later_video_uris", emptySet())?.toSet() ?: emptySet()
        set(value) {
            prefs.edit().putStringSet("stage3_watch_later_video_uris", value.toSet()).apply()
        }

    fun toggleFavoriteVideo(uriString: String): Set<String> {
        if (uriString.isBlank()) return favoriteVideoUris
        val cur = getOrderedFavoriteVideoUris().toMutableList()
        if (cur.contains(uriString)) {
            cur.remove(uriString)
        } else {
            cur.add(0, uriString)
        }
        return saveOrderedFavoriteVideoUris(cur)
    }

    fun setFavoriteVideo(
        uriString: String,
        isFavorite: Boolean,
        insertIndex: Int? = null
    ): Set<String> {
        if (uriString.isBlank()) return favoriteVideoUris
        val cur = getOrderedFavoriteVideoUris().toMutableList()
        cur.remove(uriString)
        if (isFavorite) {
            val safeIdx = (insertIndex ?: 0).coerceIn(0, cur.size)
            cur.add(safeIdx, uriString)
        }
        return saveOrderedFavoriteVideoUris(cur)
    }

    fun toggleWatchLaterVideo(uriString: String): Set<String> {
        val cur = watchLaterVideoUris.toMutableSet()
        if (!cur.add(uriString)) cur.remove(uriString)
        watchLaterVideoUris = cur
        return cur
    }

    fun getCustomPlaylists(): List<VideoPlaylist> {
        val raw = prefs.getString("stage3_custom_playlists_json", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").ifBlank { continue }
                    val name = obj.optString("name", "").ifBlank { "Playlist ${i + 1}" }
                    val urisArr = obj.optJSONArray("videoUris") ?: JSONArray()
                    val uris = buildList {
                        for (j in 0 until urisArr.length()) {
                            val u = urisArr.optString(j, "")
                            if (u.isNotBlank()) add(u)
                        }
                    }.distinct()
                    val created = when {
                        obj.has("createdAtMs") -> obj.optLong("createdAtMs", 0L)
                        obj.has("createdAt") -> obj.optLong("createdAt", 0L)
                        else -> 0L
                    }
                    add(
                        VideoPlaylist(
                            id = id,
                            name = name,
                            description = obj.optString("description", ""),
                            videoUris = uris,
                            createdAtMs = created,
                            isSmartPlaylist = false
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun createCustomPlaylist(
        name: String,
        description: String = "",
        initialUris: List<String> = emptyList()
    ): List<VideoPlaylist> {
        val current = getCustomPlaylists().toMutableList()
        val uniqueSuffix = java.util.UUID.randomUUID().toString().take(6)
        val newPl = VideoPlaylist(
            id = "pl_${System.currentTimeMillis()}_$uniqueSuffix",
            name = name.trim().ifBlank { "New Playlist ${current.size + 1}" },
            description = description.trim(),
            videoUris = initialUris.filter { it.isNotBlank() }.distinct(),
            createdAtMs = System.currentTimeMillis()
        )
        current.add(0, newPl)
        saveCustomPlaylists(current)
        return current
    }

    fun renameCustomPlaylist(
        playlistId: String,
        newName: String,
        newDescription: String
    ): List<VideoPlaylist> {
        val updated = getCustomPlaylists().map { pl ->
            if (pl.id == playlistId) {
                pl.copy(
                    name = newName.trim().ifBlank { pl.name },
                    description = newDescription.trim()
                )
            } else pl
        }
        saveCustomPlaylists(updated)
        return updated
    }

    fun deleteCustomPlaylist(playlistId: String): List<VideoPlaylist> {
        val updated = getCustomPlaylists().filterNot { it.id == playlistId }
        saveCustomPlaylists(updated)
        return updated
    }

    fun addVideosToPlaylist(playlistId: String, uris: Collection<String>): List<VideoPlaylist> {
        val cleaned = uris.filter { it.isNotBlank() }
        val updated = getCustomPlaylists().map { pl ->
            if (pl.id == playlistId) {
                pl.copy(videoUris = (pl.videoUris + cleaned).distinct())
            } else pl
        }
        saveCustomPlaylists(updated)
        return updated
    }

    fun toggleVideosInPlaylist(playlistId: String, uris: Collection<String>): Pair<List<VideoPlaylist>, Boolean> {
        val cleaned = uris.filter { it.isNotBlank() }.distinct()
        if (cleaned.isEmpty()) return getCustomPlaylists() to false
        var added = true
        val updated = getCustomPlaylists().map { pl ->
            if (pl.id == playlistId) {
                val allPresent = cleaned.all { it in pl.videoUris }
                if (allPresent) {
                    added = false
                    pl.copy(videoUris = pl.videoUris.filterNot { it in cleaned })
                } else {
                    added = true
                    pl.copy(videoUris = (pl.videoUris + cleaned).distinct())
                }
            } else pl
        }
        saveCustomPlaylists(updated)
        return updated to added
    }

    fun removeVideoFromPlaylist(playlistId: String, uriString: String): List<VideoPlaylist> {
        val updated = getCustomPlaylists().map { pl ->
            if (pl.id == playlistId) {
                pl.copy(videoUris = pl.videoUris.filterNot { it == uriString })
            } else pl
        }
        saveCustomPlaylists(updated)
        return updated
    }

    fun insertVideoInPlaylistAt(playlistId: String, uriString: String, index: Int): List<VideoPlaylist> {
        if (uriString.isBlank()) return getCustomPlaylists()
        val updated = getCustomPlaylists().map { pl ->
            if (pl.id == playlistId) {
                val mutable = pl.videoUris.filterNot { it == uriString }.toMutableList()
                val safeIdx = index.coerceIn(0, mutable.size)
                mutable.add(safeIdx, uriString)
                pl.copy(videoUris = mutable)
            } else pl
        }
        saveCustomPlaylists(updated)
        return updated
    }

    fun moveVideoInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int): List<VideoPlaylist> {
        val updated = getCustomPlaylists().map { pl ->
            if (pl.id == playlistId && fromIndex in pl.videoUris.indices && toIndex in pl.videoUris.indices) {
                val mutable = pl.videoUris.toMutableList()
                val item = mutable.removeAt(fromIndex)
                mutable.add(toIndex, item)
                pl.copy(videoUris = mutable)
            } else pl
        }
        saveCustomPlaylists(updated)
        return updated
    }

    private fun saveCustomPlaylists(list: List<VideoPlaylist>) {
        val arr = JSONArray()
        list.forEach { pl ->
            val urisJson = JSONArray()
            pl.videoUris.forEach { urisJson.put(it) }
            arr.put(
                JSONObject().apply {
                    put("id", pl.id)
                    put("name", pl.name)
                    put("description", pl.description)
                    put("videoUris", urisJson)
                    put("createdAtMs", pl.createdAtMs)
                }
            )
        }
        prefs.edit().putString("stage3_custom_playlists_json", arr.toString()).apply()
    }

    // ========================================================================
    // STAGE 3 & ONYX: COMPLETE GLOBAL SETTINGS SUITE
    // ========================================================================

    var dynamicCinemaLastColor: Int
        get() = prefs.getInt("dynamic_cinema_last_color", 0xFF1E2126.toInt())
        set(value) {
            prefs.edit().putInt("dynamic_cinema_last_color", value).apply()
        }

    var globalSettings: NocturneGlobalSettings
        get() {
            val appUiThemeRaw = prefs.getString("app_ui_theme", com.example.model.AppUiTheme.PURE_ONYX.name)
            val baseModeRaw = prefs.getString("onyx_base_theme_mode", com.example.model.AppBaseThemeMode.AMOLED.name)
            val accentRaw = prefs.getString("stage3_set_accent", AccentThemeOption.OBSIDIAN_MONOCHROME.name)
            val controlsThemeRaw = prefs.getString("onyx_player_controls_theme", com.example.model.PlayerControlsTheme.DEFAULT_ONYX_CLASSIC.name)
            val sliderThemeRaw = prefs.getString("onyx_player_slider_theme", com.example.model.PlayerSliderTheme.DEFAULT.name)
            val newTagRaw = prefs.getString("stage3_set_new_tag", NewTagPeriod.DAYS_7.name)
            val hudStyleRaw = prefs.getString("stage3_set_hud_style", HudGlassStyle.DEEP_OBSIDIAN.name)
            val orientRaw = prefs.getString("stage3_set_orientation", DefaultOrientationOption.AUTO_VIDEO_ASPECT.name)
            val cutoutRaw = prefs.getString("stage3_set_cutout", CutoutMode.EXTEND_INTO_CUTOUT.name)
            val resumeRaw = prefs.getString("stage3_set_resume_mode", ResumeMode.RESUME_AUTOMATICALLY.name)
            val outChRaw = prefs.getString("stage3_set_audio_out_ch", AudioOutputChannelMode.AUTO.name)

            val savedExtensions = prefs.getStringSet(
                "stage3_set_enabled_extensions",
                NocturneGlobalSettings.DEFAULT_VIDEO_EXTENSIONS
            )?.toSet() ?: NocturneGlobalSettings.DEFAULT_VIDEO_EXTENSIONS

            val hiddenFolders = prefs.getStringSet("stage3_set_hidden_folders", emptySet())?.toSet() ?: emptySet()
            val hiddenFolderPaths = prefs.getStringSet("onyx_hidden_folder_paths_v1", emptySet())?.toSet() ?: emptySet()
            val swipeRightRaw = prefs.getString("onyx_video_swipe_right_action", ListSwipeAction.MOVE_TO_VAULT.name)
            val swipeLeftRaw = prefs.getString("onyx_video_swipe_left_action", ListSwipeAction.DELETE.name)
            val folderSwipeRightRaw = prefs.getString("onyx_folder_swipe_right_action", FolderSwipeAction.PLAY.name)
            val folderSwipeLeftRaw = prefs.getString("onyx_folder_swipe_left_action", FolderSwipeAction.HIDE.name)
            val cornerStyleRaw = prefs.getString("onyx_thumbnail_corner_style", com.example.model.ThumbnailCornerStyle.BALANCED_10DP.name)
            val rowDensityRaw = prefs.getString("onyx_list_row_density", com.example.model.ListRowDensity.COMFORTABLE.name)
            val bgPipBehaviorRaw = prefs.getString(
                "onyx_bg_pip_behavior",
                com.example.model.BackgroundPipBehavior.AUTO_PIP.name
            )
            val pipWindowModeRaw = prefs.getString(
                "onyx_bg_pip_window_mode",
                com.example.model.PipWindowMode.SYSTEM_PIP.name
            )

            val rawSavedAspectRatios = prefs.getStringSet(
                "onyx_enabled_aspect_ratios_v2",
                null
            )?.toSet()
            val savedAspectRatios = if (rawSavedAspectRatios.isNullOrEmpty()) {
                NocturneGlobalSettings.DEFAULT_ASPECT_RATIOS
            } else {
                rawSavedAspectRatios.mapNotNull { token ->
                    AspectRatioMode.entries.find {
                        it.label.equals(token, ignoreCase = true) ||
                            it.name.equals(token, ignoreCase = true)
                    }?.label
                }.toSet().ifEmpty { NocturneGlobalSettings.DEFAULT_ASPECT_RATIOS }
            }

            return NocturneGlobalSettings(
                appUiTheme = com.example.model.AppUiTheme.entries.find { it.name == appUiThemeRaw }
                    ?: com.example.model.AppUiTheme.PURE_ONYX,
                baseThemeMode = com.example.model.AppBaseThemeMode.entries.find { it.name == baseModeRaw }
                    ?: com.example.model.AppBaseThemeMode.AMOLED,
                accentTheme = AccentThemeOption.entries.find { it.name == accentRaw }
                    ?: AccentThemeOption.OBSIDIAN_MONOCHROME,
                playerControlsTheme = com.example.model.PlayerControlsTheme.entries.find { it.name == controlsThemeRaw }
                    ?: com.example.model.PlayerControlsTheme.DEFAULT_ONYX_CLASSIC,
                playerSliderTheme = com.example.model.PlayerSliderTheme.entries.find { it.name == sliderThemeRaw }
                    ?: com.example.model.PlayerSliderTheme.DEFAULT,
                hudGlassStyle = HudGlassStyle.fromStorageName(hudStyleRaw),
                glassBorderGlowIntensity = prefs.getFloat("onyx_glass_border_glow", 0.35f),
                thumbnailCornerStyle = com.example.model.ThumbnailCornerStyle.entries.find { it.name == cornerStyleRaw }
                    ?: com.example.model.ThumbnailCornerStyle.BALANCED_10DP,
                listRowDensity = com.example.model.ListRowDensity.entries.find { it.name == rowDensityRaw }
                    ?: com.example.model.ListRowDensity.COMFORTABLE,
                topAtmosphericHeaderGlow = prefs.getBoolean("onyx_top_atmospheric_glow", true),
                highlightLastMediaInFolder = prefs.getBoolean("stage3_set_highlight_last", true),
                scrollToLastMedia = prefs.getBoolean("stage3_set_scroll_to_last", false),
                selectThumbnailToMultiSelect = prefs.getBoolean("stage3_set_select_thumb", false),
                showFloatingResumeMiniBar = prefs.getBoolean("stage3_set_show_mini_bar", true),
                bottomNavTabs = BottomTab.sanitizeTabs(
                    prefs.getString("onyx_bottom_nav_tabs_v1", null)?.split(",")
                ),
                newTagPeriod = NewTagPeriod.entries.find { it.name == newTagRaw } ?: NewTagPeriod.DAYS_7,
                hiddenFolderBucketIds = hiddenFolders,
                hiddenFolderPaths = hiddenFolderPaths,
                listSwipeGesturesEnabled = prefs.getBoolean("onyx_list_swipe_gestures_enabled", true),
                videoSwipeRightAction = ListSwipeAction.fromStorageName(
                    swipeRightRaw,
                    ListSwipeAction.MOVE_TO_VAULT
                ),
                videoSwipeLeftAction = ListSwipeAction.fromStorageName(
                    swipeLeftRaw,
                    ListSwipeAction.DELETE
                ),
                folderSwipeRightAction = FolderSwipeAction.fromStorageName(
                    folderSwipeRightRaw,
                    FolderSwipeAction.PLAY
                ),
                folderSwipeLeftAction = FolderSwipeAction.fromStorageName(
                    folderSwipeLeftRaw,
                    FolderSwipeAction.HIDE
                ),
                swipeHomeFoldersEnabled = prefs.getBoolean("onyx_list_swipe_home_folders_enabled", true),
                swipeHistoryEnabled = prefs.getBoolean("onyx_list_swipe_history_enabled", true),
                swipeVaultEnabled = prefs.getBoolean("onyx_list_swipe_private_space_enabled", true),
                enabledFileExtensions = savedExtensions,
                showResolutionBadge = prefs.getBoolean("onyx_show_resolution_badge", true),
                showFileSize = prefs.getBoolean("onyx_show_file_size", true),
                showFileExtension = prefs.getBoolean("onyx_show_file_extension", true),
                showNewTag = prefs.getBoolean("onyx_show_new_tag", true),
                showFolderVideoCount = prefs.getBoolean("onyx_show_folder_video_count", true),
                showFolderTotalSize = prefs.getBoolean("onyx_show_folder_total_size", true),
                showFolderNewTag = prefs.getBoolean("onyx_show_folder_new_tag", true),

                defaultOrientation = DefaultOrientationOption.entries.find { it.name == orientRaw }
                    ?: DefaultOrientationOption.AUTO_VIDEO_ASPECT,
                cutoutMode = CutoutMode.entries.find { it.name == cutoutRaw } ?: CutoutMode.EXTEND_INTO_CUTOUT,
                showScreenLockButton = prefs.getBoolean("stage3_set_show_lock_btn", true),
                rememberBrightnessAcrossSessions = prefs.getBoolean("onyx_rem_state_screen_brightness", false),
                fastKeyframeScrubbing = prefs.getBoolean("stage3_set_fast_scrub", true),
                useSeekPreviewCard = prefs.getBoolean("onyx_use_seek_preview_card", true),
                quickZoomEnabled = prefs.getBoolean("stage3_set_quick_zoom", true),
                showChaptersOnPlayer = prefs.getBoolean("onyx_show_chapters_on_player", true),
                resumeMode = ResumeMode.entries.find { it.name == resumeRaw } ?: ResumeMode.RESUME_AUTOMATICALLY,
                enabledAspectRatios = savedAspectRatios,
                rememberState = run {
                    val speedAll = prefs.getBoolean("onyx_rem_state_speed_all_videos", false)
                    val speedPerVideo = if (speedAll) {
                        false
                    } else {
                        prefs.getBoolean("onyx_rem_state_speed_per_video", true)
                    }
                    RememberStateConfig(
                        loopMode = prefs.getBoolean("onyx_rem_state_loop_mode", true),
                        playbackSpeedPerVideo = speedPerVideo,
                        aspectRatio = prefs.getBoolean("onyx_rem_state_aspect_ratio", true),
                        playbackSpeedAllVideos = speedAll,
                        backgroundPlay = prefs.getBoolean("onyx_rem_state_background_play", false),
                        shuffle = prefs.getBoolean("onyx_rem_state_shuffle", false),
                        mute = prefs.getBoolean("onyx_rem_state_mute", false),
                        pipMode = prefs.getBoolean("onyx_rem_state_pip_mode", false),
                        abRepeat = prefs.getBoolean("onyx_rem_state_ab_repeat", false),
                        equalizer = prefs.getBoolean("onyx_rem_state_equalizer", false),
                        nightMode = prefs.getBoolean("onyx_rem_state_night_mode", false),
                        screenBrightness = prefs.getBoolean("onyx_rem_state_screen_brightness", false),
                        audioTrack = prefs.getBoolean("onyx_rem_state_audio_track", true)
                    )
                },
                backgroundPipBehavior = com.example.model.BackgroundPipBehavior.entries
                    .find { it.name == bgPipBehaviorRaw }
                    ?: com.example.model.BackgroundPipBehavior.AUTO_PIP,
                pipWindowMode = com.example.model.PipWindowMode.entries
                    .find { it.name == pipWindowModeRaw }
                    ?: com.example.model.PipWindowMode.SYSTEM_PIP,
                smoothSwitchAudioFade = prefs.getBoolean("onyx_bg_pip_smooth_switch_fade", true),
                pipAutoPauseWhenDismissed = prefs.getBoolean("onyx_bg_pip_pause_on_dismiss", true),
                popupRememberSizeAndPosition = prefs.getBoolean("onyx_bg_pip_remember_popup_bounds", true),

                hwPlusLocalDefault = prefs.getBoolean("stage3_set_hwplus_local", true),
                hwPlusNetworkDefault = prefs.getBoolean("stage3_set_hwplus_network", true),
                tryHwIfHwPlusFails = prefs.getBoolean("stage3_set_try_hw_fallback", true),
                tryHwPlusIfHwFails = prefs.getBoolean("stage3_set_try_hwplus_fallback", true),
                hwPlusAudioOnSwVideo = prefs.getBoolean("stage3_set_hwplus_audio_on_sw", true),
                correctAspectRatio = prefs.getBoolean("stage3_set_correct_ar", true),
                calibratePlaybackPositionSec = prefs.getFloat("stage3_set_calibrate_sec", 0.00f),

                audioOutputChannelMode = AudioOutputChannelMode.entries.find { it.name == outChRaw }
                    ?: AudioOutputChannelMode.AUTO,
                pauseOnAudioFocusLoss = prefs.getBoolean("stage3_set_pause_focus_loss", true),
                autoPauseOnHeadphoneDisconnect = prefs.getBoolean("stage3_set_pause_headphone", true),
                preferredAudioLanguage = prefs.getString("onyx_preferred_audio_lang", "")?.trim() ?: "",
                preferredSubtitleLanguage = prefs.getString("onyx_preferred_subtitle_lang", "")?.trim() ?: "",
                autoLoadMatchingSrt = prefs.getBoolean("stage3_set_autoload_srt", true),
                liveDecoderDebugOverlay = prefs.getBoolean("stage3_set_debug_overlay", false),
                showStartupAnimation = prefs.getBoolean(
                    "onyx_show_startup_animation",
                    prefs.getBoolean(KEY_SHOW_STARTUP_ANIMATION_FAST, true)
                )
            )
        }
        set(value) {
            val safeAspectSet = value.enabledAspectRatios.mapNotNull { token ->
                AspectRatioMode.entries.find {
                    it.label.equals(token, ignoreCase = true) ||
                        it.name.equals(token, ignoreCase = true)
                }?.label
            }.toSet().ifEmpty { setOf(AspectRatioMode.FIT.label) }
            val rem = value.rememberState
            val normalizedSpeedAll = rem.playbackSpeedAllVideos && !rem.playbackSpeedPerVideo
            val normalizedSpeedPer = rem.playbackSpeedPerVideo && !normalizedSpeedAll
            prefs.edit()
                .putString("app_ui_theme", value.appUiTheme.name)
                .putString("onyx_base_theme_mode", value.baseThemeMode.name)
                .putString("stage3_set_accent", value.accentTheme.name)
                .putString("onyx_player_controls_theme", value.playerControlsTheme.name)
                .putString("onyx_player_slider_theme", value.playerSliderTheme.name)
                .putString("stage3_set_hud_style", value.hudGlassStyle.name)
                .putFloat("onyx_glass_border_glow", value.glassBorderGlowIntensity)
                .putString("onyx_thumbnail_corner_style", value.thumbnailCornerStyle.name)
                .putString("onyx_list_row_density", value.listRowDensity.name)
                .putBoolean("onyx_top_atmospheric_glow", value.topAtmosphericHeaderGlow)
                .putBoolean("stage3_set_highlight_last", value.highlightLastMediaInFolder)
                .putBoolean("stage3_set_scroll_to_last", value.scrollToLastMedia)
                .putBoolean("stage3_set_select_thumb", value.selectThumbnailToMultiSelect)
                .putBoolean("stage3_set_show_mini_bar", value.showFloatingResumeMiniBar)
                .putString(
                    "onyx_bottom_nav_tabs_v1",
                    BottomTab.sanitizeTabs(value.bottomNavTabs.map { it.name }).joinToString(",") { it.name }
                )
                .putString("stage3_set_new_tag", value.newTagPeriod.name)
                .putStringSet("stage3_set_hidden_folders", value.hiddenFolderBucketIds)
                .putStringSet("onyx_hidden_folder_paths_v1", value.hiddenFolderPaths)
                .putBoolean("onyx_list_swipe_gestures_enabled", value.listSwipeGesturesEnabled)
                .putString("onyx_video_swipe_right_action", value.videoSwipeRightAction.name)
                .putString("onyx_video_swipe_left_action", value.videoSwipeLeftAction.name)
                .putString("onyx_folder_swipe_right_action", value.folderSwipeRightAction.name)
                .putString("onyx_folder_swipe_left_action", value.folderSwipeLeftAction.name)
                .putBoolean("onyx_list_swipe_home_folders_enabled", value.swipeHomeFoldersEnabled)
                .putBoolean("onyx_list_swipe_history_enabled", value.swipeHistoryEnabled)
                .putBoolean("onyx_list_swipe_private_space_enabled", value.swipeVaultEnabled)
                .putStringSet("stage3_set_enabled_extensions", value.enabledFileExtensions)
                .putBoolean("onyx_show_resolution_badge", value.showResolutionBadge)
                .putBoolean("onyx_show_file_size", value.showFileSize)
                .putBoolean("onyx_show_file_extension", value.showFileExtension)
                .putBoolean("onyx_show_new_tag", value.showNewTag)
                .putBoolean("onyx_show_folder_video_count", value.showFolderVideoCount)
                .putBoolean("onyx_show_folder_total_size", value.showFolderTotalSize)
                .putBoolean("onyx_show_folder_new_tag", value.showFolderNewTag)
                .putString("stage3_set_orientation", value.defaultOrientation.name)
                .putString("stage3_set_cutout", value.cutoutMode.name)
                .putBoolean("stage3_set_show_lock_btn", value.showScreenLockButton)
                .putBoolean("stage3_set_rem_brightness", rem.screenBrightness)
                .putBoolean("onyx_rem_state_loop_mode", rem.loopMode)
                .putBoolean("onyx_rem_state_speed_per_video", normalizedSpeedPer)
                .putBoolean("onyx_rem_state_aspect_ratio", rem.aspectRatio)
                .putBoolean("onyx_rem_state_speed_all_videos", normalizedSpeedAll)
                .putBoolean("onyx_rem_state_background_play", rem.backgroundPlay)
                .putBoolean("onyx_rem_state_shuffle", rem.shuffle)
                .putBoolean("onyx_rem_state_mute", rem.mute)
                .putBoolean("onyx_rem_state_pip_mode", rem.pipMode)
                .putBoolean("onyx_rem_state_ab_repeat", rem.abRepeat)
                .putBoolean("onyx_rem_state_equalizer", rem.equalizer)
                .putBoolean("onyx_rem_state_night_mode", rem.nightMode)
                .putBoolean("onyx_rem_state_screen_brightness", rem.screenBrightness)
                .putBoolean("onyx_rem_state_audio_track", rem.audioTrack)
                .putBoolean("stage3_set_fast_scrub", value.fastKeyframeScrubbing)
                .putBoolean("onyx_use_seek_preview_card", value.useSeekPreviewCard)
                .putBoolean("stage3_set_quick_zoom", value.quickZoomEnabled)
                .putBoolean("onyx_show_chapters_on_player", value.showChaptersOnPlayer)
                .putString("stage3_set_resume_mode", value.resumeMode.name)
                .putStringSet("onyx_enabled_aspect_ratios_v2", safeAspectSet)
                .putString("onyx_bg_pip_behavior", value.backgroundPipBehavior.name)
                .putString("onyx_bg_pip_window_mode", value.pipWindowMode.name)
                .putBoolean("onyx_bg_pip_smooth_switch_fade", value.smoothSwitchAudioFade)
                .putBoolean("onyx_bg_pip_pause_on_dismiss", value.pipAutoPauseWhenDismissed)
                .putBoolean("onyx_bg_pip_remember_popup_bounds", value.popupRememberSizeAndPosition)
                .putBoolean("stage3_set_hwplus_local", value.hwPlusLocalDefault)
                .putBoolean("stage3_set_hwplus_network", value.hwPlusNetworkDefault)
                .putBoolean("stage3_set_try_hw_fallback", value.tryHwIfHwPlusFails)
                .putBoolean("stage3_set_try_hwplus_fallback", value.tryHwPlusIfHwFails)
                .putBoolean("stage3_set_hwplus_audio_on_sw", value.hwPlusAudioOnSwVideo)
                .putBoolean("stage3_set_correct_ar", value.correctAspectRatio)
                .putFloat("stage3_set_calibrate_sec", value.calibratePlaybackPositionSec)
                .putString("stage3_set_audio_out_ch", value.audioOutputChannelMode.name)
                .putBoolean("stage3_set_pause_focus_loss", value.pauseOnAudioFocusLoss)
                .putBoolean("stage3_set_pause_headphone", value.autoPauseOnHeadphoneDisconnect)
                .putString("onyx_preferred_audio_lang", value.preferredAudioLanguage.trim().lowercase(Locale.US))
                .putString("onyx_preferred_subtitle_lang", value.preferredSubtitleLanguage.trim().lowercase(Locale.US))
                .putBoolean("stage3_set_autoload_srt", value.autoLoadMatchingSrt)
                .putBoolean("stage3_set_debug_overlay", value.liveDecoderDebugOverlay)
                .putBoolean("onyx_show_startup_animation", value.showStartupAnimation)
                .putBoolean(KEY_SHOW_STARTUP_ANIMATION_FAST, value.showStartupAnimation)
                .apply()
        }

    var favoriteStreamUris: Set<String>
        get() = prefs.getStringSet("stage3_favorite_stream_uris", emptySet())?.toSet() ?: emptySet()
        set(value) {
            prefs.edit().putStringSet("stage3_favorite_stream_uris", value.toSet()).apply()
        }

    fun toggleFavoriteStream(uriString: String): Set<String> {
        val cur = favoriteStreamUris.toMutableSet()
        if (!cur.add(uriString)) cur.remove(uriString)
        favoriteStreamUris = cur
        return cur
    }

    fun resetAllSettingsToFactoryDefaults() {
        defaultDecoderMode = DecoderMode.HW_PLUS
        viewMode = ViewMode.ALL_FOLDERS
        layoutMode = LayoutMode.LIST
        folderViewMode = FolderViewMode.CLEAN_LIST
        folderLayoutStyles = FolderLayoutStyles()
        sortField = SortField.DATE
        sortOrder = SortOrder.NEWEST_FIRST
        doubleTapSkipSeconds = 10
        volumeBoostEnabled = true
        backgroundPlayEnabled = false
        nightModeEnabled = false
        savedLoopMode = LoopMode.OFF
        globalPlaybackSpeed = 1.0f
        savedShuffleEnabled = false
        savedMuteEnabled = false
        savedPipPreferenceEnabled = false
        swAudioPreferred = false
        stereoMode = StereoMode.STEREO
        audioSyncOffsetMs = 0L
        avSyncEnabled = true
        dialogueDrcEnabled = false
        eqEnabled = false
        eqPreset = EqPreset.FLAT
        bassBoostStrength = 0
        for (bandIdx in 0..4) {
            setSavedEqBandLevel(bandIdx, 0)
        }
        subtitleSyncOffsetMs = 0L
        subtitleSpeedMultiplier = 1.0f
        subtitleCustomization = SubtitleCustomization()
        videoDisplaySettings = VideoDisplaySettings()
        gestureConfig = GestureCustomizationConfig()
        globalSettings = NocturneGlobalSettings()
        playerAspectLandscape = AspectRatioMode.FIT
        playerAspectPortrait = AspectRatioMode.FIT
        pinnedRibbonIds = QuickActionItem.entries.filter { it.defaultPinned }.map { it.id }
        saveHudSlotAssignments(HudSlotPosition.entries.associateWith { it.defaultItem })
        clearSavedPopupWindowBounds()
    }

    var savedPopupWidthPx: Int
        get() = prefs.getInt("onyx_popup_width_px", -1)
        set(value) {
            prefs.edit().putInt("onyx_popup_width_px", value).apply()
        }

    var savedPopupX: Int
        get() = prefs.getInt("onyx_popup_pos_x", Int.MIN_VALUE)
        set(value) {
            prefs.edit().putInt("onyx_popup_pos_x", value).apply()
        }

    var savedPopupY: Int
        get() = prefs.getInt("onyx_popup_pos_y", Int.MIN_VALUE)
        set(value) {
            prefs.edit().putInt("onyx_popup_pos_y", value).apply()
        }

    fun clearSavedPopupWindowBounds() {
        prefs.edit()
            .remove("onyx_popup_width_px")
            .remove("onyx_popup_pos_x")
            .remove("onyx_popup_pos_y")
            .apply()
    }

    // ========================================================================
    // BOOKMARKS, PROGRESS & STREAM PERSISTENCE
    // ========================================================================

    fun getBookmarks(uriString: String): List<VideoBookmark> {
        val raw = prefs.getString(bookmarkKey(uriString), null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        VideoBookmark(
                            id = obj.getString("id"),
                            videoUriString = uriString,
                            positionMs = obj.getLong("positionMs"),
                            label = obj.getString("label"),
                            createdAtMs = obj.optLong("createdAtMs", 0L)
                        )
                    )
                }
            }.sortedBy { it.positionMs }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun addBookmark(uriString: String, positionMs: Long, label: String): List<VideoBookmark> {
        val current = getBookmarks(uriString).toMutableList()
        val newBookmark = VideoBookmark(
            id = "bm_${System.currentTimeMillis()}_${positionMs}",
            videoUriString = uriString,
            positionMs = positionMs,
            label = label.ifBlank { "Bookmark at ${com.example.model.formatDuration(positionMs)}" },
            createdAtMs = System.currentTimeMillis()
        )
        current.add(newBookmark)
        val sorted = current.sortedBy { it.positionMs }
        saveBookmarkList(uriString, sorted)
        return sorted
    }

    fun deleteBookmark(uriString: String, bookmarkId: String): List<VideoBookmark> {
        val updated = getBookmarks(uriString).filterNot { it.id == bookmarkId }
        saveBookmarkList(uriString, updated)
        return updated
    }

    private fun saveBookmarkList(uriString: String, list: List<VideoBookmark>) {
        val arr = JSONArray()
        list.forEach { bm ->
            arr.put(
                JSONObject().apply {
                    put("id", bm.id)
                    put("positionMs", bm.positionMs)
                    put("label", bm.label)
                    put("createdAtMs", bm.createdAtMs)
                }
            )
        }
        prefs.edit().putString(bookmarkKey(uriString), arr.toString()).apply()
    }

    private fun bookmarkKey(uriString: String): String = "video_bookmarks_${uriString.hashCode()}"

    @Volatile
    private var cachedAllSavedProgressEntries: List<SavedVideoProgress>? = null

    private fun invalidateSavedProgressCache() {
        cachedAllSavedProgressEntries = null
    }

    fun saveVideoProgress(
        uri: Uri,
        title: String,
        folderName: String,
        positionMs: Long,
        durationMs: Long,
        incrementPlayCount: Boolean = false,
        displayName: String = "",
        sizeBytes: Long = -1L
    ) {
        val key = uri.toString()
        val existing = getVideoProgress(key)
        val newWatchCount = (existing?.watchCount ?: 0) + if (incrementPlayCount) 1 else 0
        val now = System.currentTimeMillis()
        val effectiveDisplayName = displayName.trim().ifEmpty { existing?.displayName.orEmpty() }
        val effectiveTitle = title.trim().ifEmpty { existing?.title.orEmpty() }
        val effectiveSizeBytes = if (sizeBytes > 0L) sizeBytes else (existing?.sizeBytes ?: -1L)
        val obj = JSONObject().apply {
            put("uriString", key)
            put("positionMs", positionMs.coerceAtLeast(0L))
            put("durationMs", if (durationMs > 0L) durationMs else (existing?.durationMs ?: 0L))
            put("watchCount", newWatchCount.coerceAtLeast(1))
            put("lastPlayedTimestamp", now)
            if (effectiveDisplayName.isNotEmpty()) {
                put("displayName", effectiveDisplayName)
            }
            if (effectiveTitle.isNotEmpty()) {
                put("title", effectiveTitle)
            }
            if (effectiveSizeBytes > 0L) {
                put("sizeBytes", effectiveSizeBytes)
            }
            if (existing?.explicitWatched != null) {
                put("explicitWatched", existing.explicitWatched)
            }
        }
        val editor = prefs.edit().putString(progressKey(key), obj.toString())
        val isNetworkStream = key.startsWith("http://", ignoreCase = true) ||
            key.startsWith("https://", ignoreCase = true) ||
            folderName.equals("Network Stream", ignoreCase = true) ||
            folderName.equals("Custom Streams", ignoreCase = true)
        val isVaultItem = lockedVaultUris.contains(key) || OnyxVaultHeaderLock.isVaultPath(key)
        if (!isVaultItem && !isNetworkStream) {
            editor
                .putString(KEY_LAST_PLAYED_URI, key)
                .putString(KEY_LAST_PUBLIC_LOCAL_VIDEO_URI, key)
                .putString(KEY_LAST_PLAYED_TITLE, title)
                .putString(KEY_LAST_PLAYED_FOLDER, folderName)
        }
        editor.apply()
        invalidateSavedProgressCache()
        if (incrementPlayCount) {
            totalPlaysCount += 1
        }
    }

    /**
     * Updates ONLY a previously matched internal video's saved playback position without touching
     * KEY_LAST_PLAYED_URI / KEY_LAST_PUBLIC_LOCAL_VIDEO_URI (so Floating Resume FAB is never hijacked).
     */
    fun saveMatchedInternalProgressOnly(
        uriString: String,
        positionMs: Long,
        durationMs: Long,
        displayName: String = "",
        sizeBytes: Long = -1L
    ) {
        val key = uriString.trim()
        if (key.isEmpty()) return
        val existing = getVideoProgress(key)
        val effectiveDisplayName = displayName.trim().ifEmpty { existing?.displayName.orEmpty() }
        val effectiveTitle = existing?.title?.takeIf { it.isNotBlank() }
            ?: effectiveDisplayName.substringBeforeLast('.').ifBlank { effectiveDisplayName }
        val effectiveSizeBytes = if (sizeBytes > 0L) sizeBytes else (existing?.sizeBytes ?: -1L)
        val obj = JSONObject().apply {
            put("uriString", key)
            put("positionMs", positionMs.coerceAtLeast(0L))
            put("durationMs", if (durationMs > 0L) durationMs else (existing?.durationMs ?: 0L))
            put("watchCount", (existing?.watchCount ?: 1).coerceAtLeast(1))
            put("lastPlayedTimestamp", existing?.lastPlayedTimestamp?.takeIf { it > 0L } ?: System.currentTimeMillis())
            if (effectiveDisplayName.isNotEmpty()) {
                put("displayName", effectiveDisplayName)
            }
            if (effectiveTitle.isNotEmpty()) {
                put("title", effectiveTitle)
            }
            if (effectiveSizeBytes > 0L) {
                put("sizeBytes", effectiveSizeBytes)
            }
            if (existing?.explicitWatched != null) {
                put("explicitWatched", existing.explicitWatched)
            }
        }
        prefs.edit().putString(progressKey(key), obj.toString()).apply()
        invalidateSavedProgressCache()
    }

    fun externalFallbackPositionKey(displayName: String, sizeBytes: Long): String {
        val cleanName = displayName.trim().lowercase(Locale.US)
        return "ext_pos_${cleanName}_${sizeBytes}"
    }

    /**
     * Saves lightweight resume position for external File Manager launches, capped to the most recent 50 entries.
     */
    fun saveExternalFallbackPosition(
        displayName: String,
        sizeBytes: Long,
        positionMs: Long,
        durationMs: Long
    ) {
        val cleanName = displayName.trim()
        if (cleanName.isEmpty() || positionMs <= 1_000L) return
        val key = externalFallbackPositionKey(cleanName, sizeBytes)
        val now = System.currentTimeMillis()
        val payload = JSONObject().apply {
            put("positionMs", positionMs.coerceAtLeast(0L))
            put("durationMs", durationMs.coerceAtLeast(0L))
            put("updatedAtMs", now)
            put("displayName", cleanName)
            put("sizeBytes", sizeBytes)
        }.toString()

        val currentOrder = getExternalFallbackKeyOrder().toMutableList()
        currentOrder.remove(key)
        currentOrder.add(key)

        val editor = prefs.edit().putString(key, payload)
        while (currentOrder.size > MAX_EXTERNAL_FALLBACK_POSITIONS) {
            val evictedKey = currentOrder.removeAt(0)
            editor.remove(evictedKey)
        }
        val orderArr = JSONArray()
        currentOrder.forEach { orderArr.put(it) }
        editor.putString(KEY_EXTERNAL_POS_LRU_ORDER, orderArr.toString())
        editor.apply()
    }

    fun getExternalFallbackPosition(
        displayName: String,
        sizeBytes: Long
    ): ExternalFallbackPosition? {
        val cleanName = displayName.trim()
        if (cleanName.isEmpty()) return null
        val exactKey = externalFallbackPositionKey(cleanName, sizeBytes)
        parseExternalFallbackJson(prefs.getString(exactKey, null))?.let { return it }

        // Normalized filename fallback (extension-stripped, case-insensitive) ONLY when sizeBytes <= 0
        if (sizeBytes <= 0L) {
            val targetStem = cleanName.substringBeforeLast('.').ifBlank { cleanName }.lowercase(Locale.US)
            var bestMatch: ExternalFallbackPosition? = null
            for (key in getExternalFallbackKeyOrder().asReversed()) {
                val raw = prefs.getString(key, null) ?: continue
                val obj = runCatching { JSONObject(raw) }.getOrNull() ?: continue
                val storedName = obj.optString("displayName", "").trim()
                val storedStem = storedName.substringBeforeLast('.').ifBlank { storedName }.lowercase(Locale.US)
                if (storedName.equals(cleanName, ignoreCase = true) ||
                    (targetStem.isNotEmpty() && storedStem == targetStem)
                ) {
                    val parsed = parseExternalFallbackJson(raw)
                    if (parsed != null && (bestMatch == null || parsed.updatedAtMs > bestMatch.updatedAtMs)) {
                        bestMatch = parsed
                    }
                }
            }
            return bestMatch
        }
        return null
    }

    private fun getExternalFallbackKeyOrder(): List<String> {
        val raw = prefs.getString(KEY_EXTERNAL_POS_LRU_ORDER, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val k = arr.optString(i, "")
                    if (k.startsWith("ext_pos_")) add(k)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun parseExternalFallbackJson(raw: String?): ExternalFallbackPosition? {
        if (raw.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(raw)
            ExternalFallbackPosition(
                positionMs = obj.optLong("positionMs", 0L),
                durationMs = obj.optLong("durationMs", 0L),
                updatedAtMs = obj.optLong("updatedAtMs", 0L)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun getAllSavedVideoProgressEntries(): List<SavedVideoProgress> {
        cachedAllSavedProgressEntries?.let { return it }
        val result = mutableListOf<SavedVideoProgress>()
        prefs.all.forEach { (key, value) ->
            if (key.startsWith("video_progress_") && value is String) {
                try {
                    val obj = JSONObject(value)
                    val uriStr = obj.optString("uriString", "")
                    val explicit = if (obj.has("explicitWatched")) obj.getBoolean("explicitWatched") else null
                    result.add(
                        SavedVideoProgress(
                            uriString = uriStr,
                            positionMs = obj.optLong("positionMs", 0L),
                            durationMs = obj.optLong("durationMs", 0L),
                            watchCount = obj.optInt("watchCount", 0),
                            lastPlayedTimestamp = obj.optLong("lastPlayedTimestamp", 0L),
                            explicitWatched = explicit,
                            displayName = obj.optString("displayName", ""),
                            title = obj.optString("title", ""),
                            sizeBytes = obj.optLong("sizeBytes", -1L)
                        )
                    )
                } catch (_: Exception) {
                }
            }
        }
        val immutable = result.toList()
        cachedAllSavedProgressEntries = immutable
        return immutable
    }

    fun setExplicitWatched(uri: Uri, watched: Boolean) {
        val key = uri.toString()
        val existing = getVideoProgress(key)
        val obj = JSONObject().apply {
            put("uriString", key)
            put("positionMs", if (watched) (existing?.durationMs ?: 0L) else 0L)
            put("durationMs", existing?.durationMs ?: 0L)
            put("watchCount", existing?.watchCount ?: if (watched) 1 else 0)
            put("lastPlayedTimestamp", existing?.lastPlayedTimestamp ?: System.currentTimeMillis())
            put("explicitWatched", watched)
            if (!existing?.displayName.isNullOrBlank()) {
                put("displayName", existing?.displayName)
            }
            if (!existing?.title.isNullOrBlank()) {
                put("title", existing?.title)
            }
            if ((existing?.sizeBytes ?: -1L) > 0L) {
                put("sizeBytes", existing?.sizeBytes)
            }
        }
        prefs.edit().putString(progressKey(key), obj.toString()).apply()
        invalidateSavedProgressCache()
    }

    fun getVideoProgress(uriString: String): SavedVideoProgress? {
        val raw = prefs.getString(progressKey(uriString), null) ?: return null
        return try {
            val obj = JSONObject(raw)
            val explicit = if (obj.has("explicitWatched")) obj.getBoolean("explicitWatched") else null
            SavedVideoProgress(
                uriString = obj.optString("uriString", uriString).ifBlank { uriString },
                positionMs = obj.optLong("positionMs", 0L),
                durationMs = obj.optLong("durationMs", 0L),
                watchCount = obj.optInt("watchCount", 0),
                lastPlayedTimestamp = obj.optLong("lastPlayedTimestamp", 0L),
                explicitWatched = explicit,
                displayName = obj.optString("displayName", ""),
                title = obj.optString("title", ""),
                sizeBytes = obj.optLong("sizeBytes", -1L)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun clearWatchHistory() {
        val editor = prefs.edit()
        prefs.all.keys.filter { it.startsWith("video_progress_") }.forEach { key ->
            editor.remove(key)
        }
        editor.remove(KEY_LAST_PLAYED_URI)
        editor.remove(KEY_LAST_PUBLIC_LOCAL_VIDEO_URI)
        editor.remove(KEY_LAST_PLAYED_TITLE)
        editor.remove(KEY_LAST_PLAYED_FOLDER)
        editor.apply()
        invalidateSavedProgressCache()
    }

    fun removeVideoFromHistory(uriString: String) {
        removeVideosFromHistoryBatch(listOf(uriString))
    }

    fun removeVideosFromHistoryBatch(uriStrings: Collection<String>) {
        if (uriStrings.isEmpty()) return
        val deadSet = uriStrings.toSet()
        val editor = prefs.edit()
        deadSet.forEach { uriString ->
            editor.remove(progressKey(uriString))
        }
        if (lastPlayedUri in deadSet) {
            editor.remove(KEY_LAST_PLAYED_URI)
            editor.remove(KEY_LAST_PLAYED_TITLE)
            editor.remove(KEY_LAST_PLAYED_FOLDER)
        }
        if (lastPublicLocalVideoUri in deadSet) {
            editor.remove(KEY_LAST_PUBLIC_LOCAL_VIDEO_URI)
        }
        editor.apply()
        invalidateSavedProgressCache()
    }

    fun restoreVideoProgressSnapshot(snapshot: SavedVideoProgress) {
        val key = snapshot.uriString.trim()
        if (key.isEmpty()) return
        val obj = JSONObject().apply {
            put("uriString", key)
            put("positionMs", snapshot.positionMs.coerceAtLeast(0L))
            put("durationMs", snapshot.durationMs.coerceAtLeast(0L))
            put("watchCount", snapshot.watchCount.coerceAtLeast(1))
            put("lastPlayedTimestamp", snapshot.lastPlayedTimestamp)
            if (snapshot.displayName.isNotBlank()) {
                put("displayName", snapshot.displayName)
            }
            if (snapshot.title.isNotBlank()) {
                put("title", snapshot.title)
            }
            if (snapshot.sizeBytes > 0L) {
                put("sizeBytes", snapshot.sizeBytes)
            }
            if (snapshot.explicitWatched != null) {
                put("explicitWatched", snapshot.explicitWatched)
            }
        }
        prefs.edit().putString(progressKey(key), obj.toString()).apply()
        invalidateSavedProgressCache()
    }

    fun setCustomVideoTitle(uriString: String, newTitle: String) {
        val cleaned = newTitle.trim()
        if (cleaned.isNotEmpty()) {
            prefs.edit().putString("onyx_custom_title_${uriString.hashCode()}", cleaned).apply()
            if (lastPlayedUri == uriString) {
                lastPlayedTitle = cleaned
            }
        }
    }

    fun getCustomVideoTitle(uriString: String): String? {
        return prefs.getString("onyx_custom_title_${uriString.hashCode()}", null)
    }

    var deletedVideoUris: Set<String>
        get() = prefs.getStringSet("onyx_deleted_video_uris", emptySet())?.toSet() ?: emptySet()
        set(value) {
            prefs.edit().putStringSet("onyx_deleted_video_uris", value.toSet()).apply()
        }

    fun markVideoDeleted(uriString: String) {
        val updated = deletedVideoUris.toMutableSet().apply { add(uriString) }
        deletedVideoUris = updated
        removeVideoFromHistory(uriString)
        removeCustomStream(uriString)
    }

    fun addCustomStream(entry: CustomStreamEntry) {
        val current = getCustomStreams().toMutableList()
        current.removeAll { it.uriString == entry.uriString }
        current.add(0, entry)
        saveCustomStreamEntries(current)
    }

    fun removeCustomStream(uriString: String) {
        val updated = getCustomStreams().filterNot { it.uriString == uriString }
        saveCustomStreamEntries(updated)
    }

    private fun saveCustomStreamEntries(list: List<CustomStreamEntry>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("uriString", item.uriString)
                    put("title", item.title)
                    put("folderName", item.folderName)
                    put("durationMs", item.durationMs)
                    put("width", item.width)
                    put("height", item.height)
                    put("frameRate", item.frameRate.toDouble())
                    put("sizeBytes", item.sizeBytes)
                    put("addedSec", item.addedSec)
                    put("thumbnailUrl", item.thumbnailUrl)
                }
            )
        }
        prefs.edit().putString(KEY_CUSTOM_STREAMS, arr.toString()).apply()
    }

    fun getCustomStreams(): List<CustomStreamEntry> {
        val raw = prefs.getString(KEY_CUSTOM_STREAMS, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    add(
                        CustomStreamEntry(
                            uriString = obj.getString("uriString"),
                            title = obj.getString("title"),
                            folderName = obj.optString("folderName", "Custom Streams"),
                            durationMs = obj.optLong("durationMs", 120_000L),
                            width = obj.optInt("width", 1920),
                            height = obj.optInt("height", 1080),
                            frameRate = obj.optDouble("frameRate", 60.0).toFloat(),
                            sizeBytes = obj.optLong("sizeBytes", 0L),
                            addedSec = obj.optLong("addedSec", System.currentTimeMillis() / 1000L),
                            thumbnailUrl = obj.optString("thumbnailUrl", "")
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    var autoCheckUpdates: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CHECK_UPDATES, true)
        set(value) {
            prefs.edit().putBoolean(KEY_AUTO_CHECK_UPDATES, value).apply()
        }

    var ignoredNoticeIds: Set<String>
        get() = prefs.getStringSet(KEY_IGNORED_NOTICE_IDS, emptySet())?.toSet() ?: emptySet()
        set(value) {
            prefs.edit().putStringSet(KEY_IGNORED_NOTICE_IDS, value.toSet()).apply()
        }

    fun addIgnoredNoticeId(noticeId: String) {
        val trimmed = noticeId.trim()
        if (trimmed.isEmpty()) return
        val updated = ignoredNoticeIds.toMutableSet().apply { add(trimmed) }
        ignoredNoticeIds = updated
    }

    private fun progressKey(uriString: String): String = "video_progress_${uriString.hashCode()}"

    companion object {
        private const val PREFS_NAME = "nocturne_prefs"
        private const val KEY_SHOW_STARTUP_ANIMATION_FAST = "onyx_show_startup_animation_fast"
        private const val KEY_DECODER_MODE = "default_decoder_mode"
        private const val KEY_VIEW_MODE = "view_mode"
        private const val KEY_LAYOUT_MODE = "layout_mode"
        private const val KEY_FOLDER_VIEW_MODE = "folder_view_mode"
        private const val KEY_CLEAN_LIST_FOLDER_STYLE = "folder_style_clean_list"
        private const val KEY_COMPACT_LIST_FOLDER_STYLE = "folder_style_compact_list"
        private const val KEY_GLASS_POCKETS_FOLDER_STYLE = "folder_style_glass_pockets"
        private const val KEY_CINEMA_CARDS_FOLDER_STYLE = "folder_style_cinema_cards"
        private const val KEY_SORT_FIELD = "sort_field"
        private const val KEY_SORT_ORDER = "sort_order"
        private const val KEY_DOUBLE_TAP_SKIP = "double_tap_skip_sec"
        private const val KEY_VOLUME_BOOST_ENABLED = "volume_boost_enabled"
        private const val KEY_BACKGROUND_PLAY = "background_play_enabled"
        private const val KEY_NIGHT_MODE = "night_mode_enabled"
        private const val KEY_VIRTUAL_BRIGHTNESS = "virtual_brightness"
        private const val KEY_VIRTUAL_VOLUME = "virtual_volume"
        private const val KEY_TOTAL_WATCHED_MS = "total_watched_ms"
        private const val KEY_TOTAL_PLAYS_COUNT = "total_plays_count"
        private const val KEY_LAST_PLAYED_URI = "last_played_uri"
        private const val KEY_LAST_PUBLIC_LOCAL_VIDEO_URI = "last_public_local_video_uri"
        private const val KEY_LAST_PLAYED_TITLE = "last_played_title"
        private const val KEY_LAST_PLAYED_FOLDER = "last_played_folder"
        private const val KEY_PINNED_RIBBON = "onyx_pinned_ribbon_ids_v3"
        private const val KEY_CUSTOM_STREAMS = "custom_streams_json"
        private const val KEY_ACTIVE_PLAYER_WAS_OPEN = "active_player_was_open"
        private const val KEY_ACTIVE_PLAYER_URI = "active_player_uri"
        private const val KEY_ACTIVE_PLAYER_TITLE = "active_player_title"
        private const val KEY_ACTIVE_PLAYER_POSITION_MS = "active_player_position_ms"
        private const val KEY_EXTERNAL_POS_LRU_ORDER = "onyx_ext_pos_lru_order_v1"
        private const val KEY_AUTO_CHECK_UPDATES = "onyx_auto_check_updates_v1"
        private const val KEY_TMDB_METADATA_ENABLED = "onyx_tmdb_metadata_enabled_v1"
        private const val KEY_IGNORED_NOTICE_IDS = "onyx_ignored_notice_ids_v1"
        internal const val MAX_EXTERNAL_FALLBACK_POSITIONS = 50

        fun isStartupAnimationEnabled(context: Context): Boolean {
            return context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_SHOW_STARTUP_ANIMATION_FAST, true)
        }
    }
}
