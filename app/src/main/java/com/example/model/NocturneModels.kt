package com.example.model

import android.net.Uri
import androidx.compose.runtime.Immutable
import java.util.Locale
import kotlin.math.abs

enum class DecoderMode(val badge: String, val label: String, val description: String) {
    HW("HW", "HW decoder", "Strict hardware GPU acceleration for minimum battery usage"),
    HW_PLUS("HW+", "HW+ decoder", "Hybrid GPU + extension fallback engine (Default)"),
    SW("SW", "SW decoder", "Multi-core CPU software decoding for complex or damaged streams")
}

enum class AspectRatioMode(val label: String, val badge: String) {
    FIT("Fit (Default)", "FIT"),
    STRETCH("Fill / Stretch", "STRETCH"),
    FILL_CROP("Zoom / Crop to Fill", "CROP"),
    RATIO_16_9("16:9 Widescreen", "16:9"),
    RATIO_4_3("4:3 Standard", "4:3"),
    RATIO_21_9("21:9 Cinema Ultrawide", "21:9"),
    RATIO_18_9("18:9 Modern FullVision", "18:9"),
    RATIO_1_1("1:1 Square", "1:1"),
    ORIGINAL_100("100% Original Pixel Size", "100%")
}

enum class LoopMode(val label: String) {
    OFF("Loop Off"),
    LOOP_ONE("Loop One"),
    LOOP_FOLDER("Loop Folder")
}

enum class ScreenRotationMode(val label: String) {
    SENSOR_LANDSCAPE("Landscape"),
    PORTRAIT("Portrait"),
    REVERSE_LANDSCAPE("Reverse Landscape")
}

enum class ViewMode(val label: String) {
    ALL_FOLDERS("Folders"),
    FILES("All Videos"),
    FOLDERS("Folders")
}

enum class LayoutMode(val label: String) {
    LIST("Clean List"),
    COMPACT_LIST("Compact List"),
    GRID("Grid")
}

enum class FolderViewMode(val label: String) {
    CLEAN_LIST("Clean List"),
    COMPACT_LIST("Compact List"),
    GLASS_POCKETS("Glass Pockets"),
    CINEMA_CARDS("Cinema Cards")
}

enum class CleanListFolderStyle(val label: String) {
    SNUG("Snug"),
    BALANCED("Balanced"),
    SHOWCASE("Showcase")
}

enum class CompactListFolderStyle(val label: String) {
    THUMBNAIL("Thumbnail"),
    FOLDER_ICON("Folder Icon"),
    TEXT_ONLY("Text Only")
}

enum class GlassPocketsFolderStyle(val label: String) {
    FANNED("Fanned"),
    STACKED("Stacked"),
    THREE_COLUMN("3-Column")
}

enum class CinemaCardsFolderStyle(val label: String) {
    STRIP("Strip"),
    CINEMA("Cinema"),
    POSTER("Poster")
}

@Immutable
data class FolderLayoutStyles(
    val cleanList: CleanListFolderStyle = CleanListFolderStyle.BALANCED,
    val compactList: CompactListFolderStyle = CompactListFolderStyle.THUMBNAIL,
    val glassPockets: GlassPocketsFolderStyle = GlassPocketsFolderStyle.FANNED,
    val cinemaCards: CinemaCardsFolderStyle = CinemaCardsFolderStyle.CINEMA
)

enum class SortField(val label: String) {
    TITLE("Name (A–Z)"),
    DATE("Date Added"),
    SIZE("File Size"),
    LENGTH("Duration"),
    PLAYED_TIME("Last Played"),
    VIDEO_COUNT("Video Count"),
    STATUS("Status"),
    RESOLUTION("Resolution"),
    FRAME_RATE("Frame rate")
}

enum class SortOrder(val label: String) {
    NEWEST_FIRST("Descending"),
    OLDEST_FIRST("Ascending")
}

enum class SearchQuickFilterPill(val label: String) {
    UNWATCHED("Unwatched"),
    IN_PROGRESS("In Progress"),
    HD_4K_1080P("4K / 1080p"),
    LARGE_OVER_500MB("Large (> 500MB)"),
    RECENTLY_ADDED("Recently Added")
}

enum class QuickFilter(val label: String) {
    ALL_FOLDERS("Folders"),
    ALL_VIDEOS("All Videos"),
    RECENT_NEW("Recently Added"),
    VIDEO_PLAYLISTS("Playlists"),
    PRIVACY_VAULT("Vault"),
    MUSIC_MODE("Audio Queue"),
    WATCH_HISTORY("History"),
    URL_STREAM("Network Stream")
}

enum class BottomTab(
    val label: String,
    val description: String
) {
    HOME("Home", "Device folders & local library"),
    HISTORY("History", "Recently watched & continue watching"),
    SEARCH("Search", "Instant local video search"),
    SETTINGS("Settings", "App preferences & tools"),
    VAULT("Vault", "Private locked videos"),
    PLAYLISTS("Playlists", "Custom video queues"),
    ALL_VIDEOS("All Videos", "Every video in one feed"),
    FAVORITES("Favorites", "Hearted quick-access videos");

    companion object {
        const val MIN_ACTIVE_TABS = 2
        const val MAX_ACTIVE_TABS = 5

        val DEFAULT_TABS: List<BottomTab> = listOf(
            HOME,
            HISTORY,
            SEARCH,
            SETTINGS
        )

        fun sanitizeTabs(rawIds: List<String>?): List<BottomTab> {
            if (rawIds.isNullOrEmpty()) return DEFAULT_TABS
            val seen = LinkedHashSet<BottomTab>()
            for (token in rawIds) {
                val matched = entries.firstOrNull { it.name.equals(token.trim(), ignoreCase = true) }
                if (matched != null && seen.size < MAX_ACTIVE_TABS) {
                    seen.add(matched)
                }
            }
            return if (seen.size < MIN_ACTIVE_TABS) DEFAULT_TABS else seen.toList()
        }
    }
}

typealias NavTab = BottomTab

enum class QuickActionItem(
    val id: String,
    val label: String,
    val defaultPinned: Boolean,
    val isDefaultHudSlot: Boolean = false
) {
    SPEED("speed", "Speed", true),
    SCREENSHOT("screenshot", "Screenshot", true),
    BACKGROUND_PLAY("bg_play", "Background Play", true),
    SCREEN_ROTATION("rotation", "Rotation", true),
    LOOP("loop", "Loop", true),
    NIGHT_MODE("night_mode", "Night Mode", true),
    CUSTOMISE_ITEMS("customise", "Customize", true),
    SHUFFLE("shuffle", "Shuffle", true),
    MUTE("mute", "Mute", true),
    SLEEP_TIMER("sleep_timer", "Sleep Timer", true),
    AB_REPEAT("ab_repeat", "A-B Repeat", true),
    EQUALIZER("equalizer", "Equalizer", true),
    // Swappable Main HUD Slot Tools
    AUDIO_TRACK("hud_audio", "Audio Track", false, isDefaultHudSlot = true),
    SUBTITLES("hud_subtitles", "Subtitles", false, isDefaultHudSlot = true),
    DECODER_BADGE("hud_decoder", "Decoder", false, isDefaultHudSlot = false),
    SCREEN_LOCK("hud_lock", "Lock", false, isDefaultHudSlot = true),
    ASPECT_RATIO("hud_aspect", "Aspect Ratio", false, isDefaultHudSlot = true),
    PIP_MODE("hud_pip", "PiP Mode", false, isDefaultHudSlot = true),
    PLAYLISTS("hud_playlists", "Playlists", false)
}

