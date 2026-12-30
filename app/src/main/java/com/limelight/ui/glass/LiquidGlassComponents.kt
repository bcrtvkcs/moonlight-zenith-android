package com.limelight.ui.glass

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.isRenderEffectSupported
import com.kyant.backdrop.shadow.InnerShadow
import com.kyant.backdrop.shadow.Shadow
import com.limelight.ui.background.UiBackgroundManager
import com.limelight.ui.background.UiBackgroundState
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

enum class GlassElevationLevel {
    CARD,
    CHROME,
    ACCENT,
    SHEET
}

/**
 * Core Kyant0/AndroidLiquidGlass modifier wrapper.
 * Reads Snapshot-tracked [LocalGlassTokensState] inside both `effects` and `onDrawSurface`
 * so all 8 optical parameter controls update live.
 *
 * Performance guidelines enforced here:
 * - [enableBlur] can be disabled on small nested chips (e.g. Attect shortcut buttons over an
 *   already-soft panel backdrop) so only single-pass optical `lens()` runs without a second
 *   Gaussian blur pass.
 * - [enableShadow] defaults to `false` for scrolling cards and uses lighter `12–16 dp` radii on
 *   floating chrome/sheets to avoid oversized offscreen BlurMaskFilter FBOs.
 */
@Composable
fun Modifier.liquidGlassSurface(
    backdrop: Backdrop,
    shape: Shape,
    level: GlassElevationLevel = GlassElevationLevel.CARD,
    tintOverride: Color? = null,
    isFocused: Boolean = false,
    enableBlur: Boolean = true,
    enableLens: Boolean = true,
    enableShadow: Boolean = false
): Modifier {
    val tokensState = LocalGlassTokensState.current
    val tokens = tokensState.value
    val primaryColor = MaterialTheme.colorScheme.primary

    val focusBorderMod = if (isFocused) {
        Modifier.border(2.dp, primaryColor, shape)
    } else {
        Modifier
    }

    return if (isRenderEffectSupported()) {
        this
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    val t = tokensState.value
                    val blurDp = if (!enableBlur) 0.dp else when (level) {
                        GlassElevationLevel.CARD -> t.cardBlur
                        GlassElevationLevel.CHROME, GlassElevationLevel.ACCENT -> t.chromeBlur
                        GlassElevationLevel.SHEET -> t.sheetBlur
                    }
                    val refractionHeight = when (level) {
                        GlassElevationLevel.CARD -> t.cardRefractionHeight
                        GlassElevationLevel.CHROME, GlassElevationLevel.ACCENT, GlassElevationLevel.SHEET -> t.chromeRefractionHeight
                    }
                    val refractionAmount = when (level) {
                        GlassElevationLevel.CARD -> t.cardRefractionAmount
                        GlassElevationLevel.CHROME, GlassElevationLevel.ACCENT -> t.chromeRefractionAmount
                        GlassElevationLevel.SHEET -> t.cardRefractionAmount
                    }
                    if (t.vibrancyEnabled && enableBlur) {
                        vibrancy()
                    }
                    if (blurDp > 0.dp) {
                        blur(blurDp.toPx())
                    }
                    if (enableLens && refractionHeight > 0.dp && refractionAmount > 0.dp) {
                        lens(
                            refractionHeight = refractionHeight.toPx(),
                            refractionAmount = refractionAmount.toPx(),
                            depthEffect = t.depthEffect,
                            chromaticAberration = t.chromaticAberration
                        )
                    }
                },
                highlight = {
                    val t = tokensState.value
                    if (t.highlightAlpha > 0.01f || isFocused) {
                        Highlight(
                            width = if (isFocused) 1.35.dp else 0.85.dp,
                            alpha = if (isFocused) 1f else t.highlightAlpha
                        )
                    } else {
                        null
                    }
                },
                shadow = if (enableShadow) {
                    {
                        Shadow(
                            radius = if (level == GlassElevationLevel.SHEET) 16.dp else 12.dp,
                            color = Color.Black.copy(alpha = 0.24f)
                        )
                    }
                } else {
                    null
                },
                onDrawSurface = {
                    val t = tokensState.value
                    val resolvedTint = tintOverride ?: when (level) {
                        GlassElevationLevel.CARD -> t.cardTint
                        GlassElevationLevel.CHROME -> t.chromeTint
                        GlassElevationLevel.ACCENT -> t.accentTint
                        GlassElevationLevel.SHEET -> t.sheetTint
                    }
                    drawRect(resolvedTint)
                }
            )
            .then(focusBorderMod)
    } else {
        val surfaceTint = tintOverride ?: when (level) {
            GlassElevationLevel.CARD -> tokens.cardTint
            GlassElevationLevel.CHROME -> tokens.chromeTint
            GlassElevationLevel.ACCENT -> tokens.accentTint
            GlassElevationLevel.SHEET -> tokens.sheetTint
        }
        val fallbackAlpha = (surfaceTint.alpha + 0.34f).coerceAtMost(0.88f)
        this
            .clip(shape)
            .background(surfaceTint.copy(alpha = fallbackAlpha), shape)
            .border(
                width = if (isFocused) 2.dp else 1.dp,
                color = if (isFocused) primaryColor else tokens.fallbackCardBorder,
                shape = shape
            )
    }
}

