package com.limelight.utils;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import android.app.Activity;
import android.content.DialogInterface;
import android.widget.Button;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.limelight.R;
import com.limelight.ui.glass.GlassDialogHandle;
import com.limelight.ui.glass.GlassDialogPortal;

public class Dialog implements Runnable {
    private final String title;
    private final String message;
    private final String positiveButtonText;
    private final Activity activity;
    private final Runnable runOnDismiss;
    private final long generation;

    private AlertDialog alert;
    private GlassDialogHandle glassHandle;
    private volatile boolean dismissed;

    private static final ArrayList<Dialog> rundownDialogs = new ArrayList<>();
    private static final AtomicLong closeGeneration = new AtomicLong(0L);

    private Dialog(Activity activity, String title, String message, String positiveButtonText, Runnable runOnDismiss)
    {
        this.activity = activity;
        this.title = title;
        this.message = message;
        this.positiveButtonText = positiveButtonText;
        this.runOnDismiss = runOnDismiss;
        this.generation = closeGeneration.get();
    }

    public static void closeDialogs()
    {
        closeGeneration.incrementAndGet();
        final List<Dialog> toDismiss;
        synchronized (rundownDialogs) {
            toDismiss = new ArrayList<>(rundownDialogs);
            rundownDialogs.clear();
        }
        for (Dialog d : toDismiss) {
            d.dismissInternal();
        }
    }

    public void dismiss()
    {
        dismissed = true;
        synchronized (rundownDialogs) {
            rundownDialogs.remove(this);
        }
        dismissInternal();
    }

    private void dismissInternal()
    {
        dismissed = true;
        final GlassDialogHandle handle;
        final AlertDialog dlg;
        synchronized (rundownDialogs) {
            handle = glassHandle;
            glassHandle = null;
            dlg = alert;
            alert = null;
        }
        if (handle != null) {
            handle.dismiss();
        }
        if (dlg != null) {
            activity.runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (dlg.isShowing()) {
                            dlg.dismiss();
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
    }

    public static void displayDialog(final Activity activity, String title, String message, final boolean endAfterDismiss)
    {
        activity.runOnUiThread(new Dialog(activity, title, message, null, new Runnable() {
            @Override
            public void run() {
                if (endAfterDismiss) {
                    activity.finish();
                }
            }
        }));
    }

    public static void displayDialog(Activity activity, String title, String message, Runnable runOnDismiss)
    {
        activity.runOnUiThread(new Dialog(activity, title, message, null, runOnDismiss));
    }

    public static Dialog displayDialogWithHandle(Activity activity, String title, String message, String positiveButtonText, Runnable runOnDismiss)
    {
        Dialog dialog = new Dialog(activity, title, message, positiveButtonText, runOnDismiss);
        activity.runOnUiThread(dialog);
        return dialog;
    }

    @Override
    public void run() {
        // If we're dying or this dialog was already cancelled/closed before running on UI thread, skip
        if (activity.isFinishing() || dismissed || generation != closeGeneration.get())
            return;

        final String okLabel = (positiveButtonText != null && !positiveButtonText.isEmpty())
                ? positiveButtonText
                : activity.getResources().getString(android.R.string.ok);

        if (UiHelper.isLiquidGlassEnabled(activity)) {
            synchronized (rundownDialogs) {
                if (dismissed || generation != closeGeneration.get()) {
                    return;
                }
                rundownDialogs.add(this);
                glassHandle = GlassDialogPortal.showAlert(
                        activity,
                        title,
                        message,
                        okLabel,
                        activity.getResources().getString(R.string.help),
                        new Runnable() {
                            @Override
                            public void run() {
                                synchronized (rundownDialogs) {
                                    rundownDialogs.remove(Dialog.this);
                                    glassHandle = null;
                                }
                                if (runOnDismiss != null) {
                                    runOnDismiss.run();
                                }
                            }
                        },
                        new Runnable() {
                            @Override
                            public void run() {
                                synchronized (rundownDialogs) {
                                    rundownDialogs.remove(Dialog.this);
                                    glassHandle = null;
                                }
                                if (runOnDismiss != null) {
                                    runOnDismiss.run();
                                }
                                HelpLauncher.launchTroubleshooting(activity);
                            }
                        }
                );
            }
            return;
        }

        final AlertDialog created = new MaterialAlertDialogBuilder(activity)
                .setTitle(title)
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton(okLabel, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        synchronized (rundownDialogs) {
                            rundownDialogs.remove(Dialog.this);
                            alert = null;
                        }
                        dialog.dismiss();

                        if (runOnDismiss != null) {
                            runOnDismiss.run();
                        }
                    }
                })
                .setNeutralButton(R.string.help, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        synchronized (rundownDialogs) {
                            rundownDialogs.remove(Dialog.this);
                            alert = null;
                        }
                        dialog.dismiss();

                        if (runOnDismiss != null) {
                            runOnDismiss.run();
                        }

                        HelpLauncher.launchTroubleshooting(activity);
                    }
                })
                .create();

        created.setCanceledOnTouchOutside(false);
        created.setOnShowListener(new DialogInterface.OnShowListener() {
            @Override
            public void onShow(DialogInterface dialog) {
                // Set focus to the OK/Cancel button by default
                Button button = created.getButton(AlertDialog.BUTTON_POSITIVE);
                if (button != null) {
                    button.setFocusable(true);
                    button.setFocusableInTouchMode(true);
                    button.requestFocus();
                }
            }
        });

        synchronized (rundownDialogs) {
            if (dismissed || generation != closeGeneration.get()) {
                return;
            }
            alert = created;
            rundownDialogs.add(this);
            UiHelper.applyLiquidGlassDialogStyle(activity, alert);
            alert.show();
        }
    }
}
