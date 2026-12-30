package com.limelight.ui.glass

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.preference.CheckBoxPreference
import android.preference.ListPreference
import android.preference.Preference
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberCombinedBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.limelight.R
import com.limelight.preferences.ConfirmDeleteOscPreference
import com.limelight.preferences.LanguagePreference
import com.limelight.preferences.M3AudioOutputPreference
import com.limelight.preferences.PreferenceConfiguration
import com.limelight.preferences.SeekBarPreference
import com.limelight.preferences.StreamSettings
import com.limelight.ui.background.UiBackgroundManager
import com.limelight.ui.background.UiBackgroundState
import com.limelight.binding.video.CodecDiagnosticsHelper
import io.github.neoruaa.glasmio.core.LocalGlassColors
import io.github.neoruaa.glasmio.glass.GlasmioBackdropProvider
import io.github.neoruaa.glasmio.glass.render.backdrops.LayerBackdrop as GlasmioLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.layerBackdrop as glasmioLayerBackdrop
import io.github.neoruaa.glasmio.glass.render.backdrops.rememberLayerBackdrop as rememberGlasmioLayerBackdrop
import io.github.neoruaa.glasmio.glass.trackBackdropPosition
import io.github.neoruaa.glasmio.ui.GlasmioGroupedList
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBar
import io.github.neoruaa.glasmio.ui.GlasmioNavigationBarStyle
import io.github.neoruaa.glasmio.ui.glasmioGroupedListRowBackground
import io.github.neoruaa.glasmio.ui.glasmioGroupedListSeparator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class StreamSettingsGlassUiState(
    val categories: List<StreamSettings.CategoryTab> = emptyList(),
    val initialCategoryKey: String = "category_basic_settings",
    val revision: Int = 0,
    val codecDiagnosticsRequestToken: Int = 0
)

class StreamSettingsGlassController {
    private val _uiState = MutableStateFlow(StreamSettingsGlassUiState())
    val uiState: StateFlow<StreamSettingsGlassUiState> = _uiState.asStateFlow()

    fun setCategories(categories: List<StreamSettings.CategoryTab>?, currentKey: String?) {
        _uiState.value = _uiState.value.copy(
            categories = categories.orEmpty().filterNotNull(),
            initialCategoryKey = currentKey ?: "category_basic_settings",
            revision = _uiState.value.revision + 1
        )
    }

    fun bumpRevision() {
        _uiState.value = _uiState.value.copy(revision = _uiState.value.revision + 1)
    }

    fun openCodecDiagnostics() {
        _uiState.value = _uiState.value.copy(
            codecDiagnosticsRequestToken = _uiState.value.codecDiagnosticsRequestToken + 1
        )
    }
}

interface StreamSettingsGlassCallbacks {
    fun onBackClicked()
    fun onCategorySelected(categoryKey: String)
    fun onPickCustomBackgroundImage()
    fun onClearCustomBackgroundImage()
    fun onPreferenceMutated(key: String?)
}

object StreamSettingsGlassHost {
    @JvmStatic
    fun createView(
        context: Context,
        controller: StreamSettingsGlassController,
        callbacks: StreamSettingsGlassCallbacks
    ): ComposeView {
        return ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                StreamSettingsGlassScreen(controller = controller, callbacks = callbacks)
            }
        }
    }
}

private enum class SettingsRowKind {
    SWITCH,
    VALUE,
    ACTION,
    GLASS_STYLE_WITH_PREVIEW,
    BACKGROUND_PICKER
}

@Immutable
private data class SettingsRowSnapshot(
    val stableId: String,
    val key: String?,
    val title: String,
    val summary: String?,
    val valueBadge: String?,
    val enabled: Boolean,
    val isSwitch: Boolean,
    val isChecked: Boolean,
    val kind: SettingsRowKind,
    val indexInScreen: Int
)

private fun buildSettingsRowSnapshots(screen: android.preference.PreferenceScreen?): List<SettingsRowSnapshot> {
    if (screen == null) return emptyList()
    val count = screen.preferenceCount
    val result = ArrayList<SettingsRowSnapshot>(count)
    for (idx in 0 until count) {
        val pref = screen.getPreference(idx) ?: continue
        val key = pref.key
        val isSwitch = pref is CheckBoxPreference
        val valueBadge = when (pref) {
            is ListPreference -> pref.entry?.toString()
            is M3AudioOutputPreference -> pref.displayBadgeText
            is SeekBarPreference -> pref.formatDisplayValue(pref.progress)
            else -> null
        }
        val kind = when {
            key == PreferenceConfiguration.LIQUID_GLASS_STYLE_PREF_STRING -> SettingsRowKind.GLASS_STYLE_WITH_PREVIEW
            key == PreferenceConfiguration.UI_BACKGROUND_PICK_IMAGE_PREF_STRING -> SettingsRowKind.BACKGROUND_PICKER
            isSwitch -> SettingsRowKind.SWITCH
            !valueBadge.isNullOrEmpty() -> SettingsRowKind.VALUE
            else -> SettingsRowKind.ACTION
        }
        result.add(
            SettingsRowSnapshot(
                stableId = "${key ?: pref.title?.toString() ?: "pref"}_$idx",
                key = key,
                title = pref.title?.toString().orEmpty(),
                summary = pref.summary?.toString(),
                valueBadge = valueBadge,
                enabled = pref.isEnabled,
                isSwitch = isSwitch,
                isChecked = (pref as? CheckBoxPreference)?.isChecked ?: false,
                kind = kind,
                indexInScreen = idx
            )
        )
    }
    return result
}

