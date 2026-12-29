package com.limelight;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.net.UnknownHostException;

import com.limelight.binding.PlatformBinding;
import com.limelight.binding.crypto.AndroidCryptoProvider;
import com.limelight.computers.ComputerManagerListener;
import com.limelight.computers.ComputerManagerService;
import com.limelight.grid.PcGridAdapter;
import com.limelight.grid.assets.DiskAssetLoader;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.http.NvApp;
import com.limelight.nvstream.http.NvHTTP;
import com.limelight.nvstream.http.PairingManager;
import com.limelight.nvstream.http.PairingManager.PairState;
import com.limelight.nvstream.wol.WakeOnLanSender;
import com.limelight.preferences.AddComputerManually;
import com.limelight.preferences.GlPreferences;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.preferences.StreamSettings;
import com.limelight.ui.AdapterFragment;
import com.limelight.ui.AdapterFragmentCallbacks;
import com.limelight.ui.glass.GlassMenuData;
import com.limelight.ui.glass.PcViewGlassCallbacks;
import com.limelight.ui.glass.PcViewGlassController;
import com.limelight.ui.glass.PcViewGlassHost;
import com.limelight.utils.Dialog;
import com.limelight.utils.HelpLauncher;
import com.limelight.utils.M3MenuHelper;
import java.util.ArrayList;
import java.util.List;
import com.limelight.utils.ServerHelper;
import com.limelight.utils.ShortcutHelper;
import com.limelight.utils.SpinnerDialog;
import com.limelight.utils.UiHelper;

import androidx.appcompat.app.AppCompatActivity;
import android.app.ActivityManager;
import android.app.Service;
import android.content.ComponentName;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.Configuration;
import android.opengl.GLSurfaceView;
import android.os.Build;
import android.os.Bundle;
import android.os.IBinder;
import android.preference.PreferenceManager;
import android.view.ContextMenu;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ContextMenu.ContextMenuInfo;
import android.view.View.OnClickListener;
import android.widget.AbsListView;
import android.widget.AdapterView;
import android.widget.AdapterView.OnItemClickListener;
import android.widget.ImageButton;
import android.widget.RelativeLayout;
import android.widget.Toast;
import android.widget.AdapterView.AdapterContextMenuInfo;

