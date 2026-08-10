package com.example.vianovaandroid.ui.settings;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.vianovaandroid.R;

/** AutoPause settings sub-screen. */
public class AutoPauseSettingsFragment extends Fragment {

    public static AutoPauseSettingsFragment newInstance() {
        return new AutoPauseSettingsFragment();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings_autopause, container, false);
    }
}