private sealed class SettingsDialogState {
    data class SingleChoice(val pref: ListPreference) : SettingsDialogState()
    data class AudioOutput(val pref: M3AudioOutputPreference) : SettingsDialogState()
    data class SliderDialog(val pref: SeekBarPreference) : SettingsDialogState()
    data class ConfirmOscReset(val pref: ConfirmDeleteOscPreference) : SettingsDialogState()
    object CodecDiagnostics : SettingsDialogState()
}

private fun isGlassOpticalSliderKey(key: String?): Boolean {
    return key == PreferenceConfiguration.GLASS_BLUR_PREF_STRING ||
            key == PreferenceConfiguration.GLASS_REFRACTION_AMOUNT_PREF_STRING ||
            key == PreferenceConfiguration.GLASS_REFRACTION_HEIGHT_PREF_STRING ||
            key == PreferenceConfiguration.GLASS_SURFACE_OPACITY_PREF_STRING ||
            key == PreferenceConfiguration.GLASS_HIGHLIGHT_INTENSITY_PREF_STRING
}

private fun isLivePreviewSliderKey(key: String?): Boolean {
    return isGlassOpticalSliderKey(key) ||
            key == PreferenceConfiguration.UI_BACKGROUND_TINT_OPACITY_PREF_STRING ||
            key == PreferenceConfiguration.UI_BACKGROUND_BLUR_PREF_STRING
}