import org.xmlpull.v1.XmlPullParserException;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class PcView extends AppCompatActivity implements AdapterFragmentCallbacks {
    private RelativeLayout noPcFoundLayout;
    private PcGridAdapter pcGridAdapter;
    private ShortcutHelper shortcutHelper;
    private ComputerManagerService.ComputerManagerBinder managerBinder;
    private boolean serviceBound = false;
    private volatile boolean freezeUpdates, runningPolling, inForeground, completeOnCreateCalled;
    private boolean isGlassUi;
    private PcViewGlassController glassController;
    private final Object pairingLock = new Object();
    private boolean pairingInProgress = false;
    private boolean pairingCancelRequested = false;
    private String activePairingPin = null;
    private NvHTTP activePairingHttp = null;
    private Dialog activePairingPinDialog = null;
    private SpinnerDialog activePairingSpinner = null;
    private final ServiceConnection serviceConnection = new ServiceConnection() {
        public void onServiceConnected(ComponentName className, IBinder binder) {
            final ComputerManagerService.ComputerManagerBinder localBinder =
                    ((ComputerManagerService.ComputerManagerBinder)binder);

            // Wait in a separate thread to avoid stalling the UI
            new Thread() {
                @Override
                public void run() {
                    // Wait for the binder to be ready
                    localBinder.waitForReady();

                    // Now make the binder visible
                    managerBinder = localBinder;

                    // Start updates
                    startComputerUpdates();

                    // Force a keypair to be generated early to avoid discovery delays
                    new AndroidCryptoProvider(PcView.this).getClientCertificate();
                }
            }.start();
        }

        public void onServiceDisconnected(ComponentName className) {
            managerBinder = null;
        }
    };

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        // Only reinitialize views if completeOnCreate() was called
        // before this callback. If it was not, completeOnCreate() will
        // handle initializing views with the config change accounted for.
        // This is not prone to races because both callbacks are invoked
        // in the main thread.
        if (completeOnCreateCalled && !isGlassUi) {
            // Reinitialize views just in case orientation changed
            initializeViews();
        }
    }

    private final static int PAIR_ID = 2;
    private final static int UNPAIR_ID = 3;
    private final static int WOL_ID = 4;
    private final static int DELETE_ID = 5;
    private final static int RESUME_ID = 6;
    private final static int QUIT_ID = 7;
    private final static int VIEW_DETAILS_ID = 8;
    private final static int FULL_APP_LIST_ID = 9;
    private final static int TEST_NETWORK_ID = 10;
    private final static int GAMESTREAM_EOL_ID = 11;

    private void handleComputerClick(ComputerObject computer) {
        if (computer.details.state == ComputerDetails.State.UNKNOWN ||
            computer.details.state == ComputerDetails.State.OFFLINE) {
            // Open the context menu if a PC is offline or refreshing
            showComputerMenu(computer);
        } else if (computer.details.pairState != PairState.PAIRED) {
            // Pair an unpaired machine by default
            doPair(computer.details);
        } else {
            doAppList(computer.details, false, false);
        }
    }

    private void syncGlassComputers() {
        if (isGlassUi && glassController != null && pcGridAdapter != null) {
            glassController.updateComputers(pcGridAdapter.getCurrentItems());
        }
    }

    private void initializeViews() {
        isGlassUi = UiHelper.isLiquidGlassEnabled(this);

        // Allow floating expanded PiP overlays while browsing PCs
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            setShouldDockBigOverlays(false);
        }

        // Set default preferences if we've never been run
        PreferenceManager.setDefaultValues(this, R.xml.preferences, false);

        // Set the correct layout for the PC grid
        pcGridAdapter.updateLayoutWithPreferences(this, PreferenceConfiguration.readPreferences(this));

        if (isGlassUi) {
            if (glassController == null) {
                glassController = new PcViewGlassController();
                boolean showHelp = !getPackageManager().hasSystemFeature("amazon.hardware.fire_tv");
                glassController.setFlags(showHelp, UiHelper.isTvMode(this));
                setContentView(PcViewGlassHost.createView(this, glassController, new PcViewGlassCallbacks() {
                    @Override
                    public void onComputerClicked(ComputerObject computer) {
                        handleComputerClick(computer);
                    }

                    @Override
                    public void onComputerLongClicked(ComputerObject computer) {
                        showComputerMenu(computer);
                    }

                    @Override
                    public void onSettingsClicked() {
                        startActivity(new Intent(PcView.this, StreamSettings.class));
                    }

                    @Override
                    public void onAddComputerClicked() {
                        startActivity(new Intent(PcView.this, AddComputerManually.class));
                    }

                    @Override
                    public void onHelpClicked() {
                        HelpLauncher.launchSetupGuide(PcView.this);
                    }
                }));
                UiHelper.notifyNewRootView(this);
            }
            syncGlassComputers();
            return;
        }

        setContentView(R.layout.activity_pc_view);

        UiHelper.notifyNewRootView(this);

        // Setup the list view
        View settingsButton = findViewById(R.id.settingsButton);
        View addComputerButton = findViewById(R.id.manuallyAddPc);
        View helpButton = findViewById(R.id.helpButton);

        settingsButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(PcView.this, StreamSettings.class));
            }
        });
        addComputerButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(PcView.this, AddComputerManually.class);
                startActivity(i);
            }
        });
        helpButton.setOnClickListener(new OnClickListener() {
            @Override
            public void onClick(View v) {
                HelpLauncher.launchSetupGuide(PcView.this);
            }
        });

        // Amazon review didn't like the help button because the wiki was not entirely
        // navigable via the Fire TV remote (though the relevant parts were). Let's hide
        // it on Fire TV.
        if (getPackageManager().hasSystemFeature("amazon.hardware.fire_tv")) {
            helpButton.setVisibility(View.GONE);
        }

        getFragmentManager().beginTransaction()
            .replace(R.id.pcFragmentContainer, new AdapterFragment())
            .commitAllowingStateLoss();

        noPcFoundLayout = findViewById(R.id.no_pc_found_layout);
        if (pcGridAdapter.getCount() == 0) {
            noPcFoundLayout.setVisibility(View.VISIBLE);
        }
        else {
            noPcFoundLayout.setVisibility(View.GONE);
        }
        pcGridAdapter.notifyDataSetChanged();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiHelper.setLocale(this);

        // Assume we're in the foreground when created to avoid a race
        // between binding to CMS and onResume()
        inForeground = true;

        // Create a GLSurfaceView to fetch GLRenderer unless we have
        // a cached result already.
        final GlPreferences glPrefs = GlPreferences.readPreferences(this);
        if (!glPrefs.savedFingerprint.equals(Build.FINGERPRINT) || glPrefs.glRenderer.isEmpty()) {
            GLSurfaceView surfaceView = new GLSurfaceView(this);
            surfaceView.setRenderer(new GLSurfaceView.Renderer() {
                @Override
                public void onSurfaceCreated(GL10 gl10, EGLConfig eglConfig) {
                    // Save the GLRenderer string so we don't need to do this next time
                    glPrefs.glRenderer = gl10.glGetString(GL10.GL_RENDERER);
                    glPrefs.savedFingerprint = Build.FINGERPRINT;
                    glPrefs.writePreferences();

                    LimeLog.info("Fetched GL Renderer: " + glPrefs.glRenderer);

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) {
                                return;
                            }
                            completeOnCreate();
                        }
                    });
                }

                @Override
                public void onSurfaceChanged(GL10 gl10, int i, int i1) {
                }

                @Override
                public void onDrawFrame(GL10 gl10) {
                }
            });
            setContentView(surfaceView);
        }
        else {
            LimeLog.info("Cached GL Renderer: " + glPrefs.glRenderer);
            completeOnCreate();
        }
    }

    private void completeOnCreate() {
        completeOnCreateCalled = true;

        shortcutHelper = new ShortcutHelper(this);

        UiHelper.setLocale(this);

        // Bind to the computer manager service
        serviceBound = bindService(new Intent(PcView.this, ComputerManagerService.class), serviceConnection,
                Service.BIND_AUTO_CREATE);

        pcGridAdapter = new PcGridAdapter(this, PreferenceConfiguration.readPreferences(this));

        initializeViews();
    }

    private void startComputerUpdates() {
        // Only allow polling to start if we're bound to CMS, polling is not already running,
        // and our activity is in the foreground.
        if (managerBinder != null && !runningPolling && inForeground) {
            freezeUpdates = false;
            managerBinder.startPolling(new ComputerManagerListener() {
                @Override
                public void notifyComputerUpdated(final ComputerDetails details) {
                    if (!freezeUpdates) {
                        PcView.this.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                updateComputer(details);
                            }
                        });

                        // Add a launcher shortcut for this PC (off the main thread to prevent ANRs)
                        if (details.pairState == PairState.PAIRED) {
                            shortcutHelper.createAppViewShortcutForOnlineHost(details);
                        }
                    }
                }
            });
            runningPolling = true;
        }
    }

    private void stopComputerUpdates(boolean wait) {
        if (managerBinder != null) {
            if (!runningPolling) {
                return;
            }

            freezeUpdates = true;

            managerBinder.stopPolling();

            if (wait) {
                managerBinder.waitForPollingStopped();
            }

            runningPolling = false;
        }
    }

    @Override
    public void onDestroy() {
        super.onDestroy();

        cancelActivePairing();

        if (serviceBound) {
            serviceBound = false;
            try {
                unbindService(serviceConnection);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        UiHelper.applyWindowSurfaceColors(this);

        // Display a decoder crash notification if we've returned after a crash
        UiHelper.showDecoderCrashDialog(this);

        inForeground = true;

        boolean hasActivePair;
        String pendingPin;
        synchronized (pairingLock) {
            hasActivePair = pairingInProgress;
            pendingPin = activePairingPin;
        }
        if (hasActivePair) {
            if (pendingPin != null) {
                showActivePairingPinDialog();
            }
        } else {
            startComputerUpdates();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();

        inForeground = false;
        stopComputerUpdates(false);
    }

    @Override
    protected void onStop() {
        super.onStop();

        synchronized (pairingLock) {
            activePairingPinDialog = null;
            activePairingSpinner = null;
        }
        SpinnerDialog.closeDialogs(this);
        Dialog.closeDialogs();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
    }

    private void showComputerMenu(final ComputerObject computer) {
        if (computer == null) {
            return;
        }
        stopComputerUpdates(false);

        String subtitle;
        int headerIcon = R.drawable.ic_computer;
        switch (computer.details.state) {
            case ONLINE:
                subtitle = getResources().getString(R.string.pcview_menu_header_online);
                break;
            case OFFLINE:
                headerIcon = R.drawable.ic_pc_offline;
                subtitle = getResources().getString(R.string.pcview_menu_header_offline);
                break;
            case UNKNOWN:
            default:
                subtitle = getResources().getString(R.string.pcview_menu_header_unknown);
                break;
        }

        List<M3MenuHelper.MenuOption> options = new ArrayList<>();
        if (computer.details.state == ComputerDetails.State.OFFLINE ||
                computer.details.state == ComputerDetails.State.UNKNOWN) {
            options.add(M3MenuHelper.MenuOption.primary(WOL_ID,
                    getResources().getString(R.string.pcview_menu_send_wol), R.drawable.ic_m3_network));
            options.add(M3MenuHelper.MenuOption.action(GAMESTREAM_EOL_ID,
                    getResources().getString(R.string.pcview_menu_eol), R.drawable.ic_help));
        } else if (computer.details.pairState != PairState.PAIRED) {
            options.add(M3MenuHelper.MenuOption.primary(PAIR_ID,
                    getResources().getString(R.string.pcview_menu_pair_pc), R.drawable.ic_lock));
            if (computer.details.nvidiaServer) {
                options.add(M3MenuHelper.MenuOption.action(GAMESTREAM_EOL_ID,
                        getResources().getString(R.string.pcview_menu_eol), R.drawable.ic_help));
            }
        } else {
            if (computer.details.runningGameId != 0) {
                options.add(M3MenuHelper.MenuOption.primary(RESUME_ID,
                        getResources().getString(R.string.applist_menu_resume), R.drawable.ic_play));
                options.add(M3MenuHelper.MenuOption.destructive(QUIT_ID,
                        getResources().getString(R.string.applist_menu_quit), R.drawable.ic_m3_stop));
            }
            if (computer.details.nvidiaServer) {
                options.add(M3MenuHelper.MenuOption.action(GAMESTREAM_EOL_ID,
                        getResources().getString(R.string.pcview_menu_eol), R.drawable.ic_help));
            }
            options.add(M3MenuHelper.MenuOption.action(FULL_APP_LIST_ID,
                    getResources().getString(R.string.pcview_menu_app_list), R.drawable.ic_m3_visibility));
        }

        options.add(M3MenuHelper.MenuOption.action(TEST_NETWORK_ID,
                getResources().getString(R.string.pcview_menu_test_network), R.drawable.ic_m3_network));
        options.add(M3MenuHelper.MenuOption.action(VIEW_DETAILS_ID,
                getResources().getString(R.string.pcview_menu_details), R.drawable.ic_m3_info));
        options.add(M3MenuHelper.MenuOption.destructive(DELETE_ID,
                getResources().getString(R.string.pcview_menu_delete_pc), R.drawable.ic_m3_delete));

        if (isGlassUi && glassController != null) {
            glassController.showMenu(GlassMenuData.create(
                    computer.details.name,
                    subtitle,
                    headerIcon,
                    options,
                    new M3MenuHelper.OnMenuOptionSelectedListener() {
                        @Override
                        public void onOptionSelected(M3MenuHelper.MenuOption option) {
                            glassController.dismissMenu();
                            handleComputerMenuAction(option.id, computer);
                            startComputerUpdates();
                        }
                    },
                    new Runnable() {
                        @Override
                        public void run() {
                            glassController.dismissMenu();
                            startComputerUpdates();
                        }
                    }
            ));
            return;
        }

        M3MenuHelper.showMenu(
                this,
                computer.details.name,
                subtitle,
                headerIcon,
                options,
                new M3MenuHelper.OnMenuOptionSelectedListener() {
                    @Override
                    public void onOptionSelected(M3MenuHelper.MenuOption option) {
                        handleComputerMenuAction(option.id, computer);
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        startComputerUpdates();
                    }
                }
        );
    }

    private void handleComputerMenuAction(int itemId, final ComputerObject computer) {
        switch (itemId) {
            case PAIR_ID:
                doPair(computer.details);
                break;
            case UNPAIR_ID:
                doUnpair(computer.details);
                break;
            case WOL_ID:
                doWakeOnLan(computer.details);
                break;
            case DELETE_ID:
                if (ActivityManager.isUserAMonkey()) {
                    LimeLog.info("Ignoring delete PC request from monkey");
                    return;
                }
                UiHelper.displayDeletePcConfirmationDialog(this, computer.details, new Runnable() {
                    @Override
                    public void run() {
                        if (managerBinder == null) {
                            Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
                            return;
                        }
                        removeComputer(computer.details);
                    }
                }, null);
                break;
            case FULL_APP_LIST_ID:
                doAppList(computer.details, false, true);
                break;
            case RESUME_ID:
                if (managerBinder == null) {
                    Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
                    return;
                }
                ServerHelper.doStart(this, new NvApp("app", computer.details.runningGameId, false), computer.details, managerBinder);
                break;
            case QUIT_ID:
                if (managerBinder == null) {
                    Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
                    return;
                }
                UiHelper.displayQuitConfirmationDialog(this, new Runnable() {
                    @Override
                    public void run() {
                        ServerHelper.doQuit(PcView.this, computer.details,
                                new NvApp("app", 0, false), managerBinder, null);
                    }
                }, null);
                break;
            case VIEW_DETAILS_ID:
                Dialog.displayDialog(PcView.this, getResources().getString(R.string.title_details), computer.details.toString(), false);
                break;
            case TEST_NETWORK_ID:
                ServerHelper.doNetworkTest(PcView.this);
                break;
            case GAMESTREAM_EOL_ID:
                HelpLauncher.launchGameStreamEolFaq(PcView.this);
                break;
        }
    }

    @Override
    public void onCreateContextMenu(ContextMenu menu, View v, ContextMenuInfo menuInfo) {
        stopComputerUpdates(false);

        // Call superclass
        super.onCreateContextMenu(menu, v, menuInfo);
                
        AdapterContextMenuInfo info = (AdapterContextMenuInfo) menuInfo;
        ComputerObject computer = (ComputerObject) pcGridAdapter.getItem(info.position);

        // Add a header with PC status details
        menu.clearHeader();
        String headerTitle = computer.details.name + " - ";
        switch (computer.details.state)
        {
            case ONLINE:
                headerTitle += getResources().getString(R.string.pcview_menu_header_online);
                break;
            case OFFLINE:
                menu.setHeaderIcon(R.drawable.ic_pc_offline);
                headerTitle += getResources().getString(R.string.pcview_menu_header_offline);
                break;
            case UNKNOWN:
                headerTitle += getResources().getString(R.string.pcview_menu_header_unknown);
                break;
        }

        menu.setHeaderTitle(headerTitle);

        // Inflate the context menu
        if (computer.details.state == ComputerDetails.State.OFFLINE ||
            computer.details.state == ComputerDetails.State.UNKNOWN) {
            menu.add(Menu.NONE, WOL_ID, 1, getResources().getString(R.string.pcview_menu_send_wol));
            menu.add(Menu.NONE, GAMESTREAM_EOL_ID, 2, getResources().getString(R.string.pcview_menu_eol));
        }
        else if (computer.details.pairState != PairState.PAIRED) {
            menu.add(Menu.NONE, PAIR_ID, 1, getResources().getString(R.string.pcview_menu_pair_pc));
            if (computer.details.nvidiaServer) {
                menu.add(Menu.NONE, GAMESTREAM_EOL_ID, 2, getResources().getString(R.string.pcview_menu_eol));
            }
        }
        else {
            if (computer.details.runningGameId != 0) {
                menu.add(Menu.NONE, RESUME_ID, 1, getResources().getString(R.string.applist_menu_resume));
                menu.add(Menu.NONE, QUIT_ID, 2, getResources().getString(R.string.applist_menu_quit));
            }

            if (computer.details.nvidiaServer) {
                menu.add(Menu.NONE, GAMESTREAM_EOL_ID, 3, getResources().getString(R.string.pcview_menu_eol));
            }

            menu.add(Menu.NONE, FULL_APP_LIST_ID, 4, getResources().getString(R.string.pcview_menu_app_list));
        }

        menu.add(Menu.NONE, TEST_NETWORK_ID, 5, getResources().getString(R.string.pcview_menu_test_network));
        menu.add(Menu.NONE, DELETE_ID, 6, getResources().getString(R.string.pcview_menu_delete_pc));
        menu.add(Menu.NONE, VIEW_DETAILS_ID, 7,  getResources().getString(R.string.pcview_menu_details));
    }

    @Override
    public void onContextMenuClosed(Menu menu) {
        // For some reason, this gets called again _after_ onPause() is called on this activity.
        // startComputerUpdates() manages this and won't actual start polling until the activity
        // returns to the foreground.
        startComputerUpdates();
    }

    private void showActivePairingPinDialog() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                final String pinStr;
                synchronized (pairingLock) {
                    if (!pairingInProgress || activePairingPin == null || !inForeground || isFinishing()) {
                        return;
                    }
                    pinStr = activePairingPin;
                    if (activePairingPinDialog != null) {
                        activePairingPinDialog.dismiss();
                        activePairingPinDialog = null;
                    }
                    activePairingPinDialog = Dialog.displayDialogWithHandle(
                            PcView.this,
                            getResources().getString(R.string.pair_pairing_title),
                            getResources().getString(R.string.pair_pairing_msg) + " " + pinStr + "\n\n" +
                                    getResources().getString(R.string.pair_pairing_help),
                            getResources().getString(R.string.applist_menu_cancel),
                            new Runnable() {
                                @Override
                                public void run() {
                                    cancelActivePairing();
                                }
                            }
                    );
                }
            }
        });
    }

    private void cancelActivePairing() {
        final NvHTTP httpToCancel;
        final Dialog pinDialogToDismiss;
        final SpinnerDialog spinnerToDismiss;
        synchronized (pairingLock) {
            if (!pairingInProgress) {
                return;
            }
            pairingCancelRequested = true;
            httpToCancel = activePairingHttp;
            pinDialogToDismiss = activePairingPinDialog;
            activePairingPinDialog = null;
            spinnerToDismiss = activePairingSpinner;
            activePairingSpinner = null;
            activePairingPin = null;
        }
        if (pinDialogToDismiss != null) {
            pinDialogToDismiss.dismiss();
        }
        if (spinnerToDismiss != null) {
            spinnerToDismiss.dismiss();
        }
        if (httpToCancel != null) {
            httpToCancel.cancelActivePairing();
            new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        httpToCancel.unpair();
                    } catch (IOException ignored) {
                    }
                }
            }).start();
        }
    }

    private void doPair(final ComputerDetails computer) {
        if (computer.state == ComputerDetails.State.OFFLINE || computer.activeAddress == null) {
            Toast.makeText(PcView.this, getResources().getString(R.string.pair_pc_offline), Toast.LENGTH_SHORT).show();
            return;
        }
        if (managerBinder == null) {
            Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
            return;
        }

        synchronized (pairingLock) {
            if (pairingInProgress) {
                // Never spawn a second concurrent pairing request (which causes Sunshine/Apollo
                // to reject with "A pairing session with this uniqueid already exists" and wipe
                // out the active PIN dialog). If we already have a live PIN, simply re-display it.
                if (activePairingPin != null) {
                    showActivePairingPinDialog();
                }
                return;
            }
            pairingInProgress = true;
            pairingCancelRequested = false;
            activePairingPin = null;
            activePairingHttp = null;
            activePairingPinDialog = null;
        }

        final SpinnerDialog prepSpinner = SpinnerDialog.displayDialog(
                PcView.this,
                getResources().getString(R.string.pair_pairing_title),
                getResources().getString(R.string.pairing),
                false
        );
        synchronized (pairingLock) {
            activePairingSpinner = prepSpinner;
        }

        new Thread(new Runnable() {
            @Override
            public void run() {
                NvHTTP httpConn = null;
                String message;
                boolean success = false;
                boolean cancelled = false;
                try {
                    // Stop updates and wait while pairing
                    stopComputerUpdates(true);

                    httpConn = new NvHTTP(ServerHelper.getCurrentAddressFromComputer(computer),
                            computer.httpsPort, managerBinder.getUniqueId(), computer.serverCert,
                            PlatformBinding.getCryptoProvider(PcView.this), computer.isCaTrustedIdentity());
                    boolean alreadyCancelled;
                    synchronized (pairingLock) {
                        activePairingHttp = httpConn;
                        alreadyCancelled = pairingCancelRequested;
                    }
                    if (alreadyCancelled) {
                        httpConn.cancelActivePairing();
                        throw new IOException("Pairing cancelled");
                    }
                    if (httpConn.getPairState() == PairState.PAIRED) {
                        // Don't display any toast, but open the app list
                        message = null;
                        success = true;
                    }
                    else {
                        final String serverInfo = httpConn.getServerInfo(true);
                        final String pinStr = PairingManager.generatePinString();

                        synchronized (pairingLock) {
                            activePairingPin = pinStr;
                            if (activePairingSpinner == prepSpinner) {
                                activePairingSpinner = null;
                            }
                        }
                        prepSpinner.dismiss();
                        showActivePairingPinDialog();

                        PairingManager pm = httpConn.getPairingManager();

                        PairState pairState = pm.pair(serverInfo, pinStr, computer.serverId);
                        if (pairState == PairState.PIN_WRONG) {
                            message = getResources().getString(R.string.pair_incorrect_pin);
                        }
                        else if (pairState == PairState.FAILED) {
                            if (computer.runningGameId != 0) {
                                message = getResources().getString(R.string.pair_pc_ingame);
                            }
                            else {
                                message = getResources().getString(R.string.pair_fail);
                            }
                        }
                        else if (pairState == PairState.ALREADY_IN_PROGRESS) {
                            message = getResources().getString(R.string.pair_already_in_progress);
                        }
                        else if (pairState == PairState.PAIRED) {
                            // Just navigate to the app view without displaying a toast
                            message = null;
                            success = true;

                            // Pin this certificate for later HTTPS use (null for CA-trusted hosts) and persist immediately
                            ComputerDetails managedComputer = managerBinder.getComputer(computer.uuid);
                            if (managedComputer != null) {
                                managedComputer.serverCert = pm.getPairedCert();
                                managerBinder.persistComputer(managedComputer);
                            }

                            // Invalidate reachability information after pairing to force
                            // a refresh before reading pair state again
                            managerBinder.invalidateStateForComputer(computer.uuid);
                        }
                        else {
                            // Should be no other values
                            message = null;
                        }
                    }
                } catch (UnknownHostException e) {
                    message = getResources().getString(R.string.error_unknown_host);
                } catch (FileNotFoundException e) {
                    message = getResources().getString(R.string.error_404);
                } catch (XmlPullParserException | IOException e) {
                    if (httpConn != null && httpConn.isPairingCancelled()) {
                        cancelled = true;
                        message = null;
                    } else {
                        e.printStackTrace();
                        message = e.getMessage();
                    }
                }

                final Dialog pinDialogToDismiss;
                synchronized (pairingLock) {
                    pinDialogToDismiss = activePairingPinDialog;
                    activePairingPinDialog = null;
                    if (activePairingSpinner == prepSpinner) {
                        activePairingSpinner = null;
                    }
                    activePairingPin = null;
                    activePairingHttp = null;
                    pairingCancelRequested = false;
                    pairingInProgress = false;
                }
                prepSpinner.dismiss();
                if (pinDialogToDismiss != null) {
                    pinDialogToDismiss.dismiss();
                }

                final String toastMessage = message;
                final boolean toastSuccess = success;
                final boolean wasCancelled = cancelled;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (toastSuccess) {
                            // Open the app list after a successful pairing attempt
                            doAppList(computer, true, false);
                        }
                        else {
                            if (!wasCancelled && toastMessage != null) {
                                if (inForeground && !isFinishing()) {
                                    Dialog.displayDialog(
                                            PcView.this,
                                            getResources().getString(R.string.pair_pairing_title),
                                            toastMessage,
                                            false
                                    );
                                } else {
                                    Toast.makeText(PcView.this, toastMessage, Toast.LENGTH_LONG).show();
                                }
                            }

                            // Start polling again if we're still in the foreground
                            startComputerUpdates();
                        }
                    }
                });
            }
        }).start();
    }

    private void doWakeOnLan(final ComputerDetails computer) {
        if (computer.state == ComputerDetails.State.ONLINE) {
            Toast.makeText(PcView.this, getResources().getString(R.string.wol_pc_online), Toast.LENGTH_SHORT).show();
            return;
        }

        if (computer.macAddress == null) {
            Toast.makeText(PcView.this, getResources().getString(R.string.wol_no_mac), Toast.LENGTH_SHORT).show();
            return;
        }

        new Thread(new Runnable() {
            @Override
            public void run() {
                String message;
                try {
                    WakeOnLanSender.sendWolPacket(computer);
                    message = getResources().getString(R.string.wol_waking_msg);
                } catch (IOException e) {
                    message = getResources().getString(R.string.wol_fail);
                }

                final String toastMessage = message;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(PcView.this, toastMessage, Toast.LENGTH_LONG).show();
                    }
                });
            }
        }).start();
    }

    private void doUnpair(final ComputerDetails computer) {
        if (computer.state == ComputerDetails.State.OFFLINE || computer.activeAddress == null) {
            Toast.makeText(PcView.this, getResources().getString(R.string.error_pc_offline), Toast.LENGTH_SHORT).show();
            return;
        }
        if (managerBinder == null) {
            Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
            return;
        }

        Toast.makeText(PcView.this, getResources().getString(R.string.unpairing), Toast.LENGTH_SHORT).show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                NvHTTP httpConn;
                String message;
                try {
                    httpConn = new NvHTTP(ServerHelper.getCurrentAddressFromComputer(computer),
                            computer.httpsPort, managerBinder.getUniqueId(), computer.serverCert,
                            PlatformBinding.getCryptoProvider(PcView.this), computer.isCaTrustedIdentity());
                    if (httpConn.getPairState() == PairingManager.PairState.PAIRED) {
                        httpConn.unpair();
                        if (httpConn.getPairState() == PairingManager.PairState.NOT_PAIRED) {
                            message = getResources().getString(R.string.unpair_success);
                        }
                        else {
                            message = getResources().getString(R.string.unpair_fail);
                        }
                    }
                    else {
                        message = getResources().getString(R.string.unpair_error);
                    }
                } catch (UnknownHostException e) {
                    message = getResources().getString(R.string.error_unknown_host);
                } catch (FileNotFoundException e) {
                    message = getResources().getString(R.string.error_404);
                } catch (XmlPullParserException | IOException e) {
                    message = e.getMessage();
                    e.printStackTrace();
                }

                final String toastMessage = message;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        Toast.makeText(PcView.this, toastMessage, Toast.LENGTH_LONG).show();
                    }
                });
            }
        }).start();
    }

    private void doAppList(ComputerDetails computer, boolean newlyPaired, boolean showHiddenGames) {
        if (computer.state == ComputerDetails.State.OFFLINE) {
            Toast.makeText(PcView.this, getResources().getString(R.string.error_pc_offline), Toast.LENGTH_SHORT).show();
            return;
        }
        if (managerBinder == null) {
            Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
            return;
        }

        Intent i = new Intent(this, AppView.class);
        i.putExtra(AppView.NAME_EXTRA, computer.name);
        i.putExtra(AppView.UUID_EXTRA, computer.uuid);
        i.putExtra(AppView.NEW_PAIR_EXTRA, newlyPaired);
        i.putExtra(AppView.SHOW_HIDDEN_APPS_EXTRA, showHiddenGames);
        startActivity(i);
    }

    @Override
    public boolean onContextItemSelected(MenuItem item) {
        AdapterContextMenuInfo info = (AdapterContextMenuInfo) item.getMenuInfo();
        final ComputerObject computer = (ComputerObject) pcGridAdapter.getItem(info.position);
        switch (item.getItemId()) {
            case PAIR_ID:
                doPair(computer.details);
                return true;

            case UNPAIR_ID:
                doUnpair(computer.details);
                return true;

            case WOL_ID:
                doWakeOnLan(computer.details);
                return true;

            case DELETE_ID:
                if (ActivityManager.isUserAMonkey()) {
                    LimeLog.info("Ignoring delete PC request from monkey");
                    return true;
                }
                UiHelper.displayDeletePcConfirmationDialog(this, computer.details, new Runnable() {
                    @Override
                    public void run() {
                        if (managerBinder == null) {
                            Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
                            return;
                        }
                        removeComputer(computer.details);
                    }
                }, null);
                return true;

            case FULL_APP_LIST_ID:
                doAppList(computer.details, false, true);
                return true;

            case RESUME_ID:
                if (managerBinder == null) {
                    Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
                    return true;
                }

                ServerHelper.doStart(this, new NvApp("app", computer.details.runningGameId, false), computer.details, managerBinder);
                return true;

            case QUIT_ID:
                if (managerBinder == null) {
                    Toast.makeText(PcView.this, getResources().getString(R.string.error_manager_not_running), Toast.LENGTH_LONG).show();
                    return true;
                }

                // Display a confirmation dialog first
                UiHelper.displayQuitConfirmationDialog(this, new Runnable() {
                    @Override
                    public void run() {
                        ServerHelper.doQuit(PcView.this, computer.details,
                                new NvApp("app", 0, false), managerBinder, null);
                    }
                }, null);
                return true;

            case VIEW_DETAILS_ID:
                Dialog.displayDialog(PcView.this, getResources().getString(R.string.title_details), computer.details.toString(), false);
                return true;

            case TEST_NETWORK_ID:
                ServerHelper.doNetworkTest(PcView.this);
                return true;

            case GAMESTREAM_EOL_ID:
                HelpLauncher.launchGameStreamEolFaq(PcView.this);
                return true;

            default:
                return super.onContextItemSelected(item);
        }
    }
    
    private void removeComputer(ComputerDetails details) {
        managerBinder.removeComputer(details);

        new DiskAssetLoader(this).deleteAssetsForComputer(details.uuid);

        // Delete hidden games preference value
        getSharedPreferences(AppView.HIDDEN_APPS_PREF_FILENAME, MODE_PRIVATE)
                .edit()
                .remove(details.uuid)
                .apply();

        for (int i = 0; i < pcGridAdapter.getCount(); i++) {
            ComputerObject computer = (ComputerObject) pcGridAdapter.getItem(i);

            if (details.equals(computer.details)) {
                // Disable or delete shortcuts referencing this PC
                shortcutHelper.disableComputerShortcut(details,
                        getResources().getString(R.string.scut_deleted_pc));

                pcGridAdapter.removeComputer(computer);
                pcGridAdapter.notifyDataSetChanged();

                if (noPcFoundLayout != null && pcGridAdapter.getCount() == 0) {
                    // Show the "Discovery in progress" view
                    noPcFoundLayout.setVisibility(View.VISIBLE);
                }
                syncGlassComputers();

                break;
            }
        }
    }
    
    private void updateComputer(ComputerDetails details) {
        ComputerObject existingEntry = null;

        for (int i = 0; i < pcGridAdapter.getCount(); i++) {
            ComputerObject computer = (ComputerObject) pcGridAdapter.getItem(i);

            // Check if this is the same computer
            if (details.uuid.equals(computer.details.uuid)) {
                existingEntry = computer;
                break;
            }
        }

        if (existingEntry != null) {
            // Replace the information in the existing entry
            existingEntry.details = details;
        }
        else {
            // Add a new entry
            pcGridAdapter.addComputer(new ComputerObject(details));

            // Remove the "Discovery in progress" view
            if (noPcFoundLayout != null) {
                noPcFoundLayout.setVisibility(View.GONE);
            }
        }

        // Notify the view that the data has changed
        pcGridAdapter.notifyDataSetChanged();
        syncGlassComputers();
    }

    @Override
    public int getAdapterFragmentLayoutId() {
        return R.layout.pc_grid_view;
    }

    @Override
    public void receiveAbsListView(AbsListView listView) {
        listView.setAdapter(pcGridAdapter);
        listView.setOnItemClickListener(new OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> arg0, View arg1, int pos,
                                    long id) {
                ComputerObject computer = (ComputerObject) pcGridAdapter.getItem(pos);
                if (computer.details.state == ComputerDetails.State.UNKNOWN ||
                    computer.details.state == ComputerDetails.State.OFFLINE) {
                    // Open the context menu if a PC is offline or refreshing
                    showComputerMenu(computer);
                } else if (computer.details.pairState != PairState.PAIRED) {
                    // Pair an unpaired machine by default
                    doPair(computer.details);
                } else {
                    doAppList(computer.details, false, false);
                }
            }
        });
        UiHelper.applyStatusBarPadding(listView);
        listView.setOnItemLongClickListener(new AdapterView.OnItemLongClickListener() {
            @Override
            public boolean onItemLongClick(AdapterView<?> parent, View view, int position, long id) {
                ComputerObject computer = (ComputerObject) pcGridAdapter.getItem(position);
                showComputerMenu(computer);
                return true;
            }
        });
    }

    public static class ComputerObject {
        public ComputerDetails details;

        public ComputerObject(ComputerDetails details) {
            if (details == null) {
                throw new IllegalArgumentException("details must not be null");
            }
            this.details = details;
        }

        @Override
        public String toString() {
            return details.name;
        }
    }
}
