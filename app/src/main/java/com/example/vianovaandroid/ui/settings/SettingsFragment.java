package com.example.vianovaandroid.ui.settings;

import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.vianovaandroid.CalibrationActivity;
import com.example.vianovaandroid.R;

/**
 * Settings index — six rows that navigate to sub-screens.
 *
 * Replaces a single 1100-line scroll. Sub-screens are hosted in the child fragment
 * manager so back returns to this index rather than to the Survey tab.
 */
public class SettingsFragment extends Fragment {

    public static SettingsFragment newInstance() {
        return new SettingsFragment();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings_index, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        ViewGroup list = view.findViewById(R.id.settingsIndexList);
        LayoutInflater inflater = LayoutInflater.from(requireContext());

        addRow(inflater, list, "Capture", "Image interval, PCI mode, video quality",
                v -> openSubScreen(CaptureSettingsFragment.newInstance(), "Capture"));

        addRow(inflater, list, "Roughness (eIRI)", "Sampling distance, speed range, calibration",
                v -> openSubScreen(RoughnessSettingsFragment.newInstance(), "Roughness (eIRI)"));

        // Calibration is a full-screen guided flow with its own lifecycle, so it stays
        // an Activity rather than becoming a sub-screen.
        addRow(inflater, list, "Sensor calibration", "Align the accelerometer to your vehicle",
                v -> startActivity(new Intent(requireContext(), CalibrationActivity.class)));

        addRow(inflater, list, "Detection", "Road sign detection",
                v -> openSubScreen(DetectionSettingsFragment.newInstance(), "Detection"));

        addRow(inflater, list, "Auto-pause", "Pause automatically when stopped",
                v -> openSubScreen(AutoPauseSettingsFragment.newInstance(), "Auto-pause"));

        addRow(inflater, list, "Storage", "Space used, export tips, clear data",
                v -> openSubScreen(StorageSettingsFragment.newInstance(), "Storage"));
    }

    private void addRow(@NonNull LayoutInflater inflater, @NonNull ViewGroup parent,
                        @NonNull String title, @NonNull String summary,
                        @NonNull View.OnClickListener onClick) {
        View row = inflater.inflate(R.layout.item_settings_row, parent, false);
        ((TextView) row.findViewById(R.id.rowTitle)).setText(title);
        ((TextView) row.findViewById(R.id.rowSummary)).setText(summary);
        row.setOnClickListener(onClick);
        parent.addView(row);
    }

    public void openSubScreen(@NonNull Fragment child, @NonNull String title) {
        getChildFragmentManager().beginTransaction()
                .replace(R.id.settingsSubScreenContainer, child)
                .addToBackStack(title)
                .commit();
    }
}
