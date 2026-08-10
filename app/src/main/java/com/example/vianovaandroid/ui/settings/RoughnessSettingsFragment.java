package com.example.vianovaandroid.ui.settings;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.vianovaandroid.R;

/** Roughness settings sub-screen. */
public class RoughnessSettingsFragment extends Fragment {

    public static RoughnessSettingsFragment newInstance() {
        return new RoughnessSettingsFragment();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings_roughness, container, false);
    }
}
