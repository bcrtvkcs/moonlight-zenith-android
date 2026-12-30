package studio.attect.limelight

import android.app.Activity
import android.graphics.Typeface
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import studio.attect.limelight.ui.TouchDragListener

/**
 */
abstract class GameAttectActivity : Activity() {

    data class QuickSettingsState(
        val smartKeyboardEnabled: Boolean = false,
        val remoteDesktopMouseEnabled: Boolean = false,
        val touchscreenModeEnabled: Boolean = false,
        val clientAudioEnabled: Boolean = true,
        val hostAudioEnabled: Boolean = false,
        val audioOutputShortLabel: String = "",
        val keyboardLayoutValue: String = "auto",
        val keyboardLayoutShortLabel: String = "",
        val upscalerValue: String = "none",
        val upscalerShortLabel: String = "",
        val sharpnessPercent: Int = 50,
        val debandingEnabled: Boolean = false,
        val fakeHdrEnabled: Boolean = false
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val floatButtonDragListener = TouchDragListener()
    private var lastPerfOverlayVisible: Boolean = false
    private var lastPerfOverlayBottomPx: Int = 0

    private lateinit var translateKeyCode: (keyCode: Int, device: Int) -> Short
    private lateinit var sendKeyboardInput: (translatedKeyCode: Short, keyDirection: Byte, modifierState: Byte, flags: Byte) -> Unit
    private lateinit var mouseButtonUp: (button: Byte) -> Unit
    private lateinit var mouseButtonDown: (button: Byte) -> Unit
    private var toggleSoftKeyboardRunnerRef: (() -> Unit)? = null
    private var updateTouchscreenTrackpadRef: ((Boolean) -> Unit)? = null
    private var virtualControllerShowRef: (() -> Unit)? = null

    var onExternalHostInputSent: (() -> Unit)? = null
    var onAudioOutputDialogRequested: (() -> Unit)? = null
    var onAudioOutputApplied: ((clientEnabled: Boolean, hostEnabled: Boolean) -> Unit)? = null
    var onToggleSmartKeyboardRequested: (() -> Unit)? = null
    var onToggleRemoteMouseRequested: (() -> Unit)? = null
    var onToggleTouchscreenModeRequested: (() -> Unit)? = null
    var onKeyboardLayoutDialogRequested: (() -> Unit)? = null
    var onKeyboardLayoutSelected: ((layoutValue: String) -> Unit)? = null
    var onVideoUpscalerDialogRequested: (() -> Unit)? = null
    var onVideoEffectsApplied: ((upscalerValue: String, sharpnessPercent: Int, debanding: Boolean, fakeHdr: Boolean) -> Unit)? = null
    var onOverflowMenuVisibilityChanged: ((visible: Boolean) -> Unit)? = null
    var onQuickSettingsStateChanged: ((QuickSettingsState) -> Unit)? = null
    var onBackPressedWhileOverflowOpen: (() -> Boolean)? = null

    var quickSettingsState: QuickSettingsState = QuickSettingsState()
        private set

    private lateinit var floatButton: ImageView
    private lateinit var overflowLayout: FrameLayout

    private lateinit var virtualKeyEsc: RelativeLayout
    private lateinit var virtualKeyWin: RelativeLayout
    private lateinit var virtualKeySystemMenu: RelativeLayout
    private lateinit var virtualMouseMiddleButton: RelativeLayout
    private lateinit var onScreenGamePad: RelativeLayout
    private lateinit var touchScreenModeMenu: RelativeLayout
    private lateinit var touchScreenModeText: TextView
    private lateinit var toggleSoftKeyboardMenu: RelativeLayout

    private lateinit var virtualKeyExitProgram: RelativeLayout
    private lateinit var virtualKeyScreenshot: RelativeLayout
    private lateinit var virtualKeyTaskManager: RelativeLayout
    private lateinit var virtualKeyExplorer: RelativeLayout
    private lateinit var virtualKeyCopy: RelativeLayout
    private lateinit var virtualKeyCut: RelativeLayout
    private lateinit var virtualKeyPaste: RelativeLayout
    private lateinit var virtualKeySelectAll: RelativeLayout

    private lateinit var virtualKeyShowDesktop: RelativeLayout
    private lateinit var virtualKeyTaskView: RelativeLayout
    private lateinit var quickAudioOutputMenu: RelativeLayout
    private lateinit var quickAudioOutputText: TextView
    private lateinit var quickSmartKeyboardMenu: RelativeLayout
    private lateinit var quickSmartKeyboardText: TextView
    private lateinit var quickRemoteMouseMenu: RelativeLayout
    private lateinit var quickRemoteMouseText: TextView
    private lateinit var quickKeyboardLayoutMenu: RelativeLayout
    private lateinit var quickKeyboardLayoutText: TextView
    private lateinit var quickVideoUpscalerMenu: RelativeLayout
    private lateinit var quickVideoUpscalerText: TextView

    private lateinit var virtualKeyNvidiaOverflow: RelativeLayout
    private lateinit var virtualKeyNvidiaScreenshot: RelativeLayout
    private lateinit var virtualKeyNvidiaPhotoMode: RelativeLayout
    private lateinit var virtualKeyNvidiaGameFilter: RelativeLayout
    private lateinit var virtualKeyNvidiaInstantlyRelay: RelativeLayout
    private lateinit var virtualKeyNvidiaRecord: RelativeLayout

    private var isShowOverflowMenu = false

    /**
     * Optional external overlay host (used by Liquid Glass mode in `app` module to render
     * all Attect menu buttons with genuine Kyant0/AndroidLiquidGlass shaders & Frame-1 blur).
     * Material You Expressive leaves this null and uses the native XML overflow card untouched.
     */
    var customOverflowMenuHandler: ((show: Boolean) -> Boolean)? = null

    var nativeTouchEventMode = false

    fun updateQuickSettingsState(state: QuickSettingsState) {
        quickSettingsState = state
        refreshXmlQuickSettingsUi()
        onQuickSettingsStateChanged?.invoke(state)
    }

    private fun refreshXmlQuickSettingsUi() {
        if (!::quickAudioOutputText.isInitialized) return
        val s = quickSettingsState

        val audioBase = getString(R.string.quick_audio_output)
        quickAudioOutputText.text = if (s.audioOutputShortLabel.isNotEmpty()) {
            "$audioBase: ${s.audioOutputShortLabel}"
        } else {
            audioBase
        }

        val layoutBase = getString(R.string.quick_keyboard_layout)
        quickKeyboardLayoutText.text = if (s.keyboardLayoutShortLabel.isNotEmpty()) {
            "$layoutBase: ${s.keyboardLayoutShortLabel}"
        } else {
            layoutBase
        }

        quickSmartKeyboardMenu.setBackgroundResource(
            if (s.smartKeyboardEnabled) R.drawable.m3_overflow_primary_chip_bg else R.drawable.m3_overflow_chip_bg
        )
        quickSmartKeyboardText.setTypeface(null, if (s.smartKeyboardEnabled) Typeface.BOLD else Typeface.NORMAL)

        quickRemoteMouseMenu.setBackgroundResource(
            if (s.remoteDesktopMouseEnabled) R.drawable.m3_overflow_primary_chip_bg else R.drawable.m3_overflow_chip_bg
        )
        quickRemoteMouseText.setTypeface(null, if (s.remoteDesktopMouseEnabled) Typeface.BOLD else Typeface.NORMAL)

        if (::touchScreenModeMenu.isInitialized && ::touchScreenModeText.isInitialized) {
            touchScreenModeMenu.setBackgroundResource(
                if (s.touchscreenModeEnabled) R.drawable.m3_overflow_primary_chip_bg else R.drawable.m3_overflow_chip_bg
            )
            touchScreenModeText.setTypeface(null, if (s.touchscreenModeEnabled) Typeface.BOLD else Typeface.NORMAL)
        }

        val upscalerBase = getString(R.string.quick_video_upscaler)
        quickVideoUpscalerText.text = if (s.upscalerShortLabel.isNotEmpty()) {
            "$upscalerBase: ${s.upscalerShortLabel}"
        } else {
            upscalerBase
        }
        val videoFxActive = s.upscalerValue != "none" || s.debandingEnabled || s.fakeHdrEnabled
        quickVideoUpscalerMenu.setBackgroundResource(
            if (videoFxActive) R.drawable.m3_overflow_primary_chip_bg else R.drawable.m3_overflow_chip_bg
        )
        quickVideoUpscalerText.setTypeface(null, if (videoFxActive) Typeface.BOLD else Typeface.NORMAL)
    }

    fun applyAttectLiquidGlassStyle(surfaceOpacityPercent: Int = 24, highlightIntensityPercent: Int = 78) {
        if (::floatButton.isInitialized) {
            // Zero-latency static glass badge reflecting user's surface opacity & specular highlight
            // without running live AGSL shaders over the gameplay SurfaceView.
            val bgAlpha = ((surfaceOpacityPercent.coerceIn(5, 75) / 100f) * 255f).toInt().coerceIn(28, 196)
            val strokeAlpha = ((highlightIntensityPercent.coerceIn(0, 100) / 100f) * 210f).toInt().coerceIn(24, 220)
            val fillColor = (bgAlpha shl 24) or 0x1E2332
            val strokeColor = (strokeAlpha shl 24) or 0xFFFFFF
            val drawable = android.graphics.drawable.GradientDrawable().apply {
                shape = android.graphics.drawable.GradientDrawable.OVAL
                setColor(fillColor)
                setStroke((1.2f * resources.displayMetrics.density).toInt().coerceAtLeast(1), strokeColor)
            }
            floatButton.background = drawable
            floatButton.alpha = 0.84f
        }
    }

    fun isOverflowMenuVisible(): Boolean = isShowOverflowMenu

    fun handleBackPressForOverflow(): Boolean {
        if (!isShowOverflowMenu) {
            return false
        }
        if (onBackPressedWhileOverflowOpen?.invoke() == true) {
            return true
        }
        dismissOverflowMenu()
        return true
    }

    fun dismissOverflowMenu() {
        if (!isShowOverflowMenu) {
            return
        }
        isShowOverflowMenu = false
        onOverflowMenuVisibilityChanged?.invoke(false)
        val handler = customOverflowMenuHandler
        if (handler != null && handler.invoke(false)) {
            if (::overflowLayout.isInitialized) {
                overflowLayout.visibility = View.GONE
            }
            if (::floatButton.isInitialized) {
                floatButton.visibility = View.VISIBLE
            }
            return
        }
        if (::overflowLayout.isInitialized) {
            overflowLayout.visibility = View.GONE
        }
        if (::floatButton.isInitialized) {
            floatButton.visibility = View.VISIBLE
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (handleBackPressForOverflow()) {
            return
        }
        super.onBackPressed()
    }

    fun onExternalOverflowMenuDismissed() {
        isShowOverflowMenu = false
        onOverflowMenuVisibilityChanged?.invoke(false)
        if (::floatButton.isInitialized) {
            floatButton.visibility = View.VISIBLE
        }
    }

    fun performAttectAction(actionId: Int) {
        when (actionId) {
            ACTION_ESC -> pressKey(KeyEvent.KEYCODE_ESCAPE)
            ACTION_WIN -> pressKey(KeyEvent.KEYCODE_META_LEFT)
            ACTION_SYSTEM_MENU -> pressKeys(KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_X)
            ACTION_MIDDLE_MOUSE -> pressMouseKey(MOUSE_BUTTON_MIDDLE)
            ACTION_ONSCREEN_GAMEPAD -> virtualControllerShowRef?.invoke()
            ACTION_TOUCHSCREEN_MODE -> {
                val toggleHandler = onToggleTouchscreenModeRequested
                if (toggleHandler != null) {
                    toggleHandler.invoke()
                } else {
                    val enableTouchscreen = !nativeTouchEventMode
                    nativeTouchEventMode = enableTouchscreen
                    updateTouchscreenTrackpadRef?.invoke(!enableTouchscreen)
                }
            }
            ACTION_TOGGLE_KEYBOARD -> toggleSoftKeyboardRunnerRef?.invoke()
            ACTION_EXIT_PROGRAM -> pressKeys(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_F4)
            ACTION_SCREENSHOT -> pressKey(KeyEvent.KEYCODE_SYSRQ)
            ACTION_SCREENSHOT_WIN -> pressKeys(KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_SYSRQ)
            ACTION_TASK_MANAGER -> pressKeys(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_ESCAPE)
            ACTION_EXPLORER -> pressKeys(KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_E)
            ACTION_COPY -> pressKeys(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_C)
            ACTION_CUT -> pressKeys(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_X)
            ACTION_PASTE -> pressKeys(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_V)
            ACTION_SELECT_ALL -> pressKeys(KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_A)
            ACTION_SHOW_DESKTOP -> pressKeys(KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_D)
            ACTION_TASK_VIEW -> pressKeys(KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_TAB)
            ACTION_AUDIO_OUTPUT -> onAudioOutputDialogRequested?.invoke()
            ACTION_TOGGLE_SMART_KEYBOARD -> onToggleSmartKeyboardRequested?.invoke()
            ACTION_TOGGLE_REMOTE_MOUSE -> onToggleRemoteMouseRequested?.invoke()
            ACTION_KEYBOARD_LAYOUT -> onKeyboardLayoutDialogRequested?.invoke()
            ACTION_VIDEO_UPSCALER -> onVideoUpscalerDialogRequested?.invoke()
            ACTION_NVIDIA_OVERFLOW -> pressKeys(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_Z)
            ACTION_NVIDIA_SCREENSHOT -> pressKeys(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_F1)
            ACTION_NVIDIA_PHOTO_MODE -> pressKeys(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_F2)
            ACTION_NVIDIA_GAME_FILTER -> pressKeys(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_F3)
            ACTION_NVIDIA_INSTANT_REPLAY -> pressKeys(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_F10)
            ACTION_NVIDIA_RECORD -> pressKeys(KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_F9)
        }
    }

    fun afterOnCreate(
        appIconResId: Int,
        toggleSoftKeyboardRunner: () -> Unit,
        updateTouchscreenTrackpad: (Boolean) -> Unit,
        translateKeyCode: (keyCode: Int, device: Int) -> Short,
        sendKeyboardInput: (translatedKeyCode: Short, keyDirection: Byte, modifierState: Byte, flags: Byte) -> Unit,
        mouseButtonDown: (button: Byte) -> Unit,
        mouseButtonUp: (button: Byte) -> Unit,
        virtualControllerShow: () -> Unit
    ) {
        this.translateKeyCode = translateKeyCode
        this.sendKeyboardInput = sendKeyboardInput
        this.mouseButtonUp = mouseButtonUp
        this.mouseButtonDown = mouseButtonDown
        this.toggleSoftKeyboardRunnerRef = toggleSoftKeyboardRunner
        this.updateTouchscreenTrackpadRef = updateTouchscreenTrackpad
        this.virtualControllerShowRef = virtualControllerShow

        val view = this.window.decorView as FrameLayout
        val appendView = LayoutInflater.from(this).inflate(R.layout.game_overflow_menu, view, true)

        floatButton = appendView.findViewById(R.id.floatButton)
        overflowLayout = appendView.findViewById(R.id.toolbar_overflow)

        virtualKeyEsc = appendView.findViewById(R.id.virtualKeyEsc)
        virtualKeyWin = appendView.findViewById(R.id.virtualKeyWin)
        virtualKeySystemMenu = appendView.findViewById(R.id.virtualKeySystemMenu)
        virtualMouseMiddleButton = appendView.findViewById(R.id.virtualMouseMiddleButton)
        onScreenGamePad = appendView.findViewById(R.id.onScreenGamePad)
        touchScreenModeMenu = appendView.findViewById(R.id.touchScreenModeMenu)
        touchScreenModeText = appendView.findViewById(R.id.touchScreenModeText)
        toggleSoftKeyboardMenu = appendView.findViewById(R.id.toggleSoftKeyboardMenu)

        virtualKeyExitProgram = appendView.findViewById(R.id.virtualKeyExitProgram)
        virtualKeyScreenshot = appendView.findViewById(R.id.virtualKeyScreenshot)
        virtualKeyTaskManager = appendView.findViewById(R.id.virtualKeyTaskManager)
        virtualKeyExplorer = appendView.findViewById(R.id.virtualKeyExplorer)
        virtualKeyCopy = appendView.findViewById(R.id.virtualKeyCopy)
        virtualKeyCut = appendView.findViewById(R.id.virtualKeyCut)
        virtualKeyPaste = appendView.findViewById(R.id.virtualKeyPaste)
        virtualKeySelectAll = appendView.findViewById(R.id.virtualKeySelectAll)

        virtualKeyShowDesktop = appendView.findViewById(R.id.virtualKeyShowDesktop)
        virtualKeyTaskView = appendView.findViewById(R.id.virtualKeyTaskView)
        quickAudioOutputMenu = appendView.findViewById(R.id.quickAudioOutputMenu)
        quickAudioOutputText = appendView.findViewById(R.id.quickAudioOutputText)
        quickSmartKeyboardMenu = appendView.findViewById(R.id.quickSmartKeyboardMenu)
        quickSmartKeyboardText = appendView.findViewById(R.id.quickSmartKeyboardText)
        quickRemoteMouseMenu = appendView.findViewById(R.id.quickRemoteMouseMenu)
        quickRemoteMouseText = appendView.findViewById(R.id.quickRemoteMouseText)
        quickKeyboardLayoutMenu = appendView.findViewById(R.id.quickKeyboardLayoutMenu)
        quickKeyboardLayoutText = appendView.findViewById(R.id.quickKeyboardLayoutText)
        quickVideoUpscalerMenu = appendView.findViewById(R.id.quickVideoUpscalerMenu)
        quickVideoUpscalerText = appendView.findViewById(R.id.quickVideoUpscalerText)

        virtualKeyNvidiaOverflow = appendView.findViewById(R.id.virtualKeyNvidiaOverflow)
        virtualKeyNvidiaScreenshot = appendView.findViewById(R.id.virtualKeyNvidiaScreenshot)
        virtualKeyNvidiaPhotoMode = appendView.findViewById(R.id.virtualKeyNvidiaPhotoMode)
        virtualKeyNvidiaGameFilter = appendView.findViewById(R.id.virtualKeyNvidiaGameFilter)
        virtualKeyNvidiaInstantlyRelay = appendView.findViewById(R.id.virtualKeyNvidiaInstantlyRelay)
        virtualKeyNvidiaRecord = appendView.findViewById(R.id.virtualKeyNvidiaRecord)

        overflowLayout.setOnClickListener { toggleOverflowMenu() }

        floatButton.setImageResource(appIconResId)
        floatButton.apply {
            alpha = 0.5f
            setOnTouchListener(floatButtonDragListener)
            setOnClickListener {
                toggleOverflowMenu()
            }
            setOnLongClickListener {
                return@setOnLongClickListener true
            }
            addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if (!floatButtonDragListener.hasUserDragged) {
                    positionFloatButtonAutomatically()
                } else {
                    floatButtonDragListener.clampToSafeBounds(v)
                }
            }
            setOnApplyWindowInsetsListener { v, insets ->
                v.post {
                    if (!floatButtonDragListener.hasUserDragged) {
                        positionFloatButtonAutomatically()
                    } else {
                        floatButtonDragListener.clampToSafeBounds(v)
                    }
                }
                insets
            }
            post { positionFloatButtonAutomatically() }
        }

        virtualKeyEsc.setOnClickListener {
            performAttectAction(ACTION_ESC)
            toggleOverflowMenu()
        }
        virtualKeyWin.setOnClickListener {
            performAttectAction(ACTION_WIN)
            toggleOverflowMenu()
        }
        virtualKeySystemMenu.setOnClickListener {
            performAttectAction(ACTION_SYSTEM_MENU)
            toggleOverflowMenu()
        }
        virtualMouseMiddleButton.setOnClickListener {
            performAttectAction(ACTION_MIDDLE_MOUSE)
            toggleOverflowMenu()
        }
        onScreenGamePad.setOnClickListener {
            performAttectAction(ACTION_ONSCREEN_GAMEPAD)
            toggleOverflowMenu()
        }
        touchScreenModeMenu.setOnClickListener {
            performAttectAction(ACTION_TOUCHSCREEN_MODE)
            toggleOverflowMenu()
        }
        toggleSoftKeyboardMenu.setOnClickListener {
            toggleOverflowMenu()
            performAttectAction(ACTION_TOGGLE_KEYBOARD)
        }

        virtualKeyExitProgram.setOnClickListener {
            performAttectAction(ACTION_EXIT_PROGRAM)
            toggleOverflowMenu()
        }
        virtualKeyScreenshot.setOnClickListener {
            performAttectAction(ACTION_SCREENSHOT)
            toggleOverflowMenu()
        }
        virtualKeyScreenshot.setOnLongClickListener {
            performAttectAction(ACTION_SCREENSHOT_WIN)
            toggleOverflowMenu()
            return@setOnLongClickListener true
        }
        virtualKeyTaskManager.setOnClickListener {
            performAttectAction(ACTION_TASK_MANAGER)
            toggleOverflowMenu()
        }
        virtualKeyExplorer.setOnClickListener {
            performAttectAction(ACTION_EXPLORER)
            toggleOverflowMenu()
        }
        virtualKeyCopy.setOnClickListener {
            performAttectAction(ACTION_COPY)
            toggleOverflowMenu()
        }
        virtualKeyCut.setOnClickListener {
            performAttectAction(ACTION_CUT)
            toggleOverflowMenu()
        }
        virtualKeyPaste.setOnClickListener {
            performAttectAction(ACTION_PASTE)
            toggleOverflowMenu()
        }
        virtualKeySelectAll.setOnClickListener {
            performAttectAction(ACTION_SELECT_ALL)
            toggleOverflowMenu()
        }

        virtualKeyShowDesktop.setOnClickListener {
            performAttectAction(ACTION_SHOW_DESKTOP)
            toggleOverflowMenu()
        }
        virtualKeyTaskView.setOnClickListener {
            performAttectAction(ACTION_TASK_VIEW)
            toggleOverflowMenu()
        }
        quickAudioOutputMenu.setOnClickListener {
            toggleOverflowMenu()
            performAttectAction(ACTION_AUDIO_OUTPUT)
        }
        quickSmartKeyboardMenu.setOnClickListener {
            performAttectAction(ACTION_TOGGLE_SMART_KEYBOARD)
            toggleOverflowMenu()
        }
        quickRemoteMouseMenu.setOnClickListener {
            performAttectAction(ACTION_TOGGLE_REMOTE_MOUSE)
            toggleOverflowMenu()
        }
        quickKeyboardLayoutMenu.setOnClickListener {
            toggleOverflowMenu()
            performAttectAction(ACTION_KEYBOARD_LAYOUT)
        }
        quickVideoUpscalerMenu.setOnClickListener {
            toggleOverflowMenu()
            performAttectAction(ACTION_VIDEO_UPSCALER)
        }

        virtualKeyNvidiaOverflow.setOnClickListener {
            performAttectAction(ACTION_NVIDIA_OVERFLOW)
            toggleOverflowMenu()
        }
        virtualKeyNvidiaScreenshot.setOnClickListener {
            performAttectAction(ACTION_NVIDIA_SCREENSHOT)
            toggleOverflowMenu()
        }
        virtualKeyNvidiaPhotoMode.setOnClickListener {
            performAttectAction(ACTION_NVIDIA_PHOTO_MODE)
            toggleOverflowMenu()
        }
        virtualKeyNvidiaGameFilter.setOnClickListener {
            performAttectAction(ACTION_NVIDIA_GAME_FILTER)
            toggleOverflowMenu()
        }
        virtualKeyNvidiaInstantlyRelay.setOnClickListener {
            performAttectAction(ACTION_NVIDIA_INSTANT_REPLAY)
            toggleOverflowMenu()
        }
        virtualKeyNvidiaRecord.setOnClickListener {
            performAttectAction(ACTION_NVIDIA_RECORD)
            toggleOverflowMenu()
        }

        refreshXmlQuickSettingsUi()
    }

    private fun modifierBitForAndroidKey(androidKeyCode: Int): Byte {
        return when (androidKeyCode) {
            KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT -> KEYBOARD_MODIFIER_SHIFT
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> KEYBOARD_MODIFIER_CTRL
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> KEYBOARD_MODIFIER_ALT
            KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> KEYBOARD_MODIFIER_META
            else -> 0.toByte()
        }
    }

    private fun pressKey(androidKeyCode: Int, modifierState: Byte = 0.toByte()) {
        val keyCode = translateKeyCode(androidKeyCode, 0)
        if (keyCode == 0.toShort()) {
            return
        }
        onExternalHostInputSent?.invoke()
        scope.launch {
            sendKeyboardInput(keyCode, KEYBOARD_KEY_DOWN, modifierState, 0.toByte())
            delay(16)
            sendKeyboardInput(keyCode, KEYBOARD_KEY_UP, 0.toByte(), 0.toByte())
        }
    }

    private fun pressKeys(vararg androidKeyCodes: Int) {
        val pairs = androidKeyCodes.map { it to translateKeyCode(it, 0) }
        if (pairs.any { it.second == 0.toShort() }) {
            return
        }
        onExternalHostInputSent?.invoke()
        scope.launch {
            var activeModifiers = 0
            pairs.forEach { (androidCode, keyCode) ->
                activeModifiers = activeModifiers or (modifierBitForAndroidKey(androidCode).toInt() and 0xFF)
                sendKeyboardInput(keyCode, KEYBOARD_KEY_DOWN, activeModifiers.toByte(), 0.toByte())
                delay(5)
            }
            delay(16)
            pairs.reversed().forEach { (androidCode, keyCode) ->
                activeModifiers = activeModifiers and (modifierBitForAndroidKey(androidCode).toInt() and 0xFF).inv()
                sendKeyboardInput(keyCode, KEYBOARD_KEY_UP, activeModifiers.toByte(), 0.toByte())
                delay(5)
            }
        }
    }

    private fun pressMouseKey(button: Byte) {
        onExternalHostInputSent?.invoke()
        scope.launch {
            mouseButtonDown(button)
            delay(16)
            mouseButtonUp(button)
        }
    }

    fun updateFloatButtonPerfOverlayAvoidance(overlayVisible: Boolean, overlayBottomPx: Int) {
        lastPerfOverlayVisible = overlayVisible
        lastPerfOverlayBottomPx = overlayBottomPx
        if (!::floatButton.isInitialized) return
        floatButton.post { positionFloatButtonAutomatically() }
    }

    private fun positionFloatButtonAutomatically() {
        if (!::floatButton.isInitialized || floatButtonDragListener.hasUserDragged) return
        val bounds = floatButtonDragListener.computeSafeBounds(floatButton)
        val gapPx = 8f * resources.displayMetrics.density
        if (lastPerfOverlayVisible && lastPerfOverlayBottomPx > 0) {
            val belowOverlayY = lastPerfOverlayBottomPx + gapPx
            if (belowOverlayY <= bounds.maxY) {
                floatButtonDragListener.setAutomaticPosition(floatButton, bounds.minX, belowOverlayY)
            } else {
                // If screen height is very short, move cleanly to the top-right safe corner
                floatButtonDragListener.setAutomaticPosition(floatButton, bounds.maxX, bounds.minY)
            }
        } else {
            floatButtonDragListener.setAutomaticPosition(floatButton, bounds.minX, bounds.minY)
        }
    }

    fun clampFloatButtonPosition() {
        if (!::floatButton.isInitialized) return
        floatButton.post {
            if (!floatButtonDragListener.hasUserDragged) {
                positionFloatButtonAutomatically()
            } else {
                floatButtonDragListener.clampToSafeBounds(floatButton)
            }
        }
    }

    private fun toggleOverflowMenu() {
        isShowOverflowMenu = !isShowOverflowMenu
        onOverflowMenuVisibilityChanged?.invoke(isShowOverflowMenu)
        val handler = customOverflowMenuHandler
        if (handler != null && handler.invoke(isShowOverflowMenu)) {
            overflowLayout.visibility = View.GONE
            floatButton.visibility = if (isShowOverflowMenu) View.GONE else View.VISIBLE
            return
        }
        overflowLayout.visibility = if (isShowOverflowMenu) View.VISIBLE else View.GONE
        floatButton.visibility = if (isShowOverflowMenu) View.GONE else View.VISIBLE
    }

    fun setFloatButtonVisibility(visibility: Int) {
        floatButton.visibility = visibility
    }

    override fun onDestroy() {
        super.onDestroy()
        kotlin.runCatching { scope.cancel() }
    }

    companion object {
        private const val TAG = "GameAttectActivity"

        const val KEYBOARD_KEY_DOWN: Byte = 0x03
        const val KEYBOARD_KEY_UP: Byte = 0x04

        const val KEYBOARD_MODIFIER_SHIFT: Byte = 0x01
        const val KEYBOARD_MODIFIER_CTRL: Byte = 0x02
        const val KEYBOARD_MODIFIER_ALT: Byte = 0x04
        const val KEYBOARD_MODIFIER_META: Byte = 0x08

        const val MOUSE_PRESS_EVENT: Byte = 0x07
        const val MOUSE_RELEASE_EVENT: Byte = 0x08

        const val MOUSE_BUTTON_LEFT: Byte = 0x01
        const val MOUSE_BUTTON_MIDDLE: Byte = 0x02
        const val MOUSE_BUTTON_RIGHT: Byte = 0x03
        const val MOUSE_BUTTON_X1: Byte = 0x04
        const val MOUSE_BUTTON_X2: Byte = 0x05

        const val ACTION_ESC = 1
        const val ACTION_WIN = 2
        const val ACTION_SYSTEM_MENU = 3
        const val ACTION_MIDDLE_MOUSE = 4
        const val ACTION_ONSCREEN_GAMEPAD = 5
        const val ACTION_TOUCHSCREEN_MODE = 6
        const val ACTION_TOUCHPAD_MODE = 7
        const val ACTION_TOGGLE_KEYBOARD = 8
        const val ACTION_EXIT_PROGRAM = 9
        const val ACTION_SCREENSHOT = 10
        const val ACTION_SCREENSHOT_WIN = 11
        const val ACTION_TASK_MANAGER = 12
        const val ACTION_EXPLORER = 13
        const val ACTION_COPY = 14
        const val ACTION_CUT = 15
        const val ACTION_PASTE = 16
        const val ACTION_SELECT_ALL = 17
        const val ACTION_SHOW_DESKTOP = 18
        const val ACTION_TASK_VIEW = 19
        const val ACTION_AUDIO_OUTPUT = 20
        const val ACTION_TOGGLE_SMART_KEYBOARD = 21
        const val ACTION_TOGGLE_REMOTE_MOUSE = 22
        const val ACTION_KEYBOARD_LAYOUT = 23
        const val ACTION_NVIDIA_OVERFLOW = 24
        const val ACTION_NVIDIA_SCREENSHOT = 25
        const val ACTION_NVIDIA_PHOTO_MODE = 26
        const val ACTION_NVIDIA_GAME_FILTER = 27
        const val ACTION_NVIDIA_INSTANT_REPLAY = 28
        const val ACTION_NVIDIA_RECORD = 29
        const val ACTION_VIDEO_UPSCALER = 30
    }
}