enum class HudSlotPosition(
    val slotKey: String,
    val label: String,
    val defaultItem: QuickActionItem
) {
    TOP_SLOT_1("top_slot_1", "Top Bar 1", QuickActionItem.AUDIO_TRACK),
    TOP_SLOT_2("top_slot_2", "Top Bar 2", QuickActionItem.SUBTITLES),
    BOTTOM_LEFT_SLOT("bottom_left_slot", "Bottom Left", QuickActionItem.SCREEN_LOCK),
    BOTTOM_RIGHT_SLOT_1("bottom_right_slot_1", "Bottom Right 1", QuickActionItem.PIP_MODE),
    BOTTOM_RIGHT_SLOT_2("bottom_right_slot_2", "Bottom Right 2", QuickActionItem.SCREEN_ROTATION),
    BOTTOM_RIGHT_SLOT_3("bottom_right_slot_3", "Bottom Right 3", QuickActionItem.ASPECT_RATIO)
}

data class StreamQualityOption(
    val label: String,
    val resolutionHeight: Int,
    val streamUrl: String,
    val isWebEmbedFallback: Boolean = false,
    val resolutionWidth: Int = if (resolutionHeight > 0) (resolutionHeight * 16) / 9 else 0,
    val audioStreamUrl: String? = null,
    val userAgent: String? = null,
    val isHlsManifest: Boolean = false,
    val mimeType: String = "video/mp4",
    val audioMimeType: String = "audio/mp4",
    val ext: String = if (mimeType.contains("webm", ignoreCase = true)) "webm" else "mp4",
    val audioExt: String = if (audioMimeType.contains("webm", ignoreCase = true)) "webm" else "m4a",
    val isAudioOnly: Boolean = false,
    val fps: Int = 30,
    val requestHeaders: Map<String, String> = emptyMap(),
    val httpHeaders: Map<String, String> = requestHeaders,
    val originalWebUrl: String = "",
    val protocol: String = "",
    val hasAudio: Boolean = audioStreamUrl == null
) {
    val height: Int get() = resolutionHeight
}

data class ResolvedStreamMetadata(
    val originalUrl: String,
    val title: String,
    val thumbnailUrl: String,
    val youtubeVideoId: String? = null,
    val qualities: List<StreamQualityOption>,
    val overrideDecoder: DecoderMode? = null,
    val author: String = "",
    val durationSec: Long = 0L,
    val isYoutube: Boolean = youtubeVideoId != null,
    val diagnosticError: String? = null
)

enum class GestureState {
    IDLE,
    HORIZONTAL_SEEK,
    VERTICAL_VOLUME,
    VERTICAL_BRIGHTNESS,
    ZOOM_PAN,
    LONG_PRESS_SPEED
}

enum class WatchStatus(val label: String) {
    UNWATCHED("Unwatched"),
    IN_PROGRESS("In Progress"),
    WATCHED("Watched")
}

// ============================================================================
// STAGE 2 AUDIO, SUBTITLE, DISPLAY, BOOKMARK & GESTURE CUSTOMIZATION MODELS
// ============================================================================

enum class StereoMode(val label: String) {
    STEREO("Stereo"),
    MONO("Mono"),
    LEFT_ONLY("Left Only"),
    RIGHT_ONLY("Right Only")
}

enum class SubtitleBorderStyle(val label: String) {
    GLASS_PILL("Glass Pill Box"),
    DROP_SHADOW("Drop Shadow"),
    CRISP_OUTLINE("Crisp Outline"),
    NONE("None")
}

enum class SubtitleColorOption(val label: String, val hexColor: Long) {
    PURE_WHITE("Pure White", 0xFFFFFFFF),
    CINEMA_YELLOW("Cinema Yellow", 0xFFFFD60A),
    NEON_CYAN("Platinum Silver", 0xFFD8DCE3),
    MINT_GREEN("Emerald Green", 0xFF34D399),
    WARM_AMBER("Vivid Orange", 0xFFFF9F0A)
}

enum class OnyxSubtitleStyle(
    val label: String,
    val subtitle: String
) {
    ONYX_PILL(
        label = "Rounded Pill",
        subtitle = "Translucent dark rounded pill"
    ),
    OBSIDIAN_GLASS(
        label = "Glass Pill",
        subtitle = "Frosted pill with thin border"
    ),
    MINIMALIST_BAR(
        label = "Minimal Bar",
        subtitle = "Clean bar with left accent"
    ),
    CINEMA_BRACKETS(
        label = "Corner Frame",
        subtitle = "Subtle corner brackets around text"
    ),
    SOFT_CINEMA_RIBBON(
        label = "Soft Ribbon",
        subtitle = "Feathered dark band with thin rules"
    ),
    CHAMFERED_PLATE(
        label = "Dark Box",
        subtitle = "Angled dark caption plate"
    ),
    PURE_FLOATING(
        label = "Outline",
        subtitle = "Borderless outlined text"
    )
}

data class SubtitleCue(
    val startTimeMs: Long,
    val endTimeMs: Long,
    val text: String
)

enum class SavedSubtitleMode {
    OFF,
    EMBEDDED,
    EXTERNAL
}

data class SavedVideoSubtitlePreference(
    val enabled: Boolean,
    val mode: SavedSubtitleMode,
    val trackId: String? = null,
    val trackLang: String? = null,
    val trackLabel: String? = null,
    val trackIndex: Int = -1,
    val externalUri: String? = null
)

data class SubtitleCustomization(
    val fontSizeSp: Float = 22f,
    val textColorHex: Long = SubtitleColorOption.PURE_WHITE.hexColor,
    val borderStyle: SubtitleBorderStyle = SubtitleBorderStyle.CRISP_OUTLINE,
    val style: OnyxSubtitleStyle = OnyxSubtitleStyle.ONYX_PILL,
    val backgroundOpacity: Float = 0f,
    val bottomMarginDp: Float = 42f,
    val subtitleVerticalPosition: Float = 0.10f,
    val isBold: Boolean = true
)

