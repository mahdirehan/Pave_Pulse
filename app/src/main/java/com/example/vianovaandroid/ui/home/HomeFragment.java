package com.example.vianovaandroid.ui.home;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.vianovaandroid.R;
import com.example.vianovaandroid.SettingsActivity;
import com.example.vianovaandroid.telemetry.AppErrorLogger;
import com.example.vianovaandroid.survey.RecentSurveyNamesStore;
import com.example.vianovaandroid.survey.SurveyCatalog;
import com.example.vianovaandroid.survey.SurveyStorageTips;
import com.google.android.material.appbar.MaterialToolbar;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * HomeFragment - Dashboard screen matching the React App design.
 * Shows survey statistics and provides navigation to start new surveys.
 */
public class HomeFragment extends Fragment {

    // UI Elements
    private TextView textTotalSurveys;
    private TextView textUploaded;
    private MaterialButton buttonStartSurvey;
    private MaterialButton buttonViewSurveys;
    private MaterialCardView cardTotalSurveys;
    private MaterialCardView cardUploaded;
    private BottomNavigationView bottomNavigation;
    private MaterialToolbar toolbar;

    // Database
    private ExecutorService databaseExecutor;

    // Listener for navigation events
    public interface HomeNavigationListener {
        void onStartSurveyClicked(String surveyName);
        void onViewSurveysClicked();
        void onNavigationItemSelected(int itemId);
    }

    private HomeNavigationListener navigationListener;

    public HomeFragment() {
        // Required empty public constructor
    }

    public static HomeFragment newInstance() {
        return new HomeFragment();
    }