/**
 * Lightweight translucent glass surface for controls nested INSIDE an already-blurred Liquid Glass
 * container (TopBar icon buttons, Landscape NavRail buttons, Dialog/BottomSheet rows & buttons).
 * Eliminates redundant stacked multi-pass GPU blurs & shadow FBOs while keeping crisp specular rims.
 */
@Composable
fun Modifier.nestedGlassSurface(
    shape: Shape,
    fillColor: Color,
    isFocused: Boolean = false
): Modifier {
    val tokens = LocalGlassTokens.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val rimAlpha = (tokens.highlightAlpha * 0.34f).coerceIn(0.10f, 0.42f)
    return this
        .clip(shape)
        .background(fillColor, shape)
        .border(
            width = if (isFocused) 1.75.dp else 0.85.dp,
            color = if (isFocused) primaryColor else Color.White.copy(alpha = rimAlpha),
            shape = shape
        )
}

/**
 * Single-pass, zero-FBO translucent Liquid Glass card surface designed for scrolling settings lists
 * (iOS 26 Settings hybrid pattern). Avoids spawning 8-10 redundant full-resolution Gaussian blurs
 * and AGSL lens passes per scroll frame while staying live-reactive to glass opacity & highlight
 * parameters. Real optical `blur + lens` stays on TopBar, TabBar/FloatingBottomBar, Dialogs, and
 * interactive touch droplets for locked 120 FPS scrolling.
 */
@Composable
fun Modifier.settingsGlassCardSurface(
    cornerRadius: Dp = 20.dp,
    isFocused: Boolean = false
): Modifier {
    val tokensState = LocalGlassTokensState.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val shape = RoundedCornerShape(cornerRadius)
    return this
        .clip(shape)
        .drawWithCache {
            val radiusPx = cornerRadius.toPx()
            val cr = CornerRadius(radiusPx, radiusPx)
            val borderWidthPx = (if (isFocused) 2.dp else 0.9.dp).toPx()
            onDrawBehind {
                val t = tokensState.value
                val baseFillAlpha = (t.cardTint.alpha + 0.14f).coerceIn(0.16f, 0.72f)
                drawRoundRect(
                    color = t.cardTint.copy(alpha = baseFillAlpha),
                    cornerRadius = cr
                )
                val sheenAlpha = (t.highlightAlpha * 0.10f).coerceIn(0.02f, 0.12f)
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = sheenAlpha),
                            Color.Transparent
                        )
                    ),
                    cornerRadius = cr
                )
                val rimColorTop = if (isFocused) {
                    primaryColor
                } else {
                    Color.White.copy(alpha = (t.highlightAlpha * 0.42f).coerceIn(0.12f, 0.48f))
                }
                val rimColorBottom = if (isFocused) {
                    primaryColor
                } else {
                    Color.White.copy(alpha = (t.highlightAlpha * 0.14f).coerceIn(0.04f, 0.18f))
                }
                drawRoundRect(
                    brush = Brush.verticalGradient(listOf(rimColorTop, rimColorBottom)),
                    cornerRadius = cr,
                    style = Stroke(width = borderWidthPx)
                )
            }
        }
}

/**
 * Root dual-backdrop Liquid Glass scaffold used by PcView, AppView, StreamSettings, and AddComputerManually.
 */
@Composable
fun LiquidGlassScaffold(
    floatingChrome: @Composable BoxScope.(combinedBackdrop: Backdrop) -> Unit = {},
    overlayContent: @Composable BoxScope.(combinedBackdrop: Backdrop) -> Unit = {},
    body: @Composable BoxScope.(backgroundBackdrop: Backdrop) -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    val bgState by UiBackgroundManager.state.collectAsState()

    MoonlightLiquidGlassTheme(bgState = bgState) {
        val colorScheme = MaterialTheme.colorScheme
        val surfaceArgb = colorScheme.surface.toArgb()

        LaunchedEffect(
            bgState.backgroundSource,
            bgState.effectiveBlurDp,
            bgState.pureBlackTheme,
            bgState.themeMode
        ) {
            activity?.let { act ->
                UiBackgroundManager.applyWindowWallpaperFlags(act, surfaceArgb)
            }
        }

        val backgroundBackdrop = rememberLayerBackdrop()
        val contentBackdrop = rememberLayerBackdrop()
        val combinedBackdrop = rememberCombinedBackdrop(backgroundBackdrop, contentBackdrop)

        CompositionLocalProvider(
            LocalBackgroundBackdrop provides backgroundBackdrop,
            LocalContentBackdrop provides combinedBackdrop
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                // LAYER 1: Edge-to-edge static background recorded into backgroundBackdrop
                LiquidGlassBackgroundLayer(
                    bgState = bgState,
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(backgroundBackdrop)
                )

                // LAYER 2: Main scrollable content recorded into contentBackdrop
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(contentBackdrop)
                ) {
                    body(backgroundBackdrop)
                }

                // LAYER 3A: Floating Liquid Glass chrome (TopBar, Pill TabBar / Floating Bottom Bar, NavRail, FAB)
                floatingChrome(combinedBackdrop)

                // LAYER 3B: Screen-specific Modal Liquid Glass Bottom Sheets & Dialogs
                overlayContent(combinedBackdrop)

                // LAYER 3C: Global Portal for Quit / Delete / Alert / Spinner Liquid Glass Dialogs
                GlassDialogPortalOverlay(
                    activity = activity,
                    backdrop = combinedBackdrop
                )
            }
        }
    }
}

