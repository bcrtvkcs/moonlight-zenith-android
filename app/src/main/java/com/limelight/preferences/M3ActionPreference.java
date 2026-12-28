package com.limelight.preferences;

import android.content.Context;
import android.preference.Preference;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

import com.limelight.R;

public class M3ActionPreference extends Preference {
    private View cachedView;

    public M3ActionPreference(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        initM3();
    }

    public M3ActionPreference(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        initM3();
    }

    public M3ActionPreference(Context context, AttributeSet attrs) {
        super(context, attrs);
        initM3();
    }

    public M3ActionPreference(Context context) {
        super(context);
        initM3();
    }

    private void initM3() {
        if (getLayoutResource() != R.layout.m3_preference_item) {
            setLayoutResource(R.layout.m3_preference_item);
        }
    }

    @Override
    public View getView(View convertView, ViewGroup parent) {
        if (convertView == null && cachedView != null && cachedView.getParent() == null) {
            convertView = cachedView;
        }
        View v = super.getView(convertView, parent);
        cachedView = v;
        return v;
    }

    @Override
    protected void onBindView(View view) {
        super.onBindView(view);
        view.setAlpha(isEnabled() ? 1.0f : 0.42f);
        View badge = view.findViewById(R.id.m3_pref_value_badge);
        if (badge != null) {
            badge.setVisibility(View.GONE);
        }
        view.jumpDrawablesToCurrentState();
    }
}
