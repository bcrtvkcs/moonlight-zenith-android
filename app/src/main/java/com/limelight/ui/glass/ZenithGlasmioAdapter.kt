package com.limelight.ui.glass

import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import com.limelight.R
import com.limelight.preferences.StreamSettings
import com.limelight.ui.background.UiBackgroundState
import io.github.neoruaa.glasmio.core.DefaultGlassDiffusion
import io.github.neoruaa.glasmio.core.GlassAppearance
import io.github.neoruaa.glasmio.core.GlasmioTheme
import io.github.neoruaa.glasmio.core.LocalGlasmioDisplayCutoutFixEnabled
import io.github.neoruaa.glasmio.core.LocalGroupedListBackgroundAlpha
import io.github.neoruaa.glasmio.core.defaultGlassColors
import io.github.neoruaa.glasmio.icons.GlasmioIconProvider
import io.github.neoruaa.glasmio.icons.GlasmioIconResolver
import io.github.neoruaa.glasmio.icons.MaterialGlasmioIconResolver
import io.github.neoruaa.glasmio.icons.SfSymbol
import io.github.neoruaa.glasmio.ui.GlasmioTabItem

internal fun isGlasmioSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/**
 * Installs NEORUAA/Glasmio tokens strictly for the Glasmio-powered Settings tabs, Settings
 * grouped option surfaces, and Attect Liquid Glass menu while preserving Zenith's active
 * [MaterialTheme.colorScheme], typography, and custom background image/wallpaper visibility.
 */
@RequiresApi(Build.VERSION_CODES.S)
@Composable
internal fun ZenithGlasmioTheme(
    bgState: UiBackgroundState,
    groupedListAlphaOverride: Float? = null,
    content: @Composable () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val typography = MaterialTheme.typography

    val navBasicIcon = ImageVector.vectorResource(R.drawable.ic_nav_basic)
    val navAudioIcon = ImageVector.vectorResource(R.drawable.ic_nav_audio)
    val navGamepadIcon = ImageVector.vectorResource(R.drawable.ic_nav_gamepad)
    val navInputIcon = ImageVector.vectorResource(R.drawable.ic_nav_input)
    val navUiIcon = ImageVector.vectorResource(R.drawable.ic_nav_ui)
    val navFallbackIcon = ImageVector.vectorResource(R.drawable.ic_settings)

    val iconResolver = remember(
        navBasicIcon,
        navAudioIcon,
        navGamepadIcon,
        navInputIcon,
        navUiIcon,
        navFallbackIcon
    ) {
        GlasmioIconResolver { systemName ->
            when (systemName) {
                SfSymbol.Layers.systemName -> navBasicIcon
                SfSymbol.Waveform.systemName -> navAudioIcon
                SfSymbol.Star.systemName -> navGamepadIcon
                SfSymbol.Gearshape.systemName -> navInputIcon
                SfSymbol.Sparkles.systemName -> navUiIcon
                SfSymbol.Settings.systemName -> navFallbackIcon
                else -> MaterialGlasmioIconResolver.resolve(systemName)
            }
        }
    }

    val diffusion = when (bgState.liquidGlassStyle) {
        "clear" -> 0.15f
        "tinted" -> 0.78f
        else -> DefaultGlassDiffusion
    }

    val appearance = remember(diffusion) {
        GlassAppearance(
            liquidGlassEnabled = true,
            reduceTransparency = false,
            adaptiveColorScheme = false,
            glassDiffusion = diffusion
        )
    }

    val elevatedBg = if (bgState.pureBlackTheme) {
        Color(0xFF14161D)
    } else {
        Color(0xFF1C1C1E)
    }

    val glassColors = remember(scheme.primary, elevatedBg, bgState.pureBlackTheme) {
        defaultGlassColors(isDark = true, accent = scheme.primary).copy(
            elevatedBackground = elevatedBg,
            groupedBackground = if (bgState.pureBlackTheme) Color.Black else Color(0xFF11131A)
        )
    }

    val groupedListAlpha = groupedListAlphaOverride ?: run {
        val opacityFrac = (bgState.effectiveGlassSurfaceOpacity / 100f).coerceIn(0.05f, 0.75f)
        if (bgState.isCustomImageActive || bgState.isWallpaperActive) {
            // Keep custom background images and wallpapers clearly visible behind Glasmio grouped lists
            (0.36f + opacityFrac * 0.60f).coerceIn(0.42f, 0.82f)
        } else {
            (0.62f + opacityFrac * 0.36f).coerceIn(0.66f, 0.90f)
        }
    }

    CompositionLocalProvider(
        LocalGlasmioDisplayCutoutFixEnabled provides false,
        LocalGroupedListBackgroundAlpha provides groupedListAlpha
    ) {
        GlasmioTheme(
            isDark = true,
            colorScheme = scheme,
            typography = typography,
            colors = glassColors,
            appearance = appearance
        ) {
            GlasmioIconProvider(resolver = iconResolver) {
                content()
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
@Composable
internal fun buildZenithGlasmioNavTabs(
    categories: List<StreamSettings.CategoryTab>
): List<GlasmioTabItem<Int>> {
    val labelBasic = stringResource(R.string.nav_short_basic)
    val labelAudio = stringResource(R.string.nav_short_audio)
    val labelGamepad = stringResource(R.string.nav_short_gamepad)
    val labelInput = stringResource(R.string.nav_short_input)
    val labelUi = stringResource(R.string.nav_short_ui)

    return remember(categories, labelBasic, labelAudio, labelGamepad, labelInput, labelUi) {
        categories.mapIndexed { index, cat ->
            val fallbackTitle = cat.title?.toString().orEmpty()
            val (label, symbol) = when (cat.key) {
                "category_basic_settings" -> labelBasic to SfSymbol.Layers
                "category_audio_settings" -> labelAudio to SfSymbol.Waveform
                "category_gamepad_settings" -> labelGamepad to SfSymbol.Star
                "category_input_settings" -> labelInput to SfSymbol.Gearshape
                "category_ui_settings" -> labelUi to SfSymbol.Sparkles
                else -> fallbackTitle.take(10) to SfSymbol.Settings
            }
            GlasmioTabItem(
                key = index,
                label = label,
                symbol = symbol,
                contentDescription = fallbackTitle.ifEmpty { label }
            )
        }
    }
}