/**
 * Renders the app background with ZERO per-frame GPU blur cost:
 * Custom images (and API <= 32 static wallpapers) use a static pre-blurred Bitmap computed once
 * on a background thread by [UiBackgroundManager.loadDisplayBitmapSync], rendered opaque at 100%
 * visibility under an optional color tint scrim.
 */
@Composable
fun LiquidGlassBackgroundLayer(
    bgState: UiBackgroundState,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val tintAlpha = bgState.effectiveTintOpacity / 100f

    val tintColorInt = remember(bgState.tintMode, colorScheme.surface, colorScheme.primary) {
        UiBackgroundManager.resolveTintColorInt(
            bgState.tintMode,
            colorScheme.surface.toArgb(),
            colorScheme.primary.toArgb()
        )
    }

    val displayBitmap = remember(
        bgState.backgroundSource,
        bgState.hasCustomImage,
        bgState.imageVersion,
        bgState.blurredVersion,
        bgState.effectiveBlurDp
    ) {
        UiBackgroundManager.getCachedDisplayBitmapOrLoadAsync(context, bgState)
    }
    val useLiveWindowWallpaper = bgState.isWallpaperActive && displayBitmap == null

    Box(modifier = modifier) {
        when {
            displayBitmap != null && !displayBitmap.isRecycled -> {
                Image(
                    bitmap = displayBitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            useLiveWindowWallpaper -> {
                // Transparent hole so Android FLAG_SHOW_WALLPAPER renders cleanly behind the window
            }
            else -> {
                AmbientThemeMeshBackground(
                    surface = colorScheme.surface,
                    primary = colorScheme.primary,
                    tertiary = colorScheme.tertiary,
                    secondaryContainer = colorScheme.secondaryContainer,
                    pureBlack = bgState.pureBlackTheme
                )
            }
        }

        if ((bgState.isCustomImageActive || bgState.isWallpaperActive) &&
            tintColorInt != null && tintAlpha > 0.005f
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(tintColorInt).copy(alpha = tintAlpha))
            )
        }
    }
}

@Composable
private fun AmbientThemeMeshBackground(
    surface: Color,
    primary: Color,
    tertiary: Color,
    secondaryContainer: Color,
    pureBlack: Boolean
) {
    val glowScale = if (pureBlack) 0.34f else 0.62f
    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .background(surface)
            .drawWithCache {
                val w = size.width
                val h = size.height
                val maxDim = maxOf(w, h).coerceAtLeast(1f)

                val c1 = Offset(w * 0.14f, h * 0.15f)
                val r1 = maxDim * 0.52f
                val b1 = Brush.radialGradient(
                    colors = listOf(
                        primary.copy(alpha = 0.55f * glowScale),
                        primary.copy(alpha = 0.16f * glowScale),
                        Color.Transparent
                    ),
                    center = c1,
                    radius = r1
                )

                val c2 = Offset(w * 0.88f, h * 0.34f)
                val r2 = maxDim * 0.48f
                val b2 = Brush.radialGradient(
                    colors = listOf(
                        tertiary.copy(alpha = 0.52f * glowScale),
                        tertiary.copy(alpha = 0.14f * glowScale),
                        Color.Transparent
                    ),
                    center = c2,
                    radius = r2
                )

                val c3 = Offset(w * 0.36f, h * 0.84f)
                val r3 = maxDim * 0.54f
                val b3 = Brush.radialGradient(
                    colors = listOf(
                        secondaryContainer.copy(alpha = 0.65f * glowScale),
                        primary.copy(alpha = 0.22f * glowScale),
                        Color.Transparent
                    ),
                    center = c3,
                    radius = r3
                )

                val lineBrush = Brush.linearGradient(
                    colors = listOf(
                        Color.Transparent,
                        primary.copy(alpha = 0.30f * glowScale),
                        tertiary.copy(alpha = 0.28f * glowScale),
                        Color.Transparent
                    ),
                    start = Offset(0f, h * 0.28f),
                    end = Offset(w, h * 0.68f)
                )
                val lineStart = Offset(-w * 0.1f, h * 0.25f)
                val lineEnd = Offset(w * 1.1f, h * 0.72f)
                val lineStroke = maxDim * 0.09f

                onDrawBehind {
                    drawCircle(brush = b1, radius = r1, center = c1)
                    drawCircle(brush = b2, radius = r2, center = c2)
                    drawCircle(brush = b3, radius = r3, center = c3)
                    drawLine(
                        brush = lineBrush,
                        start = lineStart,
                        end = lineEnd,
                        strokeWidth = lineStroke
                    )
                }
            }
    )
}