enum class VideoPicturePreset(
    val id: String,
    val label: String,
    val brightnessOffset: Float,
    val contrastPercent: Float,
    val saturationPercent: Float,
    val warmthTint: Float,
    val shadowLiftPercent: Float
) {
    ORIGINAL(
        id = "original",
        label = "Original",
        brightnessOffset = 0f,
        contrastPercent = 100f,
        saturationPercent = 100f,
        warmthTint = 0f,
        shadowLiftPercent = 0f
    ),
    CINEMA(
        id = "cinema",
        label = "Cinema",
        brightnessOffset = 0f,
        contrastPercent = 108f,
        saturationPercent = 104f,
        warmthTint = 12f,
        shadowLiftPercent = 0f
    ),
    VIVID(
        id = "vivid",
        label = "Vivid",
        brightnessOffset = 0f,
        contrastPercent = 114f,
        saturationPercent = 118f,
        warmthTint = 0f,
        shadowLiftPercent = 0f
    ),
    SHADOW(
        id = "shadow",
        label = "Shadow",
        brightnessOffset = 0f,
        contrastPercent = 106f,
        saturationPercent = 100f,
        warmthTint = 0f,
        shadowLiftPercent = 28f
    ),
    NIGHT(
        id = "night",
        label = "Night",
        brightnessOffset = -14f,
        contrastPercent = 94f,
        saturationPercent = 100f,
        warmthTint = 38f,
        shadowLiftPercent = 0f
    ),
    OUTDOOR(
        id = "outdoor",
        label = "Outdoor",
        brightnessOffset = 0f,
        contrastPercent = 116f,
        saturationPercent = 112f,
        warmthTint = 0f,
        shadowLiftPercent = 20f
    );

    fun matches(settings: VideoDisplaySettings): Boolean {
        return kotlin.math.abs(settings.brightnessOffset - brightnessOffset) < 0.5f &&
            kotlin.math.abs(settings.contrastPercent - contrastPercent) < 0.5f &&
            kotlin.math.abs(settings.saturationPercent - saturationPercent) < 0.5f &&
            kotlin.math.abs(settings.warmthTint - warmthTint) < 0.5f &&
            kotlin.math.abs(settings.shadowLiftPercent - shadowLiftPercent) < 0.5f
    }

    companion object {
        fun fromStoredName(raw: String?): VideoPicturePreset? {
            if (raw.isNullOrBlank()) return ORIGINAL
            if (raw.equals("CUSTOM", ignoreCase = true)) return null
            return entries.firstOrNull {
                it.name.equals(raw, ignoreCase = true) || it.id.equals(raw, ignoreCase = true)
            } ?: ORIGINAL
        }

        fun matchFor(settings: VideoDisplaySettings): VideoPicturePreset? {
            return entries.firstOrNull { it.matches(settings) }
        }
    }
}

data class VideoDisplaySettings(
    val brightnessOffset: Float = 0f,     // -50f .. +50f
    val contrastPercent: Float = 100f,    // 50f .. 150f
    val saturationPercent: Float = 100f,  // 0f .. 200f
    val warmthTint: Float = 0f,           // 0f .. 100f
    val shadowLiftPercent: Float = 0f,    // 0f .. 50f (AMOLED-safe toe-preserving shadow/midtone lift)
    val picturePreset: VideoPicturePreset? = VideoPicturePreset.ORIGINAL,
    val mirrorHorizontally: Boolean = false,
    val canvasRotationDeg: Int = 0,       // 0, 90, 180, 270
    val showBatteryAndClock: Boolean = true,
    val showRemainingTimeOnTimeline: Boolean = false,
    val videoDisplayEnabled: Boolean = true,
    val showQuickShortcutsRibbon: Boolean = true
) {
    fun hasActiveColorGrading(): Boolean {
        return kotlin.math.abs(brightnessOffset) >= 0.01f ||
            kotlin.math.abs(contrastPercent - 100f) >= 0.01f ||
            kotlin.math.abs(saturationPercent - 100f) >= 0.01f ||
            kotlin.math.abs(warmthTint) >= 0.01f ||
            shadowLiftPercent >= 0.01f
    }

    fun hasActiveGeometry(): Boolean {
        return mirrorHorizontally || ((canvasRotationDeg % 360) != 0)
    }

    fun withPresetApplied(preset: VideoPicturePreset): VideoDisplaySettings {
        return copy(
            brightnessOffset = preset.brightnessOffset,
            contrastPercent = preset.contrastPercent,
            saturationPercent = preset.saturationPercent,
            warmthTint = preset.warmthTint,
            shadowLiftPercent = preset.shadowLiftPercent,
            picturePreset = preset
        )
    }

    fun withManualColorAdjustment(
        brightnessOffset: Float = this.brightnessOffset,
        contrastPercent: Float = this.contrastPercent,
        saturationPercent: Float = this.saturationPercent,
        warmthTint: Float = this.warmthTint
    ): VideoDisplaySettings {
        val candidate = copy(
            brightnessOffset = brightnessOffset.coerceIn(-50f, 50f),
            contrastPercent = contrastPercent.coerceIn(50f, 150f),
            saturationPercent = saturationPercent.coerceIn(0f, 200f),
            warmthTint = warmthTint.coerceIn(0f, 100f)
        )
        return candidate.copy(picturePreset = VideoPicturePreset.matchFor(candidate))
    }

    fun withBypassedColorsForCompare(): VideoDisplaySettings {
        return copy(
            brightnessOffset = 0f,
            contrastPercent = 100f,
            saturationPercent = 100f,
            warmthTint = 0f,
            shadowLiftPercent = 0f,
            picturePreset = VideoPicturePreset.ORIGINAL
        )
    }
}

data class VideoBookmark(
    val id: String,
    val videoUriString: String,
    val positionMs: Long,
    val label: String,
    val createdAtMs: Long
)

enum class CenterDoubleTapAction(val label: String) {
    PLAY_PAUSE("Play / Pause"),
    TOGGLE_FIT_CROP("Toggle Fit / Crop Zoom"),
    DISABLED("Disabled")
}

enum class SingleTapAction(val label: String) {
    SHOW_HIDE_HUD("Show / Hide HUD"),
    PLAY_PAUSE("Play / Pause")
}

enum class LongPressAction(val label: String) {
    SPEED_FF("Temporary Speed FF"),
    QUICK_LOCK("Quick Screen Lock"),
    DISABLED("Disabled")
}

enum class IndicatorSideLayout(val label: String, val subtitle: String) {
    CROSS_HANDED("Cross-Handed", "Right Swipe = Left Bar, Left Swipe = Right Bar"),
    SAME_SIDE("Same-Side", "Right Swipe = Right Bar, Left Swipe = Left Bar")
}

enum class HorizontalScrubSensitivity(val label: String, val fullSwipeDurationMs: Long) {
    FINE("Fine (45s)", 45_000L),
    BALANCED("Balanced (90s)", 90_000L),
    FAST("Fast (180s)", 180_000L)
}

enum class HudAutoHideDelay(val label: String, val delayMs: Long) {
    TWO_SEC("2.0s", 2_000L),
    THREE_HALF_SEC("3.5s", 3_500L),
    FIVE_SEC("5.0s", 5_000L),
    NEVER("Never", Long.MAX_VALUE)
}

data class GestureCustomizationConfig(
    val doubleTapSkipSec: Int = 10, // 5, 10, 15, 20, 30
    val centerDoubleTapAction: CenterDoubleTapAction = CenterDoubleTapAction.PLAY_PAUSE,
    val doubleTapLeftRightSeekEnabled: Boolean = true,
    val singleTapAction: SingleTapAction = SingleTapAction.SHOW_HIDE_HUD,
    val longPressAction: LongPressAction = LongPressAction.SPEED_FF,
    val longPressSpeedMultiplier: Float = 2.0f, // 1.5, 2.0, 2.5, 3.0, 4.0
    val indicatorSideLayout: IndicatorSideLayout = IndicatorSideLayout.CROSS_HANDED,
    val swipeSensitivityPercent: Int = 100, // 50% .. 200%
    val horizontalScrubSensitivity: HorizontalScrubSensitivity = HorizontalScrubSensitivity.BALANCED,
    val horizontalSeekSensitivity: Float = 1.0f, // 0.5x (90s) .. 2.5x (7m 30s), default 1.0x (3m 00s)
    val volumeSwipeSensitivity: Float = 1.0f, // 0.5x .. 2.5x, default 1.0x
    val brightnessSwipeSensitivity: Float = 1.0f, // 0.5x .. 2.5x, default 1.0x
    val pinchZoomSensitivity: Float = 1.0f, // 0.5x .. 2.0x, default 1.0x
    val menuDismissSensitivity: Float = 1.0f, // 0.5x .. 2.0x, default 1.0x
    val edgeSwipeDeadZoneDp: Int = 28, // 16 (Narrow), 28 (Standard), 44 (Wide)
    val volumeSwipeEnabled: Boolean = true,
    val brightnessSwipeEnabled: Boolean = true,
    val horizontalSeekEnabled: Boolean = true,
    val pinchZoomEnabled: Boolean = true,
    val pinchZoomAndPanEnabled: Boolean = true,
    val hudAutoHideDelay: HudAutoHideDelay = HudAutoHideDelay.THREE_HALF_SEC,
    val doubleTapBackToExit: Boolean = true
)

