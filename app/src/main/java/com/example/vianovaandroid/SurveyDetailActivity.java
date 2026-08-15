package com.example.vianovaandroid;

import android.os.Bundle;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import com.example.vianovaandroid.data.SurveyData;
import java.text.SimpleDateFormat;
import java.util.Locale;

public class SurveyDetailActivity extends AppCompatActivity {

    /** Intent extra carrying the survey to display. Value matches the pre-existing literal. */
    public static final String EXTRA_SURVEY_ID = "survey_id";

    private static final String TAG = "SurveyDetailActivity";
    private SimpleDateFormat dateFormat = new SimpleDateFormat("MMM dd, yyyy HH:mm:ss a", Locale.US);

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_survey_detail);

        // Setup toolbar
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            getSupportActionBar().setTitle("Survey Details");
        }

        // Get survey ID from intent
        String surveyId = getIntent().getStringExtra(EXTRA_SURVEY_ID);
        if (surveyId != null) {
            loadAndDisplaySurveyDetails(surveyId);
        }
    }

    private void loadAndDisplaySurveyDetails(String surveyId) {
        // Find survey in local storage and display its details
        SurveyData survey = findSurveyById(surveyId);
        if (survey != null) {
            displaySurveyDetails(survey);
        }
    }

    private SurveyData findSurveyById(String surveyId) {
        // Implementation to find survey by ID
        return null; // TODO: Implement this
    }

    private void displaySurveyDetails(SurveyData survey) {
        // TODO: Implement display logic
    }

    @Override
    public boolean onSupportNavigateUp() {
        onBackPressed();
        return true;
    }
} 