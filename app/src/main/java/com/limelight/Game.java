package com.limelight;


import com.limelight.binding.PlatformBinding;
import com.limelight.binding.audio.SwitchableAudioRenderer;
import com.limelight.binding.input.ControllerHandler;
import com.limelight.binding.input.HostInputDispatcher;
import com.limelight.binding.input.HostKeyboardLayoutTranslator;
import com.limelight.binding.input.KeyboardTranslator;
import com.limelight.binding.input.MouseSpeedScaler;
import com.limelight.binding.input.StreamInputConnection;
import com.limelight.binding.input.capture.InputCaptureManager;
import com.limelight.binding.input.capture.InputCaptureProvider;
import com.limelight.binding.input.touch.AbsoluteTouchContext;
import com.limelight.binding.input.touch.RelativeTouchContext;
import com.limelight.binding.input.touch.ScrollMomentumController;
import com.limelight.binding.input.touch.StreamZoomController;
import com.limelight.binding.input.touch.TwoFingerGestureArbitrator;
import com.limelight.binding.input.driver.UsbDriverService;
import com.limelight.binding.input.evdev.EvdevListener;
import com.limelight.binding.input.touch.TouchContext;
import com.limelight.binding.input.virtual_controller.VirtualController;
import com.limelight.binding.video.AsyncMediaCodecDecoderRenderer;
import com.limelight.binding.video.CrashListener;
import com.limelight.binding.video.MediaCodecDecoderRenderer;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.binding.video.PerfOverlayListener;
import com.limelight.binding.video.VulkanVideoBridge;
import com.limelight.binding.video.VulkanVideoConfig;
import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.NvConnectionListener;
import com.limelight.nvstream.StreamConfiguration;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.input.KeyboardPacket;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.GameGestures;
import com.limelight.ui.StreamView;
import com.limelight.utils.Dialog;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.SpinnerDialog;
import com.limelight.ui.glass.AttectGlassMenuHost;
import com.limelight.utils.UiHelper;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.PendingIntent;
import android.app.PictureInPictureParams;
import android.app.PictureInPictureUiState;
import android.app.RemoteAction;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.graphics.Point;
import android.graphics.Rect;
import android.graphics.drawable.Icon;
import android.hardware.input.InputManager;
import android.media.AudioManager;
import android.net.ConnectivityManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.preference.PreferenceManager;
import android.util.Log;
import android.util.Rational;
import android.util.SparseIntArray;
import android.view.Display;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.View;
import android.view.View.OnGenericMotionListener;
import android.view.View.OnSystemUiVisibilityChangeListener;
import android.view.View.OnTouchListener;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.view.inputmethod.InputMethodManager;
import android.widget.TextView;
import android.widget.Toast;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.ByteArrayInputStream;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import kotlin.Unit;
import studio.attect.limelight.GameAttectActivity;
import studio.attect.limelight.ui.TouchDragListener;