@Composable
fun GlassIconButton(
    @DrawableRes iconRes: Int,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 46.dp,
    iconSize: Dp = 22.dp,
    backdrop: Backdrop = LocalContentBackdrop.current,
    level: GlassElevationLevel = GlassElevationLevel.CHROME,
    iconTint: Color = MaterialTheme.colorScheme.onSurface,
    nestedInGlass: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.90f else if (isFocused) 1.06f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "glassIconScale"
    )

    val nestedFill = when {
        level == GlassElevationLevel.ACCENT -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.52f)
        isPressed -> Color.White.copy(alpha = 0.22f)
        else -> Color.White.copy(alpha = 0.12f)
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(size)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (nestedInGlass) {
                    Modifier.nestedGlassSurface(
                        shape = CircleShape,
                        fillColor = nestedFill,
                        isFocused = isFocused
                    )
                } else {
                    Modifier.liquidGlassSurface(
                        backdrop = backdrop,
                        shape = CircleShape,
                        level = level,
                        isFocused = isFocused,
                        enableShadow = true
                    )
                }
            )
            .focusable(interactionSource = interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier.size(iconSize)
        )
    }
}

@Composable
fun GlassTopBar(
    title: String,
    backdrop: Backdrop = LocalContentBackdrop.current,
    navigationIcon: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val safeInsets = WindowInsets.statusBars
        .union(WindowInsets.displayCutout)
        .union(WindowInsets.navigationBars)
        .asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(
                top = safeInsets.calculateTopPadding() + 8.dp,
                start = safeInsets.calculateStartPadding(layoutDirection) + 16.dp,
                end = safeInsets.calculateEndPadding(layoutDirection) + 16.dp
            )
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .height(60.dp)
                .liquidGlassSurface(
                    backdrop = backdrop,
                    shape = RoundedCornerShape(30.dp),
                    level = GlassElevationLevel.CHROME,
                    enableShadow = true
                )
                .padding(horizontal = 10.dp)
        ) {
            if (navigationIcon != null) {
                navigationIcon()
                Spacer(modifier = Modifier.width(10.dp))
            } else {
                Spacer(modifier = Modifier.width(10.dp))
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            actions()
        }
    }
}

@Composable
fun GlassExtendedFab(
    text: String,
    @DrawableRes iconRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    backdrop: Backdrop = LocalContentBackdrop.current
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.93f else if (isFocused) 1.05f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "glassFabScale"
    )
    val navPadding = WindowInsets.navigationBars.union(WindowInsets.displayCutout).asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .padding(
                bottom = navPadding.calculateBottomPadding() + 18.dp,
                start = navPadding.calculateStartPadding(layoutDirection) + 16.dp
            )
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(56.dp)
            .liquidGlassSurface(
                backdrop = backdrop,
                shape = RoundedCornerShape(28.dp),
                level = GlassElevationLevel.ACCENT,
                isFocused = isFocused,
                enableShadow = true
            )
            .focusable(interactionSource = interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 20.dp)
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(22.dp)
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1
        )
    }
}

/**
 * Apple iOS 26 / `Kyant0/AndroidLiquidGlass` style single-capsule Liquid Glass Tab Bar.
 *
 * Behavior:
 * - At rest (and during normal pager body swipes), the active selection indicator is a crisp flat
 *   translucent pill (`scale = 1.0f`, ZERO AGSL `lens()` or `tabContentBackdrop` FBO overhead)
 *   driven in `graphicsLayer` with zero per-frame recomposition.
 * - ONLY when the user presses or drags on the tab bar does the selection pill swell into a
 *   magnified refractive Liquid Glass droplet (`drawBackdrop` + `lens()` + specular highlight +
 *   inner shadow), smoothly settling back to the flat pill on release.
 */