    public void setNavigationListener(HomeNavigationListener listener) {
        this.navigationListener = listener;
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        databaseExecutor = Executors.newSingleThreadExecutor();
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
                             @Nullable Bundle savedInstanceState) {
        return inflater.inflate(R.layout.fragment_home, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        
        initializeViews(view);
        setupClickListeners();
        loadSurveyStats();
    }

    private void initializeViews(View view) {
        textTotalSurveys = view.findViewById(R.id.textTotalSurveysValue);
        textUploaded = view.findViewById(R.id.textUploadedValue);
        buttonStartSurvey = view.findViewById(R.id.buttonStartSurvey);
        buttonViewSurveys = view.findViewById(R.id.buttonViewSurveys);
        cardTotalSurveys = view.findViewById(R.id.cardTotalSurveys);
        cardUploaded = view.findViewById(R.id.cardUploaded);
        bottomNavigation = view.findViewById(R.id.bottomNavigation);
        toolbar = view.findViewById(R.id.toolbar);
    }

    private void setupClickListeners() {
        toolbar.setNavigationOnClickListener(this::showHomeMenu);

        // Start Survey Button
        buttonStartSurvey.setOnClickListener(v -> showNewSurveyDialog());

        // View Surveys Button
        buttonViewSurveys.setOnClickListener(v -> {
            if (navigationListener != null) {
                navigationListener.onViewSurveysClicked();
            }
        });

        // Bottom Navigation
        bottomNavigation.setOnItemSelectedListener(item -> {
            if (navigationListener != null) {
                navigationListener.onNavigationItemSelected(item.getItemId());
            }
            return true;
        });

        // Card click listeners (optional - for visual feedback)
        cardTotalSurveys.setOnClickListener(v -> {
            if (navigationListener != null) {
                navigationListener.onViewSurveysClicked();
            }
        });
    }

    /**
     * Show dialog to enter survey name before starting
     */
    private void showNewSurveyDialog() {
        Context context = getContext();
        if (context == null) {
            return;
        }
        Context appContext = context.getApplicationContext();

        databaseExecutor.execute(() -> {
            RecentSurveyNamesStore.seedFromSurveyCatalogIfEmpty(appContext);
            List<String> recentNames = RecentSurveyNamesStore.getRecentNames(appContext);

            if (getActivity() == null) {
                return;
            }

            getActivity().runOnUiThread(() -> presentNewSurveyDialog(recentNames));
        });
    }

    private void presentNewSurveyDialog(@NonNull List<String> recentNames) {
        if (!isAdded()) {
            return;
        }

        View dialogView = LayoutInflater.from(requireContext())
                .inflate(R.layout.dialog_new_survey, null, false);
        TextInputLayout surveyNameLayout = dialogView.findViewById(R.id.surveyNameLayout);
        TextInputEditText surveyNameInput = dialogView.findViewById(R.id.surveyNameInput);

        if (recentNames.isEmpty()) {
            surveyNameLayout.setEndIconVisible(false);
        } else {
            surveyNameLayout.setEndIconOnClickListener(v ->
                    showRecentSurveyNamesMenu(v, surveyNameInput, recentNames));
        }

        AlertDialog dialog = new AlertDialog.Builder(requireContext())
                .setTitle(R.string.new_survey)
                .setView(dialogView)
                .setPositiveButton(R.string.start_survey, null)
                .setNegativeButton(android.R.string.cancel, (d, which) -> d.cancel())
                .create();

        dialog.show();

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String surveyName = surveyNameInput.getText() == null
                    ? ""
                    : surveyNameInput.getText().toString().trim();
            if (surveyName.isEmpty()) {
                surveyName = "Survey " + System.currentTimeMillis();
            }

            RecentSurveyNamesStore.addRecentName(requireContext(), surveyName);

            if (navigationListener != null) {
                navigationListener.onStartSurveyClicked(surveyName);
            }
            dialog.dismiss();
        });
    }

    private void showRecentSurveyNamesMenu(@NonNull View anchor,
                                           @NonNull TextInputEditText input,
                                           @NonNull List<String> recentNames) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        for (int i = 0; i < recentNames.size(); i++) {
            menu.getMenu().add(0, i, i, recentNames.get(i));
        }
        menu.setOnMenuItemClickListener(item -> {
            String selectedName = recentNames.get(item.getItemId());
            input.setText(selectedName);
            input.setSelection(selectedName.length());
            return true;
        });
        menu.show();
    }

    private void showHomeMenu(@NonNull View anchor) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        menu.inflate(R.menu.home_overflow_menu);
        menu.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.action_help) {
                showStorageTipsHelp();
                return true;
            }
            if (id == R.id.action_settings) {
                startActivity(new Intent(requireContext(), SettingsActivity.class));
                return true;
            }
            return false;
        });
        menu.show();
    }

    private void showStorageTipsHelp() {
        Context context = getContext();
        if (context == null) {
            return;
        }
        Context appContext = context.getApplicationContext();

        databaseExecutor.execute(() -> {
            long freeBytes = SurveyStorageTips.getAvailableBytes(appContext);
            SurveyStorageTips.StorageEstimate estimate =
                    SurveyStorageTips.estimateStorageNeeds(appContext);
            CharSequence message = SurveyStorageTips.buildTipsMessage(
                    appContext, freeBytes, estimate);

            if (getActivity() == null) {
                return;
            }

            getActivity().runOnUiThread(() -> {
                if (isAdded()) {
                    SurveyStorageTips.showTipsDialog(requireContext(), message);
                }
            });
        });
    }

    /**
     * Load survey statistics from database
     */
    private void loadSurveyStats() {
        Context context = getContext();
        if (context == null) return;
        // Capture the application context on the UI thread. It outlives the
        // fragment lifecycle, so background work never calls requireContext()
        // after the fragment has been detached.
        Context appContext = context.getApplicationContext();

        databaseExecutor.execute(() -> {
            try {
                SurveyCatalog.Stats stats = SurveyCatalog.getStats(appContext);

                if (getActivity() != null) {
                    getActivity().runOnUiThread(() -> {
                        textTotalSurveys.setText(String.valueOf(stats.total));
                        textUploaded.setText(String.valueOf(stats.uploaded));
                    });
                }
            } catch (Exception e) {
                AppErrorLogger.recordError(appContext, e, "HomeFragment");
                if (getActivity() != null) {
                    getActivity().runOnUiThread(() -> {
                        textTotalSurveys.setText("0");
                        textUploaded.setText("0");
                    });
                }
            }
        });
    }

    /**
     * Refresh stats (call this when returning to the fragment)
     */
    public void refreshStats() {
        loadSurveyStats();
    }

    @Override
    public void onResume() {
        super.onResume();
        loadSurveyStats();
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        if (databaseExecutor != null) {
            databaseExecutor.shutdown();
        }
    }
}
