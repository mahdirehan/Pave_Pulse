package com.example.vianovaandroid.ui.survey;

import android.app.AlertDialog;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.vianovaandroid.MainActivity;
import com.example.vianovaandroid.R;
import com.example.vianovaandroid.survey.RecentSurveyNamesStore;
import com.example.vianovaandroid.survey.SurveyCatalog;
import com.example.vianovaandroid.survey.SurveyNumberStore;
import com.example.vianovaandroid.telemetry.AppErrorLogger;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;
import com.google.android.material.textfield.TextInputEditText;
import com.google.android.material.textfield.TextInputLayout;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * SurveyFragment - Dashboard screen and the first of the three tabs.
 * Shows survey statistics and starts new surveys.
 */
public class SurveyFragment extends Fragment {

    // UI Elements
    private TextView textTotalSurveys;
    private TextView textUploaded;
    private MaterialButton buttonStartSurvey;
    private MaterialButton buttonViewSurveys;
    private MaterialCardView cardTotalSurveys;
    private MaterialCardView cardUploaded;

    // Database
    private ExecutorService databaseExecutor;

    // Listener for navigation events
    public interface SurveyNavigationListener {
        void onStartSurveyClicked(String surveyName);
    }

    private SurveyNavigationListener navigationListener;

    public SurveyFragment() {
        // Required empty public constructor
    }

    public static SurveyFragment newInstance() {
        return new SurveyFragment();
    }

    public void setNavigationListener(SurveyNavigationListener listener) {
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
    }

    private void setupClickListeners() {
        // Start Survey Button
        buttonStartSurvey.setOnClickListener(v -> showNewSurveyDialog());

        // "View surveys" is the same destination as the History tab, so it selects
        // the tab rather than opening a second copy of the screen.
        buttonViewSurveys.setOnClickListener(v -> showHistoryTab());

        // Card click listeners (optional - for visual feedback)
        cardTotalSurveys.setOnClickListener(v -> showHistoryTab());
    }

    private void showHistoryTab() {
        if (getActivity() instanceof MainActivity) {
            ((MainActivity) getActivity()).selectTab(R.id.nav_history);
        }
    }

    /**
     * Show dialog to enter survey name before starting
     */
    private void showNewSurveyDialog() {
        if (getContext() == null) {
            return;
        }

        databaseExecutor.execute(() -> {
            RecentSurveyNamesStore.seedFromSurveyCatalogIfEmpty(requireContext());
            List<String> recentNames = RecentSurveyNamesStore.getRecentNames(requireContext());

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

        // Pre-fill with the next sequential number so the common case is "hit Start". peekNext
        // rather than allocate: cancelling the dialog must not burn a number.
        String suggestedName = SurveyNumberStore.format(
                SurveyNumberStore.peekNext(requireContext()));
        surveyNameInput.setText(suggestedName);
        surveyNameInput.setSelection(suggestedName.length());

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
                surveyName = suggestedName;
            }

            // The auto-numbered name is never a "recent name" worth offering again -- it would
            // push the user's real road names out of a list that only holds five.
            if (!surveyName.equals(suggestedName)) {
                RecentSurveyNamesStore.addRecentName(requireContext(), surveyName);
            }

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

    /**
     * Load survey statistics from database
     */
    private void loadSurveyStats() {
        if (getContext() == null) return;

        databaseExecutor.execute(() -> {
            try {
                SurveyCatalog.Stats stats = SurveyCatalog.getStats(requireContext());

                if (getActivity() != null) {
                    getActivity().runOnUiThread(() -> {
                        textTotalSurveys.setText(String.valueOf(stats.total));
                        textUploaded.setText(String.valueOf(stats.uploaded));
                    });
                }
            } catch (Exception e) {
                e.printStackTrace();
                AppErrorLogger.recordError(requireContext().getApplicationContext(), e, "SurveyFragment");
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