@Composable
fun GlassPillTabBar(
    tabs: List<String>,
    pagerState: androidx.compose.foundation.pager.PagerState,
    onTabSelected: (Int) -> Unit,
    backdrop: Backdrop = LocalContentBackdrop.current,
    modifier: Modifier = Modifier
) {
    if (tabs.isEmpty()) return

    val tokensState = LocalGlassTokensState.current
    val scrollState = rememberScrollState()
    val density = LocalDensity.current
    val tabBounds = remember(tabs) { mutableStateMapOf<Int, Pair<Float, Float>>() }
    var viewportWidthPx by remember { mutableFloatStateOf(0f) }
    val currentOnTabSelected by rememberUpdatedState(onTabSelected)

    var isPressingBar by remember { mutableStateOf(false) }
    var scrubTargetFloat by remember { mutableFloatStateOf(pagerState.currentPage.toFloat()) }
    var hasPendingSnap by remember { mutableStateOf(false) }
    var pendingSnapTarget by remember { mutableIntStateOf(pagerState.currentPage) }

    val pressProgress by animateFloatAsState(
        targetValue = if (isPressingBar) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.72f),
        label = "pillTabPressProgress"
    )
    val animatedScrubPos by animateFloatAsState(
        targetValue = scrubTargetFloat.coerceIn(0f, tabs.lastIndex.toFloat()),
        animationSpec = spring(stiffness = Spring.StiffnessMedium, dampingRatio = 0.84f),
        label = "pillTabScrubPos"
    )
    val isInteractiveLensActive = isRenderEffectSupported() && pressProgress > 0.005f

    val settledPage by remember(pagerState) {
        derivedStateOf { pagerState.currentPage.coerceIn(0, tabs.lastIndex) }
    }

    // Drive pager smoothly while user scrubs across the top pill bar, then snap cleanly on release
    LaunchedEffect(isPressingBar, pagerState, tabs.size) {
        if (isPressingBar) {
            snapshotFlow { animatedScrubPos.coerceIn(0f, tabs.lastIndex.toFloat()) }
                .collect { pos ->
                    val page = pos.roundToInt().coerceIn(0, tabs.lastIndex)
                    val offsetFrac = (pos - page).coerceIn(-0.5f, 0.5f)
                    pagerState.scrollToPage(page = page, pageOffsetFraction = offsetFrac)
                }
        } else if (hasPendingSnap) {
            val target = pendingSnapTarget.coerceIn(0, tabs.lastIndex)
            hasPendingSnap = false
            if (pagerState.currentPage != target || abs(pagerState.currentPageOffsetFraction) > 0.001f) {
                pagerState.animateScrollToPage(
                    page = target,
                    pageOffsetFraction = 0f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.86f)
                )
            }
        }
    }

    // Keep active pill centered inside horizontal scroll container without recomposing the bar
    LaunchedEffect(pagerState, viewportWidthPx, tabs.size) {
        snapshotFlow {
            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, tabs.lastIndex.toFloat())
        }.collect { pos ->
            val maxScroll = scrollState.maxValue
            if (maxScroll > 0 && viewportWidthPx > 0f) {
                val fIdx = floor(pos).toInt().coerceIn(0, tabs.lastIndex)
                val cIdx = (fIdx + 1).coerceIn(0, tabs.lastIndex)
                val f = (pos - fIdx).coerceIn(0f, 1f)
                val sB = tabBounds[fIdx]
                val eB = tabBounds[cIdx] ?: sB
                if (sB != null && eB != null) {
                    val left = lerp(sB.first, eB.first, f)
                    val width = lerp(sB.second, eB.second, f)
                    val targetScroll = (left + width / 2f - viewportWidthPx / 2f)
                        .roundToInt()
                        .coerceIn(0, maxScroll)
                    if (abs(targetScroll - scrollState.value) > 1) {
                        scrollState.scrollTo(targetScroll)
                    }
                }
            }
        }
    }

    val tabContentBackdrop = rememberLayerBackdrop()
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryContainer = MaterialTheme.colorScheme.onPrimaryContainer
    val onSurfaceVariant = MaterialTheme.colorScheme.onSurfaceVariant

    fun findTabIndexAtContentX(contentX: Float): Float {
        if (tabBounds.isEmpty()) return settledPage.toFloat()
        for (i in tabs.indices) {
            val b = tabBounds[i] ?: continue
            if (contentX in b.first..(b.first + b.second)) {
                return i.toFloat()
            }
        }
        var bestIdx = 0
        var bestDist = Float.MAX_VALUE
        for (i in tabs.indices) {
            val b = tabBounds[i] ?: continue
            val center = b.first + b.second / 2f
            val d = abs(contentX - center)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
            }
        }
        return bestIdx.toFloat()
    }

    fun computeContinuousPosFromContentX(contentX: Float): Float {
        if (tabBounds.size < 2) return findTabIndexAtContentX(contentX)
        val firstB = tabBounds[0] ?: return 0f
        val lastB = tabBounds[tabs.lastIndex] ?: return tabs.lastIndex.toFloat()
        val firstCenter = firstB.first + firstB.second / 2f
        val lastCenter = lastB.first + lastB.second / 2f
        if (contentX <= firstCenter) return 0f
        if (contentX >= lastCenter) return tabs.lastIndex.toFloat()
        for (i in 0 until tabs.lastIndex) {
            val b0 = tabBounds[i] ?: continue
            val b1 = tabBounds[i + 1] ?: continue
            val c0 = b0.first + b0.second / 2f
            val c1 = b1.first + b1.second / 2f
            if (contentX in c0..c1 && c1 > c0) {
                return i + ((contentX - c0) / (c1 - c0)).coerceIn(0f, 1f)
            }
        }
        return findTabIndexAtContentX(contentX)
    }

    val barPaddingH = 5.dp
    val barPadPx = with(density) { barPaddingH.toPx() }
    val dragSlopPx = with(density) { 8.dp.toPx() }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .graphicsLayer {
                    val swell = lerp(1f, 1.025f, pressProgress)
                    scaleX = swell
                    scaleY = swell
                }
                .liquidGlassSurface(
                    backdrop = backdrop,
                    shape = RoundedCornerShape(24.dp),
                    level = GlassElevationLevel.CHROME,
                    enableLens = true,
                    enableShadow = true
                )
                .padding(horizontal = barPaddingH, vertical = 4.dp)
                .onGloballyPositioned { coords ->
                    viewportWidthPx = coords.size.width.toFloat()
                }
                .pointerInput(tabs.size, barPadPx, dragSlopPx) {
                    awaitEachGesture {
                        val down = awaitFirstDown(
                            requireUnconsumed = false,
                            pass = PointerEventPass.Initial
                        )
                        val downX = down.position.x
                        val contentX = (downX - barPadPx) + scrollState.value
                        val tappedTab = findTabIndexAtContentX(contentX)
                        val livePos = (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                            .coerceIn(0f, tabs.lastIndex.toFloat())
                        val touchedActive = abs(tappedTab - livePos) < 0.55f

                        down.consume()
                        isPressingBar = true
                        scrubTargetFloat = if (touchedActive) livePos else tappedTab
                        var dragging = touchedActive
                        val pointerId = down.id
                        try {
                            while (true) {
                                val event = awaitPointerEvent(PointerEventPass.Initial)
                                val change = event.changes.firstOrNull { it.id == pointerId } ?: break
                                if (!change.pressed) {
                                    change.consume()
                                    break
                                }
                                change.consume()
                                if (!dragging && abs(change.position.x - downX) >= dragSlopPx) {
                                    dragging = true
                                }
                                if (dragging) {
                                    val cX = (change.position.x - barPadPx) + scrollState.value
                                    scrubTargetFloat = computeContinuousPosFromContentX(cX)
                                }
                            }
                        } finally {
                            pendingSnapTarget = scrubTargetFloat.roundToInt().coerceIn(0, tabs.lastIndex)
                            hasPendingSnap = true
                            isPressingBar = false
                        }
                    }
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .horizontalScroll(scrollState)
            ) {
                val activeBounds = tabBounds[settledPage] ?: tabBounds[0]
                val pillShape = RoundedCornerShape(20.dp)
                val pillTransformMod: Modifier = if (activeBounds != null && activeBounds.second > 1f) {
                    val refWidthPx = activeBounds.second
                    val pillWidthDp = with(density) { refWidthPx.toDp() }
                    Modifier
                        .graphicsLayer {
                            val livePos = if (isPressingBar) {
                                animatedScrubPos
                            } else {
                                (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                                    .coerceIn(0f, tabs.lastIndex.toFloat())
                            }
                            val fIdx = floor(livePos).toInt().coerceIn(0, tabs.lastIndex)
                            val cIdx = (fIdx + 1).coerceIn(0, tabs.lastIndex)
                            val f = (livePos - fIdx).coerceIn(0f, 1f)
                            val sB = tabBounds[fIdx] ?: activeBounds
                            val eB = tabBounds[cIdx] ?: sB
                            val targetLeft = lerp(sB.first, eB.first, f)
                            val targetW = lerp(sB.second, eB.second, f)
                            val widthRatio = (targetW / refWidthPx).coerceIn(0.4f, 2.5f)
                            translationX = targetLeft + (targetW - refWidthPx) / 2f
                            scaleX = widthRatio * lerp(1f, 1.12f, pressProgress)
                            scaleY = lerp(1f, 1.16f, pressProgress)
                        }
                        .width(pillWidthDp)
                        .fillMaxHeight()
                } else {
                    Modifier
                }

                // 1. Flat resting selection pill BEHIND tab labels (zero FBO / zero AGSL at rest)
                if (activeBounds != null && activeBounds.second > 1f && pressProgress < 0.995f) {
                    Box(
                        modifier = pillTransformMod
                            .clip(pillShape)
                            .drawWithCache {
                                onDrawBehind {
                                    val t = tokensState.value
                                    val restAlpha = (t.pillTint.alpha + 0.06f).coerceIn(0.18f, 0.42f) * (1f - pressProgress)
                                    drawRect(t.pillTint.copy(alpha = restAlpha))
                                }
                            }
                    )
                }

                // 2. Tab labels — only recorded into tabContentBackdrop while interactive press lens is active
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxHeight()
                        .then(if (isInteractiveLensActive) Modifier.layerBackdrop(tabContentBackdrop) else Modifier)
                ) {
                    tabs.forEachIndexed { index, title ->
                        val isSelected = index == settledPage
                        val interactionSource = remember { MutableInteractionSource() }
                        val isFocused by interactionSource.collectIsFocusedAsState()
                        val labelColor = if (isSelected) onPrimaryContainer else onSurfaceVariant.copy(alpha = 0.84f)

                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .fillMaxHeight()
                                .onGloballyPositioned { coords ->
                                    val pos = coords.positionInParent().x
                                    val w = coords.size.width.toFloat()
                                    val prev = tabBounds[index]
                                    if (prev == null || abs(prev.first - pos) > 0.5f || abs(prev.second - w) > 0.5f) {
                                        tabBounds[index] = pos to w
                                    }
                                }
                                .clip(RoundedCornerShape(20.dp))
                                .then(
                                    if (isFocused) Modifier.border(1.5.dp, primaryColor, RoundedCornerShape(20.dp))
                                    else Modifier
                                )
                                .focusable(interactionSource = interactionSource)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null
                                ) { currentOnTabSelected(index) }
                                .padding(horizontal = 16.dp)
                        ) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                ),
                                color = labelColor,
                                maxLines = 1
                            )
                        }
                    }
                }

                // 3. Interactive refractive Liquid Glass droplet ON TOP of tab labels (ONLY while pressed/dragging)
                if (activeBounds != null && activeBounds.second > 1f && isInteractiveLensActive) {
                    Box(
                        modifier = pillTransformMod.drawBackdrop(
                            backdrop = tabContentBackdrop,
                            shape = { pillShape },
                            effects = {
                                val t = tokensState.value
                                lens(
                                    refractionHeight = lerp(0f, 11f, pressProgress).dp.toPx(),
                                    refractionAmount = lerp(0f, 22f, pressProgress).dp.toPx(),
                                    depthEffect = true,
                                    chromaticAberration = t.chromaticAberration
                                )
                            },
                            highlight = {
                                val t = tokensState.value
                                Highlight(
                                    width = 1.dp,
                                    alpha = (t.highlightAlpha * pressProgress * 1.15f).coerceIn(0f, 1f)
                                )
                            },
                            shadow = null,
                            innerShadow = {
                                InnerShadow(
                                    radius = (3.5f * pressProgress).dp,
                                    alpha = 0.20f * pressProgress
                                )
                            },
                            onDrawSurface = {
                                val t = tokensState.value
                                drawRect(t.pillTint.copy(alpha = (0.14f * pressProgress).coerceIn(0f, 0.22f)))
                            }
                        )
                    )
                }
            }
        }
    }
}