@Composable
fun StreamSettingsGlassScreen(
    controller: StreamSettingsGlassController,
    callbacks: StreamSettingsGlassCallbacks
) {
    val uiState by controller.uiState.collectAsState()
    val bgState by UiBackgroundManager.state.collectAsState()
    val categories = uiState.categories
    val useFloatingBottomBar = bgState.isFloatingBottomBarNav

    val initialPage = remember(categories, uiState.initialCategoryKey) {
        val idx = categories.indexOfFirst { it.key == uiState.initialCategoryKey }
        if (idx >= 0) idx else 0
    }
    val pagerState = rememberPagerState(
        initialPage = initialPage,
        pageCount = { categories.size.coerceAtLeast(1) }
    )
    val coroutineScope = rememberCoroutineScope()
    var tabScrollJob by remember { mutableStateOf<Job?>(null) }
    var lastAppliedInitialKey by remember(categories) { mutableStateOf<String?>(null) }
    var selectedTabIndex by remember { mutableIntStateOf(initialPage) }
    var isNavigatingTab by remember { mutableStateOf(false) }

    fun animateToTab(targetIndex: Int) {
        val safeTarget = targetIndex.coerceIn(0, (categories.size - 1).coerceAtLeast(0))
        selectedTabIndex = safeTarget
        isNavigatingTab = true
        tabScrollJob?.cancel()
        val job = coroutineScope.launch {
            try {
                pagerState.animateScrollToPage(
                    page = safeTarget,
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = 0.86f)
                )
            } finally {
                if (tabScrollJob === coroutineContext[Job]) {
                    isNavigatingTab = false
                    selectedTabIndex = pagerState.settledPage.coerceIn(0, (categories.size - 1).coerceAtLeast(0))
                }
            }
        }
        tabScrollJob = job
    }

    LaunchedEffect(categories, uiState.initialCategoryKey) {
        if (lastAppliedInitialKey != uiState.initialCategoryKey) {
            lastAppliedInitialKey = uiState.initialCategoryKey
            val target = categories.indexOfFirst { it.key == uiState.initialCategoryKey }
            if (target >= 0) {
                selectedTabIndex = target
                if (target != pagerState.currentPage) {
                    pagerState.scrollToPage(target)
                }
            }
        }
    }

    LaunchedEffect(pagerState.currentPage, categories) {
        if (!isNavigatingTab) {
            selectedTabIndex = pagerState.currentPage.coerceIn(0, (categories.size - 1).coerceAtLeast(0))
        }
        if (pagerState.currentPage in categories.indices) {
            categories[pagerState.currentPage].key?.let { callbacks.onCategorySelected(it) }
        }
    }

    var activeDialog by remember { mutableStateOf<SettingsDialogState?>(null) }

    val fallbackTitle = stringResource(R.string.category_basic_settings)
    val activeTitle by remember(categories, fallbackTitle) {
        derivedStateOf {
            val page = if (isNavigatingTab) selectedTabIndex else pagerState.currentPage
            if (categories.isNotEmpty() && page in categories.indices) {
                categories[page].title?.toString().orEmpty()
            } else {
                fallbackTitle
            }
        }
    }

    val useGlasmio = isGlasmioSupported()
    val tabTitles = remember(categories) {
        categories.map { it.title?.toString().orEmpty() }
    }
    val navTabItems = if (!useGlasmio) {
        categories.map { cat ->
            resolveSettingsNavTabItem(cat.key, cat.title?.toString().orEmpty())
        }
    } else {
        emptyList()
    }

    val topInsets = WindowInsets.statusBars.union(WindowInsets.displayCutout).asPaddingValues()
    val navInsets = WindowInsets.navigationBars.asPaddingValues()
    val horizontalInsets = WindowInsets.displayCutout.union(WindowInsets.navigationBars).asPaddingValues()
    val layoutDirection = LocalLayoutDirection.current
    val safeStart = horizontalInsets.calculateStartPadding(layoutDirection)
    val safeEnd = horizontalInsets.calculateEndPadding(layoutDirection)

    LaunchedEffect(uiState.codecDiagnosticsRequestToken) {
        if (uiState.codecDiagnosticsRequestToken > 0) {
            activeDialog = SettingsDialogState.CodecDiagnostics
        }
    }

    val dialogOverlayContent: @Composable BoxScope.(Backdrop) -> Unit = { combinedBackdrop ->
        // State-retaining animated dialog so both enter AND exit spring transitions always play smoothly!
        GlassAnimatedModalDialog(
            targetState = activeDialog,
            onDismiss = {
                if (activeDialog is SettingsDialogState.SliderDialog) {
                    UiBackgroundManager.clearLivePreview()
                }
                activeDialog = null
            },
            backdrop = combinedBackdrop,
            scrimAlpha = { dlg ->
                if (dlg is SettingsDialogState.SliderDialog && isLivePreviewSliderKey(dlg.pref.key)) {
                    0.16f
                } else {
                    0.42f
                }
            }
        ) { dlg ->
            when (dlg) {
                is SettingsDialogState.SingleChoice -> {
                    GlassSingleChoicePrefBody(
                        pref = dlg.pref,
                        backdrop = combinedBackdrop,
                        onDismiss = { activeDialog = null },
                        onSelected = { newValue ->
                            val listener = dlg.pref.onPreferenceChangeListener
                            val allow = listener?.onPreferenceChange(dlg.pref, newValue) ?: true
                            if (allow) {
                                dlg.pref.value = newValue
                                callbacks.onPreferenceMutated(dlg.pref.key)
                                controller.bumpRevision()
                            }
                            activeDialog = null
                        }
                    )
                }
                is SettingsDialogState.AudioOutput -> {
                    GlassAudioOutputPrefBody(
                        pref = dlg.pref,
                        backdrop = combinedBackdrop,
                        onDismiss = { activeDialog = null },
                        onConfirm = { clientEnabled, hostEnabled ->
                            dlg.pref.applySelection(clientEnabled, hostEnabled)
                            callbacks.onPreferenceMutated(dlg.pref.key)
                            controller.bumpRevision()
                            activeDialog = null
                        }
                    )
                }
                is SettingsDialogState.SliderDialog -> {
                    GlassSeekBarPrefBody(
                        pref = dlg.pref,
                        bgState = bgState,
                        backdrop = combinedBackdrop,
                        onDismiss = {
                            UiBackgroundManager.clearLivePreview()
                            activeDialog = null
                        },
                        onConfirm = { finalVal ->
                            UiBackgroundManager.clearLivePreview()
                            dlg.pref.applyValueFromExternal(finalVal)
                            callbacks.onPreferenceMutated(dlg.pref.key)
                            controller.bumpRevision()
                            activeDialog = null
                        }
                    )
                }
                is SettingsDialogState.ConfirmOscReset -> {
                    Text(
                        text = (dlg.pref.dialogTitle ?: dlg.pref.title)?.toString().orEmpty(),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = dlg.pref.dialogMessage?.toString().orEmpty(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(22.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        GlassActionButton(
                            text = (dlg.pref.negativeButtonText ?: stringResource(R.string.no)).toString(),
                            onClick = { activeDialog = null },
                            backdrop = combinedBackdrop,
                            nestedInGlass = true,
                            modifier = Modifier.weight(1f)
                        )
                        GlassActionButton(
                            text = (dlg.pref.positiveButtonText ?: stringResource(R.string.yes)).toString(),
                            onClick = {
                                dlg.pref.resetOscConfiguration()
                                activeDialog = null
                            },
                            destructive = true,
                            backdrop = combinedBackdrop,
                            nestedInGlass = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                is SettingsDialogState.CodecDiagnostics -> {
                    val ctx = LocalContext.current
                    var reportText by remember { mutableStateOf<String?>(null) }
                    LaunchedEffect(Unit) {
                        reportText = withContext(Dispatchers.IO) {
                            CodecDiagnosticsHelper.buildReport(ctx)
                        }
                    }
                    Text(
                        text = stringResource(R.string.codec_diagnostics_dialog_title),
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 380.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = reportText ?: stringResource(R.string.codec_diagnostics_loading),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(modifier = Modifier.height(18.dp))
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        GlassActionButton(
                            text = stringResource(R.string.codec_diagnostics_copy),
                            onClick = {
                                val readyReport = reportText
                                if (readyReport != null) {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(
                                        ClipData.newPlainText("Moonlight Zenith Codec Diagnostics", readyReport)
                                    )
                                    Toast.makeText(ctx, R.string.codec_diagnostics_copied, Toast.LENGTH_SHORT).show()
                                }
                            },
                            backdrop = combinedBackdrop,
                            nestedInGlass = true,
                            modifier = Modifier.weight(1f)
                        )
                        GlassActionButton(
                            text = stringResource(R.string.codec_diagnostics_close),
                            onClick = { activeDialog = null },
                            primary = true,
                            backdrop = combinedBackdrop,
                            nestedInGlass = true,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }
    }

    val bodyContent: @Composable BoxScope.(Backdrop) -> Unit = { backgroundBackdrop ->
        if (categories.isNotEmpty()) {
            val topPad = topInsets.calculateTopPadding() + if (useFloatingBottomBar) 82.dp else 132.dp
            val bottomPad = navInsets.calculateBottomPadding() + if (useFloatingBottomBar) {
                if (useGlasmio) 96.dp else 114.dp
            } else {
                28.dp
            }

            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = if (useGlasmio) 2 else 1,
                modifier = Modifier.fillMaxSize()
            ) { pageIndex ->
                val cat = categories[pageIndex]
                val rows = remember(cat, uiState.revision) {
                    buildSettingsRowSnapshots(cat.screen)
                }

                LazyColumn(
                    contentPadding = PaddingValues(
                        start = safeStart + 16.dp,
                        end = safeEnd + 16.dp,
                        top = topPad,
                        bottom = bottomPad
                    ),
                    verticalArrangement = if (useGlasmio) Arrangement.Top else Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxSize()
                ) {
                    itemsIndexed(
                        items = rows,
                        key = { _, row -> row.stableId },
                        contentType = { _, row -> row.kind }
                    ) { rowIdx, row ->
                        val screen = cat.screen
                        val resolvePref: () -> Preference? = {
                            if (screen != null && row.indexInScreen < screen.preferenceCount) {
                                screen.getPreference(row.indexInScreen)
                            } else {
                                null
                            }
                        }
                        val isFirstInGroup = (rowIdx == 0) ||
                            (rows[rowIdx - 1].kind == SettingsRowKind.BACKGROUND_PICKER) ||
                            (row.kind == SettingsRowKind.GLASS_STYLE_WITH_PREVIEW)
                        val isLastInGroup = (rowIdx == rows.lastIndex) ||
                            (rows[rowIdx + 1].kind == SettingsRowKind.BACKGROUND_PICKER) ||
                            (rows[rowIdx + 1].kind == SettingsRowKind.GLASS_STYLE_WITH_PREVIEW)

                        if (row.kind == SettingsRowKind.GLASS_STYLE_WITH_PREVIEW) {
                            Column(
                                modifier = if (useGlasmio && rowIdx > 0) Modifier.padding(top = 14.dp) else Modifier
                            ) {
                                LiquidGlassLivePreviewCard(bgState = bgState, compact = false)
                                Spacer(modifier = Modifier.height(if (useGlasmio) 14.dp else 10.dp))
                                GlassPreferenceItemRow(
                                    row = row,
                                    backdrop = backgroundBackdrop,
                                    useGlasmio = useGlasmio,
                                    firstInGroup = true,
                                    lastInGroup = isLastInGroup,
                                    onClick = {
                                        val pref = resolvePref()
                                        if (pref is ListPreference) {
                                            activeDialog = SettingsDialogState.SingleChoice(pref)
                                        }
                                    }
                                )
                            }
                        } else if (row.kind == SettingsRowKind.BACKGROUND_PICKER) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = if (useGlasmio) {
                                    Modifier.padding(
                                        top = if (rowIdx > 0) 14.dp else 0.dp,
                                        bottom = if (rowIdx < rows.lastIndex) 14.dp else 0.dp
                                    )
                                } else {
                                    Modifier
                                }
                            ) {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && bgState.isWallpaperActive) {
                                    GlassWallpaperNoticeCard(
                                        backdrop = backgroundBackdrop,
                                        onPickCustomImage = callbacks::onPickCustomBackgroundImage
                                    )
                                }
                                GlassCustomBackgroundPickerCard(
                                    hasCustomImage = bgState.hasCustomImage,
                                    imageVersion = bgState.imageVersion,
                                    blurredVersion = bgState.blurredVersion,
                                    backdrop = backgroundBackdrop,
                                    useGlasmio = useGlasmio,
                                    onPickImage = callbacks::onPickCustomBackgroundImage,
                                    onClearImage = callbacks::onClearCustomBackgroundImage
                                )
                            }
                        } else {
                            GlassPreferenceItemRow(
                                row = row,
                                backdrop = backgroundBackdrop,
                                useGlasmio = useGlasmio,
                                firstInGroup = isFirstInGroup,
                                lastInGroup = isLastInGroup,
                                onClick = {
                                    val pref = resolvePref() ?: return@GlassPreferenceItemRow
                                    when (pref) {
                                        is CheckBoxPreference -> {
                                            val newChecked = !pref.isChecked
                                            val listener = pref.onPreferenceChangeListener
                                            val allow = listener?.onPreferenceChange(pref, newChecked) ?: true
                                            if (allow) {
                                                pref.isChecked = newChecked
                                                callbacks.onPreferenceMutated(pref.key)
                                                controller.bumpRevision()
                                            }
                                        }
                                        is LanguagePreference -> {
                                            if (!pref.launchNativeLocaleSettingsIfAvailable()) {
                                                activeDialog = SettingsDialogState.SingleChoice(pref)
                                            }
                                        }
                                        is ListPreference -> {
                                            activeDialog = SettingsDialogState.SingleChoice(pref)
                                        }
                                        is M3AudioOutputPreference -> {
                                            activeDialog = SettingsDialogState.AudioOutput(pref)
                                        }
                                        is SeekBarPreference -> {
                                            activeDialog = SettingsDialogState.SliderDialog(pref)
                                        }
                                        is ConfirmDeleteOscPreference -> {
                                            activeDialog = SettingsDialogState.ConfirmOscReset(pref)
                                        }
                                        else -> {
                                            pref.onPreferenceClickListener?.onPreferenceClick(pref)
                                            callbacks.onPreferenceMutated(pref.key)
                                            controller.bumpRevision()
                                        }
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    if (useGlasmio) {
        StreamSettingsGlasmioScaffold(
            bgState = bgState,
            floatingChrome = { combinedBackdrop, glasmioBackdrop ->
                val glasmioTabs = buildZenithGlasmioNavTabs(categories)
                val compactProgressState = remember { mutableFloatStateOf(0f) }

                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                ) {
                    GlassTopBar(
                        title = activeTitle,
                        backdrop = combinedBackdrop,
                        navigationIcon = {
                            GlassIconButton(
                                iconRes = R.drawable.ic_m3_back,
                                contentDescription = "Back",
                                onClick = callbacks::onBackClicked,
                                size = 42.dp,
                                iconSize = 20.dp,
                                backdrop = combinedBackdrop,
                                nestedInGlass = true
                            )
                        }
                    )
                    if (!useFloatingBottomBar && glasmioTabs.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            GlasmioNavigationBar(
                                items = glasmioTabs,
                                selectedKey = selectedTabIndex,
                                onSelected = ::animateToTab,
                                onExpand = {},
                                compactProgress = compactProgressState,
                                compactSize = 44.dp,
                                backdrop = glasmioBackdrop,
                                style = GlasmioNavigationBarStyle.Horizontal,
                                equalHorizontalTabs = false,
                                modifier = Modifier
                                    .widthIn(max = 560.dp)
                                    .padding(horizontal = 16.dp)
                            )
                        }
                    }
                }

                if (useFloatingBottomBar && glasmioTabs.isNotEmpty()) {
                    GlasmioNavigationBar(
                        items = glasmioTabs,
                        selectedKey = selectedTabIndex,
                        onSelected = ::animateToTab,
                        onExpand = {},
                        compactProgress = compactProgressState,
                        compactSize = 48.dp,
                        backdrop = glasmioBackdrop,
                        style = GlasmioNavigationBarStyle.Portrait,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .widthIn(max = 420.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .padding(bottom = 10.dp)
                            .navigationBarsPadding()
                    )
                }
            },
            overlayContent = dialogOverlayContent,
            body = bodyContent
        )
    } else {
        LiquidGlassScaffold(
            floatingChrome = { combinedBackdrop ->
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                ) {
                    GlassTopBar(
                        title = activeTitle,
                        backdrop = combinedBackdrop,
                        navigationIcon = {
                            GlassIconButton(
                                iconRes = R.drawable.ic_m3_back,
                                contentDescription = "Back",
                                onClick = callbacks::onBackClicked,
                                size = 42.dp,
                                iconSize = 20.dp,
                                backdrop = combinedBackdrop,
                                nestedInGlass = true
                            )
                        }
                    )
                    if (!useFloatingBottomBar && categories.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        GlassPillTabBar(
                            tabs = tabTitles,
                            pagerState = pagerState,
                            onTabSelected = ::animateToTab,
                            backdrop = combinedBackdrop
                        )
                    }
                }

                if (useFloatingBottomBar && navTabItems.isNotEmpty()) {
                    LiquidFloatingBottomBar(
                        tabs = navTabItems,
                        pagerState = pagerState,
                        onTabSelected = ::animateToTab,
                        backdrop = combinedBackdrop,
                        modifier = Modifier.align(Alignment.BottomCenter)
                    )
                }
            },
            overlayContent = dialogOverlayContent,
            body = bodyContent
        )
    }
}

@RequiresApi(Build.VERSION_CODES.S)
@Composable
private fun StreamSettingsGlasmioScaffold(
    bgState: UiBackgroundState,
    floatingChrome: @Composable BoxScope.(combinedBackdrop: Backdrop, glasmioBackdrop: GlasmioLayerBackdrop) -> Unit,
    overlayContent: @Composable BoxScope.(combinedBackdrop: Backdrop) -> Unit,
    body: @Composable BoxScope.(backgroundBackdrop: Backdrop) -> Unit
) {
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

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
        val glasmioBackdrop = rememberGlasmioLayerBackdrop()

        ZenithGlasmioTheme(bgState = bgState) {
            GlasmioBackdropProvider(backdrop = glasmioBackdrop) {
                CompositionLocalProvider(
                    LocalBackgroundBackdrop provides backgroundBackdrop,
                    LocalContentBackdrop provides combinedBackdrop
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // Single Glasmio backdrop capture over BOTH our custom background layer
                        // and the scrolling settings list (reuseContent = true avoids double draw).
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .glasmioLayerBackdrop(glasmioBackdrop, reuseContent = true)
                                .trackBackdropPosition(glasmioBackdrop)
                        ) {
                            LiquidGlassBackgroundLayer(
                                bgState = bgState,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .layerBackdrop(backgroundBackdrop)
                            )

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .layerBackdrop(contentBackdrop)
                            ) {
                                body(backgroundBackdrop)
                            }
                        }

                        floatingChrome(combinedBackdrop, glasmioBackdrop)

                        overlayContent(combinedBackdrop)

                        GlassDialogPortalOverlay(
                            activity = activity,
                            backdrop = combinedBackdrop
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GlassCustomBackgroundPickerCard(
    hasCustomImage: Boolean,
    imageVersion: Long,
    blurredVersion: Long,
    backdrop: Backdrop,
    useGlasmio: Boolean,
    onPickImage: () -> Unit,
    onClearImage: () -> Unit
) {
    val context = LocalContext.current
    val previewBmp = remember(hasCustomImage, imageVersion, blurredVersion) {
        if (hasCustomImage) UiBackgroundManager.getCachedCustomBitmapOrLoadAsync(context) else null
    }

    val cardContent: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.title_ui_background_pick_image),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = stringResource(
                            if (hasCustomImage) R.string.summary_ui_background_pick_image_set
                            else R.string.summary_ui_background_pick_image_empty
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (previewBmp != null && !previewBmp.isRecycled) {
                    Spacer(modifier = Modifier.width(12.dp))
                    Image(
                        bitmap = previewBmp.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                GlassActionButton(
                    text = stringResource(R.string.ui_background_pick_action),
                    onClick = onPickImage,
                    primary = true,
                    backdrop = backdrop,
                    nestedInGlass = true,
                    modifier = Modifier.weight(1f)
                )
                if (hasCustomImage) {
                    GlassActionButton(
                        text = stringResource(R.string.ui_background_clear_action),
                        onClick = onClearImage,
                        destructive = true,
                        backdrop = backdrop,
                        nestedInGlass = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }

    if (useGlasmio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        GlasmioGroupedList(modifier = Modifier.fillMaxWidth()) {
            cardContent()
        }
    } else {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .settingsGlassCardSurface(cornerRadius = 22.dp)
        ) {
            cardContent()
        }
    }
}

@Composable
private fun GlassPreferenceItemRow(
    row: SettingsRowSnapshot,
    backdrop: Backdrop,
    useGlasmio: Boolean,
    firstInGroup: Boolean,
    lastInGroup: Boolean,
    onClick: () -> Unit
) {
    val enabled = row.enabled
    val interactionSource = remember { MutableInteractionSource() }
    val isFocused by interactionSource.collectIsFocusedAsState()

    val surfaceModifier = if (useGlasmio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val separatorColor = LocalGlassColors.current.separator
        val focusBorder = if (isFocused) {
            Modifier.border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
        } else {
            Modifier
        }
        Modifier
            .glasmioGroupedListRowBackground(first = firstInGroup, last = lastInGroup)
            .glasmioGroupedListSeparator(
                color = separatorColor,
                visible = !firstInGroup,
                horizontalInset = 20.dp
            )
            .then(focusBorder)
    } else {
        Modifier.settingsGlassCardSurface(
            cornerRadius = 20.dp,
            isFocused = isFocused
        )
    }

    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .then(surfaceModifier)
            .alpha(if (enabled) 1f else 0.42f)
            .focusable(enabled = enabled, interactionSource = interactionSource)
            .clickable(
                enabled = enabled,
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 20.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp)
        ) {
            Text(
                text = row.title,
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurface
            )

            if (!row.valueBadge.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.56f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = row.valueBadge,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (!row.summary.isNullOrEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = row.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (row.isSwitch) {
            LiquidGlassSwitch(
                checked = row.isChecked,
                enabled = enabled,
                backdrop = backdrop,
                onCheckedChange = { onClick() }
            )
        }
    }
}

@Composable
private fun GlassSingleChoicePrefBody(
    pref: ListPreference,
    backdrop: Backdrop,
    onDismiss: () -> Unit,
    onSelected: (String) -> Unit
) {
    val entries = pref.entries ?: emptyArray()
    val values = pref.entryValues ?: emptyArray()
    val currentVal = pref.value
    val tokens = LocalGlassTokens.current

    Text(
        text = (pref.dialogTitle ?: pref.title)?.toString().orEmpty(),
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface
    )
    Spacer(modifier = Modifier.height(14.dp))

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 380.dp)
            .verticalScroll(rememberScrollState())
    ) {
        entries.forEachIndexed { idx, label ->
            if (idx >= values.size) return@forEachIndexed
            val itemVal = values[idx]?.toString().orEmpty()
            val isSelected = itemVal == currentVal
            val interactionSource = remember { MutableInteractionSource() }
            val isFocused by interactionSource.collectIsFocusedAsState()
            val isPressed by interactionSource.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (isPressed) 0.97f else 1f,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "choiceRowScale"
            )

            val rowFill = when {
                isSelected -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.50f)
                isFocused || isPressed -> Color.White.copy(alpha = 0.16f)
                else -> Color.White.copy(alpha = 0.08f)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .nestedGlassSurface(
                        shape = RoundedCornerShape(16.dp),
                        fillColor = rowFill,
                        isFocused = isFocused
                    )
                    .focusable(interactionSource = interactionSource)
                    .clickable(interactionSource = interactionSource, indication = null) {
                        onSelected(itemVal)
                    }
                    .padding(horizontal = 14.dp, vertical = 13.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .border(
                            width = 2.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            shape = CircleShape
                        )
                ) {
                    if (isSelected) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = label?.toString().orEmpty(),
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                    ),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.weight(1f)
                )
                if (isSelected) {
                    Icon(
                        painter = painterResource(id = R.drawable.ic_m3_check),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }

    Spacer(modifier = Modifier.height(14.dp))
    Row(
        horizontalArrangement = Arrangement.End,
        modifier = Modifier.fillMaxWidth()
    ) {
        GlassActionButton(
            text = stringResource(android.R.string.cancel),
            onClick = onDismiss,
            backdrop = backdrop,
            nestedInGlass = true
        )
    }
}

@Composable
private fun GlassSeekBarPrefBody(
    pref: SeekBarPreference,
    bgState: UiBackgroundState,
    backdrop: Backdrop,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit
) {
    val minVal = pref.minValue
    val maxVal = pref.maxValue.coerceAtLeast(minVal + 1)
    val step = pref.stepSize.coerceAtLeast(1)
    var currentVal by remember(pref) { mutableIntStateOf(pref.progress.coerceIn(minVal, maxVal)) }

    Text(
        text = (pref.dialogTitle ?: pref.title)?.toString().orEmpty(),
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface
    )

    val msg = pref.dialogMessageText
    if (!msg.isNullOrEmpty()) {
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = msg,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (isGlassOpticalSliderKey(pref.key)) {
        Spacer(modifier = Modifier.height(14.dp))
        LiquidGlassLivePreviewCard(bgState = bgState, compact = true)
    }

    Spacer(modifier = Modifier.height(16.dp))

    val context = LocalContext.current
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .fillMaxWidth()
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .nestedGlassSurface(
                    shape = RoundedCornerShape(16.dp),
                    fillColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.46f)
                )
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Text(
                text = pref.formatDisplayValue(currentVal).orEmpty(),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }

    Spacer(modifier = Modifier.height(14.dp))

    LiquidGlassSlider(
        value = currentVal,
        minValue = minVal,
        maxValue = maxVal,
        step = step,
        backdrop = backdrop,
        onValueChange = { stepped ->
            currentVal = stepped
            when (pref.key) {
                PreferenceConfiguration.UI_BACKGROUND_TINT_OPACITY_PREF_STRING ->
                    UiBackgroundManager.setLivePreview(context = context, tintOpacity = stepped)
                PreferenceConfiguration.UI_BACKGROUND_BLUR_PREF_STRING ->
                    UiBackgroundManager.setLivePreview(context = context, blurDp = stepped)
                PreferenceConfiguration.GLASS_BLUR_PREF_STRING ->
                    UiBackgroundManager.setGlassLivePreview(glassBlurDp = stepped)
                PreferenceConfiguration.GLASS_REFRACTION_AMOUNT_PREF_STRING ->
                    UiBackgroundManager.setGlassLivePreview(refractionAmountDp = stepped)
                PreferenceConfiguration.GLASS_REFRACTION_HEIGHT_PREF_STRING ->
                    UiBackgroundManager.setGlassLivePreview(refractionHeightDp = stepped)
                PreferenceConfiguration.GLASS_SURFACE_OPACITY_PREF_STRING ->
                    UiBackgroundManager.setGlassLivePreview(surfaceOpacity = stepped)
                PreferenceConfiguration.GLASS_HIGHLIGHT_INTENSITY_PREF_STRING ->
                    UiBackgroundManager.setGlassLivePreview(highlightIntensity = stepped)
            }
        }
    )

    Spacer(modifier = Modifier.height(18.dp))

    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        GlassActionButton(
            text = stringResource(android.R.string.cancel),
            onClick = onDismiss,
            backdrop = backdrop,
            nestedInGlass = true,
            modifier = Modifier.weight(1f)
        )
        GlassActionButton(
            text = stringResource(android.R.string.ok),
            onClick = { onConfirm(currentVal) },
            primary = true,
            backdrop = backdrop,
            nestedInGlass = true,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun GlassAudioOutputPrefBody(
    pref: M3AudioOutputPreference,
    backdrop: Backdrop,
    onDismiss: () -> Unit,
    onConfirm: (clientEnabled: Boolean, hostEnabled: Boolean) -> Unit
) {
    var clientChecked by remember(pref) { mutableStateOf(pref.isClientEnabled) }
    var hostChecked by remember(pref) { mutableStateOf(pref.isHostEnabled) }
    val tokens = LocalGlassTokens.current

    Text(
        text = pref.title?.toString().orEmpty(),
        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        color = MaterialTheme.colorScheme.onSurface
    )
    Spacer(modifier = Modifier.height(6.dp))
    Text(
        text = stringResource(R.string.summary_audio_output),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(modifier = Modifier.height(16.dp))

    val rows = listOf(
        Triple(stringResource(R.string.audio_output_client), clientChecked) { clientChecked = !clientChecked },
        Triple(stringResource(R.string.audio_output_host), hostChecked) { hostChecked = !hostChecked }
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        rows.forEach { (label, checked, onToggle) ->
            val interactionSource = remember { MutableInteractionSource() }
            val isFocused by interactionSource.collectIsFocusedAsState()
            val isPressed by interactionSource.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (isPressed) 0.97f else 1f,
                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                label = "audioCheckRowScale"
            )

            val rowFill = when {
                checked -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.50f)
                isFocused || isPressed -> Color.White.copy(alpha = 0.16f)
                else -> Color.White.copy(alpha = 0.08f)
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .nestedGlassSurface(
                        shape = RoundedCornerShape(18.dp),
                        fillColor = rowFill,
                        isFocused = isFocused
                    )
                    .focusable(interactionSource = interactionSource)
                    .clickable(interactionSource = interactionSource, indication = null, onClick = onToggle)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                // Rounded Liquid Glass checkbox indicator
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(22.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(
                            if (checked) MaterialTheme.colorScheme.primary else Color.Transparent
                        )
                        .border(
                            width = 2.dp,
                            color = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            shape = RoundedCornerShape(7.dp)
                        )
                ) {
                    if (checked) {
                        Icon(
                            painter = painterResource(id = R.drawable.ic_m3_check),
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(14.dp))
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyLarge.copy(
                        fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium
                    ),
                    color = if (checked) {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    Spacer(modifier = Modifier.height(18.dp))
    Row(
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        GlassActionButton(
            text = stringResource(android.R.string.cancel),
            onClick = onDismiss,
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
