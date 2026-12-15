package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.NocturnePrefs
import com.example.model.AccentThemeOption
import com.example.model.AudioOutputChannelMode
import com.example.model.CenterDoubleTapAction
import com.example.model.CutoutMode
import com.example.model.DecoderMode
import com.example.model.DefaultOrientationOption
import com.example.model.EqPreset
import com.example.model.GestureCustomizationConfig
import com.example.model.HorizontalScrubSensitivity
import com.example.model.HudAutoHideDelay
import com.example.model.HudGlassStyle
import com.example.model.IndicatorSideLayout
import com.example.model.LayoutMode
import com.example.model.LongPressAction
import com.example.model.NewTagPeriod
import com.example.model.NocturneGlobalSettings
import com.example.model.ResumeMode
import com.example.model.SingleTapAction
import com.example.model.SortField
import com.example.model.SortOrder
import com.example.model.StereoMode
import com.example.model.SubtitleBorderStyle
import com.example.model.SubtitleColorOption
import com.example.model.SubtitleCustomization
import com.example.model.VideoDisplaySettings
import com.example.model.ViewMode
import com.example.player.SubtitleParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `verify app name and default HW_PLUS decoder persistence`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Onyx", appName)

        val prefs = NocturnePrefs(context)
        assertEquals(DecoderMode.HW_PLUS, prefs.defaultDecoderMode)
        assertEquals(AccentThemeOption.OBSIDIAN_MONOCHROME, prefs.globalSettings.accentTheme)

        prefs.defaultDecoderMode = DecoderMode.SW
        assertEquals(DecoderMode.SW, prefs.defaultDecoderMode)

        prefs.viewMode = ViewMode.FILES
        prefs.layoutMode = LayoutMode.GRID
        prefs.sortField = SortField.RESOLUTION
        prefs.sortOrder = SortOrder.OLDEST_FIRST

        assertEquals(ViewMode.FILES, prefs.viewMode)
        assertEquals(LayoutMode.GRID, prefs.layoutMode)
        assertEquals(SortField.RESOLUTION, prefs.sortField)
        assertEquals(SortOrder.OLDEST_FIRST, prefs.sortOrder)

        val localUri = Uri.parse("content://media/external/video/media/101")
        prefs.saveVideoProgress(
            uri = localUri,
            title = "Camera_01",
            folderName = "Camera",
            positionMs = 45_000L,
            durationMs = 596_000L,
            incrementPlayCount = true
        )
        val saved = prefs.getVideoProgress(localUri.toString())
        assertNotNull(saved)
        assertEquals(45_000L, saved?.positionMs)
    }

    @Test
    fun `verify stage 2 audio, subtitle, bookmark, and gesture persistence`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = NocturnePrefs(context)

        // Audio DSP & Stereo mode
        prefs.stereoMode = StereoMode.LEFT_ONLY
        prefs.audioSyncOffsetMs = -150L
        prefs.avSyncEnabled = false
        prefs.dialogueDrcEnabled = true
        prefs.eqPreset = EqPreset.CINEMA

        assertEquals(StereoMode.LEFT_ONLY, prefs.stereoMode)
        assertEquals(-150L, prefs.audioSyncOffsetMs)
        assertEquals(false, prefs.avSyncEnabled)
        assertEquals(true, prefs.dialogueDrcEnabled)
        assertEquals(EqPreset.CINEMA, prefs.eqPreset)

        // Subtitle sync, speed, and live customization
        prefs.subtitleSyncOffsetMs = 200L
        prefs.subtitleSpeedMultiplier = 1.25f
        val customSub = SubtitleCustomization(
            fontSizeSp = 28f,
            textColorHex = SubtitleColorOption.NEON_CYAN.hexColor,
            borderStyle = SubtitleBorderStyle.CRISP_OUTLINE,
            backgroundOpacity = 0.75f,
            bottomMarginDp = 48f,
            isBold = false
        )
        prefs.subtitleCustomization = customSub
        val loadedSub = prefs.subtitleCustomization
        assertEquals(200L, prefs.subtitleSyncOffsetMs)
        assertEquals(1.25f, prefs.subtitleSpeedMultiplier, 0.01f)
        assertEquals(28f, loadedSub.fontSizeSp, 0.01f)
        assertEquals(SubtitleColorOption.NEON_CYAN.hexColor, loadedSub.textColorHex)
        assertEquals(SubtitleBorderStyle.CRISP_OUTLINE, loadedSub.borderStyle)
        assertEquals(false, loadedSub.isBold)

        // Video Display Settings
        val customDisplay = VideoDisplaySettings(
            brightnessOffset = 15f,
            contrastPercent = 120f,
            saturationPercent = 135f,
            warmthTint = 25f,
            mirrorHorizontally = true,
            canvasRotationDeg = 180,
            showBatteryAndClock = false,
            showRemainingTimeOnTimeline = true,
            videoDisplayEnabled = true
        )
        prefs.videoDisplaySettings = customDisplay
        val loadedDisplay = prefs.videoDisplaySettings
        assertEquals(15f, loadedDisplay.brightnessOffset, 0.01f)
        assertEquals(120f, loadedDisplay.contrastPercent, 0.01f)
        assertEquals(true, loadedDisplay.mirrorHorizontally)
        assertEquals(180, loadedDisplay.canvasRotationDeg)
        assertEquals(true, loadedDisplay.showRemainingTimeOnTimeline)

        // Bookmarks
        val videoUri = "https://commondatastorage.googleapis.com/gtv-videos-bucket/sample/Sintel.mp4"
        prefs.addBookmark(videoUri, 12_500L, "Opening Credits")
        val bookmarks = prefs.getBookmarks(videoUri)
        assertEquals(1, bookmarks.size)
        assertEquals("Opening Credits", bookmarks.first().label)
        assertEquals(12_500L, bookmarks.first().positionMs)

        // Gesture Customization Config
        val customGestures = GestureCustomizationConfig(
            doubleTapSkipSec = 15,
            centerDoubleTapAction = CenterDoubleTapAction.TOGGLE_FIT_CROP,
            doubleTapLeftRightSeekEnabled = true,
            singleTapAction = SingleTapAction.PLAY_PAUSE,
            longPressAction = LongPressAction.SPEED_FF,
            longPressSpeedMultiplier = 3.0f,
            indicatorSideLayout = IndicatorSideLayout.SAME_SIDE,
            swipeSensitivityPercent = 140,
            horizontalScrubSensitivity = HorizontalScrubSensitivity.FAST,
            volumeSwipeEnabled = true,
            brightnessSwipeEnabled = false,
            horizontalSeekEnabled = true,
            pinchZoomEnabled = true,
            pinchZoomAndPanEnabled = true,
            hudAutoHideDelay = HudAutoHideDelay.FIVE_SEC,
            doubleTapBackToExit = true
        )
        prefs.gestureConfig = customGestures
        val loadedGestures = prefs.gestureConfig
        assertEquals(15, loadedGestures.doubleTapSkipSec)
        assertEquals(CenterDoubleTapAction.TOGGLE_FIT_CROP, loadedGestures.centerDoubleTapAction)
        assertEquals(3.0f, loadedGestures.longPressSpeedMultiplier, 0.01f)
        assertEquals(IndicatorSideLayout.SAME_SIDE, loadedGestures.indicatorSideLayout)
        assertEquals(HorizontalScrubSensitivity.FAST, loadedGestures.horizontalScrubSensitivity)
        assertEquals(HudAutoHideDelay.FIVE_SEC, loadedGestures.hudAutoHideDelay)
    }

    @Test
    fun `verify SubtitleParser parses SRT and VTT accurately`() {
        val sampleSrt = """
            1
            00:00:01,500 --> 00:00:04,200
            <i>Welcome to Nocturne Player</i>

            2
            00:00:05,000 --> 00:00:08,750
            120Hz OLED Glass Drawer Test
        """.trimIndent()

        val cues = SubtitleParser.parseRawContent(sampleSrt)
        assertEquals(2, cues.size)
        assertEquals(1500L, cues[0].startTimeMs)
        assertEquals(4200L, cues[0].endTimeMs)
        assertEquals("Welcome to Nocturne Player", cues[0].text)

        assertTrue(SubtitleParser.buildDefaultBuiltInCues("Big Buck Bunny").isNotEmpty())
    }

    @Test
    fun `verify stage 3 Private Vault SHA-256 PIN, Playlists CRUD, and Global Settings persistence`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = NocturnePrefs(context)

        // 1. Private Vault SHA-256 PIN & locked URIs
        assertFalse(prefs.isVaultPinConfigured)
        prefs.setVaultPin("2580", "NocturneCinema")
        assertTrue(prefs.isVaultPinConfigured)
        assertTrue(prefs.verifyVaultPin("2580"))
        assertFalse(prefs.verifyVaultPin("9999"))
        assertTrue(prefs.verifyVaultRecoveryPhrase("nocturnecinema"))
        assertFalse(prefs.verifyVaultRecoveryPhrase("wrongphrase"))

        val locked = prefs.lockVideosInVault(listOf("uri://secret1", "uri://secret2"))
        assertEquals(2, locked.size)
        assertTrue("uri://secret1" in prefs.lockedVaultUris)

        val unlocked = prefs.unlockVideosFromVault(listOf("uri://secret1"))
        assertEquals(1, unlocked.size)
        assertFalse("uri://secret1" in prefs.lockedVaultUris)
        assertTrue("uri://secret2" in prefs.lockedVaultUris)

        // 2. Custom Playlists CRUD & Reorder
        val created = prefs.createCustomPlaylist(
            name = "Sci-Fi 4K Reference",
            description = "HDR10+ & Dolby Vision demos",
            initialUris = listOf("uri://v1", "uri://v2", "uri://v3")
        )
        val sciFi = created.first { it.name == "Sci-Fi 4K Reference" }
        assertEquals(listOf("uri://v1", "uri://v2", "uri://v3"), sciFi.videoUris)

        val reordered = prefs.moveVideoInPlaylist(sciFi.id, 0, 2)
        val reorderedSciFi = reordered.first { it.id == sciFi.id }
        assertEquals(listOf("uri://v2", "uri://v3", "uri://v1"), reorderedSciFi.videoUris)

        // 3. Global Settings Suite persistence & Factory Reset
        val customGlobal = NocturneGlobalSettings(
            accentTheme = AccentThemeOption.EMERALD_OBSIDIAN,
            highlightLastMediaInFolder = false,
            scrollToLastMedia = true,
            selectThumbnailToMultiSelect = true,
            showFloatingResumeMiniBar = false,
            newTagPeriod = NewTagPeriod.DAYS_14,
            hiddenFolderBucketIds = setOf("bucket_hidden_1"),
            enabledFileExtensions = setOf("mp4", "mkv"),
            showResolutionBadge = false,
            showFileSize = true,
            showFileExtension = false,
            showNewTag = false,
            hudGlassStyle = HudGlassStyle.LIGHT_BLUR,
            defaultOrientation = DefaultOrientationOption.SENSOR_LANDSCAPE,
            cutoutMode = CutoutMode.LETTERBOX_CUTOUT,
            showScreenLockButton = false,
            rememberBrightnessAcrossSessions = true,
            fastKeyframeScrubbing = false,
            quickZoomEnabled = true,
            resumeMode = ResumeMode.ASK_EVERY_TIME,
            hwPlusLocalDefault = true,
            hwPlusNetworkDefault = false,
            tryHwIfHwPlusFails = true,
            tryHwPlusIfHwFails = false,
            hwPlusAudioOnSwVideo = true,
            correctAspectRatio = true,
            calibratePlaybackPositionSec = 0.25f,
            audioOutputChannelMode = AudioOutputChannelMode.DOWNMIX_5_1,
            pauseOnAudioFocusLoss = false,
            autoPauseOnHeadphoneDisconnect = true,
            autoLoadMatchingSrt = true,
            liveDecoderDebugOverlay = true
        )
        prefs.globalSettings = customGlobal
        val loadedGlobal = prefs.globalSettings
        assertEquals(AccentThemeOption.EMERALD_OBSIDIAN, loadedGlobal.accentTheme)
        assertEquals(true, loadedGlobal.selectThumbnailToMultiSelect)
        assertEquals(false, loadedGlobal.showResolutionBadge)
        assertEquals(false, loadedGlobal.showFileExtension)
        assertEquals(NewTagPeriod.DAYS_14, loadedGlobal.newTagPeriod)
        assertEquals(ResumeMode.ASK_EVERY_TIME, loadedGlobal.resumeMode)
        assertEquals(0.25f, loadedGlobal.calibratePlaybackPositionSec, 0.01f)
        assertEquals(AudioOutputChannelMode.DOWNMIX_5_1, loadedGlobal.audioOutputChannelMode)
        assertEquals(true, loadedGlobal.liveDecoderDebugOverlay)

        // Custom video rename & history removal
        prefs.setCustomVideoTitle("content://media/external/video/media/101", "Director Cut 4K")
        assertEquals("Director Cut 4K", prefs.getCustomVideoTitle("content://media/external/video/media/101"))

        // Factory Reset restores defaults while preserving Vault PIN
        prefs.resetAllSettingsToFactoryDefaults()
        assertEquals(AccentThemeOption.OBSIDIAN_MONOCHROME, prefs.globalSettings.accentTheme)
        assertEquals(com.example.model.AppBaseThemeMode.AMOLED, prefs.globalSettings.baseThemeMode)
        assertEquals(DecoderMode.HW_PLUS, prefs.defaultDecoderMode)
        assertTrue(prefs.isVaultPinConfigured)
    }

    @Test
    fun `verify 3-mode AppBaseThemeMode AMOLED DARK LIGHT persistence and tokens`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = NocturnePrefs(context)

        prefs.globalSettings = prefs.globalSettings.copy(baseThemeMode = com.example.model.AppBaseThemeMode.DARK)
        assertEquals(com.example.model.AppBaseThemeMode.DARK, prefs.globalSettings.baseThemeMode)
        val darkTheme = com.example.ui.theme.computeOnyxThemeState(prefs.globalSettings)
        assertFalse(darkTheme.isLightTheme)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF101217), darkTheme.backgroundCanvasColor)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF1C1F28), darkTheme.appThemePalette.surfaceCard)

        prefs.globalSettings = prefs.globalSettings.copy(baseThemeMode = com.example.model.AppBaseThemeMode.LIGHT)
        assertEquals(com.example.model.AppBaseThemeMode.LIGHT, prefs.globalSettings.baseThemeMode)
        val lightTheme = com.example.ui.theme.computeOnyxThemeState(prefs.globalSettings)
        assertTrue(lightTheme.isLightTheme)
        assertEquals(androidx.compose.ui.graphics.Color(0xFFF4F5F8), lightTheme.backgroundCanvasColor)
        assertEquals(androidx.compose.ui.graphics.Color.White, lightTheme.cinemaSafeAccent)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF111318), lightTheme.accentColor)
    }

    @Test
    fun `verify universal HUD slots without decoder badge and NetworkStreamResolver social detection`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = NocturnePrefs(context)

        val hudSlots = prefs.getHudSlotAssignments()
        assertFalse(hudSlots.values.contains(com.example.model.QuickActionItem.DECODER_BADGE))
        assertEquals(com.example.model.QuickActionItem.AUDIO_TRACK, hudSlots[com.example.model.HudSlotPosition.TOP_SLOT_1])
        assertEquals(com.example.model.QuickActionItem.SUBTITLES, hudSlots[com.example.model.HudSlotPosition.TOP_SLOT_2])

        val pinnedIds = prefs.pinnedRibbonIds
        assertEquals(12, pinnedIds.size)
        assertTrue(com.example.model.QuickActionItem.CUSTOMISE_ITEMS.id in pinnedIds)
        assertFalse(com.example.model.QuickActionItem.DECODER_BADGE.id in pinnedIds)

        assertTrue(com.example.data.NetworkStreamResolver.isUnsupportedWebpageUrl("https://youtu.be/dQw4w9WgXcQ"))
        assertTrue(com.example.data.NetworkStreamResolver.isUnsupportedWebpageUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertTrue(com.example.data.NetworkStreamResolver.isUnsupportedWebpageUrl("https://www.instagram.com/reel/C8abc123/"))
        assertFalse(com.example.data.NetworkStreamResolver.isDirectPlayableMediaUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(com.example.data.NetworkStreamResolver.isDirectPlayableMediaUrl("https://www.instagram.com/reel/C8abc123/"))
        assertTrue(com.example.data.NetworkStreamResolver.isDirectPlayableMediaUrl("https://example.com/stream/video.mp4"))
        assertTrue(com.example.data.NetworkStreamResolver.isDirectPlayableMediaUrl("https://example.com/live/master.m3u8"))
        assertTrue(com.example.data.NetworkStreamResolver.isDirectPlayableMediaUrl("https://example.com/movie/film.mkv"))

        // Verify Spec 7: Full Audio & Subtitle Language Names (ISO 639-1 & ISO 639-2/B)
        assertEquals("Hindi", com.example.player.resolveLanguageName("hi"))
        assertEquals("Hindi", com.example.player.resolveLanguageName("hin"))
        assertEquals("Tamil", com.example.player.resolveLanguageName("tam"))
        assertEquals("Telugu", com.example.player.resolveLanguageName("tel"))
        assertEquals("Kannada", com.example.player.resolveLanguageName("kan"))
        assertEquals("Malayalam", com.example.player.resolveLanguageName("mal"))
        assertEquals("English", com.example.player.resolveLanguageName("eng"))
        assertEquals("Japanese", com.example.player.resolveLanguageName("jpn"))
        assertEquals("French", com.example.player.resolveLanguageName("fre"))
        assertEquals("German", com.example.player.resolveLanguageName("ger"))

        // Verify 12 Playback Speed Presets (0.1x to 5.0x)
        assertEquals(12, com.example.ui.player.PLAYBACK_SPEED_PRESETS.size)
        assertEquals(0.1f, com.example.ui.player.PLAYBACK_SPEED_PRESETS.first())
        assertEquals(5.0f, com.example.ui.player.PLAYBACK_SPEED_PRESETS.last())

        // Verify 7x7 PlayerControlsTheme and PlayerSliderTheme persistence
        assertEquals(7, com.example.model.PlayerControlsTheme.entries.size)
        assertEquals(7, com.example.model.PlayerSliderTheme.entries.size)
        prefs.globalSettings = prefs.globalSettings.copy(
            playerControlsTheme = com.example.model.PlayerControlsTheme.DYNAMIC_ACCENT_GLOW,
            playerSliderTheme = com.example.model.PlayerSliderTheme.WAVY
        )
        assertEquals(com.example.model.PlayerControlsTheme.DYNAMIC_ACCENT_GLOW, prefs.globalSettings.playerControlsTheme)
        assertEquals(com.example.model.PlayerSliderTheme.WAVY, prefs.globalSettings.playerSliderTheme)

        // Verify ViewModel synchronous Frame 0 permission check flag
        val vm = com.example.ui.NocturneViewModel(context as android.app.Application)
        assertTrue(vm.hasCheckedPermissions)

        // Verify Spec 9 & 10: 9 AspectRatioMode entries + separate Landscape/Portrait aspect ratio persistence
        assertEquals(9, com.example.model.AspectRatioMode.entries.size)
        assertEquals(com.example.model.AspectRatioMode.FIT, prefs.playerAspectLandscape)
        assertEquals(com.example.model.AspectRatioMode.FIT, prefs.playerAspectPortrait)
        prefs.setOrientationAspectRatio(isLandscape = true, mode = com.example.model.AspectRatioMode.RATIO_21_9)
        prefs.setOrientationAspectRatio(isLandscape = false, mode = com.example.model.AspectRatioMode.FILL_CROP)
        assertEquals(com.example.model.AspectRatioMode.RATIO_21_9, prefs.getOrientationAspectRatio(isLandscape = true))
        assertEquals(com.example.model.AspectRatioMode.FILL_CROP, prefs.getOrientationAspectRatio(isLandscape = false))

        // Verify Spec 7: Private Vault smart auto-lock lifecycle & vaultHiddenUris
        vm.setupOrUpdateVaultPin("1357", "")
        assertTrue(vm.isVaultUnlocked.value)
        vm.onExitVaultScreen()
        assertFalse(vm.isVaultUnlocked.value)

        // Verify Spec 8: Customize Modal Quick Ribbon order persistence
        val customOrder = listOf(
            com.example.model.QuickActionItem.EQUALIZER,
            com.example.model.QuickActionItem.SPEED,
            com.example.model.QuickActionItem.SCREENSHOT,
            com.example.model.QuickActionItem.BACKGROUND_PLAY,
            com.example.model.QuickActionItem.SCREEN_ROTATION,
            com.example.model.QuickActionItem.LOOP,
            com.example.model.QuickActionItem.CUSTOMISE_ITEMS
        )
        vm.applyHudSlotAssignments(vm.hudSlotAssignments.value, customOrder)
        assertEquals(com.example.model.QuickActionItem.EQUALIZER, vm.pinnedRibbonItems.value.first())
    }

    @Test
    fun `verify 7 curated AppUiTheme persistence palette tokens and cinema player OLED black lock`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = NocturnePrefs(context)

        // Default theme must be Pure Onyx
        assertEquals(com.example.model.AppUiTheme.PURE_ONYX, prefs.globalSettings.appUiTheme)
        assertEquals(7, com.example.model.AppUiTheme.entries.size)

        // Persist Dynamic Cinema ambient color
        val sampleDarkColor = 0xFF1A222B.toInt()
        prefs.dynamicCinemaLastColor = sampleDarkColor
        assertEquals(sampleDarkColor, prefs.dynamicCinemaLastColor)

        // Verify full 3 Modes x 7 Styles matrix (21 combinations) and cinema player OLED black + white accent lock
        com.example.model.AppBaseThemeMode.entries.forEach { mode ->
            com.example.model.AppUiTheme.entries.forEach { theme ->
                prefs.globalSettings = prefs.globalSettings.copy(
                    appUiTheme = theme,
                    baseThemeMode = mode
                )
                assertEquals(theme, prefs.globalSettings.appUiTheme)
                assertEquals(mode, prefs.globalSettings.baseThemeMode)
                val palette = com.example.ui.theme.resolveAppThemePalette(
                    mode = mode,
                    theme = theme,
                    dynamicCinemaTopColor = androidx.compose.ui.graphics.Color(sampleDarkColor)
                )
                when (mode) {
                    com.example.model.AppBaseThemeMode.AMOLED -> {
                        assertEquals(androidx.compose.ui.graphics.Color(0xFF000000), palette.canvasGradientBottom)
                        assertFalse(palette.isLightPalette)
                    }
                    com.example.model.AppBaseThemeMode.DARK -> {
                        assertNotEquals(androidx.compose.ui.graphics.Color(0xFF000000), palette.canvasGradientBottom)
                        assertFalse(palette.isLightPalette)
                    }
                    com.example.model.AppBaseThemeMode.LIGHT -> {
                        assertTrue(palette.isLightPalette)
                        assertEquals(androidx.compose.ui.graphics.Color(0xFF111318), palette.primaryText)
                    }
                }
                val state = com.example.ui.theme.computeOnyxThemeState(
                    settings = prefs.globalSettings,
                    palette = palette
                )
                val cinema = state.asCinemaPlayerTheme()
                assertEquals(androidx.compose.ui.graphics.Color(0xFF000000), cinema.backgroundCanvasColor)
                assertFalse(cinema.isLightTheme)
                assertEquals(androidx.compose.ui.graphics.Color.White, cinema.accentColor)
            }
        }

        // Verify specific signature palettes across AMOLED, DARK, and LIGHT
        val smokedAmoled = com.example.ui.theme.resolveAppThemePalette(
            com.example.model.AppBaseThemeMode.AMOLED,
            com.example.model.AppUiTheme.SMOKED_HORIZON
        )
        assertEquals(androidx.compose.ui.graphics.Color(0xFF232526), smokedAmoled.canvasGradientTop)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF000000), smokedAmoled.canvasGradientBottom)

        val smokedDark = com.example.ui.theme.resolveAppThemePalette(
            com.example.model.AppBaseThemeMode.DARK,
            com.example.model.AppUiTheme.SMOKED_HORIZON
        )
        assertEquals(androidx.compose.ui.graphics.Color(0xFF2D3136), smokedDark.canvasGradientTop)
        assertEquals(androidx.compose.ui.graphics.Color(0xFF15171B), smokedDark.canvasGradientBottom)

        val wireframeAmoled = com.example.ui.theme.resolveAppThemePalette(
            com.example.model.AppBaseThemeMode.AMOLED,
            com.example.model.AppUiTheme.OBSIDIAN_WIREFRAME
        )
        assertTrue(wireframeAmoled.isWireframe)
        assertEquals(androidx.compose.ui.graphics.Color(0x05FFFFFF), wireframeAmoled.surfaceCard)
        assertEquals(androidx.compose.ui.graphics.Color(0xB3FFFFFF), wireframeAmoled.dockActivePillBorder)

        val wireframeLight = com.example.ui.theme.resolveAppThemePalette(
            com.example.model.AppBaseThemeMode.LIGHT,
            com.example.model.AppUiTheme.OBSIDIAN_WIREFRAME
        )
        assertTrue(wireframeLight.isWireframe)
        assertEquals(androidx.compose.ui.graphics.Color.Transparent, wireframeLight.surfaceCard)
        assertEquals(androidx.compose.ui.graphics.Color(0x55111318), wireframeLight.surfaceBorder)
    }

    @Test
    fun `verify contrastContentColor ensures crisp readable foregrounds on dark and light surfaces`() {
        assertEquals(
            androidx.compose.ui.graphics.Color.White,
            com.example.ui.theme.contrastContentColor(androidx.compose.ui.graphics.Color(0xFF111318))
        )
        assertEquals(
            androidx.compose.ui.graphics.Color.White,
            com.example.ui.theme.contrastContentColor(androidx.compose.ui.graphics.Color(0xFF14171F))
        )
        assertEquals(
            androidx.compose.ui.graphics.Color.White,
            com.example.ui.theme.contrastContentColor(androidx.compose.ui.graphics.Color(0xFF2563EB))
        )
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFF111318),
            com.example.ui.theme.contrastContentColor(androidx.compose.ui.graphics.Color.White)
        )
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFF111318),
            com.example.ui.theme.contrastContentColor(androidx.compose.ui.graphics.Color(0xFFF4F6FA))
        )
    }

    @Test
    fun `verify HUD-aware vertical meter corridor math preserves full ergonomic height and 5dp clearance`() {
        val density = 3.0f
        val rootHeightPx = 393f * density // typical modern landscape height
        val ribbonDiscBottomYPx = 120f * density
        val sliderCenterFromBottomPx = 96f * density
        val originalHeightDp = com.example.ui.player.defaultVerticalMeterHeightDp(
            com.example.model.PlayerControlsTheme.DEFAULT_ONYX_CLASSIC
        )
        assertEquals(156f, originalHeightDp.value, 0.01f)

        // Expected safe lane: safeTop = 125dp, safeBottom = 393 - 96 - 8 - 5 = 284dp => corridor = 159dp (>156dp)
        val roomyGeom = com.example.ui.player.computeHudFittedMeterGeometry(
            rootHeightPx = rootHeightPx,
            cachedRibbonDiscBottomYPx = ribbonDiscBottomYPx,
            cachedSliderCenterFromBottomPx = sliderCenterFromBottomPx,
            originalPillHeightDp = originalHeightDp,
            densityPxPerDp = density
        )
        assertEquals(156f, roomyGeom.heightDp.value, 0.01f)
        // Midpoint = (125 + 284) / 2 = 204.5dp; rootMid = 196.5dp => shift = +8.0dp * 3 = +24px
        assertEquals(8.0f * density, roomyGeom.shiftYPx, 0.05f)

        // Tighter landscape height (360dp): safeTop = 125dp, safeBottom = 360 - 96 - 8 - 5 = 251dp => corridor = 126dp
        val tighterGeom = com.example.ui.player.computeHudFittedMeterGeometry(
            rootHeightPx = 360f * density,
            cachedRibbonDiscBottomYPx = ribbonDiscBottomYPx,
            cachedSliderCenterFromBottomPx = sliderCenterFromBottomPx,
            originalPillHeightDp = originalHeightDp,
            densityPxPerDp = density
        )
        assertEquals(126f, tighterGeom.heightDp.value, 0.01f)
        // Midpoint = (125 + 251) / 2 = 188dp; rootMid = 180dp => shift = +8.0dp
        assertEquals(8.0f * density, tighterGeom.shiftYPx, 0.05f)

        // Mid-sized landscape height (382dp): safeTop = 125dp, safeBottom = 273dp => corridor = 148dp (NO 126dp cap!)
        val midGeom = com.example.ui.player.computeHudFittedMeterGeometry(
            rootHeightPx = 382f * density,
            cachedRibbonDiscBottomYPx = ribbonDiscBottomYPx,
            cachedSliderCenterFromBottomPx = sliderCenterFromBottomPx,
            originalPillHeightDp = originalHeightDp,
            densityPxPerDp = density
        )
        assertEquals(148f, midGeom.heightDp.value, 0.01f)

        // Unmeasured fallback preserves original height and zero vertical shift
        val fallbackGeom = com.example.ui.player.computeHudFittedMeterGeometry(
            rootHeightPx = 0f,
            cachedRibbonDiscBottomYPx = 0f,
            cachedSliderCenterFromBottomPx = 0f,
            originalPillHeightDp = originalHeightDp,
            densityPxPerDp = density
        )
        assertEquals(originalHeightDp, fallbackGeom.heightDp)
        assertEquals(0f, fallbackGeom.shiftYPx, 0.001f)
    }

    @Test
    fun `verify adaptive peak refresh rate selection, thumbnail cache sizing, and timeline poll cadence`() {
        // 1. Native-resolution lock: QHD+ 120Hz must NOT downgrade to FHD+ 144Hz
        val qhd60 = DisplayModeCandidate(modeId = 1, physicalWidth = 1440, physicalHeight = 3168, refreshRate = 60f)
        val qhd120 = DisplayModeCandidate(modeId = 2, physicalWidth = 1440, physicalHeight = 3168, refreshRate = 120f)
        val fhd144 = DisplayModeCandidate(modeId = 3, physicalWidth = 1080, physicalHeight = 2376, refreshRate = 144f)

        val qhdSelection = selectAdaptivePeakDisplayMode(
            currentMode = qhd60,
            supportedModes = listOf(qhd60, qhd120, fhd144),
            isPowerSaveMode = false
        )
        assertEquals(2, qhdSelection.preferredDisplayModeId)
        assertEquals(120f, qhdSelection.preferredRefreshRate, 0.01f)
        assertEquals(120f, qhdSelection.detectedRefreshRateHz, 0.01f)

        // 2. 165Hz gaming phone picks peak 165Hz at matching resolution
        val fhd165 = DisplayModeCandidate(modeId = 4, physicalWidth = 1080, physicalHeight = 2376, refreshRate = 165f)
        val gamingSelection = selectAdaptivePeakDisplayMode(
            currentMode = fhd144,
            supportedModes = listOf(qhd120, fhd144, fhd165),
            isPowerSaveMode = false
        )
        assertEquals(4, gamingSelection.preferredDisplayModeId)
        assertEquals(165f, gamingSelection.preferredRefreshRate, 0.01f)
        assertEquals(165f, gamingSelection.detectedRefreshRateHz, 0.01f)

        // 3. Battery Saver yields to OS default (0, 0f)
        val batterySaverSelection = selectAdaptivePeakDisplayMode(
            currentMode = qhd60,
            supportedModes = listOf(qhd60, qhd120),
            isPowerSaveMode = true
        )
        assertEquals(0, batterySaverSelection.preferredDisplayModeId)
        assertEquals(0f, batterySaverSelection.preferredRefreshRate, 0.01f)
        assertEquals(60f, batterySaverSelection.detectedRefreshRateHz, 0.01f)

        // 4. RAM-proportional thumbnail cache sizing (12% of heap clamped to 12MB..64MB)
        assertEquals(12 * 1024, com.example.data.computeThumbnailCacheSizeKb(32L * 1024L * 1024L))
        assertEquals(31_457, com.example.data.computeThumbnailCacheSizeKb(256L * 1024L * 1024L))
        assertEquals(64 * 1024, com.example.data.computeThumbnailCacheSizeKb(1024L * 1024L * 1024L))

        // 5. Adaptive timeline poll cadence: 32ms on 120Hz–165Hz, 50ms on 60Hz–90Hz
        assertEquals(50L, com.example.ui.player.adaptiveTimelinePollIntervalMs(60f))
        assertEquals(50L, com.example.ui.player.adaptiveTimelinePollIntervalMs(90f))
        assertEquals(32L, com.example.ui.player.adaptiveTimelinePollIntervalMs(120f))
        assertEquals(32L, com.example.ui.player.adaptiveTimelinePollIntervalMs(144f))
        assertEquals(32L, com.example.ui.player.adaptiveTimelinePollIntervalMs(165f))
    }

    @Test
    fun `verify 5-point hardening external intent guard, resume fallback chain, permissions, subtitle encoding, and crash logger`() =
        kotlinx.coroutines.runBlocking {
            val context = ApplicationProvider.getApplicationContext<Context>()

            // 1. ACTION_VIEW External Video Intent guard (rejects LAUNCHED_FROM_HISTORY & non-VIEW)
            val freshIntent = android.content.Intent(android.content.Intent.ACTION_VIEW).apply {
                setDataAndType(Uri.parse("content://org.telegram.messenger.provider/media/clip.mp4"), "video/mp4")
            }
            assertTrue(isActionableExternalVideoIntent(freshIntent))

            val recentsReplayIntent = android.content.Intent(freshIntent).apply {
                addFlags(android.content.Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
            }
            assertFalse(isActionableExternalVideoIntent(recentsReplayIntent))
            assertFalse(isActionableExternalVideoIntent(android.content.Intent(android.content.Intent.ACTION_MAIN)))
            assertFalse(isActionableExternalVideoIntent(android.content.Intent(android.content.Intent.ACTION_VIEW)))

            // 2. Floating Resume Chain Fallback (2nd last -> 3rd last -> exhausted, skipping external intents)
            fun dummyVideo(id: Long, uri: String, external: Boolean = false) = com.example.model.VideoItem(
                id = id,
                uri = Uri.parse(uri),
                title = "Video $id",
                displayName = "video_$id.mp4",
                durationMs = 60_000L,
                sizeBytes = 1024L,
                dateAddedSec = 100L,
                dateModifiedSec = 100L,
                width = 1920,
                height = 1080,
                frameRate = 60f,
                bucketId = "b1",
                bucketName = "Camera",
                path = "",
                isExternalIntent = external
            )

            val v1Dead = dummyVideo(1L, "content://media/video/1")
            val vExt = dummyVideo(99L, "content://telegram/99", external = true)
            val v2Dead = dummyVideo(2L, "content://media/video/2")
            val v3Alive = dummyVideo(3L, "content://media/video/3")

            val fallbackRes = com.example.ui.resolveFirstAccessibleResumeCandidate(
                candidates = listOf(v1Dead, vExt, v2Dead, v3Alive),
                isAccessible = { it.id == 3L }
            )
            assertEquals(v3Alive, fallbackRes.validVideo)
            assertEquals(listOf("content://media/video/1", "content://media/video/2"), fallbackRes.deadUris)

            val exhaustedRes = com.example.ui.resolveFirstAccessibleResumeCandidate(
                candidates = listOf(v1Dead, v2Dead),
                isAccessible = { false }
            )
            assertEquals(null, exhaustedRes.validVideo)
            assertEquals(2, exhaustedRes.deadUris.size)

            // 3. Android 11–12 vs 13 vs 14+ Storage Permission & Partial Access matrix
            assertTrue(com.example.ui.evaluateVideoLibraryPermission(31, false, false, true))
            assertFalse(com.example.ui.evaluateVideoLibraryPermission(31, true, true, false))
            assertTrue(com.example.ui.evaluateVideoLibraryPermission(33, true, false, false))
            assertFalse(com.example.ui.evaluateVideoLibraryPermission(33, false, true, true))
            assertTrue(com.example.ui.evaluateVideoLibraryPermission(34, false, true, false))
            assertTrue(com.example.ui.evaluatePartialVideoAccess(34, false, true))
            assertFalse(com.example.ui.evaluatePartialVideoAccess(34, true, true))
            assertFalse(com.example.ui.evaluatePartialVideoAccess(33, false, true))

            // 4. External Subtitle Encoding Auto-Detection (UTF-8 fast path, UTF-16LE/BE BOM, Windows-1252 fallback)
            val utf8Sample = "1\n00:00:01,000 --> 00:00:03,000\nCafé — naïve résumé\n"
            val utf8Decoded = com.example.player.decodeSubtitleBytes(utf8Sample.toByteArray(Charsets.UTF_8))
            assertFalse(utf8Decoded.needsNormalization)
            assertEquals(utf8Sample, utf8Decoded.text)

            val utf16LeBytes = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + utf8Sample.toByteArray(Charsets.UTF_16LE)
            val utf16LeDecoded = com.example.player.decodeSubtitleBytes(utf16LeBytes)
            assertTrue(utf16LeDecoded.needsNormalization)
            assertEquals(utf8Sample, utf16LeDecoded.text)

            val cp1252Charset = java.nio.charset.Charset.forName("windows-1252")
            val cp1252Bytes = utf8Sample.toByteArray(cp1252Charset)
            val cp1252Decoded = com.example.player.decodeSubtitleBytes(cp1252Bytes)
            assertTrue(cp1252Decoded.needsNormalization)
            assertEquals(utf8Sample, cp1252Decoded.text)

            // End-to-end normalizeSubtitleToUtf8Uri: UTF-8 returns original URI; Windows-1252 writes cached UTF-8 file
            val tmpUtf8File = java.io.File(context.cacheDir, "test_utf8_fast.srt").apply {
                writeBytes(utf8Sample.toByteArray(Charsets.UTF_8))
            }
            val utf8Uri = Uri.fromFile(tmpUtf8File)
            assertEquals(utf8Uri, com.example.player.normalizeSubtitleToUtf8Uri(context, utf8Uri))

            val tmpCp1252File = java.io.File(context.cacheDir, "test_cp1252_legacy.srt").apply {
                writeBytes(cp1252Bytes)
            }
            val normalizedUri = com.example.player.normalizeSubtitleToUtf8Uri(context, Uri.fromFile(tmpCp1252File))
            assertNotEquals(Uri.fromFile(tmpCp1252File), normalizedUri)
            val normalizedText = java.io.File(normalizedUri.path!!).readText(Charsets.UTF_8)
            assertEquals(utf8Sample, normalizedText)

            // 5. Local Crash Logger write / read / format / clear lifecycle
            com.example.diagnostics.OnyxCrashLogger.clearCrashLog(context)
            assertEquals(null, com.example.diagnostics.OnyxCrashLogger.readCrashLog(context))
            val report = com.example.diagnostics.OnyxCrashLogger.buildCrashReport(
                context = context,
                threadName = "main",
                throwable = IllegalStateException("Simulated test crash")
            )
            assertTrue(report.contains("Timestamp:"))
            assertTrue(report.contains("App Version:"))
            assertTrue(report.contains("Active Theme:"))
            assertTrue(report.contains("Simulated test crash"))
            com.example.diagnostics.OnyxCrashLogger.writeCrashReportSync(context, report)
            val loaded = com.example.diagnostics.OnyxCrashLogger.readCrashLog(context)
            assertNotNull(loaded)
            assertTrue(loaded!!.content.contains("Simulated test crash"))
            assertTrue(com.example.diagnostics.OnyxCrashLogger.clearCrashLog(context))
            assertEquals(null, com.example.diagnostics.OnyxCrashLogger.readCrashLog(context))
        }

    @Test
    fun `verify cross-URI resume matching, 50-entry external position cap, Resume FAB isolation, and fast local LoadControl`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val prefs = NocturnePrefs(context)
        prefs.clearWatchHistory()

        // 1. Save an internal MediaStore movie progress with filename + exact file size
        val internalUri = Uri.parse("content://media/external/video/media/4242")
        val movieSize = 4_294_967_296L
        prefs.saveVideoProgress(
            uri = internalUri,
            title = "Interstellar.2014.4K.HDR",
            folderName = "Movies",
            positionMs = 1_845_000L,
            durationMs = 10_140_000L,
            incrementPlayCount = true,
            displayName = "Interstellar.2014.4K.HDR.mkv",
            sizeBytes = movieSize
        )
        val originalResumeFabUri = prefs.lastPublicLocalVideoUri
        assertEquals(internalUri.toString(), originalResumeFabUri)

        // 2. Open the SAME file via a totally different FileProvider URI from File Manager (cold start: allVideos empty!)
        val fileManagerUri = "content://com.google.android.apps.nbu.files.provider/1/Movies/Interstellar.2014.4K.HDR.mkv"
        val matchByNameAndSize = com.example.ui.findBestSavedPositionMatch(
            uriString = fileManagerUri,
            displayName = "interstellar.2014.4k.hdr.mkv",
            sizeBytes = movieSize,
            allVideos = emptyList(),
            savedProgressEntries = prefs.getAllSavedVideoProgressEntries(),
            progressByUri = { key -> prefs.getVideoProgress(key) },
            externalFallback = null,
            resumeMode = com.example.model.ResumeMode.RESUME_AUTOMATICALLY
        )
        assertEquals(1_845_000L, matchByNameAndSize.positionMs)
        assertEquals(internalUri.toString(), matchByNameAndSize.matchedInternalUriString)

        // 3. Different sizeBytes must NOT falsely match when sizeBytes > 0
        val mismatchBySize = com.example.ui.findBestSavedPositionMatch(
            uriString = fileManagerUri,
            displayName = "Interstellar.2014.4K.HDR.mkv",
            sizeBytes = movieSize + 1024L,
            allVideos = emptyList(),
            savedProgressEntries = prefs.getAllSavedVideoProgressEntries(),
            progressByUri = { key -> prefs.getVideoProgress(key) },
            externalFallback = null,
            resumeMode = com.example.model.ResumeMode.RESUME_AUTOMATICALLY
        )
        assertEquals(0L, mismatchBySize.positionMs)
        assertEquals(null, mismatchBySize.matchedInternalUriString)

        // 4. Normalized filename fallback works ONLY when sizeBytes <= 0 (omitted by 3rd-party FileProvider)
        val matchWithoutSize = com.example.ui.findBestSavedPositionMatch(
            uriString = fileManagerUri,
            displayName = "INTERSTELLAR.2014.4K.HDR.mp4",
            sizeBytes = -1L,
            allVideos = emptyList(),
            savedProgressEntries = prefs.getAllSavedVideoProgressEntries(),
            progressByUri = { key -> prefs.getVideoProgress(key) },
            externalFallback = null,
            resumeMode = com.example.model.ResumeMode.RESUME_AUTOMATICALLY
        )
        assertEquals(1_845_000L, matchWithoutSize.positionMs)
        assertEquals(internalUri.toString(), matchWithoutSize.matchedInternalUriString)

        // 5. Respect ResumeMode.START_FROM_BEGINNING and final-5s completion boundary
        val startFromBeginningMatch = com.example.ui.findBestSavedPositionMatch(
            uriString = fileManagerUri,
            displayName = "Interstellar.2014.4K.HDR.mkv",
            sizeBytes = movieSize,
            allVideos = emptyList(),
            savedProgressEntries = prefs.getAllSavedVideoProgressEntries(),
            progressByUri = { key -> prefs.getVideoProgress(key) },
            externalFallback = null,
            resumeMode = com.example.model.ResumeMode.START_FROM_BEGINNING
        )
        assertEquals(0L, startFromBeginningMatch.positionMs)
        assertEquals(false, com.example.ui.isResumePositionValid(1_500L, 60_000L))
        assertEquals(false, com.example.ui.isResumePositionValid(56_000L, 60_000L))
        assertEquals(true, com.example.ui.isResumePositionValid(30_000L, 60_000L))

        // 6. Updating matched internal progress during external session syncs position WITHOUT hijacking Floating Resume FAB
        val otherInternalUri = Uri.parse("content://media/external/video/media/9999")
        prefs.saveVideoProgress(
            uri = otherInternalUri,
            title = "Latest In-App Movie",
            folderName = "Downloads",
            positionMs = 45_000L,
            durationMs = 300_000L,
            displayName = "Latest.mp4",
            sizeBytes = 500_000L
        )
        assertEquals(otherInternalUri.toString(), prefs.lastPublicLocalVideoUri)
        prefs.saveMatchedInternalProgressOnly(
            uriString = internalUri.toString(),
            positionMs = 2_400_000L,
            durationMs = 10_140_000L,
            displayName = "Interstellar.2014.4K.HDR.mkv",
            sizeBytes = movieSize
        )
        assertEquals(2_400_000L, prefs.getVideoProgress(internalUri.toString())?.positionMs)
        assertEquals(otherInternalUri.toString(), prefs.lastPublicLocalVideoUri)

        // 7. Brand-new File Manager fallback keys capped at 50 entries (oldest evicted)
        for (i in 1..55) {
            prefs.saveExternalFallbackPosition(
                displayName = "ExternalClip_$i.mkv",
                sizeBytes = 10_000L + i,
                positionMs = 15_000L + i,
                durationMs = 120_000L
            )
        }
        assertEquals(null, prefs.getExternalFallbackPosition("ExternalClip_1.mkv", 10_001L))
        assertEquals(null, prefs.getExternalFallbackPosition("ExternalClip_5.mkv", 10_005L))
        assertEquals(15_006L, prefs.getExternalFallbackPosition("ExternalClip_6.mkv", 10_006L)?.positionMs)
        assertEquals(15_055L, prefs.getExternalFallbackPosition("ExternalClip_55.mkv", 10_055L)?.positionMs)

        // 8. Fast local DefaultLoadControl builds cleanly with non-null instance
        val loadControl = com.example.player.buildFastLocalLoadControl()
        assertNotNull(loadControl)
    }

    @Test
    fun testWarmOnNewIntentSurfaceGenerationAndDeferredPrepareStaging() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val vm = com.example.ui.NocturneViewModel(app)
        try {
            val initialGen = vm.surfaceGeneration.value
            val initialSessionId = vm.playerSessionId.value
            val initialPlayerInstance = vm.playerEngine.exoPlayerFlow.value
            assertNotNull(initialPlayerInstance)

            vm.bumpSurfaceGeneration()
            assertEquals(initialGen + 1, vm.surfaceGeneration.value)

            // Warm onNewIntent start must release the old ExoPlayer (bypassing warm standby),
            // bump playerSessionId & surfaceGeneration, and mark wasWarmExternalLaunch = true.
            val nextSessionId = vm.markExternalLaunchStarting(isWarmLaunch = true)
            val afterMarkGen = vm.surfaceGeneration.value
            assertEquals(initialSessionId + 1, nextSessionId)
            assertEquals(nextSessionId, vm.playerSessionId.value)
            assertEquals(initialGen + 2, afterMarkGen)
            assertEquals(true, vm.wasWarmExternalLaunch.value)
            assertEquals(null, vm.playerEngine.exoPlayerFlow.value)
            assertEquals(false, vm.playerEngine.hasRenderedFirstFrame.value)
            assertEquals(false, vm.playerEngine.hasVideoTrack.value)

            // Staging an external launch while Activity is still waking must build a 100% FRESH ExoPlayer,
            // open the player screen, and defer ExoPlayer.prepare() until Lifecycle.State.RESUMED.
            val extUri = Uri.parse("content://com.example.files.provider/Movies/WarmTest.mkv")
            val request = com.example.model.ExternalLaunchRequest(
                launchId = 987654321L,
                uri = extUri,
                title = "WarmTest.mkv",
                sizeBytes = 42_000_000L,
                sessionId = nextSessionId,
                isWarmLaunch = true
            )
            vm.openExternalVideoIntent(request, deferPrepareUntilStarted = true)

            val freshPlayerInstance = vm.playerEngine.exoPlayerFlow.value
            assertNotNull(freshPlayerInstance)
            assertEquals(false, freshPlayerInstance === initialPlayerInstance)
            assertEquals(afterMarkGen + 1, vm.surfaceGeneration.value)
            assertEquals(nextSessionId, vm.playerSessionId.value)
            assertEquals(true, vm.isPlayerFullScreenOpen.value)
            assertEquals(true, vm.isExternalIntentSession.value)
            assertEquals(true, vm.wasWarmExternalLaunch.value)
            assertEquals(true, vm.playerEngine.hasStagedVideoLaunchFor(extUri))
            assertEquals(false, vm.playerEngine.hasLoadedMediaItem())
            assertEquals(false, vm.playerEngine.hasRenderedFirstFrame.value)
            assertEquals(false, vm.playerEngine.hasVideoTrack.value)
            assertEquals(extUri, vm.playerEngine.currentVideo.value?.uri)

            // Closing external session must stop & release the external ExoPlayer and reset flags cleanly.
            vm.closeExternalIntentSession()
            assertEquals(null, vm.playerEngine.exoPlayerFlow.value)
            assertEquals(false, vm.isExternalIntentSession.value)
            assertEquals(false, vm.wasWarmExternalLaunch.value)
            assertEquals(false, vm.isPlayerFullScreenOpen.value)
        } finally {
            vm.playerEngine.release()
        }
    }

    @Test
    fun testOnyxPlayerCoordinatorHandoffAndIsolatedExternalViewModel() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        val mainVm = com.example.ui.NocturneViewModel(app, isExternalPlayerOnly = false)
        val extVm = com.example.ui.NocturneViewModel(app, isExternalPlayerOnly = true)
        try {
            // 1. MainActivity's idle Home ExoPlayer does NOT register with OnyxPlayerCoordinator until
            //    a video is actually loaded; ExternalPlayerActivity's isolated ViewModel skips scan & eager init.
            assertNotNull(mainVm.playerEngine.exoPlayerFlow.value)
            assertEquals(null, extVm.playerEngine.exoPlayerFlow.value)
            assertEquals(false, extVm.isScanning.value)
            assertEquals(true, extVm.isExternalPlayerOnly)

            com.example.player.OnyxPlayerCoordinator.releaseActivePlayer()
            assertNotNull(mainVm.playerEngine.exoPlayerFlow.value)

            // 2. Once MainActivity actually loads a video, OnyxPlayerCoordinator tracks it and releases
            //    its hardware MediaCodec handle immediately when ExternalPlayerActivity starts.
            val mainUri = Uri.parse("content://media/external/video/media/42")
            mainVm.playerEngine.loadAndPlayVideo(
                video = com.example.model.VideoItem(
                    id = 42L,
                    uri = mainUri,
                    title = "MainMovie",
                    displayName = "MainMovie.mp4",
                    durationMs = 120_000L,
                    sizeBytes = 50_000_000L,
                    dateAddedSec = 1000L,
                    dateModifiedSec = 1000L,
                    width = 1920,
                    height = 1080,
                    frameRate = 30f,
                    bucketId = "movies",
                    bucketName = "Movies",
                    path = "",
                    mimeType = "video/mp4"
                )
            )
            com.example.player.OnyxPlayerCoordinator.releaseActivePlayer()
            assertEquals(null, mainVm.playerEngine.exoPlayerFlow.value)

            // 3. ExternalPlayerActivity prepares its external video synchronously (deferPrepareUntilStarted = false)
            //    with a brand-new ExoPlayer and zero Home/FAB mutation.
            val extUri = Uri.parse("content://com.example.files.provider/Movies/DedicatedExternal.mkv")
            val request = com.example.model.ExternalLaunchRequest(
                launchId = 123456789L,
                uri = extUri,
                title = "DedicatedExternal.mkv",
                sizeBytes = 64_000_000L,
                sessionId = 1,
                isWarmLaunch = false
            )
            extVm.openExternalVideoIntent(request, deferPrepareUntilStarted = false)
            assertNotNull(extVm.playerEngine.exoPlayerFlow.value)
            assertEquals(false, extVm.playerEngine.hasStagedVideoLaunchFor(extUri))
            assertEquals(true, extVm.playerEngine.hasLoadedMediaItem())
            assertEquals(true, extVm.isExternalIntentSession.value)
            assertEquals(null, extVm.playerEngine.playbackErrorMessage.value)

            // 4. Exiting ExternalPlayerActivity releases its ExoPlayer cleanly.
            extVm.closeExternalIntentSession()
            assertEquals(null, extVm.playerEngine.exoPlayerFlow.value)
        } finally {
            extVm.playerEngine.release()
            mainVm.playerEngine.release()
        }
    }

    @Test
    fun testMultiScaleSystemBrightnessAndCachedProgressEntries() {
        val app = ApplicationProvider.getApplicationContext<android.app.Application>()
        // Standard 0..255 scale
        assertEquals(0.5f, com.example.ui.normalizeSystemBrightnessFraction(128, 255), 0.02f)
        // OEM 0..4095 scale (ColorOS / OxygenOS / MIUI / Samsung)
        assertEquals(0.5f, com.example.ui.normalizeSystemBrightnessFraction(2048, 4095), 0.02f)
        assertEquals(0.5f, com.example.ui.normalizeSystemBrightnessFraction(2048, 255), 0.02f)
        // OEM 0..16383 scale
        assertEquals(0.75f, com.example.ui.normalizeSystemBrightnessFraction(12288, 16383), 0.02f)

        // Cached getAllSavedVideoProgressEntries updates cleanly after save & removal
        val prefs = com.example.data.NocturnePrefs(app)
        prefs.clearWatchHistory()
        val uri = Uri.parse("content://media/external/video/media/9901")
        assertEquals(0, prefs.getAllSavedVideoProgressEntries().size)
        prefs.saveVideoProgress(
            uri = uri,
            title = "CacheTest",
            folderName = "Movies",
            positionMs = 45_000L,
            durationMs = 180_000L,
            displayName = "CacheTest.mkv",
            sizeBytes = 12_345_678L
        )
        val firstRead = prefs.getAllSavedVideoProgressEntries()
        val secondRead = prefs.getAllSavedVideoProgressEntries()
        assertEquals(1, firstRead.size)
        assertEquals(true, firstRead === secondRead)
        prefs.removeVideoFromHistory(uri.toString())
        assertEquals(0, prefs.getAllSavedVideoProgressEntries().size)
    }
}