/**
 * Delegates to the authentic refractive [LiquidGlassSwitch] built with Kyant0/AndroidLiquidGlass.
 */
@Composable
fun GlassSwitch(
    checked: Boolean,
    enabled: Boolean = true,
    backdrop: Backdrop = LocalContentBackdrop.current,
    onCheckedChange: (Boolean) -> Unit
) {
    LiquidGlassSwitch(
        checked = checked,
        enabled = enabled,
        backdrop = backdrop,
        onCheckedChange = onCheckedChange
    )
}

@Composable
fun GlassBottomSheetOverlay(
    visible: Boolean,
    onDismiss: () -> Unit,
    backdrop: Backdrop = LocalContentBackdrop.current,
    content: @Composable ColumnScope.() -> Unit
) {
    if (visible) {
        BackHandler(onBack = onDismiss)
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(200)),
        exit = fadeOut(animationSpec = tween(160))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.42f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
    }

    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(
            initialOffsetY = { it / 2 },
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.82f)
        ) + fadeIn(animationSpec = tween(200)),
        exit = slideOutVertically(
            targetOffsetY = { it / 2 },
            animationSpec = tween(170)
        ) + fadeOut(animationSpec = tween(150))
    ) {
        val navPadding = WindowInsets.navigationBars.asPaddingValues()
        val sheetFocusRequester = remember { FocusRequester() }
        LaunchedEffect(visible) {
            if (visible) {
                runCatching { sheetFocusRequester.requestFocus() }
            }
        }
        Box(
            contentAlignment = Alignment.BottomCenter,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 560.dp)
                    .padding(
                        start = 12.dp,
                        end = 12.dp,
                        bottom = navPadding.calculateBottomPadding() + 12.dp
                    )
                    .focusRequester(sheetFocusRequester)
                    .focusGroup()
                    .liquidGlassSurface(
                        backdrop = backdrop,
                        shape = RoundedCornerShape(28.dp),
                        level = GlassElevationLevel.SHEET,
                        enableShadow = true
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(38.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.35f))
                )
                Spacer(modifier = Modifier.height(14.dp))
                content()
            }
        }
    }
}

