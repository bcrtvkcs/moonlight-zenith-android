package com.limelight.ui.glass

import android.graphics.Color as AndroidColor
import android.graphics.PixelFormat
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.capsule.ContinuousRoundedRectangle
import com.kyant.shapes.Capsule
import com.limelight.R
import com.limelight.ui.background.UiBackgroundManager
import com.limelight.ui.background.UiBackgroundState
import io.github.neoruaa.glasmio.core.IosTypography
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.core.SheetGroupedListBackgroundAlpha
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.GlassEmphasis
import io.github.neoruaa.glasmio.glass.GlassSurface
import io.github.neoruaa.glasmio.glass.NavigationGlassMaterial
import io.github.neoruaa.glasmio.glass.rememberSharedGlassBackdrop
import io.github.neoruaa.glasmio.glass.render.Backdrop as GlasmioBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop as glasmioLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop as rememberGlasmioLayerBackdrop
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.icons.SfIcon
import io.github.neoruaa.glasmio.ui.GlasmioButton
import io.github.neoruaa.glasmio.ui.GlasmioButtonSize
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioListRow
import io.github.neoruaa.glasmio.ui.GlasmioSlider
import io.github.neoruaa.glasmio.ui.GlasmioSwitch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.roundToInt
import studio.attect.limelight.GameAttectActivity
import studio.attect.limelight.R as AttectR

private enum class AttectChipTone {
    STANDARD,
    PRIMARY,
    DESTRUCTIVE,
    NVIDIA
}

private enum class AttectGlassSubPicker {
    NONE,
    AUDIO_OUTPUT,
    KEYBOARD_LAYOUT,
    VIDEO_UPSCALER
}

private data class AttectGlassButtonSpec(
    @StringRes val labelRes: Int,
    val labelOverride: String? = null,
    val actionId: Int,
    val longPressActionId: Int? = null,
    val weight: Float = 1f,
    val tone: AttectChipTone = AttectChipTone.STANDARD
)

/**
 * Genuine Kyant0/AndroidLiquidGlass Compose host for the in-stream Attect overflow menu.
 *
 * Key properties:
 * - Zero latency during gameplay: the ComponentDialog is created fresh ONLY when opened and
 *   completely dismissed when closed.
 * - Non-focusable (`FLAG_NOT_FOCUSABLE`) so Game never loses pointer capture or immersive bars.
 * - Keeps the live game stream behind the menu completely sharp (no fullscreen blur-behind or dim).
 * - Includes inline Liquid Glass pickers for Audio Output and Host Keyboard Layout so they can
 *   be changed live mid-stream without leaving the glass overlay.
 */
