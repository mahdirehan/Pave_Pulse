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
import androidx.fragment.app.FragmentManager;

import com.example.vianovaandroid.CalibrationActivity;
import com.example.vianovaandroid.R;
import com.google.android.material.appbar.MaterialToolbar;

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

    private MaterialToolbar toolbar;

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        toolbar = view.findViewById(R.id.toolbar);
        toolbar.setNavigationOnClickListener(v -> goBack());
        // The toolbar is shared between the index and its sub-screens, so it has to
        // follow the child back stack: arrow + section name when a sub-screen is open,
        // no arrow and "Settings" on the index itself.
        getChildFragmentManager().addOnBackStackChangedListener(this::syncToolbar);
        syncToolbar();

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

        addRow(inflater, list, "Cloud eIRI Upload", "Web UI server URL and internal API key",
                v -> openSubScreen(CloudUploadSettingsFragment.newInstance(), "Cloud eIRI Upload"));

        addRow(inflater, list, "Storage", "Space used, export tips, error logs, clear data",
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

    /** Shows the arrow and the open section's name, or the plain index title. */
    private void syncToolbar() {
        FragmentManager fm = getChildFragmentManager();
        int depth = fm.getBackStackEntryCount();
        if (depth == 0) {
            toolbar.setNavigationIcon(null);
            toolbar.setTitle(R.string.tab_settings);
        } else {
            toolbar.setNavigationIcon(R.drawable.ic_arrow_back);
            toolbar.setNavigationContentDescription(R.string.nav_back);
            toolbar.setTitle(fm.getBackStackEntryAt(depth - 1).getName());
        }
    }

    private void goBack() {
        getChildFragmentManager().popBackStack();
    }

    /**
     * Gives Settings first refusal on the back press. Without this, back inside a
     * sub-screen falls through to MainActivity's tab handling and jumps to the Survey
     * tab — losing the reader's place with no way back to where they were.
     *
     * @return true if a sub-screen was popped and the press is consumed.
     */
    public boolean onBackPressed() {
        if (getChildFragmentManager().getBackStackEntryCount() > 0) {
            getChildFragmentManager().popBackStackImmediate();
            return true;
        }
        return false;
    }
}