@Composable
fun GlassModalDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    backdrop: Backdrop = LocalContentBackdrop.current,
    scrimAlpha: Float = 0.42f,
    cancelable: Boolean = true,
    content: @Composable ColumnScope.() -> Unit
) {
    if (visible) {
        BackHandler(enabled = true) {
            if (cancelable) {
                onDismiss()
            }
        }
    }
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(190)),
        exit = fadeOut(animationSpec = tween(150))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = scrimAlpha))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { if (cancelable) onDismiss() }
                )
        )
    }

    AnimatedVisibility(
        visible = visible,
        enter = scaleIn(
            initialScale = 0.88f,
            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.78f)
        ) + fadeIn(animationSpec = tween(190)),
        exit = scaleOut(
            targetScale = 0.91f,
            animationSpec = tween(150)
        ) + fadeOut(animationSpec = tween(140))
    ) {
        val modalFocusRequester = remember { FocusRequester() }
        LaunchedEffect(visible) {
            if (visible) {
                runCatching { modalFocusRequester.requestFocus() }
            }
        }
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.90f)
                    .widthIn(max = 460.dp)
                    .focusRequester(modalFocusRequester)
                    .focusGroup()
                    .liquidGlassSurface(
                        backdrop = backdrop,
                        shape = RoundedCornerShape(28.dp),
                        level = GlassElevationLevel.SHEET,
                        enableShadow = true
                    )
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
                    .padding(22.dp)
            ) {
                content()
            }
        }
    }
}