enum class EqPreset(
    val label: String,
    val bandLevelsMb: List<Int>,
    val enablesNightModeDrc: Boolean = false
) {
    FLAT("Flat", listOf(0, 0, 0, 0, 0)),
    CINEMA("Cinema", listOf(350, 150, 0, 200, 300)),
    DIALOGUE("Dialogue", listOf(-300, 100, 450, 400, 100)),
    NIGHT_MODE("Night Mode", listOf(-450, -150, 350, 450, 100), enablesNightModeDrc = true),
    BASS_BOOST("Bass Boost", listOf(600, 350, 0, 50, 150)),
    CUSTOM("Custom", listOf(0, 0, 0, 0, 0))
}

// ============================================================================
// ONYX THEME, VAULT, PLAYLISTS, TOOLKIT & GLOBAL SETTINGS MODELS
// ============================================================================

enum class AccentThemeOption(val label: String, val hexColor: Long) {
    OBSIDIAN_MONOCHROME("Pure Obsidian White", 0xFFFFFFFFL),
    TITANIUM_SILVER("Titanium Silver", 0xFFC8C8D0L),
    CRIMSON_GLASS("Crimson Rose", 0xFFFF2D55L),
    EMERALD_OBSIDIAN("Emerald Mint", 0xFF10B981L),
    ELECTRIC_COBALT("Electric Cobalt", 0xFF3B82F6L),
    CINEMA_GOLD("Amber Gold", 0xFFF59E0BL),
    VIOLET_PULSE("Violet Pulse", 0xFF8B5CF6L),
    CYAN_ICE("Cyan Ice", 0xFF06B6D4L),
    SUNSET_CORAL("Sunset Coral", 0xFFFB7185L),
    COPPER_BRONZE("Copper Bronze", 0xFFD97706L);

    companion object {
        val PURE_OBSIDIAN_WHITE get() = OBSIDIAN_MONOCHROME
        val CRIMSON_ROSE get() = CRIMSON_GLASS
        val EMERALD_MINT get() = EMERALD_OBSIDIAN
        val AMBER_GOLD get() = CINEMA_GOLD
        val ELECTRIC_INDIGO get() = OBSIDIAN_MONOCHROME
        val BITCHORD_EMERALD get() = EMERALD_OBSIDIAN
        val APPLE_CRIMSON get() = CRIMSON_GLASS
        val MINIMAL_WHITE get() = OBSIDIAN_MONOCHROME
        val CYAN_PULSE get() = TITANIUM_SILVER
    }
}

enum class HudGlassStyle(val label: String, val alpha: Float) {
    DEEP_OBSIDIAN("Smoked Charcoal", 0.94f),
    LIGHT_BLUR("Deep Frosted Glass", 0.84f),
    ULTRA_TRANSPARENT("Ultra-Minimal Matte", 0.72f),
    SIMPLE_LIQUID_GLASS("Simple Liquid Glass", 0.94f),
    SUSPENDED_LIQUID_GLASS("Suspended Liquid Glass", 0.46f),
    CRYSTAL_CLEAR_GLASS("Crystal Clear Glass", 0.32f),
    OBSIDIAN_ACRYLIC("Obsidian Acrylic", 0.67f);

    val isBackdropGlass: Boolean
        get() = this == SUSPENDED_LIQUID_GLASS ||
            this == CRYSTAL_CLEAR_GLASS ||
            this == OBSIDIAN_ACRYLIC

    val hasFloatingGlassBottomBar: Boolean
        get() = this == SIMPLE_LIQUID_GLASS || isBackdropGlass

    companion object {
        val SMOKED_CHARCOAL get() = DEEP_OBSIDIAN
        val DEEP_FROSTED_GLASS get() = LIGHT_BLUR
        val ULTRA_MINIMAL_MATTE get() = ULTRA_TRANSPARENT
        val HIGH_CONTRAST_BORDERED get() = SIMPLE_LIQUID_GLASS

        fun fromStorageName(raw: String?): HudGlassStyle = when (raw) {
            "HIGH_CONTRAST_BORDERED" -> SIMPLE_LIQUID_GLASS
            else -> entries.find { it.name == raw } ?: DEEP_OBSIDIAN
        }
    }
}

enum class ThumbnailCornerStyle(val label: String, val cornerDp: Int) {
    SHARP_4DP("Sharp 4dp", 4),
    BALANCED_10DP("Balanced 10dp", 10),
    ROUNDED_16DP("Rounded 16dp", 16)
}

enum class ListRowDensity(
    val label: String,
    val verticalPaddingDp: Int,
    val thumbHeightDp: Int,
    val videoThumbWidthDp: Int,
    val folderThumbWidthDp: Int
) {
    COMPACT("Compact", verticalPaddingDp = 5, thumbHeightDp = 44, videoThumbWidthDp = 78, folderThumbWidthDp = 62),
    COMFORTABLE("Comfortable", verticalPaddingDp = 11, thumbHeightDp = 56, videoThumbWidthDp = 96, folderThumbWidthDp = 72),
    SPACIOUS_CINEMA("Spacious", verticalPaddingDp = 18, thumbHeightDp = 70, videoThumbWidthDp = 118, folderThumbWidthDp = 88)
}

enum class PlayerControlsTheme(
    val label: String,
    val subtitle: String
) {
    DEFAULT_ONYX_CLASSIC(
        label = "Default (Onyx Classic)",
        subtitle = "Solid white 60dp circle Play/Pause, smoked-glass circles & pill meters"
    ),
    FROSTED_SQUIRCLE(
        label = "Frosted Squircle",
        subtitle = "Smooth 14dp squircle glass buttons & liquid-fill glass chambers"
    ),
    MINIMAL_WIREFRAME(
        label = "Minimal Wireframe",
        subtitle = "Zero-fill transparent buttons with 1.3dp ring outlines & 4dp tracks"
    ),
    CINEMA_DOCK(
        label = "Cinema Dock",
        subtitle = "Unified floating smoked-glass stadium dock capsule & tick-marked meters"
    ),
    SEGMENTED_PILL(
        label = "Segmented Pill",
        subtitle = "Wide stadium Play/Pause pill, capsule Prev/Next & detached top badge"
    ),
    TACTILE_MATTE(
        label = "Tactile Matte",
        subtitle = "Deep carbon-matte #0B0B0E buttons with dual bevel rings & studio fader"
    ),
    DYNAMIC_ACCENT_GLOW(
        label = "Dynamic Accent Glow",
        subtitle = "Curated Accent Color with soft radial outer glow & tinted glass borders"
    )
}

