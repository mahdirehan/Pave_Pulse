package com.example.vianovaandroid.ui.home;

import android.app.AlertDialog;
import android.os.Bundle;
import android.text.InputType;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;

import com.example.vianovaandroid.R;
import com.example.vianovaandroid.data.Survey;
import com.example.vianovaandroid.data.SurveyDatabase;
import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.google.android.material.button.MaterialButton;
import com.google.android.material.card.MaterialCardView;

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
    }

    private void setupClickListeners() {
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
        AlertDialog.Builder builder = new AlertDialog.Builder(requireContext());
        builder.setTitle("New Survey");

        // Create input field
        final EditText input = new EditText(requireContext());
        input.setInputType(InputType.TYPE_CLASS_TEXT);
        input.setHint("Enter survey name");
        
        // Add padding
        int padding = (int) (16 * getResources().getDisplayMetrics().density);
        input.setPadding(padding, padding, padding, padding);
        
        builder.setView(input);

        builder.setPositiveButton("Start", (dialog, which) -> {
            String surveyName = input.getText().toString().trim();
            if (surveyName.isEmpty()) {
                surveyName = "Survey " + System.currentTimeMillis();
            }
            if (navigationListener != null) {
                navigationListener.onStartSurveyClicked(surveyName);
            }
        });

        builder.setNegativeButton("Cancel", (dialog, which) -> dialog.cancel());

        AlertDialog dialog = builder.create();
        dialog.show();
    }

    /**
     * Load survey statistics from database
     */
    private void loadSurveyStats() {
        if (getContext() == null) return;

        databaseExecutor.execute(() -> {
            try {
                SurveyDatabase db = SurveyDatabase.getInstance(requireContext());
                List<Survey> surveys = db.surveyDao().getAllSurveys();
                
                int totalCount = surveys != null ? surveys.size() : 0;
                int uploadedCount = 0;
                
                // Count uploaded surveys (assuming isCompleted means uploaded)
                if (surveys != null) {
                    for (Survey survey : surveys) {
                        if (survey.isCompleted) {
                            uploadedCount++;
                        }
                    }
                }

                final int total = totalCount;
                final int uploaded = uploadedCount;

                // Update UI on main thread
                if (getActivity() != null) {
                    getActivity().runOnUiThread(() -> {
                        textTotalSurveys.setText(String.valueOf(total));
                        textUploaded.setText(String.valueOf(uploaded));
                    });
                }
            } catch (Exception e) {
                e.printStackTrace();
                // Set default values on error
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