/**
 * State-retaining animated Liquid Glass modal dialog so both enter AND exit spring animations
 * always play smoothly instead of snapping out of the composition tree on dismiss.
 */
@Composable
fun <T : Any> GlassAnimatedModalDialog(
    targetState: T?,
    onDismiss: () -> Unit,
    backdrop: Backdrop = LocalContentBackdrop.current,
    scrimAlpha: (T) -> Float = { 0.42f },
    cancelable: (T) -> Boolean = { true },
    content: @Composable ColumnScope.(T) -> Unit
) {
    var retained by remember { mutableStateOf(targetState) }
    if (targetState != null) {
        retained = targetState
    }
    val active = targetState ?: retained
    GlassModalDialog(
        visible = targetState != null,
        onDismiss = onDismiss,
        backdrop = backdrop,
        scrimAlpha = active?.let(scrimAlpha) ?: 0.42f,
        cancelable = active?.let(cancelable) ?: true
    ) {
        if (active != null) {
            content(active)
        }
    }
}

/**
 * State-retaining animated Liquid Glass bottom sheet so both slide-in AND slide-out animations
 * play smoothly when dismissing.
 */
@Composable
fun <T : Any> GlassAnimatedBottomSheet(
    targetState: T?,
    onDismiss: () -> Unit,
    backdrop: Backdrop = LocalContentBackdrop.current,
    content: @Composable ColumnScope.(T) -> Unit
) {
    var retained by remember { mutableStateOf(targetState) }
    if (targetState != null) {
        retained = targetState
    }
    val active = targetState ?: retained
    GlassBottomSheetOverlay(
        visible = targetState != null,
        onDismiss = onDismiss,
        backdrop = backdrop
    ) {
        if (active != null) {
            content(active)
        }
    }
}

@Composable
fun GlassActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    destructive: Boolean = false,
    backdrop: Backdrop = LocalContentBackdrop.current,
    nestedInGlass: Boolean = false
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isFocused by interactionSource.collectIsFocusedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.94f else if (isFocused) 1.04f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
        label = "glassBtnScale"
    )

    val tint = when {
        destructive -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.56f)
        primary -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f)
        else -> null
    }
    val nestedFill = when {
        destructive -> MaterialTheme.colorScheme.errorContainer.copy(alpha = if (isPressed) 0.68f else 0.54f)
        primary -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = if (isPressed) 0.72f else 0.58f)
        else -> Color.White.copy(alpha = if (isPressed) 0.22f else 0.12f)
    }
    val textColor = when {
        destructive -> MaterialTheme.colorScheme.onErrorContainer
        primary -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurface
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .height(46.dp)
            .then(
                if (nestedInGlass) {
                    Modifier.nestedGlassSurface(
                        shape = RoundedCornerShape(23.dp),
                        fillColor = nestedFill,
                        isFocused = isFocused
                    )
                } else {
                    Modifier.liquidGlassSurface(
                        backdrop = backdrop,
                        shape = RoundedCornerShape(23.dp),
                        level = if (primary || destructive) GlassElevationLevel.ACCENT else GlassElevationLevel.CHROME,
                        tintOverride = tint,
                        isFocused = isFocused,
                        enableLens = true,
                        enableShadow = false
                    )
                }
            )
            .focusable(interactionSource = interactionSource)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 20.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
            color = textColor,
            maxLines = 1
        )
    }
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findActivity()
    else -> null
}
