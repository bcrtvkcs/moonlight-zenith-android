package com.limelight.utils;

import java.util.ArrayList;
import java.util.Iterator;

import android.app.Activity;
import android.content.DialogInterface;
import android.content.DialogInterface.OnCancelListener;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;
import com.limelight.R;
import com.limelight.ui.glass.GlassDialogHandle;
import com.limelight.ui.glass.GlassDialogPortal;

public class SpinnerDialog implements Runnable, OnCancelListener {
    private final String title;
    private String message;
    private final Activity activity;
    private AlertDialog progressDialog;
    private GlassDialogHandle glassHandle;
    private TextView messageTextView;
    private final boolean finish;
    private volatile boolean dismissed;

    private static final ArrayList<SpinnerDialog> rundownDialogs = new ArrayList<>();

    private SpinnerDialog(Activity activity, String title, String message, boolean finish)
    {
        this.activity = activity;
        this.title = title;
        this.message = message;
        this.progressDialog = null;
        this.glassHandle = null;
        this.finish = finish;
        this.dismissed = false;
    }

    public static SpinnerDialog displayDialog(Activity activity, String title, String message, boolean finish)
    {
        SpinnerDialog spinner = new SpinnerDialog(activity, title, message, finish);
        activity.runOnUiThread(spinner);
        return spinner;
    }

    public static void closeDialogs(Activity activity)
    {
        synchronized (rundownDialogs) {
            Iterator<SpinnerDialog> i = rundownDialogs.iterator();
            while (i.hasNext()) {
                SpinnerDialog dialog = i.next();
                if (dialog.activity == activity) {
                    dialog.dismissed = true;
                    i.remove();
                    if (dialog.progressDialog != null && dialog.progressDialog.isShowing()) {
                        dialog.progressDialog.dismiss();
                    }
                    if (dialog.glassHandle != null) {
                        dialog.glassHandle.dismiss();
                        dialog.glassHandle = null;
                    }
                }
            }
        }
    }

    public void dismiss()
    {
        // Idempotent dismiss: prevents calling dismiss() twice or before first run()
        // from accidentally re-showing the spinner.
        dismissed = true;
        activity.runOnUiThread(this);
    }

    public void setMessage(final String message)
    {
        this.message = message;
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (glassHandle != null) {
                    glassHandle.updateMessage(message);
                }
                if (messageTextView != null) {
                    messageTextView.setText(message);
                }
            }
        });
    }

    @Override
    public void run() {
        // If we're dying, don't bother doing anything
        if (activity.isFinishing()) {
            return;
        }

        if (UiHelper.isLiquidGlassEnabled(activity)) {
            if (dismissed) {
                synchronized (rundownDialogs) {
                    rundownDialogs.remove(this);
                    if (glassHandle != null) {
                        glassHandle.dismiss();
                        glassHandle = null;
                    }
                }
                return;
            }
            if (glassHandle == null) {
                synchronized (rundownDialogs) {
                    if (dismissed) {
                        return;
                    }
                    rundownDialogs.add(this);
                    glassHandle = GlassDialogPortal.showSpinner(
                            activity,
                            title,
                            message,
                            finish,
                            new Runnable() {
                                @Override
                                public void run() {
                                    onCancel(null);
                                }
                            }
                    );
                }
            }
            return;
        }

        if (dismissed) {
            synchronized (rundownDialogs) {
                rundownDialogs.remove(this);
                if (progressDialog != null && progressDialog.isShowing()) {
                    progressDialog.dismiss();
                }
                progressDialog = null;
            }
            return;
        }

        if (progressDialog == null)
        {
            View contentView = LayoutInflater.from(activity).inflate(R.layout.m3_dialog_spinner, null, false);
            messageTextView = contentView.findViewById(R.id.m3_spinner_message);
            if (messageTextView != null) {
                messageTextView.setText(message);
            }

            MaterialAlertDialogBuilder builder = new MaterialAlertDialogBuilder(activity)
                    .setTitle(title)
                    .setView(contentView)
                    .setOnCancelListener(this);

            if (finish) {
                builder.setCancelable(true);
            } else {
                builder.setCancelable(false);
            }

            progressDialog = builder.create();
            progressDialog.setCanceledOnTouchOutside(false);

            synchronized (rundownDialogs) {
                if (dismissed) {
                    progressDialog = null;
                    return;
                }
                rundownDialogs.add(this);
                UiHelper.applyLiquidGlassDialogStyle(activity, progressDialog);
                progressDialog.show();
            }
        }
    }

    @Override
    public void onCancel(DialogInterface dialog) {
        synchronized (rundownDialogs) {
            rundownDialogs.remove(this);
        }

        // This will only be called if finish was true, so we don't need to check again
        activity.finish();
    }
}
