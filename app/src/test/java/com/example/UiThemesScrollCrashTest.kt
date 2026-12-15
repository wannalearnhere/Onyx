package com.example

import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import com.example.model.AppBaseThemeMode
import com.example.model.HudGlassStyle
import com.example.model.SettingsCategory
import com.example.ui.NocturneViewModel
import com.example.ui.settings.NocturneSettingsScreen
import com.example.ui.theme.LocalOnyxDockBottomClearance
import com.example.ui.theme.LocalOnyxHazeState
import com.example.ui.theme.LocalOnyxThemeState
import com.example.ui.theme.MyApplicationTheme
import com.example.ui.theme.onyxGlassSurface
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class UiThemesScrollCrashTest {

    @get:Rule
    val composeRule = createComposeRule()

    @Test
    fun scrollUiAndThemesAcrossAll7GlassStylesAndGlowBoundsWithoutCrash() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val viewModel = NocturneViewModel(app)
        viewModel.openSettingsCategory(SettingsCategory.UI_THEMES)

        try {
            composeRule.setContent {
                val settings by viewModel.globalSettings.collectAsState()
                MyApplicationTheme(globalSettings = settings) {
                    val onyxTheme = LocalOnyxThemeState.current
                    val isBackdropGlass = onyxTheme.glassStyle.isBackdropGlass
                    val hazeState = remember { HazeState() }
                    CompositionLocalProvider(
                        LocalOnyxHazeState provides hazeState,
                        LocalOnyxDockBottomClearance provides if (isBackdropGlass) 94.dp else 0.dp
                    ) {
                        Box(modifier = Modifier.fillMaxSize()) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .then(if (isBackdropGlass) Modifier.hazeSource(state = hazeState) else Modifier)
                            ) {
                                CompositionLocalProvider(LocalOnyxHazeState provides null) {
                                    NocturneSettingsScreen(
                                        viewModel = viewModel,
                                        onClose = {},
                                        isEmbeddedTab = true,
                                        onOpenNetworkStream = {},
                                        onOpenExternalFilePicker = {},
                                        onOpenVault = {}
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .height(70.dp)
                                    .onyxGlassSurface(
                                        shape = RoundedCornerShape(35.dp),
                                        theme = onyxTheme,
                                        useLiveBackdropBlur = true,
                                        isDock = true
                                    )
                            )
                        }
                    }
                }
            }

            composeRule.waitForIdle()

            // Scroll all the way to the very bottom of UI & Themes for list-density coverage.
            composeRule.onNodeWithTag("ui_themes_sub_screen", useUnmergedTree = true)
                .performScrollToNode(hasTestTag("list_density_compact"))
            composeRule.waitForIdle()

            // Glass style and glow now live in the dedicated VISUAL STYLING sub-screen.
            composeRule.onNodeWithTag("ui_themes_sub_screen", useUnmergedTree = true)
                .performScrollToNode(hasTestTag("setting_visual_styling_button"))
            composeRule.onNodeWithTag("setting_visual_styling_button").performClick()
            composeRule.waitForIdle()

            // Scroll the visual styling screen to the border glow slider.
            composeRule.onNodeWithTag("visual_styling_sub_screen", useUnmergedTree = true)
                .performScrollToNode(hasTestTag("slider_glass_border_glow"))
            composeRule.waitForIdle()

            // Select every single one of the 7 Glass Surface Styles
            HudGlassStyle.entries.forEach { style ->
                val chipTag = "glass_style_${style.name.lowercase()}"
                composeRule.onNodeWithTag("visual_styling_sub_screen", useUnmergedTree = true)
                    .performScrollToNode(hasTestTag(chipTag))
                composeRule.onNodeWithTag(chipTag).performClick()
                composeRule.waitForIdle()
                assertEquals(style, viewModel.globalSettings.value.hudGlassStyle)
            }

            // Exercise 0% and 100% glow across AMOLED, DARK, and LIGHT with all 4 backdrop glass styles
            listOf(
                HudGlassStyle.SIMPLE_LIQUID_GLASS,
                HudGlassStyle.SUSPENDED_LIQUID_GLASS,
                HudGlassStyle.CRYSTAL_CLEAR_GLASS,
                HudGlassStyle.OBSIDIAN_ACRYLIC
            ).forEach { style ->
                AppBaseThemeMode.entries.forEach { mode ->
                    listOf(0f, 0.5f, 1f).forEach { glow ->
                        viewModel.updateGlobalSettings {
                            it.copy(
                                hudGlassStyle = style,
                                baseThemeMode = mode,
                                glassBorderGlowIntensity = glow
                            )
                        }
                        composeRule.waitForIdle()
                    }
                }
            }
        } finally {
            viewModel.playerEngine.release()
        }
    }
}
