package com.example.vianovaandroid.ui.settings;

import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.example.vianovaandroid.R;
import com.example.vianovaandroid.survey.SurveyCatalog;
import com.example.vianovaandroid.survey.SurveyStorageTips;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Storage settings — free space, an estimate of what a survey will consume,
 * the storage tips dialog, and clear-all-data.
 *
 * The tips dialog moves here from SurveyFragment's overflow menu, which the
 * bottom-navigation rework removed. Storage now has one home instead of being
 * split between a hamburger menu and nowhere.
 */
public class StorageSettingsFragment extends BaseSettingsFragment {

    private TextView textStorageFree;
    private TextView textStorageEstimate;

    /** Storage stats stat the filesystem, so they are read off the main thread. */
    private final ExecutorService storageExecutor = Executors.newSingleThreadExecutor();

    public static StorageSettingsFragment newInstance() {
        return new StorageSettingsFragment();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_settings_storage, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);

        textStorageFree = view.findViewById(R.id.textStorageFree);
        textStorageEstimate = view.findViewById(R.id.textStorageEstimate);

        view.findViewById(R.id.buttonStorageTips).setOnClickListener(v -> showStorageTipsHelp());
        view.findViewById(R.id.buttonClearAllData)
                .setOnClickListener(v -> confirmClearAllData());

        refreshUsage();
    }

    private void refreshUsage() {
        storageExecutor.execute(() -> {
            if (!isAdded()) return;
            long freeBytes = SurveyStorageTips.getAvailableBytes(requireContext());
            SurveyStorageTips.StorageEstimate estimate =
                    SurveyStorageTips.estimateStorageNeeds(requireContext());

            if (getActivity() == null) return;
            requireActivity().runOnUiThread(() -> {
                if (!isAdded()) return;
                textStorageFree.setText(String.format(Locale.US,
                        "%s free on this device", formatBytes(freeBytes)));
                textStorageEstimate.setText(String.format(Locale.US,
                        "About %s per %.0f km at your current settings",
                        formatBytes(estimate.totalBytes), estimate.estimatedDistanceKm));
            });
        });
    }

    private void showStorageTipsHelp() {
        storageExecutor.execute(() -> {
            if (!isAdded()) return;
            long freeBytes = SurveyStorageTips.getAvailableBytes(requireContext());
            SurveyStorageTips.StorageEstimate estimate =
                    SurveyStorageTips.estimateStorageNeeds(requireContext());
            CharSequence message = SurveyStorageTips.buildTipsMessage(
                    requireContext(), freeBytes, estimate);

            if (getActivity() == null) return;
            requireActivity().runOnUiThread(() -> {
                if (isAdded()) {
                    SurveyStorageTips.showTipsDialog(requireContext(), message);
                }
            });
        });
    }

    private void confirmClearAllData() {
        new AlertDialog.Builder(requireContext())
                .setTitle("Clear all data?")
                .setMessage("Every recorded survey on this device will be deleted. "
                        + "This cannot be undone.")
                .setPositiveButton("Clear all data", (d, w) -> clearAllData())
                .setNegativeButton("Cancel", null)
                .show();
    }

    private void clearAllData() {
        SurveyCatalog.deleteAll(requireContext());
        Toast.makeText(requireContext(), "All surveys cleared", Toast.LENGTH_SHORT).show();
        refreshUsage();
    }

    private static String formatBytes(long bytes) {
        if (bytes >= 1024L * 1024L * 1024L) {
            return String.format(Locale.US, "%.1f GB", bytes / 1024.0 / 1024.0 / 1024.0);
        }
        return String.format(Locale.US, "%.0f MB", bytes / 1024.0 / 1024.0);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        storageExecutor.shutdown();
    }
}