enum class PlayerSliderTheme(
    val label: String,
    val subtitle: String
) {
    DEFAULT(
        label = "Default",
        subtitle = "6dp rounded capsule track with 4x18dp vertical pill thumb & end-dot"
    ),
    WAVY(
        label = "Wavy",
        subtitle = "Flowing sinusoidal wave on played track with 13dp circular thumb"
    ),
    SLIM(
        label = "Slim",
        subtitle = "Clean thumb-less 7dp continuous rounded capsule bar"
    ),
    SQUIGGLY(
        label = "Squiggly",
        subtitle = "High-frequency expressive wave with 3.5x18dp vertical bar thumb"
    ),
    PRECISION_RING(
        label = "Precision Ring",
        subtitle = "4dp track with hollow 14dp circular target-ring thumb"
    ),
    SEGMENTED(
        label = "Segmented",
        subtitle = "5dp micro-segmented track with 12dp rounded-diamond thumb"
    ),
    LASER_FILAMENT(
        label = "Laser Filament",
        subtitle = "Ultra-thin 2.5dp filament line with accent halo & 16x6dp glider"
    )
}

enum class NewTagPeriod(val label: String, val durationSeconds: Long) {
    HOURS_24("24 Hours", 24 * 3600L),
    DAYS_3("3 Days", 3 * 24 * 3600L),
    DAYS_7("7 Days", 7 * 24 * 3600L),
    DAYS_14("14 Days", 14 * 24 * 3600L),
    DAYS_30("30 Days", 30 * 24 * 3600L),
    OFF("Off", 0L)
}

enum class DefaultOrientationOption(val label: String) {
    AUTO_VIDEO_ASPECT("Auto Video Aspect Ratio"),
    SENSOR_LANDSCAPE("Sensor Landscape"),
    SYSTEM_DEFAULT("System Default"),
    LOCKED_PORTRAIT("Locked Portrait")
}

enum class CutoutMode(val label: String) {
    EXTEND_INTO_CUTOUT("Extend into Camera Cutout"),
    LETTERBOX_CUTOUT("Letterbox Cutout")
}

enum class ResumeMode(val label: String, val description: String) {
    RESUME_AUTOMATICALLY("Resume automatically", "Continue directly from last stopped timestamp"),
    ASK_EVERY_TIME("Ask every time", "Prompt 'Resume from timestamp or Start Over?'"),
    START_FROM_BEGINNING("Always start from beginning", "Always start playback at 00:00")
}

enum class AudioOutputChannelMode(val label: String) {
    AUTO("Auto (Native Layout)"),
    STEREO("Stereo 2.0"),
    DOWNMIX_5_1("Downmix 5.1 to Stereo")
}

enum class BackgroundPipBehavior(val label: String, val description: String) {
    AUTO_PIP(
        "Auto Picture-in-Picture",
        "Automatically shrink into a floating PiP window when pressing Home or switching apps"
    ),
    BACKGROUND_AUDIO(
        "Background Audio Only",
        "Keep audio playing smoothly in the background with lockscreen & notification controls"
    ),
    PAUSE_ON_EXIT(
        "Pause Playback",
        "Pause the video immediately when leaving Onyx or switching apps"
    )
}

enum class PipWindowMode(val label: String, val description: String) {
    SYSTEM_PIP(
        "Native System PiP",
        "Android's built-in Picture-in-Picture window with system media controls & gesture morph"
    ),
    CUSTOM_RESIZABLE_POPUP(
        "Custom Resizable Popup",
        "True OS-level floating overlay with drag, pinch-to-resize, corner grip & quick audio handoff"
    )
}

enum class AppBaseThemeMode(val label: String, val subtitle: String) {
    AMOLED("AMOLED", "True Black Default (#000000)"),
    DARK("Dark", "Carbon Slate Cinema (#0F1116)"),
    LIGHT("Light", "Clean Frosted Daylight (#F4F5F7)")
}

enum class AppUiTheme(val label: String, val subtitle: String) {
    PURE_ONYX("Pure Onyx", "True #000000 OLED black"),
    SMOKED_HORIZON("Smoked Horizon", "Velvety dark charcoal top fade"),
    DYNAMIC_CINEMA("Dynamic Cinema", "Ambient wash from last video"),
    CARBON_SLATE("Carbon Slate", "Matte architectural graphite"),
    MIDNIGHT_OBSIDIAN("Midnight Obsidian", "Ultra-dark nocturnal navy haze"),
    TUNGSTEN_NOIR("Tungsten Noir", "Warm dark cinema projection glow"),
    OBSIDIAN_WIREFRAME("Obsidian Wireframe", "Zero-fill crisp silver outlines")
}

data class RememberStateConfig(
    // 4 ON BY DEFAULT:
    val loopMode: Boolean = true,
    val playbackSpeedPerVideo: Boolean = true,
    val aspectRatio: Boolean = true,
    val audioTrack: Boolean = true,
    // ALL OTHER 9 OFF BY DEFAULT:
    val playbackSpeedAllVideos: Boolean = false,
    val backgroundPlay: Boolean = false,
    val shuffle: Boolean = false,
    val mute: Boolean = false,
    val pipMode: Boolean = false,
    val abRepeat: Boolean = false,
    val equalizer: Boolean = false,
    val nightMode: Boolean = false,
    val screenBrightness: Boolean = false
)

data class SavedVideoAudioPreference(
    val trackId: String? = null,
    val language: String? = null,
    val label: String? = null,
    val channelCount: Int = -1,
    val mimeType: String? = null,
    val audioIndex: Int = -1
)

enum class ListSwipeAction(
    val label: String,
    val shortLabel: String
) {
    MOVE_TO_VAULT("Move to Vault", "Vault"),
    DELETE("Delete", "Delete"),
    SHARE("Share", "Share"),
    RENAME("Rename", "Rename"),
    INFO("Video Info", "Info"),
    OFF("Off", "Off");

    companion object {
        fun fromStorageName(raw: String?, fallback: ListSwipeAction): ListSwipeAction {
            if (raw.isNullOrBlank()) return fallback
            return entries.find { it.name.equals(raw, ignoreCase = true) } ?: fallback
        }
    }
}

enum class FolderSwipeAction(
    val label: String,
    val shortLabel: String
) {
    PLAY("Play", "Play"),
    HIDE("Hide Folder", "Hide"),
    MARK_WATCHED("Mark Watched", "Watched"),
    INFO("Folder Info", "Info"),
    OFF("Off", "Off");

    companion object {
        fun fromStorageName(raw: String?, fallback: FolderSwipeAction): FolderSwipeAction {
            if (raw.isNullOrBlank()) return fallback
            return entries.find { it.name.equals(raw, ignoreCase = true) } ?: fallback
        }
    }
}