public class Game extends GameAttectActivity implements SurfaceHolder.Callback,
        OnGenericMotionListener, OnTouchListener, NvConnectionListener, EvdevListener,
        OnSystemUiVisibilityChangeListener, GameGestures, StreamView.InputCallbacks,
        PerfOverlayListener, UsbDriverService.UsbDriverStateListener, View.OnKeyListener {
    private int lastButtonState = 0;

    // Only 2 touches are supported
    private final TouchContext[] touchContextMap = new TouchContext[2];
    private long threeFingerDownTime = 0;
    private final float[] touchScratchCoords = new float[2];
    private final float[] touchScratchContactArea = new float[2];
    private final float[] parentTouchScratch0 = new float[2];
    private final float[] parentTouchScratch1 = new float[2];
    private final float[] zoomLocalScratch = new float[2];
    private View backgroundTouchView;
    private TwoFingerGestureArbitrator twoFingerArbitrator;
    private final TwoFingerGestureArbitrator.MoveResult twoFingerMoveResult = new TwoFingerGestureArbitrator.MoveResult();
    private final StreamZoomController streamZoomController = new StreamZoomController();
    private ScrollMomentumController scrollMomentumController;

    private final MouseSpeedScaler physicalMouseScaler = new MouseSpeedScaler();
    private final MouseSpeedScaler evdevMouseScaler = new MouseSpeedScaler();

    private static final int STYLUS_DOWN_DEAD_ZONE_DELAY = 100;
    private static final int STYLUS_DOWN_DEAD_ZONE_RADIUS = 20;

    private static final int STYLUS_UP_DEAD_ZONE_DELAY = 150;
    private static final int STYLUS_UP_DEAD_ZONE_RADIUS = 50;

    private static final int THREE_FINGER_TAP_THRESHOLD = 300;

    private static final String ACTION_PIP_PLAY_PAUSE = "com.limelight.action.PIP_PLAY_PAUSE";
    private static final String ACTION_PIP_PREV_TRACK = "com.limelight.action.PIP_PREV_TRACK";
    private static final String ACTION_PIP_NEXT_TRACK = "com.limelight.action.PIP_NEXT_TRACK";
    private static final int PIP_REQUEST_PLAY_PAUSE = 1001;
    private static final int PIP_REQUEST_PREV_TRACK = 1002;
    private static final int PIP_REQUEST_NEXT_TRACK = 1003;
    private static final long PIP_KEY_RELEASE_DELAY_MS = 35L;

    private final Handler pipActionHandler = new Handler(Looper.getMainLooper());
    private boolean pipActionReceiverRegistered = false;
    private final BroadcastReceiver pipActionReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) {
                return;
            }
            if (!connected || conn == null) {
                return;
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !isInPictureInPictureMode()) {
                return;
            }

            switch (intent.getAction()) {
                case ACTION_PIP_PLAY_PAUSE:
                    sendPipMediaKey(KeyboardTranslator.VK_MEDIA_PLAY_PAUSE);
                    break;
                case ACTION_PIP_PREV_TRACK:
                    sendPipMediaKey(KeyboardTranslator.VK_MEDIA_PREV_TRACK);
                    break;
                case ACTION_PIP_NEXT_TRACK:
                    sendPipMediaKey(KeyboardTranslator.VK_MEDIA_NEXT_TRACK);
                    break;
            }
        }
    };

    private ControllerHandler controllerHandler;
    private KeyboardTranslator keyboardTranslator;
    private VirtualController virtualController;

    private PreferenceConfiguration prefConfig;
    private SharedPreferences tombstonePrefs;

    private NvConnection conn;
    private SpinnerDialog spinner;
    private boolean displayedFailureDialog = false;
    private boolean connecting = false;
    private boolean connected = false;
    private boolean autoEnterPip = false;
    private boolean surfaceCreated = false;
    private boolean attemptedConnection = false;
    private int suppressPipRefCount = 0;
    private String pcName;
    private String appName;
    private NvApp app;
    private float desiredRefreshRate;

    private InputCaptureProvider inputCaptureProvider;
    private HostInputDispatcher hostInputDispatcher;
    private SwitchableAudioRenderer audioRenderer;
    private volatile boolean reconnectingForHostAudio = false;
    private int modifierFlags = 0;
    private short pendingVirtualAltVk = 0;
    private byte pendingVirtualAltModifiers = 0;
    private boolean discardedVirtualAlt = false;
    private final SparseIntArray syntheticChordModifiers = new SparseIntArray();
    private static final class SentKeyRecord {
        final short vkCode;
        final boolean syntheticShiftPressed;
        final boolean physicalShiftSuppressed;
        final boolean sentAsUtf8;
        final byte flags;

        SentKeyRecord(short vkCode, boolean syntheticShiftPressed, boolean physicalShiftSuppressed,
                      boolean sentAsUtf8, byte flags) {
            this.vkCode = vkCode;
            this.syntheticShiftPressed = syntheticShiftPressed;
            this.physicalShiftSuppressed = physicalShiftSuppressed;
            this.sentAsUtf8 = sentAsUtf8;
            this.flags = flags;
        }
    }
    private final android.util.SparseArray<SentKeyRecord> activeHostKeys = new android.util.SparseArray<>();
    private boolean grabbedInput = true;
    private boolean lastImeVisible = false;
    private boolean cursorVisible = false;
    private boolean waitingForAllModifiersUp = false;
    private int specialKeyCode = KeyEvent.KEYCODE_UNKNOWN;
    private StreamView streamView;
    private long lastAbsTouchUpTime = 0;
    private long lastAbsTouchDownTime = 0;
    private float lastAbsTouchUpX, lastAbsTouchUpY;
    private float lastAbsTouchDownX, lastAbsTouchDownY;

    private final Handler nativeTouchHandler = new Handler(Looper.getMainLooper());
    private boolean nativeTouchLongPressFired = false;
    private int nativeTouchDownX = 0;
    private int nativeTouchDownY = 0;
    private int nativeTouchPointerId = -1;
    private static final int NATIVE_LONG_PRESS_DISTANCE_THRESHOLD = 30;

    private final Runnable nativeLongPressRunnable = new Runnable() {
        @Override
        public void run() {
            nativeTouchLongPressFired = true;
            if (conn != null) {
                // Cancel the ongoing touch on the host side
                conn.sendTouchEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0, 0, 0, 0, 0, 0, MoonBridge.LI_ROT_UNKNOWN);

                // Move mouse to the clamped long press coordinates
                if (streamView != null && streamView.getWidth() > 0 && streamView.getHeight() > 0) {
                    int clampedX = Math.max(0, Math.min(nativeTouchDownX, streamView.getWidth()));
                    int clampedY = Math.max(0, Math.min(nativeTouchDownY, streamView.getHeight()));
                    conn.sendMousePosition((short) clampedX, (short) clampedY, (short) streamView.getWidth(), (short) streamView.getHeight());
                }

                // Send right click
                conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
                conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
            }
        }
    };

    private boolean isHidingOverlays;
    private TextView notificationOverlayView;
    private int requestedNotificationOverlayVisibility = View.GONE;
    private TextView performanceOverlayView;
    private AttectGlassMenuHost attectGlassMenuHost;

    private MediaCodecDecoderRenderer decoderRenderer;
    private VulkanVideoBridge vulkanVideoBridge;
    private boolean willStreamHdr = false;
    private boolean reportedCrash;

    private WifiManager.WifiLock highPerfWifiLock;
    private WifiManager.WifiLock lowLatencyWifiLock;

    private boolean connectedToUsbDriverService = false;
    private ServiceConnection usbDriverServiceConnection = new ServiceConnection() {
        @Override
        public void onServiceConnected(ComponentName componentName, IBinder iBinder) {
            UsbDriverService.UsbDriverBinder binder = (UsbDriverService.UsbDriverBinder) iBinder;
            binder.setListener(controllerHandler);
            binder.setStateListener(Game.this);
            binder.start();
            connectedToUsbDriverService = true;
        }

        @Override
        public void onServiceDisconnected(ComponentName componentName) {
            connectedToUsbDriverService = false;
        }
    };

    public static final String EXTRA_HOST = "Host";
    public static final String EXTRA_PORT = "Port";
    public static final String EXTRA_HTTPS_PORT = "HttpsPort";
    public static final String EXTRA_APP_NAME = "AppName";
    public static final String EXTRA_APP_ID = "AppId";
    public static final String EXTRA_UNIQUEID = "UniqueId";
    public static final String EXTRA_PC_UUID = "UUID";
    public static final String EXTRA_PC_NAME = "PcName";
    public static final String EXTRA_APP_HDR = "HDR";
    public static final String EXTRA_SERVER_CERT = "ServerCert";
    public static final String EXTRA_PREFER_HTTPS = "PreferHttps";


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        UiHelper.setLocale(this);

        // We don't want a title bar
        requestWindowFeature(Window.FEATURE_NO_TITLE);

        // Full-screen
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);

        // If we're going to use immersive mode, we want to have
        // the entire screen
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);

        getWindow().addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);

        // Request minimal display post-processing (ALLM / Game Mode) on Android 11+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            getWindow().setPreferMinimalPostProcessing(true);
        }

        // Listen for UI visibility events
        getWindow().getDecorView().setOnSystemUiVisibilityChangeListener(this);

        // Change volume button behavior
        setVolumeControlStream(AudioManager.STREAM_MUSIC);

        // Inflate the content
        setContentView(R.layout.activity_game);

        // Start the spinner
        spinner = SpinnerDialog.displayDialog(this, getResources().getString(R.string.conn_establishing_title),
                getResources().getString(R.string.conn_establishing_msg), true);

        // Read the stream preferences
        prefConfig = PreferenceConfiguration.readPreferences(this);
        tombstonePrefs = Game.this.getSharedPreferences("DecoderTombstone", 0);
        registerPipActionReceiver();

        // Enter landscape unless we're on a square screen
        setPreferredOrientationForCurrentDisplay();

        if (prefConfig.stretchVideo || shouldIgnoreInsetsForResolution(prefConfig.width, prefConfig.height)) {
            // Allow the activity to layout under notches if the fill-screen option
            // was turned on by the user or it's a full-screen native resolution
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                getWindow().getAttributes().layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                getWindow().getAttributes().layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            }
        }

        // Listen for non-touch events on the game surface
        streamView = findViewById(R.id.surfaceView);
        streamView.setOnGenericMotionListener(this);
        streamView.setOnKeyListener(this);
        streamView.setInputCallbacks(this);

        // Always prevent the IME from panning or squashing the stream surface on Android 15/16+
        // and prevent auto-popping the IME when the stream starts on large screens.
        getWindow().setSoftInputMode(
                WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN |
                        WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING);

        if (prefConfig.smartKeyboard) {
            // Present the StreamView as a text field to the IME so glide typing,
            // suggestions and autocorrect work. Text edits are diffed into keystrokes.
            streamView.setImeTextMode(true, imeTextSink);
        } else {
            streamView.setImeTextMode(false, null);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Always listen for IME dismissal because Smart Keyboard can be toggled live mid-stream
            streamView.setOnApplyWindowInsetsListener((v, insets) -> {
                boolean imeVisible = insets.isVisible(WindowInsets.Type.ime());
                if (lastImeVisible && !imeVisible) {
                    streamView.resetImeTextBuffer();
                }
                lastImeVisible = imeVisible;
                return v.onApplyWindowInsets(insets);
            });
        }

        // Listen for touch events on the background touch view to enable trackpad mode
        // to work on areas outside of the StreamView itself. We use a separate View
        // for this rather than just handling it at the Activity level, because that
        // allows proper touch splitting, which the OSC relies upon.
        backgroundTouchView = findViewById(R.id.backgroundTouchView);
        backgroundTouchView.setOnTouchListener(this);
        View.OnLayoutChangeListener zoomLayoutListener = (v, l, t, r, b, ol, ot, or, ob) -> {
            if ((r - l) != (or - ol) || (b - t) != (ob - ot) || l != ol || t != ot) {
                streamZoomController.applyToView(streamView, backgroundTouchView);
            }
        };
        streamView.addOnLayoutChangeListener(zoomLayoutListener);
        backgroundTouchView.addOnLayoutChangeListener(zoomLayoutListener);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            // Request unbuffered input event dispatching for all input classes we handle here.
            // Without this, input events are buffered to be delivered in lock-step with VBlank,
            // artificially increasing input latency while streaming.
            streamView.requestUnbufferedDispatch(
                    InputDevice.SOURCE_CLASS_BUTTON | // Keyboards
                            InputDevice.SOURCE_CLASS_JOYSTICK | // Gamepads
                            InputDevice.SOURCE_CLASS_POINTER | // Touchscreens and mice (w/o pointer capture)
                            InputDevice.SOURCE_CLASS_POSITION | // Touchpads
                            InputDevice.SOURCE_CLASS_TRACKBALL // Mice (pointer capture)
            );
            backgroundTouchView.requestUnbufferedDispatch(
                    InputDevice.SOURCE_CLASS_BUTTON | // Keyboards
                            InputDevice.SOURCE_CLASS_JOYSTICK | // Gamepads
                            InputDevice.SOURCE_CLASS_POINTER | // Touchscreens and mice (w/o pointer capture)
                            InputDevice.SOURCE_CLASS_POSITION | // Touchpads
                            InputDevice.SOURCE_CLASS_TRACKBALL // Mice (pointer capture)
            );
        }

        notificationOverlayView = findViewById(R.id.notificationOverlay);

        performanceOverlayView = findViewById(R.id.performanceOverlay);
        if (UiHelper.isLiquidGlassEnabled(this)) {
            notificationOverlayView.setBackgroundResource(R.drawable.m3_glass_perf_overlay_bg);
            performanceOverlayView.setBackgroundResource(R.drawable.m3_glass_perf_overlay_bg);
        }
        performanceOverlayView.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
            if (bottom != oldBottom || top != oldTop) {
                syncFloatButtonWithPerfOverlay();
            }
        });

        inputCaptureProvider = InputCaptureManager.getInputCaptureProvider(this, this);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            streamView.setOnCapturedPointerListener(new View.OnCapturedPointerListener() {
                @Override
                public boolean onCapturedPointer(View view, MotionEvent motionEvent) {
                    return handleMotionEvent(view, motionEvent);
                }
            });
        }

        // Warn the user if they're on a metered connection
        ConnectivityManager connMgr = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (connMgr.isActiveNetworkMetered()) {
            displayTransientMessage(getResources().getString(R.string.conn_metered));
        }

        // Make sure Wi-Fi is fully powered up
        WifiManager wifiMgr = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        try {
            highPerfWifiLock = wifiMgr.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Moonlight High Perf Lock");
            highPerfWifiLock.setReferenceCounted(false);
            highPerfWifiLock.acquire();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                lowLatencyWifiLock = wifiMgr.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, "Moonlight Low Latency Lock");
                lowLatencyWifiLock.setReferenceCounted(false);
                lowLatencyWifiLock.acquire();
            }
        } catch (SecurityException e) {
            // Some Samsung Galaxy S10+/S10e devices throw a SecurityException from
            // WifiLock.acquire() even though we have android.permission.WAKE_LOCK in our manifest.
            e.printStackTrace();
        }

        appName = Game.this.getIntent().getStringExtra(EXTRA_APP_NAME);
        pcName = Game.this.getIntent().getStringExtra(EXTRA_PC_NAME);

        String host = Game.this.getIntent().getStringExtra(EXTRA_HOST);
        int port = Game.this.getIntent().getIntExtra(EXTRA_PORT, NvHTTP.DEFAULT_HTTP_PORT);
        int httpsPort = Game.this.getIntent().getIntExtra(EXTRA_HTTPS_PORT, 0); // 0 is treated as unknown
        int appId = Game.this.getIntent().getIntExtra(EXTRA_APP_ID, StreamConfiguration.INVALID_APP_ID);
        String uniqueId = Game.this.getIntent().getStringExtra(EXTRA_UNIQUEID);
        boolean appSupportsHdr = Game.this.getIntent().getBooleanExtra(EXTRA_APP_HDR, false);
        byte[] derCertData = Game.this.getIntent().getByteArrayExtra(EXTRA_SERVER_CERT);
        boolean preferHttps = Game.this.getIntent().getBooleanExtra(EXTRA_PREFER_HTTPS, false);

        app = new NvApp(appName != null ? appName : "app", appId, appSupportsHdr);

        X509Certificate serverCert = null;
        try {
            if (derCertData != null) {
                serverCert = (X509Certificate) CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(derCertData));
            }
        } catch (CertificateException e) {
            e.printStackTrace();
        }

        if (appId == StreamConfiguration.INVALID_APP_ID) {
            finish();
            return;
        }

        // Initialize the MediaCodec helper before creating the decoder
        GlPreferences glPrefs = GlPreferences.readPreferences(this);
        MediaCodecHelper.initialize(this, glPrefs.glRenderer);

        // Check if the user has enabled HDR
        this.willStreamHdr = false;
        if (prefConfig.enableHdr) {
            // Start our HDR checklist
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                Display display = UiHelper.getDisplay(this);
                Display.HdrCapabilities hdrCaps = display.getHdrCapabilities();

                // We must now ensure our display is compatible with HDR10
                if (hdrCaps != null) {
                    // getHdrCapabilities() returns null on Lenovo Lenovo Mirage Solo (vega), Android 8.0
                    for (int hdrType : hdrCaps.getSupportedHdrTypes()) {
                        if (hdrType == Display.HdrCapabilities.HDR_TYPE_HDR10) {
                            willStreamHdr = true;
                            break;
                        }
                    }
                }

                if (!willStreamHdr) {
                    // Nope, no HDR for us :(
                    Toast.makeText(this, "Display does not support HDR10", Toast.LENGTH_LONG).show();
                }
            } else {
                Toast.makeText(this, "HDR requires Android 7.0 or later", Toast.LENGTH_LONG).show();
            }
        }

        // Check if the user has enabled performance stats overlay
        if (prefConfig.enablePerfOverlay) {
            performanceOverlayView.setVisibility(View.VISIBLE);
        }
        syncFloatButtonWithPerfOverlay();

        int crashCount = tombstonePrefs.getInt("CrashCount", 0);
        CrashListener decoderCrashListener = new CrashListener() {
            @Override
            public void notifyCrash(Exception e) {
                // The MediaCodec instance is going down due to a crash
                // let's tell the user something when they open the app again

                // We must use commit because the app will crash when we return from this function
                tombstonePrefs.edit().putInt("CrashCount", tombstonePrefs.getInt("CrashCount", 0) + 1).commit();
                reportedCrash = true;
            }
        };

        if (prefConfig.enableAsyncVideoDecoder && crashCount == 0) {
            decoderRenderer = new AsyncMediaCodecDecoderRenderer(
                    this,
                    prefConfig,
                    decoderCrashListener,
                    crashCount,
                    connMgr.isActiveNetworkMetered(),
                    willStreamHdr,
                    glPrefs.glRenderer,
                    this);
        } else {
            if (prefConfig.enableAsyncVideoDecoder && crashCount > 0) {
                LimeLog.warning("Falling back to synchronous MediaCodecDecoderRenderer after previous crash (count=" + crashCount + ")");
            }
            decoderRenderer = new MediaCodecDecoderRenderer(
                    this,
                    prefConfig,
                    decoderCrashListener,
                    crashCount,
                    connMgr.isActiveNetworkMetered(),
                    willStreamHdr,
                    glPrefs.glRenderer,
                    this);
        }

        // Don't stream HDR if the decoder can't support it
        if (willStreamHdr && !decoderRenderer.isHevcMain10Hdr10Supported() && !decoderRenderer.isAv1Main10Supported()) {
            willStreamHdr = false;
            Toast.makeText(this, "Decoder does not support HDR10 profile", Toast.LENGTH_LONG).show();
        }

        // Display a message to the user if HEVC was forced on but we still didn't find a decoder
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_HEVC && !decoderRenderer.isHevcSupported()) {
            Toast.makeText(this, "No HEVC decoder found", Toast.LENGTH_LONG).show();
        }

        // Display a message to the user if AV1 was forced on but we still didn't find a decoder
        if (prefConfig.videoFormat == PreferenceConfiguration.FormatOption.FORCE_AV1 && !decoderRenderer.isAv1Supported()) {
            Toast.makeText(this, "No AV1 decoder found", Toast.LENGTH_LONG).show();
        }

        // H.264 is always supported
        int supportedVideoFormats = MoonBridge.VIDEO_FORMAT_H264;
        if (decoderRenderer.isHevcSupported()) {
            supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_H265;
            if (willStreamHdr && decoderRenderer.isHevcMain10Hdr10Supported()) {
                supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_H265_MAIN10;
            }
        }
        if (decoderRenderer.isAv1Supported()) {
            supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN8;
            if (willStreamHdr && decoderRenderer.isAv1Main10Supported()) {
                supportedVideoFormats |= MoonBridge.VIDEO_FORMAT_AV1_MAIN10;
            }
        }

        int gamepadMask = ControllerHandler.getAttachedControllerMask(this);
        if (!prefConfig.multiController) {
            // Always set gamepad 1 present for when multi-controller is
            // disabled for games that don't properly support detection
            // of gamepads removed and replugged at runtime.
            gamepadMask = 1;
        }
        if (prefConfig.onscreenController) {
            // If we're using OSC, always set at least gamepad 1.
            gamepadMask |= 1;
        }

        // Set to the optimal mode for streaming
        float displayRefreshRate = prepareDisplayForRendering();
        LimeLog.info("Display refresh rate: " + displayRefreshRate);

        // If the user requested frame pacing using a capped FPS, we will need to change our
        // desired FPS setting here in accordance with the active display refresh rate.
        int roundedRefreshRate = Math.round(displayRefreshRate);
        int chosenFrameRate = prefConfig.fps; 
        if (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS) {
            if (prefConfig.fps >= roundedRefreshRate) {
                if (prefConfig.fps > roundedRefreshRate + 3) {
                    // Use frame drops when rendering above the screen frame rate
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
                    LimeLog.info("Using drop mode for FPS > Hz");
                } else if (roundedRefreshRate <= 49) {
                    // Let's avoid clearly bogus refresh rates and fall back to legacy rendering
                    prefConfig.framePacing = PreferenceConfiguration.FRAME_PACING_BALANCED;
                    LimeLog.info("Bogus refresh rate: " + roundedRefreshRate);
                } else {
                    chosenFrameRate = roundedRefreshRate - 1;
                    LimeLog.info("Adjusting FPS target for screen to " + chosenFrameRate);
                }
            }
        }

        StreamConfiguration config = new StreamConfiguration.Builder()
                .setResolution(prefConfig.width, prefConfig.height)
                .setLaunchRefreshRate(prefConfig.fps)
                .setRefreshRate(chosenFrameRate)  
                .setApp(app)
                .setBitrate(prefConfig.bitrate)
                .setEnableSops(prefConfig.enableSops)
                .enableLocalAudioPlayback(prefConfig.playHostAudio)
                .setMaxPacketSize(1392)
                .setRemoteConfiguration(StreamConfiguration.STREAM_CFG_AUTO) // NvConnection will perform LAN and VPN detection
                .setSupportedVideoFormats(supportedVideoFormats)
                .setAttachedGamepadMask(gamepadMask)
                .setClientRefreshRateX100((int) (displayRefreshRate * 100))
                .setAudioConfiguration(prefConfig.audioConfiguration)
                .setColorSpace(decoderRenderer.getPreferredColorSpace())
                .setColorRange(decoderRenderer.getPreferredColorRange())
                .setPersistGamepadsAfterDisconnect(!prefConfig.multiController)
                .build();

        // Initialize the connection
        conn = new NvConnection(getApplicationContext(),
                new ComputerDetails.AddressTuple(host, port),
                httpsPort, uniqueId, config,
                PlatformBinding.getCryptoProvider(this), serverCert, preferHttps);
        hostInputDispatcher = new HostInputDispatcher(new HostInputDispatcher.Transport() {
            @Override
            public int sendKeyboardInput(short keyCode, byte keyAction, byte modifiers, byte flags) {
                NvConnection active = conn;
                return active != null ? active.sendKeyboardInput(keyCode, keyAction, modifiers, flags) : -2;
            }

            @Override
            public int sendUtf8Text(String text) {
                NvConnection active = conn;
                return active != null ? active.sendUtf8Text(text) : -2;
            }

            @Override
            public boolean isReady() {
                return conn != null && grabbedInput && !reconnectingForHostAudio;
            }
        }, prefConfig.snappyInput);
        controllerHandler = new ControllerHandler(this, conn, this, prefConfig);
        keyboardTranslator = new KeyboardTranslator();

        InputManager inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
        inputManager.registerInputDeviceListener(keyboardTranslator, null);

        twoFingerArbitrator = new TwoFingerGestureArbitrator(getResources().getDisplayMetrics().density);
        scrollMomentumController = new ScrollMomentumController(deltaUnits -> {
            if (conn != null) {
                conn.sendMouseHighResScroll(deltaUnits);
            }
        });
        conn.setCursorPositionListener((normX, normY) -> {
            if (prefConfig != null && prefConfig.touchscreenTrackpad && prefConfig.absoluteMouseMode && streamZoomController.isZoomed()) {
                if (Looper.myLooper() == Looper.getMainLooper()) {
                    streamZoomController.onAbsoluteCursorMoved(normX, normY);
                    streamZoomController.applyToView(streamView, backgroundTouchView);
                } else {
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed() &&
                                prefConfig != null && prefConfig.touchscreenTrackpad &&
                                prefConfig.absoluteMouseMode && streamZoomController.isZoomed()) {
                            streamZoomController.onAbsoluteCursorMoved(normX, normY);
                            streamZoomController.applyToView(streamView, backgroundTouchView);
                        }
                    });
                }
            }
        });

        // Initialize touch contexts
        rebuildTouchContexts();

        // create virtual onscreen controller
        virtualController = new VirtualController(controllerHandler,
                (FrameLayout) streamView.getParent(),
                this);
        virtualController.refreshLayout();
        if (prefConfig.onscreenController) {
            virtualController.show();
        } else {
            virtualController.hide();
        }

        if (prefConfig.usbDriver) {
            // Start the USB driver
            bindService(new Intent(this, UsbDriverService.class),
                    usbDriverServiceConnection, Service.BIND_AUTO_CREATE);
        }

        if (!decoderRenderer.isAvcSupported()) {
            if (spinner != null) {
                spinner.dismiss();
                spinner = null;
            }

            // If we can't find an AVC decoder, we can't proceed
            Dialog.displayDialog(this, getResources().getString(R.string.conn_error_title),
                    "This device or ROM doesn't support hardware accelerated H.264 playback.", true);
            return;
        }

        // Pre-warm Vulkan 1.1 AHB+YCbCr capability check off the UI thread when upscaling/effects are enabled
        if (!willStreamHdr &&
                Build.VERSION.SDK_INT >= VulkanVideoConfig.MIN_API_LEVEL &&
                VulkanVideoConfig.isPipelineRequested(prefConfig)) {
            VulkanVideoBridge.prewarmSupportAsync();
        }

        // The connection will be started when the surface gets created
        streamView.getHolder().addCallback(this);
        afterOnCreate(R.drawable.app_icon, () -> {
                    toggleKeyboard();
                    return Unit.INSTANCE;
                }, (enable) -> {
                    prefConfig.touchscreenTrackpad = enable;
                    rebuildTouchContexts();
                    syncAttectQuickSettingsState();
                    return Unit.INSTANCE;
                }, (keyCode, deviceId) -> keyboardTranslator.translate(keyCode, deviceId), (translatedKeyCode, keyDirection, modifierState, flags) -> {
                    sendHostKey(translatedKeyCode, keyDirection, modifierState, flags);
                    return Unit.INSTANCE;
                }, (button) -> {
                    conn.sendMouseButtonDown(button);
                    return Unit.INSTANCE;
                }, (button) -> {
                    conn.sendMouseButtonUp(button);
                    return Unit.INSTANCE;
                }, () -> {
                    if (virtualController.isShow()) {
                        virtualController.hide();
                        prefConfig.onscreenController = false;
                        controllerHandler.notifyOscVisibilityChanged(false);
                    } else {
                        virtualController.show();
                        prefConfig.onscreenController = true;
                        controllerHandler.notifyOscVisibilityChanged(true);
                    }
                    return Unit.INSTANCE;
                }
        );
        setNativeTouchEventMode(!prefConfig.touchscreenTrackpad);
        setOnExternalHostInputSent(() -> {
            if (streamView != null) {
                streamView.resetImeTextBuffer();
            }
            return Unit.INSTANCE;
        });
        setOnAudioOutputDialogRequested(() -> {
            showInStreamAudioOutputDialog();
            return Unit.INSTANCE;
        });
        setOnAudioOutputApplied((clientEnabled, hostEnabled) -> {
            applyInStreamAudioOutput(clientEnabled, hostEnabled);
            return Unit.INSTANCE;
        });
        setOnToggleSmartKeyboardRequested(() -> {
            toggleSmartKeyboardInStream();
            return Unit.INSTANCE;
        });
        setOnToggleRemoteMouseRequested(() -> {
            toggleRemoteMouseModeInStream();
            return Unit.INSTANCE;
        });
        setOnToggleTouchscreenModeRequested(() -> {
            toggleTouchscreenModeInStream();
            return Unit.INSTANCE;
        });
        setOnKeyboardLayoutDialogRequested(() -> {
            showInStreamKeyboardLayoutDialog();
            return Unit.INSTANCE;
        });
        setOnKeyboardLayoutSelected((layoutValue) -> {
            applyInStreamKeyboardLayout(layoutValue);
            return Unit.INSTANCE;
        });
        setOnVideoUpscalerDialogRequested(() -> {
            showInStreamVideoUpscalerDialog();
            return Unit.INSTANCE;
        });
        setOnVideoEffectsApplied((upscalerValue, sharpnessPercent, debanding, fakeHdr) -> {
            applyInStreamVideoEffects(upscalerValue, sharpnessPercent, debanding, fakeHdr);
            return Unit.INSTANCE;
        });
        setOnOverflowMenuVisibilityChanged((visible) -> {
            if (vulkanVideoBridge != null) {
                vulkanVideoBridge.setWarmupTier(Boolean.TRUE.equals(visible)
                        ? VulkanVideoBridge.WARMUP_TIER_MENU
                        : VulkanVideoBridge.WARMUP_TIER_IDLE);
            }
            return Unit.INSTANCE;
        });
        syncAttectQuickSettingsState();

        if (UiHelper.isLiquidGlassEnabled(this)) {
            applyAttectLiquidGlassStyle(prefConfig.glassSurfaceOpacity, prefConfig.glassHighlightIntensity);
            attectGlassMenuHost = AttectGlassMenuHost.attach(this);
        }

    }

    private void setPreferredOrientationForCurrentDisplay() {
        Display display = UiHelper.getDisplay(this);
        int landscapeOrientation = prefConfig.sensorLandscape
                ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                : ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE;

        // For semi-square displays, we use more complex logic to determine which orientation to use (if any)
        if (PreferenceConfiguration.isSquarishScreen(display)) {
            int desiredOrientation = Configuration.ORIENTATION_UNDEFINED;

            // OSC doesn't properly support portrait displays, so don't use it in portrait mode by default
            if (prefConfig.onscreenController) {
                desiredOrientation = Configuration.ORIENTATION_LANDSCAPE;
            }

            // For native resolution, we will lock the orientation to the one that matches the specified resolution
            if (PreferenceConfiguration.isNativeResolution(prefConfig.width, prefConfig.height)) {
                if (prefConfig.width > prefConfig.height) {
                    desiredOrientation = Configuration.ORIENTATION_LANDSCAPE;
                } else {
                    desiredOrientation = Configuration.ORIENTATION_PORTRAIT;
                }
            }

            if (desiredOrientation == Configuration.ORIENTATION_LANDSCAPE) {
                setRequestedOrientation(landscapeOrientation);
            } else if (desiredOrientation == Configuration.ORIENTATION_PORTRAIT) {
                setRequestedOrientation(prefConfig.sensorLandscape
                        ? ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                        : ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT);
            } else {
                // If we don't have a reason to lock to portrait or landscape, allow any orientation
                setRequestedOrientation(prefConfig.sensorLandscape
                        ? ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
                        : ActivityInfo.SCREEN_ORIENTATION_FULL_USER);
            }
        } else {
            // For regular displays, we always request landscape
            setRequestedOrientation(landscapeOrientation);
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // Set requested orientation for possible new screen size
        setPreferredOrientationForCurrentDisplay();

        if (controllerHandler != null) {
            controllerHandler.updateDisplayRotation();
        }

        if (virtualController != null) {
            boolean wasVisible = virtualController.isShow();
            virtualController.refreshLayout();
            if (wasVisible) {
                virtualController.show();
            } else {
                virtualController.hide();
            }
        }
    }

    private boolean hasPipMediaActions() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || prefConfig == null || !prefConfig.enablePip) {
            return false;
        }
        return PreferenceConfiguration.PIP_CONTROLS_PLAY_PAUSE.equals(prefConfig.pipControls)
                || PreferenceConfiguration.PIP_CONTROLS_TRACK.equals(prefConfig.pipControls);
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerPipActionReceiver() {
        if (pipActionReceiverRegistered || !hasPipMediaActions()) {
            return;
        }

        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_PIP_PLAY_PAUSE);
        filter.addAction(ACTION_PIP_PREV_TRACK);
        filter.addAction(ACTION_PIP_NEXT_TRACK);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(pipActionReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(pipActionReceiver, filter);
        }
        pipActionReceiverRegistered = true;
    }

    private void unregisterPipActionReceiver() {
        pipActionHandler.removeCallbacksAndMessages(null);
        if (pipActionReceiverRegistered) {
            try {
                unregisterReceiver(pipActionReceiver);
            } catch (IllegalArgumentException ignored) {
            }
            pipActionReceiverRegistered = false;
        }
    }

    private void sendPipMediaKey(int vkCode) {
        final NvConnection activeConn = conn;
        if (!connected || activeConn == null) {
            return;
        }

        final short gfeKeyCode = KeyboardTranslator.toGfeKeyCode(vkCode);
        // Media keys must not be treated as US-layout normalized keys: Sunshine would turn
        // them into non-extended scancodes (typing Q/G/P instead of controlling media).
        // Sunshine v2026.914 and older also needs "Always Send Scancodes" disabled.
        activeConn.sendKeyboardInput(gfeKeyCode, KeyboardPacket.KEY_DOWN, (byte) 0,
                MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        pipActionHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (connected && conn == activeConn) {
                    activeConn.sendKeyboardInput(gfeKeyCode, KeyboardPacket.KEY_UP, (byte) 0,
                            MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
                }
            }
        }, PIP_KEY_RELEASE_DELAY_MS);
    }

    @TargetApi(Build.VERSION_CODES.O)
    private RemoteAction buildPipRemoteAction(int iconResId, int labelResId, String action, int requestCode) {
        Intent intent = new Intent(action);
        intent.setPackage(getPackageName());

        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            flags |= PendingIntent.FLAG_IMMUTABLE;
        }

        PendingIntent pendingIntent = PendingIntent.getBroadcast(this, requestCode, intent, flags);
        String label = getString(labelResId);
        return new RemoteAction(
                Icon.createWithResource(this, iconResId),
                label,
                label,
                pendingIntent);
    }

    @TargetApi(Build.VERSION_CODES.O)
    private List<RemoteAction> buildPipActions() {
        if (!hasPipMediaActions()) {
            return Collections.emptyList();
        }

        int maxActions = getMaxNumPictureInPictureActions();
        if (maxActions <= 0) {
            return Collections.emptyList();
        }

        List<RemoteAction> actions = new ArrayList<>(3);
        if (PreferenceConfiguration.PIP_CONTROLS_TRACK.equals(prefConfig.pipControls) && maxActions >= 3) {
            actions.add(buildPipRemoteAction(
                    R.drawable.ic_pip_skip_previous,
                    R.string.pip_action_prev_track,
                    ACTION_PIP_PREV_TRACK,
                    PIP_REQUEST_PREV_TRACK));
            actions.add(buildPipRemoteAction(
                    R.drawable.ic_pip_play_pause,
                    R.string.pip_action_play_pause,
                    ACTION_PIP_PLAY_PAUSE,
                    PIP_REQUEST_PLAY_PAUSE));
            actions.add(buildPipRemoteAction(
                    R.drawable.ic_pip_skip_next,
                    R.string.pip_action_next_track,
                    ACTION_PIP_NEXT_TRACK,
                    PIP_REQUEST_NEXT_TRACK));
        } else {
            actions.add(buildPipRemoteAction(
                    R.drawable.ic_pip_play_pause,
                    R.string.pip_action_play_pause,
                    ACTION_PIP_PLAY_PAUSE,
                    PIP_REQUEST_PLAY_PAUSE));
        }

        return actions;
    }

    @TargetApi(Build.VERSION_CODES.O)
    private PictureInPictureParams getPictureInPictureParams(boolean autoEnter) {
        PictureInPictureParams.Builder builder =
                new PictureInPictureParams.Builder()
                        .setAspectRatio(new Rational(prefConfig.width, prefConfig.height))
                        .setSourceRectHint(new Rect(
                                streamView.getLeft(), streamView.getTop(),
                                streamView.getRight(), streamView.getBottom()))
                        .setActions(buildPipActions());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            builder.setAutoEnterEnabled(autoEnter);
            builder.setSeamlessResizeEnabled(true);
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (appName != null) {
                builder.setTitle(appName);
                if (pcName != null) {
                    builder.setSubtitle(pcName);
                }
            } else if (pcName != null) {
                builder.setTitle(pcName);
            }
        }

        return builder.build();
    }

    private void updatePipAutoEnter() {
        if (!prefConfig.enablePip || isFinishing() || isDestroyed()) {
            return;
        }

        boolean autoEnter = connected && suppressPipRefCount == 0;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                setPictureInPictureParams(getPictureInPictureParams(autoEnter));
            } catch (IllegalArgumentException ignored) {}
        } else {
            autoEnterPip = autoEnter;
        }
    }

    public void setMetaKeyCaptureState(boolean enabled) {
        // Android has native keyboard capture support starting in API 36.1
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA && Build.VERSION.SDK_INT_FULL >= Build.VERSION_CODES_FULL.BAKLAVA_1) {
            WindowManager.LayoutParams windowLayoutParams = getWindow().getAttributes();
            windowLayoutParams.setKeyboardCaptureEnabled(enabled);
            getWindow().setAttributes(windowLayoutParams);
        }
        else {
            // This uses custom APIs present on some Samsung devices to allow capture of
            // meta key events while streaming.
            try {
                Class<?> semWindowManager = Class.forName("com.samsung.android.view.SemWindowManager");
                Method getInstanceMethod = semWindowManager.getMethod("getInstance");
                Object manager = getInstanceMethod.invoke(null);

                if (manager != null) {
                    Class<?>[] parameterTypes = new Class<?>[2];
                    parameterTypes[0] = ComponentName.class;
                    parameterTypes[1] = boolean.class;
                    Method requestMetaKeyEventMethod = semWindowManager.getDeclaredMethod("requestMetaKeyEvent", parameterTypes);
                    requestMetaKeyEventMethod.invoke(manager, this.getComponentName(), enabled);
                }
                else {
                    LimeLog.warning("SemWindowManager.getInstance() returned null");
                }
            } catch (ClassNotFoundException ignored) {
            } catch (NoSuchMethodException e) {
                e.printStackTrace();
            } catch (InvocationTargetException e) {
                e.printStackTrace();
            } catch (IllegalAccessException e) {
                e.printStackTrace();
            }
        }
    }

    @Override
    public void onUserLeaveHint() {
        super.onUserLeaveHint();

        // PiP is only supported on Oreo and later, and we don't need to manually enter PiP on
        // Android S and later. On Android R, we will use onPictureInPictureRequested() instead.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            if (autoEnterPip) {
                try {
                    // This has thrown all sorts of weird exceptions on Samsung devices
                    // running Oreo. Just eat them and close gracefully on leave, rather
                    // than crashing.
                    enterPictureInPictureMode(getPictureInPictureParams(false));
                } catch (Exception e) {
                    e.printStackTrace();
                }
            }
        }
    }

    private void adjustUiStateForPip(boolean isPip) {
        if (isPip) {
            isHidingOverlays = true;
            streamZoomController.setPipTemporarilyUnzoomed(true);
            streamZoomController.applyToView(streamView, backgroundTouchView);
            setFloatButtonVisibility(View.GONE);
            if (streamView != null) {
                streamView.resetImeTextBuffer();
            }

            if (virtualController != null && virtualController.isShow()) {
                virtualController.hide();
            }

            if (performanceOverlayView != null) {
                performanceOverlayView.setVisibility(View.GONE);
            }
            if (notificationOverlayView != null) {
                notificationOverlayView.setVisibility(View.GONE);
            }

            // Disable sensors while in PiP mode
            if (controllerHandler != null) {
                controllerHandler.disableSensors();
            }

            // Update GameManager state to indicate we're in PiP (still gaming, but interruptible)
            UiHelper.notifyStreamEnteringPiP(this);
        }
        else {
            isHidingOverlays = false;
            streamZoomController.setPipTemporarilyUnzoomed(false);
            streamZoomController.applyToView(streamView, backgroundTouchView);
            setFloatButtonVisibility(View.VISIBLE);

            // Restore overlays to previous state when leaving PiP
            if (virtualController != null && prefConfig != null && prefConfig.onscreenController) {
                virtualController.show();
            }

            if (prefConfig != null && prefConfig.enablePerfOverlay && performanceOverlayView != null) {
                performanceOverlayView.setVisibility(View.VISIBLE);
            }
            syncFloatButtonWithPerfOverlay();

            if (notificationOverlayView != null) {
                notificationOverlayView.setVisibility(requestedNotificationOverlayVisibility);
            }

            // Enable sensors again after exiting PiP
            if (controllerHandler != null) {
                controllerHandler.enableSensors();
            }

            // Update GameManager state to indicate we're out of PiP (gaming, non-interruptible)
            UiHelper.notifyStreamExitingPiP(this);
        }
    }

    @Override
    public void onPictureInPictureUiStateChanged(PictureInPictureUiState pipState) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            if (pipState.isTransitioningToPip()) {
                adjustUiStateForPip(true);
            }
        }
    }

    @Override
    public void onPictureInPictureModeChanged(boolean isInPictureInPictureMode, Configuration newConfig) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig);
        adjustUiStateForPip(isInPictureInPictureMode);
    }

    @Override
    @TargetApi(Build.VERSION_CODES.R)
    public boolean onPictureInPictureRequested() {
        // Enter PiP when requested unless we're on Android 12 which supports auto-enter.
        if (autoEnterPip && Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            enterPictureInPictureMode(getPictureInPictureParams(false));
        }
        return true;
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);

        // We can't guarantee the state of modifiers keys which may have
        // lifted while focus was not on us. Clear the modifier state.
        releaseAllSyntheticModifiers();
        this.activeHostKeys.clear();
        this.modifierFlags = 0;
        this.pendingVirtualAltVk = 0;
        this.discardedVirtualAlt = false;
        if (!hasFocus) {
            nativeTouchHandler.removeCallbacks(nativeLongPressRunnable);
            nativeTouchLongPressFired = false;
        }

        if (!hasFocus && streamView != null) {
            streamView.resetImeTextBuffer();
        } else if (hasFocus && streamView != null && streamView.isImeTextModeEnabled()) {
            streamView.requestFocus();
        }

        // With Android native pointer capture, capture is lost when focus is lost,
        // so it must be requested again when focus is regained.
        inputCaptureProvider.onWindowFocusChanged(hasFocus);
    }

    private boolean isRefreshRateEqualMatch(float refreshRate) {
        return refreshRate >= prefConfig.fps - 0.5f &&
                refreshRate <= prefConfig.fps + 3.0f;
    }

    private boolean isRefreshRateGoodMatch(float refreshRate) {
        if (refreshRate < prefConfig.fps - 0.5f) {
            return false;
        }
        int roundedRefresh = Math.round(refreshRate);
        int nearestMultiple = Math.max(1, Math.round((float) roundedRefresh / prefConfig.fps)) * prefConfig.fps;
        return Math.abs(roundedRefresh - nearestMultiple) <= 3;
    }

    private boolean shouldIgnoreInsetsForResolution(int width, int height) {
        // Never ignore insets for non-native resolutions
        if (!PreferenceConfiguration.isNativeResolution(width, height)) {
            return false;
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display display = UiHelper.getDisplay(this);
            for (Display.Mode candidate : display.getSupportedModes()) {
                // Ignore insets if this is an exact match for the display resolution
                if ((width == candidate.getPhysicalWidth() && height == candidate.getPhysicalHeight()) ||
                        (height == candidate.getPhysicalWidth() && width == candidate.getPhysicalHeight())) {
                    return true;
                }
            }
        }

        return false;
    }

    private boolean mayReduceRefreshRate() {
        return prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_CAP_FPS ||
                prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS ||
                (prefConfig.framePacing == PreferenceConfiguration.FRAME_PACING_BALANCED && prefConfig.reduceRefreshRate);
    }

    private float prepareDisplayForRendering() {
        Display display = UiHelper.getDisplay(this);
        WindowManager.LayoutParams windowLayoutParams = getWindow().getAttributes();
        boolean isTvDevice = getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
                getPackageManager().hasSystemFeature(PackageManager.FEATURE_LEANBACK);
        boolean isExternalDisplay = display.getDisplayId() != Display.DEFAULT_DISPLAY;
        float displayRefreshRate;

        // On M, we can explicitly set the optimal display mode
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display.Mode bestMode = display.getMode();
            boolean isNativeResolutionStream = PreferenceConfiguration.isNativeResolution(prefConfig.width, prefConfig.height);
            boolean refreshRateIsGood = isRefreshRateGoodMatch(bestMode.getRefreshRate());
            boolean refreshRateIsEqual = isRefreshRateEqualMatch(bestMode.getRefreshRate());

            LimeLog.info("Current display mode: " + bestMode.getPhysicalWidth() + "x" +
                    bestMode.getPhysicalHeight() + "x" + bestMode.getRefreshRate());

            for (Display.Mode candidate : display.getSupportedModes()) {
                boolean refreshRateReduced = candidate.getRefreshRate() < bestMode.getRefreshRate();
                boolean resolutionReduced = candidate.getPhysicalWidth() < bestMode.getPhysicalWidth() ||
                        candidate.getPhysicalHeight() < bestMode.getPhysicalHeight();
                boolean resolutionFitsStream = candidate.getPhysicalWidth() >= prefConfig.width &&
                        candidate.getPhysicalHeight() >= prefConfig.height;

                LimeLog.info("Examining display mode: " + candidate.getPhysicalWidth() + "x" +
                        candidate.getPhysicalHeight() + "x" + candidate.getRefreshRate());

                if (candidate.getPhysicalWidth() > 4096 && prefConfig.width <= 4096) {
                    // Avoid resolutions options above 4K to be safe
                    continue;
                }

                // On non-4K streams, we force the resolution to never change unless it's above
                // 60 FPS, which may require a resolution reduction due to HDMI bandwidth limitations,
                // or it's a native resolution stream.
                if (prefConfig.width < 3840 && prefConfig.fps <= 60 && !isNativeResolutionStream) {
                    if (display.getMode().getPhysicalWidth() != candidate.getPhysicalWidth() ||
                            display.getMode().getPhysicalHeight() != candidate.getPhysicalHeight()) {
                        continue;
                    }
                }

                // Make sure the resolution doesn't regress unless if it's over 60 FPS
                // where we may need to reduce resolution to achieve the desired refresh rate.
                if (resolutionReduced && !(prefConfig.fps > 60 && resolutionFitsStream)) {
                    continue;
                }

                if (mayReduceRefreshRate() && refreshRateIsEqual && !isRefreshRateEqualMatch(candidate.getRefreshRate())) {
                    // If we had an equal refresh rate and this one is not, skip it. In min latency
                    // mode, we want to always prefer the highest frame rate even though it may cause
                    // microstuttering.
                    continue;
                } else if (refreshRateIsGood) {
                    // We've already got a good match, so if this one isn't also good, it's not
                    // worth considering at all.
                    if (!isRefreshRateGoodMatch(candidate.getRefreshRate())) {
                        continue;
                    }

                    if (mayReduceRefreshRate()) {
                        // User asked for the lowest possible refresh rate, so don't raise it if we
                        // have a good match already
                        if (candidate.getRefreshRate() > bestMode.getRefreshRate()) {
                            continue;
                        }
                    } else {
                        // User asked for the highest possible refresh rate, so don't reduce it if we
                        // have a good match already
                        if (refreshRateReduced) {
                            continue;
                        }
                    }
                } else if (!isRefreshRateGoodMatch(candidate.getRefreshRate())) {
                    // We didn't have a good match and this match isn't good either, so just don't
                    // reduce the refresh rate.
                    if (refreshRateReduced) {
                        continue;
                    }
                } else {
                    // We didn't have a good match and this match is good. Prefer this refresh rate
                    // even if it reduces the refresh rate. Lowering the refresh rate can be beneficial
                    // when streaming a 60 FPS stream on a 90 Hz device. We want to select 60 Hz to
                    // match the frame rate even if the active display mode is 90 Hz.
                }

                bestMode = candidate;
                refreshRateIsGood = isRefreshRateGoodMatch(candidate.getRefreshRate());
                refreshRateIsEqual = isRefreshRateEqualMatch(candidate.getRefreshRate());
            }

            LimeLog.info("Best display mode: " + bestMode.getPhysicalWidth() + "x" +
                    bestMode.getPhysicalHeight() + "x" + bestMode.getRefreshRate());

            // Only apply new window layout parameters if we've actually changed the display mode
            if (display.getMode().getModeId() != bestMode.getModeId()) {
                // If we only changed refresh rate and we're on an OS that supports Surface.setFrameRate()
                // use that instead of using preferredDisplayModeId to avoid the possibility of triggering
                // bugs that can cause the system to switch from 4K60 to 4K24 on Chromecast 4K.
                // On non-TV external high-refresh displays (USB-C / HDMI monitors), still apply
                // preferredDisplayModeId so the display isn't clamped at 60 Hz when setFrameRate() is ignored.
                if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
                        display.getMode().getPhysicalWidth() != bestMode.getPhysicalWidth() ||
                        display.getMode().getPhysicalHeight() != bestMode.getPhysicalHeight() ||
                        (isExternalDisplay && !isTvDevice)) {
                    // Apply the display mode change
                    windowLayoutParams.preferredDisplayModeId = bestMode.getModeId();
                    getWindow().setAttributes(windowLayoutParams);
                } else {
                    LimeLog.info("Using setFrameRate() instead of preferredDisplayModeId due to matching resolution");
                }
            } else {
                LimeLog.info("Current display mode is already the best display mode");
            }

            displayRefreshRate = bestMode.getRefreshRate();
        }
        // On L, we can at least tell the OS that we want a refresh rate
        else {
            float bestRefreshRate = display.getRefreshRate();
            for (float candidate : display.getSupportedRefreshRates()) {
                LimeLog.info("Examining refresh rate: " + candidate);

                if (candidate > bestRefreshRate) {
                    // Ensure the frame rate stays around 60 Hz for <= 60 FPS streams
                    if (prefConfig.fps <= 60) {
                        if (candidate >= 63) {
                            continue;
                        }
                    }

                    bestRefreshRate = candidate;
                }
            }

            LimeLog.info("Selected refresh rate: " + bestRefreshRate);
            windowLayoutParams.preferredRefreshRate = bestRefreshRate;
            displayRefreshRate = bestRefreshRate;

            // Apply the refresh rate change
            getWindow().setAttributes(windowLayoutParams);
        }

        // Until Marshmallow, we can't ask for a 4K display mode, so we'll
        // need to hint the OS to provide one.
        boolean aspectRatioMatch = false;
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
            // We'll calculate whether we need to scale by aspect ratio. If not, we'll use
            // setFixedSize so we can handle 4K properly. The only known devices that have
            // >= 4K screens have exactly 4K screens, so we'll be able to hit this good path
            // on these devices. On Marshmallow, we can start changing to 4K manually but no
            // 4K devices run 6.0 at the moment.
            Point screenSize = new Point(0, 0);
            display.getSize(screenSize);

            double screenAspectRatio = ((double) screenSize.y) / screenSize.x;
            double streamAspectRatio = ((double) prefConfig.height) / prefConfig.width;
            if (Math.abs(screenAspectRatio - streamAspectRatio) < 0.001) {
                LimeLog.info("Stream has compatible aspect ratio with output display");
                aspectRatioMatch = true;
            }
        }

        boolean vulkanRequested = !willStreamHdr
                && Build.VERSION.SDK_INT >= VulkanVideoConfig.MIN_API_LEVEL
                && VulkanVideoConfig.isPipelineRequested(prefConfig);
        if ((prefConfig.stretchVideo || aspectRatioMatch) && !vulkanRequested) {
            // Set the surface to the size of the video
            streamView.getHolder().setFixedSize(prefConfig.width, prefConfig.height);
        } else if (!prefConfig.stretchVideo) {
            // Set the surface to scale based on the aspect ratio of the stream
            streamView.setDesiredAspectRatio((double) prefConfig.width / (double) prefConfig.height);
        }

        // Set the desired refresh rate that will get passed into setFrameRate() later
        desiredRefreshRate = displayRefreshRate;

        PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
        boolean isPowerSaveMode = powerManager != null && powerManager.isPowerSaveMode();

        if (isTvDevice) {
            // TVs may take a few moments to switch refresh rates, and we can probably assume
            // it will be eventually activated.
            // TODO: Improve this
            return displayRefreshRate;
        } else if (!isPowerSaveMode && (isExternalDisplay || Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)) {
            // On external high-refresh displays and Android 12+ LTPO displays where Surface.setFrameRate()
            // will switch the refresh rate on surfaceCreated(), don't clamp to the pre-switch idle Hz.
            return displayRefreshRate;
        } else {
            // Use the lower of the current refresh rate and the selected refresh rate.
            // The preferred refresh rate may not actually be applied (ex: Battery Saver mode).
            return Math.min(UiHelper.getDisplay(this).getRefreshRate(), displayRefreshRate);
        }
    }

    @SuppressLint("InlinedApi")
    private final Runnable hideSystemUi = new Runnable() {
        @Override
        public void run() {
            // TODO: Do we want to use WindowInsetsController here on R+ instead of
            // SYSTEM_UI_FLAG_IMMERSIVE_STICKY? They seem to do the same thing as of S...

            // In multi-window mode on N+, we need to drop our layout flags or we'll
            // be drawing underneath the system UI.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInMultiWindowMode()) {
                Game.this.getWindow().getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
            } else {
                // Use immersive mode
                Game.this.getWindow().getDecorView().setSystemUiVisibility(
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE |
                                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
                                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                                View.SYSTEM_UI_FLAG_FULLSCREEN |
                                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            }
        }
    };

    private void hideSystemUi(int delay) {
        Handler h = getWindow().getDecorView().getHandler();
        if (h != null) {
            h.removeCallbacks(hideSystemUi);
            h.postDelayed(hideSystemUi, delay);
        }
    }

    @Override
    @TargetApi(Build.VERSION_CODES.N)
    public void onMultiWindowModeChanged(boolean isInMultiWindowMode) {
        super.onMultiWindowModeChanged(isInMultiWindowMode);

        // In multi-window, we don't want to use the full-screen layout
        // flag. It will cause us to collide with the system UI.
        // This function will also be called for PiP so we can cover
        // that case here too.
        if (isInMultiWindowMode) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            if (decoderRenderer != null) {
                decoderRenderer.notifyVideoBackground();
            }
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            if (decoderRenderer != null) {
                decoderRenderer.notifyVideoForeground();
            }
        }

        // Correct the system UI visibility flags
        hideSystemUi(50);
    }

    @Override
    protected void onDestroy() {
        if (scrollMomentumController != null) {
            scrollMomentumController.cancel();
        }
        if (twoFingerArbitrator != null) {
            twoFingerArbitrator.reset();
        }
        if (attectGlassMenuHost != null) {
            attectGlassMenuHost.dismissImmediate();
            attectGlassMenuHost = null;
        }
        super.onDestroy();

        if (controllerHandler != null) {
            controllerHandler.destroy();
        }
        if (keyboardTranslator != null) {
            InputManager inputManager = (InputManager) getSystemService(Context.INPUT_SERVICE);
            inputManager.unregisterInputDeviceListener(keyboardTranslator);
        }

        if (lowLatencyWifiLock != null) {
            try {
                if (lowLatencyWifiLock.isHeld()) {
                    lowLatencyWifiLock.release();
                }
            } catch (Throwable ignored) {
            }
        }
        if (highPerfWifiLock != null) {
            try {
                if (highPerfWifiLock.isHeld()) {
                    highPerfWifiLock.release();
                }
            } catch (Throwable ignored) {
            }
        }

        if (connectedToUsbDriverService) {
            // Unbind from the discovery service
            unbindService(usbDriverServiceConnection);
        }

        // Destroy the capture provider
        inputCaptureProvider.destroy();
        
        if (hostInputDispatcher != null) {
            hostInputDispatcher.shutdown();
            hostInputDispatcher = null;
        }
        if (vulkanVideoBridge != null) {
            vulkanVideoBridge.release();
            vulkanVideoBridge = null;
        }
        if (nativeTouchHandler != null) {
            nativeTouchHandler.removeCallbacksAndMessages(null);
        }
        unregisterPipActionReceiver();
    }

    @Override
    protected void onPause() {
        if (streamView != null) {
            streamView.resetImeTextBuffer();
        }
        nativeTouchHandler.removeCallbacks(nativeLongPressRunnable);
        nativeTouchLongPressFired = false;
        activeHostKeys.clear();
        releaseAllSyntheticModifiers();
        if (isFinishing()) {
            // Stop any further input device notifications before we lose focus (and pointer capture)
            if (controllerHandler != null) {
                controllerHandler.stop();
            }

            // Ungrab input to prevent further input device notifications
            setInputGrabState(false);
        }

        super.onPause();
    }

    @Override
    protected void onStop() {
        super.onStop();

        SpinnerDialog.closeDialogs(this);
        Dialog.closeDialogs();

        if (reconnectingForHostAudio) {
            return;
        }

        if (virtualController != null) {
            virtualController.hide();
        }

        if (conn != null) {
            int videoFormat = decoderRenderer.getActiveVideoFormat();

            displayedFailureDialog = true;
            stopConnection();

            if (prefConfig.enableLatencyToast) {
                int averageEndToEndLat = decoderRenderer.getAverageEndToEndLatency();
                int averageDecoderLat = decoderRenderer.getAverageDecoderLatency();
                String message = null;
                if (averageEndToEndLat > 0) {
                    message = getResources().getString(R.string.conn_client_latency) + " " + averageEndToEndLat + " ms";
                    if (averageDecoderLat > 0) {
                        message += " (" + getResources().getString(R.string.conn_client_latency_hw) + " " + averageDecoderLat + " ms)";
                    }
                } else if (averageDecoderLat > 0) {
                    message = getResources().getString(R.string.conn_hardware_latency) + " " + averageDecoderLat + " ms";
                }

                // Add the video codec to the post-stream toast
                if (message != null) {
                    message += " [";

                    if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H264) != 0) {
                        message += "H.264";
                    } else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_H265) != 0) {
                        message += "HEVC";
                    } else if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_AV1) != 0) {
                        message += "AV1";
                    } else {
                        message += "UNKNOWN";
                    }

                    if ((videoFormat & MoonBridge.VIDEO_FORMAT_MASK_10BIT) != 0) {
                        message += " HDR";
                    }

                    message += "]";
                }

                if (message != null) {
                    Toast.makeText(this, message, Toast.LENGTH_LONG).show();
                }
            }

            // Clear the tombstone count if we terminated normally
            if (!reportedCrash && tombstonePrefs.getInt("CrashCount", 0) != 0) {
                tombstonePrefs.edit()
                        .putInt("CrashCount", 0)
                        .putInt("LastNotifiedCrashCount", 0)
                        .apply();
            }
        }

        finish();
    }

    private void setInputGrabState(boolean grab) {
        // Grab/ungrab the mouse cursor
        if (grab && !isFinishing() && !isDestroyed()) {
            inputCaptureProvider.enableCapture();

            // Enabling capture may hide the cursor again, so
            // we will need to show it again.
            if (cursorVisible) {
                inputCaptureProvider.showCursor();
            }
        } else {
            inputCaptureProvider.disableCapture();
        }

        // Grab/ungrab system keyboard shortcuts
        setMetaKeyCaptureState(grab);

        grabbedInput = grab;
    }

    private final Runnable toggleGrab = new Runnable() {
        @Override
        public void run() {
            setInputGrabState(!grabbedInput);
        }
    };

    // Returns true if the key stroke was consumed
    private boolean handleSpecialKeys(int androidKeyCode, boolean down) {
        int modifierMask = 0;
        int nonModifierKeyCode = KeyEvent.KEYCODE_UNKNOWN;

        if (androidKeyCode == KeyEvent.KEYCODE_CTRL_LEFT ||
                androidKeyCode == KeyEvent.KEYCODE_CTRL_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_CTRL;
        } else if (androidKeyCode == KeyEvent.KEYCODE_SHIFT_LEFT ||
                androidKeyCode == KeyEvent.KEYCODE_SHIFT_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_SHIFT;
        } else if (androidKeyCode == KeyEvent.KEYCODE_ALT_LEFT ||
                androidKeyCode == KeyEvent.KEYCODE_ALT_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_ALT;
        } else if (androidKeyCode == KeyEvent.KEYCODE_META_LEFT ||
                androidKeyCode == KeyEvent.KEYCODE_META_RIGHT) {
            modifierMask = KeyboardPacket.MODIFIER_META;
        } else {
            nonModifierKeyCode = androidKeyCode;
        }

        if (down) {
            this.modifierFlags |= modifierMask;
        } else {
            this.modifierFlags &= ~modifierMask;
        }

        // Handle the special combos on the key up
        if (waitingForAllModifiersUp || specialKeyCode != KeyEvent.KEYCODE_UNKNOWN) {
            if (specialKeyCode == androidKeyCode) {
                // If this is a key up for the special key itself, eat that because the host never saw the original key down
                return true;
            } else if (modifierFlags != 0) {
                // While we're waiting for modifiers to come up, eat all key downs and allow all key ups to pass
                return down;
            } else {
                // When all modifiers are up, perform the special action
                switch (specialKeyCode) {
                    // Toggle input grab
                    case KeyEvent.KEYCODE_Z:
                        Handler h = getWindow().getDecorView().getHandler();
                        if (h != null) {
                            h.postDelayed(toggleGrab, 250);
                        }
                        break;

                    // Quit
                    case KeyEvent.KEYCODE_Q:
                        finish();
                        break;

                    // Toggle cursor visibility
                    case KeyEvent.KEYCODE_C:
                        if (!grabbedInput) {
                            inputCaptureProvider.enableCapture();
                            grabbedInput = true;
                        }
                        cursorVisible = !cursorVisible;
                        if (cursorVisible) {
                            inputCaptureProvider.showCursor();
                        } else {
                            inputCaptureProvider.hideCursor();
                        }
                        break;

                    default:
                        break;
                }

                // Reset special key state
                specialKeyCode = KeyEvent.KEYCODE_UNKNOWN;
                waitingForAllModifiersUp = false;
            }
        }
        // Check if Ctrl+Alt+Shift is down when a non-modifier key is pressed
        else if ((modifierFlags & (KeyboardPacket.MODIFIER_CTRL | KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT)) ==
                (KeyboardPacket.MODIFIER_CTRL | KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT) &&
                (down && nonModifierKeyCode != KeyEvent.KEYCODE_UNKNOWN)) {
            switch (androidKeyCode) {
                case KeyEvent.KEYCODE_Z:
                case KeyEvent.KEYCODE_Q:
                case KeyEvent.KEYCODE_C:
                    // Remember that a special key combo was activated, so we can consume all key
                    // events until the modifiers come up
                    specialKeyCode = androidKeyCode;
                    waitingForAllModifiersUp = true;
                    return true;

                default:
                    // This isn't a special combo that we consume on the client side
                    return false;
            }
        }

        // Not a special combo
        return false;
    }

    // We cannot simply use modifierFlags for all key event processing, because
    // some IMEs will not generate real key events for pressing Shift. Instead
    // they will simply send key events with isShiftPressed() returning true,
    // and we will need to send the modifier flag ourselves.
    private byte getModifierState(KeyEvent event) {
        // Start with the global modifier state to ensure we cover the case
        // detailed in https://github.com/moonlight-stream/moonlight-android/issues/840
        byte modifier = getModifierState();
        if (event.isShiftPressed()) {
            modifier |= KeyboardPacket.MODIFIER_SHIFT;
        }
        if (event.isCtrlPressed()) {
            modifier |= KeyboardPacket.MODIFIER_CTRL;
        }
        if (event.isAltPressed()) {
            modifier |= KeyboardPacket.MODIFIER_ALT;
        }
        if (event.isMetaPressed()) {
            modifier |= KeyboardPacket.MODIFIER_META;
        }
        return applyKeySpecificModifiers(event.getKeyCode(), modifier);
    }

    private byte getModifierState(int keyCode) {
        return applyKeySpecificModifiers(keyCode, getModifierState());
    }

    private byte applyKeySpecificModifiers(int keyCode, byte modifier) {
        if (keyCode == KeyEvent.KEYCODE_PLUS) {
            // The host protocol has a single US =/+ virtual key, so Android's semantic plus key needs Shift.
            modifier |= KeyboardPacket.MODIFIER_SHIFT;
        }
        return modifier;
    }

    private byte getModifierState() {
        return (byte) modifierFlags;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        return handleKeyDown(event) || super.onKeyDown(keyCode, event);
    }

    @Override
    public boolean handleKeyDown(KeyEvent event) {
        // Close Attect overflow menu / sub-pickers on Back instead of terminating the stream
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && isOverflowMenuVisible()) {
            if (event.getRepeatCount() == 0) {
                handleBackPressForOverflow();
            }
            return true;
        }

        // Pass-through virtual navigation keys
        if ((event.getFlags() & KeyEvent.FLAG_VIRTUAL_HARD_KEY) != 0) {
            return false;
        }

        // Handle a synthetic back button event that some Android OS versions
        // create as a result of a right-click. This event WILL repeat if
        // the right mouse button is held down, so we ignore those.
        int eventSource = event.getSource();
        if ((eventSource == InputDevice.SOURCE_MOUSE ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE) &&
                event.getKeyCode() == KeyEvent.KEYCODE_BACK) {

            // Send the right mouse button event if mouse back and forward
            // are disabled. If they are enabled, handleMotionEvent() will take
            // care of this.
            if (!prefConfig.mouseNavButtons) {
                if (conn != null) {
                    conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
                }
            }

            // Always return true, otherwise the back press will be propagated
            // up to the parent and finish the activity.
            return true;
        }

        boolean handled = false;

        if (ControllerHandler.isGameControllerDevice(event.getDevice())) {
            // Always try the controller handler first, unless it's an alphanumeric keyboard device.
            // Otherwise, controller handler will eat keyboard d-pad events.
            if (controllerHandler != null) {
                handled = controllerHandler.handleButtonDown(event);
            }
        }

        // Try the keyboard handler if it wasn't handled as a game controller
        if (!handled) {
            String hostLayout = HostKeyboardLayoutTranslator.resolveLayout(prefConfig.hostKeyboardLayout);
            int keyCode = event.getKeyCode();
            boolean isAltKey = keyCode == KeyEvent.KEYCODE_ALT_LEFT || keyCode == KeyEvent.KEYCODE_ALT_RIGHT;
            boolean isNonUsLayout = !"auto".equals(hostLayout) && !"en_US".equals(hostLayout);

            // Android's Virtual.kcm synthesizes KEYCODE_ALT_LEFT + KEYCODE_C for 'ç'/'Ç' on
            // non-US layouts when using legacy KeyEvent input. Instead of blindly swallowing all
            // virtual Alt events (which breaks real Alt+Tab / Alt+F4 / Alt+Key shortcuts from
            // NextBoard and other soft keyboards), defer virtual Alt KEY_DOWN until the next key:
            // if it's a synthetic non-ASCII translated char we discard Alt; otherwise we flush Alt
            // first so real Alt shortcuts and standalone Alt taps work everywhere.
            if (isNonUsLayout && event.getDeviceId() <= 0 && isAltKey &&
                    (streamView == null || !streamView.isImeTextModeEnabled())) {
                if (handleSpecialKeys(keyCode, true)) {
                    return true;
                }
                if (!grabbedInput) {
                    return false;
                }
                if (event.getRepeatCount() == 0) {
                    pendingVirtualAltVk = keyboardTranslator.translate(keyCode, event.getDeviceId());
                    pendingVirtualAltModifiers = getModifierState(event);
                    discardedVirtualAlt = false;
                }
                return true;
            }

            // Let this method take duplicate key down events
            if (handleSpecialKeys(keyCode, true)) {
                return true;
            }

            // Pass through keyboard input if we're not grabbing
            if (!grabbedInput) {
                return false;
            }

            int rawUnicode = event.getUnicodeChar();
            int unicodeChar = ((rawUnicode & KeyCharacterMap.COMBINING_ACCENT) == 0)
                    ? (rawUnicode & KeyCharacterMap.COMBINING_ACCENT_MASK)
                    : 0;

            HostKeyboardLayoutTranslator.TranslationResult override =
                    unicodeChar != 0 ? HostKeyboardLayoutTranslator.translate(hostLayout, unicodeChar) : null;

            // Detect Virtual.kcm's synthetic Alt+Letter producing a non-ASCII translated character
            boolean isSyntheticVirtualAltChar = event.getDeviceId() <= 0 &&
                    event.isAltPressed() &&
                    !event.isCtrlPressed() &&
                    !event.isMetaPressed() &&
                    unicodeChar > 0x7F &&
                    override != null;

            if (pendingVirtualAltVk != 0 && !isAltKey) {
                if (isSyntheticVirtualAltChar) {
                    // Drop the deferred synthetic Alt so Windows never sees a lone Alt tap
                    pendingVirtualAltVk = 0;
                    discardedVirtualAlt = true;
                } else {
                    flushPendingVirtualAltDown();
                }
            }

            // Never translate characters into host layout overrides when a real shortcut modifier
            // (Ctrl, Meta/Win, or non-synthetic Alt) is pressed: shortcuts like Win+I, Ctrl+I,
            // Alt+., Alt+C must pass through as raw VK chords with their modifiers intact.
            boolean hasShortcutModifier = event.isCtrlPressed() || event.isMetaPressed() ||
                    (event.isAltPressed() && !isSyntheticVirtualAltChar);

            int activeKeySlot = (event.getDeviceId() << 16) ^ (keyCode & 0xFFFF);

            if (!hasShortcutModifier && override != null) {
                // Eat repeat down events
                if (event.getRepeatCount() > 0) {
                    return true;
                }
                boolean hostShiftDown = (getModifierState(event) & KeyboardPacket.MODIFIER_SHIFT) != 0;
                if (override.sendAsUtf8) {
                    if (hostShiftDown) {
                        sendHostKey((short) 0x80A0, KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
                        sendHostKey((short) 0x80A1, KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
                    }
                    sendHostUtf8(new String(Character.toChars(unicodeChar)));
                    activeHostKeys.put(activeKeySlot, new SentKeyRecord((short) 0, false, hostShiftDown, true, (byte) 0));
                    return true;
                }
                boolean syntheticShiftPressed = false;
                boolean physicalShiftSuppressed = false;
                byte modifier = (byte) (getModifierState(event) & ~(KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT));
                if (override.requiresShift) {
                    modifier = (byte) (modifier | KeyboardPacket.MODIFIER_SHIFT);
                    if (!hostShiftDown) {
                        sendHostSyntheticShift(KeyboardPacket.KEY_DOWN, modifier);
                        syntheticShiftPressed = true;
                    }
                } else if (hostShiftDown) {
                    sendHostKey((short) 0x80A0, KeyboardPacket.KEY_UP, modifier, (byte) 0);
                    sendHostKey((short) 0x80A1, KeyboardPacket.KEY_UP, modifier, (byte) 0);
                    physicalShiftSuppressed = true;
                }
                short translatedVk = (short) (0x8000 | override.vkCode);
                sendHostKey(translatedVk, KeyboardPacket.KEY_DOWN, modifier, (byte) 0);
                activeHostKeys.put(activeKeySlot, new SentKeyRecord(translatedVk, syntheticShiftPressed, physicalShiftSuppressed, false, (byte) 0));
                return true;
            }

            // We'll send it as a raw key event if we have a key mapping, otherwise we'll send it
            // as UTF-8 text (if it's a printable character).
            short translated = keyboardTranslator.translate(keyCode, event.getDeviceId());
            if (translated == 0) {
                // Make sure it has a valid Unicode representation and it's not a dead character
                // (which we don't support). If those are true, we can send it as UTF-8 text.
                //
                // NB: We need to be sure this happens before the getRepeatCount() check because
                // UTF-8 events don't auto-repeat on the host side.
                if (unicodeChar != 0) {
                    sendHostUtf8(new String(Character.toChars(unicodeChar)));
                    return true;
                }

                return false;
            }

            // Eat repeat down events
            if (event.getRepeatCount() > 0) {
                return true;
            }

            // Many soft keyboards (Unexpected Keyboard, Hacker's Keyboard, FlorisBoard, Gboard,
            // NextBoard's paste shortcut) send KeyEvents with META_CTRL_ON / META_ALT_ON /
            // META_META_ON / META_SHIFT_ON without separate modifier KEY_DOWN/KEY_UP events.
            // Sunshine requires explicit modifier KEY_DOWN packets on Windows, so synthesize any
            // missing modifiers before this key and release them on handleKeyUp.
            if (!KeyEvent.isModifierKey(keyCode)) {
                int eventMetaMods = extractEventMetaModifiers(event);
                if (isSyntheticVirtualAltChar) {
                    eventMetaMods &= ~KeyboardPacket.MODIFIER_ALT;
                }
                int missingMods = eventMetaMods & ~this.modifierFlags;
                if (missingMods != 0) {
                    pressSyntheticChordModifiers(keyCode, missingMods);
                }
            }

            byte kbeFlags = keyboardTranslator.hasNormalizedMapping(keyCode, event.getDeviceId()) ? (byte) 0 : MoonBridge.SS_KBE_FLAG_NON_NORMALIZED;
            sendHostKey(translated, KeyboardPacket.KEY_DOWN, getModifierState(event), kbeFlags);
            activeHostKeys.put(activeKeySlot, new SentKeyRecord(translated, false, false, false, kbeFlags));
        }

        return true;
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        return handleKeyUp(event) || super.onKeyUp(keyCode, event);
    }

    @Override
    public boolean handleKeyUp(KeyEvent event) {
        // Consume Back KEY_UP if it was closing the Attect menu
        if (event.getKeyCode() == KeyEvent.KEYCODE_BACK && isOverflowMenuVisible()) {
            return true;
        }

        // Pass-through virtual navigation keys
        if ((event.getFlags() & KeyEvent.FLAG_VIRTUAL_HARD_KEY) != 0) {
            return false;
        }

        // Handle a synthetic back button event that some Android OS versions
        // create as a result of a right-click.
        int eventSource = event.getSource();
        if ((eventSource == InputDevice.SOURCE_MOUSE ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE) &&
                event.getKeyCode() == KeyEvent.KEYCODE_BACK) {

            // Send the right mouse button event if mouse back and forward
            // are disabled. If they are enabled, handleMotionEvent() will take
            // care of this.
            if (!prefConfig.mouseNavButtons) {
                if (conn != null) {
                    conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
                }
            }

            // Always return true, otherwise the back press will be propagated
            // up to the parent and finish the activity.
            return true;
        }

        boolean handled = false;
        if (ControllerHandler.isGameControllerDevice(event.getDevice())) {
            // Always try the controller handler first, unless it's an alphanumeric keyboard device.
            // Otherwise, controller handler will eat keyboard d-pad events.
            if (controllerHandler != null) {
                handled = controllerHandler.handleButtonUp(event);
            }
        }

        // Try the keyboard handler if it wasn't handled as a game controller
        if (!handled) {
            String hostLayout = HostKeyboardLayoutTranslator.resolveLayout(prefConfig.hostKeyboardLayout);
            int keyCode = event.getKeyCode();
            boolean isAltKey = keyCode == KeyEvent.KEYCODE_ALT_LEFT || keyCode == KeyEvent.KEYCODE_ALT_RIGHT;
            boolean isNonUsLayout = !"auto".equals(hostLayout) && !"en_US".equals(hostLayout);

            if (isNonUsLayout && event.getDeviceId() <= 0 && isAltKey &&
                    (streamView == null || !streamView.isImeTextModeEnabled())) {
                if (handleSpecialKeys(keyCode, false)) {
                    pendingVirtualAltVk = 0;
                    discardedVirtualAlt = false;
                    return true;
                }
                if (!grabbedInput) {
                    pendingVirtualAltVk = 0;
                    discardedVirtualAlt = false;
                    return false;
                }
                if (discardedVirtualAlt) {
                    discardedVirtualAlt = false;
                    pendingVirtualAltVk = 0;
                    return true;
                }
                if (pendingVirtualAltVk != 0) {
                    // Standalone virtual Alt tap (no chord key followed)
                    short vk = pendingVirtualAltVk;
                    byte mod = pendingVirtualAltModifiers;
                    pendingVirtualAltVk = 0;
                    sendHostKey(vk, KeyboardPacket.KEY_DOWN, mod, MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
                    sendHostKey(vk, KeyboardPacket.KEY_UP, getModifierState(event), MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
                    return true;
                }
                // Otherwise Alt DOWN was already flushed for a chord; send normal KEY_UP below
            } else {
                if (handleSpecialKeys(keyCode, false)) {
                    return true;
                }
            }

            // Pass through keyboard input if we're not grabbing
            if (!grabbedInput) {
                return false;
            }

            // Release the EXACT VK/modifier state recorded on handleKeyDown so lifting Shift
            // before a character key on non-US layouts never leaves a repeating stuck key on the host.
            int activeKeySlot = (event.getDeviceId() << 16) ^ (keyCode & 0xFFFF);
            SentKeyRecord sentRecord = activeHostKeys.get(activeKeySlot);
            if (sentRecord != null) {
                activeHostKeys.delete(activeKeySlot);
                if (!sentRecord.sentAsUtf8 && sentRecord.vkCode != 0) {
                    byte modifier = getModifierState(event);
                    sendHostKey(sentRecord.vkCode, KeyboardPacket.KEY_UP, modifier, sentRecord.flags);
                    if (sentRecord.syntheticShiftPressed) {
                        sendHostSyntheticShift(KeyboardPacket.KEY_UP, (byte) (modifier & ~KeyboardPacket.MODIFIER_SHIFT));
                    }
                }
                if (sentRecord.physicalShiftSuppressed && event.isShiftPressed()) {
                    // Restore physical Shift if still held after releasing the shifted character
                    sendHostKey((short) 0x80A0, KeyboardPacket.KEY_DOWN, getModifierState(event), (byte) 0);
                }
                releaseSyntheticChordModifiers(keyCode);
                return true;
            }

            int rawUnicode = event.getUnicodeChar();
            int unicodeChar = ((rawUnicode & KeyCharacterMap.COMBINING_ACCENT) == 0)
                    ? (rawUnicode & KeyCharacterMap.COMBINING_ACCENT_MASK)
                    : 0;
            HostKeyboardLayoutTranslator.TranslationResult override =
                    unicodeChar != 0 ? HostKeyboardLayoutTranslator.translate(hostLayout, unicodeChar) : null;

            boolean isSyntheticVirtualAltChar = event.getDeviceId() <= 0 &&
                    event.isAltPressed() &&
                    !event.isCtrlPressed() &&
                    !event.isMetaPressed() &&
                    unicodeChar > 0x7F &&
                    override != null;
            boolean hasShortcutModifier = event.isCtrlPressed() || event.isMetaPressed() ||
                    (event.isAltPressed() && !isSyntheticVirtualAltChar);

            if (!hasShortcutModifier && override != null) {
                if (override.sendAsUtf8) {
                    return true;
                }
                boolean hostShiftDown = (getModifierState(event) & KeyboardPacket.MODIFIER_SHIFT) != 0;
                byte modifier = (byte) (getModifierState(event) & ~(KeyboardPacket.MODIFIER_ALT | KeyboardPacket.MODIFIER_SHIFT));
                if (override.requiresShift) {
                    modifier = (byte) (modifier | KeyboardPacket.MODIFIER_SHIFT);
                }
                short translatedVk = (short) (0x8000 | override.vkCode);
                sendHostKey(translatedVk, KeyboardPacket.KEY_UP, modifier, (byte) 0);
                if (override.requiresShift && !hostShiftDown) {
                    sendHostSyntheticShift(KeyboardPacket.KEY_UP,
                            (byte) (modifier & ~KeyboardPacket.MODIFIER_SHIFT));
                }
                return true;
            }

            short translated = keyboardTranslator.translate(keyCode, event.getDeviceId());
            if (translated == 0) {
                releaseSyntheticChordModifiers(keyCode);
                // If we sent this event as UTF-8 on key down, also report that it was handled
                // when we get the key up event for it.
                return unicodeChar != 0;
            }

            sendHostKey(translated, KeyboardPacket.KEY_UP, getModifierState(event),
                    keyboardTranslator.hasNormalizedMapping(keyCode, event.getDeviceId()) ? (byte) 0 : MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
            releaseSyntheticChordModifiers(keyCode);
        }

        return true;
    }

    private void flushPendingVirtualAltDown() {
        if (pendingVirtualAltVk != 0) {
            short vk = pendingVirtualAltVk;
            byte mod = pendingVirtualAltModifiers;
            pendingVirtualAltVk = 0;
            sendHostKey(vk, KeyboardPacket.KEY_DOWN, mod, MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }
    }

    private static int extractEventMetaModifiers(KeyEvent event) {
        int mods = 0;
        if (event.isCtrlPressed()) {
            mods |= KeyboardPacket.MODIFIER_CTRL;
        }
        if (event.isAltPressed()) {
            mods |= KeyboardPacket.MODIFIER_ALT;
        }
        if (event.isShiftPressed()) {
            mods |= KeyboardPacket.MODIFIER_SHIFT;
        }
        if (event.isMetaPressed()) {
            mods |= KeyboardPacket.MODIFIER_META;
        }
        return mods;
    }

    private void pressSyntheticChordModifiers(int keyCode, int missingMods) {
        int existing = syntheticChordModifiers.get(keyCode, 0);
        int toPress = missingMods & ~existing;
        if (toPress == 0) {
            return;
        }
        byte activeMods = (byte) (this.modifierFlags | existing);
        if ((toPress & KeyboardPacket.MODIFIER_CTRL) != 0) {
            activeMods |= KeyboardPacket.MODIFIER_CTRL;
            sendHostKey((short) 0x80A2, KeyboardPacket.KEY_DOWN, activeMods, MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }
        if ((toPress & KeyboardPacket.MODIFIER_ALT) != 0) {
            activeMods |= KeyboardPacket.MODIFIER_ALT;
            sendHostKey((short) 0x80A4, KeyboardPacket.KEY_DOWN, activeMods, MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }
        if ((toPress & KeyboardPacket.MODIFIER_SHIFT) != 0) {
            activeMods |= KeyboardPacket.MODIFIER_SHIFT;
            sendHostSyntheticShift(KeyboardPacket.KEY_DOWN, activeMods);
        }
        if ((toPress & KeyboardPacket.MODIFIER_META) != 0) {
            activeMods |= KeyboardPacket.MODIFIER_META;
            sendHostKey((short) 0x805B, KeyboardPacket.KEY_DOWN, activeMods, MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }
        syntheticChordModifiers.put(keyCode, existing | toPress);
    }

    private void releaseSyntheticChordModifiers(int keyCode) {
        int mods = syntheticChordModifiers.get(keyCode, 0);
        if (mods == 0) {
            return;
        }
        syntheticChordModifiers.delete(keyCode);
        releaseModifierBits(mods);
    }

    private void releaseAllSyntheticModifiers() {
        int combined = 0;
        for (int i = 0; i < syntheticChordModifiers.size(); i++) {
            combined |= syntheticChordModifiers.valueAt(i);
        }
        syntheticChordModifiers.clear();
        if (combined != 0 && conn != null) {
            releaseModifierBits(combined);
        }
    }

    private void releaseModifierBits(int mods) {
        byte remaining = (byte) (this.modifierFlags | mods);
        if ((mods & KeyboardPacket.MODIFIER_META) != 0) {
            remaining &= ~KeyboardPacket.MODIFIER_META;
            sendHostKey((short) 0x805B, KeyboardPacket.KEY_UP, remaining, MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }
        if ((mods & KeyboardPacket.MODIFIER_SHIFT) != 0) {
            remaining &= ~KeyboardPacket.MODIFIER_SHIFT;
            sendHostSyntheticShift(KeyboardPacket.KEY_UP, remaining);
        }
        if ((mods & KeyboardPacket.MODIFIER_ALT) != 0) {
            remaining &= ~KeyboardPacket.MODIFIER_ALT;
            sendHostKey((short) 0x80A4, KeyboardPacket.KEY_UP, remaining, MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }
        if ((mods & KeyboardPacket.MODIFIER_CTRL) != 0) {
            remaining &= ~KeyboardPacket.MODIFIER_CTRL;
            sendHostKey((short) 0x80A2, KeyboardPacket.KEY_UP, remaining, MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        }
    }

    private void sendHostKey(short keyCode, byte keyAction, byte modifiers, byte flags) {
        if (hostInputDispatcher != null) {
            hostInputDispatcher.enqueueKey(keyCode, keyAction, modifiers, flags);
        } else if (conn != null) {
            conn.sendKeyboardInput(keyCode, keyAction, modifiers, flags);
        }
    }

    private void sendHostSyntheticShift(byte keyAction, byte modifiers) {
        if (hostInputDispatcher != null) {
            hostInputDispatcher.enqueueSyntheticShift(keyAction, modifiers);
        } else if (conn != null) {
            conn.sendKeyboardInput((short) 0x80A0, keyAction, modifiers, (byte) 0);
        }
    }

    private void sendHostUtf8(String text) {
        if (hostInputDispatcher != null) {
            hostInputDispatcher.enqueueUtf8Text(text);
        } else if (conn != null) {
            conn.sendUtf8Text(text);
        }
    }

    @Override
    public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event) {
        return handleKeyMultiple(event) || super.onKeyMultiple(keyCode, repeatCount, event);
    }

    private boolean handleKeyMultiple(KeyEvent event) {
        // We can receive keys from a software keyboard that don't correspond to any existing
        // KEYCODE value. Android will give those to us as an ACTION_MULTIPLE KeyEvent.
        //
        // Despite the fact that the Android docs say this is unused since API level 29, these
        // events are still sent as of Android 13 for the above case.
        //
        // For other cases of ACTION_MULTIPLE, we will not report those as handled so hopefully
        // they will be passed to us again as regular singular key events.
        if (event.getKeyCode() != KeyEvent.KEYCODE_UNKNOWN || event.getCharacters() == null) {
            return false;
        }
        if (!grabbedInput) {
            return false;
        }

        sendTextToHost(event.getCharacters(), (byte) (getModifierState(event) & KeyboardPacket.MODIFIER_SHIFT));
        return true;
    }

    // Sends a string of characters to the host, honoring the configured host keyboard layout.
    // Characters that map to a virtual key are sent on the keyboard channel (which avoids the
    // 50ms flush sleep in LiSendUtf8TextEvent and stays strictly ordered with backspaces);
    // everything else is batched as UTF-8 text. All packets go through HostInputDispatcher
    // so arbitrarily large pastes (100,000+ chars) never overflow moonlight-common-c's queue.
    private void sendTextToHost(String chars, byte baseModifiers) {
        String hostLayout = HostKeyboardLayoutTranslator.resolveLayout(prefConfig.hostKeyboardLayout);

        boolean hostShiftDown = (baseModifiers & KeyboardPacket.MODIFIER_SHIFT) != 0;
        StringBuilder utf8Batch = null;

        for (int i = 0; i < chars.length(); ) {
            int c = chars.codePointAt(i);
            i += Character.charCount(c);

            HostKeyboardLayoutTranslator.TranslationResult override =
                    HostKeyboardLayoutTranslator.translate(hostLayout, c);

            if (override == null) {
                if (c >= 'a' && c <= 'z') {
                    override = new HostKeyboardLayoutTranslator.TranslationResult(
                            (short) ('A' + (c - 'a')), false);
                } else if (c >= 'A' && c <= 'Z') {
                    override = new HostKeyboardLayoutTranslator.TranslationResult(
                            (short) c, true);
                } else if (c >= '0' && c <= '9') {
                    override = new HostKeyboardLayoutTranslator.TranslationResult(
                            (short) c, false);
                } else if (c == ' ') {
                    override = new HostKeyboardLayoutTranslator.TranslationResult(
                            (short) 0x20, false);
                } else if (c == '\t') {
                    override = new HostKeyboardLayoutTranslator.TranslationResult(
                            (short) 0x09, false);
                }
            }

            if (override != null && !override.sendAsUtf8) {
                if (utf8Batch != null && utf8Batch.length() > 0) {
                    sendHostUtf8(utf8Batch.toString());
                    utf8Batch.setLength(0);
                }

                byte modifier = 0;
                if (override.requiresShift) {
                    modifier = KeyboardPacket.MODIFIER_SHIFT;
                    if (!hostShiftDown) {
                        sendHostSyntheticShift(KeyboardPacket.KEY_DOWN, modifier);
                    }
                } else if (hostShiftDown) {
                    sendHostKey((short) 0x80A0, KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
                    sendHostKey((short) 0x80A1, KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
                    hostShiftDown = false;
                }
                short translatedVk = (short) (0x8000 | override.vkCode);

                sendHostKey(translatedVk, KeyboardPacket.KEY_DOWN, modifier, (byte) 0);
                sendHostKey(translatedVk, KeyboardPacket.KEY_UP, modifier, (byte) 0);

                if (override.requiresShift && !hostShiftDown) {
                    sendHostSyntheticShift(KeyboardPacket.KEY_UP, (byte) 0);
                }
            } else {
                if (hostShiftDown) {
                    sendHostKey((short) 0x80A0, KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
                    sendHostKey((short) 0x80A1, KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
                    hostShiftDown = false;
                }
                if (utf8Batch == null) {
                    utf8Batch = new StringBuilder();
                }
                utf8Batch.appendCodePoint(c);
            }
        }

        if (utf8Batch != null && utf8Batch.length() > 0) {
            sendHostUtf8(utf8Batch.toString());
        }
    }

    // Presses and releases a Windows virtual key on the host
    private void tapHostVirtualKey(int vk, int count) {
        short keyMap = (short) (0x8000 | vk);
        for (int i = 0; i < count; i++) {
            sendHostKey(keyMap, KeyboardPacket.KEY_DOWN, (byte) 0, (byte) 0);
            sendHostKey(keyMap, KeyboardPacket.KEY_UP, (byte) 0, (byte) 0);
        }
    }

    private void sendCtrlChord(int vk) {
        short keyMap = (short) (0x8000 | vk);
        sendHostKey((short) 0x80A2, KeyboardPacket.KEY_DOWN, KeyboardPacket.MODIFIER_CTRL, MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        sendHostKey(keyMap, KeyboardPacket.KEY_DOWN, KeyboardPacket.MODIFIER_CTRL, MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        sendHostKey(keyMap, KeyboardPacket.KEY_UP, KeyboardPacket.MODIFIER_CTRL, MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
        sendHostKey((short) 0x80A2, KeyboardPacket.KEY_UP, (byte) 0, MoonBridge.SS_KBE_FLAG_NON_NORMALIZED);
    }

    // Receives text edits from the soft keyboard in smart keyboard mode
    private final StreamInputConnection.HostTextSink imeTextSink = new StreamInputConnection.HostTextSink() {
        private static final int VK_BACK = 0x08;
        private static final int VK_RETURN = 0x0D;
        private static final int VK_LEFT = 0x25;
        private static final int VK_RIGHT = 0x27;
        private static final int VK_DELETE = 0x2E;

        @Override
        public void sendText(String text) {
            if (conn != null && grabbedInput) {
                // Only pass live Shift so we know whether to release it; never leak Ctrl/Alt/Meta into text
                sendTextToHost(text, (byte) (getModifierState() & KeyboardPacket.MODIFIER_SHIFT));
            }
        }

        @Override
        public void sendBackspaces(int count) {
            if (conn != null && grabbedInput) {
                tapHostVirtualKey(VK_BACK, count);
            }
        }

        @Override
        public void sendForwardDeletes(int count) {
            if (conn != null && grabbedInput) {
                tapHostVirtualKey(VK_DELETE, count);
            }
        }

        @Override
        public void sendCursorMoves(int delta) {
            if (conn != null && grabbedInput && delta != 0) {
                tapHostVirtualKey(delta < 0 ? VK_LEFT : VK_RIGHT, Math.abs(delta));
            }
        }

        @Override
        public void sendEnter() {
            if (conn != null && grabbedInput) {
                tapHostVirtualKey(VK_RETURN, 1);
            }
        }

        @Override
        public boolean sendImeKeyEvent(KeyEvent event) {
            return onKey(streamView, event.getKeyCode(), event);
        }

        @Override
        public boolean sendContextMenuAction(int actionId) {
            if (conn == null || !grabbedInput) {
                return false;
            }
            if (actionId == android.R.id.selectAll) {
                sendCtrlChord('A');
                return true;
            } else if (actionId == android.R.id.cut) {
                sendCtrlChord('X');
                return true;
            } else if (actionId == android.R.id.copy) {
                sendCtrlChord('C');
                return true;
            } else if (actionId == android.R.id.paste || actionId == android.R.id.pasteAsPlainText) {
                sendCtrlChord('V');
                return true;
            } else if (actionId == android.R.id.undo) {
                sendCtrlChord('Z');
                return true;
            } else if (actionId == android.R.id.redo) {
                sendCtrlChord('Y');
                return true;
            }
            return false;
        }
    };

    // ---------------------------------------------------------------------------------------
    // Attect Floating Menu Quick Settings (persisted to SharedPreferences & live-applied)
    // ---------------------------------------------------------------------------------------

    private void syncAttectQuickSettingsState() {
        String audioShort;
        if (prefConfig.playClientAudio && prefConfig.playHostAudio) {
            audioShort = getString(R.string.audio_output_both);
        } else if (prefConfig.playClientAudio) {
            audioShort = getString(R.string.audio_output_client);
        } else if (prefConfig.playHostAudio) {
            audioShort = getString(R.string.audio_output_host);
        } else {
            audioShort = getString(R.string.audio_output_none);
        }
        // Keep the chip label crisp
        int parenIdx = audioShort.indexOf('(');
        if (parenIdx > 0) {
            audioShort = audioShort.substring(0, parenIdx).trim();
        }

        String layoutVal = prefConfig.hostKeyboardLayout != null ? prefConfig.hostKeyboardLayout : PreferenceConfiguration.DEFAULT_HOST_KEYBOARD_LAYOUT;
        String layoutShort;
        switch (layoutVal) {
            case "en_US": layoutShort = "US"; break;
            case "tr_TR": layoutShort = "TR"; break;
            case "de_DE": layoutShort = "DE"; break;
            case "fr_FR": layoutShort = "FR"; break;
            case "es_ES": layoutShort = "ES"; break;
            case "it_IT": layoutShort = "IT"; break;
            default: layoutShort = "Auto"; break;
        }

        String upscalerVal = prefConfig.videoUpscaler != null
                ? prefConfig.videoUpscaler
                : PreferenceConfiguration.DEFAULT_VIDEO_UPSCALER;
        String upscalerShort = VulkanVideoConfig.shortLabelForKey(upscalerVal);
        if (PreferenceConfiguration.VIDEO_UPSCALER_NONE.equals(upscalerVal)) {
            if (prefConfig.videoFakeHdr) {
                upscalerShort = "HDR";
            } else if (prefConfig.videoDebanding) {
                upscalerShort = "Deband";
            }
        }

        updateQuickSettingsState(new QuickSettingsState(
                prefConfig.smartKeyboard,
                prefConfig.absoluteMouseMode,
                !prefConfig.touchscreenTrackpad,
                prefConfig.playClientAudio,
                prefConfig.playHostAudio,
                audioShort,
                layoutVal,
                layoutShort,
                upscalerVal,
                upscalerShort,
                prefConfig.videoSharpness,
                prefConfig.videoDebanding,
                prefConfig.videoFakeHdr
        ));
    }

    private void rebuildTouchContexts() {
        for (int i = 0; i < touchContextMap.length; i++) {
            if (touchContextMap[i] != null) {
                touchContextMap[i].cancelTouch();
            }
            if (!prefConfig.touchscreenTrackpad) {
                touchContextMap[i] = new AbsoluteTouchContext(conn, i, streamView);
            } else {
                RelativeTouchContext rtc = new RelativeTouchContext(conn, i,
                        prefConfig.width, prefConfig.height,
                        streamView, prefConfig);
                rtc.setZoomScaleProvider(streamZoomController::getEffectiveScale);
                touchContextMap[i] = rtc;
            }
        }
    }

    private void toggleTouchscreenModeInStream() {
        boolean enableTouchscreen = prefConfig.touchscreenTrackpad;
        prefConfig.touchscreenTrackpad = !enableTouchscreen;
        setNativeTouchEventMode(enableTouchscreen);
        PreferenceManager.getDefaultSharedPreferences(this)
                .edit()
                .putBoolean(PreferenceConfiguration.TOUCHSCREEN_TRACKPAD_PREF_STRING, prefConfig.touchscreenTrackpad)
                .apply();
        if (twoFingerArbitrator != null) {
            twoFingerArbitrator.reset();
        }
        rebuildTouchContexts();
        syncAttectQuickSettingsState();
        Toast.makeText(this,
                getString(studio.attect.limelight.R.string.input_touchscreen_mode) + ": " + (enableTouchscreen ? "ON" : "OFF"),
                Toast.LENGTH_SHORT).show();
    }

    private void toggleSmartKeyboardInStream() {
        boolean enabled = !prefConfig.smartKeyboard;
        prefConfig.smartKeyboard = enabled;
        PreferenceManager.getDefaultSharedPreferences(this)
                .edit()
                .putBoolean(PreferenceConfiguration.SMART_KEYBOARD_PREF_STRING, enabled)
                .apply();
        if (streamView != null) {
            streamView.setImeTextMode(enabled, enabled ? imeTextSink : null);
        }
        syncAttectQuickSettingsState();
        Toast.makeText(this,
                getString(R.string.title_checkbox_smart_keyboard) + ": " + (enabled ? "ON" : "OFF"),
                Toast.LENGTH_SHORT).show();
    }

    private void toggleRemoteMouseModeInStream() {
        boolean enabled = !prefConfig.absoluteMouseMode;
        prefConfig.absoluteMouseMode = enabled;
        PreferenceManager.getDefaultSharedPreferences(this)
                .edit()
                .putBoolean(PreferenceConfiguration.ABSOLUTE_MOUSE_MODE_PREF_STRING, enabled)
                .apply();
        syncAttectQuickSettingsState();
        Toast.makeText(this,
                getString(R.string.title_checkbox_absolute_mouse_mode) + ": " + (enabled ? "ON" : "OFF"),
                Toast.LENGTH_SHORT).show();
    }

    private void showInStreamAudioOutputDialog() {
        final boolean[] checked = new boolean[] {
                prefConfig.playClientAudio,
                prefConfig.playHostAudio
        };
        final CharSequence[] labels = new CharSequence[] {
                getString(R.string.audio_output_client),
                getString(R.string.audio_output_host)
        };
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.title_audio_output)
                .setMultiChoiceItems(labels, checked, (dialog, which, isChecked) -> {
                    if (which >= 0 && which < checked.length) {
                        checked[which] = isChecked;
                    }
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (dialog, which) ->
                        applyInStreamAudioOutput(checked[0], checked[1]))
                .show();
    }

    private void applyInStreamAudioOutput(boolean clientEnabled, boolean hostEnabled) {
        boolean hostChanged = prefConfig.playHostAudio != hostEnabled;
        prefConfig.playClientAudio = clientEnabled;
        prefConfig.playHostAudio = hostEnabled;

        PreferenceManager.getDefaultSharedPreferences(this)
                .edit()
                .putBoolean(PreferenceConfiguration.CLIENT_AUDIO_PREF_STRING, clientEnabled)
                .putBoolean(PreferenceConfiguration.HOST_AUDIO_PREF_STRING, hostEnabled)
                .apply();

        if (audioRenderer != null) {
            audioRenderer.setClientAudioEnabled(clientEnabled);
        }

        syncAttectQuickSettingsState();

        if (hostChanged && (connected || connecting)) {
            reconnectForHostAudioChange();
        }
    }

    /**
     * Sunshine/Apollo parses {@code localAudioPlayMode} on {@code /resume} when no RTSP session is
     * active. Cleanly stop the current transport (leaving the running PC app untouched) and
     * recreate Game so it immediately resumes with the updated host audio setting (~1s).
     */
    private void reconnectForHostAudioChange() {
        if (reconnectingForHostAudio || conn == null) {
            return;
        }
        reconnectingForHostAudio = true;
        connected = false;
        connecting = false;
        updatePipAutoEnter();

        if (hostInputDispatcher != null) {
            hostInputDispatcher.cancelPending();
        }
        if (controllerHandler != null) {
            controllerHandler.stop();
        }
        if (decoderRenderer != null) {
            decoderRenderer.prepareForStop();
        }
        if (vulkanVideoBridge != null) {
            vulkanVideoBridge.stopPresentation();
        }

        if (spinner == null) {
            spinner = SpinnerDialog.displayDialog(this,
                    getResources().getString(R.string.title_audio_output),
                    getResources().getString(R.string.conn_establishing_msg),
                    false);
        }

        final NvConnection oldConn = conn;
        final VulkanVideoBridge oldBridge = vulkanVideoBridge;
        vulkanVideoBridge = null;
        new Thread(() -> {
            oldConn.stop();
            if (oldBridge != null) {
                oldBridge.release();
            }
            try {
                // Brief grace period so Sunshine's rtsp_stream::session_count() reaches 0
                Thread.sleep(150);
            } catch (InterruptedException ignored) {
            }
            runOnUiThread(() -> {
                if (spinner != null) {
                    spinner.dismiss();
                    spinner = null;
                }
                if (!isFinishing() && !isDestroyed()) {
                    recreate();
                }
            });
        }, "HostAudioReconnect").start();
    }

    private void showInStreamKeyboardLayoutDialog() {
        final String[] names = getResources().getStringArray(R.array.host_keyboard_layout_names);
        final String[] values = getResources().getStringArray(R.array.host_keyboard_layout_values);
        String current = prefConfig.hostKeyboardLayout != null
                ? prefConfig.hostKeyboardLayout
                : PreferenceConfiguration.DEFAULT_HOST_KEYBOARD_LAYOUT;
        int checkedIndex = 0;
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(current)) {
                checkedIndex = i;
                break;
            }
        }
        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.title_list_host_keyboard_layout)
                .setSingleChoiceItems(names, checkedIndex, (dialog, which) -> {
                    if (which >= 0 && which < values.length) {
                        applyInStreamKeyboardLayout(values[which]);
                    }
                    dialog.dismiss();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private void applyInStreamKeyboardLayout(String layoutValue) {
        if (layoutValue == null) {
            layoutValue = PreferenceConfiguration.DEFAULT_HOST_KEYBOARD_LAYOUT;
        }
        prefConfig.hostKeyboardLayout = layoutValue;
        PreferenceManager.getDefaultSharedPreferences(this)
                .edit()
                .putString(PreferenceConfiguration.HOST_KEYBOARD_LAYOUT_PREF_STRING, layoutValue)
                .apply();
        if (streamView != null) {
            streamView.resetImeTextBuffer();
        }
        syncAttectQuickSettingsState();
    }

    private void showInStreamVideoUpscalerDialog() {
        if (Build.VERSION.SDK_INT < VulkanVideoConfig.MIN_API_LEVEL) {
            Toast.makeText(this, R.string.vulkan_upscaler_fallback_toast, Toast.LENGTH_SHORT).show();
            return;
        }
        final String[] names = getResources().getStringArray(R.array.video_upscaler_names);
        final String[] values = getResources().getStringArray(R.array.video_upscaler_values);
        final String[] selectedUpscaler = new String[]{
                prefConfig.videoUpscaler != null ? prefConfig.videoUpscaler : PreferenceConfiguration.DEFAULT_VIDEO_UPSCALER
        };

        float density = getResources().getDisplayMetrics().density;
        int padH = (int) (20 * density + 0.5f);
        int padV = (int) (10 * density + 0.5f);

        ScrollView scroll = new ScrollView(this);
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(padH, padV, padH, padV);
        scroll.addView(container);

        final TextView sharpLabel = new TextView(this);
        sharpLabel.setPadding(0, (int) (12 * density), 0, (int) (4 * density));
        sharpLabel.setText(getString(R.string.title_video_sharpness) + ": " + prefConfig.videoSharpness + "%");

        final SeekBar sharpSeek = new SeekBar(this);
        sharpSeek.setMax(100);
        sharpSeek.setProgress(VulkanVideoConfig.clampSharpnessPercent(prefConfig.videoSharpness));

        final CheckBox debandCheck = new CheckBox(this);
        debandCheck.setText(R.string.title_video_debanding);
        debandCheck.setChecked(prefConfig.videoDebanding);

        final CheckBox fakeHdrCheck = new CheckBox(this);
        fakeHdrCheck.setText(R.string.title_video_fake_hdr);
        fakeHdrCheck.setChecked(prefConfig.videoFakeHdr);

        final Runnable applyLive = () -> applyInStreamVideoEffects(
                selectedUpscaler[0],
                sharpSeek.getProgress(),
                debandCheck.isChecked(),
                fakeHdrCheck.isChecked());

        RadioGroup radioGroup = new RadioGroup(this);
        for (int i = 0; i < values.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setId(View.generateViewId());
            rb.setText(i < names.length ? names[i] : values[i]);
            final String val = values[i];
            if (val.equals(selectedUpscaler[0])) {
                rb.setChecked(true);
            }
            rb.setOnCheckedChangeListener((btn, isChecked) -> {
                if (isChecked) {
                    selectedUpscaler[0] = val;
                    applyLive.run();
                }
            });
            radioGroup.addView(rb);
        }
        container.addView(radioGroup);
        container.addView(sharpLabel);
        sharpSeek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                sharpLabel.setText(getString(R.string.title_video_sharpness) + ": " + progress + "%");
                if (fromUser) {
                    applyLive.run();
                }
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {
            }

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
            }
        });
        container.addView(sharpSeek);
        debandCheck.setOnCheckedChangeListener((btn, isChecked) -> applyLive.run());
        container.addView(debandCheck);
        fakeHdrCheck.setOnCheckedChangeListener((btn, isChecked) -> applyLive.run());
        container.addView(fakeHdrCheck);

        new MaterialAlertDialogBuilder(this)
                .setTitle(R.string.title_video_upscaler)
                .setView(scroll)
                .show();
    }

    private void applyInStreamVideoEffects(String upscalerValue, int sharpnessPercent,
                                           boolean debanding, boolean fakeHdr) {
        if (upscalerValue == null) {
            upscalerValue = PreferenceConfiguration.DEFAULT_VIDEO_UPSCALER;
        }
        int clampedSharpness = VulkanVideoConfig.clampSharpnessPercent(sharpnessPercent);
        boolean modeOrToggleChanged = !upscalerValue.equals(prefConfig.videoUpscaler)
                || debanding != prefConfig.videoDebanding
                || fakeHdr != prefConfig.videoFakeHdr;
        prefConfig.videoUpscaler = upscalerValue;
        prefConfig.videoSharpness = clampedSharpness;
        prefConfig.videoDebanding = debanding;
        prefConfig.videoFakeHdr = fakeHdr;

        PreferenceManager.getDefaultSharedPreferences(this)
                .edit()
                .putString(PreferenceConfiguration.VIDEO_UPSCALER_PREF_STRING, upscalerValue)
                .putInt(PreferenceConfiguration.VIDEO_SHARPNESS_PREF_STRING, clampedSharpness)
                .putBoolean(PreferenceConfiguration.VIDEO_DEBANDING_PREF_STRING, debanding)
                .putBoolean(PreferenceConfiguration.VIDEO_FAKE_HDR_PREF_STRING, fakeHdr)
                .apply();

        VulkanVideoConfig vkCfg = VulkanVideoConfig.fromPreferences(prefConfig);
        if (vulkanVideoBridge != null) {
            vulkanVideoBridge.updateConfig(vkCfg);
        } else if (modeOrToggleChanged && willStreamHdr && vkCfg.isAnyEffectEnabled()) {
            Toast.makeText(this, R.string.vulkan_upscaler_hdr_bypass_toast, Toast.LENGTH_SHORT).show();
        } else if (modeOrToggleChanged && vkCfg.isAnyEffectEnabled()) {
            Toast.makeText(this, R.string.vulkan_upscaler_next_stream_toast, Toast.LENGTH_SHORT).show();
        }

        syncAttectQuickSettingsState();
    }

    private TouchContext getTouchContext(int actionIndex) {
        if (actionIndex < touchContextMap.length) {
            return touchContextMap[actionIndex];
        } else {
            return null;
        }
    }

    @Override
    public void toggleKeyboard() {
        LimeLog.info("Toggling keyboard overlay");
        InputMethodManager inputManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (streamView != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsets rootInsets = streamView.getRootWindowInsets();
            boolean imeVisible = rootInsets != null && rootInsets.isVisible(WindowInsets.Type.ime());
            WindowInsetsController insetsController = streamView.getWindowInsetsController();
            if (imeVisible) {
                if (insetsController != null) {
                    insetsController.hide(WindowInsets.Type.ime());
                } else if (inputManager != null) {
                    inputManager.hideSoftInputFromWindow(streamView.getWindowToken(), 0);
                }
                return;
            }

            streamView.requestFocus();
            if (streamView.isImeTextModeEnabled() && inputManager != null) {
                inputManager.restartInput(streamView);
            }
            if (insetsController != null) {
                insetsController.show(WindowInsets.Type.ime());
            } else if (inputManager != null && !inputManager.showSoftInput(streamView, 0)) {
                streamView.post(() -> {
                    streamView.requestFocus();
                    if (streamView.isImeTextModeEnabled()) {
                        inputManager.restartInput(streamView);
                    }
                    inputManager.showSoftInput(streamView, 0);
                });
            }
            return;
        }

        if (streamView != null && streamView.isImeTextModeEnabled()) {
            streamView.requestFocus();
        }
        if (inputManager != null) {
            inputManager.toggleSoftInput(0, 0);
        }
    }

    private byte getLiTouchTypeFromEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN:
                return MoonBridge.LI_TOUCH_EVENT_DOWN;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP:
                if ((event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                    return MoonBridge.LI_TOUCH_EVENT_CANCEL;
                } else {
                    return MoonBridge.LI_TOUCH_EVENT_UP;
                }

            case MotionEvent.ACTION_MOVE:
                return MoonBridge.LI_TOUCH_EVENT_MOVE;

            case MotionEvent.ACTION_CANCEL:
                // ACTION_CANCEL applies to *all* pointers in the gesture, so it maps to CANCEL_ALL
                // rather than CANCEL. For a single pointer cancellation, that's indicated via
                // FLAG_CANCELED on a ACTION_POINTER_UP.
                // https://developer.android.com/develop/ui/views/touch-and-input/gestures/multi
                return MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL;

            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
                return MoonBridge.LI_TOUCH_EVENT_HOVER;

            case MotionEvent.ACTION_HOVER_EXIT:
                return MoonBridge.LI_TOUCH_EVENT_HOVER_LEAVE;

            case MotionEvent.ACTION_BUTTON_PRESS:
            case MotionEvent.ACTION_BUTTON_RELEASE:
                return MoonBridge.LI_TOUCH_EVENT_BUTTON_ONLY;

            default:
                return -1;
        }
    }


    private void populateParentCoords(View view, MotionEvent event, int pointerIndex, float[] outXY) {
        float x = event.getX(pointerIndex);
        float y = event.getY(pointerIndex);
        if (view == streamView && streamView != null) {
            outXY[0] = x;
            outXY[1] = y;
            streamView.getMatrix().mapPoints(outXY);
            outXY[0] += streamView.getLeft();
            outXY[1] += streamView.getTop();
        } else {
            outXY[0] = x;
            outXY[1] = y;
        }
    }

    private void populateHistoricalParentCoords(View view, MotionEvent event, int pointerIndex, int historyPos, float[] outXY) {
        float x = event.getHistoricalX(pointerIndex, historyPos);
        float y = event.getHistoricalY(pointerIndex, historyPos);
        if (view == streamView && streamView != null) {
            outXY[0] = x;
            outXY[1] = y;
            streamView.getMatrix().mapPoints(outXY);
            outXY[0] += streamView.getLeft();
            outXY[1] += streamView.getTop();
        } else {
            outXY[0] = x;
            outXY[1] = y;
        }
    }

    private void populateStreamViewRelativeNormalizedXY(View view, MotionEvent event, int pointerIndex, float[] outXY) {
        int viewW = streamView.getWidth();
        int viewH = streamView.getHeight();
        if (viewW <= 0 || viewH <= 0) {
            outXY[0] = 0.0f;
            outXY[1] = 0.0f;
            return;
        }

        float normalizedX;
        float normalizedY;
        if (view != streamView && backgroundTouchView != null &&
                backgroundTouchView.getWidth() > 0 && backgroundTouchView.getHeight() > 0) {
            streamZoomController.mapParentPointToStreamLocal(
                    event.getX(pointerIndex),
                    event.getY(pointerIndex),
                    viewW,
                    viewH,
                    backgroundTouchView.getWidth(),
                    backgroundTouchView.getHeight(),
                    zoomLocalScratch);
            normalizedX = zoomLocalScratch[0];
            normalizedY = zoomLocalScratch[1];
        } else if (view != streamView) {
            normalizedX = event.getX(pointerIndex) - streamView.getX();
            normalizedY = event.getY(pointerIndex) - streamView.getY();
        } else {
            normalizedX = event.getX(pointerIndex);
            normalizedY = event.getY(pointerIndex);
        }

        normalizedX = Math.max(0.0f, Math.min(normalizedX, viewW)) / viewW;
        normalizedY = Math.max(0.0f, Math.min(normalizedY, viewH)) / viewH;

        outXY[0] = normalizedX;
        outXY[1] = normalizedY;
    }

    private static float normalizeValueInRange(float value, InputDevice.MotionRange range) {
        return (value - range.getMin()) / range.getRange();
    }

    private static float getPressureOrDistance(MotionEvent event, int pointerIndex) {
        InputDevice dev = event.getDevice();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
            case MotionEvent.ACTION_HOVER_EXIT:
                // Hover events report distance
                if (dev != null) {
                    InputDevice.MotionRange distanceRange = dev.getMotionRange(MotionEvent.AXIS_DISTANCE, event.getSource());
                    if (distanceRange != null) {
                        return normalizeValueInRange(event.getAxisValue(MotionEvent.AXIS_DISTANCE, pointerIndex), distanceRange);
                    }
                }
                return 0.0f;

            default:
                // Other events report pressure
                return event.getPressure(pointerIndex);
        }
    }

    private static short getRotationDegrees(MotionEvent event, int pointerIndex) {
        InputDevice dev = event.getDevice();
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_ORIENTATION, event.getSource()) != null) {
                short rotationDegrees = (short) Math.toDegrees(event.getOrientation(pointerIndex));
                if (rotationDegrees < 0) {
                    rotationDegrees += 360;
                }
                return rotationDegrees;
            }
        }
        return MoonBridge.LI_ROT_UNKNOWN;
    }

    private void populateStreamViewNormalizedContactArea(MotionEvent event, int pointerIndex, float[] outArea) {
        int viewW = streamView.getWidth();
        int viewH = streamView.getHeight();
        if (viewW <= 0 || viewH <= 0) {
            outArea[0] = 0.0f;
            outArea[1] = 0.0f;
            return;
        }

        float orientation;
        // If the orientation is unknown, we'll just assume it's at a 45 degree angle and scale it by
        // X and Y scaling factors evenly.
        if (event.getDevice() == null || event.getDevice().getMotionRange(MotionEvent.AXIS_ORIENTATION, event.getSource()) == null) {
            orientation = (float) (Math.PI / 4);
        } else {
            orientation = event.getOrientation(pointerIndex);
        }

        float contactAreaMajor, contactAreaMinor;
        switch (event.getActionMasked()) {
            // Hover events report the tool size
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
            case MotionEvent.ACTION_HOVER_EXIT:
                contactAreaMajor = event.getToolMajor(pointerIndex);
                contactAreaMinor = event.getToolMinor(pointerIndex);
                break;

            // Other events report contact area
            default:
                contactAreaMajor = event.getTouchMajor(pointerIndex);
                contactAreaMinor = event.getTouchMinor(pointerIndex);
                break;
        }

        double cosTheta = Math.cos(orientation);
        double sinTheta = Math.sin(orientation);
        // Major axis along orientation; minor axis perpendicular (+PI/2 => cos=-sin, sin=cos)
        float majorX = Math.min(Math.abs((float) (contactAreaMajor * cosTheta)), viewW) / viewW;
        float majorY = Math.min(Math.abs((float) (contactAreaMajor * sinTheta)), viewH) / viewH;
        float minorX = Math.min(Math.abs((float) (-contactAreaMinor * sinTheta)), viewW) / viewW;
        float minorY = Math.min(Math.abs((float) (contactAreaMinor * cosTheta)), viewH) / viewH;

        outArea[0] = (float) Math.sqrt((majorX * majorX) + (majorY * majorY));
        outArea[1] = (float) Math.sqrt((minorX * minorX) + (minorY * minorY));
    }

    private boolean sendPenEventForPointer(View view, MotionEvent event, byte eventType, byte toolType, int pointerIndex) {
        byte penButtons = 0;
        if ((event.getButtonState() & MotionEvent.BUTTON_STYLUS_PRIMARY) != 0) {
            penButtons |= MoonBridge.LI_PEN_BUTTON_PRIMARY;
        }
        if ((event.getButtonState() & MotionEvent.BUTTON_STYLUS_SECONDARY) != 0) {
            penButtons |= MoonBridge.LI_PEN_BUTTON_SECONDARY;
        }

        byte tiltDegrees = MoonBridge.LI_TILT_UNKNOWN;
        InputDevice dev = event.getDevice();
        if (dev != null) {
            if (dev.getMotionRange(MotionEvent.AXIS_TILT, event.getSource()) != null) {
                tiltDegrees = (byte) Math.toDegrees(event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex));
            }
        }

        populateStreamViewRelativeNormalizedXY(view, event, pointerIndex, touchScratchCoords);
        populateStreamViewNormalizedContactArea(event, pointerIndex, touchScratchContactArea);
        return conn.sendPenEvent(eventType, toolType, penButtons,
                touchScratchCoords[0], touchScratchCoords[1],
                getPressureOrDistance(event, pointerIndex),
                touchScratchContactArea[0], touchScratchContactArea[1],
                getRotationDegrees(event, pointerIndex), tiltDegrees) != MoonBridge.LI_ERR_UNSUPPORTED;
    }

    private static byte convertToolTypeToStylusToolType(MotionEvent event, int pointerIndex) {
        switch (event.getToolType(pointerIndex)) {
            case MotionEvent.TOOL_TYPE_ERASER:
                return MoonBridge.LI_TOOL_TYPE_ERASER;
            case MotionEvent.TOOL_TYPE_STYLUS:
                return MoonBridge.LI_TOOL_TYPE_PEN;
            default:
                return MoonBridge.LI_TOOL_TYPE_UNKNOWN;
        }
    }

    private boolean trySendPenEvent(View view, MotionEvent event) {
        byte eventType = getLiTouchTypeFromEvent(event);
        if (eventType < 0) {
            return false;
        }

        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            // Move events may impact all active pointers
            boolean handledStylusEvent = false;
            for (int i = 0; i < event.getPointerCount(); i++) {
                byte toolType = convertToolTypeToStylusToolType(event, i);
                if (toolType == MoonBridge.LI_TOOL_TYPE_UNKNOWN) {
                    // Not a stylus pointer, so skip it
                    continue;
                } else {
                    // This pointer is a stylus, so we'll report that we handled this event
                    handledStylusEvent = true;
                }

                if (!sendPenEventForPointer(view, event, eventType, toolType, i)) {
                    // Pen events aren't supported by the host
                    return false;
                }
            }
            return handledStylusEvent;
        } else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            // Cancel impacts all active pointers
            return conn.sendPenEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, MoonBridge.LI_TOOL_TYPE_UNKNOWN, (byte) 0,
                    0, 0, 0, 0, 0,
                    MoonBridge.LI_ROT_UNKNOWN, MoonBridge.LI_TILT_UNKNOWN) != MoonBridge.LI_ERR_UNSUPPORTED;
        } else {
            // Up, Down, and Hover events are specific to the action index
            byte toolType = convertToolTypeToStylusToolType(event, event.getActionIndex());
            if (toolType == MoonBridge.LI_TOOL_TYPE_UNKNOWN) {
                // Not a stylus event
                return false;
            }
            return sendPenEventForPointer(view, event, eventType, toolType, event.getActionIndex());
        }
    }

    private boolean sendTouchEventForPointer(View view, MotionEvent event, byte eventType, int pointerIndex) {
        populateStreamViewRelativeNormalizedXY(view, event, pointerIndex, touchScratchCoords);
        populateStreamViewNormalizedContactArea(event, pointerIndex, touchScratchContactArea);
        return conn.sendTouchEvent(eventType, event.getPointerId(pointerIndex),
                touchScratchCoords[0], touchScratchCoords[1],
                getPressureOrDistance(event, pointerIndex),
                touchScratchContactArea[0], touchScratchContactArea[1],
                getRotationDegrees(event, pointerIndex)) != MoonBridge.LI_ERR_UNSUPPORTED;
    }

    private boolean trySendTouchEvent(View view, MotionEvent event) {
        float xOffset = 0.f;
        float yOffset = 0.f;
        if (view != streamView && !prefConfig.touchscreenTrackpad) {
            xOffset = -streamView.getX();
            yOffset = -streamView.getY();
        }

        if (prefConfig.nativeTouchLongPress) {
            int actionMasked = event.getActionMasked();
            if (actionMasked == MotionEvent.ACTION_DOWN || actionMasked == MotionEvent.ACTION_POINTER_DOWN) {
                if (event.getPointerCount() == 1) {
                    nativeTouchDownX = (int) (event.getX(0) + xOffset);
                    nativeTouchDownY = (int) (event.getY(0) + yOffset);
                    nativeTouchPointerId = event.getPointerId(0);
                    nativeTouchLongPressFired = false;
                    nativeTouchHandler.removeCallbacks(nativeLongPressRunnable);
                    nativeTouchHandler.postDelayed(nativeLongPressRunnable, prefConfig.nativeTouchLongPressDuration);
                } else {
                    nativeTouchHandler.removeCallbacks(nativeLongPressRunnable);
                }
            } else if (actionMasked == MotionEvent.ACTION_MOVE) {
                if (event.getPointerCount() == 1 && nativeTouchPointerId == event.getPointerId(0)) {
                    int dx = (int) (event.getX(0) + xOffset) - nativeTouchDownX;
                    int dy = (int) (event.getY(0) + yOffset) - nativeTouchDownY;
                    if (dx * dx + dy * dy > NATIVE_LONG_PRESS_DISTANCE_THRESHOLD * NATIVE_LONG_PRESS_DISTANCE_THRESHOLD) {
                        nativeTouchHandler.removeCallbacks(nativeLongPressRunnable);
                    }
                }
            } else if (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_POINTER_UP || actionMasked == MotionEvent.ACTION_CANCEL) {
                nativeTouchHandler.removeCallbacks(nativeLongPressRunnable);
            }

            if (nativeTouchLongPressFired) {
                boolean primaryLifted = (actionMasked == MotionEvent.ACTION_UP || actionMasked == MotionEvent.ACTION_CANCEL)
                        || (actionMasked == MotionEvent.ACTION_POINTER_UP
                        && event.getPointerId(event.getActionIndex()) == nativeTouchPointerId);
                if (primaryLifted) {
                    nativeTouchLongPressFired = false; // Reset only when the triggering finger lifts
                    nativeTouchPointerId = -1;
                }
                return true; // Consume event without sending it to PC
            }
        }

        byte eventType = getLiTouchTypeFromEvent(event);
        if (eventType < 0) {
            return false;
        }
        if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
            // Move events may impact all active pointers
            for (int i = 0; i < event.getPointerCount(); i++) {
                if (!sendTouchEventForPointer(view, event, eventType, i)) {
                    return false;
                }
            }
            return true;
        } else if (event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
            // Cancel impacts all active pointers
            return conn.sendTouchEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0,
                    0, 0, 0, 0, 0,
                    MoonBridge.LI_ROT_UNKNOWN) != MoonBridge.LI_ERR_UNSUPPORTED;
        } else {
            // Up, Down, and Hover events are specific to the action index
            return sendTouchEventForPointer(view, event, eventType, event.getActionIndex());
        }
    }



    // Returns true if the event was consumed
    // NB: View is only present if called from a view callback
    private boolean handleMotionEvent(View view, MotionEvent event) {  //handleMotionEvent, mark mark
        // A touch or click may move the host's caret/focus, so the IME's shadow
        // text buffer can no longer be trusted
        if (streamView != null &&
                (event.getActionMasked() == MotionEvent.ACTION_DOWN ||
                        event.getActionMasked() == MotionEvent.ACTION_BUTTON_PRESS)) {
            streamView.resetImeTextBuffer();
        }

        // Pass through mouse/touch/joystick input if we're not grabbing

        if (!grabbedInput) {
            return false;
        }

        int eventSource = event.getSource();
        int deviceSources = event.getDevice() != null ? event.getDevice().getSources() : 0;
        if ((eventSource & InputDevice.SOURCE_CLASS_JOYSTICK) != 0) { 
            if (controllerHandler.handleMotionEvent(event)) {
                return true;
            }
        } else if ((deviceSources & InputDevice.SOURCE_CLASS_JOYSTICK) != 0 && controllerHandler.tryHandleTouchpadEvent(event)) {
            return true;
        } else if ((eventSource & InputDevice.SOURCE_CLASS_POINTER) != 0 ||
                (eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0 ||
                eventSource == InputDevice.SOURCE_MOUSE_RELATIVE) {
            // This case is for mice and non-finger touch devices
            if (eventSource == InputDevice.SOURCE_MOUSE ||
                    (eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0 || 
                    eventSource == InputDevice.SOURCE_MOUSE_RELATIVE ||
                    (event.getPointerCount() >= 1 &&
                            (event.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE ||
                                    event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS ||
                                    event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER)) ||
                    eventSource == 12290) // 12290 = Samsung DeX mode desktop mouse
            {
                int buttonState = event.getButtonState();
                int changedButtons = buttonState ^ lastButtonState;

                // The DeX touchpad on the Fold 4 sends proper right click events using BUTTON_SECONDARY,
                // but doesn't send BUTTON_PRIMARY for a regular click. Instead it sends ACTION_DOWN/UP,
                // so we need to fix that up to look like a sane input event to process it correctly.
                if (eventSource == 12290) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        buttonState |= MotionEvent.BUTTON_PRIMARY;
                    } else if (event.getAction() == MotionEvent.ACTION_UP) {
                        buttonState &= ~MotionEvent.BUTTON_PRIMARY;
                    } else {
                        // We may be faking the primary button down from a previous event,
                        // so be sure to add that bit back into the button state.
                        buttonState |= (lastButtonState & MotionEvent.BUTTON_PRIMARY);
                    }

                    changedButtons = buttonState ^ lastButtonState;
                }

                // Ignore mouse input if we're not capturing from our input source
                if (!inputCaptureProvider.isCapturingActive()) {
                    // We return true here because otherwise the events may end up causing
                    // Android to synthesize d-pad events.
                    return true;
                }

                // Always update the position before sending any button events. If we're
                // dealing with a stylus without hover support, our position might be
                // significantly different than before.
                if (inputCaptureProvider.eventHasRelativeMouseAxes(event)) {
                    // Scale relative mouse deltas with fractional remainder accumulation
                    float rawDeltaX = inputCaptureProvider.getRelativeAxisX(event);
                    float rawDeltaY = inputCaptureProvider.getRelativeAxisY(event);
                    double speedMultiplier = prefConfig.getPhysicalMouseSpeedMultiplier();
                    short deltaX = physicalMouseScaler.scaleX(rawDeltaX, speedMultiplier);
                    short deltaY = physicalMouseScaler.scaleY(rawDeltaY, speedMultiplier);

                    if (deltaX != 0 || deltaY != 0) {
                        if (prefConfig.absoluteMouseMode) {
                            // NB: view may be null, but we can unconditionally use streamView because we don't need to adjust
                            // relative axis deltas for the position of the streamView within the parent's coordinate system.
                            conn.sendMouseMoveAsMousePosition(deltaX, deltaY, (short) streamView.getWidth(), (short) streamView.getHeight());
                        } else {
                            conn.sendMouseMove(deltaX, deltaY);
                        }
                    }
                } else if ((eventSource & InputDevice.SOURCE_CLASS_POSITION) != 0) {
                    // If this input device is not associated with the view itself (like a trackpad),
                    // we'll convert the device-specific coordinates to use to send the cursor position.
                    // This really isn't ideal but it's probably better than nothing.
                    //
                    // Trackpad on newer versions of Android (Oreo and later) should be caught by the
                    // relative axes case above. If we get here, we're on an older version that doesn't
                    // support pointer capture.
                    InputDevice device = event.getDevice();
                    if (device != null) {
                        InputDevice.MotionRange xRange = device.getMotionRange(MotionEvent.AXIS_X, eventSource);
                        InputDevice.MotionRange yRange = device.getMotionRange(MotionEvent.AXIS_Y, eventSource);

                        // All touchpads coordinate planes should start at (0, 0)
                        if (xRange != null && yRange != null && xRange.getMin() == 0 && yRange.getMin() == 0) {
                            int xMax = (int) xRange.getMax();
                            int yMax = (int) yRange.getMax();

                            // Touchpads must be smaller than (65535, 65535)
                            if (xMax <= Short.MAX_VALUE && yMax <= Short.MAX_VALUE) {
                                conn.sendMousePosition((short) event.getX(), (short) event.getY(),
                                        (short) xMax, (short) yMax);
                            }
                        }
                    }
                } else if (view != null && trySendPenEvent(view, event)) {
                    // If our host supports pen events, send it directly
                    return true;
                } else if (view != null) {
                    // Otherwise send absolute position based on the view for SOURCE_CLASS_POINTER
                    updateMousePosition(view, event);
                }

                if (event.getActionMasked() == MotionEvent.ACTION_SCROLL) {
                    // Send the vertical scroll packet
                    conn.sendMouseHighResScroll((short) (event.getAxisValue(MotionEvent.AXIS_VSCROLL) * 120));
                    conn.sendMouseHighResHScroll((short) (event.getAxisValue(MotionEvent.AXIS_HSCROLL) * 120));
                }

                if ((changedButtons & MotionEvent.BUTTON_PRIMARY) != 0) {
                    if ((buttonState & MotionEvent.BUTTON_PRIMARY) != 0) {
                        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                    } else {
                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                    }
                }

                // Mouse secondary or stylus primary is right click (stylus down is left click)
                if ((changedButtons & (MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0) {
                    if ((buttonState & (MotionEvent.BUTTON_SECONDARY | MotionEvent.BUTTON_STYLUS_PRIMARY)) != 0) {
                        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
                    } else {
                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
                    }
                }

                // Mouse tertiary or stylus secondary is middle click
                if ((changedButtons & (MotionEvent.BUTTON_TERTIARY | MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0) {
                    if ((buttonState & (MotionEvent.BUTTON_TERTIARY | MotionEvent.BUTTON_STYLUS_SECONDARY)) != 0) {
                        conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_MIDDLE);
                    } else {
                        conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_MIDDLE);
                    }
                }

                if (prefConfig.mouseNavButtons) {
                    if ((changedButtons & MotionEvent.BUTTON_BACK) != 0) {
                        if ((buttonState & MotionEvent.BUTTON_BACK) != 0) {
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_X1);
                        } else {
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_X1);
                        }
                    }

                    if ((changedButtons & MotionEvent.BUTTON_FORWARD) != 0) {
                        if ((buttonState & MotionEvent.BUTTON_FORWARD) != 0) {
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_X2);
                        } else {
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_X2);
                        }
                    }
                }

                // Handle stylus presses (store coordinates relative to streamView to match updateMousePosition)
                if (event.getPointerCount() == 1 && event.getActionIndex() == 0) {
                    float stylusX = (view == streamView || streamView == null)
                            ? event.getX(0) : (event.getX(0) - streamView.getX());
                    float stylusY = (view == streamView || streamView == null)
                            ? event.getY(0) : (event.getY(0) - streamView.getY());
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
                            lastAbsTouchDownTime = event.getEventTime();
                            lastAbsTouchDownX = stylusX;
                            lastAbsTouchDownY = stylusY;

                            // Stylus is left click
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                        } else if (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER) {
                            lastAbsTouchDownTime = event.getEventTime();
                            lastAbsTouchDownX = stylusX;
                            lastAbsTouchDownY = stylusY;

                            // Eraser is right click
                            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
                        }
                    } else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                        if (event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS) {
                            lastAbsTouchUpTime = event.getEventTime();
                            lastAbsTouchUpX = stylusX;
                            lastAbsTouchUpY = stylusY;

                            // Stylus is left click
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                        } else if (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER) {
                            lastAbsTouchUpTime = event.getEventTime();
                            lastAbsTouchUpX = stylusX;
                            lastAbsTouchUpY = stylusY;

                            // Eraser is right click
                            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
                        }
                    }
                }

                lastButtonState = buttonState;
            }
            // This case is for fingers
            else {
                if (virtualController != null &&
                        (virtualController.getControllerMode() == VirtualController.ControllerMode.MoveButtons ||
                                virtualController.getControllerMode() == VirtualController.ControllerMode.ResizeButtons)) {
                    // Ignore presses when the virtual controller is being configured
                    return true;
                }

                int actionMasked = event.getActionMasked();
                int actionIndex = event.getActionIndex();

                // Special handling for 3 finger gesture
                if (actionMasked == MotionEvent.ACTION_POINTER_DOWN &&
                        event.getPointerCount() == 3) {
                    // Three fingers down
                    threeFingerDownTime = event.getEventTime();

                    if (twoFingerArbitrator != null && twoFingerArbitrator.isActiveTwoFingerSession()) {
                        TwoFingerGestureArbitrator.Mode ended = twoFingerArbitrator.onTwoFingerEnd(3);
                        if (ended == TwoFingerGestureArbitrator.Mode.PINCH_ZOOM) {
                            streamZoomController.onPinchEnd();
                            streamZoomController.applyToView(streamView, backgroundTouchView);
                        }
                    }

                    // Cancel the first and second touches to avoid
                    // erroneous events
                    for (TouchContext aTouchContext : touchContextMap) {
                        aTouchContext.cancelTouch();
                    }

                    return true;
                }

                // Suppress residual lone-finger movement/lift immediately after a 2-finger pinch or scroll
                // so asymmetric finger lift-off (10-25 ms gap) never drifts the mouse cursor.
                if (twoFingerArbitrator != null && twoFingerArbitrator.isAwaitingAllPointersUp()) {
                    if (actionMasked == MotionEvent.ACTION_CANCEL ||
                            (actionMasked == MotionEvent.ACTION_UP && event.getPointerCount() <= 1)) {
                        twoFingerArbitrator.onAllPointersUp();
                        return true;
                    } else if (actionMasked == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() == 2) {
                        // User placed 2nd finger right back down to continue pinch/scroll
                        twoFingerArbitrator.onAllPointersUp();
                    } else {
                        return true;
                    }
                }

                // Two-finger pinch-to-zoom & vertical scroll arbitration (untransformed screen coords)
                if (twoFingerArbitrator != null) {
                    boolean pinchEnabled = prefConfig.pinchToZoom;
                    boolean trackpadScrollEnabled = prefConfig.touchscreenTrackpad;

                    if (actionMasked == MotionEvent.ACTION_POINTER_DOWN && event.getPointerCount() == 2 &&
                            (pinchEnabled || trackpadScrollEnabled)) {
                        // Cancel Dokunmatik 1-finger long-press right-click timer before a 2-finger pinch
                        nativeTouchHandler.removeCallbacks(nativeLongPressRunnable);

                        populateParentCoords(view, event, 0, parentTouchScratch0);
                        populateParentCoords(view, event, 1, parentTouchScratch1);
                        twoFingerArbitrator.onTwoFingerStart(
                                event.getPointerId(0), parentTouchScratch0[0], parentTouchScratch0[1],
                                event.getPointerId(1), parentTouchScratch1[0], parentTouchScratch1[1],
                                pinchEnabled,
                                trackpadScrollEnabled);
                    } else if (actionMasked == MotionEvent.ACTION_MOVE &&
                            twoFingerArbitrator.isActiveTwoFingerSession() &&
                            event.getPointerCount() >= 2) {
                        int idx0 = event.findPointerIndex(twoFingerArbitrator.getPointerId0());
                        int idx1 = event.findPointerIndex(twoFingerArbitrator.getPointerId1());
                        if (idx0 >= 0 && idx1 >= 0) {
                            populateParentCoords(view, event, idx0, parentTouchScratch0);
                            populateParentCoords(view, event, idx1, parentTouchScratch1);
                            twoFingerArbitrator.onTwoFingerMove(
                                    parentTouchScratch0[0], parentTouchScratch0[1],
                                    parentTouchScratch1[0], parentTouchScratch1[1],
                                    twoFingerMoveResult);

                            if (twoFingerMoveResult.mode == TwoFingerGestureArbitrator.Mode.PINCH_ZOOM) {
                                if (twoFingerMoveResult.justLockedPinch) {
                                    nativeTouchHandler.removeCallbacks(nativeLongPressRunnable);
                                    for (TouchContext aTouchContext : touchContextMap) {
                                        if (aTouchContext != null) {
                                            aTouchContext.cancelTouch();
                                        }
                                    }
                                    if (!prefConfig.touchscreenTrackpad && getNativeTouchEventMode() && conn != null) {
                                        conn.sendTouchEvent(MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0,
                                                0, 0, 0, 0, 0, MoonBridge.LI_ROT_UNKNOWN);
                                    }
                                }

                                if (prefConfig.touchscreenTrackpad && prefConfig.absoluteMouseMode && conn != null) {
                                    // Mode 1: Touchpad + Remote Desktop Mouse Mode ON -> cursor-centered zoom only (no 2-finger pan)
                                    streamZoomController.applyCursorCenteredZoom(
                                            twoFingerMoveResult.scaleFactor,
                                            conn.getAbsoluteCursorNormX(),
                                            conn.getAbsoluteCursorNormY());
                                } else if (streamView != null && backgroundTouchView != null) {
                                    // Mode 2 (Touchpad Game Mode) & Mode 3 (Dokunmatik, independent of absoluteMouseMode)
                                    streamZoomController.applyFocalPinchAndPan(
                                            twoFingerMoveResult.scaleFactor,
                                            twoFingerMoveResult.prevMidX, twoFingerMoveResult.prevMidY,
                                            twoFingerMoveResult.currMidX, twoFingerMoveResult.currMidY,
                                            streamView.getWidth(), streamView.getHeight(),
                                            backgroundTouchView.getWidth(), backgroundTouchView.getHeight());
                                }
                                streamZoomController.applyToView(streamView, backgroundTouchView);
                                return true;
                            } else if (twoFingerMoveResult.mode == TwoFingerGestureArbitrator.Mode.SCROLL) {
                                if (twoFingerMoveResult.justLockedScroll) {
                                    // Cancel any prior coasting scroll ONLY when a new 2-finger vertical scroll triggers
                                    if (scrollMomentumController != null) {
                                        scrollMomentumController.cancel();
                                        scrollMomentumController.resetSamples();
                                    }
                                    for (TouchContext aTouchContext : touchContextMap) {
                                        if (aTouchContext != null) {
                                            aTouchContext.cancelTouch();
                                        }
                                    }
                                    if (touchContextMap[0] instanceof RelativeTouchContext) {
                                        ((RelativeTouchContext) touchContextMap[0]).resetScrollScaler();
                                    }
                                }
                                if (touchContextMap[0] instanceof RelativeTouchContext) {
                                    ((RelativeTouchContext) touchContextMap[0]).sendArbitratedScrollDelta(
                                            twoFingerMoveResult.scrollDeltaYPx,
                                            event.getEventTime(),
                                            prefConfig.inertialScroll ? scrollMomentumController : null);
                                }
                                return true;
                            } else if (twoFingerMoveResult.mode == TwoFingerGestureArbitrator.Mode.UNDECIDED) {
                                if (prefConfig.touchscreenTrackpad) {
                                    // Hold off TouchContext moves during the brief 14-18dp disambiguation window
                                    return true;
                                }
                            }
                        }
                    } else if ((actionMasked == MotionEvent.ACTION_POINTER_UP ||
                            actionMasked == MotionEvent.ACTION_UP ||
                            actionMasked == MotionEvent.ACTION_CANCEL) &&
                            twoFingerArbitrator.isActiveTwoFingerSession()) {
                        int remaining = (actionMasked == MotionEvent.ACTION_CANCEL)
                                ? 0
                                : Math.max(0, event.getPointerCount() - 1);
                        if (remaining < 2) {
                            TwoFingerGestureArbitrator.Mode endedMode = twoFingerArbitrator.onTwoFingerEnd(remaining);
                            if (endedMode == TwoFingerGestureArbitrator.Mode.PINCH_ZOOM) {
                                streamZoomController.onPinchEnd();
                                streamZoomController.applyToView(streamView, backgroundTouchView);
                                return true;
                            } else if (endedMode == TwoFingerGestureArbitrator.Mode.SCROLL) {
                                if (actionMasked != MotionEvent.ACTION_CANCEL &&
                                        prefConfig.touchscreenTrackpad &&
                                        prefConfig.inertialScroll &&
                                        scrollMomentumController != null) {
                                    scrollMomentumController.startFling(event.getEventTime());
                                }
                                return true;
                            }
                        }
                    }
                }

                // TODO: Re-enable native touch when have a better solution for handling
                // cancelled touches from Android gestures and 3 finger taps to activate
                // the software keyboard.
                if (getNativeTouchEventMode() && !prefConfig.touchscreenTrackpad && trySendTouchEvent(view, event)) {
                    // If this host supports touch events and absolute touch is enabled,
                    // send it directly as a touch event.
                    return true;
                }

                // Compute coordinates for TouchContext:
                // - Trackpad mode always uses untransformed parent coords (zero zoom feedback loop).
                // - Dokunmatik (AbsoluteTouchContext) maps parent coords via inverse zoom matrix to exact stream pixels.
                int eventX;
                int eventY;
                if (prefConfig.touchscreenTrackpad) {
                    populateParentCoords(view, event, actionIndex, parentTouchScratch0);
                    eventX = (int) parentTouchScratch0[0];
                    eventY = (int) parentTouchScratch0[1];
                } else if (view != streamView && backgroundTouchView != null &&
                        streamView.getWidth() > 0 && streamView.getHeight() > 0 &&
                        backgroundTouchView.getWidth() > 0 && backgroundTouchView.getHeight() > 0) {
                    streamZoomController.mapParentPointToStreamLocal(
                            event.getX(actionIndex), event.getY(actionIndex),
                            streamView.getWidth(), streamView.getHeight(),
                            backgroundTouchView.getWidth(), backgroundTouchView.getHeight(),
                            zoomLocalScratch);
                    eventX = (int) zoomLocalScratch[0];
                    eventY = (int) zoomLocalScratch[1];
                } else if (view != streamView) {
                    eventX = (int) (event.getX(actionIndex) - streamView.getX());
                    eventY = (int) (event.getY(actionIndex) - streamView.getY());
                } else {
                    eventX = (int) event.getX(actionIndex);
                    eventY = (int) event.getY(actionIndex);
                }

                TouchContext context = getTouchContext(actionIndex);
                if (context == null) {
                    return false;
                }

                switch (actionMasked) {
                    case MotionEvent.ACTION_POINTER_DOWN:
                    case MotionEvent.ACTION_DOWN:
                        for (TouchContext touchContext : touchContextMap) {
                            touchContext.setPointerCount(event.getPointerCount());
                        }
                        context.touchDownEvent(eventX, eventY, event.getEventTime(), true);
                        break;
                    case MotionEvent.ACTION_POINTER_UP:
                    case MotionEvent.ACTION_UP:
                        if (event.getPointerCount() == 1 &&
                                (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || (event.getFlags() & MotionEvent.FLAG_CANCELED) == 0)) {
                            // All fingers up
                            if (event.getEventTime() - threeFingerDownTime < THREE_FINGER_TAP_THRESHOLD) {
                                // This is a 3 finger tap to bring up the keyboard
                                toggleKeyboard();
                                return true;
                            }
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                            context.cancelTouch();
                        } else {
                            context.touchUpEvent(eventX, eventY, event.getEventTime());
                        }

                        for (TouchContext touchContext : touchContextMap) {
                            touchContext.setPointerCount(event.getPointerCount() - 1);
                        }
                        if (actionIndex == 0 && event.getPointerCount() > 1 && !context.isCancelled()) {
                            // The original secondary touch now becomes primary
                            int nextX;
                            int nextY;
                            if (prefConfig.touchscreenTrackpad) {
                                populateParentCoords(view, event, 1, parentTouchScratch0);
                                nextX = (int) parentTouchScratch0[0];
                                nextY = (int) parentTouchScratch0[1];
                            } else if (view != streamView && backgroundTouchView != null &&
                                    streamView.getWidth() > 0 && streamView.getHeight() > 0 &&
                                    backgroundTouchView.getWidth() > 0 && backgroundTouchView.getHeight() > 0) {
                                streamZoomController.mapParentPointToStreamLocal(
                                        event.getX(1), event.getY(1),
                                        streamView.getWidth(), streamView.getHeight(),
                                        backgroundTouchView.getWidth(), backgroundTouchView.getHeight(),
                                        zoomLocalScratch);
                                nextX = (int) zoomLocalScratch[0];
                                nextY = (int) zoomLocalScratch[1];
                            } else if (view != streamView) {
                                nextX = (int) (event.getX(1) - streamView.getX());
                                nextY = (int) (event.getY(1) - streamView.getY());
                            } else {
                                nextX = (int) event.getX(1);
                                nextY = (int) event.getY(1);
                            }
                            context.touchDownEvent(nextX, nextY, event.getEventTime(), false);
                        }
                        break;
                    case MotionEvent.ACTION_MOVE:
                        // ACTION_MOVE is special because it always has actionIndex == 0
                        // We'll call the move handlers for all indexes manually

                        // First process the historical events unless Snappy Input is enabled
                        // (in Snappy Input mode, skip obsolete sub-frame historical positions so
                        // we jump straight to the freshest touch coordinate with minimal queue load)
                        if (!prefConfig.snappyInput) {
                            for (int i = 0; i < event.getHistorySize(); i++) {
                                for (TouchContext aTouchContextMap : touchContextMap) {
                                    int ptrIdx = aTouchContextMap.getActionIndex();
                                    if (ptrIdx < event.getPointerCount()) {
                                        int hx;
                                        int hy;
                                        if (prefConfig.touchscreenTrackpad) {
                                            populateHistoricalParentCoords(view, event, ptrIdx, i, parentTouchScratch0);
                                            hx = (int) parentTouchScratch0[0];
                                            hy = (int) parentTouchScratch0[1];
                                        } else if (view != streamView && backgroundTouchView != null &&
                                                streamView.getWidth() > 0 && streamView.getHeight() > 0 &&
                                                backgroundTouchView.getWidth() > 0 && backgroundTouchView.getHeight() > 0) {
                                            streamZoomController.mapParentPointToStreamLocal(
                                                    event.getHistoricalX(ptrIdx, i), event.getHistoricalY(ptrIdx, i),
                                                    streamView.getWidth(), streamView.getHeight(),
                                                    backgroundTouchView.getWidth(), backgroundTouchView.getHeight(),
                                                    zoomLocalScratch);
                                            hx = (int) zoomLocalScratch[0];
                                            hy = (int) zoomLocalScratch[1];
                                        } else if (view != streamView) {
                                            hx = (int) (event.getHistoricalX(ptrIdx, i) - streamView.getX());
                                            hy = (int) (event.getHistoricalY(ptrIdx, i) - streamView.getY());
                                        } else {
                                            hx = (int) event.getHistoricalX(ptrIdx, i);
                                            hy = (int) event.getHistoricalY(ptrIdx, i);
                                        }
                                        aTouchContextMap.touchMoveEvent(hx, hy, event.getHistoricalEventTime(i));
                                    }
                                }
                            }
                        }

                        // Now process the current values
                        for (TouchContext aTouchContextMap : touchContextMap) {
                            int ptrIdx = aTouchContextMap.getActionIndex();
                            if (ptrIdx < event.getPointerCount()) {
                                int cx;
                                int cy;
                                if (prefConfig.touchscreenTrackpad) {
                                    populateParentCoords(view, event, ptrIdx, parentTouchScratch0);
                                    cx = (int) parentTouchScratch0[0];
                                    cy = (int) parentTouchScratch0[1];
                                } else if (view != streamView && backgroundTouchView != null &&
                                        streamView.getWidth() > 0 && streamView.getHeight() > 0 &&
                                        backgroundTouchView.getWidth() > 0 && backgroundTouchView.getHeight() > 0) {
                                    streamZoomController.mapParentPointToStreamLocal(
                                            event.getX(ptrIdx), event.getY(ptrIdx),
                                            streamView.getWidth(), streamView.getHeight(),
                                            backgroundTouchView.getWidth(), backgroundTouchView.getHeight(),
                                            zoomLocalScratch);
                                    cx = (int) zoomLocalScratch[0];
                                    cy = (int) zoomLocalScratch[1];
                                } else if (view != streamView) {
                                    cx = (int) (event.getX(ptrIdx) - streamView.getX());
                                    cy = (int) (event.getY(ptrIdx) - streamView.getY());
                                } else {
                                    cx = (int) event.getX(ptrIdx);
                                    cy = (int) event.getY(ptrIdx);
                                }
                                aTouchContextMap.touchMoveEvent(cx, cy, event.getEventTime());
                            }
                        }
                        break;
                    case MotionEvent.ACTION_CANCEL:
                        threeFingerDownTime = 0;
                        if (twoFingerArbitrator != null) {
                            twoFingerArbitrator.onAllPointersUp();
                        }
                        for (TouchContext aTouchContext : touchContextMap) {
                            aTouchContext.cancelTouch();
                            aTouchContext.setPointerCount(0);
                        }
                        break;
                    default:
                        return false;
                }
            }

            // Handled a known source
            return true;
        }

        // Unknown class
        return false;
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        return handleMotionEvent(null, event) || super.onGenericMotionEvent(event);

    }

    private void updateMousePosition(View touchedView, MotionEvent event) {
        // X and Y are already relative to the provided view object
        float eventX, eventY;

        // For our StreamView itself, we can use the coordinates unmodified.
        if (touchedView == streamView) {
            eventX = event.getX(0);
            eventY = event.getY(0);
        } else {
            // For the containing background view, we must subtract the origin
            // of the StreamView to get video-relative coordinates.
            eventX = event.getX(0) - streamView.getX();
            eventY = event.getY(0) - streamView.getY();
        }

        if (event.getPointerCount() == 1 && event.getActionIndex() == 0 &&
                (event.getToolType(0) == MotionEvent.TOOL_TYPE_ERASER ||
                        event.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS)) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_HOVER_ENTER:
                case MotionEvent.ACTION_HOVER_EXIT:
                case MotionEvent.ACTION_HOVER_MOVE:
                    if (event.getEventTime() - lastAbsTouchUpTime <= STYLUS_UP_DEAD_ZONE_DELAY &&
                            Math.sqrt(Math.pow(eventX - lastAbsTouchUpX, 2) + Math.pow(eventY - lastAbsTouchUpY, 2)) <= STYLUS_UP_DEAD_ZONE_RADIUS) {
                        // Enforce a small deadzone between touch up and hover or touch down to allow more precise double-clicking
                        return;
                    }
                    break;

                case MotionEvent.ACTION_MOVE:
                case MotionEvent.ACTION_UP:
                    if (event.getEventTime() - lastAbsTouchDownTime <= STYLUS_DOWN_DEAD_ZONE_DELAY &&
                            Math.sqrt(Math.pow(eventX - lastAbsTouchDownX, 2) + Math.pow(eventY - lastAbsTouchDownY, 2)) <= STYLUS_DOWN_DEAD_ZONE_RADIUS) {
                        // Enforce a small deadzone between touch down and move or touch up to allow more precise double-clicking
                        return;
                    }
                    break;
            }
        }

        // We may get values slightly outside our view region on ACTION_HOVER_ENTER and ACTION_HOVER_EXIT.
        // Normalize these to the view size. We can't just drop them because we won't always get an event
        // right at the boundary of the view, so dropping them would result in our cursor never really
        // reaching the sides of the screen.
        eventX = Math.min(Math.max(eventX, 0), streamView.getWidth());
        eventY = Math.min(Math.max(eventY, 0), streamView.getHeight());

        conn.sendMousePosition((short) eventX, (short) eventY, (short) streamView.getWidth(), (short) streamView.getHeight());
    }

    @Override
    public boolean onGenericMotion(View view, MotionEvent event) {
        if (prefConfig.snappyInput && view != null && event.getActionMasked() == MotionEvent.ACTION_HOVER_ENTER) {
            view.requestUnbufferedDispatch(event);
        }
        return handleMotionEvent(view, event);
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouch(View view, MotionEvent event) {
        int masked = event.getActionMasked();
        if (masked == MotionEvent.ACTION_DOWN ||
                (prefConfig.snappyInput && masked == MotionEvent.ACTION_POINTER_DOWN)) {
            // Tell the OS not to buffer input events for us
            //
            // NB: This is still needed even when we call the newer requestUnbufferedDispatch()!
            view.requestUnbufferedDispatch(event);
        }
        return handleMotionEvent(view, event); 
    }

    @Override
    public void stageStarting(final String stage) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    spinner.setMessage(getResources().getString(R.string.conn_starting) + " " + stage);
                }
            }
        });
    }

    @Override
    public void stageComplete(String stage) {
    }

    private void stopConnection() {
        if (scrollMomentumController != null) {
            scrollMomentumController.cancel();
        }
        if (twoFingerArbitrator != null) {
            twoFingerArbitrator.reset();
        }
        pipActionHandler.removeCallbacksAndMessages(null);
        if (hostInputDispatcher != null) {
            hostInputDispatcher.cancelPending();
        }
        releaseAllSyntheticModifiers();
        if (connecting || connected) {
            connecting = connected = false;
            updatePipAutoEnter();

            controllerHandler.stop();

            // Update GameManager state to indicate we're no longer in game
            UiHelper.notifyStreamEnded(this);

            // Stop may take a few hundred ms to do some network I/O to tell
            // the server we're going away and clean up. Let it run in a separate
            // thread to keep things smooth for the UI. Inside moonlight-common,
            // we prevent another thread from starting a connection before and
            // during the process of stopping this one.
            // Synchronously halt Vulkan presentation BEFORE releasing/nulling so surfaceDestroyed()
            // can never race against a background thread still drawing to ANativeWindow.
            final VulkanVideoBridge bridgeToRelease = vulkanVideoBridge;
            vulkanVideoBridge = null;
            if (bridgeToRelease != null) {
                bridgeToRelease.stopPresentation();
            }
            new Thread() {
                public void run() {
                    conn.stop();
                    if (bridgeToRelease != null) {
                        bridgeToRelease.release();
                    }
                }
            }.start();
        }
    }

    @Override
    public void stageFailed(final String stage, final int portFlags, final int errorCode) {
        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        final int portTestResult = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443, portFlags);

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    spinner.dismiss();
                    spinner = null;
                }

                if (!displayedFailureDialog) {
                    displayedFailureDialog = true;
                    LimeLog.severe(stage + " failed: " + errorCode);

                    // If video initialization failed and the surface is still valid, display extra information for the user
                    if (stage.contains("video") && streamView.getHolder().getSurface().isValid()) {
                        Toast.makeText(Game.this, getResources().getText(R.string.video_decoder_init_failed), Toast.LENGTH_LONG).show();
                    }

                    String dialogText = getResources().getString(R.string.conn_error_msg) + " " + stage + " (error " + errorCode + ")";

                    if (portFlags != 0) {
                        dialogText += "\n\n" + getResources().getString(R.string.check_ports_msg) + "\n" +
                                MoonBridge.stringifyPortFlags(portFlags, "\n");
                    }

                    if (portTestResult != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTestResult != 0) {
                        dialogText += "\n\n" + getResources().getString(R.string.nettest_text_blocked);
                    }

                    Dialog.displayDialog(Game.this, getResources().getString(R.string.conn_error_title), dialogText, true);
                }
            }
        });
    }

    @Override
    public void connectionTerminated(final int errorCode) {
        if (reconnectingForHostAudio) {
            return;
        }
        // Perform a connection test if the failure could be due to a blocked port
        // This does network I/O, so don't do it on the main thread.
        final int portFlags = MoonBridge.getPortFlagsFromTerminationErrorCode(errorCode);
        final int portTestResult = MoonBridge.testClientConnectivity(ServerHelper.CONNECTION_TEST_SERVER, 443, portFlags);

        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                // Let the display go to sleep now
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Stop processing controller input
                controllerHandler.stop();

                // Ungrab input
                setInputGrabState(false);

                if (!displayedFailureDialog) {
                    displayedFailureDialog = true;
                    LimeLog.severe("Connection terminated: " + errorCode);
                    stopConnection();

                    // Display the error dialog if it was an unexpected termination.
                    // Otherwise, just finish the activity immediately.
                    if (errorCode != MoonBridge.ML_ERROR_GRACEFUL_TERMINATION) {
                        String message;

                        if (portTestResult != MoonBridge.ML_TEST_RESULT_INCONCLUSIVE && portTestResult != 0) {
                            // If we got a blocked result, that supersedes any other error message
                            message = getResources().getString(R.string.nettest_text_blocked);
                        } else {
                            switch (errorCode) {
                                case MoonBridge.ML_ERROR_NO_VIDEO_TRAFFIC:
                                    message = getResources().getString(R.string.no_video_received_error);
                                    break;

                                case MoonBridge.ML_ERROR_NO_VIDEO_FRAME:
                                    message = getResources().getString(R.string.no_frame_received_error);
                                    break;

                                case MoonBridge.ML_ERROR_UNEXPECTED_EARLY_TERMINATION:
                                case MoonBridge.ML_ERROR_PROTECTED_CONTENT:
                                    message = getResources().getString(R.string.early_termination_error);
                                    break;

                                case MoonBridge.ML_ERROR_FRAME_CONVERSION:
                                    message = getResources().getString(R.string.frame_conversion_error);
                                    break;

                                default:
                                    String errorCodeString;
                                    // We'll assume large errors are hex values
                                    if (Math.abs(errorCode) > 1000) {
                                        errorCodeString = Integer.toHexString(errorCode);
                                    } else {
                                        errorCodeString = Integer.toString(errorCode);
                                    }
                                    message = getResources().getString(R.string.conn_terminated_msg) + "\n\n" +
                                            getResources().getString(R.string.error_code_prefix) + " " + errorCodeString;
                                    break;
                            }
                        }

                        if (portFlags != 0) {
                            message += "\n\n" + getResources().getString(R.string.check_ports_msg) + "\n" +
                                    MoonBridge.stringifyPortFlags(portFlags, "\n");
                        }

                        Dialog.displayDialog(Game.this, getResources().getString(R.string.conn_terminated_title),
                                message, true);
                    } else {
                        finish();
                    }
                }
            }
        });
    }

    @Override
    public void connectionStatusUpdate(final int connectionStatus) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (prefConfig.disableWarnings) {
                    return;
                }

                if (connectionStatus == MoonBridge.CONN_STATUS_POOR) {
                    if (prefConfig.bitrate > 5000) {
                        notificationOverlayView.setText(getResources().getString(R.string.slow_connection_msg));
                    } else {
                        notificationOverlayView.setText(getResources().getString(R.string.poor_connection_msg));
                    }

                    requestedNotificationOverlayVisibility = View.VISIBLE;
                } else if (connectionStatus == MoonBridge.CONN_STATUS_OKAY) {
                    requestedNotificationOverlayVisibility = View.GONE;
                }

                if (!isHidingOverlays) {
                    notificationOverlayView.setVisibility(requestedNotificationOverlayVisibility);
                }
            }
        });
    }

    @Override
    public void connectionStarted() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (spinner != null) {
                    spinner.dismiss();
                    spinner = null;
                }

                connected = true;
                connecting = false;

                // The activity state could have changed before our runnable was scheduled
                if (isFinishing() || isDestroyed()) {
                    return;
                }

                updatePipAutoEnter();

                // Hide the mouse cursor now after a short delay.
                // Doing it before dismissing the spinner seems to be undone
                // when the spinner gets displayed. On Android Q, even now
                // is too early to capture. We will delay a second to allow
                // the spinner to dismiss before capturing.
                Handler h = new Handler();
                h.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        setInputGrabState(true);
                    }
                }, 500);

                // Keep the display on
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

                // Update GameManager state to indicate we're in game
                UiHelper.notifyStreamConnected(Game.this);

                hideSystemUi(1000);
            }
        });

        // Report this shortcut being used (off the main thread to prevent ANRs)
        ComputerDetails computer = new ComputerDetails();
        computer.name = pcName;
        computer.uuid = Game.this.getIntent().getStringExtra(EXTRA_PC_UUID);
        ShortcutHelper shortcutHelper = new ShortcutHelper(this);
        shortcutHelper.reportComputerShortcutUsed(computer);
        if (appName != null) {
            // This may be null if launched from the "Resume Session" PC context menu item
            shortcutHelper.reportGameLaunched(computer, app);
        }
    }

    @Override
    public void displayMessage(final String message) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(Game.this, message, Toast.LENGTH_LONG).show();
            }
        });
    }

    @Override
    public void displayTransientMessage(final String message) {
        if (!prefConfig.disableWarnings) {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    Toast.makeText(Game.this, message, Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    @Override
    public void rumble(short controllerNumber, short lowFreqMotor, short highFreqMotor) {
        controllerHandler.handleRumble(controllerNumber, lowFreqMotor, highFreqMotor);
    }

    @Override
    public void rumbleTriggers(short controllerNumber, short leftTrigger, short rightTrigger) {
        controllerHandler.handleRumbleTriggers(controllerNumber, leftTrigger, rightTrigger);
    }

    @Override
    public void setHdrMode(boolean enabled, byte[] hdrMetadata) {
        LimeLog.info("Display HDR mode: " + (enabled ? "enabled" : "disabled"));
        decoderRenderer.setHdrMode(enabled, hdrMetadata);
    }

    @Override
    public void setMotionEventState(short controllerNumber, byte motionType, short reportRateHz) {
        controllerHandler.handleSetMotionEventState(controllerNumber, motionType, reportRateHz);
    }

    @Override
    public void setControllerLED(short controllerNumber, byte r, byte g, byte b) {
        controllerHandler.handleSetControllerLED(controllerNumber, r, g, b);
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (!surfaceCreated) {
            throw new IllegalStateException("Surface changed before creation!");
        }

        if (!attemptedConnection) {
            attemptedConnection = true;
            connecting = true;

            // Update GameManager state to indicate we're "loading" while connecting
            UiHelper.notifyStreamConnecting(Game.this);

            decoderRenderer.setRenderTarget(holder);

            VulkanVideoConfig vkCfg = VulkanVideoConfig.fromPreferences(prefConfig);
            if (vkCfg.isAnyEffectEnabled()) {
                if (willStreamHdr) {
                    LimeLog.info("Bypassing 8-bit Vulkan upscaler/post-processing for HDR10 stream");
                    if (!prefConfig.disableWarnings) {
                        Toast.makeText(Game.this, R.string.vulkan_upscaler_hdr_bypass_toast, Toast.LENGTH_LONG).show();
                    }
                } else if (Build.VERSION.SDK_INT >= VulkanVideoConfig.MIN_API_LEVEL && VulkanVideoBridge.isSupported()) {
                    boolean allowDrop = prefConfig.framePacing != PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS
                            && prefConfig.framePacing != PreferenceConfiguration.FRAME_PACING_CAP_FPS;
                    int csHint = VulkanVideoBridge.COLOR_SPACE_AUTO;
                    int preferredCs = decoderRenderer.getPreferredColorSpace();
                    if (preferredCs == MoonBridge.COLORSPACE_REC_709) {
                        csHint = VulkanVideoBridge.COLOR_SPACE_BT709;
                    } else if (preferredCs == MoonBridge.COLORSPACE_REC_601) {
                        csHint = VulkanVideoBridge.COLOR_SPACE_BT601;
                    }
                    final VulkanVideoBridge bridge = new VulkanVideoBridge(vkCfg);
                    bridge.setAdpfHintHelper(decoderRenderer.getAdpfHintHelper());
                    bridge.setFallbackListener(reason -> runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) {
                            return;
                        }
                        if (vulkanVideoBridge == bridge) {
                            vulkanVideoBridge = null;
                            decoderRenderer.setVulkanStatusProvider(null);
                            if (streamView != null && streamView.getHolder().getSurface().isValid()) {
                                decoderRenderer.switchOutputSurfaceLive(streamView.getHolder().getSurface());
                            }
                            bridge.stopPresentation();
                            new Thread(bridge::release, "VulkanFallbackRelease").start();
                            if (!prefConfig.disableWarnings) {
                                Toast.makeText(Game.this, R.string.vulkan_upscaler_fallback_toast, Toast.LENGTH_LONG).show();
                            }
                        }
                    }));
                    decoderRenderer.setHdrVulkanBypassListener(() -> runOnUiThread(() -> {
                        if (vulkanVideoBridge == bridge) {
                            vulkanVideoBridge = null;
                            decoderRenderer.setVulkanStatusProvider(null);
                            bridge.stopPresentation();
                            new Thread(bridge::release, "VulkanHdrBypassRelease").start();
                            if (!prefConfig.disableWarnings) {
                                Toast.makeText(Game.this, R.string.vulkan_upscaler_hdr_bypass_toast, Toast.LENGTH_LONG).show();
                            }
                        }
                    }));
                    if (bridge.start(Game.this, holder.getSurface(), width, height, prefConfig.width, prefConfig.height,
                            allowDrop, csHint, prefConfig.fullRange)) {
                        vulkanVideoBridge = bridge;
                        decoderRenderer.setOutputSurfaceOverride(bridge.getDecoderInputSurface());
                        decoderRenderer.setVulkanStatusProvider(new MediaCodecDecoderRenderer.VulkanStatusProvider() {
                            @Override
                            public String getActivePipelineBadge() {
                                VulkanVideoBridge active = vulkanVideoBridge;
                                return active != null ? active.getRuntimePipelineBadge() : "Off";
                            }

                            @Override
                            public float getLastFrameGpuMs() {
                                VulkanVideoBridge active = vulkanVideoBridge;
                                return active != null ? active.getLastFrameGpuMs() : -1.0f;
                            }
                        });
                    } else {
                        bridge.release();
                        if (!prefConfig.disableWarnings) {
                            Toast.makeText(Game.this, R.string.vulkan_upscaler_fallback_toast, Toast.LENGTH_LONG).show();
                        }
                    }
                } else if (Build.VERSION.SDK_INT >= VulkanVideoConfig.MIN_API_LEVEL && !prefConfig.disableWarnings) {
                    Toast.makeText(Game.this, R.string.vulkan_upscaler_fallback_toast, Toast.LENGTH_LONG).show();
                }
            }

            audioRenderer = new SwitchableAudioRenderer(
                    Game.this, prefConfig.enableAudioFx, prefConfig.playClientAudio, prefConfig.audioBackend);
            conn.start(audioRenderer,
                    decoderRenderer, Game.this);
        } else if (vulkanVideoBridge != null) {
            vulkanVideoBridge.onSurfaceResized(width, height);
        }
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        float desiredFrameRate;

        surfaceCreated = true;

        // If stream FPS exceeds display max Hz (e.g. unlockFps 144 FPS on a 120 Hz LTPO panel),
        // do NOT pass prefConfig.fps with FIXED_SOURCE, or SurfaceFlinger's RefreshRateSelector
        // drops LTPO panels down to an exact divisor like 48 Hz (144/48=3) or 30 Hz (90/30=3).
        boolean exceedsDisplayRefresh = desiredRefreshRate > 0f && desiredRefreshRate < prefConfig.fps - 0.5f;
        int frameRateCompatibility;
        if (exceedsDisplayRefresh) {
            desiredFrameRate = desiredRefreshRate;
            frameRateCompatibility = Surface.FRAME_RATE_COMPATIBILITY_DEFAULT;
        } else if (mayReduceRefreshRate()) {
            desiredFrameRate = prefConfig.fps;
            frameRateCompatibility = Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE;
        } else {
            desiredFrameRate = desiredRefreshRate;
            frameRateCompatibility = Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE;
        }

        // Tell the OS about our frame rate to allow it to adapt the display refresh rate appropriately
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            holder.getSurface().setFrameRate(desiredFrameRate,
                    frameRateCompatibility,
                    Surface.CHANGE_FRAME_RATE_ALWAYS);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            holder.getSurface().setFrameRate(desiredFrameRate,
                    frameRateCompatibility);
        }

        // Disable producer throttling on the underlying surface for reduced latency
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            holder.getSurface().setProducerThrottlingEnabled(false);
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        if (!surfaceCreated) {
            throw new IllegalStateException("Surface destroyed before creation!");
        }

        if (vulkanVideoBridge != null) {
            vulkanVideoBridge.stopPresentation();
        }

        if (attemptedConnection && !reconnectingForHostAudio) {
            // Let the decoder know immediately that the surface is gone
            decoderRenderer.prepareForStop();

            if (connected) {
                stopConnection();
            }
        }
    }

    @Override
    public void mouseMove(int deltaX, int deltaY) {
        double speedMultiplier = prefConfig.getPhysicalMouseSpeedMultiplier();
        short scaledX = evdevMouseScaler.scaleX(deltaX, speedMultiplier);
        short scaledY = evdevMouseScaler.scaleY(deltaY, speedMultiplier);
        if (scaledX != 0 || scaledY != 0) {
            conn.sendMouseMove(scaledX, scaledY);
        }
    }

    @Override
    public void mouseButtonEvent(int buttonId, boolean down) {
        byte buttonIndex;

        switch (buttonId) {
            case EvdevListener.BUTTON_LEFT:
                buttonIndex = MouseButtonPacket.BUTTON_LEFT;
                break;
            case EvdevListener.BUTTON_MIDDLE:
                buttonIndex = MouseButtonPacket.BUTTON_MIDDLE;
                break;
            case EvdevListener.BUTTON_RIGHT:
                buttonIndex = MouseButtonPacket.BUTTON_RIGHT;
                break;
            case EvdevListener.BUTTON_X1:
                buttonIndex = MouseButtonPacket.BUTTON_X1;
                break;
            case EvdevListener.BUTTON_X2:
                buttonIndex = MouseButtonPacket.BUTTON_X2;
                break;
            default:
                LimeLog.warning("Unhandled button: " + buttonId);
                return;
        }

        if (down) {
            if (streamView != null) {
                streamView.resetImeTextBuffer();
            }
            conn.sendMouseButtonDown(buttonIndex);
        } else {
            conn.sendMouseButtonUp(buttonIndex);
        }
    }

    @Override
    public void mouseVScroll(byte amount) {
        conn.sendMouseScroll(amount);
    }

    @Override
    public void mouseHScroll(byte amount) {
        conn.sendMouseHScroll(amount);
    }

    @Override
    public void keyboardEvent(final boolean buttonDown, final short keyCode) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || conn == null) {
                return;
            }
            if (buttonDown && streamView != null) {
                streamView.resetImeTextBuffer();
            }
            short keyMap = keyboardTranslator.translate(keyCode, -1);
            if (keyMap != 0) {
                // handleSpecialKeys() takes the Android keycode and may touch UI
                if (handleSpecialKeys(keyCode, buttonDown)) {
                    return;
                }

                if (buttonDown) {
                    sendHostKey(keyMap, KeyboardPacket.KEY_DOWN, getModifierState(keyCode), (byte) 0);
                } else {
                    sendHostKey(keyMap, KeyboardPacket.KEY_UP, getModifierState(keyCode), (byte) 0);
                }
            }
        });
    }

    @Override
    public void onSystemUiVisibilityChange(int visibility) {
        // Don't do anything if we're not connected
        if (!connected) {
            return;
        }

        // This flag is set for all devices
        if ((visibility & View.SYSTEM_UI_FLAG_FULLSCREEN) == 0) {
            hideSystemUi(2000);
        } else if ((visibility & View.SYSTEM_UI_FLAG_HIDE_NAVIGATION) == 0) {
            hideSystemUi(2000);
        }
    }

    private void syncFloatButtonWithPerfOverlay() {
        if (performanceOverlayView == null) {
            return;
        }
        boolean visible = performanceOverlayView.getVisibility() == View.VISIBLE;
        int bottomPx = visible ? performanceOverlayView.getBottom() : 0;
        if (visible && bottomPx <= 0) {
            performanceOverlayView.post(() -> {
                if (performanceOverlayView != null) {
                    boolean nowVisible = performanceOverlayView.getVisibility() == View.VISIBLE;
                    updateFloatButtonPerfOverlayAvoidance(nowVisible, nowVisible ? performanceOverlayView.getBottom() : 0);
                }
            });
            return;
        }
        updateFloatButtonPerfOverlayAvoidance(visible, bottomPx);
    }

    @Override
    public void onPerfUpdate(final String text) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                performanceOverlayView.setText(text);
            }
        });
    }

    @Override
    public void onUsbPermissionPromptStarting() {
        // Disable PiP auto-enter while the USB permission prompt is on-screen. This prevents
        // us from entering PiP while the user is interacting with the OS permission dialog.
        suppressPipRefCount++;
        updatePipAutoEnter();
    }

    @Override
    public void onUsbPermissionPromptCompleted() {
        suppressPipRefCount--;
        updatePipAutoEnter();
    }

    @Override
    public boolean onKey(View view, int keyCode, KeyEvent keyEvent) {
        switch (keyEvent.getAction()) {
            case KeyEvent.ACTION_DOWN:
                return handleKeyDown(keyEvent);
            case KeyEvent.ACTION_UP:
                return handleKeyUp(keyEvent);
            case KeyEvent.ACTION_MULTIPLE:
                return handleKeyMultiple(keyEvent);
            default:
                return false;
        }
    }
}