class AttectGlassMenuHost private constructor(
    private val activity: GameAttectActivity
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeDialog: ComponentDialog? = null
    private var pendingDismissDialog: ComponentDialog? = null
    private var pendingDismissRunnable: Runnable? = null
    private var visibleFlow: MutableStateFlow<Boolean>? = null
    private var subPickerFlow: MutableStateFlow<AttectGlassSubPicker>? = null
    private val quickStateFlow = MutableStateFlow(activity.quickSettingsState)

    init {
        activity.onQuickSettingsStateChanged = { state ->
            quickStateFlow.value = state
        }
        activity.onBackPressedWhileOverflowOpen = {
            val spFlow = subPickerFlow
            if (spFlow != null && spFlow.value != AttectGlassSubPicker.NONE) {
                spFlow.value = AttectGlassSubPicker.NONE
                true
            } else {
                false
            }
        }
    }

    private fun handleToggle(show: Boolean): Boolean {
        if (show) {
            showMenu()
        } else {
            dismissMenu(notifyActivity = false)
        }
        return true
    }

    private fun showMenu() {
        if (activity.isFinishing || activity.isDestroyed) return
        UiBackgroundManager.refreshFromPreferences(activity)
        quickStateFlow.value = activity.quickSettingsState
        dismissImmediate()

        val stateVisible = MutableStateFlow(true)
        val stateSubPicker = MutableStateFlow(AttectGlassSubPicker.NONE)
        visibleFlow = stateVisible
        subPickerFlow = stateSubPicker

        try {
            val dlg = ComponentDialog(activity, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen)
            dlg.requestWindowFeature(Window.FEATURE_NO_TITLE)
            dlg.setCancelable(false)
            dlg.setCanceledOnTouchOutside(false)

            val composeView = ComposeView(activity).apply {
                layoutParams = ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setContent {
                    AttectGlassMenuScreen(
                        visibleFlow = stateVisible,
                        subPickerFlow = stateSubPicker,
                        quickStateFlow = quickStateFlow,
                        onAction = { actionId ->
                            dismissMenu(notifyActivity = true)
                            activity.performAttectAction(actionId)
                        },
                        onAudioOutputApplied = { clientEnabled, hostEnabled ->
                            dismissMenu(notifyActivity = true)
                            activity.onAudioOutputApplied?.invoke(clientEnabled, hostEnabled)
                        },
                        onKeyboardLayoutSelected = { layoutValue ->
                            dismissMenu(notifyActivity = true)
                            activity.onKeyboardLayoutSelected?.invoke(layoutValue)
                        },
                        onVideoEffectsApplied = { upscaler, sharpness, deband, fakeHdr ->
                            activity.onVideoEffectsApplied?.invoke(upscaler, sharpness, deband, fakeHdr)
                        },
                        onDismiss = {
                            dismissMenu(notifyActivity = true)
                        }
                    )
                }
            }

            dlg.setContentView(composeView)

            dlg.window?.let { win ->
                win.setLayout(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
                win.setFormat(PixelFormat.TRANSLUCENT)
                win.setBackgroundDrawable(ColorDrawable(AndroidColor.TRANSPARENT))
                win.decorView.setBackgroundColor(AndroidColor.TRANSPARENT)
                win.clearFlags(
                    WindowManager.LayoutParams.FLAG_BLUR_BEHIND
                            or WindowManager.LayoutParams.FLAG_DIM_BEHIND
                )
                win.addFlags(
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                )
                val lp = win.attributes
                if (lp != null) {
                    lp.dimAmount = 0f
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        lp.layoutInDisplayCutoutMode =
                            WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                    win.attributes = lp
                }
            }

            activeDialog = dlg
            dlg.show()
        } catch (_: Throwable) {
            activity.onExternalOverflowMenuDismissed()
        }
    }

    private fun dismissMenu(notifyActivity: Boolean) {
        val dlg = activeDialog
        visibleFlow?.value = false
        subPickerFlow?.value = AttectGlassSubPicker.NONE
        if (notifyActivity) {
            activity.onExternalOverflowMenuDismissed()
        }
        if (dlg != null) {
            activeDialog = null
            visibleFlow = null
            subPickerFlow = null
            pendingDismissRunnable?.let { mainHandler.removeCallbacks(it) }
            pendingDismissDialog?.let { prev ->
                if (prev !== dlg) {
                    try {
                        if (prev.isShowing) prev.dismiss()
                    } catch (_: Throwable) {
                    }
                }
            }
            pendingDismissDialog = dlg
            val r = Runnable {
                pendingDismissRunnable = null
                if (pendingDismissDialog === dlg) {
                    pendingDismissDialog = null
                }
                try {
                    if (dlg.isShowing) {
                        dlg.dismiss()
                    }
                } catch (_: Throwable) {
                }
            }
            pendingDismissRunnable = r
            mainHandler.postDelayed(r, 170L)
        }
    }

    fun dismissImmediate() {
        pendingDismissRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingDismissRunnable = null
        val pendingDlg = pendingDismissDialog
        pendingDismissDialog = null
        if (pendingDlg != null) {
            try {
                if (pendingDlg.isShowing) {
                    pendingDlg.dismiss()
                }
            } catch (_: Throwable) {
            }
        }
        val dlg = activeDialog
        activeDialog = null
        visibleFlow = null
        subPickerFlow = null
        if (dlg != null && dlg !== pendingDlg) {
            try {
                if (dlg.isShowing) {
                    dlg.dismiss()
                }
            } catch (_: Throwable) {
            }
        }
    }

    companion object {
        @JvmStatic
        fun attach(activity: GameAttectActivity): AttectGlassMenuHost {
            val host = AttectGlassMenuHost(activity)
            activity.customOverflowMenuHandler = { show -> host.handleToggle(show) }
            return host
        }
    }
}

@Composable
private fun AttectGlassMenuScreen(
    visibleFlow: StateFlow<Boolean>,
    subPickerFlow: MutableStateFlow<AttectGlassSubPicker>,
    quickStateFlow: StateFlow<GameAttectActivity.QuickSettingsState>,
    onAction: (Int) -> Unit,
    onAudioOutputApplied: (clientEnabled: Boolean, hostEnabled: Boolean) -> Unit,
    onKeyboardLayoutSelected: (layoutValue: String) -> Unit,
    onVideoEffectsApplied: (upscaler: String, sharpness: Int, debanding: Boolean, fakeHdr: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val bgState by UiBackgroundManager.state.collectAsState()
    val visible by visibleFlow.collectAsState()
    val quickState by quickStateFlow.collectAsState()
    val subPicker by subPickerFlow.collectAsState()
    var entered by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        delay(16)
        entered = true
    }

    val row1 = remember(quickState.touchscreenModeEnabled, quickState.remoteDesktopMouseEnabled) {
        listOf(
            AttectGlassButtonSpec(AttectR.string.virtual_key_esc, actionId = GameAttectActivity.ACTION_ESC, weight = 0.85f, tone = AttectChipTone.PRIMARY),
            AttectGlassButtonSpec(AttectR.string.virtual_key_win, actionId = GameAttectActivity.ACTION_WIN, weight = 0.85f, tone = AttectChipTone.PRIMARY),
            AttectGlassButtonSpec(AttectR.string.virtual_key_system_menu, actionId = GameAttectActivity.ACTION_SYSTEM_MENU, weight = 1.15f),
            AttectGlassButtonSpec(AttectR.string.virtual_mouse_middle_key, actionId = GameAttectActivity.ACTION_MIDDLE_MOUSE, weight = 1.0f),
            AttectGlassButtonSpec(AttectR.string.on_screen_game_pad, actionId = GameAttectActivity.ACTION_ONSCREEN_GAMEPAD, weight = 1.45f, tone = AttectChipTone.PRIMARY),
            AttectGlassButtonSpec(
                labelRes = AttectR.string.input_touchscreen_mode,
                actionId = GameAttectActivity.ACTION_TOUCHSCREEN_MODE,
                weight = 1.35f,
                tone = if (quickState.touchscreenModeEnabled) AttectChipTone.PRIMARY else AttectChipTone.STANDARD
            ),
            AttectGlassButtonSpec(
                labelRes = AttectR.string.quick_remote_mouse,
                actionId = GameAttectActivity.ACTION_TOGGLE_REMOTE_MOUSE,
                weight = 1.65f,
                tone = if (quickState.remoteDesktopMouseEnabled) AttectChipTone.PRIMARY else AttectChipTone.STANDARD
            )
        )
    }
    val row2 = remember {
        listOf(
            AttectGlassButtonSpec(AttectR.string.virtual_key_exit_program, actionId = GameAttectActivity.ACTION_EXIT_PROGRAM, tone = AttectChipTone.DESTRUCTIVE),
            AttectGlassButtonSpec(AttectR.string.virtual_key_screenshot, actionId = GameAttectActivity.ACTION_SCREENSHOT, longPressActionId = GameAttectActivity.ACTION_SCREENSHOT_WIN),
            AttectGlassButtonSpec(AttectR.string.virtual_key_taskmgr, actionId = GameAttectActivity.ACTION_TASK_MANAGER),
            AttectGlassButtonSpec(AttectR.string.virtual_key_explorer, actionId = GameAttectActivity.ACTION_EXPLORER),
            AttectGlassButtonSpec(AttectR.string.virtual_key_copy, actionId = GameAttectActivity.ACTION_COPY),
            AttectGlassButtonSpec(AttectR.string.virtual_key_cut, actionId = GameAttectActivity.ACTION_CUT),
            AttectGlassButtonSpec(AttectR.string.virtual_key_paste, actionId = GameAttectActivity.ACTION_PASTE),
            AttectGlassButtonSpec(AttectR.string.virtual_key_select_all, actionId = GameAttectActivity.ACTION_SELECT_ALL)
        )
    }

    val audioLabelBase = stringResource(id = AttectR.string.quick_audio_output)
    val layoutLabelBase = stringResource(id = AttectR.string.quick_keyboard_layout)
    val upscalerLabelBase = stringResource(id = AttectR.string.quick_video_upscaler)
    val row3 = remember(quickState, audioLabelBase, layoutLabelBase) {
        val audioLabel = if (quickState.audioOutputShortLabel.isNotEmpty()) {
            "$audioLabelBase: ${quickState.audioOutputShortLabel}"
        } else {
            audioLabelBase
        }
        val layoutLabel = if (quickState.keyboardLayoutShortLabel.isNotEmpty()) {
            "$layoutLabelBase: ${quickState.keyboardLayoutShortLabel}"
        } else {
            layoutLabelBase
        }
        listOf(
            AttectGlassButtonSpec(AttectR.string.virtual_key_desktop, actionId = GameAttectActivity.ACTION_SHOW_DESKTOP, weight = 1.0f),
            AttectGlassButtonSpec(AttectR.string.virtual_key_task_view, actionId = GameAttectActivity.ACTION_TASK_VIEW, weight = 1.0f),
            AttectGlassButtonSpec(
                labelRes = AttectR.string.quick_audio_output,
                labelOverride = audioLabel,
                actionId = GameAttectActivity.ACTION_AUDIO_OUTPUT,
                weight = 1.25f,
                tone = AttectChipTone.PRIMARY
            ),
            AttectGlassButtonSpec(
                labelRes = AttectR.string.quick_smart_keyboard,
                actionId = GameAttectActivity.ACTION_TOGGLE_SMART_KEYBOARD,
                weight = 1.15f,
                tone = if (quickState.smartKeyboardEnabled) AttectChipTone.PRIMARY else AttectChipTone.STANDARD
            ),
            AttectGlassButtonSpec(
                labelRes = AttectR.string.quick_keyboard_layout,
                labelOverride = layoutLabel,
                actionId = GameAttectActivity.ACTION_KEYBOARD_LAYOUT,
                weight = 1.25f,
                tone = AttectChipTone.PRIMARY
            ),
            AttectGlassButtonSpec(
                labelRes = AttectR.string.toggle_soft_keyboard,
                actionId = GameAttectActivity.ACTION_TOGGLE_KEYBOARD,
                weight = 1.25f,
                tone = AttectChipTone.PRIMARY
            )
        )
    }
    val row4 = remember(quickState.upscalerValue, quickState.upscalerShortLabel, quickState.debandingEnabled, quickState.fakeHdrEnabled, upscalerLabelBase) {
        val upscalerLabel = if (quickState.upscalerShortLabel.isNotEmpty()) {
            "$upscalerLabelBase: ${quickState.upscalerShortLabel}"
        } else {
            upscalerLabelBase
        }
        val videoFxActive = quickState.upscalerValue != "none" ||
            quickState.debandingEnabled || quickState.fakeHdrEnabled
        listOf(
            AttectGlassButtonSpec(AttectR.string.virtual_key_nvidia_overflow, actionId = GameAttectActivity.ACTION_NVIDIA_OVERFLOW, tone = AttectChipTone.NVIDIA),
            AttectGlassButtonSpec(AttectR.string.virtual_key_nvidia_screenshot, actionId = GameAttectActivity.ACTION_NVIDIA_SCREENSHOT),
            AttectGlassButtonSpec(AttectR.string.virtual_key_nvidia_photo_mode, actionId = GameAttectActivity.ACTION_NVIDIA_PHOTO_MODE),
            AttectGlassButtonSpec(AttectR.string.virtual_key_nvidia_game_filter, actionId = GameAttectActivity.ACTION_NVIDIA_GAME_FILTER),
            AttectGlassButtonSpec(
                labelRes = AttectR.string.quick_video_upscaler,
                labelOverride = upscalerLabel,
                actionId = GameAttectActivity.ACTION_VIDEO_UPSCALER,
                weight = 1.25f,
                tone = if (videoFxActive) AttectChipTone.PRIMARY else AttectChipTone.STANDARD
            ),
            AttectGlassButtonSpec(AttectR.string.virtual_key_nvidia_instantly_relay, actionId = GameAttectActivity.ACTION_NVIDIA_INSTANT_REPLAY),
            AttectGlassButtonSpec(AttectR.string.virtual_key_nvidia_record, actionId = GameAttectActivity.ACTION_NVIDIA_RECORD)
        )
    }

    if (isGlasmioSupported()) {
        AttectGlasmioMenuScreenContent(
            bgState = bgState,
            entered = entered,
            visible = visible,
            subPicker = subPicker,
            subPickerFlow = subPickerFlow,
            quickState = quickState,
            row1 = row1,
            row2 = row2,
            row3 = row3,
            row4 = row4,
            onAction = onAction,
            onAudioOutputApplied = onAudioOutputApplied,
            onKeyboardLayoutSelected = onKeyboardLayoutSelected,
            onVideoEffectsApplied = onVideoEffectsApplied,
            onDismiss = onDismiss
        )
        return
    }

    MoonlightLiquidGlassTheme(bgState = bgState) {
        val colorScheme = MaterialTheme.colorScheme
        val panelBackdrop = rememberLayerBackdrop()

        Box(
            contentAlignment = if (subPicker == AttectGlassSubPicker.NONE) Alignment.TopCenter else Alignment.Center,
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {
                        if (subPicker != AttectGlassSubPicker.NONE) {
                            subPickerFlow.value = AttectGlassSubPicker.NONE
                        } else {
                            onDismiss()
                        }
                    }
                )
        ) {
            AnimatedVisibility(
                visible = entered && visible,
                enter = scaleIn(
                    initialScale = 0.90f,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.78f)
                ) + fadeIn(animationSpec = tween(180)),
                exit = scaleOut(
                    targetScale = 0.93f,
                    animationSpec = tween(140)
                ) + fadeOut(animationSpec = tween(140))
            ) {
                val menuFocusRequester = remember { FocusRequester() }
                LaunchedEffect(entered, visible, subPicker) {
                    if (entered && visible) {
                        runCatching { menuFocusRequester.requestFocus() }
                    }
                }
                Box(
                    modifier = Modifier
                        .padding(horizontal = 16.dp, vertical = 14.dp)
                        .fillMaxWidth()
                        .widthIn(
                            max = when (subPicker) {
                                AttectGlassSubPicker.NONE -> 980.dp
                                AttectGlassSubPicker.VIDEO_UPSCALER -> 560.dp
                                else -> 440.dp
                            }
                        )
                        .focusRequester(menuFocusRequester)
                        .focusGroup()
                ) {
                    // Contained strictly inside the Attect panel bounds so the live game stream
                    // outside remains 100% clear/unblurred while the panel & buttons refract glass.
                    Spacer(
                        modifier = Modifier
                            .matchParentSize()
                            .clip(RoundedCornerShape(26.dp))
                            .layerBackdrop(panelBackdrop)
                            .drawWithCache {
                                val w = size.width
                                val h = size.height
                                val bgColor = colorScheme.surface.copy(alpha = 0.48f)
                                val c1 = Offset(w * 0.16f, h * 0.28f)
                                val r1 = (w * 0.38f).coerceAtLeast(1f)
                                val b1 = Brush.radialGradient(
                                    colors = listOf(colorScheme.primary.copy(alpha = 0.34f), Color.Transparent),
                                    center = c1,
                                    radius = r1
                                )
                                val c2 = Offset(w * 0.84f, h * 0.72f)
                                val r2 = (w * 0.36f).coerceAtLeast(1f)
                                val b2 = Brush.radialGradient(
                                    colors = listOf(colorScheme.tertiary.copy(alpha = 0.30f), Color.Transparent),
                                    center = c2,
                                    radius = r2
                                )
                                val lineBrush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color.White.copy(alpha = 0.18f),
                                        colorScheme.primary.copy(alpha = 0.24f),
                                        Color.Transparent
                                    ),
                                    start = Offset(0f, 0f),
                                    end = Offset(w, h)
                                )
                                val lineEnd = Offset(w, h)
                                val lineStroke = h * 0.26f
                                onDrawBehind {
                                    drawRect(bgColor)
                                    drawCircle(brush = b1, radius = r1, center = c1)
                                    drawCircle(brush = b2, radius = r2, center = c2)
                                    drawLine(
                                        brush = lineBrush,
                                        start = Offset.Zero,
                                        end = lineEnd,
                                        strokeWidth = lineStroke
                                    )
                                }
                            }
                    )

                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlassSurface(
                                backdrop = panelBackdrop,
                                shape = RoundedCornerShape(26.dp),
                                level = GlassElevationLevel.SHEET,
                                enableLens = true,
                                enableShadow = true
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {}
                            )
                            .padding(if (subPicker == AttectGlassSubPicker.NONE) 12.dp else 18.dp)
                    ) {
                        when (subPicker) {
                            AttectGlassSubPicker.NONE -> {
                                val handleButtonAction: (Int) -> Unit = { actionId ->
                                    when (actionId) {
                                        GameAttectActivity.ACTION_AUDIO_OUTPUT ->
                                            subPickerFlow.value = AttectGlassSubPicker.AUDIO_OUTPUT
                                        GameAttectActivity.ACTION_KEYBOARD_LAYOUT ->
                                            subPickerFlow.value = AttectGlassSubPicker.KEYBOARD_LAYOUT
                                        GameAttectActivity.ACTION_VIDEO_UPSCALER -> {
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                subPickerFlow.value = AttectGlassSubPicker.VIDEO_UPSCALER
                                            } else {
                                                onAction(actionId)
                                            }
                                        }
                                        else -> onAction(actionId)
                                    }
                                }
                                AttectGlassRow(row1, panelBackdrop, handleButtonAction)
                                AttectGlassRow(row2, panelBackdrop, handleButtonAction)
                                AttectGlassRow(row3, panelBackdrop, handleButtonAction)
                                AttectGlassRow(row4, panelBackdrop, handleButtonAction)
                            }
                            AttectGlassSubPicker.AUDIO_OUTPUT -> {
                                AttectGlassAudioPicker(
                                    initialClient = quickState.clientAudioEnabled,
                                    initialHost = quickState.hostAudioEnabled,
                                    backdrop = panelBackdrop,
                                    onCancel = { subPickerFlow.value = AttectGlassSubPicker.NONE },
                                    onConfirm = onAudioOutputApplied
                                )
                            }
                            AttectGlassSubPicker.KEYBOARD_LAYOUT -> {
                                AttectGlassKeyboardLayoutPicker(
                                    selectedValue = quickState.keyboardLayoutValue,
                                    backdrop = panelBackdrop,
                                    onCancel = { subPickerFlow.value = AttectGlassSubPicker.NONE },
                                    onSelect = onKeyboardLayoutSelected
                                )
                            }
                            AttectGlassSubPicker.VIDEO_UPSCALER -> {
                                AttectGlassVideoUpscalerPicker(
                                    initialUpscaler = quickState.upscalerValue,
                                    initialSharpness = quickState.sharpnessPercent,
                                    initialDebanding = quickState.debandingEnabled,
                                    initialFakeHdr = quickState.fakeHdrEnabled,
                                    backdrop = panelBackdrop,
                                    onLiveChange = onVideoEffectsApplied
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun AttectGlassAudioPicker(
    initialClient: Boolean,
    initialHost: Boolean,
    backdrop: Backdrop,
    onCancel: () -> Unit,
    onConfirm: (clientEnabled: Boolean, hostEnabled: Boolean) -> Unit
) {
    var clientChecked by remember(initialClient) { mutableStateOf(initialClient) }
    var hostChecked by remember(initialHost) { mutableStateOf(initialHost) }

    Text(
        text = stringResource(R.string.title_audio_output),
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface
    )
    Text(
        text = stringResource(R.string.summary_audio_output),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    Spacer(modifier = Modifier.height(4.dp))

    val options = listOf(
        Triple(stringResource(R.string.audio_output_client), clientChecked) { clientChecked = !clientChecked },
        Triple(stringResource(R.string.audio_output_host), hostChecked) { hostChecked = !hostChecked }
    )
    options.forEach { (label, checked, onToggle) ->
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.24f)
                )
                .border(
                    width = 1.dp,
                    color = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                    else Color.White.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(16.dp)
                )
                .clickable(onClick = onToggle)
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(
                        if (checked) MaterialTheme.colorScheme.primary
                        else Color.Transparent
                    )
                    .border(
                        width = 1.5.dp,
                        color = if (checked) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = RoundedCornerShape(6.dp)
                    )
            ) {
                if (checked) {
                    Text(
                        text = "✓",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }

    Spacer(modifier = Modifier.height(6.dp))

    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        GlassActionButton(
            text = stringResource(android.R.string.cancel),
            onClick = onCancel,
            backdrop = backdrop,
            nestedInGlass = true,
            modifier = Modifier.weight(1f)
        )
        GlassActionButton(
            text = stringResource(android.R.string.ok),
            onClick = { onConfirm(clientChecked, hostChecked) },
            primary = true,
            backdrop = backdrop,
            nestedInGlass = true,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun ColumnScope.AttectGlassKeyboardLayoutPicker(
    selectedValue: String,
    backdrop: Backdrop,
    onCancel: () -> Unit,
    onSelect: (layoutValue: String) -> Unit
) {
    val context = LocalContext.current
    val names = remember(context) { context.resources.getStringArray(R.array.host_keyboard_layout_names) }
    val values = remember(context) { context.resources.getStringArray(R.array.host_keyboard_layout_values) }

    Text(
        text = stringResource(R.string.title_list_host_keyboard_layout),
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
    ) {
        values.forEachIndexed { index, value ->
            val name = names.getOrNull(index) ?: value
            val selected = value == selectedValue
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(
                        if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.44f)
                        else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
                    )
                    .border(
                        width = 1.dp,
                        color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                        else Color.White.copy(alpha = 0.14f),
                        shape = RoundedCornerShape(14.dp)
                    )
                    .clickable { onSelect(value) }
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(18.dp)
                        .clip(CircleShape)
                        .border(
                            width = 1.5.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            shape = CircleShape
                        )
                ) {
                    if (selected) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = name,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    ),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(4.dp))

    GlassActionButton(
        text = stringResource(android.R.string.cancel),
        onClick = onCancel,
        backdrop = backdrop,
        nestedInGlass = true,
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun ColumnScope.AttectGlassVideoUpscalerPicker(
    initialUpscaler: String,
    initialSharpness: Int,
    initialDebanding: Boolean,
    initialFakeHdr: Boolean,
    backdrop: Backdrop,
    onLiveChange: (upscaler: String, sharpness: Int, debanding: Boolean, fakeHdr: Boolean) -> Unit
) {
    val context = LocalContext.current
    val names = remember(context) { context.resources.getStringArray(R.array.video_upscaler_names) }
    val values = remember(context) { context.resources.getStringArray(R.array.video_upscaler_values) }

    var selectedUpscaler by remember(initialUpscaler) { mutableStateOf(initialUpscaler) }
    var sharpness by remember(initialSharpness) { mutableStateOf(initialSharpness.coerceIn(0, 100)) }
    var debanding by remember(initialDebanding) { mutableStateOf(initialDebanding) }
    var fakeHdr by remember(initialFakeHdr) { mutableStateOf(initialFakeHdr) }

    fun emitLive(
        up: String = selectedUpscaler,
        sharp: Int = sharpness,
        deband: Boolean = debanding,
        hdr: Boolean = fakeHdr
    ) {
        selectedUpscaler = up
        sharpness = sharp
        debanding = deband
        fakeHdr = hdr
        onLiveChange(up, sharp, deband, hdr)
    }

    Text(
        text = stringResource(R.string.title_video_upscaler),
        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
    ) {
        // 2-column grid of upscaler modes so all 6 fit cleanly on landscape phone screens
        val pairs = remember(values, names) {
            values.indices.chunked(2)
        }
        pairs.forEach { rowIndices ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                rowIndices.forEach { index ->
                    val value = values[index]
                    val name = names.getOrNull(index) ?: value
                    val selected = value == selectedUpscaler
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.48f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
                            )
                            .border(
                                width = 1.dp,
                                color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                else Color.White.copy(alpha = 0.14f),
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { emitLive(up = value) }
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                    ) {
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .size(16.dp)
                                .clip(CircleShape)
                                .border(
                                    width = 1.5.dp,
                                    color = if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                                    shape = CircleShape
                                )
                        ) {
                            if (selected) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primary)
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = name,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                if (rowIndices.size == 1) {
                    Spacer(modifier = Modifier.weight(1f))
                }
            }
        }

        // Compact sharpness bar with immediate live update (disabled when upscaler is Off)
        val sharpnessEnabled = selectedUpscaler != "none"
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (sharpnessEnabled) 1f else 0.42f)
        ) {
            Text(
                text = stringResource(R.string.title_video_sharpness),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1
            )
            LiquidGlassSlider(
                value = sharpness,
                minValue = 0,
                maxValue = 100,
                step = 5,
                onValueChange = { stepped ->
                    if (sharpnessEnabled && stepped != sharpness) {
                        emitLive(sharp = stepped)
                    }
                },
                backdrop = backdrop,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "$sharpness%",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.primary
            )
        }

        // Side-by-side Debanding & Fake-HDR toggles with immediate live update
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            val toggles = listOf(
                Triple(stringResource(R.string.title_video_debanding), debanding) {
                    emitLive(deband = !debanding)
                },
                Triple(stringResource(R.string.title_video_fake_hdr), fakeHdr) {
                    emitLive(hdr = !fakeHdr)
                }
            )
            toggles.forEach { (label, checked, onToggle) ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(
                            if (checked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
                        )
                        .border(
                            width = 1.dp,
                            color = if (checked) MaterialTheme.colorScheme.primary.copy(alpha = 0.60f)
                            else Color.White.copy(alpha = 0.14f),
                            shape = RoundedCornerShape(14.dp)
                        )
                        .clickable(onClick = onToggle)
                        .padding(horizontal = 10.dp, vertical = 9.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (checked) MaterialTheme.colorScheme.primary else Color.Transparent)
                            .border(
                                width = 1.5.dp,
                                color = if (checked) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                shape = RoundedCornerShape(5.dp)
                            )
                    ) {
                        if (checked) {
                            Text(
                                text = "✓",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall.copy(
                            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AttectGlassRow(
    specs: List<AttectGlassButtonSpec>,
    backdrop: Backdrop,
    onAction: (Int) -> Unit
) {
    val tokens = LocalGlassTokens.current
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        specs.forEach { spec ->
            val interactionSource = remember { MutableInteractionSource() }
            val isPressed by interactionSource.collectIsPressedAsState()
            val isFocused by interactionSource.collectIsFocusedAsState()
            val scale by animateFloatAsState(
                targetValue = if (isPressed) 0.93f else if (isFocused) 1.03f else 1f,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioMediumBouncy),
                label = "attectChipScale"
            )

            val chipTint = when (spec.tone) {
                AttectChipTone.PRIMARY -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.44f)
                AttectChipTone.DESTRUCTIVE -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.48f)
                AttectChipTone.NVIDIA -> Color(0xFF1A4B2E).copy(alpha = 0.44f)
                AttectChipTone.STANDARD -> tokens.cardTint.copy(alpha = (tokens.cardTint.alpha * 0.85f).coerceIn(0.14f, 0.36f))
            }
            val textColor = when (spec.tone) {
                AttectChipTone.PRIMARY -> MaterialTheme.colorScheme.onPrimaryContainer
                AttectChipTone.DESTRUCTIVE -> MaterialTheme.colorScheme.error
                AttectChipTone.NVIDIA -> Color(0xFF7BE89C)
                AttectChipTone.STANDARD -> MaterialTheme.colorScheme.onSurface
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .weight(spec.weight)
                    .height(44.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .nestedGlassSurface(
                        shape = RoundedCornerShape(16.dp),
                        fillColor = chipTint,
                        isFocused = isFocused
                    )
                    .focusable(interactionSource = interactionSource)
                    .combinedClickable(
                        interactionSource = interactionSource,
                        indication = null,
                        onClick = { onAction(spec.actionId) },
                        onLongClick = spec.longPressActionId?.let { longId -> { onAction(longId) } }
                    )
                    .padding(horizontal = 6.dp)
            ) {
                Text(
                    text = spec.labelOverride ?: stringResource(id = spec.labelRes),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 11.sp,
                        fontWeight = if (spec.tone != AttectChipTone.STANDARD) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
@Composable
private fun AttectGlasmioMenuScreenContent(
    bgState: UiBackgroundState,
    entered: Boolean,
    visible: Boolean,
    subPicker: AttectGlassSubPicker,
    subPickerFlow: MutableStateFlow<AttectGlassSubPicker>,
    quickState: GameAttectActivity.QuickSettingsState,
    row1: List<AttectGlassButtonSpec>,
    row2: List<AttectGlassButtonSpec>,
    row3: List<AttectGlassButtonSpec>,
    row4: List<AttectGlassButtonSpec>,
    onAction: (Int) -> Unit,
    onAudioOutputApplied: (clientEnabled: Boolean, hostEnabled: Boolean) -> Unit,
    onKeyboardLayoutSelected: (layoutValue: String) -> Unit,
    onVideoEffectsApplied: (upscaler: String, sharpness: Int, debanding: Boolean, fakeHdr: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    MoonlightLiquidGlassTheme(bgState = bgState) {
        val colorScheme = MaterialTheme.colorScheme
        ZenithGlasmioTheme(
            bgState = bgState,
            groupedListAlphaOverride = SheetGroupedListBackgroundAlpha
        ) {
            val panelBackdrop = rememberGlasmioLayerBackdrop()
            val sharedBackdrop = rememberSharedGlassBackdrop(panelBackdrop, panelBackdrop)
            val panelShape = remember { ContinuousRoundedRectangle(30.dp) }

            GlasmioBackdropProvider(backdrop = sharedBackdrop) {
                Box(
                    contentAlignment = if (subPicker == AttectGlassSubPicker.NONE) Alignment.TopCenter else Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {
                                if (subPicker != AttectGlassSubPicker.NONE) {
                                    subPickerFlow.value = AttectGlassSubPicker.NONE
                                } else {
                                    onDismiss()
                                }
                            }
                        )
                ) {
                    AnimatedVisibility(
                        visible = entered && visible,
                        enter = scaleIn(
                            initialScale = 0.90f,
                            animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.78f)
                        ) + fadeIn(animationSpec = tween(180)),
                        exit = scaleOut(
                            targetScale = 0.93f,
                            animationSpec = tween(140)
                        ) + fadeOut(animationSpec = tween(140))
                    ) {
                        val menuFocusRequester = remember { FocusRequester() }
                        LaunchedEffect(entered, visible, subPicker) {
                            if (entered && visible) {
                                runCatching { menuFocusRequester.requestFocus() }
                            }
                        }

                        Box(
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .fillMaxWidth()
                                .widthIn(
                                    max = when (subPicker) {
                                        AttectGlassSubPicker.NONE -> 980.dp
                                        AttectGlassSubPicker.VIDEO_UPSCALER -> 580.dp
                                        else -> 440.dp
                                    }
                                )
                                .focusRequester(menuFocusRequester)
                                .focusGroup()
                        ) {
                            // Contained strictly inside the Attect panel bounds so the live game stream
                            // outside stays 100% sharp and unblurred while Glasmio glass refracts cleanly.
                            Spacer(
                                modifier = Modifier
                                    .matchParentSize()
                                    .clip(panelShape)
                                    .glasmioLayerBackdrop(panelBackdrop, reuseContent = true)
                                    .trackBackdropPosition(panelBackdrop)
                                    .drawWithCache {
                                        val w = size.width
                                        val h = size.height
                                        val bgColor = colorScheme.surface.copy(alpha = 0.44f)
                                        val c1 = Offset(w * 0.16f, h * 0.28f)
                                        val r1 = (w * 0.38f).coerceAtLeast(1f)
                                        val b1 = Brush.radialGradient(
                                            colors = listOf(colorScheme.primary.copy(alpha = 0.34f), Color.Transparent),
                                            center = c1,
                                            radius = r1
                                        )
                                        val c2 = Offset(w * 0.84f, h * 0.72f)
                                        val r2 = (w * 0.36f).coerceAtLeast(1f)
                                        val b2 = Brush.radialGradient(
                                            colors = listOf(colorScheme.tertiary.copy(alpha = 0.30f), Color.Transparent),
                                            center = c2,
                                            radius = r2
                                        )
                                        val lineBrush = Brush.linearGradient(
                                            colors = listOf(
                                                Color.Transparent,
                                                Color.White.copy(alpha = 0.18f),
                                                colorScheme.primary.copy(alpha = 0.24f),
                                                Color.Transparent
                                            ),
                                            start = Offset(0f, 0f),
                                            end = Offset(w, h)
                                        )
                                        val lineEnd = Offset(w, h)
                                        val lineStroke = h * 0.26f
                                        onDrawBehind {
                                            drawRect(bgColor)
                                            drawCircle(brush = b1, radius = r1, center = c1)
                                            drawCircle(brush = b2, radius = r2, center = c2)
                                            drawLine(
                                                brush = lineBrush,
                                                start = Offset.Zero,
                                                end = lineEnd,
                                                strokeWidth = lineStroke
                                            )
                                        }
                                    }
                            )

                            GlassSurface(
                                backdrop = sharedBackdrop,
                                shape = panelShape,
                                material = NavigationGlassMaterial.RegularMedium,
                                contentAlignment = Alignment.TopStart,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = {}
                                    )
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(if (subPicker == AttectGlassSubPicker.NONE) 12.dp else 18.dp)
                                ) {
                                    when (subPicker) {
                                        AttectGlassSubPicker.NONE -> {
                                            val handleButtonAction: (Int) -> Unit = { actionId ->
                                                when (actionId) {
                                                    GameAttectActivity.ACTION_AUDIO_OUTPUT ->
                                                        subPickerFlow.value = AttectGlassSubPicker.AUDIO_OUTPUT
                                                    GameAttectActivity.ACTION_KEYBOARD_LAYOUT ->
                                                        subPickerFlow.value = AttectGlassSubPicker.KEYBOARD_LAYOUT
                                                    GameAttectActivity.ACTION_VIDEO_UPSCALER -> {
                                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                                            subPickerFlow.value = AttectGlassSubPicker.VIDEO_UPSCALER
                                                        } else {
                                                            onAction(actionId)
                                                        }
                                                    }
                                                    else -> onAction(actionId)
                                                }
                                            }
                                            AttectGlasmioRow(row1, sharedBackdrop, handleButtonAction)
                                            AttectGlasmioRow(row2, sharedBackdrop, handleButtonAction)
                                            AttectGlasmioRow(row3, sharedBackdrop, handleButtonAction)
                                            AttectGlasmioRow(row4, sharedBackdrop, handleButtonAction)
                                        }
                                        AttectGlassSubPicker.AUDIO_OUTPUT -> {
                                            AttectGlasmioAudioPicker(
                                                initialClient = quickState.clientAudioEnabled,
                                                initialHost = quickState.hostAudioEnabled,
                                                backdrop = sharedBackdrop,
                                                onCancel = { subPickerFlow.value = AttectGlassSubPicker.NONE },
                                                onConfirm = onAudioOutputApplied
                                            )
                                        }
                                        AttectGlassSubPicker.KEYBOARD_LAYOUT -> {
                                            AttectGlasmioKeyboardLayoutPicker(
                                                selectedValue = quickState.keyboardLayoutValue,
                                                backdrop = sharedBackdrop,
                                                onCancel = { subPickerFlow.value = AttectGlassSubPicker.NONE },
                                                onSelect = onKeyboardLayoutSelected
                                            )
                                        }
                                        AttectGlassSubPicker.VIDEO_UPSCALER -> {
                                            AttectGlasmioVideoUpscalerPicker(
                                                initialUpscaler = quickState.upscalerValue,
                                                initialSharpness = quickState.sharpnessPercent,
                                                initialDebanding = quickState.debandingEnabled,
                                                initialFakeHdr = quickState.fakeHdrEnabled,
                                                backdrop = sharedBackdrop,
                                                onLiveChange = onVideoEffectsApplied
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
@Composable
private fun AttectGlasmioRow(
    specs: List<AttectGlassButtonSpec>,
    backdrop: GlasmioBackdrop,
    onAction: (Int) -> Unit
) {
    val glassColors = LocalGlassColors.current
    val primaryColor = MaterialTheme.colorScheme.primary

    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        specs.forEach { spec ->
            val focusInteraction = remember { MutableInteractionSource() }
            val isFocused by focusInteraction.collectIsFocusedAsState()
            val emphasis = when (spec.tone) {
                AttectChipTone.STANDARD -> GlassEmphasis.Regular
                AttectChipTone.PRIMARY,
                AttectChipTone.DESTRUCTIVE,
                AttectChipTone.NVIDIA -> GlassEmphasis.Prominent
            }
            val surfaceColor = when (spec.tone) {
                AttectChipTone.STANDARD -> null
                AttectChipTone.PRIMARY -> primaryColor.copy(alpha = 0.78f)
                AttectChipTone.DESTRUCTIVE -> glassColors.destructive.copy(alpha = 0.84f)
                AttectChipTone.NVIDIA -> Color(0xFF1F6B3B).copy(alpha = 0.86f)
            }

            GlassSurface(
                backdrop = backdrop,
                shape = Capsule(),
                emphasis = emphasis,
                navigationSurfaceColor = surfaceColor,
                onClick = { onAction(spec.actionId) },
                onLongClick = spec.longPressActionId?.let { longId -> { onAction(longId) } },
                modifier = Modifier
                    .weight(spec.weight)
                    .height(44.dp)
                    .then(
                        if (isFocused) Modifier.border(2.dp, primaryColor, Capsule())
                        else Modifier
                    )
                    .focusable(interactionSource = focusInteraction)
            ) {
                Text(
                    text = spec.labelOverride ?: stringResource(id = spec.labelRes),
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 11.sp,
                        fontWeight = if (spec.tone != AttectChipTone.STANDARD) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = LocalContentColor.current,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
            }
        }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
@Composable
private fun AttectGlasmioAudioPicker(
    initialClient: Boolean,
    initialHost: Boolean,
    backdrop: GlasmioBackdrop,
    onCancel: () -> Unit,
    onConfirm: (clientEnabled: Boolean, hostEnabled: Boolean) -> Unit
) {
    val glassColors = LocalGlassColors.current
    var clientChecked by remember(initialClient) { mutableStateOf(initialClient) }
    var hostChecked by remember(initialHost) { mutableStateOf(initialHost) }

    Text(
        text = stringResource(R.string.title_audio_output),
        style = IosTypography.headline.copy(fontWeight = FontWeight.Bold),
        color = glassColors.content
    )
    Text(
        text = stringResource(R.string.summary_audio_output),
        style = IosTypography.subheadline,
        color = glassColors.secondaryContent
    )

    Spacer(modifier = Modifier.height(4.dp))

    GlasmioGroupedList(modifier = Modifier.fillMaxWidth()) {
        GlasmioListRow(
            title = stringResource(R.string.audio_output_client),
            showTopSeparator = false,
            showDisclosure = false,
            onClick = { clientChecked = !clientChecked },
            trailing = {
                GlasmioSwitch(
                    checked = clientChecked,
                    onCheckedChange = { clientChecked = it },
                    backdrop = backdrop
                )
            }
        )
        GlasmioListRow(
            title = stringResource(R.string.audio_output_host),
            showTopSeparator = true,
            showDisclosure = false,
            onClick = { hostChecked = !hostChecked },
            trailing = {
                GlasmioSwitch(
                    checked = hostChecked,
                    onCheckedChange = { hostChecked = it },
                    backdrop = backdrop
                )
            }
        )
    }

    Spacer(modifier = Modifier.height(6.dp))

    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        GlasmioButton(
            onClick = onCancel,
            backdrop = backdrop,
            emphasis = GlassEmphasis.Regular,
            size = GlasmioButtonSize.Medium,
            modifier = Modifier.weight(1f)
        ) {
            Text(text = stringResource(android.R.string.cancel), maxLines = 1)
        }
        GlasmioButton(
            onClick = { onConfirm(clientChecked, hostChecked) },
            backdrop = backdrop,
            emphasis = GlassEmphasis.Prominent,
            size = GlasmioButtonSize.Medium,
            modifier = Modifier.weight(1f)
        ) {
            Text(text = stringResource(android.R.string.ok), maxLines = 1)
        }
    }
}

@RequiresApi(Build.VERSION_CODES.S)
@Composable
private fun ColumnScope.AttectGlasmioKeyboardLayoutPicker(
    selectedValue: String,
    backdrop: GlasmioBackdrop,
    onCancel: () -> Unit,
    onSelect: (layoutValue: String) -> Unit
) {
    val context = LocalContext.current
    val glassColors = LocalGlassColors.current
    val names = remember(context) { context.resources.getStringArray(R.array.host_keyboard_layout_names) }
    val values = remember(context) { context.resources.getStringArray(R.array.host_keyboard_layout_values) }

    Text(
        text = stringResource(R.string.title_list_host_keyboard_layout),
        style = IosTypography.headline.copy(fontWeight = FontWeight.Bold),
        color = glassColors.content
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
    ) {
        GlasmioGroupedList(modifier = Modifier.fillMaxWidth()) {
            values.forEachIndexed { index, value ->
                val name = names.getOrNull(index) ?: value
                val selected = value == selectedValue
                GlasmioListRow(
                    title = name,
                    showTopSeparator = index > 0,
                    showDisclosure = false,
                    onClick = { onSelect(value) },
                    trailing = {
                        if (selected) {
                            SfIcon(
                                systemName = "checkmark",
                                contentDescription = null,
                                size = 18.dp,
                                tint = glassColors.accent
                            )
                        }
                    }
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(6.dp))

    GlasmioButton(
        onClick = onCancel,
        backdrop = backdrop,
        emphasis = GlassEmphasis.Regular,
        size = GlasmioButtonSize.Medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(text = stringResource(android.R.string.cancel), maxLines = 1)
    }
}

@RequiresApi(Build.VERSION_CODES.S)
@Composable
private fun ColumnScope.AttectGlasmioVideoUpscalerPicker(
    initialUpscaler: String,
    initialSharpness: Int,
    initialDebanding: Boolean,
    initialFakeHdr: Boolean,
    backdrop: GlasmioBackdrop,
    onLiveChange: (upscaler: String, sharpness: Int, debanding: Boolean, fakeHdr: Boolean) -> Unit
) {
    val context = LocalContext.current
    val glassColors = LocalGlassColors.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val names = remember(context) { context.resources.getStringArray(R.array.video_upscaler_names) }
    val values = remember(context) { context.resources.getStringArray(R.array.video_upscaler_values) }

    var selectedUpscaler by remember(initialUpscaler) { mutableStateOf(initialUpscaler) }
    var sharpness by remember(initialSharpness) { mutableStateOf(initialSharpness.coerceIn(0, 100)) }
    var debanding by remember(initialDebanding) { mutableStateOf(initialDebanding) }
    var fakeHdr by remember(initialFakeHdr) { mutableStateOf(initialFakeHdr) }

    fun emitLive(
        up: String = selectedUpscaler,
        sharp: Int = sharpness,
        deband: Boolean = debanding,
        hdr: Boolean = fakeHdr
    ) {
        selectedUpscaler = up
        sharpness = sharp
        debanding = deband
        fakeHdr = hdr
        onLiveChange(up, sharp, deband, hdr)
    }

    Text(
        text = stringResource(R.string.title_video_upscaler),
        style = IosTypography.headline.copy(fontWeight = FontWeight.Bold),
        color = glassColors.content
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .weight(1f, fill = false)
            .verticalScroll(rememberScrollState())
    ) {
        val pairs = remember(values, names) { values.indices.chunked(2) }
        val chipShape = remember { ContinuousRoundedRectangle(16.dp) }
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            pairs.forEach { rowIndices ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    rowIndices.forEach { index ->
                        val value = values[index]
                        val name = names.getOrNull(index) ?: value
                        val selected = value == selectedUpscaler
                        GlassSurface(
                            backdrop = backdrop,
                            shape = chipShape,
                            emphasis = if (selected) GlassEmphasis.Prominent else GlassEmphasis.Regular,
                            navigationSurfaceColor = if (selected) primaryColor.copy(alpha = 0.78f) else null,
                            onClick = { emitLive(up = value) },
                            contentAlignment = Alignment.CenterStart,
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp)
                            ) {
                                if (selected) {
                                    SfIcon(
                                        systemName = "checkmark",
                                        contentDescription = null,
                                        size = 15.dp,
                                        tint = LocalContentColor.current
                                    )
                                }
                                Text(
                                    text = name,
                                    style = MaterialTheme.typography.bodySmall.copy(
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    ),
                                    color = LocalContentColor.current,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    if (rowIndices.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        // Native GlasmioSlider for live sharpness adjustment
        val sharpnessEnabled = selectedUpscaler != "none"
        GlasmioGroupedList(modifier = Modifier.fillMaxWidth()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (sharpnessEnabled) 1f else 0.45f)
                    .padding(horizontal = 16.dp, vertical = 6.dp)
            ) {
                Text(
                    text = stringResource(R.string.title_video_sharpness),
                    style = IosTypography.subheadline,
                    color = glassColors.content,
                    maxLines = 1
                )
                GlasmioSlider(
                    value = sharpness.toFloat(),
                    onValueChange = { raw ->
                        val stepped = ((raw / 5f).roundToInt() * 5).coerceIn(0, 100)
                        if (sharpnessEnabled && stepped != sharpness) {
                            emitLive(sharp = stepped)
                        }
                    },
                    valueRange = 0f..100f,
                    enabled = sharpnessEnabled,
                    backdrop = backdrop,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$sharpness%",
                    style = IosTypography.subheadline.copy(fontWeight = FontWeight.Bold),
                    color = glassColors.accent
                )
            }
        }

        // Side-by-side Debanding & Fake-HDR toggles using GlasmioGroupedList + GlasmioSwitch
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            GlasmioGroupedList(modifier = Modifier.weight(1f)) {
                GlasmioListRow(
                    title = stringResource(R.string.title_video_debanding),
                    showTopSeparator = false,
                    showDisclosure = false,
                    onClick = { emitLive(deband = !debanding) },
                    trailing = {
                        GlasmioSwitch(
                            checked = debanding,
                            onCheckedChange = { emitLive(deband = it) },
                            backdrop = backdrop
                        )
                    }
                )
            }
            GlasmioGroupedList(modifier = Modifier.weight(1f)) {
                GlasmioListRow(
                    title = stringResource(R.string.title_video_fake_hdr),
                    showTopSeparator = false,
                    showDisclosure = false,
                    onClick = { emitLive(hdr = !fakeHdr) },
                    trailing = {
                        GlasmioSwitch(
                            checked = fakeHdr,
                            onCheckedChange = { emitLive(hdr = it) },
                            backdrop = backdrop
                        )
                    }
                )
            }
        }
    }
}