@Immutable
data class NocturneGlobalSettings(
    // UI & Themes settings
    val appUiTheme: AppUiTheme = AppUiTheme.PURE_ONYX,
    val baseThemeMode: AppBaseThemeMode = AppBaseThemeMode.AMOLED,
    val accentTheme: AccentThemeOption = AccentThemeOption.OBSIDIAN_MONOCHROME,
    val playerControlsTheme: PlayerControlsTheme = PlayerControlsTheme.DEFAULT_ONYX_CLASSIC,
    val playerSliderTheme: PlayerSliderTheme = PlayerSliderTheme.DEFAULT,
    val hudGlassStyle: HudGlassStyle = HudGlassStyle.DEEP_OBSIDIAN,
    val glassBorderGlowIntensity: Float = 0.35f,
    val thumbnailCornerStyle: ThumbnailCornerStyle = ThumbnailCornerStyle.BALANCED_10DP,
    val listRowDensity: ListRowDensity = ListRowDensity.COMFORTABLE,
    val topAtmosphericHeaderGlow: Boolean = true,
    val showFloatingResumeMiniBar: Boolean = true,
    val bottomNavTabs: List<BottomTab> = BottomTab.DEFAULT_TABS,

    // A. Settings -> List & Metadata Customization
    val highlightLastMediaInFolder: Boolean = true,
    val scrollToLastMedia: Boolean = false,
    val selectThumbnailToMultiSelect: Boolean = false,
    val newTagPeriod: NewTagPeriod = NewTagPeriod.DAYS_7,
    val hiddenFolderBucketIds: Set<String> = emptySet(),
    val hiddenFolderPaths: Set<String> = emptySet(),
    val listSwipeGesturesEnabled: Boolean = true,
    val videoSwipeRightAction: ListSwipeAction = ListSwipeAction.MOVE_TO_VAULT,
    val videoSwipeLeftAction: ListSwipeAction = ListSwipeAction.DELETE,
    val folderSwipeRightAction: FolderSwipeAction = FolderSwipeAction.PLAY,
    val folderSwipeLeftAction: FolderSwipeAction = FolderSwipeAction.HIDE,
    val swipeHomeFoldersEnabled: Boolean = true,
    val swipeHistoryEnabled: Boolean = true,
    val swipeVaultEnabled: Boolean = true,
    val enabledFileExtensions: Set<String> = DEFAULT_VIDEO_EXTENSIONS,
    val showResolutionBadge: Boolean = true,
    val showFileSize: Boolean = true,
    val showFileExtension: Boolean = true,
    val showNewTag: Boolean = true,
    val showFolderVideoCount: Boolean = true,
    val showFolderTotalSize: Boolean = true,
    val showFolderNewTag: Boolean = true,

    // B. Settings -> Player
    val defaultOrientation: DefaultOrientationOption = DefaultOrientationOption.AUTO_VIDEO_ASPECT,
    val cutoutMode: CutoutMode = CutoutMode.EXTEND_INTO_CUTOUT,
    val showScreenLockButton: Boolean = true,
    val rememberBrightnessAcrossSessions: Boolean = false,
    val fastKeyframeScrubbing: Boolean = true,
    val useSeekPreviewCard: Boolean = true,
    val quickZoomEnabled: Boolean = true,
    val showChaptersOnPlayer: Boolean = true,
    val resumeMode: ResumeMode = ResumeMode.RESUME_AUTOMATICALLY,
    val enabledAspectRatios: Set<String> = DEFAULT_ASPECT_RATIOS,
    val rememberState: RememberStateConfig = RememberStateConfig(),

    // B2. Settings -> Background & PiP
    val backgroundPipBehavior: BackgroundPipBehavior = BackgroundPipBehavior.AUTO_PIP,
    val pipWindowMode: PipWindowMode = PipWindowMode.SYSTEM_PIP,
    val smoothSwitchAudioFade: Boolean = true,
    val pipAutoPauseWhenDismissed: Boolean = true,
    val popupRememberSizeAndPosition: Boolean = true,

    // C. Settings -> Decoder
    val hwPlusLocalDefault: Boolean = true,
    val hwPlusNetworkDefault: Boolean = true,
    val tryHwIfHwPlusFails: Boolean = true,
    val tryHwPlusIfHwFails: Boolean = true,
    val hwPlusAudioOnSwVideo: Boolean = true,
    val correctAspectRatio: Boolean = true,
    val calibratePlaybackPositionSec: Float = 0.00f, // -0.50f .. +0.50f

    // D. Settings -> Audio, Subtitle & General / Development
    val audioOutputChannelMode: AudioOutputChannelMode = AudioOutputChannelMode.AUTO,
    val pauseOnAudioFocusLoss: Boolean = true,
    val autoPauseOnHeadphoneDisconnect: Boolean = true,
    val preferredAudioLanguage: String = "",
    val preferredSubtitleLanguage: String = "",
    val autoLoadMatchingSrt: Boolean = true,
    val liveDecoderDebugOverlay: Boolean = false,
    val showStartupAnimation: Boolean = true
) {
    companion object {
        val DEFAULT_VIDEO_EXTENSIONS = setOf(
            "mp4", "mkv", "avi", "mov", "webm", "flv", "ts", "m4v", "3gp"
        )
        val DEFAULT_ASPECT_RATIOS: Set<String> = AspectRatioMode.entries.map { it.label }.toSet()
    }
}

data class OnyxLanguageOption(
    val code: String,
    val displayName: String,
    val nativeName: String = "",
    val iso3Aliases: List<String> = emptyList()
)

object OnyxMediaLanguages {
    const val CODE_AUTO: String = ""
    const val CODE_OFF: String = "off"
    const val CODE_SYSTEM: String = "system"

    val CURATED_LANGUAGES: List<OnyxLanguageOption> = listOf(
        OnyxLanguageOption("en", "English", "English", listOf("eng")),
        OnyxLanguageOption("ja", "Japanese", "日本語", listOf("jpn")),
        OnyxLanguageOption("hi", "Hindi", "हिन्दी", listOf("hin")),
        OnyxLanguageOption("ta", "Tamil", "தமிழ்", listOf("tam")),
        OnyxLanguageOption("te", "Telugu", "తెలుగు", listOf("tel")),
        OnyxLanguageOption("ko", "Korean", "한국어", listOf("kor")),
        OnyxLanguageOption("es", "Spanish", "Español", listOf("spa")),
        OnyxLanguageOption("fr", "French", "Français", listOf("fra", "fre")),
        OnyxLanguageOption("de", "German", "Deutsch", listOf("deu", "ger")),
        OnyxLanguageOption("zh", "Chinese", "中文", listOf("zho", "chi")),
        OnyxLanguageOption("ar", "Arabic", "العربية", listOf("ara")),
        OnyxLanguageOption("ru", "Russian", "Русский", listOf("rus")),
        OnyxLanguageOption("pt", "Portuguese", "Português", listOf("por")),
        OnyxLanguageOption("it", "Italian", "Italiano", listOf("ita")),
        OnyxLanguageOption("id", "Indonesian", "Bahasa Indonesia", listOf("ind")),
        OnyxLanguageOption("tr", "Turkish", "Türkçe", listOf("tur")),
        OnyxLanguageOption("ml", "Malayalam", "മലയാളം", listOf("mal")),
        OnyxLanguageOption("bn", "Bengali", "বাংলা", listOf("ben")),
        OnyxLanguageOption("kn", "Kannada", "ಕನ್ನಡ", listOf("kan")),
        OnyxLanguageOption("mr", "Marathi", "मराठी", listOf("mar")),
        OnyxLanguageOption("pa", "Punjabi", "ਪੰਜਾਬੀ", listOf("pan")),
        OnyxLanguageOption("ur", "Urdu", "اردو", listOf("urd")),
        OnyxLanguageOption("th", "Thai", "ไทย", listOf("tha")),
        OnyxLanguageOption("vi", "Vietnamese", "Tiếng Việt", listOf("vie")),
        OnyxLanguageOption("pl", "Polish", "Polski", listOf("pol")),
        OnyxLanguageOption("nl", "Dutch", "Nederlands", listOf("nld", "dut")),
        OnyxLanguageOption("uk", "Ukrainian", "Українська", listOf("ukr")),
        OnyxLanguageOption("fa", "Persian", "فارسی", listOf("fas", "per")),
        OnyxLanguageOption("tl", "Filipino / Tagalog", "Filipino", listOf("tgl", "fil")),
        OnyxLanguageOption("sv", "Swedish", "Svenska", listOf("swe"))
    )

    fun deviceLanguageDisplayName(): String {
        val locale = Locale.getDefault()
        val display = locale.getDisplayLanguage(Locale.ENGLISH).trim()
        return if (display.isNotEmpty()) {
            display.replaceFirstChar { it.uppercaseChar() }
        } else {
            locale.language.uppercase(Locale.US).ifBlank { "System" }
        }
    }

    fun resolveAudioDisplayLabel(code: String): String {
        val normalized = code.trim().lowercase(Locale.US)
        if (normalized.isEmpty() || normalized == CODE_OFF) return "File Default (Auto)"
        if (normalized == CODE_SYSTEM) return "Device Language (${deviceLanguageDisplayName()})"
        val match = CURATED_LANGUAGES.firstOrNull { it.code == normalized }
        if (match != null) return match.displayName
        val resolved = runCatching { Locale(normalized).getDisplayLanguage(Locale.ENGLISH) }.getOrNull().orEmpty().trim()
        return resolved.takeIf { it.isNotEmpty() && !it.equals(normalized, ignoreCase = true) }
            ?.replaceFirstChar { it.uppercaseChar() }
            ?: normalized.uppercase(Locale.US)
    }

    fun resolveSubtitleDisplayLabel(code: String): String {
        val normalized = code.trim().lowercase(Locale.US)
        if (normalized.isEmpty()) return "File Default (Auto)"
        if (normalized == CODE_OFF) return "Off (Disabled by Default)"
        if (normalized == CODE_SYSTEM) return "Device Language (${deviceLanguageDisplayName()})"
        val match = CURATED_LANGUAGES.firstOrNull { it.code == normalized }
        if (match != null) return match.displayName
        val resolved = runCatching { Locale(normalized).getDisplayLanguage(Locale.ENGLISH) }.getOrNull().orEmpty().trim()
        return resolved.takeIf { it.isNotEmpty() && !it.equals(normalized, ignoreCase = true) }
            ?.replaceFirstChar { it.uppercaseChar() }
            ?: normalized.uppercase(Locale.US)
    }

    /**
     * Resolves a stored preference code ("", "off", "system", or ISO 639-1) into an ordered array of
     * Media3-compatible language tags containing both 2-letter (ISO 639-1) and 3-letter (ISO 639-2B/T)
     * codes so MKV/MP4 tracks tagged e.g. "jpn"/"ja", "hin"/"hi", "eng"/"en", "fre"/"fra"/"fr" match reliably.
     */
    fun resolveMedia3LanguageTags(prefCode: String): Array<String> {
        val normalized = prefCode.trim().lowercase(Locale.US)
        if (normalized.isEmpty() || normalized == CODE_OFF) return emptyArray()

        val effectiveIso2 = if (normalized == CODE_SYSTEM) {
            Locale.getDefault().language.trim().lowercase(Locale.US)
        } else {
            normalized
        }
        if (effectiveIso2.isEmpty()) return emptyArray()

        val tags = LinkedHashSet<String>()
        tags.add(effectiveIso2)
        runCatching {
            val locale = Locale(effectiveIso2)
            val iso3 = locale.isO3Language.trim().lowercase(Locale.US)
            if (iso3.isNotEmpty()) tags.add(iso3)
        }
        CURATED_LANGUAGES.firstOrNull { it.code == effectiveIso2 }?.iso3Aliases?.forEach { alias ->
            val clean = alias.trim().lowercase(Locale.US)
            if (clean.isNotEmpty()) tags.add(clean)
        }
        // Normalize legacy Java ISO 639-1 quirks (Indonesian "in" <-> "id", Hebrew "iw" <-> "he")
        when (effectiveIso2) {
            "id" -> tags.add("in")
            "in" -> {
                tags.add("id")
                tags.add("ind")
            }
            "he" -> tags.add("iw")
            "iw" -> {
                tags.add("he")
                tags.add("heb")
            }
        }
        return tags.toTypedArray()
    }
}

data class VaultMediaEntry(
    val originalUriString: String,
    val originalFileName: String,
    val originalPath: String,
    val originalBucketId: String,
    val originalBucketName: String,
    val vaultFilePath: String,
    val title: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val dateAddedSec: Long,
    val dateModifiedSec: Long = dateAddedSec,
    val originalLastModifiedMs: Long = dateAddedSec * 1000L,
    val mimeType: String = "video/mp4",
    val isHeaderLocked: Boolean = false,
    val id: String = ""
)

@Immutable
data class VideoPlaylist(
    val id: String,
    val name: String,
    val description: String,
    val videoUris: List<String>,
    val createdAtMs: Long,
    val isSmartPlaylist: Boolean = false
)

enum class MediaManagerFilter(val label: String) {
    LARGE_VIDEOS("Large Videos"),
    UNWATCHED_VIDEOS("Unwatched"),
    COMPLETED_VIDEOS("Completed (>95%)"),
    POTENTIAL_DUPLICATES("Duplicates")
}

enum class SettingsCategory(val title: String, val subtitle: String) {
    ROOT("Settings", "Global Onyx Configuration"),
    UI_THEMES("UI & Themes", "App themes, navigation bar & visual styling"),
    NAVIGATION_BAR("Navigation Bar", "Customize bottom dock tabs"),
    VISUAL_STYLING("Visual Styling", "Accent colors, glass surfaces & player HUD appearance"),
    LIST("List & Scanner", "Metadata badges, folders, NEW tag period & scanner extensions"),
    PLAYER("Player & Gestures", "Orientation, cutout, resume mode, gestures & scrubbing"),
    BACKGROUND_PIP("Background & PiP", "Auto-switch behavior, System PiP, resizable popup & smooth fade"),
    GESTURE_SENSITIVITY("Gesture Sensitivity", "Swipe seek, volume, brightness, double-tap & zoom"),
    AUDIO("Audio & Volume Boost", "200% boost limit, output channels, focus & headphone rules"),
    SUBTITLE("Subtitles", "Subtitle styles, font size, position & auto-load .srt"),
    GENERAL("General & Tools", "Network stream, external file picker, backup & diagnostics"),
    ABOUT("About", "Version, playback engine, open-source credits & diagnostics")
}

enum class LibrarySubScreen {
    NONE,
    PRIVATE_VAULT,
    LIBRARY_HUB,
    VIDEO_PLAYLISTS,
    MEDIA_MANAGER,
    NETWORK_STREAM_HUB,
    MUSIC_MODE_QUEUE,
    SETTINGS_SUITE,
    SEARCH
}

data class LiveDecoderTelemetry(
    val fps: Float = 60f,
    val droppedFrames: Int = 0,
    val videoCodecName: String = "c2.qti.avc.decoder (HW+)",
    val audioCodecName: String = "c2.android.aac.decoder",
    val videoBitrateKbps: Int = 8450,
    val bufferedDurationMs: Long = 14_500L,
    val ramAllocatedMb: Int = 68
)

data class PlayerStatsSnapshot(
    val videoCodecLabel: String = "--",
    val videoResolution: String = "--",
    val videoFps: Float = 0f,
    val videoBitrateFormatted: String = "--",
    val dynamicRangeLabel: String = "SDR",
    val videoDecoderBadge: String = "HW",
    val videoDecoderName: String = "Initializing...",
    val audioCodecLabel: String = "--",
    val audioChannelLayout: String = "--",
    val audioSampleRateLabel: String = "--",
    val audioDecoderBadge: String = "--",
    val audioDecoderName: String = "--",
    val droppedVideoFrames: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val bufferedAheadMs: Long = 0L
)

data class VideoChapter(
    val index: Int,
    val title: String,
    val startMs: Long,
    val endMs: Long
)

data class ExternalLaunchRequest(
    val launchId: Long,
    val uri: Uri,
    val title: String,
    val sizeBytes: Long,
    val sessionId: Int = 0,
    val isWarmLaunch: Boolean = false,
    val hasExplicitTitle: Boolean = false,
    val httpHeaders: Map<String, String> = emptyMap()
)

@Immutable
data class VideoItem(
    val id: Long,
    val uri: Uri,
    val title: String,
    val displayName: String,
    val durationMs: Long,
    val sizeBytes: Long,
    val dateAddedSec: Long,
    val dateModifiedSec: Long,
    val width: Int,
    val height: Int,
    val frameRate: Float,
    val bucketId: String,
    val bucketName: String,
    val path: String,
    val mimeType: String = "video/mp4",
    val plotsummary: String? = null,
    val posterUrl: String? = null,
    val tmdb: TmdbMetadata? = null,
    val lastPositionMs: Long = 0L,
    val watchCount: Int = 0,
    val lastPlayedTimestamp: Long = 0L,
    val isSampleStream: Boolean = false,
    val explicitWatched: Boolean? = null,
    val newThresholdSeconds: Long = 7 * 24 * 3600L,
    val isExternalIntent: Boolean = false,
    val matchedInternalUriString: String? = null
) {
    val resolutionPixels: Int = width * height

    val resolutionBadge: String = formatResolutionBadge(width, height)

    val extension: String = displayName.substringAfterLast('.', "mp4").lowercase(Locale.US)

    val extensionUppercase: String = extension.uppercase(Locale.US)

    val formattedDuration: String = if (durationMs > 0L) formatDuration(durationMs) else ""

    val formattedSize: String = if (sizeBytes > 0L) formatFileSize(sizeBytes) else ""

    val progressFraction: Float = if (durationMs > 0L) {
        (lastPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val watchStatus: WatchStatus = when {
        explicitWatched == true -> WatchStatus.WATCHED
        explicitWatched == false -> WatchStatus.UNWATCHED
        watchCount > 0 && progressFraction >= 0.92f -> WatchStatus.WATCHED
        lastPositionMs > 3_000L -> WatchStatus.IN_PROGRESS
        else -> WatchStatus.UNWATCHED
    }

    val isNew: Boolean
        get() {
            if (newThresholdSeconds <= 0L) return false
            val nowSec = System.currentTimeMillis() / 1000L
            return (nowSec - dateModifiedSec) <= newThresholdSeconds
        }
}

@Immutable
data class VideoFolder(
    val bucketId: String,
    val name: String,
    val path: String,
    val videos: List<VideoItem>,
    val containsLastPlayed: Boolean = false
) {
    val videoCount: Int = videos.size

    val videoCountLabel: String = if (videoCount == 1) "1 video" else "$videoCount videos"

    val totalSizeBytes: Long = videos.sumOf { it.sizeBytes }

    val formattedTotalSize: String = formatFileSize(totalSizeBytes)

    val newestModifiedSec: Long = videos.maxOfOrNull { it.dateModifiedSec } ?: 0L

    val latestVideo: VideoItem? = videos.maxByOrNull { it.dateModifiedSec } ?: videos.firstOrNull()

    val previewVideos: List<VideoItem> = computeTopPreviewVideos(videos)

    val previewUris: List<Uri> = previewVideos.map { it.uri }

    val newVideoCount: Int = videos.count { it.isNew }

    val hasNewVideos: Boolean = newVideoCount > 0

    companion object {
        private fun computeTopPreviewVideos(videos: List<VideoItem>): List<VideoItem> {
            if (videos.size <= 3) {
                return videos.sortedByDescending { it.dateModifiedSec }
            }
            val top = ArrayList<VideoItem>(3)
            for (v in videos) {
                if (top.size < 3) {
                    top.add(v)
                    top.sortByDescending { it.dateModifiedSec }
                } else if (v.dateModifiedSec > top[2].dateModifiedSec) {
                    top[2] = v
                    top.sortByDescending { it.dateModifiedSec }
                }
            }
            return top
        }
    }
}

@Immutable
data class TrackItem(
    val groupIndex: Int,
    val trackIndex: Int,
    val id: String,
    val label: String,
    val language: String,
    val codecInfo: String,
    val isSelected: Boolean,
    val isExternal: Boolean = false,
    val formatId: String? = null,
    val rawLanguage: String? = null,
    val rawLabel: String? = null,
    val textTrackIndex: Int = -1
)

@Immutable
data class EqBand(
    val index: Int,
    val centerFreqHz: Int,
    val minLevelMb: Int,
    val maxLevelMb: Int,
    val currentLevelMb: Int
) {
    val freqLabel: String = if (centerFreqHz >= 1000) {
        String.format(Locale.US, "%.1fkHz", centerFreqHz / 1000f).replace(".0", "")
    } else {
        "${centerFreqHz}Hz"
    }
}

fun formatDuration(ms: Long, prefixNegative: Boolean = false): String {
    val safeMs = abs(ms).coerceAtLeast(0L)
    val totalSeconds = safeMs / 1000L
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    val formatted = if (hours > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
    return if (prefixNegative) "-$formatted" else formatted
}

fun formatDeltaMs(deltaMs: Long): String {
    val sign = if (deltaMs >= 0L) "+" else "-"
    val absSec = abs(deltaMs) / 1000L
    val minutes = absSec / 60L
    val seconds = absSec % 60L
    return String.format(Locale.US, "(%s%02d:%02d)", sign, minutes, seconds)
}

fun formatSyncOffsetSec(offsetMs: Long): String {
    if (offsetMs == 0L) return "0.00s"
    val sign = if (offsetMs > 0L) "+" else "-"
    val sec = abs(offsetMs) / 1000.0
    return String.format(Locale.US, "%s%.2fs", sign, sec)
}

fun formatFileSize(bytes: Long): String {
    if (bytes <= 0L) return "Stream"
    val mb = bytes.toDouble() / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.US, "%.2f GB", mb / 1024.0)
    } else {
        String.format(Locale.US, "%.1f MB", mb)
    }
}

fun formatResolutionBadge(width: Int, height: Int): String {
    val maxDim = maxOf(width, height)
    val minDim = minOf(width, height)
    return when {
        maxDim >= 3800 || minDim >= 2100 -> "4K"
        maxDim >= 2500 || minDim >= 1400 -> "2K"
        maxDim >= 1900 || minDim >= 1050 -> "1080p"
        maxDim >= 1260 || minDim >= 700 -> "720p"
        maxDim > 0 -> "${minDim}p"
        else -> "HD"
    }
}
